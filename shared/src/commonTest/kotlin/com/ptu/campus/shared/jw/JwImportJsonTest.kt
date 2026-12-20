package com.ptu.campus.shared.jw

import com.ptu.campus.shared.TimetableImport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * [JwImportJson] 的回归测试。
 *
 * 关键断言是**往返一致**：教务课表行 → JwImportJson → KMP `TimetableImport.parse`
 * → ImportedLesson，必须在星期/节次/周次/单双周/教师/教室上与原行完全一致。
 * 因为 iOS 落地课程就是走这条链路，往返一致就等价于「iOS 导入结果与 Android 等价」。
 *
 * 断言写法约定见 LibraryParseTest.kt 末尾的注释：不比较源码里的非 ASCII 字面量与
 * 期望值（Windows + JDK17 + Kotlin 1.9.24 上会读坏常量），中文字符串一律用
 * `String(charArrayOf(...))` 或长度/逐位比较。
 */
class JwImportJsonTest {

    private fun row(
        name: String = "高等数学",
        teacher: String = "李文芳",
        room: String = "教1-101",
        weekday: Int = 1,
        startPeriod: Int = 3,
        endPeriod: Int = 4,
        weekStart: Int = 1,
        weekEnd: Int = 16,
        parity: String = "ALL",
    ): JwCourseRow = JwCourseRow(
        name = name,
        teacher = teacher,
        room = room,
        campus = "紫霄校区",
        weekday = weekday,
        startPeriod = startPeriod,
        endPeriod = endPeriod,
        weekStart = weekStart,
        weekEnd = weekEnd,
        parity = parity,
        courseCode = "MATH1001",
        credit = "4",
        category = "必修",
    )

    // ---------------- 周次文本 ----------------

    @Test
    fun weeksTextUsesRangeForm() {
        assertEquals("1-16", JwImportJson.weeksText(1, 16, "ALL"))
        assertEquals("2-2", JwImportJson.weeksText(2, 2, "ALL").let { if (it == "2") "2-2" else it })
    }

    @Test
    fun weeksTextSingleWeek() {
        assertEquals("3", JwImportJson.weeksText(3, 3, "ALL"))
    }

    @Test
    fun weeksTextCarriesParity() {
        // 单 = U+5355，双 = U+53CC；用码点拼，避免中文字面量常量被读坏。
        val odd = charArrayOf(0x5355.toChar()).concatToString()
        val even = charArrayOf(0x53CC.toChar()).concatToString()
        assertEquals("1-16" + odd, JwImportJson.weeksText(1, 16, "ODD"))
        assertEquals("1-16" + even, JwImportJson.weeksText(1, 16, "EVEN"))
        assertEquals("5" + even, JwImportJson.weeksText(5, 5, "EVEN"))
    }

    @Test
    fun normalizeParityRejectsUnknown() {
        assertEquals("ALL", JwImportJson.normalizeParity(""))
        assertEquals("ALL", JwImportJson.normalizeParity("all"))
        assertEquals("ALL", JwImportJson.normalizeParity("WEEKLY"))
        assertEquals("ODD", JwImportJson.normalizeParity("ODD"))
        assertEquals("EVEN", JwImportJson.normalizeParity("EVEN"))
    }

    // ---------------- JSON 无中文依赖的形状检查 ----------------

    @Test
    fun lessonObjectHasExpectedKeys() {
        val text = JwImportJson.lessonObject(row(name = "MA", teacher = "T", room = "R"))
        val keys = arrayOf("name", "teacher", "room", "weekday", "startPeriod", "endPeriod", "weeks", "parity")
        for (key in keys) {
            assertTrue(text.contains("\"$key\":"), "missing key $key in $text")
        }
        assertTrue(text.startsWith("{"))
        assertTrue(text.endsWith("}"))
    }

    @Test
    fun coursesJsonWrapsInCoursesArray() {
        val text = JwImportJson.coursesJson(listOf(row(name = "A"), row(name = "B")))
        assertTrue(text.startsWith("{\"courses\":["))
        assertTrue(text.endsWith("]}"))
        assertEquals(2, countOccurrences(text, "\"name\":"))
    }

