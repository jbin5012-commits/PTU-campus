package com.ptu.campus.shared.cpdaily

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 今日校园协议层单测：解析 / 报文拼装 / Cookie / 时段 / 文案。
 * 加密本身在 iOS（CommonCrypto）与 Android（JCE）各自实现，这里只锁定参数与明文。
 */
class CpdailyProtoTest {

    // ────────────────────────────── 任务列表 ──────────────────────────────

    @Test
    fun parseTasksReadsBuckets() {
        val json = """
            {"code":"0","datas":{"unSignedTasks":[
              {"signInstanceWid":"W1","signWid":"S1","taskName":"晚查寝"},
              {"signInstanceWid":"W2","signWid":"S2","taskName":"早查寝"}
            ]}}
        """.trimIndent()
        val tasks = CpdailyProto.parseTasks(json)
        assertEquals(2, tasks.size)
        assertEquals("W1", tasks[0].wid)
        assertEquals("S1", tasks[0].signWid)
        assertEquals("晚查寝", tasks[0].taskName)
        assertEquals("unSignedTasks", tasks[0].bucket)
    }

    @Test
    fun emptyBucketMeansNoTaskToday() {
        val json = """{"code":"0","datas":{"unSignedTasks":[],"codeRcvdTasks":[]}}"""
        assertTrue(CpdailyProto.parseTasks(json).isEmpty())
    }

    @Test
    fun unknownShapeFallsBackToRecursiveWalk() {
        val json = """{"result":{"items":[{"signInstanceWid":"W9","instanceSignWid":"S9"}]}}"""
        val tasks = CpdailyProto.parseTasks(json)
        assertEquals(1, tasks.size)
        assertEquals("W9", tasks[0].wid)
        assertEquals("S9", tasks[0].signWid)
    }

    @Test
    fun duplicateTasksAreCollapsed() {
        val json = """
            {"datas":{"tasks":[
              {"signInstanceWid":"W1","signWid":"S1"},
              {"signInstanceWid":"W1","signWid":"S1"}
            ]}}
        """.trimIndent()
        assertEquals(1, CpdailyProto.parseTasks(json).size)
    }

    @Test
    fun brokenJsonIsEmptyNotCrash() {
        assertTrue(CpdailyProto.parseTasks("not json at all").isEmpty())
        assertTrue(CpdailyProto.parseTasks("").isEmpty())
    }

    // ────────────────────────────── 详情 ──────────────────────────────

    private val detailJson = """
        {"code":"0","datas":{
          "taskName":"晚查寝","signStatus":"1",
          "singleTaskBeginTime":"2024-03-05 21:50",
          "singleTaskEndTime":"2024-03-05 23:10",
          "isPhoto":1,
          "signPlaceSelected":[{"longitude":"119.05","latitude":"25.5","address":"紫霄1号楼","radius":200}],
          "signInstanceWid":"W1"
        }}
    """.trimIndent()

    @Test
    fun parseDetailCarriesEveryField() {
        val d = CpdailyProto.parseDetail(detailJson)
        assertNotNull(d)
        assertEquals("0", d.code)
        assertEquals("晚查寝", d.taskName)
        assertEquals("1", d.signStatus)
        assertTrue(d.signed)
        assertTrue(d.isPhoto)
        assertEquals("紫霄1号楼", d.place)
        assertEquals("2024-03-05 21:50", d.begin)
        assertEquals("2024-03-05 23:10", d.end)
        assertEquals("W1", d.instanceWid)
        assertEquals("119.05", d.placeLon)
        assertEquals("25.5", d.placeLat)
        assertEquals(200.0, d.placeRadius)
    }

    @Test
    fun detailFenceFallsBackToTopLevelFields() {
        val json = """{"code":"0","datas":{"placeLongitude":119.9,"placeLatitude":"25.9","range":300}}"""
        val d = CpdailyProto.parseDetail(json)
        assertNotNull(d)
        assertEquals("119.9", d.placeLon)
        assertEquals("25.9", d.placeLat)
        assertEquals(300.0, d.placeRadius)
    }

