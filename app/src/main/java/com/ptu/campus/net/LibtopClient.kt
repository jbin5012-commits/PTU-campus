package com.ptu.campus.net

import com.ptu.campus.util.HttpClients

import android.content.Context
import android.content.SharedPreferences
import com.ptu.campus.data.Crypto
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/**
 * 图书馆空间预约接口客户端（mptu.ic.libtop.com）。
 * 会话来自智慧莆院统一认证：WebView 登录后从 /auth/login/code 拿到 accessToken，
 * 这里只负责带 "Authorization: Bearer …" 调用预约相关接口。
 * token 用 AndroidKeyStore 加密后存本机首选项，不进 AppData、不参与备份导出。
 */
class LibtopClient(
    private val baseUrl: String = BASE,
    private val token: String = "",
    private val http: OkHttpClient = defaultHttp(),
    /** 可注入时钟，便于单测；生产用系统时间。 */
    private val now: () -> LocalDateTime = { LocalDateTime.now() },
) {
    // ---------------- 登录 / 会话 ----------------

    /** 用登录票据换取会话；返回的 token 已带 "Bearer " 前缀，可直接存起来复用。 */
    fun exchangeTicket(code: String): LibtopResult<LibSession> =
        call("GET", "/auth/login/code", params = mapOf("code" to code)) { text ->
            LibtopParser.parseAuth(text, fallbackToken = "")
                ?.let { LibtopResult.Ok(it) }
                ?: LibtopResult.Err("未获取到图书馆登录会话，请重新登录")
        }

    /** 校验/刷新会话：返回当前用户与权限，token 失效时调用方应清掉并引导重新登录。 */
    fun authInfo(): LibtopResult<LibSession> =
        call("GET", "/auth/info") { text ->
            LibtopParser.parseAuth(text, fallbackToken = token)
                ?.let { LibtopResult.Ok(it) }
                ?: LibtopResult.Err("未获取到图书馆登录信息")
        }

    /**
     * 兜底：WebView 里没能读到前端写入的 authorization 时，用 CAS 回跳带来的 ticket
     * 直接换会话（与站点前端路由 /login?ticket= 完全同一条接口）。
     */
    fun exchangeRedirect(url: String): LibtopResult<LibSession> {
        val ticket = runCatching {
            android.net.Uri.parse(url).getQueryParameter("ticket")
        }.getOrNull().orEmpty()
        if (ticket.isBlank()) return LibtopResult.Err("链接里没有 ticket")
        return exchangeTicket(ticket)
    }

    // ---------------- 查询 ----------------

    /** 空间列表：静音舱 / 研讨室 / 朗读亭…。 */
    fun spaces(): LibtopResult<List<LibSpace>> =
        call("GET", "/api/ic/icAllList", params = mapOf("status" to "1")) { text ->
            LibtopResult.Ok(LibtopParser.parseSpaces(text))
        }

    /**
     * 某空间下的房间分页。criteria.name 非空时按房间名模糊搜索。
     * 后端返回 page + totalElements 分页结构。
     */
    fun rooms(icId: String, page: Int, size: Int, name: String = ""): LibtopResult<LibPage<LibRoom>> =
        call("POST", "/api/room/query", body = roomQueryBody(icId, page, size, name)) { text ->
            LibtopResult.Ok(LibtopParser.parseRoomsPage(text))
        }

    /** 我的预约分页列表（按创建时间倒序）。 */
    fun reserves(page: Int, size: Int = 10): LibtopResult<LibPage<LibReserve>> =
        call("GET", "/api/my/reserve/list", params = mapOf("page" to page.toString(), "size" to size.toString(), "sort" to "create_time,desc")) { text ->
            LibtopResult.Ok(LibtopParser.parseReservesPage(text))
        }

    /** 字典（handling_status / campus 等）。 */
    fun dict(name: String): LibtopResult<Map<String, String>> =
        call("GET", "/api/dictDetail", params = mapOf("dictName" to name)) { text ->
            LibtopResult.Ok(LibtopParser.parseDict(text))
        }

    /**
     * 某天某房间的已被占用时段。
     * 与前端一致：startDate 取当天从当前时刻起、endDate 到当天 23:59:59。
     */
    fun busySlots(icName: String, roomName: String, date: LocalDate): LibtopResult<List<LibBusySlot>> =
        call("POST", "/api/reserve/findAllByTimeRange", body = busyBody(icName, roomName, date)) { text ->
            LibtopResult.Ok(LibtopParser.parseBusySlots(text))
        }

    // ---------------- 写操作（按前端源码还原，抓包中无真实成功样本） ----------------

    /** 提交预约。askUserIds 预留给邀请功能，默认空。 */
    fun createReserve(
        roomId: String,
        userId: String,
        date: LocalDate,
        startMinutes: Int,
        endMinutes: Int,
        askUserIds: List<String> = emptyList(),
    ): LibtopResult<String> =
        call("POST", "/api/reserve", body = reserveBody(roomId, userId, date, startMinutes, endMinutes, askUserIds)) { text ->
            val msg = messageOf(text)
            LibtopResult.Ok(msg.ifBlank { "提交成功" })
        }

    /**
     * 取消预约：前端做法是整条对象回传并把 handlingStatusId 置为 4，
     * 这里保留接口原始字段、只改状态，避免后端因缺字段拒绝。
     */
    fun cancelReserve(reserve: LibReserve): LibtopResult<String> {
        val base = reserve.raw ?: return LibtopResult.Err("该预约没有原始数据，无法取消")
        val body = JSONObject(base.toString())
        body.put("handlingStatusId", 4)
        return call("PUT", "/api/my/reserve", body = body) { text ->
            LibtopResult.Ok(messageOf(text).ifBlank { "已取消预约" })
        }
    }

    // ---------------- 内部 ----------------

    private fun headers(): Map<String, String> {
        val out = mutableMapOf("Accept" to "application/json, text/plain, */*")
        if (token.isNotBlank()) out["Authorization"] = token
        return out
    }

    private fun buildUrl(path: String, params: Map<String, String>): String {
        val base = if (baseUrl.endsWith("/")) baseUrl.removeSuffix("/") else baseUrl
        var url = base + path
        if (params.isNotEmpty()) {
            // 与前端一致：逗号不转义（sort=create_time,desc）。
            val query = params.map { (k, v) ->
                "$k=${java.net.URLEncoder.encode(v, "UTF-8").replace("%2C", ",")}"
            }.joinToString("&")
            url += "?$query"
        }
        return url
    }

    private fun roomQueryBody(icId: String, page: Int, size: Int, name: String): JSONObject =
        JSONObject().also { root ->
            val criteria = JSONObject().also { it.put("icId", icId) }
            if (name.isNotBlank()) criteria.put("name", name.trim())
            root.put("criteria", criteria)
            root.put("page", JSONObject().also { it.put("page", page).put("size", size) })
        }

    private fun busyBody(icName: String, roomName: String, date: LocalDate): JSONObject =
        JSONObject().also { root ->
            val t = now().toLocalTime()
            root.put("icname", icName)
            root.put("roomName", roomName)
            root.put("startDate", "${date} ${LibSlotPlanner.fmt(t.hour * 60 + t.minute)}:00")
            root.put("endDate", LibSlotPlanner.dayEnd(date))
        }

    private fun reserveBody(
        roomId: String,
        userId: String,
        date: LocalDate,
        startMinutes: Int,
        endMinutes: Int,
        askUserIds: List<String>,
    ): JSONObject {
        val ask = JSONArray()
        askUserIds.forEach { id -> ask.put(JSONObject().put("id", id)) }
        return JSONObject().also { body ->
            body.put("askUserIds", ask)
            body.put("user", JSONObject().put("id", userId))
            body.put("room", JSONObject().put("id", roomId))
            body.put("canRenew", 0)
            body.put("devices", JSONArray())
            body.put("startDate", LibSlotPlanner.apiDateTime(date, startMinutes))
            body.put("endDate", LibSlotPlanner.apiDateTime(date, endMinutes))
        }
    }

    private fun messageOf(text: String): String {
        val s = text.trim()
        if (s.isBlank()) return ""
        return runCatching { JSONObject(s).optString("message", "").trim() }.getOrDefault("")
    }

    private fun <T> call(
        method: String,
        path: String,
        body: JSONObject? = null,
        params: Map<String, String> = emptyMap(),
        handle: (String) -> LibtopResult<T>,
    ): LibtopResult<T> = try {
        val builder = Request.Builder().url(buildUrl(path, params)).header("User-Agent", UA)
        headers().forEach { (k, v) -> builder.header(k, v) }
        val req = when {
            body != null -> builder.method(method, body.toString().toRequestBody(JSON_MEDIA)).build()
            else -> builder.method(method, null).build()
        }
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (resp.code == 401) {
                return LibtopResult.Err("登录已过期，请重新登录", unauthorized = true)
            }
            if (resp.code !in 200..299) {
                return LibtopResult.Err("接口 HTTP ${resp.code}：${messageOf(text).ifBlank { text.take(120) }}")
            }
            handle(text)
        }
    } catch (e: Exception) {
        LibtopResult.Err("网络请求失败：${e.message ?: e.javaClass.simpleName}")
    }

    companion object {
        /**
         * 智慧莆院统一认证 → 图书馆的入口。
         * 2026-12 起图书馆前端（https://mptu.ic.libtop.com）自己的登录按钮就是这条链接：
         * CAS 登录成功后回到站点根路径，SPA 再用 ?ticket= 换 /auth/login/code 拿 token。
         * 以前的 clientId 116db095… / redirectUri …/mine 是老入口，登录后落地空白页，已废弃。
         */
        const val CLIENT_ID = "bf6af588-a489-4559-a41f-74826323135a"
        const val REDIRECT_URI = "https://mptu.ic.libtop.com/"
        const val CAS_LOGIN = "https://oss.ptu.edu.cn/api/auth/cas/login?clientId=$CLIENT_ID&redirectUri=$REDIRECT_URI"

        const val BASE = "https://mptu.ic.libtop.com"

        /**
         * 智慧莆院会按 User-Agent 决定返回移动版还是桌面版：带非浏览器后缀（如 "PTU-Campus/1.0"）时
         * 可能只下发骨架、不自适应，真机上就是一片空白。这里用完整的移动端 Chrome UA。
         */
        const val UA = "Mozilla/5.0 (Linux; Android 14; PTU) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        private const val PREFS_NAME = "ptu_library"
        private const val KEY_TOKEN = "authorization"
        private const val KEY_USER = "user_name"
        private val JSON_MEDIA = "application/json;charset=UTF-8".toMediaType()

        private fun defaultHttp(): OkHttpClient =
            HttpClients.builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .build()

        private fun prefs(ctx: Context): SharedPreferences =
            ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        /** 读取本机保存的登录态。 */
        fun token(ctx: Context): String {
            val enc = prefs(ctx).getString(KEY_TOKEN, "") ?: ""
            return runCatching { Crypto.decrypt(enc) }.getOrDefault("")
        }

        fun savedUser(ctx: Context): String = prefs(ctx).getString(KEY_USER, "") ?: ""

        fun saveSession(ctx: Context, session: LibSession) {
            val p = prefs(ctx).edit()
            if (session.token.isBlank()) {
                p.remove(KEY_TOKEN)
            } else {
                p.putString(KEY_TOKEN, Crypto.encrypt(session.token))
            }
            p.putString(KEY_USER, session.user.name)
            p.apply()
        }

        fun clearSession(ctx: Context) {
            prefs(ctx).edit().remove(KEY_TOKEN).remove(KEY_USER).apply()
        }

        /** 用本机登录态创建客户端；未登录返回 null。 */
        fun open(ctx: Context): LibtopClient? {
            val t = token(ctx)
            return if (t.isBlank()) null else LibtopClient(token = t)
        }

        /** 测试入口：注入自定义 baseUrl。 */
        fun forTest(baseUrl: String, token: String = "Bearer test"): LibtopClient =
            LibtopClient(baseUrl = baseUrl, token = token, http = defaultHttp(), now = { LocalDateTime.now() })
    }
}

/** 供界面读取当前时间的小工具，避免在 Composable 里直接读系统时间导致重采样。 */
object LibtopClock {
    /** 可替换的时钟（测试或调试用）。 */
    var now: () -> LocalDateTime = { LocalDateTime.now() }

    fun today(): LocalDate = now().toLocalDate()

    fun nowMinutes(): Int {
        val t = now().toLocalTime()
        return t.hour * 60 + t.minute
    }
}
