package com.ptu.campus.net

import com.ptu.campus.data.ScActivity
import com.ptu.campus.data.ScActivityStat
import com.ptu.campus.data.ScBadges
import com.ptu.campus.data.ScCateStat
import com.ptu.campus.data.ScCheckIn
import com.ptu.campus.data.ScCreditStat
import com.ptu.campus.data.ScOption
import com.ptu.campus.data.ScProfile
import com.ptu.campus.data.ScRankRow
import com.ptu.campus.data.ScScore
import com.ptu.campus.util.HttpClients
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 第二课堂（`wx.cezone.cn` → `wxms.cezone.cn`，sysNo = `2nd_classroom`）只读客户端。
 *
 * 协议全部来自 2026-12-21 微信内 H5 的真实抓包（`wx.cezone.cn_2026_12_21_21_43_40.har`）：
 *
 * | 用途 | 方法 | 路径 |
 * |---|---|---|
 * | 学分总览 | GET | `/sc_basic/student_score/user/{uid}` |
 * | 学期 / 学年分解 | POST | `/sc_basic/student_score/stat/credit/user/{uid}?schoolYearId=` |
 * | 分类统计 | POST | `/sc_basic/student_score/stat/activity_cate/user/{uid}` |
 * | 分类排行 | GET | `/sc_basic/student_score/rank/user/{uid}?activityCateId=` |
 * | 活动分页 | POST | `/activity/activity/page/student_user/{uid}?orderBy=&page=&rows=` |
 * | 活动详情 | GET | `/activity/activity/all/{activityId}?studentUserId={uid}` |
 * | 活动统计 | POST | `/activity/activity/stat/student_user/{uid}?statType=&type=` |
 * | 进行中状态 | POST | `/activity/activity/stat/progress_state/student_user/{uid}?type=` |
 * | 待签到 / 待签退 | GET | `/activity/sign_up/sign_in_out/ing/type/{0\|1}/student_user/{uid}` |
 * | 报名状态 | POST | `/activity/sign_up/page/auth/activity/{aid}/user/{uid}` |
 * | 收藏数 | GET | `/activity/activity_collect/count/student_user/{uid}` |
 * | 字典 | GET | `/sc_basic/sys_config?schoolId=` `/basic/term/selectable` `/basic/school_year/...` |
 * | | | `/activity/activity_cate/top/selectable` `/activity/activity_level/selectable` |
 *
 * **鉴权**：抓包里每个请求都带 `Authorization` 头，值是 Base64 的四段式
 * `timestamp:randomKey:signatureHex:probeHex`（见 [SecondClassAuth]，与图书馆 `LibtopClient`
 * 同一个鉴权体系）。会话本身由 WebView 里官方 H5 登录后写入的 Cookie 维持，
 * 本类同时带上 Cookie 串与 Authorization 头，两条路都试——官方页面两种都有。
 *
 * **只读**：本类没有任何写操作。报名、签到、评论、收藏都会改动学校学分记录，
 * 一律留在官方页面由用户本人操作（详见 [SecondClassScreen] 的说明）。
 */
