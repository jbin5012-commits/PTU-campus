package com.ptu.campus.cpdaily

import org.json.JSONArray
import org.json.JSONObject

/** 今日校园模块的持久化配置。密码只存 Keystore 密文（passwordEnc）。 */
data class CpdailyConfig(
    val school: String = "莆田学院",
    val username: String = "",
    val passwordEnc: String = "",
    val cookie: String = "",
    val tenantId: String = "ptu",
    val campusHost: String = "ptu.campusphere.net",
    val userId: String = "",
    val deviceId: String = "",
    val baseUrl: String = "https://counselor-cos-wecres.campusphere.net",
    val autoEnabled: Boolean = false,
    val windowsText: String = "21:50-23:10",
    val pollInsideSec: Int = 30,
    val warmMinutes: Int = 15,
    val jitterMeters: Double = 60.0,
    val delayMinSec: Int = 45,
    val delayMaxSec: Int = 150,
    val stopAfterDone: Boolean = true,
    val defaultLng: Double = 119.053414,
    val defaultLat: Double = 25.512666,
    val defaultAddress: String = "莆田学院(紫霄校区)",
) {
    val hasCookie: Boolean get() = cookie.isNotBlank()
    val hasPassword: Boolean get() = passwordEnc.isNotBlank()

    fun toJson(): JSONObject = JSONObject().apply {
        put("school", school)
        put("username", username)
        put("passwordEnc", passwordEnc)
        put("cookie", cookie)
        put("tenantId", tenantId)
        put("campusHost", campusHost)
        put("userId", userId)
        put("deviceId", deviceId)
        put("baseUrl", baseUrl)
        put("autoEnabled", autoEnabled)
        put("windowsText", windowsText)
        put("pollInsideSec", pollInsideSec)
        put("warmMinutes", warmMinutes)
        put("jitterMeters", jitterMeters)
        put("delayMinSec", delayMinSec)
        put("delayMaxSec", delayMaxSec)
        put("stopAfterDone", stopAfterDone)
        put("defaultLng", defaultLng)
        put("defaultLat", defaultLat)
        put("defaultAddress", defaultAddress)
    }

    companion object {
        fun fromJson(o: JSONObject?): CpdailyConfig {
            if (o == null) return CpdailyConfig()
            val d = CpdailyConfig()
            return CpdailyConfig(
                school = o.optString("school", d.school).ifBlank { d.school },
                username = o.optString("username", ""),
                passwordEnc = o.optString("passwordEnc", ""),
                cookie = o.optString("cookie", ""),
                tenantId = o.optString("tenantId", d.tenantId).ifBlank { d.tenantId },
                campusHost = o.optString("campusHost", d.campusHost).ifBlank { d.campusHost },
                userId = o.optString("userId", ""),
                deviceId = o.optString("deviceId", ""),
                baseUrl = o.optString("baseUrl", d.baseUrl).ifBlank { d.baseUrl },
                autoEnabled = o.optBoolean("autoEnabled", false),
                windowsText = o.optString("windowsText", d.windowsText),
                pollInsideSec = o.optInt("pollInsideSec", d.pollInsideSec).coerceIn(10, 3600),
                warmMinutes = o.optInt("warmMinutes", d.warmMinutes).coerceIn(0, 120),
                jitterMeters = o.optDouble("jitterMeters", d.jitterMeters).let { if (it.isNaN()) d.jitterMeters else it },
                delayMinSec = o.optInt("delayMinSec", d.delayMinSec).coerceIn(0, 600),
                delayMaxSec = o.optInt("delayMaxSec", d.delayMaxSec).coerceIn(0, 900),
                stopAfterDone = o.optBoolean("stopAfterDone", true),
                defaultLng = o.optDouble("defaultLng", d.defaultLng).let { if (it.isNaN()) d.defaultLng else it },
                defaultLat = o.optDouble("defaultLat", d.defaultLat).let { if (it.isNaN()) d.defaultLat else it },
                defaultAddress = o.optString("defaultAddress", d.defaultAddress),
            )
        }
    }
}

data class CpdailySignedRecord(val at: Long, val msg: String, val taskName: String)
data class CpdailyAttempt(val at: Long, val kind: String, val msg: String, val retryAt: Long)
data class CpdailyHistoryEntry(
    val at: Long,
    val taskName: String,
    val wid: String,
    val ok: Boolean,
    val msg: String,
    val kind: String,
)