    @Test
    fun detailWithoutFenceHasEmptyCoordinates() {
        val d = CpdailyProto.parseDetail("""{"code":"0","datas":{"taskName":"x"}}""")
        assertNotNull(d)
        assertEquals("", d.placeLon)
        assertEquals("", d.placeLat)
        assertEquals(0.0, d.placeRadius)
    }

    @Test
    fun unsignedDetailIsDetected() {
        val json = """{"code":"0","datas":{"signStatus":"0","signTime":""}}"""
        val d = CpdailyProto.parseDetail(json)
        assertNotNull(d)
        assertFalse(d.signed)
    }

    @Test
    fun signTimeAloneCountsAsSigned() {
        val json = """{"code":"0","datas":{"signStatus":"0","signTime":"2024-03-05 22:01"}}"""
        val d = CpdailyProto.parseDetail(json)
        assertNotNull(d)
        assertTrue(d.signed)
    }

    @Test
    fun stringIsPhotoVariants() {
        assertEquals(true, CpdailyProto.parseDetail("""{"datas":{"isPhoto":"1"}}""")?.isPhoto)
        assertEquals(true, CpdailyProto.parseDetail("""{"datas":{"isPhoto":true}}""")?.isPhoto)
        assertEquals(false, CpdailyProto.parseDetail("""{"datas":{"isPhoto":"0"}}""")?.isPhoto)
        assertEquals(false, CpdailyProto.parseDetail("""{"datas":{}}""")?.isPhoto)
    }

    // ────────────────────────────── 提交报文 ──────────────────────────────

    @Test
    fun submitFormJsonMatchesAndroidFieldOrder() {
        val text = CpdailyProto.submitFormJson(
            longitude = 119.053414,
            latitude = 25.512666,
            position = "莆田学院(紫霄校区)",
            photoUrl = "",
            instanceWid = "WID1",
        )
        assertEquals(
            "{\"longitude\":119.053414,\"latitude\":25.512666,\"isMalposition\":0," +
                "\"abnormalReason\":\"\",\"signPhotoUrl\":\"\",\"position\":\"莆田学院(紫霄校区)\"," +
                "\"ticket\":\"\",\"uaIsCpadaily\":true,\"signInstanceWid\":\"WID1\"}",
            text,
        )
    }

    @Test
    fun deviceInfoAndPayloadUseSameDeviceFields() {
        val info = CpdailyProto.deviceInfoJson(
            model = "PHK110",
            deviceId = "DEV-1",
            userId = "2021001",
            lon = 119.05,
            lat = 25.5,
            appVersion = "9.9.28",
            systemVersion = "13",
        )
        assertEquals(
            "{\"systemName\":\"android\",\"systemVersion\":\"13\",\"model\":\"PHK110\"," +
                "\"deviceId\":\"DEV-1\",\"appVersion\":\"9.9.28\",\"lon\":119.05,\"lat\":25.5," +
                "\"userId\":\"2021001\"}",
            info,
        )

        val payload = CpdailyProto.submitPayloadJson(
            model = "PHK110",
            deviceId = "DEV-1",
            userId = "2021001",
            lon = 119.05,
            lat = 25.5,
            appVersion = "9.9.28",
            systemVersion = "13",
            bodyStringCipher = "CIPHER",
        )
        assertTrue(payload.contains("\"bodyString\":\"CIPHER\""))
        assertTrue(payload.contains("\"version\":\"first_v4\""))
        assertTrue(payload.contains("\"calVersion\":\"firstv\""))
        assertTrue(payload.contains("\"systemName\":\"android\""))
    }

