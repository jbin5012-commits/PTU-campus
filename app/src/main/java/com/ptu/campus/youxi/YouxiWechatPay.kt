package com.ptu.campus.youxi

import org.json.JSONObject

/**
 * 悠洗 `/washer/order/pay/v1` 返回的微信支付参数（`data.payData`）。
 *
 * H5 拿到的 `payData` 是 JSON 字符串：`{appid, timestamp, nonceStr, prepayid, sign, …}`，
 * 公众号内的 `chooseWXPay` 使用这些参数。本应用没有自己的微信开放平台支付 AppID，
 * 因此 JSAPI 参数只在微信内官方悠洗页面处理。完整 APP 参数另需商户号 `partnerId`。
 */
data class YouxiWechatPay(
    val appId: String,
    val partnerId: String,
    val prepayId: String,
    val packageValue: String,
    val nonceStr: String,
    val timeStamp: String,
    val sign: String,
    val signType: String,
) {
    /**
     * 这组参数是什么通道下发的。
     *
     * `partnerId` 为空 + 出现 `paySign` 说明是公众号 JSAPI 参数（`chooseWXPay` 用），和 APP 支付不是一套签名；
     * `signType` 为 `RSA` 且 `prepayId` 以 `wx` 开头等形态差异也别混用。只用于界面提示，不参与签名。
     */
    val looksLikeJsapi: Boolean
        get() = partnerId.isBlank() || packageValue != DEFAULT_PACKAGE

    /** 完整 JSAPI 支付数据。5 个字段齐全时可以安全地转入官方微信订单页。 */
    val hasJsapiPayParams: Boolean
        get() = appId.isNotBlank() && prepayId.isNotBlank() && nonceStr.isNotBlank() &&
            timeStamp.isNotBlank() && sign.isNotBlank()

    /**
     * 参数是不是真的能交给 OpenSDK 的 `PayReq`。
     *
     * 1.9.1 起这里是**唯一的放行闸门**：`PayReq` 要的是 APP 支付那一套
     * （`partnerid` + `prepayid` + `package` 固定 `Sign=WXPay` + `sign` 按 `Sign=WXPay` 串签名），
     * 而悠洗 `/washer/order/pay/v1` 下发的是公众号 JSAPI 参数（`prepay_id=…` / `paySign`，绑 openid）。
     * 把 JSAPI 参数塞进 `PayReq` 时微信会拿本应用签名去校验服务端按公众号算出来的串，
     * 必然回「签名错误」——1.9.0 之前用户看到的正是这个提示。
     *
     * 四个条件必须同时成立才允许调用 `IWXAPI.sendReq`：
     *  - `partnerId` 非空（APP 支付才有商户号）；
     *  - `prepayId` 非空且**不是** `prepay_id=…` 这种 JSAPI 写法；
     *  - `packageValue` 恰好是 `Sign=WXPay`；
     *  - `sign` 非空，且 `signType` 是 APP 支付支持的值（`MD5` / `HMAC-SHA256`）。
     */
    val hasAppPayParams: Boolean
        get() = appId.isNotBlank() &&
            partnerId.isNotBlank() &&
            prepayId.isNotBlank() &&
            !prepayId.startsWith("prepay_id", ignoreCase = true) &&
            packageValue == DEFAULT_PACKAGE &&
            nonceStr.isNotBlank() &&
            timeStamp.isNotBlank() &&
            sign.isNotBlank() &&
            signType.uppercase() in APP_SIGN_TYPES

    /**
     * 返回无法调起 APP 支付的原因；`null` 表示 APP 参数齐全。
     * 公众号 JSAPI 参数会在有完整参数时转到微信内官方订单列表，不会发给 APP SDK。
     */
    fun validationError(): String? {
        val missing = ArrayList<String>()
        if (appId.isBlank()) missing.add("appId")
        if (prepayId.isBlank()) missing.add("prepayId")
        if (nonceStr.isBlank()) missing.add("nonceStr")
        if (timeStamp.isBlank()) missing.add("timeStamp")
        if (sign.isBlank()) missing.add("sign")
        // 一个字段都没下发：服务端认为这笔单已经付过/已失效，不重复出支付参。
        if (missing.size == 5) {
            return "悠洗没有下发微信支付参数：这笔订单可能已经支付或已关闭。点「刷新支付状态」确认到账，" +
                "必要时到微信悠洗的订单列表核对"
        }
        if (missing.isNotEmpty()) {
            return "悠洗返回的微信支付参数不完整（缺少 ${missing.joinToString("、")}），请稍后重试或到微信悠洗完成支付"
        }
        if (partnerId.isBlank()) {
            return "悠洗返回的是微信内支付参数（缺少商户号 partnerId），需在微信内官方悠洗页面完成付款。"
        }
        if (packageValue != DEFAULT_PACKAGE) {
            return "悠洗返回的是微信内支付参数，需在微信内官方悠洗页面完成付款。"
        }
        return null
    }
}

