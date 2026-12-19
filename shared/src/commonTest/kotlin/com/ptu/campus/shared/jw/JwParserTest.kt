package com.ptu.campus.shared.jw

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 教务解析纯逻辑单测：与 Android JwParser 的字段/规则逐条对齐，
 * 覆盖课表周次拆分、单双周、考试时间切片、成绩字段兼容、学期与掩码工具、滑块打分。
 */
class JwParserTest {

    // ---------------- 课表 ----------------

    private val timetableJson = """
        {
          "xsxx": {"XM": "翁朝阳", "BJMC": "计科221", "ZYMC": "计算机科学与技术", "XNMC": "2026-2027", "XQMMC": "1"},
          "kbList": [
            {"kcmc": "高等数学", "xm": "李文芳", "cdmc": "东1-101", "xqmc": "紫霄校区",
             "xqj": "1", "jcs": "1-2", "zcd": "1-16周", "kch": "MATH01", "xf": "4", "khfsmc": "考试"},
            {"kcmc": "大学英语", "xm": "王五", "cdmc": "东2-201", "xqmc": "紫霄校区",
             "xqj": "3", "jcs": "3-4节", "zcd": "1-17周(单)"},
            {"kcmc": "数据结构", "xm": "赵六", "cdmc": "东3-301", "xqmc": "紫霄校区",
             "xqj": "5", "jcs": "5-6", "zcd": "2-7周,12-13周,16-17周"},
            {"kcmc": "体育", "xm": "钱七", "cdmc": "操场", "xqmc": "学园校区",
             "xqj": "7", "jcs": "9-10", "zcd": "9周"},
            {"kcmc": "", "xm": "空课", "xqj": "2", "jcs": "1-2", "zcd": "1-16周"},
            {"kcmc": "没星期", "xqj": "", "jcs": "1-2", "zcd": "1-16周"},
            {"kcmc": "没周次", "xqj": "2", "jcs": "1-2", "zcd": ""}
          ],
          "sjkList": [
            {"kcmc": "程序设计实验", "jsxm": "孙八", "qsjsz": "16周", "xqmc": "紫霄校区", "xf": "1", "kclb": "实践课"}
          ]
        }
    """.trimIndent()

    @Test
    fun timetableSplitsWeekRangesAndParity() {
        val table = JwParse.parseTimetable(timetableJson)
        assertTrue(table.hasKbList)
        // 高等数学 1 段；大学英语 1 段；数据结构 3 段；体育 1 段 = 6
        assertEquals(6, table.courses.size)
        assertEquals(1, table.dropped)

        val math = table.courses[0]
        assertEquals("高等数学", math.name)
        assertEquals("李文芳", math.teacher)
        assertEquals("东1-101", math.room)
        assertEquals("紫霄校区", math.campus)
        assertEquals(1, math.weekday)
        assertEquals(1, math.startPeriod)
        assertEquals(2, math.endPeriod)
        assertEquals(1, math.weekStart)
        assertEquals(16, math.weekEnd)
        assertEquals("ALL", math.parity)
        assertEquals("MATH01", math.courseCode)
        assertEquals("4", math.credit)
        assertEquals("考试", math.category)

        val english = table.courses[1]
        assertEquals("ODD", english.parity)
        assertEquals(1, english.weekStart)
        assertEquals(17, english.weekEnd)

        val ds = table.courses.filter { it.name == "数据结构" }
        assertEquals(3, ds.size)
        assertEquals(listOf("ALL", "ALL", "ALL"), ds.map { it.parity })
        assertEquals(listOf(2, 12, 16), ds.map { it.weekStart })
        assertEquals(listOf(7, 13, 17), ds.map { it.weekEnd })
        // all periods come from "5-6"
        assertTrue(ds.all { it.startPeriod == 5 && it.endPeriod == 6 })

        val pe = table.courses.last()
        assertEquals("体育", pe.name)
        assertEquals(9, pe.weekStart)
        assertEquals(9, pe.weekEnd)

        assertEquals(1, table.practice.size)
        val lab = table.practice[0]
        assertEquals("程序设计实验", lab.name)
        assertEquals("孙八", lab.teacher)
        assertEquals("16周", lab.weeks)
        assertEquals("实践课", lab.category)
    }

