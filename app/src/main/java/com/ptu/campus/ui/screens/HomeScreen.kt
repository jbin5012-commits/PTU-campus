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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.AppData
import com.ptu.campus.net.WeatherClient
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.EmptyState
import com.ptu.campus.ui.MainTab
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuFadeSlide
import com.ptu.campus.ui.PtuListRow
import com.ptu.campus.ui.PtuTextField
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.Route as PtuRoute
import com.ptu.campus.ui.UserAvatar
import com.ptu.campus.ui.WeatherGlyph
import com.ptu.campus.util.TimeUtils
import java.time.LocalDateTime
import java.time.ZoneId

private data class QuickApp(
    val label: String,
    val icon: ImageVector,
    val route: Route? = null,
    val announcement: Boolean = false,
)

private val QUICK_APPS = listOf(
    QuickApp("身份码", Icons.Outlined.Badge, Route.Identity),
    QuickApp("付款码", Icons.Outlined.QrCode2, Route.Payment),
    QuickApp("取件码", Icons.Outlined.QrCodeScanner, Route.PickupCodes),
    QuickApp("教务系统", Icons.Outlined.School, Route.Jw),
    QuickApp("成绩查询", Icons.Outlined.Assessment, Route.Grades),
    QuickApp("一卡通", Icons.Outlined.CreditCard, Route.Ykt),
    QuickApp("学习通", Icons.Outlined.MenuBook, Route.Chaoxing),
    QuickApp("完美校园", Icons.Outlined.WaterDrop, Route.PerfectCampus),
    QuickApp("校园网", Icons.Outlined.Wifi, Route.CampusNet),
    QuickApp("空教室", Icons.Outlined.MeetingRoom, Route.Rooms),
    QuickApp("校历", Icons.Outlined.CalendarMonth, Route.Calendar),
    QuickApp("全部服务", Icons.Outlined.Apps, Route.Tab(MainTab.LIFE)),
)

private enum class NoticeTone { DANGER, AMBER, NORMAL }

private data class HomeNotice(
    val title: String,
    val subtitle: String,
    val badge: String,
    val icon: ImageVector,
    val tone: NoticeTone,
    val route: Route,
)

@Composable
fun HomeScreen(vm: AppViewModel, onOpen: (Route) -> Unit, onSelectTab: (Int) -> Unit) {
    val data = vm.data
    val t = PtuTheme.tokens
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
            (QUICK_APPS + QuickApp("校园公告", Icons.Outlined.Campaign, announcement = true))
                .filter { it.label.contains(query.trim(), ignoreCase = true) }
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = t.spacing.page, vertical = t.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(t.spacing.lg),
    ) {
        HomeTopBar(
            nickname = data.nickname,
            avatarUri = data.avatarUri,
            dateLine = "${agenda.date} · ${agenda.day} · ${agenda.week}",
            onProfile = { onSelectTab(MainTab.ME) },
            onAnnouncement = { vm.loadAnnouncement(true) },
        )

        if (query.isBlank()) {
            AgendaFocus(agenda) { onOpen(if (agenda.importNeeded) Route.Import else Route.Timetable) }
            if (agenda.today.isNotEmpty()) {
                TodayCourses(agenda) { onOpen(Route.Timetable) }
            }
            HomeNotices(data, now, onOpen)
            CampusSnapshot(
                data = data,
                weatherBusy = vm.weatherBusy,
                weatherOpen = weatherOpen,
                onWeather = {
                    if (wx == null) vm.refreshWeather() else weatherOpen = !weatherOpen
                },
                onOpen = onOpen,
            )
            PtuFadeSlide(visible = weatherOpen && wx != null) {
                WeatherPanel(vm)
            }
        }

        ServiceSearch(query, onQuery = { query = it })
        if (apps.isEmpty()) {
            PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                EmptyState(
                    title = "没有找到相关服务",
                    message = "换个关键词，或清除搜索查看全部服务。",
                    actionLabel = "清除搜索",
                    onAction = { query = "" },
                    icon = Icons.Outlined.Search,
                )
            }
        } else {
            ServiceGrid(apps, onOpen) { vm.loadAnnouncement(true) }
        }
        Spacer(Modifier.height(t.spacing.xs))
    }
}

