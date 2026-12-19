package com.ptu.campus

import com.ptu.campus.net.LibRule
import com.ptu.campus.net.LibRules
import com.ptu.campus.net.LibSlotPlanner
import com.ptu.campus.net.LibtopClient
import com.ptu.campus.net.LibtopParser
import com.ptu.campus.net.LibtopResult
import com.ptu.campus.net.OpacClient
import java.time.LocalDate
import java.time.LocalDateTime
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 图书馆功能单测：解析层、规则选择、时段规划、客户端请求形状。
 * 全部使用合成数据（不含任何真实姓名、学号、手机号或 token）。
 */
class LibraryTest {

    @get:Rule
    val server = MockWebServer()

    private val today: LocalDate = LocalDate.of(2026, 12, 19)

    // ---------------- 解析 ----------------

    private val spacesJson = """
        {"content":[
          {"id":"ic-room","icname":"研讨室","campusCode":"3","sortid":2,"needReserve":0,
           "summary":"<p>供小组讨论使用&nbsp;</p>",
           "reserveruleList":[
             {"name":"研讨室规则-教师","openTime":"07:00:00","closeTime":"21:00:00","timeunit":"2",
              "minunit":"1","maxunit":"4","minparti":"1","maxparti":"4","minSign":"1",
              "identlimits":"[\"教师\",\"工作人员\"]","maxReserverDateOfDay":"7","numWeek":"7"},
             {"name":"研讨室规则-学生","openTime":"07:00:00","closeTime":"21:00:00","timeunit":"2",
              "minunit":"1","maxunit":"4","minparti":"3","maxparti":"4","minSign":"3",
              "identlimits":"[\"学生\"]","maxReserverDateOfDay":"7","numWeek":"4"}]},
          {"id":"ic-quiet","icname":"静音舱","campusCode":"3","sortid":1,"needReserve":0,
           "reserveruleList":[
             {"name":"静音舱规则","openTime":"07:00:00","closeTime":"22:00:00","timeunit":"3",
              "minunit":"30","maxunit":"120","minparti":"1","maxparti":"4","minSign":"1",
              "identlimits":"[\"学生\",\"教师\",\"工作人员\"]","maxReserverDateOfDay":"7","numWeek":"5"}]}
        ],"totalElements":2}
    """.trimIndent()

    @Test
    fun parseSpaces_sortsBySortIdAndReadsRules() {
        val spaces = LibtopParser.parseSpaces(spacesJson)
        assertEquals(2, spaces.size)
        assertEquals("静音舱", spaces[0].name)
        assertEquals("研讨室", spaces[1].name)
        assertEquals(1, spaces[0].rules.size)
        assertEquals(2, spaces[1].rules.size)
        assertEquals(listOf("学生"), spaces[1].rules[1].identLimits)
        assertEquals("供小组讨论使用", spaces[1].summary)
        assertEquals(7, spaces[1].rules[0].maxReserveDays)
    }

    @Test
    fun parseSpaces_ruleFieldsUseDefaultsWhenMissing() {
        val rule = LibtopParser.parseRule(JSONObject("""{"name":"x"}"""))
        assertNotNull(rule)
        assertEquals("07:00:00", rule!!.openTime)
        assertEquals("21:00:00", rule.closeTime)
        assertEquals("2", rule.timeUnit)
        assertEquals(7, rule.maxReserveDays)
        assertEquals("不限", rule.identText())
    }

    @Test
    fun parseSpaces_identLimitsFallsBackToDelimitedText() {
        val rule = LibtopParser.parseRule(JSONObject("""{"identlimits":"学生、教师"}"""))
        assertEquals(listOf("学生", "教师"), rule!!.identLimits)
    }

    @Test
    fun parseRoomsPage_readsContentAndTotal() {
        val json = """
            {"content":[{"id":"r1","name":"研讨室-508","area":"11","floor":"5","information":"南区",
              "description":"<div>安静</div>",
              "ic":{"id":"ic-room","icname":"研讨室","campusCode":"3",
                "reserveruleList":[{"name":"学生","timeunit":"2","minunit":"1","maxunit":"4","identlimits":"[\"学生\"]"}]}}],
             "totalElements":6}
        """.trimIndent()
        val page = LibtopParser.parseRoomsPage(json)
        assertEquals(1, page.items.size)
        assertEquals(6, page.total)
        val room = page.items[0]
        assertEquals("研讨室-508", room.name)
        assertEquals("安静", room.description)
        assertEquals("ic-room", room.icId)
        assertEquals(1, room.rules.size)
    }

