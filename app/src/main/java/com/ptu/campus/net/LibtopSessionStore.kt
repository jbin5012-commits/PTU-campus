package com.ptu.campus.net

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime

/**
 * 图书馆会话的落盘结构：整份会话，而不只是一段 Bearer 字符串。
 *
 * 之前 `ptu_library` 里只有 `authorization` 和 `user_name`：用户 id、身份、权限、
 * 最后一次校验时间全部丢掉，于是
 *  - 冷启动后 `LibraryUiState.user.id` 是空的，提交预约直接被「登录信息不完整」挡回；
 *  - 每次重新进入页面都要再问一次 `/auth/info`，一次瞬时 401 就把凭证抹了，只能重登；
 *  - 没有时间戳，`refreshSession()` 无法做到「N 分钟内不重复校验」，只能每次全量打网络。
 *
 * 字段全部用字符串/长整型存，读取一律容错：某个字段名字变了也只是退化成空值，
 * 不会让整份会话读不出来（读不出来就等于把用户踢下线）。
 */
data class LibStoredSession(
    /** 可直接放进 `Authorization` 头的完整值（带 "Bearer " 前缀）。 */
    val token: String,
    val userId: String = "",
    val userName: String = "",
    val username: String = "",
    val cardNo: String = "",
    val deptName: String = "",
    val identCode: String = "",
    /** 统一认证返回的权限列表，换新会话时用来判断「是不是同一个人的会话」。 */
    val permissions: List<String> = emptyList(),
    /** 首次/last 写入时间（毫秒），只用于界面显示「登录于…」。 */
    val savedAt: Long = 0L,
    /** 最近一次被服务端确认有效的时刻（毫秒）；0 表示从未校验过。 */
    val verifiedAt: Long = 0L,
    /** 服务端若在响应里给了过期时间（毫秒）；0 表示服务端没说，不本地猜。 */
    val expiresAt: Long = 0L,
    /** 同一段 token 连续被判定失效的次数，用于「连续两次 401 才清凭证」。 */
    val unauthorizedStrikes: Int = 0,
) {
    val hasToken: Boolean get() = token.isNotBlank()

    /** 只替换会话身份部分，保留 token 与时间戳（校验成功后调用）。 */
    fun withIdentity(session: LibSession, nowMs: Long): LibStoredSession = copy(
        token = session.token.ifBlank { token },
        userId = session.user.id.ifBlank { userId },
        userName = session.user.name.ifBlank { userName },
        username = session.user.username.ifBlank { username },
        cardNo = session.user.cardNo.ifBlank { cardNo },
        deptName = session.user.deptName.ifBlank { deptName },
        identCode = session.user.identCode.ifBlank { identCode },
        permissions = session.permissions.ifEmpty { permissions },
        savedAt = if (savedAt > 0L) savedAt else nowMs,
        verifiedAt = nowMs,
        // 服务端在新响应里给了过期时间就用新的，没给就清掉旧的（0 = 服务端没说，不本地猜）。
        expiresAt = LibtopSessionCodec.refreshedExpiry(this, session),
        unauthorizedStrikes = 0,
    )

    /** 还原成界面/接口层用的 [LibSession]。 */
    fun toSession(): LibSession = LibSession(
        token = token,
        user = LibUser(
            id = userId,
            name = userName,
            username = username,
            cardNo = cardNo,
            deptName = deptName,
            identCode = identCode,
        ),
        permissions = permissions,
    )

    companion object {
        fun fromSession(session: LibSession, nowMs: Long): LibStoredSession = LibStoredSession(
            token = session.token,
            userId = session.user.id,
            userName = session.user.name,
            username = session.user.username,
            cardNo = session.user.cardNo,
            deptName = session.user.deptName,
            identCode = session.user.identCode,
            permissions = session.permissions,
            savedAt = nowMs,
            verifiedAt = nowMs,
        )
    }
}

/**
 * 会话的序列化与读写时机判定：纯逻辑，不碰 Android，能在 JVM 单测里直接跑。
 *
 * 真正的落盘（加密 + SharedPreferences）在 `LibtopClient` 的伴生对象里，
 * 这里只把「存什么、什么时候该清、什么时候该重新校验」这些容易写错的决定单独拎出来。
 */
