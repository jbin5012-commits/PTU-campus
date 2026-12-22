package com.ptu.campus

import com.ptu.campus.data.AppData
import com.ptu.campus.data.Codec
import com.ptu.campus.data.Course
import com.ptu.campus.ui.v2.V2Logic
import com.ptu.campus.util.TimeUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime

/** 课表节次时间：自定义表的对齐、编辑顺延、持久化与 V2 今日课程判定。 */
class PeriodTimesTest {
    private val defaultRows = TimeUtils.PERIOD_TIMES.map { (s, e) -> s to e }

    // ---------- 生效节次表 ----------

    @Test
    fun noCustomTimesFallsBackToDefaults() {
        assertEquals(TimeUtils.PERIOD_TIMES, TimeUtils.periodTable(null))
        assertEquals(TimeUtils.PERIOD_TIMES, TimeUtils.periodTable(AppData()))
        assertEquals(10, TimeUtils.periodCount(AppData()))
        assertEquals("08:30–09:15", TimeUtils.periodTime(1, AppData()))
        assertEquals(LocalTime.of(8, 30), TimeUtils.periodStart(1, AppData()))
        assertEquals(LocalTime.of(9, 15), TimeUtils.periodEnd(1, AppData()))
    }

    @Test
    fun customTimesOverrideByIndexAndShortListFallsBackToDefaults() {
        val data = AppData(periodTimes = listOf("08:00-08:45", "08:50-09:35"))
        val table = TimeUtils.periodTable(data)
        assertEquals(10, table.size)
        assertEquals("08:00" to "08:45", table[0])
        assertEquals("08:50" to "09:35", table[1])
        assertEquals(TimeUtils.PERIOD_TIMES[2], table[2])
        assertEquals(TimeUtils.PERIOD_TIMES[9], table[9])
        assertEquals("08:00", TimeUtils.periodStart(1, data).toString())
        assertEquals("09:35", TimeUtils.periodEnd(2, data).toString())
    }

    @Test
    fun blankOrInvalidEntryFallsBackAtItsOwnIndexWithoutShiftingLaterPeriods() {
        val data = AppData(periodTimes = listOf("08:00-08:45", "", "not-a-time", "11:00-11:45"))
        val table = TimeUtils.periodTable(data)
        assertEquals("08:00" to "08:45", table[0])
        assertEquals(TimeUtils.PERIOD_TIMES[1], table[1])
        assertEquals(TimeUtils.PERIOD_TIMES[2], table[2])
        assertEquals("11:00" to "11:45", table[3])
        assertEquals(10, table.size)
        // 全是坏值：整表回落默认。
        assertEquals(TimeUtils.PERIOD_TIMES, TimeUtils.periodTable(AppData(periodTimes = listOf("", "bad"))))
    }

    @Test
    fun extraPeriodsBeyondTenAreKept() {
        val eleven = TimeUtils.PERIOD_TIMES.map { (s, e) -> "$s-$e" } + "21:10-21:55"
        val table = TimeUtils.periodTable(AppData(periodTimes = eleven))
        assertEquals(11, table.size)
        assertEquals("21:10" to "21:55", table[10])
        assertEquals("21:10–21:55", TimeUtils.periodTime(11, AppData(periodTimes = eleven)))
    }

    @Test
    fun decodeRejectsMalformedAndReversedRanges() {
        assertEquals("08:30" to "09:15", TimeUtils.decodePeriod(" 08:30-09:15 "))
        assertNull(TimeUtils.decodePeriod("09:15-08:30"))
        assertNull(TimeUtils.decodePeriod("09:15-09:15"))
        assertNull(TimeUtils.decodePeriod("8:30-9:15"))
        assertNull(TimeUtils.decodePeriod("08:30"))
        assertNull(TimeUtils.decodePeriod(""))
        assertEquals("10:00", TimeUtils.formatHm(600))
        assertEquals(600, TimeUtils.minutesOf("10:00"))
        assertNull(TimeUtils.minutesOf("24:00"))
        assertNull(TimeUtils.minutesOf("12:60"))
    }

