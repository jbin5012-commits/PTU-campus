package com.ptu.campus.youxi

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.tencent.mm.opensdk.modelpay.PayReq
import com.tencent.mm.opensdk.openapi.IWXAPI
import com.tencent.mm.opensdk.openapi.WXAPIFactory

/**
 * 微信 OpenSDK 的唯一调用点：把悠洗服务端下发的支付参数装进 [PayReq] 并交给微信。
 *
 * 本类不生成、不修改、不校验签名——`sign`、`prepayId`、`timeStamp` 全部原样透传，
 * 金额与收款方由悠洗服务端和微信收银台决定。SDK 在单元测试的 JVM 上没有 Android 运行时，
 * 因此纯解析与结果映射放在 [YouxiWechatPay.kt]，这里只做需要设备的事。
 */
object YouxiWechatPayLauncher {
    /** 创建 SDK 实例；[appId] 只用于微信回包的路由，不做任何网络请求。 */
    fun create(context: Context, appId: String): IWXAPI? = runCatching {
        WXAPIFactory.createWXAPI(context.applicationContext, appId, false)
    }.getOrNull()

    /**
     * 调起微信收银台。返回 `null` 表示请求已交给微信（结果经 [YouxiWechatPayBridge] 异步回来）；
     * 否则返回可以直接展示给用户的失败原因，订单保持待支付。
     */
    fun send(context: Context, pay: YouxiWechatPay): String? {
        // 1.9.1：JSAPI 参数一律走 [webPay]。1.9.0 之前 controller 只在 `hasJsapiPayParams`
        // 为 false 时才落到这里，公众号参数被装进 `PayReq`，微信回「签名错误」。
        if (!pay.hasAppPayParams) return webPay(context, pay)
        pay.validationError()?.let { return it }
        val api = create(context, pay.appId)
            ?: return "微信支付组件初始化失败，请稍后重试或复制订单号到微信悠洗完成支付"
        val installed = runCatching { api.isWXAppInstalled }.getOrDefault(false)
        if (!installed) return "未检测到微信客户端，请先安装微信；也可以复制订单号到微信悠洗完成支付"
        val req = PayReq().apply {
            appId = pay.appId
            partnerId = pay.partnerId
            prepayId = pay.prepayId
            packageValue = pay.packageValue
            nonceStr = pay.nonceStr
            timeStamp = pay.timeStamp
            sign = pay.sign
            signType = pay.signType
        }
        // registerApp 失败（例如该 appId 属于悠洗官方而不是本应用签名）不阻止 sendReq：
        // 支付请求携带的仍是服务端下发的 appId，最终由微信校验。
        runCatching { api.registerApp(pay.appId) }
        YouxiWechatPayBridge.markLaunched(pay.appId)
        val sent = runCatching { api.sendReq(req) }.getOrDefault(false)
        if (!sent) {
            YouxiWechatPayBridge.clearPending()
            return "未能调起微信支付，请确认已安装并登录微信后重试，或复制订单号到微信悠洗完成支付"
        }
        return null
    }

    /**
     * 用微信的 WAP 支付通道付款（`weixin://wap/pay?prepayid=…&package=…&noncestr=…&timestamp=…&sign=…`）。
     *
     * 悠洗的 `/washer/order/pay/v1` 下发的是商户下单结果（`prepayid` / `package` / `noncestr` /
     * `timestamp` / `sign`），微信收银台认这组字段；能不能直接付款取决于这串签名是按哪套协议算的：
     *
     *  - MWEB（H5 支付）下单：签名串以 `appid, mch_id, prepay_id, package, noncestr, timestamp` 参与，
     *    与 `weixin://wap/pay` 的 query 一一对应，微信自己再补 `appid`/`partnerid` —— 能付；
     *  - APP 支付下单：签名串多了 `partnerid`，微信按 WAP 解析就对不上，收银台会提示签名失败；
     *  - JSAPI 下单：签名绑定 openid，这条通道也不通。
     *
     * 所以这里不再猜：先按原样交给微信（[com.ptu.campus.wechat.WechatLauncher.openWapPay]），
     * 由微信自己判定；返回 `null` 表示请求已交给微信。这条路彻底不依赖微信开放平台的
     * AppID 与包名签名，也是本应用唯一不需要「送进微信内置浏览器」就能拉出收银台的方式。
     *
     * 失败时才退回 [payInWechatBrowser]（复制订单号 + 打开官方悠洗），由界面给出提示。
     */
    fun webPay(context: Context, pay: YouxiWechatPay): String? {
        if (pay.prepayId.isBlank() || pay.sign.isBlank() || pay.timeStamp.isBlank() || pay.nonceStr.isBlank()) {
            return "悠洗没有下发完整的微信支付参数（可能已支付或已关闭）。点「刷新支付状态」确认，" +
                "必要时到微信悠洗的订单里核对"
        }
        val opened = com.ptu.campus.wechat.WechatLauncher.openWapPay(
            context,
            pay.appId,
            mapOf(
                "appid" to pay.appId,
                "prepayid" to pay.prepayId,
                "package" to pay.packageValue.ifBlank { "Sign=WXPay" },
                "noncestr" to pay.nonceStr,
                "timestamp" to pay.timeStamp,
                "sign" to pay.sign,
            ),
        )
        if (!opened) return "未能调起微信收银台，请确认已安装微信；也可以复制订单号到微信悠洗完成支付"
        YouxiWechatPayBridge.markLaunched(pay.appId)
        return null
    }

    /**
     * 复制订单号并把用户送进微信内置浏览器里的官方悠洗收银台。
     *
     * 注意：`weixin://dl/businessWebview/link/?url=` 深链已被微信判 `invalid_source`
     * （1.9.0 用户截图），所以这里走的是 [com.ptu.campus.wechat.WechatLauncher.openInWechatBrowser]
     * 里「https 直开 → 只拉起微信」的兜底路径，只用于用户手动付款。
     */
    fun payInWechatBrowser(context: Context, orderNumber: String): Boolean {
        val number = orderNumber.trim()
        if (number.isNotEmpty()) {
            runCatching {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("悠洗订单号", number))
            }
        }
        return com.ptu.campus.wechat.WechatLauncher.openInWechatBrowser(context, YOUXI_OFFICIAL_ORDER_LIST_URL)
    }

    /**
     * 复制订单号并打开官方悠洗订单页的兜底路径。
     *
     * `weixin://dl/businessWebview` 深链已被微信来源校验拒绝（未注册开放平台的 App
     * 一律 `invalid_source`，见 [com.ptu.campus.wechat.WechatLauncher] 的说明），
     * 这里实际走 `openInWechatBrowser` 的「系统浏览器直开 → 只拉起微信前台」两步：
     * 用户在收银台登录后可用支付宝付款，或在微信里进入悠洗完成付款。
     *
     * 返回 false 表示浏览器与微信都拉不起来。
     */
    fun openOfficialOrderList(context: Context, orderNumber: String): Boolean {
        val number = orderNumber.trim()
        // 订单号先落剪贴板：即使跳转失败，用户也能把它粘到微信里手动找单。
        if (number.isNotEmpty()) {
            runCatching {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("悠洗订单号", number))
            }
        }
        return com.ptu.campus.wechat.WechatLauncher.openInWechatBrowser(context, YOUXI_OFFICIAL_ORDER_LIST_URL)
    }

    /** 微信是否已安装；界面据此决定是否还要提示「安装微信」。 */
    fun isWechatInstalled(context: Context): Boolean =
        com.ptu.campus.wechat.WechatLauncher.isInstalled(context)
}