object LibtopSessionCodec {
    /** 解密失败时的哨兵：表示「密文在、但这次读不出来」。 */
    internal const val UNREADABLE = "\u0000unreadable"

    const val KEY_TOKEN = "authorization"
    const val KEY_USER = "user_name"
    const val KEY_USER_ID = "user_id"
    const val KEY_USERNAME = "user_username"
    const val KEY_CARD = "user_card_no"
    const val KEY_DEPT = "user_dept"
    const val KEY_IDENT = "user_ident_code"
    const val KEY_PERMISSIONS = "user_permissions"
    const val KEY_SAVED_AT = "saved_at"
    const val KEY_VERIFIED_AT = "last_verified_at"
    const val KEY_EXPIRES_AT = "expires_at"
    const val KEY_STRIKES = "unauthorized_strikes"

    /**
     * 正常复用时最多 N 分钟校验一次 `/auth/info`。
     *
     * 图书馆令牌本身是长有效期的 Bearer，每次进页面都校验只会把「一次网关抖动」
     * 放大成「一次重新登录」；15 分钟足够发现真实失效，又不至于反复打网络。
     */
    const val VERIFY_INTERVAL_MS: Long = 15 * 60 * 1000L

    /**
     * 刚被 401 判定过一次之后，多快之内不再相信本地缓存。
     *
     * 这时令牌已经很可疑，必须真去服务端问一次；否则用户在 15 分钟内重新进页面，
     * 会拿着已经失效的令牌继续用，直到下一次接口报错。
     */
    const val SUSPECT_RECHECK_MS: Long = 60 * 1000L

    // ---------------- 序列化 ----------------

