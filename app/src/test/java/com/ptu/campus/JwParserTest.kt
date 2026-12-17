package com.ptu.campus

import com.ptu.campus.net.JwParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 正方教务响应解析单测。样例结构取自 2026-12-17 对莆田学院线上教务的真实响应字段。
 */
class JwParserTest {

    @Test
    fun `course with continuous weeks and periods`() {
        val json = """
            {"kbList":[
              {"kcmc":"高等数学(一)","xm":"张三","cdmc":"西1楼523","xqmc":"紫霄校区","xqj":"1","jcs":"3-4","zcd":"3-18周","kch":"MATH101","xf":"4.0","khfsmc":"考试"},
              {"kcmc":"大学英语","xm":"李四","cdmc":"东2楼201","xqmc":"紫霄校区","xqj":"3","jcs":"1-2","zcd":"1-16周","kch":"ENG101","xf":"2.0","khfsmc":"考试"}
            ]}
        """.trimIndent()
        val r = JwParser.parseCourses(json)
        assertEquals(0, r.dropped)
        assertEquals(2, r.rows.size)
        val a = r.rows[0]
        assertEquals("高等数学(一)", a.name); assertEquals("张三", a.teacher); assertEquals("西1楼523", a.room)
        assertEquals(1, a.weekday); assertEquals(3, a.startPeriod); assertEquals(4, a.endPeriod)
        assertEquals(3, a.weekStart); assertEquals(18, a.weekEnd); assertEquals("ALL", a.parity)
        assertEquals("MATH101", a.courseCode); assertEquals("4.0", a.credit)
        val b = r.rows[1]
        assertEquals(3, b.weekday); assertEquals(1, b.startPeriod); assertEquals(2, b.endPeriod)
    }

    @Test
    fun `scattered weeks split into contiguous ALL ranges`() {
        val weeks = JwParser.parseWeeks("2-7周,12-13周,16-17周")
        assertEquals(listOf(2, 3, 4, 5, 6, 7, 12, 13, 16, 17), weeks)
        val pieces = JwParser.splitWeeks(weeks)
        assertEquals(listOf(2..7 to "ALL", 12..13 to "ALL", 16..17 to "ALL"), pieces)
    }

    @Test
    fun `odd and even parity`() {
        val odd = JwParser.parseWeeks("1-15周(单)")
        assertEquals(listOf(1, 3, 5, 7, 9, 11, 13, 15), odd)
        assertEquals(listOf(1..15 to "ODD"), JwParser.splitWeeks(odd))
        val even = JwParser.parseWeeks("2-16周(双)")
        assertEquals(listOf(2..16 to "EVEN"), JwParser.splitWeeks(even))
        // 步长 2 但起点为偶 → EVEN；步长 1 → ALL
        assertEquals(listOf(2..10 to "EVEN"), JwParser.splitWeeks(listOf(2, 4, 6, 8, 10)))
        assertEquals(listOf(1..4 to "ALL"), JwParser.splitWeeks(listOf(1, 2, 3, 4)))
        assertEquals(listOf(5..5 to "ALL"), JwParser.splitWeeks(listOf(5)))
    }

    @Test
    fun `course with scattered weeks becomes several rows`() {
        val json = """{"kbList":[{"kcmc":"形势与政策","xm":"王五","cdmc":"东1楼101","xqmc":"紫霄校区","xqj":"5","jcs":"9-10","zcd":"2-3周,7周,12-13周"}]}"""
        val r = JwParser.parseCourses(json)
        assertEquals(0, r.dropped)
        // 2-3 连续、7 单点、12-13 连续 → 3 段；单点 7 无法用「步长 2 的奇偶」表达，会作为 ALL 1..1
        assertTrue(r.rows.isNotEmpty())
        val covered = r.rows.flatMap { (it.weekStart..it.weekEnd).toList() }.toSet()
        assertEquals(setOf(2, 3, 7, 12, 13), covered)
    }

    @Test
    fun `empty or malformed json yields empty`() {
        assertEquals(0, JwParser.parseCourses("").rows.size)
        assertEquals(0, JwParser.parseCourses("<html>login</html>").rows.size)
        assertEquals(0, JwParser.parseCourses("{}").rows.size)
        assertEquals(0, JwParser.parsePractice("{}").size)
        assertEquals(0, JwParser.parseExams("{}").size)
        assertEquals(0, JwParser.parseRooms("{}").size)
    }

