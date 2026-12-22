package com.ptu.campus.util

import com.ptu.campus.data.AppData
import com.ptu.campus.data.Assignment
import com.ptu.campus.data.Course
import com.ptu.campus.shared.PortableText
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

object TimeUtils {
    val PERIOD_TIMES: List<Pair<String, String>> = listOf(
        "08:30" to "09:15",
        "09:20" to "10:05",
        "10:25" to "11:10",
        "11:15" to "12:00",
        "14:30" to "15:15",
        "15:20" to "16:05",
        "16:25" to "17:10",
        "17:15" to "18:00",
        "19:30" to "20:15",
        "20:20" to "21:05",
    )
    val WEEKDAY_CN = listOf("一", "二", "三", "四", "五", "六", "日")
    private val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.CHINA)
    private val mdFmt = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)
    private val mdTimeFmt = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA)
    private val fullFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.CHINA)

    fun today(): LocalDate = LocalDate.now()

    fun parseDate(s: String): LocalDate? = runCatching { LocalDate.parse(s.trim(), dateFmt) }.getOrNull()

    fun semesterStart(data: AppData): LocalDate =
        parseDate(data.semesterStart)?.let { withMonday(it) } ?: today().with(DayOfWeek.MONDAY)

    private fun withMonday(d: LocalDate): LocalDate = d.with(DayOfWeek.MONDAY)

    /** Week number (1-based) for a date; may be <= 0 before semester start. */
    fun weekOf(data: AppData, date: LocalDate = today()): Int =
        (ChronoUnit.DAYS.between(semesterStart(data), date.with(DayOfWeek.MONDAY)) / 7).toInt() + 1

    fun weekLabel(data: AppData, date: LocalDate): String {
        val w = weekOf(data, date)
        return when { w < 1 -> "未开学"; w > data.totalWeeks -> "学期已结束"; else -> "第${w}周" }
    }

    fun coursesOn(data: AppData, date: LocalDate): List<Course> {
        val w = weekOf(data, date)
        if (w !in 1..data.totalWeeks) return emptyList()
        return data.courses.filter { it.weekday == weekdayIndex(date) && it.activeInWeek(w) }
            .sortedBy { it.startPeriod }
    }

    /** Sorted timetable for one day. The course is no longer active at its end time. */
    fun currentOrNext(sorted: List<Course>, time: LocalTime, data: AppData? = null): Course? = sorted.firstOrNull {
        val start = periodStart(it.startPeriod, data)
        val end = periodEnd(it.endPeriod, data)
        start != null && end != null && start < end && time < end
    }

    // Imported or damaged snapshots can contain zero/negative weeks. Keep the timetable
    // usable and avoid coerceIn(1, 0), which throws during composition.
    fun currentWeek(data: AppData): Int = weekOf(data).coerceIn(1, data.totalWeeks.coerceAtLeast(1))

    fun mondayOfWeek(data: AppData, week: Int): LocalDate =
        semesterStart(data).plusDays(((week - 1) * 7).toLong())

    fun weekdayIndex(d: LocalDate): Int = d.dayOfWeek.value // 1=Mon..7=Sun

    fun compactDate(d: LocalDate): String = "%d/%d".format(d.monthValue, d.dayOfMonth)

    fun cnDate(d: LocalDate): String = d.format(mdFmt)

    fun cnDateTime(dt: LocalDateTime): String = dt.format(mdTimeFmt)

    fun dayPrefix(d: LocalDate): String = "周" + WEEKDAY_CN[weekdayIndex(d) - 1]

    fun greeting(hour: Int = LocalTime.now().hour): String = when (hour) {
        in 5..10 -> "早上好，同学。"
        in 11..13 -> "中午好，同学。"
        in 14..18 -> "下午好，同学。"
        else -> "晚上好，同学。"
    }

    fun periodTime(period: Int, data: AppData? = null): String =
        periodTable(data).getOrNull(period - 1)?.let { if (it.first.isBlank()) "" else "${it.first}–${it.second}" } ?: ""

    fun periodStart(period: Int, data: AppData? = null): LocalTime? =
        periodTable(data).getOrNull(period - 1)?.first?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

    fun periodEnd(period: Int, data: AppData? = null): LocalTime? =
        periodTable(data).getOrNull(period - 1)?.second?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

    fun courseTimeLabel(c: Course, data: AppData? = null): String {
        val table = periodTable(data)
        return "${table.getOrNull(c.startPeriod - 1)?.first ?: ""}-${table.getOrNull(c.endPeriod - 1)?.second ?: ""}"
    }

    // ---------- 自定义节次时间 ----------

    /** 生效节次表：AppData.periodTimes 覆盖默认值，不足 / 空项 / 坏项按原下标回落到 PERIOD_TIMES。 */
    fun periodTable(data: AppData?): List<Pair<String, String>> {
        // 必须按原下标对齐：坏项直接跳过会把第 3 节的时间挪到第 2 节，整张表都错位。
        val custom = data?.periodTimes.orEmpty().map { decodePeriod(it) }
        if (custom.none { it != null }) return PERIOD_TIMES
        val size = maxOf(PERIOD_TIMES.size, custom.size)
        return (0 until size).map { i ->
            custom.getOrNull(i) ?: PERIOD_TIMES.getOrNull(i) ?: ("" to "")
        }
    }

    fun periodCount(data: AppData? = null): Int = periodTable(data).size

    fun encodePeriod(start: String, end: String): String = "$start-$end"

    fun decodePeriod(raw: String): Pair<String, String>? {
        val s = raw.trim()
        val cut = s.indexOf('-')
        if (cut <= 0) return null
        val a = minutesOf(s.substring(0, cut)) ?: return null
        val b = minutesOf(s.substring(cut + 1)) ?: return null
        if (a >= b) return null
        return formatHm(a) to formatHm(b)
    }

    /** "HH:mm" -> 当日分钟数；格式不对或越界返回 null。 */
    fun minutesOf(hm: String): Int? {
        val t = hm.trim()
        if (t.length != 5 || t[2] != ':') return null
        val h = t.substring(0, 2).toIntOrNull() ?: return null
        val m = t.substring(3, 5).toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    fun formatHm(totalMinutes: Int): String {
        val t = ((totalMinutes % 1440) + 1440) % 1440
        return "%02d:%02d".format(t / 60, t % 60)
    }

    fun shiftHm(hm: String, deltaMin: Int): String = minutesOf(hm)?.let { formatHm(it + deltaMin) } ?: hm

    /** 编辑面板用的字符串表：每个元素 "HH:mm-HH:mm"。 */
    fun periodStrings(data: AppData?): List<String> =
        periodTable(data).map { (s, e) -> if (s.isBlank()) "" else encodePeriod(s, e) }

    private fun parsePeriodRows(rows: List<Pair<String, String>>): List<Pair<Int, Int>>? =
        rows.map { (s, e) ->
            val start = minutesOf(s) ?: return null
            val end = minutesOf(e) ?: return null
            start to end
        }

    /**
     * 把第 index 节改成 newStart–newEnd，后续各节按 [delta] 整体平移。
     * 任一节格式不对、开始不早于结束、与上一节重叠或平移后越过当天 24:00 都返回 null。
     */
    private fun rebuildPeriodRows(
        old: List<Pair<Int, Int>>,
        index: Int,
        newStart: Int,
        newEnd: Int,
        delta: Int,
    ): List<Pair<String, String>>? {
        val out = old.mapIndexed { i, (s, e) ->
            when {
                i < index -> s to e
                i == index -> newStart to newEnd
                else -> (s + delta) to (e + delta)
            }
        }
        for (i in out.indices) {
            val (s, e) = out[i]
            if (s !in 0..1439 || e !in 0..1439 || s >= e) return null
            if (i > 0 && out[i - 1].second > s) return null
        }
        return out.map { (s, e) -> formatHm(s) to formatHm(e) }
    }

    /**
     * 改第 index 节（0 起）的开始时间：本节时长不变，结束时间跟着走；后面各节整体顺延。
     * 例如第 1 节 08:30–09:15 改到 10:00 开始 → 第 1 节 10:00–10:45，后面各节都 +90 分钟。
     * 失败返回 null（不产生半截修改），旧实现拿新开始和旧结束比较，把这种合法的后移误判成倒挂。
     */
    fun editPeriodStart(rows: List<Pair<String, String>>, index: Int, newStart: String): List<Pair<String, String>>? {
        val old = parsePeriodRows(rows) ?: return null
        val cur = old.getOrNull(index) ?: return null
        val s = minutesOf(newStart) ?: return null
        val e = s + (cur.second - cur.first)
        if (e > 1439) return null
        return rebuildPeriodRows(old, index, s, e, s - cur.first)
    }

    /**
     * 改第 index 节（0 起）的结束时间：调整本节时长；后面各节按结束时间的位移整体顺延。
     * 新结束不晚于本节开始、或后续顺延越过当天 24:00 时返回 null。
     */
    fun editPeriodEnd(rows: List<Pair<String, String>>, index: Int, newEnd: String): List<Pair<String, String>>? {
        val old = parsePeriodRows(rows) ?: return null
        val cur = old.getOrNull(index) ?: return null
        val e = minutesOf(newEnd) ?: return null
        if (e <= cur.first) return null
        return rebuildPeriodRows(old, index, cur.first, e, e - cur.second)
    }

    /** 校验一组编辑框内容能否直接落盘：每节 HH:mm 且开始早于结束，逐节不重叠。 */
    fun validPeriodRows(rows: List<Pair<String, String>>): Boolean {
        val parsed = parsePeriodRows(rows) ?: return false
        return parsed.indices.all { i ->
            val (s, e) = parsed[i]
            s < e && (i == 0 || parsed[i - 1].second <= s)
        }
    }

    /**
     * 把第 index 节（0 起）直接设为 newStart–newEnd，后续各节整体平移
     * max(开始位移, 结束位移) 分钟：无论拉长还是后移，后续节次都不会与本节重叠。
     * 校验失败返回 false，rows 保持原样；面板内改开始 / 改结束分别走 editPeriodStart / editPeriodEnd。
     */
    fun applyPeriodEdit(
        rows: MutableList<Pair<String, String>>,
        index: Int,
        newStart: String,
        newEnd: String,
    ): Boolean {
        val old = parsePeriodRows(rows) ?: return false
        val cur = old.getOrNull(index) ?: return false
        val s = minutesOf(newStart) ?: return false
        val e = minutesOf(newEnd) ?: return false
        if (s >= e) return false
        val next = rebuildPeriodRows(old, index, s, e, maxOf(s - cur.first, e - cur.second)) ?: return false
        rows.clear()
        rows.addAll(next)
        return true
    }

    /** Assignments sorted by due date; "未交" first. */
    fun pendingAssignments(data: AppData): List<Assignment> =
        data.assignments.filter { !it.submitted }.sortedBy { it.dueAt }

    fun countdown(dueAt: Long, now: Long = System.currentTimeMillis()): String {
        return PortableText.countdown(dueAt, now)
    }

    fun dueLabel(dueAt: Long): String = if (dueAt <= 0L) "未标明截止" else LocalDateTime.ofInstant(
        java.time.Instant.ofEpochMilli(dueAt), java.time.ZoneId.systemDefault()
    ).format(fullFmt)

    fun examDateTime(date: String, time: String): LocalDateTime? {
        val d = parseDate(date) ?: return null
        val t = runCatching { LocalTime.parse(time) }.getOrNull() ?: return null
        return LocalDateTime.of(d, t)
    }

    fun examCountdown(date: String, start: String): String {
        val dt = examDateTime(date, start) ?: return ""
        val now = LocalDateTime.now()
        if (dt.isBefore(now)) return "已结束"
        val days = Duration.between(now, dt).toDays()
        val hours = Duration.between(now, dt).toHours() % 24
        return if (days >= 1) "$days 天后" else if (hours >= 1) "$hours 小时后" else "即将开始"
    }
}
