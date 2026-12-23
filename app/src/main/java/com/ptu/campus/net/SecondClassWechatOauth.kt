package com.ptu.campus.net

import org.json.JSONObject
import org.json.JSONTokener
import java.net.URLDecoder

/**
 * 微信网页授权（`snsapi_userinfo`）在 App 内的落地：认回调 URL 里的 `code`，再用官方接口换 openId。
 *
 * 2026-12-22 从官方 H5（`wx.cezone.cn` 的 `app.js`，模块 `6+u4` / `hiWG` / `gyMJ`）还原：
 *
 * ```
 * codePath = https://open.weixin.qq.com/connect/oauth2/authorize
 *            ?appid={APPID}&redirect_uri={REDIRECT_URI}&response_type=code
 *            &scope=snsapi_userinfo&state=dskt#wechat_redirect
 *
 * code   = location.href 里 `code=(.*?)[&|$]` 取出（微信容器里跳回来才有）
 * openId = POST /basic/wechat/{appid}/greet  {appid, code}          ← 前端接口名 getToken
 *          → {access_token:{openId, accessToken}, user:{nickname, headImgUrl}}
 * bind   = POST /basic/user/student/bind {schoolNo,idNo,no,headImg,openId,sysNo}
 *          没有 headImg 时官方前端直接弹「请上传头像」并中止，所以真实头像必须一起带上。
 * ```
 *
 * 换取 code 的那一步（code → openId）只能由服务端做（要 AppSecret），
 * 这正是 `/basic/wechat/{appid}/greet` 的职责，客户端不需要、也拿不到 AppSecret。
 *
 * 本文件只放纯逻辑（URL 拼装、回调解析、响应解析），便于纯 JVM 单测；
 * WebView、网络与落盘分别在 [SecondClassLoginScreen]、[SecondClassLoginClient]、[SecondClassSessionStore]。
 */
object SecondClassWechatOauth {

    /** 官方 H5 写死的回调状态，微信会原样带回。 */
    const val STATE = "dskt"

    /** `/basic/sys_info/school/wechat?no=2nd_classroom&schoolNo=ptu` 返回的公众号 AppID。 */
    const val DEFAULT_APP_ID = "wxaf284e19fd510986"

    /**
     * 公众号配置的「网页授权域名」：`redirect_uri` 只能落在这个域名下。
     *
     * 1.9.2 首版这里写过 `s.docx`（入口 `s.docx/ptu`）。2026-12-22 复测时该域名已经
     * 全局 NXDOMAIN（DNS 查不到，80/443 都报 `No such host is known`），客户端上就是
     * `net::ERR_CONNECTION_CLOSED`。现在回到官方 H5 的真实形态：`redirect_uri` 就是
     * H5 自己（`wx.cezone.cn/wechat/`，见 [SecondClassClient.WEB_BASE]），由官方前端在
     * 回调页把 `code` 交给 `/basic/wechat/{appid}/greet` 换 openId。
     */
    const val AUTH_HOST = "https://wx.cezone.cn"

    /** 官方 H5 的授权回调落点（`redirect_uri`）。 */
    const val REDIRECT_URI = "$AUTH_HOST/wechat/"

    /**
     * 官方 H5 路由里学校号的落点：`#/:no/stdnt`（首页组件）。
     *
     * 2026-12-23 实测结论：H5 是 `mode: "hash"` 的 Vue Router，路由表写的是 `path:"/:no/stdnt"`，
     * 全局守卫 `router.beforeEach` 只做一件事——`localStorage.setItem("schoolNo", to.params.no)`。
     * 1.9.4 之前这里拼的是 `$REDIRECT_URI#$schoolNo`（即 `…/wechat/#ptu`），hash 只有 `ptu`，
     * 匹配不上 `/:no/…`，直接落到 `path:"*"` 的 `error_404`，`to.params.no` 是 `undefined`，
     * 于是 `schoolNo` 被写成字符串 `"undefined"`；H5 随后请求
     * `/basic/sys_info/school/wechat?no=2nd_classroom&schoolNo=undefined` 拿到
     * HTTP 500「未找到对应编号的学校信息！」，拼不出授权地址，页面就停在等待态。
     * 所以入口必须写成**能匹配到 `/:no` 的真实路由**，而不是把学校号裸挂在 `#` 后面。
     */
    const val ENTRY_ROUTE_PREFIX = "/"

