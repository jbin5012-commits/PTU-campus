package com.ptu.campus.shared.wanxiao

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 一卡通 YKT 余额 / 流水解析。样本按 Android 端 YktClient 的实测结构构造。 */
class YktParserTest {

    private val balanceResponse = """
        {"code_":0,"message_":"","body":"{\"_result\":1,\"mainFare\":128.5,\"subsidyFare\":12.0,\"outid\":\"202613205321\",\"dpcode\":\"DP01\",\"status\":\"1\",\"name\":\"张三\",\"school\":\"莆田学院\"}"}
    """.trimIndent()

    private val tradeResponse = """
        {"code_":0,"message_":"","body":{"_result":1,"data":[
          {"id":"T1","termName":"一食堂","opdt":"2026-12-16 12:03:11","opfare":"-12.50","type":"食堂","bal":"116.00","remark":""},
          {"id":"T2","termName":"充值","opdt":"2026-12-15 09:00:00","opfare":"+100.00","type":"充值","bal":"128.50","remark":"微信"},
          {"id":"T3","termName":"超市","opdt":"2026-12-14 18:20:00","opfare":"-8.00","type":"消费","bal":"28.50","remark":""}
        ]}}
    """.trimIndent()

    @Test
    fun balance_parses_card_info_from_string_body() {
        val card = YktParser.parseBalance(balanceResponse)
        assertEquals(128.5, card.mainFare, 1e-9)
        assertEquals(12.0, card.subsidyFare, 1e-9)
        assertEquals(140.5, card.total, 1e-9)
        assertEquals("202613205321", card.outId)
        assertEquals("DP01", card.dpCode)
        assertEquals("1", card.status)
        assertEquals("张三", card.holder)
        assertEquals("莆田学院", card.school)
        assertTrue(card.available)
    }

    @Test
    fun balance_marks_unavailable_when_status_is_3_or_empty() {
        val frozen = """{"code_":0,"body":"{\"_result\":1,\"mainFare\":0,\"subsidyFare\":0,\"outid\":\"\",\"status\":\"3\"}"}"""
        val card = YktParser.parseBalance(frozen)
        assertFalse(card.available)
        val empty = YktParser.parseBalance("""{"code_":0,"body":{"_result":0,"mainFare":"0","subsidyFare":"0","outid":""}}""")
        assertFalse(empty.available) // _result=0 也允许展示（Android 同款宽松判定）
    }

    @Test
    fun balance_business_error_is_reported() {
        val e = assertFailsWith<WanxiaoError> { YktParser.parseBalance("""{"code_":4001,"message_":"token失效"}""") }
        assertEquals("token失效", e.message)
        assertEquals("4001", e.code)
        val inner = assertFailsWith<WanxiaoError> { YktParser.parseBalance("""{"code_":0,"body":"{\"_result\":-1,\"_message\":\"余额查询失败\"}"}""") }
        assertEquals("余额查询失败", inner.message)
    }

    @Test
    fun trades_parse_income_and_consume() {
        val trades = YktParser.parseTrades(tradeResponse)
        assertEquals(3, trades.size)
        assertEquals("一食堂", trades[0].name)
        assertEquals(12.5, trades[0].amount, 1e-9)
        assertFalse(trades[0].income)
        assertEquals("116.00", trades[0].balanceAfter)
        assertTrue(trades[1].income) // opfare 带 + 号即入账
        assertEquals(100.0, trades[1].amount, 1e-9)
        assertEquals("微信", trades[1].remark)
        assertFalse(trades[2].income)
    }

    @Test
    fun account_sums_consumption_and_tolerates_trade_failure() {
        val account = YktParser.parseAccount(balanceResponse, tradeResponse)
        assertEquals(3, account.trades.size)
        assertEquals(20.5, account.totalConsume, 1e-9)
        val broken = YktParser.parseAccount(balanceResponse, """{"code_":0,"body":{"_result":-1,"_message":"流水失败"}}""")
        assertEquals(0, broken.trades.size)
        assertEquals(140.5, broken.card.total, 1e-9)
    }

    @Test
    fun body_that_is_not_json_is_protocol_error() {
        val e = assertFailsWith<WanxiaoError> { YktParser.parseBalance("""{"code_":0,"body":"<html>oops</html>"}""") }
        assertEquals(WanxiaoError.Kind.PROTOCOL, e.kind)
        val html = assertFailsWith<WanxiaoError> { YktParser.parseBalance("<html>502</html>") }
        assertEquals(WanxiaoError.Kind.PROTOCOL, html.kind)
    }

    @Test
    fun missing_body_is_protocol_error() {
        val e = assertFailsWith<WanxiaoError> { YktParser.parseBalance("""{"code_":0}""") }
        assertEquals(WanxiaoError.Kind.PROTOCOL, e.kind)
        assertNull(JsonValueLite.parseOrNull(""))
    }
}
