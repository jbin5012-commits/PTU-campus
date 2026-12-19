package com.ptu.campus

import com.ptu.campus.data.ClassroomData
import com.ptu.campus.data.Course
import com.ptu.campus.data.WebLoginKind
import com.ptu.campus.util.ExamImporter
import com.ptu.campus.util.TimetableImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM 单元测试：覆盖课表占用推算、考试导入解析、课表 JSON 解析与登录入口枚举。
 * 运行：gradlew.bat :app:testDebugUnitTest --console=plain --offline
 */
class CoreLogicTest {

    private fun course(
        id: String = "c1",
        name: String = "高等数学（上）",
        room: String = "紫霄东区3-A203",
        weekday: Int = 1,
        start: Int = 1,
        end: Int = 2,
        weekStart: Int = 1,
        weekEnd: Int = 16,
        parity: String = "ALL",
    ) = Course(id, name, "黄老师", room, weekday, start, end, weekStart, weekEnd, parity, "手动添加", 0)

    // ---------- ClassroomData：按课表实时推算 ----------

    @Test
    fun timetable_occupies_matching_room_and_periods() {
        val rooms = ClassroomData.buildingsIn(ClassroomData.CAMPUS_ZIXIAO).flatMap { it.rooms }
        assertTrue("紫霄校区应有教室", rooms.isNotEmpty())
        // 从配置里取一间真实存在的教室，避免测试与教室命名耦合
        val target = rooms.first()
        val building = ClassroomData.buildingsIn(ClassroomData.CAMPUS_ZIXIAO).first { target in it.rooms }

        val c = course(room = target, weekday = 3, start = 3, end = 4)
        val mask = ClassroomData.occupiedMaskFromTimetable(listOf(c), target, weekday = 3, week = 5)
        assertEquals((1 shl 2) or (1 shl 3), mask)
        // 不同星期不占用
        assertEquals(0, ClassroomData.occupiedMaskFromTimetable(listOf(c), target, weekday = 4, week = 5))
        // 单周课在双周不占用
        val odd = course(id = "c2", room = target, weekday = 3, start = 1, end = 2, parity = "ODD")
        assertEquals(0, ClassroomData.occupiedMaskFromTimetable(listOf(odd), target, weekday = 3, week = 6))
        assertEquals(3, ClassroomData.occupiedMaskFromTimetable(listOf(odd), target, weekday = 3, week = 5))
        // 非本楼栋教室不占用
        val other = rooms.firstOrNull { it != target } ?: return
        assertEquals(0, ClassroomData.occupiedMaskFromTimetable(listOf(c), other, weekday = 3, week = 5))

        val free = ClassroomData.roomsFor(
            ClassroomData.CAMPUS_ZIXIAO, building.id, "全部类别", weekday = 3, periods = setOf(3, 4), week = 5,
        )
        val freeAfter = ClassroomData.roomsFor(
            ClassroomData.CAMPUS_ZIXIAO, building.id, "全部类别", weekday = 3, periods = setOf(3, 4), week = 5,
            courses = listOf(c),
        )
        assertEquals(free.size - 1, freeAfter.size)
        assertFalse(freeAfter.any { it.name == target })
        assertTrue(freeAfter.all { it.buildingId == building.id })
    }

    @Test
    fun override_wins_over_timetable() {
        val target = ClassroomData.buildingsIn(ClassroomData.CAMPUS_ZIXIAO).first().rooms.first()
        val building = ClassroomData.buildingsIn(ClassroomData.CAMPUS_ZIXIAO).first()
        val c = course(room = target, weekday = 1, start = 1, end = 2)
        val key = "${building.id}|$target|1|1"
        // 覆盖为 0：即使课表有课也判空闲
        val m = ClassroomData.occupiedMask(listOf(c), building.id, target, 1, 1, mapOf(key to "0"))
        assertEquals(0, m)
        // 无覆盖：按课表
        assertEquals(3, ClassroomData.occupiedMask(listOf(c), building.id, target, 1, 1, emptyMap()))
    }

    @Test
    fun match_stats_counts_recognized_courses() {
        val target = ClassroomData.buildingsIn(ClassroomData.CAMPUS_ZIXIAO).first().rooms.first()
        val hit = course(id = "h", room = target)
        val miss = course(id = "m", room = "不存在的教室XYZ")
        val (hits, _) = ClassroomData.matchStats(ClassroomData.CAMPUS_ZIXIAO, listOf(hit, miss))
        assertEquals(1, hits)
    }

    // ---------- ExamImporter ----------

    @Test
    fun exam_json_parses_and_defaults_end_time() {
        val text = """[{"name":"数据结构","date":"2026-01-08","start":"09:00","room":"紫霄东区3-A203","seat":"12","method":"闭卷","teacher":"林老师"}]"""
        val r = ExamImporter.parse(text)
        assertTrue(r.errors.toString(), r.errors.isEmpty())
        assertEquals(1, r.exams.size)
        val e = r.exams.single()
        assertEquals("数据结构", e.name)
        assertEquals("2026-01-08", e.date)
        assertEquals("09:00", e.start)
        assertEquals("11:00", e.end)
        assertEquals("紫霄东区3-A203", e.room)
        assertEquals("12", e.seat)
    }

    @Test
    fun exam_csv_parses_chinese_headers() {
        val text = "课程,日期,开始,结束,考场,座位\n大学英语,2026/1/9,14:30,16:30,西区5-201,08\n"
        val r = ExamImporter.parse(text)
        assertTrue(r.errors.toString(), r.errors.isEmpty())
        val e = r.exams.single()
        assertEquals("大学英语", e.name)
        assertEquals("2026-01-09", e.date)
        assertEquals("14:30", e.start)
        assertEquals("16:30", e.end)
        assertEquals("西区5-201", e.room)
    }

    // ---------- TimetableImporter ----------

    @Test
    fun timetable_json_parses_week_range_and_parity() {
        val text = """[{"name":"操作系统","weekday":"周三","start":3,"end":4,"weeks":"1-15(单)","room":"东1-101","teacher":"陈老师"}]"""
        val r = TimetableImporter.parse(text, "测试")
        assertTrue(r.errors.toString(), r.errors.isEmpty())
        val c = r.courses.single()
        assertEquals("操作系统", c.name)
        assertEquals(3, c.weekday)
        assertEquals(3, c.startPeriod)
        assertEquals(4, c.endPeriod)
        assertEquals(1, c.weekStart)
        assertEquals(15, c.weekEnd)
        assertEquals("ODD", c.parity)
        assertTrue(c.activeInWeek(1))
        assertFalse(c.activeInWeek(2))
    }

    // ---------- 登录入口枚举 ----------

    @Test
    fun web_login_kinds_are_complete() {
        val kinds = WebLoginKind.entries.map { it.name }.toSet()
        assertEquals(setOf("CHAOXING", "JIAOWU", "WANXIAO", "PORTAL", "ZHIHUISHU"), kinds)
    }
}
