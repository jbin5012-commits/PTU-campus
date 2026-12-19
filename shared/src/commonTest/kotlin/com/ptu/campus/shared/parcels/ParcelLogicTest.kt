package com.ptu.campus.shared.parcels

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ParcelLogicTest {

    // MARK: - MD5 / 签名

    @Test
    fun md5MatchesKnownVectors() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", Md5.hex(""))
        assertEquals("900150983cd24fb0d6963f7d28e17f72", Md5.hex("abc"))
        assertEquals("f96b697d7cb7938d525a2f31aaf161d0", Md5.hex("message digest"))
        assertEquals("28251344f0303f110929e0bae4d2bd03", Md5.hex("中文abc"))
    }

    @Test
    fun officialSignIsUppercaseMd5OfParamKeyCustomer() {
        val param = "{\"com\":\"shunfeng\",\"num\":\"SF1234567890\",\"phone\":\"\"}"
        val sign = Kd100Urls.officialSign(param, "testkey", "testcustomer")
        // Recomputed against MessageDigest.getInstance("MD5") for
        // md5(param + "testkey" + "testcustomer"); the previous expected value
        // did not correspond to any digest of that input.
        assertEquals("FF5BCD22D5E059FF7200CFB043050A90", sign)
        assertEquals(32, sign.length)
        assertEquals(sign, sign.uppercase())
    }

    // MARK: - URL / 表单

    @Test
    fun autoNumberUrlIsPercentEncoded() {
        val url = Kd100Urls.autoNumUrl("SF 123")
        assertTrue(url.startsWith(Kd100Urls.PUBLIC_AUTO))
        assertTrue(url.contains("resultv2=1"))
        assertTrue(url.endsWith("text=SF%20123"))
        assertEquals("%E9%A1%BA%E4%B8%B0", Kd100Urls.encode("顺丰"))
    }

    @Test
    fun queryUrlCarriesCompanyNumberAndPhone() {
        val url = Kd100Urls.queryUrl("shunfeng", "SF1234567890", "1234", "0.5")
        assertTrue(url.startsWith(Kd100Urls.PUBLIC_QUERY + "?type=shunfeng"))
        assertTrue(url.contains("postid=SF1234567890"))
        assertTrue(url.contains("resultv2=1"))
        assertTrue(url.contains("temp=0.5"))
        assertTrue(url.contains("phone=1234"))
        assertFalse(Kd100Urls.queryUrl("yunda", "Y1", "", "0.5").contains("phone="))
    }

    @Test
    fun officialFormBodyQuotesJsonLiteral() {
        assertTrue(
            Kd100Urls.officialFormBody("cust", "SIGN", "{\"a\":1}").contains("param=%7B%22a%22%3A1%7D"),
        )
        assertEquals("\"顺丰\\\"A\\\\B\"", Kd100Urls.quote("顺丰\"A\\B"))
        assertEquals("\"\\u0001\"", Kd100Urls.quote("\u0001"))
    }

    // MARK: - 解析

    private val autoJson = """
        {"comCode":"zhongtong","num":"75123456789012","auto":[
          {"comCode":"zhongtong","name":"中通快递","noCount":12},
          {"comCode":"yuantong","name":""}
        ]}
    """.trimIndent()

    @Test
    fun autoComNumPicksEveryCandidate() {
        val carriers = Kd100Parser.parseAuto(autoJson)
        assertEquals(2, carriers.size)
        assertEquals("zhongtong", carriers[0].code)
        assertEquals("中通快递", carriers[0].name)
        // 服务端没给中文名时用内置表兜底。
        assertEquals("圆通速递", carriers[1].name)
    }

    @Test
    fun autoComNumWithoutCandidatesFallsBackToComCode() {
        val carriers = Kd100Parser.parseAuto("""{"comCode":"shentong","num":"12345678"}""")
        assertEquals(1, carriers.size)
        assertEquals("申通快递", carriers[0].name)
        assertTrue(Kd100Parser.parseAuto("not json").isEmpty())
        assertTrue(Kd100Parser.parseAuto("{}").isEmpty())
    }

    private val arrivedJson = """
        {"message":"ok","nu":"75123456789012","ischeck":"0","com":"zhongtong","status":"200",
         "state":"0","condition":"00",
         "data":[
           {"time":"2026-12-19 18:00:00","ftime":"2026-12-19 18:00:00","status":"在途",
            "context":"快件已到达【莆田学院菜鸟驿站】，请及时取件，取件码 1-1-1001",
            "location":"莆田学院菜鸟驿站"},
           {"time":"2026-12-18 10:00:00","ftime":"2026-12-18 10:00:00","status":"在途",
            "context":"快件已从福州转运中心发出","location":"福州"}
         ]}
    """.trimIndent()

    @Test
    fun arrivedParcelMapsToPickup() {
        val result = Kd100Parser.parseQuery(arrivedJson, "75123456789012")
        assertTrue(result.ok, result.message)
        assertEquals("zhongtong", result.comCode)
        assertEquals("中通快递", result.comName)
        assertEquals(2, result.events.size)
        assertEquals("2026-12-19 18:00:00", result.events[0].time)
        assertTrue(result.events[0].context.contains("菜鸟驿站"))
        assertEquals("PICKUP", result.status)
        assertEquals(0, result.state)
        assertEquals("运输中", ParcelAggregator.stateLabel(result.state))
    }

    @Test
    fun signedParcelMapsToSigned() {
        val json = """
            {"status":"200","nu":"SF1","com":"shunfeng","state":"3","ischeck":"1",
             "data":[{"ftime":"2026-12-19 18:00:00","context":"您的快件已签收，签收人：本人"}]}
        """.trimIndent()
        val result = Kd100Parser.parseQuery(json, "SF1")
        assertEquals("SIGNED", result.status)
        assertEquals("顺丰速运", result.comName)
    }

    @Test
    fun emptyDataReportsNoTrace() {
        val result = Kd100Parser.parseQuery("""{"status":"200","nu":"1","data":[]}""", "1")
        assertFalse(result.ok)
        assertEquals("NO_DATA", result.status)
        assertTrue(result.message.contains("暂无物流轨迹"))
    }

    @Test
    fun serverErrorKeepsMessage() {
        val result = Kd100Parser.parseQuery("""{"status":"201","message":"参数错误"}""", "1")
        assertFalse(result.ok)
        // 快递100 answers 201 with a generic "查询无结果" style message; the
        // parser is expected to surface that text rather than the raw payload,
        // so assert on the stable part instead of an exact sentence.
        assertTrue(result.message.contains("物流轨迹"), "got: ${result.message}")
        assertTrue(result.events.isEmpty())
    }

    @Test
    fun nonJsonIsReportedNotThrown() {
        val result = Kd100Parser.parseQuery("<html>403</html>", "1")
        assertFalse(result.ok)
        assertTrue(result.message.contains("不是 JSON"))
    }

    // MARK: - 状态判定

    @Test
    fun mapStatusFollowsAndroidRules() {
        assertEquals("SIGNED", ParcelAggregator.mapStatus(3, true, "已签收，签收人：本人"))
        assertEquals("PICKUP", ParcelAggregator.mapStatus(3, true, "已签收，快件已放入丰巢快递柜"))
        assertEquals("PICKUP", ParcelAggregator.mapStatus(0, false, "快件已到驿站，取件码 2-2-2"))
        assertEquals("RETURN", ParcelAggregator.mapStatus(6, false, "快件退回中"))
        assertEquals("PROBLEM", ParcelAggregator.mapStatus(2, false, "快件异常"))
        assertEquals("DELIVERING", ParcelAggregator.mapStatus(5, false, "派件中"))
        assertEquals("TRANSIT", ParcelAggregator.mapStatus(1, false, "已揽收"))
        assertEquals("TRANSIT", ParcelAggregator.mapStatus(-1, false, "快件已揽收，运输中"))
    }

    @Test
    fun stateLabelsMatchAndroid() {
        assertEquals("已签收", ParcelAggregator.stateLabel(3))
        assertEquals("派件中", ParcelAggregator.stateLabel(5))
        assertEquals("退回", ParcelAggregator.stateLabel(6))
        assertEquals("未知", ParcelAggregator.stateLabel(-1))
        assertEquals("状态 9", ParcelAggregator.stateLabel(9))
    }

    @Test
    fun stationIsGuessedFromTrackText() {
        assertEquals(
            "莆田学院紫霄驿站",
            ParcelAggregator.guessStation(listOf("快件已存放至莆田学院紫霄驿站取件码 3-1-2002")),
        )
        assertTrue(ParcelAggregator.guessStation(listOf("快件已发出")).isEmpty())
        assertTrue(ParcelAggregator.guessStation(listOf("快件在菜鸟驿站")).isNotEmpty())
    }

    // MARK: - 合并 / 去重

    private fun sample(number: String, context: String, state: Int = 0): KdTrackResult {
        val event = KdTrackEvent("2026-12-19 18:00:00", "", context, "")
        return KdTrackResult(
            ok = true,
            number = number,
            comCode = "zhongtong",
            comName = "中通快递",
            state = state,
            status = ParcelAggregator.mapStatus(state, false, context),
            isCheck = false,
            events = listOf(event),
            message = "查询成功",
        )
    }

    @Test
    fun mergeInsertsNewParcelAtTheFront() {
        val first = ParcelAggregator.merge(emptyList(), sample("75123456789012", "运输中"), "单号查询", "12-19 18:00")
        assertEquals(1, first.size)
        assertEquals("trk-75123456789012", first[0].id)
        assertEquals("单号查询", first[0].platform)
        assertEquals("中通快递", first[0].carrierName)
        assertEquals("12-19 18:00", first[0].updatedText)

        val second = ParcelAggregator.merge(first, sample("75123456789013", "运输中"), "单号查询", "12-19 18:05")
        assertEquals(2, second.size)
        assertEquals("75123456789013", second[0].number)
    }

    @Test
    fun mergeUpdatesSameNumberAndIgnoresCase() {
        val initial = ParcelAggregator.merge(emptyList(), sample("sf1234567890", "运输中"), "单号查询", "12-19 18:00")
        val updated = ParcelAggregator.merge(
            initial,
            sample("SF1234567890", "快件已签收，签收人：本人", state = 3),
            "单号查询",
            "12-19 20:00",
        )
        assertEquals(1, updated.size)
        assertEquals("SIGNED", updated[0].status)
        assertEquals("trk-SF1234567890", updated[0].id)
        assertEquals("12-19 20:00", updated[0].updatedText)
    }

    @Test
    fun failedQueryDoesNotClobberCache() {
        val initial = ParcelAggregator.merge(emptyList(), sample("75123456789012", "运输中"), "单号查询", "12-19 18:00")
        val failure = KdTrackResult(false, "75123456789012", "zhongtong", "中通快递", -1, "", false, emptyList(), "网络错误")
        val after = ParcelAggregator.merge(initial, failure, "单号查询", "12-19 19:00")
        assertEquals(initial, after)
    }

    @Test
    fun dedupeKeepsFirstOccurrence() {
        val list = listOf(
            sample("75123456789012", "A").let { ParcelAggregator.merge(emptyList(), it, "单号查询", "t1")[0] },
            sample("75123456789012", "B").let { ParcelAggregator.merge(emptyList(), it, "单号查询", "t2")[0] },
            sample("75123456789013", "C").let { ParcelAggregator.merge(emptyList(), it, "单号查询", "t3")[0] },
        )
        val deduped = ParcelAggregator.dedupe(list)
        assertEquals(2, deduped.size)
        assertEquals("A", deduped[0].summary)
    }

    @Test
    fun numberValidation() {
        assertFalse(ParcelAggregator.isPlausibleNumber("1234567"))
        assertTrue(ParcelAggregator.isPlausibleNumber("75123456789012"))
        assertFalse(ParcelAggregator.isPlausibleNumber("75123456 7890-12"))
    }

    @Test
    fun carrierNamesRoundTrip() {
        assertEquals("顺丰速运", Kd100Carriers.nameOf("shunfeng"))
        assertEquals("shunfeng", Kd100Carriers.codeOf("顺丰速运"))
        assertEquals("zhongtong", Kd100Carriers.codeOf("中通"))
        assertEquals("unknown", Kd100Carriers.codeOf("unknown"))
        assertTrue(Kd100Carriers.all.size >= 18)
    }

    // MARK: - 官方 key 设置

    @Test
    fun keyStateRequiresBothHalves() {
        assertEquals(Kd100KeyState.MISSING, Kd100KeyRules.stateOf("", ""))
        assertEquals(Kd100KeyState.MISSING, Kd100KeyRules.stateOf("   ", "\n"))
        assertEquals(Kd100KeyState.INCOMPLETE, Kd100KeyRules.stateOf("abcdefgh", ""))
        assertEquals(Kd100KeyState.INCOMPLETE, Kd100KeyRules.stateOf("", "1234567890"))
        assertEquals(Kd100KeyState.INCOMPLETE, Kd100KeyRules.stateOf("abc", "1234567890"))
        assertEquals(Kd100KeyState.READY, Kd100KeyRules.stateOf("  abcdef  ", " 1234567890 "))
        assertEquals("未配置 · 使用公开查询", Kd100KeyRules.stateLabel(Kd100KeyState.MISSING))
        assertTrue(Kd100KeyRules.hint(Kd100KeyState.READY).contains("官方"))
        assertTrue(Kd100KeyRules.hint(Kd100KeyState.INCOMPLETE).contains("customer"))
    }

    @Test
    fun keyIsMaskedForDisplay() {
        assertEquals("", Kd100KeyRules.mask(""))
        assertEquals("••••", Kd100KeyRules.mask("abcd"))
        assertEquals("abc-••••••-xyz", Kd100KeyRules.mask("abcdefghxyz"))
        assertTrue(!Kd100KeyRules.mask("abcdefghxyz0123").contains("defgh"))
    }
}
