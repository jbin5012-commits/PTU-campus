package com.ptu.campus.wanxiao.qr

import com.ptu.campus.util.HttpClients

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.floor

/**
 * 从原生虚拟卡协议整理出的 TSM 请求/响应规则。这里不执行登录，也不持久化材料。
 *
 * 一次取料需要两个请求：TSM01008/GetFingerInfo 取得当前账号的卡片序列号，
 * getNewCapecKey 以该四字节序列号换取 d/e 密钥和 t3 分钟窗口。它是独立于
 * Frida 桥的本机纯 HTTP 路径；调用方负责从已登录会话提供下面这些档案字段。
 */
data class WanxiaoTsmProfile(
    val sessionId: String,
    val asn: String,
    val customerId: String,
    val imei: String,
    val msisdn: String,
    val customerCode: String = "1355",
    val appVersion: Int = 1050836101,
    val mobileModel: String = "PHK110",
    val osName: String = "android 13",
    val partner: Int = 1,
    val iccid: String = "",
) {
    fun validate() {
        require(sessionId.isNotBlank() && sessionId.none { it.isWhitespace() })
        require(asn.matches(Regex("\\d+")) && customerId.matches(Regex("\\d+")))
        require(asn.toULong() > 0UL)
        require(customerCode.matches(Regex("\\d+")) && partner >= 0)
        require(imei.isNotBlank() && msisdn.isNotBlank() && mobileModel.isNotBlank() && osName.isNotBlank())
    }

    /** 与已观察官方请求一致的紧凑指纹 JSON。asn 在内层是 16 位大写十六进制。 */
    fun fingerprintData(): String = JSONObject().apply {
        put("asn", "%016X".format(Locale.US, asn.toLong()))
        put("customerid", customerId)
        put("deviceid", "02$customerCode$customerId$imei")
    }.toString()

    fun commonFields(): JSONObject = JSONObject().apply {
        put("appVersion", appVersion)
        put("customerCode", customerCode)
        put("imei", imei)
        put("mobileModel", mobileModel)
        put("msisdn", msisdn)
        put("os", osName)
        put("partner", partner)
        put("sessionId", sessionId)
    }
}

/** 原生码引擎消费的密钥材料。toString 不包含密钥，仍应只驻留内存。 */
class WanxiaoTsmMaterial(
    val dKey: ByteArray,
    val eKey: ByteArray,
    val t3Minutes: Double,
    val t2: Int,
    val serverTime: String,
    val version: String,
) {
    override fun toString(): String =
        "WanxiaoTsmMaterial(dKey=<redacted>, eKey=<redacted>, t3Minutes=$t3Minutes, t2=$t2, serverTime=$serverTime, version=$version)"
}

class WanxiaoTsmProvision(val material: WanxiaoTsmMaterial, val snr: ByteArray) {
    override fun toString(): String = "WanxiaoTsmProvision(material=$material, snr=<redacted>)"
}

class WanxiaoTsmRemoteException(val code: String, remoteMessage: String = "") :
    IllegalStateException("TSM 拒绝请求 ($code): ${remoteMessage.take(160)}")

fun interface WanxiaoTsmTransport {
    /** 仅返回 HTTP 200 的响应正文，最多 64 KiB；失败抛异常且不要附带请求体。 */
    fun post(url: String, jsonBody: String, headers: Map<String, String>): String
}

object WanxiaoTsmProtocol {
    const val URL = "https://vmcard.17wanxiao.com/tsm_iface/app_service.action"
    private const val MAX_RESPONSE_CHARS = 64 * 1024
    private val HEX32 = Regex("[0-9a-fA-F]{32}")
    private val HEX8 = Regex("[0-9a-fA-F]{8}")
    private val TIME16 = Regex("\\d{16}")

    /** FastJSON 保留字段插入顺序；手写串避免不同 org.json 实现的 HashMap 顺序差异。 */
    private fun ordered(vararg fields: Pair<String, Any?>): String = fields.joinToString(",", "{", "}") { (key, value) ->
        JSONObject.quote(key) + ":" + when (value) {
            is String -> JSONObject.quote(value)
            is Number, is Boolean -> value.toString()
            else -> throw IllegalArgumentException("unsupported wire value")
        }
    }

    fun fingerprintBody(p: WanxiaoTsmProfile): String {
        p.validate()
        return ordered(
            "appVersion" to p.appVersion, "asn" to p.asn.toBigInteger().toString(),
            "command" to "TSM01008", "customerCode" to p.customerCode,
            "data" to p.fingerprintData(), "imei" to p.imei, "mobileModel" to p.mobileModel,
            "msisdn" to p.msisdn, "os" to p.osName, "partner" to p.partner,
            "service" to "GetFingerInfo", "sessionId" to p.sessionId,
        )
    }

