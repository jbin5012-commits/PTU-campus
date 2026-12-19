package com.ptu.campus.cpdaily

import com.ptu.campus.util.HttpClients

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.random.Random

/**
 * 今日校园查寝签到 HTTP 客户端（OkHttp）。
 *
 * 端点全部来自 HAR + H5 bundle 还原：
 *   POST {base}/wec-counselor-attendance-apps/student/attendance/getStuAttendacesInOneDay
 *   POST .../detailSignInstance  ·  .../getUploadPolicy
 *   POST .../previewAttachment   ·  .../submitSign（first_v4 加密）
 * 多域名按序轮换；任意两请求之间随机节流；418 按 IP 封 → 冷却 6 小时。
 */
class CpdailyClient(
    cfg: CpdailyConfig,
    private val onCookie: (String) -> Unit = {},
) {
    private val timeoutSec = 20L
    private val http: OkHttpClient = HttpClients.builder()
        .connectTimeout(timeoutSec, TimeUnit.SECONDS)
        .readTimeout(timeoutSec, TimeUnit.SECONDS)
        .writeTimeout(timeoutSec, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val candidates: MutableList<String> = buildList {
        fun addUnique(raw: String) {
            val v = raw.trim().trimEnd('/')
            if (v.isNotEmpty() && v !in this) this += v
        }
        addUnique(cfg.baseUrl)
        addUnique("https://counselor-cos-wecres.campusphere.net")
        addUnique("https://ptu.campusphere.net")
        addUnique("https://mycampus.campushoy.com")
    }.toMutableList()

    @Volatile var base: String = candidates.first()
        private set
    private val ua: String = cfg.campusUserAgent()
    private val minGap: Double = 2.5
    private val banCooldownMs: Long = 6 * 3600_000L
    private val riskCooldownMs: Long = 1800_000L
    @Volatile var cookie: String = cfg.cookie.trim()
        private set
    @Volatile var banUntil: Long = 0L
        private set
    @Volatile var riskHits: Int = 0
        private set
    @Volatile var refererSignWid: String = ""
    @Volatile var refererInstanceWid: String = ""
    private var lastRequestAt: Long = 0L

    data class TodayResult(val alive: Boolean?, val code: String, val js: JSONObject?)
    data class SubmitResponse(val ok: Boolean, val msg: String, val raw: JSONObject?, val status: Int)

    private data class RawResp(val status: Int, val text: String, val json: JSONObject?)

    private fun throttle() {
        if (minGap <= 0.0) return
        val now = System.currentTimeMillis()
        val need = (minGap * (0.6 + 0.8 * Random.nextDouble())) * 1000.0
        val gap = (now - lastRequestAt).toDouble()
        if (lastRequestAt > 0 && gap < need) {
            Thread.sleep((need - gap).toLong().coerceAtLeast(1L))
        }
        lastRequestAt = System.currentTimeMillis()
    }

    private fun switchBase(): Boolean {
        if (candidates.size <= 1) return false
        candidates.add(candidates.removeAt(0))
        val next = candidates.first()
        if (next == base) return false
        base = next
        return true
    }

    private fun baseHeaders(jsonBody: Boolean): okhttp3.Headers.Builder {
        var ref = base + H5_INDEX
        if (refererInstanceWid.isNotEmpty()) {
            ref += "?fromMessage=true&studentLocation=true&signWid=$refererSignWid&signInstanceWid=$refererInstanceWid"
        }
        val b = okhttp3.Headers.Builder()
            .add("accept", "application/json, text/plain, */*")
            .add("accept-language", "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7")
            .add("user-agent", ua)
            .add("x-requested-with", "XMLHttpRequest")
            .add("origin", base)
            .add("referer", ref)
            .add("sec-fetch-site", "same-origin")
            .add("sec-fetch-mode", "cors")
            .add("sec-fetch-dest", "empty")
        if (jsonBody) b.add("content-type", "application/json;charset=UTF-8")
        if (cookie.isNotBlank()) b.add("cookie", cookie)
        return b
    }

    private fun rememberSetCookie(headers: List<String>) {
        var changed = false
        for (raw in headers) {
            val first = raw.substringBefore(';').trim()
            val eq = first.indexOf('=')
            if (eq <= 0) continue
            val name = first.substring(0, eq).trim()
            val value = first.substring(eq + 1).trim()
            val parts = cookie.split(';').map { it.trim() }.filter { it.isNotEmpty() }
            val kept = parts.filterNot { it.substringBefore('=').trim() == name }.toMutableList()
            val merged = "$name=$value"
            if (merged !in kept) changed = true
            kept.add(merged)
            cookie = kept.joinToString("; ")
        }
        if (changed && cookie.isNotBlank()) onCookie(cookie)
    }

    private fun send(
        method: String,
        path: String? = null,
        body: JSONObject? = null,
        absoluteUrl: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ): RawResp {
        val data = when {
            body != null -> body.toString().toByteArray(Charsets.UTF_8)
            method == "POST" -> "{}".toByteArray(Charsets.UTF_8)
            else -> null
        }
        var lastExc: Exception? = null
        val attempts = if (absoluteUrl == null) candidates.size else 1
        for (i in 0 until attempts) {
            val full = absoluteUrl ?: (base + path)
            throttle()
            val hb = baseHeaders(data != null)
            for ((k, v) in extraHeaders) hb.set(k, v)
            val rb = data?.toRequestBody("application/json;charset=UTF-8".toMediaType())
            val req = Request.Builder().url(full).headers(hb.build()).method(method, rb).build()
            try {
                var retryNextBase = false
                http.newCall(req).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    val js = runCatching { JSONObject(text) }.getOrNull()
                    val setCookies = resp.headers("Set-Cookie")
                    if (setCookies.isNotEmpty()) rememberSetCookie(setCookies)
                    if (resp.code == 418) {
                        banUntil = System.currentTimeMillis() + banCooldownMs
                        return RawResp(resp.code, text, js)
                    }
                    if (absoluteUrl == null && i + 1 < attempts && resp.code in listOf(403, 404, 405, 500, 502, 503)) {
                        retryNextBase = true
                    } else {
                        return RawResp(resp.code, text, js)
                    }
                }
                if (retryNextBase) {
                    switchBase()
                    continue
                }
            } catch (e: Exception) {
                lastExc = e
                if (absoluteUrl == null) switchBase()
            }
        }
        throw RuntimeException("${lastExc?.javaClass?.simpleName}: ${lastExc?.message ?: "全部域名均失败"}")
    }

    /** POST JSON；风控关键字命中累积，两次即额外冷却 30 分钟。 */
    fun postJson(path: String, body: JSONObject = JSONObject(), extraHeaders: Map<String, String> = emptyMap()): JSONObject {
        val resp = send("POST", path = path, body = body, extraHeaders = extraHeaders)
        val js = resp.json ?: throw RuntimeException("$path 返回非 JSON（status ${resp.status}）")
        val blob = js.toString()
        for (mark in CpdailyProtocol.RISK_MARKERS) {
            if (mark in blob) {
                riskHits += 1
                if (riskHits >= 2) banUntil = max(banUntil, System.currentTimeMillis() + riskCooldownMs)
                break
            }
        }
        return js
    }

    /** 拉当天任务同时判登录态：True 已登录 / False cookie 失效 / null 网络异常。 */
    fun fetchToday(): TodayResult {
        val js = try {
            postJson(EP_TODAY, JSONObject())
        } catch (_: Exception) {
            return TodayResult(null, "exception", null)
        }
        val code = js.opt("code")?.toString() ?: ""
        if (code in CpdailyProtocol.COOKIE_BAD_CODES) return TodayResult(false, code, js)
        return TodayResult(true, code, js)
    }

    fun getDetail(instanceWid: String, signWid: String): JSONObject {
        val body = JSONObject().put("signInstanceWid", instanceWid)
        if (signWid.isNotEmpty()) body.put("signWid", signWid)
        return postJson(EP_DETAIL, body)
    }

    /** 取当天任务 + 每个任务详情（服务端两跳）。 */
    fun discover(): List<CpdailyTaskItem> {
        val js = postJson(EP_TODAY, JSONObject())
        return CpdailyProtocol.parseTasks(js)
    }

    // ------------------------------------------------------------------ 照片上传
    private fun uploadPolicy(): JSONObject {
        val js = postJson(EP_POLICY, JSONObject().put("fileType", 1))
        if (js.opt("code")?.toString() != "0") {
            throw RuntimeException("getUploadPolicy 失败：${js.toString().take(300)}")
        }
        return js.optJSONObject("datas") ?: JSONObject()
    }

    /**
     * 上传一张照片到 OSS/OBS，返回可访问 URL。
     * policy → multipart 直传 → previewAttachment 换签名地址；preview 失败退回 host/key。
     */
    fun uploadPhoto(fileName: String, content: ByteArray, mime: String): String {
        val policy = uploadPolicy()
        var host = CpdailyProtocol.firstString(policy, "host", "endPoint", "endpoint", "url").trimEnd('/')
        if (host.isNotEmpty() && !host.startsWith("http")) host = "https://$host"
        if (host.isEmpty()) host = "https://wecres.campusphere.net"

        val fields = linkedMapOf<String, String>()
        val form = policy.optJSONObject("formData") ?: policy.optJSONObject("form_data") ?: policy.optJSONObject("formdata")
        if (form != null && form.length() > 0) {
            for (k in form.keys()) {
                val v = form.opt(k)
                if (v != null && v !== JSONObject.NULL) fields[k] = v.toString()
            }
        } else {
            val skip = setOf("host", "endPoint", "endpoint", "fileName", "contentType", "url", "fileType")
            for (k in policy.keys()) {
                if (k in skip) continue
                val v = policy.opt(k)
                if (v is String || v is Number) fields[k] = v.toString()
            }
        }
        var fileKey = CpdailyProtocol.firstString(policy, "fileName", "key", "objectKey", "fileKey")
        if (fileKey.isEmpty()) {
            val a = UUID.randomUUID().toString().replace("-", "")
            val b = UUID.randomUUID().toString().replace("-", "")
            fileKey = "counselor/attendance/$a/attachment/$b"
        }
        val ext = fileName.substringAfterLast('.', "png").lowercase(Locale.ROOT).ifBlank { "png" }
        val key = "$fileKey.$ext"
        fields["key"] = key
        fields.remove("file")

        val mb = MultipartBody.Builder().setType(MultipartBody.FORM)
        for ((k, v) in fields) mb.addFormDataPart(k, v)
        mb.addFormDataPart("file", fileName, content.toRequestBody(mime.toMediaType()))
        val headers = okhttp3.Headers.Builder()
            .add("accept", "*/*")
            .add("user-agent", ua)
            .add("origin", base)
            .add("referer", base + H5_INDEX)
            .build()
        val req = Request.Builder().url(host.trimEnd('/') + "/").headers(headers).post(mb.build()).build()
        val status = try {
            http.newCall(req).execute().use { it.code }
        } catch (_: Exception) {
            0
        }
        if (status !in listOf(200, 201, 204)) throw RuntimeException("OSS 上传失败 status=$status")

        val js2 = try {
            postJson(EP_PREVIEW, JSONObject().put("ossKey", key))
        } catch (_: Exception) {
            null
        }
        val url = CpdailyProtocol.extractUrl(js2)
        return if (url.isNotEmpty()) url else "$host/$key"
    }

    // ------------------------------------------------------------------ first_v4 加密提交
    data class SubmitEnvelope(
        val payload: JSONObject,
        val extensionHeader: String,
        val infoHeader: String,
    )

    fun buildSubmitPayload(datas: JSONObject, cfg: CpdailyConfig, loc: CpdailyLocation, photoUrl: String): SubmitEnvelope {
        val instanceWid = CpdailyProtocol.firstString(datas, "signInstanceWid")
        val lon = loc.longitude.toDoubleOrNull() ?: 0.0
        val lat = loc.latitude.toDoubleOrNull() ?: 0.0
        val devId = cfg.deviceId.ifBlank { throw RuntimeException("deviceId 未初始化") }
        val userId = cfg.userId.ifBlank { CpdailyProtocol.callerWid(cookie) }
        val model = cfg.campusModel()
        val sysVer = "13"
        val appVer = "9.9.28"

        val form = JSONObject().apply {
            put("longitude", lon)
            put("latitude", lat)
            put("isMalposition", 0)
            put("abnormalReason", "")
            put("signPhotoUrl", photoUrl)
            put("position", loc.address)
            put("ticket", "")
            put("uaIsCpadaily", true)
            put("signInstanceWid", instanceWid)
        }
        val deviceInfo = JSONObject().apply {
            put("systemName", "android")
            put("systemVersion", sysVer)
            put("model", model)
            put("deviceId", devId)
            put("appVersion", appVer)
            put("lon", lon)
            put("lat", lat)
            put("userId", userId)
        }
        val infoText = deviceInfo.toString()
        val payload = JSONObject().apply {
            put("systemName", "android")
            put("systemVersion", sysVer)
            put("model", model)
            put("deviceId", devId)
            put("appVersion", appVer)
            put("lon", lon)
            put("lat", lat)
            put("userId", userId)
            put("bodyString", CpdailyCrypto.encryptBodyString(form.toString()))
            put("version", "first_v4")
            put("calVersion", "firstv")
        }
        return SubmitEnvelope(
            payload = payload,
            extensionHeader = CpdailyCrypto.encryptDeviceInfo(infoText),
            infoHeader = CpdailyCrypto.encryptCpdailyInfo(infoText),
        )
    }

    fun submitSign(datas: JSONObject, cfg: CpdailyConfig, loc: CpdailyLocation, photoUrl: String): SubmitResponse {
        val env = buildSubmitPayload(datas, cfg, loc, photoUrl)
        val headers = mapOf(
            "tenantId" to cfg.tenantId.ifBlank { "ptu" },
            "CpdailyStandAlone" to "0",
            "extension" to "1",
            "sign" to "1",
            "CpdailyClientType" to "CPDAILY",
            "clientType" to "cpdaily_student",
            "deviceType" to "1",
            "Cpdaily-Extension" to env.extensionHeader,
            "CpdailyInfo" to env.infoHeader,
        )
        val resp = send("POST", path = EP_SUBMIT, body = env.payload, extraHeaders = headers)
        val js = resp.json
        val raw = resp.text
        var ok = false
        var msg = raw.take(300)
        val inner = js?.optJSONObject("datas")
        val innerCode = inner?.opt("code")?.toString() ?: ""
        if (js != null && js.opt("code")?.toString() == "0" && (inner == null || innerCode == "0")) {
            ok = true
            msg = inner?.optString("message").orEmpty().ifBlank { js.optString("message").ifBlank { "提交成功" } }
        } else if (inner != null) {
            msg = inner.optString("message").ifBlank { js?.optString("message").orEmpty().ifBlank { msg } }
        } else if (js != null) {
            msg = js.optString("message").ifBlank { msg }
        }
        return SubmitResponse(ok, msg, js, resp.status)
    }

    companion object {
        const val ATT = "/wec-counselor-attendance-apps/student/attendance"
        const val EP_TODAY = "$ATT/getStuAttendacesInOneDay"
        const val EP_DETAIL = "$ATT/detailSignInstance"
        const val EP_POLICY = "$ATT/getUploadPolicy"
        const val EP_PREVIEW = "$ATT/previewAttachment"
        const val EP_SUBMIT = "$ATT/submitSign"
        const val H5_INDEX = "/wec-counselor-attendance-apps/student/mobileStudent/index.html"
    }
}

fun CpdailyConfig.campusUserAgent(): String =
    "Mozilla/5.0 (Linux; Android 13; PHK110 Build/SKQ1.221012.001; wv) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Version/4.0 Chrome/103.0.5060.129 Mobile Safari/537.36 " +
        "cpdaily/9.9.28 wisedu/9.9.28"

fun CpdailyConfig.campusModel(): String = "PHK110"
