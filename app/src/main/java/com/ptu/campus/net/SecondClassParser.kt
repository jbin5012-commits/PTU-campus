package com.ptu.campus.net

import com.ptu.campus.data.ScActivity
import com.ptu.campus.data.ScActivityStat
import com.ptu.campus.data.ScCateStat
import com.ptu.campus.data.ScCheckIn
import com.ptu.campus.data.ScCreditStat
import com.ptu.campus.data.ScOption
import com.ptu.campus.data.ScProfile
import com.ptu.campus.data.ScRankRow
import com.ptu.campus.data.ScScore
import org.json.JSONArray
import org.json.JSONObject

/**
 * 第二课堂响应的纯函数解析层（无网络、无 Android 依赖，可在 JVM 单测里直接跑）。
 *
 * 之所以单独拆出来：[SecondClassClient] 只负责「发请求 + 拆信封」，字段名的各种写法
 * （`cfName` / `classifyName` / `categoryName` 这类同义键、`data` 与 `records` 这类同义列表键）
 * 全部收敛在这里，一处改动即可适配服务端字段漂移。
 */
object SecondClassParser {

    // ---------------- 取值 helpers ----------------

    /** 依次尝试多个键，返回第一个非空字符串；都没有返回空串。 */
    private fun JSONObject.pick(vararg keys: String): String {
        for (k in keys) {
            if (!has(k) || isNull(k)) continue
            val s = when (val v = opt(k)) {
                null -> ""
                is String -> v
                is Number -> v.toString()
                is Boolean -> v.toString()
                else -> ""
            }.trim()
            if (s.isNotEmpty() && s != "null") return s
        }
        return ""
    }

    private fun JSONObject.num(vararg keys: String): Double {
        for (k in keys) {
            if (!has(k) || isNull(k)) continue
            val s = pick(k)
            if (s.isEmpty()) continue
            // 服务端偶尔给 "3.5分" / "3.5/5" 这类带单位的写法，只取第一段数字。
            val cleaned = s.replace("\u00A0", " ").filter { it.isDigit() || it == '.' || it == '-' }
            if (cleaned.isEmpty()) continue
            val d = cleaned.toDoubleOrNull() ?: continue
            if (!d.isNaN() && !d.isInfinite()) return d
        }
        return 0.0
    }

    private fun JSONObject.int(vararg keys: String): Int = num(*keys).toInt()

    private fun JSONObject.bool(vararg keys: String): Boolean {
        for (k in keys) {
            if (!has(k) || isNull(k)) continue
            when (val v = opt(k)) {
                is Boolean -> return v
                is Number -> return v.toInt() != 0
                is String -> {
                    val s = v.trim().lowercase()
                    if (s in setOf("true", "1", "y", "yes", "是")) return true
                    if (s in setOf("false", "0", "n", "no", "否")) return false
                }
            }
        }
        return false
    }

    /** 列表类字段常见的容器键。 */
    private val LIST_KEYS = listOf("records", "list", "rows", "items", "content")

    /**
     * 从若干候选键里找到第一个列表。
     *
     * 覆盖三种信封：`data:[...]`、`data:{records:[...]}`、`{records:[...]}`；
     * 数组本身也可能挂在 `result` / `obj` 下。
     */
    private fun JSONObject.array(vararg keys: String): JSONArray? {
        for (k in keys) {
            if (!has(k) || isNull(k)) continue
            when (val v = opt(k)) {
                is JSONArray -> return v
                is JSONObject -> LIST_KEYS.forEach { inner -> v.optJSONArray(inner)?.let { return it } }
                else -> Unit
            }
        }
        return null
    }

