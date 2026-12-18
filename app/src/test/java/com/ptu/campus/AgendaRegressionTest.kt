package com.ptu.campus

import com.ptu.campus.data.*
import com.ptu.campus.net.AnnouncementChecker
import com.ptu.campus.ui.*
import com.ptu.campus.ui.screens.agendaFor
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class AgendaRegressionTest {
    private val date = LocalDateTime.of(2026, 8, 31, 8, 30)
    private val odd = Course("1", "数学", weekday = 1, startPeriod = 1, endPeriod = 1, parity = "ODD")
    private val data = AppData(semesterStart = "2026-08-31", totalWeeks = 4, courses = listOf(odd))

    @Test fun courseTimeBoundaries() {
        assertEquals("下一节", agendaFor(data, date.minusSeconds(1)).heading)
        assertEquals("正在上课", agendaFor(data, date).heading)
        assertEquals(odd, agendaFor(data, date.plusMinutes(44)).highlight)
        assertNull(agendaFor(data, date.plusMinutes(45)).highlight)
    }

    @Test fun weekAndSemesterBoundaries() {
        assertNull(agendaFor(data, date.minusWeeks(1)).highlight)
        assertNull(agendaFor(data, date.plusWeeks(1)).highlight)
        assertEquals(odd, agendaFor(data, date.plusWeeks(2)).highlight)
        assertNull(agendaFor(data, date.plusWeeks(4)).highlight)
        val even = odd.copy(parity = "EVEN")
        assertEquals(even, agendaFor(data.copy(courses = listOf(even)), date.plusWeeks(1)).highlight)
    }

    @Test fun unknownAndEmptyDiffer() {
        val empty = agendaFor(AppData(), date)
        assertTrue(empty.importNeeded)
        assertEquals("尚未同步", empty.work)
        assertEquals("尚未同步", empty.exam)
        assertEquals("暂无未交作业", agendaFor(data.copy(cxLastSync = 1L), date).work)
    }

    @Test fun parcelsHaveDisjointCounts() {
        val items = listOf("PICKUP","TRANSIT","DELIVERING","PROBLEM","SIGNED").map {
            Parcel(it, "", "", "", it, "")
        }
        assertEquals("1 件待取 · 2 件在途 · 1 件异常", agendaFor(data.copy(parcels = items), date).parcels)
    }

    @Test fun examDatesAreValidated() {
        val e = Exam("1", "英语", "2026-08-31", "08:30", "09:30", "教学楼")
        val exams = data.copy(exams = listOf(e.copy(date = "bad"), e))
        assertEquals("英语 · 进行中", agendaFor(exams, date).exam)
        assertEquals("暂无待考科目", agendaFor(exams, date.plusHours(1)).exam)
    }

    @Test fun waitForAnnouncementEvenWhenUpdateIsReady() {
        assertNull(nextRemoteDialog(false, false, true, true))
        assertEquals(RemoteDialogKind.UPDATE, nextRemoteDialog(false, false, true, false))
        assertEquals(RemoteDialogKind.ANNOUNCEMENT, nextRemoteDialog(false,true,true,true))
    }

    @Test fun acknowledgeAndReopen() {
        val ann = AnnouncementChecker.Announcement(8, "通知", "内容", true, true)
        assertTrue(AnnouncementChecker.decide(ann, 7, false) is AnnouncementChecker.Result.Show)
        assertEquals(AnnouncementChecker.Result.None, AnnouncementChecker.decide(ann, 8, false))
        assertTrue(AnnouncementChecker.decide(ann, 8, true) is AnnouncementChecker.Result.Show)
        assertEquals(AnnouncementChecker.Result.None, AnnouncementChecker.decide(ann.copy(enabled = false), 7, true))
    }

    @Test fun eachStyleHasBothModes() {
        // v1.4：两套旧皮肤保留，另增奶油手账（mochi）与朱砂丹青（crane），共 4 套。
        assertEquals(listOf("sky", "campus", "mochi", "crane"), UI_STYLES.map { it.id })
        assertEquals(UI_STYLES.size, UI_STYLES.map { it.id }.distinct().size)
        for (style in UI_STYLES) for (dark in listOf(false, true)) {
            val p = paletteFor(style.id, dark)
            assertEquals(style.id, p.styleId)
            assertEquals(dark, p.dark)
            assertNotEquals(p.text, p.bg)
        }
        assertEquals("campus", normalizedStyleId("sakura"))
        assertEquals("campus", normalizedStyleId("ink"))
        assertEquals("sky", normalizedStyleId("mono"))
    }
}
