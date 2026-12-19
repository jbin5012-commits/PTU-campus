package com.ptu.campus.shared.wanxiao

/**
 * 校园网 Portal（莆田学院 Dr.COM a79 认证页）的纯 HTML 解析，对应 Android `util/CampusNetClient.kt` 的
 * PortalForm / isSuccess / extractMessage / matchesSsid / resolveUrl。
 *
 * 之所以放在 commonMain：这几段是「字符串 + 正则」逻辑，iOS 侧逐行照抄风险高（正则转义、表单 action 相对
 * 路径解析、大小写不敏感匹配），Kotlin 版本能用真实页面做单测；Swift 侧保留同样的实现以便离线运行，
 * 单元测试则用本文件的输出做交叉校验（见 WanxiaoPortalTest）。
 */
object PortalFormParser {

    data class Field(
        val name: String,
        val value: String,
        val type: String,
    )

    data class Form(
        val action: String,
        val fields: List<Field>,
    ) {
        /**
         * 填表：password → 密码；hidden → 原值；其余第一个「像用户名」的框（或第一个 text）→ 账号。
         * 返回按页面顺序排列的 name/value 对。
         */
        fun fill(account: String, password: String): List<Pair<String, String>> {
            val out = ArrayList<Pair<String, String>>()
            var filledUser = false
            for (field in fields) {
                val name = field.name
                val value = field.value
                val type = field.type
                if (type == "password") {
                    out.add(name to password)
                } else if (type == "hidden") {
                    out.add(name to value)
                } else {
                    val lower = name.lowercase()
                    val looksUser = lower.contains("user") || lower.contains("name") || lower.contains("acc") ||
                        lower.contains("ddddd") || lower.contains("uid") || lower.contains("login") ||
                        lower.contains("zhanghao")
                    if (!filledUser && looksUser) {
                        out.add(name to account)
                        filledUser = true
                    } else if (!filledUser && type == "text") {
                        out.add(name to account)
                        filledUser = true
                    } else if (value.isNotBlank()) {
                        out.add(name to value)
                    }
                }
            }
            return out
        }
    }

    private val FORM_RE = Regex("<form[^>]*>(.*?)</form>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ACTION_RE = Regex("action\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
    private val INPUT_RE = Regex("<input[^>]*>", RegexOption.IGNORE_CASE)
    private val ATTR_RE = Regex("(\\w[\\w-]*)\\s*=\\s*[\"']([^\"']*)[\"']")
    private val PASSWORD_RE = Regex("type\\s*=\\s*[\"']?password", RegexOption.IGNORE_CASE)
    private val MESSAGE_RE = Regex("(?:id=[\"']?msg|class=[\"'][^\"']*msg[^\"']*[\"'])[^>]*>([^<]{2,80})<", RegexOption.IGNORE_CASE)
    private val KEYWORD_RE = Regex("(?:密码错误|账号错误|账号不存在|已欠费|未认证|认证失败|用户名[^<]{0,20})")

    /** 找第一个含 password 输入框的 <form>；找不到返回 null（页面结构变了，走 WebView 手工认证）。 */
    fun parse(html: String, baseUrl: String): Form? {
        val forms = FORM_RE.findAll(html).toList()
        val chosen = forms.firstOrNull { form ->
            INPUT_RE.findAll(form.value).any { PASSWORD_RE.containsMatchIn(it.value) }
        } ?: return null
        val tag = chosen.value.substringBefore(">")
        val rawAction = ACTION_RE.find(tag)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() } ?: baseUrl
        val action = resolveUrl(baseUrl, rawAction.trim()) ?: rawAction
        val fields = ArrayList<Field>()
        for (match in INPUT_RE.findAll(chosen.value)) {
            val attrs = LinkedHashMap<String, String>()
            for (attr in ATTR_RE.findAll(match.value)) {
                attrs[attr.groupValues[1].lowercase()] = attr.groupValues[2]
            }
            val name = attrs["name"] ?: continue
            val type = attrs["type"]?.lowercase() ?: "text"
            if (type == "submit" || type == "button" || type == "image" || type == "checkbox" || type == "radio") continue
            fields.add(Field(name = name, value = attrs["value"] ?: "", type = type))
        }
        return Form(action = action, fields = fields)
    }