    private fun JSONArray.items(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

    // ---------------- 学分 ----------------

    fun parseScore(o: JSONObject): ScScore {
        // 接口可能直接给总览，也可能包一层 score / studentScore。
        val s = o.optJSONObject("studentScore")
            ?: o.optJSONObject("scoreInfo")
            ?: o.optJSONObject("score")
            ?: o
        return ScScore(
            total = s.num("totalScore", "score", "total", "sumScore", "getScore", "credit"),
            required = s.num(
                "requiredScore", "requireScore", "required", "needScore",
                "targetScore", "standardScore", "totalCredit",
            ),
            audited = s.num("auditedScore", "validScore", "passScore", "auditScore"),
            pending = s.num("pendingScore", "auditingScore", "waitScore", "unAuditScore"),
            activity = s.num("activityScore", "activityCredit", "hdScore"),
            course = s.num("courseScore", "courseCredit", "kcScore"),
            raw = o.toString(),
        )
    }

    /** `stat/credit`：外层可能是数组，也可能是 `{data:[...]}`；每项内部还可能带 `children` / `terms`。 */
    fun parseCreditStats(root: JSONObject): List<ScCreditStat> {
        val arr = root.array("data", "records", "list", "result") ?: return emptyList()
        return arr.items().map { parseCreditRow(it) }
    }

    private fun parseCreditRow(o: JSONObject): ScCreditStat {
        val children = (o.optJSONArray("children")
            ?: o.optJSONArray("terms")
            ?: o.optJSONArray("records")
            ?: o.optJSONArray("list"))
            ?.items()
            ?.map { parseCreditRow(it) }
            .orEmpty()
        return ScCreditStat(
            id = o.pick("id", "schoolYearId", "termId", "schoolTermId", "code"),
            name = o.pick("name", "schoolYearName", "termName", "schoolTermName", "year", "title"),
            total = o.num("totalScore", "score", "total", "sumScore", "credit", "getScore"),
            required = o.num("requiredScore", "required", "needScore", "targetScore", "standardScore"),
            children = children,
        )
    }

    /** `stat/activity_cate`：分类学分统计。 */
    fun parseCateStats(root: JSONObject): List<ScCateStat> {
        val arr = root.array("data", "records", "list", "result") ?: return emptyList()
        return arr.items().map { o ->
            ScCateStat(
                id = o.pick("activityCateId", "cateId", "id", "topActivityCateId"),
                name = o.pick("activityCateName", "cateName", "name", "classifyName", "categoryName", "title"),
                score = o.num("score", "studentScore", "totalScore", "getScore", "credit"),
                count = o.int("count", "num", "activityNum", "total"),
                max = o.num("maxScore", "requiredScore", "fullScore"),
                color = o.pick("color", "colour"),
            )
        }
    }

    /** `rank`：排行数组，兼容 `{data:{records:[...]}}`。`meUid` 用于标记本人行。 */
    fun parseRank(root: JSONObject, meUid: String): List<ScRankRow> {
        val arr = root.array("data", "records", "list", "result") ?: return emptyList()
        return arr.items().mapIndexed { index, o ->
            val studentId = o.pick("studentUserId", "studentId", "id", "userId")
            ScRankRow(
                rank = o.int("rank", "ranking", "sort", "index").takeIf { it > 0 } ?: (index + 1),
                name = o.pick("studentName", "name", "realName", "userName", "nickName"),
                studentNo = o.pick("studentNo", "studentNumber", "sno", "xh", "code"),
                score = o.num("score", "studentScore", "totalScore", "getScore", "credit"),
                className = o.pick("className", "orgName", "classInfo", "deptName"),
                me = studentId.isNotBlank() && studentId == meUid,
            )
        }
    }

    // ---------------- 活动 ----------------

    fun parseActivityPage(root: JSONObject): List<ScActivity> {
        val arr = root.array("data", "records", "list", "rows") ?: return emptyList()
        return arr.items().mapNotNull { parseActivityOrNull(it) }
    }

    private fun parseActivityOrNull(o: JSONObject): ScActivity? {
        val id = o.pick("id", "activityId")
        val title = o.pick("activityName", "name", "title", "activityTitle")
        if (id.isBlank() && title.isBlank()) return null
        return parseActivity(o, "")
    }

    /**
     * 单个活动。`uid` 用于判断报名记录是否指向自己（详情接口会带本人报名记录）。
     * 字段兼容策略：每个语义位置都试 3~6 个同义键，服务端改名不会直接白屏。
     */
    fun parseActivity(o: JSONObject, uid: String): ScActivity {
        // 报名记录可能挂在主对象上，也可能包在 studentActivity / signUpInfo 里。
        val mine = o.optJSONObject("studentActivity")
            ?: o.optJSONObject("signUpInfo")
            ?: o

        // 名额 0 或负数在官方口径里都表示「不限」。
        val capacity = o.int(
            "activityNum", "quotaNum", "limitNum", "capacity",
            "personLimit", "quota", "maxNum",
        ).coerceAtLeast(0)
        val joined = o.int("joinNum", "signUpNum", "joinedNum", "applyNum", "personNum").coerceAtLeast(0)
        val state = mine.int("signUpState", "signupState", "state", "signUpStatus")
        val meRow = uid.isNotBlank() && o.pick("studentUserId", "userId") == uid
        return ScActivity(
            id = o.pick("id", "activityId"),
            title = o.pick("activityName", "name", "title", "activityTitle"),
            summary = o.pick("introduce", "activityIntroduce", "summary", "description", "content", "activityDesc")
                .replace(Regex("<[^>]+>"), " ")
                .replace("&nbsp;", " ")
                .replace(Regex("\\s+"), " ")
                .trim(),
            cover = o.pick("activityPic", "pic", "cover", "imgUrl", "picture", "bannerPic"),
            startTime = o.pick("startTime", "activityStartTime", "beginTime", "holdStartTime"),
            endTime = o.pick("endTime", "activityEndTime", "finishTime", "holdEndTime"),
            signUpStart = o.pick("signUpStartTime", "enterStartTime", "applyStartTime"),
            signUpEnd = o.pick("signUpEndTime", "enterEndTime", "applyEndTime"),
            cateName = o.pick("activityCateName", "cateName", "classifyName", "categoryName", "topCateName"),
            levelName = o.pick("activityLevelName", "levelName", "gradeName", "level"),
            orgName = o.pick("orgName", "organizationName", "schoolOrgName", "sponsor", "hostOrg", "deptName"),
            place = o.pick("place", "address", "activityPlace", "location", "site"),
            score = o.num("score", "credit", "activityScore", "creditScore", "obtainScore"),
            joined = joined,
            capacity = capacity,
            signUpState = state,
            collected = o.bool("collected", "isCollect", "collect") || mine.bool("collected", "isCollect"),
            signedUp = mine.bool("signedUp", "isSignUp") || state in 1..2 || (meRow && state > 0),
            checkedIn = mine.bool("checkIn", "isCheckIn", "signIn", "signedIn") ||
                mine.pick("signInState", "checkInState") in setOf("1", "true"),
            detailed = false,
        )
    }

    /** `sign_up/page/auth`：`data` 为 true / 1 表示本人已报名。 */
    fun parseSignUpAuth(root: JSONObject): Boolean = when (val d = root.opt("data")) {
        is Boolean -> d
        is Number -> d.toInt() != 0
        is String -> d.trim() in setOf("true", "1", "y", "yes")
        is JSONObject -> d.bool("auth", "signedUp", "isSignUp", "result")
        else -> root.bool("auth", "signedUp", "isSignUp", "result")
    }

    /** `activity/stat`：统计数字。 */
    fun parseActivityStat(root: JSONObject): ScActivityStat {
        val o = root.optJSONObject("data") ?: root
        return ScActivityStat(
            signUpCount = o.int("signUpCount", "joinNum", "signUpNum"),
            collectCount = o.int("collectCount", "collectNum"),
            joinedCount = o.int("joinedCount", "joinCount", "participateNum"),
            commentCount = o.int("commentCount", "commentNum"),
            waitingCheckIn = o.int("waitCheckInNum", "waitSignInNum", "checkInNum"),
            waitingComment = o.int("waitCommentNum", "commentWaitNum"),
            runningCount = o.int("ingNum", "runningNum", "underwayNum"),
            upcomingCount = o.int("waitNum", "upcomingNum", "notStartNum"),
            finishedCount = o.int("endNum", "finishedNum", "overNum"),
        )
    }

    /** `sign_in_out/ing`：待签到 / 待签退列表。 */
    fun parseCheckIns(root: JSONObject): List<ScCheckIn> {
        val arr = root.array("data", "records", "list", "rows") ?: return emptyList()
        return arr.items().map { o ->
            ScCheckIn(
                activityId = o.pick("activityId", "id"),
                title = o.pick("activityName", "name", "title"),
                type = if (o.int("type", "signType") == 1) 1 else 0,
                startTime = o.pick("startTime", "signStartTime", "beginTime"),
                endTime = o.pick("endTime", "signEndTime", "finishTime"),
                place = o.pick("place", "address", "activityPlace"),
            )
        }
    }

    // ---------------- 字典 / 资料 ----------------

    /** `selectable` 系列：`[{id,name}]` 或 `{data:[...]}`。 */
    fun parseOptions(root: JSONObject): List<ScOption> {
        val arr = root.array("data", "records", "list", "result") ?: return emptyList()
        return arr.items().map { o ->
            ScOption(
                id = o.pick("id", "code", "value", "termId", "schoolYearId"),
                name = o.pick("name", "termName", "schoolYearName", "label", "title"),
                extra = o.pick("current", "isCurrent", "selected", "default"),
            )
        }.filter { it.id.isNotBlank() || it.name.isNotBlank() }
    }

    fun parseProfile(o: JSONObject, uid: String): ScProfile {
        val s = o.optJSONObject("studentUser") ?: o.optJSONObject("student") ?: o
        return ScProfile(
            studentUserId = s.pick("id", "studentUserId", "userKey").ifBlank { uid },
            schoolId = s.pick("schoolId", "school_id", "schoolCode"),
            name = s.pick("name", "studentName", "realName", "userName", "nickName"),
            studentNo = s.pick("studentNo", "studentNumber", "sno", "code", "xh"),
            className = s.pick("className", "classInfo", "orgName", "deptName"),
            college = s.pick("collegeName", "academyName", "schoolOrgName", "deptName"),
            grade = s.pick("grade", "gradeName", "enrollmentYear", "schoolYearName"),
        )
    }

    /** 计数类接口：`data` 是数字、字符串数字，或 `{count:n}`。 */
    fun numberOf(root: JSONObject): Int = when (val d = root.opt("data")) {
        is Number -> d.toInt()
        is String -> d.trim().toIntOrNull() ?: 0
        is JSONObject -> d.int("count", "num", "total", "value")
        else -> root.int("count", "num", "total")
    }

    /** 布尔类接口：`data: true` / `data: "true"` / `{data:{value:true}}`。 */
    fun parseBool(root: JSONObject): Boolean = when (val d = root.opt("data")) {
        is Boolean -> d
        is Number -> d.toInt() != 0
        is String -> d.trim().lowercase() in setOf("true", "1", "y", "yes")
        is JSONObject -> d.bool("value", "result", "enabled")
        else -> root.bool("value", "result")
    }
}
