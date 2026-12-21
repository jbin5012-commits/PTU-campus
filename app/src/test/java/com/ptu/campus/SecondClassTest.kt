package com.ptu.campus

import com.ptu.campus.data.ScActivity
import com.ptu.campus.data.SecondClassCodec
import com.ptu.campus.data.SecondClassData
import com.ptu.campus.data.parseApiTime
import com.ptu.campus.net.SecondClassAuth
import com.ptu.campus.net.SecondClassParser
import com.ptu.campus.net.SecondClassSessionStore
import com.ptu.campus.ui.screens.extractIdentity
import com.ptu.campus.ui.screens.formatScore
import com.ptu.campus.ui.screens.shortTime
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第二课堂协议层测试。
 *
 * 夹具全部按 2026-12-21 抓包（`wx.cezone.cn_2026_12_21_21_43_40.har`）里的路径与字段名构造：
 * 抓包只记录了请求，没有响应体，所以这里覆盖的是「**响应形状不确定时解析器还能不能稳**」——
 * 信封多一层 / 少一层、字段叫 A 也叫 B、数字给的是字符串、列表给的是逗号串。
 */
class SecondClassTest {

    // ---------------- Authorization ----------------

    @Test
    fun `authorization 四段解出时间戳与签名`() {
        // 抓包里的真实形状就是 base64("ts:sessionKey:signature:salt")。
        val plain = "1797860616:lImHNpYNOMlDuMnv:f87d54c5a3e5047628e22cdd76c710f8:834fe7e61ea3421f9a37113fb4e049c3"
        val raw = java.util.Base64.getEncoder().encodeToString(plain.toByteArray(Charsets.UTF_8))
        val p = SecondClassAuth.parse(raw)
        assertNotNull(p)
        assertEquals("1797860616", p!!.timestamp)
        assertEquals("lImHNpYNOMlDuMnv", p.sessionKey)
        assertEquals("f87d54c5a3e5047628e22cdd76c710f8", p.signature)
        assertEquals("834fe7e61ea3421f9a37113fb4e049c3", p.salt)
        assertTrue(p.isComplete)
        // 秒 → 毫秒
        assertEquals(1797860616000L, p.timestampMs())
        // 往返：编回去必须和抓包原文一模一样
        assertEquals(raw, p.encode())
    }

    @Test
    fun `抓包里的原始头带 Bearer 前缀也能解`() {
        val plain = "1797875527:8uZKfjXWpnrnJMbI:1a2b3c4d5e6f7a8b9c0d1e2f3a4b5c6d:834fe7e61ea3421f9a37113fb4e049c3"
        val b64 = java.util.Base64.getEncoder().encodeToString(plain.toByteArray(Charsets.UTF_8))
        val raw = "Bearer $b64"
        val p = SecondClassAuth.parse(raw)
        assertNotNull(p)
        assertEquals("1797875527", p?.timestamp)
        assertEquals("8uZKfjXWpnrnJMbI", p?.sessionKey)
        assertTrue(SecondClassAuth.looksLike(raw))
    }

    @Test
    fun `非法值不认`() {
        assertNull(SecondClassAuth.parse(""))
        assertNull(SecondClassAuth.parse("hello"))
        assertNull(SecondClassAuth.parse("1:2:3"))
        assertFalse(SecondClassAuth.looksLike("Basic dXNlcjpwYXNz"))
        // 只有两段算不完整：不要拿半截签名去打接口。
        assertNull(SecondClassAuth.parse("1797860616:abcd"))
    }

    @Test
    fun `序列化往返`() {
        val p = SecondClassAuth.Parts("1797860616", "lImHNpYNOMlDuMnv", "f87d54c5", "834fe7e6")
        val round = SecondClassAuth.deserialize(SecondClassAuth.serialize(p))
        assertEquals(p, round)
        assertNull(SecondClassAuth.deserialize("bad"))
        assertNull(SecondClassAuth.deserialize("a|b|c"))
    }

