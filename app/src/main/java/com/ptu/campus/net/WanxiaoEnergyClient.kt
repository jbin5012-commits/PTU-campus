package com.ptu.campus.net

import com.ptu.campus.util.HttpClients

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import java.security.cert.X509Certificate

/**
 * 完美校园「智能水电」客户端（xqh5.17wanxiao.com/userwaterelec 的真实接口，2026-12-18 v2）。
 *
 * 流程：
 *  1. GET xqh5.17wanxiao.com/smartWaterAndElectricityService/login?customerid&outid&cmd&command&token，
 *     用独立短信登录得到的 session 换 H5 会话，跟随 302 落到 /userwaterelec/index.html；
 *     服务端在同域下发 smartWaterAndElectricityToken 等 cookie（内存 CookieJar，不落盘）。
 *  2. POST smartWaterAndElectricityService/SWAEEncryptServlet，表单 jmData 由 WanxiaoSwae v2 生成；
 *     Authorization 请求头带同一个 H5 会话 token。
 *  3. 解信封 → body(JSON 字符串) → WanxiaoEnergyParser 解析成模型。
 *
 * 独立 session 失效时登录入口不会下发 H5 令牌，这里明确报「会话已失效，请重新登录完美校园」。
 */
object WanxiaoEnergyClient {
    /**
     * 当前线上 H5 的入口。旧版 open.17wanxiao.com/api/authorize 已不再接受独立短信会话，
     * 现版本由 H5 自己的 /login 入口用 session 换 smartWaterAndElectricityToken。
     */
    private const val LOGIN = "https://xqh5.17wanxiao.com/smartWaterAndElectricityService/login"
    private const val SWAE = "https://xqh5.17wanxiao.com/smartWaterAndElectricityService/SWAEEncryptServlet"
    private const val H5_ORIGIN = "https://xqh5.17wanxiao.com"
    private const val REFERER = "https://xqh5.17wanxiao.com/userwaterelec/index.html"
    private const val H5_TOKEN = "smartWaterAndElectricityToken"
    private const val UA = "Mozilla/5.0 (Linux; Android 15; PKG110 Build/AP3A.240905.015.A2; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/144.0.7559.132 Mobile Safari/537.36 Wanxiao/5.8.36 Wmxy/5.8.36"

    private val FORM = "application/x-www-form-urlencoded".toMediaType()

    /** 并行拉取用的固定线程池：SWAE 各子命令互不依赖，OkHttp 连接池与 MemoryCookies 均线程安全。 */
    private val pool = Executors.newFixedThreadPool(6) { r -> Thread(r, "wx-swae").apply { isDaemon = true } }

    /** 最近一次 sync 的网络耗时（毫秒），供界面显示。 */
    @Volatile var lastElapsedMs: Long = 0L
    /** 最近一次 sync 是否命中了会话缓存。 */
    @Volatile var lastSessionReused: Boolean = false

    private const val SESSION_TTL_MS = 10 * 60_000L

    private class Cached(val session: Session, @Volatile var lastUsed: Long)
    private val cache = ConcurrentHashMap<String, Cached>()

    private fun cacheKey(token: String, outId: String): String = token.hashCode().toString() + "|" + outId

    /** 取（或新建）带缓存的 H5 会话：同一 token+账号 10 分钟内复用 authorize 换来的 SESSION cookie，免去每次重新授权。 */
    fun cachedSession(token: String, outId: String, force: Boolean = false): WanxiaoClient.Result<Session> {
        val key = cacheKey(token, outId)
        val now = System.currentTimeMillis()
        if (!force) {
            cache[key]?.let { c ->
                if (now - c.lastUsed < SESSION_TTL_MS) {
                    c.lastUsed = now
                    lastSessionReused = true
                    return WanxiaoClient.Result(true, c.session)
                }
                cache.remove(key)
                runCatching { c.session.close() }
            }
        }
        lastSessionReused = false
        val r = open(token, outId)
        val s = r.value
        if (r.ok && s != null) {
            cache.put(key, Cached(s, now))?.let { runCatching { it.session.close() } }
        }
        return r
    }

    fun dropCache(token: String, outId: String) {
        cache.remove(cacheKey(token, outId))?.let { runCatching { it.session.close() } }
    }

    fun clearCache() {
        cache.values.forEach { runCatching { it.session.close() } }
        cache.clear()
    }

    /** 走缓存会话的整包同步：授权只做一次，后续刷新直接打 SWAE。 */
    fun syncCached(token: String, outId: String, nowMonth: String, prevMonth: String, stamp: String): WanxiaoClient.Result<com.ptu.campus.data.WanxiaoEnergy> {
        val s = cachedSession(token, outId)
        if (!s.ok || s.value == null) return WanxiaoClient.Result(false, message = s.message, code = s.code)
        val r = sync(s.value, outId, nowMonth, prevMonth, stamp)
        if (!r.ok) dropCache(token, outId)
        return r
    }