/**
 * 官方悠洗 H5 支持的订单列表路由。用户在微信内选择待支付订单并完成付款。
 */
const val YOUXI_OFFICIAL_ORDER_LIST_URL = "https://wechat.ulife.group/order"

/** APP 支付 `PayReq` 能接受的 `signType`。`RSA` 只属于 JSAPI v3，不用在这里。 */
private val APP_SIGN_TYPES = setOf("MD5", "HMAC-SHA256")

/** 微信支付结果。只有 [Succeeded] 才继续查单；取消与失败都保持订单待支付。 */
sealed class YouxiWechatPayResult {
    /** 微信客户端返回成功（errCode = 0）；最终是否到账仍以 `/washer/order/state` 的 payState 为准。 */
    data object Succeeded : YouxiWechatPayResult()

    /** 用户在微信收银台取消。 */
    data object Cancelled : YouxiWechatPayResult()

    /** 调起失败或被微信拒绝。 */
    data class Failed(val message: String) : YouxiWechatPayResult()
}

/**
 * `/washer/order/pay/v1` 的 `data`：`{payData, orderNo}`。
 * `payData` 可能是 JSON 字符串（H5 实测）或对象；缺字段返回 `null` 由上层提示格式异常。
 */
internal fun parseYouxiWechatPay(data: Any?): YouxiWechatPay? {
    val outer: JSONObject = when (data) {
        is JSONObject -> data
        is String -> runCatching { JSONObject(data) }.getOrNull() ?: return null
        else -> return null
    }
    // 1.8.2：参数可能在 `payData`、`payInfo`、`payParams`、`payData.params`，也可能被包进 `{order:{payData}}`。
    val obj: JSONObject = findPayObject(outer) ?: outer
    val known = listOf(
        "appid", "appId", "app_id",
        "partnerid", "partnerId", "partner_id",
        "prepayid", "prepayId", "prepay_id",
        "nonceStr", "noncestr", "nonce_str",
        "timestamp", "timeStamp", "time_stamp",
        "sign", "paySign",
    )
    if (known.none { obj.has(it) && !obj.isNull(it) }) return null
    return YouxiWechatPay(
        appId = obj.firstText("appid", "appId", "app_id"),
        partnerId = obj.firstText("partnerid", "partnerId", "partner_id"),
        prepayId = obj.firstText("prepayid", "prepayId", "prepay_id"),
        packageValue = obj.firstText("package", "packageValue").ifBlank { DEFAULT_PACKAGE },
        nonceStr = obj.firstText("nonceStr", "noncestr", "nonce_str"),
        timeStamp = obj.firstText("timestamp", "timeStamp", "time_stamp"),
        sign = obj.firstText("sign", "paySign"),
        signType = obj.firstText("signType", "sign_type").ifBlank { DEFAULT_SIGN_TYPE },
    )
}

private val PAY_KNOWN_KEYS = listOf(
    "appid", "appId", "app_id",
    "partnerid", "partnerId", "partner_id",
    "prepayid", "prepayId", "prepay_id",
    "nonceStr", "noncestr", "nonce_str",
    "timestamp", "timeStamp", "time_stamp",
    "sign", "paySign",
)

private fun JSONObject.looksLikePayParams(): Boolean = PAY_KNOWN_KEYS.any { has(it) && !isNull(it) }

