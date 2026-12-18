package com.ptu.campus

import com.ptu.campus.data.Codec
import com.ptu.campus.data.Grade
import com.ptu.campus.data.WeatherDay
import com.ptu.campus.data.WeatherNow
import com.ptu.campus.data.YktAccount
import com.ptu.campus.data.YktCard
import com.ptu.campus.data.YktTrade
import com.ptu.campus.net.JwParser
import com.ptu.campus.net.WeatherClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 新增功能（成绩 / 一卡通 / 天气 / 提醒提前量）的纯逻辑单测。
 * 不触网、不依赖 Android 运行时。
 */
class FeatureLogicTest {

    // ---------- 成绩解析 ----------

    private val gradesJson = """
        {"items":[
          {"kcmc":"数据结构","kch":"CS201","xf":"4.0","bfzcj":"92","jd":"4.2","kcxzmc":"专业必修","kcbj":"必修","xnm":"2025","xqm":"1","xnmmc":"2025-2026","xqmmc":"第一学期","ksxz":"正常考试"},
          {"kcmc":"大学体育","kch":"PE101","xf":"1.0","cj":"优秀","jd":"4.5","kcxzmc":"公共必修","kcbj":"必修","xnm":"2025","xqm":"1","xnmmc":"2025-2026","xqmmc":"第一学期"},
          {"kcmc":"","kch":"BAD","xf":"1.0","cj":"90"}
        ]}
    """.trimIndent()

    @Test
    fun `grade rows parse name score credit gpa and drop empty names`() {
        val r = JwParser.parseGrades(gradesJson)
        assertEquals(2, r.rows.size)
        assertEquals(1, r.dropped)
        val a = r.rows[0]
        assertEquals("数据结构", a.name)
        assertEquals("92", a.score)
        assertEquals("4.0", a.credit)
        assertEquals("4.2", a.gpa)
        assertEquals("专业必修", a.category)
        assertEquals("正常考试", a.examType)
    }

    @Test
    fun `non numeric grade keeps original text and grade mapping`() {
        val r = JwParser.parseGrades(gradesJson)
        val b = r.rows[1]
        assertEquals("优秀", b.score)
        assertNull(b.score.toDoubleOrNull())
    }

    @Test
    fun `invalid grade json yields empty result without throwing`() {
        assertTrue(JwParser.parseGrades("not json").rows.isEmpty())
        assertTrue(JwParser.parseGrades("{}").rows.isEmpty())
    }

    @Test
    fun `grade pass and score classification`() {
        val passed = Grade(name = "高数", score = "85")
        assertEquals(85.0, passed.numericScore!!, 0.001)
        assertEquals(true, passed.passed)
        val failed = Grade(name = "英语", score = "59")
        assertEquals(false, failed.passed)
        val excellent = Grade(name = "体育", score = "优秀")
        assertEquals(true, excellent.passed)
        val unknown = Grade(name = "待录入", score = "缓考")
        assertNull(unknown.passed)
        val numeric90 = Grade(name = "满分", score = "90")
        assertEquals(true, (numeric90.numericScore ?: 0.0) >= 90.0)
    }

    // ---------- 一卡通余额 / 流水模型 ----------

    @Test
    fun `ykt card total is main plus subsidy`() {
        val card = YktCard(mainFare = 120.5, subsidyFare = 30.25, outId = "2023001", dpCode = "01")
        assertEquals(150.75, card.total, 0.001)
        assertFalse(card.isBlank)
    }

    @Test
    fun `blank ykt card detected`() {
        assertTrue(YktCard().isBlank)
        assertFalse(YktCard(status = "1").isBlank)
        assertFalse(YktCard(outId = "x").isBlank)
    }

    @Test
    fun `ykt trade income flag separates recharge from consumption`() {
        val recharge = YktTrade(time = "2026-12-17 08:00", name = "支付宝充值", amount = 100.0, income = true)
        val lunch = YktTrade(time = "2026-12-17 12:10", name = "二食堂", amount = 12.5, income = false)
        assertTrue(recharge.income)
        assertFalse(lunch.income)
        val total = listOf(recharge, lunch).filter { !it.income }.sumOf { it.amount }
        assertEquals(12.5, total, 0.001)
    }

    // ---------- 天气映射 ----------