    /** 走缓存会话查某月某类日用量（界面展开月份时调用）。 */
    fun useMonthCached(token: String, outId: String, room: String, kind: Int, month: String): WanxiaoClient.Result<com.ptu.campus.data.WxUseMonth> {
        val s = cachedSession(token, outId)
        if (!s.ok || s.value == null) return WanxiaoClient.Result(false, message = s.message, code = s.code)
        return try {
            val body = s.value.call("getusedetail", outId, listOf("roomverify" to room, "businesstype" to kind.toString(), "yearmonth" to month))
            WanxiaoClient.Result(true, WanxiaoEnergyParser.parseUseDetail(body, kind))
        } catch (e: Exception) {
            dropCache(token, outId)
            WanxiaoClient.Result(false, message = e.message ?: e.javaClass.simpleName)
        }
    }

    private val trustAll: Array<TrustManager> = arrayOf(object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    })

    internal class MemoryCookies : CookieJar {
        private val store = LinkedHashMap<String, MutableList<Cookie>>()
        @Synchronized
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val list = store.getOrPut(url.host) { ArrayList() }
            for (c in cookies) {
                // 同名不同 domain 的 cookie（.17wanxiao.com 与主机 cookie）要分开存，否则会互相覆盖。
                list.removeAll { it.name == c.name && it.path == c.path && it.domain == c.domain }
                list.add(c)
            }
        }
        @Synchronized
        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            val list = store[url.host] ?: return emptyList()
            return list.filter { it.expiresAt > now && url.encodedPath.startsWith(it.path) }
        }
        @Synchronized
        fun has(host: String, name: String): Boolean =
            store[host]?.any { it.name == name && it.domain.trimStart('.') == host } == true
        @Synchronized
        fun value(host: String, name: String): String =
            store[host]?.lastOrNull { it.name == name && it.domain.trimStart('.') == host }?.value.orEmpty()
        @Synchronized
        fun names(host: String): List<String> = store[host]?.map { "${it.name}@${it.domain}${it.path}" } ?: emptyList()
        @Synchronized
        fun clear() = store.clear()
    }

    private fun client(jar: CookieJar): OkHttpClient {
        val ssl = SSLContext.getInstance("TLS").apply { init(null, trustAll, java.security.SecureRandom()) }
        return HttpClients.builder()
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).writeTimeout(25, TimeUnit.SECONDS)
            .sslSocketFactory(ssl.socketFactory, trustAll[0] as X509TrustManager)
            .hostnameVerifier { _, _ -> true }
            .cookieJar(jar)
            .followRedirects(true).followSslRedirects(true)
            .build()
    }

    class Session internal constructor(private val http: OkHttpClient, private val jar: MemoryCookies) {
        /** SWAE 调用，返回已展开的 body 对象；业务 result!=0 抛 IllegalStateException。 */
        fun call(cmd: String, account: String, extra: List<Pair<String, String>> = emptyList()): JSONObject {
            val token = jar.value("xqh5.17wanxiao.com", H5_TOKEN)
            if (token.isBlank()) throw IllegalStateException("H5 登录未下发 $H5_TOKEN，请重新进入完美校园智能水电")
            val ts = WanxiaoSwae.requestTimestamp()
            val rnd = WanxiaoSwae.randomStr()
            val fields = WanxiaoSwae.buildRequest(cmd, account, ts, rnd, extra)
            val form = fields.entries.joinToString("&") { (k, v) ->
                java.net.URLEncoder.encode(k, "UTF-8") + "=" + java.net.URLEncoder.encode(v, "UTF-8")
            }
            val req = Request.Builder().url(SWAE).post(form.toRequestBody(FORM))
                .header("User-Agent", UA).header("Origin", H5_ORIGIN).header("Referer", REFERER)
                .header("Authorization", token)
                .build()
            val text = http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code != 200) throw IllegalStateException("SWAE $cmd HTTP ${resp.code}")
                body
            }
            val envelope = WanxiaoSwae.decryptEnvelope(text)
            if (!envelope.optBoolean("result_", false)) {
                throw IllegalStateException(envelope.optString("message_").ifBlank { "服务端返回失败" })
            }
            return WanxiaoEnergyParser.unwrapBody(envelope)
        }

        fun close() { jar.clear() }
    }

    /**
     * 用独立短信会话换取智能水电 H5 会话（当前 /login 入口，旧 authorize 已失效）。
     * 必须实际取得 smartWaterAndElectricityToken，不能只看最终跳转域名。失败返回 Result(false, message)。
     * @param outId 水电账号（学号/工号，来自登录后 userInfo 的 outid 或用户填写）
     */
    fun open(token: String, outId: String): WanxiaoClient.Result<Session> {
        if (token.isBlank()) return WanxiaoClient.Result(false, message = "完美校园会话为空，请先登录")
        if (outId.isBlank()) return WanxiaoClient.Result(false, message = "缺少水电账号（学号/工号）")
        val jar = MemoryCookies()
        val http = client(jar)
        return try {
            val url = okhttp3.HttpUrl.Builder().scheme("https").host("xqh5.17wanxiao.com")
                .addPathSegments("smartWaterAndElectricityService/login")
                .addQueryParameter("customerid", WanxiaoSwae.CUSTOMER_CODE)
                .addQueryParameter("outid", outId.trim())
                .addQueryParameter("cmd", "login")
                .addQueryParameter("command", "JBSWaterElecService")
                .addQueryParameter("token", token.trim())
                .build()
            val req = Request.Builder().url(url).header("User-Agent", UA).get().build()
            val finalUrl: String
            var bodyText = ""
            http.newCall(req).execute().use { resp ->
                finalUrl = resp.request.url.toString()
                bodyText = resp.body?.string().orEmpty()
            }
            // 302 落到 /userwaterelec/index.html 时下发 H5 专用 cookie；没有它不能调用 SWAE。
            if (jar.value("xqh5.17wanxiao.com", H5_TOKEN).isBlank()) {
                val expired = bodyText.contains("500114") || bodyText.contains("会话失效")
                return WanxiaoClient.Result(
                    false,
                    message = if (expired) "完美校园会话已失效，请重新登录" else "智能水电 H5 登录未下发会话令牌",
                    code = if (expired) "AUTH" else "H5_TOKEN",
                )
            }
            if (!finalUrl.contains("xqh5.17wanxiao.com")) {
                return WanxiaoClient.Result(false, message = "智能水电 H5 登录跳转异常", code = "H5_LOGIN")
            }
            WanxiaoClient.Result(true, Session(http, jar))
        } catch (e: Exception) {
            jar.clear()
            WanxiaoClient.Result(false, message = e.message ?: e.javaClass.simpleName)
        }
    }

    /** 一次拉齐：绑定房间 → 首页读数 → 充值记录 → 近两个月的日用量。返回可直接展示的 WanxiaoEnergy。 */
    fun sync(session: Session, outId: String, nowMonth: String, prevMonth: String, stamp: String): WanxiaoClient.Result<com.ptu.campus.data.WanxiaoEnergy> {
        val startedAt = System.currentTimeMillis()
        return try {
            val bind = WanxiaoEnergyParser.parseBindRoom(session.call("getbindroom", outId))
            if (!bind.exists || bind.roomVerify.isBlank()) {
                return WanxiaoClient.Result(false, message = "该账号未绑定水电房间（existflag=0），请先在完美校园 App 内绑定宿舍")
            }
            val room = bind.roomVerify
            // 绑定房间拿到 roomverify 之后，首页读数 / 充值记录 / 4 个日用量查询互不依赖：并行发出，总耗时约等于最慢的一个请求。
            val indexF = pool.submit(Callable { session.call("h5_getstuindexpage", outId, listOf("roomverify" to room)) })
            val rechargeF = pool.submit(Callable {
                runCatching {
                    WanxiaoEnergyParser.parseRecharge(session.call("h5_getrechargelist", outId, listOf("roomverify" to room)))
                }.getOrElse { emptyList() }
            })
            val useFs = ArrayList<Pair<Int, java.util.concurrent.Future<com.ptu.campus.data.WxUseMonth?>>>()
            for (kind in listOf(0, 1)) {
                for (month in listOf(nowMonth, prevMonth)) {
                    useFs.add(kind to pool.submit(Callable {
                        runCatching {
                            WanxiaoEnergyParser.parseUseDetail(
                                session.call("getusedetail", outId, listOf("roomverify" to room, "businesstype" to kind.toString(), "yearmonth" to month)),
                                kind,
                            )
                        }.getOrNull()?.takeIf { it.days.isNotEmpty() }
                    }))
                }
            }
            val index = WanxiaoEnergyParser.parseIndex(indexF.get(30, TimeUnit.SECONDS), bind)
            val recharge = rechargeF.get(30, TimeUnit.SECONDS)
            val uses = ArrayList<com.ptu.campus.data.WxUseMonth>()
            for ((_, f) in useFs) {
                val r = runCatching { f.get(30, TimeUnit.SECONDS) }.getOrNull()
                if (r != null && r.days.isNotEmpty()) uses.add(r)
            }
            lastElapsedMs = System.currentTimeMillis() - startedAt
            WanxiaoClient.Result(
                true,
                com.ptu.campus.data.WanxiaoEnergy(
                    updatedAt = stamp,
                    roomFullName = bind.roomFullName,
                    roomVerify = room,
                    accountNum = bind.accountNum,
                    meters = index,
                    recharge = recharge,
                    useMonths = uses,
                ),
            )
        } catch (e: Exception) {
            WanxiaoClient.Result(false, message = e.message ?: e.javaClass.simpleName)
        }
    }
}
