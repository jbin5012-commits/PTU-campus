package com.ptu.campus.net

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 莆田学院 Dr.COM 认证门户的纯逻辑层（无 Android 依赖，可在 JVM 单测里直接跑）。
 *
 * 学校同时暴露两套接口，抓包与 [automatic_login_Drcom](https://github.com/XilinGuo/automatic_login_Drcom)
 * （作者已标注「莆田学院紫霄校区 / 学园校区」实测通过）确认：
 *
 * 1. **JSONP 接口**（首选，明文、结构化、不依赖页面结构）
 *    `GET http://<ac>:801/eportal/?c=Portal&a=login&callback=dr<ts>&login_method=1
 *     &user_account=,0,<学号>@telecom&user_password=<密码>
 *     &wlan_user_ip=<本机 IP>&wlan_user_mac=000000000000&wlan_ac_ip=&wlan_ac_name=PTXY-Core&jsVersion=3.0`
 *    返回 `dr1699999999999({"result":"1","msg":"..."})`。
 *    `result=1` 成功；`result=0 & ret_code=2` 已在线；`result=0 & ret_code=4` 账号或密码错误。
 *
 * 2. **a79 表单页**（兜底）：解析 `<form>` 提交 `DDDDD` / `upass` / `0MKKey`，结果写在
 *    `Msg=NN;msga='…'` 或跳转 `Dr.COMWebLoginID_3.htm`。
 *
 * 两套接口都要求 `wlan_user_ip` 是**本机在校园网里的地址**。旧实现把 `10.31.219.65`
 * 写死在默认认证页里，等于拿别人的 IP 去认证，必然失败——这是「无法自动连接」的第一号原因。
 */
object CampusNetPortal {

    /** 学校 AC 名称，出现在 a79 页的 `wlanacname` 与 eportal 的 `wlan_ac_name` 里。 */
    const val DEFAULT_AC_NAME = "PTXY-Core"

    /** 运营商代号：`telecom` 电信 / `cmcc` 移动 / `unicom` 联通 / `campus` 校园网（不加后缀）。 */
    const val CARRIER_TELECOM = "telecom"
    const val CARRIER_CMCC = "cmcc"
    const val CARRIER_UNICOM = "unicom"
    const val CARRIER_CAMPUS = "campus"

    /** 单次认证最多试几个接口 / 端口组合。 */
    const val MAX_ORIGINS = 4

    /** eportal 接口的返回解析结果。 */
    data class Eportal(
        val ok: Boolean,
        val already: Boolean,
        val message: String,
        val retCode: String = "",
        val endpoint: String = "",
    )

    /** 归一化运营商写法：认 `电信` / `中国电信` / `telecom` / `CT` 等。 */
    fun normalizeCarrier(raw: String): String {
        val t = raw.trim().lowercase()
        if (t.isEmpty()) return CARRIER_TELECOM
        return when {
            t.contains("移动") || t.contains("cmcc") || t == "yd" -> CARRIER_CMCC
            t.contains("联通") || t.contains("unicom") || t == "cu" -> CARRIER_UNICOM
            t.contains("校园") || t.contains("校内") || t.contains("campus") -> CARRIER_CAMPUS
            t.contains("电信") || t.contains("telecom") || t == "ct" -> CARRIER_TELECOM
            else -> CARRIER_TELECOM
        }
    }

    /**
     * 组装 Dr.COM 的 `user_account` 参数：`,0,<账号>@<运营商>`。
     *
     * 这是 Dr.COM 门户「服务类型」下拉框对应的写法——抓包与开源脚本都确认前缀 `,0,` 不能省。
     * 账号本身已带 `@`（部分学校要求 `学号@telecom`）时不再重复拼后缀。
     * `campus` 表示校内套餐，直接提交学号。
     */
    fun accountParam(account: String, carrier: String): String {
        val acct = account.trim()
        if (acct.isEmpty()) return ""
        val c = normalizeCarrier(carrier)
        if (c == CARRIER_CAMPUS || acct.contains('@')) return acct
        return ",0,$acct@$c"
    }

    /**
     * 由配置里的认证页地址推导候选 origin：先原样（含显式端口），再补 801 / 8080。
     *
     * a79 页通常在 80，eportal 在 801；两台 AC 的端口并不统一，所以按顺序都试一遍。
     */
    fun origins(portalUrl: String): List<String> {
        val raw = portalUrl.trim()
        if (raw.isEmpty()) return emptyList()
        val uri = runCatching { URI(raw) }.getOrNull() ?: return emptyList()
        val scheme = uri.scheme?.takeIf { it == "http" || it == "https" } ?: "http"
        val host = uri.host?.trim() ?: return emptyList()
        if (host.isEmpty()) return emptyList()
        val explicitPort = if (uri.port > 0) uri.port else -1
        val out = LinkedHashSet<String>()
        if (explicitPort > 0) out.add("$scheme://$host:$explicitPort")
        out.add("$scheme://$host")
        out.add("$scheme://$host:801")
        out.add("$scheme://$host:8080")
        return out.take(MAX_ORIGINS)
    }

    /** 从认证页 URL 的 `wlanacname` 取 AC 名，取不到用学校默认值。 */
    fun acName(portalUrl: String): String {
        val q = portalUrl.substringAfter('?', "")
        if (q.isBlank()) return DEFAULT_AC_NAME
        return q.split('&').mapNotNull { part ->
            val k = part.substringBefore('=', "")
            if (!k.equals("wlanacname", true) && !k.equals("wlan_ac_name", true)) return@mapNotNull null
            URLDecoder.decode(part.substringAfter('=', ""), "UTF-8").trim()
        }.firstOrNull { it.isNotEmpty() } ?: DEFAULT_AC_NAME
    }

    /** 把 URL 里的 `wlanuserip` / `wlan_user_ip` 换成真实本机地址；没有该参数时原样返回。 */
    fun rewriteWlanUserIp(url: String, ip: String): String {
        val target = ip.trim()
        if (target.isEmpty()) return url
        val re = Regex("""((?:wlanuserip|wlan_user_ip)=)([^&]*)""", RegexOption.IGNORE_CASE)
        if (!re.containsMatchIn(url)) return url
        return re.replace(url) { m -> m.groupValues[1] + target }
    }

    /** 从任意 URL 里读出现有的 `wlanuserip`；没有则返回 null。 */
    fun wlanUserIpOf(url: String): String? {
        val re = Regex("""(?:wlanuserip|wlan_user_ip)=([^&]*)""", RegexOption.IGNORE_CASE)
        return re.find(url)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
    }

    /** JSONP 登录地址；`callback` 用时间戳拼，服务端只回显不校验。 */
    fun eportalUrl(
        origin: String,
        account: String,
        password: String,
        clientIp: String,
        acName: String = DEFAULT_AC_NAME,
        carrier: String = CARRIER_TELECOM,
        ts: Long = System.currentTimeMillis(),
    ): String {
        val user = enc(accountParam(account, carrier))
        val pwd = enc(password)
        val ac = enc(acName.ifBlank { DEFAULT_AC_NAME })
        return "$origin/eportal/?c=Portal&a=login&callback=dr$ts&login_method=1" +
            "&user_account=$user&user_password=$pwd" +
            "&wlan_user_ip=${enc(clientIp)}&wlan_user_mac=000000000000" +
            "&wlan_ac_ip=&wlan_ac_name=$ac&jsVersion=3.0&_=$ts"
    }

    /** 注销地址：重登前先踢掉上一次会话，避免 `ret_code=2` 卡住。 */
    fun eportalLogoutUrl(origin: String, clientIp: String, ts: Long = System.currentTimeMillis()): String =
        "$origin/eportal/?c=Portal&a=logout&callback=dr$ts&login_method=1" +
            "&user_account=&user_password=&wlan_user_ip=${enc(clientIp)}&wlan_user_mac=000000000000&jsVersion=3.0&_=$ts"

    /** 解析 JSONP / ACSetting 的返回文本。 */
    fun classify(body: String, endpoint: String = ""): Eportal {
        val text = body.trim()
        if (text.isEmpty()) return Eportal(false, false, "服务端返回空响应", endpoint = endpoint)

        val json = extractJson(text)
        if (json != null) {
            val result = field(json, "result")
            val retCode = field(json, "ret_code").orEmpty()
            val msg = field(json, "msg") ?: field(json, "msga") ?: ""
            when {
                result == "1" -> return Eportal(true, false, msg.ifBlank { "认证成功" }, retCode, endpoint)
                result == "0" && retCode in setOf("2", "3") ->
                    return Eportal(true, true, msg.ifBlank { "该账号已在线" }, retCode, endpoint)
                result == "0" && retCode == "4" ->
                    return Eportal(false, false, msg.ifBlank { "账号或密码错误" }, retCode, endpoint)
                result != null ->
                    return Eportal(false, false, msg.ifBlank { "认证被拒绝（result=$result ret_code=$retCode）" }, retCode, endpoint)
            }
        }

        val msgLine = Regex("""Msg\s*=\s*(\d+)\s*;(?:[^;]*;)*\s*msga\s*=\s*'([^']*)'""", RegexOption.IGNORE_CASE)
            .find(text)
        if (msgLine != null) {
            val code = msgLine.groupValues[1]
            val msg = msgLine.groupValues[2].trim()
            val ok = code == "0" || code == "00"
            return Eportal(ok, false, msg.ifBlank { if (ok) "认证成功" else "认证失败" }, code, endpoint)
        }

        val low = text.lowercase()
        return when {
            "dr.comwebloginid_3.htm" in low || "认证成功" in text || "logonok" in low ->
                Eportal(true, false, "认证成功（页面标记）", endpoint = endpoint)
            "dr.comwebloginid_2.htm" in low -> Eportal(false, false, "认证失败（页面标记）", endpoint = endpoint)
            "无法获取用户认证账号" in text -> Eportal(false, false, "接口没收到账号参数", endpoint = endpoint)
            "ip" in low && ("被占用" in text || "已在线" in text) -> Eportal(false, false, "本机 IP 已被其它设备占用", endpoint = endpoint)
            else -> Eportal(false, false, "未识别的认证响应：${text.take(80)}", endpoint = endpoint)
        }
    }

    /** 认证页 HTML 的指纹判定：页面里有 Dr.COM 登录表单或跳转脚本。 */
    fun looksPortalHtml(body: String): Boolean {
        val low = body.lowercase()
        if (low.contains("ddddd") || low.contains("0mkkey") || low.contains("dr.comwebloginid")) return true
        if (body.contains("<form", true) && (low.contains("upass") || body.contains("认证", true))) return true
        return low.contains("location.href") && (low.contains("eportal") || low.contains("a79"))
    }

    /** 第 n 次（从 1 开始）重试前的等待：5s、15s、30s、60s 封顶。 */
    fun backoffMs(attempt: Int): Long {
        val table = longArrayOf(5_000L, 15_000L, 30_000L, 60_000L)
        val i = (attempt - 1).coerceIn(0, table.size - 1)
        return table[i]
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    /** 从 `dr123({...})` / 纯 JSON / 带前后空白的响应里抠出 JSON 对象文本。 */
    private fun extractJson(text: String): String? {
        val start = text.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inStr = false
        var esc = false
        for (i in start until text.length) {
            val c = text[i]
            if (inStr) {
                when {
                    esc -> esc = false
                    c == '\\' -> esc = true
                    c == '"' -> inStr = false
                }
                continue
            }
            when (c) {
                '"' -> inStr = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                }
            }
        }
        return null
    }

    /** 读 JSON 里某个字段的字符串值（`"1"` 与 `1` 都认）。 */
    private fun field(json: String, name: String): String? {
        val re = Regex(""""$name"\s*:\s*"?([^",}\s]*)"?""")
        return re.find(json)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
    }
}
