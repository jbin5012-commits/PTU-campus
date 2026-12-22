package com.ptu.campus.pangguai

import com.ptu.campus.util.HttpClients

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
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
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 只读设备查询所需的可取消接口；实现不得自动重试会发送短信或登录的请求。 */
internal interface PangguaiApi {
    suspend fun scanDevice(key: String, value: String): PangguaiResult<PangguaiScan>
    suspend fun deviceDetails(goodsId: String): PangguaiResult<PangguaiGoods>
    suspend fun deviceAttachments(goodsId: String): PangguaiResult<List<PangguaiAttachItem>>
    suspend fun deviceReserves(goodsId: String): PangguaiResult<List<PangguaiReserve>>
    suspend fun deviceHealth(goodsId: String): PangguaiResult<PangguaiHealth>
    suspend fun deviceLastOrder(goodsId: String): PangguaiResult<PangguaiLastOrder>
    /** 洗烘可售规格（下单前的 `skuId` 来源）。 */
    suspend fun deviceSkus(goodsId: String): PangguaiResult<List<PangguaiSku>> =
        PangguaiResult.Err("当前接口实现不支持规格查询")
}

/**
 * 会改变设备/订单状态的写接口。与只读接口分开：所有写请求都要求 [PangguaiLocation]，
 * 因为解锁与下单必须带 `orderRiskSign`（风控签名），而风控签名依赖 lat/lng/imei/categoryCode。
 */
internal interface PangguaiOrderApi {
    suspend fun unlockWater(goodsId: String, skuId: String, payType: Int, location: PangguaiLocation): PangguaiResult<PangguaiOrder>
    suspend fun unlockShower(goodsId: String, skuId: String, payType: Int, location: PangguaiLocation): PangguaiResult<PangguaiOrder>
    suspend fun previewOrder(goodsId: String, skuId: String, location: PangguaiLocation): PangguaiResult<PangguaiOrder>
    suspend fun createOrder(goodsId: String, skuId: String, location: PangguaiLocation): PangguaiResult<PangguaiOrder>
    suspend fun endWater(goodsId: String): PangguaiResult<String>
    suspend fun endShower(goodsId: String, orderNo: String): PangguaiResult<String>
    suspend fun msgSync(msgId: String): PangguaiResult<String>

    /**
     * `/pay/unify/pay`（官方 walletPay）：`{orderNo, payType}`，余额支付（官方枚举 2）当场扣款；
     * `payType` 必须用官方 `PayTypeEnum` 码（2=余额、32=微信、13=支付宝），不是悠洗的 payWay。
     */
    suspend fun payUnified(orderNo: String, payType: Int): PangguaiResult<PangguaiOrder>

    /** `/machine/device_is_start`：余额支付后轮询确认设备是否已启动。 */
    suspend fun deviceIsStart(orderNo: String): PangguaiResult<Boolean>
}

/**
 * 风控签名所需的设备侧事实。
 *
 * 原 App 由定位 SDK 与 OAID 生成；本应用不申请定位权限时传 [NO_LOCATION]，
 * 服务端在一些机房（`needLocation=false`）接受空坐标，否则会明确拒绝并要求补坐标。
 */
data class PangguaiLocation(
    val imei: String,
    val lat: String = "",
    val lng: String = "",
    val categoryCode: String = "",
) {
    val hasCoordinates: Boolean
        get() = lat.isNotBlank() && lng.isNotBlank()

    companion object {
        val NO_LOCATION = PangguaiLocation(imei = "")

        /**
         * 把扫描到的设备标识映射成风控 `imei`：原 App 用 `IMEI`/`SN` 字段，回落到 `goodsId`
         * （服务端对洗烘设备也接受 goodsId 作为设备指纹）。
         */
        fun of(target: PangguaiTarget, goodsId: String, lat: String = "", lng: String = "", categoryCode: String = "") =
            PangguaiLocation(
                imei = target.value.ifBlank { goodsId },
                lat = lat,
                lng = lng,
                categoryCode = categoryCode,
            )
    }
}

