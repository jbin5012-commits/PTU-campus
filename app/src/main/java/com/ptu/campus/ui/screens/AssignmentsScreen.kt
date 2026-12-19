package com.ptu.campus.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.ptu.campus.data.Assignment
import com.ptu.campus.reminder.ReminderScheduler
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.DemoNote
import com.ptu.campus.ui.EmptyHint
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Segmented
import com.ptu.campus.ui.TopBar
import com.ptu.campus.util.TimeUtils
import com.ptu.campus.util.TodoAggregator
import com.ptu.campus.util.groupAssignments
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@Composable
fun AssignmentsScreen(vm: AppViewModel, onBack: () -> Unit, onSync: () -> Unit = {}) {
    val p = PtuTheme.palette
    val ctx = LocalContext.current
    val data = vm.data
    var tab by remember { mutableStateOf(0) }
    val expanded = remember { mutableStateListOf<String>() }
    var showAdd by remember { mutableStateOf(false) }
    var hasNotif by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasNotif = granted
        if (granted) {
            ReminderScheduler.rescheduleAll(ctx)
            vm.note("已开启作业截止提醒")
        } else {
            vm.note("未授予通知权限，提醒不会弹出")
        }
    }

    val groups = groupAssignments(data.assignments)
    val pendingTotal = data.assignments.count { !it.submitted }
    val shown = groups.filter { if (tab == 0) it.pending.isNotEmpty() else it.all.isNotEmpty() }
    val allExpanded = expanded.size >= shown.size && shown.isNotEmpty()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("全部作业", onBack = onBack, actions = {
            Text("未交 $pendingTotal 项", fontSize = 12.sp, color = p.danger, modifier = Modifier.padding(end = 12.dp))
        })
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Segmented(
                    options = listOf("未交 ($pendingTotal)", "全部 (${data.assignments.size})"),
                    selected = tab,
                    onSelect = { tab = it },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (allExpanded) "全部收起" else "全部展开",
                    fontSize = 12.sp,
                    color = p.accent,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            if (allExpanded) expanded.clear() else {
                                expanded.clear()
                                shown.forEach { expanded.add(it.subject) }
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            if (!data.chaoxingLoggedIn) {
                PtuCard(Modifier.fillMaxWidth().clickable(onClick = onSync)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = p.accent, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("学习通账号同步作业", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                            Text("账号密码直连同步；学校开验证码时用网页模式登录，再回账号页同步", fontSize = 11.sp, color = p.textDim)
                        }
                        Text("去登录", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.accent)
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (data.cxLastSync > 0L) "学习通已登录 · 手机接口同步" else "学习通已登录 · 尚未同步",
                        fontSize = 12.sp, color = p.green, modifier = Modifier.weight(1f),
                    )
                    Text(
                        "重新同步",
                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.accent,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onSync).padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            PtuCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = p.accent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("截止前 1 小时提醒", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                        Text(
                            if (hasNotif) "本机通知已就绪 · 最近 ${TimeUtils.pendingAssignments(data).size.coerceAtMost(3)} 项" else "需要通知权限",
                            fontSize = 11.sp, color = p.textDim,
                        )
                    }
                    TextButton(onClick = {
                        if (hasNotif) {
                            ReminderScheduler.rescheduleAll(ctx)
                            vm.note("已重新排程提醒")
                        } else {
                            permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }) { Text(if (hasNotif) "重新排程" else "开启", color = p.accent) }
                }
            }

            Spacer(Modifier.height(10.dp))
            if (shown.isEmpty()) {
                EmptyHint(if (tab == 0) "没有未交作业" else "还没有作业记录")
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                shown.forEach { g ->
                    val isOpen = expanded.contains(g.subject)
                    val items = if (tab == 0) g.pending else g.all
                    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                if (isOpen) expanded.remove(g.subject) else expanded.add(g.subject)
                            }.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(g.subject, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.text)
                                Spacer(Modifier.height(3.dp))
                                val sources = g.all.map { TodoAggregator.normalizeSource(it.source) }.distinct().joinToString(" / ")
                                Text(
                                    "$sources · 共 ${g.all.size} 项 · " + (g.nearest?.let {
                                        "最近 ${TimeUtils.dueLabel(it).substringAfter(" ")} · ${TimeUtils.countdown(it)}"
                                    } ?: "无未交"),
                                    fontSize = 11.sp, color = p.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (g.pending.isNotEmpty()) {
                                Text(
                                    "${g.pending.size} 未交",
                                    modifier = Modifier.clip(RoundedCornerShape(50)).background(p.dangerSoft).padding(horizontal = 9.dp, vertical = 4.dp),
                                    fontSize = 11.sp, color = p.danger, fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Icon(if (isOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = p.textDim)
                        }
                        if (isOpen) {
                            Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                                items.forEach { a -> AssignmentRow(a, vm) }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { showAdd = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
            ) { Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("手动添加作业") }
        }
    }

    if (showAdd) {
        AddAssignmentDialog(vm) { showAdd = false }
    }
}

@Composable
private fun AssignmentRow(a: Assignment, vm: AppViewModel) {
    val p = PtuTheme.palette
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                a.title,
                fontSize = 13.sp,
                color = if (a.submitted) p.textDim else p.text,
                fontWeight = FontWeight.Medium,
                textDecoration = if (a.submitted) TextDecoration.LineThrough else TextDecoration.None,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "[${TodoAggregator.normalizeSource(a.source)}] ${TimeUtils.dueLabel(a.dueAt)} 截止 · " + (if (a.submitted) "已提交" else TimeUtils.countdown(a.dueAt)),
                fontSize = 11.sp,
                color = if (a.submitted) p.green else p.textDim,
            )
        }
        TextButton(onClick = { vm.toggleSubmitted(a.id) }) {
            Text(if (a.submitted) "撤销" else "标记已交", fontSize = 12.sp, color = if (a.submitted) p.textDim else p.accent)
        }
        if (a.submitted) {
            IconButton(onClick = { vm.removeAssignment(a.id) }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除", tint = p.textDim, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun AddAssignmentDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val p = PtuTheme.palette
    var subject by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var dueText by remember {
        mutableStateOf(LocalDateTime.now().plusDays(2).withHour(23).withMinute(59).withSecond(0).withNano(0)
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")))
    }
    var err by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text("添加作业", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = p.text) },
        text = {
            Column {
                OutlinedTextField(value = subject, onValueChange = { subject = it }, label = { Text("课程名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("作业标题") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = dueText, onValueChange = { dueText = it },
                    label = { Text("截止时间 yyyy-MM-dd HH:mm") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                if (err.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Text(err, fontSize = 12.sp, color = p.danger) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val due = runCatching { LocalDateTime.parse(dueText.trim(), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) }.getOrNull()
                when {
                    subject.isBlank() || title.isBlank() -> err = "请填写课程名和作业标题"
                    due == null -> err = "截止时间格式：yyyy-MM-dd HH:mm"
                    else -> {
                        vm.addAssignment(
                            Assignment(
                                id = "", subject = subject.trim(), title = title.trim(),
                                dueAt = due.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
                                source = "手动",
                            )
                        )
                        vm.rescheduleReminders()
                        onDismiss()
                    }
                }
            }) { Text("保存", color = p.accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", color = p.textDim) } },
    )
}
