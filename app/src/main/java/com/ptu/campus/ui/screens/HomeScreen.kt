package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.net.WeatherClient
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.GlassCard
import com.ptu.campus.ui.GlassIconButton
import com.ptu.campus.ui.PagodaScene
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.UserAvatar
import com.ptu.campus.ui.WeatherGlyph
import com.ptu.campus.util.TimeUtils
import java.time.LocalDateTime

private data class QuickApp(
    val label: String,
    val icon: ImageVector,
    val tint: Int,
    val route: Route? = null,
    val tab: Int = -1,
)

private val QUICK_APPS = listOf(
    QuickApp("身份码", Icons.Outlined.Badge, 0xFF3E7BFA.toInt(), Route.Identity),
    QuickApp("付款码", Icons.Outlined.QrCode2, 0xFFF08A2E.toInt(), Route.Payment),
    QuickApp("取件码", Icons.Outlined.QrCodeScanner, 0xFF8B5CF6.toInt(), Route.PickupCodes),
    QuickApp("教务系统", Icons.Outlined.School, 0xFF2563EB.toInt(), Route.Jw),
    QuickApp("成绩查询", Icons.Outlined.Assessment, 0xFFF97316.toInt(), Route.Grades),
    QuickApp("一卡通", Icons.Outlined.CreditCard, 0xFF14B8A6.toInt(), Route.Ykt),
    QuickApp("学习通", Icons.Outlined.MenuBook, 0xFF6366F1.toInt(), Route.Chaoxing),
    QuickApp("完美校园", Icons.Outlined.WaterDrop, 0xFF0EA5E9.toInt(), Route.PerfectCampus),
    QuickApp("校园网", Icons.Outlined.Wifi, 0xFF3B82F6.toInt(), Route.CampusNet),
    QuickApp("空教室", Icons.Outlined.MeetingRoom, 0xFFF59E0B.toInt(), Route.Rooms),
    QuickApp("校历", Icons.Outlined.CalendarMonth, 0xFFEC4899.toInt(), Route.Calendar),
    QuickApp("全部服务", Icons.Outlined.Apps, 0xFF64748B.toInt(), tab = 3),
)

