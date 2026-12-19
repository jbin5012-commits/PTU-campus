package com.ptu.campus.shared.wanxiao

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 宽松 JSON + 主站协议（exchangeSecretkey / 登录 / 发码 / userInfo）。 */
class WanxiaoProtocolTest {

    // ------------------------------------------------------------ JSON

    @Test
    fun json_keeps_duplicate_keys_and_number_raw_form() {
        val text = """{"result":"0","dayuselist":[{"date":"2026-12-16","status":1,"use":10,"status":"1"}],"outid":202613205321}"""
        val root = JsonValueLite.parse(text) as JsonValue.Obj
        val day = root.objs("dayuselist").first()
        assertEquals("1", day.str("status")) // 后者覆盖：与 org.json 行为一致
        assertEquals(10.0, day.double("use"), 1e-9)
        assertEquals("202613205321", root.str("outid")) // raw 不经过 Double 往返
    }

    @Test
    fun json_unicode_escape_and_nested_values() {
        val root = JsonValueLite.parse("""{"a":"\u4e2d\u6587","b":[1,2.5,-3e2,true,null,{"c":"x"}]}""") as JsonValue.Obj
        assertEquals("中文", root.str("a"))
        val arr = root.arr("b")
        assertEquals(6, arr.size)
        assertEquals(-300.0, (arr[2] as JsonValue.Num).value, 1e-9)
        assertEquals("x", (arr[5] as JsonValue.Obj).str("c"))
    }

    @Test
    fun json_rejects_trailing_garbage() {
        assertFailsWith<IllegalArgumentException> { JsonValueLite.parse("""{"a":1}xx""") }
        assertNull(JsonValueLite.parseOrNull("<html>not json</html>"))
    }

    @Test
    fun json_quote_escapes() {
        assertEquals("\"a\\\"b\\\\c\\n\"", JsonValueLite.quote("a\"b\\c\n"))
    }

    // ------------------------------------------------------------ 协议报文

    @Test
    fun exchange_plaintext_parses_with_or_without_quotes() {
        val plain = """{"session":"8d0f6f4e-1b58-4b3d-a1d2-0123456789ab","key":"0123456789abcdef0123456789abcdef"}"""
        val plainQuoted = JsonValueLite.quote(plain)
        for (text in listOf(plain, plainQuoted, "  $plain\n")) {
            val r = WanxiaoProtocol.parseExchange(text)
            assertEquals("8d0f6f4e-1b58-4b3d-a1d2-0123456789ab", r.session)
            assertEquals("0123456789abcdef01234567", r.appKey) // 只取前 24 位
        }
    }

    @Test
    fun exchange_rejects_missing_session_or_short_key() {
        assertFailsWith<WanxiaoError> { WanxiaoProtocol.parseExchange("""{"session":"","key":"0123456789abcdef0123456789abcdef"}""") }
        assertFailsWith<WanxiaoError> { WanxiaoProtocol.parseExchange("""{"session":"abc","key":"short"}""") }
        assertFailsWith<WanxiaoError> { WanxiaoProtocol.parseExchange("<html>500</html>") }
    }

    @Test
    fun login_fields_match_android_shape() {
        val fields = WanxiaoProtocol.loginFields("dev-1", "13800000000", "cipher==")
        val obj = JsonValueLite.parse(fields) as JsonValue.Obj
        assertEquals("M002", obj.str("appCode"))
        assertEquals("dev-1", obj.str("deviceId"))
        assertEquals("cam_iface46/loginnew.action", obj.str("requestMethod"))
        assertEquals("[\"cipher==\"]", obj.str("password"))
        assertEquals("1", obj.str("type"))
        assertEquals("13800000000", obj.str("userName"))
        assertEquals("10558101", obj.str("wanxiaoVersion"))
        val sms = JsonValueLite.parse(WanxiaoProtocol.smsLoginFields("dev-1", "13800000000", "123456")) as JsonValue.Obj
        assertEquals("2", sms.str("type"))
        assertEquals("123456", sms.str("sms"))
        assertEquals("cam_iface46/registerUsersByTelAndLoginNew.action", sms.str("requestMethod"))
        val send = JsonValueLite.parse(WanxiaoProtocol.smsSendFields("dev-1", "13800000000")) as JsonValue.Obj
        assertEquals("registAndLogin", send.str("action"))
        assertEquals("sms", send.str("type"))
        assertEquals("cam_iface46/gainMatrixCaptcha.action", send.str("requestMethod"))
    }

