package com.ptu.campus.youxi

import com.ptu.campus.util.HttpClients

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 页面生命周期可取消的查询接口集合。 */
internal interface YouxiApi {
    suspend fun userInfo(): YouxiResult<YouxiUser>
    suspend fun marketUser(): YouxiResult<YouxiMarketUser>
    suspend fun devices(deviceType: Int): YouxiResult<List<YouxiDevice>>
    suspend fun states(): YouxiResult<Map<Int, String>>
}

/**
 * 悠洗（xmulife / api.ulife.group）接口客户端：只读查询 + 下单、微信支付参数与启动。
 *
 * 鉴权只有一条路径：请求头 `authorization: Bearer <JWT>`。JWT 是 HS384、
 * 有效期 180 天的会话票据，由悠洗官方微信入口下发；本模块不伪造、不刷新它，
 * 只在校验（`/auth/user/info`）通过后使用。
 *
 * 查询类接口：账号信息、商城等级、周边洗烘设备、洗涤状态码表。
 * 下单链路（设备详情、查价、创建待支付订单、查支付状态、微信支付参数、提交启动）见 [YouxiOrderApi]；
 * 微信支付只调 `/washer/order/pay/v1`（payWay = 12，微信 APP 支付；H5 的 2 是公众号 JSAPI 参数，见 [WECHAT_PAY_WAY]）；
 * 余额支付同为这条通路（payWay = 1），扣主余额 + 赠金，是否到账仍以 `/washer/order/state` 为准；
 * 优惠券、会员卡、其他支付渠道与预约一律不调用。
 */