/** 跨天保留的本地状态：已签记录、失败退避、照片使用时间、最近历史。 */
data class CpdailyState(
    val signed: Map<String, CpdailySignedRecord> = emptyMap(),
    val attempts: Map<String, CpdailyAttempt> = emptyMap(),
    val photoUsage: Map<String, Long> = emptyMap(),
    val history: List<CpdailyHistoryEntry> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("signed", JSONObject().apply {
            signed.forEach { (k, v) ->
                put(k, JSONObject().apply {
                    put("at", v.at); put("msg", v.msg); put("taskName", v.taskName)
                })
            }
        })
        put("attempts", JSONObject().apply {
            attempts.forEach { (k, v) ->
                put(k, JSONObject().apply {
                    put("at", v.at); put("kind", v.kind); put("msg", v.msg); put("retryAt", v.retryAt)
                })
            }
        })
        put("photoUsage", JSONObject().apply { photoUsage.forEach { (k, v) -> put(k, v) } })
        put("history", JSONArray().apply {
            history.forEach { h ->
                put(JSONObject().apply {
                    put("at", h.at); put("taskName", h.taskName); put("wid", h.wid)
                    put("ok", h.ok); put("msg", h.msg); put("kind", h.kind)
                })
            }
        })
    }

    companion object {
        fun fromJson(o: JSONObject?): CpdailyState {
            if (o == null) return CpdailyState()
            val signed = linkedMapOf<String, CpdailySignedRecord>()
            o.optJSONObject("signed")?.let { s ->
                for (k in s.keys()) {
                    val v = s.optJSONObject(k) ?: continue
                    signed[k] = CpdailySignedRecord(v.optLong("at"), v.optString("msg"), v.optString("taskName"))
                }
            }
            val attempts = linkedMapOf<String, CpdailyAttempt>()
            o.optJSONObject("attempts")?.let { s ->
                for (k in s.keys()) {
                    val v = s.optJSONObject(k) ?: continue
                    attempts[k] = CpdailyAttempt(
                        v.optLong("at"), v.optString("kind", "unknown"), v.optString("msg"),
                        v.optLong("retryAt", 0L),
                    )
                }
            }
            val usage = linkedMapOf<String, Long>()
            o.optJSONObject("photoUsage")?.let { s ->
                for (k in s.keys()) usage[k] = s.optLong(k)
            }
            val history = mutableListOf<CpdailyHistoryEntry>()
            o.optJSONArray("history")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val v = arr.optJSONObject(i) ?: continue
                    history += CpdailyHistoryEntry(
                        v.optLong("at"), v.optString("taskName"), v.optString("wid"),
                        v.optBoolean("ok"), v.optString("msg"), v.optString("kind"),
                    )
                }
            }
            return CpdailyState(signed, attempts, usage, history.takeLast(MAX_HISTORY))
        }
        const val MAX_HISTORY = 200
    }
}

/** 当天任务条目（内存态，从任务列表 + 详情聚合）。 */
data class CpdailyTaskItem(
    val wid: String,
    val signWid: String,
    val taskName: String,
    val bucket: String = "",
    val signed: Boolean? = null,
    val signStatus: String = "",
    val begin: String = "",
    val end: String = "",
    val isPhoto: Boolean = false,
    val place: String = "",
    val detail: JSONObject? = null,
) {
    fun toRow(): CpdailyTaskRow = CpdailyTaskRow(
        wid, signWid, taskName.ifBlank { "查寝任务 $wid" }, signed, signStatus, begin, end, isPhoto, place,
    )
}

data class CpdailyTaskRow(
    val wid: String,
    val signWid: String,
    val name: String,
    val signed: Boolean?,
    val signStatus: String,
    val begin: String,
    val end: String,
    val isPhoto: Boolean,
    val place: String,
)

data class CpdailyLocation(
    val longitude: String,
    val latitude: String,
    val address: String,
    val radius: Double,
    val source: String,
)

data class CpdailySignResult(
    val ok: Boolean,
    val msg: String,
    val kind: String,
    val taskName: String = "",
    val signStatus: String = "",
)

data class CpdailyPhotoInfo(val name: String, val path: String, val size: Long, val usedAt: Long)

data class CpdailyCaptcha(val mime: String, val bytes: ByteArray) {
    override fun equals(other: Any?): Boolean = other is CpdailyCaptcha && mime == other.mime && bytes.contentEquals(other.bytes)
    override fun hashCode(): Int = 31 * mime.hashCode() + bytes.contentHashCode()
}

data class CpdailyLoginOutcome(
    val ok: Boolean,
    val needCaptcha: Boolean = false,
    val message: String = "",
)

data class CpdailyUiState(
    val config: CpdailyConfig = CpdailyConfig(),
    val tasks: List<CpdailyTaskRow> = emptyList(),
    val alive: Boolean? = null,
    val authText: String = "未检测",
    val running: Boolean = false,
    val busy: Boolean = false,
    val phase: String = "idle",
    val statusText: String = "自动查寝未开启",
    val nextWakeAt: Long = 0L,
    val lastCheckAt: Long = 0L,
    val history: List<CpdailyHistoryEntry> = emptyList(),
    val photos: List<CpdailyPhotoInfo> = emptyList(),
    val captcha: CpdailyCaptcha? = null,
    val loginBusy: Boolean = false,
    val smsBusy: Boolean = false,
    /** 短信发送成功后的重发门槛；发送失败不设置，允许立即纠正手机号后重试。 */
    val smsCooldownUntil: Long = 0L,
    val message: String = "",
)
