package com.ptu.campus.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * [SecondClassData] 的 JSON 往返。
 *
 * 独立于 [Codec] 是为了让 AppData 的编解码保持可读：第二课堂这一块字段多、嵌套深，
 * 塞进 `toJson` / `fromJson` 会把那两个函数撑爆。口径与 [Codec] 一致：
 *  - 写：每个字段都显式 `put`，缺省值也写，方便诊断时肉眼比对；
 *  - 读：全部走 `opt*`，**任何一条坏数据只丢它自己**，不连累整个快照。
 *
 * `schema` 留作后续字段迁移：读到比当前小的版本时按旧口径补默认值。
 */
object SecondClassCodec {
    private const val SCHEMA = 1

    fun toJson(d: SecondClassData): JSONObject = JSONObject().apply {
        put("schema", SCHEMA)
        put("synced", d.synced)
        put("updatedAt", d.updatedAt)
        put("error", d.error)
        // sessionValid 是三态：null 表示「还不知道」，用 missing 表达而不是 false。
        d.sessionValid?.let { put("sessionValid", it) }
        put("profile", profileToJson(d.profile))
        put("score", scoreToJson(d.score))
        put("creditStats", JSONArray().apply { d.creditStats.forEach { put(creditStatToJson(it)) } })
        put("cateStats", JSONArray().apply { d.cateStats.forEach { put(cateStatToJson(it)) } })
        put("rank", JSONArray().apply { d.rank.forEach { put(rankToJson(it)) } })
        put("activities", JSONArray().apply { d.activities.forEach { put(activityToJson(it)) } })
        put("hasMore", d.hasMore)
        put("termId", d.termId)
        put("termName", d.termName)
        put("schoolYearId", d.schoolYearId)
        put("schoolYearName", d.schoolYearName)
        put("terms", optionsToJson(d.terms))
        put("schoolYears", optionsToJson(d.schoolYears))
        put("categories", optionsToJson(d.categories))
        put("levels", optionsToJson(d.levels))
        put("stat", statToJson(d.stat))
        put("badges", badgesToJson(d.badges))
        put("checkIns", JSONArray().apply { d.checkIns.forEach { put(checkInToJson(it)) } })
    }

    fun fromJson(o: JSONObject): SecondClassData {
        fun objs(key: String): List<JSONObject> =
            o.optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: emptyList()

        return SecondClassData(
            synced = o.optBoolean("synced", false),
            updatedAt = o.optLong("updatedAt", 0L),
            error = o.optString("error", ""),
            sessionValid = if (o.has("sessionValid")) o.optBoolean("sessionValid", true) else null,
            profile = o.optJSONObject("profile")?.let { profileFromJson(it) } ?: ScProfile(),
            score = o.optJSONObject("score")?.let { scoreFromJson(it) } ?: ScScore(),
            creditStats = objs("creditStats").map { creditStatFromJson(it) },
            cateStats = objs("cateStats").map { cateStatFromJson(it) },
            rank = objs("rank").map { rankFromJson(it) },
            activities = objs("activities").map { activityFromJson(it) },
            hasMore = o.optBoolean("hasMore", false),
            termId = o.optString("termId", ""),
            termName = o.optString("termName", ""),
            schoolYearId = o.optString("schoolYearId", ""),
            schoolYearName = o.optString("schoolYearName", ""),
            terms = optionsFromJson(o.optJSONArray("terms")),
            schoolYears = optionsFromJson(o.optJSONArray("schoolYears")),
            categories = optionsFromJson(o.optJSONArray("categories")),
            levels = optionsFromJson(o.optJSONArray("levels")),
            stat = o.optJSONObject("stat")?.let { statFromJson(it) } ?: ScActivityStat(),
            badges = o.optJSONObject("badges")?.let { badgesFromJson(it) } ?: ScBadges(),
            checkIns = objs("checkIns").map { checkInFromJson(it) },
        )
    }

    // ---------------- 各实体 ----------------

