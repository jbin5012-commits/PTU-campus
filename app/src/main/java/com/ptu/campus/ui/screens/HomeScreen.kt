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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.AppData
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.UserAvatar
import com.ptu.campus.ui.uiStyleOf
import com.ptu.campus.util.TimeUtils
import java.time.LocalDate

private data class QuickApp(val label: String, val icon: ImageVector, val tint: Color, val route: Route? = null, val tab: Int = -1)

@Composable
fun HomeScreen(vm: AppViewModel, onOpen: (Route) -> Unit, onSelectTab: (Int) -> Unit) {
    val p = PtuTheme.palette
    val data = vm.data
    val style = uiStyleOf(data.uiStyle)
    val today = LocalDate.now()
    val week = TimeUtils.currentWeek(data)
    val pending = TimeUtils.pendingAssignments(data)
    val inTransit = data.parcels.count { it.status == "TRANSIT" || it.status == "DELIVERING" || it.status == "PICKUP" || it.status == "PROBLEM" }
    val signed = data.parcels.count { it.status == "SIGNED" }
    val submitted = data.assignments.count { it.submitted }
    var query by remember { mutableStateOf("") }

    val todayCourses = data.courses.filter { c ->
        c.weekday == today.dayOfWeek.value && week in c.weekStart..c.weekEnd &&
            when (c.parity) { "ODD" -> week % 2 == 1; "EVEN" -> week % 2 == 0; else -> true }
    }.sortedBy { it.startPeriod }

    val nextExam = data.exams
        .filter { (TimeUtils.examDateTime(it.date, it.start)?.isAfter(java.time.LocalDateTime.now()) ?: false) }
        .sortedBy { it.date + it.start }.firstOrNull()
    val nextDue = pending.minByOrNull { if (it.dueAt > 0) it.dueAt else Long.MAX_VALUE }

    val apps = listOf(
        QuickApp("学工服务", Icons.Outlined.Badge, p.accent, Route.Identity),
        QuickApp("教务系统", Icons.Outlined.School, Color(0xFFDC2626), Route.Jw),
        QuickApp("学习通", Icons.Outlined.MenuBook, Color(0xFF0EA5E9), Route.Chaoxing),
        QuickApp("完美校园", Icons.Outlined.WaterDrop, Color(0xFF14B8A6), Route.PerfectCampus),
        QuickApp("校园网", Icons.Outlined.Wifi, Color(0xFF3B82F6), Route.CampusNet),
        QuickApp("空教室", Icons.Outlined.MeetingRoom, Color(0xFF8B5CF6), Route.Rooms),
        QuickApp("取件码", Icons.Outlined.QrCodeScanner, Color(0xFFF59E0B), Route.PickupCodes),
        QuickApp("全部服务", Icons.Outlined.Apps, p.textDim, null, tab = 3),
    )
    val shownApps = if (query.isBlank()) apps else apps.filter { it.label.contains(query.trim(), true) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()
            .padding(bottom = 110.dp),
    ) {
        // ---- 顶栏：校徽 + 校名 + 快捷图标 ----
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(p.surface)
                    .then(Modifier.background(Brush.linearGradient(listOf(p.accent.copy(alpha = 0.18f), p.accent.copy(alpha = 0.05f))))),
                contentAlignment = Alignment.Center,
            ) {
                Text("莆", color = p.accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("莆田学院", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = p.text)
                Text("PUTIAN UNIVERSITY", fontSize = 8.sp, color = p.textDim, letterSpacing = 1.2.sp)
            }
            IconButton(onClick = { onOpen(Route.PickupCodes) }) {
                Icon(Icons.Outlined.QrCodeScanner, contentDescription = "取件码", tint = p.text)
            }
            IconButton(onClick = { onOpen(Route.Assignments) }) {
                Box {
                    Icon(Icons.Outlined.NotificationsNone, contentDescription = "待办提醒", tint = p.text)
                    if (pending.isNotEmpty()) {
                        Box(
                            Modifier.align(Alignment.TopEnd).size(8.dp).clip(CircleShape).background(p.danger),
                        )
                    }
                }
            }
        }

        // ---- 问候 Hero ----
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UserAvatar(
                name = data.nickname,
                avatarUri = data.avatarUri,
                size = 60.dp,
                onClick = { onSelectTab(5) },
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${TimeUtils.greeting().trimEnd('。', '，', '！', '!')}，${data.nickname}",
                    fontSize = 22.sp, fontWeight = FontWeight.Bold, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "${today.monthValue}月${today.dayOfMonth}日 ${TimeUtils.dayPrefix(today)} · 第${week}周 · ${data.campus}",
                    fontSize = 12.sp, color = p.textDim,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "在莆院，遇见更好的自己 · ${style.name}",
                    fontSize = 11.sp, color = p.accent, fontWeight = FontWeight.Medium,
                )
            }
        }

        // ---- 搜索栏 ----
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            placeholder = { Text("搜索应用、服务…", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = p.textDim) },
            singleLine = true,
            shape = RoundedCornerShape(50),
        )

        // ---- 数据概览 ----
        PtuCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), padding = androidx.compose.foundation.layout.PaddingValues(vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                HomeStat(pending.size, "待办", "未交作业", p.accent)
                HomeStat(inTransit, "进行中", "在途包裹", p.amber)
                HomeStat(signed, "已签收", "已取快递", p.green)
                HomeStat(submitted, "已完成", "已交作业", p.accent)
            }
        }

        // ---- 快捷应用 4 列 ----
        PtuCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 14.dp)) {
            if (shownApps.isEmpty()) {
                Text("没有找到「${query.trim()}」相关的服务", fontSize = 12.sp, color = p.textDim, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp), textAlign = TextAlign.Center)
            } else {
                shownApps.chunked(4).forEachIndexed { rowIdx, rowApps ->
                    if (rowIdx > 0) Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth()) {
                        rowApps.forEach { app ->
                            Column(
                                Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        val r = app.route
                                        if (r != null) onOpen(r) else if (app.tab >= 0) onSelectTab(app.tab)
                                    }
                                    .padding(vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).background(app.tint.copy(alpha = if (p.dark) 0.22f else 0.13f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(app.icon, contentDescription = app.label, tint = app.tint, modifier = Modifier.size(23.dp))
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(app.label, fontSize = 12.sp, color = p.text, maxLines = 1)
                            }
                        }
                        repeat(4 - rowApps.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }

        // ---- 校园公告条 ----
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(14.dp)).background(p.accentSoft.copy(alpha = if (p.dark) 0.9f else 0.75f))
                .clickable { onOpen(Route.Assignments) }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Campaign, contentDescription = null, tint = p.accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                if (pending.isNotEmpty()) "校园公告 · 你有 ${pending.size} 项作业待完成，最近截止 ${nextDue?.let { TimeUtils.countdown(it.dueAt) } ?: "未标明"}"
                else "校园公告 · 作业已全部完成，今天有 ${todayCourses.size} 节课",
                fontSize = 12.sp, color = p.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = p.textDim, modifier = Modifier.size(16.dp))
        }

        // ---- 今日课程 ----
        PtuCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("今日课程", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.text, modifier = Modifier.weight(1f))
                Text("更多 ›", fontSize = 12.sp, color = p.textDim, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onSelectTab(1) }.padding(4.dp))
            }
            Spacer(Modifier.height(8.dp))
            if (todayCourses.isEmpty()) {
                Text("今天没有课，好好休息或去图书馆自习吧", fontSize = 12.sp, color = p.textDim)
            } else {
                todayCourses.take(3).forEachIndexed { idx, c ->
                    if (idx > 0) Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(3.dp).height(36.dp).clip(RoundedCornerShape(2.dp)).background(p.accent))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(3.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Schedule, contentDescription = null, tint = p.textDim, modifier = Modifier.size(12.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(TimeUtils.courseTimeLabel(c), fontSize = 11.sp, color = p.textDim)
                                if (c.room.isNotBlank()) {
                                    Spacer(Modifier.width(10.dp))
                                    Icon(Icons.Outlined.LocationOn, contentDescription = null, tint = p.textDim, modifier = Modifier.size(12.dp))
                                    Spacer(Modifier.width(2.dp))
                                    Text(c.room, fontSize = 11.sp, color = p.textDim, maxLines = 1)
                                }
                            }
                        }
                    }
                }
                if (todayCourses.size > 3) {
                    Spacer(Modifier.height(8.dp))
                    Text("今天还有 ${todayCourses.size - 3} 节课", fontSize = 11.sp, color = p.textDim)
                }
            }
        }

        // ---- 校训 / 学院卡片 ----
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(p.cardRadius))
                .background(Brush.linearGradient(listOf(p.accent, p.accent.copy(alpha = 0.72f))))
                .clickable { onSelectTab(1) }
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            Column {
                Text("莆田学院 · ${style.tagline}", fontSize = 11.sp, color = p.onAccent.copy(alpha = 0.85f))
                Spacer(Modifier.height(6.dp))
                Text("厚德博学 · 笃行创新", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = p.onAccent, letterSpacing = 1.sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    when {
                        nextExam != null -> "最近考试：${nextExam.name} · ${nextExam.date} ${nextExam.start}"
                        nextDue != null -> "最近截止：${nextDue.subject}《${nextDue.title}》· ${TimeUtils.dueLabel(nextDue.dueAt)}"
                        else -> "登录学习通与正方教务后，课表、作业、考试会自动出现在这里"
                    },
                    fontSize = 12.sp, color = p.onAccent.copy(alpha = 0.92f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            "头像、昵称与壁纸可在「我的 → 个性化外观」里随时更换",
            fontSize = 11.sp, color = p.textDim, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp), textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun HomeStat(count: Int, label: String, caption: String, tint: Color) {
    val p = PtuTheme.palette
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$count", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = p.text)
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = tint)
        Text(caption, fontSize = 10.sp, color = p.textDim)
    }
}
