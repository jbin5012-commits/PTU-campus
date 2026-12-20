package com.ptu.campus.shared.chaoxing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 学习通解析测试：样本取自 Android 的 `ChaoxingProtocolTest`（真实抓包形态），
 * 时间期望换成硬编码的 UTC+8 毫秒，避免依赖平台时区。
 */
class ChaoxingParserTest {

    private fun ms(text: String): Long = CxTime.parse(text, 0L)

    @Test
    fun `course list parsed from html with both param orders`() {
        val html = """
            <div class="course">
              <a href="https://mooc1.chaoxing.com/visit/stucoursemiddle?courseid=246810&clazzid=13579&cpi=1&ismooc2=1">高等数学</a>
            </div>
            <div class="course">
              <a href="https://mooc1.chaoxing.com/visit/stucoursemiddle?clazzid=24680&courseid=11223&cpi=2">大学英语</a>
            </div>
            <a href="/visit/stucoursemiddle?courseid=246810&clazzid=13579">重复项</a>
            <a href="/notice/detail?id=1">通知</a>
        """.trimIndent()

        val courses = ChaoxingParser.parseCourses(html)

        assertEquals(2, courses.size)
        assertEquals("246810", courses[0].courseId)
        assertEquals("13579", courses[0].classId)
        assertEquals("高等数学", courses[0].name)
        assertEquals("11223", courses[1].courseId)
        assertEquals("24680", courses[1].classId)
        assertEquals("大学英语", courses[1].name)
    }

    @Test
    fun `course name falls back to title attribute`() {
        val html = """<a title="线性代数" href="/visit/stucoursemiddle?courseid=9&clazzid=8"></a>"""
        val courses = ChaoxingParser.parseCourses(html)
        assertEquals(1, courses.size)
        assertEquals("线性代数", courses[0].name)
    }

    @Test
    fun `unfinished assignments parsed from nested json`() {
        val body = """
            {"result":1,"data":{"count":2,"list":[
              {"jobid":"101","title":"第3章 习题","endTime":"2026-12-20 23:59","status":0},
              {"jobid":"102","title":"实验报告一","endTime":"2026-12-22 12:00"}
            ]}}
        """.trimIndent()

        val items = ChaoxingParser.parseAssignments(body, "高等数学")

        assertEquals(2, items.size)
        assertEquals("第3章 习题", items[0].title)
        assertEquals("高等数学", items[0].subject)
        assertEquals(ms("2026-12-20 23:59"), items[0].dueAt)
        assertTrue(items[0].id.startsWith("cxw"))
    }

    @Test
    fun `assignment list parsed from html fragment`() {
        val html = """
            <ul>
              <li><a href="/work/doHomeWorkNew?workId=555&courseId=1">第4章 作业</a>
                  <span>截止时间：2026-12-24 18:00</span></li>
            </ul>
        """.trimIndent()

        val items = ChaoxingParser.parseAssignments(html, "大学英语")

        assertEquals(1, items.size)
        assertEquals("第4章 作业", items[0].title)
        assertEquals(ms("2026-12-24 18:00"), items[0].dueAt)
    }

    @Test
    fun `exam list parsed from json with room and end time`() {
        val body = """
            {"data":[{"examId":"9001","examName":"高等数学 期中考试",
              "startTime":"2026-11-08 09:00","endTime":"2026-11-08 11:00","room":"东1-201"}]}
        """.trimIndent()

        val exams = ChaoxingParser.parseExams(body, "高等数学")

        assertEquals(1, exams.size)
        assertEquals("高等数学 期中考试", exams[0].name)
        assertEquals(ms("2026-11-08 09:00"), exams[0].startAt)
        assertEquals(ms("2026-11-08 11:00"), exams[0].endAt)
        assertEquals("东1-201", exams[0].room)
    }

