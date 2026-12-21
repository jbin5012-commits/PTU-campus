package com.ptu.campus

import com.ptu.campus.data.AppData
import com.ptu.campus.data.Assignment
import com.ptu.campus.data.Codec
import com.ptu.campus.data.Course
import com.ptu.campus.data.Exam
import com.ptu.campus.data.FontStyle
import com.ptu.campus.ui.FontCatalog
import com.ptu.campus.util.ExternalTodoImporter
import com.ptu.campus.util.TimeUtils
import com.ptu.campus.util.TimetableImporter
import com.ptu.campus.util.TimetableLayout
import com.ptu.campus.util.TodoAggregator
import com.ptu.campus.util.TodoBucket
import com.ptu.campus.util.TodoKind
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** v2.0：实验课、冲突泳道、统一待办、外部导入、字体目录。 */
class V2FeaturesTest {
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int) = LocalDateTime.of(y, m, d, h, min)
        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    // ---------- 精确周次 + 备份兼容 ----------

    @Test
    fun currentWeekToleratesInvalidSemesterLength() {
        assertEquals(1, TimeUtils.currentWeek(AppData(totalWeeks = 0)))
        assertEquals(1, TimeUtils.currentWeek(AppData(totalWeeks = -3)))
    }

    @Test
    fun sparseLabWeeksAndMetadataSurviveCodecRoundTrip() {
        val lab = Course(
            id = "i1", name = "大学物理实验", teacher = "林老师", room = "实验楼A214", weekday = 2,
            startPeriod = 5, endPeriod = 7, weekStart = 3, weekEnd = 9, parity = "ALL",
            source = Course.SOURCE_LAB, weeks = listOf(3, 5, 9), labCenter = "物理实验中心",
            labProject = "牛顿环测量", labGroup = "第2批",
        )
        val exam = Exam(id = "cx1", name = "近代史", date = "2026-12-30", start = "09:00", end = "11:00", room = "西区1-101", source = "学习通")
        val data = AppData(courses = listOf(lab), exams = listOf(exam), fontStyle = "kuaile")
        val back = Codec.fromJson(Codec.toJson(data))
        val c = back.courses.single()
        assertEquals(listOf(3, 5, 9), c.weeks)
        assertEquals("物理实验中心", c.labCenter)
        assertEquals("牛顿环测量", c.labProject)
        assertEquals("第2批", c.labGroup)
        assertTrue(c.isLab)
        assertTrue(c.activeInWeek(3)); assertFalse(c.activeInWeek(4)); assertTrue(c.activeInWeek(5)); assertFalse(c.activeInWeek(6))
        assertEquals("第3、5、9周", c.weeksLabel())
        assertEquals("学习通", back.exams.single().source)
        // v1.7.0 起随包字体已移除，旧 id 必须在读盘时回退到默认字体
        assertEquals("default", back.fontStyle)
        assertNotNull(Codec.fromJson(Codec.toJson(AppData())).fontStyle)
        assertEquals("default", AppData().fontStyle)
    }

    @Test
    fun legacyBackupWithoutV2FieldsStillLoads() {
        val data = AppData(
            courses = listOf(Course(id = "c1", name = "高等数学", weekday = 1, startPeriod = 1, endPeriod = 2, weekStart = 1, weekEnd = 16, parity = "ALL")),
            exams = listOf(Exam(id = "jw1", name = "高数期末", date = "2026-12-30", start = "09:00", end = "11:00", room = "东1-101")),
        )
        val root = JSONObject(Codec.toJson(data))
        root.remove("fontStyle")
        val courses = root.getJSONArray("courses")
        val c0 = courses.getJSONObject(0)
        c0.remove("weeks"); c0.remove("labCenter"); c0.remove("labProject"); c0.remove("labGroup")
        root.getJSONArray("exams").getJSONObject(0).remove("source")
        val back = Codec.fromJson(root.toString())
        val c = back.courses.single()
        assertTrue(c.weeks.isEmpty())
        assertEquals("第1-16周", c.weeksLabel())
        assertFalse(c.isLab)
        assertEquals("default", back.fontStyle)
        // 旧考试没有 source，按 jw 前缀归到教务
        assertEquals("教务", TodoAggregator.examSource(back.exams.single()))
        assertEquals(TodoAggregator.SOURCE_CX, TodoAggregator.examSource(Exam(id = "cx9", name = "x", date = "2026-12-30", start = "09:00", end = "11:00", room = "r")))
        assertEquals(TodoAggregator.SOURCE_MANUAL, TodoAggregator.examSource(Exam(id = "x9", name = "x", date = "2026-12-30", start = "09:00", end = "11:00", room = "r")))
    }

    @Test
    fun weekLabelsFoldContiguousRunsButKeepGaps() {
        val base = Course(id = "x", name = "实验", weekday = 1, startPeriod = 1, endPeriod = 2)
        assertEquals("第3-5、8周", base.copy(weeks = listOf(8, 3, 4, 5, 3)).weeksLabel())
        assertEquals("第2、4、6周", base.copy(weeks = listOf(2, 4, 6)).weeksLabel())
        assertEquals("第1-15周单周", base.copy(weekStart = 1, weekEnd = 15, parity = "ODD").weeksLabel())
    }

    // ---------- 实验平台导入 ----------

    @Test
    fun jsonImportSupportsSparseWeeksAndLabAliases() {
        val json = """
            {"courses":[
              {"name":"大学物理实验","weekday":"周二","start":5,"end":7,"weeks":[3,5,7,9],"room":"实验楼A214",
               "teacher":"林老师","labCenter":"物理实验中心","experimentName":"牛顿环测量","batch":"第2批"},
              {"name":"操作系统","weekday":"周三","start":3,"end":4,"weeks":"1-15单","room":"东1-101"}
            ]}
        """.trimIndent()
        val r = TimetableImporter.parse(json, Course.SOURCE_LAB)
        assertTrue(r.errors.toString(), r.errors.isEmpty())
        assertEquals(2, r.courses.size)
        val lab = r.courses[0]
        assertEquals(listOf(3, 5, 7, 9), lab.weeks)
        assertEquals("物理实验中心", lab.labCenter)
        assertEquals("牛顿环测量", lab.labProject)
        assertEquals("第2批", lab.labGroup)
        assertTrue(lab.isLab)
        assertTrue(lab.activeInWeek(7)); assertFalse(lab.activeInWeek(8))
        // 普通单双周范围仍沿用旧语义（不展开成精确周）
        val lecture = r.courses[1]
        assertTrue(lecture.weeks.isEmpty())
        assertEquals("ODD", lecture.parity)
        assertEquals(15, lecture.weekEnd)
        // 来源是实验平台但课程本身无实验字段，不应误标实验课
        assertFalse(lecture.isLab)
    }

    @Test
    fun csvImportKeepsLabColumnsAndWeekTokens() {
        val csv = "课程名,周几,开始,结束,周次,地点,教师,实验室,实验项目,分组\n" +
            "物理实验,周二,5,7,3;5;9,实验楼A214,林老师,物理实验中心,牛顿环,第2批\n" +
            "高数,周一,1,2,1-16,东1-101,黄老师\n"
        val r = TimetableImporter.parse(csv, Course.SOURCE_LAB)
        assertTrue(r.errors.toString(), r.errors.isEmpty())
        val lab = r.courses[0]
        assertEquals(listOf(3, 5, 9), lab.weeks)
        assertEquals("物理实验中心", lab.labCenter)
        assertEquals("牛顿环", lab.labProject)
        assertEquals("第2批", lab.labGroup)
        assertEquals("实验平台", lab.source)
        assertTrue(r.courses[1].weeks.isEmpty())
        assertEquals(16, r.courses[1].weekEnd)
    }

    // ---------- 冲突泳道 ----------

    private fun course(id: String, weekday: Int, start: Int, end: Int, parity: String = "ALL") = Course(
        id = id, name = id, weekday = weekday, startPeriod = start, endPeriod = end,
        weekStart = 1, weekEnd = 16, parity = parity,
    )

    @Test
    fun overlappingCoursesShareDayInSeparateLanes() {
        val blocks = TimetableLayout.blocksForWeek(
            listOf(
                course("a", 1, 1, 2), course("b", 1, 1, 4), course("c", 1, 3, 4), course("d", 1, 5, 6),
                course("other-day", 2, 1, 2),
            ), week = 1,
        )
        val monday = blocks[0]
        assertEquals(listOf("a", "b", "c", "d"), monday.map { it.course.id })
        assertTrue(monday.all { it.lanes == 2 && it.active })
        val byId = monday.associateBy { it.course.id }
        assertEquals(0, byId.getValue("a").lane)
        assertEquals(1, byId.getValue("b").lane) // 与 a 第 1-2 节重叠
        assertEquals(0, byId.getValue("c").lane) // a 结束于第 2 节，c 从第 3 节起可复用泳道
        assertEquals(0, byId.getValue("d").lane)
        assertEquals(1, blocks[1].single().lanes)
    }

    @Test
    fun threeWayOverlapGetsThreeLanesAndNoConflictKeepsSingleLane() {
        val three = TimetableLayout.blocksForWeek(
            listOf(course("a", 3, 1, 3), course("b", 3, 2, 4), course("c", 3, 3, 5)), week = 1,
        )[2]
        assertEquals(3, three.map { it.lane }.toSet().size)
        assertTrue(three.all { it.lanes == 3 })
        val single = TimetableLayout.blocksForWeek(listOf(course("x", 4, 1, 2), course("y", 4, 3, 4)), week = 1)[3]
        assertTrue(single.all { it.lanes == 1 && it.lane == 0 })
        // 不同周的实验课不算冲突
        val diffWeek = TimetableLayout.blocksForWeek(
            listOf(course("odd", 5, 1, 2, "ODD"), course("even", 5, 1, 2, "EVEN")), week = 1,
        )[4]
        assertEquals(1, diffWeek.single().lanes)
        assertTrue(diffWeek.single().active)
    }

    // ---------- 统一待办 ----------

    private fun sampleData(now: Long): AppData = AppData(
        assignments = listOf(
            Assignment("a1", "高等数学", "过期作业", now - 3_600_000L, "学习通"),
            Assignment("a2", "数据科学", "智慧树章节测试", now + 24 * 3_600_000L, "智慧树"),
            Assignment("a3", "大学英语", "手动作业", now + 5 * 86_400_000L, "手动"),
            Assignment("a4", "高等数学", "已交的作业", now + 3_600_000L, "学习通", submitted = true),
        ),
        exams = listOf(
            Exam("jw1", "高数期末", "2026-12-20", "09:00", "11:00", "东1-101", seat = "12", source = ""),
            Exam("cx1", "近代史", "2026-12-21", "10:00", "11:30", "西区2-201", method = "超星考试", source = "学习通"),
            Exam("old", "已结束考试", "2026-12-18", "09:00", "11:00", "r"),
        ),
    )

    @Test
    fun aggregatorMergesAssignmentsAndExamsByDeadline() {
        val now = at(2026, 12, 19, 12, 0)
        val data = sampleData(now)
        val entries = TodoAggregator.entries(data, now)
        assertEquals(5, entries.size)
        assertFalse(entries.any { it.title == "已交的作业" || it.title == "已结束考试" })
        assertEquals("过期作业", entries.first().title)
        // 高数期末 12-20 09:00 早于 智慧树章节测试 12-20 12:00，因此排在前面
        assertEquals(listOf("过期作业", "高数期末", "智慧树章节测试", "近代史", "手动作业"), entries.map { it.title })
        val exam = entries.first { it.id == "jw1" }
        assertEquals(TodoKind.EXAM, exam.kind)
        assertEquals("教务", exam.source)
        assertEquals("12", exam.seat)
        assertEquals("东1-101", exam.location)
        assertEquals(TodoAggregator.SOURCE_ZHS, entries.first { it.id == "a2" }.source)

        val sections = TodoAggregator.sections(entries, now)
        assertEquals(listOf("已逾期", "马上截止 · 3天内", "之后"), sections.map { it.title })
        assertEquals(listOf(1, 3, 1), sections.map { it.entries.size })
        assertEquals(TodoBucket.SOON, TodoAggregator.bucket(entries.first { it.id == "a2" }, now))
        assertEquals(TodoBucket.LATER, TodoAggregator.bucket(entries.first { it.id == "a3" }, now))
        assertEquals(4, TodoAggregator.urgentCount(entries, now))

        // 已完成作业在「全部」时进入已完成分组
        val withDone = TodoAggregator.entries(data, now, includeDone = true)
        assertEquals(6, withDone.size)
        val done = TodoAggregator.sections(withDone, now).first { it.bucket == TodoBucket.DONE }
        assertEquals(listOf("已交的作业"), done.entries.map { it.title })
    }

    @Test
    fun filterByPlatformAndGroupByCourseWork() {
        val now = at(2026, 12, 19, 12, 0)
        val entries = TodoAggregator.entries(sampleData(now), now)
        assertEquals(listOf("智慧树章节测试"), TodoAggregator.filter(entries, "智慧树").map { it.title })
        assertEquals(listOf("高数期末"), TodoAggregator.filter(entries, "教务").map { it.title })
        // 学习通既有作业也有考试，统一待办应把两类都收进来
        assertEquals(listOf("过期作业", "近代史"), TodoAggregator.filter(entries, "学习通").map { it.title })
        val platforms = TodoAggregator.platforms(entries)
        assertTrue(platforms.containsAll(listOf("全部", "学习通", "智慧树", "教务", "手动")))
        val groups = TodoAggregator.byCourse(entries)
        val math = groups.first { it.title == "高等数学" }
        assertEquals(listOf("过期作业"), math.entries.map { it.title })
        // 手动添加的作业来源归一为「手动」，不会再被记成学习通
        assertEquals("手动", TodoAggregator.normalizeSource(""))
        assertEquals("智慧树", TodoAggregator.normalizeSource("知到智慧树"))
        assertEquals("学习通", TodoAggregator.normalizeSource("超星学习通"))
    }

    // ---------- 外部平台导入 ----------

    @Test
    fun externalJsonImportsAssignmentsAndExamsWithNormalizedFields() {
        val json = """
            [
              {"subject":"数据科学","title":"第3章作业","due":"2026-12-22 23:59"},
              {"kind":"exam","name":"数据科学期末考试","date":"2026-12-30","start":"9:00","end":"11:00","room":"东区1-101","seat":"8","method":"闭卷"}
            ]
        """.trimIndent()
        val r = ExternalTodoImporter.parse(json, "智慧树")
        assertTrue(r.errors.toString(), r.errors.isEmpty())
        assertEquals(1, r.assignments.size)
        assertEquals(1, r.exams.size)
        assertEquals("智慧树", r.assignments.single().source)
        assertEquals(at(2026, 12, 22, 23, 59), r.assignments.single().dueAt)
        val exam = r.exams.single()
        assertEquals("2026-12-30", exam.date)
        assertEquals("09:00", exam.start)
        assertEquals("11:00", exam.end)
        assertEquals("智慧树", exam.source)
        assertEquals("8", exam.seat)
        // 导入结果进入统一待办并被智慧树筛选命中
        val now = at(2026, 12, 19, 12, 0)
        val data = AppData(assignments = r.assignments.mapIndexed { i, a -> a.copy(id = "ext$i") }, exams = r.exams.mapIndexed { i, e -> e.copy(id = "ext_e$i") })
        val entries = TodoAggregator.entries(data, now)
        assertEquals(2, entries.size)
        assertEquals(2, TodoAggregator.filter(entries, "智慧树").size)
    }

    @Test
    fun externalCsvEnvelopeAndBadRowsAreHandled() {
        val csv = "课程,标题,截止时间,已提交\n数据科学,CSV作业,2026-12-23 18:00,0\n大学英语,已做的作业,2026-12-24 18:00,是\n"
        val r = ExternalTodoImporter.parse(csv, "智慧树")
        assertTrue(r.errors.toString(), r.errors.isEmpty())
        assertEquals(2, r.assignments.size)
        assertEquals(at(2026, 12, 23, 18, 0), r.assignments[0].dueAt)
        assertFalse(r.assignments[0].submitted)
        assertTrue(r.assignments[1].submitted)

        val envelope = JSONObject().apply {
            put("source", "智慧树")
            put("assignments", org.json.JSONArray().put(JSONObject().apply { put("subject", "A"); put("title", "T"); put("due", "2026-12-25 12:00") }))
            put("exams", org.json.JSONArray().put(JSONObject().apply { put("name", "E"); put("date", "2026-12-28"); put("start", "14:00") }))
        }.toString()
        val e = ExternalTodoImporter.parse(envelope, "智慧树")
        assertEquals(1, e.assignments.size)
        assertEquals(1, e.exams.size)
        assertEquals("14:00", e.exams.single().end) // 未给结束时间时回落到开始时间
        val bad = ExternalTodoImporter.parse("课程,标题\n无时间,作业\n", "智慧树")
        assertEquals(0, bad.total)
        assertTrue(bad.errors.isNotEmpty())
    }

    @Test
    fun sampleDataIsRelativeToTodayAndAlwaysParses() {
        val today = LocalDate.of(2026, 12, 19)
        val r = ExternalTodoImporter.parse(ExternalTodoImporter.sample(today), "智慧树")
        assertTrue(r.errors.toString(), r.errors.isEmpty())
        assertEquals(2, r.assignments.size)
        assertEquals(1, r.exams.size)
        assertEquals("2026-12-25", r.exams.single().date)
        assertTrue(r.assignments.all { it.dueAt > at(2026, 12, 19, 12, 0) })
        // 日期型截止默认当天 23:59
        assertEquals(at(2026, 12, 22, 23, 59), ExternalTodoImporter.parseDue("2026-12-22"))
        assertEquals(TimeUtils.dueLabel(at(2026, 12, 22, 23, 59)), "2026-12-22 23:59")
    }

    // ---------- 字体 ----------

    @Test
    fun fontCatalogKeepsOnlySystemFamiliesAndFallsBackSafely() {
        // 随包字体全部移除后只剩系统族，且默认字体排第一
        assertEquals(4, FontCatalog.options.size)
        assertEquals(4, FontCatalog.options.map { it.id }.toSet().size)
        assertEquals(FontCatalog.DEFAULT, FontCatalog.options.first().id)
        // 旧内置字体 id 与未知 id 都回退默认
        FontStyle.LEGACY_BUNDLED.forEach { assertEquals(FontCatalog.DEFAULT, FontCatalog.normalize(it)) }
        assertEquals(FontCatalog.DEFAULT, FontCatalog.normalize("not-a-font"))
        assertEquals(FontCatalog.DEFAULT, FontCatalog.normalize(""))
        assertEquals("sans", FontCatalog.normalize("sans"))
        assertEquals("默认（iOS 风格）", FontCatalog.displayName("kuaile"))
        assertNotNull(FontCatalog.familyFor("default"))
    }
}