@Composable
fun HomeScreen(vm: AppViewModel, onOpen: (Route) -> Unit, onSelectTab: (Int) -> Unit) {
    val data = vm.data
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    var query by rememberSaveable { mutableStateOf("") }
    var weatherOpen by rememberSaveable { mutableStateOf(false) }
    val wx = data.weather

    LaunchedEffect(Unit) {
        vm.refreshWeather(automatic = true)
        while (true) {
            kotlinx.coroutines.delay(60_000L - System.currentTimeMillis() % 60_000L)
            now = LocalDateTime.now()
        }
    }

    val agenda = remember(data, now) { agendaFor(data, now) }
    val apps = remember(query) {
        if (query.isBlank()) QUICK_APPS else
            (QUICK_APPS + QuickApp("校园公告", Icons.Outlined.Campaign, 0xFFF08A2E.toInt()))
                .filter { it.label.contains(query.trim(), ignoreCase = true) }
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        HomeTopBar(
            nickname = data.nickname,
            avatarUri = data.avatarUri,
            verified = data.identity.loggedIn,
            weather = wx?.let { "${WeatherClient.describe(it.code)}  ${it.temp.toInt()}°" },
            busy = vm.announcementBusy,
            onProfile = { onSelectTab(5) },
            onWeather = { weatherOpen = !weatherOpen },
            onAnnouncement = { vm.loadAnnouncement(true) },
        )

        if (weatherOpen && wx != null) WeatherPanel(vm)

        if (query.isBlank()) {
            AgendaHero(agenda) { if (agenda.importNeeded) onOpen(Route.Import) else onSelectTab(1) }
            StatusCards(agenda, onOpen, onSelectTab)
        }

        ServiceSearch(query, onQuery = { query = it })
        ServiceGrid(apps, onOpen, onSelectTab) { vm.loadAnnouncement(true) }

        if (query.isBlank() && agenda.today.isNotEmpty()) {
            TodayCourses(agenda) { onSelectTab(1) }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun HomeTopBar(
    nickname: String,
    avatarUri: String,
    verified: Boolean,
    weather: String?,
    busy: Boolean,
    onProfile: () -> Unit,
    onWeather: () -> Unit,
    onAnnouncement: () -> Unit,
) {
    val p = PtuTheme.palette
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        UserAvatar(nickname, avatarUri, 42.dp, ring = true, onClick = onProfile)
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("莆田学院", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = p.text)
                Icon(Icons.Outlined.ChevronRight, null, tint = p.textDim, modifier = Modifier.size(16.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (verified) {
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(p.accent.copy(alpha = if (p.dark) 0.22f else 0.10f))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) { Text("已实名", fontSize = 10.sp, color = p.accent, fontWeight = FontWeight.Medium) }
                } else {
                    Text(nickname, fontSize = 11.sp, color = p.textDim, maxLines = 1)
                }
            }
        }
        if (weather != null) {
            Row(
                Modifier.height(36.dp).clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = if (p.dark) 0.10f else 0.62f))
                    .border(1.dp, Color.White.copy(alpha = if (p.dark) 0.12f else 0.85f), RoundedCornerShape(50))
                    .clickable(onClick = onWeather).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WeatherGlyph(0, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(weather, fontSize = 13.sp, color = p.text, maxLines = 1, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.width(8.dp))
        }
        GlassIconButton(
            icon = Icons.Outlined.Campaign,
            contentDescription = "校园公告",
            onClick = onAnnouncement,
            size = 38.dp,
        )
    }
}

/** 首页主视觉：玻璃大卡 + 右侧塔楼山水插画 + 今日课程 / 未导入课表引导。 */
@Composable
private fun AgendaHero(a: DailyAgenda, open: () -> Unit) {
    val p = PtuTheme.palette
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = open,
        padding = androidx.compose.foundation.layout.PaddingValues(0.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(172.dp)) {
            PagodaScene(Modifier.align(Alignment.BottomEnd).width(196.dp).height(148.dp))
            Column(Modifier.fillMaxWidth(0.70f).padding(start = 18.dp, top = 16.dp, bottom = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${a.date}  ${a.day}", fontSize = 13.sp, color = p.textDim, maxLines = 1)
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = if (p.dark) 0.12f else 0.66f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) { Text(a.week, fontSize = 11.sp, color = p.textDim, maxLines = 1) }
                }
                Spacer(Modifier.height(10.dp))
                Text(a.heading, fontSize = 13.sp, color = p.accent, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    a.title, fontSize = 23.sp, lineHeight = 30.sp, color = p.text,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (a.details.isNotBlank()) {
                    Text(a.details, fontSize = 12.sp, color = p.textDim, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        a.details.ifBlank { if (a.importNeeded) "导入课表" else "查看完整课表" },
                        fontSize = 13.sp, color = p.accent, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    )
                    Icon(Icons.Outlined.ChevronRight, null, tint = p.accent, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

private data class StatusItem(val label: String, val value: String, val icon: ImageVector, val tint: Color, val open: () -> Unit)

@Composable
private fun statusItems(a: DailyAgenda, onOpen: (Route) -> Unit, onSelectTab: (Int) -> Unit) = listOf(
    StatusItem("作业", a.work, Icons.Outlined.MenuBook, Color(0xFF3E7BFA)) { onOpen(Route.Assignments) },
    StatusItem("快递", a.parcels, Icons.Outlined.LocalShipping, Color(0xFF3E7BFA)) { onSelectTab(4) },
    StatusItem("考试", a.exam, Icons.Outlined.School, Color(0xFF3E7BFA)) { onOpen(Route.Exams) },
)

@Composable
private fun StatusCards(a: DailyAgenda, onOpen: (Route) -> Unit, onSelectTab: (Int) -> Unit) {
    val p = PtuTheme.palette
    val items = statusItems(a, onOpen, onSelectTab)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items.take(2).forEach { item ->
                GlassCard(Modifier.weight(1f), onClick = item.open, padding = androidx.compose.foundation.layout.PaddingValues(12.dp, 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusIcon(item.icon, item.tint)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.label, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(item.value, color = p.textDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        items.drop(2).forEach { item ->
            GlassCard(Modifier.fillMaxWidth(), onClick = item.open, padding = androidx.compose.foundation.layout.PaddingValues(12.dp, 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusIcon(item.icon, item.tint)
                    Spacer(Modifier.width(10.dp))
                    Text(item.label, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(item.value, modifier = Modifier.weight(1f), color = p.textDim, fontSize = 13.sp,
                        textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Outlined.ChevronRight, null, tint = p.textDim, modifier = Modifier.padding(start = 4.dp).size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun StatusIcon(icon: ImageVector, tint: Color) {
    val p = PtuTheme.palette
    Box(
        Modifier.size(34.dp).clip(RoundedCornerShape(11.dp))
            .background(Brush.verticalGradient(listOf(tint.copy(alpha = if (p.dark) 0.26f else 0.16f), tint.copy(alpha = if (p.dark) 0.12f else 0.06f)))),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = tint, modifier = Modifier.size(19.dp)) }
}

@Composable
private fun ServiceSearch(query: String, onQuery: (String) -> Unit) {
    val p = PtuTheme.palette
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.fillMaxWidth().height(46.dp).clip(shape)
            .background(Color.White.copy(alpha = if (p.dark) 0.08f else 0.55f))
            .border(1.dp, Color.White.copy(alpha = if (p.dark) 0.12f else 0.80f), shape)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, null, tint = p.textDim, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) Text("搜索校园服务", fontSize = 14.sp, color = p.textDim)
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = TextStyle(fontSize = 14.sp, color = p.text),
                cursorBrush = SolidColor(p.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Text("清除", fontSize = 13.sp, color = p.accent, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onQuery("") }.padding(horizontal = 4.dp, vertical = 4.dp))
        }
    }
}

@Composable
private fun ServiceGrid(
    apps: List<QuickApp>,
    onOpen: (Route) -> Unit,
    onSelectTab: (Int) -> Unit,
    onAnnouncement: () -> Unit,
) {
    val p = PtuTheme.palette
    if (apps.isEmpty()) {
        Text("没有找到相关服务", color = p.textDim, modifier = Modifier.fillMaxWidth().padding(24.dp),
            textAlign = TextAlign.Center)
        return
    }
    val columns = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.2f) 3 else 4
    GlassCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(8.dp, 10.dp)) {
        apps.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { app ->
                    val tint = Color(app.tint)
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable {
                            when {
                                app.route != null -> onOpen(app.route)
                                app.tab >= 0 -> onSelectTab(app.tab)
                                else -> onAnnouncement()
                            }
                        }.padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(
                                Brush.verticalGradient(listOf(
                                    Color.White.copy(alpha = if (p.dark) 0.14f else 0.85f),
                                    tint.copy(alpha = if (p.dark) 0.22f else 0.14f),
                                ))
                            ),
                            contentAlignment = Alignment.Center,
                        ) { Icon(app.icon, null, tint = tint, modifier = Modifier.size(23.dp)) }
                        Text(app.label, fontSize = 12.sp, color = p.text, modifier = Modifier.padding(top = 6.dp),
                            textAlign = TextAlign.Center, maxLines = 1)
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun TodayCourses(a: DailyAgenda, open: () -> Unit) {
    val p = PtuTheme.palette
    PtuCard(Modifier.fillMaxWidth(), onClick = open) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("今日课表", modifier = Modifier.weight(1f), color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text("查看全部", color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
        a.today.take(4).forEachIndexed { index, course ->
            if (index > 0) HorizontalDivider(Modifier.padding(vertical = 10.dp), color = p.line)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(TimeUtils.PERIOD_TIMES.getOrNull(course.startPeriod - 1)?.first.orEmpty(),
                    color = if (course == a.highlight) p.accent else p.textDim, fontSize = 14.sp,
                    fontFamily = FontFamily.Monospace, modifier = Modifier.width(52.dp))
                Column(Modifier.weight(1f)) {
                    Text(course.name, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(course.room, color = p.textDim, fontSize = 13.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun WeatherPanel(vm: AppViewModel) {
    val p = PtuTheme.palette
    val wx = vm.data.weather ?: return
    PtuCard(Modifier.fillMaxWidth(), onClick = { vm.refreshWeather() }) {
        Text("体感 ${wx.feelsLike.toInt()}°  湿度 ${wx.humidity}%  风速 ${wx.windKph.toInt()} km/h",
            color = p.text, fontSize = 15.sp)
        wx.days.take(3).forEach { day ->
            TimeUtils.parseDate(day.date)?.let { date ->
                Text("${TimeUtils.cnDate(date)}  ${WeatherClient.describe(day.code)}  ${day.low.toInt()}° – ${day.high.toInt()}°",
                    color = p.textDim, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}
