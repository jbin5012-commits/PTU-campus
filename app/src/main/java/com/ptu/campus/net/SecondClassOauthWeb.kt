package com.ptu.campus.net

import org.json.JSONTokener

/**
 * 微信授权 WebView 的**纯策略**：UA 补丁、回调认定、导航拦截与「白屏」判定。
 *
 * 1.9.2 的白屏是自己停出来的：`createAuthWebView` 原来在 `onPageStarted` 里对**每一个**
 * URL 无条件 `stopLoading()`，于是从官方 H5 入口到 `open.weixin.qq.com` 授权页，
 * 每一帧正文都被掐断，WebView 从头到尾只有一片白。这里把「这个 URL 是不是微信带回来的结果」
 * 「能不能停文档」「UA 里是不是已经打过补丁」抽成纯函数，WebView 只负责调用，
 * 行为可以被单测钉住，不会再被后续改动悄悄改回去。
 *
 * 取 `code` 仍然复用 [SecondClassWechatOauth.parseCallback]，本文件不重复实现解码。
 */
object SecondClassOauthWeb {

    /**
     * 给系统默认 UA 补的微信标记。
     *
     * 官方 H5（`wx.cezone.cn`）与微信授权页都按 UA 判断是不是微信内核；
     * 1.9.2 首版把整串 UA 换成官方 H5 的字符串（缺 `Dalvik/2.1.0 (Linux; U; Android …)` 段），
     * 微信侧直接回空文档。这里只**追加**，不动系统 UA 的有效部分。
     */
    const val WECHAT_UA_MARK =
        "MicroMessenger/8.0.80.3220(0x28005033) WeChat/arm64 Weixin NetType/WIFI"

    /** 微信网页授权页所在域名（这一跳本身不会带回结果）。 */
    private const val AUTHORIZE_HOST = "open.weixin.qq.com"

    /** 官方 H5 / 回调落点所在域名（[SecondClassWechatOauth.AUTH_HOST] 的主机名）。 */
    private const val AUTH_HOST_NAME = "wx.cezone.cn"

    /** 回调里官方 `state=dskt` 参数（前后都必须是参数边界）。 */
    private val STATE_PARAM = Regex("""[?&]state=${Regex.escape(SecondClassWechatOauth.STATE)}(?:&|$)""")

    /**
     * 把微信标记补到系统 UA 后面。
     *
     * 同一个 `WebSettings` 读出来的 `userAgentString` 在被写过一次之后就已经带着标记，
     * 直接 `userAgentString + 标记` 会拼成 `… MicroMessenger/… MicroMessenger/…`，
     * 所以这里先判断是否已经补过：已补过的原样返回，保证反复调用结果不变。
     */
    fun applyWechatUa(base: String, mark: String = WECHAT_UA_MARK): String {
        val head = base.trim()
        val tail = mark.trim()
        if (head.isEmpty()) return tail
        if (looksLikeWechat(head)) return head
        return head + " " + tail
    }

    /** UA 里是否已经带微信标记（`MicroMessenger` 与 `WeChat` 必须同时出现才算补过）。 */
    fun looksLikeWechat(ua: String?): Boolean {
        val text = ua.orEmpty()
        return text.contains("MicroMessenger") && text.contains("WeChat")
    }

    /**
     * 该不该在 `onPageStarted` 里把文档停住。
     *
     * 只有「微信把结果带回来了」的地址才允许停：`code` 已经在地址栏里取到，
     * 再让官方 H5 跑起来只会把它 `location.replace` 抹掉，并且我们马上就会关掉这个 WebView。
     *
     * **其它任何地址都不能停**——官方 H5 入口、`open.weixin.qq.com` 授权页、错误页，
     * 停了就只有白屏。1.9.2 的无条件 `stopLoading()` 正是用户看到的白页。
     */
    fun shouldStopDocument(url: String?): Boolean = callbackMark(url) != null

