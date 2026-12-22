package com.ptu.campus.wechat

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 微信客户端的存在性探测、「系统浏览器打开 H5 收银台」与 WAP 支付通道的唯一入口。
 *
 * 背景：悠洗与胖乖的支付参数都是**公众号 / 小程序 JSAPI**，不是 APP 支付。
 * 本应用没有这两家的商户号与开放平台签名，因此无法自己构造 `PayReq`。
 *
 * 2026-12 实测：曾经「未公开但长期稳定」的内置浏览器深链
 * `weixin://dl/businessWebview/link/?url=…` 已被新版微信加了**来源校验**——
 * 未在微信开放平台注册（包名+签名绑定）的第三方 App 一律回
 * 「对不起，当前页面无法访问 / 提示: invalid_source」（1.9.0 用户截图实锤），
 * 且发送方 Intent 已被微信接住、`startActivity` 返回成功，属于「假成功」。
 * 因此这里不再发该深链；打开官方收银台只剩两条真实可行的路：
 *  - `https://` 直开系统浏览器：用户在收银台重新登录后可用支付宝等通道付款；
 *  - 拉起微信前台（`weixin://`，不受来源校验限制），用户自行进入悠洗付款。
 * 拉起收银台付款本身走 [openWapPay]（`weixin://wap/pay`），那是微信留给商户
 * H5 的正门，同样不需要开放平台注册。
 */
object WechatLauncher {

    /** 微信的包名；所有「是否装了微信」的判断都以它为准。 */
    const val WECHAT_PACKAGE = "com.tencent.mm"

    /** WAP（非微信浏览器）收银台通道；微信的 `WXCustomSchemeEntryActivity` 认这个 host。 */
    private const val WECHAT_WAP_PAY_SCHEME = "weixin://wap/pay"