    @Test
    fun periodStringsRoundTripThroughEncodeDecode() {
        val data = AppData(periodTimes = listOf("08:00-08:45", "08:50-09:35"))
        val strings = TimeUtils.periodStrings(data)
        assertEquals(10, strings.size)
        assertEquals("08:00-08:45", strings[0])
        assertEquals("08:50-09:35", strings[1])
        assertTrue(strings.all { TimeUtils.decodePeriod(it) != null })
    }

    // ---------- 编辑开始时间：时长不变，后续整体顺延 ----------

    @Test
    fun movingStartEarlierKeepsDurationAndShiftsLaterPeriods() {
        val next = TimeUtils.editPeriodStart(defaultRows, 0, "08:00")
        assertNotNull(next)
        next!!
        assertEquals("08:00" to "08:45", next[0])
        assertEquals("08:50" to "09:35", next[1])
        assertEquals("09:55" to "10:40", next[2])
        assertEquals("10:45" to "11:30", next[3])
        assertEquals("14:00" to "14:45", next[4])
        assertEquals("19:50" to "20:35", next[9])
        assertEquals(defaultRows, TimeUtils.PERIOD_TIMES) // 不改默认常量
    }

    @Test
    fun movingStartPastOldEndIsAcceptedAndPreservesDuration() {
        // 旧实现拿新开始和旧结束 09:15 比较，把 10:00 这种合法后移误判成倒挂。
        val next = TimeUtils.editPeriodStart(defaultRows, 0, "10:00")
        assertNotNull(next)
        next!!
        assertEquals("10:00" to "10:45", next[0])
        assertEquals("10:50" to "11:35", next[1])
        assertEquals("11:55" to "12:40", next[2])
        assertEquals("12:45" to "13:30", next[3])
        assertEquals("16:00" to "16:45", next[4])
        assertEquals(10, next.size)
        assertTrue(TimeUtils.validPeriodRows(next))
    }

    @Test
    fun editingMiddlePeriodOnlyMovesItAndFollowingPeriods() {
        val next = TimeUtils.editPeriodStart(defaultRows, 2, "10:40") // 第 3 节 10:25 -> 10:40，+15
        assertNotNull(next)
        next!!
        assertEquals(defaultRows[0], next[0])
        assertEquals(defaultRows[1], next[1])
        assertEquals("10:40" to "11:25", next[2])
        assertEquals("11:30" to "12:15", next[3])
        assertEquals("14:45" to "15:30", next[4])
        assertEquals("20:35" to "21:20", next[9])
    }

    @Test
    fun movingStartLaterKeepsEveryDuration() {
        val next = TimeUtils.editPeriodStart(defaultRows, 5, "16:00")!!
        assertEquals("16:00" to "16:45", next[5])
        for (i in 0 until 10) {
            val (os, oe) = defaultRows[i]
            val (ns, ne) = next[i]
            val oldLen = TimeUtils.minutesOf(oe)!! - TimeUtils.minutesOf(os)!!
            val newLen = TimeUtils.minutesOf(ne)!! - TimeUtils.minutesOf(ns)!!
            assertEquals(oldLen, newLen)
        }
        assertTrue(TimeUtils.validPeriodRows(next))
    }

    @Test
    fun invalidStartEditsReturnNull() {
        assertNull(TimeUtils.editPeriodStart(defaultRows, 0, "08:"))   // 还没输完
        assertNull(TimeUtils.editPeriodStart(defaultRows, 0, "8:00"))
        assertNull(TimeUtils.editPeriodStart(defaultRows, 0, "24:00"))
        assertNull(TimeUtils.editPeriodStart(defaultRows, 0, "23:30")) // 后续顺延越过 24:00
        assertNull(TimeUtils.editPeriodStart(defaultRows, -1, "08:00"))
        assertNull(TimeUtils.editPeriodStart(defaultRows, 10, "08:00"))
    }

    @Test
    fun movingFirstStartToMidnightIsStillAllowedWhenAllRowsStayInsideDay() {
        val next = TimeUtils.editPeriodStart(defaultRows, 0, "00:00")!!
        assertEquals("00:00" to "00:45", next[0])
        assertEquals("00:50" to "01:35", next[1])
        assertEquals("06:00" to "06:45", next[4])
        assertTrue(TimeUtils.validPeriodRows(next))
    }