    private fun profileToJson(p: ScProfile) = JSONObject().apply {
        put("studentUserId", p.studentUserId); put("schoolId", p.schoolId); put("name", p.name)
        put("studentNo", p.studentNo); put("className", p.className); put("college", p.college)
        put("grade", p.grade); put("sysNo", p.sysNo)
    }

    private fun profileFromJson(o: JSONObject) = ScProfile(
        studentUserId = o.optString("studentUserId", ""),
        schoolId = o.optString("schoolId", ""),
        name = o.optString("name", ""),
        studentNo = o.optString("studentNo", ""),
        className = o.optString("className", ""),
        college = o.optString("college", ""),
        grade = o.optString("grade", ""),
        sysNo = o.optString("sysNo", "2nd_classroom"),
    )

    private fun scoreToJson(s: ScScore) = JSONObject().apply {
        put("total", s.total); put("required", s.required); put("audited", s.audited)
        put("pending", s.pending); put("activity", s.activity); put("course", s.course)
    }

    private fun scoreFromJson(o: JSONObject) = ScScore(
        total = o.optDouble("total", 0.0),
        required = o.optDouble("required", 0.0),
        audited = o.optDouble("audited", 0.0),
        pending = o.optDouble("pending", 0.0),
        activity = o.optDouble("activity", 0.0),
        course = o.optDouble("course", 0.0),
    )

    private fun creditStatToJson(c: ScCreditStat) = JSONObject().apply {
        put("id", c.id); put("name", c.name); put("total", c.total); put("required", c.required)
        put("children", creditStatsToJson(c.children))
    }

    private fun creditStatsToJson(list: List<ScCreditStat>): JSONArray = JSONArray().apply {
        list.forEach { put(creditStatToJson(it)) }
    }

