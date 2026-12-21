package com.ptu.campus.youxi

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * 悠洗下单链路用到的接口（生成待支付订单、查价、查支付状态、调起微信支付、启动设备）。
 *
 * 单独成接口，避免改动已有的只读 [YouxiApi]（查询编排器的测试替身只实现那四个方法）。
 * 支付只走微信（`/washer/order/pay/v1`，payWay = 2，与 H5 `weChatPay` 一致）；
 * 余额扣款、优惠券、会员卡、其他支付渠道与预约一律不在其中。
 * 服务端下发的支付参数原样交给微信 SDK，签名由服务端生成，本模块不接触商户密钥。
 */
internal interface YouxiOrderApi {
    /** `/washer/device/info/v1 {imei}`：设备详情，含可选套餐（contractPrice）与启动方式。 */
    suspend fun deviceOffer(imei: String): YouxiResult<YouxiDeviceOffer>

    /** `/washer/order/price/v1 {imei, couponId:"", model}`：当前套餐的应付金额（元）。 */
    suspend fun orderPrice(imei: String, model: String): YouxiResult<Double>

    /** `/washer/order/create`：生成待支付订单，返回订单号。 */
    suspend fun createOrder(imei: String, model: String, orderMinutes: Int?): YouxiResult<String>

    /** `/washer/order/state {orderNo}`：查询支付状态。 */
    suspend fun orderState(orderNumber: String): YouxiResult<YouxiOrderStatus>

    /**
     * `/washer/order/pay/v1 {orderNo, payWay, sellCouponPackageId:null}`：取微信支付参数。
     *
     * [payWay] 必须与调起通道一致：App 走 OpenSDK `PayReq` 只能用微信 APP 支付（12）；
     * 用公众号 JSAPI 的 2 换来的参数没有 partnerId、签名串也不同，微信会回「支付验证签名失败」。
     */
    suspend fun payOrder(orderNumber: String, payWay: Int = YouxiClient.WECHAT_PAY_WAY): YouxiResult<YouxiWechatPay>

    /**
     * `/washer/order/pay/v1 {orderNo, payWay:1, sellCouponPackageId:null}`：余额支付。
     *
     * 直接扣主余额与赠金，没有收银台确认环节，调用前必须由用户在本机界面明确点确认；
     * `true` 只代表服务端受理，到账仍以 `/washer/order/state` 的 `payState == 1` 复核。
     */
    suspend fun payOrderWithBalance(orderNumber: String): YouxiResult<Boolean>

    /** `/washer/operate/start {imei, orderNumber, type, pageFrom}`：对已支付订单提交启动。 */
    suspend fun startDevice(imei: String, orderNumber: String, type: Int): YouxiResult<Boolean>
}

/** `/washer/device/info/v1` 返回的 `contractPrice` 中的一档洗涤套餐。 */
data class YouxiRentMode(
    /** 下单时提交的 `model` 值。 */
    val modelCode: String,
    val modelName: String,
    val modelType: Int,
    /** 套餐原价（元），H5 用作 `oldPrice`。 */
    val price: Double,
    /** 活动价（元），可能缺省。 */
    val activityPrice: Double?,
    val isDefault: Boolean,
    /** 该套餐当前不可选（例如不适用于这台设备）。 */
    val isForbidden: Boolean,
    val modelTips: String,
) {
    val displayName: String
        get() = modelName.ifBlank { modelCode }
}

/**
 * `deviceModelTostartMinute`：设备是否支持「支付后立即启动」。
 *
 * H5 仅在 `checkState == 0` 时默认勾选「支付后设备立即启动」，此时下单传 `orderMinutes: 0`；
 * 否则不预约，传空字符串。
 */
data class YouxiStartOption(
    val tostartMinute: Int,
    val checkState: Int,
)

