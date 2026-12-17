package com.ptu.campus.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import com.ptu.campus.data.NetConfig
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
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

    /** 不跟随重定向的探测客户端：看 204 还是 302 Location。 */
    private val noRedirect = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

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
        for (url in CHECK_URLS) {
            try {
                val req = Request.Builder().url(url).header("User-Agent", UA).header("Cache-Control", "no-cache").get().build()
                noRedirect.newCall(req).execute().use { resp ->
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

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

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
        return try {
            val req = Request.Builder().url(cfg.portalUrl.trim()).header("User-Agent", UA).build()
            client.newCall(req).execute().use { resp ->
                Probe(true, "认证页可达（HTTP ${resp.code}）", base)
            }
        } catch (e: Exception) {
            Probe(false, "认证页不可达（是否连着莆田学院校园网？）", "$base · ${e.javaClass.simpleName}")
        }
    }

    /** 自动认证：解析认证页表单并提交。 */
    fun login(context: Context, cfg: NetConfig, password: String): Probe {
        val portal = cfg.portalUrl.trim()
        if (portal.isBlank()) return Probe(false, "未配置认证页", "认证页地址为空")
        if (cfg.account.isBlank() || password.isBlank()) return Probe(false, "账号或密码为空", "先填写校园网账号与密码")
        return try {
            val page = client.newCall(Request.Builder().url(portal).header("User-Agent", UA).build())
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
            client.newCall(req).execute().use { resp ->
                val html = resp.body?.string().orEmpty()
                val finalUrl = resp.request.url.toString()
                val success = isSuccess(html) || isSuccess(finalUrl)
                if (success) {
                    Probe(true, "认证成功（HTTP ${resp.code}）", "已向 ${form.action} 提交 ${filled.size} 个字段")
                } else {
                    val msg = extractMessage(html) ?: "服务端未返回成功标记"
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
