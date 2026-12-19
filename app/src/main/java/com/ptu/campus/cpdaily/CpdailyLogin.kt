package com.ptu.campus.cpdaily

import com.ptu.campus.util.HttpClients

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
import java.io.IOException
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

    @Synchronized
    fun clear() {
        store.clear()
    }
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
    /** 仅单测注入本地 HTTP 服务；生产使用官方地址。 */
    private val tenantListUrl: String = TENANT_LIST,
    private val tenantInfoUrl: String = TENANT_INFO,
) {
    private val jar = CpdailyCookieJar()
    private val http: OkHttpClient = HttpClients.builder()
        .cookieJar(jar)
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
    private val httpNoRedirect: OkHttpClient = HttpClients.builder()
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
        val (_, listBytes) = get(tenantListUrl).let { it.first to it.third }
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
        val (_, _, infoBytes) = get("$tenantInfoUrl?ids=${URLEncoder.encode(tid, "UTF-8")}")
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
        // 每次 prepare 都是全新的登录挑战：丢掉上一次的 cookie/lt/图片，避免过期会话反复触发错误。
        jar.clear()
        base = ""
        lt = ""
        salt = ""
        needCaptcha = false
        challenge = null
        tenant = CpdailyTenant(cfg.tenantId, cfg.school, "CLOUD", "", "")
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
            captcha = fetchCaptchaImage()
        }
        return CpdailyLoginChallenge(needCaptcha, captcha, tenant).also { challenge = it }
    }

    /**
     * 图形码只接受真正的图片字节。旧实现把任何 >64 字节的 200 响应（包括错误 JSON/HTML）当 PNG，
     * 解码失败后又用旧 lt 重试；这里校验魔数，瞬时故障最多重试一次并明确报错。
     */
    private fun fetchCaptchaImage(): CpdailyCaptcha {
        val url = "$base/generateCaptcha?ltId=${URLEncoder.encode(lt, "UTF-8")}"
        var finalError = CpdailyLoginException("CAPTCHA_EMPTY", "图形验证码接口没有返回有效图片，请点「换一张」重试")
        for (attempt in 0..1) {
            var retryable = true
            try {
                val req = Request.Builder().url(url)
                    .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                    .header("Accept-Language", "zh-CN,zh;q=0.9")
                    .header("Referer", "$base/login")
                    .header("User-Agent", cfg.campusUserAgent())
                    .get().build()
                http.newCall(req).execute().use { r ->
                    if (r.code !in 200..299) {
                        retryable = r.code in 500..599
                        val hint = when (r.code) {
                            401, 403 -> "登录会话已失效，请点「换一张」重试"
                            404 -> "图形验证码接口暂不可用，请改用短信验证码登录"
                            429 -> "图形验证码请求过于频繁，请稍后再试"
                            in 500..599 -> "图形验证码服务暂时不可用（HTTP ${r.code}），请稍后重试"
                            else -> "获取图形验证码失败（HTTP ${r.code}），请点「换一张」重试"
                        }
                        throw CpdailyLoginException("CAPTCHA_HTTP_${r.code}", hint)
                    }
                    val img = r.body?.bytes() ?: ByteArray(0)
                    val mime = imageMime(img)
                    if (img.size <= 64 || mime == null) {
                        throw CpdailyLoginException(
                            "CAPTCHA_INVALID_IMAGE",
                            "图形验证码接口返回的不是有效图片，请点「换一张」重试",
                        )
                    }
                    return CpdailyCaptcha(mime, img)
                }
            } catch (e: CpdailyLoginException) {
                finalError = e
                if (!retryable || attempt == 1) throw e
            } catch (_: IOException) {
                finalError = CpdailyLoginException(
                    "CAPTCHA_NETWORK",
                    "获取图形验证码时网络连接失败，请检查网络后点「换一张」重试",
                )
                if (attempt == 1) throw finalError
            }
            if (attempt == 0) {
                try {
                    Thread.sleep(300)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw CpdailyLoginException("CAPTCHA_CANCELLED", "获取图形验证码已中断，请重试")
                }
            }
        }
        throw finalError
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

        private val PNG_MAGIC = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        )

        /** 按图片魔数识别，不信任可能为 text/html 或 application/json 的 Content-Type。 */
        fun imageMime(bytes: ByteArray): String? {
            fun at(i: Int): Int = bytes[i].toInt() and 0xFF
            if (bytes.size >= 8 && PNG_MAGIC.indices.all { bytes[it] == PNG_MAGIC[it] }) return "image/png"
            if (bytes.size >= 3 && at(0) == 0xFF && at(1) == 0xD8 && at(2) == 0xFF) return "image/jpeg"
            val head = bytes.take(12).toByteArray().toString(Charsets.ISO_8859_1)
            if (head.startsWith("GIF87a") || head.startsWith("GIF89a")) return "image/gif"
            if (head.startsWith("RIFF") && head.regionMatches(8, "WEBP", 0, 4)) return "image/webp"
            return null
        }
    }
}
