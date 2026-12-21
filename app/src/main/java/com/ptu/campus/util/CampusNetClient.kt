package com.ptu.campus.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import com.ptu.campus.data.NetConfig
import com.ptu.campus.net.CampusNetPortal
import okhttp3.ConnectionSpec
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

/**
 * 校园网认证客户端（莆田学院 Dr.COM eportal + a79 认证页）。
 *
 * 认证只认三件事：**本机 IP 对、AC 端口对、会话干净**。三样错一样都会表现为
 * 「明明有密码却认证不上」，所以这里的每一步都带兜底与可读诊断：
 *
 * 1. [localIp]：先读 Wi-Fi 的 LinkProperties，读不到就在 Wi-Fi 上开一个 UDP/ TCP socket
 *    问内核「源地址是谁」——外接路由器、代理、多网卡时 LinkProperties 常常给不出 IPv4；
 * 2. [httpClient]：**钉在 Wi-Fi 上**、关闭 HTTP/2、只走明文 HTTP/1.1，避免 OkHttp 把
 *    内网 HTTP 请求升级成 h2c 或被校方中间盒挂住；
 * 3. [login]：eportal（801）优先 → a79 表单兜底；`ret_code=2` 不再当成功，而是
 *    **先按上游脚本的方式带凭据注销，再重登一次**，只有重登成功才算在线。
 *
 * 参考实现：[XilinGuo/automatic_login_Drcom](https://github.com/XilinGuo/automatic_login_Drcom)
 * （作者标注紫霄 / 学园校区实测通过），参数语义与之逐项对齐。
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
     * 完整浏览器 UA。
     *
     * 旧值在末尾拼了 `PTUCampus/1.0`。部分 AC / 校园网网关按 UA 白名单放行认证接口，
     * 带自家 App 标识会被直接拒（回 403 或空的 result），这是「真机上一提交就失败」的
     * 常见原因之一。认证请求不需要被识别成 PTU Campus，保持与上游脚本一致的普通浏览器 UA。
     */
    private const val UA =
        "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private const val ACCEPT_LANGUAGE = "zh-CN,zh;q=0.9,en;q=0.8"

    private val client = HttpClients.builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /**
     * 绑定到 Wi-Fi 的客户端：认证页只在内网可达，而默认路由可能是移动数据。
     * 不绑定的后果是请求从蜂窝网络发出，要么超时、要么拿到运营商的重定向页，
     * 于是「明明连着校园网却认证失败」。
     *
     * 另外三项设置都是为了「别让 OkHttp 太聪明」：
     * - `connectionSpecs(CLEARTEXT)`：eportal 是裸 HTTP，禁用 TLS 协商与 h2c 升级；
     * - `protocols(HTTP_1_1)`：老的 AC 不认 HTTP/2，协商失败会直接断连；
     * - `retryOnConnectionFailure(false)`：内网 AC 偶发 RST 时 OkHttp 换连接重试会
     *   把一个请求发两遍（登录语义不是幂等的），重试交给上层按退避策略做。
     *
     * 且**不复用**共享连接池：蜂窝上建立的连接不能被拿来发内网请求。
     */
    private fun httpClient(context: Context): OkHttpClient {
        val net = wifiNetwork(context)
        val builder = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .retryOnConnectionFailure(false)
            .connectionSpecs(listOf(ConnectionSpec.CLEARTEXT))
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
        val factory = net?.let { runCatching { it.socketFactory }.getOrNull() }
            ?: return builder.build()
        return builder
            .socketFactory(factory)
            .dns(object : okhttp3.Dns {
                override fun lookup(hostname: String): List<InetAddress> =
                    runCatching { net.getAllByName(hostname).toList() }.getOrDefault(emptyList())
            })
            .build()
    }

    /** 兼容旧调用点：以前叫 [wifiClient]。 */
    @Suppress("unused")
    private fun wifiClient(context: Context): OkHttpClient = httpClient(context)

    /**
     * 候选 Wi-Fi 网络，**按可用性排序**（不是随便挑第一个）。
     *
     * 旧实现只有一个 `allNetworks.firstOrNull`：多 Wi-Fi / 热点 / 虚拟网卡（如 VPN、
     * 「WiFi 共享」）共存时会选到一张没路由的网，之后所有请求都发不出去。这里按
     * 「已通过联网校验 > 有互联网能力 > 已连上」排序，同类里仍然优先主动网络。
     */
    fun wifiNetworks(context: Context): List<Network> {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return emptyList()
        val active = cm.activeNetwork
        val all = mutableListOf<Network>()
        if (active != null && cm.getNetworkCapabilities(active)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
            all.add(active)
        }
        @Suppress("DEPRECATION")
        val others = cm.allNetworks.filter { n ->
            n != active && cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
        all.addAll(others)
        return all.sortedByDescending { n ->
            val caps = cm.getNetworkCapabilities(n) ?: return@sortedByDescending -1
            var score = 0
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) score += 4
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) score += 2
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)) score += 1
            score
        }
    }

    /** 当前承载流量的 Wi-Fi 网络；没有 Wi-Fi 时返回 null。 */
    fun wifiNetwork(context: Context): Network? = wifiNetworks(context).firstOrNull()

    /**
     * 本机在校园网里的 IPv4 地址。
     *
     * 认证接口的 `wlan_user_ip` / `wlanuserip` 必须是**本机当前地址**：写死成别人抓包里的
     * `10.31.219.65` 会被 AC 判成「IP 被占用」或直接拒绝，这是自动认证失败最常见的原因
     * （上游脚本 README 也把它列在第一位）。
     *
     * 三级兜底（越往后越不依赖系统 API）：
     * 1. Wi-Fi 的 LinkProperties 里的 IPv4（最准，能拿到 DHCP 分配的地址）；
     * 2. 在该网络上开一个 UDP socket，`connect` 到任意地址后读本地端点——
     *    不真的发包，只让内核选路，能处理「LinkProperties 还没刷新 / 多地址」的情况；
     * 3. 直接 TCP connect 认证服务器，读本地端点（认证服务器一定在同一个内网里，
     *    它看到的源地址就是本机的内网地址）。
     *
     * 都拿不到时返回空串，调用方**不得**再拿配置里的旧 IP 凑数。
     */
    fun localIp(context: Context, hint: String = ""): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val nets = wifiNetworks(context)
        for (net in nets) {
            val lp: LinkProperties? = cm?.let { runCatching { it.getLinkProperties(net) }.getOrNull() }
            lp?.linkAddresses?.firstOrNull(::isUsableIpv4)?.let { la -> return (la.address as Inet4Address).hostAddress.orEmpty() }
        }
        if (nets.isEmpty()) return ""
        val net = nets.first()
        // 2) UDP 选路：connect 到校园网常见的保留地址。UDP connect 不真的发包，
        //    只让内核按这张网的路由表选源地址——LinkProperties 还没刷新时最有效。
        for (probe in listOf("10.255.255.255", "192.168.1.1", "10.0.0.1")) {
            val ip = runCatching {
                val ds = DatagramSocket()
                try {
                    net.bindSocket(ds)
                    ds.connect(InetSocketAddress(InetAddress.getByName(probe), 9))
                    (ds.localAddress as? Inet4Address)?.hostAddress.orEmpty()
                } finally {
                    runCatching { ds.close() }
                }
            }.getOrDefault("")
            if (ip.isNotBlank() && ip != "0.0.0.0") return ip
        }
        // 3) TCP 连一下认证服务器：SYN 一旦发出，内核就已经为本机选好了源地址，
        //    即使对端端口没开（超时 / 拒绝）也能从 socket 读回本地端点。
        val host = CampusNetPortal.hostOf(hint)
        if (host.isNotBlank()) {
            val ip = runCatching {
                val s = net.socketFactory.createSocket()
                try {
                    runCatching { s.connect(InetSocketAddress(host, CampusNetPortal.EPORTAL_PORT), 700) }
                    (s.localAddress as? Inet4Address)?.hostAddress.orEmpty()
                } finally {
                    runCatching { s.close() }
                }
            }.getOrDefault("")
            if (ip.isNotBlank() && ip != "0.0.0.0") return ip
        }
        return ""
    }

    private fun isUsableIpv4(la: android.net.LinkAddress): Boolean {
        val a = la.address
        return a is Inet4Address && !a.isLoopbackAddress && !a.isLinkLocalAddress && !a.isAnyLocalAddress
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

    /**
     * 探测「联网后强制弹认证页」。
     *
     * 关键修复：**只有确认是学校 Dr.COM 认证页才把它当成认证目标**。
     * 旧实现把任何 `200 + HTML` 都当成认证页，路径里带 redirect 的都算，于是运营商劫持页、
     * 校园网门户首页、HTTP 广告页都会被拿去「提交认证」，结果必然失败，用户看到的就是
     * 「检测到认证页了，但认证不通过」。
     *
     * 判定顺序（命中即返回）：
     * 1. `204` / `200 + 非 HTML` → 正常直连，未被劫持；
     * 2. `3xx` 的 Location 指向**内网**且 URL 像认证入口 → 认证页；
     * 3. `200 + HTML` 且 `looksPortalHtml()` → 认证页；
     * 4. HTML 但不像认证页（运营商劫持 / 广告 / 学校主页）→ 继续试下一个探测地址，
     *    最后退回配置里的认证页，不拿这些地址去提交。
     */
    fun detectCaptivePortal(context: Context, cfg: NetConfig): Captive {
        var lastError = ""
        val hijack = mutableListOf<String>()
        val http = httpClient(context).newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
        for (url in CHECK_URLS) {
            try {
                val req = Request.Builder().url(url)
                    .header("User-Agent", UA)
                    .header("Accept", "*/*")
                    .header("Cache-Control", "no-cache")
                    .get().build()
                http.newCall(req).execute().use { resp ->
                    val code = resp.code
                    val loc = resp.header("Location").orEmpty()
                    val type = resp.header("Content-Type").orEmpty()
                    when {
                        code in 300..399 && loc.isNotBlank() -> {
                            val abs = resp.request.url.resolve(loc)?.toString().orEmpty()
                            val host = CampusNetPortal.hostOf(abs)
                            if (abs.startsWith("http") && CampusNetPortal.isIntranetHost(host)) {
                                return Captive(true, abs, "HTTP $code 重定向到内网 $host")
                            }
                            hijack.add("$code → $host")
                        }
                        code == 204 || (code == 200 && !type.contains("html", true)) -> {
                            // 200 且不是 HTML（如 connecttest.txt 的纯文本）→ 正常直连，未被劫持
                            return Captive(false, "", "HTTP $code ← $url")
                        }
                        code == 200 && type.contains("html", true) -> {
                            val body = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
                            if (CampusNetPortal.looksPortalHtml(body)) {
                                val host = resp.request.url.host
                                if (CampusNetPortal.isIntranetHost(host)) {
                                    return Captive(true, resp.request.url.toString(), "HTTP 200 Dr.COM 认证页 @ $host")
                                }
                                // 不像学校 AC 的主机上出现 Dr.COM 页面：多半是公网 WLAN 门户，不能用
                                hijack.add("公网 Dr.COM 门户 $host")
                            } else {
                                hijack.add(if (body.isBlank()) "空 HTML @ ${resp.request.url.host}" else "非认证 HTML @ ${resp.request.url.host}")
                            }
                        }
                        else -> lastError = "HTTP $code ← $url"
                    }
                }
            } catch (e: Exception) {
                lastError = "${e.javaClass.simpleName}: ${e.message.orEmpty().take(60)}"
            }
        }
        // 探测地址都被劫持 / 不可达：只在「配置的认证页本身就是校内地址且可达」时认它。
        val fallback = cfg.portalUrl.trim()
        val fallbackOk = fallback.isNotBlank() &&
            CampusNetPortal.isIntranetHost(CampusNetPortal.hostOf(fallback)) &&
            probe(context, cfg).ok
        if (fallbackOk) return Captive(true, fallback, "配置认证页可达")
        val why = when {
            lastError.isNotBlank() && hijack.isNotEmpty() -> "探测失败（$lastError）；另有 ${hijack.first()}"
            lastError.isNotBlank() -> "探测地址均不可达（$lastError）"
            hijack.isNotEmpty() -> "网关劫持页不是学校认证页（${hijack.first()}）"
            else -> "探测地址均不可达"
        }
        return Captive(false, "", why)
    }

    /** 检测：Wi-Fi 状态 + 本机 IP + 认证页可达性。 */
    fun probe(context: Context, cfg: NetConfig): Probe {
        val wifi = wifiName(context)
        val base = "当前网络：$wifi"
        if (cfg.portalUrl.isBlank()) {
            return Probe(false, "未配置认证页", "$base · 认证页地址为空")
        }
        val portal = cfg.portalUrl.trim()
        val ip = localIp(context, portal)
        if (ip.isBlank()) {
            return Probe(false, "取不到本机内网 IP", "$base · 认证必须带本机 IP，请断开 Wi-Fi 重连后重试")
        }
        val url = CampusNetPortal.rewriteWlanUserIp(portal, ip)
        val http = httpClient(context)
        return try {
            val req = Request.Builder().url(url).header("User-Agent", UA).build()
            http.newCall(req).execute().use { resp ->
                Probe(true, "认证页可达（HTTP ${resp.code}）", "$base · 本机 IP $ip")
            }
        } catch (e: Exception) {
            Probe(false, "认证页不可达（是否连着莆田学院校园网？）", "$base · 本机 IP $ip · ${e.javaClass.simpleName}")
        }
    }

    /** 一次认证尝试的完整诊断（界面与通知都直接显示它）。 */
    data class Attempt(
        val res: Probe,
        /** 本机 IP（空 = 没取到，认证必然失败）。 */
        val ip: String = "",
        /** 成功提交所用的 origin（端口），失败时为空。 */
        val origin: String = "",
        /** 本次是否走过「先注销再重登」。 */
        val relogged: Boolean = false,
        /** 该账号被判定为「已有会话在其它设备」——用户需要去自助服务下线。 */
        val staleSession: Boolean = false,
    )

    /**
     * 自动认证。
     *
     * 顺序：
     * 1. Dr.COM eportal JSONP 接口（`c=Portal&a=login`，端口 801 优先）——明文参数、结构化返回，
     *    与页面结构无关，学校升级认证页也不影响；
     * 2. 传统 a79 表单提交（解析 `<form>`）——JSONP 全不通时的兜底。
     *
     * 上游脚本把 `result=0 & ret_code=2` 视为「重复登录」并**注销后重登一次**。
     * 这里照做，但要真的读注销的返回：注销没成功就报「账号在别的设备在线」，
     * 而不是骗用户「已在线」让它继续断网。
     */
    fun attempt(context: Context, cfg: NetConfig, password: String): Attempt {
        val portal = cfg.portalUrl.trim()
        if (portal.isBlank()) return Attempt(Probe(false, "未配置认证页", "认证页地址为空"))
        if (cfg.account.isBlank() || password.isBlank()) {
            return Attempt(Probe(false, "账号或密码为空", "先填写校园网账号与密码"))
        }

        val ip = localIp(context, portal)
        // 没有本机 IP 就**不要**提交：AC 会把「wlan_user_ip 为空/错误」判成 IP 被占用，
        // 连续错误提交还会触发风控（上游提示「请求内容无效或被 BAN」正是这么来的）。
        if (ip.isBlank()) {
            return Attempt(
                Probe(
                    false, "取不到本机内网 IP，已跳过认证",
                    "认证参数必须是本机在校园网里的地址。请关闭移动数据/代理后断开 Wi-Fi 重连再试。",
                )
            )
        }

        val http = httpClient(context)
        val acName = CampusNetPortal.acName(portal)
        val origins = CampusNetPortal.origins(portal)
        if (origins.isEmpty()) return Attempt(Probe(false, "认证页地址无法解析", portal.take(80)), ip)
        val notes = mutableListOf<String>()
        var stale = false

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
            val res = eportalCall(http, url, origin)
            if (res.ok && !res.already) {
                return Attempt(
                    Probe(true, "认证成功", "eportal ${portOf(origin)} · ${res.message} · 本机 IP $ip"),
                    ip, origin,
                )
            }
            if (res.ok && res.already) {
                stale = true
                // 上游做法：带同样的账号密码参数发 a=logout，成功后再 login 一次。
                val logout = eportalCall(
                    http,
                    CampusNetPortal.eportalLogoutWithCredsUrl(origin, cfg.account, password, ip, acName, cfg.carrier),
                    origin,
                )
                if (logout.ok && !logout.notEportal) {
                    // 注销后重登：带新时间戳（callback 只回显，但抓包显示 AC 会缓存同 ts 的响应）。
                    val again = eportalCall(
                        http,
                        CampusNetPortal.eportalLoginUrlFresh(origin, cfg.account, password, ip, acName, cfg.carrier),
                        origin,
                    )
                    if (again.ok && !again.already) {
                        return Attempt(
                            Probe(true, "认证成功（已先注销旧会话）", "eportal ${portOf(origin)} · ${again.message} · 本机 IP $ip"),
                            ip, origin, relogged = true,
                        )
                    }
                    notes.add("${portOf(origin)} 注销成功但重登失败：${again.message}")
                    stale = true
                } else {
                    notes.add("${portOf(origin)} 注销未生效：${logout.message}")
                }
                continue
            }
            if (res.notEportal) {
                // 该端口根本不是认证接口：换下一个端口，不要把 HTML 噪声写进诊断。
                notes.add("${portOf(origin)} 非认证接口")
                continue
            }
            notes.add("${portOf(origin)} ${res.message}")
        }

        // ---- 2) a79 表单兜底 ----
        val formProbe = loginByForm(cfg, password, ip, http)
        if (formProbe.ok) {
            return Attempt(formProbe, ip, relogged = stale)
        }
        notes.add(formProbe.detail)

        // 所有路径都失败：给出可执行的一句话，而不是一长串 HTML。
        val title = when {
            stale -> "账号已有在线会话，且注销失败"
            notes.any { it.contains("非认证接口") } -> "认证接口不可达"
            else -> "认证未通过"
        }
        return Attempt(
            Probe(false, title, notes.joinToString(" ｜ ").take(300)),
            ip, staleSession = stale,
        )
    }

    /** 旧签名：只要 [Probe] 的调用点（界面、守护）都还能用。 */
    fun login(context: Context, cfg: NetConfig, password: String): Probe = attempt(context, cfg, password).res

    private fun portOf(origin: String): String =
        if (origin.endsWith(":80")) " :80" else origin.substringAfterLast(':')

    /** 发一次 eportal 请求并解析；异常也归一成 [CampusNetPortal.Eportal]。 */
    private fun eportalCall(http: OkHttpClient, url: String, origin: String): CampusNetPortal.Eportal {
        return runCatching {
            http.newCall(
                Request.Builder().url(url)
                    .header("User-Agent", UA)
                    .header("Accept", "*/*")
                    .header("Accept-Language", ACCEPT_LANGUAGE)
                    .header("Connection", "close")
                    .header("Referer", "$origin/")
                    .get().build(),
            ).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code == 404 || resp.code >= 500) {
                    // 端口没开 / 不是 WEB 服务：明确标记，避免把 404 页面当成认证失败原因。
                    CampusNetPortal.Eportal(
                        false, false, "HTTP ${resp.code}（该端口不是认证接口）",
                        endpoint = origin, notEportal = true,
                    )
                } else {
                    CampusNetPortal.classify(body, origin)
                }
            }
        }.getOrElse { e ->
            CampusNetPortal.Eportal(
                false, false, "${e.javaClass.simpleName}: ${e.message.orEmpty().take(50)}",
                endpoint = origin,
            )
        }
    }

    /** 解析 a79 表单并提交（兜底路径）。 */
    private fun loginByForm(cfg: NetConfig, password: String, ip: String, http: OkHttpClient): Probe {
        val configured = cfg.portalUrl.trim()
        // 配置指向 eportal（80 端口上没有页面）时，表单位于 80 端口的 a79.htm。
        val candidates = LinkedHashSet<String>().apply {
            add(CampusNetPortal.rewriteWlanUserIp(configured, ip))
            if (CampusNetPortal.EPORTAL_PORT.toString() in configured || configured.endsWith("/eportal/")) {
                add(CampusNetPortal.rewriteWlanUserIp(CampusNetPortal.a79PortalUrl(configured), ip))
            }
        }
        var last = "认证页里没有找到登录表单"
        for (portal in candidates) {
            val probe = runCatching {
                val page = http.newCall(Request.Builder().url(portal).header("User-Agent", UA).get().build())
                    .execute().use { resp ->
                        if (!resp.isSuccessful) return Probe(false, "认证页返回 HTTP ${resp.code}", resp.message)
                        resp.body?.string().orEmpty()
                    }
                val form = PortalForm.parse(page, portal) ?: return Probe(false, "认证页里没有找到登录表单", page.take(120).replace("\n", " "))
                val filled = form.fill(cfg.account, password)
                val body = FormBody.Builder().apply { filled.forEach { pair -> add(pair.first, pair.second) } }.build()
                // Origin 必须是「协议://主机[:端口]」：部分 AC 校验 Origin 与 POST 目标同源，
                // 旧实现截到 `/a79` 就停，得到的是 `http://1.2.3.4/a79`，同源校验直接失败。
                val formOrigin = form.action.toHttpUrlOrNull()?.let { u ->
                    u.newBuilder().encodedPath("/").query(null).fragment(null).build().toString().trimEnd('/')
                }
                val req = Request.Builder().url(form.action)
                    .header("User-Agent", UA)
                    .header("Accept", "*/*")
                    .header("Accept-Language", ACCEPT_LANGUAGE)
                    .header("Connection", "close")
                    .header("Referer", portal)
                    .apply { if (formOrigin != null) header("Origin", formOrigin) }
                    .post(body).build()
                http.newCall(req).execute().use { resp ->
                    val html = resp.body?.string().orEmpty()
                    val cls = CampusNetPortal.classify(html, form.action)
                    if (cls.ok || isSuccess(html) || isSuccess(resp.request.url.toString())) {
                        Probe(true, "认证成功（a79 表单）", "已向 ${form.action} 提交 ${filled.size} 个字段")
                    } else {
                        Probe(false, "认证未通过（a79 表单）", (extractMessage(html) ?: cls.message) + " · 提交到 ${form.action}")
                    }
                }
            }.getOrElse { e -> Probe(false, "认证请求失败", "${e.javaClass.simpleName} ${e.message ?: ""}") }
            if (probe.ok) return probe
            last = probe.title + " · " + probe.detail
        }
        return Probe(false, "认证未通过", last)
    }

    private fun isSuccess(text: String): Boolean {
        val t = text.lowercase()
        return listOf("认证成功", "登录成功", "上线成功", "logonok").any { it in t } ||
            t.contains("dr.comwebloginid_3.htm")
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
