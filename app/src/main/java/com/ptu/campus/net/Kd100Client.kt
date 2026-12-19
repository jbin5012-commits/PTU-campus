package com.ptu.campus.net

import com.ptu.campus.util.HttpClients

import android.content.Context
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 快递100 移动站（m.kuaidi100.com）账号会话客户端。
 *
 * 登录链路（2026-12 对 m.kuaidi100.com 线上页面 mhome.html / app_base.js 核对）：
 *  1. GET https://m.kuaidi100.com/ → 下发 WWWID 与 csrftoken（Domain=.kuaidi100.com, Path=/query）。
 *  2. 取图形验证码 GET /sso/verifycode.do?method=getVerification&random=<r>&name=<手机号>（GIF/JPEG 字节）。
 *  3. 发短信 POST /pcweb/sms/smssend  form: name=<手机号>&validcode=<图形码>&platform=MWWW
 *     请求头 kdcsrftoken = csrftoken 的值（冒号分段取最后一段）。status=200 已发送；10010/10011 图形码缺失或错误。
 *  4. 登录 POST /pcweb/login/webmobilelogin form: phone=<手机号>&code=<短信码>&channel=MPOINT
 *     status=200 时返回 token（网页端写 TOKEN cookie 并赋值全局 token）。
 *  5. 全平台包裹列表 POST /apicenter/xcx.do?method=myquerylist form: token=<token>&platform=MWWW
 *     返回 {status:"200", total, items:[{kuaidiNum,kuaidiCom,comName,lastModify}]}；403 表示 token 失效。
 *
 * Cookie 与 token 落在独立 SharedPreferences（ptu_kd100），进程重启后仍有效。
 */
object Kd100Client {
    private const val BASE = "https://m.kuaidi100.com"
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    private const val PREFS = "ptu_kd100"
    private const val KEY_TOKEN = "token"
    private const val KEY_COOKIES = "cookies_v1"
    private val FORM = "application/x-www-form-urlencoded".toMediaType()

    data class KdResult<T>(val ok: Boolean, val value: T? = null, val message: String = "", val code: String = "")

    /** 全平台包裹条目（快递100 账号下已保存的查件记录）。 */
    data class KdParcel(val number: String, val com: String, val comName: String, val lastModify: String = "")

    private class PersistentCookies(private val ctx: Context) : CookieJar {
        private val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        fun all(): List<Cookie> {
            val raw = prefs.getString(KEY_COOKIES, null) ?: return emptyList()
            val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
            val now = System.currentTimeMillis()
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("n"); val value = o.optString("v")
                val domain = o.optString("d"); val path = o.optString("p", "/")
                val expires = o.optLong("e", 0L)
                if (name.isBlank() || domain.isBlank()) return@mapNotNull null
                if (expires in 1..now) return@mapNotNull null
                runCatching {
                    Cookie.Builder().name(name).value(value).domain(domain).path(path).apply {
                        if (expires > 0) expiresAt(expires)
                    }.build()
                }.getOrNull()
            }
        }