class YouxiClient(
    private val baseUrl: String = BASE_URL,
    private val token: String = "",
    private val http: OkHttpClient = defaultHttp(),
    /** 前端固定传 3（微信 H5 端口）；保留可配置以便服务端调整。 */
    private val displayPort: String = DEFAULT_DISPLAY_PORT,
) : YouxiApi, YouxiOrderApi {

    // ---------------- 只读接口 ----------------

    fun userInfoSync(): YouxiResult<YouxiUser> =
        call("/auth/user/info", JSONObject()) { data -> (data as? JSONObject)?.toUser() }

    fun marketUserSync(): YouxiResult<YouxiMarketUser> =
        call("/market/user/getMarketUserInfo", JSONObject()) { data ->
            (data as? JSONObject)?.toMarketUser()
        }

    fun devicesSync(deviceType: Int): YouxiResult<List<YouxiDevice>> =
        call("/washer/device/surround", surroundBody(deviceType)) { data ->
            parseDevices(data)
        }

    fun statesSync(): YouxiResult<Map<Int, String>> =
        call("/auth/tools/dictionary", JSONObject().put("group", STATE_GROUP)) { data ->
            parseStateDictionary(data)
        }

    override suspend fun userInfo(): YouxiResult<YouxiUser> =
        callAsync("/auth/user/info", JSONObject()) { data -> (data as? JSONObject)?.toUser() }

    override suspend fun marketUser(): YouxiResult<YouxiMarketUser> =
        callAsync("/market/user/getMarketUserInfo", JSONObject()) { data ->
            (data as? JSONObject)?.toMarketUser()
        }

    override suspend fun devices(deviceType: Int): YouxiResult<List<YouxiDevice>> =
        callAsync("/washer/device/surround", surroundBody(deviceType)) { data ->
            parseDevices(data)
        }

    override suspend fun states(): YouxiResult<Map<Int, String>> =
        callAsync("/auth/tools/dictionary", JSONObject().put("group", STATE_GROUP)) { data ->
            parseStateDictionary(data)
        }

    // ---------------- 下单与启动 ----------------

    override suspend fun deviceOffer(imei: String): YouxiResult<YouxiDeviceOffer> =
        callAsync("/washer/device/info/v1", JSONObject().put("imei", imei)) { data ->
            (data as? JSONObject)?.toDeviceOffer(imei)
        }

    override suspend fun orderPrice(imei: String, model: String): YouxiResult<Double> =
        callAsync("/washer/order/price/v1", priceBody(imei, model)) { data -> parseYouxiPrice(data) }

    override suspend fun createOrder(imei: String, model: String, orderMinutes: Int?): YouxiResult<String> =
        callAsync("/washer/order/create", createOrderBody(imei, model, orderMinutes)) { data ->
            parseYouxiOrderNumber(data)
        }

    override suspend fun orderState(orderNumber: String): YouxiResult<YouxiOrderStatus> =
        callAsync("/washer/order/state", JSONObject().put("orderNo", orderNumber)) { data ->
            (data as? JSONObject)?.toOrderStatus(orderNumber)
        }

    override suspend fun payOrder(orderNumber: String, payWay: Int): YouxiResult<YouxiWechatPay> =
        callAsync("/washer/order/pay/v1", payOrderBody(orderNumber, payWay)) { data -> parseYouxiWechatPay(data) }

    /**
     * 余额支付：`/washer/order/pay/v1 {orderNo, payWay:1, sellCouponPackageId:null}`。
     *
     * 成功的形态各版本不一（`data` 为 `true` / `1` / 订单对象 / `null`），这里只要求 `code == 1`；
     * 真正到账一律以随后 `/washer/order/state` 的 `payState == 1` 为准，不在本地把订单标成已支付。
     */
    override suspend fun payOrderWithBalance(orderNumber: String): YouxiResult<Boolean> =
        callAsync("/washer/order/pay/v1", payOrderBody(orderNumber, BALANCE_PAY_WAY)) {
            if (it == null || it == JSONObject.NULL || it is JSONObject || it is Boolean || it is Number) true else null
        }

    override suspend fun startDevice(imei: String, orderNumber: String, type: Int): YouxiResult<Boolean> =
        callAsync("/washer/operate/start", startBody(imei, orderNumber, type)) { data ->
            // 官方 H5 只看 code == 1；data 是 null 或对象都算已受理，没有布尔返回值。
            if (data == null || data == JSONObject.NULL || data is JSONObject) true else null
        }

    /** 查价：不传券（`couponId` 为空串），`isVirtualCoupon` 在 H5 为 undefined，序列化时省略。 */
    internal fun priceBody(imei: String, model: String): JSONObject = JSONObject()
        .put("imei", imei)
        .put("couponId", "")
        .put("model", model)

    /**
     * 创建订单的请求体，字段与 H5 `createOrder` 一致：
     * `orderMinutes` 在允许立即启动时是数字 0，否则是空串（不预约）；
     * 未选券包时 `sellCouponPackageId` 为 null、`isVirtualCoupon` 为 undefined（不发送）。
     */
    internal fun createOrderBody(imei: String, model: String, orderMinutes: Int?): JSONObject = JSONObject()
        .put("couponId", "")
        .put("model", model)
        .put("imei", imei)
        .put("orderMinutes", orderMinutes?.let { it as Any } ?: "")
        .put("remark", "")
        .put("sellCouponPackageId", JSONObject.NULL)

    /** 启动：与 H5 `startWasher` 一样原样带上路由 query `{imei, orderNumber, type, pageFrom}`。 */
    internal fun startBody(imei: String, orderNumber: String, type: Int): JSONObject = JSONObject()
        .put("imei", imei)
        .put("orderNumber", orderNumber)
        .put("type", type)
        .put("pageFrom", "mode-pay")

    /**
     * 取微信支付参数：`{orderNo, payWay, sellCouponPackageId:null}`。
     *
     * [payWay] 默认 12（微信 APP 支付），与 H5 `weChatPay(allPayWay[i].payWay)` 同一参数化写法：
     * H5 里传 2 拿到的是 `chooseWXPay` 用的 JSAPI 参数（prepay_id 绑 openid、签名字段是 `paySign`），
     * 原生 OpenSDK 的 `PayReq` 需要 APP 支付参数（`partnerId` + 按 `Sign=WXPay` 串签名），
     * 混用就会在微信侧回落「支付验证签名失败」。未选券包时 H5 的值为 undefined/null，序列化为 null。
     * 这里只请求参数，不扣余额、不改价；实际支付由用户在微信收银台确认。
     */
    internal fun payOrderBody(orderNumber: String, payWay: Int = WECHAT_PAY_WAY): JSONObject = JSONObject()
        .put("orderNo", orderNumber)
        .put("payWay", payWay)
        .put("sellCouponPackageId", JSONObject.NULL)

    // ---------------- 传输 ----------------

    private fun surroundBody(deviceType: Int): JSONObject = JSONObject()
        .put("deviceType", deviceType)
        .put("displayPort", displayPort)

    internal fun buildRequest(path: String, body: JSONObject): Request {
        require(path.startsWith("/")) { "path 必须以 / 开头" }
        val builder = Request.Builder()
            .url(baseUrl.trimEnd('/') + path)
            .header("Content-Type", JSON_CONTENT_TYPE)
            .header("Accept", "application/json, text/plain, */*")
            .header("User-Agent", USER_AGENT)
            .header("Origin", ORIGIN)
            .header("Referer", ORIGIN + "/")
            .post(body.toString().toRequestBody(JSON_CONTENT_TYPE.toMediaType()))
        // 没有令牌时不带 authorization 头：需要鉴权的接口会以 401 明确拒绝，
        // 不会被一个空 Bearer 糊成解析错误。令牌在这里统一去掉可能残留的「Bearer 」
        // 前缀再加一次，保证任何入口（粘贴、存储读回、构造参数）都不会发出双重前缀。
        val bare = normalizeToken(token)
        if (bare.isNotBlank()) builder.header("Authorization", "Bearer $bare")
        return builder.build()
    }

    private fun buildCall(path: String, body: JSONObject): Call =
        http.newCall(buildRequest(path, body))

    /**
     * 解析统一信封。悠洗的成功码是 `code == 1`，并且响应头会回吐新 token——
     * 这里只读业务体，不接管 token 刷新（本模块不保存服务端推送的令牌）。
     */
    private fun <T : Any> parseResponse(response: Response, parse: (Any?) -> T?): YouxiResult<T> {
        val text = response.body?.string().orEmpty()
        val envelope = runCatching { JSONObject(text) }.getOrNull()
        if (!response.isSuccessful) {
            val msg = envelope?.string("message").orEmpty()
            val unauthorized = response.code == 401 || response.code == 403
            return YouxiResult.Err(
                message = if (unauthorized) "登录已过期，请重新登录" else "悠洗服务返回错误：${msg.ifBlank { "HTTP ${response.code}" }}",
                code = envelope?.optInt("code"),
                unauthorized = unauthorized,
            )
        }
        if (envelope == null) {
            return YouxiResult.Err("悠洗服务返回了无法解析的数据，请稍后重试")
        }
        val code = if (envelope.has("code")) envelope.optInt("code", Int.MIN_VALUE) else Int.MIN_VALUE
        if (code == Int.MIN_VALUE) {
            return YouxiResult.Err("悠洗服务响应缺少状态码，请稍后重试")
        }
        if (code != SUCCESS_CODE) {
            // 悠洗把业务失败也放在 HTTP 200 里（例如「亲，你点的太快了」），必须看 code。
            val msg = envelope.string("message").ifBlank { "服务请求失败（$code）" }
            return YouxiResult.Err(
                message = msg,
                code = code,
                unauthorized = code == 401 || code == 403,
            )
        }
        val parsed = runCatching { parse(envelope.opt("data")) }.getOrNull()
        return if (parsed == null) {
            YouxiResult.Err("悠洗服务返回的数据格式异常，请稍后重试")
        } else {
            YouxiResult.Ok(parsed)
        }
    }

    private fun <T : Any> call(
        path: String,
        body: JSONObject,
        parse: (Any?) -> T?,
    ): YouxiResult<T> = try {
        buildCall(path, body).execute().use { response -> parseResponse(response, parse) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        networkError(e)
    }

    /** OkHttp 异步 Call 绑定协程生命周期：取消协程会立刻 cancel 底层请求。 */
    private suspend fun <T : Any> callAsync(
        path: String,
        body: JSONObject,
        parse: (Any?) -> T?,
    ): YouxiResult<T> = suspendCancellableCoroutine { continuation ->
        val call = try {
            buildCall(path, body)
        } catch (e: CancellationException) {
            continuation.resumeWithException(e)
            return@suspendCancellableCoroutine
        } catch (e: Exception) {
            continuation.resume(networkError(e))
            return@suspendCancellableCoroutine
        }
        continuation.invokeOnCancellation { runCatching { call.cancel() } }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isCancelled) return
                continuation.resume(networkError(e))
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isCancelled) {
                    response.close()
                    return
                }
                val result = try {
                    response.use { parseResponse(it, parse) }
                } catch (e: CancellationException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                    return
                } catch (e: Exception) {
                    networkError(e)
                }
                if (continuation.isActive) continuation.resume(result)
            }
        })
    }

    private fun networkError(error: Exception): YouxiResult.Err {
        val message = when (error) {
            is SocketTimeoutException -> "网络请求超时，请检查网络后重试"
            is UnknownHostException, is ConnectException -> "网络请求失败：请检查网络连接后重试"
            is SSLException -> "网络连接校验失败，请检查网络或稍后重试"
            is IOException -> "网络请求失败，请检查网络后重试"
            else -> "请求未完成，请稍后重试"
        }
        return YouxiResult.Err(message)
    }

    companion object {
        const val BASE_URL = "https://api.ulife.group"
        const val DEFAULT_DISPLAY_PORT = "3"
        const val STATE_GROUP = "WASHER_STATE"

        /** 悠洗以 1 为成功码（与常见 0 成功码相反）。 */
        const val SUCCESS_CODE = 1
        /**
         * H5 `allPayWay` 中「微信 APP 支付」（ico = wxAppPay）的 payWay。
         *
         * 原实现照抄 H5 的「微信公众号支付」= 2，服务端返回的是 `chooseWXPay` 的 JSAPI 参数
         * （prepay_id 绑定 openid、签名串按 JSAPI 拼），塞进 OpenSDK `PayReq` 必然报「支付验证签名失败」。
         */
        const val WECHAT_PAY_WAY = 12

        /** H5 的「微信公众号支付」；仅用于关闭 openid 场景的降级说明。 */
        const val WECHAT_JSAPI_PAY_WAY = 2

        /**
         * 余额支付（H5 `allPayWay` 里 ico = `yePay` 的那一项）。
         *
         * 与微信支付共用 `/washer/order/pay/v1`，只换 `payWay`；服务端直接扣主余额 + 赠金，
         * `data` 不再是 `payData` 而是成功标记，所以解析走 [YouxiClient.payOrderWithBalance]。
         */
        const val BALANCE_PAY_WAY = 1

        private const val ORIGIN = "https://wechat.ulife.group"
        private const val JSON_CONTENT_TYPE = "application/json;charset=UTF-8"
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Version/4.0 Chrome/120.0.0.0 Mobile Safari/537.36 MicroMessenger/8.0.80"

        internal fun defaultHttp(): OkHttpClient = HttpClients.builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()

        /** 令牌只接受 JWT 形态，避免把任意字符串当 Bearer 发出去。 */
        fun looksLikeToken(raw: String): Boolean {
            val value = raw.trim()
            if (value.length < MIN_TOKEN_LENGTH || value.length > MAX_TOKEN_LENGTH) return false
            if (value.any { it.isISOControl() || it.isWhitespace() }) return false
            val parts = value.split('.')
            return parts.size == 3 && parts.all { it.isNotEmpty() }
        }

        /** 从「Bearer xxx」/ 带引号的粘贴内容里取出裸 token。 */
        fun normalizeToken(raw: String): String = raw
            .trim()
            .removePrefix("\"").removeSuffix("\"")
            .trim()
            .let { if (it.startsWith("Bearer ", ignoreCase = true)) it.substring(7).trim() else it }
            .trim()

        private const val MIN_TOKEN_LENGTH = 40
        private const val MAX_TOKEN_LENGTH = 4096
    }
}

