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
        /** 端点明确告诉我们「这不是认证接口」（404 / 校园网登录页 / 运营商劫持页），别再往下试。 */
        val notEportal: Boolean = false,
        /** 该账号被 AC 判为「已在线」，多半是自助服务里的旧会话没下线。 */
        val staleSession: Boolean = false,
        /** 本机 IP 被其它设备占用：必须换 IP/断开重连，重试同一个 IP 不会好。 */
        val ipConflict: Boolean = false,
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
     * 由配置里的认证页地址推导候选 origin。
     *
     * **顺序很重要**：学校 eportal 固定在 `801`（`main.py` 的 README 明确要求填 `****:801`），
     * 而 a79 登录页在 80。旧实现先试 80，于是每个周期都要先打一次「80 上只有 a79 页面」的
     * 无用请求，既拖慢认证又用 HTML 噪声污染诊断信息。这里按 probable 度排序：
     *
     * 1. 配置里显式写了端口 → 先原样（用户很可能已经贴的是正确端口）；
     * 2. `801`（eportal 的默认端口）；
     * 3. 80（配置未写端口时的默认端口）；
     * 4. `8080`（少数 AC 的备用端口）。
     *
     * @param portalUrl 配置/探测到的认证页地址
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
        // 1) 显式端口排最前；没写端口时 801 优先于 80。
        if (explicitPort > 0) {
            out.add("$scheme://$host:$explicitPort")
        } else {
            out.add("$scheme://$host:$EPORTAL_PORT")
        }
        // 2) 正式端口 801 / 默认端口 80 / 备用端口 8080，按此顺序补齐。
        out.add("$scheme://$host:$EPORTAL_PORT")
        if (explicitPort != 80) out.add("$scheme://$host")
        if (explicitPort != EPORTAL_ALT_PORT) out.add("$scheme://$host:$EPORTAL_ALT_PORT")
        return out.take(MAX_ORIGINS)
    }

    /** eportal 的默认端口（学校入口为 `http://<服务器>:801/eportal/`）。 */
    const val EPORTAL_PORT = 801

    /** 少数 AC 把 eportal 放在 8080。 */
    const val EPORTAL_ALT_PORT = 8080

    /**
     * 由 origin 推导 a79 登录页（80 端口那份表单页）。
     *
     * eportal 走不通时才走表单兜底，二者在**不同端口**：先认配置里原本的地址，
     * 配置指向 eportal 时退回 80 端口。
     */
    fun a79PortalUrl(origin: String): String {
        val host = runCatching { URI(origin) }.getOrNull()?.host?.trim().orEmpty()
        if (host.isEmpty()) return origin.trimEnd('/') + "/a79.htm"
        return "http://$host/a79.htm"
    }

    /** 从任意认证页地址里取主机名（用于拼 Referer / 判断是不是同一台 AC）。 */
    fun hostOf(url: String): String = runCatching { URI(url.trim()) }.getOrNull()?.host?.trim().orEmpty()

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

    /**
     * 与登录**参数完全一致**、只把 `a=login` 换成 `a=logout` 的注销地址。
     *
     * 上游脚本 `main.py` 就是这么做的（`url_logout` 只差 `a=` 一个字符），并且注释里写明
     * 「注销成功」才继续重登。旧的 [eportalLogoutUrl] 把账号密码清空，很多 AC 会直接回
     * `result=0`，注销其实没生效，于是重登又是 `ret_code=2`，守护每轮原地打转——这是
     * 「显示已在线但上不了网」的直接原因。
     */
    fun eportalLogoutWithCredsUrl(
        origin: String,
        account: String,
        password: String,
        clientIp: String,
        acName: String = DEFAULT_AC_NAME,
        carrier: String = CARRIER_TELECOM,
        ts: Long = System.currentTimeMillis(),
    ): String {
        val login = eportalUrl(origin, account, password, clientIp, acName, carrier, ts)
        return login.replace("a=login", "a=logout")
    }

    /**
     * 注销后重登用的地址：与 [eportalUrl] 相同，但**保证换一个新的时间戳**。
     *
     * `callback=dr<ts>&_=<ts>` 理论上只是缓存击穿参数，但抓包显示部分 AC 会对同一秒内的
     * 同 URL 回放上一次的响应——注销后立刻用同一个 URL 重登，会直接拿到刚才那句
     * 「您已在线」，看起来就是「注销了还是连不上」。
     */
    fun eportalLoginUrlFresh(
        origin: String,
        account: String,
        password: String,
        clientIp: String,
        acName: String = DEFAULT_AC_NAME,
        carrier: String = CARRIER_TELECOM,
        ts: Long = System.currentTimeMillis(),
    ): String {
        // 至少比「现在」大 1 秒，避免与本次注销落在同一个整秒。
        return eportalUrl(origin, account, password, clientIp, acName, carrier, ts + 1000)
    }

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
                // 不要把「已在线」当成「本机已认证」：AC 说的是「这个账号已有会话」，
                // 会话可能绑在别的设备/旧 IP 上（宿舍换手机、路由器 NAT 都会这样）。
                // 上层必须先真注销再重登，只有注销成功才算真正在线。
                result == "0" && retCode in setOf("2", "3") ->
                    return Eportal(
                        ok = true,
                        already = true,
                        // AC 自己的提示（如「您已在线」）优先，别再用模板话术盖掉原文。
                        message = msg.ifBlank { "session-exists" },
                        retCode = retCode,
                        endpoint = endpoint,
                        staleSession = true,
                    )
                result == "0" && retCode == "4" ->
                    return Eportal(false, false, friendlyRetCode(retCode, msg.ifBlank { "账号或密码错误" }), retCode, endpoint)
                result != null ->
                    return Eportal(
                        false, false,
                        friendlyRetCode(retCode, msg.ifBlank { "拒绝（result=$result ret_code=$retCode）" }),
                        retCode, endpoint,
                        ipConflict = looksIpConflict(msg),
                    )
            }
        }

        val msgLine = Regex("""Msg\s*=\s*['"]?(\d+)['"]?\s*;(?:[^;]*;)*\s*msga\s*=\s*['"]([^'"]*)['"]""", RegexOption.IGNORE_CASE)
            .find(text)
        if (msgLine != null) {
            val code = msgLine.groupValues[1]
            val msg = msgLine.groupValues[2].trim()
            val ok = code == "0" || code == "00"
            // a79 页面成功时也常常跳转 Dr.COMWebLoginID_3.htm，这里只按 Msg 判定。
            return Eportal(ok, false, msg.ifBlank { if (ok) "认证成功" else "认证失败（Msg=$code）" }, code, endpoint)
        }

        val page = classifyPage(text, endpoint)
        if (page != null) return page

        // 既不是 JSONP、也不是 a79 结果页：多半这个 origin 上根本不是认证接口
        // （404、学校主页、运营商劫持页……）。标记 notEportal，调用方立刻换下一个端口，
        // 不要把这些 HTML 塞进诊断信息里误导用户。
        val isHtml = text.startsWith("<") || text.contains("<html", true) || text.contains("<!doctype", true)
        return when {
            isHtml -> Eportal(false, false, "该端口不是认证接口（返回 HTML 页面）", endpoint = endpoint, notEportal = true)
            looksJsonError(text) -> Eportal(false, false, "该端口不是认证接口（非法 JSON）：${text.take(60)}", endpoint = endpoint, notEportal = true)
            else -> Eportal(false, false, "未识别的认证响应：${text.take(80)}", endpoint = endpoint, notEportal = true)
        }
    }

    /**
     * 页面形态的返回（a79 结果页 / 跳转页）判定；不是页面返回 null。
     *
     * 判定顺序有讲究：`Dr.COMWebLoginID_2.htm` 里也常带「认证成功」四个字（说明文字），
     * 先认成功就会把失败读成成功，所以**失败标记优先**。
     */
    private fun classifyPage(text: String, endpoint: String): Eportal? {
        val low = text.lowercase()
        val isPage = text.startsWith("<") || low.contains("<html") || low.contains("<script") ||
            low.contains("dr.comwebloginid") || low.contains("msga=") || low.contains("msga =")
        if (!isPage) return null
        return when {
            "dr.comwebloginid_2.htm" in low -> Eportal(false, false, "认证失败：账号、密码或运营商类型不对", endpoint = endpoint)
            "无法获取用户认证账号" in text -> Eportal(false, false, "接口没收到账号参数（账号为空或编码异常）", endpoint = endpoint)
            "dr.comwebloginid_3.htm" in low || "认证成功" in text || "logonok" in low || "登录成功" in text ->
                Eportal(true, false, "认证成功（页面标记）", endpoint = endpoint)
            else -> null
        }
    }

    /**
     * `ret_code` → 一句用户看得懂的补救建议。
     *
     * 只在 AC 没给 `msg` 时说原因，并且永远附在 AC 原文后面：AC 的原文是最准的诊断依据
     * （例如 `ret_code=4` 既可能是密码错，也可能是运营商类型选错，只有原文能区分）。
     */
    fun friendlyRetCode(retCode: String, fallback: String): String {
        val hint = when (retCode) {
            "1" -> "参数不合法，检查账号是否要带 @运营商 后缀"
            "2", "3" -> "只有该账号的旧会话，不在本机"
            "4" -> "账号或密码错（运营商类型选错也会报这个）"
            "5" -> "本机 IP 与提交的 IP 不一致"
            "6", "9" -> "本机 IP 已被占用"
            "7", "8" -> "在线设备数达上限，先在自助服务里下线旧设备"
            "10" -> "账号欠费或套餐到期"
            "11" -> "账号被 AC 拉黑，联系网络中心"
            else -> if (retCode.isBlank()) "" else "未知 ret_code=$retCode"
        }
        val base = fallback.ifBlank { if (retCode.isBlank()) "认证失败" else "ret_code=$retCode" }
        return when {
            hint.isBlank() || base.contains(hint) -> base
            hint.startsWith("未知") -> "$base（$hint）"
            else -> "$base（$hint）"
        }
    }

    /** 返回文本里是否在说「IP 被占用 / IP 不匹配」。 */
    fun looksIpConflict(msg: String): Boolean {
        if (msg.isBlank()) return false
        val t = msg.lowercase()
        if (("被占用" in msg) || ("占用" in msg) || ("不属于" in msg)) return true
        if (t.contains("ip") && (t.contains("conflict") || t.contains("occupied") || t.contains("mismatch"))) return true
        return false
    }

    /** 该主机能否有资格当「校园网 AC / 认证页」：私网地址或内网域名。 */
    fun isIntranetHost(host: String): Boolean {
        val h = host.trim().lowercase()
        if (h.isEmpty()) return false
        // 没有点的主机名（如 mitmproxy 之类的上游代理解析）——AC 不会是这种名字，
        // 更可能是用户在系统代理里挂了抓包工具。
        if (!h.contains('.')) return false
        val parts = h.split('.')
        val octets = if (parts.size == 4) parts.mapNotNull { it.toIntOrNull()?.takeIf { n -> n in 0..255 } } else emptyList()
        if (octets.size == 4) {
            val a = octets[0]; val b = octets[1]
            return a == 10 ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) ||
                (a == 127) ||
                (a == 100 && b in 64..127) // 运营商级 NAT / 部分校园网也用 100.64/10
        }
        return h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".edu.cn")
    }

    /** 是 JSON 但里面没有 `result`：说明这个端点不是 eportal 接口。 */
    private fun looksJsonError(text: String): Boolean =
        text.startsWith("{") && !text.contains("\"result\"", true)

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

    /**
     * 读 JSON 里某个字段的值，`result` 的四种写法都要认：
     * `"result":"1"`（标准 JSONP）、`"result":1`（上游脚本专门判断的兄弟写法）、
     * `'result':'1'`（部分老 AC 用单引号）、`result: 1`（非严格 JS 对象）。
     *
     * 旧实现的正则 `"?([^",}\s]*)"?` 在遇到 `"result":"1"` 时会把收尾引号一起吞掉再回退，
     * 结果取到空串被 `takeIf { isNotBlank }` 丢掉，于是**明明认证成功却报「未识别」**。
     */
    internal fun field(json: String, name: String): String? {
        val quotedName = Regex("""["']?$name["']?\s*[:=]\s*""").find(json) ?: return null
        val rest = json.substring(quotedName.range.last + 1)
        if (rest.isEmpty()) return null
        val first = rest[0]
        if (first == '"' || first == '\'') {
            val end = rest.indexOf(first, 1)
            val raw = if (end > 0) rest.substring(1, end) else rest.substring(1)
            return raw.trim().ifBlank { null }
        }
        // 未加引号：数字 / true / false / 裸标识符，读到分隔符为止。
        val raw = rest.takeWhile { it != ',' && it != '}' && it != ')' && it != ']' && !it.isWhitespace() }
        return raw.trim().ifBlank { null }
    }
}