    /** 微信带回的授权结果（只关心「有没有结果」，不看页面渲染成什么样）。 */
    data class CallbackMark(
        val code: String = "",
        val errorCode: String = "",
        val errorMessage: String = "",
    )

    /**
     * 从一个地址里认出微信的授权结果；不是回调就返回 `null`。
     *
     * 只认两种情况：微信放行（`code=…`）与微信拒绝（`errcode=…` + `errmsg=…`），
     * 且必须出现在查询串里、主机是官方域名：
     *  - `open.weixin.qq.com` 是授权页本身，它的 `response_type=code` 不是结果，直接排除；
     *  - H5 的 hash 路由（`#/ptu/stdnt`）里也可能出现 `code` 字样，只看 `?` 到 `#` 之间，
     *    否则会把页面内路由误当成授权码。
     */
    fun callbackMark(url: String?): CallbackMark? {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val host = hostOf(raw)
        if (host == AUTHORIZE_HOST) return null
        if (!isOfficialHost(host)) return null
        val query = queryOf(raw)
        if (!query.contains("code=") && !query.contains("errcode=")) return null
        val cb = SecondClassWechatOauth.parseCallback("?$query")
        if (cb.code.isBlank() && cb.errorCode.isBlank()) return null
        // 有 code 还必须带官方 state，避免把站点自己的 `?code=`（统计、分享码）当授权码。
        // state 可以出现在 code 前后，所以按「参数边界」匹配而不是找固定子串。
        if (cb.code.isNotBlank() && !STATE_PARAM.containsMatchIn(query)) return null
        return CallbackMark(cb.code, cb.errorCode, cb.errorMessage)
    }

    /**
     * 回调页地址是否落在官方域名下。
     *
     * `redirect_uri` 只能是公众号「网页授权域名」，也就是 `wx.cezone.cn`
     * （见 [SecondClassWechatOauth.REDIRECT_URI]）；别的域名上出现的 `code` 不可能来自微信。
     */
    fun isCallbackUrl(url: String?): Boolean = isOfficialHost(hostOf(url?.trim().orEmpty()))

    /**
     * 下一步该不该换一个入口重来。
     *
     * 上次落到的 `open.weixin.qq.com` 地址会把 `appid` / `redirect_uri` / `state` 写死在查询串里，
     * 一旦 `state` 被消费过、或 Cookie 与那次授权对不上，再打开就只回一张空页。
     * 所以只有当前地址仍是官方 H5 入口时才算「路走对了」，其余一律建议回到入口重进。
     */
    fun shouldReenterFromEntry(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return true
        val host = hostOf(raw)
        return !(isOfficialHost(host) && raw.contains("/wechat/"))
    }

    /**
     * 这一页是不是微信的「请在微信客户端打开」拦截页（`open.weixin.qq.com` 上的壳页）。
     *
     * 2026-12-23 实测：`open.weixin.qq.com/connect/oauth2/authorize?...` 在**任何**非微信内核的
     * 浏览器/WebView 里都会先 301 到带 `connect_redirect=1` 的地址，再回一段 1 KB 左右的 HTML，
     * 里面的脚本判断 `navigator.userAgent` 不含 `micromessenger` 就把整页换成「请在微信客户端打开」。
     * 即使把 UA 补成 `MicroMessenger`（[applyWechatUa]），微信侧也不会因此发放授权页——
     * 它依赖微信客户端会话，而这个会话第三方 App 造不出来：
     *  - 第三方 App 无法把 https 链接送进微信内置浏览器（`weixin://dl/businessWebview/link`
     *    被微信的来源校验拒绝，返回 invalid_source，见 [com.ptu.campus.wechat.WechatLauncher]）；
     *  - 微信开放平台 `SendAuth.Req` 需要「移动应用」AppID，本仓库没有（只有一个公众号 AppID）。
     *
     * 所以识别出这一页时**不能**继续干等 180 秒，而应立即告诉用户发生了什么、还能怎么走。
     */
    fun isWechatClientGate(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return false
        if (hostOf(raw) != AUTHORIZE_HOST) return false
        return raw.contains("/connect/oauth2/authorize") ||
            raw.contains("/connect/confirm") ||
            raw.contains("connect_redirect")
    }