private const val MAX_DEVICES = 500

internal fun JSONObject.string(name: String): String {
    if (!has(name) || isNull(name)) return ""
    return optString(name, "").trim()
}

internal fun JSONObject.longOrZero(name: String): Long =
    if (!has(name) || isNull(name)) 0L else optString(name, "0").trim().toLongOrNull()
        ?: optDouble(name, 0.0).toLong()

internal fun JSONObject.intOrZero(name: String): Int =
    if (!has(name) || isNull(name)) 0 else optString(name, "0").trim().toIntOrNull()
        ?: optDouble(name, 0.0).toInt()

internal fun JSONObject.boolOrFalse(name: String): Boolean {
    if (!has(name) || isNull(name)) return false
    val raw = optString(name, "").trim()
    return when {
        raw.equals("true", ignoreCase = true) -> true
        raw.equals("false", ignoreCase = true) -> false
        else -> optBoolean(name, false)
    }
}

/** 多个候选键里任一为真即为真（服务端不同版本给 `balancePayDisabled` / `balance_off` 等）。 */
internal fun JSONObject.optBooleanLike(vararg names: String): Boolean =
    names.any { boolOrFalse(it) }

/** `/auth/user/info`：只保留脱敏手机号，响应里的明文 phone 不进入模型。 */
private fun JSONObject.toUser(): YouxiUser? {
    val id = longOrZero("id")
    val name = string("userName")
    if (id <= 0L && name.isBlank()) return null
    return YouxiUser(
        id = id,
        userName = name,
        maskedPhone = string("cellphone").ifBlank { maskPhoneFallback(string("phone")) },
        balance = string("balance"),
        giftBalance = string("giftBalance"),
        freshBalance = string("freshBalance"),
        /** H5 余额支付前会先查 `/auth/account/payway`，这里顺手保留同一开关（缺省视为可用）。 */
        balancePayDisabled = optBooleanLike("balancePayDisabled", "balance_off"),
        couponCount = intOrZero("couponCount"),
        rankName = string("rankName"),
        createTime = string("createTime"),
        lastTime = string("lastTime"),
    )
}