    @Test
    fun studentInfoPrefersXsxxFields() {
        val info = JwParse.parseStudentInfo(timetableJson)
        val info2 = info ?: throw IllegalStateException("info == null")
        assertEquals("翁朝阳", info2.name)
        assertEquals("计科221 · 计算机科学与技术 · 2026-2027 · 1", info2.classInfo)
        assertNull(JwParse.parseStudentInfo("{}"))
        assertNull(JwParse.parseStudentInfo("not json"))
    }

    @Test
    fun invalidJsonIsEmptyNotThrowing() {
        val table = JwParse.parseTimetable("{\"kbList\": [")
        assertTrue(table.courses.isEmpty())
        assertFalse(table.hasKbList)
        assertTrue(JwParse.parseExams("<html>").isEmpty())
        assertTrue(JwParse.parseGrades("{}").rows.isEmpty())
    }

    @Test
    fun periodsAreClampedAndOrdered() {
        assertEquals(Pair(3, 4), JwParse.parsePeriods("3-4"))
        assertEquals(Pair(3, 3), JwParse.parsePeriods("3"))
        assertEquals(Pair(3, 4), JwParse.parsePeriods("3-4节"))
        assertEquals(Pair(3, 4), JwParse.parsePeriods("4-3"))
        assertEquals(Pair(1, 1), JwParse.parsePeriods(""))
        assertEquals(Pair(1, 10), JwParse.parsePeriods("0-11"))
    }

    @Test
    fun weeksParseUnionsAndParity() {
        assertEquals((3..18).toList(), JwParse.parseWeeks("3-18周"))
        assertEquals(listOf(2, 3, 4, 5, 6, 7, 12, 13, 16, 17), JwParse.parseWeeks("2-7周,12-13周,16-17周"))
        assertEquals(listOf(1, 3, 5, 7, 9, 11, 13, 15), JwParse.parseWeeks("第1-16周(单)"))
        assertEquals(listOf(2, 4, 6, 8), JwParse.parseWeeks("（1-8周）双"))
        assertEquals(listOf(9), JwParse.parseWeeks("9周"))
        assertEquals(listOf(1, 2, 3), JwParse.parseWeeks("1、2、3"))
        assertTrue(JwParse.parseWeeks("").isEmpty())
        // 越界被夹到 1..30
        assertEquals((1..30).toList(), JwParse.parseWeeks("0-99"))
    }

    @Test
    fun splitWeeksMatchesAndroidAlgorithm() {
        assertEquals(listOf(JwWeekPiece(1, 16, "ALL")), JwParse.splitWeeks((1..16).toList()))
        assertEquals(listOf(JwWeekPiece(3, 9, "ODD")), JwParse.splitWeeks(listOf(3, 5, 7, 9)))
        assertEquals(listOf(JwWeekPiece(2, 8, "EVEN")), JwParse.splitWeeks(listOf(2, 4, 6, 8)))
        assertEquals(
            listOf(JwWeekPiece(2, 7, "ALL"), JwWeekPiece(12, 13, "ALL"), JwWeekPiece(16, 17, "ALL")),
            JwParse.splitWeeks(JwParse.parseWeeks("2-7周,12-13周,16-17周")),
        )
        assertTrue(JwParse.splitWeeks(emptyList()).isEmpty())
        // 只有一个点时不产生奇偶段
        assertEquals(listOf(JwWeekPiece(5, 5, "ALL")), JwParse.splitWeeks(listOf(5)))
    }

    // ---------------- 考试 ----------------

    private val examJson = """
        {
          "items": [
            {"kcmc": "高等数学", "kssj": "2026-11-11(19:00-21:00)", "cdmc": "东1-101", "cdxqmc": "紫霄校区",
             "zwh": "37", "ksmc": "闭卷考试", "jsxx": "PTU000371/李文芳;PTU202554/翁朝阳", "kch": "MATH01"},
            {"kcmc": "大学英语", "kssj": "2026-11-9(9:5-11:00)", "cdmc": "东2-201", "xqmc": "学园校区", "zwh": ""},
            {"kcmc": "", "kssj": "2026-11-10(9:00-11:00)"},
            {"kcmc": "无时间课程", "kssj": "2026-11-12"},
            {"kcmc": "无日期课程", "kssj": "待定"}
          ]
        }
    """.trimIndent()