@Composable
private fun HomeTopBar(
    nickname: String,
    avatarUri: String,
    dateLine: String,
    onProfile: () -> Unit,
    onAnnouncement: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        UserAvatar(nickname, avatarUri, t.spacing.touch, ring = false, onClick = onProfile)
        Column(Modifier.weight(1f).padding(horizontal = t.spacing.md)) {
            Text(
                "TODAY AT PTU",
                fontSize = t.type.eyebrow,
                color = p.accent,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.4.sp,
                maxLines = 1,
            )
            Text(
                "今天，${nickname.ifBlank { "同学" }}",
                fontSize = t.type.title,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Bold,
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                dateLine,
                fontSize = t.type.caption,
                color = p.textDim,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onAnnouncement, modifier = Modifier.size(t.spacing.touch)) {
            Icon(Icons.Outlined.Campaign, contentDescription = "校园公告", tint = p.textDim)
        }
    }
}

@Composable
private fun AgendaFocus(a: DailyAgenda, open: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val running = a.heading == "正在上课"
    PtuCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = open,
        padding = PaddingValues(t.spacing.xl),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(t.spacing.touch).clip(RoundedCornerShape(t.radii.medium)).background(p.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (a.importNeeded) Icons.Outlined.Add else Icons.Outlined.EventNote,
                    contentDescription = null,
                    tint = p.accent,
                )
            }
            Spacer(Modifier.width(t.spacing.md))
            Column(Modifier.weight(1f)) {
                Text(
                    if (a.importNeeded) "SET UP YOUR WEEK" else if (running) "IN CLASS NOW" else "UP NEXT",
                    color = p.accent,
                    fontSize = t.type.eyebrow,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text("${a.day} · ${a.clock}", color = p.textDim, fontSize = t.type.caption)
            }
        }
        Spacer(Modifier.height(t.spacing.lg))
        Text(
            a.heading,
            color = if (running) p.green else p.accent,
            fontSize = t.type.body,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            a.title,
            fontSize = 28.sp,
            lineHeight = 36.sp,
            color = p.text,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (a.details.isNotBlank()) {
            Text(
                a.details,
                color = p.textDim,
                fontSize = t.type.body,
                lineHeight = 22.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = t.spacing.xs),
            )
        }
        if (running) {
            LinearProgressIndicator(
                progress = { a.progress },
                modifier = Modifier.fillMaxWidth().padding(top = t.spacing.md).height(t.spacing.xs).clip(RoundedCornerShape(50)),
                color = p.green,
                trackColor = p.greenSoft,
            )
        }
        TextButton(
            onClick = open,
            modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch).padding(top = t.spacing.sm),
        ) {
            Text(if (a.importNeeded) "导入课表，安排这一周" else "查看完整课表", fontWeight = FontWeight.SemiBold)
            Icon(Icons.Outlined.ChevronRight, contentDescription = null)
        }
    }
}

@Composable
private fun HomeNotices(data: AppData, now: LocalDateTime, onOpen: (Route) -> Unit) {
    val pending = TimeUtils.pendingAssignments(data)
    val nowMs = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val nearest = pending.filter { it.dueAt > 0L }.minByOrNull { it.dueAt }
    val overdue = pending.any { it.dueAt in 1L..nowMs }
    val soon = nearest?.let { it.dueAt - nowMs in 0L..86_400_000L } == true
    val workBadge = when {
        overdue -> "已逾期"
        pending.isNotEmpty() -> "${pending.size} 项未交"
        !data.chaoxingLoggedIn -> "待同步"
        else -> "已完成"
    }
    val workDetail = when {
        nearest != null -> "${nearest.title} · ${TimeUtils.countdown(nearest.dueAt, nowMs)}"
        pending.isNotEmpty() -> "${pending.first().title} · 截止时间未公布"
        !data.chaoxingLoggedIn -> "登录学习通后同步真实作业与截止时间"
        else -> "当前没有未交作业，可查看全部记录"
    }
    val nextExam = data.exams.mapNotNull { exam ->
        val start = TimeUtils.examDateTime(exam.date, exam.start) ?: return@mapNotNull null
        val end = TimeUtils.examDateTime(exam.date, exam.end)
        if (end?.let { it <= now } ?: (start < now)) null else Triple(start, end, exam)
    }.minByOrNull { it.first }
    val examSoon = nextExam?.let {
        java.time.Duration.between(now, it.first).toMillis() in 0L..86_400_000L
    } == true
    val notices = listOf(
        HomeNotice(
            title = "待交作业",
            subtitle = workDetail,
            badge = workBadge,
            icon = Icons.Outlined.MenuBook,
            tone = if (overdue) NoticeTone.DANGER else if (soon) NoticeTone.AMBER else NoticeTone.NORMAL,
            route = if (!data.chaoxingLoggedIn && pending.isEmpty()) Route.Chaoxing else Route.Assignments,
        ),
        HomeNotice(
            title = "考试安排",
            subtitle = nextExam?.let { (start, _, exam) ->
                "${exam.name} · ${TimeUtils.cnDateTime(start)}" +
                    exam.room.ifBlank { "" }.let { room -> if (room.isBlank()) "" else " · $room" }
            } ?: if (!data.jwLoggedIn && data.exams.isEmpty()) "登录教务后同步考试时间与考场" else "暂无待考科目，可查看全部安排",
            badge = when {
                nextExam == null && !data.jwLoggedIn -> "待同步"
                nextExam == null -> "暂无"
                nextExam.first <= now -> "进行中"
                else -> "待考"
            },
            icon = Icons.Outlined.School,
            tone = if (nextExam?.first?.isBefore(now) == true || examSoon) NoticeTone.AMBER else NoticeTone.NORMAL,
            route = if (nextExam == null && !data.jwLoggedIn) Route.Jw else Route.Exams,
        ),
    )
    Column(verticalArrangement = Arrangement.spacedBy(PtuTheme.tokens.spacing.sm)) {
        notices.forEach { notice -> NoticeCard(notice) { onOpen(notice.route) } }
    }
}

