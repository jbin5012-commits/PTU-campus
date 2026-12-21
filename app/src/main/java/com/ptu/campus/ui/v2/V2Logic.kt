package com.ptu.campus.ui.v2

import com.ptu.campus.data.AppData
import com.ptu.campus.data.Assignment
import com.ptu.campus.data.Course
import com.ptu.campus.data.Exam
import com.ptu.campus.util.TimeUtils
import com.ptu.campus.util.TodoAggregator
import com.ptu.campus.util.TodoBucket
import com.ptu.campus.util.TodoEntry
import com.ptu.campus.util.TodoKind
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 下一节（或正在上的）课：跨日、跨周从真实课表里找，不假定“明天”。 */
data class V2NextClass(
    val course: Course,
    val date: LocalDate,
    val start: LocalTime,
    val end: LocalTime,
)

/** V2 五个主页共用的纯数据换算；今天与待办共用同一套统计，保证总数、时间、状态一致。 */
object V2Logic {
    private val HM = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)
    private val MD = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)

    fun timeHm(t: LocalTime): String = t.format(HM)

    fun epochOf(date: LocalDate, time: LocalTime): Long =
        date.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun dateOf(epoch: Long): LocalDate =
        Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault()).toLocalDate()

    fun timeOf(epoch: Long): LocalTime =
        Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault()).toLocalTime()

    fun monthDay(epoch: Long): String = dateOf(epoch).format(MD)

    fun relativeDay(date: LocalDate, today: LocalDate): String {
        val d = java.time.temporal.ChronoUnit.DAYS.between(today, date)
        return when {
            d == 0L -> "今天"
            d == 1L -> "明天"
            d == 2L -> "后天"
            d == -1L -> "昨天"
            else -> TimeUtils.dayPrefix(date)
        }
    }

    fun nextClass(data: AppData, now: LocalDateTime = LocalDateTime.now()): V2NextClass? {
        val today = now.toLocalDate()
        val t = now.toLocalTime()
        // 1) 今天还没结束的课（含正在上的）
        for (c in TimeUtils.coursesOn(data, today)) {
            val end = TimeUtils.periodEnd(c.endPeriod, data) ?: continue
            val start = TimeUtils.periodStart(c.startPeriod, data) ?: continue
            if (t < end) return V2NextClass(c, today, start, end)
        }
        // 2) 之后几天逐日查真实课表，直到学期末
        val horizon = (data.totalWeeks + 2) * 7
        for (i in 1..horizon) {
            val d = today.plusDays(i.toLong())
            val w = TimeUtils.weekOf(data, d)
            if (w > data.totalWeeks) break
            val list = TimeUtils.coursesOn(data, d)
            if (list.isNotEmpty()) {
                val c = list.first()
                val start = TimeUtils.periodStart(c.startPeriod, data) ?: continue
                val end = TimeUtils.periodEnd(c.endPeriod, data) ?: continue
                return V2NextClass(c, d, start, end)
            }
        }
        return null
    }

    fun isOngoing(n: V2NextClass, now: LocalDateTime = LocalDateTime.now()): Boolean =
        n.date == now.toLocalDate() && !now.toLocalTime().isBefore(n.start) && now.toLocalTime().isBefore(n.end)

    // ---------- 待办统计（今天页与待办页共用） ----------

    fun pendingAssignments(data: AppData): List<Assignment> = data.assignments.filter { !it.submitted }

    /** 未交作业里最近的一个截止时间；没有带截止时间的作业时为 null。 */
    fun nearestAssignmentDue(data: AppData): Long? =
        pendingAssignments(data).map { it.dueAt }.filter { it > 0L }.minOrNull()

    /** 未开考的考试，按开考时间升序；时间解析失败的排在最后。 */
    fun upcomingExams(data: AppData, nowMs: Long = System.currentTimeMillis()): List<Exam> =
        data.exams.filter { e ->
            val t = TodoAggregator.examEpoch(e)
            t <= 0L || t >= nowMs
        }.sortedBy { e -> TodoAggregator.examEpoch(e).let { if (it <= 0L) Long.MAX_VALUE else it } }

    fun nearestExam(data: AppData, nowMs: Long = System.currentTimeMillis()): Exam? =
        upcomingExams(data, nowMs).firstOrNull { TodoAggregator.examEpoch(it) > 0L }

    /** 未完成（未提交作业 + 未开考考试）的全部待办，按截止时间升序。 */
    fun todoEntries(data: AppData, nowMs: Long = System.currentTimeMillis()): List<TodoEntry> =
        TodoAggregator.entries(data, nowMs, includeDone = false)

    fun overdueCount(entries: List<TodoEntry>, nowMs: Long): Int =
        entries.count { TodoAggregator.bucket(it, nowMs) == TodoBucket.OVERDUE }

    fun tbdCount(entries: List<TodoEntry>): Int = entries.count { it.dueAt <= 0L }

    fun todoDateLine(e: TodoEntry): String = when {
        e.dueAt <= 0L -> "时间待定"
        e.kind == TodoKind.EXAM -> "开考 ${monthDay(e.dueAt)} ${timeHm(timeOf(e.dueAt))}"
        else -> "截止 ${monthDay(e.dueAt)} ${timeHm(timeOf(e.dueAt))}"
    }

    fun todoSortKey(e: TodoEntry): Long = if (e.dueAt > 0L) e.dueAt else Long.MAX_VALUE

    // ---------- 快递 ----------

    /** 快递一句话状态：异常 > 待取 > 在途 > 已签收；没有包裹时如实说明。 */
    fun parcelLine(data: AppData): String {
        if (data.parcels.isEmpty()) return "暂无包裹记录"
        val problem = data.parcels.count { it.status == "PROBLEM" || it.status == "RETURN" }
        val pickup = data.parcels.count { it.status == "PICKUP" }
        val moving = data.parcels.count { it.status == "TRANSIT" || it.status == "DELIVERING" }
        return when {
            problem > 0 -> "$problem 件异常"
            pickup > 0 -> "$pickup 件待取件"
            moving > 0 -> "$moving 件运输中"
            else -> "全部已签收"
        }
    }

    fun parcelTone(data: AppData): String = when {
        data.parcels.any { it.status == "PROBLEM" || it.status == "RETURN" } -> "danger"
        data.parcels.any { it.status == "PICKUP" } -> "active"
        else -> "normal"
    }
}
