package com.ptu.campus.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import com.ptu.campus.data.NetConfig
import com.ptu.campus.net.CampusNetPortal
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Inet4Address
import java.util.concurrent.TimeUnit

/**
 * 校园网认证客户端（莆田学院 Dr.COM a79 认证页）。
 * 流程：GET 认证页 → 解析页面里的 <form>（action / hidden 字段 / 用户名框 / 密码框）→
 * 自动填账号密码 → POST 提交 → 根据返回页面判断认证结果。
 * 页面结构变化导致解析不到表单时，用 CampusNetScreen 的「打开认证页」走 WebView 手动认证。
 */
object CampusNetClient {
    data class Probe(val ok: Boolean, val title: String, val detail: String)

    /** 强制门户（Captive Portal）探测结果：captive=true 且 portalUrl 非空表示联网后被劫持到了认证页。 */
    data class Captive(val captive: Boolean, val portalUrl: String = "", val via: String = "")

    /** 各平台联网校验地址，按顺序试，返回第一个给出明确结果的。 */
    private val CHECK_URLS = listOf(
        "http://connectivitycheck.gstatic.com/generate_204",
        "http://connect.rom.miui.com/generate_204",
        "http://wifi.vivo.com.cn/generate_204",
        "http://www.qualcomm.cn/generate_204",
        "http://captive.apple.com/hotspot-detect.html",
        "http://www.msftconnecttest.com/connecttest.txt",
        "http://detectportal.firefox.com/success.txt",
    )

    /**
     * 探测「联网后强制弹认证页」：Wi-Fi 已连上但系统未通过联网校验时，
     * 访问联网校验地址：204/200 正常内容 → 未被劫持；3xx 的 Location 或返回 HTML → 认证页地址。
     * 探测不到时退回配置里的认证页（cfg.portalUrl）。
     */
    fun detectCaptivePortal(context: Context, cfg: NetConfig): Captive {
        var lastError = ""
        // 探测同样必须走 Wi-Fi：默认路由是移动数据时，联网校验地址会从蜂窝出去并返回 204，
        // 于是「已连校园网但被劫持」被误判成「网络正常」，守护再也不会去认证。
        val http = wifiClient(context).newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
        for (url in CHECK_URLS) {
            try {
                val req = Request.Builder().url(url).header("User-Agent", UA).header("Cache-Control", "no-cache").get().build()
                http.newCall(req).execute().use { resp ->
                    val code = resp.code
                    val loc = resp.header("Location").orEmpty()
                    val type = resp.header("Content-Type").orEmpty()
                    if (code in 300..399) {
                        if (loc.isNotBlank()) {
                            val abs = resp.request.url.resolve(loc)?.toString().orEmpty()
                            if (abs.startsWith("http")) return Captive(true, abs, "HTTP $code → $url")
                        }
                    } else if (code == 204 || (code == 200 && !type.contains("html"))) {
                        // 200 且不是 HTML（如 connecttest.txt 的纯文本）→ 正常直连，未被劫持
                        return Captive(false, "", "HTTP $code ← $url")
                    } else if (code == 200 && type.contains("html")) {
                        val body = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
                        // 正常页面是极小的纯文本；HTML 且有表单/跳转脚本 → 认证页
                        val looksPortal = body.contains("<form", true) || body.contains("redirect", true) || body.contains("location", true) || body.contains("认证", true)
                        if (looksPortal) return Captive(true, resp.request.url.toString(), "HTTP 200 HTML ← $url")
                        return Captive(false, "", "HTTP 200 ← $url")
                    }
                    // 其它 4xx/5xx 视作异常，继续试下一个探测地址
                }
            } catch (e: Exception) {
                // 该探测地址不可达，记下原因试下一个
                lastError = "${e.javaClass.simpleName}: ${e.message.orEmpty().take(60)}"
            }
        }
        // 探测地址都不可达：退回配置的认证页，若它可达则视为认证页
        val fallback = cfg.portalUrl.trim()
        if (fallback.isNotBlank() && probe(context, cfg).ok) return Captive(true, fallback, "配置认证页可达")
        return Captive(false, "", if (lastError.isBlank()) "探测地址均不可达" else "探测地址均不可达（$lastError）")
    }

    private const val UA =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36 PTUCampus/1.0"

