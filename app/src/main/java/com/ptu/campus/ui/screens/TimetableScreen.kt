package com.ptu.campus.ui.screens

import androidx.compose.material3.Button
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Source
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.Course
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.InfoRow
import com.ptu.campus.ui.PillChip
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.UserAvatar
import com.ptu.campus.ui.courseColors
import com.ptu.campus.util.TimeUtils
import java.time.LocalDate

private val ROW_H = 56.dp
private val TIME_COL = 40.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimetableScreen(vm: AppViewModel, onOpen: (Route) -> Unit, onSelectTab: (Int) -> Unit = {}) {
    val p = PtuTheme.palette
    val data = vm.data
    val today = LocalDate.now()
    val currentWeek = TimeUtils.currentWeek(data)
    var week by androidx.compose.runtime.saveable.rememberSaveable(data.semesterStart, data.totalWeeks) { mutableStateOf(currentWeek) }
    var showSheet by remember { mutableStateOf(false) }
    var showWeekMenu by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Course?>(null) }
    val sheetState = rememberModalBottomSheetState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(bottom = 16.dp)
    ) {
        // ---- header ----
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 与首页同一个 UserAvatar：头像 / 昵称变更后这里同步联动（点击跳「我的」换头像）。
            UserAvatar(
                name = data.nickname,
                avatarUri = data.avatarUri,
                size = 42.dp,
                shape = RoundedCornerShape(13.dp),
                ring = false,
                onClick = { onSelectTab(5) },
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("课程", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = p.text)
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(p.accent))
                    Spacer(Modifier.width(5.dp))
                    Text("${today.monthValue}月${today.dayOfMonth}日 ${TimeUtils.dayPrefix(today)} · ${data.campus}", fontSize = 12.sp, color = p.textDim)
                }
            }
            IconButton(onClick = { vm.setTheme(if (p.dark) "light" else "dark") }) {
                Icon(
                    if (p.dark) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                    contentDescription = "深浅主题切换",
                    tint = p.text,
                )
            }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(p.accent)
                    .clickable { showSheet = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "添加课程", tint = p.onAccent)
            }
        }

        // ---- week bar ----
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PillChip("本周", week == currentWeek, onClick = { week = currentWeek })
            Spacer(Modifier.width(8.dp))
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Text(
                    "‹", fontSize = 22.sp,
                    color = if (week > 1) p.text else p.textDim.copy(alpha = 0.35f),
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = week > 1) { week -= 1 }.padding(horizontal = 16.dp, vertical = 7.dp),
                )
                Box(contentAlignment = Alignment.Center) {
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showWeekMenu = true }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("第${week}周", fontSize = 16.sp, color = p.text, fontWeight = FontWeight.Medium)
                        Text(
                            if (week % 2 == 1) "单周" else "双周",
                            fontSize = 10.sp,
                            color = p.accent,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    DropdownMenu(
                        expanded = showWeekMenu,
                        onDismissRequest = { showWeekMenu = false },
                        modifier = Modifier.height(320.dp),
                    ) {
                        (1..data.totalWeeks).forEach { w ->
                            DropdownMenuItem(
                                text = { Text("第${w}周" + if (w == currentWeek) "（本周）" else "", fontSize = 13.sp) },
                                onClick = { week = w; showWeekMenu = false },
                            )
                        }
                    }
                }
                Text(
                    "›", fontSize = 22.sp,
                    color = if (week < data.totalWeeks) p.text else p.textDim.copy(alpha = 0.35f),
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = week < data.totalWeeks) { week += 1 }.padding(horizontal = 16.dp, vertical = 7.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                onClick = { onOpen(Route.Calendar) },
                shape = RoundedCornerShape(12.dp),
                color = p.surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, p.line),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.CalendarMonth, contentDescription = null, tint = p.accent, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("校历", fontSize = 12.sp, color = p.text)
                }
            }
        }

        if (data.courses.isEmpty()) {
            com.ptu.campus.ui.PtuCard(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("尚未导入课表", color = p.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(18.dp))
                Button(onClick = { onOpen(Route.Jw) }, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                    Text("从教务系统同步")
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(onClick = { onOpen(Route.Import) }) { Text("从文件导入") }
                    TextButton(onClick = { showAdd = true }) { Text("手动添加") }
                }
            }
        } else {
            TimetableGrid(data = data, week = week, today = today, dark = p.dark, onCourseClick = { detail = it })
        }
    }

    if (showSheet) {
        ModalBottomSheet(onDismissRequest = { showSheet = false }, sheetState = sheetState, containerColor = p.surface.copy(alpha = 1f)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 30.dp)) {
                Text("课表", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = p.text)
                Spacer(Modifier.height(4.dp))
                Spacer(Modifier.height(10.dp))
                SheetRow(Icons.Outlined.School, "登录正方教务 · 自动同步", "智慧莆院账号一键拉取课表、考试、实践课") {
                    showSheet = false; onOpen(Route.Jw)
                }
                SheetRow(Icons.Outlined.Edit, "手动添加课程", "填课程名、周几、节次、周次") {
                    showSheet = false; showAdd = true
                }
                SheetRow(Icons.Outlined.CloudDownload, "导入课表（正方教务 / 学习通）", "粘贴 JSON / CSV、文件、或接口地址") {
                    showSheet = false; onOpen(Route.Import)
                }
                SheetRow(Icons.Outlined.CalendarMonth, "校历 · 学期周次一目了然", "第 ${currentWeek} 周 · 共 ${data.totalWeeks} 周") {
                    showSheet = false; onOpen(Route.Calendar)
                }
            }
        }
    }

    detail?.let { c ->
        CourseDetailDialog(
            c = c,
            onDismiss = { detail = null },
            onDelete = {
                vm.removeCourse(c.id)
                detail = null
            },
        )
    }

    if (showAdd) {
        AddCourseDialog(
            existing = data.courses,
            onDismiss = { showAdd = false },
            onSave = { c ->
                vm.addCourse(c)
                showAdd = false
                vm.note("已添加「${c.name}」")
            },
        )
    }
}