/** 设备详情页（下单面板）需要的字段。 */
data class YouxiDeviceOffer(
    val imei: String,
    val deviceName: String,
    val areaCode: String,
    /** H5 的 `isWork`：只有 0（空闲）或 14 才允许下单。 */
    val workState: Int,
    /** 设备状态码；2 表示报修中，仅作展示。 */
    val state: Int,
    val notice: String,
    val orderReminder: String,
    val forbiddenMessage: String,
    val modes: List<YouxiRentMode>,
    val startOption: YouxiStartOption?,
) {
    /** 与 H5 `isWork(){ return 0===workState||14===workState }` 一致。 */
    val canOrder: Boolean
        get() = workState == WORK_STATE_IDLE || workState == WORK_STATE_IDLE_ALT

    /** 可下单的套餐：跳过被禁用或缺少套餐码的档位，优先官方标记的默认档。 */
    val selectableModes: List<YouxiRentMode>
        get() = modes.filter { !it.isForbidden && it.modelCode.isNotBlank() }

    val defaultMode: YouxiRentMode?
        get() = selectableModes.firstOrNull { it.isDefault } ?: selectableModes.firstOrNull()

    /** 只有设备允许立即启动时才传 `orderMinutes = 0`；其余情况不预约。 */
    val immediateStart: Boolean
        get() = startOption != null && startOption.checkState == 0

    fun mode(code: String): YouxiRentMode? = selectableModes.firstOrNull { it.modelCode == code }

    companion object {
        const val WORK_STATE_IDLE = 0
        const val WORK_STATE_IDLE_ALT = 14
    }
}

/** `/washer/order/state` 返回的订单支付状态（只取展示需要的字段）。 */
data class YouxiOrderStatus(
    val orderNumber: String,
    /** 1 = 已支付（H5 以 `Number(payState) === 1` 判定）；其余值一律视为未支付。 */
    val payState: Int,
    val state: Int,
    val orderStateName: String,
    val price: Double?,
    val modelName: String,
    val location: String,
) {
    val paid: Boolean
        get() = payState == PAID

    companion object {
        const val PAID = 1
    }
}

/** 金额统一显示为两位小数（与 H5 `toFixed(2)` 一致），不随系统区域变成逗号小数点。 */
internal fun formatYouxiYuan(value: Double): String = String.format(Locale.US, "%.2f", value)

internal fun JSONObject.doubleOrNull(name: String): Double? {
    if (!has(name) || isNull(name)) return null
    val raw = optString(name, "").trim()
    val parsed = raw.toDoubleOrNull() ?: optDouble(name, Double.NaN).takeIf { !it.isNaN() }
    return parsed?.takeIf { it.isFinite() }
}

/**
 * 解析 `/washer/device/info/v1` 的 `data`；没有套餐数组也接受（界面会提示暂无可选套餐）。
 *
 * 1.8.2：服务端把设备对象包进 `{device:{…}}` / `{info:{…}}` 时先拆壳；
 * `contractPrice` 若是 JSON 字符串（部分网关把数组二次编码）也解析成数组。
 */
internal fun unwrapDeviceOffer(data: Any?): JSONObject? {
    val obj = when (data) {
        is JSONObject -> data
        is String -> runCatching { JSONObject(data.trim()) }.getOrNull()
        else -> null
    } ?: return null
    if (obj.has("contractPrice") || obj.has("workState") || obj.has("imei") || obj.has("deviceName")) return obj
    for (key in listOf("device", "deviceInfo", "info", "washer")) {
        val nested = obj.optJSONObject(key)
        if (nested != null && (nested.has("contractPrice") || nested.has("workState") || nested.has("imei"))) return nested
    }
    return obj
}

internal fun JSONObject.contractPriceArray(): JSONArray? {
    optJSONArray("contractPrice")?.let { return it }
    val raw = optString("contractPrice", "").trim()
    if (raw.startsWith("[")) return runCatching { JSONArray(raw) }.getOrNull()
    optJSONArray("contractPriceList")?.let { return it }
    optJSONArray("models")?.let { return it }
    return null
}

internal fun JSONObject.toDeviceOffer(imei: String): YouxiDeviceOffer? {
    val source = unwrapDeviceOffer(this) ?: return null
    if (source.length() == 0) return null
    val modes = ArrayList<YouxiRentMode>()
    val arr: JSONArray? = source.contractPriceArray()
    if (arr != null) {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val code = o.string("modelCode")
            if (code.isBlank()) continue
            modes.add(
                YouxiRentMode(
                    modelCode = code,
                    modelName = o.string("modelName"),
                    modelType = o.intOrZero("modelType"),
                    price = o.doubleOrNull("price") ?: 0.0,
                    activityPrice = o.doubleOrNull("activityPrice"),
                    isDefault = o.boolOrFalse("isDefault"),
                    isForbidden = o.boolOrFalse("isForbidden"),
                    modelTips = o.string("modelTips"),
                ),
            )
        }
    }
    val start = source.optJSONObject("deviceModelTostartMinute")?.let {
        YouxiStartOption(tostartMinute = it.intOrZero("tostartMinute"), checkState = it.intOrZero("checkState"))
    }
    return YouxiDeviceOffer(
        imei = source.string("imei").ifBlank { imei },
        deviceName = source.string("deviceName"),
        areaCode = source.string("areaCode"),
        workState = source.intOrZero("workState"),
        state = source.intOrZero("state"),
        notice = source.string("notice1"),
        orderReminder = source.string("orderReminder"),
        forbiddenMessage = source.string("forbiddenMessage"),
        modes = modes,
        startOption = start,
    )
}