    @Test
    fun examsParseTimeWindowAndTeachers() {
        val exams = JwParse.parseExams(examJson)
        assertEquals(3, exams.size)
        val math = exams[0]
        assertEquals("高等数学", math.name)
        assertEquals("2026-11-11", math.date)
        assertEquals("19:00", math.start)
        assertEquals("21:00", math.end)
        assertEquals("东1-101", math.room)
        assertEquals("37", math.seat)
        assertEquals("闭卷考试", math.method)
        assertEquals("李文芳,翁朝阳", math.teacher)
        assertEquals("紫霄校区", math.campus)
        assertEquals("MATH01", math.courseCode)

        val english = exams[1]
        assertEquals("2026-11-09", english.date)
    }

    /**
     * kssj 里的起始时间必须是两位分钟（"9:5" 不是合法时间），否则退化到 00:00 / 结束时间 = 开始时间。
     * 与 Android JwParser 的正则 "(\\d{1,2}:\\d{2})\\s*-\\s*(\\d{1,2}:\\d{2})" 一致：
     * 匹配失败时 kssj 里剩下的 "11:00" 也不会被取用。
     */
    @Test
    fun examStartFallsBackWhenTimeIsMalformed() {
        val english = JwParse.parseExams(examJson)[1]
        assertEquals("00:00", english.start)
        assertEquals("00:00", english.end)
        assertEquals("学园校区", english.campus)
        assertEquals("考试", english.method)
        assertEquals("", english.teacher)
    }

    /** 没有时间段时：start = end = 00:00，而不是借用第一个“像时间”的片段。 */
    @Test
    fun examWithoutTimeWindowUsesMidnight() {
        val noTime = JwParse.parseExams(examJson)[2]
        assertEquals("无时间课程", noTime.name)
        assertEquals("2026-11-12", noTime.date)
        assertEquals("00:00", noTime.start)
        assertEquals("00:00", noTime.end)
    }

    @Test
    fun teacherNamesHandlesSeparators() {
        assertEquals("", JwParse.teacherNames(""))
        // 没有 "/" 的片段被丢弃（Android: substringAfter('/') ?: 整段），所以裸名字不算
        assertEquals("", JwParse.teacherNames("甲"))
        assertEquals("甲", JwParse.teacherNames("T1/甲"))
        assertEquals("甲,乙", JwParse.teacherNames("T1/甲；T2/乙"))
        assertEquals("甲,乙", JwParse.teacherNames("T1/甲;T2/乙"))
        assertEquals("甲", JwParse.teacherNames("T1/甲;"))
    }

    @Test
    fun examsAreSortedAndSplitByTime() {
        val exams = JwParse.parseExams(examJson)
        val sorted = JwParse.sortExams(exams)
        assertEquals(listOf("大学英语", "高等数学", "无时间课程"), sorted.map { it.name })
        val (upcoming, past) = JwParse.splitExamsByTime(exams, "2026-11-10", "09:00")
        // 「无时间课程」没有时间段，开始时间退化成 00:00，2026-11-12 > 今天，所以留在未来组
        assertEquals(listOf("大学英语"), past.map { it.name })
        assertEquals(listOf("高等数学", "无时间课程"), upcoming.map { it.name })
        val (sameDayLate, sameDayEarly) = JwParse.splitExamsByTime(exams, "2026-11-11", "20:00")
        assertEquals(listOf("无时间课程"), sameDayLate.map { it.name })
        assertEquals(listOf("大学英语", "高等数学"), sameDayEarly.map { it.name })
    }

    // ---------------- 成绩 ----------------

