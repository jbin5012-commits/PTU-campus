package com.ptu.campus.cpdaily

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class CpdailyLoginException(val reasonCode: String, message: String) : Exception(message)

data class CpdailyTenant(
    val tenantId: String,
    val name: String,
    val joinType: String,
    val idsUrl: String,
    val ampUrl: String,
)

data class CpdailyLoginChallenge(
    val needCaptcha: Boolean,
    val captcha: CpdailyCaptcha?,
    val tenant: CpdailyTenant,
)

/** 登录流程内的 cookie jar，lt / 验证码 / doLogin 必须共用。 */
class CpdailyCookieJar : CookieJar {
    private val store = LinkedHashMap<String, Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        for (c in cookies) store["${c.name}|${c.domain}|${c.path}"] = c
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> =
        store.values.filter { it.matches(url) }

    @Synchronized
    fun all(): List<Cookie> = store.values.toList()

    @Synchronized
    fun names(): List<String> = store.values.map { it.name }

    @Synchronized
    fun header(): String = store.values.joinToString("; ") { "${it.name}=${it.value}" }

    @Synchronized
    fun has(name: String): Boolean = store.values.any { it.name == name }
}

/**
 * 今日校园登录（学校统一身份认证 IAP）。
 *
 * 链路：tenant/list → tenant/info → {idsUrl}/security/lt → checkNeedCaptcha
 *   → generateCaptcha（需要时）→ doLogin（明文先试，失败用 AES(salt) 重试）
 *   → 跟随 CAS 回调 → 访问签到 H5 首页取 MOD_AUTH_CAS。
 * 每次实例 = 一个登录会话；图形验证码与 lt 绑定，失败后由上层丢弃重建。
 */