    // ---------- 编辑结束时间：只改本节时长，后续按结束位移顺延 ----------

    @Test
    fun movingEndLaterExtendsThisPeriodAndShiftsFollowing() {
        val next = TimeUtils.editPeriodEnd(defaultRows, 0, "10:45") // +90
        assertNotNull(next)
        next!!
        assertEquals("08:30" to "10:45", next[0])
        assertEquals("10:50" to "11:35", next[1])
        assertEquals("16:00" to "16:45", next[4])
        assertTrue(TimeUtils.validPeriodRows(next))
    }

    @Test
    fun movingEndEarlierShortensThisPeriodAndShiftsFollowing() {
        val next = TimeUtils.editPeriodEnd(defaultRows, 0, "09:00") // -15
        assertNotNull(next)
        next!!
        assertEquals("08:30" to "09:00", next[0])
        assertEquals("09:05" to "09:50", next[1])
        assertEquals("14:15" to "15:00", next[4])
        assertEquals("20:05" to "20:50", next[9])
        assertTrue(TimeUtils.validPeriodRows(next))
    }

    @Test
    fun endEditDoesNotHaveToKeepOldDuration() {
        val next = TimeUtils.editPeriodEnd(defaultRows, 1, "10:20")!! // 第 2 节 09:20-10:05 改为 09:20-10:20，+15
        assertEquals("09:20" to "10:20", next[1])
        assertEquals(defaultRows[0], next[0])
        assertEquals("10:40" to "11:25", next[2])
    }

    @Test
    fun invalidEndEditsReturnNull() {
        assertNull(TimeUtils.editPeriodEnd(defaultRows, 0, "08:30")) // 等于开始
        assertNull(TimeUtils.editPeriodEnd(defaultRows, 0, "08:00")) // 早于开始
        assertNull(TimeUtils.editPeriodEnd(defaultRows, 0, "09:"))
        assertNull(TimeUtils.editPeriodEnd(defaultRows, 0, "23:59")) // 后续越过 24:00
        assertNull(TimeUtils.editPeriodEnd(defaultRows, 3, "11:10")) // 第 4 节 11:15 开始，结束不能早于开始
        assertNull(TimeUtils.editPeriodEnd(defaultRows, -1, "10:00"))
        assertNull(TimeUtils.editPeriodEnd(defaultRows, 10, "10:00"))
    }

    @Test
    fun endEditCannotOverlapNextPeriod() {
        val rows = listOf("08:30" to "09:15", "09:20" to "10:05")
        // 第 1 节结束延到 09:22：本节 08:30-09:22，第 2 节顺延 +7 => 09:27-10:12，合法。
        assertEquals(listOf("08:30" to "09:22", "09:27" to "10:12"), TimeUtils.editPeriodEnd(rows, 0, "09:22"))
        // 已损坏的旧数据（两节重叠）不能靠编辑保存继续保留重叠。
        val broken = listOf("08:30" to "09:25", "09:20" to "10:05")
        assertNull(TimeUtils.editPeriodEnd(broken, 0, "09:24")) // 顺延后仍与第 2 节重叠，拒绝
        assertFalse(TimeUtils.validPeriodRows(broken))
    }

    @Test
    fun sequentialStartThenEndMatchesSingleEndEdit() {
        // 先把第 1 节开始改到 10:00（10:00-10:45），再把结束改到 11:00（+15）：后续只应再顺延 15 分钟。
        val movedStart = TimeUtils.editPeriodStart(defaultRows, 0, "10:00")!!
        val extended = TimeUtils.editPeriodEnd(movedStart, 0, "11:00")!!
        assertEquals("10:00" to "11:00", extended[0])
        assertEquals("11:05" to "11:50", extended[1])
        assertEquals("12:10" to "12:55", extended[2])
        assertTrue(TimeUtils.validPeriodRows(extended))
    }

    // ---------- 直接设置一节的纯逻辑 ----------