class SecondClassClient(
    private val auth: String = "",
    private val cookieHeader: String = "",
    private val base: String = BASE,
    private val http: OkHttpClient = defaultHttp(),
    /**
     * 登录后服务端发的 token。非空时每个请求都由 [SecondClassAuth.signUrl] 现签，
     * [auth] 只在粘贴旧头的兜底路径里使用。
     */
    private val token: String = "",
) {
    /** 统一返回：`ok` 为真时 `value` 可用；失败带可直接展示的中文原因。 */
    data class Result<T>(val ok: Boolean, val value: T? = null, val message: String = "", val unauthorized: Boolean = false)

    // ---------------- 学分 ----------------

    /** 学分总览：`GET /sc_basic/student_score/user/{uid}`。 */
    fun score(uid: String): Result<ScScore> = call("GET", "/sc_basic/student_score/user/${enc(uid)}") { root ->
        val o = dataObject(root) ?: return@call Result(false, message = "学分接口没有返回数据")
        Result(true, SecondClassParser.parseScore(o))
    }

    /** 按学年 / 学期的学分分解：`POST /sc_basic/student_score/stat/credit`。 */
    fun creditStats(uid: String, schoolYearId: String = ""): Result<List<ScCreditStat>> {
        val params = if (schoolYearId.isBlank()) emptyMap() else mapOf("schoolYearId" to schoolYearId)
        return call("POST", "/sc_basic/student_score/stat/credit/user/${enc(uid)}", params) { root ->
            Result(true, SecondClassParser.parseCreditStats(root))
        }
    }

    /** 按活动分类的学分统计：`POST /sc_basic/student_score/stat/activity_cate`。 */
    fun cateStats(uid: String): Result<List<ScCateStat>> =
        call("POST", "/sc_basic/student_score/stat/activity_cate/user/${enc(uid)}") { root ->
            Result(true, SecondClassParser.parseCateStats(root))
        }

    /** 分类排行榜：`GET /sc_basic/student_score/rank/user/{uid}?activityCateId=`。 */
    fun rank(uid: String, activityCateId: String = ""): Result<List<ScRankRow>> =
        call(
            "GET",
            "/sc_basic/student_score/rank/user/${enc(uid)}",
            mapOf("activityCateId" to activityCateId),
        ) { root ->
            Result(true, SecondClassParser.parseRank(root, uid))
        }

    // ---------------- 活动 ----------------

    /**
     * 活动分页：`POST /activity/activity/page/student_user/{uid}?orderBy=&page=&rows=`
     * —— `page` 从 1 开始，`rows` 官方 H5 用 6。
     */
    fun activities(
        uid: String,
        page: Int = 1,
        rows: Int = ROWS,
        orderBy: Int = 0,
        termId: String = "",
        bigCateId: String = "",
        smallCateId: String = "",
        signUpState: String = "",
        type: Int = -1,
    ): Result<Pair<List<ScActivity>, Boolean>> {
        val params = linkedMapOf(
            "orderBy" to orderBy.toString(),
            "page" to page.toString(),
            "rows" to rows.toString(),
        )
        // 只有界面真的选了筛选条件才带这些参数：官方 H5 未选中时不发，服务端按「全部」处理。
        if (termId.isNotBlank()) params["termId"] = termId
        if (bigCateId.isNotBlank()) params["bigCateId"] = bigCateId
        if (smallCateId.isNotBlank()) params["smallCateId"] = smallCateId
        if (signUpState.isNotBlank()) params["signUpState"] = signUpState
        if (type >= 0) params["type"] = type.toString()
        return call("POST", "/activity/activity/page/student_user/${enc(uid)}", params) { root ->
            val list = SecondClassParser.parseActivityPage(root)
            Result(true, list to (list.size >= rows))
        }
    }

    /** 活动详情：`GET /activity/activity/all/{activityId}?studentUserId={uid}`。 */
    fun activityDetail(uid: String, activityId: String): Result<ScActivity> =
        call(
            "GET",
            "/activity/activity/all/${enc(activityId)}",
            mapOf("studentUserId" to uid),
        ) { root ->
            val o = dataObject(root) ?: return@call Result(false, message = "活动详情为空")
            Result(true, SecondClassParser.parseActivity(o, uid).copy(detailed = true))
        }

    /** 报名状态（活动详情页右上角）：`POST /activity/sign_up/page/auth/activity/{aid}/user/{uid}`。 */
    fun signUpAuth(uid: String, activityId: String): Result<Boolean> =
        call("POST", "/activity/sign_up/page/auth/activity/${enc(activityId)}/user/${enc(uid)}") { root ->
            Result(true, SecondClassParser.parseSignUpAuth(root))
        }

    /** 活动统计：`POST /activity/activity/stat/student_user/{uid}?statType=&type=`。 */
    fun activityStat(uid: String, statType: Int = 0, type: Int = 1): Result<ScActivityStat> =
        call(
            "POST",
            "/activity/activity/stat/student_user/${enc(uid)}",
            mapOf("statType" to statType.toString(), "type" to type.toString()),
        ) { root ->
            Result(true, SecondClassParser.parseActivityStat(root))
        }

    /** 待签到 / 待签退：`GET /activity/sign_up/sign_in_out/ing/type/{0|1}/student_user/{uid}`。 */
    fun checkIns(uid: String, type: Int = 0): Result<List<ScCheckIn>> =
        call("GET", "/activity/sign_up/sign_in_out/ing/type/$type/student_user/${enc(uid)}") { root ->
            Result(true, SecondClassParser.parseCheckIns(root))
        }

    // ---------------- 字典 / 徽标 ----------------

    /** 首页徽标一次性拉齐（收藏、待评论、公告未读、金牌课堂、资料审核）。 */
    fun badges(uid: String, schoolId: String): Result<ScBadges> {
        var b = ScBadges()
        var any = false
        // 单个接口失败不拖垮整体：抓包里这几个都是独立请求，任意一个失败就跳过它的字段。
        call("GET", "/activity/activity_collect/count/student_user/${enc(uid)}") { root ->
            b = b.copy(collectCount = SecondClassParser.numberOf(root))
            any = true
            Result(true, Unit)
        }.let { any = any || it.ok }
        call("GET", "/activity/activity/supervisor/wait_comment_num/school/${enc(schoolId)}/student_user/${enc(uid)}") { root ->
            b = b.copy(waitingComment = SecondClassParser.numberOf(root))
            any = true
            Result(true, Unit)
        }.let { any = any || it.ok }
        call(
            "GET",
            "/basic/system_bulletin/un_read_num/student_user/${enc(uid)}",
            mapOf("sysNo" to SYS_NO),
        ) { root ->
            b = b.copy(bulletinUnread = SecondClassParser.numberOf(root))
            any = true
            Result(true, Unit)
        }.let { any = any || it.ok }
        call("GET", "/activity/golden_class/student_user/${enc(uid)}/choice/num") { root ->
            b = b.copy(goldenClassChoice = SecondClassParser.numberOf(root))
            any = true
            Result(true, Unit)
        }.let { any = any || it.ok }
        call("GET", "/basic/student_file/modify_apply/auth_result/student_user/${enc(uid)}") { root ->
            b = b.copy(profileModifyAuth = SecondClassParser.numberOf(root))
            any = true
            Result(true, Unit)
        }.let { any = any || it.ok }
        call(
            "GET",
            "/basic/suggest/reply_num/student_user/${enc(uid)}",
            mapOf("sysNo" to SYS_NO),
        ) { root ->
            b = b.copy(suggestReply = SecondClassParser.numberOf(root))
            any = true
            Result(true, Unit)
        }.let { any = any || it.ok }
        call("GET", "/organizations/sys_config/is_activity_bonus_points") { root ->
            b = b.copy(activityBonusPoints = SecondClassParser.parseBool(root))
            any = true
            Result(true, Unit)
        }.let { any = any || it.ok }
        return if (any) Result(true, b) else Result(false, message = "徽标接口暂时不可用")
    }

    /** 当前 / 可选学期：`GET /basic/term/selectable?schoolId=`。 */
    fun terms(schoolId: String): Result<List<ScOption>> =
        call("GET", "/basic/term/selectable", mapOf("schoolId" to schoolId)) { root ->
            Result(true, SecondClassParser.parseOptions(root))
        }

    /** 可选学年：`GET /basic/school_year/selectable?schoolId=&sysNo=2nd_classroom`。 */
    fun schoolYears(schoolId: String): Result<List<ScOption>> =
        call("GET", "/basic/school_year/selectable", mapOf("schoolId" to schoolId, "sysNo" to SYS_NO)) { root ->
            Result(true, SecondClassParser.parseOptions(root))
        }

    /** 活动分类：`GET /activity/activity_cate/top/selectable?schoolId=`。 */
    fun categories(schoolId: String): Result<List<ScOption>> =
        call("GET", "/activity/activity_cate/top/selectable", mapOf("schoolId" to schoolId)) { root ->
            Result(true, SecondClassParser.parseOptions(root))
        }

    /** 活动等级：`GET /activity/activity_level/selectable?schoolId=`。 */
    fun levels(schoolId: String): Result<List<ScOption>> =
        call("GET", "/activity/activity_level/selectable", mapOf("schoolId" to schoolId)) { root ->
            Result(true, SecondClassParser.parseOptions(root))
        }

    /** 学生资料：`GET /basic/user/{uid}/sys_no/2nd_classroom`。 */
    fun profile(uid: String): Result<ScProfile> =
        call("GET", "/basic/user/${enc(uid)}/sys_no/$SYS_NO") { root ->
            val o = dataObject(root) ?: return@call Result(false, message = "学生资料为空")
            Result(true, SecondClassParser.parseProfile(o, uid))
        }

    // ---------------- 内部 ----------------

    private fun enc(s: String): String =
        if (s.isBlank()) "" else java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun buildUrl(path: String, params: Map<String, String>): String {
        val b = base.trimEnd('/') + path
        if (params.isEmpty()) return b
        val q = params.entries.joinToString("&") { (k, v) -> "$k=${enc(v)}" }
        // 空值参数官方 H5 会带着 `key=` 一起发（如 activityCateId=），这里保持一致。
        return "$b?$q"
    }

    private fun <T> call(
        method: String,
        path: String,
        params: Map<String, String> = emptyMap(),
        handle: (JSONObject) -> Result<T>,
    ): Result<T> {
        val url = buildUrl(path, params)
        val req = try {
            Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Accept", "application/json, text/plain, */*")
                .header("Origin", "https://wx.cezone.cn")
                .header("Referer", "https://wx.cezone.cn/")
                .header("X-Requested-With", "com.tencent.mm")
                .apply {
                    when {
                        token.isNotBlank() -> header("Authorization", SecondClassAuth.signUrl(url, token))
                        auth.isNotBlank() -> header("Authorization", auth.trim())
                    }
                    if (cookieHeader.isNotBlank()) header("Cookie", cookieHeader.trim())
                }
                .apply {
                    if (method == "POST") post(FormBody.Builder().build())
                }
                .build()
        } catch (e: Exception) {
            return Result(false, message = "接口地址不合法：${e.message ?: e.javaClass.simpleName}")
        }
        return try {
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                when {
                    resp.code == 401 || resp.code == 403 -> Result(false, message = "第二课堂登录已过期，请在官方页面重新登录", unauthorized = true)
                    // 抓包里被网关拦截时会重定向回登录页（HTTP 200 + HTML），统一按会话失效处理。
                    text.trimStart().startsWith("<") -> Result(false, message = "第二课堂返回了登录页，请重新登录", unauthorized = true)
                    resp.code !in 200..299 -> Result(false, message = "接口 HTTP ${resp.code}：${text.take(120)}")
                    else -> {
                        val root = runCatching { JSONObject(text) }.getOrNull()
                            ?: return Result(false, message = "响应不是 JSON：${text.take(120)}")
                        val code = root.optInt("code", root.optInt("status", 0))
                        val success = root.optBoolean("success", code == 200 || code == 0)
                        if (!success) {
                            val msg = root.optString("message").ifBlank { root.optString("msg") }
                            val unauthorized = code == 401 || code == 403 || msg.contains("登录") || msg.contains("token")
                            Result(false, message = msg.ifBlank { "接口返回 code=$code" }, unauthorized = unauthorized)
                        } else {
                            handle(root)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Result(false, message = "网络请求失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    /**
     * 统一拆信封：抓包里业务接口的外层是 `{code:200, message:"...", data:{...}}`，
     * 也有直接返回 `{data: ...}` / 裸对象的情况。这里把「真正装数据的那一层」找出来。
     */
    private fun dataObject(root: JSONObject): JSONObject? {
        root.optJSONObject("data")?.let { return it }
        root.optJSONObject("result")?.let { return it }
        root.optJSONObject("obj")?.let { return it }
        return root
    }

    companion object {
        const val BASE = "https://wxms.cezone.cn"
        const val WEB_BASE = "https://wx.cezone.cn"
        const val SYS_NO = "2nd_classroom"
        const val ROWS = 10

        /**
         * 莆田学院第二课堂在抓包里的固定值（2026-12-21）：
         * 学校 2c59acbb…、默认班级 6baa52dd…。这些只作为兜底，真实值仍以 [ScProfile] 为准。
         */
        const val DEFAULT_SCHOOL_ID = "2c59acbb385d11eb9ded00163e0e0cc2"

        const val UA =
            "Mozilla/5.0 (Linux; Android 17; PKG110 Build/UKQ1.231108.001; wv) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Version/4.0 Chrome/156.0.8078.81 Mobile Safari/537.36 " +
                "XWEB/1560063 MMWEBSDK/20260902 MicroMessenger/8.0.80.3220 WeChat/arm64"

        /** 官方第二课堂首页（WebView 登录与只读浏览都在这里）。 */
        fun homeUrl(schoolId: String = DEFAULT_SCHOOL_ID): String =
            "$WEB_BASE/wechat/#/ptu/login?schoolId=$schoolId"

        fun defaultHttp(): OkHttpClient =
            HttpClients.builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .build()
    }
}

/** 供 [JSONArray] 的空安全取值使用。 */
internal fun JSONArray.objects(): List<JSONObject> =
    (0 until length()).mapNotNull { optJSONObject(it) }
