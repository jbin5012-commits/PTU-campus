package com.ptu.campus.remote

import java.net.URI
import java.net.URISyntaxException

/**
 * 远程配置的纯逻辑层：解析、校验、回退。
 *
 * 设计约束（1.9.5）：
 * - **不执行任何远程代码**：配置只描述「显隐 / 网址 / 文案」，没有任何可执行入口；
 * - **容忍未知字段**：只取自己认识的键，其余一律忽略；
 * - **整份丢弃**：`version` 不合法、或 JSON 根本不是对象时返回 null，调用方继续用缓存/默认值；
 * - **单条丢弃**：`service_links` 里某一条不合法只丢这一条，其余照常生效；
 * - 纯 JVM 可测：不依赖 Android，`org.json` 由单元测试提供真实实现。
 *
 * 关于 `service_links`：**只允许覆盖「纯网页跳转」的入口**。
 * 原生协议客户端（图书馆 libtop、第二课堂 cezone、志愿汇、胖乖、悠洗等）的
 * API 地址、签名密钥、证书边界一律写死在代码里，绝不接受远程下发——
 * 远程配置一旦能改鉴权端点，就等于把账号交出去。这里的三个 id 都是
 * 「用系统浏览器/WebView 打开的一个公开网页」，不含任何登录凭据。
 */
object RemoteConfigPolicy {

    /** 只接受的状态码 / 结构版本。以后加新版本时在这里显式放行。 */
    const val SUPPORTED_VERSION = 1

    /** 允许的服务链接 scheme：只接受 https。 */
    const val HTTPS = "https://"

    /** 赞赏码只认这一个主机。 */
    const val SPONSOR_HOST = "raw.githubusercontent.com"

    /** 主机名总长度上限（RFC 1035 建议值）。 */
    private const val MAX_HOST_LENGTH = 253

    private const val MAX_LABEL_LENGTH = 63

    /** 允许出现在配置里的功能标识。 */
    val FEATURE_FLAGS: List<String> = listOf(
        "today_campus",
        "second_class",
        "volunteer",
        "pangguai",
        "library",
        "youxi_laundry",
    )

    /**
     * 包内默认的服务链接——**只列真的有消费点的入口**。
     *
     * 每一项都对应界面上一个「打开某个公开网页」的按钮：
     * - `official-site`：莆田学院官网（关于页 / 身份码页）
     * - `smart-campus`：智慧校园服务平台（关于页）
     * - `pay-platform`：官方缴费平台（身份码页）
     *
     * 之前这里还写过 library / jw / campusnet / ykt / secondclass / volunteer，
     * 但它们全是原生协议客户端的端点或登录页，没有安全的消费点，已经删除：
     * 留一个永远不会生效的键，比没有这个键更糟。
     *
     * 键名与 [ServiceLinks.ALL] 必须一一对应：`ServiceLinksTest` 会逐项核对，
     * 新增一项却没有页面订阅（或页面订阅了却不在这里）都会让单测失败。
     */
    val DEFAULT_SERVICE_LINKS: Map<String, String> = linkedMapOf(
        ServiceLinks.OFFICIAL_SITE to "https://www.ptu.edu.cn/",
        ServiceLinks.SMART_CAMPUS to "https://oss.ptu.edu.cn/",
        ServiceLinks.PAY_PLATFORM to "https://sfpt.ptu.edu.cn/",
    )

    /** 解析结果为空时的兜底值：所有开关开、没有覆盖、文案用包内默认。 */
    val EMPTY: RemoteConfig = RemoteConfig(
        featureFlags = emptyMap(),
        serviceLinks = emptyMap(),
        qqGroup = "",
        sponsorCodeUrl = "",
    )

    /**
     * 解析整份配置。
     *
     * 返回 null 表示「这份配置不可用」——调用方应当继续用缓存或包内默认值，
     * 并且**不要**把它写进缓存。
     */
    fun parse(json: String?): RemoteConfig? {
        val text = json?.trim().orEmpty()
        if (text.isEmpty()) return null
        val root = runCatching { org.json.JSONObject(text) }.getOrNull() ?: return null
        // version 必须有且是 JSON 整数；缺失、字符串 "1"、1.5、布尔、null 一律视为损坏。
        // 这里不能用 getInt：它会替 "1" 做字符串→数字的宽松转换，等于放行一份格式错误的文件。
        val rawVersion = root.opt("version")
        // 必须显式落到 Long：直接把 when 的结果推成 Any 后，`version != 1L` 会变成
        // 「Int 与 Long 比」永远判不等，整份配置被误丢。
        val version: Long = when (rawVersion) {
            is Int -> rawVersion.toLong()
            is Long -> rawVersion
            else -> return null
        }
        if (version != SUPPORTED_VERSION.toLong()) return null

        return RemoteConfig(
            featureFlags = parseFlags(root.optJSONObject("feature_flags")),
            serviceLinks = parseLinks(root.optJSONObject("service_links")),
            qqGroup = parseQqGroup(root.optJSONObject("author")),
            sponsorCodeUrl = parseSponsorUrl(root.optJSONObject("author")),
        )
    }

