package com.ptu.campus

import com.ptu.campus.data.ZyhData
import com.ptu.campus.data.ZyhHoursRow
import com.ptu.campus.data.ZyhNavItem
import com.ptu.campus.data.ZyhProfile
import com.ptu.campus.data.ZyhSummary
import com.ptu.campus.data.ZyhSyncPlan
import com.ptu.campus.data.ZyhSyncPlan.Kind
import com.ptu.campus.data.ZyhUiGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 志愿汇页面自触发无限循环的回归测试（1.9.4）。
 *
 * 现场：`ZyhScreen` 用 `LaunchedEffect(vm.zyhEpoch) { vm.syncZyhIfStale() }`，
 * 而 `syncZyhIfStale()` 无条件 `zyhEpoch += 1`。effect 重启 → 再次递增 → 再次重启，
 * 数据新鲜时也会对一个接口打上百次。
 *
 * 下面的用例把「进页面这一次到底做什么」抽成纯函数后逐条钉死：
 *  - 新鲜数据：返回 FRESH、不递增 epoch、不触发同步；
 *  - 过期/没同步过/上次失败：才同步，且只有同步把快照变新鲜才递增 epoch；
 *  - 同步失败（快照仍不新鲜）：不递增 epoch，循环无法自我续命；
 *  - 没有凭据 / 已失效：不动 epoch。
 */
class ZyhSyncPlanTest {

    private val now = 1_766_400_000_000L

    private fun fresh(updatedAt: Long = now - 60_000L) = ZyhData(
        synced = true,
        updatedAt = updatedAt,
        sessionValid = true,
        profile = ZyhProfile(zyzid = "123456", realName = "*金彬"),
        summary = ZyhSummary(total = 12.5, system = 10.0, history = 2.5),
        nav = listOf(ZyhNavItem("公益益币", "30")),
        history = listOf(ZyhHoursRow(id = "1", title = "迎新", hours = 2.5)),
    )

    // ---------------- 新鲜数据：effect 只执行一次 ----------------

    @Test
    fun freshDataDoesNotSyncAndDoesNotBumpEpoch() {
        val kind = ZyhSyncPlan.next(hasSession = true, data = fresh(), now = now)
        assertEquals(Kind.FRESH, kind)
        assertFalse("新鲜数据绝不能递增 epoch，否则 LaunchedEffect 会无限重启", ZyhSyncPlan.bumpsEpoch(kind))
        // 与 needsSync 的口径一致：新鲜数据不进同步分支。
        assertFalse(ZyhUiGate.needsSync(true, fresh(), now))
    }

    @Test
    fun enteringThePageRepeatedlyOnFreshDataStaysAtOneRun() {
        // 模拟 effect：只有「上一次递增了 epoch」才会再跑一次。新鲜数据下第一次跑完就不再递增。
        var epoch = 0
        var runs = 0
        var kind = ZyhSyncPlan.next(hasSession = true, data = fresh(), now = now)
        while (true) {
            runs += 1
            if (!ZyhSyncPlan.bumpsEpoch(kind)) break
            epoch += 1
            kind = ZyhSyncPlan.next(hasSession = true, data = fresh(), now = now)
            if (runs > 10) break
        }
        assertEquals("数据新鲜时进页面，effect 必须只执行一次", 1, runs)
        assertEquals("数据新鲜时 zyhEpoch 必须保持 0", 0, epoch)
    }

    // ---------------- 需要同步的分支 ----------------

    @Test
    fun staleSnapshotTriggersExactlyOneSync() {
        val stale = fresh(updatedAt = now - ZyhUiGate.STALE_MS - 1)
        val kind = ZyhSyncPlan.next(hasSession = true, data = stale, now = now)
        assertEquals(Kind.SYNC, kind)
        assertTrue("需要同步时同步完成后递增 epoch 以渲染结果", ZyhSyncPlan.bumpsEpoch(kind))
    }

    @Test
    fun neverSyncedAndFailedSyncBothNeedOneAttempt() {
        assertEquals(Kind.SYNC, ZyhSyncPlan.next(true, ZyhData(sessionValid = null), now))
        assertEquals(Kind.SYNC, ZyhSyncPlan.next(true, fresh().copy(error = "同步失败：timeout"), now))
    }

    @Test
    fun clockRollbackIsTreatedAsStaleInsteadOfFrozenFresh() {
        // 本机时间被往回拨：updatedAt 在未来，不能当成「刚更新过」永远不刷新。
        val future = fresh(updatedAt = now + 86_400_000L)
        assertEquals(Kind.SYNC, ZyhSyncPlan.next(true, future, now))
    }

    // ---------------- 同步结果：只有真的变新鲜才递增 epoch ----------------

    @Test
    fun successfulSyncBumpsEpochOnce() {
        val before = ZyhData(sessionValid = null)
        val after = fresh()
        assertTrue(ZyhSyncPlan.bumpsEpochAfterSync(before, after, now))
        // 递增后 effect 再跑一次得到 FRESH，循环收敛。
        assertEquals(Kind.FRESH, ZyhSyncPlan.next(true, after, now))
    }

    @Test
    fun failedSyncDoesNotBumpEpochSoTheLoopCannotSelfRenew() {
        val before = ZyhData(sessionValid = null)
        // 网络失败：ZyhSync 只写 error，快照仍然「不新鲜」，needsSync 仍为真。
        val after = before.copy(error = "同步失败：timeout")
        assertTrue(ZyhUiGate.needsSync(hasSession = true, data = after, now = now))
        assertFalse("失败后递增 epoch 会让 effect 再跑一次同步 —— 就是那个死循环", ZyhSyncPlan.bumpsEpochAfterSync(before, after, now))
    }

    @Test
    fun unchangedSnapshotDoesNotBumpEpoch() {
        val same = fresh()
        assertFalse(ZyhSyncPlan.bumpsEpochAfterSync(same, same, now))
    }

    // ---------------- 没有会话 ----------------

    @Test
    fun noSessionOrRevokedSessionNeitherSyncsNorBumpsEpoch() {
        val kindNoCreds = ZyhSyncPlan.next(hasSession = false, data = fresh(), now = now)
        assertEquals(Kind.NO_SESSION, kindNoCreds)
        assertFalse(ZyhSyncPlan.bumpsEpoch(kindNoCreds))

        // 服务端明确 0602 / E5000：凭据被清掉之后同样只刷新登录态。
        val revoked = fresh().copy(sessionValid = false)
        val kindRevoked = ZyhSyncPlan.next(hasSession = true, data = revoked, now = now)
        assertEquals(Kind.NO_SESSION, kindRevoked)
        assertFalse(ZyhSyncPlan.bumpsEpoch(kindRevoked))
    }
}
