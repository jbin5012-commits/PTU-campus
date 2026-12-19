package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.AppData
import com.ptu.campus.data.Assignment
import com.ptu.campus.data.Exam
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.EmptyState
import com.ptu.campus.ui.GlassDivider
import com.ptu.campus.ui.GlassIconButton
import com.ptu.campus.ui.PageHeader
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuExpandableCard
import com.ptu.campus.ui.PtuListRow
import com.ptu.campus.ui.PtuStatusBadge
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.pink
import com.ptu.campus.ui.pinkSoft
import com.ptu.campus.ui.rememberForegroundMinuteTick
import com.ptu.campus.util.TimeUtils
import com.ptu.campus.util.TodoAggregator
import com.ptu.campus.util.TodoKind
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId

private data class ScheduledExam(
    val exam: Exam,
    val start: LocalDateTime,
    val end: LocalDateTime?,
    val ongoing: Boolean,
)

private data class StudyDigest(
    val workMissing: Boolean,
    val examMissing: Boolean,
    val overdueAssignments: List<Assignment>,
    val upcomingAssignments: List<Assignment>,
    val tbdAssignments: List<Assignment>,
    val submittedCount: Int,
    val upcomingExams: List<ScheduledExam>,
    val tbdExams: List<Exam>,
    val finishedExamCount: Int,
) {
    val totalPendingWork: Int get() = overdueAssignments.size + upcomingAssignments.size + tbdAssignments.size
    val tbdTotal: Int get() = tbdAssignments.size + tbdExams.size
}

private data class StudyDestination(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val route: Route,
    val highlightPink: Boolean = false,
    val group: StudyGroup = StudyGroup.ACADEMIC,
)

/** 学习服务的分组。课程平台与教务分开，平台类（学习通 / 智慧树）排最前。 */
private enum class StudyGroup(val label: String) {
    PLATFORM("课程平台"),
    ACADEMIC("教务与考务"),
    TASK("待办与作业"),
}

private val STUDY_DESTINATIONS = listOf(
    StudyDestination("chaoxing", "学习通", Icons.Outlined.MenuBook, Route.Chaoxing, group = StudyGroup.PLATFORM),
    StudyDestination(
        "zhihuishu", "智慧树", Icons.Outlined.Language,
        Route.WebLogin(com.ptu.campus.data.WebLoginKind.ZHIHUISHU),
        group = StudyGroup.PLATFORM,
    ),
    StudyDestination("jw", "教务系统", Icons.Outlined.School, Route.Jw),
    StudyDestination("grades", "成绩查询", Icons.Outlined.Assessment, Route.Grades),
    StudyDestination("exams", "考试安排", Icons.Outlined.EventNote, Route.Exams),
    StudyDestination("timetable", "课程表", Icons.Outlined.CalendarMonth, Route.Timetable),
    StudyDestination("rooms", "空教室", Icons.Outlined.MeetingRoom, Route.Rooms),
    StudyDestination("calendar", "校历周次", Icons.Outlined.DateRange, Route.Calendar),
    StudyDestination(
        "todo", "统一待办", Icons.Outlined.TaskAlt, Route.Todo(),
        highlightPink = true, group = StudyGroup.TASK,
    ),
    StudyDestination(
        "assignments", "全部作业", Icons.Outlined.Assignment, Route.Assignments,
        group = StudyGroup.TASK,
    ),
)

