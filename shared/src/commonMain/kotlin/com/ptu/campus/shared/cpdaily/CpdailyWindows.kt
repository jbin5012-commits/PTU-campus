package com.ptu.campus.shared.cpdaily

/**
 * 签到时段 + 界面状态文案（纯函数，可注入"当前是当天第几分钟"，方便单测）。
 *
 * Android 侧 CpdailySchedule 用 java.time 做真实时间运算；iOS 没有等价的纯逻辑层，
 * 所以这里把"解析 / 判断 / 下一窗口 / 当前窗口结束"做成与平台无关的分钟数运算，
 * Swift 只负责把 Date 拆成 minuteOfDay。
 */
class CpdailyWindow(val startMin: Int, val endMin: Int) {
    /** "21:50-23:10" */
    val text: String
        get() = pad2(startMin / 60) + ":" + pad2(startMin % 60) + "-" + pad2(endMin / 60) + ":" + pad2(endMin % 60)

    /** start > end 表示跨午夜。 */
    val crossesMidnight: Boolean
        get() = startMin > endMin

    override fun toString(): String = text
}

private fun pad2(value: Int): String = if (value < 10) "0$value" else value.toString()

object CpdailyWindows {

    val defaultText: String = "21:50-23:10"

    private val LINE = Regex("""^(\d{1,2})\s*[:：]\s*(\d{2})\s*[-~–—−～至到]\s*(\d{1,2})\s*[:：]\s*(\d{2})$""")

    private fun splitText(text: String): List<String> =
        text.split(',', '，', ';', '；', '\n').map { it.trim() }.filter { it.isNotEmpty() }

    private fun parseOne(raw: String): CpdailyWindow? {
        val match = LINE.matchEntire(raw.trim()) ?: return null
        val h1 = match.groupValues[1].toIntOrNull() ?: return null
        val m1 = match.groupValues[2].toIntOrNull() ?: return null
        val h2 = match.groupValues[3].toIntOrNull() ?: return null
        val m2 = match.groupValues[4].toIntOrNull() ?: return null
        if (h1 !in 0..23 || h2 !in 0..23 || m1 !in 0..59 || m2 !in 0..59) return null
        return CpdailyWindow(h1 * 60 + m1, h2 * 60 + m2)
    }

    /** 宽松解析：坏行跳过。 */
    fun parse(text: String): List<CpdailyWindow> {
        val out = ArrayList<CpdailyWindow>()
        for (line in splitText(text)) {
            val window = parseOne(line) ?: continue
            if (out.none { it.startMin == window.startMin && it.endMin == window.endMin }) out.add(window)
        }
        return out
    }

    /** 配置写坏时退回默认窗口，绝不因为配置错误变成永不提醒。 */
    fun effective(text: String): List<CpdailyWindow> {
        val parsed = parse(text)
        return if (parsed.isEmpty()) parse(defaultText) else parsed
    }

    /** 严格校验；返回 null 表示通过，否则是给用户看的错误。 */
    fun validate(text: String): String? {
        val parts = splitText(text)
        if (parts.isEmpty()) return "至少填写一个时段，例如 21:50-23:10"
        for (part in parts) {
            if (parseOne(part) == null) return "时段格式不对：" + part + "（用 HH:mm-HH:mm）"
        }
        return null
    }

    fun normalize(text: String): String {
        val parsed = parse(text)
        if (parsed.isEmpty()) return defaultText
        return parsed.joinToString(", ") { it.text }
    }

    /** 当前分钟是否落在任一窗口内（按分钟粒度，跨午夜窗口一并支持）。 */
    fun inWindow(windows: List<CpdailyWindow>, minuteOfDay: Int): Boolean {
        if (windows.isEmpty()) return true
        val min = ((minuteOfDay % 1440) + 1440) % 1440
        for (window in windows) {
            if (window.startMin <= window.endMin) {
                if (min >= window.startMin && min <= window.endMin) return true
            } else if (min >= window.startMin || min <= window.endMin) {
                return true
            }
        }
        return false
    }

    /** 距离下一个窗口开始还有多少分钟；-1 表示没有窗口。 */
    fun nextStartMinutes(windows: List<CpdailyWindow>, minuteOfDay: Int): Int {
        if (windows.isEmpty()) return -1
        val min = ((minuteOfDay % 1440) + 1440) % 1440
        var best = -1
        for (window in windows) {
            val delta = if (window.startMin > min) window.startMin - min else 1440 - min + window.startMin
            if (best < 0 || delta < best) best = delta
        }
        return best
    }

    /** 当前窗口还剩多少分钟；不在窗口内返回 -1。 */
    fun endOfCurrentMinutes(windows: List<CpdailyWindow>, minuteOfDay: Int): Int {
        val min = ((minuteOfDay % 1440) + 1440) % 1440
        var best = -1
        for (window in windows) {
            val remaining = when {
                window.startMin <= window.endMin ->
                    if (min >= window.startMin && min <= window.endMin) window.endMin - min else -1
                min >= window.startMin -> 1440 - min + window.endMin
                min <= window.endMin -> window.endMin - min
                else -> -1
            }
            if (remaining >= 0 && (best < 0 || remaining < best)) best = remaining
        }
        return best
    }