    @Test
    fun cpdailyInfoHeaderUsesZeroCoordinates() {
        val info = CpdailyProto.cpdailyInfoJson(model = "PHK110", deviceId = "DEV-1", appVersion = "9.9.28")
        assertEquals(
            "{\"systemName\":\"android\",\"systemVersion\":\"13\",\"model\":\"PHK110\"," +
                "\"deviceId\":\"DEV-1\",\"appVersion\":\"9.9.28\",\"cpdailyVersion\":\"9.9.28\"," +
                "\"lon\":0,\"lat\":0,\"userId\":\"\"}",
            info,
        )
    }

    @Test
    fun envelopeWrapsCipherWithFirstV4() {
        assertEquals(
            "{\"a\":\"AAA BBB\",\"b\":\"first_v4\"}",
            CpdailyProto.envelopeJson("AAA BBB"),
        )
    }

    @Test
    fun smsLoginFormHasFourFields() {
        assertEquals(
            "{\"c\":\"13800001111\",\"d\":\"123456\",\"e\":\"CPDAILY\",\"f\":\"86\"}",
            CpdailyProto.smsLoginFormJson("13800001111", "123456"),
        )
    }

    @Test
    fun jsonEscapingIsStable() {
        val text = CpdailyProto.submitFormJson(1.0, 2.0, "a\"b\\c\n", "", "W")
        assertTrue(text.contains("\"position\":\"a\\\"b\\\\c\\n\""))
    }

    // ────────────────────────────── 表单编码 ──────────────────────────────

    @Test
    fun loginFormBodyMatchesOkHttpFormBody() {
        val body = CpdailyProto.loginFormBody(
            username = "2021001",
            password = "p a&b",
            lt = "LT-123",
            captcha = "",
        )
        assertEquals(
            "username=2021001&password=p+a%26b&lt=LT-123&captcha=&dllt=&mobile=&rememberMe=false",
            body,
        )
    }

    @Test
    fun queryEncodeUsesPercent20ForSpace() {
        assertEquals("a%20b", CpdailyProto.queryEncode("a b"))
        assertEquals("a+b", CpdailyProto.formEncode("a b"))
        assertEquals("%E8%8E%86%E7%94%B0", CpdailyProto.queryEncode("莆田"))
    }

    // ────────────────────────────── Cookie ──────────────────────────────

    @Test
    fun cookieMergeReplacesAndAppends() {
        val merged = CpdailyProto.mergeCookieHeader(
            "JSESSIONID=old; MOD_AUTH_CAS=old",
            listOf("MOD_AUTH_CAS=new; Path=/; HttpOnly", "clientType=cpdaily_student; Path=/"),
        )
        assertEquals("JSESSIONID=old; MOD_AUTH_CAS=new; clientType=cpdaily_student", merged)
    }

    @Test
    fun cookieAttributesAreNotTreatedAsCookies() {
        val merged = CpdailyProto.mergeCookieHeader("", listOf("Path=/", "Expires=Wed", "MOD_AUTH_CAS=x"))
        assertEquals("MOD_AUTH_CAS=x", merged)
    }

    @Test
    fun cookieValueAndCallerWid() {
        val cookie = "clientType=cpdaily_student; MOD_AUTH_CAS=ST-iap:2021001:ST:abc:1700000000"
        assertEquals("ST-iap:2021001:ST:abc:1700000000", CpdailyProto.cookieValue(cookie, "MOD_AUTH_CAS"))
        assertEquals("", CpdailyProto.cookieValue(cookie, "nope"))
        assertEquals("2021001", CpdailyProto.callerWid(cookie))
        assertEquals("", CpdailyProto.callerWid("MOD_AUTH_CAS=abc"))
    }

    @Test
    fun cleanCookieStripsPrefixAndNewlines() {
        val cleaned = CpdailyProto.cleanCookie("  Cookie: A=1;\r\n B=2 \n")
        assertTrue(cleaned.startsWith("A=1;"))
        assertTrue(cleaned.endsWith("B=2"))
        assertFalse(cleaned.contains("\n"))
        assertFalse(cleaned.contains("\r"))
    }