@Composable
fun StudyScreen(vm: AppViewModel, onOpen: (Route) -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val data = vm.data
    val now = rememberForegroundMinuteTick()
    val nowMs = remember(now) { now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }

    val digest = remember(
        data.assignments,
        data.exams,
        data.cxLastSync,
        data.jwLastSync,
        data.chaoxingLoggedIn,
        data.jwLoggedIn,
        now,
        nowMs,
    ) { buildStudyDigest(data, now, nowMs) }

    val todoAll = remember(data.assignments, data.exams, nowMs) { TodoAggregator.entries(data, nowMs) }
    val todoUrgent = remember(todoAll, nowMs) { TodoAggregator.urgentCount(todoAll, nowMs) }
    val todoPreview = remember(todoAll) { todoAll.take(3) }

    val hasUrgentTimed = digest.overdueAssignments.isNotEmpty() ||
        digest.upcomingAssignments.isNotEmpty() ||
        digest.upcomingExams.isNotEmpty()
    var tbdExpanded by rememberSaveable(hasUrgentTimed) { mutableStateOf(!hasUrgentTimed) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(bottom = t.spacing.xl),
        verticalArrangement = Arrangement.spacedBy(t.spacing.md),
    ) {
        item(key = "study_header") {
            PageHeader(
                title = "学习",
                eyebrow = "STUDY DESK",
                subtitle = "近期作业、考试与教务服务按紧迫度排列",
                actions = {
                    GlassIconButton(
                        icon = Icons.Outlined.TaskAlt,
                        contentDescription = "统一待办",
                        onClick = { onOpen(Route.Todo()) },
                        tint = p.accent,
                    )
                },
            )
        }

        item(key = "study_overview") {
            StudyOverviewGrid(
                digest = digest,
                nowMs = nowMs,
                onOpenAssignments = { onOpen(Route.Assignments) },
                onOpenExams = { onOpen(Route.Exams) },
                onOpenTbd = {
                    if (digest.tbdTotal > 0) tbdExpanded = true else onOpen(Route.Todo())
                },
            )
        }

        item(key = "unified_todo") {
            UnifiedTodoCard(
                preview = todoPreview,
                totalCount = todoAll.size,
                urgentCount = todoUrgent,
                nowMs = nowMs,
                onOpenTodo = { onOpen(Route.Todo()) },
            )
        }

        if (digest.overdueAssignments.isNotEmpty()) {
            item(key = "overdue_work") {
                Column(Modifier.padding(horizontal = t.spacing.page)) {
                    SectionLabel("逾期作业 · 优先处理")
                    Spacer(Modifier.height(t.spacing.xs))
                    OverdueAssignmentsCard(
                        items = digest.overdueAssignments,
                        nowMs = nowMs,
                        onOpenAll = { onOpen(Route.Assignments) },
                    )
                }
            }
        }

        item(key = "upcoming_work") {
            Column(Modifier.padding(horizontal = t.spacing.page)) {
                SectionLabel("近期未交作业")
                Spacer(Modifier.height(t.spacing.xs))
                UpcomingAssignmentsCard(
                    digest = digest,
                    nowMs = nowMs,
                    onOpenAssignments = { onOpen(Route.Assignments) },
                    onOpenChaoxing = { onOpen(Route.Chaoxing) },
                )
            }
        }

        item(key = "upcoming_exams") {
            Column(Modifier.padding(horizontal = t.spacing.page)) {
                SectionLabel("待考科目")
                Spacer(Modifier.height(t.spacing.xs))
                UpcomingExamsCard(
                    digest = digest,
                    now = now,
                    onOpenExams = { onOpen(Route.Exams) },
                    onOpenJw = { onOpen(Route.Jw) },
                )
            }
        }

        if (digest.tbdTotal > 0) {
            item(key = "tbd_items") {
                Box(Modifier.padding(horizontal = t.spacing.page)) {
                    TbdItemsCard(
                        tbdAssignments = digest.tbdAssignments,
                        tbdExams = digest.tbdExams,
                        expanded = tbdExpanded,
                        onToggle = { tbdExpanded = !tbdExpanded },
                        onOpenAssignments = { onOpen(Route.Assignments) },
                        onOpenExams = { onOpen(Route.Exams) },
                    )
                }
            }
        }

        item(key = "study_services") {
            Column(Modifier.padding(horizontal = t.spacing.page)) {
                SectionLabel("学习服务")
                Spacer(Modifier.height(t.spacing.xs))
                Column(verticalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    StudyGroup.entries.forEach { group ->
                        val items = STUDY_DESTINATIONS.filter { it.group == group }
                        if (items.isEmpty()) return@forEach
                        Text(
                            group.label,
                            fontSize = t.type.eyebrow,
                            color = p.textDim,
                            modifier = Modifier.padding(start = 2.dp),
                        )
                        StudyServicesGrid(destinations = items, onOpen = onOpen)
                    }
                }
            }
        }
    }
}

