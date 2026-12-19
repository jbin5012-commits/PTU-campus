package com.ptu.campus.shared.wanxiao

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * 智能水电 SWAE 响应解析回归测试（报文构造在 WanxiaoSwaeTest）。
 * 样本是 2026-12 真实账号返回（app/src/test/resources/wanxiao 的拷贝，文档内联在下方，外层信封 body 为字符串）。
 */
class WanxiaoEnergyTest {

    /**
     * 样本直接内嵌：shared 模块的 android unit test 不会把 commonTest/resources 打进 classpath
     * （processDebugUnitTestJavaRes 只输出 kotlin_module），所以这里直接内联常量。
     */
    private val SAMPLE_JSON: Map<String, String> = mapOf("bindroom" to BIND_ROOM_JSON)

    private fun sample(name: String): String = SAMPLE_JSON[name] ?: error("未知样本：" + name)

    @Test
    fun bind_room_envelope_roundtrip() {
        val body = WanxiaoEnergyParser.bodyOf(sample("bindroom"))
        val bind = WanxiaoEnergyParser.parseBindRoom(body)
        assertEquals("000-00--000-101", bind.roomVerify)
        assertTrue(bind.exists)
    }

    /**
     * 线上 SWAEEncryptServlet 在 token 失效时回的是明文信封 {code_,result_,body,message_}，
     * 此时不能再走 AES 解密；checkEnvelope 必须直接抛业务错误。
     */
    @Test
    fun auth_failure_envelope_is_business_error() {
        // 注意：原生 Kotlin/JS 里 assertFailsWith 返回 Throwable，取不到具体子类字段，
        // 所以这里手动捕获再断言类型与字段。
        val captured: WanxiaoError
        try {
            WanxiaoEnergyParser.bodyOf("""{"code_":4001,"result_":false,"message_":"token验证失败"}""")
            throw AssertionError("期望业务错误，但解析成功")
        } catch (e: WanxiaoError) {
            captured = e
        }
        val e: WanxiaoError = captured
        assertEquals(WanxiaoError.Kind.BUSINESS, e.kind)
        assertEquals("token验证失败", e.message)
        assertEquals("4001", e.code)
    }

    @Test
    fun html_gateway_page_is_protocol_error_not_crash() {
        val e = assertFailsWith<WanxiaoError> { WanxiaoEnergyParser.bodyOf("<html><body>500 会话失效</body></html>") }
        assertEquals(WanxiaoError.Kind.PROTOCOL, e.kind)
    }

    companion object {
        private const val BIND_ROOM_JSON =
            "{\"code_\":0,\"sign\":\"16E5E0C19E6558EA\",\"result_\":\"true\",\"body\":\"{\\\"result\\\":\\\"0\\\"," +
                "\\\"account_num\\\":\\\"00000000000\\\",\\\"roomfullname\\\":\\\"示例校区_示例宿舍楼_1层_101房间\\\"," +
                "\\\"existflag\\\":\\\"1\\\",\\\"roomverify\\\":\\\"000-00--000-101\\\",\\\"detaillist\\\":[" +
                "{\\\"businesstype\\\":\\\"0\\\",\\\"use\\\":1085.6},{\\\"businesstype\\\":\\\"1\\\",\\\"use\\\":36.3}]" +
                ",\\\"message\\\":\\\"操作成功\\\"}\"}"
    }
}