    @Test
    fun safeAccountKeepsIdentifierCharactersOnly() {
        assertEquals("2021001_axcom", CpdailyProto.safeAccount("2021001_a@x.com"))
    }

    // ────────────────────────────── 时段 ──────────────────────────────

    @Test
    fun parseWindowsAcceptsFullWidthSeparators() {
        val windows = CpdailyWindows.parse("21:50-23:10，08：00～08：30")
        assertEquals(2, windows.size)
        assertEquals("21:50-23:10", windows[0].text)
        assertEquals("08:00-08:30", windows[1].text)
    }

    @Test
    fun validateRejectsBadLines() {
        assertNull(CpdailyWindows.validate("21:50-23:10"))
        assertNotNull(CpdailyWindows.validate("21:50"))
        assertNotNull(CpdailyWindows.validate("  "))
        assertEquals("21:50-23:10", CpdailyWindows.normalize("坏行"))
    }

    @Test
    fun inWindowHandlesBothDirections() {
        val normal = CpdailyWindows.parse("21:50-23:10")
        assertFalse(CpdailyWindows.inWindow(normal, 21 * 60 + 40))
        assertTrue(CpdailyWindows.inWindow(normal, 21 * 60 + 50))
        assertTrue(CpdailyWindows.inWindow(normal, 23 * 60 + 10))
        assertFalse(CpdailyWindows.inWindow(normal, 23 * 60 + 11))

        val midnight = CpdailyWindows.parse("23:00-01:00")
        assertTrue(CpdailyWindows.inWindow(midnight, 23 * 60 + 30))
        assertTrue(CpdailyWindows.inWindow(midnight, 30))
        assertFalse(CpdailyWindows.inWindow(midnight, 12 * 60))
    }

    @Test
    fun nextStartAndEndOfCurrent() {
        val windows = CpdailyWindows.parse("21:50-23:10")
        assertEquals(110, CpdailyWindows.nextStartMinutes(windows, 20 * 60))
        assertEquals(1400, CpdailyWindows.nextStartMinutes(windows, 22 * 60 + 30))
        assertEquals(-1, CpdailyWindows.endOfCurrentMinutes(windows, 21 * 60 + 40))
        assertEquals(70, CpdailyWindows.endOfCurrentMinutes(windows, 22 * 60))
        assertEquals(-1, CpdailyWindows.endOfCurrentMinutes(windows, 12 * 60))
    }

    @Test
    fun emptyWindowListMeansAlwaysOpen() {
        assertTrue(CpdailyWindows.inWindow(emptyList(), 0))
        assertEquals(-1, CpdailyWindows.nextStartMinutes(emptyList(), 0))
    }

    // ────────────────────────────── 状态文案 ──────────────────────────────

    @Test
    fun timeOfDayParsesBothShapes() {
        assertEquals(21 * 60 + 50, CpdailyFlow.timeOfDay("2024-03-05 21:50"))
        assertEquals(21 * 60 + 50, CpdailyFlow.timeOfDay("2024-03-05T21:50:00"))
        assertEquals(-1, CpdailyFlow.timeOfDay(""))
        assertEquals("21:50", CpdailyFlow.clockText("2024-03-05 21:50"))
    }

    @Test
    fun windowStateCoversBoundaries() {
        val begin = "2024-03-05 21:50"
        val end = "2024-03-05 23:10"
        assertEquals("before", CpdailyFlow.windowState(begin, end, 21 * 60 + 48))
        assertEquals("ready", CpdailyFlow.windowState(begin, end, 21 * 60 + 49))
        assertEquals("ready", CpdailyFlow.windowState(begin, end, 23 * 60 + 11))
        assertEquals("after", CpdailyFlow.windowState(begin, end, 23 * 60 + 12))
        assertEquals("unknown", CpdailyFlow.windowState("", "", 600))
        assertEquals("未开始（21:50）", CpdailyFlow.windowLabel(begin, end, 20 * 60))
        assertEquals("可提交", CpdailyFlow.windowLabel(begin, end, 22 * 60))
    }