    /** 功能开关：只接受 Boolean 值，非 Boolean（字符串、数字、null）一律忽略。 */
    private fun parseFlags(obj: org.json.JSONObject?): Map<String, Boolean> {
        if (obj == null) return emptyMap()
        val out = LinkedHashMap<String, Boolean>()
        for (key in obj.keys().asSequence()) {
            if (key !in FEATURE_FLAGS) continue
            val raw = obj.opt(key)
            if (raw is Boolean) out[key] = raw
        }
        return out
    }

    /**
     * 服务链接：逐条校验，坏的那条丢掉，其余保留。
     *
     * 只覆盖已知服务标识（未知 id 忽略，避免远程塞进来任意入口）。
     */
    private fun parseLinks(obj: org.json.JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (key in obj.keys().asSequence()) {
            if (key !in DEFAULT_SERVICE_LINKS) continue
            val raw = obj.optString(key, "")
            if (isSafeServiceUrl(raw)) out[key] = raw.trim()
        }
        return out
    }

    private fun parseQqGroup(author: org.json.JSONObject?): String {
        val raw = author?.optString("qq_group", "").orEmpty().trim()
        // 群号只允许数字，长度上限防一手明显垃圾数据。
        if (raw.isEmpty() || raw.length > 20) return ""
        return if (raw.all { it.isDigit() }) raw else ""
    }

    private fun parseSponsorUrl(author: org.json.JSONObject?): String {
        val raw = author?.optString("sponsor_code_url", "").orEmpty().trim()
        return if (isAllowedSponsorUrl(raw)) raw else ""
    }

    // ---------------- 单项校验 ----------------

