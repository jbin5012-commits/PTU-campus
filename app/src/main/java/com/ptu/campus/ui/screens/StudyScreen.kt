package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.EmptyState
import com.ptu.campus.ui.GlassIconButton
import com.ptu.campus.ui.PageHeader
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuListRow
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.util.TimeUtils
import com.ptu.campus.util.groupAssignments

@Composable
fun StudyScreen(vm: AppViewModel, onOpen: (Route) -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val data = vm.data
    val workMissing = data.assignments.isEmpty() && data.cxLastSync == 0L
    val examMissing = data.exams.isEmpty() && data.jwLastSync == 0L && data.cxLastSync == 0L
    val pending = TimeUtils.pendingAssignments(data)
    val groups = groupAssignments(data.assignments).filter { it.pending.isNotEmpty() }
    val upcoming = data.exams
        .filter { TimeUtils.examDateTime(it.date, it.start)?.isAfter(java.time.LocalDateTime.now()) == true }
        .sortedBy { it.date + it.start }
    val nextExam = upcoming.firstOrNull()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(bottom = t.spacing.xl),
    ) {
        PageHeader(
            title = "学习",
            eyebrow = "STUDY DESK",
            subtitle = "作业、考试与教务服务集中在这里",
            modifier = Modifier.padding(horizontal = t.spacing.sm),
            actions = {
                GlassIconButton(
                    icon = Icons.Outlined.TaskAlt,
                    contentDescription = "全部作业",
                    onClick = { onOpen(Route.Assignments) },
                )
            },
        )

        Row(
            Modifier.fillMaxWidth().padding(horizontal = t.spacing.page),
            horizontalArrangement = Arrangement.spacedBy(t.spacing.md),
        ) {
            SummaryCard(
                title = "未交作业",
                value = if (workMissing) "—" else "${pending.size}",
                unit = if (workMissing) "" else "项",
                hint = pending.firstOrNull()?.let { "最近 ${TimeUtils.countdown(it.dueAt)}" }
                    ?: if (workMissing) "尚未同步" else "暂无未交作业",
                accent = p.danger,
                modifier = Modifier.weight(1f),
            ) { onOpen(Route.Assignments) }
            SummaryCard(
                title = "待考考试",
                value = if (examMissing) "—" else "${upcoming.size}",
                unit = if (examMissing) "" else "场",
                hint = nextExam?.let { "最近 ${TimeUtils.examCountdown(it.date, it.start)}" }
                    ?: if (examMissing) "尚未同步" else "暂无待考安排",
                accent = p.accent,
                modifier = Modifier.weight(1f),
            ) { onOpen(Route.Exams) }
        }

        SectionLabel("未交作业", Modifier.padding(horizontal = t.spacing.page, vertical = t.spacing.sm))
        Column(
            Modifier.padding(horizontal = t.spacing.page),
            verticalArrangement = Arrangement.spacedBy(t.spacing.sm),
        ) {
            if (groups.isEmpty()) {
                PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                    EmptyState(
                        title = when {
                            workMissing -> "还没有同步作业"
                            data.assignments.isEmpty() -> "暂无作业记录"
                            else -> "作业都完成了"
                        },
                        message = if (workMissing) "打开学习通同步后，这里会按课程整理未交作业。" else "可以打开全部作业查看历史与提交状态。",
                        actionLabel = if (workMissing) "打开学习通" else "查看全部作业",
                        onAction = { onOpen(if (workMissing) Route.Chaoxing else Route.Assignments) },
                        icon = Icons.Outlined.Assignment,
                    )
                }
            }
            groups.take(3).forEach { group ->
                PtuCard(
                    Modifier.fillMaxWidth(),
                    onClick = { onOpen(Route.Assignments) },
                    padding = PaddingValues(0.dp),
                ) {
                    PtuListRow(
                        title = group.subject,
                        subtitle = "共 ${group.all.size} 项 · ${group.nearest?.let { "最近 ${TimeUtils.countdown(it)}" } ?: "暂无截止时间"}",
                        trailing = {
                            Text(
                                "${group.pending.size} 项未交",
                                modifier = Modifier
                                    .clip(RoundedCornerShape(t.radii.small))
                                    .background(p.dangerSoft)
                                    .padding(horizontal = t.spacing.sm, vertical = t.spacing.xs),
                                fontSize = t.type.caption,
                                color = p.danger,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        },
                    )
                }
            }
            if (groups.size > 3) {
                PtuListRow(
                    title = "查看其余 ${groups.size - 3} 门课程",
                    onClick = { onOpen(Route.Assignments) },
                )
            }
        }

        SectionLabel("考试安排", Modifier.padding(horizontal = t.spacing.page, vertical = t.spacing.sm))
        Column(
            Modifier.padding(horizontal = t.spacing.page),
            verticalArrangement = Arrangement.spacedBy(t.spacing.sm),
        ) {
            if (upcoming.isEmpty()) {
                PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                    EmptyState(
                        title = if (examMissing) "还没有同步考试" else "暂无待考安排",
                        message = if (examMissing) "进入考试页同步教务或学习通安排。" else "已同步的考试都不在当前时间之后。",
                        actionLabel = "查看考试安排",
                        onAction = { onOpen(Route.Exams) },
                        icon = Icons.Outlined.EventNote,
                    )
                }
            }
            upcoming.take(3).forEach { exam ->
                PtuCard(
                    Modifier.fillMaxWidth(),
                    onClick = { onOpen(Route.Exams) },
                    padding = PaddingValues(0.dp),
                ) {
                    PtuListRow(
                        title = exam.name,
                        subtitle = "${exam.date} ${exam.start}-${exam.end} · ${exam.room}",
                        leadingIcon = Icons.Outlined.EventNote,
                        trailing = {
                            Text(
                                TimeUtils.examCountdown(exam.date, exam.start),
                                fontSize = t.type.caption,
                                fontWeight = FontWeight.SemiBold,
                                color = p.accent,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        }

        SectionLabel("学习服务", Modifier.padding(horizontal = t.spacing.page, vertical = t.spacing.sm))
        Column(
            Modifier.fillMaxWidth().padding(horizontal = t.spacing.page),
            verticalArrangement = Arrangement.spacedBy(t.spacing.sm),
        ) {
            QuickEntryRow(
                listOf(
                    QuickDestination("课表", Icons.Outlined.Schedule, Route.Timetable),
                    QuickDestination("全部作业", Icons.Outlined.Assignment, Route.Assignments),
                    QuickDestination("考试", Icons.Outlined.EventNote, Route.Exams),
                ),
                onOpen,
            )
            QuickEntryRow(
                listOf(
                    QuickDestination("空教室", Icons.Outlined.School, Route.Rooms),
                    QuickDestination("成绩", Icons.Outlined.TaskAlt, Route.Grades),
                    QuickDestination("校历周次", Icons.Outlined.Schedule, Route.Calendar),
                ),
                onOpen,
            )
            QuickEntryRow(
                listOf(
                    QuickDestination("学习通", Icons.Outlined.School, Route.Chaoxing),
                    QuickDestination("教务系统", Icons.Outlined.School, Route.Jw),
                ),
                onOpen,
            )
        }
    }
}

@Composable
private fun SummaryCard(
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
    PtuCard(modifier, onClick = onClick, padding = PaddingValues(t.spacing.lg)) {
        Text(
            title,
            fontSize = t.type.caption,
            color = p.textDim,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(t.spacing.sm))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, fontSize = t.type.display, fontWeight = FontWeight.Bold, color = accent, maxLines = 1)
            if (unit.isNotEmpty()) {
                Spacer(Modifier.width(t.spacing.xs))
                Text(unit, fontSize = t.type.caption, color = p.textDim, modifier = Modifier.padding(bottom = t.spacing.xs))
            }
        }
        Text(hint, fontSize = t.type.caption, color = p.textDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private data class QuickDestination(val label: String, val icon: ImageVector, val route: Route)

@Composable
private fun QuickEntryRow(destinations: List<QuickDestination>, onOpen: (Route) -> Unit) {
    val t = PtuTheme.tokens
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
        destinations.forEach { destination ->
            QuickEntry(destination.label, destination.icon, Modifier.weight(1f)) { onOpen(destination.route) }
        }
        repeat(3 - destinations.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun QuickEntry(label: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(
        modifier.heightIn(min = t.spacing.touch),
        onClick = onClick,
        padding = PaddingValues(horizontal = t.spacing.sm, vertical = t.spacing.md),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = p.accent, modifier = Modifier.size(t.spacing.xl))
            Spacer(Modifier.width(t.spacing.xs))
            Text(
                label,
                fontSize = t.type.caption,
                color = p.text,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