    @Test
    fun `超过 25 分钟的会话要重登`() {
        val old = SecondClassAuth.Parts("1797860616", "k", "s", "x")
        val base = old.timestampMs()
        assertFalse(SecondClassAuth.needsRefresh(old, base + 60_000L))
        assertTrue(SecondClassAuth.needsRefresh(old, base + 30 * 60_000L))
    }

    // ---------------- Cookie ----------------

    @Test
    fun `cookie 串解析与合并`() {
        val m = SecondClassSessionStore.parseCookieHeader("JSESSIONID=abc; token=xyz=1 ;;; bad")
        assertEquals("abc", m["JSESSIONID"])
        assertEquals("xyz=1", m["token"])
        assertEquals(2, m.size)
        assertTrue(SecondClassSessionStore.parseCookieHeader("").isEmpty())
    }

    // ---------------- 解析：学分 ----------------

    @Test
    fun `学分总览吃多种字段别名`() {
        val a = SecondClassParser.parseScore(
            JSONObject(
                """{"totalScore":12.5,"requireScore":30,"auditScore":"8","pendingScore":4,"activityScore":10,"courseScore":2.5}""",
            ),
        )
        assertEquals(12.5, a.total, 0.001)
        assertEquals(30.0, a.required, 0.001)
        assertEquals(8.0, a.audited, 0.001)
        assertEquals(4.0, a.pending, 0.001)
        assertEquals(10.0, a.activity, 0.001)
        assertEquals(2.5, a.course, 0.001)

        val b = SecondClassParser.parseScore(JSONObject("""{"score":3,"sumScore":"7.5"}"""))
        assertEquals(3.0, b.total, 0.001)
    }

    @Test
    fun `学分分类统计支持 records 信封`() {
        val root = JSONObject(
            """{"code":200,"data":{"records":[
              {"activityCateId":"c1","activityCateName":"学术科技","score":4,"num":2,"maxScore":6,"color":"#3B82F6"},
              {"id":"c2","name":"志愿服务","score":"1.5","count":"1"}
            ]}}""",
        )
        val list = SecondClassParser.parseCateStats(root)
        assertEquals(2, list.size)
        assertEquals("学术科技", list[0].name)
        assertEquals(4.0, list[0].score, 0.001)
        assertEquals(2, list[0].count)
        assertEquals(6.0, list[0].max, 0.001)
        assertEquals("#3B82F6", list[0].color)
        assertEquals("志愿服务", list[1].name)
        assertEquals(1.5, list[1].score, 0.001)
    }

    @Test
    fun `学年学分带 children`() {
        val root = JSONObject(
            """{"data":[{"schoolYearId":"y1","schoolYearName":"2025-2026","totalScore":8,"requireScore":10,
               "children":[{"termName":"第一学期","totalScore":5},{"termName":"第二学期","totalScore":3}]}]}""",
        )
        val list = SecondClassParser.parseCreditStats(root)
        assertEquals(1, list.size)
        assertEquals(2, list[0].children.size)
        assertEquals("第一学期", list[0].children[0].name)
    }

    @Test
    fun `排行标出本人`() {
        val root = JSONObject(
            """{"data":{"list":[
              {"ranking":1,"studentName":"甲","studentScore":20},
              {"ranking":2,"studentName":"乙","studentUserId":"105d21e2e1514090b059f856246be573","studentScore":18}
            ]}}""",
        )
        val rows = SecondClassParser.parseRank(root, "105d21e2e1514090b059f856246be573")
        assertEquals(2, rows.size)
        assertFalse(rows[0].me)
        assertTrue(rows[1].me)
        assertEquals(18.0, rows[1].score, 0.001)
    }

    // ---------------- 解析：活动 ----------------

