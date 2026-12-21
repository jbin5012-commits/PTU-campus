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

    /** 该账号没有当前应用的微信支付 AppID 时，复制订单号并进入微信内的悠洗订单列表。 */
    fun openOfficialOrderList(context: Context, orderNumber: String): Boolean {
        val number = orderNumber.trim()
        if (number.isBlank()) return false
        return runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return false
            clipboard.setPrimaryClip(ClipData.newPlainText("悠洗订单号", number))
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(YOUXI_OFFICIAL_ORDER_LIST_URL))
                .setPackage("com.tencent.mm")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