private fun parityMatches(parity: String, week: Int): Boolean = when (parity) {
    "ODD" -> week % 2 == 1
    "EVEN" -> week % 2 == 0
    else -> true
}

@Composable
private fun SheetRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, onClick: () -> Unit) {
    val p = PtuTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(p.accentSoft),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, tint = p.accent, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text)
            Text(sub, fontSize = 11.sp, color = p.textDim)
        }
        Text("›", fontSize = 20.sp, color = p.textDim)
    }
}

@Composable
private fun TimetableGrid(
    data: com.ptu.campus.data.AppData,
    week: Int,
    today: LocalDate,
    dark: Boolean,
    onCourseClick: (Course) -> Unit,
) {
    val p = PtuTheme.palette
    val monday = TimeUtils.mondayOfWeek(data, week)
    // 一周的课程按星期分桶一次，避免每格 7×N 的重复过滤。
    val byDay = remember(data.courses, week) {
        Array(7) { d ->
            data.courses.filter { it.weekday == d + 1 && it.activeInWeek(week) }.sortedBy { it.startPeriod }
        }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
        // weekday header
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
            Spacer(Modifier.width(TIME_COL))
            for (d in 0 until 7) {
                val date = monday.plusDays(d.toLong())
                val isToday = date == today
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(TimeUtils.WEEKDAY_CN[d], fontSize = 11.sp, color = if (isToday) p.accent else p.textDim, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(if (p.styleId == "dusk") CircleShape else RoundedCornerShape(p.cardRadius * 0.4f))
                            .background(if (isToday) p.accent else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            date.dayOfMonth.toString(),
                            fontSize = 12.sp,
                            color = if (isToday) p.onAccent else p.text,
                            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
        }

        // body
        Row(Modifier.fillMaxWidth().height(ROW_H * 10)) {
            // time column
            Column(Modifier.width(TIME_COL)) {
                for (i in 1..10) {
                    Column(
                        modifier = Modifier.height(ROW_H).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("$i", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                        Text(TimeUtils.PERIOD_TIMES[i - 1].first, fontSize = 10.sp, color = p.textDim)
                        Text(TimeUtils.PERIOD_TIMES[i - 1].second, fontSize = 10.sp, color = p.textDim)
                    }
                }
            }
            // day columns
            for (d in 0 until 7) {
                val weekend = d >= 5
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = 1.5.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (monday.plusDays(d.toLong()) == today) p.accentSoft else if (weekend) p.surfaceAlt.copy(alpha = 0.5f) else p.surface.copy(alpha = 0.55f))
                ) {
                    // hour separators
                    Column(Modifier.fillMaxSize()) {
                        for (i in 1..10) {
                            Box(Modifier.fillMaxWidth().height(ROW_H)) {
                                Box(Modifier.fillMaxWidth().height(1.dp).background(p.line.copy(alpha = 0.5f)))
                            }
                        }
                    }
                    val dayCourses = byDay[d]
                    dayCourses.forEach { c ->
                        val (bg, fg) = courseColors(c.colorIndex, dark)
                        val top = ROW_H * (c.startPeriod - 1).coerceIn(0, 9)
                        val span = (c.endPeriod - c.startPeriod + 1).coerceAtLeast(1)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .offset(y = top + 1.dp)
                                .height((ROW_H * span) - 3.dp)
                                .clip(RoundedCornerShape(p.cardRadius * 0.42f))
                                .background(bg)
                                .clickable { onCourseClick(c) }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        ) {
                            Column(Modifier.fillMaxSize()) {
                                Text(
                                    c.name,
                                    fontSize = 10.sp,
                                    lineHeight = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = fg,
                                    maxLines = if (span >= 2) 4 else 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.weight(1f))
                                if (span >= 2) {
                                    Text(
                                        "@${c.room}",
                                        fontSize = 10.sp,
                                        lineHeight = 10.sp,
                                        color = fg.copy(alpha = 0.82f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CourseDetailDialog(c: Course, onDismiss: () -> Unit, onDelete: () -> Unit) {
    val p = PtuTheme.palette
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text(c.name, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = p.text) },
        text = {
            Column {
                InfoRow(Icons.Outlined.Schedule, "周${TimeUtils.WEEKDAY_CN[c.weekday - 1]} 第${c.startPeriod}-${c.endPeriod}节 · ${TimeUtils.courseTimeLabel(c)}")
                Spacer(Modifier.height(6.dp))
                InfoRow(Icons.Outlined.LocationOn, c.room.ifEmpty { "未填写地点" })
                Spacer(Modifier.height(6.dp))
                InfoRow(Icons.Outlined.Person, c.teacher.ifEmpty { "未填写教师" })
                Spacer(Modifier.height(6.dp))
                InfoRow(Icons.Outlined.DateRange, "第${c.weekStart}-${c.weekEnd}周 · ${c.parityLabel()}")
                Spacer(Modifier.height(6.dp))
                InfoRow(Icons.Outlined.Source, "来源：${c.source}")
            }
        },
        confirmButton = {
            TextButton(onClick = onDelete) { Text("删除", color = p.danger) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭", color = p.accent) }
        },
    )
}

@Composable
private fun AddCourseDialog(existing: List<Course>, onDismiss: () -> Unit, onSave: (Course) -> Unit) {
    val p = PtuTheme.palette
    var name by remember { mutableStateOf("") }
    var room by remember { mutableStateOf("") }
    var teacher by remember { mutableStateOf("") }
    var weekday by remember { mutableStateOf(1) }
    var start by remember { mutableStateOf("1") }
    var end by remember { mutableStateOf("2") }
    var weekStart by remember { mutableStateOf("1") }
    var weekEnd by remember { mutableStateOf("16") }
    var parity by remember { mutableStateOf("ALL") }
    var err by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text("添加课程", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = p.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("课程名") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Row {
                    OutlinedTextField(value = room, onValueChange = { room = it }, label = { Text("地点") }, singleLine = true, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(value = teacher, onValueChange = { teacher = it }, label = { Text("教师") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Text("周几", fontSize = 12.sp, color = p.textDim)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (1..7).forEach { d ->
                        val sel = weekday == d
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) p.accent else p.chipBg)
                                .clickable { weekday = d }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) { Text(TimeUtils.WEEKDAY_CN[d - 1], fontSize = 12.sp, color = if (sel) p.onAccent else p.chipText, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row {
                    OutlinedTextField(value = start, onValueChange = { start = it.filter(Char::isDigit).take(2) }, label = { Text("开始节") }, singleLine = true, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(value = end, onValueChange = { end = it.filter(Char::isDigit).take(2) }, label = { Text("结束节") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Row {
                    OutlinedTextField(value = weekStart, onValueChange = { weekStart = it.filter(Char::isDigit).take(2) }, label = { Text("起始周") }, singleLine = true, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(value = weekEnd, onValueChange = { weekEnd = it.filter(Char::isDigit).take(2) }, label = { Text("结束周") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PillChip("每周", parity == "ALL", onClick = { parity = "ALL" })
                    PillChip("单周", parity == "ODD", onClick = { parity = "ODD" })
                    PillChip("双周", parity == "EVEN", onClick = { parity = "EVEN" })
                }
                if (err.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(err, fontSize = 12.sp, color = p.danger)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val s = start.toIntOrNull() ?: 0
                val e = end.toIntOrNull() ?: 0
                val ws = weekStart.toIntOrNull() ?: 1
                val we = weekEnd.toIntOrNull() ?: 16
                when {
                    name.isBlank() -> err = "请填写课程名"
                    s !in 1..10 || e !in 1..10 || e < s -> err = "节次需在 1-10 之间，且结束节不早于开始节"
                    ws !in 1..30 || we !in 1..30 || we < ws -> err = "周次范围不正确"
                    else -> {
                        val conflict = existing.firstOrNull { c ->
                            c.weekday == weekday && c.startPeriod <= e && c.endPeriod >= s &&
                                (ws..we).any { w -> parityMatches(parity, w) && c.activeInWeek(w) }
                        }
                        if (conflict != null) {
                            err = "与「${conflict.name}」时间冲突（周${TimeUtils.WEEKDAY_CN[conflict.weekday - 1]} 第${conflict.startPeriod}-${conflict.endPeriod}节，第${conflict.weekStart}-${conflict.weekEnd}周 ${conflict.parityLabel()}）"
                        } else {
                            onSave(
                                Course(
                                    id = "", name = name.trim(), teacher = teacher.trim(), room = room.trim(),
                                    weekday = weekday, startPeriod = s, endPeriod = e, weekStart = ws, weekEnd = we,
                                    parity = parity, source = "手动添加", colorIndex = (name.hashCode() and 0x7fffffff) % 10,
                                )
                            )
                        }
                    }
                }
            }) { Text("保存", color = p.accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", color = p.textDim) } },
    )
}

// keep Icons.Outlined.School referenced for sheet ordering consistency
@Suppress("unused")
private val unusedSchool = Icons.Outlined.School