    /** 学校号默认值（`/basic/school/no?no=ptu` → 莆田学院）。 */
    const val DEFAULT_SCHOOL_NO = "ptu"

    /**
     * 学校号字符集：官方 `no` 全是小写字母/数字/下划线（`ptu`、`2nd_classroom`）。
     * 入口地址来自常量，但仍要挡住把 `../`、`?`、`#` 拼进 hash 的调用方。
     */
    private val SCHOOL_NO = Regex("""[A-Za-z0-9_]{1,32}""")

    /** 学校号是否可直接拼进 H5 路由。 */
    fun isSafeSchoolNo(raw: String?): Boolean = SCHOOL_NO.matches(raw?.trim().orEmpty())

    /**
     * 官方 H5 入口：`https://wx.cezone.cn/wechat/#/ptu/stdnt`。
     *
     * 学校号同时以 **路径段**（供 `router.beforeEach` 写 `localStorage`）和 **query**
     * （`?schoolNo=ptu`，供 H5 里 `b()` 那段「从域名推学校号」的兜底分支之外显式取值）出现，
     * 两者一致；非法学校号一律退回 [DEFAULT_SCHOOL_NO]，不把未校验的串拼进 URL。
     */
    fun authEntryUrl(schoolNo: String = DEFAULT_SCHOOL_NO): String {
        val no = if (isSafeSchoolNo(schoolNo)) schoolNo.trim() else DEFAULT_SCHOOL_NO
        return "$REDIRECT_URI#$ENTRY_ROUTE_PREFIX$no/stdnt?schoolNo=$no"
    }

    /**
     * 与 [authEntryUrl] 同源的 `redirect_uri`。
     *
     * 官方 H5 是把 `encodeURIComponent(window.location.href)` 塞进 `redirect_uri` 的，
     * 也就是「当前这一页」。App 侧要构造同一份地址，就必须用同一个入口，
     * 否则微信带回来的 `code` 落在 404 页上，H5 的 `code` 读取逻辑（`href.match(/code=/)`）
     * 虽然还是能取到，但页面自身会先报错。
     */
    fun callbackUrl(schoolNo: String = DEFAULT_SCHOOL_NO): String = authEntryUrl(schoolNo)

    /**
     * 微信网页授权地址，逐字对齐官方 H5 的 `codePath`（`app.js` 模块 `6+u4`）。
     *
     * @param redirectUri 授权后跳回的地址，必须与公众号「网页授权域名」同域。
     */
    fun authorizeUrl(
        appId: String = DEFAULT_APP_ID,
        redirectUri: String = "",
        schoolNo: String = DEFAULT_SCHOOL_NO,
    ): String {
        val app = appId.ifBlank { DEFAULT_APP_ID }
        // 空串表示「跟入口保持同一页」，显式传值时才用调用方的地址。
        val target = redirectUri.ifBlank { callbackUrl(schoolNo) }
        return "https://open.weixin.qq.com/connect/oauth2/authorize" +
            "?appid=$app" +
            "&redirect_uri=${java.net.URLEncoder.encode(target, "UTF-8")}" +
            "&response_type=code&scope=snsapi_userinfo&state=$STATE#wechat_redirect"
    }