/** 应付金额：H5 把 `data` 为假值（null / 0）显示为 0.00，这里同样接受 null 为 0 元。 */
internal fun parseYouxiPrice(data: Any?): Double? = when (data) {
    null, JSONObject.NULL -> 0.0
    is Number -> data.toDouble().takeIf { it.isFinite() && it >= 0.0 }
    is String -> data.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
    else -> null
}

/**
 * 订单号：H5 直接拿 `data` 当字符串用，这里兼容数字并拒绝空值。
 *
 * 2026-12-21 起 `/washer/order/create` 把订单号放进 `data` 对象的下述字段里下发，
 * 只认标量会把「下单成功」误判成「数据格式异常」（1.8.1 的现象）。
 */
internal val ORDER_NUMBER_KEYS = listOf(
    "orderNumber", "orderNo", "orderNum", "order_number", "order_no",
    "orderBH", "orderBh", "orderCode", "outTradeNo", "tradeNo", "id",
)

internal fun parseYouxiOrderNumber(data: Any?): String? = when (data) {
    is JSONObject -> ORDER_NUMBER_KEYS.firstNotNullOfOrNull { key ->
        if (!data.has(key) || data.isNull(key)) null else parseYouxiOrderNumber(data.opt(key))
    }
    is String -> data.trim().takeIf { it.isNotEmpty() && it != "0" }
    is Number -> {
        val text = data.toString()
        text.takeIf { it.isNotEmpty() && it != "0" && !it.contains('E') && !it.contains('e') }
    }
    else -> null
}

/**
 * `/washer/order/state` 的两种形态：`data` 直接是订单对象，或包一层
 * `{order: {...}}` / `{orderInfo: {...}}`（小程序改版后出现过）。
 */
internal fun unwrapOrderStatus(data: Any?): JSONObject? {
    val obj = data as? JSONObject ?: return null
    if (obj.has("payState") || obj.has("orderNumber") || obj.has("orderNo")) return obj
    for (key in listOf("order", "orderInfo", "orderDetail", "tradeOrder")) {
        val nested = obj.optJSONObject(key)
        if (nested != null && (nested.has("payState") || nested.has("orderNumber") || nested.has("orderNo"))) {
            return nested
        }
    }
    return obj
}

/**
 * 订单状态：`payState` 是最直接的支付标志，`state` / `orderStatus` / `payStatus` 是各版本给出的等价字段。
 * 服务端只给订单对象、没给 `payState` 时，按订单状态码回落判断是否已支付（都为未知时视为未支付）。
 */
internal fun JSONObject.toOrderStatus(orderNumber: String): YouxiOrderStatus? {
    val source = unwrapOrderStatus(this) ?: return null
    val hasAnyField = source.has("payState") || source.has("state") || source.has("orderStatus") ||
        source.has("payStatus") || source.has("orderNumber") || source.has("orderNo")
    if (!hasAnyField) return null
    val payState = when {
        source.has("payState") && !source.isNull("payState") -> source.intOrZero("payState")
        source.has("payStatus") && !source.isNull("payStatus") -> source.intOrZero("payStatus")
        // 只给订单状态码时：官方状态 1（待付款）与 0（未支付）算未支付，其余（2 已支付 / 3 使用中 / 4 已完成）都算已付款。
        else -> if (source.intOrZero("state") in 2..9) YouxiOrderStatus.PAID else 0
    }
    return YouxiOrderStatus(
        orderNumber = source.string("orderNumber").ifBlank { source.string("orderNo").ifBlank { orderNumber } },
        payState = payState,
        state = source.intOrZero("state"),
        orderStateName = source.string("orderStateName")
            .ifBlank { source.string("orderStatusName") }
            .ifBlank { source.string("stateName") },
        price = source.doubleOrNull("price"),
        modelName = source.string("modelName").ifBlank { source.string("model") },
        location = source.string("location").ifBlank { source.string("cdmc") },
    )
}