class CpdailyLoginSession(
    private val cfg: CpdailyConfig,
    val username: String,
) {
    private val jar = CpdailyCookieJar()
    private val http: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(jar)
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
    private val httpNoRedirect: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(jar)
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    var tenant: CpdailyTenant = CpdailyTenant(cfg.tenantId, cfg.school, "CLOUD", "", "")
        private set
    private var base: String = ""
    private var lt: String = ""
    private var salt: String = ""
    var needCaptcha: Boolean = false
        private set
    var challenge: CpdailyLoginChallenge? = null
        private set

    private fun jsonHeaders(): okhttp3.Headers =
        okhttp3.Headers.Builder()
            .add("Accept", "application/json, text/plain, */*")
            .add("X-Requested-With", "XMLHttpRequest")
            .add("Origin", originOf(base))
            .add("Referer", "$base/")
            .add("User-Agent", cfg.campusUserAgent())
            .build()

    private fun originOf(url: String): String {
        val u = url.toHttpUrlOrNull() ?: return ""
        return "${u.scheme}://${u.host}" + if (u.port != 80 && u.port != 443) ":${u.port}" else ""
    }

    private fun get(url: String): Triple<Int, okhttp3.Headers, ByteArray> {
        val req = Request.Builder().url(url).header("User-Agent", cfg.campusUserAgent())
            .header("Accept", "*/*").get().build()
        http.newCall(req).execute().use { r ->
            return Triple(r.code, r.headers, r.body?.bytes() ?: ByteArray(0))
        }
    }

    private fun postJson(url: String, body: String = "{}"): JSONObject {
        val req = Request.Builder().url(url).headers(jsonHeaders())
            .post(body.toRequestBody("application/json;charset=UTF-8".toMediaType())).build()
        http.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            return runCatching { JSONObject(text) }.getOrElse {
                throw CpdailyLoginException("BAD_RESPONSE", "接口返回异常（HTTP ${r.code}）：${text.take(120)}")
            }
        }
    }

    private fun findTenant(): CpdailyTenant {
        val (_, listBytes) = get(TENANT_LIST).let { it.first to it.third }
        val listJs = runCatching { JSONObject(String(listBytes, Charsets.UTF_8)) }.getOrNull()
            ?: throw CpdailyLoginException("TENANT", "学校列表获取失败")
        val data = listJs.optJSONArray("data") ?: throw CpdailyLoginException("TENANT", "学校列表为空")
        val school = cfg.school.trim()
        var exact: JSONObject? = null
        var fuzzy: JSONObject? = null
        for (i in 0 until data.length()) {
            val s = data.optJSONObject(i) ?: continue
            val name = s.optString("name")
            if (name == school) exact = s
            if (fuzzy == null && school.isNotEmpty() && name.contains(school)) fuzzy = s
        }
        val hit = exact ?: fuzzy ?: throw CpdailyLoginException("TENANT", "没找到「$school」，检查学校全名")
        val tid = hit.optString("id")
        val (_, _, infoBytes) = get("$TENANT_INFO?ids=${URLEncoder.encode(tid, "UTF-8")}")
        val infoJs = runCatching { JSONObject(String(infoBytes, Charsets.UTF_8)) }.getOrNull()
        val info = infoJs?.optJSONArray("data")?.optJSONObject(0)
            ?: throw CpdailyLoginException("TENANT", "学校租户详情获取失败")
        return CpdailyTenant(
            tenantId = info.optString("id").ifBlank { tid },
            name = info.optString("name"),
            joinType = info.optString("joinType"),
            idsUrl = info.optString("idsUrl").trimEnd('/'),
            ampUrl = info.optString("ampUrl").ifBlank { info.optString("ampUrl2") },
        )
    }

    private fun iapBase(t: CpdailyTenant): String {
        val ids = t.idsUrl
        return when {
            ids.isEmpty() -> ""
            ids.endsWith("/iap") -> ids
            else -> "$ids/iap"
        }
    }

    /** 取 lt + 判断是否需要图形验证码 + 取图。 */
    fun prepare(): CpdailyLoginChallenge {
        tenant = findTenant()
        base = iapBase(tenant)
        if (base.isEmpty()) throw CpdailyLoginException("TENANT", "租户没返回 idsUrl，无法定位统一身份认证")
        if (!tenant.joinType.equals("CLOUD", ignoreCase = true)) {
            throw CpdailyLoginException("NOT_CLOUD", "该学校的登录方式不是统一身份认证（IAP），请改用「手动 Cookie」导入")
        }
        val ltJs = postJson("$base/security/lt")
        val result = ltJs.optJSONObject("result") ?: JSONObject()
        lt = result.optString("_lt")
        salt = result.optString("_encryptSalt")
        if (lt.isEmpty()) throw CpdailyLoginException("LT", "拿不到 lt，统一身份认证接口可能改版")
        val check = postJson("$base/checkNeedCaptcha?username=${URLEncoder.encode(username, "UTF-8")}")
        needCaptcha = check.optBoolean("needCaptcha", false)

        var captcha: CpdailyCaptcha? = null
        if (needCaptcha) {
            val (st, hdrs, img) = get("$base/generateCaptcha?ltId=${URLEncoder.encode(lt, "UTF-8")}")
            if (st in 200..299 && img.size > 64) {
                val ct = hdrs["Content-Type"].orEmpty().lowercase()
                val jpeg = "jpeg" in ct || "jpg" in ct || (img.size >= 2 && img[0] == 0xFF.toByte() && img[1] == 0xD8.toByte())
                captcha = CpdailyCaptcha(if (jpeg) "image/jpeg" else "image/png", img)
            }
        }
        return CpdailyLoginChallenge(needCaptcha, captcha, tenant).also { challenge = it }
    }

    private data class LoginPost(val redirect: String?, val code: String)

    private fun postLogin(pwdValue: String, captchaText: String): LoginPost {
        val form = FormBody.Builder()
            .add("username", username)
            .add("password", pwdValue)
            .add("lt", lt)
            .add("captcha", captchaText)
            .add("dllt", "")
            .add("mobile", "")
            .add("rememberMe", "false")
            .build()
        val headers = okhttp3.Headers.Builder()
            .add("Accept", "application/json, text/javascript, */*; q=0.01")
            .add("X-Requested-With", "XMLHttpRequest")
            .add("Origin", originOf(base))
            .add("Referer", "$base/login")
            .add("User-Agent", cfg.campusUserAgent())
            .build()
        val req = Request.Builder().url("$base/doLogin").headers(headers).post(form).build()
        httpNoRedirect.newCall(req).execute().use { r ->
            if (r.code in listOf(301, 302, 303, 307, 308)) {
                val loc = r.header("Location") ?: return LoginPost(null, "?")
                return LoginPost(loc, "REDIRECT")
            }
            val text = r.body?.string().orEmpty()
            val js = runCatching { JSONObject(text) }.getOrNull()
                ?: throw CpdailyLoginException("BAD_RESPONSE", "doLogin 返回非 JSON（HTTP ${r.code}）：${text.take(160)}")
            val code = js.optString("resultCode").ifBlank { js.optString("message").ifBlank { "?" } }
            return LoginPost(null, code)
        }
    }

    /**
     * 提交账号密码。明文先试，被拒后用 AES(random64+password, salt) 再试一次。
     * @return 可写入配置的 cookie 字符串（含 MOD_AUTH_CAS）。
     */
    fun submit(password: String, captchaText: String = ""): Pair<String, CpdailyTenant> {
        if (base.isEmpty() || lt.isEmpty()) throw CpdailyLoginException("NOT_PREPARED", "登录会话尚未准备")
        if (needCaptcha && captchaText.isBlank()) throw CpdailyLoginException("CAPTCHA_REQUIRED", "需要图形验证码")
        val modes = mutableListOf("plain" to password)
        if (salt.isNotEmpty()) {
            runCatching {
                CpdailyCrypto.encryptIapPassword(CpdailyCrypto.randomIapPrefix(64), password, salt)
            }.getOrNull()?.let { modes += "aes" to it }
        }
        var redirect: String? = null
        var idx = 0
        while (idx < modes.size) {
            val (label, value) = modes[idx]
            val r = postLogin(value, captchaText.trim())
            when (r.code) {
                "REDIRECT" -> {
                    redirect = r.redirect
                    idx = modes.size
                }
                "CAPTCHA_NOTMATCH" -> throw CpdailyLoginException("CAPTCHA_NOTMATCH", "验证码错误或已过期")
                "LT_NOTMATCH" -> throw CpdailyLoginException("LT_NOTMATCH", "登录会话已过期，正在换新图")
                "FAIL_UPNOTMATCH" -> {
                    if (label == "plain" && idx + 1 < modes.size) {
                        idx += 1
                    } else {
                        throw CpdailyLoginException("FAIL_UPNOTMATCH", "用户名或密码不对")
                    }
                }
                else -> throw CpdailyLoginException("LOGIN_RESULT_${r.code}", "登录失败：${r.code}")
            }
        }
        if (!redirect.isNullOrBlank()) {
            runCatching { get(redirect!!) }
        }
        val cookie = grabModAuthCas()
        return cookie to tenant
    }

    private fun grabModAuthCas(): String {
        val campus = cfg.campusHost.trim().ifBlank { "ptu.campusphere.net" }
        val paths = listOf(
            "/wec-counselor-attendance-apps/student/mobileStudent/index.html",
            "/wec-portal-mobile/client/",
            "/wec-portal-mobile/client/admin",
            "/wec-counselor-attendance-apps/stu/mobile/index.html",
        )
        for (p in paths) {
            runCatching { get("https://$campus$p") }
            if (jar.has("MOD_AUTH_CAS")) break
        }
        val header = jar.header()
        if (!jar.has("MOD_AUTH_CAS")) {
            if (header.isNotBlank()) return header
            throw CpdailyLoginException("NO_COOKIE", "登录成功但没拿到 MOD_AUTH_CAS")
        }
        return header
    }

    companion object {
        const val TENANT_LIST = "https://mobile.campushoy.com/v6/config/guest/tenant/list"
        const val TENANT_INFO = "https://mobile.campushoy.com/v6/config/guest/tenant/info"
    }
}
