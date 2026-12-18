package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.ptu.campus.data.AppData
import com.ptu.campus.data.ClassroomData
import com.ptu.campus.net.JwParser
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.DemoNote
import com.ptu.campus.ui.PillChip
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar
import com.ptu.campus.util.TimeUtils
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
fun ClassroomScreen(vm: AppViewModel, onBack: () -> Unit, onLogin: () -> Unit = {}) {
    val p = PtuTheme.palette
    val data = vm.data
    if (!data.jwLoggedIn) {
        Column(Modifier.fillMaxSize()) {
            TopBar("空闲教室", onBack = onBack)
            Column(Modifier.padding(horizontal = 16.dp)) {
                PtuCard(Modifier.fillMaxWidth()) {
                    Text("登录教务系统后查询空教室", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.text)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "空教室占用数据在学校教务系统里，需要同学们先登录自己的教务账号才能获取。未登录前本页不显示任何教室数量。",
                        fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.accent)
                        .clickable(onClick = onLogin)
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("去登录教务系统", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.onAccent)
                }
            }
        }
        return
    }
    val today = LocalDate.now()
    val currentWeek = TimeUtils.currentWeek(data)
    val jw = vm.jw

    var campus by remember(data.campus) { mutableStateOf(data.campus.takeIf { it in ClassroomData.CAMPUSES } ?: ClassroomData.CAMPUS_ZIXIAO) }
    var week by remember(data.semesterStart) { mutableStateOf(currentWeek) }
    var weekday by remember { mutableStateOf(TimeUtils.weekdayIndex(today)) }
    var quick by remember { mutableStateOf("当前大节") }
    var periods by remember(data.periodTimes) { mutableStateOf(currentPeriodSet(data)) }
    var buildingId by remember { mutableStateOf<String?>(null) }
    var category by remember { mutableStateOf("全部类别") }
    var expanded by remember { mutableStateOf<String?>(null) }
    var campusMenu by remember { mutableStateOf(false) }
    var weekMenu by remember { mutableStateOf(false) }
    var buildingMenu by remember { mutableStateOf(false) }
    var categoryMenu by remember { mutableStateOf(false) }

    // 教务实时查询：条件一变（或首次进入）就向教务系统要该时段的空闲教室；没有教务会话时才退回课表推算。
    LaunchedEffect(data.jwLoggedIn, campus, week, weekday, periods) {
        if (data.jwLoggedIn && periods.isNotEmpty()) {
            vm.jwQueryRooms(campus, week, weekday, periods)
        }
    }
    val live = data.jwLoggedIn && (jw.rooms.isNotEmpty() || jw.roomsLoading || jw.roomsLabel.startsWith("$campus · 第${week}周 周${TimeUtils.WEEKDAY_CN.getOrElse(weekday - 1) { "" }}"))

    val rows = remember(campus, buildingId, category, weekday, week, periods, data.classroomOverrides, data.courses, jw.rooms) {
        if (live) jw.rooms
        else ClassroomData.roomsFor(campus, buildingId, category, weekday, periods, week, data.classroomOverrides, data.courses)
    }
    val shown = remember(rows, buildingId, category) {
        rows.filter { r ->
            val bName: String
            val catName: String
            if (r is JwParser.JwRoomRow) { bName = r.building.ifBlank { "其他教学楼" }; catName = r.category }
            else { val info = r as ClassroomData.RoomInfo; bName = info.building; catName = info.category }
            (buildingId == null || bName == buildingId) && (category == "全部类别" || catName == category)
        }
    }
    val buildingNames: List<String> = remember(live, rows, campus) {
        if (live) rows.map { r -> if (r is JwParser.JwRoomRow) r.building.ifBlank { "其他教学楼" } else (r as ClassroomData.RoomInfo).building }.filter { it.isNotBlank() }.distinct().sorted()
        else ClassroomData.buildingsIn(campus).map { it.name }
    }
    val categories: List<String> = remember(live, rows) {
        if (live) listOf("全部类别") + rows.map { r -> if (r is JwParser.JwRoomRow) r.category else (r as ClassroomData.RoomInfo).category }.filter { it.isNotBlank() }.distinct().sorted()
        else ClassroomData.CATEGORIES
    }
    val grouped: Map<String, List<Any>> = remember(shown) {
        shown.groupBy { r -> if (r is JwParser.JwRoomRow) r.building.ifBlank { "其他教学楼" } else (r as ClassroomData.RoomInfo).building }
    }
    val withFree = grouped.size
    val monday = TimeUtils.mondayOfWeek(data, week)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("空闲教室", onBack = onBack, actions = {
            IconButton(onClick = {
                if (data.jwLoggedIn) vm.jwQueryRooms(campus, week, weekday, periods)
            }) {
                Icon(Icons.Outlined.Refresh, contentDescription = "刷新", tint = p.text)
            }
        })
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            val updatedAt = if (live) jw.roomsLabel else "课表推算 · 更新于 " + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
            Text(if (live) "教务实时查询 · $updatedAt" else "按已导入课表推算（$updatedAt）", fontSize = 11.sp, color = p.textDim, modifier = Modifier.padding(start = 4.dp))

            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("当前大节", "上午", "下午", "晚上", "全天").forEach { label ->
                    PillChip(label, quick == label, onClick = {
                        quick = label
                        periods = when (label) {
                            "上午" -> setOf(1, 2, 3, 4)
                            "下午" -> setOf(5, 6, 7, 8)
                            "晚上" -> setOf(9, 10)
                            "全天" -> (1..10).toSet()
                            else -> setOf(currentPeriod(data))
                        }
                    })
                }
            }

            Spacer(Modifier.height(10.dp))
            // campus + week selectors
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    Surface(
                        onClick = { campusMenu = true }, shape = RoundedCornerShape(12.dp), color = p.surface,
                        border = androidx.compose.foundation.BorderStroke(1.dp, p.line), modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("$campus ▾", fontSize = 13.sp, color = p.text, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
                    }
                    DropdownMenu(expanded = campusMenu, onDismissRequest = { campusMenu = false }) {
                        ClassroomData.CAMPUSES.forEach { c ->
                            DropdownMenuItem(text = { Text(c, fontSize = 13.sp) }, onClick = {
                                campus = c; buildingId = null; expanded = null; campusMenu = false
                            })
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    Surface(
                        onClick = { weekMenu = true }, shape = RoundedCornerShape(12.dp), color = p.surface,
                        border = androidx.compose.foundation.BorderStroke(1.dp, p.line), modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("第${week}周" + if (week == currentWeek) "（本周）" else "" + " ▾", fontSize = 13.sp, color = p.text, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
                    }
                    DropdownMenu(expanded = weekMenu, onDismissRequest = { weekMenu = false }) {
                        (1..data.totalWeeks).forEach { w ->
                            DropdownMenuItem(text = { Text("第${w}周" + if (w == currentWeek) "（本周）" else "", fontSize = 13.sp) }, onClick = { week = w; weekMenu = false })
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            // weekday row
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (d in 0 until 7) {
                    val sel = weekday == d + 1
                    val date = monday.plusDays(d.toLong())
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (sel) p.accent else p.surface)
                            .clickable { weekday = d + 1 }
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("周${TimeUtils.WEEKDAY_CN[d]}", fontSize = 11.sp, color = if (sel) p.onAccent else p.text, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                        Text("${date.monthValue}/${date.dayOfMonth}", fontSize = 9.sp, color = if (sel) p.onAccent.copy(alpha = 0.8f) else p.textDim)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            // period selection
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (rowStart in listOf(1, 6)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (period in rowStart until rowStart + 5) {
                            val sel = periods.contains(period)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (sel) p.accent else p.surface)
                                    .border(1.dp, if (sel) p.accent else p.line, RoundedCornerShape(12.dp))
                                    .clickable {
                                        quick = ""
                                        periods = if (sel) periods - period else periods + period
                                        if (periods.isEmpty()) periods = setOf(period)
                                    }
                                    .padding(vertical = 7.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("第$period", fontSize = 12.sp, color = if (sel) p.onAccent else p.text, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal)
                                Text(TimeUtils.periodTable(data).getOrNull(period - 1)?.first.orEmpty(), fontSize = 8.sp, color = if (sel) p.onAccent.copy(alpha = 0.8f) else p.textDim)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            PtuCard(Modifier.fillMaxWidth()) {
                Text(
                    when {
                        jw.roomsLoading -> "正在向教务系统查询空闲教室…"
                        live -> "共 ${jw.roomsTotal} 间空闲教室 · $withFree 栋教学楼"
                        else -> "共 ${rows.size} 间空闲教室 · $withFree 栋教学楼（课表推算）"
                    },
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text,
                )
                if (live && !jw.roomsLoading && jw.roomsLabel.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text("教务返回条件：${jw.roomsLabel}", fontSize = 10.sp, color = p.textDim)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        Surface(
                            onClick = { buildingMenu = true }, shape = RoundedCornerShape(12.dp), color = p.surfaceAlt, modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                (buildingId ?: "全部教学楼") + " ▾",
                                fontSize = 12.sp, color = p.text, modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                maxLines = 1,
                            )
                        }
                        DropdownMenu(expanded = buildingMenu, onDismissRequest = { buildingMenu = false }) {
                            DropdownMenuItem(text = { Text("全部教学楼", fontSize = 13.sp) }, onClick = { buildingId = null; expanded = null; buildingMenu = false })
                            buildingNames.forEach { name ->
                                DropdownMenuItem(text = { Text(name, fontSize = 13.sp) }, onClick = { buildingId = name; expanded = null; buildingMenu = false })
                            }
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        Surface(
                            onClick = { categoryMenu = true }, shape = RoundedCornerShape(12.dp), color = p.surfaceAlt, modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("$category ▾", fontSize = 12.sp, color = p.text, modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp), maxLines = 1)
                        }
                        DropdownMenu(expanded = categoryMenu, onDismissRequest = { categoryMenu = false }) {
                            categories.forEach { c ->
                                DropdownMenuItem(text = { Text(c, fontSize = 13.sp) }, onClick = { category = c; categoryMenu = false })
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    if (live) "数据来自学校教务系统「空闲教室查询」实时返回（校区 / 学年学期 / 周次 / 星期 / 节次一致），非本地推算。切换上方条件会自动重新查询。"
                    else "当前未登录教务，以下为课表推算结果，可能与实际有出入；登录教务后自动改为实时查询。",
                    fontSize = 10.sp, color = p.textDim, lineHeight = 14.sp,
                )
            }

            if (jw.error.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                PtuCard(Modifier.fillMaxWidth()) {
                    Text(jw.error, fontSize = 12.sp, color = p.danger, lineHeight = 17.sp)
                }
            }

            Spacer(Modifier.height(10.dp))
            if (shown.isEmpty() && !jw.roomsLoading) {
                PtuCard(Modifier.fillMaxWidth()) {
                    Text(
                        if (live) "该时段没有查询到符合条件的空闲教室。可换个节次或周次再试。"
                        else "该时段没有符合条件的空闲教室（按已导入课表推算）。",
                        fontSize = 12.sp, color = p.textDim, lineHeight = 17.sp,
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                grouped.forEach { (building, list) ->
                    val isOpen = expanded == building
                    val cat = if (list.first() is JwParser.JwRoomRow) (list.first() as JwParser.JwRoomRow).category else (list.first() as com.ptu.campus.data.ClassroomData.RoomInfo).category
                    PtuCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                        Row(
                            Modifier.fillMaxWidth().clickable { expanded = if (isOpen) null else building }.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(building, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.weight(1f))
                            Text(
                                "${list.size} 间",
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (list.isNotEmpty()) p.accentSoft else p.surfaceAlt).padding(horizontal = 10.dp, vertical = 4.dp),
                                fontSize = 11.sp, color = if (list.isNotEmpty()) p.accent else p.textDim, fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(if (isOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = p.textDim)
                        }
                        if (isOpen) {
                            Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                list.chunked(3).forEach { row ->
                                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        row.forEach { r ->
                                            val roomName: String
                                            val roomCat: String
                                            val seats: Int
                                            if (r is JwParser.JwRoomRow) { roomName = r.name; roomCat = r.category.ifBlank { cat }; seats = r.seats }
                                            else { val info = r as com.ptu.campus.data.ClassroomData.RoomInfo; roomName = info.name; roomCat = info.category; seats = 0 }
                                            Column(
                                                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(p.surfaceAlt).padding(vertical = 7.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                            ) {
                                                Text(roomName, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.text, maxLines = 1)
                                                Text(if (seats > 0) "${roomCat.ifBlank { "教室" }} · ${seats}座" else roomCat.ifBlank { "教室" }, fontSize = 9.sp, color = p.textDim, maxLines = 1)
                                            }
                                        }
                                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun currentPeriod(data: AppData): Int {
    val now = LocalTime.now()
    val minutes = now.hour * 60 + now.minute
    val table = TimeUtils.periodTable(data)
    table.forEachIndexed { i, (s, e) ->
        val sh = TimeUtils.minutesOf(s) ?: return@forEachIndexed
        val eh = TimeUtils.minutesOf(e) ?: return@forEachIndexed
        if (minutes in sh..eh) return i + 1
    }
    // before first period -> 1, after last -> 最后一节, otherwise next upcoming period
    val first = TimeUtils.minutesOf(table.firstOrNull()?.first ?: "08:30") ?: (8 * 60 + 30)
    if (minutes < first) return 1
    table.forEachIndexed { i, (s, _) ->
        val sh = TimeUtils.minutesOf(s) ?: return@forEachIndexed
        if (minutes < sh) return i + 1
    }
    return table.size.coerceAtLeast(1)
}

private fun currentPeriodSet(data: AppData): Set<Int> = setOf(currentPeriod(data))
