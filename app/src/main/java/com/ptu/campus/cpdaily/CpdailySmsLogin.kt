package com.ptu.campus.cpdaily

import com.ptu.campus.util.HttpClients

import okhttp3.Cookie
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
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
 * 今日校园 App 9.9.28 的手机号 + 短信验证码登录（first_v4，cpdaily 账号体系）。
 *
 * 协议来自官方 App 抓包：
 * 1. `mobile/messageCode/v-8222`：手机号用 ckey_cpdaily 做 AES-128-CBC，外层 `{a,b}`；
 *    必须 `data.status == 200` 才算受理，`status == 1` 是频繁提示。
 * 2. `mobileLogin/v-8222`：`{c:手机号,d:验证码,e:"CPDAILY",f:"86"}` 同样加密；响应 data
 *    本身又是一段 AES 密文，解密后才能拿到 sessionToken / tgc。
 * 3. `new/validation`：用登录会话把 tgc 确认成 tgcValidate。
 * 4. 带加密的 sessiontoken 头访问学校域名，由 IAP 用 tgc 换 ticket，最终回种 MOD_AUTH_CAS。
 *
 * 只有第 4 步拿到真正的 MOD_AUTH_CAS 才算登录成功；它才是签到接口使用的 Cookie。
 */
class CpdailySmsSession(
    private val cfg: CpdailyConfig,
    private val apiBase: String = SMS_API_BASE,
    /** 仅单测注入本地 HTTP 服务；生产必须走 https 的 [CpdailyConfig.campusHost]。 */
    private val campusBaseOverride: String? = null,
) {
    private val mobileHttp = HttpClients.builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
    private val campusJar = CpdailyCookieJar()
    private val campusHttp = HttpClients.builder()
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

    /** CpdailyInfo 的设备字段（注意 cpdailyVersion 与 0 坐标，均与 App 9.9.28 一致）。 */
    private fun cpdailyInfoJson(): String = JSONObject()
        .put("systemName", "android")
        .put("systemVersion", "13")
        .put("model", cfg.campusModel())
        .put("deviceId", cfg.deviceId)
        .put("appVersion", "9.9.28")
        .put("cpdailyVersion", "9.9.28")
        .put("lon", 0)
        .put("lat", 0)
        .put("userId", "")
        .toString()

    /**
     * App 的公共请求头。游客态（发验证码、首次登录）的 sessiontoken 是固定的
     * `szFn6zAbjjU=`；登录后必须同时带 DES(sessionToken) 的请求头和明文 sessionToken
     * 的 Cookie，二者缺一不可。这里不发抓包里不存在的 Cpdaily-Extension/RetrofitHeader。
     */
    private fun cpdHeaders(sessionToken: String = "", jsonBody: Boolean = true): Headers {
        val b = Headers.Builder()
        val tokenHeader = if (sessionToken.isEmpty()) CPD_SESSION_TOKEN else des(sessionToken)
        b.add("sessiontokenkey", tokenHeader)
        b.add("sessiontoken", tokenHeader)
        b.add("clienttype", "cpdaily_student")
        b.add("tenantid", tenantId)
        b.add("user-agent", cfg.campusUserAgent())
        b.add("devicetype", "1")
        b.add("cpdailyclienttype", "CPDAILY")
        b.add("accept-language", "zh")
        b.add("cpdailystandalone", "0")
        b.add("cpdailyinfo", CpdailyCrypto.encryptCpdailyInfo(cpdailyInfoJson()))
        if (jsonBody) b.add("content-type", "application/json; charset=UTF-8")
        if (sessionToken.isNotEmpty()) {
            b.add("cookie", "clientType=cpdaily_student; tenantId=$tenantId; standAlone=0; sessionToken=$sessionToken")
        }
        return b.build()
    }

    private fun postCpd(path: String, body: JSONObject, sessionToken: String = ""): JSONObject {
        val req = Request.Builder().url("$apiBase$path").headers(cpdHeaders(sessionToken))
            .post(body.toString().toRequestBody(JSON_MEDIA)).build()
        mobileHttp.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            return runCatching { JSONObject(text) }.getOrElse {
                throw CpdailyLoginException("SMS_BAD_RESPONSE", "短信登录接口返回异常（HTTP ${r.code}），请稍后重试")
            }
        }
    }

    /** first_v4 外层信封。 */
    private fun envelope(json: String): JSONObject =
        JSONObject().put("a", CpdailyCrypto.encryptSmsData(json)).put("b", "first_v4")

    /** 发送短信验证码。只有 errCode==0 且 data.status==200 才算真正发出。 */
    fun sendCode(phoneRaw: String) {
        val phone = phoneRaw.trim()
        if (!isPhoneValid(phone)) throw CpdailyLoginException("SMS_PHONE", "请输入 11 位手机号")
        resolveTenant()
        // HAR #290 的 a 解密后就是纯手机号（不是 JSON），与登录表单的四个字段不同。
        val js = postCpd(SMS_MESSAGE_CODE, envelope(phone))
        val code = value(js, "errCode")
        if (!isSuccessCode(js.opt("errCode"))) {
            val message = when (code) {
                "2011" -> "验证码发送失败，请检查手机号是否正确，或稍后再试"
                else -> value(js, "errMsg").ifBlank { "验证码发送失败" } + if (code.isNotEmpty()) "（错误码 $code）" else ""
            }
            throw CpdailyLoginException("SMS_SEND_$code", message)
        }
        val data = js.optJSONObject("data")
        val status = value(data, "status")
        if (status != "200") {
            val tip = value(data, "tipMsg").ifBlank { "验证码发送失败，请稍后重试" }
            val wait = value(data, "countdown").toIntOrNull()
            val suffix = if (wait != null && wait > 0) "（${wait} 秒后可重试）" else ""
            throw CpdailyLoginException("SMS_SEND_STATUS_${status.ifBlank { "UNKNOWN" }}", tip + suffix)
        }
    }

    /** 校验短信验证码 → 设备校验 → 用会话/tgc 换取 MOD_AUTH_CAS。 */
    fun login(phoneRaw: String, codeRaw: String): CpdailySmsLoginResult {
        val phone = phoneRaw.trim()
        val code = codeRaw.trim()
        if (!isPhoneValid(phone)) throw CpdailyLoginException("SMS_PHONE", "请输入 11 位手机号")
        if (code.isEmpty()) throw CpdailyLoginException("SMS_CODE", "请输入短信验证码")
        if (!code.all(Char::isDigit)) throw CpdailyLoginException("SMS_CODE", "短信验证码应为数字")
        resolveTenant()
        val form = JSONObject()
            .put("c", phone)
            .put("d", code)
            .put("e", "CPDAILY")
            .put("f", "86")
        val js = postCpd(SMS_MOBILE_LOGIN, envelope(form.toString()))
        val errCode = value(js, "errCode")
        if (!isSuccessCode(js.opt("errCode"))) {
            val server = value(js, "errMsg").ifBlank { "短信验证失败" }
            throw CpdailyLoginException("SMS_LOGIN_$errCode", server + if (errCode.isNotEmpty()) "（错误码 $errCode）" else "")
        }
        val sealed = js.opt("data") as? String
        if (sealed.isNullOrBlank()) throw CpdailyLoginException("SMS_NO_SESSION", "短信验证已通过，但没拿到登录会话，请重试")
        val data = try {
            JSONObject(CpdailyCrypto.decryptSmsData(sealed))
        } catch (_: Exception) {
            throw CpdailyLoginException("SMS_BAD_SESSION", "登录响应校验失败，请重新获取验证码")
        }
        var sessionToken = value(data, "sessionToken")
        var tgc = value(data, "tgc")
        var name = value(data, "name")
        var tenantName = value(data, "tenantName")
        var deviceStatus = value(data, "deviceStatus")
        if (sessionToken.isEmpty()) throw CpdailyLoginException("SMS_NO_SESSION", "短信验证已通过，但没拿到登录会话，请重试")

        if (tgc.isNotEmpty()) {
            val validate = postCpd(SMS_VALIDATION, JSONObject().put("tgc", des(tgc)), sessionToken)
            val vcode = value(validate, "errCode")
            if (!isSuccessCode(validate.opt("errCode"))) {
                val why = value(validate, "errMsg").ifBlank { "登录设备校验失败，请重试" }
                throw CpdailyLoginException("SMS_VALIDATE_$vcode", why + if (vcode.isNotEmpty()) "（错误码 $vcode）" else "")
            }
            val vd = validate.optJSONObject("data")
            if (vd != null) {
                value(vd, "sessionToken").takeIf { it.isNotEmpty() }?.let { sessionToken = it }
                value(vd, "tgc").takeIf { it.isNotEmpty() }?.let { tgc = it }
                value(vd, "name").takeIf { it.isNotEmpty() }?.let { name = it }
                value(vd, "tenantName").takeIf { it.isNotEmpty() }?.let { tenantName = it }
                value(vd, "deviceStatus").takeIf { it.isNotEmpty() }?.let { deviceStatus = it }
            }
        }

        val cookie = exchangeCookie(sessionToken, tgc)
        return CpdailySmsLoginResult(
            cookie = cookie,
            sessionToken = sessionToken,
            tgc = tgc,
            name = name,
            tenantName = tenantName,
            deviceStatus = deviceStatus,
        )
    }

    /**
     * App 端换票：先用加密 sessiontoken 头访问学校域名，收到 IAP 跳转后带
     * CASTGC/AUTHTGC=tgc 访问 /iap/login，跟随它下发的 ticket，最后收 MOD_AUTH_CAS。
     * 返回时只保留签到真正使用的这一段 Cookie，不把会话密钥/票据写进配置。
     */
    private fun exchangeCookie(sessionToken: String, tgc: String): String {
        val campus = cfg.campusHost.trim().trimEnd('/').ifBlank { "ptu.campusphere.net" }
        val origin = campusBaseOverride?.trimEnd('/') ?: "https://$campus"
        val url = origin + COOKIE_EXCHANGE_PATH
        val host = url.toHttpUrlOrNull()?.host ?: campus
        campusJar.clear()
        fun put(name: String, value: String) {
            campusJar.saveFromResponse(
                url.toHttpUrlOrNull()!!,
                listOf(Cookie.Builder().domain(host).path("/").name(name).value(value).build()),
            )
        }
        put("clientType", "cpdaily_student")
        put("tenantId", tenantId)
        put("standAlone", "0")
        put("sessionToken", sessionToken)
        if (tgc.isNotBlank()) {
            // IAP 的 TGC Cookie 名就是 CASTGC / AUTHTGC，值直接使用验证接口返回的 tgc。
            put("CASTGC", tgc)
            put("AUTHTGC", tgc)
        }
        try {
            val req = Request.Builder().url(url).headers(cpdHeaders(sessionToken, jsonBody = false)).get().build()
            campusHttp.newCall(req).execute().use { r -> r.body?.bytes() }
        } catch (_: Exception) {
            // 可能已经在重定向链中拿到 MOD_AUTH_CAS；下面统一检查。
        }
        val cas = campusJar.all().lastOrNull { it.name == "MOD_AUTH_CAS" }?.value.orEmpty()
        if (cas.isEmpty()) {
            throw CpdailyLoginException("SMS_COOKIE", "登录成功，但未能换取签到 Cookie（MOD_AUTH_CAS），请稍后重试")
        }
        return "MOD_AUTH_CAS=$cas"
    }

    private fun des(text: String): String = CpdailyCrypto.desCbcBase64(text, SMS_DES_KEY)

    companion object {
        const val SMS_API_BASE = "https://mobile.campushoy.com"
        const val SMS_DES_KEY = "XCE927=="
        const val CPD_SESSION_TOKEN = "szFn6zAbjjU="
        const val TENANT_LIST = "/v6/config/guest/tenant/list"
        const val SMS_MESSAGE_CODE = "/app/auth/authentication/mobile/messageCode/v-8222"
        const val SMS_MOBILE_LOGIN = "/app/auth/authentication/mobileLogin/v-8222"
        const val SMS_VALIDATION = "/v6/auth/authentication/new/validation"
        private const val DEFAULT_TENANT = "ptu"
        private val JSON_MEDIA = "application/json; charset=UTF-8".toMediaType()
        private const val COOKIE_EXCHANGE_PATH =
            "/wec-smmp-mobile/navbar/mobile/listnavbar/v4?oick=9a0c7f20"

        fun isPhoneValid(phone: String): Boolean = phone.length == 11 && phone.all(Char::isDigit)

        fun isSuccessCode(code: Any?): Boolean = code?.toString()?.trim() in setOf("0", "200")

        /** 短信码与 OTP 的界面展示：保留前三/后四位，不在日志里打完整手机号。 */
        fun maskPhone(phone: String): String =
            if (phone.length >= 7) phone.take(3) + "****" + phone.takeLast(4) else phone
    }
}
