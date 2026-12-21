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
     * 该账号没有当前应用的微信支付 AppID 时，复制订单号并把用户直接送进微信内的悠洗收银台。
     *
     * 走 [com.ptu.campus.wechat.WechatLauncher] 的 `weixin://dl/businessWebview/link/?url=` 深链，
     * 微信会用自己的 webview 打开 [YOUXI_OFFICIAL_ORDER_LIST_URL]，悠洗的登录态与公众号支付能力都在，
     * 用户当场就能付款——这比「只复制订单号、让用户自己在微信里摸到订单列表」少好几步。
     *
     * 返回 false 表示微信没装、深链被 ROM 拦掉、且退化的 https 直开也失败。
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