    @Test
    fun gradesParseFieldsWithFallbacks() {
        val json = """
            {"items": [
              {"kcmc": "高等数学", "kch": "MATH01", "xf": "4", "bfzcj": "88.0", "cj": "88", "jd": "3.4",
               "kcxzmc": "必修", "kcbj": "", "xnmmc": "2026-2027", "xqmmc": "1", "ksxz": "正常考试"},
              {"kcmc": "体育", "kch": "", "xf": "1", "cj": "优秀", "jd": "4.5", "xnm": "2025-2026", "xqm": "2"},
              {"kcmc": "", "kch": "X", "xf": "1"},
              {"kcmc": "物理", "xf": 4, "cj": "76.0", "jd": "2.5"}
            ]}
        """.trimIndent()
        val result = JwParse.parseGrades(json)
        assertEquals(3, result.rows.size)
        assertEquals(1, result.dropped)

        val math = result.rows[0]
        assertEquals("高等数学", math.name)
        assertEquals("MATH01", math.code)
        assertEquals("4", math.credit)
        assertEquals("88", math.score) // bfzcj 优先，且去掉 .0
        assertEquals("3.4", math.gpa)
        assertEquals("必修", math.category)
        assertEquals("2026-2027 1", math.term)
        assertEquals("正常考试", math.examType)
        assertEquals(JwParse.stableHex("MATH01") + "-2026-2027-1", math.id)

        val pe = result.rows[1]
        assertEquals("优秀", pe.score)
        assertEquals("2025-2026 2", pe.term)

        val physics = result.rows[2]
        assertEquals("76", physics.score)
        assertEquals("4", physics.credit) // 数字字段按文本读出
        assertEquals("", physics.term)
    }

    @Test
    fun stableHexMatchesJavaHashCode() {
        // Java: "MATH01".hashCode() = ... 这里用实现无关的已知值校验：
        // "a".hashCode() = 97 → 61；"" = 0 → 0
        assertEquals("61", JwParse.stableHex("a"))
        assertEquals("0", JwParse.stableHex(""))
        // 负数下标在 Java 里会变成无符号大数（不再是 "-xxxx"）
        val hex = JwParse.stableHex("高等数学")
        assertFalse(hex.startsWith("-"))
        assertTrue(hex.length in 1..8)
    }

    @Test
    fun gradeSummaryMatchesAndroidFormula() {
        val rows = JwParse.parseGrades(
            """
            {"items": [
              {"kcmc": "A", "xf": "4", "cj": "90", "jd": "4.0"},
              {"kcmc": "B", "xf": "2", "cj": "80.0", "jd": "3.0"},
              {"kcmc": "C", "xf": "2", "cj": "50", "jd": "0"},
              {"kcmc": "D", "xf": "1", "cj": "优秀", "jd": "4.5"}
            ]}
            """.trimIndent(),
        ).rows
        val s = JwParse.summarizeGrades(rows)
        assertEquals(4, s.count)
        assertEquals(9.0, s.credits, 1e-9)
        // (90*4 + 80*2 + 50*2 + 0*1) / 9 = 620/9
        assertEquals(620.0 / 9.0, s.weightedAverage, 1e-9)
        assertEquals((4.0 + 3.0 + 0.0 + 4.5) / 4, s.averageGpa, 1e-9)
        assertEquals(3, s.passed) // 50 不及格

        val empty = JwParse.summarizeGrades(emptyList())
        assertEquals(0, empty.count)
        assertEquals(0.0, empty.weightedAverage, 1e-9)
        assertEquals(0.0, empty.averageGpa, 1e-9)

        // 学分全空时退化成数值分平均
        val noCredit = JwParse.parseGrades("""{"items":[{"kcmc":"A","cj":"70"},{"kcmc":"B","cj":"90"}]}""").rows
        assertEquals(80.0, JwParse.summarizeGrades(noCredit).weightedAverage, 1e-9)
    }

    @Test
    fun gradesPassRules() {
        assertEquals(true, JwParse.gradePassed("60"))
        assertEquals(false, JwParse.gradePassed("59.5"))
        assertEquals(true, JwParse.gradePassed("优秀"))
        assertEquals(false, JwParse.gradePassed("不及格"))
        assertEquals(false, JwParse.gradePassed("不合格"))
        assertNull(JwParse.gradePassed(""))
        assertNull(JwParse.gradePassed("旷考"))
        assertNull(JwParse.numericScore("良好"))
        assertEquals(88.0, JwParse.numericScore("88.0"))
    }