    fun encode(session: LibStoredSession): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        out[KEY_TOKEN] = session.token
        out[KEY_USER] = session.userName
        out[KEY_USER_ID] = session.userId
        out[KEY_USERNAME] = session.username
        out[KEY_CARD] = session.cardNo
        out[KEY_DEPT] = session.deptName
        out[KEY_IDENT] = session.identCode
        // 权限是 List<String>：SharedPreferences 没有列表类型，存成 JSON 字符串。
        out[KEY_PERMISSIONS] = JSONArray(session.permissions).toString()
        out[KEY_SAVED_AT] = session.savedAt
        out[KEY_VERIFIED_AT] = session.verifiedAt
        out[KEY_EXPIRES_AT] = session.expiresAt
        out[KEY_STRIKES] = session.unauthorizedStrikes.toLong()
        return out
    }

    /**
     * 从一盘「字段名 → 值」读回会话。
     *
     * 返回：
     *  - `null`：没有读过任何东西（等同于未登录）；
     *  - `UNREADABLE`：密文存在但解密失败 —— 绝不能当成「没登录」去覆盖，
     *    否则一次 Keystore 抖动就会让用户凭空掉线（[com.ptu.campus.youxi.YouxiSessionStore] 同一处理）；
     *  - [LibStoredSession]：正常会话，缺字段一律回退为空值。
     */
    fun decode(values: Map<String, Any?>): Any? {
        val cipher = (values[KEY_TOKEN] as? String).orEmpty()
        if (cipher.isBlank()) return null
        if (cipher == UNREADABLE) return UNREADABLE
        val permissions = runCatching {
            val arr = JSONArray((values[KEY_PERMISSIONS] as? String).orEmpty())
            (0 until arr.length()).map { i -> arr.optString(i, "").trim() }.filter { it.isNotEmpty() }
        }.getOrDefault(emptyList())
        return LibStoredSession(
            token = cipher.trim(),
            userId = values[KEY_USER_ID] as? String ?: "",
            userName = values[KEY_USER] as? String ?: "",
            username = values[KEY_USERNAME] as? String ?: "",
            cardNo = values[KEY_CARD] as? String ?: "",
            deptName = values[KEY_DEPT] as? String ?: "",
            identCode = values[KEY_IDENT] as? String ?: "",
            permissions = permissions,
            savedAt = (values[KEY_SAVED_AT] as? Number)?.toLong() ?: 0L,
            verifiedAt = (values[KEY_VERIFIED_AT] as? Number)?.toLong() ?: 0L,
            expiresAt = (values[KEY_EXPIRES_AT] as? Number)?.toLong() ?: 0L,
            unauthorizedStrikes = (values[KEY_STRIKES] as? Number)?.toInt() ?: 0,
        )
    }

    // ---------------- 判定 ----------------

    /**
     * 这次进页面要不要跑 `/auth/info`。
     *
     * 令牌必须是「Bearer 」开头且够长才值得发（与收藏后 `adoptToken` 的校验同一条标准）；
     * 其他情况一律不发请求，避免用一段明显不是令牌的字符串去换回一个 401。
     */
    fun looksUsable(token: String): Boolean {
        val t = token.trim()
        return t.startsWith("Bearer ", ignoreCase = true) && t.length >= MIN_TOKEN_LENGTH
    }

    /** 至少 "Bearer " + 8 位令牌，与 [LibtopSessionCodec.looksUsable] 同一标准。 */
    const val MIN_TOKEN_LENGTH = 16

    /**
     * 是否到了该重新校验的时刻。
     *
     * - 从未校验过（[LibStoredSession.verifiedAt] == 0）→ 校验；但「刚被 401 判过一次」
     *   的会话在 [SUSPECT_RECHECK_MS] 内例外，这就是那个可疑令牌复查窗口；
     * - 刚被 401 判过一次（[LibStoredSession.unauthorizedStrikes] > 0）→ 1 分钟内不信任缓存；
     * - 其余情况 N 分钟内不重复校验。
     *
     * 服务端的 `expiresAt` **不参与**这里的判断：`assert` 已经过去了，但本地刚确认过有效
     * （`verifiedAt` 很新）时也该按 verifiedAt 节流，否则每次进页面都强制打 /auth/info。
     * 过期与否交给 [expiredByServer] 单独决定「要不要清凭证/续期」。
     */
    fun dueForVerify(
        session: LibStoredSession?,
        nowMs: Long,
        intervalMs: Long = VERIFY_INTERVAL_MS,
    ): Boolean {
        if (session == null || !looksUsable(session.token)) return false
        val since = nowMs - session.verifiedAt
        val suspect = session.unauthorizedStrikes > 0
        if (session.verifiedAt <= 0L) {
            // 从未校验过 → 当然要校验。**但被 401 判过一次**的会话例外：
            // 这就是那个 60 秒可疑令牌复查窗口。这类会话（含 1.9.4 遗留的
            // 「401 之后 verifiedAt 被清成 0」的盘上数据）的判定时刻未知，
            // 一律按「刚刚判过」处理，窗口内不打网络；修复后的新数据由
            // [applyVerdict] 把 verifiedAt 写成 now，走下面的常规分支。
            return !suspect
        }
        // 本机时间被往回拨（或系统刚开机）时 since 为负：这种情况按「还需要校验」处理，
        // 否则一次时钟回拨会把会话永久冻结在「刚校验过」。
        if (since < 0L) return true
        val window = if (suspect) minOf(intervalMs, SUSPECT_RECHECK_MS) else intervalMs
        return since >= window
    }

    /** 服务端给了过期时间且已经过了：不必再打网络，直接当作「需要重新确认」（但仍不清凭证，留给换票）。 */
    fun expiredByServer(session: LibStoredSession, nowMs: Long): Boolean =
        session.expiresAt > 0L && nowMs >= session.expiresAt

    /**
     * 一次成功校验之后，这份会话新的过期时刻。
     *
     * 之前 `withIdentity()` 保留旧的 `expiresAt`：服务端已经给的过期时间一旦过去，
     * `expiredByServer()` 每次都为真，[com.ptu.campus.ui.LibraryController.refreshSession]
     * 就每次进页面都强制 `/auth/info`——即使刚刚才校验成功过。
     * 现在：同 token 且服务端重新给了期限就用新的；否则清成 0（= 服务端没说，不本地猜），
     * 由 `verifiedAt + VERIFY_INTERVAL_MS` 决定下一次校验。
     */
    fun refreshedExpiry(previous: LibStoredSession, session: LibSession): Long =
        if (session.token == previous.token) session.expiresAt.takeIf { it > 0L } ?: 0L else session.expiresAt

    /** 校验成功后要落盘的会话：新身份 + 新校验时间 + 新的过期时刻（不会是「已过期」）。 */
    fun verified(previous: LibStoredSession?, session: LibSession, nowMs: Long): LibStoredSession {
        val base = previous ?: LibStoredSession.fromSession(session, nowMs)
        return base.withIdentity(session, nowMs).copy(expiresAt = refreshedExpiry(base, session))
    }

    // ---------------- 失效与保留 ----------------

    /** 一次校验的结果分类：决定 token 是留着重试、还是真的该丢弃。 */
    enum class Verdict {
        /** 服务端确认有效。 */
        ALIVE,

        /** 明确的 401：令牌不可用。按连击计数决定是否清掉。 */
        UNAUTHORIZED,

        /** 网络 / 5xx / 解析失败：什么都不清，下次再来。 */
        TRANSIENT,
    }

    /** 把一次 [LibtopResult] 折算成 [Verdict]。 */
    fun verdictOf(result: LibtopResult<*>): Verdict = when {
        result is LibtopResult.Ok -> Verdict.ALIVE
        result is LibtopResult.Err && result.unauthorized -> Verdict.UNAUTHORIZED
        else -> Verdict.TRANSIENT
    }

    /**
     * 只有连续 [MAX_STRIKES] 次明确 401 才认为会话真的死了。
     *
     * 图书馆前端的 Authorization 与 CAS Cookie 并行生效，网关抖动、配额、负载均衡
     * 都可能在某一台上返回 401；一次就清凭证意味着用户每次都要重新登录。
     */
    const val MAX_STRIKES = 2

    /**
     * 记录一次判定结果，返回应该保存的新状态。
     *
     * 关于 strike 计数：这里**只做纯计数**，不再按「距离上次校验多久」去压缩结果。
     * 1.9.4 曾把「刚刚验过」的 401 强制压回 1 次，结果 30 分钟内的第二次 401
     * 永远到不了 [MAX_STRIKES]，会话被真删了也发现不了。
     * 「同一次网关抖动产生的并行 401 只算一次」由调用方的
     * [LibSessionGeneration.UnauthorizedTracker] + 令牌代次守卫负责。
     * [clearBoundaryMs] 仅为签名兼容保留。
     *
     * 关于 `verifiedAt`：401 之后要作废旧校验（迫使下次真问服务端），
     * 但「作废」**不能变成 0**——0 的语义是「从没校验过 / 需要立刻校验」，
     * 那会让 60 秒可疑令牌复查窗口直接失效、并行请求轮番打网络。
     * 这里改写成 `now`、保留 strike：`dueForVerify()` 会按 SUSPECT_RECHECK_MS 节流。
     */
    fun applyVerdict(
        session: LibStoredSession,
        verdict: Verdict,
        nowMs: Long,
        clearBoundaryMs: Long = STRIKE_FRESHNESS_MS,
    ): LibSessionDecision = when (verdict) {
        Verdict.ALIVE -> LibSessionDecision.Keep(session.copy(verifiedAt = nowMs, unauthorizedStrikes = 0))

        Verdict.TRANSIENT -> LibSessionDecision.Keep(session)

        Verdict.UNAUTHORIZED -> {
            // 一次 401 就是一次：并行去重在 tracker 层完成，这里保持纯计数。
            val strikes = session.unauthorizedStrikes + 1
            if (strikes >= MAX_STRIKES) {
                LibSessionDecision.Drop(strikes)
            } else {
                LibSessionDecision.Keep(session.copy(verifiedAt = nowMs, unauthorizedStrikes = strikes))
            }
        }
    }

    /** 「刚校验过」的有效期：30 分钟内成功过的 401 先不当真。 */
    const val STRIKE_FRESHNESS_MS: Long = 30 * 60 * 1000L

    /** 本机时间辅助：把毫秒转成可读时间，界面显示「最近校验」用。 */
    fun verifiedText(session: LibStoredSession?, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String {
        if (session == null || session.verifiedAt <= 0L) return ""
        val t = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(session.verifiedAt), zone)
        return String.format(
            java.util.Locale.ROOT,
            "%02d-%02d %02d:%02d",
            t.monthValue, t.dayOfMonth, t.hour, t.minute,
        )
    }
}

