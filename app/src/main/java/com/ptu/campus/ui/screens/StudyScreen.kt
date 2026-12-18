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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.material.icons.outlined.ChevronRight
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.GlassCard
import com.ptu.campus.ui.GlassIconButton
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.util.TimeUtils
import com.ptu.campus.util.groupAssignments
import java.time.LocalDate

@Composable
fun StudyScreen(vm: AppViewModel, onOpen: (Route) -> Unit) {
    val p = PtuTheme.palette
    val data = vm.data
    val workMissing = data.assignments.isEmpty() && data.cxLastSync == 0L
    val examMissing = data.exams.isEmpty() && data.jwLastSync == 0L && data.cxLastSync == 0L
    val pending = TimeUtils.pendingAssignments(data)
    val groups = groupAssignments(data.assignments).filter { it.pending.isNotEmpty() }
    val upcoming = data.exams
        .filter { (TimeUtils.examDateTime(it.date, it.start)?.isAfter(java.time.LocalDateTime.now()) ?: false) }
        .sortedBy { it.date + it.start }
    val nextExam = upcoming.firstOrNull()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(bottom = 16.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("学习", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = p.text, modifier = Modifier.weight(1f))
            GlassIconButton(
                icon = Icons.Outlined.TaskAlt,
                contentDescription = "全部作业",
                onClick = { onOpen(Route.Assignments) },
                gradient = true,
                size = 40.dp,
            )
        }

        // ---- 摘要卡：未交作业 / 待考考试 ----
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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

        // ---- 未交作业（按课程分组）----
        SectionLabel("未交作业", Modifier.padding(horizontal = 20.dp).padding(top = 14.dp))
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (groups.isEmpty()) {
                PtuCard(Modifier.fillMaxWidth(), onClick = { onOpen(if (workMissing) Route.Chaoxing else Route.Assignments) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            when {
                                workMissing -> "同步学习通作业"
                                vm.data.assignments.isEmpty() -> "暂无作业记录"
                                else -> "暂无未交作业"
                            },
                            fontSize = 13.sp, color = p.textDim, modifier = Modifier.weight(1f),
                        )
                        Icon(Icons.Outlined.ChevronRight, null, tint = p.textDim, modifier = Modifier.size(16.dp))
                    }
                }
            }
            groups.take(3).forEach { g ->
                PtuCard(Modifier.fillMaxWidth(), onClick = { onOpen(Route.Assignments) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(g.subject, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                            Spacer(Modifier.height(3.dp))
                            Text(
                                "共 ${g.all.size} 项 · ${g.nearest?.let { "最近 ${TimeUtils.countdown(it)}" } ?: ""}",
                                fontSize = 11.sp, color = p.textDim,
                            )
                        }
                        Text(
                            "${g.pending.size} 未交",
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(p.dangerSoft)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            fontSize = 11.sp, color = p.danger, fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            if (groups.size > 3) {
                Text("还有 ${groups.size - 3} 门课程有未交作业 ›", fontSize = 12.sp, color = p.accent,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp).clickable { onOpen(Route.Assignments) })
            }
        }

        // ---- 考试安排 ----
        SectionLabel("考试安排", Modifier.padding(horizontal = 20.dp).padding(top = 12.dp))
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (upcoming.isEmpty()) {
                PtuCard(Modifier.fillMaxWidth(), onClick = { onOpen(Route.Exams) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (examMissing) "同步考试安排" else "暂无待考安排", fontSize = 13.sp, color = p.textDim, modifier = Modifier.weight(1f))
                        Icon(Icons.Outlined.ChevronRight, null, tint = p.textDim, modifier = Modifier.size(16.dp))
                    }
                }
            }
            upcoming.take(3).forEach { e ->
                PtuCard(Modifier.fillMaxWidth(), onClick = { onOpen(Route.Exams) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(p.accentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                (TimeUtils.parseDate(e.date)?.dayOfMonth ?: 0).toString(),
                                fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.accent,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text, maxLines = 1)
                            Text("${e.date} ${e.start}-${e.end} · ${e.room}", fontSize = 11.sp, color = p.textDim, maxLines = 1)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(TimeUtils.examCountdown(e.date, e.start), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.accent)
                            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = p.textDim, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                QuickEntry("全部作业", Icons.Outlined.Assignment, Modifier.weight(1f)) { onOpen(Route.Assignments) }
                QuickEntry("考试日历", Icons.Outlined.EventNote, Modifier.weight(1f)) { onOpen(Route.Exams) }
                QuickEntry("校历周次", Icons.Outlined.Schedule, Modifier.weight(1f)) { onOpen(Route.Calendar) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                QuickEntry("学习通", Icons.Outlined.School, Modifier.weight(1f)) { onOpen(Route.Chaoxing) }
                QuickEntry("教务系统", Icons.Outlined.School, Modifier.weight(1f)) { onOpen(Route.Jw) }
            }
        }
    }
}

/** 学习页顶部摘要玻璃卡：小标题 + 大数字 + 一行提示。 */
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
    GlassCard(modifier, onClick = onClick, padding = PaddingValues(14.dp, 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 13.sp, color = p.textDim, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Box(Modifier.size(8.dp).clip(CircleShape).background(accent.copy(alpha = 0.55f)))
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, color = accent)
            if (unit.isNotEmpty()) {
                Spacer(Modifier.width(4.dp))
                Text(unit, fontSize = 12.sp, color = p.textDim, modifier = Modifier.padding(bottom = 6.dp))
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(hint, fontSize = 11.sp, color = p.textDim, maxLines = 1)
    }
}

/** 学习页底部快捷入口：半透明胶囊底 + 主题色图标 + 文字。 */
@Composable
private fun QuickEntry(label: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = PtuTheme.palette
    GlassCard(
        modifier,
        onClick = onClick,
        padding = PaddingValues(vertical = 12.dp, horizontal = 8.dp),
        radius = 22.dp,
        color = if (p.dark) p.surfaceAlt.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.50f),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = p.accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, fontSize = 12.sp, color = p.text, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

@Suppress("unused")
private val todayRef: LocalDate = LocalDate.now()

@Suppress("unused")
private val unusedBrush: Brush = Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