    @Test
    fun authAndSummaryLabels() {
        assertEquals("登录态有效", CpdailyFlow.authLabel(1, true))
        assertEquals("未登录", CpdailyFlow.authLabel(-1, false))
        assertTrue(CpdailyFlow.authLabel(0, true).contains("失效"))
        assertEquals("共 2 个任务，待签 1 个", CpdailyFlow.summary(2, 1))
        assertEquals("今天暂时没有待签任务", CpdailyFlow.summary(0, 0))
        assertEquals("签到成功", CpdailyFlow.kindLabel("sign"))
        assertEquals("其他", CpdailyFlow.kindLabel("whatever"))
    }

    // ────────────────────────────── 坐标 ──────────────────────────────

    @Test
    fun fixed6AlwaysHasSixDecimals() {
        assertEquals("119.053414", CpdailyProto.formatFixed6(119.053414))
        assertEquals("0.000000", CpdailyProto.formatFixed6(0.0))
        assertEquals("-1.500000", CpdailyProto.formatFixed6(-1.5))
        assertEquals("25.512666", CpdailyProto.formatFixed6(25.5126659))
    }

    @Test
    fun jitterIsDeterministicAndBounded() {
        val zero = CpdailyProto.jitter(119.0, 25.0, 0.0, 500.0, 7)
        assertEquals(119.0, zero.longitude)
        assertEquals(25.0, zero.latitude)

        val a = CpdailyProto.jitter(119.05, 25.51, 60.0, 200.0, 42)
        val b = CpdailyProto.jitter(119.05, 25.51, 60.0, 200.0, 42)
        assertEquals(a.longitude, b.longitude)
        assertEquals(a.latitude, b.latitude)
        // 半径上限 = min(60, 200*0.6=120) = 60 米，换算成度约 0.00054。
        assertTrue(kotlin.math.abs(a.longitude - 119.05) < 0.001)
        assertTrue(kotlin.math.abs(a.latitude - 25.51) < 0.001)
    }

    @Test
    fun planLocationPrefersFenceThenDefault() {
        val fence = CpdailyProto.planLocation(
            placeLon = "119.05", placeLat = "25.51", placeAddress = "紫霄1号楼", placeRadius = 200.0,
            jitterMeters = 0.0, defaultLng = 0.0, defaultLat = 0.0, defaultAddress = "", seed = 1,
        )
        assertNotNull(fence)
        assertEquals("signPlaceSelected", fence.source)
        assertEquals("紫霄1号楼", fence.address)

        val fallback = CpdailyProto.planLocation(
            placeLon = "", placeLat = "", placeAddress = "", placeRadius = 0.0,
            jitterMeters = 60.0, defaultLng = 119.053414, defaultLat = 25.512666,
            defaultAddress = "莆田学院(紫霄校区)", seed = 1,
        )
        assertNotNull(fallback)
        assertEquals("default_location", fallback.source)
        assertEquals(119.053414, fallback.longitude)
        assertEquals(25.512666, fallback.latitude)

        assertNull(
            CpdailyProto.planLocation("", "", "", 0.0, 60.0, 0.0, 0.0, "", 1),
        )
    }

    // ────────────────────────────── 响应判定 ──────────────────────────────

    @Test
    fun submitVerdictHandlesBothShapes() {
        val ok = CpdailyProto.submitVerdict("""{"code":"0","datas":{"code":"0","message":"签到成功"}}""")
        assertTrue(ok.ok)
        assertEquals("签到成功", ok.message)

        val okNoInner = CpdailyProto.submitVerdict("""{"code":"0","message":"ok"}""")
        assertTrue(okNoInner.ok)

        val bad = CpdailyProto.submitVerdict("""{"code":"2210010000","message":"签到信息不存在"}""")
        assertFalse(bad.ok)
        assertEquals("签到信息不存在", bad.message)

        val notJson = CpdailyProto.submitVerdict("<html>502</html>")
        assertFalse(notJson.ok)
        assertTrue(notJson.message.contains("502"))
    }