    @Test
    fun `weather codes map to chinese descriptions and icons`() {
        assertEquals("晴", WeatherClient.describe(0))
        assertEquals("局部多云", WeatherClient.describe(2))
        assertEquals("小雨", WeatherClient.describe(61))
        assertEquals("雷暴", WeatherClient.describe(95))
        assertEquals("未知", WeatherClient.describe(-1))
        assertTrue(WeatherClient.icon(0).isNotBlank())
        assertTrue(WeatherClient.icon(95).isNotBlank())
    }

    // ---------- 提醒提前量 / 天气 / 一卡通 / 成绩 备份序列化 ----------

    @Test
    fun `new fields survive codec round trip`() {
        val base = Codec.fromJson(Codec.toJson(com.ptu.campus.data.AppData()))
        val data = base.copy(
            grades = listOf(Grade(id = "CS201-1", name = "数据结构", code = "CS201", credit = "4.0", score = "92", gpa = "4.2", term = "2025-2026")),
            gradesUpdatedAt = 1700000000000L,
            gradesTerm = "2025-2026 第一学期",
            ykt = YktAccount(
                card = YktCard(mainFare = 50.0, subsidyFare = 5.0, outId = "2023001", dpCode = "01", status = "1", holder = "张三", school = "莆田学院"),
                trades = listOf(YktTrade(id = "t1", time = "2026-12-17 12:10", name = "二食堂", amount = 12.5, income = false, channel = "消费", balanceAfter = "37.5")),
                updatedAt = 1700000001000L,
            ),
            assignmentLeadMinutes = 1440,
            examLeadMinutes = 0,
            weather = WeatherNow(temp = 18.5, feelsLike = 17.0, humidity = 65, windKph = 8.0, code = 2, isDay = true, high = 21.0, low = 12.0, days = listOf(WeatherDay("2026-12-18", 2, 21.0, 12.0)), updatedAt = 1700000002000L),
        )
        val back = Codec.fromJson(Codec.toJson(data))
        assertEquals(1, back.grades.size)
        assertEquals("数据结构", back.grades[0].name)
        assertEquals("92", back.grades[0].score)
        assertEquals("2025-2026 第一学期", back.gradesTerm)
        assertEquals(1700000000000L, back.gradesUpdatedAt)
        assertEquals(55.0, back.ykt.card.total, 0.001)
        assertEquals("2023001", back.ykt.card.outId)
        assertEquals(1, back.ykt.trades.size)
        assertEquals("二食堂", back.ykt.trades[0].name)
        assertEquals(12.5, back.ykt.trades[0].amount, 0.001)
        assertFalse(back.ykt.trades[0].income)
        assertEquals(1440, back.assignmentLeadMinutes)
        assertEquals(0, back.examLeadMinutes)
        val w = back.weather
        assertNotNull(w)
        assertEquals(18.5, w!!.temp, 0.001)
        assertEquals("局部多云", WeatherClient.describe(w.code))
        assertEquals(1, w.days.size)
        assertEquals("2026-12-18", w.days[0].date)
    }

    @Test
    fun `legacy backup without new fields falls back to defaults`() {
        val legacy = """{"courses":[],"exams":[],"assignments":[],"parcels":[]}"""
        val d = Codec.fromJson(legacy)
        assertTrue(d.grades.isEmpty())
        assertTrue(d.ykt.card.isBlank)
        assertTrue(d.ykt.trades.isEmpty())
        assertEquals(60, d.assignmentLeadMinutes)
        assertEquals(60, d.examLeadMinutes)
        assertNull(d.weather)
    }

    @Test
    fun `reminder lead values clamp to 0 through 10080 minutes`() {
        val d = Codec.fromJson(Codec.toJson(com.ptu.campus.data.AppData()))
        assertEquals(60, d.assignmentLeadMinutes)
        assertEquals(60, d.examLeadMinutes)
        val clamped = Codec.fromJson(Codec.toJson(d.copy(assignmentLeadMinutes = 999999, examLeadMinutes = -5)))
        assertEquals(10080, clamped.assignmentLeadMinutes)
        assertEquals(0, clamped.examLeadMinutes)
    }

    @Test
    fun `backup json round trip preserves all data`() {
        val d = com.ptu.campus.data.AppData(nickname = "测试同学")
        val json = Codec.toJson(d)
        val back = Codec.fromJson(json)
        assertEquals("测试同学", back.nickname)
        assertEquals(Codec.toJson(back), Codec.toJson(d))
    }
}
