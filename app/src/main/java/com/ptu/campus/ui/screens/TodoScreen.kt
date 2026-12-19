package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.PillChip
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.Segmented
import com.ptu.campus.ui.TopBar
import com.ptu.campus.util.TimeUtils
import com.ptu.campus.util.TodoAggregator
import com.ptu.campus.util.TodoBucket
import com.ptu.campus.util.TodoEntry
import com.ptu.campus.util.TodoKind
import com.ptu.campus.util.ExternalTodoImporter

/**
 * 统一待办中心：把学习通作业、教务/学习通/手动考试、以及导出导入的智慧树条目
 * 汇总到一条按截止时间排序的时间线。通知点击通过 focusId 定位到具体条目。
 */
@Composable
fun TodoScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    focusId: String = "",
    onOpenAssignments: () -> Unit = {},
    onOpenExams: () -> Unit = {},
    onOpenChaoxing: () -> Unit = {},
    onOpenImport: () -> Unit = {},
) {
    val p = PtuTheme.palette
    val data = vm.data
    val now = remember(data.assignments, data.exams) { System.currentTimeMillis() }
    val all = remember(data.assignments, data.exams, now) {
        TodoAggregator.entries(data, now, includeDone = true)
    }
    var platform by remember { mutableStateOf(TodoAggregator.ALL) }
    var mode by remember { mutableStateOf(0) }
    var showImport by remember { mutableStateOf(false) }
    val platforms = remember(all) { TodoAggregator.platforms(all) }
    val visible = TodoAggregator.filter(all, platform)
    val groups = if (mode == 0) TodoAggregator.sections(visible, now) else TodoAggregator.byCourse(visible)
    val urgent = TodoAggregator.urgentCount(visible, now)
    val focusEntry = all.firstOrNull { it.id == focusId || it.key == focusId }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("待办", onBack = onBack, actions = {
            IconButton(onClick = { showImport = true }) {
                Icon(Icons.Outlined.FileDownload, contentDescription = "导入其他平台待办", tint = p.text)
            }
            IconButton(onClick = onOpenChaoxing) {
                Icon(Icons.Outlined.School, contentDescription = "学习通同步", tint = p.textDim)
            }
            IconButton(onClick = onOpenImport) {
                Icon(Icons.Outlined.EventNote, contentDescription = "导入课表/考试", tint = p.textDim)
            }
        })
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("统一待办", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = p.text)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "作业与考试按截止时间合并排序；平台标签可筛选。学习通为账号同步，智慧树为导出内容导入。",
                        fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("$urgent", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = if (urgent > 0) p.danger else p.accent)
                    Text("3 天内/逾期", fontSize = 10.sp, color = p.textDim)
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                platforms.forEach { name ->
                    PillChip(name, platform == name, onClick = { platform = name })
                }
            }
            Spacer(Modifier.height(10.dp))
            Segmented(listOf("按截止时间", "按课程"), mode, { mode = it })

            if (focusEntry != null) {
                Spacer(Modifier.height(10.dp))
                PtuCard(Modifier.fillMaxWidth(), color = p.accentSoft) {
                    Text("已从提醒定位", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = p.accent)
                    Spacer(Modifier.height(3.dp))
                    Text(focusEntry.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.text)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (focusEntry.kind == TodoKind.EXAM) "开考 ${TimeUtils.dueLabel(focusEntry.dueAt)}" else "截止 ${TimeUtils.dueLabel(focusEntry.dueAt)}",
                        fontSize = 12.sp, color = p.textDim,
                    )
                }
            }

            if (visible.isEmpty()) {
                Spacer(Modifier.height(12.dp))
                PtuCard(Modifier.fillMaxWidth()) {
                    Text("当前筛选下没有待办", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "先在「学习通」同步作业，或点右上角下载图标导入智慧树/其他平台的导出内容。",
                        fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onOpenChaoxing) { Text("打开学习通", color = p.accent) }
                        TextButton(onClick = { showImport = true }) { Text("导入待办", color = p.accent) }
                    }
                }
            }

            groups.forEach { g ->
                if (g.bucket == TodoBucket.SOON || g.bucket == TodoBucket.OVERDUE) {
                    SectionLabel("${g.title} · ${g.entries.size}", Modifier.padding(top = 14.dp, bottom = 6.dp))
                } else {
                    SectionLabel("${g.title} · ${g.entries.size}", Modifier.padding(top = 14.dp, bottom = 6.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    g.entries.forEach { e ->
                        TodoCard(
                            e = e,
                            now = now,
                            highlighted = focusId.isNotBlank() && (e.id == focusId || e.key == focusId),
                            onToggle = { vm.toggleSubmitted(e.id) },
                            onClick = { if (e.kind == TodoKind.EXAM) onOpenExams() else onOpenAssignments() },
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                "说明：学习通作业来自本人账号同步；教务考试来自正方教务；智慧树与实验平台没有公开稳定的接口，采用导出 JSON/CSV 粘贴导入，不在后台伪造登录或抓取私有协议。",
                fontSize = 11.sp, color = p.textDim, lineHeight = 17.sp,
            )
        }
    }

    if (showImport) ExternalTodoDialog(vm) { showImport = false }
}

@Composable
private fun TodoCard(
    e: TodoEntry,
    now: Long,
    highlighted: Boolean,
    onToggle: () -> Unit,
    onClick: () -> Unit,
) {
    val p = PtuTheme.palette
    val bucket = TodoAggregator.bucket(e, now)
    val accent = when (bucket) {
        TodoBucket.OVERDUE -> p.danger
        TodoBucket.SOON -> p.accent
        TodoBucket.DONE -> p.textDim
        TodoBucket.LATER -> p.textDim
    }
    PtuCard(
        Modifier.fillMaxWidth(),
        onClick = onClick,
        color = if (highlighted) p.accentSoft else p.surface,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (e.kind == TodoKind.EXAM) Icons.Outlined.EventNote else Icons.Outlined.Assignment,
                contentDescription = null, tint = accent, modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.size(7.dp))
            Text(e.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(
                e.source,
                fontSize = 10.sp, color = p.accent,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(p.accentSoft).padding(horizontal = 7.dp, vertical = 3.dp),
            )
        }
        Spacer(Modifier.height(7.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val dueText = when {
                e.submitted -> "已完成"
                e.dueAt <= 0L -> "未标明截止"
                e.kind == TodoKind.EXAM -> "开考 ${TimeUtils.dueLabel(e.dueAt).substringAfter(" ")} · ${TimeUtils.countdown(e.dueAt)}"
                else -> "截止 ${TimeUtils.dueLabel(e.dueAt).substringAfter(" ")} · ${TimeUtils.countdown(e.dueAt)}"
            }
            Text(dueText, fontSize = 12.sp, color = accent, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            if (bucket == TodoBucket.OVERDUE) {
                Text("已逾期", fontSize = 10.sp, color = p.onAccent, modifier = Modifier.clip(RoundedCornerShape(50)).background(p.danger).padding(horizontal = 7.dp, vertical = 2.dp))
            }
        }
        if (e.course.isNotBlank() && e.course != e.title) {
            Spacer(Modifier.height(4.dp))
            Text(e.course, fontSize = 11.sp, color = p.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (e.kind == TodoKind.EXAM) {
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Place, contentDescription = null, tint = p.textDim, modifier = Modifier.size(13.dp))
                Spacer(Modifier.size(3.dp))
                Text(
                    buildString {
                        append(e.location.ifBlank { "考场待定" })
                        if (e.seat.isNotBlank()) append(" · 座位 ").append(e.seat)
                        if (e.method.isNotBlank()) append(" · ").append(e.method)
                    },
                    fontSize = 11.sp, color = p.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (e.kind == TodoKind.ASSIGNMENT) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onToggle).padding(vertical = 3.dp)) {
                Icon(
                    if (e.submitted) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    contentDescription = null, tint = if (e.submitted) p.accent else p.textDim, modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.size(4.dp))
                Text(if (e.submitted) "标记为未完成" else "标记完成", fontSize = 11.sp, color = if (e.submitted) p.accent else p.textDim)
            }
        }
    }
}

/**
 * 从其他平台（默认智慧树）粘贴导出内容。只解析用户主动提供的数据，不登录/抓取智慧树。
 */
@Composable
private fun ExternalTodoDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val p = PtuTheme.palette
    var text by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        shape = RoundedCornerShape(20.dp),
        title = { Text("导入智慧树待办", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = p.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "智慧树未提供公开接口，本功能读取你从网页/客户端复制或导出的 JSON / CSV，保存到本机并并入统一待办、参与截止提醒。重复导入会刷新同来源的导入条目。",
                    fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text, onValueChange = { text = it; status = "" },
                    placeholder = { Text("粘贴 JSON 或 CSV…", fontSize = 12.sp) },
                    minLines = 6, maxLines = 10, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val today = java.time.LocalDate.now()
                        text = ExternalTodoImporter.sample(today)
                        status = "已填入示例，可修改后再导入"
                    }) { Text("填入示例", fontSize = 12.sp) }
                    OutlinedButton(onClick = {
                        val r = ExternalTodoImporter.parse(text, TodoAggregator.SOURCE_ZHS)
                        status = if (r.total == 0) "未解析到待办：${r.errors.firstOrNull() ?: "请检查格式"}" else "将导入 ${r.assignments.size} 项作业、${r.exams.size} 场考试"
                    }) { Text("校验格式", fontSize = 12.sp) }
                }
                if (status.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(status, fontSize = 12.sp, color = p.accent)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "CSV：课程,标题,截止时间 如 数据科学,第3章作业,2026-12-22 23:59\n" +
                        "JSON 数组：[{\"subject\":\"数据科学\",\"title\":\"第3章作业\",\"due\":\"2026-12-22 23:59\"}]",
                    fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val r = ExternalTodoImporter.parse(text, TodoAggregator.SOURCE_ZHS)
                if (r.total == 0) {
                    status = "未解析到待办：${r.errors.firstOrNull() ?: "请检查格式"}"
                } else {
                    vm.importExternalTodos(r)
                    onDismiss()
                }
            }) { Text("导入", color = p.accent, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", color = p.textDim) } },
    )
}
