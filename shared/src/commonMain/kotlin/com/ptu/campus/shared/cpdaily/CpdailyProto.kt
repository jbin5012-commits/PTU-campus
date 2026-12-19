package com.ptu.campus.shared.cpdaily

import com.ptu.campus.shared.MiniJson
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.round

/**
 * 今日校园（Cpdaily）协议层：纯逻辑、无平台依赖，Android / iOS 共用。
 *
 * 这里只放"能写成字符串的东西"：解析响应、拼 JSON 报文、拼表单、Cookie 合并、
 * 围栏抖动、时段判断、失败归类。真正的密码学原语（AES-CBC / DES-CBC）在两端各自
 * 用系统 API 实现，参数（key / IV / 模式 / 填充）通过本文件的常量导出，避免两边
 * 各写一份字面量后悄悄漂移。
 *
 * 对应 Android 实现：cpdaily/CpdailyProtocol.kt、CpdailyCrypto.kt、CpdailyClient.kt、
 * CpdailySmsLogin.kt、CpdailySchedule.kt。
 */
object CpdailyProto {

    // ────────────────────────────── 密码学参数（与 Android 逐字节一致） ──────────────────────────────

    /** 签到 bodyString 的 AES-128 key（UTF-8，16 字节）。 */
    val attAesKeyText: String = "hru89rwr87Nthifa"

    /** cpdaily 账号体系（短信登录）的 AES-128 key（UTF-8，16 字节），即 ckey_cpdaily。 */
    val smsAesKeyText: String = "fafUY9659kyengTR"

    /** 两个 AES 流程共用的 16 字节固定 IV：01 02 … 09 01 … 07。 */
    val attAesIvHex: String = "01020304050607080901020304050607"

    /** 请求头 Cpdaily-Extension 的 DES key（8 字节）。 */
    val attDesKeyText: String = "b3L26XNL"

    /** 请求头 CpdailyInfo 的 DES key（8 字节）。 */
    val cpdInfoDesKeyText: String = "ST83=@XV"

    /** 短信登录 sessiontoken 请求头的 DES key（8 字节）。 */
    val smsDesKeyText: String = "XCE927=="

    /** 所有 DES 流程共用的 8 字节 IV：01 … 08。 */
    val desIvHex: String = "0102030405060708"

    /** 与 Android CpdailyCrypto 同一套字面量，供两端自检。 */
    fun attAesKeyHex(): String = hexOf(attAesKeyText)

    fun smsAesKeyHex(): String = hexOf(smsAesKeyText)

    fun attDesKeyHex(): String = hexOf(attDesKeyText)

    fun cpdInfoDesKeyHex(): String = hexOf(cpdInfoDesKeyText)

    fun smsDesKeyHex(): String = hexOf(smsDesKeyText)

    private fun hexOf(text: String): String {
        val digits = "0123456789abcdef"
        val sb = StringBuilder(text.length * 2)
        for (c in text.encodeToByteArray()) {
            val v = c.toInt() and 0xFF
            sb.append(digits[v ushr 4])
            sb.append(digits[v and 0x0F])
        }
        return sb.toString()
    }

    // ────────────────────────────── 协议常量 ──────────────────────────────

    /** App 9.9.28 抓包得到的游客态 sessiontoken（发验证码 / 首次登录用）。 */
    val guestSessionToken: String = "szFn6zAbjjU="

    val appVersion: String = "9.9.28"

    val systemName: String = "android"

    val systemVersion: String = "13"

    val campusModel: String = "PHK110"

    val campusUserAgent: String =
        "Mozilla/5.0 (Linux; Android 13; PHK110 Build/SKQ1.221012.001; wv) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Version/4.0 Chrome/103.0.5060.129 Mobile Safari/537.36 " +
            "cpdaily/9.9.28 wisedu/9.9.28"

    /** 登录态失效码（网关 / 会话错误码）。 */
    val cookieBadCodes: List<String> = listOf(
        "2210070006", "5", "2210030001", "2210020001", "2210030014", "-1",
    )

    /** 风控关键字：命中即累计，两次后冷却 30 分钟。 */
    val riskMarkers: List<String> = listOf("环境异常", "环境不安全", "风险", "异常环境", "作弊", "拦截")

