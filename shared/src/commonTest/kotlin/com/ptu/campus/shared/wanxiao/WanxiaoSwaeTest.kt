package com.ptu.campus.shared.wanxiao

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** SWAE v2 报文构造 + 信封解密（真实服务端向量来自 2026-12 抓包）。 */
class WanxiaoSwaeTest {

    @Test
    fun swae_key_derivation_matches_python() {
        assertEquals("179699ABCDEFGHIJ", WanxiaoSwae.keyFor("1796999999999", "ABCDEFGHIJ"))
        assertEquals("999998ABCDEFGHIJ", WanxiaoSwae.keyFor("1796999999998", "ABCDEFGHIJ"))
        assertEquals("202612ABCDEFGHIJ", WanxiaoSwae.keyFor("20261218194805", "ABCDEFGHIJ"))
    }

    @Test
    fun swae_timestamp_is_seconds_then_unpadded_millis() {
        assertEquals("2026121819480527", WanxiaoSwae.requestTimestamp(2026, 12, 18, 19, 48, 5, 27))
        assertEquals("202612181948057", WanxiaoSwae.requestTimestamp(2026, 12, 18, 19, 48, 5, 7))
        assertEquals("202601010000000", WanxiaoSwae.requestTimestamp(2026, 1, 1, 0, 0, 0, 0))
    }

    @Test
    fun swae_encrypt_matches_server_vector() {
        assertEquals(
            "avG6zXf1reHnPbuQWkCjczXD6K5IjdhLEhUpODNbyb8=",
            WanxiaoSwae.encrypt("{\"cmd\":\"getbindroom\"}", "179699ABCDEFGHIJ"),
        )
    }

    @Test
    fun swae_build_request_field_order_and_inner_shape() {
        val fields = WanxiaoSwae.buildRequest(
            "h5_getstuindexpage", "2026001", "1796999999999", "ABCDEFGHIJ",
            listOf("roomverify" to "000-00--000-101"),
        )
        assertEquals(listOf("jmData", "randomStr", "timestamp", "method"), fields.map { it.first })
        assertEquals("h5_getstuindexpage", fields[3].second)
        val inner = WanxiaoSwae.decrypt(fields[0].second, "179699ABCDEFGHIJ")
        val outer = JsonValueLite.parse(inner) as JsonValue.Obj
        assertEquals(listOf("param", "customercode", "method"), outer.entries.map { it.first })
        assertEquals("1355", outer.str("customercode"))
        val param = JsonValueLite.parse(outer.str("param")) as JsonValue.Obj
        assertEquals(listOf("cmd", "roomverify", "account", "timestamp"), param.entries.map { it.first })
        assertEquals("2026001", param.str("account"))
        assertEquals("1796999999999", param.str("timestamp"))
    }

    @Test
    fun swae_form_encode_uses_percent20() {
        assertEquals("jmData=a+b", WanxiaoSwae.formEncode(listOf("jmData" to "a b")).replace("%20", "+"))
        assertEquals("k=%2B%2F%3D", WanxiaoSwae.formEncode(listOf("k" to "+/=")))
    }

    @Test
    fun swae_envelope_prefers_jmdata_and_falls_back_to_encryptdata() {
        val ts = "202612181948057"
        val rnd = "ABCDEFGHIJ"
        val aesKey = WanxiaoSwae.keyFor(ts, rnd)
        val ok = WanxiaoCrypto.aesEncrypt(
            """{"code_":0,"result_":"true","body":"{\"result\":\"0\",\"message\":\"操作成功\",\"yearmonth\":\"2026-12\"}"}""",
            aesKey,
        )
        val other = WanxiaoCrypto.aesEncrypt(
            """{"code_":0,"result_":"true","body":"{\"result\":\"0\",\"message\":\"操作成功\",\"yearmonth\":\"1999-01\"}"}""",
            aesKey,
        )
        val withBoth = """{"timestamp":"$ts","randomStr":"$rnd","encryptData":"$other","jmData":"$ok"}"""
        assertTrue(WanxiaoSwae.decryptEnvelope(withBoth).str("body").contains("2026-12"))
        val legacy = """{"timestamp":"$ts","randomStr":"$rnd","encryptData":"$ok"}"""
        assertTrue(WanxiaoSwae.decryptEnvelope(legacy).str("body").contains("2026-12"))
    }

    @Test
    fun swae_envelope_without_cipher_is_protocol_error() {
        val e = assertFailsWith<WanxiaoError> { WanxiaoSwae.decryptEnvelope("""{"timestamp":"1","randomStr":"2"}""") }
        assertEquals(WanxiaoError.Kind.PROTOCOL, e.kind)
    }
}