    private val client = HttpClients.builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /**
     * 绑定到 Wi-Fi 的客户端：认证页只在内网可达，而默认路由可能是移动数据。
     * 不绑定的后果是请求从蜂窝网络发出，要么超时、要么拿到运营商的重定向页，
     * 于是「明明连着校园网却认证失败」。这里用 [android.net.Network.getSocketFactory]
     * 与 `getAllByName` 把 DNS 和 TCP 都钉在 Wi-Fi 上，且**不复用**共享连接池，
     * 避免把蜂窝上建立的连接拿来发内网请求。
     */
    private fun wifiClient(context: Context): OkHttpClient {
        val net = wifiNetwork(context) ?: return client
        val factory = runCatching { net.socketFactory }.getOrNull() ?: return client
        return OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .socketFactory(factory)
            .dns(object : okhttp3.Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> =
                    runCatching { net.getAllByName(hostname).toList() }.getOrDefault(emptyList())
            })
            .build()
    }

    /** 当前承载流量的 Wi-Fi 网络；没有 Wi-Fi 时返回 null。 */
    fun wifiNetwork(context: Context): android.net.Network? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        val active = cm.activeNetwork
        val caps = active?.let { cm.getNetworkCapabilities(it) }
        if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) return active
        @Suppress("DEPRECATION")
        return cm.allNetworks.firstOrNull { n ->
            cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }

    /**
     * 本机在校园网里的 IPv4 地址。
     *
     * 认证接口的 `wlan_user_ip` / `wlanuserip` 必须是**本机当前地址**：写死成别人抓包里的
     * `10.31.219.65` 会被 AC 判成「IP 被占用」或直接拒绝，这是自动认证失败最常见的原因。
     * 读不到时返回空串，调用方沿用配置里的地址。
     */
    fun localIp(context: Context): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return ""
        val net = wifiNetwork(context)
        val lp: LinkProperties? = net?.let { runCatching { cm.getLinkProperties(it) }.getOrNull() }
            ?: runCatching { cm.activeNetwork?.let { cm.getLinkProperties(it) } }.getOrNull()
        val addr = lp?.linkAddresses?.firstOrNull { la ->
            val a = la.address
            a is Inet4Address && !a.isLoopbackAddress && !a.isLinkLocalAddress
        }?.address as? Inet4Address
        return addr?.hostAddress.orEmpty()
    }

    fun wifiName(context: Context): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val onWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        if (!onWifi) return "未连接 Wi-Fi"
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        @Suppress("DEPRECATION")
        val ssid = wm?.connectionInfo?.ssid?.trim('"') ?: ""
        return when {
            ssid.isEmpty() || ssid == "<unknown ssid>" -> "已连接 Wi-Fi（SSID 需定位权限）"
            else -> ssid
        }
    }

    /** 原始 SSID；未授予定位权限或未连 Wi-Fi 时返回 null（调用方据此决定是否回退到认证页可达性判定）。 */
    fun wifiSsid(context: Context): String? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true) return null
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        @Suppress("DEPRECATION")
        val ssid = wm?.connectionInfo?.ssid?.trim('"') ?: ""
        return ssid.takeIf { it.isNotEmpty() && it != "<unknown ssid>" }
    }

    /** 关键字支持逗号/竖线/空格分隔多个，命中任一即视为校园网（如 "PTU|PTXY|莆田学院"）。 */
    fun matchesSsid(ssid: String?, keyword: String): Boolean {
        if (ssid.isNullOrBlank()) return false
        return keyword.split(',', '|', ';', ' ', '/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .any { ssid.contains(it, ignoreCase = true) }
    }

    /** 检测：Wi-Fi 状态 + 认证页可达性。 */
    fun probe(context: Context, cfg: NetConfig): Probe {
        val wifi = wifiName(context)
        val base = "当前网络：$wifi"
        if (cfg.portalUrl.isBlank()) {
            return Probe(false, "未配置认证页", "$base · 认证页地址为空")
        }
        val ip = localIp(context)
        val url = CampusNetPortal.rewriteWlanUserIp(cfg.portalUrl.trim(), ip)
        val http = wifiClient(context)
        return try {
            val req = Request.Builder().url(url).header("User-Agent", UA).build()
            http.newCall(req).execute().use { resp ->
                Probe(true, "认证页可达（HTTP ${resp.code}）", "$base · 本机 IP ${ip.ifBlank { "未知" }}")
            }
        } catch (e: Exception) {
            Probe(false, "认证页不可达（是否连着莆田学院校园网？）", "$base · ${e.javaClass.simpleName}")
        }
    }

    /**
     * 自动认证。
     *
     * 顺序：
     * 1. Dr.COM eportal JSONP 接口（`c=Portal&a=login`）——明文参数、结构化返回，
     *    与页面结构无关，学校升级认证页也不影响；先对每个候选 origin 试一遍。
     * 2. 传统 a79 表单提交（解析 `<form>`）——JSONP 全不通时的兜底。
     *
     * 两条路径都先把 `wlanuserip` 换成本机真实地址（[localIp]），否则 AC 会以
     * 「IP 被占用 / 账号不匹配」拒绝。
     */
    fun login(context: Context, cfg: NetConfig, password: String): Probe {
        val portal = cfg.portalUrl.trim()
        if (portal.isBlank()) return Probe(false, "未配置认证页", "认证页地址为空")
        if (cfg.account.isBlank() || password.isBlank()) return Probe(false, "账号或密码为空", "先填写校园网账号与密码")

        val ip = localIp(context)
        val http = wifiClient(context)
        val acName = CampusNetPortal.acName(portal)
        val origins = CampusNetPortal.origins(portal)
        if (origins.isEmpty()) return Probe(false, "认证页地址无法解析", portal.take(80))
        val notes = mutableListOf<String>()

        // ---- 1) eportal JSONP ----
        for (origin in origins) {
            val url = CampusNetPortal.eportalUrl(
                origin = origin,
                account = cfg.account,
                password = password,
                clientIp = ip,
                acName = acName,
                carrier = cfg.carrier,
            )
            val res = runCatching {
                http.newCall(
                    Request.Builder().url(url)
                        .header("User-Agent", UA)
                        .header("Referer", "$origin/")
                        .header("Accept", "*/*")
                        .get().build(),
                ).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    CampusNetPortal.classify(body, origin)
                }
            }.getOrElse { e -> CampusNetPortal.Eportal(false, false, "${e.javaClass.simpleName}: ${e.message.orEmpty().take(50)}", endpoint = origin) }

            if (res.ok && !res.already) {
                return Probe(true, "认证成功", "eportal · ${res.message} · 本机 IP ${ip.ifBlank { "未知" }} · $origin")
            }
            if (res.ok && res.already) {
                // 已在线：先注销再登录一次，拿到属于本机 IP 的会话
                runCatching {
                    http.newCall(
                        Request.Builder().url(CampusNetPortal.eportalLogoutUrl(origin, ip))
                            .header("User-Agent", UA).header("Referer", "$origin/").build(),
                    ).execute().close()
                }
                val again = runCatching {
                    http.newCall(
                        Request.Builder().url(url)
                            .header("User-Agent", UA).header("Referer", "$origin/").build(),
                    ).execute().use { resp -> CampusNetPortal.classify(resp.body?.string().orEmpty(), origin) }
                }.getOrNull()
                if (again?.ok == true && !again.already) {
                    return Probe(true, "认证成功（已重置上次会话）", "eportal · ${again.message} · $origin")
                }
                return Probe(true, "该账号已在线", "eportal · ${res.message} · 若仍无法上网，先在自助服务里下线再重试")
            }
            notes.add("$origin → ${res.message}")
        }

        // ---- 2) a79 表单兜底 ----
        val formProbe = loginByForm(cfg, password, ip, http)
        if (formProbe.ok) return formProbe
        notes.add(formProbe.detail)
        return Probe(
            false,
            "认证未通过",
            notes.joinToString(" ｜ ").take(300),
        )
    }

    /** 解析 a79 表单并提交（兜底路径）。 */
    private fun loginByForm(cfg: NetConfig, password: String, ip: String, http: OkHttpClient): Probe {
        val portal = CampusNetPortal.rewriteWlanUserIp(cfg.portalUrl.trim(), ip)
        return try {
            val page = http.newCall(Request.Builder().url(portal).header("User-Agent", UA).build())
                .execute().use { resp ->
                    if (!resp.isSuccessful) return Probe(false, "认证页返回 HTTP ${resp.code}", resp.message)
                    resp.body?.string().orEmpty()
                }

            val form = PortalForm.parse(page, portal)
                ?: return Probe(false, "认证页里没有找到登录表单", "用「打开认证页」在 WebView 里手动认证 · " + page.take(120).replace("\n", " "))

            val filled = form.fill(cfg.account, password)
            val body = FormBody.Builder().apply { filled.forEach { pair -> add(pair.first, pair.second) } }.build()
            val req = Request.Builder().url(form.action).header("User-Agent", UA)
                .header("Referer", portal).header("Origin", portal.substringBefore("/a79").trimEnd('/'))
                .post(body).build()
            http.newCall(req).execute().use { resp ->
                val html = resp.body?.string().orEmpty()
                val finalUrl = resp.request.url.toString()
                val cls = CampusNetPortal.classify(html, form.action)
                val success = cls.ok || isSuccess(html) || isSuccess(finalUrl)
                if (success) {
                    Probe(true, "认证成功（HTTP ${resp.code}）", "已向 ${form.action} 提交 ${filled.size} 个字段")
                } else {
                    val msg = extractMessage(html) ?: cls.message
                    Probe(false, "认证未通过（HTTP ${resp.code}）", "$msg · 提交到 ${form.action}")
                }
            }
        } catch (e: Exception) {
            Probe(false, "认证请求失败", "${e.javaClass.simpleName} ${e.message ?: ""}")
        }
    }

    private fun isSuccess(text: String): Boolean {
        val t = text.lowercase()
        return listOf("认证成功", "登录成功", "上线成功", "success", "logonok", "welcome").any { it in t }
    }

    private fun extractMessage(html: String): String? {
        Regex("""(?:id=["']?msg|class=["'][^"']*msg[^"']*["'])[^>]*>([^<]{2,80})<""").find(html)?.groupValues?.getOrNull(1)?.trim()?.let { if (it.isNotEmpty()) return it }
        Regex("""(?:密码错误|账号错误|账号不存在|已欠费|未认证|认证失败|用户名[^<]{0,20})""").find(html)?.value?.let { return it }
        return null
    }

    data class Form(val action: String, val fields: List<Triple<String, String, String>>) {
        fun fill(account: String, password: String): List<Pair<String, String>> {
            val out = mutableListOf<Pair<String, String>>()
            var filledUser = false
            fields.forEach { item ->
                val name = item.first; val value = item.second; val type = item.third
                when {
                    type == "password" -> out.add(name to password)
                    type == "hidden" -> out.add(name to value)
                    else -> {
                        val lower = name.lowercase()
                        if (!filledUser && (lower.contains("user") || lower.contains("name") || lower.contains("acc") || lower.contains("ddddd") || lower.contains("uid") || lower.contains("login") || lower.contains("zhanghao"))) {
                            out.add(name to account); filledUser = true
                        } else if (!filledUser && type == "text") {
                            out.add(name to account); filledUser = true
                        } else if (value.isNotBlank()) {
                            out.add(name to value)
                        }
                    }
                }
            }
            return out
        }
    }

    object PortalForm {
        private val formRe = Regex("""<form[^>]*>(.*?)</form>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val actionRe = Regex("""action\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
        private val inputRe = Regex("""<input[^>]*>""", RegexOption.IGNORE_CASE)
        private val attrRe = Regex("""(\w[\w-]*)\s*=\s*["']([^"']*)["']""")

        fun parse(html: String, baseUrl: String): Form? {
            val forms = formRe.findAll(html).toList()
            val chosen = forms.firstOrNull { f -> inputRe.findAll(f.value).any { isPassword(it.value) } } ?: return null
            val tag = chosen.value.substringBefore(">")
            val rawAction = actionRe.find(tag)?.groupValues?.getOrNull(1)?.ifBlank { null } ?: baseUrl
            val base = baseUrl.toHttpUrlOrNull() ?: return null
            val action = base.resolve(rawAction.trim())?.toString() ?: rawAction
            val fields = mutableListOf<Triple<String, String, String>>()
            inputRe.findAll(chosen.value).forEach { m ->
                val attrs = attrRe.findAll(m.value).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                val name = attrs["name"] ?: return@forEach
                val type = attrs["type"]?.lowercase() ?: "text"
                if (type == "submit" || type == "button" || type == "image" || type == "checkbox" || type == "radio") return@forEach
                fields.add(Triple(name, attrs["value"].orEmpty(), type))
            }
            return Form(action, fields)
        }

        private fun isPassword(inputTag: String): Boolean =
            Regex("""type\s*=\s*["']?password""", RegexOption.IGNORE_CASE).containsMatchIn(inputTag)
    }
}
