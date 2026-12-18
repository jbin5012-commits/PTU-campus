package com.ptu.campus.cpdaily

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * 今日校园签到响应解析 / 业务判定（纯 Kotlin，无 Android 依赖，JVM 单测直接覆盖）。
 * 对应 Python cpl_sign.py 的 parse_tasks / is_already_signed / in_time_window /
 * pick_location / _jitter / _extract_url 与 cpl_service.py 的 classify。
 */
object CpdailyProtocol {
    /** 登录态失效码。 */
    val COOKIE_BAD_CODES = setOf("2210070006", "5", "2210030001", "2210020001", "2210030014", "-1")
    val RISK_MARKERS = listOf("环境异常", "环境不安全", "风险", "异常环境", "作弊", "拦截")

    // ── v1.4 性能优化：热路径常量全部提到 object 初始化时构建一次 ──
    // 旧实现在每次 inTimeWindow 里 ofPattern、每次 callerWid/safeAccount 里 new Regex、
    // 每次 isDetailSigned/isPhotoRequired/classify 里重建 Set/List。下面这些零分配常量
    // 让每次调用的堆分配从 O(1) 个临时对象降为 0，见 docs/v1.4-optimization.md 实测。
    private val SIGNED_FALSE_VALUES = setOf("0", "", "null", "None")
    private val PHOTO_TRUE_VALUES = setOf("1", "true")
    private val BUCKET_KEYS = listOf("unSignedTasks", "codeRcvdTasks", "unsignedTasks", "tasks", "records")
    private val URL_PREFERRED_KEYS = listOf("datas", "data", "url", "previewUrl", "fileUrl", "attachUrl", "result")
    private val RISK_WORDS = listOf("环境", "风险", "作弊")
    private val CALLER_WID_RE = Regex("""ST-iap[:=]\s*(\d{5,})""")
    private val ACCOUNT_CLEAN_RE = Regex("""[^\p{L}\p{N}_]""")
    private val HHMM_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.US)

    /** 失败分类 → 退避分钟数。 */
    val BACKOFF_MINUTES = mapOf(
        "network" to 5,
        "not_in_window" to 15,
        "task_gone" to 60,
        "risk" to 120,
        "device" to 120,
        "ticket" to 240,
        "unknown" to 40,
    )

    fun firstString(o: JSONObject?, vararg names: String): String {
        if (o == null) return ""
        for (n in names) {
            if (o.has(n) && !o.isNull(n)) {
                val s = o.opt(n)?.toString() ?: continue
                if (s.isNotEmpty() && s != "null") return s
            }
        }
        return ""
    }

    private fun truthy(v: Any?): Boolean = when (v) {
        null, JSONObject.NULL -> false
        is Boolean -> v
        is String -> v.isNotEmpty()
        else -> true
    }

    private fun walkFind(obj: Any?, key: String, acc: MutableList<JSONObject>) {
        when (obj) {
            is JSONObject -> {
                if (obj.has(key) && truthy(obj.opt(key))) acc += obj
                for (k in obj.keys()) walkFind(obj.opt(k), key, acc)
            }
            is JSONArray -> for (i in 0 until obj.length()) walkFind(obj.opt(i), key, acc)
        }
    }

    fun walkFind(obj: Any?, key: String): List<JSONObject> {
        val acc = mutableListOf<JSONObject>()
        walkFind(obj, key, acc)
        return acc
    }

    private fun addTask(
        tasks: LinkedHashMap<String, CpdailyTaskItem>,
        node: JSONObject,
        bucket: String = "",
    ) {
        val iw = firstString(node, "signInstanceWid", "instanceWid")
        if (iw.isEmpty()) return
        val sw = firstString(node, "signWid", "signWids", "instanceSignWid")
        val key = "$iw|$sw"
        if (tasks.containsKey(key)) return
        tasks[key] = CpdailyTaskItem(
            wid = iw,
            signWid = sw,
            taskName = firstString(node, "taskName", "signTaskName", "name"),
            bucket = bucket,
        )
    }

    /**
     * 从 getStuAttendacesInOneDay 抽取任务。
     * 优先认 buckets；有桶但为空 = 今天确实没任务；结构不认识时递归找 signInstanceWid。
     */
    fun parseTasks(js: JSONObject?): List<CpdailyTaskItem> {
        if (js == null) return emptyList()
        val tasks = LinkedHashMap<String, CpdailyTaskItem>()
        val datas = js.optJSONObject("datas") ?: JSONObject()
        var bucketsFound = false
        for (bucket in BUCKET_KEYS) {
            if (datas.has(bucket)) {
                bucketsFound = true
                val arr = datas.optJSONArray(bucket) ?: continue
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { addTask(tasks, it, bucket) }
                }
            }
        }
        if (bucketsFound) return tasks.values.toList()
        for (node in walkFind(js, "signInstanceWid")) addTask(tasks, node)
        // 备用响应只带 instanceWid（如 {"result":{"items":[…]}}）。
        if (tasks.isEmpty()) for (node in walkFind(js, "instanceWid")) addTask(tasks, node)
        return tasks.values.toList()
    }

    fun isDetailSigned(datas: JSONObject?): Boolean {
        if (datas == null) return false
        if (datas.has("signStatus") && !datas.isNull("signStatus")) {
            val status = datas.opt("signStatus").toString().trim()
            if (status !in SIGNED_FALSE_VALUES) return true
        }
        return firstString(datas, "signTime").isNotBlank()
    }

    fun isAlreadySigned(detail: JSONObject?): Boolean = isDetailSigned(detail?.optJSONObject("datas"))

    private val TIME_FORMATS = listOf(
        "yyyy-MM-dd HH:mm",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy/MM/dd HH:mm",
        "yyyy-MM-dd'T'HH:mm",
        "yyyy-MM-dd'T'HH:mm:ss",
    ).map { DateTimeFormatter.ofPattern(it, Locale.US) }

    /**
     * v1.4：时间字符串 → LocalDateTime 的记忆化缓存。
     * 查寝任务的起止时间在一轮轮轮询里原样重复出现；旧实现每轮对每个任务重新 DateTimeFormatter.parse，
     * 秒级格式还要先吃一次首格式不匹配的异常。缓存后重复解析是纯 ConcurrentHashMap 命中，零格式化分配。
     * 上限 1024 条防脏输入撑爆内存；解析失败不缓存，交给上层按无时间处理。
     */
    private val timeCache = ConcurrentHashMap<String, LocalDateTime>()
    private const val TIME_CACHE_MAX = 1024

    fun parseTime(s: String?): LocalDateTime? {
        val txt = s?.trim().orEmpty()
        if (txt.isEmpty()) return null
        timeCache[txt]?.let { return it }
        for (f in TIME_FORMATS) {
            try {
                val parsed = LocalDateTime.parse(txt, f)
                if (timeCache.size < TIME_CACHE_MAX) timeCache[txt] = parsed
                return parsed
            } catch (_: Exception) {
            }
        }
        return null
    }

    /** 任务自身签到窗口：开始前 1 分钟到结束后 1 分钟都算可提交。 */
    fun inTimeWindow(
        datas: JSONObject,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Pair<Boolean, String> {
        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone)
        val begin = parseTime(firstString(datas, "singleTaskBeginTime", "taskBeginTime", "beginTime"))
        val end = parseTime(firstString(datas, "singleTaskEndTime", "taskEndTime", "endTime"))
        if (begin != null && now.isBefore(begin.minusMinutes(1))) {
            return false to "未开始（${begin.format(HHMM_FMT)}）"
        }
        if (end != null && now.isAfter(end.plusMinutes(1))) {
            return false to "已结束（${end.format(HHMM_FMT)}）"
        }
        return true to ""
    }

    fun isPhotoRequired(datas: JSONObject): Boolean {
        val raw = datas.opt("isPhoto")
        return when (raw) {
            is Boolean -> raw
            is Number -> raw.toInt() == 1
            null, JSONObject.NULL -> false
            else -> raw.toString().trim().lowercase() in PHOTO_TRUE_VALUES
        }
    }

    /** 围栏中心附近随机抖动，半径限制在 radius*0.6 内。返回 (经度, 纬度) 六位小数字符串。 */
    fun jitter(
        lon: String,
        lat: String,
        meters: Double,
        radiusMeters: Double = 0.0,
        random: Random = Random.Default,
    ): Pair<String, String> {
        val lonF = lon.toDoubleOrNull() ?: return lon to lat
        val latF = lat.toDoubleOrNull() ?: return lon to lat
        if (meters <= 0.0) return lon to lat
        val span = if (radiusMeters > 0.0) min(meters, radiusMeters * 0.6) else meters
        if (span <= 0.0) return lon to lat
        val dlat = (random.nextDouble(-span, span)) / 111320.0
        val cosl = max(0.1, abs(cos(Math.toRadians(latF))))
        val dlon = (random.nextDouble(-span, span)) / (111320.0 * cosl)
        return String.format(Locale.US, "%.6f", lonF + dlon) to String.format(Locale.US, "%.6f", latF + dlat)
    }

    /** 优先任务围栏中心，其次 default_location。 */
    fun pickLocation(cfg: CpdailyConfig, datas: JSONObject, random: Random = Random.Default): CpdailyLocation? {
        val places = datas.optJSONArray("signPlaceSelected")
        if (places != null && places.length() > 0) {
            val p = places.optJSONObject(0)
            if (p != null) {
                val lon = firstString(p, "longitude")
                val lat = firstString(p, "latitude")
                if (lon.isNotBlank() && lat.isNotBlank() && lon.toDoubleOrNull() != null && lat.toDoubleOrNull() != null) {
                    val addr = firstString(p, "address", "placeAddress").ifBlank { firstString(p, "placeName") }
                    val radius = firstString(p, "radius").toDoubleOrNull() ?: 0.0
                    val (lo, la) = jitter(lon, lat, cfg.jitterMeters, if (radius > 0.0) radius else 500.0, random)
                    return CpdailyLocation(lo, la, addr, radius, "signPlaceSelected")
                }
            }
        }
        if (cfg.defaultLng != 0.0 && cfg.defaultLat != 0.0) {
            return CpdailyLocation(
                String.format(Locale.US, "%.6f", cfg.defaultLng),
                String.format(Locale.US, "%.6f", cfg.defaultLat),
                cfg.defaultAddress,
                0.0,
                "default_location",
            )
        }
        return null
    }

    /** 从 previewAttachment 响应里取第一个 http(s) 链接。 */
    fun extractUrl(js: JSONObject?): String {
        if (js == null) return ""
        fun looks(v: Any?): Boolean = v is String && v.startsWith("http") && ' ' !in v
        fun hop(obj: Any?, depth: Int): String {
            if (depth > 6 || obj == null || obj === JSONObject.NULL) return ""
            if (looks(obj)) return obj as String
            if (obj is JSONObject) {
                for (k in URL_PREFERRED_KEYS) {
                    if (obj.has(k)) {
                        val got = hop(obj.opt(k), depth + 1)
                        if (got.isNotEmpty()) return got
                    }
                }
                for (k in obj.keys()) {
                    val got = hop(obj.opt(k), depth + 1)
                    if (got.isNotEmpty()) return got
                }
            } else if (obj is JSONArray) {
                for (i in 0 until obj.length()) {
                    val got = hop(obj.opt(i), depth + 1)
                    if (got.isNotEmpty()) return got
                }
            }
            return ""
        }
        return hop(js, 0)
    }

    /** 失败分类，与 cpl_service.classify 同序。 */
    fun classify(msg: String): String {
        val m = msg.lowercase(Locale.ROOT)
        if (RISK_WORDS.any { it in msg }) return "risk"
        if ("设备" in msg || "device" in m || "授权" in msg || "更换手机" in msg) return "device"
        if ("验证" in msg || "ticket" in m) return "ticket"
        if ("网络" in msg || "timeout" in m || "timed out" in m || "urlerror" in m) return "network"
        if ("2210010000" in msg || "签到信息" in msg) return "unknown"
        if ("未开始" in msg || ("不在" in msg && "窗口" in msg)) return "not_in_window"
        return "unknown"
    }

    fun backoffMinutes(kind: String): Int = BACKOFF_MINUTES[kind] ?: 40

    /** MOD_AUTH_CAS=ST-iap:<wid>:ST:<uuid>:<ts> → wid。 */
    fun callerWid(cookie: String): String {
        val m = CALLER_WID_RE.find(cookie) ?: return ""
        return m.groupValues[1]
    }

    fun cleanCookie(raw: String): String {
        var c = raw.trim()
        if (c.startsWith("cookie:", ignoreCase = true)) c = c.substring(7).trim()
        return c.replace("\r", "").replace("\n", " ").trim()
    }

    fun safeAccount(username: String): String =
        username.replace(ACCOUNT_CLEAN_RE, "").take(32)

    fun humanDuration(millis: Long): String {
        val sec = max(0L, millis / 1000)
        val h = sec / 3600
        val m = (sec % 3600) / 60
        return when {
            h >= 1 -> "$h 小时 $m 分"
            m >= 1 -> "$m 分 ${sec % 60} 秒"
            else -> "$sec 秒"
        }
    }
}

/**
 * CAS 续签写回保护：请求必须仍属于当前已保存的会话，且响应真的带来了非空 Cookie。
 * 这样旧客户端在用户重新登录后晚到的续签不会覆盖新凭据。
 */
internal fun canAcceptCookieRenewal(savedCookie: String, issuedCookie: String, renewedCookie: String): Boolean =
    savedCookie.isNotBlank() && savedCookie == issuedCookie && renewedCookie.isNotBlank()
