package com.ptu.campus

import com.ptu.campus.sync.SyncHealthEntry
import com.ptu.campus.sync.SyncHealthStatus
import com.ptu.campus.ui.DataScenario
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.StateIcon
import com.ptu.campus.ui.dataStateCopy
import com.ptu.campus.ui.routeForStep
import com.ptu.campus.ui.scenarioOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 空态四种处境的分派：未登录 / 登录过期 / 同步失败 / 确实没有数据。
 * 这里的判断错一次，用户就会在「重试」和「重新登录」之间来回绕。
 */
class DataStateTest {

    private fun entry(status: SyncHealthStatus, error: String = "") =
        SyncHealthEntry(moduleId = "jw", status = status, lastError = error)

    @Test
    fun `not logged in wins over sync state`() {
        assertEquals(DataScenario.NOT_LOGGED_IN, scenarioOf(false, null))
        assertEquals(DataScenario.NOT_LOGGED_IN, scenarioOf(false, entry(SyncHealthStatus.OK)))
        assertEquals(DataScenario.NOT_LOGGED_IN, scenarioOf(false, entry(SyncHealthStatus.EXPIRED)))
    }

    @Test
    fun `expired login is distinguished from a failed sync`() {
        assertEquals(DataScenario.EXPIRED, scenarioOf(true, entry(SyncHealthStatus.EXPIRED)))
        assertEquals(DataScenario.SYNC_FAILED, scenarioOf(true, entry(SyncHealthStatus.FAILED)))
    }

    @Test
    fun `no login requirement falls back to a plain empty state`() {
        assertEquals(DataScenario.EMPTY, scenarioOf(null, null))
        assertEquals(DataScenario.EMPTY, scenarioOf(true, entry(SyncHealthStatus.OK)))
        assertEquals(DataScenario.EMPTY, scenarioOf(true, entry(SyncHealthStatus.UNKNOWN)))
    }

    @Test
    fun `copy for logged out tells the user to log in`() {
        val copy = dataStateCopy(DataScenario.NOT_LOGGED_IN, "教务", "空", "空")
        assertTrue(copy.title.contains("还没有登录教务"))
        assertEquals("去登录教务", copy.actionLabel)
        assertEquals(StateIcon.LOCK, copy.icon)
    }

    @Test
    fun `copy for expired login asks to log in again`() {
        val copy = dataStateCopy(DataScenario.EXPIRED, "学习通", "空", "空")
        assertTrue(copy.title.contains("学习通"))
        assertTrue(copy.title.contains("过期"))
        assertEquals("重新登录", copy.actionLabel)
        assertEquals(StateIcon.OFFLINE, copy.icon)
    }

    @Test
    fun `copy for failed sync prefers the recorded reason`() {
        val withReason = dataStateCopy(DataScenario.SYNC_FAILED, "教务", "空", "空", error = "网络超时")
        assertEquals("网络超时", withReason.message)
        assertEquals("重新同步", withReason.actionLabel)
        val blank = dataStateCopy(DataScenario.SYNC_FAILED, "教务", "空", "空", error = "  ")
        assertTrue(blank.message!!.isNotBlank())
        assertEquals(StateIcon.SYNC_PROBLEM, blank.icon)
    }

    @Test
    fun `copy for a genuinely empty list keeps the page wording`() {
        val copy = dataStateCopy(
            DataScenario.EMPTY, "教务",
            emptyTitle = "本学期没有课表记录",
            emptyAction = "手动添加",
            emptyMessage = "可以手动添加一节课",
        )
        assertEquals("本学期没有课表记录", copy.title)
        assertEquals("可以手动添加一节课", copy.message)
        assertEquals("手动添加", copy.actionLabel)
        assertEquals(StateIcon.EMPTY, copy.icon)
    }

    @Test
    fun `onboarding steps open the matching login page`() {
        assertEquals(Route.Jw, routeForStep(0))
        assertEquals(Route.Chaoxing, routeForStep(1))
        assertEquals(Route.CampusNet, routeForStep(2))
        assertEquals(Route.CampusNet, routeForStep(99))
    }
}
