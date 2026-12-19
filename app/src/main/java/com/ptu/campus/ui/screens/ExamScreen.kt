package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.EventSeat
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.Exam
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.InfoRow
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar
import com.ptu.campus.util.ExamImporter
import com.ptu.campus.util.TimeUtils
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

@Composable
fun ExamScreen(vm: AppViewModel, onBack: () -> Unit, onOpenChaoxing: () -> Unit = {}, onOpenJw: () -> Unit = {}) {
    val p = PtuTheme.palette
    val data = vm.data
    val today = LocalDate.now()
    var showAdd by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    val exams = data.exams.sortedBy { it.date + it.start }
    val upcoming = exams.count { (TimeUtils.examDateTime(it.date, it.start)?.isAfter(LocalDateTime.now()) ?: false) }
    val termLabel = remember(data.semesterStart) { termLabel(data.semesterStart) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("考试安排", onBack = onBack, actions = {
            IconButton(onClick = onOpenJw) {
                Icon(Icons.Outlined.Sync, contentDescription = "从教务系统同步课表与考试", tint = p.textDim)
            }
            IconButton(onClick = onOpenChaoxing) {
                Icon(Icons.Outlined.School, contentDescription = "从学习通同步考试", tint = p.textDim)
            }
            IconButton(onClick = {
                vm.rescheduleReminders()
                vm.note("已按当前考试重新排程提醒")
            }) {
                Icon(Icons.Outlined.Refresh, contentDescription = "重新排程提醒", tint = p.text)
            }
        })
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(12.dp), color = p.surface, border = androidx.compose.foundation.BorderStroke(1.dp, p.line)) {
                    Text(termLabel, fontSize = 12.sp, color = p.text, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                }
                Spacer(Modifier.weight(1f))
                Text("待考 $upcoming 场", fontSize = 12.sp, color = p.accent, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "考试时间、考场、座位以教务系统为准。右上角第一个图标用智慧莆院账号登录正方教务同步课表与考试，第二个图标从学习通同步；也可手动添加或粘贴 JSON / CSV 导入。开考前 1 小时自动提醒。",
                fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
            )

            Spacer(Modifier.height(10.dp))
            ExamMonthCalendar(exams, today, month, onMonthChange = { month = it }, p = p)

            Spacer(Modifier.height(12.dp))
            Text("考试安排（${exams.size} 场）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
            if (exams.isEmpty()) {
                PtuCard(Modifier.fillMaxWidth()) {
                    Text("还没有考试安排", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                    Spacer(Modifier.height(4.dp))
                    Text("点下方「导入考试」粘贴教务系统导出的考试数据，或「添加考试」手动录入。", fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                exams.forEach { e ->
                    val ended = !(TimeUtils.examDateTime(e.date, e.start)?.isAfter(LocalDateTime.now()) ?: false)
                    PtuCard(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(e.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.text, modifier = Modifier.weight(1f))
                            Text(
                                if (ended) "已结束" else TimeUtils.examCountdown(e.date, e.start),
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (ended) p.surfaceAlt else p.accentSoft).padding(horizontal = 10.dp, vertical = 4.dp),
                                fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (ended) p.textDim else p.accent,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        val date = TimeUtils.parseDate(e.date)
                        InfoRow(Icons.Outlined.AccessTime, buildString {
                            append(e.date)
                            if (date != null) append(" ${TimeUtils.dayPrefix(date)}")
                            append(" ${e.start}-${e.end}")
                        }, color = p.text)
                        Spacer(Modifier.height(5.dp))
                        InfoRow(Icons.Outlined.Place, "${e.room} · ${e.campus}", color = p.text)
                        Spacer(Modifier.height(5.dp))
                        InfoRow(Icons.Outlined.EventSeat, "座位 ${e.seat.ifEmpty { "待定" }}", color = p.text)
                        Spacer(Modifier.height(5.dp))
                        InfoRow(Icons.Outlined.TaskAlt, "方式：${e.method}", color = p.text)
                        Spacer(Modifier.height(5.dp))
                        InfoRow(Icons.Outlined.Person, "教师：${e.teacher.ifEmpty { "待定" }}", color = p.text)
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Text("移除", fontSize = 11.sp, color = p.textDim,
                                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { vm.setExams(vm.data.exams.filterNot { it.id == e.id }) }.padding(6.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { showImport = true },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("导入考试", fontSize = 13.sp) }
                Button(
                    onClick = { showAdd = true },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                ) { Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("添加考试", fontSize = 13.sp) }
            }
        }
    }

    if (showAdd) AddExamDialog(vm) { showAdd = false }
    if (showImport) ImportExamDialog(vm) { showImport = false }
}

/** 由学期第 1 周周一推出「学年 + 学期」：8 月及以后算秋季学期（第1学期），2-7 月算春季学期（第2学期）。 */
private fun termLabel(semesterStart: String): String {
    val d = TimeUtils.parseDate(semesterStart) ?: return "当前学期"
    val year = if (d.monthValue >= 8) d.year else d.year - 1
    val term = if (d.monthValue in 2..7) "第2学期" else "第1学期"
    return "$year-${year + 1} 学年 $term"
}

@Composable
private fun ExamMonthCalendar(
    exams: List<Exam>,
    today: LocalDate,
    month: YearMonth,
    onMonthChange: (YearMonth) -> Unit,
    p: com.ptu.campus.ui.PtuPalette,
) {
    val first = month.atDay(1)
    val offset = first.dayOfWeek.value - 1
    val days = month.lengthOfMonth()
    val cells = ((offset + days + 6) / 7) * 7
    val examDates = remember(exams) {
        exams.mapNotNull { e -> TimeUtils.parseDate(e.date)?.let { it to e } }.groupBy({ it.first }, { it.second })
    }
    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${month.year}年${month.monthValue}月 · 考试日历", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.weight(1f))
            if (month != YearMonth.from(today)) {
                Text("本月", fontSize = 11.sp, color = p.accent, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onMonthChange(YearMonth.from(today)) }.padding(horizontal = 6.dp, vertical = 4.dp))
            }
            Text("‹", fontSize = 20.sp, color = p.text, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onMonthChange(month.minusMonths(1)) }.padding(horizontal = 8.dp, vertical = 2.dp))
            Text("›", fontSize = 20.sp, color = p.text, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onMonthChange(month.plusMonths(1)) }.padding(horizontal = 8.dp, vertical = 2.dp))
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth()) {
            TimeUtils.WEEKDAY_CN.forEach { Text(it, modifier = Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 11.sp, color = p.textDim) }
        }
        Spacer(Modifier.height(4.dp))
        for (row in 0 until cells / 7) {
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                for (col in 0 until 7) {
                    val idx = row * 7 + col
                    val dayNum = idx - offset + 1
                    Box(Modifier.weight(1f).height(40.dp), contentAlignment = Alignment.Center) {
                        if (dayNum in 1..days) {
                            val date = month.atDay(dayNum)
                            val dayExams = examDates[date].orEmpty()
                            val hasExam = dayExams.isNotEmpty()
                            val isToday = date == today
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (hasExam) p.accent else if (isToday) p.accentSoft else Color.Transparent),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        dayNum.toString(), fontSize = 12.sp,
                                        color = if (hasExam) p.onAccent else if (isToday) p.accent else p.text,
                                        fontWeight = if (hasExam || isToday) FontWeight.Bold else FontWeight.Normal,
                                    )
                                    if (hasExam) {
                                        Text(
                                            if (dayExams.size > 1) "${dayExams.size}场" else "考",
                                            fontSize = 7.sp, color = p.onAccent, lineHeight = 8.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val thisMonth = exams.filter { it.date.startsWith(month.toString()) }
        if (thisMonth.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            thisMonth.forEach { e ->
                Text("· ${e.date} ${e.start} ${e.name} @ ${e.room}", fontSize = 11.sp, color = p.textDim, modifier = Modifier.padding(vertical = 1.dp))
            }
        }
    }
}

@Composable
private fun ImportExamDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val p = PtuTheme.palette
    var text by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<List<Exam>>(emptyList()) }
    var parseErrors by remember { mutableStateOf<List<String>>(emptyList()) }
    var err by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text("导入考试", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = p.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "支持 JSON 数组或 CSV/TSV（首行表头）。CSV 示例：\n科目,日期,开始,结束,考场,座位,考核方式,教师,校区\n高等数学,2026-12-28,09:00,11:00,东1-101,12,闭卷,张三,紫霄校区",
                    fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; preview = emptyList(); parseErrors = emptyList(); err = "" },
                    label = { Text("粘贴考试数据", fontSize = 12.sp) },
                    placeholder = { Text("[{\"name\":\"高等数学\",\"date\":\"2026-12-28\",\"start\":\"09:00\",\"end\":\"11:00\",\"room\":\"东1-101\"}]", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 220.dp),
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        val r = ExamImporter.parse(text, vm.data.campus)
                        preview = r.exams
                        parseErrors = r.errors
                        err = if (r.exams.isEmpty() && r.errors.isEmpty()) "没有解析到考试" else ""
                    }) { Text("解析预览", color = p.accent, fontSize = 12.sp) }
                    if (preview.isNotEmpty()) Text("解析到 ${preview.size} 场", fontSize = 12.sp, color = p.green)
                }
                preview.take(4).forEach { e ->
                    Text("· ${e.date} ${e.start}-${e.end} ${e.name} @ ${e.room}", fontSize = 11.sp, color = p.text, modifier = Modifier.padding(vertical = 1.dp))
                }
                if (preview.size > 4) Text("… 其余 ${preview.size - 4} 场", fontSize = 11.sp, color = p.textDim)
                parseErrors.take(3).forEach { Text("! $it", fontSize = 11.sp, color = p.danger, lineHeight = 15.sp) }
                if (parseErrors.size > 3) Text("… 其余 ${parseErrors.size - 3} 条错误", fontSize = 11.sp, color = p.danger)
                if (err.isNotEmpty()) { Spacer(Modifier.height(4.dp)); Text(err, fontSize = 12.sp, color = p.danger) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (preview.isEmpty()) { err = "先粘贴数据并点「解析预览」"; return@TextButton }
                val existing = vm.data.exams.map { it.name + "|" + it.date + "|" + it.start }.toHashSet()
                val added = preview.filterNot { existing.contains(it.name + "|" + it.date + "|" + it.start) }
                vm.setExams(vm.data.exams + added.mapIndexed { i, e -> e.copy(id = "im" + System.currentTimeMillis() + "_" + i) })
                vm.note("已导入 ${added.size} 场考试" + if (added.size < preview.size) "（跳过 ${preview.size - added.size} 场重复）" else "")
                onDismiss()
            }) { Text("导入并合并", color = p.accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", color = p.textDim) } },
    )
}

@Composable
private fun AddExamDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val p = PtuTheme.palette
    var name by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(LocalDate.now().plusDays(10).toString()) }
    var start by remember { mutableStateOf("09:00") }
    var end by remember { mutableStateOf("11:00") }
    var room by remember { mutableStateOf("") }
    var seat by remember { mutableStateOf("") }
    var method by remember { mutableStateOf("闭卷") }
    var teacher by remember { mutableStateOf("") }
    var campus by remember { mutableStateOf(vm.data.campus.ifBlank { "紫霄校区" }) }
    var err by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text("添加考试", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = p.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("考试科目") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Row {
                    OutlinedTextField(value = date, onValueChange = { date = it }, label = { Text("日期 yyyy-MM-dd") }, singleLine = true, modifier = Modifier.weight(1.2f))
                    Spacer(Modifier.width(6.dp))
                    OutlinedTextField(value = start, onValueChange = { start = it }, label = { Text("开始 HH:mm") }, singleLine = true, modifier = Modifier.weight(0.9f))
                }
                Spacer(Modifier.height(6.dp))
                Row {
                    OutlinedTextField(value = end, onValueChange = { end = it }, label = { Text("结束 HH:mm") }, singleLine = true, modifier = Modifier.weight(0.9f))
                    Spacer(Modifier.width(6.dp))
                    OutlinedTextField(value = seat, onValueChange = { seat = it }, label = { Text("座位号") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = room, onValueChange = { room = it }, label = { Text("考场（楼栋+教室）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Row {
                    OutlinedTextField(value = method, onValueChange = { method = it }, label = { Text("考核方式") }, singleLine = true, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp))
                    OutlinedTextField(value = teacher, onValueChange = { teacher = it }, label = { Text("监考/教师") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = campus, onValueChange = { campus = it }, label = { Text("校区") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (err.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Text(err, fontSize = 12.sp, color = p.danger) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val d = TimeUtils.parseDate(date)
                val dt = TimeUtils.examDateTime(date, start)
                val endDt = TimeUtils.examDateTime(date, end)
                when {
                    name.isBlank() || room.isBlank() -> err = "请填写科目和考场"
                    d == null || dt == null -> err = "日期/时间格式：yyyy-MM-dd 与 HH:mm"
                    endDt == null -> err = "结束时间格式：HH:mm"
                    !endDt.isAfter(dt) -> err = "结束时间需晚于开始时间"
                    else -> {
                        vm.setExams(vm.data.exams + Exam(
                            id = "x" + System.currentTimeMillis(), name = name.trim(), date = date.trim(),
                            start = start.trim(), end = end.trim(), room = room.trim(), seat = seat.trim(),
                            method = method.trim().ifEmpty { "闭卷" }, teacher = teacher.trim(), campus = campus.trim().ifEmpty { "紫霄校区" },
                            source = "手动",
                        ))
                        vm.note("已添加考试「${name.trim()}」")
                        onDismiss()
                    }
                }
            }) { Text("保存", color = p.accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", color = p.textDim) } },
    )
}