@Composable
private fun NoticeCard(notice: HomeNotice, onClick: () -> Unit) {
    val p = PtuTheme.palette
    val tint = when (notice.tone) {
        NoticeTone.DANGER -> p.danger
        NoticeTone.AMBER -> p.amber
        NoticeTone.NORMAL -> p.accent
    }
    PtuCard(Modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(0.dp)) {
        PtuListRow(
            title = notice.title,
            subtitle = notice.subtitle,
            leadingIcon = notice.icon,
            onClick = onClick,
            trailing = {
                Text(
                    notice.badge,
                    color = tint,
                    fontSize = PtuTheme.tokens.type.caption,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                )
            },
        )
    }
}

@Composable
private fun CampusSnapshot(
    data: AppData,
    weatherBusy: Boolean,
    weatherOpen: Boolean,
    onWeather: () -> Unit,
    onOpen: (Route) -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val electric = data.wanxiaoEnergy.meter(0)
    val water = data.wanxiaoEnergy.meter(1)
    val utilityText = when {
        electric != null || water != null -> listOfNotNull(
            electric?.let { "电余量 ${trimNumber(it.odd)} kWh" },
            water?.let { "水余量 ${trimNumber(it.odd)} t" },
        ).joinToString(" · ")
        data.hotWater.room.isNotBlank() || data.hotWater.updatedAt.isNotBlank() || data.hotWater.bills.isNotEmpty() ->
            "热水余额 ¥${"%.2f".format(data.hotWater.balance)} · ${data.hotWater.room.ifBlank { "房间未填写" }}"
        else -> "登录完美校园后查看水电余量与用量"
    }
    val wx = data.weather
    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
        Text(
            "CAMPUS PULSE",
            color = p.accent,
            fontSize = t.type.eyebrow,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.2.sp,
            modifier = Modifier.padding(start = t.spacing.lg, top = t.spacing.lg),
        )
        Text(
            "校园此刻",
            color = p.text,
            fontSize = t.type.section,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = t.spacing.lg),
        )
        PtuListRow(
            title = "快递",
            subtitle = agendaFor(data, LocalDateTime.now()).parcels.ifBlank { "暂无包裹" },
            leadingIcon = Icons.Outlined.LocalShipping,
            onClick = { onOpen(Route.Express) },
        )
        PtuListRow(
            title = "水电",
            subtitle = utilityText,
            leadingIcon = Icons.Outlined.WaterDrop,
            onClick = { onOpen(Route.PerfectCampus) },
        )
        PtuListRow(
            title = "天气",
            subtitle = when {
                weatherBusy && wx == null -> "正在更新莆田天气"
                wx != null -> "${WeatherClient.describe(wx.code)} · ${wx.temp.toInt()}° · 体感 ${wx.feelsLike.toInt()}°"
                else -> "暂无天气，轻触重新获取"
            },
            onClick = onWeather,
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (wx != null) WeatherGlyph(wx.code, Modifier.size(24.dp))
                    Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = p.textDim)
                }
            },
        )
        if (weatherOpen && wx != null) {
            Text(
                "已展开近三日天气",
                color = p.textDim,
                fontSize = t.type.caption,
                modifier = Modifier.padding(horizontal = t.spacing.lg).padding(bottom = t.spacing.sm),
            )
        }
    }
}

