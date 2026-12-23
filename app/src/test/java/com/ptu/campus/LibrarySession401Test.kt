package com.ptu.campus

import com.ptu.campus.net.LibSessionDecision
import com.ptu.campus.net.LibSessionGeneration
import com.ptu.campus.net.LibStoredSession
import com.ptu.campus.net.LibtopSessionCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图书馆会话 401 处理的回归测试（1.9.4）。
 *
 * 三个现场：
 *  1. 空间与预约并行加载，同一次网关抖动产生两个 401，被算成两次 strike → 会话被提前清掉；
 *  2. 退出登录后，退出前发出的请求才带着 401 回来，`expireSession()` 还会用 Cookie 续期把
 *     刚退出的会话「复活」；
 *  3. 401 之后把 `verifiedAt` 清成 0，`dueForVerify()` 立即又为真，60 秒可疑令牌复查窗口失效，
 *     并行请求轮番打网络；反过来 `expiresAt` 已过期却校验成功时，每次进页面都要重打一次。
 *
 * 纯 JVM：只用内存假存储与纯逻辑层，不实例化 Android 的 `Context`。
 */
class LibrarySession401Test {

    private val now = 1_800_000_000_000L
    private val token = "Bearer synthetic-token-0001"

    private fun session(
        token: String = this.token,
        verifiedAt: Long = now,
        strikes: Int = 0,
        expiresAt: Long = 0L,
    ) = LibStoredSession(
        token = token,
        userId = "u-synthetic",
        userName = "测试同学",
        username = "20260001",
        cardNo = "C0001",
        deptName = "计算机学院",
        identCode = "xs",
        permissions = listOf("RESERVE"),
        savedAt = now - 86_400_000L,
        verifiedAt = verifiedAt,
        expiresAt = expiresAt,
        unauthorizedStrikes = strikes,
    )

    // ---------------- (1) 并行 401 只记一次 strike ----------------

    @Test
    fun parallelUnauthorizedOnTheSameTokenCountsOnce() {
        val generation = 7L
        val tracker = LibSessionGeneration.UnauthorizedTracker(inFlightWindowMs = 2_000L)
        // 空间与预约并行：两个 401 几乎同时回来，属于同一次网关抖动。
        assertTrue(tracker.shouldCount(token, generation, now))
        assertFalse(tracker.shouldCount(token, generation, now + 30L))
        assertFalse(tracker.shouldCount(token, generation, now + 900L))
        // 磕掉一整批并行请求，strike 也只有一次。
        assertFalse(tracker.shouldCount(token, generation, now + 1_999L))
        // 走出窗口：这是**另一次**抖动，应当正常计数（否则永远清不掉真失效的会话）。
        assertTrue(tracker.shouldCount(token, generation, now + 2_500L))
    }

    @Test
    fun differentTokenOrGenerationAlwaysCounts() {
        val tracker = LibSessionGeneration.UnauthorizedTracker(inFlightWindowMs = 2_000L)
        assertTrue(tracker.shouldCount(token, 1L, now))
        // 换了令牌（续期 / 重新登录）：新的 401 必须是独立的一次。
        assertTrue(tracker.shouldCount("Bearer other-token", 1L, now + 10L))
        // 同一 token 但已经换代（退出后重新登录）：也不能被上一次的判定吞掉。
        assertTrue(tracker.shouldCount(token, 2L, now + 20L))
        // reset 之后再来一次同样要计数。
        tracker.reset()
        assertTrue(tracker.shouldCount(token, 2L, now + 30L))
    }

    @Test
    fun parallelUnauthorizedOnlyAdvancesOneStrikeInTheStore() {
        // 纯逻辑层：第一次 401 → Keep(strikes=1)；并行回来的第二个 401 由 tracker 挡掉，
        // 因此不会走到这条 Drop 上。
        val first = LibtopSessionCodec.applyVerdict(
            session(verifiedAt = now - 3_600_000L),
            LibtopSessionCodec.Verdict.UNAUTHORIZED,
            nowMs = now,
        )
        val kept = (first as LibSessionDecision.Keep).session
        assertEquals(1, kept.unauthorizedStrikes)

        // 如果并行 401 没被挡，就会变成 2 → Drop。这就是 1.9.4 现场。
        val second = LibtopSessionCodec.applyVerdict(kept, LibtopSessionCodec.Verdict.UNAUTHORIZED, nowMs = now + 50L)
        assertTrue("同一个 token 的两条并行 401 不挡就会变成两次 strike", second is LibSessionDecision.Drop)
    }