    /** 是否安装了微信。查询失败按「未安装」处理，避免把用户丢进一个打不开的 Intent。 */
    fun isInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(WECHAT_PACKAGE, 0)
        true
    }.getOrDefault(false)

    /**
     * 打开官方收银台的兑底路径（不再进入微信内置浏览器）。
     *
     * `weixin://dl/businessWebview/link/?url=…` 深链已被微信来源校验拒绝：
     * 未注册开放平台的 App 一律 `invalid_source`，且发出方拿到的是假成功（Intent
     * 被微信接住、返回 true，但微信里显示的是错误页），已从本方法移除。现在只有两步：
     *
     *  1. `https://` 直开系统浏览器：官方收银台在浏览器里可重新登录（短信验证码），
     *     并可用支付宝等非微信通道付款；
     *  2. 浏览器拉不起来时，只把微信拉到前台，用户自行进入悠洗完成付款。
     *
     * 返回 `true` 只代表「页面已交给浏览器或微信已到前台」，付款是否完成
     * 仍以服务端的订单状态为准，由调用方提示用户回来刷新。
     */
    fun openInWechatBrowser(context: Context, url: String): Boolean {
        val target = url.trim()
        if (target.isEmpty()) return false
        val app = context.applicationContext

        // 1) 直开系统浏览器：官方收银台在浏览器里可登录并用支付宝付款。
        if (start(app, target)) return true

        // 2) 打不开时至少把微信拉到前台，用户在微信里自己点进订单。
        if (isInstalled(app)) return start(app, "weixin://")
        return false
    }

    /** 只把微信拉到前台（用于「订单号已复制，请到微信付款」这类提示后的引导）。 */
    fun openWechat(context: Context): Boolean =
        isInstalled(context) && start(context.applicationContext, "weixin://")

    /**
     * 把 WebView 里碰到、但只有微信认得的地址交给微信客户端。
     *
     * 网页授权链路里会出现两类非 http 地址：微信公众号自定义 scheme
     * （`wx{appid}://oauth?…`，由微信 OPEN SDK 的 `WXCustomSchemeEntryActivity` 接）与
     * 微信私有 scheme（`weixin://`）。嵌在 App 里的 WebView 一律加载不了它们，
     * 表现就是一张白页外加 `ERR_UNKNOWN_URL_SCHEME`，所以交给系统去开：
     *
     *  - 不是 `wx…://` / `weixin://` 的地址不动（不替调用方做决定）；
     *  - 没装微信直接返回 false，调用方据此给出「请装微信」的中文提示；
     *  - 只有真的把 Intent 交出去才返回 true，`start` 会吞掉 `ActivityNotFoundException`。
     */
    fun openUrl(context: Context, url: String): Boolean {
        val target = url.trim()
        if (target.isEmpty()) return false
        if (!isWechatScheme(target)) return false
        val app = context.applicationContext
        if (!isInstalled(app)) return false
        return start(app, target)
    }

    /**
     * 是不是只有微信认得的 scheme：`weixin://…` 或公众号自定义 scheme `wx{appid}://…`。
     *
     * `wx{appid}` 段固定是 `wx` + 16~18 位字母数字（官方 AppID，如 `wxaf284e19fd510986`）；
     * 收窄成这个形状是为了不把 `wxyz_thing://` 之类的自家 scheme 误发给微信。
     */
    fun isWechatScheme(url: String): Boolean {
        val target = url.trim().lowercase()
        if (target.startsWith("weixin://")) return true
        val scheme = target.substringBefore("://", "")
        if (scheme.length < 6 || scheme.startsWith("weixin")) return false
        if (target.length <= scheme.length + 3) return false
        return scheme.startsWith("wx") && scheme.drop(2).all { it in '0'..'9' || it in 'a'..'z' }
    }

    /**
     * 用微信的 **WAP 支付**通道付款（`weixin://wap/pay?…` 或 `weixin://wap/pay/<query>`）。
     *
     * 这条通道本来就是给「在微信之外打开的 H5 收银台」准备的：非微信浏览器里
     * `WeixinJSBridge` 不存在，商户页面会 `location.href` 到 `weixin://wap/pay`，
     * 微信的 `WXCustomSchemeEntryActivity` 认识 `wap` 这个 host，`preLogin` 先拉起登录，
     * 登录后把 query 交给钱包插件调起收银台。因此只要把商户按「MWEB 下单」算出来的
     * 那串参数原样拼进 query，微信就能像收到网页跳转一样弹出付款页 —— 不需要微信开放平台
     * 的 AppID 与包名签名。服务端对 APP 支付（payWay 12）返回的就是这套字段
     * （`{appid, partnerid, prepayid, package, noncestr, timestamp, sign}`），
     * 以前把它们塞进 OpenSDK 的 `PayReq` 才会被微信报「签名错误」。
     *
     * @param appId 商户下单用的 AppID；为空时省略该段（微信要求与下单时一致）。
     * @param payment 服务端的 `payData`：`prepayid / package / noncestr / timestamp / sign`。
     * @return 是否已把意图交给微信。
     */
    fun openWapPay(context: Context, appId: String, payment: Map<String, String>): Boolean {
        val app = context.applicationContext
        if (!isInstalled(app)) return false
        val query = buildList {
            payment["appid"]?.trim()?.takeIf { it.isNotEmpty() }?.let { add("appid=" + Uri.encode(it)) }
            payment["prepayid"]?.trim()?.takeIf { it.isNotEmpty() }?.let { add("prepayid=" + Uri.encode(it)) }
            payment["package"]?.trim().orEmpty().ifEmpty { "Sign=WXPay" }.let { add("package=" + Uri.encode(it)) }
            payment["noncestr"]?.trim()?.takeIf { it.isNotEmpty() }?.let { add("noncestr=" + Uri.encode(it)) }
            payment["timestamp"]?.trim()?.takeIf { it.isNotEmpty() }?.let { add("timestamp=" + Uri.encode(it)) }
            payment["sign"]?.trim()?.takeIf { it.isNotEmpty() }?.let { add("sign=" + Uri.encode(it)) }
        }.joinToString("&")
        if (query.isBlank()) return false
        // `?` 形式对各家 ROM 最通用；部分机型只认把 query 直接跟在 host 后面的写法，依次尝试。
        if (start(app, "$WECHAT_WAP_PAY_SCHEME?$query")) return true
        return start(app, "$WECHAT_WAP_PAY_SCHEME/$query")
    }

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