    /**
     * 服务链接是否安全。
     *
     * 明确拒绝：
     * - 非 https（http / javascript: / data: / file: / 自定义 scheme）；
     * - 反斜杠（`https://a.com\@b.com` 这类会被某些客户端当成分隔符）；
     * - userinfo（`https://user:pw@host/`）、空 authority；
     * - 非法主机：空、含下划线/空格/控制字符/非 ASCII、单段无点、以点开头或结尾、连续点、超长；
     * - 非法端口：非数字、越界、空的 `:`、多段 `host:80:80`；
     * - authority 与「解析出的 host[:port]」不一致——凡是两个解析器可能读出不同主机的写法
     *   （`https://raw.githubusercontent.com@evil.com/`、`https://a.com%2f@b.com/`）一律拒绝。
     */
    fun isSafeServiceUrl(url: String?): Boolean {
        val text = url?.trim().orEmpty()
        if (text.isEmpty() || text.length > MAX_URL_LENGTH) return false
        if (!text.startsWith(HTTPS, ignoreCase = true)) return false
        // 反斜杠一律拒绝：部分解析器把它等同于 '/'，会被用来伪造成另一个主机。
        if (text.contains('\\')) return false
        // 空白 / 控制字符（含全角空格之外的不可见字符）一律视为乱码。
        if (text.any { it.isWhitespace() || it.isISOControl() }) return false
        // 非 ASCII 一律拒绝：不处理 IDN，避免同形字伪装主机。
        if (text.any { it.code > 0x7E }) return false

        val uri = try {
            URI(text)
        } catch (_: URISyntaxException) {
            return false
        } catch (_: Exception) {
            return false
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        // 不允许 fragment 参与主机判定之外的花样写法：`https://a.com#@b.com` 这类
        // 在别的解析器里还能被当成 userinfo，直接拒绝比逐个兼容更安全。
        if (uri.rawFragment != null && uri.rawFragment.contains('@')) return false
        // userinfo 会让 host 判定与实际连接目标不一致，直接拒绝。
        if (uri.rawUserInfo != null) return false
        val authority = uri.rawAuthority ?: return false
        if (authority.isEmpty()) return false
        if (authority.contains('@')) return false
        // 空端口 `https://a.com:/` 会被 URI 解析成 port=-1、host=a.com，
        // 光看 host 是放行的，这里先把裸的 `:` 挡住。
        if (authority.endsWith(":")) return false
        // 多段端口 `a.com:80:80`：URI 直接给不出 host，兜底再挡一次。
        if (authority.count { it == ':' } > 1) return false
        // 端口：-1 表示没写；写了就必须在 1..65535。
        val port = uri.port
        if (port != -1 && port !in 1..65535) return false
        // URI 解析不出 host 说明主机不合法（下划线、空 label、非法字符等）。
        val host = uri.host ?: return false
        if (!isValidHost(host)) return false
        // authority 必须与 host[:port] 完全一致。任何解析器之间有歧义的写法
        // （userinfo 百分比编码、默认端口隐藏、大小写/尾点差异）都在这里被拒。
        val expected = if (port == -1) host else "$host:$port"
        if (!authority.equals(expected, ignoreCase = true)) return false
        return true
    }

    /** 主机合法性：纯 ASCII、label 规则、至少两段、无空 label。 */
    fun isValidHost(host: String?): Boolean {
        val h = host?.trim().orEmpty()
        if (h.isEmpty() || h.length > MAX_HOST_LENGTH) return false
        if (!h.all { it.isLetterOrDigit() || it == '.' || it == '-' }) return false
        if (h.startsWith('.') || h.endsWith('.')) return false
        val labels = h.split('.')
        // 至少要有一个点（两段）：挡掉 https://localhost/ 、https://com/ 。
        if (labels.size < 2) return false
        for (label in labels) {
            if (label.isEmpty()) return false
            if (label.length > MAX_LABEL_LENGTH) return false
            if (label.startsWith('-') || label.endsWith('-')) return false
        }
        return true
    }

    /**
     * 赞赏码地址是否被允许：必须是 https、主机严格等于 [SPONSOR_HOST]、且不带非默认端口。
     *
     * 端口这一条是额外的收紧：`https://raw.githubusercontent.com:8443/x.png` 主机名虽然对，
     * 但实际连的是另一台服务，不该拿远程图片的信任额度去访问它。
     */
    fun isAllowedSponsorUrl(url: String?): Boolean {
        val text = url?.trim().orEmpty()
        if (!isSafeServiceUrl(text)) return false
        val uri = runCatching { URI(text) }.getOrNull() ?: return false
        if (uri.port != -1 && uri.port != 443) return false
        val host = hostOf(text) ?: return false
        return isAllowedSponsorHost(host)
    }

    /** 主机判定：大小写不敏感，只认这一个主机；任何子域名都算伪装。 */
    fun isAllowedSponsorHost(host: String?): Boolean {
        val h = host?.trim()?.lowercase().orEmpty()
        return h == SPONSOR_HOST
    }

    /** 取 https 地址里的主机部分（小写，不含端口、不含 userinfo）。 */
    fun hostOf(url: String?): String? {
        val text = url?.trim().orEmpty()
        if (!text.startsWith(HTTPS, ignoreCase = true)) return null
        if (text.contains('\\')) return null
        val uri = try {
            URI(text)
        } catch (_: Exception) {
            return null
        }
        val host = uri.host ?: return null
        return host.lowercase()
    }

    /** 实际生效的赞赏码地址：远程合法就用远程，否则回退包内默认。 */
    fun effectiveSponsorUrl(config: RemoteConfig?): String =
        config?.sponsorCodeUrl?.takeIf { isAllowedSponsorUrl(it) }
            ?: com.ptu.campus.ui.AuthorSupportConfig.SPONSOR_CODE_URL_DEFAULT

    /** 实际生效的 QQ 群号：远程非空就用远程，否则回退包内默认。 */
    fun effectiveQqGroup(config: RemoteConfig?): String =
        config?.qqGroup?.takeIf { it.isNotBlank() } ?: com.ptu.campus.ui.AuthorSupportConfig.QQ_GROUP

    /** 某个功能是否开启：配置里没有这个键 = 开启（fail-open）。 */
    fun isFeatureEnabled(config: RemoteConfig?, key: String): Boolean =
        config?.featureFlags?.get(key) ?: true

    /**
     * 某个服务最终使用的网址：远程合法覆盖优先，否则包内默认。
     *
     * 没有出现在 [DEFAULT_SERVICE_LINKS] 里的 id 返回 null，调用方应当拒绝打开，
     * 而不是自己编一个地址。
     */
    fun effectiveServiceUrl(config: RemoteConfig?, serviceId: String): String? {
        val fallback = DEFAULT_SERVICE_LINKS[serviceId] ?: return null
        val remote = config?.serviceLinks?.get(serviceId)
        if (remote != null && isSafeServiceUrl(remote)) return remote
        return fallback
    }

    /** 兜底：远程配置整份不可用时的空配置。 */
    fun orEmpty(config: RemoteConfig?): RemoteConfig = config ?: EMPTY

    private const val MAX_URL_LENGTH = 2_048
}

/** 一份通过校验的远程配置。字段全都「可缺失」，缺失即用包内默认。 */
data class RemoteConfig(
    /** 功能标识 -> 是否启用；缺失视为启用。 */
    val featureFlags: Map<String, Boolean> = emptyMap(),
    /** 服务标识 -> 覆盖后的网址；缺失视为用包内默认。 */
    val serviceLinks: Map<String, String> = emptyMap(),
    /** 作者页 QQ 群号；空串表示用包内默认。 */
    val qqGroup: String = "",
    /** 远程赞赏码地址；空串表示用包内默认。 */
    val sponsorCodeUrl: String = "",
)
