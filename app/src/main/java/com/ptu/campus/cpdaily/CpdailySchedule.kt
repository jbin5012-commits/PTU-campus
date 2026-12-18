package com.ptu.campus.cpdaily

import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** HH:mm 起止，单位为当天分钟数（0..1439）。start > end 表示跨午夜。 */
data class CpdailyWindow(val startMin: Int, val endMin: Int) {
    val text: String get() = "%02d:%02d-%02d:%02d".format(startMin / 60, startMin % 60, endMin / 60, endMin % 60)
}

/**
 * 按天调度：只在查寝签到时段内扫描，窗口外休眠。
 * 纯函数 + 可注入时区/时间，单测覆盖边界、跨午夜、预热和下一窗口计算。
 */
object CpdailySchedule {
    const val DEFAULT_TEXT = "21:50-23:10"

    private val LINE = Regex("""^(\d{1,2})\s*[:：]\s*(\d{2})\s*[-~–—至到]\s*(\d{1,2})\s*[:：]\s*(\d{2})$""")
    val defaultWindows: List<CpdailyWindow> = parseWindows(DEFAULT_TEXT)

    private fun parseOne(raw: String): CpdailyWindow? {
        val m = LINE.matchEntire(raw.trim()) ?: return null
        val h1 = m.groupValues[1].toIntOrNull() ?: return null
        val m1 = m.groupValues[2].toIntOrNull() ?: return null
        val h2 = m.groupValues[3].toIntOrNull() ?: return null
        val m2 = m.groupValues[4].toIntOrNull() ?: return null
        if (h1 !in 0..23 || h2 !in 0..23 || m1 !in 0..59 || m2 !in 0..59) return null
        return CpdailyWindow(h1 * 60 + m1, h2 * 60 + m2)
    }

    fun splitText(text: String): List<String> =
        text.split(',', '，', ';', '；', '\n').map { it.trim() }.filter { it.isNotEmpty() }

    /** 宽松解析：坏行跳过，返回所有有效窗口。 */
    fun parseWindows(text: String): List<CpdailyWindow> =
        splitText(text).mapNotNull { parseOne(it) }.distinct()

    /** 严格校验，返回人类可读的错误；null 表示通过。 */
    fun validate(text: String): String? {
        val parts = splitText(text)
        if (parts.isEmpty()) return "至少填写一个时段，例如 21:50-23:10"
        val bad = parts.firstOrNull { parseOne(it) == null }
        if (bad != null) return "时段格式不对：$bad（用 HH:mm-HH:mm）"
        return null
    }

    fun normalize(text: String): String =
        parseWindows(text).joinToString(", ") { it.text }.ifBlank { DEFAULT_TEXT }

    /** 配置写坏时退回默认窗口，绝不因为配置错误变成永不扫描。 */
    fun effective(text: String): List<CpdailyWindow> =
        parseWindows(text).ifEmpty { defaultWindows }

    fun inWindow(windows: List<CpdailyWindow>, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        if (windows.isEmpty()) return true
        val t = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(nowMillis), zone).toLocalTime()
        val sec = t.hour * 3600 + t.minute * 60 + t.second
        return windows.any { w ->
            val a = w.startMin * 60
            val b = w.endMin * 60 + 59
            if (w.startMin <= w.endMin) sec in a..b else sec >= a || sec <= b
        }
    }

    /** 严格大于 now 的下一个窗口开始时刻（毫秒）。 */
    fun nextWindowStart(
        windows: List<CpdailyWindow>,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        if (windows.isEmpty()) return null
        val now = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(nowMillis), zone)
        var best: Long? = null
        for (w in windows) {
            val time = LocalTime.of(w.startMin / 60, w.startMin % 60)
            for (day in 0..2) {
                val cand = ZonedDateTime.of(now.toLocalDate().plusDays(day.toLong()), time, zone).toInstant().toEpochMilli()
                if (cand > nowMillis) {
                    if (best == null || cand < best) best = cand
                    break
                }
            }
        }
        return best
    }

    /** 当前所处窗口的结束时刻；不在窗口内返回 null。 */
    fun currentWindowEnd(
        windows: List<CpdailyWindow>,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        val now = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(nowMillis), zone)
        val t = now.toLocalTime()
        val minute = t.hour * 60 + t.minute
        var best: Long? = null
        for (w in windows) {
            val endToday = now.toLocalDate().atTime(w.endMin / 60, w.endMin % 60).atZone(zone).toInstant().toEpochMilli()
            val end = when {
                w.startMin <= w.endMin -> if (minute in w.startMin..w.endMin) endToday else null
                minute >= w.startMin -> now.toLocalDate().plusDays(1).atTime(w.endMin / 60, w.endMin % 60).atZone(zone).toInstant().toEpochMilli()
                minute <= w.endMin -> endToday
                else -> null
            }
            if (end != null && (best == null || end < best)) best = end
        }
        return best
    }
}
