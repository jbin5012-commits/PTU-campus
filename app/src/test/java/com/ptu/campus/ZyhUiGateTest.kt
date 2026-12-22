package com.ptu.campus

import com.ptu.campus.data.ZyhData
import com.ptu.campus.data.ZyhHoursRow
import com.ptu.campus.data.ZyhNavItem
import com.ptu.campus.data.ZyhProfile
import com.ptu.campus.data.ZyhSummary
import com.ptu.campus.data.ZyhUiGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 志愿汇「登录态」判定。
 *
 * 回归的是用户报的那条「登录之后还显示需要登录」：
 *  - 凭据在、缓存空（刚登录 / 同步失败）⇒ 必须按已登录渲染；
 *  - 网络失败（`sessionValid = null`）⇒ 不能翻回未登录；
 *  - 只有服务端明确拒绝（E5000 / 0602，即 `sessionValid = false`）⇒ 才回未登录。
 *
 * 只测纯函数，不碰 Compose 与 Android 运行时。
 */
class ZyhUiGateTest {

    private fun full(sessionValid: Boolean? = true, synced: Boolean = true) = ZyhData(
        synced = synced,
        updatedAt = NOW,
        sessionValid = sessionValid,
        profile = ZyhProfile(zyzid = "123456", realName = "*金彬"),
        summary = ZyhSummary(total = 12.5, system = 10.0, history = 2.5, train = 1.0, points = 30.0, ranking = "4521"),
        nav = listOf(ZyhNavItem("公益益币", "30")),
        history = listOf(ZyhHoursRow(id = "1", title = "迎新", hours = 2.5)),
    )

    // ---------------- 登录态 ----------------

    @Test
    fun hasSessionWithoutAnyCacheCountsAsLoggedIn() {
        // 登录接口刚成功、汇总还没回来：数据是空的，但凭据在。
        val empty = ZyhData()
        assertTrue(ZyhUiGate.loggedIn(hasSession = true, data = empty))
        assertEquals(ZyhUiGate.Body.NEED_SYNC, ZyhUiGate.body(hasSession = true, data = empty))
    }

    @Test
    fun syncFailureWithNetworkErrorKeepsLoggedIn() {
        // 网络挂了：ZyhSync 不清 sessionValid，保持 null（未知）。
        val failed = ZyhData(synced = false, sessionValid = null, error = "同步失败：timeout")
        assertTrue(ZyhUiGate.loggedIn(hasSession = true, data = failed))
        // 副标题降级成失败原因，而不是「登录后即可查看」。
        assertEquals("同步失败：timeout", ZyhUiGate.headline(true, failed, busy = false, now = NOW))
    }

    @Test
    fun unauthorizedFlipsToLoggedOut() {
        // E5000 / 0602：ZyhSync 写 sessionValid = false，ViewModel 同时清掉凭据。
        val revoked = full(sessionValid = false).copy(error = "登录已失效：请重新登录志愿汇")
        assertFalse(ZyhUiGate.loggedIn(hasSession = false, data = revoked))
        assertFalse(ZyhUiGate.loggedIn(hasSession = true, data = revoked))
        assertEquals(ZyhUiGate.Body.NEED_LOGIN, ZyhUiGate.body(false, revoked))
        assertEquals("会话已失效，请重新登录", ZyhUiGate.headline(false, revoked, busy = false, now = NOW))
    }

    @Test
    fun noSessionIsLoggedOutRegardlessOfLeftoverCache() {
        // 退出登录 / 从未登录：即使 AppData 里还留着旧快照也不能显示时长。
        assertFalse(ZyhUiGate.loggedIn(hasSession = false, data = full()))
        assertEquals(ZyhUiGate.Body.NEED_LOGIN, ZyhUiGate.body(hasSession = false, data = full()))
    }

    // ---------------- 内容区 ----------------

    @Test
    fun cacheAfterLoginRendersTabs() {
        assertEquals(ZyhUiGate.Body.READY, ZyhUiGate.body(hasSession = true, data = full()))
    }

    @Test
    fun syncedButZeroedSnapshotStillAsksForSync() {
        // synced = true 但汇总接口失败过一次，字段全是 0：不能渲染成「总时长 0 小时」。
        val zeroed = ZyhData(synced = true, updatedAt = NOW, sessionValid = true)
        assertEquals(ZyhUiGate.Body.NEED_SYNC, ZyhUiGate.body(hasSession = true, data = zeroed))
        assertFalse(ZyhUiGate.hasCache(zeroed))
        assertTrue(ZyhUiGate.hasCache(full()))
    }

    @Test
    fun historyOnlyCacheCountsAsContent() {
        val histOnly = ZyhData(synced = true, sessionValid = true, history = full().history)
        assertTrue(ZyhUiGate.hasCache(histOnly))
        assertEquals(ZyhUiGate.Body.READY, ZyhUiGate.body(true, histOnly))
    }

    // ---------------- 何时打接口 ----------------

    @Test
    fun autoSyncOnlyWhenSessionAndSnapshotIsStaleOrMissing() {
        val fresh = full()
        assertFalse("10 分钟内的快照不该重复请求", ZyhUiGate.needsSync(true, fresh, NOW + 60_000L))
        assertTrue("过期快照要刷新", ZyhUiGate.needsSync(true, fresh, NOW + ZyhUiGate.STALE_MS + 1))
        assertTrue("没同步过要刷新", ZyhUiGate.needsSync(true, ZyhData(sessionValid = null), NOW))
        assertTrue(
            "上次失败要重试",
            ZyhUiGate.needsSync(true, fresh.copy(error = "同步失败：timeout"), NOW + 60_000L),
        )
        assertFalse("没凭据不打接口", ZyhUiGate.needsSync(false, fresh, NOW + 10 * 60_000L))
        assertFalse("已失效不再重试", ZyhUiGate.needsSync(true, full(sessionValid = false), NOW + 10 * 60_000L))
    }

    // ---------------- 学校功能入口 ----------------

    @Test
    fun hubLineUsesSummaryThenSubtitleThenLoginHint() {
        assertEquals("总时长 12.5h · 信用 10h · 荣誉 2.5h", ZyhUiGate.hubLine(true, full(), "副标题", "未登录 · 点此登录"))
        // 已登录但还没同步：给功能说明，不给「未登录」。
        assertEquals("副标题", ZyhUiGate.hubLine(true, ZyhData(), "副标题", "未登录 · 点此登录"))
        assertEquals("未登录 · 点此登录", ZyhUiGate.hubLine(false, ZyhData(), "副标题", "未登录 · 点此登录"))
    }

    @Test
    fun headlineShowsRelativeUpdateTimeWhenSynced() {
        assertEquals("更新于 5 分钟前", ZyhUiGate.headline(true, full(), busy = false, now = NOW + 5 * 60_000L))
        assertEquals("更新于 刚刚", ZyhUiGate.headline(true, full(), busy = false, now = NOW + 1_000L))
        assertEquals("更新于 2 小时前", ZyhUiGate.headline(true, full(), busy = false, now = NOW + 2 * 3_600_000L))
    }

    @Test
    fun headlinePrefersBusyWhileFirstSyncIsRunning() {
        assertEquals("正在同步…", ZyhUiGate.headline(true, ZyhData(), busy = true, now = NOW))
    }

    private companion object {
        /** 固定「现在」，避免相对时间文案受真实时钟影响。 */
        const val NOW = 1_766_400_000_000L
    }
}
