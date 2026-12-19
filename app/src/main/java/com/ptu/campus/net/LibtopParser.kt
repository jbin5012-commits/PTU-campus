package com.ptu.campus.net

import org.json.JSONArray
import org.json.JSONObject

/**
 * 图书馆接口的纯解析层：只吃 JSON 字符串、输出上面模型，不碰网络也不依赖 Android。
 * 字段一律容错读取：后端一旦改名或返回 null，界面退化成空值而不是崩溃。
 */
object LibtopParser {
    /** 去掉字段里的 null/空串，避免 "null" 混进界面。 */
    private fun JSONObject.str(key: String): String {
        if (!has(key) || isNull(key)) return ""
        val v = opt(key) ?: return ""
        return if (v == JSONObject.NULL) "" else v.toString().trim()
    }

    private fun JSONObject.optInt2(key: String, def: Int = 0): Int =
        if (has(key) && !isNull(key)) optInt(key, def) else def

    /** "["学生"]" 这类字符串 → 列表；失败就按顿号/逗号拆。 */
    private fun parseIdentList(text: String): List<String> {
        val s = text.trim()
        if (s.isBlank()) return emptyList()
        runCatching {
            val arr = JSONArray(s)
            val out = ArrayList<String>()
            for (i in 0 until arr.length()) {
                val v = arr.optString(i, "").trim()
                if (v.isNotEmpty()) out.add(v)
            }
            return out
        }
        val cleaned = s.trimStart('[').trimEnd(']')
        return cleaned.split(Regex("[,、，/]")).map { it.trim().removeSurrounding("\"").trim() }
            .filter { it.isNotEmpty() }
    }

    /** 解析一条预约规则；id/name 缺失时仍按字段回退，保证显示。 */
    fun parseRule(obj: JSONObject?): LibRule? {
        if (obj == null) return null
        val ident = obj.str("identlimits")
        return LibRule(
            id = obj.str("id"),
            name = obj.str("name"),
            openTime = obj.str("openTime").ifBlank { "07:00:00" },
            closeTime = obj.str("closeTime").ifBlank { "21:00:00" },
            timeUnit = obj.str("timeunit").ifBlank { "2" },
            minUnit = obj.optInt2("minunit"),
            maxUnit = obj.optInt2("maxunit"),
            minParti = obj.optInt2("minparti", 1),
            maxParti = obj.optInt2("maxparti", 4),
            minSign = obj.optInt2("minSign", 1),
            identLimits = parseIdentList(ident),
            aheadOfTime = obj.optInt2("aheadOfTime"),
            lateTime = obj.optInt2("lateTime"),
            banDuration = obj.optInt2("banDuration"),
            maxReserveDays = obj.optInt2("maxReserverDateOfDay", 7),
            numWeek = obj.optInt2("numWeek"),
        )
    }

    fun parseSpace(obj: JSONObject): LibSpace {
        val ic = obj.optJSONObject("ic")
        val rules = obj.optJSONArray("reserveruleList")
            ?: ic?.optJSONArray("reserveruleList")
        return LibSpace(
            id = obj.str("id"),
            name = obj.str("icname"),
            campusCode = obj.str("campusCode"),
            needReserve = obj.optInt2("needReserve"),
            sortId = obj.optInt2("sortid"),
            summary = LibHtml.strip(obj.str("summary")),
            description = LibHtml.strip(obj.str("description")),
            rules = (rules?.let { array -> (0 until array.length()).mapNotNull { parseRule(array.optJSONObject(it)) } } ?: emptyList())
                .filterNotNull()
                .ifEmpty { listOfNotNull(parseRule(obj.optJSONObject("reserverule"))) },
        )
    }

    /** icAllList?status=1：content 是空间列表，按 sortid 排序。 */
    fun parseSpaces(json: String): List<LibSpace> {
        val root = JSONObject(json)
        val arr = root.optJSONArray("content") ?: return emptyList()
        val list = (0 until arr.length()).mapNotNull { parseSpace(arr.optJSONObject(it)) }
        return list.sortedWith(compareBy({ it.sortId }, { it.name }))
    }

    fun parseRoom(obj: JSONObject): LibRoom {
        val ic = obj.optJSONObject("ic")
        return LibRoom(
            id = obj.str("id"),
            name = obj.str("name"),
            area = obj.str("area"),
            floor = obj.str("floor"),
            information = obj.str("information"),
            description = LibHtml.strip(obj.str("description")),
            sortId = obj.optInt2("sort"),
            icId = ic?.str("id") ?: "",
            icName = ic?.str("icname") ?: "",
            campusCode = ic?.str("campusCode") ?: "",
            rules = ic?.optJSONArray("reserveruleList")
                ?.let { array -> (0 until array.length()).mapNotNull { parseRule(array.optJSONObject(it)) } }
                .orEmpty(),
        )
    }