    @Test
    fun `活动分页取 records 并判有下一页`() {
        val root = JSONObject(
            """{"code":200,"data":{"records":[
              {"activityId":"a1","activityName":"程序设计大赛","startTime":"2026-12-25 19:00:00",
               "endTime":"2026-12-25 21:00:00","obtainScore":2,"signUpNum":30,"quotaNum":50,
               "signUpState":1,"isCollect":true,"activityCateName":"学术科技"},
              {"id":"a2","title":"志愿清扫","score":"1"}
            ],"total":2,"pages":1,"current":1}}""",
        )
        val list = SecondClassParser.parseActivityPage(root)
        assertEquals(2, list.size)
        val a = list[0]
        assertEquals("a1", a.id)
        assertEquals("程序设计大赛", a.title)
        assertEquals(2.0, a.score, 0.001)
        assertEquals(30, a.joined)
        assertEquals(50, a.capacity)
        assertEquals(0.6f, a.fillRate, 0.001f)
        assertEquals("学术科技", a.cateName)
        assertTrue(a.collected)
        assertEquals("已报名", a.signUpStateText)
        // 第二行只有最小字段集，也不能崩
        assertEquals("a2", list[1].id)
        assertEquals(1.0, list[1].score, 0.001)
    }

    @Test
    fun `活动状态与名额`() {
        val a = ScActivity(
            id = "x", title = "t",
            startTime = "2020-01-01 09:00:00", endTime = "2020-01-01 10:00:00",
            capacity = 0,
        )
        assertTrue(a.ended)
        assertFalse(a.running)
        assertEquals(0f, a.fillRate, 0.0001f)

        val b = ScActivity(
            startTime = "2020-01-01 09:00:00", endTime = "2999-01-01 10:00:00",
            joined = 99, capacity = 10,
        )
        assertTrue(b.running)
        // 超出名额也不能算出 >1 的进度
        assertEquals(1f, b.fillRate, 0.0001f)
    }

    @Test
    fun `报名状态枚举`() {
        assertEquals("可报名", ScActivity(signUpState = 0).signUpStateText)
        assertEquals("已报名", ScActivity(signUpState = 1).signUpStateText)
        assertEquals("名额已满", ScActivity(signUpState = 5).signUpStateText)
        // 未知枚举 + 已报名标记 → 以标记为准
        assertEquals("已报名", ScActivity(signUpState = -1, signedUp = true).signUpStateText)
        assertEquals("待开放", ScActivity(signUpState = 99).signUpStateText)
    }

    @Test
    fun `签到列表认 type 与文案`() {
        val root = JSONObject(
            """{"data":[{"activityId":"a1","activityName":"讲座","type":0,"startTime":"2026-12-21 19:00:00"},
               {"activityId":"a2","activityName":"沙龙","signType":1}]}""",
        )
        val list = SecondClassParser.parseCheckIns(root)
        assertEquals(2, list.size)
        assertEquals("待签到", list[0].hint)
        assertEquals("待签退", list[1].hint)
    }

    @Test
    fun `徽标单值接口`() {
        assertEquals(5, SecondClassParser.numberOf(JSONObject("""{"data":5}""")))
        assertEquals(7, SecondClassParser.numberOf(JSONObject("""{"data":{"count":7}}""")))
        assertEquals(0, SecondClassParser.numberOf(JSONObject("""{"data":null}""")))
        assertTrue(SecondClassParser.parseBool(JSONObject("""{"data":true}""")))
        assertFalse(SecondClassParser.parseBool(JSONObject("""{"data":0}""")))
    }

    @Test
    fun `字典接口兼容 id name 与 value label`() {
        val root = JSONObject(
            """{"data":[{"id":"t1","name":"2026-2027-1"},
               {"value":"t2","label":"2025-2026-2"},
               {"termId":"t3","termName":"2024-2025-1"}]}""",
        )
        val list = SecondClassParser.parseOptions(root)
        assertEquals(3, list.size)
        assertEquals("t1", list[0].id)
        assertEquals("t2", list[1].id)
        assertEquals("2025-2026-2", list[1].name)
        assertEquals("t3", list[2].id)
    }

    @Test
    fun `空响应不抛异常`() {
        val empty = JSONObject("{}")
        assertEquals(0.0, SecondClassParser.parseScore(empty).total, 0.001)
        assertTrue(SecondClassParser.parseCateStats(empty).isEmpty())
        assertTrue(SecondClassParser.parseCreditStats(empty).isEmpty())
        assertTrue(SecondClassParser.parseActivityPage(empty).isEmpty())
        assertTrue(SecondClassParser.parseCheckIns(empty).isEmpty())
        assertTrue(SecondClassParser.parseOptions(empty).isEmpty())
        assertTrue(SecondClassParser.parseRank(empty, "u").isEmpty())
    }

