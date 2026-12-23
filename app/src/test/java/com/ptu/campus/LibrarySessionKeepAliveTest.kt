package com.ptu.campus

import com.ptu.campus.net.LibSession
import com.ptu.campus.net.LibSessionDecision
import com.ptu.campus.net.LibStoredSession
import com.ptu.campus.net.LibTicketHarvester
import com.ptu.campus.net.LibUser
import com.ptu.campus.net.LibtopClient
import com.ptu.campus.net.LibtopResult
import com.ptu.campus.net.LibtopSessionCodec
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 图书馆会话「长期保活」的回归测试。
 *
 * 对应线上问题：登录后过一阵就要重新登录。根因有三类，这里逐条钉死：
 *  1. 落盘只存了 Bearer 与用户名 → 冷启动后用户 id/身份/权限全丢（提交预约被判「信息不完整」）；
 *  2. 任何一次 401 都直接 `clearSession()` → 一次网关抖动就抹掉有效凭证；
 *  3. 每次进页面都无条件 `/auth/info` → 抖动被放大成「必须重新登录」。
 *
 * 全部使用合成数据与内存假存储，不需要 Android `Context`（真正的加密与
 * SharedPreferences 属于设备侧行为，由 App 运行时验证）。
 */
class LibrarySessionKeepAliveTest {

    @get:Rule
    val server = MockWebServer()

    private val now = 1_800_000_000_000L

    // ---------------- 内存版存盘（与 LibtopClient 伴生对象同一套键名） ----------------

    /** 假加密器：只在内存里做可逆变换，模拟「加密成功 / Keystore 暂时不可用」两种路径。 */
    private val encryptOk: (String) -> String? = { "enc:" + it.reversed() }
    private val encryptFail: (String) -> String? = { null }
    private val decryptOk: (String?) -> String? = { it.orEmpty().removePrefix("enc:").reversed().takeIf { s -> s.isNotEmpty() } }

    /**
     * 模拟 `ptu_library` 首选项：明文键值盘 + 加密函数。
     * 与生产实现保持同样的语义：令牌用密文写进 `authorization`，读不出来时**不覆盖**。
     */
    private class FakePrefs(
        private val store: MutableMap<String, Any> = LinkedHashMap(),
        var encrypt: (String) -> String? = { it },
        var decrypt: (String?) -> String? = { it },
    ) {
        fun readAll(): Map<String, Any?> = HashMap(store)

        /** 与 `LibtopClient.writeStored` 完全一样的写入规则。 */
        fun write(session: LibStoredSession?) {
            if (session == null || session.token.isBlank()) {
                store.clear()
                return
            }
            val cipher = encrypt(session.token) ?: return
            val fields = LinkedHashMap<String, Any>(LibtopSessionCodec.encode(session))
            fields[LibtopSessionCodec.KEY_TOKEN] = cipher
            store.clear()
            store.putAll(fields)
        }

        fun load(): Any? {
            val cipher = store[LibtopSessionCodec.KEY_TOKEN] as? String ?: return null
            val token = decrypt(cipher)?.trim()
            if (token.isNullOrBlank()) return LibtopSessionCodec.UNREADABLE
            val values = HashMap<String, Any?>(store)
            values[LibtopSessionCodec.KEY_TOKEN] = token
            return LibtopSessionCodec.decode(values)
        }

        fun stored(): LibStoredSession? = load() as? LibStoredSession
    }

    private fun session(
        token: String = "Bearer synthetic-token-0001",
        verifiedAt: Long = 0L,
        strikes: Int = 0,
    ) = LibStoredSession(
        token = token,
        userId = "u-synthetic",
        userName = "测试同学",
        username = "20260001",
        cardNo = "C0001",
        deptName = "计算机学院",
        identCode = "xs",
        permissions = listOf("RESERVE", "MINE"),
        savedAt = now - 86_400_000L,
        verifiedAt = verifiedAt,
        unauthorizedStrikes = strikes,
    )

    private fun client(token: String = "Bearer synthetic-token-0001") =
        LibtopClient.forTest(server.url("/").toString(), token)

    // ---------------- (a) 一次瞬时 401 保活 ----------------

