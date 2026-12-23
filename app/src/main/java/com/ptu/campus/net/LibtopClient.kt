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
    /** 401 时的响应体回调：调用方据此区分「真的没登录」与「网关/配额抖动」。 */
    private val onUnauthorized: (String) -> Unit = {},
) {
    // ---------------- 登录 / 会话 ----------------

    /** 这个客户端当前携带的令牌（`Bearer …`）；[com.ptu.campus.ui.LibraryController] 用它判断迟到的响应是否还属于当前会话。 */
    fun token(): String = token

    /** 用登录票据换取会话；返回的 token 已带 "Bearer " 前缀，可直接存起来复用。 */
    fun exchangeTicket(code: String): LibtopResult<LibSession> =
        call("GET", "/auth/login/code", params = mapOf("code" to code)) { text ->
            LibtopParser.parseAuth(text, fallbackToken = "")
                ?.let { LibtopResult.Ok(it) }
                ?: LibtopResult.Err("未获取到图书馆登录会话，请重新登录")
        }

    /**
     * 无感续期：用 `CookieManager` 里仍然有效的 CAS 网页登录态再要一段 Bearer。
     *
     * 图书馆的 Bearer 由 `/auth/login/code` 签发，服务端会滚动失效；而站点 Cookie
     * （智慧莆院 CAS 会话）有效期长得多，WebView 登录过一次就一直留在 [CookieManager] 里。
     * 所以 Bearer 被判失效时先走这条路：带 Cookie 访问站点根路径 → 拿回 `?ticket=` →
     * 换成新 Bearer。成功就完全不需要用户重新输密码。
     *
     * 任一环节失败都返回 [LibtopResult.Err]，绝不抛出：续期只是优化，失败时照常走登录流程。
     */
    fun renewWithCookie(cookieHeader: String): LibtopResult<LibSession> {
        val cookie = cookieHeader.trim()
        if (cookie.isBlank()) return LibtopResult.Err("本机没有图书馆网页登录态")
        return when (val ticket = ticketViaCookie(cookie)) {
            is LibtopResult.Ok -> exchangeTicket(ticket.value)
            is LibtopResult.Err -> ticket
        }
    }

    /**
     * 用 Cookie 访问站点根路径，从服务端下发的跳转地址里取 `ticket`。
     * 站点前端自己登录时走的就是这条（`/login?ticket=`），与浏览器行为完全一致。
     */
    fun ticketViaCookie(cookieHeader: String): LibtopResult<String> {
        if (cookieHeader.isBlank()) return LibtopResult.Err("本机没有图书馆网页登录态")
        val req = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/")
            .header("User-Agent", UA)
            .header("Accept", "text/html,application/xhtml+xml,*/*")
            .header("Cookie", cookieHeader)
            .get()
            .build()
        return try {
            http.newCall(req).execute().use { resp ->
                // 站点未登录时会把我们送去 CAS 登录页，那里没有 ticket，按失败处理。
                val finalUrl = resp.request.url.toString()
                val ticket = CasLogin.ticketOf(finalUrl)
                    ?: CasLogin.ticketOf(resp.header("Location").orEmpty())
                    ?: CasLogin.ticketOf(resp.body?.string().orEmpty().take(4096))
                if (ticket.isNullOrBlank()) LibtopResult.Err("图书馆网页登录态已失效，需要重新登录")
                else LibtopResult.Ok(ticket)
            }
        } catch (e: Exception) {
            LibtopResult.Err("续期失败：${e.message ?: e.javaClass.simpleName}")
        }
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
                onUnauthorized(text)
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

        /** 兼容旧字段名：老版本只用过 token 与 user_name 两个键。 */
        private const val KEY_TOKEN = LibtopSessionCodec.KEY_TOKEN
        private const val KEY_USER = LibtopSessionCodec.KEY_USER
        private val JSON_MEDIA = "application/json;charset=UTF-8".toMediaType()

        private fun defaultHttp(): OkHttpClient =
            HttpClients.builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .build()

        private fun prefs(ctx: Context): SharedPreferences =
            ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // ---------------- 会话落盘（加密） ----------------

        /**
         * 读取整份会话。
         *
         * 三种结果：`null`（未登录 / 字段为空）、[LibtopSessionCodec.UNREADABLE]
         * （密文在但这次解不开——绝不能当成未登录，否则一次 Keystore 抖动就抹掉有效凭证）、
         * 或者正常的 [LibStoredSession]。
         */
        fun loadStored(ctx: Context): Any? {
            val p = prefs(ctx)
            val raw = runCatching { p.getString(KEY_TOKEN, null) }.getOrNull()
            if (raw.isNullOrBlank()) return null
            val token = runCatching { Crypto.decryptOrNull(raw) }.getOrNull()?.trim()
            if (token.isNullOrBlank()) return LibtopSessionCodec.UNREADABLE
            val values = HashMap<String, Any?>()
            values[KEY_TOKEN] = token
            values[KEY_USER] = p.getString(KEY_USER, "")
            values[LibtopSessionCodec.KEY_USER_ID] = p.getString(LibtopSessionCodec.KEY_USER_ID, "")
            values[LibtopSessionCodec.KEY_USERNAME] = p.getString(LibtopSessionCodec.KEY_USERNAME, "")
            values[LibtopSessionCodec.KEY_CARD] = p.getString(LibtopSessionCodec.KEY_CARD, "")
            values[LibtopSessionCodec.KEY_DEPT] = p.getString(LibtopSessionCodec.KEY_DEPT, "")
            values[LibtopSessionCodec.KEY_IDENT] = p.getString(LibtopSessionCodec.KEY_IDENT, "")
            values[LibtopSessionCodec.KEY_PERMISSIONS] = p.getString(LibtopSessionCodec.KEY_PERMISSIONS, "")
            values[LibtopSessionCodec.KEY_SAVED_AT] = p.getLong(LibtopSessionCodec.KEY_SAVED_AT, 0L)
            values[LibtopSessionCodec.KEY_VERIFIED_AT] = p.getLong(LibtopSessionCodec.KEY_VERIFIED_AT, 0L)
            values[LibtopSessionCodec.KEY_EXPIRES_AT] = p.getLong(LibtopSessionCodec.KEY_EXPIRES_AT, 0L)
            values[LibtopSessionCodec.KEY_STRIKES] = p.getLong(LibtopSessionCodec.KEY_STRIKES, 0L)
            return LibtopSessionCodec.decode(values)
        }

        /** 读会话，读不出来（未登录 / 密文损坏）一律返回 null；只读不写。 */
        fun storedSession(ctx: Context): LibStoredSession? =
            loadStored(ctx) as? LibStoredSession

        /**
         * 完整恢复登录态：token、用户 id/身份/权限、时间戳。
         *
         * 没有这个，冷启动只能恢复出「有没有 token + 用户名」，用户 id 是空的，
         * 提交预约会直接被「登录信息不完整」挡回来——用户以为还能用，实际什么也做不了。
         */
        fun restoreSession(ctx: Context): LibSession? = storedSession(ctx)?.toSession()

        /** 读取本机保存的登录态（只要 Bearer 串）；密文损坏时返回空串。 */
        fun token(ctx: Context): String = storedSession(ctx)?.token.orEmpty()

        fun savedUser(ctx: Context): String = storedSession(ctx)?.userName.orEmpty()

        /**
         * 写入会话。加密失败时**保持旧密文不动**：
         * 宁可继续用旧令牌，也不能因为 Keystore 一时不可用就把用户写成「未登录」。
         */
        fun writeStored(ctx: Context, session: LibStoredSession?) {
            val p = prefs(ctx).edit()
            if (session == null || session.token.isBlank()) {
                p.remove(KEY_TOKEN)
                    .remove(KEY_USER)
                    .remove(LibtopSessionCodec.KEY_USER_ID)
                    .remove(LibtopSessionCodec.KEY_USERNAME)
                    .remove(LibtopSessionCodec.KEY_CARD)
                    .remove(LibtopSessionCodec.KEY_DEPT)
                    .remove(LibtopSessionCodec.KEY_IDENT)
                    .remove(LibtopSessionCodec.KEY_PERMISSIONS)
                    .remove(LibtopSessionCodec.KEY_SAVED_AT)
                    .remove(LibtopSessionCodec.KEY_VERIFIED_AT)
                    .remove(LibtopSessionCodec.KEY_EXPIRES_AT)
                    .remove(LibtopSessionCodec.KEY_STRIKES)
                    .apply()
                return
            }
            val cipher = Crypto.encryptOrNull(session.token)
            if (cipher.isNullOrBlank()) return
            val fields = LinkedHashMap<String, Any>(LibtopSessionCodec.encode(session))
            fields[KEY_TOKEN] = cipher
            fields.forEach { (k, v) ->
                when (v) {
                    is Long -> p.putLong(k, v)
                    is Int -> p.putLong(k, v.toLong())
                    else -> p.putString(k, v.toString())
                }
            }
            p.apply()
        }

        fun saveSession(ctx: Context, session: LibSession) {
            writeStored(ctx, LibStoredSession.fromSession(session, System.currentTimeMillis()))
        }

        /**
         * 用服务端确认过的会话更新身份信息，并记下「刚刚校验过」。
         * 调用方保证已经确认有效，所以这里顺手把 401 连击清零；
         * 旧的 `/auth/info` 若已给出过期时间，校验成功后一律作废（见 [LibtopSessionCodec.verified]）。
         */
        fun markVerified(ctx: Context, session: LibSession, nowMs: Long = System.currentTimeMillis()) {
            writeStored(ctx, LibtopSessionCodec.verified(storedSession(ctx), session, nowMs))
        }

        fun clearSession(ctx: Context) {
            writeStored(ctx, null)
        }

        /** 用本机登录态创建客户端；未登录返回 null。 */
        fun open(ctx: Context): LibtopClient? {
            val t = token(ctx)
            return if (t.isBlank()) null else LibtopClient(token = t)
        }

        /** 测试入口：注入自定义 baseUrl。 */
        fun forTest(baseUrl: String, token: String = "Bearer test"): LibtopClient {
            val http = HttpClients.builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .build()
            return LibtopClient(baseUrl = baseUrl, token = token, http = http, now = { LocalDateTime.now() })
        }

        /**
         * 续期后把新会话写回本机：新令牌 + 服务端给的完整身份，校验时间取「现在」。
         * 与 [markVerified] 分开是因为这里令牌本身变了，旧身份信息不再可信。
         */
        fun saveRenewed(ctx: Context, session: LibSession, nowMs: Long = System.currentTimeMillis()) {
            writeStored(ctx, LibStoredSession.fromSession(session, nowMs))
        }

        /**
         * 记录一次结果，返回「留着」的新状态或「该清掉」——纯逻辑见 [LibtopSessionCodec.applyVerdict]。
         *
         * [expectedToken] 非空时只在「本机当前令牌仍是它」才记账：退出登录后 / 续期成功之后，
         * 在途的旧请求带回来的迟到 401 一律不能改动新会话（返回 null，调用方什么都不做）。
         */
        fun recordVerdict(
            ctx: Context,
            verdict: LibtopSessionCodec.Verdict,
            nowMs: Long = System.currentTimeMillis(),
            expectedToken: String? = null,
        ): LibSessionDecision? {
            val current = storedSession(ctx) ?: return LibSessionDecision.Drop(0)
            if (expectedToken != null && current.token != expectedToken) return null
            return when (val d = LibtopSessionCodec.applyVerdict(current, verdict, nowMs)) {
                is LibSessionDecision.Keep -> {
                    writeStored(ctx, d.session)
                    d
                }
                is LibSessionDecision.Drop -> {
                    clearSession(ctx)
                    d
                }
            }
        }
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