    @Test
    fun applyPeriodEditSetsWholeRowAndShiftsFollowingRows() {
        val rows = defaultRows.toMutableList()
        // 第 1 节 08:30-09:15 改为 10:00-11:00：开始 +90、结束 +105，后续按较大位移 +105 整体顺延。
        assertTrue(TimeUtils.applyPeriodEdit(rows, 0, "10:00", "11:00"))
        assertEquals("10:00" to "11:00", rows[0])
        assertEquals("11:05" to "11:50", rows[1])
        assertEquals("12:10" to "12:55", rows[2])
        assertEquals("16:15" to "17:00", rows[4])
        assertTrue(TimeUtils.validPeriodRows(rows))

        // 只拉长本节（开始不变、结束 +90）：只改本节时长，后续整体顺延 90 分钟避免重叠。
        val extended = defaultRows.toMutableList()
        assertTrue(TimeUtils.applyPeriodEdit(extended, 0, "08:30", "10:45"))
        assertEquals("08:30" to "10:45", extended[0])
        assertEquals("10:50" to "11:35", extended[1])
        assertEquals("16:00" to "16:45", extended[4])
        assertTrue(TimeUtils.validPeriodRows(extended))
    }

    @Test
    fun applyPeriodEditRejectsBadInputWithoutTouchingRows() {
        val rows = defaultRows.toMutableList()
        assertFalse(TimeUtils.applyPeriodEdit(rows, 0, "10:00", "09:00"))
        assertFalse(TimeUtils.applyPeriodEdit(rows, 0, "10:00", "10:00"))
        assertFalse(TimeUtils.applyPeriodEdit(rows, 0, "23:00", "23:45")) // 后续越界
        assertFalse(TimeUtils.applyPeriodEdit(rows, 0, "bad", "11:00"))
        assertFalse(TimeUtils.applyPeriodEdit(rows, 99, "10:00", "11:00"))
        assertEquals(defaultRows, rows)
    }

    // ---------- 持久化与下游显示 ----------

    @Test
    fun periodTimesSurviveCodecRoundTrip() {
        val saved = TimeUtils.editPeriodStart(defaultRows, 0, "10:00")!!.map { (s, e) -> TimeUtils.encodePeriod(s, e) }
        val data = AppData(periodTimes = saved)
        val back = Codec.fromJson(Codec.toJson(data))
        assertEquals(saved, back.periodTimes)
        assertEquals("10:00" to "10:45", TimeUtils.periodTable(back)[0])
        assertEquals("10:50" to "11:35", TimeUtils.periodTable(back)[1])
    }

    @Test
    fun courseLabelFollowsCustomTimes() {
        val data = AppData(periodTimes = listOf("10:00-10:45", "10:50-11:35"))
        val course = Course(id = "c1", name = "测试课", weekday = 2, startPeriod = 1, endPeriod = 2)
        assertEquals("10:00-11:35", TimeUtils.courseTimeLabel(course, data))
        assertEquals("08:30-10:05", TimeUtils.courseTimeLabel(course, null))
        assertEquals("10:00–10:45", TimeUtils.periodTime(1, data))
    }

    @Test
    fun v2NextClassAndOngoingFollowCustomTimes() {
        val course = Course(id = "c1", name = "测试课", weekday = 2, startPeriod = 1, endPeriod = 2, weekStart = 1, weekEnd = 20)
        val base = AppData(semesterStart = "2026-12-21", totalWeeks = 20, courses = listOf(course))
        val custom = base.copy(periodTimes = listOf("10:00-10:45", "10:50-11:35"))

        // 默认时间 08:40 正在上第 1 节；改成 10:00 开始后，08:40 还没上课，下一节是今天 10:00。
        val before = LocalDateTime.of(2026, 12, 22, 8, 40)
        val defaultNext = V2Logic.nextClass(base, before)!!
        assertTrue(V2Logic.isOngoing(defaultNext, before))
        val customNext = V2Logic.nextClass(custom, before)!!
        assertEquals(LocalTime.of(10, 0), customNext.start)
        assertEquals(LocalTime.of(11, 35), customNext.end)
        assertFalse(V2Logic.isOngoing(customNext, before))

        // 10:10 按自定义时间正在上课；按默认时间早已下课，下一节应落到下一周的同一天。
        val during = LocalDateTime.of(2026, 12, 22, 10, 10)
        assertTrue(V2Logic.isOngoing(V2Logic.nextClass(custom, during)!!, during))
        assertFalse(V2Logic.isOngoing(V2Logic.nextClass(base, during)!!, during))
    }
}