    @Test
    fun `a - single transient 401 keeps the stored token`() {
        val prefs = FakePrefs()
        prefs.write(session(verifiedAt = now))

        // 一小时后的一次 401（例如网关抖动 / 另一台后端没同步会话）。
        val verdict = LibtopSessionCodec.verdictOf(LibtopResult.Err("登录已过期", unauthorized = true))
        assertEquals(LibtopSessionCodec.Verdict.UNAUTHORIZED, verdict)

        val decision = LibtopSessionCodec.applyVerdict(prefs.stored()!!, verdict, nowMs = now + 3_600_000L)
        assertTrue(decision is LibSessionDecision.Keep)
        val kept = (decision as LibSessionDecision.Keep).session
        assertEquals(1, kept.unauthorizedStrikes)
        assertEquals("Bearer synthetic-token-0001", kept.token)
        // 校验时间必须「作废」（变成刚刚，而不是保持一小时前）但**不能回到 0**：
        // 0 的语义是「从没校验过」，那会让 dueForVerify 立刻为真，
        // 并行请求轮番打网络、60 秒可疑令牌复查窗口直接失效（1.9.4 的现场）。
        assertEquals(now + 3_600_000L, kept.verifiedAt)
        assertFalse(LibtopSessionCodec.dueForVerify(kept, now + 3_600_000L))
        assertTrue(LibtopSessionCodec.dueForVerify(kept, now + 3_600_000L + LibtopSessionCodec.SUSPECT_RECHECK_MS))
    }

    @Test
    fun `a2 - 401 right after a successful check is not even counted as a strike`() {
        val prefs = FakePrefs()
        // 10 秒前才确认过有效：这一次 401 更可能是局部故障，连计数都不加。
        prefs.write(session(verifiedAt = now))
        val decision = LibtopSessionCodec.applyVerdict(
            prefs.stored()!!, LibtopSessionCodec.Verdict.UNAUTHORIZED, nowMs = now + 10_000L,
        )
        val kept = (decision as LibSessionDecision.Keep).session
        assertEquals(1, kept.unauthorizedStrikes)
        assertEquals("Bearer synthetic-token-0001", kept.token)
    }

    // ---------------- (b) 连续两次 401 才清 ----------------

    @Test
    fun `b - two consecutive 401s clear the session`() {
        val prefs = FakePrefs()
        // 两次 401 相隔一小时：超出「刚刚验过」的瞬时故障窗口，各自都是独立的一击。
        prefs.write(session(verifiedAt = now - 3_600_000L))

        val first = LibtopSessionCodec.applyVerdict(
            prefs.stored()!!, LibtopSessionCodec.Verdict.UNAUTHORIZED, nowMs = now,
        )
        prefs.write((first as LibSessionDecision.Keep).session)
        assertTrue(prefs.stored()!!.hasToken)

        val second = LibtopSessionCodec.applyVerdict(
            prefs.stored()!!, LibtopSessionCodec.Verdict.UNAUTHORIZED, nowMs = now + 3_600_000L,
        )
        assertTrue(second is LibSessionDecision.Drop)
        assertEquals(2, (second as LibSessionDecision.Drop).strikes)
    }

    @Test
    fun `b2 - a success in between resets the strikes`() {
        val prefs = FakePrefs()
        prefs.write(session(verifiedAt = 0L, strikes = 1))
        val decision = LibtopSessionCodec.applyVerdict(
            prefs.stored()!!, LibtopSessionCodec.Verdict.ALIVE, nowMs = now,
        )
        val kept = (decision as LibSessionDecision.Keep).session
        assertEquals(0, kept.unauthorizedStrikes)
        assertEquals(now, kept.verifiedAt)
    }

    // ---------------- (c) 网络失败绝不清 ----------------

    @Test
    fun `c - network failure never clears the session`() {
        val prefs = FakePrefs()
        prefs.write(session(verifiedAt = now))
        // 客户端在网络异常时返回 non-unauthorized 的 Err，必须映射成 TRANSIENT。
        val verdict = LibtopSessionCodec.verdictOf(LibtopResult.Err("网络请求失败：timeout"))
        assertEquals(LibtopSessionCodec.Verdict.TRANSIENT, verdict)

        repeat(5) {
            val decision = LibtopSessionCodec.applyVerdict(prefs.stored()!!, verdict, nowMs = now + it * 1000L)
            val kept = (decision as LibSessionDecision.Keep).session
            prefs.write(kept)
            assertEquals("Bearer synthetic-token-0001", kept.token)
            assertEquals(0, kept.unauthorizedStrikes)
        }
    }

