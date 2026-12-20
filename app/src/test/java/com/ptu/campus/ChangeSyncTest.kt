package com.ptu.campus

import com.ptu.campus.data.Assignment
import com.ptu.campus.data.Course
import com.ptu.campus.data.Exam
import com.ptu.campus.data.Grade
import com.ptu.campus.reminder.ChangeDetector
import com.ptu.campus.reminder.ChangeKind
import com.ptu.campus.sync.SyncEnvironment
import com.ptu.campus.sync.SyncHealthStatus
import com.ptu.campus.sync.SyncPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 数据变化检测：稳定 ID、首次基线、调课 / 换考场 / 新作业 / 出新分。 */
class ChangeDetectorTest {

    private fun course(
        name: String, weekday: Int, start: Int, room: String = "3-101",
        teacher: String = "张老师", end: Int = start + 1,
    ) = Course(id = "$name-$weekday-$start", name = name, teacher = teacher, room = room, weekday = weekday, startPeriod = start, endPeriod = end)

    @Test
    fun firstSyncOnlyBuildsBaseline() {
        val cur = ChangeDetector.Snapshot(courses = ChangeDetector.courseSnapshot(listOf(course("高数", 1, 1))))
        // baseline 为 null（首次同步）→ 不产生任何通知
        assertTrue(ChangeDetector.diffAll(null, cur).isEmpty())
    }

    @Test
    fun addedCourseIsReportedOnceAndIdIsStable() {
        val base = ChangeDetector.Snapshot(courses = ChangeDetector.courseSnapshot(emptyList()))
        val cur = ChangeDetector.Snapshot(courses = ChangeDetector.courseSnapshot(listOf(course("高数", 3, 3))))
        val first = ChangeDetector.diffAll(base, cur)
        assertEquals(1, first.size)
        assertEquals(ChangeKind.COURSE, first[0].kind)
        assertTrue(first[0].body.contains("高数"))
        // 同一份数据再比一次（重复同步）得到完全相同的 id：上层据此去重，不会重复推送
        val again = ChangeDetector.diffAll(base, cur)
        assertEquals(first.map { it.id }, again.map { it.id })
        // 基线更新后就不再是「新变化」了
        assertTrue(ChangeDetector.diffAll(cur, cur).isEmpty())
    }

    @Test
    fun movedCourseIsOneAdjustmentNotAddPlusRemove() {
        val base = ChangeDetector.Snapshot(courses = ChangeDetector.courseSnapshot(listOf(course("高数", 1, 1))))
        val cur = ChangeDetector.Snapshot(courses = ChangeDetector.courseSnapshot(listOf(course("高数", 3, 5))))
        val events = ChangeDetector.diffAll(base, cur)
        assertEquals(1, events.size)
        assertEquals("课程调整", events[0].title)
        assertTrue(events[0].body.contains("周一 1 节"))
        assertTrue(events[0].body.contains("周三 5 节"))
    }

    @Test
    fun removedCourseIsReported() {
        val base = ChangeDetector.Snapshot(courses = ChangeDetector.courseSnapshot(listOf(course("高数", 1, 1))))
        val cur = ChangeDetector.Snapshot(courses = ChangeDetector.courseSnapshot(emptyList()))
        val events = ChangeDetector.diffAll(base, cur)
        assertEquals(1, events.size)
        assertEquals("课程移除", events[0].title)
    }

    @Test
    fun roomChangeAtSameSlotKeepsInterval() {
        val base = ChangeDetector.Snapshot(courses = ChangeDetector.courseSnapshot(listOf(course("高数", 1, 1, room = "3-101"))))
        val cur = ChangeDetector.Snapshot(courses = ChangeDetector.courseSnapshot(listOf(course("高数", 1, 1, room = "3-205"))))
        val events = ChangeDetector.diffAll(base, cur)
        assertEquals(1, events.size)
        assertEquals("上课安排变化", events[0].title)
        assertTrue(events[0].body.contains("3-101 → 3-205"))
    }

    @Test
    fun examTimeChangeIsAnAdjustment() {
        val e = Exam(id = "jw1_0", name = "数据库", date = "2026-12-28", start = "09:00", end = "11:00", room = "A301")
        val base = ChangeDetector.Snapshot(exams = ChangeDetector.examSnapshot(listOf(e)))
        val moved = e.copy(date = "2026-12-29", start = "14:00", end = "16:00")
        val cur = ChangeDetector.Snapshot(exams = ChangeDetector.examSnapshot(listOf(moved)))
        val events = ChangeDetector.diffAll(base, cur)
        assertEquals(1, events.size)
        assertEquals("考试时间调整", events[0].title)
        assertTrue(events[0].body.contains("2026-12-28 09:00"))
        assertTrue(events[0].body.contains("2026-12-29 14:00"))
    }

    @Test
    fun newAssignmentAndNewGradeAreReported() {
        val a = Assignment(id = "cx-a1", subject = "软件工程", title = "实验三", dueAt = 1_766_000_000_000L)
        val base = ChangeDetector.Snapshot(assignments = emptySet())
        val cur = ChangeDetector.Snapshot(assignments = ChangeDetector.assignmentSnapshot(listOf(a)))
        val events = ChangeDetector.diffAll(base, cur, assignments = listOf(a))
        assertEquals(1, events.size)
        assertEquals(ChangeKind.ASSIGNMENT, events[0].kind)
        assertTrue(events[0].route.startsWith("assignment:"))
        assertTrue(events[0].id.startsWith("assignment|"))

        val g = Grade(name = "编译原理", term = "2025-2026-1", score = "92", credit = "3")
        val gBase = ChangeDetector.Snapshot(grades = emptySet())
        val gCur = ChangeDetector.Snapshot(grades = ChangeDetector.gradeSnapshot(listOf(g)))
        val graded = ChangeDetector.diffAll(gBase, gCur, grades = listOf(g))
        assertEquals(1, graded.size)
        assertTrue(graded[0].body.contains("92"))
        assertEquals("grades", graded[0].route)
    }