/** 递归（深度 3）查找真正装着支付参数的对象，找不到返回 null。 */
internal fun findPayObject(root: JSONObject, depth: Int = 0): JSONObject? {
    if (root.looksLikePayParams()) return root
    if (depth >= 3) return null
    for (key in listOf("payData", "payInfo", "payParams", "payParam", "params", "data", "order", "orderInfo", "wxPay")) {
        if (!root.has(key) || root.isNull(key)) continue
        val raw = root.opt(key)
        val candidate = when (raw) {
            is JSONObject -> raw
            is String -> runCatching { JSONObject(raw.trim()) }.getOrNull()
            else -> null
        } ?: continue
        findPayObject(candidate, depth + 1)?.let { return it }
    }
    return null
}

private const val DEFAULT_SIGN_TYPE = "MD5"

/** APP 支付 `PayReq.packageValue` 的唯一合法值；换成 JSAPI 的 `prepay_id=…` 串微信会直接判签名失败。 */
private const val DEFAULT_PACKAGE = "Sign=WXPay"

/** 依次取第一个非空字段；数字（如时间戳）转成不带小数点的十进制字符串。 */
private fun JSONObject.firstText(vararg names: String): String {
    for (name in names) {
        if (!has(name) || isNull(name)) continue
        val value = opt(name)
        val text = when (value) {
            is String -> value.trim()
            is Number -> {
                val d = value.toDouble()
                if (d.isFinite() && d == Math.floor(d)) d.toLong().toString() else value.toString()
            }
            else -> ""
        }
        if (text.isNotEmpty()) return text
    }
    return ""
}

/** 把微信 OpenSDK 的 `errCode` 映射成界面可读的结果（与 `BaseResp.ErrCode` 常量一致）。 */
fun mapYouxiWechatPayResult(errCode: Int, errStr: String?): YouxiWechatPayResult {
    val detail = errStr?.trim().orEmpty()
    return when (errCode) {
        0 -> YouxiWechatPayResult.Succeeded
        -2 -> YouxiWechatPayResult.Cancelled
        -3 -> YouxiWechatPayResult.Failed("支付请求未能发送到微信，请确认已安装并登录微信后重试")
        -4 -> YouxiWechatPayResult.Failed("微信拒绝了本次支付授权")
        -5 -> YouxiWechatPayResult.Failed("当前微信版本不支持此支付方式，请升级微信后重试")
        -6 -> YouxiWechatPayResult.Failed("微信支付被限制，请复制订单号到微信悠洗完成支付")
        -7 -> YouxiWechatPayResult.Failed("微信返回的支付结果无法解析，请回到订单里刷新支付状态")
        else -> YouxiWechatPayResult.Failed(
            if (detail.isNotEmpty()) "微信支付失败：$detail"
            else "微信支付失败（错误码 $errCode），请稍后重试或到微信悠洗完成支付",
        )
    }
}

/**
 * 微信支付回调到控制器之间的桥：`WXPayEntryActivity`（独立入口，SDK 要求固定包名）把结果投递到这里，
 * [com.ptu.campus.ui.YouxiController] 在 viewModelScope 里收集。不落盘、不保存任何支付签名。
 */
object YouxiWechatPayBridge {
    private val _results = kotlinx.coroutines.flow.MutableSharedFlow<YouxiWechatPayResult>(extraBufferCapacity = 4)
    val results: kotlinx.coroutines.flow.SharedFlow<YouxiWechatPayResult> = _results

    /** 最近一次调起使用的 appId，供回调页创建 SDK 实例；为空表示没有待处理的支付。 */
    @Volatile
    var pendingAppId: String = ""
        private set

    /** 记录已向微信发出支付请求（此时才接受回调结果）。 */
    fun markLaunched(appId: String) {
        pendingAppId = appId.trim()
    }

    /** 调起失败或会话结束时清掉待处理状态。 */
    fun clearPending() {
        pendingAppId = ""
    }

    /** 由 `WXPayEntryActivity.onResp` 调用；没有订阅者时缓冲，等控制器回到前台后处理。 */
    fun deliver(errCode: Int, errStr: String?) {
        _results.tryEmit(mapYouxiWechatPayResult(errCode, errStr))
    }
}