    @Test
    fun gradesSortAndGroup() {
        val rows = listOf(
            JwGradeRow("1", "高数", "M", "4", "88", "3.4", "", "", "2026-2027 1", ""),
            JwGradeRow("2", "英语", "E", "3", "优秀", "4.5", "", "", "2026-2027 1", ""),
            JwGradeRow("3", "物理", "P", "3", "72", "2.4", "", "", "2025-2026 2", ""),
            JwGradeRow("4", "化学", "C", "2", "未出", "", "", "", "", ""),
        )
        // 按课程名升序（中文按 UTF-16 码位比较：化 U+5316 < 物 U+7269 < 英 U+82F1 < 高 U+9AD8）
        assertEquals(listOf("化学", "物理", "英语", "高数"), JwParse.sortGrades(rows, false).map { it.name })
        val byScore = JwParse.sortGrades(rows, true)
        assertEquals("高数", byScore[0].name) // 88 最高
        // 非数值分（「未出」）排最后。(72, 88, 合计 252) 三者同分 → 按课程名升序，英语最后
        assertEquals("英语", byScore.last().name)

        val grouped = JwParse.groupGradesByTerm(rows)
        assertEquals(3, grouped.size)
        assertEquals("2026-2027 1", grouped[0].first)
        assertEquals(listOf("高数", "英语"), grouped[0].second.map { it.name })
        assertEquals("2025-2026 2", grouped[1].first)
        assertEquals("学期未标注", grouped[2].first)
    }

    // ---------------- 学期 / 掩码 / 时间工具 ----------------

    @Test
    fun termOptionsStartInAugust() {
        val aug = JwParse.termOptions(2026, 8)
        assertEquals(4, aug.size)
        assertEquals(JwTerm("2026", "3", "2026-2027 学年 第1学期"), aug[0])
        assertEquals(JwTerm("2026", "12", "2026-2027 学年 第2学期"), aug[1])
        assertEquals(JwTerm("2025", "3", "2025-2026 学年 第1学期"), aug[2])

        val march = JwParse.termOptions(2026, 3)
        assertEquals("2025", march[0].xnm) // 3 月还算上一学年的第 2 学期

        assertTrue(JwParse.matchesSemesterName(march[0], "2025-2026学年 第1学期"))
        assertFalse(JwParse.matchesSemesterName(march[0], "2026-2027学年 第1学期"))
    }

    @Test
    fun termLabelTexts() {
        assertEquals("2026-2027 学年 第1学期", JwParse.termLabel("2026", "3"))
        assertEquals("2026-2027 学年 第2学期", JwParse.termLabel("2026", "12"))
        assertEquals("2026-2027 学年 第1学期", JwParse.termLabel("2026", "1"))
        assertEquals("2026-2027 学年 第9 学期", JwParse.termLabel("2026", "9"))
        // 学年不是数字时，xqm 原样打印（不再映射 3 → 第1学期）
        assertEquals("abc 学年 第3 学期", JwParse.termLabel("abc", "3"))
    }

    @Test
    fun masksRoundTrip() {
        assertEquals(1L, JwParse.weekMask(1))
        assertEquals(1L shl 15, JwParse.weekMask(16))
        assertEquals(0L, JwParse.weekMask(0))
        assertEquals(0L, JwParse.weekMask(31))
        assertEquals((1L shl 0) or (1L shl 3) or (1L shl 9), JwParse.periodMask(listOf(1, 4, 10)))
        assertEquals(0L, JwParse.periodMask(listOf(0, 11)))
        assertEquals(1, JwParse.firstWeekFromMask(0L))
        assertEquals(3, JwParse.firstWeekFromMask(JwParse.weekMask(3)))
        assertEquals(30, JwParse.firstWeekFromMask(JwParse.weekMask(30)))
    }