    @Test
    fun parseReservesPage_keepsRawForCancel() {
        val json = """
            {"content":[{"id":"rv1","roomName":"静音舱-201","startDate":"2026-12-19 14:00:00",
              "endDate":"2026-12-19 15:00:00","createTime":"2026-12-18 09:00:00",
              "handlingStatusId":"2","openPass":"","minparti":1,"maxparti":4,"numberCurrent":2}],
             "totalElements":1}
        """.trimIndent()
        val page = LibtopParser.parseReservesPage(json)
        assertEquals(1, page.total)
        val r = page.items[0]
        assertEquals("2", r.statusId)
        assertFalse(r.isCancelled)
        assertNotNull(r.raw)
        assertTrue(LibtopParser.parseReservesPage("""{"content":[]}""").items.isEmpty())
    }

    @Test
    fun parseReserve_flagsCancelledStates() {
        val r = LibtopParser.parseReserve(JSONObject("""{"id":"a","handlingStatusId":"4"}"""))
        assertTrue(r.isCancelled)
        val bad = LibtopParser.parseReserve(JSONObject("""{"id":"b","handlingStatusId":"3"}"""))
        assertTrue(bad.isCancelled)
    }

    @Test
    fun parseBusySlots_acceptsArrayAndContentWrapper() {
        val arr = """[{"id":"1","startDate":"2026-12-19 14:00:00","endDate":"2026-12-19 16:00:00"}]"""
        val wrapped = """{"content":[{"id":"2","startDate":"2026-12-19 09:00:00","endDate":"2026-12-19 10:00:00"}]}"""
        assertEquals(1, LibtopParser.parseBusySlots(arr).size)
        assertEquals(1, LibtopParser.parseBusySlots(wrapped).size)
        assertEquals(emptyList<Any>(), LibtopParser.parseBusySlots("{}"))
        assertEquals("2026-12-19 14:00:00", LibtopParser.parseBusySlots(arr)[0].startDate)
    }

    @Test
    fun parseDict_mapsValueToLabel() {
        val json = """{"content":[{"value":"1","label":"等待审核"},{"value":"2","label":"审核通过"}]}"""
        assertEquals("等待审核", LibtopParser.parseDict(json)["1"])
        assertEquals("审核通过", LibtopParser.parseDict(json)["2"])
    }

    @Test
    fun parseAuth_handlesBothLoginAndAuthInfoShapes() {
        val login = """
            {"accessToken":"at","token":"Bearer jwt",
             "user":{"permissions":["reserve:add"],"roles":[],
               "user":{"id":"u1","name":"张三","username":"2026000001","identCode":"xs",
                 "dept":{"name":"测试学院"},"isBlacklist":"0","violationsCount":0}}}
        """.trimIndent()
        val s = LibtopParser.parseAuth(login)
        assertNotNull(s)
        assertEquals("Bearer jwt", s!!.token)
        assertEquals("u1", s.user.id)
        assertEquals("测试学院", s.user.deptName)
        assertEquals("学生", s.user.identText)
        assertEquals(listOf("reserve:add"), s.permissions)

        val info = """{"permissions":[],"user":{"id":"u2","name":"李四","username":"T001","identCode":"js"}}"""
        val s2 = LibtopParser.parseAuth(info, fallbackToken = "Bearer kept")
        assertNotNull(s2)
        assertEquals("Bearer kept", s2!!.token)
        assertEquals("教师", s2.user.identText)

        assertNull(LibtopParser.parseAuth("""{"user":{}}"""))
        assertNull(LibtopParser.parseAuth("""{"user":{"id":"u3"}}"""))
    }

    // ---------------- 规则与时段 ----------------

    @Test
    fun rulesForUser_prefersMatchingIdentity() {
        val teacher = LibRule(name = "t", identLimits = listOf("教师", "工作人员"), minParti = 1)
        val student = LibRule(name = "s", identLimits = listOf("学生"), minParti = 3)
        assertEquals("s", LibRules.forUser(listOf(teacher, student), "xs")?.name)
        assertEquals("t", LibRules.forUser(listOf(teacher, student), "js")?.name)
        assertEquals("t", LibRules.forUser(listOf(teacher, student), "gzry")?.name)
        // 身份不明或规则不匹配时回退第一条
        assertEquals("t", LibRules.forUser(listOf(teacher, student), "unknown")?.name)
        assertNull(LibRules.forUser(emptyList(), "xs"))
    }

