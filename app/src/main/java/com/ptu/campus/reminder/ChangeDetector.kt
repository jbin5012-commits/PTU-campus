package com.ptu.campus.reminder

import com.ptu.campus.data.Assignment
import com.ptu.campus.data.Course
import com.ptu.campus.data.Exam
import com.ptu.campus.data.Grade
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 变化提醒的分类；[fallbackRoute] 是找不到具体条目时打开的安全列表页。 */
enum class ChangeKind(val key: String, val label: String, val fallbackRoute: String) {
    COURSE("course", "课表", "timetable"),
    EXAM("exam", "考试", "exams"),
    ASSIGNMENT("assignment", "作业", "assignments"),
    GRADE("grade", "成绩", "grades");

    companion object {
        fun of(key: String?): ChangeKind? = entries.firstOrNull { it.key == key }
    }
}

/**
 * 一条可通知的变化。
 *
 * [id] 必须由「变化本身的稳定内容」推导：同一次变化反复同步、App 重启、后台任务重跑
 * 都会得到同一个 id，从而只通知一次；而字段再次变化会得到新 id，属于新的变化。
 */
data class ChangeEvent(
    val id: String,
    val kind: ChangeKind,
    val title: String,
    val body: String,
    /** 点击通知要打开的页面 key（MainActivity 的 route 解析）。 */
    val route: String,
)

/**
 * 数据变化检测：纯逻辑，输入「上一次基线」与「本次数据」，输出变化事件。
 *
 * 首次同步只建立基线（[diffAll] 的 baseline 为 null 时返回空列表），避免用户刚登录就被
 * 一堆通知淹没。判断依据是稳定 ID + 字段比较，不依赖标题相似度或列表顺序。
 */
object ChangeDetector {

    /** 每类最多通知几条，其余合并成一条汇总，避免刷屏。 */
    const val MAX_PER_KIND = 4

    private const val SEP = "\u0001"
    private const val WEEKDAYS = "一二三四五六日"

    // ---------------- 基线快照 ----------------

    /** 课表基线：group（课程名 + 教师）→ slot（星期 + 起始节）→ 明细（结束节 / 教室 / 周次）。 */
    fun courseSnapshot(courses: List<Course>): Map<String, String> = buildMap {
        courses.forEach { c ->
            put(courseKey(c), "${c.endPeriod}|${c.room}|${c.weeksLabel()}")
        }
    }

    fun courseKey(c: Course): String = "${c.name.trim()}|${c.teacher.trim().ifBlank { "-" }}$SEP${c.weekday}|${c.startPeriod}"

    /** 考试基线：group（名称）→ slot（日期 + 开考时间）→ 明细（结束 / 地点 / 座位）。 */
    fun examSnapshot(exams: List<Exam>): Map<String, String> = buildMap {
        exams.forEach { e ->
            put("${e.name.trim()}$SEP${e.date}|${e.start}", "${e.end}|${e.room}|${e.seat}")
        }
    }

    /** 作业基线：稳定 id 集合。 */
    fun assignmentSnapshot(list: List<Assignment>): Set<String> = list.map { it.id }.toSet()

    /** 成绩基线：学期 + 课程 + 考核方式（新出分即新增键）。 */
    fun gradeSnapshot(list: List<Grade>): Set<String> = list.map { gradeKey(it) }.toSet()

    fun gradeKey(g: Grade): String = "${g.term}|${g.name}|${g.examType}"

    // ---------------- 差分 ----------------

    data class Snapshot(
        val courses: Map<String, String> = emptyMap(),
        val exams: Map<String, String> = emptyMap(),
        val assignments: Set<String> = emptySet(),
        val grades: Set<String> = emptySet(),
    )

    /**
     * 对比基线并生成事件；[baseline] 为 null 表示首次同步，只建基线不通知（返回空列表）。
     *
     * [data] 提供作业 / 成绩的展示信息（id 之外还需要标题、分数）。
     */
    fun diffAll(
        baseline: Snapshot?,
        current: Snapshot,
        assignments: List<Assignment> = emptyList(),
        grades: List<Grade> = emptyList(),
        now: Long = System.currentTimeMillis(),
    ): List<ChangeEvent> {
        if (baseline == null) return emptyList()
        return diffCourses(baseline.courses, current.courses) +
            diffExams(baseline.exams, current.exams) +
            diffAssignments(baseline.assignments, current.assignments, assignments, now) +
            diffGrades(baseline.grades, current.grades, grades)
    }