private fun buildStudyDigest(data: AppData, now: LocalDateTime, nowMs: Long): StudyDigest {
    val workMissing = data.assignments.isEmpty() && !data.chaoxingLoggedIn && data.cxLastSync == 0L
    val examMissing = data.exams.isEmpty() && !data.jwLoggedIn && data.jwLastSync == 0L && data.cxLastSync == 0L

    val overdue = ArrayList<Assignment>()
    val upcoming = ArrayList<Assignment>()
    val tbdWork = ArrayList<Assignment>()
    var submitted = 0

    for (a in data.assignments) {
        if (a.submitted) {
            submitted++
            continue
        }
        when {
            a.dueAt <= 0L -> tbdWork.add(a)
            a.dueAt <= nowMs -> overdue.add(a)
            else -> upcoming.add(a)
        }
    }
    overdue.sortBy { it.dueAt }
    upcoming.sortBy { it.dueAt }
    tbdWork.sortWith(compareBy<Assignment>({ it.subject }, { it.title }))

    val upcomingExams = ArrayList<ScheduledExam>()
    val tbdExams = ArrayList<Exam>()
    var finishedExams = 0

    for (exam in data.exams) {
        val start = TimeUtils.examDateTime(exam.date, exam.start)
        if (start == null) {
            tbdExams.add(exam)
            continue
        }
        val end = TimeUtils.examDateTime(exam.date, exam.end)
        val ended = if (end != null) !end.isAfter(now) else start.isBefore(now)
        if (ended) {
            finishedExams++
        } else {
            upcomingExams.add(ScheduledExam(exam, start, end, ongoing = !start.isAfter(now)))
        }
    }
    upcomingExams.sortBy { it.start }
    tbdExams.sortBy { it.name }

    return StudyDigest(
        workMissing = workMissing,
        examMissing = examMissing,
        overdueAssignments = overdue,
        upcomingAssignments = upcoming,
        tbdAssignments = tbdWork,
        submittedCount = submitted,
        upcomingExams = upcomingExams,
        tbdExams = tbdExams,
        finishedExamCount = finishedExams,
    )
}

@Composable
private fun StudyOverviewGrid(
    digest: StudyDigest,
    nowMs: Long,
    onOpenAssignments: () -> Unit,
    onOpenExams: () -> Unit,
    onOpenTbd: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val nearestWork = digest.upcomingAssignments.firstOrNull()
    val nearestExam = digest.upcomingExams.firstOrNull()
    val workUrgent = nearestWork?.let { it.dueAt - nowMs in 0L..86_400_000L } == true

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = t.spacing.page),
        verticalArrangement = Arrangement.spacedBy(t.spacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
        ) {
            OverviewTile(
                title = "逾期作业",
                value = if (digest.workMissing) "—" else "${digest.overdueAssignments.size}",
                unit = if (digest.workMissing) "" else "项",
                hint = when {
                    digest.workMissing -> "待同步学习通"
                    digest.overdueAssignments.isNotEmpty() -> "请尽快补交或核对"
                    else -> "暂无逾期项"
                },
                accent = if (digest.overdueAssignments.isNotEmpty()) p.danger else p.green,
                modifier = Modifier.weight(1f),
                onClick = onOpenAssignments,
            )
            OverviewTile(
                title = "未交作业",
                value = if (digest.workMissing) "—" else "${digest.upcomingAssignments.size}",
                unit = if (digest.workMissing) "" else "项",
                hint = when {
                    nearestWork != null -> "最近 ${TimeUtils.countdown(nearestWork.dueAt, nowMs)}"
                    digest.workMissing -> "尚未同步"
                    else -> "近期暂无截止"
                },
                accent = if (workUrgent) p.pink else p.accent,
                modifier = Modifier.weight(1f),
                onClick = onOpenAssignments,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
        ) {
            OverviewTile(
                title = "待考科目",
                value = if (digest.examMissing) "—" else "${digest.upcomingExams.size}",
                unit = if (digest.examMissing) "" else "场",
                hint = when {
                    nearestExam == null && digest.examMissing -> "尚未同步"
                    nearestExam == null -> "暂无待考安排"
                    nearestExam.ongoing -> "${nearestExam.exam.name} · 进行中"
                    else -> "最近 ${TimeUtils.examCountdown(nearestExam.exam.date, nearestExam.exam.start)}"
                },
                accent = p.accent,
                modifier = Modifier.weight(1f),
                onClick = onOpenExams,
            )
            OverviewTile(
                title = "时间待定",
                value = "${digest.tbdTotal}",
                unit = "项",
                hint = when {
                    digest.tbdTotal > 0 -> "作业 ${digest.tbdAssignments.size} · 考试 ${digest.tbdExams.size}"
                    else -> "均已明确时间"
                },
                accent = if (digest.tbdTotal > 0) p.amber else p.textDim,
                modifier = Modifier.weight(1f),
                onClick = onOpenTbd,
            )
        }
    }
}

