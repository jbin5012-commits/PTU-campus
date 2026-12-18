package com.ptu.campus.util

import com.ptu.campus.data.AppData
import com.ptu.campus.data.Assignment
import com.ptu.campus.data.Course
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
    fun currentOrNext(sorted: List<Course>, time: LocalTime): Course? = sorted.firstOrNull {
        val start = periodStart(it.startPeriod)
        val end = periodEnd(it.endPeriod)
        start != null && end != null && start < end && time < end
    }

    fun currentWeek(data: AppData): Int = weekOf(data).coerceIn(1, data.totalWeeks)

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

    fun periodTime(period: Int): String = PERIOD_TIMES.getOrNull(period - 1)?.let { "${it.first}–${it.second}" } ?: ""

    fun periodStart(period: Int): LocalTime? =
        PERIOD_TIMES.getOrNull(period - 1)?.first?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

    fun periodEnd(period: Int): LocalTime? =
        PERIOD_TIMES.getOrNull(period - 1)?.second?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

    fun courseTimeLabel(c: Course): String =
        "${PERIOD_TIMES.getOrNull(c.startPeriod - 1)?.first ?: ""}-${PERIOD_TIMES.getOrNull(c.endPeriod - 1)?.second ?: ""}"

    /** Assignments sorted by due date; "未交" first. */
    fun pendingAssignments(data: AppData): List<Assignment> =
        data.assignments.filter { !it.submitted }.sortedBy { it.dueAt }

    fun countdown(dueAt: Long, now: Long = System.currentTimeMillis()): String {
        if (dueAt <= 0L) return "未标明截止"
        val diff = dueAt - now
        if (diff <= 0) return "已截止"
        val d = diff / 86_400_000L
        val h = (diff % 86_400_000L) / 3_600_000L
        val m = (diff % 3_600_000L) / 60_000L
        return when {
            d >= 1 -> "剩 ${d} 天 ${h} 小时"
            h >= 1 -> "剩 ${h} 小时 ${m} 分"
            else -> "剩 ${m} 分钟"
        }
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