    /** 课表：新增 / 移除 / 调课（同课程换时间）/ 教室变化。 */
    fun diffCourses(base: Map<String, String>, cur: Map<String, String>): List<ChangeEvent> =
        diffSlots(
            kind = ChangeKind.COURSE,
            base = base,
            cur = cur,
            slotLabel = { slot ->
                val parts = slot.split("|")
                val weekday = parts.getOrNull(0)?.toIntOrNull() ?: 0
                val start = parts.getOrNull(1) ?: "?"
                "周${WEEKDAYS.getOrNull((weekday - 1).coerceIn(0, 6)) ?: "?"} $start 节"
            },
            nameOf = { group -> group.substringBefore("|").ifBlank { "课程" } },
            moveTitle = "课程调整",
            addTitle = "新增课程",
            removeTitle = "课程移除",
            changeTitle = "上课安排变化",
            describe = { group, detail ->
                val end = detail.substringBefore("|").toIntOrNull()
                val room = detail.split("|").getOrNull(1).orEmpty()
                val weeks = detail.split("|").getOrNull(2).orEmpty()
                buildString {
                    append(group.substringBefore("|"))
                    if (end != null) append(" · ").append(end).append(" 节结束")
                    if (room.isNotBlank()) append(" · ").append(room)
                    if (weeks.isNotBlank()) append(" · ").append(weeks)
                }
            },
            routeOf = { ChangeKind.COURSE.fallbackRoute },
        )

    /** 考试：新增 / 取消 / 时间调整 / 地点变化。 */
    fun diffExams(base: Map<String, String>, cur: Map<String, String>): List<ChangeEvent> =
        diffSlots(
            kind = ChangeKind.EXAM,
            base = base,
            cur = cur,
            slotLabel = { slot -> slot.replace("|", " ") },
            nameOf = { group -> group.ifBlank { "考试" } },
            moveTitle = "考试时间调整",
            addTitle = "新增考试",
            removeTitle = "考试取消",
            changeTitle = "考试地点变化",
            describe = { group, detail ->
                val room = detail.split("|").getOrNull(1).orEmpty()
                val seat = detail.split("|").getOrNull(2).orEmpty()
                buildString {
                    append(group)
                    if (room.isNotBlank()) append(" · ").append(room)
                    if (seat.isNotBlank()) append(" · 座位 ").append(seat)
                }
            },
            routeOf = { ChangeKind.EXAM.fallbackRoute },
        )

    /** 作业：只报告「新出现的作业」，重复同步不会重复报。 */
    fun diffAssignments(
        base: Set<String>,
        cur: Set<String>,
        assignments: List<Assignment>,
        now: Long = System.currentTimeMillis(),
    ): List<ChangeEvent> {
        val fresh = cur - base
        if (fresh.isEmpty()) return emptyList()
        val byId = assignments.associateBy { it.id }
        return fresh.sorted().mapNotNull { id ->
            val a = byId[id] ?: return@mapNotNull null
            ChangeEvent(
                id = "${ChangeKind.ASSIGNMENT.key}|$id",
                kind = ChangeKind.ASSIGNMENT,
                title = "新作业 · ${a.subject}",
                body = "《${a.title}》" + if (a.dueAt > 0L) "，${dueLabel(a.dueAt, now)}截止" else "",
                route = if (a.id.isNotBlank()) "assignment:${a.id}" else ChangeKind.ASSIGNMENT.fallbackRoute,
            )
        }
    }

    /** 成绩：只报告新出分的课程。 */
    fun diffGrades(base: Set<String>, cur: Set<String>, grades: List<Grade>): List<ChangeEvent> {
        val fresh = cur - base
        if (fresh.isEmpty()) return emptyList()
        val byKey = grades.associateBy { gradeKey(it) }
        return fresh.sorted().mapNotNull { key ->
            val g = byKey[key] ?: return@mapNotNull null
            ChangeEvent(
                id = "${ChangeKind.GRADE.key}|$key",
                kind = ChangeKind.GRADE,
                title = "成绩公布 · ${g.name}",
                body = buildString {
                    append(g.term.ifBlank { "本学期" }).append(" · ")
                    append(g.name)
                    if (g.score.isNotBlank()) append(" ").append(g.score)
                    if (g.credit.isNotBlank()) append("（").append(g.credit).append(" 学分）")
                },
                route = ChangeKind.GRADE.fallbackRoute,
            )
        }
    }

    // ---------------- 通用「同一实体的多个时间段」差分 ----------------