    @Test
    fun signed_body_wraps_session_and_data() {
        val body = WanxiaoProtocol.signedBody("uuid-1", "QUJD")
        val obj = JsonValueLite.parse(body) as JsonValue.Obj
        assertEquals("uuid-1", obj.str("session"))
        assertEquals("QUJD", obj.str("data"))
    }

    @Test
    fun login_response_success_extracts_user_and_token() {
        // 登录成功后 data 字段是 3DES(inner user JSON)；token 必须是 exchange 的 session uuid
        val session = WanxiaoProtocol.ExchangeResult("0000-1111", "1355abcDEFGH1355abcDEFGH")
        val userJson = """{"user":{"name":"张三","outid":"202613205321","school":"莆田学院"}}"""
        val data = WanxiaoCrypto.desEdeEncrypt(userJson, session.appKey, WanxiaoSpec.DES_IV)
        val response = """{"result_":true,"message_":"登录成功","code_":"0","data":"$data"}"""
        val out = WanxiaoProtocol.parseLogin(response, session)
        assertEquals("0000-1111", out.token)
        assertEquals("登录成功", out.message)
        assertEquals("202613205321", WanxiaoProtocol.pickOutId(out.user))
        assertEquals("张三", WanxiaoProtocol.pickDisplayName(out.user))
        assertEquals("莆田学院", WanxiaoProtocol.pickSchool(out.user))
    }

    @Test
    fun login_response_failure_throws_business_error() {
        val e = assertFailsWith<WanxiaoError> {
            WanxiaoProtocol.parseLogin("""{"result_":false,"message_":"密码错误","code_":"101"}""", WanxiaoProtocol.ExchangeResult("s", "k"))
        }
        assertEquals(WanxiaoError.Kind.BUSINESS, e.kind)
        assertEquals("密码错误", e.message)
        assertEquals("101", e.code)
    }

    @Test
    fun sms_send_parses_message() {
        assertEquals("验证码已发送", WanxiaoProtocol.parseSmsSend("""{"result_":true,"message_":"验证码已发送"}"""))
        val e = assertFailsWith<WanxiaoError> { WanxiaoProtocol.parseSmsSend("""{"result_":false,"message_":"手机号未注册"}""") }
        assertEquals("手机号未注册", e.message)
        val default = assertFailsWith<WanxiaoError> { WanxiaoProtocol.parseSmsSend("""{"result_":false}""") }
        assertEquals("验证码发送失败", default.message)
    }

    @Test
    fun out_id_prefers_ecard_outid_then_fallbacks() {
        val user1 = JsonValueLite.parse("""{"ecardOutid":"E1","outid":"O1","stuNo":"S1"}""") as JsonValue.Obj
        assertEquals("E1", WanxiaoProtocol.pickOutId(user1))
        val user2 = JsonValueLite.parse("""{"outid":"O2","stuNo":"S2"}""") as JsonValue.Obj
        assertEquals("O2", WanxiaoProtocol.pickOutId(user2))
        val user3 = JsonValueLite.parse("""{"stuNo":"S3","account":"A3"}""") as JsonValue.Obj
        assertEquals("S3", WanxiaoProtocol.pickOutId(user3))
        assertNull(JsonValueLite.parseOrNull("[]") as? JsonValue.Obj)
        assertEquals("", WanxiaoProtocol.pickOutId(null))
    }

    @Test
    fun user_info_profile_and_common_errors() {
        val profile = WanxiaoProtocol.parseUserInfo(
            """{"result_":true,"userInfo":{"username":"13800000000","customerName":"莆田学院","stuNo":"2026001","customerId":"1355"}}"""
        )
        assertEquals("13800000000", profile.username)
        assertEquals("莆田学院", profile.customerName)
        assertEquals("2026001", profile.studentNo)
        val e = assertFailsWith<WanxiaoError> { WanxiaoProtocol.parseUserInfo("""{"result_":false,"message_":"token验证失败"}""") }
        assertEquals("token验证失败", e.message)
        assertFailsWith<WanxiaoError> { WanxiaoProtocol.parseUserInfo("""{"result_":true}""") }
    }

    @Test
    fun fare_parsing_handles_cents_and_plain_yuan() {
        assertEquals(12.34, WanxiaoProtocol.fareToYuan("12.34"), 1e-9)
        assertEquals(1234.0, WanxiaoProtocol.fareToYuan("1234"), 1e-9)
        assertEquals(120000.0, WanxiaoProtocol.fareToYuan("120000"), 1e-9)          // 普通 6 位按元
        assertEquals(123456789012.34, WanxiaoProtocol.fareToYuan("12345678901234"), 1e-9) // 14 位按分
        assertEquals(0.0, WanxiaoProtocol.fareToYuan(""), 1e-9)
    }
}