    // ---------------- 时间 ----------------

    @Test
    fun `接口时间四种写法`() {
        val a = parseApiTime("2026-12-21 19:30:00")
        val b = parseApiTime("2026-12-21T19:30:00")
        val c = parseApiTime("2026/12/21 19:30:00")
        assertEquals(a, b)
        assertEquals(a, c)
        assertEquals(a, parseApiTime("2026-12-21 19:30"))
        assertTrue(a > 0L)
        assertEquals(0L, parseApiTime(""))
        assertEquals(0L, parseApiTime("0000-00-00 00:00:00"))
        // 13 位毫秒时间戳原样返回
        assertEquals(1797860616000L, parseApiTime("1797860616000"))
    }

    @Test
    fun `列表里的短时间`() {
        assertEquals("12-21 19:30", shortTime("2026-12-21 19:30:00"))
        assertEquals("12-21 19:30", shortTime("2026/12/21 19:30:00"))
        // 太短的原样返回，不吞信息
        assertEquals("待定", shortTime("待定"))
    }

    @Test
    fun `学分数字格式`() {
        assertEquals("12", formatScore(12.0))
        assertEquals("12.5", formatScore(12.5))
        assertEquals("12.35", formatScore(12.345))
        assertEquals("0", formatScore(0.0))
        assertEquals("0.1", formatScore(0.1))
    }

    // ---------------- 快照编解码 ----------------

    @Test
    fun `快照 JSON 往返`() {
        val d = SecondClassData(
            synced = true,
            updatedAt = 1797860616000L,
            sessionValid = true,
            score = com.ptu.campus.data.ScScore(total = 12.5, required = 30.0, pending = 2.0),
            activities = listOf(ScActivity(id = "a1", title = "活动", score = 1.5, capacity = 10, joined = 3)),
            terms = listOf(com.ptu.campus.data.ScOption("t1", "第一学期")),
        )
        val json = SecondClassCodec.toJson(d)
        val back = SecondClassCodec.fromJson(JSONObject(json.toString()))
        assertEquals(d.score, back.score)
        assertEquals(1, back.activities.size)
        assertEquals("活动", back.activities[0].title)
        assertEquals(3, back.activities[0].joined)
        assertEquals("t1", back.terms[0].id)
        assertTrue(back.synced)
        assertEquals(1797860616000L, back.updatedAt)
    }

    @Test
    fun `三态 sessionValid 不丢`() {
        val unknown = SecondClassData(synced = true, sessionValid = null)
        val back = SecondClassCodec.fromJson(SecondClassCodec.toJson(unknown))
        assertNull(back.sessionValid)

        val bad = SecondClassCodec.fromJson(SecondClassCodec.toJson(SecondClassData(sessionValid = false)))
        assertEquals(false, bad.sessionValid)
    }

    @Test
    fun `坏条目只丢自己不连累整份快照`() {
        val raw = JSONObject(
            """{"synced":true,"activities":[null,"not-an-object",{"id":"ok","title":"好"}]}""",
        )
        val d = SecondClassCodec.fromJson(raw)
        assertEquals(1, d.activities.size)
        assertEquals("好", d.activities[0].title)
    }

    // ---------------- 身份识别 ----------------

    @Test
    fun `从 URL 认出学生与学校 id`() {
        val uid = "105d21e2e1514090b059f856246be573"
        val sid = "2c59acbb385d11eb9ded00163e0e0cc2"
        assertEquals(uid to sid, extractIdentity("/sc_basic/student_score/user/$uid?schoolId=$sid"))
        assertEquals(uid to "", extractIdentity("/activity/activity/page/student_user/$uid?page=1&rows=6"))
        assertEquals("" to sid, extractIdentity("https://wx.cezone.cn/wechat/#/ptu/login?schoolId=$sid"))
        assertNull(extractIdentity("https://wx.cezone.cn/wechat/"))
        assertNull(extractIdentity(""))
    }
}