    @Test
    fun durationConversion_hourAndMinuteRules() {
        val hourRule = LibRule(timeUnit = "2", minUnit = 1, maxUnit = 4)
        assertEquals(60, LibSlotPlanner.stepMinutes(hourRule))
        assertEquals(60, LibSlotPlanner.minDuration(hourRule))
        assertEquals(240, LibSlotPlanner.maxDuration(hourRule))
        assertEquals("1 小时–4 小时", hourRule.durationText())

        val minuteRule = LibRule(timeUnit = "3", minUnit = 30, maxUnit = 120)
        assertEquals(30, LibSlotPlanner.stepMinutes(minuteRule))
        assertEquals(30, LibSlotPlanner.minDuration(minuteRule))
        assertEquals(120, LibSlotPlanner.maxDuration(minuteRule))
        assertEquals("30 分钟–2 小时", minuteRule.durationText())

        val unknown = LibRule(timeUnit = "9")
        assertFalse(LibSlotPlanner.isSupported(unknown))
        assertEquals(emptyList<Int>(), LibSlotPlanner.startOptions(unknown))
    }

    @Test
    fun startAndEndOptions_hourRule() {
        val rule = LibRule(openTime = "07:00:00", closeTime = "21:00:00", timeUnit = "2", minUnit = 1, maxUnit = 4)
        val starts = LibSlotPlanner.startOptions(rule)
        assertEquals(420, starts.first())
        assertEquals(20 * 60, starts.last())
        assertEquals(14, starts.size)

        val ends = LibSlotPlanner.endOptions(rule, 20 * 60)
        assertEquals(listOf(21 * 60), ends)

        val full = LibSlotPlanner.endOptions(rule, 8 * 60)
        assertEquals(listOf(9 * 60, 10 * 60, 11 * 60, 12 * 60), full)
    }

    @Test
    fun startAndEndOptions_minuteRule() {
        val rule = LibRule(openTime = "07:00:00", closeTime = "22:00:00", timeUnit = "3", minUnit = 30, maxUnit = 120)
        val ends = LibSlotPlanner.endOptions(rule, 14 * 60)
        assertEquals(listOf(14 * 60 + 30, 15 * 60, 15 * 60 + 30, 16 * 60), ends)
        assertTrue(LibSlotPlanner.startOptions(rule).contains(13 * 60 + 30))
    }

    @Test
    fun dates_respectMaxReserveDays() {
        val rule = LibRule(maxReserveDays = 7)
        val dates = LibSlotPlanner.dates(rule, today)
        assertEquals(7, dates.size)
        assertEquals(today, dates.first())
        assertEquals(today.plusDays(6), dates.last())
        assertEquals(1, LibSlotPlanner.dates(LibRule(maxReserveDays = 0), today).size)
        assertEquals(31, LibSlotPlanner.dates(LibRule(maxReserveDays = 99), today).size)
    }

    @Test
    fun validate_rejectsOutOfRangeAndMisalignedSlots() {
        val rule = LibRule(openTime = "07:00:00", closeTime = "21:00:00", timeUnit = "2", minUnit = 1, maxUnit = 4)
        assertNull(LibSlotPlanner.validate(rule, today, 9 * 60, 11 * 60, today))

        assertTrue(LibSlotPlanner.validate(rule, today.plusDays(7), 9 * 60, 10 * 60, today)!!.contains("7 天"))
        assertTrue(LibSlotPlanner.validate(rule, today, 6 * 60, 7 * 60, today)!!.contains("开放时间"))
        assertTrue(LibSlotPlanner.validate(rule, today, 20 * 60, 22 * 60, today)!!.contains("开放时间"))
        assertTrue(LibSlotPlanner.validate(rule, today, 10 * 60, 10 * 60, today)!!.contains("晚于"))
        assertTrue(LibSlotPlanner.validate(rule, today, 9 * 60, 9 * 60 + 30, today)!!.contains("1 小时"))
        assertTrue(LibSlotPlanner.validate(rule, today, 9 * 60 + 30, 10 * 60 + 30, today)!!.contains("开始时间"))
        assertTrue(LibSlotPlanner.validate(rule, today, 8 * 60, 9 * 60, today, nowMinutes = 9 * 60)!!.contains("已开始"))
    }

