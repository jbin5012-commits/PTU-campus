package com.ptu.campus.pangguai

import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 胖乖生活（com.qiekj.user）只读接口客户端。
 *
 * 只实现登录与设备查询所需的接口；不包含解锁、下单、支付或设备控制。
 * 普通请求签名与原 App 的 HeadInterceptor 一致，所有会改变设备/订单状态的接口均未接入。
 */
class PangguaiClient(
    private val baseUrl: String = BASE_URL,
    private val token: String = "",
    private val http: OkHttpClient = defaultHttp(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val brand: String = "OnePlus",
    private val androidRelease: String = "14",
    private val deviceId: String = "",
) {
    // ---------------- 登录 ----------------

    fun needCaptcha(phone: String): PangguaiResult<Boolean> =
        call("/captcha/isNeedCaptcha", loginParams(phone)) { data ->
            if (data !is JSONObject || !data.has("needCaptcha")) return@call null
            data.optBoolean("needCaptcha", false)
        }

    fun checkCaptcha(phone: String, verifyParam: String): PangguaiResult<Boolean> {
        if (verifyParam.isBlank()) return PangguaiResult.Err("安全验证结果为空，请重试")
        return call(
            "/captcha/checkCaptchaValid",
            loginParams(phone) + ("captchaVerifyParam" to verifyParam),
        ) { data ->
            if (data !is JSONObject || !data.has("result")) return@call null
            data.optBoolean("result", false)
        }
    }

    /** 仅在 needCaptcha=false 或 checkCaptcha 已通过后调用。 */
    fun sendSmsCode(phone: String): PangguaiResult<String> =
        call("/common/sms/sendCode/captcha", loginParams(phone)) { "sent" }

    fun login(phone: String, smsCode: String): PangguaiResult<PangguaiLogin> =
        call(
            "/user/reg",
            listOf(
                "channel" to "android_app",
                "phone" to phone,
                "verify" to smsCode,
            ),
        ) { data ->
            if (data !is JSONObject) return@call null
            val token = data.text("token")
            if (token.isBlank()) return@call null
            PangguaiLogin(
                token = token,
                newRegister = data.optBoolean("newRegister", false),
                forcedBind = data.optBoolean("forcedBind", false),
            )
        }

    // ---------------- 设备只读查询 ----------------

    fun scan(key: String, value: String): PangguaiResult<PangguaiScan> =
        call("/goods/scan/v2", listOf(key to value)) { data ->
            (data as? JSONObject)?.toScan()
        }

    fun goodsDetails(goodsId: String): PangguaiResult<PangguaiGoods> =
        call("/goods/normal/details", listOf("goodsId" to goodsId)) { data ->
            (data as? JSONObject)?.toGoods()
        }

    fun attachList(goodsId: String): PangguaiResult<List<PangguaiAttachItem>> =
        call("/goods/attachList/v3", listOf("goodsId" to goodsId)) { data ->
            val arr = data as? JSONArray ?: return@call null
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.text("name")
                    if (name.isBlank()) continue
                    add(
                        PangguaiAttachItem(
                            name = name,
                            price = obj.text("price"),
                            description = obj.text("description"),
                            categoryName = obj.text("categoryName"),
                            tags = obj.text("tags"),
                        ),
                    )
                }
            }
        }

    fun canUseList(goodsId: String): PangguaiResult<List<PangguaiReserve>> =
        call("/appointNew/canUseList", listOf("goodsId" to goodsId)) { data ->
            val obj = data as? JSONObject ?: return@call null
            val arr = obj.optJSONArray("items") ?: return@call emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val name = item.text("functionName")
                    if (name.isBlank()) continue
                    add(
                        PangguaiReserve(
                            functionName = name,
                            functionDescribe = item.text("functionDescribe"),
                            shopName = item.text("shopName"),
                            deviceName = item.text("deviceName"),
                            price = item.text("price"),
                            needMinutes = item.text("needMinutes"),
                        ),
                    )
                }
            }
        }

    // ---------------- 签名与传输 ----------------

    internal data class SignedRequest(
        val url: String,
        val headers: Map<String, String>,
        val body: String,
    )

    internal fun signedRequest(
        path: String,
        fields: List<Pair<String, String>>,
        timestamp: Long = clock(),
    ): SignedRequest {
        require(path.startsWith("/")) { "path 必须以 / 开头" }
        val ts = timestamp.toString()
        val sign = sha256Hex(
            "appSecret=$APP_SECRET&channel=android_app&timestamp=$ts&token=$token" +
                "&version=$APP_VERSION&$path",
        )
        val form = FormBody.Builder()
        fields.forEach { (name, value) -> form.add(name, value) }
        // 原客户端拦截器在表单末尾追加 token；签名里的 token 也来自同一个会话值。
        if (token.isNotBlank()) form.add("token", token)
        val body = form.build()
        val headers = linkedMapOf(
            "Authorization" to token,
            "Version" to APP_VERSION,
            "channel" to "android_app",
            "phoneBrand" to brand,
            "deviceId" to deviceId,
            "timestamp" to ts,
            "sign" to sign,
            "User-Agent" to "QEUser/$APP_VERSION (com.qiekj.user; build:$APP_BUILD; " +
                "Android $androidRelease; userChannel:android_app; version:$APP_VERSION) OkHttp/4.12.0",
            "Content-Type" to FORM_CONTENT_TYPE,
        )
        return SignedRequest(
            url = baseUrl.trimEnd('/') + path,
            headers = headers,
            body = body.let { formBody ->
                val buffer = okio.Buffer()
                formBody.writeTo(buffer)
                buffer.readUtf8()
            },
        )
    }

    private fun <T : Any> call(
        path: String,
        fields: List<Pair<String, String>>,
        parse: (Any?) -> T?,
    ): PangguaiResult<T> {
        return try {
            val signed = signedRequest(path, fields)
            val builder = Request.Builder().url(signed.url)
            signed.headers.forEach { (name, value) -> builder.header(name, value) }
            val form = FormBody.Builder()
                .apply { fields.forEach { (name, value) -> add(name, value) } }
                .apply { if (token.isNotBlank()) add("token", token) }
                .build()
            val request = builder.post(form).build()
            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                val envelope = runCatching { JSONObject(text) }.getOrNull()
                if (!response.isSuccessful) {
                    val msg = envelope?.text("msg").orEmpty()
                    val detail = msg.ifBlank { "HTTP ${response.code}" }
                    return PangguaiResult.Err(
                        message = if (response.code == 401) "登录已过期，请重新登录" else "胖乖服务返回错误：$detail",
                        code = envelope?.optInt("code"),
                        unauthorized = response.code == 401 || envelope?.optInt("code") == 401,
                    )
                }
                if (envelope == null) {
                    return PangguaiResult.Err("胖乖服务返回了无法解析的数据，请稍后重试")
                }
                val code = envelope.optInt("code", Int.MIN_VALUE)
                if (code == Int.MIN_VALUE) {
                    return PangguaiResult.Err("胖乖服务响应缺少状态码，请稍后重试")
                }
                if (code != 0) {
                    val msg = envelope.text("msg").ifBlank { "服务请求失败（$code）" }
                    return PangguaiResult.Err(
                        message = msg,
                        code = code,
                        unauthorized = code == 401,
                    )
                }
                val parsed = runCatching { parse(envelope.opt("data")) }.getOrNull()
                if (parsed == null) {
                    PangguaiResult.Err("胖乖服务返回的数据格式异常，请稍后重试")
                } else {
                    PangguaiResult.Ok(parsed)
                }
            }
        } catch (e: Exception) {
            PangguaiResult.Err("网络请求失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun loginParams(phone: String): List<Pair<String, String>> = listOf(
        "phone" to phone,
        "businessType" to "ACCOUNT_AUTHORIZATION",
        "authorizationClientType" to "401",
    )

    companion object {
        const val BASE_URL = "https://userapi.qiekj.com"
        const val APP_VERSION = "1.153.0"
        const val APP_BUILD = "405"
        private const val FORM_CONTENT_TYPE = "application/x-www-form-urlencoded;charset=UTF-8"
        private const val SECRET_ENCODED = "bkZVOXBiRzhZUW9BZTFrRmgrRTdleXJkbFNMZ2x3RUplQTB3d0hCMWo1bz0="
        private val APP_SECRET = String(
            java.util.Base64.getDecoder().decode(SECRET_ENCODED),
            Charsets.UTF_8,
        )

        internal fun sha256Hex(text: String): String {
            val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            val out = CharArray(bytes.size * 2)
            val digits = "0123456789abcdef"
            bytes.forEachIndexed { i, b ->
                val v = b.toInt() and 0xff
                out[i * 2] = digits[v ushr 4]
                out[i * 2 + 1] = digits[v and 0x0f]
            }
            return String(out)
        }

        private fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()

        /** 只接受胖乖实际使用的设备码字段，避免把任意二维码内容当作接口参数。 */
        val SCAN_KEYS = listOf("NQT", "IMEI", "SN", "goodsId")
    }
}