/** 登录相关请求的取消接口；只有协程取消会终止 Call，不做任何业务失败自动重试。 */
internal interface PangguaiAuthApi {
    suspend fun needCaptchaAsync(phone: String): PangguaiResult<Boolean>
    suspend fun checkCaptchaAsync(phone: String, verifyParam: String): PangguaiResult<Boolean>
    suspend fun sendSmsCodeAsync(phone: String): PangguaiResult<String>
    suspend fun loginAsync(phone: String, smsCode: String): PangguaiResult<PangguaiLogin>
}

/**
 * 胖乖生活（com.qiekj.user）接口客户端。
 *
 * 覆盖登录、设备只读查询、解锁/下单、余额支付（`/pay/unify/pay`）与设备启动确认；
 * 微信/支付宝通道的第三方支付参数（prePay）仍未接入，那两条路仍需在官方小程序里完成。
 * 普通请求签名与原 App 的 HeadInterceptor 一致，会改变设备/订单状态的接口只在确认后调用。
 */
class PangguaiClient(
    private val baseUrl: String = BASE_URL,
    private val token: String = "",
    private val http: OkHttpClient = defaultHttp(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val brand: String = "OnePlus",
    private val androidRelease: String = "14",
    private val deviceId: String = "",
) : PangguaiApi, PangguaiOrderApi, PangguaiAuthApi {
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
            parseAttachments(data)
        }

    fun canUseList(goodsId: String): PangguaiResult<List<PangguaiReserve>> =
        call("/appointNew/canUseList", listOf("goodsId" to goodsId)) { data ->
            parseReserves(data)
        }

    fun checkDeviceStatus(goodsId: String): PangguaiResult<PangguaiHealth> =
        call("/trade/check_device_status", listOf("goodsId" to goodsId)) { data ->
            (data as? JSONObject)?.toHealth()
        }

    fun lastOrder(goodsId: String): PangguaiResult<PangguaiLastOrder> =
        call("/shower/goods/lastOrder", listOf("goodsId" to goodsId)) { data ->
            (data as? JSONObject)?.toLastOrder()
        }

    /** `/goods/normal/skus`：洗烘下单要的 `skuId`（价格、单位、是否可售）。 */
    fun skus(goodsId: String): PangguaiResult<List<PangguaiSku>> =
        call("/goods/normal/skus", listOf("goodsId" to goodsId)) { data -> parseSkus(data) }

    // ---------------- 可取消的设备只读查询（供页面生命周期使用） ----------------

    override suspend fun scanDevice(key: String, value: String): PangguaiResult<PangguaiScan> =
        callAsync("/goods/scan/v2", listOf(key to value)) { data ->
            (data as? JSONObject)?.toScan()
        }

    override suspend fun deviceDetails(goodsId: String): PangguaiResult<PangguaiGoods> =
        callAsync("/goods/normal/details", listOf("goodsId" to goodsId)) { data ->
            (data as? JSONObject)?.toGoods()
        }

    override suspend fun deviceAttachments(goodsId: String): PangguaiResult<List<PangguaiAttachItem>> =
        callAsync("/goods/attachList/v3", listOf("goodsId" to goodsId)) { data ->
            parseAttachments(data)
        }

    override suspend fun deviceReserves(goodsId: String): PangguaiResult<List<PangguaiReserve>> =
        callAsync("/appointNew/canUseList", listOf("goodsId" to goodsId)) { data ->
            parseReserves(data)
        }

    override suspend fun deviceHealth(goodsId: String): PangguaiResult<PangguaiHealth> =
        callAsync("/trade/check_device_status", listOf("goodsId" to goodsId)) { data ->
            (data as? JSONObject)?.toHealth()
        }

    override suspend fun deviceLastOrder(goodsId: String): PangguaiResult<PangguaiLastOrder> =
        callAsync("/shower/goods/lastOrder", listOf("goodsId" to goodsId)) { data ->
            (data as? JSONObject)?.toLastOrder()
        }

    override suspend fun deviceSkus(goodsId: String): PangguaiResult<List<PangguaiSku>> =
        callAsync("/goods/normal/skus", listOf("goodsId" to goodsId)) { data -> parseSkus(data) }

    // ---------------- 附近设备（只读） ----------------
    //
    // 这三个方法只做「发请求 + 丢给 PangguaiNearby 里的解析器」，不含任何业务判断：
    // 排序、去重、空列表成因都在 PangguaiNearby.kt 里，方便 JVM 单测直接覆盖。

    /** `/shower/goods/lastOrder`（目录 `last-order`）：用户上一次用过的设备，用来反推门店号。 */
    suspend fun recentDeviceAsync(): PangguaiResult<PangguaiLastOrder> =
        callAsync("/shower/goods/lastOrder", emptyList()) { data ->
            (data as? JSONObject)?.toLastOrder()
        }

    /**
     * `/shower/appoint/list`（目录 `appoint-list`，`required_form = [page, pageSize]`）。
     *
     * 只取第一页：目的是「用户最近在哪些门店预约过」，用来凑门店号，不是浏览全部订单。
     * 解析器返回 `null` 表示 `data` 不是对象——结构异常时降级成空列表（没有历史门店可推断），
     * 不让「附近设备」因为一个附加线索而整体失败。
     */
    suspend fun appointmentListAsync(): PangguaiResult<List<PangguaiAppointment>> =
        callAsync(
            PangguaiNearbyClient.APPOINT_LIST_PATH,
            listOf("page" to "1", "pageSize" to PangguaiNearbyClient.APPOINT_PAGE_SIZE.toString()),
        ) { data -> parseAppointments(data) ?: emptyList() }

    /**
     * `/appointNew/newNearByList`（目录 `supplementary_endpoints`，group「门店/附近设备」，必填只有 `shopId`）。
     *
     * 目录没有登记响应 schema，所以解析交给 [parseNearbyPayload]：它不是失败而是
     * `recognized = false`，上层据此提示「接口格式可能已更新」，不会把结构变化误报成「该门店没有设备」。
     * 返回类型是 `internal`，与接口 [PangguaiNearbyApi] 同级——`PangguaiClient` 类本身是 public，
     * 这个方法也因此只能被同模块调用，正是想要的可见性。
     */
    internal suspend fun nearbyDevicesAsync(shopId: String): PangguaiResult<PangguaiNearbyPayload> =
        callAsync(PangguaiNearbyClient.NEARBY_PATH, listOf("shopId" to shopId)) { data ->
            parseNearbyPayload(data, shopId)
        }

    override suspend fun unlockWater(
        goodsId: String,
        skuId: String,
        payType: Int,
        location: PangguaiLocation,
    ): PangguaiResult<PangguaiOrder> = callAsync(
        path = WATER_UNLOCK_PATH,
        fields = listOf("skuId" to skuId, "promotions" to "", "payType" to payType.toString()),
        risk = location,
    ) { data -> parseUnlockOrder(data, "water") }

    override suspend fun unlockShower(
        goodsId: String,
        skuId: String,
        payType: Int,
        location: PangguaiLocation,
    ): PangguaiResult<PangguaiOrder> = callAsync(
        path = SHOWER_UNLOCK_PATH,
        fields = listOf("skuId" to skuId, "promotions" to "", "payType" to payType.toString()),
        risk = location,
    ) { data -> parseUnlockOrder(data, "shower") }

    override suspend fun previewOrder(
        goodsId: String,
        skuId: String,
        location: PangguaiLocation,
    ): PangguaiResult<PangguaiOrder> = callAsync(
        path = ORDER_PREVIEW_PATH,
        fields = listOf(
            "items" to "$goodsId:$skuId",
            "promotions" to "",
            "forAutoSelectPromotion" to "true",
        ),
        risk = location,
    ) { data -> parsePreviewOrder(data) }

    override suspend fun createOrder(
        goodsId: String,
        skuId: String,
        location: PangguaiLocation,
    ): PangguaiResult<PangguaiOrder> = callAsync(
        path = ORDER_CREATE_PATH,
        fields = listOf("items" to "$goodsId:$skuId", "promotions" to ""),
        risk = location,
    ) { data -> parseCreateOrder(data) }

    override suspend fun endWater(goodsId: String): PangguaiResult<String> =
        callAsync("/goods/endWater", listOf("goodsId" to goodsId)) { "已提交结束" }

    override suspend fun endShower(goodsId: String, orderNo: String): PangguaiResult<String> =
        callAsync(
            "/shower/goods/remoteEnd",
            listOf("goodsId" to goodsId) + if (orderNo.isNotBlank()) listOf("orderNo" to orderNo) else emptyList(),
        ) { "已提交结束" }

    override suspend fun msgSync(msgId: String): PangguaiResult<String> =
        callAsync("/machine/msg/sync", listOf("msgId" to msgId)) { data ->
            val obj = data as? JSONObject ?: return@callAsync null
            listOf(obj.text("state"), obj.text("code"), obj.text("msg"))
                .filter { it.isNotBlank() }
                .joinToString(" · ")
                .ifBlank { "已受理" }
        }

    /**
     * `/pay/unify/pay`（官方 walletPay）：余额支付当场扣款，`payType` 用官方 `PayTypeEnum` 码。
     * 该路径不在 [RISK_PATHS] 里（原 App 只对解锁/下单三个路径加 orderRiskSign）。
     * `code=0` 即受理成功；data 为空或形状不认识时按已受理处理，不把支付误报成失败。
     */
    override suspend fun payUnified(orderNo: String, payType: Int): PangguaiResult<PangguaiOrder> =
        callAsync(
            path = PAY_UNIFIED_PATH,
            fields = listOf("orderNo" to orderNo, "payType" to payType.toString()),
        ) { data -> parsePayOrder(data, orderNo) }

    /**
     * `/machine/device_is_start`：余额扣款后确认设备是否真的启动。
     * data 可能是 boolean、`{isStart:…}` 对象或纯文本，识别不了按未启动处理，由轮询节奏兜底。
     */
    override suspend fun deviceIsStart(orderNo: String): PangguaiResult<Boolean> =
        callAsync(DEVICE_IS_START_PATH, listOf("orderNo" to orderNo)) { data ->
            when (data) {
                is Boolean -> data
                is JSONObject -> when {
                    data.has("isStart") -> data.optBoolean("isStart", false)
                    data.has("is_start") -> data.optBoolean("is_start", false)
                    data.has("start") -> data.optBoolean("start", false)
                    else -> data.text("status").equals("start", ignoreCase = true) || data.text("status") == "1"
                }
                is String -> data.trim().equals("true", ignoreCase = true) || data.trim() == "1"
                else -> false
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
        risk: PangguaiLocation? = null,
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
        // 1.8.2：解锁与下单路径必须再带一套 orderRiskSign（HeadInterceptor 的风控分支）。
        if (path in RISK_PATHS) {
            val loc = risk ?: PangguaiLocation.NO_LOCATION
            headers["imei"] = loc.imei
            headers["categoryCode"] = loc.categoryCode
            headers["lat"] = loc.lat
            headers["lng"] = loc.lng
            headers["orderRiskTimestamp"] = ts
            headers["orderRiskSign"] = orderRiskSign(path, ts, loc)
        }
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

    /**
     * 风控签名（`pangguai_api.json → signing.orderRisk`）：
     * `sha256("appSecret=$LOCATION_SECRET&categoryCode=…&channel=android_app&imei=…&lat=…&lng=…&timestamp=…&token=…&version=…&$path")`。
     * 与普通签名共用同一个 timestamp。
     */
    internal fun orderRiskSign(path: String, timestamp: String, location: PangguaiLocation): String =
        sha256Hex(
            "appSecret=$LOCATION_SECRET&categoryCode=${location.categoryCode}&channel=android_app" +
                "&imei=${location.imei}&lat=${location.lat}&lng=${location.lng}" +
                "&timestamp=$timestamp&token=$token&version=$APP_VERSION&$path",
        )

    private fun buildCall(
        path: String,
        fields: List<Pair<String, String>>,
        risk: PangguaiLocation? = null,
    ): Call {
        val signed = signedRequest(path, fields, risk = risk)
        val builder = Request.Builder().url(signed.url)
        signed.headers.forEach { (name, value) -> builder.header(name, value) }
        val request = builder
            .post(signed.body.toRequestBody(FORM_CONTENT_TYPE.toMediaType()))
            .build()
        return http.newCall(request)
    }

    /** 同步与挂起版本共用同一套响应/业务码解析，协议与错误语义完全一致。 */
    private fun <T : Any> parseResponse(
        response: Response,
        parse: (Any?) -> T?,
    ): PangguaiResult<T> {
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
        return if (parsed == null) {
            PangguaiResult.Err("胖乖服务返回的数据格式异常，请稍后重试")
        } else {
            PangguaiResult.Ok(parsed)
            }
        }

    override suspend fun needCaptchaAsync(phone: String): PangguaiResult<Boolean> =
        callAsync("/captcha/isNeedCaptcha", loginParams(phone)) { data ->
            if (data !is JSONObject || !data.has("needCaptcha")) return@callAsync null
            data.optBoolean("needCaptcha", false)
        }

    override suspend fun checkCaptchaAsync(phone: String, verifyParam: String): PangguaiResult<Boolean> {
        if (verifyParam.isBlank()) return PangguaiResult.Err("安全验证结果为空，请重试")
        return callAsync(
            "/captcha/checkCaptchaValid",
            loginParams(phone) + ("captchaVerifyParam" to verifyParam),
        ) { data ->
            if (data !is JSONObject || !data.has("result")) return@callAsync null
            data.optBoolean("result", false)
        }
    }

    override suspend fun sendSmsCodeAsync(phone: String): PangguaiResult<String> =
        callAsync("/common/sms/sendCode/captcha", loginParams(phone)) { "sent" }

    override suspend fun loginAsync(phone: String, smsCode: String): PangguaiResult<PangguaiLogin> =
        callAsync(
            "/user/reg",
            listOf(
                "channel" to "android_app",
                "phone" to phone,
                "verify" to smsCode,
            ),
        ) { data ->
            if (data !is JSONObject) return@callAsync null
            val token = data.text("token")
            if (token.isBlank()) return@callAsync null
            PangguaiLogin(
                token = token,
                newRegister = data.optBoolean("newRegister", false),
                forcedBind = data.optBoolean("forcedBind", false),
            )
        }

    private fun networkError(error: Exception): PangguaiResult.Err {
        val message = when (error) {
            is SocketTimeoutException -> "网络请求超时，请检查网络后重试"
            is UnknownHostException, is ConnectException -> "网络请求失败：请检查网络连接后重试"
            is SSLException -> "网络连接校验失败，请检查网络或稍后重试"
            is IOException -> "网络请求失败，请检查网络后重试"
            else -> "请求未完成，请稍后重试"
        }
        return PangguaiResult.Err(message)
    }

    private fun <T : Any> call(
        path: String,
        fields: List<Pair<String, String>>,
        risk: PangguaiLocation? = null,
        parse: (Any?) -> T?,
    ): PangguaiResult<T> {
        return try {
            buildCall(path, fields, risk).execute().use { response -> parseResponse(response, parse) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 不回显底层异常原文（可能包含地址、证书或内部堆栈信息）。
            networkError(e)
        }
    }

    /**
     * OkHttp 的异步 Call 真正绑定到协程生命周期：取消协程会立即 cancel 底层 Call，
     * 回调里不吞 CancellationException。短信、验证码与登录仍只走同步版本，不自动重试。
     */
    private suspend fun <T : Any> callAsync(
        path: String,
        fields: List<Pair<String, String>>,
        risk: PangguaiLocation? = null,
        parse: (Any?) -> T?,
    ): PangguaiResult<T> = suspendCancellableCoroutine { continuation ->
        val call = try {
            buildCall(path, fields, risk)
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

        /**
         * 风控密钥（`signing.orderRisk.secret`，明文 Base64 同一串）。
         * 只有 [RISK_PATHS] 里的路径才会用到它。
         */
        internal val LOCATION_SECRET: String = String(
            java.util.Base64.getDecoder().decode(SECRET_ENCODED),
            Charsets.UTF_8,
        )

        /** 需要 `orderRiskSign` 的三个路径（与原 App HeadInterceptor 完全一致）。 */
        internal val RISK_PATHS = setOf(
            "/goods/water/unlock",
            "/goods/shower/unlock",
            "/trade/create",
        )

        internal const val WATER_UNLOCK_PATH = "/goods/water/unlock"
        internal const val SHOWER_UNLOCK_PATH = "/goods/shower/unlock"
        internal const val ORDER_PREVIEW_PATH = "/trade/preview/v4"
        internal const val ORDER_CREATE_PATH = "/trade/create"
        internal const val PAY_UNIFIED_PATH = "/pay/unify/pay"
        internal const val DEVICE_IS_START_PATH = "/machine/device_is_start"

        internal fun defaultHttp(): OkHttpClient = HttpClients.builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            // 短信/登录请求一旦已发出就不能被连接层透明重放。
            .retryOnConnectionFailure(false)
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

private fun parseAttachments(data: Any?): List<PangguaiAttachItem>? {
    val arr = data as? JSONArray ?: return null
    return buildList {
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

private fun parseReserves(data: Any?): List<PangguaiReserve>? {
    val obj = data as? JSONObject ?: return null
    val arr = obj.optJSONArray("items") ?: return emptyList()
    return buildList {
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

/**
 * `/trade/check_device_status` 的 data 结构：`{health:boolean, faultDesc, msgId}`。
 *
 * 只要拿到 data 对象就算解析成功——`health` 缺省按 false 处理会让「正常」被误报成故障，
 * 所以缺字段时按 true 处理，只用 faultDesc 是否为空区分「有故障说明」和「无额外信息」。
 */
private fun JSONObject.toHealth(): PangguaiHealth {
    val healthy = if (has("health")) optBoolean("health", true) else true
    return PangguaiHealth(
        healthy = healthy,
        faultDesc = text("faultDesc"),
        msgId = text("msgId"),
    )
}

/** `/shower/goods/lastOrder` 的 data 结构：`{lastGoodsId, lastGoodsName, lastOrderNo}`。 */
private fun JSONObject.toLastOrder(): PangguaiLastOrder = PangguaiLastOrder(
    orderNo = text("lastOrderNo"),
    goodsId = text("lastGoodsId"),
    goodsName = text("lastGoodsName"),
)

// ---------------- 解锁 / 下单解析（1.8.2） ----------------

/**
 * `/goods/normal/skus`：`data` 是响应壳的时候可能再包一层 `{skus:[…]}` / `{items:[…]}` / `{list:[…]}`。
 * 没有任何 skuId 的记录直接丢弃：下单必须带 skuId，占位项对外只会制造错误。
 */
private fun parseSkus(data: Any?): List<PangguaiSku>? {
    val arr: JSONArray = when (data) {
        is JSONArray -> data
        is JSONObject -> when {
            data.has("skuId") -> JSONArray().put(data)
            else -> data.optJSONArray("skus") ?: data.optJSONArray("items")
                ?: data.optJSONArray("list") ?: data.optJSONArray("records")
                ?: data.optJSONArray("data") ?: return emptyList()
        }
        else -> return null
    }
    return buildList {
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val skuId = firstText(obj, "skuId", "sku_id", "id", "goodsSkuId")
            if (skuId.isBlank()) continue
            add(
                PangguaiSku(
                    skuId = skuId,
                    name = firstText(obj, "name", "skuName", "title", "goodsSkuName"),
                    categoryName = firstText(obj, "categoryName", "typeName", "functionDescribe"),
                    price = firstText(obj, "price", "sellPrice", "realPrice", "amount"),
                    originPrice = firstText(obj, "originPrice", "linePrice", "oldPrice"),
                    unit = firstText(obj, "unit", "measureUnit", "unitName", "useTime"),
                    description = firstText(obj, "description", "describe", "tips", "remark"),
                    canUse = if (obj.has("canUse")) obj.optBoolean("canUse", true) else true,
                ),
            )
        }
    }
}

private fun firstText(obj: JSONObject, vararg names: String): String {
    for (name in names) {
        val value = obj.text(name)
        if (value.isNotBlank()) return value
    }
    return ""
}

/**
 * 解锁回执：`{orderNo, msgId}`（部分版本 `{orderId, msgId}`），洗烘还会带 `cmd`（蓝牙指令）。
 * 没有任何单号说明服务端没受理，这时让上层按「格式异常」提示检查设备状态。
 */
private fun parseUnlockOrder(data: Any?, type: String): PangguaiOrder? {
    val obj = when (data) {
        is JSONObject -> data
        is String -> data.trim().takeIf { it.isNotEmpty() }?.let { runCatching { JSONObject(it) }.getOrNull() }
        else -> null
    } ?: return null
    val orderNo = firstText(obj, "orderNo", "orderNumber", "orderNum", "outTradeNo")
    val orderId = firstText(obj, "orderId", "id")
    if (orderNo.isBlank() && orderId.isBlank()) return null
    return PangguaiOrder(
        orderNo = orderNo,
        orderId = orderId,
        msgId = firstText(obj, "msgId", "messageId"),
        price = firstText(obj, "price", "realPrice", "amount"),
        originPrice = firstText(obj, "originPrice", "linePrice"),
        discountPrice = firstText(obj, "discountPrice", "discount"),
        startCmd = obj.optJSONObject("cmd") != null || obj.has("bleCmd"),
        rawType = type,
    )
}

/** `/trade/preview/v4`：`{realPrice, discountPrice, originPrice, items[], promotions[]}`。 */
private fun parsePreviewOrder(data: Any?): PangguaiOrder? {
    val obj = data as? JSONObject ?: return null
    val real = firstText(obj, "realPrice", "price", "payPrice", "amount")
    val origin = firstText(obj, "originPrice", "linePrice")
    val discount = firstText(obj, "discountPrice", "discount")
    // 三个金额都没有说明这个版本不返回价格，按「以收银台为准」处理（不是失败）。
    if (real.isBlank() && origin.isBlank()) return null
    return PangguaiOrder(
        orderNo = "",
        orderId = "",
        msgId = "",
        price = real,
        originPrice = origin,
        discountPrice = discount,
        startCmd = false,
        rawType = "preview",
    )
}

/** `/trade/create`：`{orderId, tradeNo, tradeType}`，支付时用 tradeNo。 */
private fun parseCreateOrder(data: Any?): PangguaiOrder? {
    val obj = data as? JSONObject ?: return null
    val tradeNo = firstText(obj, "tradeNo", "orderNo", "orderNumber")
    val orderId = firstText(obj, "orderId", "id")
    if (tradeNo.isBlank() && orderId.isBlank()) return null
    return PangguaiOrder(
        orderNo = tradeNo,
        orderId = orderId,
        msgId = firstText(obj, "msgId"),
        price = firstText(obj, "realPrice", "price", "payPrice"),
        originPrice = firstText(obj, "originPrice"),
        discountPrice = firstText(obj, "discountPrice"),
        startCmd = false,
        rawType = firstText(obj, "tradeType"),
    )
}

/**
 * `/pay/unify/pay`：官方 `Pay{orderId, orderNo}`；`code=0` 即受理成功。
 * data 缺失/形状不对时按已受理处理（回填下单时的单号），不能把已扣款的支付误报成失败。
 */
private fun parsePayOrder(data: Any?, fallbackOrderNo: String): PangguaiOrder {
    val obj = data as? JSONObject ?: return PangguaiOrder(
        orderNo = fallbackOrderNo,
        orderId = "",
        msgId = "",
        price = "",
        originPrice = "",
        discountPrice = "",
        startCmd = false,
        rawType = "pay",
    )
    return PangguaiOrder(
        orderNo = firstText(obj, "orderNo", "orderNumber").ifBlank { fallbackOrderNo },
        orderId = firstText(obj, "orderId", "id"),
        msgId = "",
        price = firstText(obj, "price", "realPrice", "amount"),
        originPrice = "",
        discountPrice = "",
        startCmd = false,
        rawType = "pay",
    )
}