    /**
     * 命中 [isWechatClientGate] 时给用户的说明。
     *
     * 必须说清三件事：这不是密码错了、微信授权只能在微信里点、以及现在仍能用的替代路径
     * （用学号+密码登录），否则用户只会以为 App 坏了。
     */
    fun wechatGateHint(url: String?): String {
        if (!isWechatClientGate(url)) return ""
        return "微信只允许在微信客户端内完成这个公众号的网页授权，第三方 App 里的页面拿不到授权页。" +
            "请改用下面的「学号 + 密码」登录（功能完全一样，绑定后同样能同步第二课堂）。"
    }

    /**
     * `wx.cezone.cn/wechat/` 这一类页面是不是「空白文档」。
     *
     * `evaluateJavascript` 交回来的是 JSON 字面量（带引号、可能带 `\uXXXX`），
     * 所以先按 JSON 解析再判断；解析不出来按原文处理。
     */
    fun looksBlank(rawEvalResult: String?): Boolean = unquote(rawEvalResult).isBlank()

    /** 把 `evaluateJavascript` 的结果（JSON 字符串字面量）还原成文本。 */
    fun unquote(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text == "null") return ""
        return runCatching {
            // `evaluateJavascript` 的返回值只有三种：`null`、`"字符串"`、JSON 对象/数组。
            // 字符串要解转义（正文里可能带 `\uXXXX`），其它一律按源码文本处理。
            when (val v = JSONTokener(text).nextValue()) {
                is String -> v
                null -> ""
                else -> v.toString()
            }
        }.getOrDefault(text)
    }

    /**
     * 文档空白时给用户看的话。必须说清「这是网络/微信侧的问题，不是你没点」，并给出下一步。
     */
    fun blankPageHint(url: String?): String {
        val host = hostOf(url?.trim().orEmpty())
        return when {
            host == AUTHORIZE_HOST ->
                "微信授权页返回了空白页面（没有正文）。多半是网络被拦截或微信侧临时异常，" +
                    "请换用 Wi-Fi/移动数据后点「重试」，或点「换一条路重试」从官方入口重新进入。"
            isOfficialHost(host) ->
                "官方页面返回了空白内容（可能是脚本被拦截或 Cookie 被清）。" +
                    "请点「重试」；仍然空白就点「换一条路重试」，从官方入口重新走一遍授权。"
            else ->
                "页面没有加载出任何内容。请检查网络后点「重试」。"
        }
    }

    /** 从地址里取主机名（小写、去掉端口）；取不到返回空串。 */
    fun hostOf(url: String): String {
        val idx = url.indexOf("://")
        if (idx <= 0) return ""
        val after = url.substring(idx + 3)
        val end = after.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val hostPort = if (end >= 0) after.substring(0, end) else after
        return hostPort.substringBefore(':').lowercase()
    }

    private fun isOfficialHost(host: String): Boolean =
        host == AUTH_HOST_NAME || host.endsWith(".$AUTH_HOST_NAME")

    /** 只取查询串（`?` 之后、`#` 之前），避开 hash 路由里同名的参数。 */
    private fun queryOf(url: String): String {
        val start = url.indexOf('?')
        if (start < 0) return ""
        val hash = url.indexOf('#', start)
        // `#` 出现在 `?` 之前时，`?` 属于 hash 路由的内部参数
        // （`https://wx.cezone.cn/wechat/#/ptu/login?code=abc&state=dskt`），
        // 那不是真实的查询串。此时 `indexOf('#', start)` 必然返回 -1，
        // 若只按 -1 分支走就会把整段 hash 当查询串解析，把一个路由参数误判成授权回调。
        if (hash < 0) {
            val earlierHash = url.indexOf('#')
            return if (earlierHash in 0 until start) "" else url.substring(start)
        }
        return url.substring(start, hash)
    }
}