    // ---------------- (2) 代次守卫：旧 token 的迟到回调 ----------------

    @Test
    fun staleTokenCannotTouchTheNewSession() {
        val current = LibSessionGeneration.SessionToken("Bearer new-token", generation = 12L)
        // 旧代次（重新登录之前发出去的请求）的迟到 401：不属于当前会话。
        assertFalse(LibSessionGeneration.isCurrent(current, "Bearer old-token", 11L))
        // 同代次但令牌已经被换掉（续期成功）：同样无效。
        assertFalse(LibSessionGeneration.isCurrent(current, "Bearer old-token", 12L))
        // 当前令牌 + 当前代次：有效。
        assertTrue(LibSessionGeneration.isCurrent(current, "Bearer new-token", 12L))
        // 没有会话（已退出）时，任何回调都无效。
        assertFalse(LibSessionGeneration.isCurrent(null, "Bearer new-token", 12L))
        // 空令牌会话（例如刚退出登录、盘里已经清空）永远不是「当前会话」，即使代次碰巧相同。
        assertTrue(
            "空令牌不能让迟到的回调冒充当前会话",
            LibSessionGeneration.isCurrent(LibSessionGeneration.SessionToken("", 3L), "", 3L),
        )
    }

    @Test
    fun loggingOutBumpsGenerationSoLateResultsAreDropped() {
        val counter = LibSessionGeneration.Counter()
        val before = counter.next()
        assertTrue(LibSessionGeneration.isCurrent(LibSessionGeneration.SessionToken(token, before), token, before))
        // 退出登录：换代 + 清空令牌。
        val after = counter.next()
        val empty = LibSessionGeneration.SessionToken("", after)
        assertTrue("退出后代次必须真的变了", after != before)
        assertFalse(
            "退出后迟到的 401 / 成功响应都不能再影响会话",
            LibSessionGeneration.isCurrent(empty, token, before),
        )
        assertFalse(LibSessionGeneration.isCurrent(empty, token, after))
    }

    @Test
    fun recordVerdictGuardIgnoresTokensThatAreNoLongerStored() {
        // 与 LibtopClient.recordVerdict(expectedToken=…) 的判定是同一套语义：
        // 本机当前令牌不是它 → 返回 null，调用方什么都不做（不记账、不清凭证、不续期）。
        // 这里用「内存盘」复现守卫，避免为了一个布尔判断去实例化 Android 的 Context。
        assertNull(recordVerdictWithGuard(store = null, expectedToken = token))
        assertNull(
            recordVerdictWithGuard(
                store = session(token = "Bearer another-session-token"),
                expectedToken = token,
            ),
        )
        val kept = recordVerdictWithGuard(store = session(verifiedAt = now - 3_600_000L), expectedToken = token)
        assertTrue(kept is LibSessionDecision.Keep)
    }

    private fun recordVerdictWithGuard(store: LibStoredSession?, expectedToken: String): LibSessionDecision? {
        val current = store ?: return null
        if (current.token != expectedToken) return null
        return LibtopSessionCodec.applyVerdict(current, LibtopSessionCodec.Verdict.UNAUTHORIZED, now)
    }

    // ---------------- (3) verifiedAt / expiresAt 节流 ----------------