    @Test
    fun dateAndTimeNormalisation() {
        assertEquals("2026-11-11", JwParse.normalizeDate("2026-11-11(19:00-21:00)"))
        assertEquals("2026-01-02", JwParse.normalizeDate("2026年1月2日"))
        assertEquals("2026-09-08", JwParse.normalizeDate("2026/09/08 09:00"))
        assertEquals("", JwParse.normalizeDate("待定"))
        assertEquals("", JwParse.normalizeDate("2026-13-01"))

        // 分钟必须两位；"9:5" 不是合法时间（与 Android 正则 (\\d{1,2}):(\\d{2}) 一致）
        assertEquals("", JwParse.normalizeTime("9:5"))
        assertEquals("09:05", JwParse.normalizeTime("9:05"))
        assertEquals("09:05", JwParse.normalizeTime(" 09:05 "))
        assertEquals("19:00", JwParse.normalizeTime("19:00"))
        assertEquals("", JwParse.normalizeTime("25:00"))
        assertEquals("", JwParse.normalizeTime("无"))

        assertEquals("21:00", JwParse.endPlusHours("19:00", 2))
        assertEquals("01:00", JwParse.endPlusHours("23:00", 2))
        assertEquals("坏数据", JwParse.endPlusHours("坏数据", 2))
    }

    // ---------------- 空教室 ----------------

    @Test
    fun roomsParseBuildingFallback() {
        val rooms = JwParse.parseRooms(
            """
            {"items": [
              {"cdmc": "东1-101", "cdlbmc": "普通教室", "cdbh": "A101", "zws": "60", "xqmc": "紫霄校区", "lh": "东1"},
              {"cdmc": "东2-201", "jxlmc": "东2楼", "lh": "忽略", "zws": "", "xqmc": "紫霄校区"},
              {"cdmc": ""}
            ]}
            """.trimIndent(),
        )
        assertEquals(2, rooms.size)
        assertEquals("东1", rooms[0].building)
        assertEquals(60, rooms[0].seats)
        assertEquals("东2楼", rooms[1].building)
        assertEquals(0, rooms[1].seats)
    }

    // ---------------- 滑块打分 ----------------

    /**
     * 滑块打分：底图 300x60 是灰色 (128,128,128)，x∈[147,194) 是一条缺口色横带；
     * 拼图块 47x60 只有第 0 行整行不透明（等同 Android 的 47x47 内部区域）。
     *
     * 唯一满分区间是 dx∈[147,147]（缺口带右端起 47 像素宽才完全盖住拼图块），
     * 偏差 1 像素以上都会落入灰色背景，因此解必须是 147。
     *
     * 注意：默认目标色 (113,123,143) 与灰底 (128,128,128) 的 L1 距离是 35 < 45，
     * 会把背景也判成「命中」，所以默认色在合成底图上不可判定；这里显式传缺口色，
     * 只验证「目标色可替换 + 47 区域取样 + 取最优候选」这三条契约。
     */
    @Test
    fun slideOffsetFindsTheGap() {
        val solved = JwParse.solveSlideOffsetForTarget(
            makeSlideBackground(10, 20, 30), 300, 60, makeJigsaw(), 47, 60, intArrayOf(10, 20, 30),
        )
        var solvedValue = -1
        if (solved != null) {
            solvedValue = solved
        }
        assertEquals(147, solvedValue)

        // 没有任何不透明像素 → 返回 null
        assertNull(JwParse.solveSlideOffset(makeSlideBackground(10, 20, 30), 300, 60, IntArray(47 * 60), 47, 60))
    }

    /** 300x60 底图：灰底 (128,128,128) + x∈[147,194) 一条缺口色横带。 */
    private fun makeSlideBackground(r: Int, g: Int, b: Int): IntArray {
        val w = 300
        val h = 60
        val bg = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                bg[y * w + x] = 0xFF808080.toInt()
            }
        }
        val gap = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        for (y in 0 until h) {
            for (x in 147 until 194) {
                bg[y * w + x] = gap
            }
        }
        return bg
    }

    /** 47x60 拼图块：第 0 行整行不透明，其余行透明。 */
    private fun makeJigsaw(): IntArray {
        val jw = 47
        val jh = 60
        val jig = IntArray(jw * jh)
        for (x in 0 until jw) {
            jig[x] = 0xFFFFFFFF.toInt()
        }
        return jig
    }
}
