package com.ptu.campus.wanxiao.qr

import com.ptu.campus.util.HttpClients

import org.json.JSONObject
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** 独立短信登录会话；token 与原始响应只在内存中短暂存在。 */
data class WanxiaoLoginResult(
    val session: String,
    val token: String,
    val user: JSONObject,
    val message: String,
)

data class WanxiaoSmsResult(val accepted: Boolean, val message: String)

/**
 * 完美校园官方 H5 短信登录协议的 Android 实现。
 * 会话密钥、token、验证码、用户对象不写日志；加密仍由 OkHttp 的 TLS 保护。
 * 所有方法阻塞，调用方必须放在 Dispatchers.IO。
 */
class WanxiaoIndependentAuth(private val client: OkHttpClient = defaultClient()) {
    private data class Ephemeral(val session: String, val appKey: String)

    fun sendSms(phone: String, deviceId: String): WanxiaoSmsResult {
        require(PHONE.matches(phone)) { "手机号格式无效" }
        val e = exchange()
        val action = "cam_iface46/gainMatrixCaptcha.action"
        val data = ordered(
            "action" to "registAndLogin", "deviceId" to deviceId, "mobile" to phone,
            "requestMethod" to action, "type" to "sms",
        )
        val response = signedPost(action, e, data)
        return WanxiaoSmsResult(response.optBoolean("result_", false), safeMessage(response))
    }

    fun login(phone: String, code: String, deviceId: String): WanxiaoLoginResult {
        require(PHONE.matches(phone)) { "手机号格式无效" }
        require(CODE.matches(code)) { "验证码格式无效" }
        val e = exchange()
        val action = "cam_iface46/registerUsersByTelAndLoginNew.action"
        val data = ordered(
            "appCode" to "M002", "deviceId" to deviceId, "netWork" to "wifi", "qudao" to "guanwang",
            "requestMethod" to action, "shebeixinghao" to "raphael", "systemType" to "android",
            "telephoneInfo" to "11", "telephoneModel" to "Redmi K20 Pro Premium Edition",
            "wanxiaoVersion" to "10558101", "mobile" to phone, "sms" to code, "type" to "2",
        )
        val response = signedPost(action, e, data)
        if (!response.optBoolean("result_", false)) {
            throw WanxiaoAuthException(safeMessage(response).ifBlank { "短信登录未通过" })
        }
        val encrypted = response.optString("data", "")
        if (encrypted.isBlank()) throw WanxiaoAuthException("登录响应未包含用户信息")
        val plain = decrypt(encrypted, e.appKey).toString(Charsets.UTF_8)
        val decoded = JSONObject(plain)
        val user = decoded.optJSONObject("user") ?: throw WanxiaoAuthException("登录响应缺少用户资料")
        val token = user.optString("token", "")
        if (token.isBlank()) throw WanxiaoAuthException("登录响应缺少用户令牌")
        return WanxiaoLoginResult(e.session, token, user, safeMessage(response))
    }

    private fun exchange(): Ephemeral {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val pub = Base64.getEncoder().encodeToString(pair.public.encoded)
        val body = ordered("key" to pub).toRequestBody(JSON)
        val request = Request.Builder().url(BASE + "cam_iface46/exchangeSecretkey.action")
            .header("User-Agent", UA).post(body).build()
        val encoded = try {
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) throw WanxiaoAuthException("密钥交换 HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
        } catch (e: WanxiaoAuthException) {
            throw e
        } catch (e: Exception) {
            throw WanxiaoAuthException("密钥交换网络错误: ${e.javaClass.simpleName}")
        }
        val cleaned = encoded.trim().trim('"').replace("\r", "").replace("\n", "").trim()
        val plain = try {
            val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
            cipher.init(Cipher.DECRYPT_MODE, pair.private)
            cipher.doFinal(Base64.getDecoder().decode(cleaned)).toString(Charsets.UTF_8)
        } catch (e: Exception) {
            throw WanxiaoAuthException("交换密钥解密失败")
        }
        val obj = try { JSONObject(plain) } catch (e: Exception) { throw WanxiaoAuthException("交换密钥响应无效") }
        val key = obj.optString("key", "").take(24)
        val session = obj.optString("session", "")
        if (session.isBlank() || key.length != 24) throw WanxiaoAuthException("交换密钥响应缺字段")
        return Ephemeral(session, key)
    }

    private fun signedPost(action: String, e: Ephemeral, dataJson: String): JSONObject {
        val wrapped = ordered("session" to e.session, "data" to encrypt(dataJson.toByteArray(Charsets.UTF_8), e.appKey))
        val sign = MessageDigest.getInstance("SHA-256").digest(wrapped.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(Locale.US, it) }
        val request = Request.Builder().url(BASE + action).header("User-Agent", UA)
            .header("campusSign", sign).post(wrapped.toRequestBody(JSON)).build()
        val text = try {
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) throw WanxiaoAuthException("登录服务 HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
        } catch (e: WanxiaoAuthException) {
            throw e
        } catch (e: Exception) {
            throw WanxiaoAuthException("登录服务网络错误: ${e.javaClass.simpleName}")
        }
        return try { JSONObject(text) } catch (e: Exception) { throw WanxiaoAuthException("登录服务响应无效") }
    }

    private fun encrypt(bytes: ByteArray, key: String): String {
        val cipher = Cipher.getInstance("DESede/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.toByteArray(Charsets.UTF_8), "DESede"), IvParameterSpec(IV))
        return Base64.getEncoder().encodeToString(cipher.doFinal(bytes))
    }

    private fun decrypt(value: String, key: String): ByteArray {
        val cipher = Cipher.getInstance("DESede/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key.toByteArray(Charsets.UTF_8), "DESede"), IvParameterSpec(IV))
        return cipher.doFinal(Base64.getDecoder().decode(value))
    }

    private fun safeMessage(obj: JSONObject): String = obj.optString("message_", "").take(160)

    companion object {
        private const val BASE = "https://app.17wanxiao.com/campus/"
        private const val UA = "Dalvik/2.1.0 (Linux; U; Android 11; Redmi K20 Pro Premium Edition Build/RKQ1.200826.002)"
        private val IV = "66666666".toByteArray(Charsets.UTF_8)
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val PHONE = Regex("\\+?\\d{6,16}")
        private val CODE = Regex("\\d{4,8}")

        fun ordered(vararg fields: Pair<String, String>): String = fields.joinToString(",", "{", "}") {
            JSONObject.quote(it.first) + ":" + JSONObject.quote(it.second)
        }

        fun defaultClient(): OkHttpClient = HttpClients.builder()
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS).callTimeout(35, TimeUnit.SECONDS).build()
    }
}

class WanxiaoAuthException(message: String) : Exception(message)