    /**
     * 独立取料前的卡同步请求，字段与官方 updateVCardInfo 的 FastJSON 序列化一致。
     * 独立会话解除 110001「卡信息异常」需要这一步，不能与通用 TSM 信封混用。
     */
    fun syncBody(p: WanxiaoTsmProfile): String {
        p.validate()
        return ordered(
            "appVersion" to p.appVersion, "command" to "updateVCardInfo",
            "customerCode" to p.customerCode,
            "deviceid" to "02${p.customerCode}${p.customerId}${p.imei}",
            "iccid" to p.iccid, "imei" to p.imei, "msisdn" to p.msisdn,
            "partner" to 0, "sessionId" to p.sessionId,
        )
    }

    fun keyBody(p: WanxiaoTsmProfile, snr: ByteArray): String {
        p.validate()
        require(snr.size == 4)
        return ordered(
            "appVersion" to p.appVersion, "customerCode" to p.customerCode,
            "imei" to p.imei, "mobileModel" to p.mobileModel, "msisdn" to p.msisdn,
            "os" to p.osName, "partner" to p.partner, "sessionId" to p.sessionId,
            "command" to "getNewCapecKey",
            "cardsnr" to snr.joinToString("") { "%02X".format(Locale.US, it) },
        )
    }

    fun fingerprintRequest(p: WanxiaoTsmProfile): JSONObject {
        p.validate()
        return p.commonFields().apply {
            put("asn", p.asn.toBigInteger().toString())
            put("command", "TSM01008")
            put("service", "GetFingerInfo")
            put("data", p.fingerprintData())
        }
    }

    fun keyRequest(p: WanxiaoTsmProfile, snr: ByteArray): JSONObject {
        p.validate()
        require(snr.size == 4)
        return p.commonFields().apply {
            put("command", "getNewCapecKey")
            put("cardsnr", snr.joinToString("") { "%02X".format(Locale.US, it) })
        }
    }

    private fun responseObject(text: String): JSONObject {
        require(text.length <= MAX_RESPONSE_CHARS) { "TSM 响应超过大小限制" }
        val obj = JSONObject(text)
        if (!obj.has("resultCode") || obj.optInt("resultCode", Int.MIN_VALUE) != 0) {
            throw WanxiaoTsmRemoteException(obj.optString("resultCode", "missing"), obj.optString("resultMessage", ""))
        }
        return obj
    }

    fun parseFingerprint(text: String): ByteArray {
        val outer = responseObject(text)
        val raw = outer.opt("data")
        val inner = when (raw) {
            is String -> JSONObject(raw)
            is JSONObject -> raw
            else -> throw IllegalStateException("GetFingerInfo data 无效")
        }
        val result = inner.opt("RESULT")?.toString()
        if (result != "100") {
            throw WanxiaoTsmRemoteException(result ?: "missing", inner.optString("MSG", ""))
        }
        val snrHex = inner.optJSONObject("BODY")?.optString("SCARDSNR", "") ?: ""
        require(HEX8.matches(snrHex)) { "GetFingerInfo 返回的卡片序列号无效" }
        return snrHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    /** 解析 updateVCardInfo；返回的串号必须用于后续 getNewCapecKey。 */
    fun parseSync(text: String): WanxiaoTsmProvision {
        val outer = responseObject(text)
        val raw = outer.opt("data")
        val inner = when (raw) {
            is String -> JSONObject(raw)
            is JSONObject -> raw
            null -> outer
            else -> throw IllegalStateException("updateVCardInfo data 无效")
        }
        if (inner.has("RESULT") && inner.opt("RESULT")?.toString() != "100") {
            throw WanxiaoTsmRemoteException(inner.opt("RESULT")?.toString() ?: "missing", inner.optString("MSG", ""))
        }
        val card = inner.optJSONObject("BODY") ?: inner
        val snrHex = card.optString("SCARDSNR", "").ifEmpty { card.optString("scardsnr", "") }
        require(HEX8.matches(snrHex)) { "updateVCardInfo 返回的卡片序列号无效" }
        // 同步成功后密钥仍必须向 getNewCapecKey 获取；零填充占位物不用于生成。
        return WanxiaoTsmProvision(
            WanxiaoTsmMaterial(ByteArray(16), ByteArray(16), 0.0, 0, "", ""),
            snrHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray(),
        )
    }

    fun parseKey(text: String): WanxiaoTsmMaterial {
        val obj = responseObject(text)
        val dHex = obj.optString("d", "")
        val eHex = obj.optString("e", "")
        require(HEX32.matches(dHex) && HEX32.matches(eHex)) { "getNewCapecKey 返回的密钥编码无效" }
        val t2Value = obj.opt("t2")
        require(t2Value is Int) { "getNewCapecKey 返回的 t2 无效" }
        val t3Value = obj.opt("t3") as? Number
        val t3 = t3Value?.toDouble() ?: Double.NaN
        require(t3.isFinite() && t3 > 0.0) { "getNewCapecKey 返回的 t3 窗口无效" }
        val time = obj.opt("time") as? String ?: throw IllegalArgumentException("getNewCapecKey 时间无效")
        val version = obj.opt("version") as? String ?: throw IllegalArgumentException("getNewCapecKey 版本无效")
        parseServerTimeMs(time)
        return WanxiaoTsmMaterial(hex(dHex), hex(eHex), t3, t2Value, time, version)
    }

    /** 官方时间格式为上海时区 yyyyMMddHHmmssCC；最后两位为厘秒。 */
    fun parseServerTimeMs(value: String): Long {
        require(TIME16.matches(value)) { "TSM 时间必须是 16 位数字" }
        val local = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("Asia/Shanghai")
        }
        return local.parse(value.substring(0, 14))!!.time + value.substring(14, 16).toInt() * 10L
    }

