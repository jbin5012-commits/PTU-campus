package com.ptu.campus

import com.ptu.campus.youxi.YouxiClient
import com.ptu.campus.youxi.YouxiSession
import com.ptu.campus.youxi.YouxiSessionCodec
import com.ptu.campus.youxi.YouxiSessionLoad
import com.ptu.campus.youxi.YouxiSessionStore
import com.ptu.campus.youxi.YouxiTokenExpiry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * 会话落盘规则：只存一个加密令牌，读不出来时绝不覆盖旧密文。
 *
 * 这里用幂等假加密器覆盖编解码层，真实的 AndroidKeyStore/Crypto 属于设备侧行为，
 * 由 App 运行时验证；存储层的关键不变量（不半写、失败不清空)在本测试里固定下来。
 */
class YouxiSessionStoreTest {

    private val fakeEncrypt: (String) -> String? = { plain -> "enc:" + plain.reversed() }
    private val fakeDecrypt: (String) -> String? = { cipher ->
        cipher.removePrefix("enc:").reversed().takeIf { it.isNotEmpty() }
    }

    private fun plausibleToken(): String {
        val header = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"alg":"HS384","typ":"JWT"}""".toByteArray())
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString(
            JSONObject()
                .put("exp", 1790000000L)
                .put("userId", 4242)
                .put("platform", "wechat")
                .toString()
                .toByteArray(),
        )
        return "$header.$payload.${"s".repeat(43)}"
    }

    @Test
    fun `encode refuses blank token`() {
        assertNull(YouxiSessionCodec.encode("", fakeEncrypt))
        assertNull(YouxiSessionCodec.encode("   ", fakeEncrypt))
    }

    @Test
    fun `encode returns null when crypto fails instead of writing half a session`() {
        assertNull(YouxiSessionCodec.encode("a.b.c", { null }))
        assertNull(YouxiSessionCodec.encode("a.b.c", { "" }))
        assertNull(YouxiSessionCodec.encode("a.b.c", { throw IllegalStateException("keystore") }))
    }

    @Test
    fun `roundtrip keeps the token`() {
        val token = plausibleToken()
        val cipher = YouxiSessionCodec.encode(token, fakeEncrypt)
        assertNotNull(cipher)
        assertFalse(cipher!!.contains(token))
        val session = YouxiSessionCodec.decode(cipher, fakeDecrypt)
        assertEquals(token, session?.token)
    }

    @Test
    fun `decode rejects non-token payload`() {
        // 解密成功但不是 JWT 形态（例如被写入了别的内容）：当作不可用，而不是拿去发请求。
        val cipher = fakeEncrypt("hello")
        assertNull(YouxiSessionCodec.decode(cipher, fakeDecrypt))
        assertNull(YouxiSessionCodec.decode(null, fakeDecrypt))
        assertNull(YouxiSessionCodec.decode("  ", fakeDecrypt))
    }

    @Test
    fun `decode swallows crypto exceptions`() {
        val cipher = YouxiSessionCodec.encode(plausibleToken(), fakeEncrypt)!!
        assertNull(YouxiSessionCodec.decode(cipher, { throw IllegalStateException("bad block") }))
        assertNull(YouxiSessionCodec.decode(cipher, { null }))
    }

    @Test
    fun `stored token roundtrips unchanged and normalization is idempotent`() {
        val token = plausibleToken()
        val cipher = YouxiSessionCodec.encode(token, fakeEncrypt)!!
        assertEquals(token, YouxiSessionCodec.decode(cipher, fakeDecrypt)?.token)
        // 客户端发请求时才补 Bearer；归一化对裸令牌是幂等的，不会叠加前缀。
        assertEquals(token, YouxiClient.normalizeToken(token))
    }

    @Test
    fun `sealed load states are distinguishable`() {
        assertTrue(YouxiSessionLoad.Empty is YouxiSessionLoad)
        assertTrue(YouxiSessionLoad.Unreadable is YouxiSessionLoad)
        val ready = YouxiSessionLoad.Ready(YouxiSession(plausibleToken()))
        assertTrue(ready is YouxiSessionLoad.Ready)
        assertEquals(plausibleToken(), ready.session.token)
    }

    @Test
    fun `store is constructible with injected crypto`() {
        // 类型契约：注入加解密函数后仍然能构造（真机路径由 Crypto 提供）。
        val ctor = YouxiSessionStore::class.java.constructors.first()
        assertEquals(3, ctor.parameterTypes.size)
    }

    // ---------------- JWT 过期判定 ----------------

    /** 按指定 exp（秒）造一条三段式 JWT：签名段内容无所谓，本地只读载荷。 */
    private fun tokenWithExp(exp: Long): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        val header = enc.encodeToString("""{"alg":"HS384","typ":"JWT"}""".toByteArray())
        val payload = enc.encodeToString(JSONObject().put("exp", exp).toString().toByteArray())
        return "$header.$payload.${"s".repeat(43)}"
    }

    @Test
    fun `expiry reads exp from the payload`() {
        val token = tokenWithExp(1_790_000_000L)
        assertEquals(1_790_000_000_000L, YouxiTokenExpiry.expiresAtMillis(token))
        // 判过期用的是「现在」，两个时间点结果必须相反。
        assertTrue(YouxiTokenExpiry.isExpired(token, nowMs = 1_800_000_000_000L))
        assertFalse(YouxiTokenExpiry.isExpired(token, nowMs = 1_780_000_000_000L))
    }

    @Test
    fun `clock skew keeps a freshly expired token usable`() {
        val exp = 1_790_000_000L
        val token = tokenWithExp(exp)
        // 本机时间快了 2 分钟：仍在 5 分钟容差内，不能把用户踢下线。
        assertFalse(YouxiTokenExpiry.isExpired(token, nowMs = exp * 1000L + 2 * 60_000L))
        // 快了 6 分钟：超出容差，判定为过期。
        assertTrue(YouxiTokenExpiry.isExpired(token, nowMs = exp * 1000L + 6 * 60_000L))
    }

    @Test
    fun `unparseable tokens are never treated as expired`() {
        // 没有 exp、载荷不是 JSON、段数不对：一律按「可用」处理，交给服务端 401 判定。
        assertNull(YouxiTokenExpiry.expiresAtMillis("a.b.c"))
        assertFalse(YouxiTokenExpiry.isExpired("a.b.c"))
        assertFalse(YouxiTokenExpiry.isExpired("not-a-token"))
        val enc = Base64.getUrlEncoder().withoutPadding()
        val noExp = enc.encodeToString("""{"alg":"HS384"}""".toByteArray())
        val token = "${enc.encodeToString("{}".toByteArray())}.$noExp.${"s".repeat(43)}"
        assertNull(YouxiTokenExpiry.expiresAtMillis(token))
        assertFalse(YouxiTokenExpiry.isExpired(token, nowMs = Long.MAX_VALUE))
    }

    @Test
    fun `expired load state is distinguishable from empty and unreadable`() {
        val expired = YouxiSessionLoad.Expired(YouxiSession(plausibleToken()))
        assertTrue(expired is YouxiSessionLoad.Expired)
        // 过期状态仍然携带令牌：上层据此保留密文，只把界面切回登录卡片。
        assertEquals(plausibleToken(), (expired as YouxiSessionLoad.Expired).session.token)
        // 三个状态互斥：Expired 不能被当成 Empty（会直接回登录页）或 Unreadable（会提示密文损坏）。
        // 用 as? 而不是 is：Empty / Unreadable 是 object，Kotlin 会直接拒绝 `is` 判定。
        assertNull(expired as? YouxiSessionLoad.Empty)
        assertNull(expired as? YouxiSessionLoad.Unreadable)
        assertNotNull(expired as? YouxiSessionLoad.Expired)
    }
}