    /** 失败分类 → 退避分钟数。 */
    fun backoffMinutes(kind: String): Int = when (kind) {
        "network" -> 5
        "not_in_window" -> 15
        "task_gone" -> 60
        "risk" -> 120
        "device" -> 120
        "ticket" -> 240
        else -> 40
    }

    // ────────────────────────────── 字符串 / 数值工具 ──────────────────────────────

    private val HEX_DIGITS = "0123456789abcdef"

    private fun quote(text: String): String {
        val sb = StringBuilder(text.length + 2)
        sb.append('"')
        for (c in text) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> {
                    if (c < ' ') {
                        val v = c.code
                        sb.append("\\u")
                        sb.append(HEX_DIGITS[(v shr 12) and 0xF])
                        sb.append(HEX_DIGITS[(v shr 8) and 0xF])
                        sb.append(HEX_DIGITS[(v shr 4) and 0xF])
                        sb.append(HEX_DIGITS[v and 0xF])
                    } else {
                        sb.append(c)
                    }
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    /**
     * 与 org.json 的 Double 输出对齐：整数值不带 ".0"（Android 提交体里
     * isMalposition 写成 0，而不是 0.0）。
     */
    private fun numberText(value: Double): String {
        if (value.isNaN() || value.isInfinite()) return "0"
        if (value == 0.0) return "0"
        if (value == round(value) && abs(value) < 1e15) return value.toLong().toString()
        return value.toString()
    }

    private fun fieldStr(key: String, value: String): String = quote(key) + ":" + quote(value)

    private fun fieldNum(key: String, value: Double): String = quote(key) + ":" + numberText(value)

    private fun fieldBool(key: String, value: Boolean): String = quote(key) + ":" + if (value) "true" else "false"

    private fun obj(vararg fields: String): String = "{" + fields.joinToString(",") + "}"

    /** 定点 6 位小数，等价于 `String.format(Locale.US, "%.6f", v)`（common 里没有 format）。 */
    fun formatFixed6(value: Double): String {
        if (value.isNaN() || value.isInfinite()) return "0.000000"
        val negative = value < 0.0
        val scaled = round(abs(value) * 1000000.0).toLong()
        val whole = scaled / 1000000L
        val frac = (scaled % 1000000L).toString().padStart(6, '0')
        val sign = if (negative && scaled != 0L) "-" else ""
        return sign + whole.toString() + "." + frac
    }

    private fun round6(value: Double): Double = round(value * 1000000.0) / 1000000.0

    // ────────────────────────────── JSON 读取 ──────────────────────────────

    private fun parseRoot(text: String): Any? = runCatching { MiniJson.parse(text) }.getOrNull()

    private fun asMap(value: Any?): Map<*, *>? = value as? Map<*, *>

    private fun asList(value: Any?): List<*>? = value as? List<*>

    /** 依次取第一个非空字符串字段（Android CpdailyProtocol.firstString 的等价物）。 */
    fun firstStringOf(json: String, keys: List<String>): String {
        val map = asMap(parseRoot(json)) ?: return ""
        return firstString(map, keys)
    }

    private fun firstString(map: Map<*, *>?, keys: List<String>): String {
        if (map == null) return ""
        for (key in keys) {
            if (!map.containsKey(key)) continue
            val v = map[key] ?: continue
            val s = when (v) {
                is String -> v
                is Double -> if (v == round(v) && abs(v) < 1e15) v.toLong().toString() else v.toString()
                is Boolean -> v.toString()
                is Map<*, *>, is List<*> -> continue
                else -> v.toString()
            }
            if (s.isNotEmpty() && s != "null") return s
        }
        return ""
    }

    private fun truthy(value: Any?): Boolean = when (value) {
        null -> false
        is Boolean -> value
        is String -> value.isNotEmpty()
        is Double -> value != 0.0
        else -> true
    }

    private fun walkFind(node: Any?, key: String, acc: MutableList<Map<*, *>>) {
        when (node) {
            is Map<*, *> -> {
                if (node.containsKey(key) && truthy(node[key])) acc.add(node)
                for (v in node.values) walkFind(v, key, acc)
            }
            is List<*> -> for (v in node) walkFind(v, key, acc)
            else -> Unit
        }
    }

    // ────────────────────────────── 任务列表 ──────────────────────────────

    private val BUCKET_KEYS = listOf("unSignedTasks", "codeRcvdTasks", "unsignedTasks", "tasks", "records")

    private fun addTask(
        out: MutableMap<String, CpdailyTaskNode>,
        node: Map<*, *>,
        bucket: String,
    ) {
        val wid = firstString(node, listOf("signInstanceWid", "instanceWid"))
        if (wid.isEmpty()) return
        val signWid = firstString(node, listOf("signWid", "signWids", "instanceSignWid"))
        val key = wid + "|" + signWid
        if (out.containsKey(key)) return
        out[key] = CpdailyTaskNode(
            wid = wid,
            signWid = signWid,
            taskName = firstString(node, listOf("taskName", "signTaskName", "name")),
            bucket = bucket,
        )
    }

    /**
     * 从 getStuAttendacesInOneDay 抽取任务。
     * 优先认 buckets（有桶但为空 = 今天确实没任务）；结构不认识时递归找 signInstanceWid。
     */
    fun parseTasks(responseJson: String): List<CpdailyTaskNode> {
        val root = parseRoot(responseJson) ?: return emptyList()
        val rootMap = asMap(root) ?: return emptyList()
        val out = LinkedHashMap<String, CpdailyTaskNode>()
        val datas = asMap(rootMap["datas"])
        var bucketsFound = false
        if (datas != null) {
            for (bucket in BUCKET_KEYS) {
                if (!datas.containsKey(bucket)) continue
                bucketsFound = true
                val arr = asList(datas[bucket]) ?: continue
                for (node in arr) {
                    val map = asMap(node) ?: continue
                    addTask(out, map, bucket)
                }
            }
        }
        if (bucketsFound) return out.values.toList()

        val hits = ArrayList<Map<*, *>>()
        walkFind(root, "signInstanceWid", hits)
        for (map in hits) addTask(out, map, "")
        if (out.isEmpty()) {
            hits.clear()
            walkFind(root, "instanceWid", hits)
            for (map in hits) addTask(out, map, "")
        }
        return out.values.toList()
    }

    /** 详情响应里是否已签到（signStatus 非 0/空，或 signTime 非空）。 */
    fun isSignedDetail(datas: Map<*, *>?): Boolean {
        if (datas == null) return false
        val status = datas["signStatus"]
        if (status != null) {
            val text = status.toString().trim()
            if (text != "0" && text != "" && text != "null" && text != "None") return true
        }
        return firstString(datas, listOf("signTime")).isNotBlank()
    }

    /**
     * 解析 detailSignInstance。code 非 "0" 时前端应把 message 直接报给用户。
     * 返回 null 表示响应不是 JSON 对象。
     */
    fun parseDetail(responseJson: String): CpdailyTaskDetail? {
        val rootMap = asMap(parseRoot(responseJson)) ?: return null
        val datas = asMap(rootMap["datas"])
        val place = placeOf(datas)
        return CpdailyTaskDetail(
            code = firstString(rootMap, listOf("code")),
            message = firstString(rootMap, listOf("message", "msg")),
            taskName = firstString(datas, listOf("taskName", "signTaskName")),
            signStatus = firstString(datas, listOf("signStatus", "signStatusName")),
            begin = firstString(datas, listOf("singleTaskBeginTime", "taskBeginTime", "beginTime")),
            end = firstString(datas, listOf("singleTaskEndTime", "taskEndTime", "endTime")),
            isPhoto = isPhotoRequired(datas),
            place = place,
            signed = isSignedDetail(datas),
            instanceWid = firstString(datas, listOf("signInstanceWid", "instanceWid")),
            placeLon = placeFieldOf(datas, listOf("placeLongitude", "longitude", "lon")),
            placeLat = placeFieldOf(datas, listOf("placeLatitude", "latitude", "lat")),
            placeRadius = placeRadiusOf(datas),
        )
    }

    /** 打卡点经度：先看顶层，再看 signPlaceSelected[0]。 */
    private fun placeFieldOf(datas: Map<*, *>?, keys: List<String>): String {
        val top = firstString(datas, keys)
        if (top.isNotBlank()) return top
        val places = asList(datas?.get("signPlaceSelected")) ?: return ""
        val first = asMap(places.firstOrNull()) ?: return ""
        return firstString(first, keys)
    }

    /** 打卡点半径（米）：兼容 range / radius / placeRadius / signRadius。 */
    private fun placeRadiusOf(datas: Map<*, *>?): Double {
        val top = numberOf(datas, listOf("range", "radius", "placeRadius", "signRadius"))
        if (top > 0.0) return top
        val places = asList(datas?.get("signPlaceSelected")) ?: return 0.0
        val first = asMap(places.firstOrNull()) ?: return 0.0
        return numberOf(first, listOf("range", "radius", "placeRadius", "signRadius"))
    }

    private fun numberOf(map: Map<*, *>?, keys: List<String>): Double {
        if (map == null) return 0.0
        for (key in keys) {
            val v = map[key] ?: continue
            when (v) {
                is Double -> return v
                is String -> v.trim().toDoubleOrNull()?.let { return it }
                else -> Unit
            }
        }
        return 0.0
    }

    private fun placeOf(datas: Map<*, *>?): String {
        val places = asList(datas?.get("signPlaceSelected")) ?: return ""
        val first = asMap(places.firstOrNull()) ?: return ""
        val address = firstString(first, listOf("address", "placeAddress"))
        return if (address.isNotBlank()) address else firstString(first, listOf("placeName"))
    }

    /** isPhoto 兼容 true / 1 / "1" / "true"。 */
    fun isPhotoRequired(datas: Map<*, *>?): Boolean {
        val raw = datas?.get("isPhoto") ?: return false
        return when (raw) {
            is Boolean -> raw
            is Double -> raw.toInt() == 1
            is String -> raw.trim().lowercase() == "1" || raw.trim().lowercase() == "true"
            else -> false
        }
    }

    /** 登录态是否失效：命中失效码。 */
    fun isCookieBadCode(code: String): Boolean = cookieBadCodes.contains(code.trim())

    /** 失败分类，与 Android CpdailyProtocol.classify 同序。 */
    fun classify(message: String): String {
        val lower = message.lowercase()
        if (riskMarkers.any { it in message }) return "risk"
        if ("设备" in message || "device" in lower || "授权" in message || "更换手机" in message) return "device"
        if ("验证" in message || "ticket" in lower) return "ticket"
        if ("网络" in message || "timeout" in lower || "timed out" in lower || "urlerror" in lower) return "network"
        if ("2210010000" in message || "签到信息" in message) return "unknown"
        if ("未开始" in message || ("不在" in message && "窗口" in message)) return "not_in_window"
        return "unknown"
    }

    // ────────────────────────────── Cookie ──────────────────────────────

    private val CALLER_WID_RE = Regex("""ST-iap[:=]\s*(\d{5,})""")
    private val COOKIE_NAME_RE = Regex("""^[!#$%&'*+\-.^_`|~0-9A-Za-z]+$""")
    private val COOKIE_ATTRIBUTES = listOf(
        "expires", "path", "domain", "max-age", "secure", "httponly", "samesite", "version", "comment",
    )

    fun cleanCookie(raw: String): String {
        var c = raw.trim()
        if (c.startsWith("cookie:", ignoreCase = true)) c = c.substring(7).trim()
        return c.replace("\r", "").replace("\n", " ").trim()
    }

    /** 取 Cookie 头里某个名字的值；没有返回空串。 */
    fun cookieValue(cookie: String, name: String): String {
        for (part in cookie.split(';')) {
            val piece = part.trim()
            val eq = piece.indexOf('=')
            if (eq <= 0) continue
            if (piece.substring(0, eq).trim() == name) return piece.substring(eq + 1).trim()
        }
        return ""
    }

    /** MOD_AUTH_CAS=<wid>:ST:<uuid>:<ts> → wid。 */
    fun callerWid(cookie: String): String {
        val match = CALLER_WID_RE.find(cookie) ?: return ""
        return match.groupValues.getOrNull(1).orEmpty()
    }

    /**
     * 把 Set-Cookie 合并进 Cookie 头（同名替换、新的追加到末尾、顺序稳定）。
     * 只取 "name=value"，忽略 Path/Expires 等属性，也不吃 Expires 里的逗号。
     */
    fun mergeCookieHeader(existing: String, setCookieValues: List<String>): String {
        var cookie = existing
        for (raw in setCookieValues) {
            val first = raw.substringBefore(';').trim()
            val eq = first.indexOf('=')
            if (eq <= 0) continue
            val name = first.substring(0, eq).trim()
            val value = first.substring(eq + 1).trim()
            if (name.isEmpty() || !COOKIE_NAME_RE.matches(name)) continue
            if (COOKIE_ATTRIBUTES.contains(name.lowercase())) continue
            val parts = cookie.split(';').map { it.trim() }.filter { it.isNotEmpty() }
            val kept = parts.filter { it.substringBefore('=').trim() != name }.toMutableList()
            kept.add(name + "=" + value)
            cookie = kept.joinToString("; ")
        }
        return cookie
    }

    /** 账号脱敏，只用于展示：只留字母 / 数字 / 下划线，最多 32 字符。 */
    fun safeAccount(username: String): String {
        val sb = StringBuilder(username.length)
        for (c in username) {
            if (c.isLetterOrDigit() || c == '_') sb.append(c)
            if (sb.length >= 32) break
        }
        return sb.toString()
    }

    // ────────────────────────────── 围栏 / 抖动 ──────────────────────────────

    private class Lcg(seed: Int) {
        private var state: Long = seed.toLong() * 6364136223846793005L + 1442695040888963407L

        fun nextDouble(): Double {
            state = state * 6364136223846793005L + 1442695040888963407L
            return (state ushr 11).toDouble() / 9007199254740992.0
        }
    }

    /**
     * 围栏中心附近随机抖动（半径限制在 radius*0.6 内），结果四舍五入到 6 位小数。
     * seed 固定时结果可复现，便于单测。
     */
    fun jitter(
        lon: Double,
        lat: Double,
        meters: Double,
        radiusMeters: Double,
        seed: Int,
    ): CpdailyLocationPlan {
        if (meters <= 0.0) return CpdailyLocationPlan(round6(lon), round6(lat), "", 0.0, "")
        val span = if (radiusMeters > 0.0) minOf(meters, radiusMeters * 0.6) else meters
        if (span <= 0.0) return CpdailyLocationPlan(round6(lon), round6(lat), "", radiusMeters, "")
        val rnd = Lcg(seed)
        val dy = (rnd.nextDouble() * 2.0 - 1.0) * span
        val dx = (rnd.nextDouble() * 2.0 - 1.0) * span
        val cosLat = maxOf(0.1, abs(cos(lat * 3.14159265358979323846 / 180.0)))
        val dLat = dy / 111320.0
        val dLon = dx / (111320.0 * cosLat)
        return CpdailyLocationPlan(round6(lon + dLon), round6(lat + dLat), "", radiusMeters, "")
    }

    /**
     * 优先任务围栏中心（signPlaceSelected[0]），其次配置里的默认位置。
     * 与 Android CpdailyProtocol.pickLocation 同序；返回 null = 无可用坐标。
     */
    fun planLocation(
        placeLon: String,
        placeLat: String,
        placeAddress: String,
        placeRadius: Double,
        jitterMeters: Double,
        defaultLng: Double,
        defaultLat: Double,
        defaultAddress: String,
        seed: Int,
    ): CpdailyLocationPlan? {
        val lon = placeLon.toDoubleOrNull()
        val lat = placeLat.toDoubleOrNull()
        if (lon != null && lat != null && placeLon.isNotBlank() && placeLat.isNotBlank()) {
            val radius = if (placeRadius > 0.0) placeRadius else 500.0
            val jittered = jitter(lon, lat, jitterMeters, radius, seed)
            return CpdailyLocationPlan(jittered.longitude, jittered.latitude, placeAddress, radius, "signPlaceSelected")
        }
        if (defaultLng != 0.0 && defaultLat != 0.0) {
            return CpdailyLocationPlan(round6(defaultLng), round6(defaultLat), defaultAddress, 0.0, "default_location")
        }
        return null
    }

    // ────────────────────────────── 提交报文 ──────────────────────────────

    /**
     * first_v4 的 bodyString 明文（加密前）。
     * 字段与顺序对齐 Android CpdailyClient.buildSubmitPayload。
     */
    fun submitFormJson(
        longitude: Double,
        latitude: Double,
        position: String,
        photoUrl: String,
        instanceWid: String,
    ): String = obj(
        fieldNum("longitude", longitude),
        fieldNum("latitude", latitude),
        fieldNum("isMalposition", 0.0),
        fieldStr("abnormalReason", ""),
        fieldStr("signPhotoUrl", photoUrl),
        fieldStr("position", position),
        fieldStr("ticket", ""),
        fieldBool("uaIsCpadaily", true),
        fieldStr("signInstanceWid", instanceWid),
    )

    /** 提交请求里 CpdailyInfo / Cpdaily-Extension 两个头共用这段明文。 */
    fun deviceInfoJson(
        model: String,
        deviceId: String,
        userId: String,
        lon: Double,
        lat: Double,
        appVersion: String,
        systemVersion: String,
    ): String = obj(
        fieldStr("systemName", systemName),
        fieldStr("systemVersion", systemVersion),
        fieldStr("model", model),
        fieldStr("deviceId", deviceId),
        fieldStr("appVersion", appVersion),
        fieldNum("lon", lon),
        fieldNum("lat", lat),
        fieldStr("userId", userId),
    )

    /**
     * submitSign 的外层 payload。bodyString 必须是已加密的 Base64 文本。
     */
    fun submitPayloadJson(
        model: String,
        deviceId: String,
        userId: String,
        lon: Double,
        lat: Double,
        appVersion: String,
        systemVersion: String,
        bodyStringCipher: String,
    ): String = obj(
        fieldStr("systemName", systemName),
        fieldStr("systemVersion", systemVersion),
        fieldStr("model", model),
        fieldStr("deviceId", deviceId),
        fieldStr("appVersion", appVersion),
        fieldNum("lon", lon),
        fieldNum("lat", lat),
        fieldStr("userId", userId),
        fieldStr("bodyString", bodyStringCipher),
        fieldStr("version", "first_v4"),
        fieldStr("calVersion", "firstv"),
    )

    /** 短信登录的 CpdailyInfo 明文（cpdailyVersion、0 坐标、空 userId，与 App 一致）。 */
    fun cpdailyInfoJson(model: String, deviceId: String, appVersion: String): String = obj(
        fieldStr("systemName", systemName),
        fieldStr("systemVersion", systemVersion),
        fieldStr("model", model),
        fieldStr("deviceId", deviceId),
        fieldStr("appVersion", appVersion),
        fieldStr("cpdailyVersion", appVersion),
        fieldNum("lon", 0.0),
        fieldNum("lat", 0.0),
        fieldStr("userId", ""),
    )

    /** first_v4 外层信封 {a: 密文, b: "first_v4"}。 */
    fun envelopeJson(cipherText: String): String = obj(
        fieldStr("a", cipherText),
        fieldStr("b", "first_v4"),
    )

    /** 短信登录表单明文：{c: 手机号, d: 验证码, e: "CPDAILY", f: "86"}。 */
    fun smsLoginFormJson(phone: String, code: String): String = obj(
        fieldStr("c", phone),
        fieldStr("d", code),
        fieldStr("e", "CPDAILY"),
        fieldStr("f", "86"),
    )

    // ────────────────────────────── 表单 / URL 编码 ──────────────────────────────

    private val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_.~*"

    private fun encodeChecked(value: String, spaceAsPlus: Boolean): String {
        val sb = StringBuilder(value.length * 3)
        for (byte in value.encodeToByteArray()) {
            val v = byte.toInt() and 0xFF
            val c = v.toChar()
            if (v < 0x80 && UNRESERVED.indexOf(c) >= 0) {
                sb.append(c)
            } else if (c == ' ' && spaceAsPlus) {
                sb.append('+')
            } else {
                sb.append('%')
                sb.append(HEX_DIGITS[(v shr 4) and 0xF].uppercaseChar())
                sb.append(HEX_DIGITS[v and 0xF].uppercaseChar())
            }
        }
        return sb.toString()
    }

    /** application/x-www-form-urlencoded（空格 → "+"），对齐 OkHttp FormBody。 */
    fun formEncode(value: String): String = encodeChecked(value, true)

    /** 查询串参数（空格 → "%20"），对齐 OkHttp HttpUrl 查询参数。 */
    fun queryEncode(value: String): String = encodeChecked(value, false)

    /** IAP doLogin 的表单体；字段与顺序对齐 Android CpdailyLogin.postLogin。 */
    fun loginFormBody(
        username: String,
        password: String,
        lt: String,
        captcha: String,
    ): String = listOf(
        "username" to username,
        "password" to password,
        "lt" to lt,
        "captcha" to captcha,
        "dllt" to "",
        "mobile" to "",
        "rememberMe" to "false",
    ).joinToString("&") { formEncode(it.first) + "=" + formEncode(it.second) }

    // ────────────────────────────── 响应判定 ──────────────────────────────

    /** previewAttachment 响应里第一个 http(s) 链接。 */
    fun extractUrl(responseJson: String): String {
        val root = parseRoot(responseJson) ?: return ""
        return hop(root, 0)
    }

    private val URL_PREFERRED_KEYS = listOf("datas", "data", "url", "previewUrl", "fileUrl", "attachUrl", "result")

    private fun hop(node: Any?, depth: Int): String {
        if (depth > 6 || node == null) return ""
        if (node is String) return if (node.startsWith("http") && ' ' !in node) node else ""
        if (node is Map<*, *>) {
            for (key in URL_PREFERRED_KEYS) {
                if (node.containsKey(key)) {
                    val got = hop(node[key], depth + 1)
                    if (got.isNotEmpty()) return got
                }
            }
            for (v in node.values) {
                val got = hop(v, depth + 1)
                if (got.isNotEmpty()) return got
            }
            return ""
        }
        if (node is List<*>) {
            for (v in node) {
                val got = hop(v, depth + 1)
                if (got.isNotEmpty()) return got
            }
        }
        return ""
    }

    /**
     * submitSign 的成功判定：外层 code == "0" 且（没有 datas 或 datas.code == "0"）。
     * rawBody 不是 JSON 时按失败处理，message 取前 300 字。
     */
    fun submitVerdict(rawBody: String): CpdailySubmitVerdict {
        val rootMap = asMap(parseRoot(rawBody))
            ?: return CpdailySubmitVerdict(false, rawBody.take(300))
        val outerCode = firstString(rootMap, listOf("code"))
        val inner = asMap(rootMap["datas"])
        val innerCode = firstString(inner, listOf("code"))
        val outerMsg = firstString(rootMap, listOf("message", "msg"))
        val innerMsg = firstString(inner, listOf("message", "msg"))
        val ok = outerCode == "0" && (inner == null || innerCode == "0")
        val message = when {
            ok -> innerMsg.ifBlank { outerMsg.ifBlank { "提交成功" } }
            innerMsg.isNotEmpty() -> innerMsg
            outerMsg.isNotEmpty() -> outerMsg
            else -> rawBody.take(300)
        }
        return CpdailySubmitVerdict(ok, message)
    }

    /** 短信接口的统一信封（messageCode / mobileLogin / validation 共用 errCode + data）。 */
    fun parseSmsEnvelope(rawBody: String): CpdailySmsEnvelope {
        val rootMap = asMap(parseRoot(rawBody)) ?: return CpdailySmsEnvelope("", "", "", "", 0, "")
        val data = asMap(rootMap["data"])
        val sealed = rootMap["data"] as? String
        val countdown = intOf(data, "countdown")
        return CpdailySmsEnvelope(
            errCode = firstString(rootMap, listOf("errCode")),
            errMsg = firstString(rootMap, listOf("errMsg", "errMsgText")),
            dataStatus = firstString(data, listOf("status")),
            tipMsg = firstString(data, listOf("tipMsg")),
            countdown = countdown,
            sealedData = sealed.orEmpty(),
        )
    }

    /** validation 响应里 data 对象的会话字段（没有则为空串）。 */
    fun parseSessionFields(rawBody: String): CpdailySmsSessionData {
        val rootMap = asMap(parseRoot(rawBody)) ?: return CpdailySmsSessionData("", "", "", "", "")
        val data = asMap(rootMap["data"])
        return CpdailySmsSessionData(
            sessionToken = firstString(data, listOf("sessionToken", "sessiontoken")),
            tgc = firstString(data, listOf("tgc")),
            name = firstString(data, listOf("name")),
            tenantName = firstString(data, listOf("tenantName")),
            deviceStatus = firstString(data, listOf("deviceStatus")),
        )
    }

    /** 解密后的 login data（AES 明文）→ 会话字段。 */
    fun parseSmsLoginData(decryptedJson: String): CpdailySmsSessionData {
        val map = asMap(parseRoot(decryptedJson)) ?: return CpdailySmsSessionData("", "", "", "", "")
        return CpdailySmsSessionData(
            sessionToken = firstString(map, listOf("sessionToken", "sessiontoken")),
            tgc = firstString(map, listOf("tgc")),
            name = firstString(map, listOf("name")),
            tenantName = firstString(map, listOf("tenantName")),
            deviceStatus = firstString(map, listOf("deviceStatus")),
        )
    }

    /** 数字字段兼容 1 / 1.0 / "1"。 */
    private fun intOf(map: Map<*, *>?, key: String): Int {
        val value = map?.get(key) ?: return 0
        return when (value) {
            is Double -> value.toInt()
            is String -> value.trim().toIntOrNull() ?: 0
            is Boolean -> if (value) 1 else 0
            else -> 0
        }
    }

    // ────────────────────────────── 杂项 ──────────────────────────────

    /** 官方客户端按每 60 列用空格折行；解码方会忽略空白。 */
    fun mimeWrap(base64: String, width: Int): String {
        if (width <= 0 || base64.length <= width) return base64
        val sb = StringBuilder(base64.length + base64.length / width)
        var index = 0
        while (index < base64.length) {
            if (index > 0) sb.append(' ')
            val end = minOf(index + width, base64.length)
            sb.append(base64.substring(index, end))
            index = end
        }
        return sb.toString()
    }

    fun isPhoneValid(phone: String): Boolean = phone.length == 11 && phone.all { it.isDigit() }

    /** 短信码 / OTP 展示：保留前三后四。 */
    fun maskPhone(phone: String): String =
        if (phone.length >= 7) phone.take(3) + "****" + phone.takeLast(4) else phone

    fun isSuccessCode(code: String): Boolean {
        val text = code.trim()
        return text == "0" || text == "200"
    }

    /** 人类可读时长，与 Android CpdailyProtocol.humanDuration 一致。 */
    fun humanDuration(millis: Long): String {
        val sec = if (millis < 0L) 0L else millis / 1000L
        val hours = sec / 3600L
        val minutes = (sec % 3600L) / 60L
        return when {
            hours >= 1L -> "$hours 小时 $minutes 分"
            minutes >= 1L -> "$minutes 分 ${sec % 60L} 秒"
            else -> "$sec 秒"
        }
    }
}

/** 当天任务条目（从任务列表抽取，尚未带详情）。 */
data class CpdailyTaskNode(
    val wid: String,
    val signWid: String,
    val taskName: String,
    val bucket: String,
)

/** detailSignInstance 的解析结果。 */
    data class CpdailyTaskDetail(
        val code: String,
        val message: String,
        val taskName: String,
        val signStatus: String,
        val begin: String,
        val end: String,
        val isPhoto: Boolean,
        val place: String,
        val signed: Boolean,
        val instanceWid: String,
        val placeLon: String = "",
        val placeLat: String = "",
        val placeRadius: Double = 0.0,
    )

/** 提交结果判定。 */
data class CpdailySubmitVerdict(
    val ok: Boolean,
    val message: String,
)

/** 短信接口信封。 */
data class CpdailySmsEnvelope(
    val errCode: String,
    val errMsg: String,
    val dataStatus: String,
    val tipMsg: String,
    val countdown: Int,
    val sealedData: String,
)

/** 短信登录会话字段（login 解密后 / validation 的 data）。 */
data class CpdailySmsSessionData(
    val sessionToken: String,
    val tgc: String,
    val name: String,
    val tenantName: String,
    val deviceStatus: String,
)

/** 签到坐标方案。 */
data class CpdailyLocationPlan(
    val longitude: Double,
    val latitude: Double,
    val address: String,
    val radius: Double,
    val source: String,
)