    private fun creditStatFromJson(o: JSONObject): ScCreditStat = ScCreditStat(
        id = o.optString("id", ""),
        name = o.optString("name", ""),
        total = o.optDouble("total", 0.0),
        required = o.optDouble("required", 0.0),
        children = o.optJSONArray("children")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { creditStatFromJson(it) }
        } ?: emptyList(),
    )

    private fun cateStatToJson(c: ScCateStat) = JSONObject().apply {
        put("id", c.id); put("name", c.name); put("score", c.score); put("count", c.count)
        put("max", c.max); put("color", c.color)
    }

    private fun cateStatFromJson(o: JSONObject) = ScCateStat(
        id = o.optString("id", ""),
        name = o.optString("name", ""),
        score = o.optDouble("score", 0.0),
        count = o.optInt("count", 0),
        max = o.optDouble("max", 0.0),
        color = o.optString("color", ""),
    )

    private fun rankToJson(r: ScRankRow) = JSONObject().apply {
        put("rank", r.rank); put("name", r.name); put("studentNo", r.studentNo)
        put("score", r.score); put("className", r.className); put("me", r.me)
    }

    private fun rankFromJson(o: JSONObject) = ScRankRow(
        rank = o.optInt("rank", 0),
        name = o.optString("name", ""),
        studentNo = o.optString("studentNo", ""),
        score = o.optDouble("score", 0.0),
        className = o.optString("className", ""),
        me = o.optBoolean("me", false),
    )

    private fun activityToJson(a: ScActivity) = JSONObject().apply {
        put("id", a.id); put("title", a.title); put("summary", a.summary); put("cover", a.cover)
        put("startTime", a.startTime); put("endTime", a.endTime)
        put("signUpStart", a.signUpStart); put("signUpEnd", a.signUpEnd)
        put("cateName", a.cateName); put("levelName", a.levelName); put("orgName", a.orgName)
        put("place", a.place); put("score", a.score); put("joined", a.joined); put("capacity", a.capacity)
        put("signUpState", a.signUpState); put("collected", a.collected)
        put("signedUp", a.signedUp); put("checkedIn", a.checkedIn); put("detailed", a.detailed)
    }

    private fun activityFromJson(o: JSONObject) = ScActivity(
        id = o.optString("id", ""),
        title = o.optString("title", ""),
        summary = o.optString("summary", ""),
        cover = o.optString("cover", ""),
        startTime = o.optString("startTime", ""),
        endTime = o.optString("endTime", ""),
        signUpStart = o.optString("signUpStart", ""),
        signUpEnd = o.optString("signUpEnd", ""),
        cateName = o.optString("cateName", ""),
        levelName = o.optString("levelName", ""),
        orgName = o.optString("orgName", ""),
        place = o.optString("place", ""),
        score = o.optDouble("score", 0.0),
        joined = o.optInt("joined", 0),
        capacity = o.optInt("capacity", 0),
        signUpState = o.optInt("signUpState", -1),
        collected = o.optBoolean("collected", false),
        signedUp = o.optBoolean("signedUp", false),
        checkedIn = o.optBoolean("checkedIn", false),
        detailed = o.optBoolean("detailed", false),
    )

    private fun optionsToJson(list: List<ScOption>) = JSONArray().apply {
        list.forEach { o ->
            put(JSONObject().apply { put("id", o.id); put("name", o.name); put("extra", o.extra) })
        }
    }

    private fun optionsFromJson(a: JSONArray?): List<ScOption> {
        if (a == null) return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
            ScOption(it.optString("id", ""), it.optString("name", ""), it.optString("extra", ""))
        }.filter { it.id.isNotBlank() || it.name.isNotBlank() }
    }

    private fun statToJson(s: ScActivityStat) = JSONObject().apply {
        put("signUpCount", s.signUpCount); put("collectCount", s.collectCount)
        put("joinedCount", s.joinedCount); put("commentCount", s.commentCount)
        put("waitingCheckIn", s.waitingCheckIn); put("waitingComment", s.waitingComment)
        put("runningCount", s.runningCount); put("upcomingCount", s.upcomingCount)
        put("finishedCount", s.finishedCount)
    }

    private fun statFromJson(o: JSONObject) = ScActivityStat(
        signUpCount = o.optInt("signUpCount", 0),
        collectCount = o.optInt("collectCount", 0),
        joinedCount = o.optInt("joinedCount", 0),
        commentCount = o.optInt("commentCount", 0),
        waitingCheckIn = o.optInt("waitingCheckIn", 0),
        waitingComment = o.optInt("waitingComment", 0),
        runningCount = o.optInt("runningCount", 0),
        upcomingCount = o.optInt("upcomingCount", 0),
        finishedCount = o.optInt("finishedCount", 0),
    )

    private fun badgesToJson(b: ScBadges) = JSONObject().apply {
        put("collectCount", b.collectCount); put("waitingComment", b.waitingComment)
        put("bulletinUnread", b.bulletinUnread); put("goldenClassChoice", b.goldenClassChoice)
        put("suggestReply", b.suggestReply); put("profileModifyAuth", b.profileModifyAuth)
        put("activityBonusPoints", b.activityBonusPoints)
        put("goldenClassRequired", b.goldenClassRequired)
    }

    private fun badgesFromJson(o: JSONObject) = ScBadges(
        collectCount = o.optInt("collectCount", 0),
        waitingComment = o.optInt("waitingComment", 0),
        bulletinUnread = o.optInt("bulletinUnread", 0),
        goldenClassChoice = o.optInt("goldenClassChoice", 0),
        suggestReply = o.optInt("suggestReply", 0),
        profileModifyAuth = o.optInt("profileModifyAuth", 0),
        activityBonusPoints = o.optBoolean("activityBonusPoints", false),
        goldenClassRequired = o.optBoolean("goldenClassRequired", false),
    )

    private fun checkInToJson(c: ScCheckIn) = JSONObject().apply {
        put("activityId", c.activityId); put("title", c.title); put("type", c.type)
        put("startTime", c.startTime); put("endTime", c.endTime); put("place", c.place)
    }

    private fun checkInFromJson(o: JSONObject) = ScCheckIn(
        activityId = o.optString("activityId", ""),
        title = o.optString("title", ""),
        type = o.optInt("type", 0),
        startTime = o.optString("startTime", ""),
        endTime = o.optString("endTime", ""),
        place = o.optString("place", ""),
    )
}
