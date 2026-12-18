package com.ptu.campus.ui.screens

import com.ptu.campus.data.AppData
import com.ptu.campus.data.Course
import com.ptu.campus.data.Parcel
import com.ptu.campus.util.TimeUtils
import java.time.LocalDateTime
import java.time.Duration

internal fun Parcel.moving() = status == "TRANSIT" || status == "DELIVERING"

internal data class DailyAgenda(
    val date: String, val day: String, val week: String, val clock: String,
    val heading: String, val title: String, val details: String, val importNeeded: Boolean,
    val today: List<Course>, val highlight: Course?, val progress: Float,
    val work: String, val exam: String, val parcels: String,
    val periodTimes: List<Pair<String, String>> = emptyList(),
)

internal fun agendaFor(data: AppData, now: LocalDateTime): DailyAgenda {
    val date = now.toLocalDate()
    val today = TimeUtils.coursesOn(data, date)
    val time = now.toLocalTime()
    val course = TimeUtils.currentOrNext(today, time, data)
    val start = course?.let { TimeUtils.periodStart(it.startPeriod, data) }
    val end = course?.let { TimeUtils.periodEnd(it.endPeriod, data) }
    val running = start != null && end != null && time >= start
    val needsImport = data.courses.isEmpty()
    val work = TimeUtils.pendingAssignments(data)
    val due = work.filter { it.dueAt > 0 }.minByOrNull { it.dueAt }
    val exam = data.exams.mapNotNull { item ->
        val at = TimeUtils.examDateTime(item.date, item.start) ?: return@mapNotNull null
        val until = TimeUtils.examDateTime(item.date, item.end)
        if (until?.let { it <= now } ?: (at < now)) null else at to item.name
    }.minByOrNull { it.first }
    val pickup = data.parcels.count { it.status == "PICKUP" }
    val transit = data.parcels.count { it.moving() }
    val problem = data.parcels.count { it.status == "PROBLEM" || it.status == "RETURN" }
    val signed = data.parcels.count { it.status == "SIGNED" }
    return DailyAgenda(
        TimeUtils.cnDate(date), TimeUtils.dayPrefix(date),
        TimeUtils.weekLabel(data, date),
        time.withSecond(0).withNano(0).toString(),
        when { running -> "正在上课"; course != null -> "下一节"; else -> "今日课程" },
        when { needsImport -> "尚未导入课表"; course != null -> course.name
            today.isEmpty() -> "今天没有课"; else -> "今日课程已结束" },
        course?.let { listOf(TimeUtils.courseTimeLabel(it, data), it.room).filter(String::isNotBlank).joinToString("  ") }.orEmpty(),
        needsImport, today, course,
        if (running) (Duration.between(start, time).seconds.toFloat() /
            Duration.between(start, end).seconds.coerceAtLeast(1)).coerceIn(0f,1f)
        else time.toSecondOfDay() / 86400f,
        when {
            work.isNotEmpty() -> "${work.size} 项未交" + (due?.let { " · " + TimeUtils.countdown(it.dueAt,
                now.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()) } ?: "")
            data.assignments.isEmpty() && data.cxLastSync <= 0 -> "尚未同步"
            else -> "暂无未交作业"
        },
        exam?.let { (at,name) -> "$name · " + if (at <= now) "进行中" else TimeUtils.cnDateTime(at) }
            ?: if (data.exams.isEmpty() && data.jwLastSync == 0L && data.cxLastSync == 0L) "尚未同步" else "暂无待考科目",
        listOfNotNull(if (pickup > 0) "$pickup 件待取" else null, if (transit > 0) "$transit 件在途" else null,
            if (problem > 0) "$problem 件异常" else null).joinToString(" · ").ifEmpty {
            if (signed > 0) "$signed 件已签收" else "暂无包裹"
        },
        TimeUtils.periodTable(data),
    )
}