    /** 成功判定：返回页面正文或最终 URL 里出现任一标记。 */
    fun isSuccess(text: String): Boolean {
        val lower = text.lowercase()
        return lower.contains("认证成功") || lower.contains("登录成功") || lower.contains("上线成功") ||
            lower.contains("success") || lower.contains("logonok") || lower.contains("welcome") ||
            lower.contains("已上线") || lower.contains("注销成功") || lower.contains("logout")
    }

    /** 失败原因：优先取带 msg 的节点文本，再退回关键字。 */
    fun extractMessage(html: String): String? {
        val msg = MESSAGE_RE.find(html)?.groupValues?.getOrNull(1)?.trim()
        if (!msg.isNullOrEmpty()) return msg
        return KEYWORD_RE.find(html)?.value
    }

    /** 该页面/最终 URL 是否「注销成功」这类已下线结果（给 UI 区分登录/登出）。 */
    fun isLogoutSuccess(text: String): Boolean {
        val lower = text.lowercase()
        return lower.contains("注销成功") || lower.contains("下线成功") || lower.contains("logoff") ||
            lower.contains("logout") || lower.contains("已离线")
    }

    /** SSID 关键字支持逗号/竖线/分号/空格/斜杠分隔，命中任一即视为校园网。 */
    fun matchesSsid(ssid: String?, keyword: String): Boolean {
        if (ssid.isNullOrBlank()) return false
        val parts = keyword.split(',', '|', ';', ' ', '/')
        for (raw in parts) {
            val key = raw.trim()
            if (key.isEmpty()) continue
            if (ssid.contains(key, ignoreCase = true)) return true
        }
        return false
    }

    /**
     * 相对 URL → 绝对 URL。支持 "http(s)://…"、"//host/path"、"/path"、"path"、"?query"。
     * 解析不到返回 null（调用方退回原始 action，让服务端报错）。
     */
    fun resolveUrl(baseUrl: String, reference: String): String? {
        if (reference.startsWith("http://") || reference.startsWith("https://")) return reference
        val schemeEnd = baseUrl.indexOf("://")
        if (schemeEnd < 0) return null
        val scheme = baseUrl.substring(0, schemeEnd)
        val afterScheme = baseUrl.substring(schemeEnd + 3)
        val hostEnd = afterScheme.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val authority = if (hostEnd < 0) afterScheme else afterScheme.substring(0, hostEnd)
        val pathAndMore = if (hostEnd < 0) "" else afterScheme.substring(hostEnd)
        val basePath = pathAndMore.substringBefore('#').substringBefore('?')
        return when {
            reference.isEmpty() -> "$scheme://$authority$basePath"
            reference.startsWith("//") -> "$scheme:$reference"
            reference.startsWith("/") -> "$scheme://$authority$reference"
            reference.startsWith("?") -> "$scheme://$authority$basePath$reference"
            reference.startsWith("#") -> "$scheme://$authority$pathAndMore.substringBefore('?')" +
                (if (pathAndMore.contains('?')) "?" + pathAndMore.substringAfter('?') else "") + reference
            else -> {
                val dir = if (basePath.isEmpty()) "/" else basePath.substring(0, basePath.lastIndexOf('/') + 1)
                "$scheme://$authority$dir$reference"
            }
        }
    }

    /** 探测结果判定：只对「200 + HTML 页面」判断是否认证页。 */
    fun looksLikePortal(body: String): Boolean {
        val lower = body.lowercase()
        return lower.contains("<form") || lower.contains("redirect") || lower.contains("location") || body.contains("认证")
    }
}