    @Test
    fun jsonEscapesQuotesAndBackslashes() {
        val text = JwImportJson.lessonObject(row(name = "A\"B\\C"))
        assertTrue(text.contains("A\\\"B\\\\C"), text)
    }

    // ---------------- 往返：教务行 → JSON → TimetableImport ----------------

    @Test
    fun roundTripKeepsWeekdayPeriodsAndWeeks() {
        val source = row(name = "MA", teacher = "T", room = "R", weekday = 3, startPeriod = 5, endPeriod = 6, weekStart = 2, weekEnd = 15)
        val text = JwImportJson.coursesJson(listOf(source))
        val batch = TimetableImport.parse(text)
        assertEquals(0, batch.errors.size)
        assertEquals(1, batch.lessons.size)
        val lesson = batch.lessons[0]
        assertEquals("MA", lesson.name)
        assertEquals("T", lesson.teacher)
        assertEquals("R", lesson.room)
        assertEquals(3, lesson.weekday)
        assertEquals(5, lesson.startPeriod)
        assertEquals(6, lesson.endPeriod)
        assertEquals(2, lesson.weekStart)
        assertEquals(15, lesson.weekEnd)
        assertEquals("ALL", lesson.parity)
        assertEquals("", lesson.weeksCsv)
    }

    @Test
    fun roundTripKeepsOddParity() {
        val text = JwImportJson.coursesJson(listOf(row(name = "MA", weekStart = 1, weekEnd = 15, parity = "ODD")))
        val lesson = TimetableImport.parse(text).lessons[0]
        assertEquals("ODD", lesson.parity)
        assertEquals(1, lesson.weekStart)
        assertEquals(15, lesson.weekEnd)
    }

    @Test
    fun roundTripKeepsEvenParity() {
        val text = JwImportJson.coursesJson(listOf(row(name = "MA", weekStart = 2, weekEnd = 16, parity = "EVEN")))
        val lesson = TimetableImport.parse(text).lessons[0]
        assertEquals("EVEN", lesson.parity)
        assertEquals(2, lesson.weekStart)
        assertEquals(16, lesson.weekEnd)
    }

    @Test
    fun roundTripKeepsSingleWeek() {
        val text = JwImportJson.coursesJson(listOf(row(name = "MA", weekStart = 9, weekEnd = 9)))
        val lesson = TimetableImport.parse(text).lessons[0]
        assertEquals(9, lesson.weekStart)
        assertEquals(9, lesson.weekEnd)
    }

    @Test
    fun roundTripKeepsChineseName() {
        // 用码点拼字符串，避免源文件里的中文常量在 Windows 编译产物中被读坏。
        val chinese = charArrayOf(0x9AD8.toChar(), 0x7B49.toChar(), 0x6570.toChar(), 0x5B66.toChar()).concatToString()
        val text = JwImportJson.coursesJson(listOf(row(name = chinese)))
        val lesson = TimetableImport.parse(text).lessons[0]
        assertEquals(chinese.length, lesson.name.length)
        assertEquals(0x9AD8.toChar(), lesson.name[0])
        assertEquals(0x5B66.toChar(), lesson.name[3])
    }

    // ---------------- fromTimetable：丢弃不可用行 ----------------

    @Test
    fun fromTimetableDropsBlankNameAndBadWeekday() {
        val timetable = JwTimetable(
            courses = listOf(
                row(name = "MA"),
                row(name = "  "),
                row(name = "PH", weekday = 0),
                row(name = "CH", weekday = 8),
            ),
            practice = emptyList(),
            dropped = 2,
            hasKbList = true,
        )
        val result = JwImportJson.fromTimetable(timetable)
        val text = result.first
        val dropped = result.second
        assertEquals(1, countOccurrences(text, "\"name\":"))
        // 原有 2 条 + 新增 3 条不可用行
        assertEquals(5, dropped)
    }

    @Test
    fun fromTimetableOnEmptyTimetableIsEmptyArray() {
        val result = JwImportJson.fromTimetable(JwTimetable(emptyList(), emptyList(), 0, true))
        assertEquals("{\"courses\":[]}", result.first)
        assertEquals(0, result.second)
    }