    @Test
    fun `exam list parsed from html fragment with room text`() {
        val html = """
            <div><a href="/exam/test/reVersionTestStart?examId=77">大学英语 期末考试</a>
              时间：2026-12-30 14:00 考场：西2-305</div>
        """.trimIndent()

        val exams = ChaoxingParser.parseExams(html, "大学英语")

        assertEquals(1, exams.size)
        assertEquals("大学英语 期末考试", exams[0].name)
        assertEquals(ms("2026-12-30 14:00"), exams[0].startAt)
        assertEquals("西2-305", exams[0].room)
    }

    @Test
    fun `empty and not logged in bodies produce no items`() {
        assertEquals(0, ChaoxingParser.parseAssignments("", "x").size)
        assertEquals(0, ChaoxingParser.parseExams("""{"result":0,"msg":"请重新登录"}""", "x").size)
        assertEquals(0, ChaoxingParser.parseCourses("").size)
    }

    @Test
    fun `real course card html with hidden inputs and course-name span`() {
        val html = """
            <li class="course clearfix catalog_0 learnCourse" id="c_204653815">
              <div class="course-cover">
                <input type="hidden" class="clazzId" name="clazzId" value="158653499"/>
                <input type="hidden" class="courseId" name="courseId" value="204653815"/>
              </div>
              <div class="course-info">
                <h3 class="inlineBlock"><a class="color1" href="https://mooc1.chaoxing.com/visit/stucoursemiddle?courseid=204653815&clazzid=158653499">
                  <span class="course-name overHidden2" title="实验室安全">实验室安全</span></a></h3>
                <p class="line2 color3" title="王彬&nbsp;沈志娟">王彬&nbsp;沈志娟</p>
              </div>
            </li>
            <li class="course clearfix" id="c_267024666">
              <input type="hidden" class="clazzId" value="154660368"/>
              <input type="hidden" class="courseId" value="267024666"/>
              <span class="course-name" title="大学英语(一)">大学英语(一)</span>
              <p class="line2 color3" title="李梅">李梅</p>
            </li>
        """.trimIndent()
        val courses = ChaoxingParser.parseCourses(html)
        assertEquals(2, courses.size)
        assertEquals("204653815", courses[0].courseId)
        assertEquals("158653499", courses[0].classId)
        assertEquals("实验室安全", courses[0].name)
        assertEquals("王彬 沈志娟", courses[0].teacher)
        assertEquals("大学英语(一)", courses[1].name)
        assertEquals("154660368", courses[1].classId)
    }

    @Test
    fun `real workList dt rows mark status 1 pending and 3 4 submitted`() {
        val html = """
            <dl class="worksList">
              <dt class="clearfix" data="/work/phone/task-work?taskrefId=59406347&amp;courseId=267024666&amp;classId=154660368&amp;enc_task=abc" status="1">
                <div class="fl workLeft"><h3>  B1U5A Preview Questuons</h3><p>2026-12-10</p></div>
                <span class="fr workRight doWOrk"><b>做作业</b></span>
              </dt>
              <dt class="clearfix" data="/work/phone/task-work?taskrefId=58900516&amp;courseId=267024666&amp;classId=154660368&amp;enc_task=def" status="4">
                <div class="fl workLeft"><h3><span style="color:#FF9933;">[互评]</span> B1U2 Answering Questions</h3><p>2026-10-26</p></div>
                <span class="fr workRight" style="margin-top:7px;">100.0</span>
              </dt>
              <dt class="clearfix" data="/work/phone/task-work?taskrefId=1&amp;courseId=1&amp;classId=1" status="3">
                <div class="fl workLeft"><h3>作业2</h3><p>2026-11-30</p></div>
                <span class="fr workRight">待批阅</span>
              </dt>
            </dl>
        """.trimIndent()
        val items = ChaoxingParser.parseAssignments(html, "大学英语(一)")
        assertEquals(3, items.size)
        assertEquals("B1U5A Preview Questuons", items[0].title)
        assertTrue(!items[0].submitted)
        assertEquals(0L, items[0].dueAt)
        assertEquals("59406347", items[0].taskRef)
        assertTrue(items[0].detailPath.contains("enc_task=abc"))
        assertTrue(!items[0].detailPath.contains("&amp;"))
        assertEquals("[互评] B1U2 Answering Questions", items[1].title)
        assertTrue(items[1].submitted)
        assertEquals(ms("2026-10-26"), items[1].dueAt)
        assertEquals("100.0", items[1].score)
        assertTrue(items[2].submitted)
        assertTrue(items[0].id.startsWith("cxw"))
    }