    /** 粗估服务端减本机时钟偏移；假定时间戳在返程中生成，扣掉往返的一半。 */
    fun estimateClockOffsetMs(material: WanxiaoTsmMaterial, localReceiveMs: Long, roundTripMs: Long = 0L): Long {
        require(localReceiveMs >= 0L && roundTripMs >= 0L)
        return parseServerTimeMs(material.serverTime) + roundTripMs / 2L - localReceiveMs
    }

    private fun hex(value: String): ByteArray =
        ByteArray(value.length / 2) { i -> value.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
}

private class WanxiaoTsmOkHttpTransport : WanxiaoTsmTransport {
    private val json = "application/json; charset=utf-8".toMediaType()
    private val http = HttpClients.builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    override fun post(url: String, jsonBody: String, headers: Map<String, String>): String {
        val builder = Request.Builder().url(url).post(jsonBody.toRequestBody(json))
        headers.forEach { (name, value) -> builder.header(name, value) }
        return http.newCall(builder.build()).execute().use { response ->
            check(response.code == 200) { "TSM HTTP ${response.code}" }
            val body = response.body ?: error("TSM 空响应")
            val out = ByteArrayOutputStream()
            body.byteStream().use { input -> copyLimited(input, out) }
            out.toString(Charsets.UTF_8.name())
        }
    }

    private fun copyLimited(input: InputStream, output: ByteArrayOutputStream) {
        val block = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(block)
            if (n < 0) break
            total += n
            check(total <= 64 * 1024) { "TSM 响应超过大小限制" }
            output.write(block, 0, n)
        }
    }
}

/**
 * 最小两请求 TSM 材料客户端。阻塞式调用应由调用方放在 IO 线程；它不保存响应，
 * 也不打印包含 session、密钥或卡号的异常消息。
 */
class WanxiaoTsmClient(
    private val profile: WanxiaoTsmProfile,
    private val transport: WanxiaoTsmTransport = WanxiaoTsmOkHttpTransport(),
) {
    private val headers = mapOf(
        "Accept" to "application/json",
        "Content-Type" to "application/json; charset=utf-8",
        "User-Agent" to "Android client",
    )

    fun fetchFingerprint(): ByteArray = try {
        val body = WanxiaoTsmProtocol.fingerprintBody(profile)
        WanxiaoTsmProtocol.parseFingerprint(transport.post(WanxiaoTsmProtocol.URL, body, headers))
    } catch (e: WanxiaoTsmRemoteException) {
        throw e
    } catch (e: Exception) {
        throw IllegalStateException("TSM 指纹请求失败: ${e.javaClass.simpleName}")
    }

    fun fetchKey(snr: ByteArray): WanxiaoTsmMaterial = try {
        val body = WanxiaoTsmProtocol.keyBody(profile, snr)
        WanxiaoTsmProtocol.parseKey(transport.post(WanxiaoTsmProtocol.URL, body, headers))
    } catch (e: WanxiaoTsmRemoteException) {
        throw e
    } catch (e: Exception) {
        throw IllegalStateException("TSM 密钥请求失败: ${e.javaClass.simpleName}")
    }

    /** 独立取料的刷新步骤：同步卡记录后，用新串号请求材料。 */
    fun syncCard(): WanxiaoTsmProvision = try {
        WanxiaoTsmProtocol.parseSync(
            transport.post(WanxiaoTsmProtocol.URL, WanxiaoTsmProtocol.syncBody(profile), headers),
        )
    } catch (e: WanxiaoTsmRemoteException) {
        throw e
    } catch (e: Exception) {
        throw IllegalStateException("TSM 卡同步失败: ${e.javaClass.simpleName}")
    }

    fun provision(): WanxiaoTsmProvision = try {
        val snr = fetchFingerprint()
        val material = fetchKey(snr)
        WanxiaoTsmProvision(material, snr)
    } catch (e: WanxiaoTsmRemoteException) {
        throw e
    }
}