    /** room/query：分页返回，page/totalElements 都在根对象上。 */
    fun parseRoomsPage(json: String): LibPage<LibRoom> {
        val root = JSONObject(json)
        val arr = root.optJSONArray("content") ?: return LibPage(emptyList(), 0)
        return LibPage((0 until arr.length()).mapNotNull { parseRoom(arr.optJSONObject(it)) }, root.optInt2("totalElements", arr.length()))
    }

    fun parseReserve(obj: JSONObject): LibReserve {
        return LibReserve(
            id = obj.str("id"),
            roomName = obj.str("roomName"),
            startDate = obj.str("startDate"),
            endDate = obj.str("endDate"),
            createTime = obj.str("createTime"),
            statusId = obj.str("handlingStatusId"),
            openPass = obj.str("openPass"),
            minParti = obj.optInt2("minparti"),
            maxParti = obj.optInt2("maxparti"),
            numberCurrent = obj.optInt2("numberCurrent"),
            raw = obj,
        )
    }

    /** my/reserve/list：content 是分页列表，含 totalElements。 */
    fun parseReservesPage(json: String): LibPage<LibReserve> {
        val root = JSONObject(json)
        val arr = root.optJSONArray("content") ?: return LibPage(emptyList(), 0)
        return LibPage((0 until arr.length()).mapNotNull { parseReserve(arr.optJSONObject(it)) }, root.optInt2("totalElements", arr.length()))
    }

    /** findAllByTimeRange 的返回就是数组（也可能被包成 content），按数组处理。 */
    fun parseBusySlots(json: String): List<LibBusySlot> {
        val arr = runCatching { JSONArray(json) }.getOrNull()
            ?: runCatching { JSONObject(json).optJSONArray("content") }.getOrNull()
            ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val item = arr.optJSONObject(i) ?: return@mapNotNull null
            LibBusySlot(item.str("id"), item.str("startDate"), item.str("endDate"))
        }.filter { it.startDate.isNotEmpty() }
    }

    /** dictDetail：content 是 [{value,label}]，转成 value→label。 */
    fun parseDict(json: String): Map<String, String> {
        val root = JSONObject(json)
        val arr = root.optJSONArray("content") ?: return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val v = item.str("value")
            if (v.isNotEmpty()) map[v] = item.str("label")
        }
        return map
    }

    /** auth/info / login 的 user 对象 → LibUser。 */
    fun parseUser(obj: JSONObject?): LibUser {
        if (obj == null) return LibUser(id = "")
        return LibUser(
            id = obj.str("id"),
            name = obj.str("name").ifBlank { obj.str("nickName") },
            username = obj.str("username"),
            cardNo = obj.str("cardNo"),
            deptName = obj.optJSONObject("dept")?.str("name") ?: "",
            identCode = obj.str("identCode"),
            violationsCount = obj.optInt2("violationsCount"),
            isBlacklist = obj.str("isBlacklist") == "1",
        )
    }

    /**
     * 统一认证返回的整份会话（login/code 与 auth/info 共用结构）：
     * {accessToken, token, user:{dataScopes,permissions,roles,user:{…}}}。
     * 没有 token 时回退到传入的已有 token；都拿不到返回 null。
     */
    fun parseAuth(json: String, fallbackToken: String = ""): LibSession? {
        val root = JSONObject(json)
        // login/code 是 {token, user:{…, user:{…}}}；auth/info 是 {permissions, user:{id,name,…}}，两种都要吃。
        val scope = root.optJSONObject("user") ?: return null
        val userObj = scope.optJSONObject("user") ?: scope
        val user = parseUser(userObj)
        if (user.id.isBlank() && user.username.isBlank()) return null
        val token = root.str("token").ifBlank { fallbackToken }
        if (token.isBlank()) return null
        val permissions = (root.optJSONArray("permissions") ?: scope.optJSONArray("permissions"))
            ?.let { (0 until it.length()).map { i -> it.optString(i, "").trim() }.filter { it.isNotEmpty() } }
            .orEmpty()
        return LibSession(token = token, user = user, permissions = permissions)
    }

    /** 仅解析会话中不需要的权限项，用于界面上提示「需要哪些权限」时展示。 */
    fun parsePermissions(json: String): List<String> =
        parseAuth(json)?.permissions ?: emptyList()
}

/** 把后端返回的 HTML 片段压成纯文本，避免 <p>、<span style> 这类标签直接显示。 */
object LibHtml {
    private val TAG = Regex("<[^>]*>")
    private val BLANK = Regex("[\\s\\u3000]+")

    fun strip(html: String): String {
        val s = html.trim()
        if (s.isEmpty()) return ""
        var out = TAG.replace(s, " ")
        out = out.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&")
        return BLANK.replace(out, " ").trim()
    }
}