    @Test
    fun `work deadline parsed from aria label and plain text`() {
        val html = """<span aria-label="截止时间2027年03月06日14时41分55秒"></span><h4>截止时间：2027-03-06 14:41</h4>"""
        val now = ms("2026-12-17 17:00")
        assertEquals(1_804_315_315_000L, ChaoxingParser.parseWorkDeadline(html, now))
        val plainOnly = """<h4>截止时间：2027-03-06 14:41</h4>"""
        assertEquals(1_804_315_260_000L, ChaoxingParser.parseWorkDeadline(plainOnly, now))
        val noYear = """<span aria-label="截止时间12月17日23时32分04秒"></span>"""
        assertEquals(1_797_521_524_000L, ChaoxingParser.parseWorkDeadline(noYear, now))
        assertEquals(0L, ChaoxingParser.parseWorkDeadline("<div>没有时间</div>", now))
    }

    @Test
    fun `real examList rows are all finished and produce no upcoming exam`() {
        val html = """
            <table class="listTable"><tbody>
              <tr data="/exam/phone/task-exam?taskrefId=10924667&courseId=267024666" title="U1A" status="4">
                <td class="ltd texthidden">U1A</td><td>60.0</td><td class="green">完成</td>
              </tr>
              <tr data="/exam/phone/task-exam?taskrefId=10869730&courseId=220210084" title="第一单元测验卷（一）" status="3">
                <td class="ltd texthidden">第一单元测验卷（一）</td><td>---</td><td>待批阅</td>
              </tr>
            </tbody></table>
        """.trimIndent()
        assertEquals(0, ChaoxingParser.parseExams(html, "高等数学A(一)").size)
    }

    @Test
    fun `time parser handles epoch seconds and millis and sql datetimes`() {
        assertEquals(1_766_246_340_000L, CxTime.parse("1766246340000", 0L))
        assertEquals(1_766_246_340_000L, CxTime.parse("1766246340", 0L))
        assertEquals(ms("2026-12-20 23:59"), CxTime.parse("2026-12-20 23:59:00", 0L))
        assertEquals(ms("2026-12-20"), CxTime.parse("2026-12-20", 0L))
        assertEquals(ms("2026-12-20 08:30"), CxTime.parse("2026/12/20 08:30", 0L))
        assertEquals(ms("2026-12-20 08:30"), CxTime.parse("2026.12.20 08:30", 0L))
        assertEquals(0L, CxTime.parse(null, 0L))
        assertEquals(0L, CxTime.parse("null", 0L))
        assertEquals(0L, CxTime.parse("待定", 0L))
    }

    @Test
    fun `month-day without year uses current year`() {
        val now = ms("2026-12-17 17:00")
        assertEquals(ms("2026-12-24 18:00"), CxTime.parse("12-24 18:00", now))
        // 没有年份时按当前年；若算出来比 now 晚半年以上（跨年），回退一年。
        assertEquals(ms("2026-06-01 08:00"), CxTime.parse("06-01 08:00", now))
        assertEquals(ms("2025-12-30 14:00"), CxTime.parse("12-30 14:00", ms("2026-01-05 09:00")))
    }

    @Test
    fun `civil date math round trips`() {
        val samples = listOf(
            Triple(1970, 1, 1), Triple(2000, 2, 29), Triple(2026, 12, 20),
            Triple(2027, 3, 6), Triple(1999, 12, 31),
        )
        samples.forEach { (y, m, d) ->
            val days = CxTime.daysFromCivil(y, m, d)
            val back = CxTime.civilFromDays(days)
            assertEquals(Triple(y, m, d), back)
        }
        assertEquals(0L, CxTime.daysFromCivil(1970, 1, 1))
    }
}