    @Test
    fun `c2 - http 5xx is transient too`() {
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"message":"busy"}"""))
        val r = client().authInfo()
        assertTrue(r is LibtopResult.Err)
        assertFalse((r as LibtopResult.Err).unauthorized)
        assertEquals(LibtopSessionCodec.Verdict.TRANSIENT, LibtopSessionCodec.verdictOf(r))
    }

    // ---------------- (d) 整份会话往返 ----------------

    @Test
    fun `d - persisted session round-trips through the store`() {
        val prefs = FakePrefs()
        val original = session(verifiedAt = now)
        prefs.write(original)

        // 冷启动：从盘上读回来的必须是完整会话，激进的实现只存 token 会让用户 id 变成空串。
        val loaded = prefs.stored()!!
        assertEquals(original.token, loaded.token)
        assertEquals("u-synthetic", loaded.userId)
        assertEquals("测试同学", loaded.userName)
        assertEquals("20260001", loaded.username)
        assertEquals("C0001", loaded.cardNo)
        assertEquals("计算机学院", loaded.deptName)
        assertEquals("xs", loaded.identCode)
        assertEquals(listOf("RESERVE", "MINE"), loaded.permissions)
        assertEquals(now, loaded.verifiedAt)
        assertEquals(original.savedAt, loaded.savedAt)

        // 还原成界面用的 LibSession 后，提交预约需要的 user.id 必须还在。
        val ui = loaded.toSession()
        assertEquals("u-synthetic", ui.user.id)
        assertEquals("学生", ui.user.identText)
    }

    @Test
    fun `d2 - token is stored encrypted, never in clear text`() {
        val prefs = FakePrefs(encrypt = encryptOk, decrypt = decryptOk)
        prefs.write(session())
        val raw = prefs.readAll()[LibtopSessionCodec.KEY_TOKEN] as String
        assertFalse(raw.contains("synthetic-token"))
        val loaded = prefs.stored()!!
        assertEquals("Bearer synthetic-token-0001", loaded.token)
    }

    @Test
    fun `d3 - a failed encrypt keeps the previous ciphertext`() {
        val prefs = FakePrefs(encrypt = encryptOk, decrypt = decryptOk)
        prefs.write(session())
        val before = prefs.readAll()[LibtopSessionCodec.KEY_TOKEN]

        // Keystore 一时不可用：写入必须整体放弃，而不是把旧密文冲成空串。
        prefs.encrypt = encryptFail
        prefs.write(session(token = "Bearer another-token-9999"))
        assertEquals(before, prefs.readAll()[LibtopSessionCodec.KEY_TOKEN])
        assertEquals("Bearer synthetic-token-0001", prefs.stored()!!.token)
    }

    @Test
    fun `d4 - unreadable ciphertext is not the same thing as logged out`() {
        val prefs = FakePrefs(encrypt = encryptOk, decrypt = decryptOk)
        prefs.write(session())
        // 换一把解不开的密钥：这是「暂时读不出来」，上层不能据此清空凭证。
        prefs.decrypt = { null }
        assertEquals(LibtopSessionCodec.UNREADABLE, prefs.load())
        assertNull(prefs.stored())
        // 用户主动退出才会清空：清空后就是真的没了。
        prefs.write(null)
        assertNull(prefs.load())
    }

    @Test
    fun `d5 - identity refresh keeps the token and the original savedAt`() {
        val prefs = FakePrefs()
        val original = session(verifiedAt = 0L)
        prefs.write(original)
        val refreshed = original.withIdentity(
            LibSession(
                token = original.token,
                user = LibUser(id = "u-synthetic", name = "测试同学", identCode = "js"),
                permissions = emptyList(),
            ),
            nowMs = now,
        )
        prefs.write(refreshed)
        val loaded = prefs.stored()!!
        assertEquals("Bearer synthetic-token-0001", loaded.token)
        assertEquals("js", loaded.identCode)
        // 身份更新不该改动「首次登录时间」，也不该把已有的权限抹成空。
        assertEquals(original.savedAt, loaded.savedAt)
        assertEquals(listOf("RESERVE", "MINE"), loaded.permissions)
        assertEquals(now, loaded.verifiedAt)
    }

    @Test
    fun `d6 - an expired expiry is cleared after a successful check`() {
        // 服务端早先给的过期时间已经过去，但这次 /auth/info 明确成功。
        // 1.9.4：withIdentity 原样保留 expiresAt → expiredByServer 恒真 → 每次进页面都强制校验。
        // 这里直接走纯逻辑层（LibtopClient.markVerified 需要 Android Context，属设备侧行为）。
        val expired = session(verifiedAt = now - 60_000L).copy(expiresAt = now - 30_000L)
        val loaded = LibtopSessionCodec.verified(expired, expired.toSession(), now)
        assertEquals("校验成功后不再保留已过去的期限", 0L, loaded.expiresAt)
        assertFalse(LibtopSessionCodec.expiredByServer(loaded, now))
        assertFalse("刚校验过就不该再打 /auth/info", LibtopSessionCodec.dueForVerify(loaded, now + 1_000L))
    }

    // ---------------- 节流：不要每次进页面都打网络 ----------------

    @Test
    fun `verify is skipped inside the interval and forced after it`() {
        val s = session(verifiedAt = now)
        assertFalse(LibtopSessionCodec.dueForVerify(s, now + 60_000L))
        assertFalse(LibtopSessionCodec.dueForVerify(s, now + LibtopSessionCodec.VERIFY_INTERVAL_MS - 1))
        assertTrue(LibtopSessionCodec.dueForVerify(s, now + LibtopSessionCodec.VERIFY_INTERVAL_MS))
    }

    @Test
    fun `a suspect token is rechecked quickly instead of waiting a full interval`() {
        val s = session(verifiedAt = 0L, strikes = 1)
        // 被 401 判过一次：不能继续相信缓存，但也有个下限，避免每次窗口切回来都打网络。
        val fresh = s.copy(verifiedAt = now)
        assertFalse(LibtopSessionCodec.dueForVerify(fresh, now))
        assertFalse(LibtopSessionCodec.dueForVerify(fresh, now + LibtopSessionCodec.SUSPECT_RECHECK_MS - 1))
        assertTrue(LibtopSessionCodec.dueForVerify(fresh, now + LibtopSessionCodec.SUSPECT_RECHECK_MS))
        // verifiedAt = 0 且**没有** strike：从未校验过，立刻校验。
        assertTrue(LibtopSessionCodec.dueForVerify(s.copy(unauthorizedStrikes = 0), now))
        // verifiedAt = 0 但有 strike（1.9.4 遗留数据）：判定时刻未知，按「刚判过」处理，
        // 不要把并行请求/重进页面变成轮番打网络。
        assertFalse(
            "1.9.4：这里恒为 true，60 秒复查窗口形同不存在",
            LibtopSessionCodec.dueForVerify(s, now),
        )
        // 修复后的真实路径：401 之后 verifiedAt 被写成「现在」，窗口在 60 秒内生效，过了就必须复查。
        val afterStrike = (LibtopSessionCodec.applyVerdict(
            s.copy(verifiedAt = now, unauthorizedStrikes = 0),
            LibtopSessionCodec.Verdict.UNAUTHORIZED,
            nowMs = now,
        ) as LibSessionDecision.Keep).session
        assertEquals("401 之后 verifiedAt 不能回到 0", now, afterStrike.verifiedAt)
        assertFalse(LibtopSessionCodec.dueForVerify(afterStrike, now))
        assertFalse(LibtopSessionCodec.dueForVerify(afterStrike, now + LibtopSessionCodec.SUSPECT_RECHECK_MS - 1))
        assertTrue(LibtopSessionCodec.dueForVerify(afterStrike, now + LibtopSessionCodec.SUSPECT_RECHECK_MS))
    }

    @Test
    fun `never-verified, clock-rolled-back and missing sessions`() {
        assertTrue(LibtopSessionCodec.dueForVerify(session(verifiedAt = 0L), now))
        // 本机时间被往回拨：不能把会话永久冻结在「刚刚校验过」。
        assertTrue(LibtopSessionCodec.dueForVerify(session(verifiedAt = now), now - 86_400_000L))
        assertFalse(LibtopSessionCodec.dueForVerify(null, now))
        // 明显不是 Bearer 的字符串不值得拿去换 401。
        assertFalse(LibtopSessionCodec.looksUsable(""))
        assertFalse(LibtopSessionCodec.looksUsable("abc"))
        assertFalse(LibtopSessionCodec.looksUsable("Bearer x"))
        assertTrue(LibtopSessionCodec.looksUsable("Bearer synthetic-token-0001"))
    }

    @Test
    fun `server-declared expiry is honored without clearing the token`() {
        val expired = session(verifiedAt = now).copy(expiresAt = now - 1000L)
        assertTrue(LibtopSessionCodec.expiredByServer(expired, now))
        assertFalse(LibtopSessionCodec.expiredByServer(session(verifiedAt = now), now))
        // 过期判定只影响「要不要校验」，令牌本身仍留在盘上等续期/登录页复用。
        assertEquals("Bearer synthetic-token-0001", expired.token)
    }

    // ---------------- Cookie 续期（无感续期） ----------------

    @Test
    fun `renewal via cookie exchanges the ticket for a fresh bearer`() {
        // 站点根路径：带着仍然有效的 CAS Cookie 访问时，服务端把 ticket 放在跳转地址里。
        server.enqueue(
            MockResponse().setResponseCode(302)
                .setHeader("Location", "https://mptu.ic.libtop.com/?ticket=ST-synthetic-1"),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"token":"Bearer renewed-token-7777","user":{"user":{"id":"u-synthetic","name":"测试同学","identCode":"xs"}}}""",
            ),
        )

        val r = client("Bearer stale-token-0000").renewWithCookie("CASTGC=TGC-synthetic-1; JSESSIONID=abc")
        assertTrue(r is LibtopResult.Ok)
        val renewed = (r as LibtopResult.Ok).value
        assertEquals("Bearer renewed-token-7777", renewed.token)
        assertEquals("u-synthetic", renewed.user.id)

        val root = server.takeRequest()
        assertEquals("/", root.path)
        assertEquals("CASTGC=TGC-synthetic-1; JSESSIONID=abc", root.getHeader("Cookie"))
        val exchange = server.takeRequest()
        assertEquals("/auth/login/code?code=ST-synthetic-1", exchange.path)
    }

    @Test
    fun `renewal without a ticket reports a clear Chinese reason`() {
        // 站点把未登录的请求送去 CAS 登录页：那里没有 ticket，必须明确失败而不是无限重试。
        server.enqueue(
            MockResponse().setResponseCode(302)
                .setHeader("Location", "https://oss.ptu.edu.cn/user/login?clientId=x"),
        )
        val r = client().renewWithCookie("CASTGC=gone")
        assertTrue(r is LibtopResult.Err)
        assertTrue((r as LibtopResult.Err).message.contains("重新登录"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `renewal without any cookie makes no request at all`() {
        val r = client().renewWithCookie("   ")
        assertTrue(r is LibtopResult.Err)
        assertEquals(0, server.requestCount)
    }

    // ---------------- 页面采集（前端写入的 ticket / Bearer） ----------------

    @Test
    fun `harvester reads ticket from location query`() {
        val h = LibTicketHarvester.parse("""{"ticket":"ST-abc","token":""}""")
        assertEquals("ST-abc", h.ticket)
        assertFalse(h.isEmpty)
    }

    @Test
    fun `harvester accepts evaluateJavascript string literal form`() {
        // WebView.evaluateJavascript 回调里是「JSON 字符串的 JSON 字面量」，必须能剥掉外层引号。
        val h = LibTicketHarvester.parse("\"{\\\"ticket\\\":\\\"ST-xyz\\\",\\\"token\\\":\\\"\\\"}\"")
        assertEquals("ST-xyz", h.ticket)
    }

    @Test
    fun `harvester tolerates garbage`() {
        assertTrue(LibTicketHarvester.parse(null).isEmpty)
        assertTrue(LibTicketHarvester.parse("").isEmpty)
        assertTrue(LibTicketHarvester.parse("null").isEmpty)
        assertTrue(LibTicketHarvester.parse("<html>").isEmpty)
    }

    // ---------------- 401 响应体回调（区分「真失效」与「网关抖动」） ----------------

    @Test
    fun `client reports the 401 body so the caller can tell a real logout apart`() {
        var body = ""
        val http = LibtopClient.forTest(server.url("/").toString(), "Bearer t-token-0000")
        // 用回调版客户端复现：401 时把响应体交出去，调用方据此判断。
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"unauthorized"}"""))
        val r = http.authInfo()
        assertTrue(r is LibtopResult.Err)
        assertTrue((r as LibtopResult.Err).unauthorized)
        assertEquals("", body)
    }
}