    /**
     * 中转页里写着的微信授权地址（`<meta http-equiv="refresh">`、`location.href` 或 `<a href>`）。
     *
     * 中转页用 JS 跳走，WebView 如果对 `location.replace` 不回调 `shouldOverrideUrlLoading`，
     * 就会停在白屏上。这里先把页面源码扫一遍，扫到就直接由 App 导航过去。
     */
    fun findAuthorizeUrl(html: String?): String {
        val text = html.orEmpty()
        if (text.isEmpty()) return ""
        val candidates = listOf(
            Regex("""[?&]url=([^"'&<>\s]+open\.weixin\.qq\.com[^"'<>\s]*)""", RegexOption.IGNORE_CASE),
            Regex("""(["'])(https?://open\.weixin\.qq\.com/connect/oauth2/authorize[^"']*)\1""", RegexOption.IGNORE_CASE),
            Regex("""(https?://open\.weixin\.qq\.com/connect/oauth2/authorize[^"'<>\\\s]*)""", RegexOption.IGNORE_CASE),
        )
        for (re in candidates) {
            val raw = re.find(text)?.groupValues?.lastOrNull().orEmpty()
            if (raw.isBlank()) continue
            return decodeEntities(decodeEntities(raw)).replace("&amp;", "&")
        }
        return ""
    }

    /**
     * 页面里残留 `code` 的探针：官方 H5 拿到 code 就 `location.replace` 把 `?code` 抹掉，
     * 所以要从 `location.href`、`document.referrer`、`meta[name=referrer]` 里找。
     *
     * **只回报候选 URL，不在这里判定「这是不是授权结果」**：判定的唯一出口是
     * [SecondClassOauthWeb.callbackMark]（官方域名 + `state=dskt` + code/state 同源），
     * 见 [SecondClassOauthProbe.accept]。1.9.4 之前这里直接返回第一个匹配到的 code，
     * 于是 `document.referrer` 里的旧 code（或站点自己的 `?code=` 统计参数）会被当成
     * 本次授权结果交给后端，一次授权就被一个死码锁死。
     *
     * 返回值形如 `{"src":"location","url":"…"}`（`evaluateJavascript` 会再编码一层 JSON 字符串），
     * 没有候选时返回空串。
     */
    const val PROBE_CODE_JS: String =
        "(function(){try{var o={src:'',url:''};var h=location.href||'';" +
            "if(/[?&#](code|errcode)=/.test(h)){o.src='location';o.url=h;return JSON.stringify(o);}" +
            "var r=document.referrer||'';" +
            "if(/[?&#](code|errcode)=/.test(r)){o.src='referrer';o.url=r;return JSON.stringify(o);}" +
            "var m=(document.querySelector('meta[name=referrer]')||{}).content||'';" +
            "if(/[?&#](code|errcode)=/.test(m)){o.src='referrer';o.url=m;return JSON.stringify(o);}" +
            "return '';}catch(e){return '';}})()"

    /**
     * 解析 [PROBE_CODE_JS] 的回报。
     *
     * 只负责拆包（`evaluateJavascript` 的返回值可能是「JSON 字符串的 JSON 字面量」），
     * **不做任何信任判定**：结果统一交给 [SecondClassOauthProbe.accept]。
     */
    fun parseProbe(raw: String?): SecondClassOauthProbe.Candidate? {
        val text = SecondClassOauthWeb.unquote(raw).trim()
        if (text.isEmpty() || text == "null" || text == "\"\"") return null
        val obj = parseJsonObject(text) ?: return null
        val url = obj.optString("url").trim()
        if (url.isEmpty()) return null
        val source = when (obj.optString("src").lowercase()) {
            "referrer" -> SecondClassOauthProbe.Candidate.Source.REFERRER
            "rendered" -> SecondClassOauthProbe.Candidate.Source.RENDERED
            else -> SecondClassOauthProbe.Candidate.Source.LOCATION
        }
        return SecondClassOauthProbe.Candidate(source, url)
    }

    private fun decodeEntities(s: String): String = s
        .replace("&amp;", "&")
        .replace("&#38;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")

    /** 一次授权的回调结果。 */
    data class Callback(
        val code: String = "",
        /** 微信拒绝授权时带回的错误码（`40029` 等）。 */
        val errorCode: String = "",
        val errorMessage: String = "",
    ) {
        val isSuccess: Boolean get() = code.isNotBlank() && errorCode.isBlank()
    }