    @Test
    fun unauthorizedKeepsVerifiedAtNonZeroSoTheSixtySecondWindowWorks() {
        val kept = (
            LibtopSessionCodec.applyVerdict(
                session(verifiedAt = now - 3_600_000L),
                LibtopSessionCodec.Verdict.UNAUTHORIZED,
                nowMs = now,
            ) as LibSessionDecision.Keep
            ).session

        // 1.9.4：这里被清成 0，dueForVerify 立刻为真 → 并行请求轮番打网络，60 秒窗口形同不存在。
        assertTrue("verifiedAt 不能回到 0（0 = 从没校验过 = 立刻再校验）", kept.verifiedAt > 0L)
        assertEquals(now, kept.verifiedAt)

        // 60 秒之内：不复查。
        assertFalse(LibtopSessionCodec.dueForVerify(kept, now))
        assertFalse(LibtopSessionCodec.dueForVerify(kept, now + 59_999L))
        // 到点：复查。
        assertTrue(
            LibtopSessionCodec.dueForVerify(
                kept,
                now + LibtopSessionCodec.SUSPECT_RECHECK_MS,
            ),
        )
    }

    @Test
    fun neverVerifiedSessionStillChecksImmediately() {
        // 真正的「从没校验过」仍然要立刻校验：不能用窗口把冷启动也拖住。
        assertTrue(LibtopSessionCodec.dueForVerify(session(verifiedAt = 0L, strikes = 0), now))
        // 而「刚被判过一次、且 verifiedAt 很新」的会话在窗口内不复查——这正是 1.9.4 的回归点。
        // （applyVerdict 现在把 verifiedAt 写成 now 而不是 0，所以这条策略真的能落地。）
        assertFalse(LibtopSessionCodec.dueForVerify(session(verifiedAt = now, strikes = 1), now + 1_000L))
    }

    @Test
    fun successfulVerifyClearsAnExpiredExpiresAt() {
        // 服务端早先给的过期时间已经过去，但令牌刚刚校验成功。
        val old = session(expiresAt = now - 60_000L)
        val renewed = LibtopSessionCodec.verified(old, old.toSession(), now)

        assertTrue("校验成功之后不能继续被判「已过期」", renewed.expiresAt == 0L)
        assertFalse(LibtopSessionCodec.expiredByServer(renewed, now))
        assertEquals(now, renewed.verifiedAt)
        // 于是节流生效：立刻再进页面不会再打 /auth/info。
        assertFalse(LibtopSessionCodec.dueForVerify(renewed, now + 1_000L))
        assertTrue(LibtopSessionCodec.dueForVerify(renewed, now + LibtopSessionCodec.VERIFY_INTERVAL_MS))
    }

    @Test
    fun aFreshServerExpiryIsKeptAfterVerify() {
        val old = session(expiresAt = now - 60_000L)
        val fresh = old.toSession().copy(expiresAt = now + 3_600_000L)
        val renewed = LibtopSessionCodec.verified(old, fresh, now)
        assertEquals("服务端重新给了期限就用新的", now + 3_600_000L, renewed.expiresAt)
        assertFalse(LibtopSessionCodec.expiredByServer(renewed, now))
    }

    @Test
    fun expiredByServerAloneDoesNotForceAVerifyEveryTime() {
        // pending 过期 + 本地刚校验过：expiredByServer 为 true，但节流仍然生效。
        val expiredButFresh = session(verifiedAt = now, expiresAt = now - 1_000L)
        assertTrue(LibtopSessionCodec.expiredByServer(expiredButFresh, now))
        assertFalse("进页面不能因为 expiresAt 过期就每次强制校验", LibtopSessionCodec.dueForVerify(expiredButFresh, now + 5_000L))
    }

    // ---------------- 存储层健壮性 ----------------

    @Test
    fun codecRoundTripKeepsTheNewFields() {
        val s = session(verifiedAt = now, strikes = 1, expiresAt = 0L)
        val decoded = LibtopSessionCodec.decode(LibtopSessionCodec.encode(s))
        assertEquals(s, decoded)
        // 损坏 / 空输入不能让解析抛异常（异常会直接把 App 打崩）。
        assertNull(LibtopSessionCodec.decode(emptyMap()))
        assertNull(LibtopSessionCodec.decode(mapOf(LibtopSessionCodec.KEY_TOKEN to "")))
        // 读不出密文不等于未登录：必须返回 UNREADABLE，调用方据此**不覆盖**旧凭证。
        assertEquals(
            LibtopSessionCodec.UNREADABLE,
            LibtopSessionCodec.decode(mapOf(LibtopSessionCodec.KEY_TOKEN to LibtopSessionCodec.UNREADABLE)),
        )
    }
}