    @Test
    fun twoCoursesSameNameDifferentSlotsDoNotCollide() {
        val base = ChangeDetector.Snapshot(courses = ChangeDetector.courseSnapshot(listOf(course("体育", 1, 1))))
        val cur = ChangeDetector.Snapshot(
            courses = ChangeDetector.courseSnapshot(listOf(course("体育", 1, 1), course("体育", 3, 5))),
        )
        val events = ChangeDetector.diffAll(base, cur)
        assertEquals(1, events.size)
        assertEquals("新增课程", events[0].title)
    }
}

/** 自适应同步与失败退避。 */
class SyncPolicyTest {

    private fun env(
        hour: Int = 12,
        foreground: Boolean = false,
        screenOn: Boolean = true,
        batteryLow: Boolean = false,
        powerSave: Boolean = false,
        deadline: Long? = null,
    ) = SyncEnvironment(hour, screenOn, foreground, batteryLow, powerSave, false, deadline)

    @Test
    fun nightStretchesTheInterval() {
        val base = SyncPolicy.intervalMinutes(60, env(hour = 2))
        assertTrue("夜间应放宽，实际 $base", base >= 120)
        assertEquals(60, SyncPolicy.intervalMinutes(60, env(hour = 12)))
    }

    @Test
    fun lowBatteryOrPowerSaveSlowsDown() {
        assertEquals(180, SyncPolicy.intervalMinutes(60, env(batteryLow = true)))
        assertEquals(180, SyncPolicy.intervalMinutes(60, env(powerSave = true)))
        assertTrue(SyncPolicy.intervalMinutes(60, env(hour = 2, batteryLow = true)) >= 180)
    }

    @Test
    fun foregroundAndNearDeadlineSpeedUp() {
        assertEquals(30, SyncPolicy.intervalMinutes(60, env(foreground = true)))
        // 一小时内截止：即使基准是 4 小时也要加密到 15 分钟（JobScheduler 下限）
        assertEquals(15, SyncPolicy.intervalMinutes(240, env(deadline = 25)))
        assertEquals(15, SyncPolicy.intervalMinutes(240, env(deadline = 150)))
        assertEquals(30, SyncPolicy.intervalMinutes(240, env(deadline = 600)))
        assertEquals(240, SyncPolicy.intervalMinutes(240, env(deadline = null)))
    }

    @Test
    fun intervalIsAlwaysWithinSchedulerBounds() {
        assertTrue(SyncPolicy.intervalMinutes(1, env(foreground = true)) >= SyncPolicy.MIN_MINUTES)
        assertTrue(SyncPolicy.intervalMinutes(1440, env(hour = 2, batteryLow = true, screenOn = false)) <= SyncPolicy.MAX_MINUTES)
    }

    @Test
    fun consecutiveFailuresBackOffExponentially() {
        assertEquals(2, SyncPolicy.backoffFactor(1))
        assertEquals(4, SyncPolicy.backoffFactor(2))
        assertEquals(32, SyncPolicy.backoffFactor(5))
        // 再多失败也不会无限放大
        assertEquals(32, SyncPolicy.backoffFactor(9))
        assertEquals(120, SyncPolicy.intervalMinutes(60, env(), failures = 1))
        assertEquals(240, SyncPolicy.intervalMinutes(60, env(), failures = 2))
        assertEquals(60, SyncPolicy.intervalMinutes(60, env(), failures = 0))
    }

    @Test
    fun retryDelayGrowsAndIsCapped() {
        assertEquals(0L, SyncPolicy.retryDelayMs(0))
        assertEquals(60_000L, SyncPolicy.retryDelayMs(1))
        assertEquals(120_000L, SyncPolicy.retryDelayMs(2))
        assertEquals(240_000L, SyncPolicy.retryDelayMs(3))
        assertEquals(6 * 60 * 60_000L, SyncPolicy.retryDelayMs(30))
    }

    @Test
    fun expiredLoginIsSkippedInsteadOfRetriedWithDeadCredentials() {
        val now = 1_766_000_000_000L
        // 登录过期且刚刚才试过：不要拿失效凭据反复请求
        assertTrue(SyncPolicy.shouldSkip(0, SyncHealthStatus.EXPIRED, now - 60_000L, now))
        // 超过两小时允许再试一次（用户可能已经在别处重新登录）
        assertTrue(!SyncPolicy.shouldSkip(0, SyncHealthStatus.EXPIRED, now - 3 * 60 * 60_000L, now))
        // 正常状态不受影响
        assertTrue(!SyncPolicy.shouldSkip(0, SyncHealthStatus.OK, now - 60_000L, now))
        // 普通失败按退避时间判断
        assertTrue(SyncPolicy.shouldSkip(3, SyncHealthStatus.FAILED, now - 60_000L, now))
        assertTrue(!SyncPolicy.shouldSkip(3, SyncHealthStatus.FAILED, now - 10 * 60_000L, now))
    }

    @Test
    fun backoffHintIsHumanReadable() {
        val now = 1_766_000_000_000L
        assertEquals("", SyncPolicy.backoffHint(0, now, now))
        val hint = SyncPolicy.backoffHint(2, now - 30_000L, now)
        assertTrue(hint.contains("连续失败 2 次"))
        assertTrue(hint.contains("分钟"))
    }
}
