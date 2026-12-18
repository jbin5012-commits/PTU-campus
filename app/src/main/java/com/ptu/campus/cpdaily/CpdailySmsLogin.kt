package com.ptu.campus.cpdaily

import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** 短信验证成功后，换取签到域 Cookie 所需的结果。令牌只留在内存，不写入日志。 */
data class CpdailySmsLoginResult(
    val cookie: String,
    val sessionToken: String,
    val tgc: String,
    val name: String,
    val tenantName: String,
    val deviceStatus: String,
)

/**
 * 今日校园 App 的手机号 + 短信验证码登录（cpdaily 账号体系，不走学校统一身份认证）。
 *
 * 手机号、短信验证码、tgc 与 AmpCookies 都按 App 的方式做 DES-CBC。短信入口固定用
 * [SMS_API_BASE]：www.cpdaily.com 在部分网络已无 DNS，mobile.campushoy.com 是同一后端的可用入口。
 * 登录成功不等于拿到签到 Cookie：还要拿 sessionToken/tgc 在学校签到域名换取 MOD_AUTH_CAS。
 */
class CpdailySmsSession(
    private val cfg: CpdailyConfig,
    private val apiBase: String = SMS_API_BASE,
    /** 仅单测注入本地 HTTP 服务；生产必须走 https 的 [CpdailyConfig.campusHost]。 */
    private val campusBaseOverride: String? = null,
) {
    private val mobileHttp = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
    private val campusJar = CpdailyCookieJar()
    private val campusHttp = OkHttpClient.Builder()
        .cookieJar(campusJar)
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    var tenantId: String = cfg.tenantId.trim().ifBlank { DEFAULT_TENANT }
        private set
    private var tenantResolved = false

    private fun value(o: JSONObject?, name: String): String {
        val v = o?.opt(name) ?: return ""
        return if (v == JSONObject.NULL) "" else v.toString().trim()
    }

    /** 按学校名查 tenantId；这一步失败时沿用本地配置，不阻断短信接口。 */
    private fun resolveTenant() {
        if (tenantResolved) return
        tenantResolved = true
        try {
            val req = Request.Builder().url("$apiBase$TENANT_LIST")
                .header("User-Agent", cfg.campusUserAgent()).get().build()
            mobileHttp.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return
                val data = JSONObject(r.body?.string().orEmpty()).optJSONArray("data") ?: return
                val school = cfg.school.trim()
                var exact = ""
                var fuzzy = ""
                for (i in 0 until data.length()) {
                    val item = data.optJSONObject(i) ?: continue
                    val name = item.optString("name")
                    val id = item.optString("id").trim()
                    if (id.isEmpty()) continue
                    if (name == school) exact = id
                    if (fuzzy.isEmpty() && school.isNotEmpty() && name.contains(school)) fuzzy = id
                }
                val selected = exact.ifEmpty { fuzzy }
                if (selected.isNotEmpty()) tenantId = selected
            }
        } catch (_: Exception) {
            // 离线 / 校园列表临时故障：继续使用配置中的 ptu 等租户 ID。
        }
    }

    /** App 的公共请求头。不手动加 Accept-Encoding，让 OkHttp 透明处理 gzip。 */
    private fun cpdHeaders(): Headers {
        val b = Headers.Builder()
            .add("Content-Type", "application/json; charset=UTF-8")
            .add("User-Agent", cfg.campusUserAgent())
            .add("SessionToken", CPD_SESSION_TOKEN)
            .add("clientType", "cpdaily_student")
            .add("deviceType", "1")
            .add("CpdailyStandAlone", "0")
            .add("RetrofitHeader", "9.9.28")
            .add("Connection", "Keep-Alive")
        if (tenantId.isNotEmpty()) b.add("tenantId", tenantId)
        val ext = JSONObject()
            .put("lon", cfg.defaultLng)
            .put("lat", cfg.defaultLat)
            .put("model", cfg.campusModel())
            .put("appVersion", "9.9.28")
            .put("systemVersion", "13")
            .put("userId", "")
            .put("systemName", "android")
            .put("deviceId", cfg.deviceId)
        // 设备指纹加密失败只该损失可选的 Cpdaily-Extension，不应让短信登录完全不可用。
        runCatching { CpdailyCrypto.desCbcBase64(ext.toString(), SMS_DES_KEY) }
            .getOrNull()?.takeIf { it.isNotEmpty() }?.let { b.add("Cpdaily-Extension", it) }
        return b.build()
    }

    private fun postCpd(path: String, body: JSONObject): JSONObject {
        val req = Request.Builder().url("$apiBase$path").headers(cpdHeaders())
            .post(body.toString().toRequestBody(JSON_MEDIA)).build()
        mobileHttp.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            return runCatching { JSONObject(text) }.getOrElse {
                throw CpdailyLoginException("SMS_BAD_RESPONSE", "短信登录接口返回异常（HTTP ${r.code}），请稍后重试")
            }
        }
    }

    /** 发送短信验证码。成功才由调用方启动重发倒计时，避免失败后倒计时锁死。 */
    fun sendCode(phoneRaw: String) {
        val phone = phoneRaw.trim()
        if (!isPhoneValid(phone)) throw CpdailyLoginException("SMS_PHONE", "请输入 11 位手机号")
        resolveTenant()
        val js = postCpd(SMS_MESSAGE_CODE, JSONObject().put("mobile", des(phone)))
        val code = value(js, "errCode")
        if (!isSuccessCode(js.opt("errCode"))) {
            val server = value(js, "errMsg")
            val message = when (code) {
                "2011" -> "验证码发送失败，请检查手机号是否正确，或稍后再试"
                else -> server.ifBlank { "验证码发送失败" } + if (code.isNotEmpty()) "（错误码 $code）" else ""
            }
            throw CpdailyLoginException("SMS_SEND_$code", message)
        }
    }

    /** 校验短信验证码，再用 cpdaily 的会话换取签到 Cookie（MOD_AUTH_CAS）。 */
    fun login(phoneRaw: String, codeRaw: String): CpdailySmsLoginResult {
        val phone = phoneRaw.trim()
        val code = codeRaw.trim()
        if (!isPhoneValid(phone)) throw CpdailyLoginException("SMS_PHONE", "请输入 11 位手机号")
        if (code.isEmpty()) throw CpdailyLoginException("SMS_CODE", "请输入短信验证码")
        if (!code.all(Char::isDigit)) throw CpdailyLoginException("SMS_CODE", "短信验证码应为数字")
        resolveTenant()
        val js = postCpd(SMS_MOBILE_LOGIN, JSONObject().put("loginToken", code).put("loginId", phone))
        val data = js.optJSONObject("data")
        var sessionToken = value(data, "sessionToken")
        var tgc = value(data, "tgc")
        val errCode = value(js, "errCode")
        if (!isSuccessCode(js.opt("errCode")) && sessionToken.isEmpty()) {
            val server = value(js, "errMsg").ifBlank { "短信验证失败" }
            throw CpdailyLoginException("SMS_LOGIN_$errCode", server + if (errCode.isNotEmpty()) "（错误码 $errCode）" else "")
        }
        if (sessionToken.isEmpty()) throw CpdailyLoginException("SMS_NO_SESSION", "短信验证已通过，但没拿到登录会话，请重试")

        var deviceStatus = value(data, "deviceStatus")
        // tgc 确认是增强步骤：即使临时失败，也继续尝试用会话换学校 Cookie。
        if (tgc.isNotEmpty()) runCatching {
            val validate = postCpd(SMS_VALIDATION, JSONObject().put("tgc", des(tgc)))
            val vd = validate.optJSONObject("data")
            if (vd != null) {
                value(vd, "sessionToken").takeIf { it.isNotEmpty() }?.let { sessionToken = it }
                value(vd, "deviceStatus").takeIf { it.isNotEmpty() }?.let { deviceStatus = it }
                value(vd, "tgc").takeIf { it.isNotEmpty() }?.let { tgc = it }
            }
        }

        val cookie = exchangeCookie(sessionToken, tgc)
        return CpdailySmsLoginResult(
            cookie = cookie,
            sessionToken = sessionToken,
            tgc = tgc,
            name = value(data, "name"),
            tenantName = value(data, "tenantName"),
            deviceStatus = deviceStatus,
        )
    }

    /**
     * 用 sessionToken / tgc 访问学校域名，让 CAS 回种 MOD_AUTH_CAS。
     * SessionToken 与 AmpCookies 必须是 App 约定的 DES 密文，不能拿短信接口用的明文值直接替换。
     */
    private fun exchangeCookie(sessionToken: String, tgc: String): String {
        val campus = cfg.campusHost.trim().trimEnd('/').ifBlank { "ptu.campusphere.net" }
        val origin = campusBaseOverride?.trimEnd('/') ?: "https://$campus"
        val tok = des(sessionToken)
        val amp = JSONObject().put(
            "AMP1", JSONArray().put(JSONObject().put("value", sessionToken).put("name", "sessionToken")),
        ).put(
            "AMP2", JSONArray().put(JSONObject().put("value", sessionToken).put("name", "sessionToken")),
        )
        val headers = Headers.Builder()
            .add("User-Agent", cfg.campusUserAgent())
            .add("Connection", "Keep-Alive")
            .add("clientType", "cpdaily_student")
            .add("deviceType", "1")
            .add("CpdailyStandAlone", "0")
            .add("RetrofitHeader", "9.9.28")
            .add("SessionToken", tok.ifEmpty { sessionToken })
            .add("TGC", if (tgc.isNotBlank()) des(tgc) else "")
            .add("AmpCookies", des(amp.toString()))
            .build()
        for (path in COOKIE_EXCHANGE_PATHS) {
            try {
                val req = Request.Builder().url(origin + path).headers(headers).get().build()
                campusHttp.newCall(req).execute().use { r -> r.body?.bytes() }
            } catch (_: Exception) {
                // 单个入口超时/5xx 不立刻放弃；可能前一个响应已经种下 MOD_AUTH_CAS。
            }
            if (campusJar.has("MOD_AUTH_CAS")) break
        }
        if (!campusJar.has("MOD_AUTH_CAS")) {
            throw CpdailyLoginException("SMS_COOKIE", "登录成功，但未能换取签到 Cookie（MOD_AUTH_CAS），请稍后重试")
        }
        return CpdailyProtocol.cleanCookie(campusJar.header())
    }

    private fun des(text: String): String = CpdailyCrypto.desCbcBase64(text, SMS_DES_KEY)

    companion object {
        const val SMS_API_BASE = "https://mobile.campushoy.com"
        const val SMS_DES_KEY = "XCE927=="
        const val CPD_SESSION_TOKEN = "szFn6zAbjjU="
        const val TENANT_LIST = "/v6/config/guest/tenant/list"
        const val SMS_MESSAGE_CODE = "/v6/auth/authentication/mobile/messageCode"
        const val SMS_MOBILE_LOGIN = "/v6/auth/authentication/mobileLogin"
        const val SMS_VALIDATION = "/v6/auth/authentication/validation"
        private const val DEFAULT_TENANT = "ptu"
        private val JSON_MEDIA = "application/json; charset=UTF-8".toMediaType()
        private val COOKIE_EXCHANGE_PATHS = listOf(
            "/wec-portal-mobile/client/userStoreAppList",
            "/wec-counselor-attendance-apps/student/mobileStudent/index.html",
            "/wec-counselor-sign-apps/stu/mobile/index.html",
        )

        fun isPhoneValid(phone: String): Boolean = phone.length == 11 && phone.all(Char::isDigit)

        fun isSuccessCode(code: Any?): Boolean = code?.toString()?.trim() in setOf("0", "200")

        /** 128 位短信码与 OTP 的界面展示：保留前三/后四位，不在日志里打完整手机号。 */
        fun maskPhone(phone: String): String =
            if (phone.length >= 7) phone.take(3) + "****" + phone.takeLast(4) else phone
    }
}
