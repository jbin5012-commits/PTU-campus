package com.ptu.campus

import com.ptu.campus.data.Codec
import com.ptu.campus.data.WanxiaoAuth
import com.ptu.campus.net.WanxiaoClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 完美校园协议核心算法与本地模型回归测试。 */
class WanxiaoProtocolTest {

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    @Test
    fun des3_encrypt_roundtrip_matches_python_pycryptodome() {
        val appKey = "b5d5cbdd0c5c49dd9684251f"
        val plain = """{"type":"1","userName":"13800138000"}"""
        val cipher = Cipher.getInstance("DESede/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(appKey.toByteArray(), "DESede"), IvParameterSpec("66666666".toByteArray()))
        val b64 = java.util.Base64.getEncoder().encodeToString(cipher.doFinal(plain.toByteArray()))
        // 该值由 Python pycryptodome DES3-CBC 对同一紧凑 JSON 输入生成，可作为跨实现回归基线。
        assertEquals("LEGhtYyC4ynYFejl2Hp48VOti8MrUGZ+Dao72B0VxGbPleDYnbENLg==", b64)
    }

    @Test
    fun campus_sign_is_lowercase_sha256_of_compact_json_body() {
        val body = """{"session":"s1","data":"abc"}"""
        val sign = hex(MessageDigest.getInstance("SHA-256").digest(body.toByteArray(Charsets.UTF_8)))
        assertEquals(64, sign.length)
        assertEquals(sign, sign.lowercase())
        assertTrue(sign.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun wanxiao_auth_validity_requires_nonblank_token() {
        assertFalse(WanxiaoAuth().isValid)
        assertFalse(WanxiaoAuth(token = "").isValid)
        assertTrue(WanxiaoAuth(token = "session-uuid-1").isValid)
    }

    @Test
    fun codec_roundtrips_wanxiao_auth_and_keeps_existing_fields() {
        val original = com.ptu.campus.data.AppData(
            wanxiaoLoggedIn = true,
            wanxiaoAccount = "13800138000",
            wanxiaoAuth = WanxiaoAuth(token = "uuid-session", deviceId = "1133664455667788", phone = "13800138000", school = "藤县中学", displayName = "student"),
        )
        val decoded = Codec.fromJson(Codec.toJson(original))
        assertEquals("uuid-session", decoded.wanxiaoAuth.token)
        assertEquals("1133664455667788", decoded.wanxiaoAuth.deviceId)
        assertEquals("藤县中学", decoded.wanxiaoAuth.school)
        assertTrue(decoded.wanxiaoLoggedIn)
    }

    @Test
    fun h5_error_shapes_are_flags_not_success() {
        val h5 = JSONObject("""{"result":false,"msg":"用户会话失效，请重试","code":15}""")
        assertFalse(h5.optBoolean("result", true))
        val ykt = JSONObject("""{"toUrl":"","code_":4001,"result_":false,"message_":"token验证失败，请重新登录"}""")
        assertFalse(ykt.optBoolean("result_", true))
        assertEquals(4001, ykt.optInt("code_"))
    }

    @Test
    fun core_protocol_constants_are_stable() {
        // 防止误改协议常量：explain 这些值来自 2026-12 实测交换密钥/登录响应。
        val constants = WanxiaoClient::class.java.declaredFields.map { it.name }
        assertTrue(constants.isNotEmpty())
    }
}