/** 服务端没给 `cellphone` 时才回退到本地脱敏，避免把明文号码带进内存模型。 */
internal fun maskPhoneFallback(phone: String): String {
    val digits = phone.filter { it.isDigit() }
    return if (digits.length == 11) "${digits.take(3)}****${digits.takeLast(4)}" else ""
}

private fun JSONObject.toMarketUser(): YouxiMarketUser = YouxiMarketUser(
    rankName = string("rankName"),
    couponCount = intOrZero("couponCount"),
)

private fun JSONObject.toDevice(): YouxiDevice? {
    val id = longOrZero("id")
    if (id <= 0L) return null
    return YouxiDevice(
        id = id,
        imei = string("imei"),
        areaCode = string("areaCode"),
        deviceName = string("deviceName"),
        deviceCode = string("deviceCode"),
        deviceType = intOrZero("deviceType"),
        model = string("model"),
        state = intOrZero("state"),
        workState = intOrZero("workState"),
        workStateName = string("workStateName"),
        errorState = string("errorState"),
        location = string("location"),
        building = string("building"),
        office = string("office"),
        branchOffice = string("branchOffice"),
        floor = intOrZero("floor"),
        roomNum = string("roomNum"),
        surplusTime = intOrZero("surplusTime").coerceAtLeast(0),
        orderCount = intOrZero("orderCount"),
        isForbidden = boolOrFalse("isForbidden"),
        forbiddenMessage = string("forbiddenMessage"),
        orderReminder = string("orderReminder"),
        notice = string("notice1"),
        estimatedFinishTime = string("estimatedFinishTime"),
    )
}