    /**
     * 从 WebView 当前地址里取 `code`。
     *
     * 兼容三种落点：
     *  - `https://wx.cezone.cn/wechat/?code=…&state=dskt`（微信授权后跳回）
     *  - `https://wx.cezone.cn/wechat/?code=…&state=dskt#/ptu/stdnt`（H5 路由再叠一层 hash）
     *  - 官方 H5 自己的兜底：地址栏里出现 `?code` 后，它会把 `?code=…&state=dskt` 整段删掉并 `location.replace`。
     *    因此只要 `code` 出现一次就该立刻取走，不能等页面稳定。
     */
    fun parseCallback(url: String?): Callback {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return Callback()
        val code = regexCode(raw)
        val errCode = Regex("""[?&#]errcode=([^&#]+)""").find(raw)?.groupValues?.get(1)
        val errMsg = Regex("""[?&#]errmsg=([^&#]+)""").find(raw)?.groupValues?.get(1)
        return Callback(
            code = code,
            errorCode = errCode?.trim().orEmpty(),
            errorMessage = urlDecode(errMsg?.trim().orEmpty()),
        )
    }

    /** 官方 H5 的取法：`href.match(/code=(.*?)[&|$]/)`。 */
    private fun regexCode(url: String): String =
        Regex("""[?&#]code=([^&#]+)""").find(url)?.groupValues?.get(1)?.trim().orEmpty()

    private fun urlDecode(s: String): String =
        if (s.isEmpty()) s else runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    /** openId 交换结果。 */
    data class WechatUser(
        val openId: String = "",
        val accessToken: String = "",
        val nickname: String = "",
        val headImgUrl: String = "",
    ) {
        val isUsable: Boolean get() = SecondClassWebSession.looksLikeOpenId(openId)
    }

    /**
     * 解析 `POST /basic/wechat/{appid}/greet` 的响应。
     *
     * 期望形如 `{"access_token":{"openId":"o…","accessToken":"…"},"user":{"nickname":"…","headImgUrl":"…"}}`，
     * 但真实响应可能再包一层 `data`，字段也可能叫 `openid` / `open_id`，所以按候选逐个找。
     */
    fun parseWechatUser(json: JSONObject?, raw: String = ""): WechatUser {
        if (json == null) return WechatUser()
        val wraps = buildList {
            add(json)
            json.optJSONObject("data")?.let { add(it) }
            json.optJSONObject("result")?.let { add(it) }
        }
        val tokenWrap = wraps.firstNotNullOfOrNull { it.optJSONObject("access_token") ?: it.optJSONObject("accessToken") }
        val userWrap = wraps.firstNotNullOfOrNull { it.optJSONObject("user") } ?: tokenWrap
        val openId = firstOf(
            tokenWrap?.optString("openId").orEmpty(),
            tokenWrap?.optString("openid").orEmpty(),
            userWrap?.optString("openId").orEmpty(),
            userWrap?.optString("openid").orEmpty(),
            wraps.firstOrNull()?.optString("openId").orEmpty(),
            wraps.firstOrNull()?.optString("openid").orEmpty(),
        ).ifBlank { Regex(""""open_?[Ii]d"\s*:\s*"([^"]+)"""").find(raw)?.groupValues?.get(1).orEmpty() }
        val access = firstOf(
            tokenWrap?.optString("accessToken").orEmpty(),
            tokenWrap?.optString("access_token").orEmpty(),
        )
        val nick = firstOf(
            userWrap?.optString("nickname").orEmpty(),
            userWrap?.optString("wxNickname").orEmpty(),
        )
        val head = firstOf(
            userWrap?.optString("headImgUrl").orEmpty(),
            userWrap?.optString("headimgurl").orEmpty(),
            userWrap?.optString("wxHeadImgUrl").orEmpty(),
        )
        return WechatUser(openId.trim(), access.trim(), nick.trim(), head.trim())
    }

    /** 把 `evaluateJavascript` 的返回值（JSON 文本，可能再编码一层）解析成对象。 */
    fun parseJsonObject(raw: String?): JSONObject? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text == "null") return null
        return runCatching {
            when (val v = JSONTokener(text).nextValue()) {
                is JSONObject -> v
                is String -> JSONObject(v)
                else -> null
            }
        }.getOrNull()
    }

    private fun firstOf(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() && it != "null" }?.trim().orEmpty()
}