    /** 所有窗口的展示文案。 */
    fun labels(windows: List<CpdailyWindow>): List<String> = windows.map { it.text }

    /** 存盘用的规范化文本。 */
    fun textOf(windows: List<CpdailyWindow>): String = windows.joinToString(", ") { it.text }
}

/**
 * 界面状态机：把"原始响应 + 当前时间"翻译成稳定的文案 / 枚举，
 * 让 SwiftUI 只做渲染，不在 View 里写业务判断。
 */
object CpdailyFlow {

    /** 三态：-1 未知（网络异常）、1 有效、0 失效。与 Android `alive: Boolean?` 对应。 */
    fun authLabel(alive: Int, hasCookie: Boolean): String = when {
        alive == 1 -> "登录态有效"
        alive == 0 -> "登录态已失效，请重新登录或更新 Cookie"
        hasCookie -> "未检测（点刷新验证）"
        else -> "未登录"
    }

    /** 从 "2024-03-05 21:50" / ISO 串里取当天分钟数；取不到返回 -1。 */
    fun timeOfDay(text: String): Int {
        val match = Regex("""(\d{1,2}):(\d{2})""").find(text) ?: return -1
        val hour = match.groupValues[1].toIntOrNull() ?: return -1
        val minute = match.groupValues[2].toIntOrNull() ?: return -1
        if (hour !in 0..23 || minute !in 0..59) return -1
        return hour * 60 + minute
    }

    /** "HH:mm" 形式的时间片段；取不到返回空串。 */
    fun clockText(text: String): String {
        if (text.isBlank()) return ""
        val minute = timeOfDay(text)
        if (minute < 0) return ""
        return pad2(minute / 60) + ":" + pad2(minute % 60)
    }

    /**
     * 任务自身签到窗口（开始前 1 分钟 ~ 结束后 1 分钟）。
     * 返回 "ready" / "before" / "after" / "unknown"。
     */
    fun windowState(begin: String, end: String, minuteOfDay: Int): String {
        val beginMin = timeOfDay(begin)
        val endMin = timeOfDay(end)
        if (beginMin < 0 && endMin < 0) return "unknown"
        if (beginMin >= 0 && minuteOfDay < beginMin - 1) return "before"
        if (endMin >= 0 && minuteOfDay > endMin + 1) return "after"
        return "ready"
    }

    /** 任务窗口的中文说明，例如 "未开始（21:50）" / "已结束（23:10）" / "可提交"。 */
    fun windowLabel(begin: String, end: String, minuteOfDay: Int): String = when (windowState(begin, end, minuteOfDay)) {
        "before" -> "未开始（" + clockText(begin) + "）"
        "after" -> "已结束（" + clockText(end) + "）"
        "ready" -> "可提交"
        else -> ""
    }

    /** 历史记录 kind → 中文标签（与 Android kindLabel 同口径）。 */
    fun kindLabel(kind: String): String = when (kind) {
        "ok", "sign" -> "签到成功"
        "already" -> "已签到"
        "fail" -> "失败"
        "network" -> "网络"
        "not_in_window" -> "不在时段"
        "task_gone" -> "任务已结束"
        "risk" -> "风控"
        "device" -> "设备校验"
        "ticket" -> "需要验证"
        "upload" -> "照片上传"
        "no_photo" -> "缺照片"
        "config" -> "配置"
        "backoff" -> "退避中"
        else -> "其他"
    }

    /** 登录失败码 → 用户可读文案（对应 Android CpdailyLoginSession.submit 的错误分支）。 */
    fun loginFailure(code: String): String = when (code) {
        "REDIRECT" -> ""
        "CAPTCHA_NOTMATCH" -> "图形验证码错误或已过期"
        "LT_NOTMATCH" -> "登录会话已过期，请重试"
        "FAIL_UPNOTMATCH" -> "用户名或密码不对，可改用短信验证码登录"
        "CAPTCHA_REQUIRED" -> "需要图形验证码"
        "NOT_PREPARED" -> "登录会话尚未准备"
        else -> "登录失败：" + code
    }

    /** 短信失败码 → 用户可读文案。 */
    fun smsFailure(code: String): String = when {
        code.isEmpty() -> "短信登录失败，请稍后重试"
        code == "2011" -> "验证码发送失败，请检查手机号是否正确，或稍后再试"
        else -> "短信登录失败（错误码 " + code + "）"
    }

    /** 汇总任务列表：待签数量 / 已签数量 / 需要照片。 */
    fun pendingCount(signedFlags: List<Boolean>): Int = signedFlags.count { !it }

    fun summary(total: Int, pending: Int): String = when {
        total <= 0 -> "今天暂时没有待签任务"
        pending <= 0 -> "共 " + total + " 个任务，全部已签"
        else -> "共 " + total + " 个任务，待签 " + pending + " 个"
    }
}