/** [LibtopSessionCodec.applyVerdict] 的结论：留着（可选地改状态）或丢弃。 */
sealed class LibSessionDecision {
    data class Keep(val session: LibStoredSession) : LibSessionDecision()
    data class Drop(val strikes: Int) : LibSessionDecision()
}

/**
 * 从站点页面里捞出「新的 ticket」。
 *
 * 图书馆前端的登录态是 CAS Cookie（`CookieManager` 里长期有效），
 * SPA 每次带着 `?ticket=` 落地就会自己调 `/auth/login/code` 换一段新 Bearer。
 * 我们手上只有旧 Bearer 过期时，只要还能从站点拿回一个 ticket，就能无感续期，
 * 不必再让用户输一次学号密码。
 */
object LibTicketHarvester {
    /** 提交给前端路由的票据参数名（与站点 `?ticket=` 完全一致）。 */
    const val QUERY_KEY = "ticket"

    /** 页面加载后从 `location` 与 localStorage 里读 ticket / 前端写入的 Bearer 的脚本。 */
    val JS = """
        (function(){
          try {
            var out = {ticket: '', token: ''};
            var m = (location.search || '').match(/[?&]ticket=([^&#]+)/);
            if (m) out.ticket = decodeURIComponent(m[1]);
            // 有些版本把票据放在 hash 路由里：#/login?ticket=xxx
            if (!out.ticket) {
              m = (location.hash || '').match(/[?&]ticket=([^&#]+)/);
              if (m) out.ticket = decodeURIComponent(m[1]);
            }
            var keys = ['authorization', 'Authorization', 'token', 'accessToken', 'access_token', 'user_token', 'vuex'];
            for (var i = 0; i < keys.length; i++) {
              var v = window.localStorage.getItem(keys[i]);
              if (!v) continue;
              if (typeof v === 'string' && /^Bearer\s+/i.test(v)) { out.token = v; break; }
              // vuex 持久化把 token 埋在 JSON 里
              var jm = String(v).match(/"?(?:token|accessToken|access_token|Authorization)"?\s*:\s*"([^"]+)"/);
              if (jm && /^Bearer\s+/i.test(jm[1])) { out.token = jm[1]; break; }
            }
            return JSON.stringify(out);
          } catch (e) { return '{}'; }
        })()
    """.trimIndent()

    /** 解析 [JS] 的返回值；`evaluateJavascript` 给的是「JSON 字符串的 JSON 字面量」，两种都要吃。 */
    fun parse(raw: String?): Harvested {
        val text = unquote(raw)
        if (text.isBlank()) return Harvested()
        val obj = runCatching { JSONObject(text) }.getOrNull() ?: return Harvested()
        return Harvested(
            ticket = obj.optString(QUERY_KEY).trim(),
            token = obj.optString("token").trim(),
        )
    }

    /** `"{\"ticket\":\"x\"}"` → `{"ticket":"x"}`；已经是裸 JSON 就原样返回。 */
    internal fun unquote(raw: String?): String {
        val s = raw?.trim().orEmpty()
        if (s.length < 2 || !s.startsWith('"')) return s
        val inner = runCatching { JSONArray("[$s]").optString(0, "") }.getOrDefault("")
        return inner.trim()
    }

    /** 一次页面采集的结果。两者都可能为空：那就只能走普通校验。 */
    data class Harvested(val ticket: String = "", val token: String = "") {
        val isEmpty: Boolean get() = ticket.isBlank() && token.isBlank()
    }
}