@Composable
private fun OverviewTile(
    title: String,
    value: String,
    unit: String,
    hint: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(
        modifier = modifier.heightIn(min = 96.dp),
        onClick = onClick,
        padding = PaddingValues(t.spacing.md),
    ) {
        Text(
            text = title,
            fontSize = t.type.caption,
            color = p.textDim,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(t.spacing.xs))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                fontSize = 26.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
            )
            if (unit.isNotEmpty()) {
                Spacer(Modifier.width(t.spacing.xs))
                Text(
                    text = unit,
                    fontSize = t.type.caption,
                    color = p.textDim,
                    modifier = Modifier.padding(bottom = 3.dp),
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(t.spacing.xs))
        Text(
            text = hint,
            fontSize = t.type.eyebrow,
            lineHeight = 16.sp,
            color = p.textDim,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun UnifiedTodoCard(
    preview: List<com.ptu.campus.util.TodoEntry>,
    totalCount: Int,
    urgentCount: Int,
    nowMs: Long,
    onOpenTodo: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = t.spacing.page),
        onClick = onOpenTodo,
        padding = PaddingValues(t.spacing.lg),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(t.radii.small))
                    .background(if (urgentCount > 0) p.pinkSoft else p.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.Notifications,
                    contentDescription = null,
                    tint = if (urgentCount > 0) p.pink else p.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    "统一待办",
                    fontSize = t.type.body,
                    fontWeight = FontWeight.Bold,
                    color = p.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "合并学习通、教务与外部导入，按截止时间排序",
                    fontSize = t.type.caption,
                    color = p.textDim,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            PtuStatusBadge(
                text = when {
                    urgentCount > 0 -> "$urgentCount 项紧急"
                    totalCount > 0 -> "共 $totalCount 项"
                    else -> "查看全部"
                },
                tint = if (urgentCount > 0) p.pink else p.accent,
                containerColor = if (urgentCount > 0) p.pinkSoft else p.accentSoft,
            )
        }

        if (preview.isNotEmpty()) {
            Spacer(Modifier.height(t.spacing.md))
            GlassDivider()
            Spacer(Modifier.height(t.spacing.sm))
            Column(verticalArrangement = Arrangement.spacedBy(t.spacing.xs)) {
                preview.forEach { entry ->
                    val isExam = entry.kind == TodoKind.EXAM
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
                    ) {
                        Text(
                            text = if (isExam) "考" else "作",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isExam) p.accent else p.pink,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isExam) p.accentSoft else p.pinkSoft)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        Text(
                            text = entry.title,
                            fontSize = 13.sp,
                            color = p.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        val timeText = if (entry.dueAt > 0L) TimeUtils.countdown(entry.dueAt, nowMs) else "时间待定"
                        Text(
                            text = "${entry.source} · $timeText",
                            fontSize = t.type.eyebrow,
                            color = p.textDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OverdueAssignmentsCard(
    items: List<Assignment>,
    nowMs: Long,
    onOpenAll: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
        items.take(4).forEachIndexed { index, item ->
            if (index > 0) GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
            PtuListRow(
                title = item.title,
                subtitle = listOf(item.subject, item.source, TimeUtils.countdown(item.dueAt, nowMs))
                    .filter(String::isNotBlank)
                    .joinToString(" · "),
                leadingIcon = Icons.Outlined.WarningAmber,
                onClick = onOpenAll,
                trailing = {
                    PtuStatusBadge(text = "已逾期", tint = p.danger, containerColor = p.dangerSoft)
                },
            )
        }
        if (items.size > 4) {
            GlassDivider(Modifier.padding(horizontal = t.spacing.lg))
            TextButton(
                onClick = onOpenAll,
                modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
            ) {
                Text("还有 ${items.size - 4} 项逾期作业，查看全部", color = p.danger, fontSize = t.type.caption, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun UpcomingAssignmentsCard(
    digest: StudyDigest,
    nowMs: Long,
    onOpenAssignments: () -> Unit,
    onOpenChaoxing: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val items = digest.upcomingAssignments

    if (items.isEmpty()) {
        PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
            when {
                digest.workMissing -> EmptyState(
                    title = "还没有同步作业",
                    message = "登录学习通同步后，近期截止和逾期作业会按紧迫度自动排在前面。",
                    actionLabel = "打开学习通",
                    onAction = onOpenChaoxing,
                    icon = Icons.Outlined.Assignment,
                )
                digest.overdueAssignments.isNotEmpty() -> EmptyState(
                    title = "暂无新的近期作业",
                    message = "当前仅有上方逾期未交项，建议先处理逾期任务或查看完整记录。",
                    actionLabel = "查看全部作业",
                    onAction = onOpenAssignments,
                    icon = Icons.Outlined.Assignment,
                )
                digest.tbdAssignments.isNotEmpty() -> EmptyState(
                    title = "暂无明确截止时间的近期作业",
                    message = "下方有 ${digest.tbdAssignments.size} 项截止时间待定的作业，可展开核对。",
                    actionLabel = "查看全部作业",
                    onAction = onOpenAssignments,
                    icon = Icons.Outlined.Assignment,
                )
                digest.submittedCount > 0 -> EmptyState(
                    title = "近期作业已全部完成",
                    message = "已有 ${digest.submittedCount} 项作业提交记录，可随时进入查看历史状态。",
                    actionLabel = "查看历史作业",
                    onAction = onOpenAssignments,
                    icon = Icons.Outlined.TaskAlt,
                )
                else -> EmptyState(
                    title = "暂无未交作业",
                    message = "同步学习通或导入外部平台待办后，作业提醒会自动出现在这里。",
                    actionLabel = "打开学习通",
                    onAction = onOpenChaoxing,
                    icon = Icons.Outlined.Assignment,
                )
            }
        }
        return
    }

    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
        items.take(4).forEachIndexed { index, item ->
            if (index > 0) GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
            val within24h = item.dueAt - nowMs in 0L..86_400_000L
            PtuListRow(
                title = item.title,
                subtitle = listOf(item.subject, item.source).filter(String::isNotBlank).joinToString(" · "),
                leadingIcon = Icons.Outlined.Assignment,
                onClick = onOpenAssignments,
                trailing = {
                    PtuStatusBadge(
                        text = TimeUtils.countdown(item.dueAt, nowMs),
                        tint = if (within24h) p.pink else p.accent,
                        containerColor = if (within24h) p.pinkSoft else p.accentSoft,
                    )
                },
            )
        }
        if (items.size > 4) {
            GlassDivider(Modifier.padding(horizontal = t.spacing.lg))
            TextButton(
                onClick = onOpenAssignments,
                modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
            ) {
                Text("还有 ${items.size - 4} 项未交作业，查看全部", color = p.accent, fontSize = t.type.caption, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun UpcomingExamsCard(
    digest: StudyDigest,
    now: LocalDateTime,
    onOpenExams: () -> Unit,
    onOpenJw: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val items = digest.upcomingExams

    if (items.isEmpty()) {
        PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
            when {
                digest.examMissing -> EmptyState(
                    title = "还没有同步考试安排",
                    message = "登录正方教务或学习通后，将自动拉取考试时间、考场和倒计时。",
                    actionLabel = "前往教务同步",
                    onAction = onOpenJw,
                    icon = Icons.Outlined.EventNote,
                )
                digest.tbdExams.isNotEmpty() -> EmptyState(
                    title = "暂无已定时间的待考科目",
                    message = "下方有 ${digest.tbdExams.size} 场时间待定的考试，进入考试页可查看详情。",
                    actionLabel = "查看考试安排",
                    onAction = onOpenExams,
                    icon = Icons.Outlined.EventNote,
                )
                digest.finishedExamCount > 0 -> EmptyState(
                    title = "近期考试已全部结束",
                    message = "已结束的 ${digest.finishedExamCount} 场考试已自动移出近期列表，可点下方查看记录。",
                    actionLabel = "查看全部考试",
                    onAction = onOpenExams,
                    icon = Icons.Outlined.EventNote,
                )
                else -> EmptyState(
                    title = "暂无待考科目",
                    message = "当前没有即将开始的考试，可进入考试页手动刷新或导入。",
                    actionLabel = "查看考试安排",
                    onAction = onOpenExams,
                    icon = Icons.Outlined.EventNote,
                )
            }
        }
        return
    }

    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
        items.take(4).forEachIndexed { index, item ->
            if (index > 0) GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
            val exam = item.exam
            val within24h = !item.ongoing && Duration.between(now, item.start).toMillis() in 0L..86_400_000L
            val timeRange = listOf(exam.start, exam.end).filter(String::isNotBlank).joinToString("-")
            val sub = listOf(
                listOf(exam.date, timeRange).filter(String::isNotBlank).joinToString(" "),
                exam.room.ifBlank { "考场待公布" },
            ).filter(String::isNotBlank).joinToString(" · ")
            val (badgeText, badgeTint, badgeBg) = when {
                item.ongoing -> Triple("进行中", p.green, p.greenSoft)
                within24h -> Triple(TimeUtils.examCountdown(exam.date, exam.start), p.pink, p.pinkSoft)
                else -> Triple(TimeUtils.examCountdown(exam.date, exam.start), p.accent, p.accentSoft)
            }
            PtuListRow(
                title = exam.name,
                subtitle = sub,
                leadingIcon = Icons.Outlined.EventNote,
                onClick = onOpenExams,
                trailing = {
                    PtuStatusBadge(text = badgeText, tint = badgeTint, containerColor = badgeBg)
                },
            )
        }
        if (items.size > 4) {
            GlassDivider(Modifier.padding(horizontal = t.spacing.lg))
            TextButton(
                onClick = onOpenExams,
                modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
            ) {
                Text("还有 ${items.size - 4} 场待考科目，查看全部", color = p.accent, fontSize = t.type.caption, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun TbdItemsCard(
    tbdAssignments: List<Assignment>,
    tbdExams: List<Exam>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpenAssignments: () -> Unit,
    onOpenExams: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val total = tbdAssignments.size + tbdExams.size
    PtuExpandableCard(
        title = "时间待定项目",
        subtitle = "未公布截止时间或考试时间的任务单独收纳于此",
        leadingIcon = Icons.Outlined.Schedule,
        badge = "$total 项",
        expanded = expanded,
        onToggle = onToggle,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
            tbdAssignments.take(5).forEach { a ->
                TbdRow(
                    tag = "作业",
                    title = a.title,
                    meta = listOf(a.subject, a.source, "截止时间待定").filter(String::isNotBlank).joinToString(" · "),
                    tint = p.amber,
                    container = p.amberSoft,
                    onClick = onOpenAssignments,
                )
            }
            if (tbdAssignments.size > 5) {
                TextButton(
                    onClick = onOpenAssignments,
                    modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                ) {
                    Text("查看全部 ${tbdAssignments.size} 项待定作业", color = p.accent, fontSize = t.type.caption)
                }
            }
            tbdExams.take(5).forEach { e ->
                TbdRow(
                    tag = "考试",
                    title = e.name,
                    meta = listOf(e.room.ifBlank { "考场待公布" }, e.source, "时间待定").filter(String::isNotBlank).joinToString(" · "),
                    tint = p.accent,
                    container = p.accentSoft,
                    onClick = onOpenExams,
                )
            }
            if (tbdExams.size > 5) {
                TextButton(
                    onClick = onOpenExams,
                    modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                ) {
                    Text("查看全部 ${tbdExams.size} 场待定考试", color = p.accent, fontSize = t.type.caption)
                }
            }
        }
    }
}

@Composable
private fun TbdRow(
    tag: String,
    title: String,
    meta: String,
    tint: Color,
    container: Color,
    onClick: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = t.spacing.touch)
            .clip(RoundedCornerShape(t.radii.small))
            .background(p.surfaceAlt)
            .clickable(onClick = onClick)
            .padding(horizontal = t.spacing.md, vertical = t.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
    ) {
        PtuStatusBadge(text = tag, tint = tint, containerColor = container)
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = p.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                meta,
                fontSize = t.type.eyebrow,
                color = p.textDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = p.textDim, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun StudyServicesGrid(
    destinations: List<StudyDestination>,
    onOpen: (Route) -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val columns = if (LocalDensity.current.fontScale > 1.15f) 2 else 3

    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(t.spacing.sm)) {
        Column(verticalArrangement = Arrangement.spacedBy(t.spacing.xs)) {
            destinations.chunked(columns).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(t.spacing.xs),
                ) {
                    row.forEach { dest ->
                        val tint = if (dest.highlightPink) p.pink else p.accent
                        val bg = if (dest.highlightPink) p.pinkSoft else p.accentSoft
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 76.dp)
                                .clip(RoundedCornerShape(t.radii.medium))
                                .clickable { onOpen(dest.route) }
                                .padding(horizontal = t.spacing.xs, vertical = t.spacing.sm),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(t.radii.small))
                                    .background(bg),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(dest.icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                            }
                            Spacer(Modifier.height(t.spacing.xs))
                            Text(
                                dest.label,
                                fontSize = t.type.caption,
                                lineHeight = 16.sp,
                                color = p.text,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