private fun JSONObject.text(name: String): String {
    if (!has(name) || isNull(name)) return ""
    return optString(name, "").trim()
}

private fun JSONObject.toScan(): PangguaiScan? {
    val id = text("id")
    if (id.isBlank()) return null
    return PangguaiScan(
        id = id,
        categoryCode = text("categoryCode"),
        categoryName = text("categoryName"),
        type = text("type"),
        shopId = text("shopId"),
        shopCanReserve = optBoolean("shopCanReserve", false),
    )
}

private fun JSONObject.toGoods(): PangguaiGoods? {
    val goodsId = text("goodsId")
    if (goodsId.isBlank() && text("name").isBlank()) return null
    val pays = mutableListOf<Int>()
    val arr = optJSONArray("payTypes")
    if (arr != null) {
        for (i in 0 until arr.length()) {
            val value = arr.optString(i, "").toIntOrNull() ?: continue
            pays.add(value)
        }
    }
    return PangguaiGoods(
        goodsId = goodsId,
        name = text("name"),
        categoryCode = text("categoryCode"),
        brandName = text("brandName"),
        orgName = text("orgName"),
        shopId = text("shopId"),
        machineId = text("machineId"),
        goodsType = text("goodsType"),
        payTypes = pays,
        isBluetooth = optInt("isBluetooth", 0),
        isReserve = optInt("isReserve", 0),
        remainTime = optInt("remainTime", 0),
        deviceErrorCode = text("deviceErrorCode"),
        deviceErrorMsg = text("deviceErrorMsg"),
        announcementContent = text("announcementContent"),
        serviceTelephone = text("serviceTelephone"),
    )
}