private fun trimNumber(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else "%.1f".format(value)

@Composable
private fun ServiceSearch(query: String, onQuery: (String) -> Unit) {
    PtuTextField(
        value = query,
        onValueChange = onQuery,
        placeholder = "搜索校园服务",
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = if (query.isEmpty()) null else {
            {
                IconButton(onClick = { onQuery("") }) {
                    Icon(Icons.Outlined.Close, contentDescription = "清除搜索")
                }
            }
        },
    )
}

@Composable
private fun ServiceGrid(apps: List<QuickApp>, onOpen: (Route) -> Unit, onAnnouncement: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val columns = if (LocalDensity.current.fontScale > 1.15f) 3 else 4
    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(t.spacing.sm)) {
        apps.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEachIndexed { index, app ->
                    val tint = when (index % 3) {
                        0 -> p.accent
                        1 -> p.green
                        else -> p.amber
                    }
                    val background = when (index % 3) {
                        0 -> p.accentSoft
                        1 -> p.greenSoft
                        else -> p.amberSoft
                    }
                    Column(
                        Modifier.weight(1f).heightIn(min = 84.dp)
                            .clip(RoundedCornerShape(t.radii.medium))
                            .clickable {
                                if (app.announcement) onAnnouncement() else app.route?.let(onOpen)
                            }
                            .padding(horizontal = t.spacing.xxs, vertical = t.spacing.sm),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            Modifier.size(t.spacing.touch).clip(RoundedCornerShape(t.radii.medium)).background(background),
                            contentAlignment = Alignment.Center,
                        ) { Icon(app.icon, null, tint = tint, modifier = Modifier.size(24.dp)) }
                        Text(
                            app.label,
                            fontSize = t.type.caption,
                            color = p.text,
                            modifier = Modifier.padding(top = t.spacing.xs),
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

@Composable
private fun TodayCourses(a: DailyAgenda, open: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth(), onClick = open, padding = PaddingValues(0.dp)) {
        PtuListRow(
            title = "今日课程",
            subtitle = "${a.today.size} 节 · ${a.week}",
            leadingIcon = Icons.Outlined.CalendarMonth,
            onClick = open,
            trailing = { Text("全部", color = p.accent, fontSize = t.type.caption, fontWeight = FontWeight.SemiBold) },
        )
        a.today.take(3).forEach { course ->
            val active = course == a.highlight
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .padding(horizontal = t.spacing.lg, vertical = t.spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    a.periodTimes.getOrNull(course.startPeriod - 1)?.first.orEmpty(),
                    color = if (active) p.accent else p.textDim,
                    fontSize = t.type.caption,
                    modifier = Modifier.width(52.dp),
                    maxLines = 1,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        course.name,
                        color = p.text,
                        fontSize = t.type.body,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        course.room.ifBlank { "地点待公布" },
                        color = p.textDim,
                        fontSize = t.type.caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (active) {
                    Text(
                        a.heading,
                        color = p.accent,
                        fontSize = t.type.caption,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = t.spacing.sm),
                    )
                }
            }
        }
        if (a.today.size > 3) {
            TextButton(onClick = open, modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch)) {
                Text("还有 ${a.today.size - 3} 节，查看完整课表")
            }
        }
    }
}

@Composable
private fun WeatherPanel(vm: AppViewModel) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val wx = vm.data.weather ?: return
    PtuCard(Modifier.fillMaxWidth(), onClick = { vm.refreshWeather() }) {
        Text(
            "体感 ${wx.feelsLike.toInt()}° · 湿度 ${wx.humidity}% · 风速 ${wx.windKph.toInt()} km/h",
            color = p.text,
            fontSize = t.type.body,
        )
        wx.days.take(3).forEach { day ->
            TimeUtils.parseDate(day.date)?.let { date ->
                Text(
                    "${TimeUtils.cnDate(date)} · ${WeatherClient.describe(day.code)} · ${day.low.toInt()}°–${day.high.toInt()}°",
                    color = p.textDim,
                    fontSize = t.type.caption,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(top = t.spacing.sm),
                )
            }
        }
        Text(
            if (vm.weatherBusy) "正在更新…" else "轻触更新天气",
            color = p.accent,
            fontSize = t.type.caption,
            modifier = Modifier.padding(top = t.spacing.sm),
        )
    }
}