    @Test
    fun classifyFollowsAndroidOrder() {
        assertEquals("risk", CpdailyProto.classify("环境异常，请稍后再试"))
        assertEquals("device", CpdailyProto.classify("设备信息不符"))
        assertEquals("ticket", CpdailyProto.classify("需要验证"))
        assertEquals("network", CpdailyProto.classify("网络连接失败"))
        assertEquals("not_in_window", CpdailyProto.classify("未开始（03-05 21:50）"))
        assertEquals("unknown", CpdailyProto.classify("签到信息不存在"))
        assertEquals(120, CpdailyProto.backoffMinutes("risk"))
        assertEquals(40, CpdailyProto.backoffMinutes("???"))
    }

    @Test
    fun smsEnvelopeParsesStatusAndCountdown() {
        val envelope = CpdailyProto.parseSmsEnvelope(
            """{"errCode":0,"errMsg":"","data":{"status":"200","countdown":"60","tipMsg":"稍后再试"}}""",
        )
        assertEquals("0", envelope.errCode)
        assertEquals("200", envelope.dataStatus)
        assertEquals(60, envelope.countdown)
        assertEquals("稍后再试", envelope.tipMsg)
        assertTrue(CpdailyProto.isSuccessCode(envelope.errCode))
    }

    @Test
    fun smsLoginDataAndValidationFields() {
        val login = CpdailyProto.parseSmsLoginData(
            """{"sessionToken":"ST1","tgc":"TGC1","name":"张三","tenantName":"莆田学院","deviceStatus":"1"}""",
        )
        assertEquals("ST1", login.sessionToken)
        assertEquals("TGC1", login.tgc)
        assertEquals("张三", login.name)
        assertEquals("莆田学院", login.tenantName)

        val validation = CpdailyProto.parseSessionFields("""{"errCode":0,"data":{"tgc":"TGC2"}}""")
        assertEquals("TGC2", validation.tgc)
        assertEquals("", validation.sessionToken)
    }

    @Test
    fun extractUrlFindsNestedPreviewLink() {
        val json = """{"code":"0","datas":{"previewUrl":"https://wecres.example.com/a.png","other":"x"}}"""
        assertEquals("https://wecres.example.com/a.png", CpdailyProto.extractUrl(json))
        assertEquals("", CpdailyProto.extractUrl("""{"code":"0"}"""))
    }

    // ────────────────────────────── 密码学参数 ──────────────────────────────

    @Test
    fun cryptoParametersHaveAndroidLengths() {
        assertEquals(16, CpdailyProto.attAesKeyText.encodeToByteArray().size)
        assertEquals(16, CpdailyProto.smsAesKeyText.encodeToByteArray().size)
        assertEquals(8, CpdailyProto.attDesKeyText.encodeToByteArray().size)
        assertEquals(8, CpdailyProto.cpdInfoDesKeyText.encodeToByteArray().size)
        assertEquals(8, CpdailyProto.smsDesKeyText.encodeToByteArray().size)
        assertEquals("687275383972777238374e7468696661", CpdailyProto.attAesKeyHex())
        assertEquals("6661665559393635396b79656e675452", CpdailyProto.smsAesKeyHex())
        assertEquals("01020304050607080901020304050607", CpdailyProto.attAesIvHex)
        assertEquals("0102030405060708", CpdailyProto.desIvHex)
    }

    @Test
    fun mimeWrapBreaksAtSixtyColumns() {
        val wrapped = CpdailyProto.mimeWrap("A".repeat(130), 60)
        assertEquals(3, wrapped.split(' ').size)
        assertEquals(60, wrapped.split(' ')[0].length)
        assertEquals(10, wrapped.split(' ')[2].length)
        assertEquals("short", CpdailyProto.mimeWrap("short", 60))
    }

