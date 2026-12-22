package com.ptu.campus.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * [ZyhData] 的 JSON 往返，挂在 AppData 快照里（键 `zyh`）。
 *
 * 口径同 [SecondClassCodec]：逐字段 `opt*`，缺字段用默认值，
 * 一条坏记录不会让整份快照读不出来。
 */
object ZyhCodec {

    fun toJson(d: ZyhData): JSONObject = JSONObject().apply {
        put("synced", d.synced)
        put("updatedAt", d.updatedAt)
        put("error", d.error)
        d.sessionValid?.let { put("sessionValid", it) }
        put("profile", profileToJson(d.profile))
        put("summary", summaryToJson(d.summary))
        put("nav", JSONArray().apply { d.nav.forEach { put(navToJson(it)) } })
        put("history", rowsToJson(d.history))
        put("historyTotal", d.historyTotal)
        put("activity", rowsToJson(d.activity))
        put("year", d.year)
        put("hasMore", d.hasMore)
    }

    fun fromJson(o: JSONObject): ZyhData = ZyhData(
        synced = o.optBoolean("synced", false),
        updatedAt = o.optLong("updatedAt", 0L),
        error = o.optString("error", ""),
        sessionValid = if (o.has("sessionValid") && !o.isNull("sessionValid")) o.optBoolean("sessionValid") else null,
        profile = o.optJSONObject("profile")?.let { profileFromJson(it) } ?: ZyhProfile(),
        summary = o.optJSONObject("summary")?.let { summaryFromJson(it) } ?: ZyhSummary(),
        nav = o.optJSONArray("nav")?.let { a ->
            (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { navFromJson(it) } }
        } ?: emptyList(),
        history = o.optJSONArray("history")?.let { rowsFromJson(it) } ?: emptyList(),
        historyTotal = o.optInt("historyTotal", 0),
        activity = o.optJSONArray("activity")?.let { rowsFromJson(it) } ?: emptyList(),
        year = o.optInt("year", 0),
        hasMore = o.optBoolean("hasMore", false),
    )

    private fun profileToJson(p: ZyhProfile) = JSONObject().apply {
        put("zyzid", p.zyzid)
        put("realName", p.realName)
        put("username", p.username)
        put("nickname", p.nickname)
        put("mobile", p.mobile)
        put("sex", p.sex)
        put("birthday", p.birthday)
        put("provinceName", p.provinceName)
        put("cityName", p.cityName)
        put("countyName", p.countyName)
        put("vcode", p.vcode)
        put("createTime", p.createTime)
        put("avatar", p.avatar)
        put("description", p.description)
        put("starLevel", p.starLevel)
    }

    private fun profileFromJson(o: JSONObject) = ZyhProfile(
        zyzid = o.optString("zyzid", ""),
        realName = o.optString("realName", ""),
        username = o.optString("username", ""),
        nickname = o.optString("nickname", ""),
        mobile = o.optString("mobile", ""),
        sex = o.optString("sex", ""),
        birthday = o.optString("birthday", ""),
        provinceName = o.optString("provinceName", ""),
        cityName = o.optString("cityName", ""),
        countyName = o.optString("countyName", ""),
        vcode = o.optString("vcode", ""),
        createTime = o.optLong("createTime", 0L),
        avatar = o.optString("avatar", ""),
        description = o.optString("description", ""),
        starLevel = o.optInt("starLevel", 0),
    )

    private fun summaryToJson(s: ZyhSummary) = JSONObject().apply {
        put("total", s.total)
        put("system", s.system)
        put("history", s.history)
        put("train", s.train)
        put("points", s.points)
        put("ranking", s.ranking)
    }

    private fun summaryFromJson(o: JSONObject) = ZyhSummary(
        total = o.optDouble("total", 0.0),
        system = o.optDouble("system", 0.0),
        history = o.optDouble("history", 0.0),
        train = o.optDouble("train", 0.0),
        points = o.optDouble("points", 0.0),
        ranking = o.optString("ranking", ""),
    )

    private fun navToJson(n: ZyhNavItem) = JSONObject().apply {
        put("name", n.name)
        put("value", n.value)
        put("url", n.url)
    }

    private fun navFromJson(o: JSONObject) = ZyhNavItem(
        name = o.optString("name", ""),
        value = o.optString("value", ""),
        url = o.optString("url", ""),
    )

    private fun rowsToJson(rows: List<ZyhHoursRow>) = JSONArray().apply {
        rows.forEach { r ->
            put(JSONObject().apply {
                put("id", r.id)
                put("title", r.title)
                put("deptName", r.deptName)
                put("deptId", r.deptId)
                put("hours", r.hours)
                put("createTime", r.createTime)
                put("createUser", r.createUser)
                put("type", r.type)
                put("volunteerName", r.volunteerName)
            })
        }
    }

    private fun rowsFromJson(a: JSONArray): List<ZyhHoursRow> =
        (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)?.let {
                ZyhHoursRow(
                    id = it.optString("id", ""),
                    title = it.optString("title", ""),
                    deptName = it.optString("deptName", ""),
                    deptId = it.optString("deptId", ""),
                    hours = it.optDouble("hours", 0.0),
                    createTime = it.optLong("createTime", 0L),
                    createUser = it.optString("createUser", ""),
                    type = it.optInt("type", 0),
                    volunteerName = it.optString("volunteerName", ""),
                )
            }
        }
}