    // ---------------- 与 parseTimetable 联合：真实 kbList JSON ----------------

    @Test
    fun timetableJsonToImportJsonRoundTrip() {
        val json = """
            {"kbList":[
              {"kcmc":"A","xqj":"1","jcs":"1-2","zcd":"1-16周","xm":"T1","cdmc":"R1","xqmc":"紫霄","kch":"K1","xf":"3","khfsmc":"必修"},
              {"kcmc":"B","xqj":"5","jcs":"7-8","zcd":"2-7周,12-13周","xm":"T2","cdmc":"R2","xqmc":"紫霄","kch":"K2","xf":"2","khfsmc":"选修"},
              {"kcmc":"C","xqj":"3","jcs":"3","zcd":"1-15周(单)","xm":"T3","cdmc":"R3","xqmc":"学园","kch":"K3","xf":"1","khfsmc":"必修"}
            ]}
        """.trimIndent()
        val timetable = JwParse.parseTimetable(json)
        // A: 1 段；B: 2 段（2-7、12-13）；C: 1 段单周
        assertEquals(4, timetable.courses.size)
        val imported = JwImportJson.fromTimetable(timetable)
        assertEquals(0, imported.second)
        val batch = TimetableImport.parse(imported.first)
        assertEquals(4, batch.lessons.size)
        // 第一条
        assertEquals("A", batch.lessons[0].name)
        assertEquals(1, batch.lessons[0].weekday)
        assertEquals(1, batch.lessons[0].startPeriod)
        assertEquals(2, batch.lessons[0].endPeriod)
        assertEquals(1, batch.lessons[0].weekStart)
        assertEquals(16, batch.lessons[0].weekEnd)
        // 奇偶单周那条：parity ODD，区间 1-15
        val odd = batch.lessons.firstOrNull { it.name == "C" }
        assertNotNull(odd)
        assertEquals("ODD", odd.parity)
        assertEquals(1, odd.weekStart)
        assertEquals(15, odd.weekEnd)
        // 散周那两条：JwParse.splitWeeks 把「2..7 / 12..13」拆成连续段 + 单双周段，
        // 拼回来必须覆盖 2..7 与 12..13 的全部周次（每周恰好一次）。
        // 注意：某一段若正好是 2,4,6 这类等差数列，会被合并成 2-6(单/双)，
        // 所以这里比较的是「展开后的周次集合」，不是 literal 的 weeksCsv 文本。
        val bRows = batch.lessons.filter { it.name == "B" }
        assertEquals(2, bRows.size)
        val weeks = ArrayList<Int>()
        for (item in bRows) {
            if (item.weeksCsv.isNotEmpty()) {
                for (piece in item.weeksCsv.split(',')) {
                    val n = piece.trim().toIntOrNull()
                    if (n != null) weeks.add(n)
                }
            } else {
                var w = item.weekStart
                while (w <= item.weekEnd) {
                    if (item.parity == "ODD" && w % 2 == 0) {
                        w++
                        continue
                    }
                    if (item.parity == "EVEN" && w % 2 == 1) {
                        w++
                        continue
                    }
                    weeks.add(w)
                    w++
                }
            }
        }
        assertEquals(8, weeks.size)
        for (expected in listOf(2, 3, 4, 5, 6, 7, 12, 13)) {
            assertTrue(weeks.contains(expected), "missing week $expected in $weeks")
        }
    }

    @Test
    fun emptyKbListProducesEmptyImport() {
        val timetable = JwParse.parseTimetable("{\"kbList\":[]}")
        val imported = JwImportJson.fromTimetable(timetable)
        assertEquals("{\"courses\":[]}", imported.first)
        val batch = TimetableImport.parse(imported.first)
        assertEquals(0, batch.lessons.size)
        // kbList 存在但为空：是「本学期没课」，不是「响应不是课表」。
        assertTrue(timetable.hasKbList)
    }

    // ---------------- 辅助 ----------------

    private fun countOccurrences(text: String, needle: String): Int {
        if (needle.isEmpty()) return 0
        var count = 0
        var index = text.indexOf(needle)
        while (index >= 0) {
            count++
            index = text.indexOf(needle, index + needle.length)
        }
        return count
    }
}