        @Synchronized
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            if (cookies.isEmpty()) return
            val byKey = LinkedHashMap<String, Cookie>()
            all().forEach { byKey[it.domain + "|" + it.path + "|" + it.name] = it }
            cookies.forEach { byKey[it.domain + "|" + it.path + "|" + it.name] = it }
            val arr = JSONArray()
            byKey.values.forEach { c ->
                arr.put(JSONObject().put("n", c.name).put("v", c.value).put("d", c.domain).put("p", c.path).put("e", c.expiresAt))
            }
            prefs.edit().putString(KEY_COOKIES, arr.toString()).apply()
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            all().filter { it.matches(url) }
    }

    @Volatile private var shared: OkHttpClient? = null

    private fun client(ctx: Context): OkHttpClient {
        shared?.let { return it }
        synchronized(this) {
            shared?.let { return it }
            val app = ctx.applicationContext
            val c = HttpClients.builder()
                .cookieJar(PersistentCookies(app))
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
            shared = c
            return c
        }
    }

    fun token(ctx: Context): String =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TOKEN, "").orEmpty()

    fun isLoggedIn(ctx: Context): Boolean = token(ctx).isNotBlank()

    fun logout(ctx: Context) {
        val app = ctx.applicationContext
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_TOKEN).apply()
        client(app).cookieJar.let { jar ->
            if (jar is PersistentCookies) app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_COOKIES).apply()
        }
    }

    private fun cookieValue(ctx: Context, name: String): String {
        val jar = client(ctx).cookieJar
        if (jar !is PersistentCookies) return ""
        return jar.all().lastOrNull { it.name == name }?.value.orEmpty()
    }

    private fun get(ctx: Context, url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", UA)
            .header("Referer", "$BASE/").header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8").get().build()
        return client(ctx).newCall(req).execute().use { it.body?.string().orEmpty() }
    }

    /** 先访问首页拿到 WWWID / csrftoken 会话 Cookie。 */
    private fun warm(ctx: Context) {
        // 已有 csrftoken 就不再重访首页：重复 GET / 可能换发新 csrftoken，让刚取的图形验证码作废
        if (cookieValue(ctx, "csrftoken").isNotBlank()) return
        runCatching { get(ctx, "$BASE/") }
    }

    private fun post(ctx: Context, path: String, form: FormBody, csrf: String = "", xhr: Boolean = true): JSONObject {
        val b = Request.Builder().url("$BASE$path").header("User-Agent", UA)
            .header("Referer", "$BASE/").header("Origin", BASE)
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
        if (xhr) b.header("X-Requested-With", "XMLHttpRequest")
        if (csrf.isNotBlank()) b.header("kdcsrftoken", csrf)
        b.post(form)
        val text = client(ctx).newCall(b.build()).execute().use { it.body?.string().orEmpty() }
        return runCatching { JSONObject(text) }.getOrElse { JSONObject().put("status", -1).put("message", "接口返回异常：${text.take(80)}") }
    }

    /** 图形验证码字节（GIF/JPEG）。先刷新首页会话，保证 csrftoken 与验证码同会话。 */
    fun fetchCaptcha(ctx: Context, phone: String): KdResult<ByteArray> {
        val p = phone.trim()
        if (p.length < 11) return KdResult(false, message = "请先填写 11 位手机号")
        return try {
            warm(ctx)
            val url = "$BASE/sso/verifycode.do?method=getVerification&random=${Math.random()}&name=$p"
            val req = Request.Builder().url(url).header("User-Agent", UA)
                .header("Referer", "$BASE/").header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8").get().build()
            client(ctx).newCall(req).execute().use { resp ->
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                val type = resp.header("Content-Type").orEmpty()
                if (resp.code != 200 || bytes.isEmpty() || type.startsWith("application/json") || type.startsWith("text/")) {
                    KdResult(false, message = "验证码获取失败（HTTP ${resp.code} ${type.take(30)}）")
                } else {
                    KdResult(true, bytes, "验证码已获取")
                }
            }
        } catch (e: Exception) {
            KdResult(false, message = e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * 发送短信验证码（旧版图片验证码通道）。
     * 返回 code="CAPTCHA" 表示需要/刷新图形验证码；ok=true 表示短信已发出。
     */
    fun sendSms(ctx: Context, phone: String, validcode: String): KdResult<String> {
        val p = phone.trim()
        if (p.length < 11) return KdResult(false, message = "请先填写 11 位手机号")
        return try {
            warm(ctx)
            val csrfRaw = cookieValue(ctx, "csrftoken")
            val csrf = csrfRaw.split(":").lastOrNull().orEmpty()
            val form = FormBody.Builder().add("name", p).add("validcode", validcode.trim()).add("platform", "MWWW").build()
            val j = post(ctx, "/pcweb/sms/smssend", form, csrf)
            val st = j.optInt("status", -1)
            when (st) {
                200 -> KdResult(true, "验证码已发送", "验证码已发送到 $p")
                10010 -> KdResult(false, message = "请输入图片验证码", code = "CAPTCHA")
                10011 -> KdResult(false, message = "图片验证码错误，请刷新后重试", code = "CAPTCHA")
                else -> KdResult(false, message = j.optString("message").ifBlank { "发送失败（status=$st）" })
            }
        } catch (e: Exception) {
            KdResult(false, message = e.message ?: e.javaClass.simpleName)
        }
    }

    /** 手机号 + 短信验证码登录；成功后 token 落盘。 */
    fun loginBySms(ctx: Context, phone: String, code: String): KdResult<String> {
        val p = phone.trim(); val c = code.trim()
        if (p.length < 11) return KdResult(false, message = "请先填写 11 位手机号")
        if (c.length < 4) return KdResult(false, message = "请填写短信验证码")
        return try {
            warm(ctx)
            val form = FormBody.Builder().add("phone", p).add("code", c).add("channel", "MPOINT").build()
            val j = post(ctx, "/pcweb/login/webmobilelogin", form, "")
            val st = j.optInt("status", -1)
            if (st == 200) {
                val t = j.optString("token")
                if (t.isBlank()) return KdResult(false, message = "登录响应缺少 token")
                ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_TOKEN, t).apply()
                KdResult(true, t, "快递100 已登录")
            } else {
                val msg = j.optString("message").ifBlank { "登录失败（status=$st）" }
                KdResult(false, message = msg, code = if (j.optString("isvalid") == "1") "CAPTCHA" else "")
            }
        } catch (e: Exception) {
            KdResult(false, message = e.message ?: e.javaClass.simpleName)
        }
    }

    /** 解析 myquerylist 的 items 数组（纯函数，单测可覆盖）。 */
    fun parseItems(j: JSONObject): List<KdParcel> {
        val arr = j.optJSONArray("items") ?: return emptyList()
        val out = ArrayList<KdParcel>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val num = o.optString("kuaidiNum").trim()
            if (num.isBlank()) continue
            out.add(KdParcel(number = num, com = o.optString("kuaidiCom").trim(), comName = o.optString("comName").trim(), lastModify = o.optString("lastModify").trim()))
        }
        return out.distinctBy { it.number.uppercase() }
    }

    /** 拉取账号下全平台包裹列表（快递100「我的查件」）。 */
    fun syncList(ctx: Context): KdResult<List<KdParcel>> {
        val t = token(ctx)
        if (t.isBlank()) return KdResult(false, message = "未登录快递100", code = "AUTH")
        return try {
            val form = FormBody.Builder().add("token", t).add("platform", "MWWW").build()
            val j = post(ctx, "/apicenter/xcx.do?method=myquerylist", form, "")
            val st = j.optString("status")
            if (st == "200" || j.optBoolean("result", false)) {
                KdResult(true, parseItems(j), "共 ${j.optInt("total", j.optInt("count", 0))} 件")
            } else if (st == "403" || j.optString("message").contains("登录")) {
                KdResult(false, message = j.optString("message").ifBlank { "登录已失效，请重新登录" }, code = "AUTH")
            } else {
                KdResult(false, message = j.optString("message").ifBlank { "查询失败（status=$st）" })
            }
        } catch (e: Exception) {
            KdResult(false, message = e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * 把快递100 账号的「我的查件」列表并入本地包裹列表：
     *  - 同单号已存在：只更新承运商名（保留本地状态 / 驿站 / 取件码 / 平台）
     *  - 新单号：插入为新包裹，状态 TRANSIT，平台取 comName（如「顺丰速运」「中通快递」），驿站待轨迹确认
     * 返回 (新列表, 新增数量)。
     */
    fun mergeAccount(parcels: List<com.ptu.campus.data.Parcel>, items: List<KdParcel>): Pair<List<com.ptu.campus.data.Parcel>, Int> {
        if (items.isEmpty()) return parcels to 0
        val now = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date())
        val byNum = LinkedHashMap<String, com.ptu.campus.data.Parcel>()
        parcels.forEach { byNum[it.tracking.uppercase()] = it }
        var added = 0
        for (k in items) {
            val key = k.number.uppercase()
            val carrierName = k.comName.ifBlank { ParcelTracker.nameOf(k.com) }
            val existing = byNum[key]
            if (existing != null) {
                byNum[key] = existing.copy(carrier = carrierName.ifBlank { existing.carrier })
            } else {
                added++
                byNum[key] = com.ptu.campus.data.Parcel(
                    id = "kd-" + key,
                    platform = carrierName.ifBlank { "快递100" },
                    carrier = carrierName,
                    tracking = k.number,
                    status = "TRANSIT",
                    station = "待轨迹确认",
                    pickupCode = "",
                    summary = "来自快递100账号 · 我的查件",
                    timeText = now,
                )
            }
        }
        return byNum.values.toList() to added
    }
}