    @Test
    fun validate_minuteRuleAcceptsThirtyMinuteSteps() {
        val rule = LibRule(openTime = "07:00:00", closeTime = "22:00:00", timeUnit = "3", minUnit = 30, maxUnit = 120)
        assertNull(LibSlotPlanner.validate(rule, today, 14 * 60, 14 * 60 + 30, today))
        assertNull(LibSlotPlanner.validate(rule, today, 13 * 60 + 30, 15 * 60 + 30, today))
        assertTrue(LibSlotPlanner.validate(rule, today, 14 * 60, 16 * 60 + 30, today)!!.contains("30 分钟–2 小时"))
        assertTrue(LibSlotPlanner.validate(rule, today, 14 * 60, 14 * 60 + 45, today)!!.contains("整数倍"))
    }

    @Test
    fun overlaps_detectsCollisionsAndIgnoresBrokenSlots() {
        val busy = listOf(
            com.ptu.campus.net.LibBusySlot("1", "2026-12-19 14:00:00", "2026-12-19 16:00:00"),
            com.ptu.campus.net.LibBusySlot("2", "", ""),
        )
        assertTrue(LibSlotPlanner.overlaps(busy, today, 15 * 60, 17 * 60))
        assertTrue(LibSlotPlanner.overlaps(busy, today, 13 * 60, 14 * 60 + 30))
        assertFalse(LibSlotPlanner.overlaps(busy, today, 16 * 60, 17 * 60))
        assertFalse(LibSlotPlanner.overlaps(busy, today, 9 * 60, 10 * 60))
    }

    @Test
    fun parseDateTime_acceptsBothFormats() {
        assertEquals(LocalDateTime.of(2026, 12, 19, 14, 30, 5),
            LibSlotPlanner.parseDateTime("2026-12-19 14:30:05"))
        assertEquals(LocalDateTime.of(2026, 12, 19, 14, 30),
            LibSlotPlanner.parseDateTime("2026-12-19 14:30"))
        assertNull(LibSlotPlanner.parseDateTime(""))
        assertNull(LibSlotPlanner.parseDateTime("2026/12/19 14:30"))
    }

    @Test
    fun formatting_helpers() {
        assertEquals("07:00", LibSlotPlanner.fmt(420))
        assertEquals("00:00", LibSlotPlanner.fmt(-5))
        assertEquals("2026-12-19 14:30:00", LibSlotPlanner.apiDateTime(today, 14 * 60 + 30))
        assertEquals("2026-12-19 23:59:59", LibSlotPlanner.dayEnd(today))
        assertEquals("今天", LibSlotPlanner.dayLabel(today, today))
        assertEquals("明天", LibSlotPlanner.dayLabel(today.plusDays(1), today))
        assertEquals("后天", LibSlotPlanner.dayLabel(today.plusDays(2), today))
        assertEquals("周二", LibSlotPlanner.dayLabel(today.plusDays(3), today))
        assertEquals("1 小时", LibSlotPlanner.durationText(60))
        assertEquals("1小时30分钟", LibSlotPlanner.durationText(90))
        assertEquals("45 分钟", LibSlotPlanner.durationText(45))
        assertEquals(420, LibSlotPlanner.parseClock("07:00:00"))
        assertEquals(24 * 60, LibSlotPlanner.parseClock("24:00"))
        assertNull(LibSlotPlanner.parseClock("24:30"))
        assertNull(LibSlotPlanner.parseClock("bad"))
    }

    // ---------------- 客户端请求形状 ----------------

    private fun client(token: String = "Bearer test-token") =
        LibtopClient.forTest(server.url("/").toString(), token)

    @Test
    fun spaces_getsStatusOneAndSendsAuthorization() {
        server.enqueue(MockResponse().setResponseCode(200).setBody(spacesJson))
        val r = client().spaces()
        assertTrue(r is LibtopResult.Ok)
        val req = server.takeRequest()
        assertEquals("/api/ic/icAllList?status=1", req.path)
        assertEquals("Bearer test-token", req.getHeader("Authorization"))
        assertEquals(LibtopClient.UA, req.getHeader("User-Agent"))
        assertEquals(2, ((r as LibtopResult.Ok).value).size)
    }