    @Test
    fun `practice courses parsed from sjkList`() {
        val json = """{"kbList":[],"sjkList":[{"kcmc":"军事技能训练","jsxm":"教官队","qsjsz":"16周","xqmc":"紫霄校区","xf":"2.0","kclb":"实践"}]}"""
        val p = JwParser.parsePractice(json)
        assertEquals(1, p.size)
        assertEquals("军事技能训练", p[0].name); assertEquals("教官队", p[0].teacher)
        assertEquals("16周", p[0].weeks); assertEquals("实践", p[0].category)
    }

    @Test
    fun `exams parsed with time range room seat and teachers`() {
        val json = """
            {"items":[
              {"kcmc":"毛泽东思想和中国特色社会主义理论体系概论","kssj":"2026-11-11(19:00-21:00)","cdmc":"西1楼523","cdxqmc":"紫霄校区","zwh":"21","ksmc":"紫霄校区-期中考试（专业课）","jsxx":"PTU000371/李文芳;PTU202554/翁朝阳","xf":"3.0","kch":"POL101","xqmc":"紫霄校区"}
            ]}
        """.trimIndent()
        val r = JwParser.parseExams(json)
        assertEquals(1, r.size)
        val e = r[0]
        assertEquals("2026-11-11", e.date); assertEquals("19:00", e.start); assertEquals("21:00", e.end)
        assertEquals("西1楼523", e.room); assertEquals("21", e.seat)
        assertEquals("紫霄校区", e.campus)
        assertEquals("李文芳,翁朝阳", e.teacher)
        assertEquals("POL101", e.courseCode)
    }

    @Test
    fun `exam with missing time range defaults start to midnight`() {
        val json = """{"items":[{"kcmc":"体育","kssj":"2026-12-20","cdmc":"田径场","zwh":"","jsxx":"","cdxqmc":""}]}"""
        val r = JwParser.parseExams(json)
        assertEquals(1, r.size)
        assertEquals("2026-12-20", r[0].date); assertEquals("00:00", r[0].start)
        assertEquals("", r[0].teacher)
    }

    @Test
    fun `rooms parsed with building and seats`() {
        val json = """
            {"items":[
              {"cdmc":"西1楼523","jxlmc":"西1楼","cdlbmc":"多媒体教室","zws":"80","xqmc":"紫霄校区","cdbh":"W1-523"},
              {"cdmc":"东2楼201","lh":"东2楼","cdlbmc":"普通教室","zws":"60","xqmc":"紫霄校区","cdbh":"E2-201"}
            ]}
        """.trimIndent()
        val r = JwParser.parseRooms(json)
        assertEquals(2, r.size)
        assertEquals("西1楼523", r[0].name); assertEquals("西1楼", r[0].building)
        assertEquals("多媒体教室", r[0].category); assertEquals(80, r[0].seats)
        assertEquals("东2楼", r[1].building)
    }

    @Test
    fun `bitmasks for week and period`() {
        assertEquals(1L, JwParser.weekMask(1))
        assertEquals(1L shl 2, JwParser.weekMask(3))
        assertEquals(0L, JwParser.weekMask(31))
        // 第 1、2 节 → bit0 | bit1
        assertEquals(3L, JwParser.periodMask(listOf(1, 2)))
        // 第 5 节 → bit4
        assertEquals(16L, JwParser.periodMask(listOf(5)))
        assertEquals(0L, JwParser.periodMask(listOf(11)))
    }

    @Test
    fun `term options cover current academic year`() {
        // 2026-12-17 → 8 月后 → startYear 2026：第一项 2026/3
        val cal = java.util.Calendar.getInstance()
        cal.set(2026, java.util.Calendar.DECEMBER, 17)
        val opts = JwParser.termOptions(cal.timeInMillis)
        assertEquals("2026", opts[0].first); assertEquals("3", opts[0].second)
        assertTrue(opts[0].third.contains("2026-2027"))
        assertEquals("2026", opts[1].first); assertEquals("12", opts[1].second)
    }

    @Test
    fun `periods and time normalization helpers`() {
        assertEquals(3 to 4, JwParser.parsePeriods("3-4"))
        assertEquals(3 to 4, JwParser.parsePeriods("3-4节"))
        assertEquals(5 to 5, JwParser.parsePeriods("5"))
        assertEquals(1 to 10, JwParser.parsePeriods("0-99"))
        assertEquals("19:00", JwParser.normalizeTime("19:00"))
        assertEquals("09:05", JwParser.normalizeTime("9:05"))
        assertEquals("", JwParser.normalizeTime("xx"))
        assertEquals("2026-11-11", JwParser.normalizeDate("2026-11-11"))
        assertEquals("2026-01-02", JwParser.normalizeDate("2026年1月2日"))
        assertEquals("21:00", JwParser.endPlusHours("19:00", 2))
    }
}
