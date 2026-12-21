package com.ptu.campus.wechat

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 微信客户端的存在性探测与「在微信内置浏览器里打开某个 H5 页面」的唯一入口。
 *
 * 背景：悠洗与胖乖的支付参数都是**公众号 / 小程序 JSAPI**，不是 APP 支付。
 * 本应用没有这两家的商户号与开放平台签名，因此无法自己构造 `PayReq`；
 * 能真正做到「点一下就走微信付款」的方式，是把用户直接送进微信内置浏览器里的官方收银台。
 * 微信为此提供了未公开但长期稳定的深链：
 *
 *     weixin://dl/businessWebview/link/?url=<URL 编码后的 https 地址>
 *
 * 微信会用自己的 webview 打开该地址，登录态与公众号支付能力都在，用户当场就能付款。
 * 该深链不可用时退回 `https://` 直开（浏览器 / 微信外打开页面也能登录支付），
 * 两条路都失败才返回 false，由界面层给出「请手动打开微信」的提示。
 */
object WechatLauncher {

    /** 微信的包名；所有「是否装了微信」的判断都以它为准。 */
    const val WECHAT_PACKAGE = "com.tencent.mm"

    /** 微信内置浏览器深链前缀。 */
    private const val WECHAT_WEBVIEW_SCHEME = "weixin://dl/businessWebview/link/?url="

    /** 是否安装了微信。查询失败按「未安装」处理，避免把用户丢进一个打不开的 Intent。 */
    fun isInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(WECHAT_PACKAGE, 0)
        true
    }.getOrDefault(false)

    /**
     * 在微信内置浏览器里打开 [url]。
     *
     * 返回 `true` 表示已经交给微信（或退回到系统浏览器并成功打开）。
     * 注意：返回 true 只代表「跳转成功」，付款是否完成仍以服务端的订单状态为准。
     */
    fun openInWechatBrowser(context: Context, url: String): Boolean {
        val target = url.trim()
        if (target.isEmpty()) return false
        val app = context.applicationContext

        // 1) 首选的微信内置浏览器深链。
        val encoded = Uri.encode(target, "UTF-8")
        if (isInstalled(app) && start(app, WECHAT_WEBVIEW_SCHEME + encoded)) return true

        // 2) 退一步：直接用 https 打开。微信已安装时系统仍可能把它交给微信打开。
        if (start(app, target)) return true

        // 3) 再退一步：只把微信拉到前台，用户在微信里自己点进订单。
        if (isInstalled(app)) return start(app, "weixin://")
        return false
    }

    /** 只把微信拉到前台（用于「订单号已复制，请到微信付款」这类提示后的引导）。 */
    fun openWechat(context: Context): Boolean =
        isInstalled(context) && start(context.applicationContext, "weixin://")

    /** 发一个 VIEW Intent；任何异常都吞掉并返回 false，调用方用返回值决定提示文案。 */
    private fun start(context: Context, raw: String): Boolean = runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(raw)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.recoverCatching { error ->
        if (error is ActivityNotFoundException) {
            false
        } else if (error is SecurityException) {
            // 部分 ROM 对 weixin:// 有额外的跳转限制，视为不可用。
            false
        } else {
            false
        }
    }.getOrDefault(false)
}