    @Test
    fun phoneAndDurationHelpers() {
        assertTrue(CpdailyProto.isPhoneValid("13800001111"))
        assertFalse(CpdailyProto.isPhoneValid("1380000111"))
        assertFalse(CpdailyProto.isPhoneValid("1380000111a"))
        assertEquals("138****1111", CpdailyProto.maskPhone("13800001111"))
        assertEquals("1 小时 0 分", CpdailyProto.humanDuration(3_600_000L))
        assertEquals("5 分 0 秒", CpdailyProto.humanDuration(300_000L))
        assertEquals("7 秒", CpdailyProto.humanDuration(7_000L))
    }

    // ────────────────────────────── 界面状态机（CpdailyFlow）──────────────────────────────

    @Test
    fun flowAuthLabelHasThreeStates() {
        // Swift 侧传的是 Int：1 有效 / 0 失效 / -1 未检测，对应 Android 的 alive: Boolean?
        assertEquals("登录态有效", CpdailyFlow.authLabel(1, true))
        assertEquals("登录态有效", CpdailyFlow.authLabel(1, false))
        assertEquals("登录态已失效，请重新登录或更新 Cookie", CpdailyFlow.authLabel(0, true))
        assertEquals("未检测（点刷新验证）", CpdailyFlow.authLabel(-1, true))
        assertEquals("未登录", CpdailyFlow.authLabel(-1, false))
    }

    @Test
    fun flowSummaryWording() {
        assertEquals("今天暂时没有待签任务", CpdailyFlow.summary(0, 0))
        assertEquals("共 3 个任务，全部已签", CpdailyFlow.summary(3, 0))
        assertEquals("共 3 个任务，待签 2 个", CpdailyFlow.summary(3, 2))
        // pending 传负数（脏数据）时不能崩，也不能显示负数。
        assertEquals("共 1 个任务，全部已签", CpdailyFlow.summary(1, -5))
    }

    @Test
    fun flowWindowStateAndLabelsAreConsistent() {
        val begin = "2024-03-05 21:50"
        val end = "2024-03-05 23:10"
        assertEquals("before", CpdailyFlow.windowState(begin, end, 21 * 60 + 40))
        assertEquals("ready", CpdailyFlow.windowState(begin, end, 21 * 60 + 50))
        // 结束时间后 1 分钟内的宽限仍算可提交（与 windowState 的 endMin + 1 一致）。
        assertEquals("ready", CpdailyFlow.windowState(begin, end, 23 * 60 + 10))
        assertEquals("ready", CpdailyFlow.windowState(begin, end, 23 * 60 + 11))
        assertEquals("after", CpdailyFlow.windowState(begin, end, 23 * 60 + 12))
        assertEquals("unknown", CpdailyFlow.windowState("", "", 600))
        assertEquals("未开始（21:50）", CpdailyFlow.windowLabel(begin, end, 600))
        assertEquals("可提交", CpdailyFlow.windowLabel(begin, end, 22 * 60))
        assertEquals("已结束（23:10）", CpdailyFlow.windowLabel(begin, end, 23 * 60 + 59))
        assertEquals("", CpdailyFlow.windowLabel("", "", 600))
    }

    @Test
    fun flowFailureCopyIsNeverEmptyForKnownCodes() {
        assertEquals("用户名或密码不对，可改用短信验证码登录", CpdailyFlow.loginFailure("FAIL_UPNOTMATCH"))
        assertEquals("图形验证码错误或已过期", CpdailyFlow.loginFailure("CAPTCHA_NOTMATCH"))
        assertEquals("登录失败：500", CpdailyFlow.loginFailure("500"))
        assertEquals("短信登录失败，请稍后重试", CpdailyFlow.smsFailure(""))
        assertEquals("短信登录失败（错误码 1001）", CpdailyFlow.smsFailure("1001"))
        assertEquals("签到成功", CpdailyFlow.kindLabel("ok"))
        assertEquals("其他", CpdailyFlow.kindLabel("whatever"))
    }
}