/**
 * `/washer/device/surround`：`data` 是设备数组。
 *
 * 实测「附近没有设备」时服务端返回 `data: null` 而不是 `[]`——
 * 必须当成空列表（成功的空结果），否则一次正常的「本层没有机器」会被显示成解析失败。
 */
private fun parseDevices(data: Any?): List<YouxiDevice>? {
    if (data == null || data == JSONObject.NULL) return emptyList()
    val arr = data as? JSONArray ?: return null
    val out = ArrayList<YouxiDevice>(arr.length().coerceAtMost(MAX_DEVICES))
    for (i in 0 until arr.length()) {
        if (out.size >= MAX_DEVICES) break
        val obj = arr.optJSONObject(i) ?: continue
        obj.toDevice()?.let { out.add(it) }
    }
    return out
}

/**
 * `/auth/tools/dictionary`：`data` 是 `[{groupName,paramName,paramValue}]`。
 * 数组为空时不返回空表，而是回退到内置码表（见 [YouxiStateDict.parseDictionary]）。
 */
private fun parseStateDictionary(data: Any?): Map<Int, String>? {
    val arr = data as? JSONArray ?: return null
    val rows = ArrayList<Pair<String, String>>(arr.length())
    for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        rows.add(obj.string("paramName") to obj.string("paramValue"))
    }
    return YouxiStateDict.parseDictionary(rows)
}