    /**
     * 按 group 分组比较 slot 集合：
     * 同 group 的 slot 消失又出现 → 判定为「调整」；只有消失 / 只有出现 → 移除 / 新增；
     * slot 不变但明细变化 → 地点或周次变化。
     */
    private fun diffSlots(
        kind: ChangeKind,
        base: Map<String, String>,
        cur: Map<String, String>,
        slotLabel: (String) -> String,
        nameOf: (String) -> String,
        moveTitle: String,
        addTitle: String,
        removeTitle: String,
        changeTitle: String,
        describe: (String, String) -> String,
        routeOf: (String) -> String,
    ): List<ChangeEvent> {
        val baseGroups = group(base)
        val curGroups = group(cur)
        val out = ArrayList<ChangeEvent>()

        (baseGroups.keys + curGroups.keys).sorted().forEach { group ->
            val b = baseGroups[group].orEmpty()
            val c = curGroups[group].orEmpty()
            val removed = (b.keys - c.keys).sorted()
            val added = (c.keys - b.keys).sorted()

            // 同一门课 / 同一场考试换了时间：成对匹配成「调整」
            val pairs = minOf(removed.size, added.size)
            for (i in 0 until pairs) {
                val from = removed[i]
                val to = added[i]
                out.add(
                    ChangeEvent(
                        id = "${kind.key}|move|$group|$from|$to",
                        kind = kind,
                        title = moveTitle,
                        body = "${nameOf(group)}：${slotLabel(from)} → ${slotLabel(to)}",
                        route = routeOf(group),
                    ),
                )
            }
            removed.drop(pairs).forEach { slot ->
                out.add(
                    ChangeEvent(
                        id = "${kind.key}|remove|$group|$slot",
                        kind = kind,
                        title = removeTitle,
                        body = "${nameOf(group)} · ${slotLabel(slot)}",
                        route = routeOf(group),
                    ),
                )
            }
            added.drop(pairs).forEach { slot ->
                out.add(
                    ChangeEvent(
                        id = "${kind.key}|add|$group|$slot",
                        kind = kind,
                        title = addTitle,
                        body = describe(group, c.getValue(slot)) + " · " + slotLabel(slot),
                        route = routeOf(group),
                    ),
                )
            }
            // 时间段没变，但教室 / 座位 / 周次变了
            (b.keys intersect c.keys).sorted().forEach slotLoop@{ slot ->
                val before = b.getValue(slot)
                val after = c.getValue(slot)
                if (before == after) return@slotLoop
                out.add(
                    ChangeEvent(
                        id = "${kind.key}|change|$group|$slot|$after",
                        kind = kind,
                        title = changeTitle,
                        body = "${nameOf(group)} · ${slotLabel(slot)}：" + detailDelta(before, after),
                        route = routeOf(group),
                    ),
                )
            }
        }
        // 同类事件过多时只保留前几条，剩余由调用方汇总
        return out.sortedWith(compareBy({ it.kind.ordinal }, { it.id }))
    }

    private fun group(map: Map<String, String>): Map<String, Map<String, String>> {
        val out = LinkedHashMap<String, LinkedHashMap<String, String>>()
        map.forEach { (key, value) ->
            val group = key.substringBefore(SEP)
            val slot = key.substringAfter(SEP)
            out.getOrPut(group) { LinkedHashMap() }[slot] = value
        }
        return out
    }

    private fun detailDelta(before: String, after: String): String {
        val b = before.split("|")
        val a = after.split("|")
        return when {
            b.getOrNull(1).orEmpty() != a.getOrNull(1).orEmpty() ->
                "${b.getOrNull(1).orEmpty().ifBlank { "未填教室" }} → ${a.getOrNull(1).orEmpty().ifBlank { "未填教室" }}"
            b.getOrNull(2).orEmpty() != a.getOrNull(2).orEmpty() ->
                "座位 ${b.getOrNull(2).orEmpty().ifBlank { "待定" }} → ${a.getOrNull(2).orEmpty().ifBlank { "待定" }}"
            else -> "周次 " + b.getOrNull(2).orEmpty() + " → " + a.getOrNull(2).orEmpty()
        }
    }

    private fun dueLabel(dueAt: Long, now: Long): String {
        val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
        val text = fmt.format(Date(dueAt))
        val diffH = (dueAt - now) / 3_600_000.0
        return when {
            diffH <= 0 -> "已过期 $text "
            diffH < 24 -> "还有 ${diffH.toInt() + 1} 小时（$text）"
            else -> "$text "
        }
    }
}
