package com.ptu.campus.util

import com.ptu.campus.data.AppData
import com.ptu.campus.data.Assignment
import com.ptu.campus.data.Exam
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class TodoKind(val label: String) { ASSIGNMENT("作业"), EXAM("考试") }

/** 统一待办条目：把学习通的作业与教务/学习通/手动录入的考试放在同一条时间线上。 */
data class TodoEntry(
    val id: String,
    val kind: TodoKind,
    val title: String,
    val course: String,
    val dueAt: Long,
    val source: String,
    val submitted: Boolean = false,
    val location: String = "",
    val seat: String = "",
    val method: String = "",
) {
    val key: String get() = "${kind.name}:$id"
    val sortDue: Long get() = if (dueAt > 0L) dueAt else Long.MAX_VALUE
}

enum class TodoBucket(val title: String) {
    OVERDUE("已逾期"),
    SOON("马上截止 · 3天内"),
    LATER("之后"),
    DONE("已完成"),
}

data class TodoGroup(val title: String, val bucket: TodoBucket, val entries: List<TodoEntry>)

/**
 * 本地聚合逻辑（纯 Kotlin，无 Android 依赖，可单测）。
 * 只汇总 AppData 里已经同步/导入的条目，不编造远端数据；平台标签统一归一化后用于筛选。
 */
object TodoAggregator {
    const val ALL = "全部"
    const val SOURCE_CX = "学习通"
    const val SOURCE_ZHS = "智慧树"
    const val SOURCE_JW = "教务"
    const val SOURCE_MANUAL = "手动"
    const val SOURCE_OTHER = "其他"
    val COMMON_SOURCES = listOf(ALL, SOURCE_CX, SOURCE_ZHS, SOURCE_JW, SOURCE_MANUAL, SOURCE_OTHER)
    const val SOON_WINDOW_MS = 72L * 60L * 60L * 1000L

    private val EXAM_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun examEpoch(e: Exam): Long = runCatching {
        LocalDateTime.parse("${e.date.trim()} ${e.start.trim()}", EXAM_FMT)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrDefault(0L)

    /** 把各种来源写法归一到统一的平台名，未知来源原样保留。 */
    fun normalizeSource(raw: String): String {
        val s = raw.trim()
        return when {
            s.isEmpty() -> SOURCE_MANUAL
            s.contains("学习通") || s.contains("超星") -> SOURCE_CX
            s.contains("智慧树") || s.contains("知到") -> SOURCE_ZHS
            s.contains("教务") || s.contains("正方") -> SOURCE_JW
            s.contains("手动") -> SOURCE_MANUAL
            else -> s
        }
    }

    /** 旧备份里的考试没有 source 字段，按既有 id 前缀推断来源。 */
    fun examSource(e: Exam): String {
        val raw = e.source.ifBlank {
            when {
                e.id.startsWith("jw") -> "正方教务"
                e.id.startsWith("cx") -> "学习通"
                e.id.startsWith("zhs") -> "智慧树"
                e.id.startsWith("ext") -> "智慧树"
                else -> "手动"
            }
        }
        return normalizeSource(raw)
    }

    fun fromAssignment(a: Assignment): TodoEntry = TodoEntry(
        id = a.id, kind = TodoKind.ASSIGNMENT, title = a.title.ifBlank { "未命名作业" },
        course = a.subject.ifBlank { "未分课程" }, dueAt = a.dueAt,
        source = normalizeSource(a.source), submitted = a.submitted,
    )

    fun fromExam(e: Exam): TodoEntry = TodoEntry(
        id = e.id, kind = TodoKind.EXAM, title = e.name.ifBlank { "未命名考试" }, course = e.name,
        dueAt = examEpoch(e), source = examSource(e), location = e.room, seat = e.seat, method = e.method,
    )

    /** 所有待办（默认不含已提交作业，也不含已经开考的考试），按截止时间升序。 */
    fun entries(data: AppData, now: Long = System.currentTimeMillis(), includeDone: Boolean = false): List<TodoEntry> {
        val works = data.assignments.filter { includeDone || !it.submitted }.map { fromAssignment(it) }
        val exams = data.exams.map { fromExam(it) }
            .filter { it.dueAt <= 0L || it.dueAt >= now }
            .filter { includeDone || !it.submitted }
        return (works + exams).sortedWith(compareBy<TodoEntry> { it.submitted }.thenBy { it.sortDue }.thenBy { it.title })
    }

    fun bucket(e: TodoEntry, now: Long): TodoBucket = when {
        e.submitted -> TodoBucket.DONE
        e.dueAt in 1 until now -> TodoBucket.OVERDUE
        e.dueAt > 0L && e.dueAt - now <= SOON_WINDOW_MS -> TodoBucket.SOON
        else -> TodoBucket.LATER
    }

    fun filter(entries: List<TodoEntry>, platform: String): List<TodoEntry> =
        if (platform == ALL) entries else entries.filter { it.source == platform }

    /**
     * 按截止时间分段。includeEmpty=false 时省略没有条目的分段（UI 使用）；
     * 逾期与已完成始终在最前/最后，即将截止在前。
     */
    fun sections(entries: List<TodoEntry>, now: Long = System.currentTimeMillis(), includeEmpty: Boolean = false): List<TodoGroup> {
        val order = listOf(TodoBucket.OVERDUE, TodoBucket.SOON, TodoBucket.LATER, TodoBucket.DONE)
        return order.mapNotNull { b ->
            val list = entries.filter { bucket(it, now) == b }
                .sortedWith(compareBy<TodoEntry> { if (b == TodoBucket.DONE) -it.sortDue else it.sortDue }.thenBy { it.title })
            if (list.isEmpty() && !includeEmpty) null else TodoGroup(b.title, b, list)
        }
    }

    /** 「按课程」视图：课程名分组，组内按截止时间排序，组间按最近截止排序。 */
    fun byCourse(entries: List<TodoEntry>): List<TodoGroup> =
        entries.groupBy { it.course.ifBlank { "未分课程" } }
            .map { (name, list) -> TodoGroup(name, TodoBucket.LATER, list.sortedWith(compareBy<TodoEntry> { it.submitted }.thenBy { it.sortDue })) }
            .sortedWith(compareBy<TodoGroup> { g -> g.entries.minOfOrNull { it.sortDue } ?: Long.MAX_VALUE }.thenBy { it.title })

    /** 筛选栏可选平台：常用平台固定存在，另外补充数据里出现的未知来源。 */
    fun platforms(entries: List<TodoEntry>): List<String> =
        COMMON_SOURCES + entries.map { it.source }.filter { it !in COMMON_SOURCES }.distinct().sorted()

    /** 即将截止/逾期的数量，用于首页和学习页的摘要入口。 */
    fun urgentCount(entries: List<TodoEntry>, now: Long = System.currentTimeMillis()): Int =
        entries.count { bucket(it, now) == TodoBucket.OVERDUE || bucket(it, now) == TodoBucket.SOON }
}