    @Test
    fun rooms_postsCriteriaAndPage() {
        server.enqueue(MockResponse().setResponseCode(200).setBody(
            """{"content":[{"id":"r1","name":"静音舱-201"}],"totalElements":14}"""
        ))
        val r = client().rooms("ic1", page = 0, size = 20, name = " 201 ")
        assertTrue(r is LibtopResult.Ok)
        assertEquals(14, ((r as LibtopResult.Ok).value).total)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/room/query", req.path)
        assertTrue(req.getHeader("Content-Type")!!.startsWith("application/json"))
        val body = JSONObject(req.body.readUtf8())
        assertEquals("ic1", body.getJSONObject("criteria").getString("icId"))
        assertEquals("201", body.getJSONObject("criteria").getString("name"))
        assertEquals(0, body.getJSONObject("page").getInt("page"))
        assertEquals(20, body.getJSONObject("page").getInt("size"))
    }

    @Test
    fun rooms_omitsNameWhenBlank() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"content":[],"totalElements":0}"""))
        client().rooms("ic1", page = 1, size = 20)
        val body = JSONObject(server.takeRequest().body.readUtf8())
        assertFalse(body.getJSONObject("criteria").has("name"))
    }

    @Test
    fun reserves_sendsPagingAndSort() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"content":[],"totalElements":0}"""))
        client().reserves(page = 2)
        assertEquals("/api/my/reserve/list?page=2&size=10&sort=create_time,desc", server.takeRequest().path)
    }

    @Test
    fun busySlots_postsRoomAndDateRange() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""[]"""))
        client().busySlots("静音舱", "静音舱-201", today)
        val body = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals("静音舱", body.getString("icname"))
        assertEquals("静音舱-201", body.getString("roomName"))
        assertTrue(body.getString("startDate").startsWith("2026-12-19 "))
        assertTrue(body.getString("startDate").endsWith(":00"))
        assertEquals("2026-12-19 23:59:59", body.getString("endDate"))
    }

    @Test
    fun createReserve_postsFrontendShapedBody() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"message":"提交成功"}"""))
        val r = client().createReserve("room1", "user1", today, 14 * 60, 16 * 60)
        assertTrue(r is LibtopResult.Ok)
        assertEquals("提交成功", (r as LibtopResult.Ok).value)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/reserve", req.path)
        val body = JSONObject(req.body.readUtf8())
        assertEquals(0, body.getJSONArray("askUserIds").length())
        assertEquals("user1", body.getJSONObject("user").getString("id"))
        assertEquals("room1", body.getJSONObject("room").getString("id"))
        assertEquals(0, body.getInt("canRenew"))
        assertEquals(0, body.getJSONArray("devices").length())
        assertEquals("2026-12-19 14:00:00", body.getString("startDate"))
        assertEquals("2026-12-19 16:00:00", body.getString("endDate"))
    }

    @Test
    fun createReserve_successMessageFallbackWhenBodyEmpty() {
        server.enqueue(MockResponse().setResponseCode(200).setBody(""))
        val r = client().createReserve("room1", "user1", today, 14 * 60, 15 * 60)
        assertEquals("提交成功", (r as LibtopResult.Ok).value)
    }

    @Test
    fun cancelReserve_putsSameObjectWithStatusFour() {
        val raw = JSONObject("""{"id":"rv1","handlingStatusId":"2","roomName":"静音舱-201"}""")
        val reserve = LibtopParser.parseReserve(raw)
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"message":"操作成功"}"""))
        val r = client().cancelReserve(reserve)
        assertTrue(r is LibtopResult.Ok)
        val req = server.takeRequest()
        assertEquals("PUT", req.method)
        assertEquals("/api/my/reserve", req.path)
        val body = JSONObject(req.body.readUtf8())
        assertEquals(4, body.getInt("handlingStatusId"))
        assertEquals("rv1", body.getString("id"))
        assertEquals("静音舱-201", body.getString("roomName"))
    }

    @Test
    fun cancelReserve_withoutRawFails() {
        val r = client().cancelReserve(com.ptu.campus.net.LibReserve(id = "x"))
        assertTrue(r is LibtopResult.Err)
        assertFalse((r as LibtopResult.Err).unauthorized)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun unauthorizedResponseIsFlagged() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"unauthorized"}"""))
        val r = client().reserves(page = 0)
        assertTrue(r is LibtopResult.Err)
        assertTrue((r as LibtopResult.Err).unauthorized)
        assertTrue(r.message.contains("登录已过期"))
    }

    @Test
    fun httpErrorCarriesStatusAndMessage() {
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"message":"服务异常"}"""))
        val r = client().dict("campus")
        assertTrue(r is LibtopResult.Err)
        assertTrue((r as LibtopResult.Err).message.contains("500"))
        assertTrue((r as LibtopResult.Err).message.contains("服务异常"))
        assertFalse(r.unauthorized)
    }

    @Test
    fun exchangeTicket_usesCodeQuery() {
        server.enqueue(MockResponse().setResponseCode(200).setBody(
            """{"token":"Bearer new","user":{"user":{"id":"u9","name":"王五","identCode":"xs"}}}"""
        ))
        val r = client("").exchangeTicket("tk 1")
        assertTrue(r is LibtopResult.Ok)
        assertEquals("Bearer new", (r as LibtopResult.Ok).value.token)
        assertEquals("/auth/login/code?code=tk+1", server.takeRequest().path)
    }

    @Test
    fun authInfo_requiresTokenInBodyOrFallback() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"user":{"id":"u1","name":"张三"}}"""))
        val r = client().authInfo()
        assertTrue(r is LibtopResult.Ok)
        assertEquals("Bearer test-token", (r as LibtopResult.Ok).value.token)
        assertEquals("张三", r.value.user.name)
    }

    @Test
    fun spaces_survivesNonJsonBody() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>oops</html>"))
        val r = client().spaces()
        assertTrue(r is LibtopResult.Err)
        assertTrue((r as LibtopResult.Err).message.contains("网络请求失败"))
    }

    // ---------------- OPAC 检索 ----------------

    @Test
    fun opacSearch_parsesItemsAndTotal() {
        server.enqueue(MockResponse().setResponseCode(200).setBody(
            """
            {"success":true,"message":"","errCode":200,
             "data":{"numFound":65,"searchResult":[
               {"recordId":1001,"title":"测试图书","author":"作者甲","publisher":"测试出版社",
                "publishYear":2020,"isbn":"9780000000001","callNo":"G634/1","docName":"图书",
                "adstract":"<p>摘要内容</p>","physicalCount":3},
               {"recordId":0,"title":"","author":""}
             ]}}
            """.trimIndent()
        ))
        val r = OpacClient.forTest(server.url("/").toString()).search("测试", 1)
        assertTrue(r is LibtopResult.Ok)
        val page = (r as LibtopResult.Ok).value
        assertEquals(65, page.total)
        assertEquals(1, page.items.size)
        val b = page.items[0]
        assertEquals(1001L, b.recordId)
        assertEquals("测试图书", b.title)
        assertEquals("作者甲", b.author)
        assertEquals("摘要内容", b.abstractText)
        assertEquals(3, b.physicalCount)
        assertTrue(b.hasPhysical)

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/find/unify/search", req.path)
        assertEquals("201421", req.getHeader("groupCode"))
        val body = JSONObject(req.body.readUtf8())
        assertEquals("测试", body.getString("searchFieldContent"))
        assertEquals("keyWord", body.getString("searchField"))
        assertEquals(1, body.getInt("page"))
        assertEquals(10, body.getInt("rows"))
    }

    @Test
    fun opacSearch_failureReturnsServerMessage() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"success":false,"message":"检索条件过于复杂"}"""))
        val r = OpacClient.forTest(server.url("/").toString()).search("x", 1)
        assertTrue(r is LibtopResult.Err)
        assertEquals("检索条件过于复杂", (r as LibtopResult.Err).message)
    }

    @Test
    fun opacSearch_blankKeywordShortCircuits() {
        val r = OpacClient.forTest(server.url("/").toString()).search("   ", 1)
        assertTrue(r is LibtopResult.Err)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun opacEnrich_mergesCountsByRecordId() {
        val books = listOf(
            OpacClient.Book(recordId = 1, title = "A"),
            OpacClient.Book(recordId = 2, title = "B"),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody(
            """{"success":true,"data":{"1":{"onShelfCount":2,"eCount":1},"2":{"onShelfCount":0,"eCount":0}}}"""
        ))
        val out = OpacClient.forTest(server.url("/").toString()).enrich(books)
        assertEquals(2, out.size)
        assertEquals(2, out[0].onShelfCount)
        assertEquals(1, out[0].eCount)
        assertEquals(0, out[1].onShelfCount)
        val req = server.takeRequest()
        assertEquals("/find/unify/getPItemAndOnShelfCountAndDuxiuImageUrl", req.path)
        val body = JSONObject(req.body.readUtf8())
        assertEquals(2, body.getJSONArray("items").length())
        assertTrue(out[0].hasOnShelf)
        assertTrue(out[0].hasEbook)
        assertFalse(out[1].hasOnShelf)
    }
}
