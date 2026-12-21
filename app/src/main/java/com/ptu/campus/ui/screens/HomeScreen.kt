package com.ptu.campus.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.LocalLibrary
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Nfc
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.AppData
import com.ptu.campus.data.Course
import com.ptu.campus.net.WeatherClient
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.EmptyState
import com.ptu.campus.ui.GlassDivider
import com.ptu.campus.ui.MainTab
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuFadeSlide
import com.ptu.campus.ui.PtuListRow
import com.ptu.campus.ui.PtuStatusBadge
import com.ptu.campus.ui.PtuTextField
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.UserAvatar
import com.ptu.campus.ui.WeatherGlyph
import com.ptu.campus.ui.pink
import com.ptu.campus.ui.pinkSoft
import com.ptu.campus.ui.rememberForegroundMinuteTick
import com.ptu.campus.util.TimeUtils
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class ServiceAccent { BLUE, TEAL, PINK, AMBER }

private data class QuickApp(
    val id: String,
    val label: String,
    val subtitle: String,
    val keywords: String,
    val icon: ImageVector,
    val route: Route? = null,
    val announcement: Boolean = false,
    val accent: ServiceAccent = ServiceAccent.BLUE,
)

/** 首页常用服务（精简 8 项高频入口，避免首屏信息过载）。 */
private val HOME_QUICK_APPS = listOf(
    QuickApp("library", "图书馆", "馆藏检索与空间预约", "图书馆 图书 借书 座位 预约 静音舱 研讨室 library", Icons.Outlined.LocalLibrary, Route.Library, accent = ServiceAccent.BLUE),
    QuickApp("jw", "教务系统", "正方教务课表与考试", "教务 正方 课表 选课 智慧莆院 jw", Icons.Outlined.School, Route.Jw, accent = ServiceAccent.BLUE),
    QuickApp("rooms", "空教室", "按时段查询空闲教室", "空教室 教室 自习 教学楼 rooms", Icons.Outlined.MeetingRoom, Route.Rooms, accent = ServiceAccent.TEAL),
    QuickApp("campusnet", "校园网", "自动认证与网络守护", "校园网 上网 宽带 认证 wifi campusnet", Icons.Outlined.Wifi, Route.CampusNet, accent = ServiceAccent.BLUE),
    QuickApp("cpdaily", "今日校园", "查寝与日常考勤工具", "今日校园 查寝 辅导猫 签到 cpdaily", Icons.Outlined.FactCheck, Route.Cpdaily, accent = ServiceAccent.PINK),
    QuickApp("express", "快递物流", "单号追踪与驿站状态", "快递 包裹 物流 单号 驿站 express", Icons.Outlined.LocalShipping, Route.Express, accent = ServiceAccent.AMBER),
    QuickApp("identity", "身份码", "校园门禁与身份凭证", "身份码 门禁 条码 二维码 学工 identity", Icons.Outlined.Badge, Route.Identity, accent = ServiceAccent.TEAL),
    QuickApp("all", "全部服务", "前往生活页查看全部工具", "全部 更多 生活 服务 工具", Icons.Outlined.Apps, Route.Tab(MainTab.LIFE), accent = ServiceAccent.BLUE),
)

/** 搜索覆盖的完整服务目录（首页精简项 + 其他常用校园路由）。 */
private val ALL_SEARCHABLE_APPS = HOME_QUICK_APPS.dropLast(1) + listOf(
    QuickApp("pickup", "取件码", "快捷打开各平台取件码", "取件码 快递 菜鸟 淘宝 京东 拼多多 pickup", Icons.Outlined.QrCodeScanner, Route.PickupCodes),
    QuickApp("payment", "付款码", "校园食堂与商户支付码", "付款码 支付 消费 食堂 payment", Icons.Outlined.QrCode2, Route.Payment),
    QuickApp("perfectcampus", "完美校园", "宿舍水电余量与充值", "完美校园 水电 热水 电费 水费 缴费 wanxiao", Icons.Outlined.WaterDrop, Route.PerfectCampus),
    QuickApp("ykt", "一卡通", "校园卡余额与近期流水", "一卡通 校园卡 余额 消费 流水 ykt", Icons.Outlined.CreditCard, Route.Ykt),
    QuickApp("chaoxing", "学习通", "同步课程作业与考试", "学习通 超星 作业 网课 chaoxing", Icons.Outlined.MenuBook, Route.Chaoxing),
    QuickApp("grades", "成绩查询", "查看各学期成绩与绩点", "成绩 绩点 学分 gpa grades", Icons.Outlined.Assessment, Route.Grades),
    QuickApp("secondclass", "第二课堂", "学分进度、活动与排行", "第二课堂 学分 活动 素质拓展 排行 secondclass", Icons.Outlined.EmojiEvents, Route.SecondClass),
    QuickApp("todo", "统一待办", "合并展示近期作业与考试", "统一待办 待办 截止 提醒 作业 考试 todo", Icons.Outlined.TaskAlt, Route.Todo()),
    QuickApp("assignments", "全部作业", "查看未交、逾期与历史作业", "作业 未交 逾期 assignments", Icons.Outlined.Assignment, Route.Assignments),
    QuickApp("exams", "考试安排", "查看考场与倒计时", "考试 考场 时间 exams", Icons.Outlined.EventNote, Route.Exams),
    QuickApp("timetable", "课程表", "查看每周课程与冲突提醒", "课表 课程 周次 节次 timetable", Icons.Outlined.CalendarMonth, Route.Timetable),
    QuickApp("calendar", "校历", "学期周次与日期对照", "校历 学期 周次 calendar", Icons.Outlined.CalendarMonth, Route.Calendar),
    QuickApp("nfc", "NFC 读卡", "贴卡读取校园卡信息", "nfc 读卡 校园卡", Icons.Outlined.Nfc, Route.Nfc),
    QuickApp("widgets", "桌面小组件", "配置课表与取件小组件", "桌面小组件 小组件 widget", Icons.Outlined.Widgets, Route.Widgets),
    QuickApp("announcement", "校园公告", "查看最新通知与公告", "校园公告 公告 通知 消息", Icons.Outlined.Campaign, announcement = true),
    HOME_QUICK_APPS.last(),
)

private enum class StatusTone { NORMAL, SUCCESS, AMBER, PINK, DANGER, MUTED }

private data class HomeStatusItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val badge: String,
    val icon: ImageVector,
    val tone: StatusTone,
    val route: Route,
)

private data class HomeDigest(
    val statusItems: List<HomeStatusItem>,
    val previewCourses: List<Course>,
    val remainingCourseCount: Int,
    val utilityText: String,
)

private val HM_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun HomeScreen(vm: AppViewModel, onOpen: (Route) -> Unit, onSelectTab: (Int) -> Unit) {
    val data = vm.data
    val t = PtuTheme.tokens
    val now = rememberForegroundMinuteTick()
    var query by rememberSaveable { mutableStateOf("") }
    var weatherOpen by rememberSaveable { mutableStateOf(false) }
    var weatherAttempted by rememberSaveable { mutableStateOf(false) }
    var weatherFailed by rememberSaveable { mutableStateOf(false) }
    val wx = data.weather

    LaunchedEffect(Unit) {
        vm.refreshWeather(automatic = true)
    }

    LaunchedEffect(vm.weatherBusy, wx?.updatedAt) {
        if (vm.weatherBusy) {
            weatherAttempted = true
            weatherFailed = false
        } else if (weatherAttempted && wx == null) {
            weatherFailed = true
        } else if (wx != null) {
            weatherFailed = false
        }
    }

    val agenda = remember(data, now) { agendaFor(data, now) }
    val digest = remember(data, now, agenda) { buildHomeDigest(data, now, agenda) }
    val trimmedQuery = query.trim()
    val searchResults = remember(trimmedQuery) {
        if (trimmedQuery.isEmpty()) emptyList()
        else ALL_SEARCHABLE_APPS.filter { app ->
            app.label.contains(trimmedQuery, ignoreCase = true) ||
                app.subtitle.contains(trimmedQuery, ignoreCase = true) ||
                app.keywords.contains(trimmedQuery, ignoreCase = true)
        }
    }

    val openQuickApp: (QuickApp) -> Unit = { app ->
        if (app.announcement) vm.loadAnnouncement(true) else app.route?.let(onOpen)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = t.spacing.page,
            end = t.spacing.page,
            top = t.spacing.sm,
            bottom = t.spacing.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(t.spacing.md),
    ) {
        item(key = "home_top_bar") {
            HomeTopBar(
                nickname = data.nickname,
                avatarUri = data.avatarUri,
                dateLine = "${agenda.date} · ${agenda.day} · ${agenda.week}",
                onProfile = { onSelectTab(MainTab.ME) },
                onAnnouncement = { vm.loadAnnouncement(true) },
            )
        }

        item(key = "service_search") {
            ServiceSearch(query = query, onQuery = { query = it })
        }

        if (trimmedQuery.isNotEmpty()) {
            item(key = "search_results") {
                if (searchResults.isEmpty()) {
                    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                        EmptyState(
                            title = "没有找到「$trimmedQuery」",
                            message = "可试试搜索图书馆、教务、空教室、校园网、今日校园或快递。",
                            actionLabel = "清除搜索",
                            onAction = { query = "" },
                            icon = Icons.Outlined.Search,
                        )
                    }
                } else {
                    SearchResultCard(results = searchResults, onPick = openQuickApp)
                }
            }
        } else {
            item(key = "agenda_focus") {
                AgendaFocusCard(
                    agenda = agenda,
                    onOpenTimetable = { onOpen(Route.Timetable) },
                    onOpenJw = { onOpen(Route.Jw) },
                    onOpenImport = { onOpen(Route.Import) },
                )
            }

            item(key = "today_status") {
                TodayStatusCard(
                    items = digest.statusItems,
                    onOpen = onOpen,
                )
            }

            if (digest.previewCourses.isNotEmpty()) {
                item(key = "today_courses") {
                    TodayCoursesCard(
                        agenda = agenda,
                        courses = digest.previewCourses,
                        remainingCount = digest.remainingCourseCount,
                        onOpenTimetable = { onOpen(Route.Timetable) },
                    )
                }
            }

            item(key = "quick_services") {
                QuickServicesCard(
                    apps = HOME_QUICK_APPS,
                    onPick = openQuickApp,
                )
            }

            item(key = "campus_pulse") {
                CampusPulseCard(
                    utilityText = digest.utilityText,
                    weather = wx,
                    weatherBusy = vm.weatherBusy,
                    weatherFailed = weatherFailed,
                    weatherOpen = weatherOpen,
                    onToggleWeather = {
                        if (wx == null) {
                            weatherAttempted = true
                            vm.refreshWeather()
                        } else {
                            weatherOpen = !weatherOpen
                        }
                    },
                    onRefreshWeather = {
                        weatherAttempted = true
                        vm.refreshWeather()
                    },
                    onOpenUtilities = { onOpen(Route.PerfectCampus) },
                )
            }
        }
    }
}

private fun buildHomeDigest(data: AppData, now: LocalDateTime, agenda: DailyAgenda): HomeDigest {
    val nowMs = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    // 1. 作业状态
    val pending = TimeUtils.pendingAssignments(data)
    val workUnsynced = data.assignments.isEmpty() && !data.chaoxingLoggedIn && data.cxLastSync == 0L
    val overdueList = pending.filter { it.dueAt in 1L..nowMs }
    val upcomingDue = pending.filter { it.dueAt > nowMs }.minByOrNull { it.dueAt }
    val soonWork = upcomingDue?.let { it.dueAt - nowMs in 0L..86_400_000L } == true

    val workBadge = when {
        overdueList.isNotEmpty() -> "逾期 ${overdueList.size} 项"
        pending.isNotEmpty() -> "${pending.size} 项未交"
        workUnsynced -> "待同步"
        else -> "已完成"
    }
    val workDetail = when {
        overdueList.isNotEmpty() -> {
            val first = overdueList.minByOrNull { it.dueAt } ?: overdueList.first()
            "${first.title} · 已逾期，请尽快处理"
        }
        upcomingDue != null -> "${upcomingDue.title} · ${TimeUtils.countdown(upcomingDue.dueAt, nowMs)}"
        pending.isNotEmpty() -> "${pending.first().title} · 截止时间待定"
        workUnsynced -> "登录学习通后同步实时作业与截止时间"
        else -> "当前没有未交作业，可查看全部记录"
    }
    val workTone = when {
        overdueList.isNotEmpty() -> StatusTone.DANGER
        soonWork -> StatusTone.PINK
        pending.isNotEmpty() -> StatusTone.NORMAL
        workUnsynced -> StatusTone.AMBER
        else -> StatusTone.SUCCESS
    }
    val workRoute = if (workUnsynced) Route.Chaoxing else Route.Assignments

    // 2. 考试状态
    val examUnsynced = data.exams.isEmpty() && !data.jwLoggedIn && data.jwLastSync == 0L && data.cxLastSync == 0L
    val nextExam = data.exams.mapNotNull { exam ->
        val start = TimeUtils.examDateTime(exam.date, exam.start) ?: return@mapNotNull null
        val end = TimeUtils.examDateTime(exam.date, exam.end)
        if (end?.let { it <= now } ?: (start < now)) null else Triple(start, end, exam)
    }.minByOrNull { it.first }
    val examOngoing = nextExam != null && !nextExam.first.isAfter(now)
    val examSoon = nextExam?.let {
        Duration.between(now, it.first).toMillis() in 0L..86_400_000L
    } == true

    val examBadge = when {
        examOngoing -> "进行中"
        nextExam != null && examSoon -> "临近"
        nextExam != null -> "待考"
        examUnsynced -> "待同步"
        else -> "暂无"
    }
    val examDetail = when {
        nextExam != null -> {
            val (start, _, exam) = nextExam
            val roomPart = if (exam.room.isBlank()) "" else " · ${exam.room}"
            "${exam.name} · ${TimeUtils.cnDateTime(start)}$roomPart"
        }
        examUnsynced -> "登录正方教务后同步考试时间与考场"
        else -> "暂无待考科目，可查看全部安排"
    }
    val examTone = when {
        examOngoing || examSoon -> StatusTone.AMBER
        nextExam != null -> StatusTone.NORMAL
        examUnsynced -> StatusTone.AMBER
        else -> StatusTone.MUTED
    }
    val examRoute = if (nextExam == null && examUnsynced) Route.Jw else Route.Exams

    // 3. 快递状态
    val pickupCount = data.parcels.count { it.status == "PICKUP" }
    val problemCount = data.parcels.count { it.status == "PROBLEM" || it.status == "RETURN" }
    val movingCount = data.parcels.count { it.moving() }
    val parcelBadge = when {
        problemCount > 0 -> "$problemCount 件异常"
        pickupCount > 0 -> "$pickupCount 件待取"
        movingCount > 0 -> "$movingCount 件在途"
        data.parcels.isNotEmpty() -> "已签收"
        else -> "暂无"
    }
    val parcelTone = when {
        problemCount > 0 -> StatusTone.DANGER
        pickupCount > 0 -> StatusTone.PINK
        movingCount > 0 -> StatusTone.NORMAL
        else -> StatusTone.MUTED
    }
    val parcelDetail = agenda.parcels.ifBlank { "暂无包裹记录，轻触添加或同步单号" }

    val statusItems = listOf(
        HomeStatusItem("work", "今日作业", workDetail, workBadge, Icons.Outlined.MenuBook, workTone, workRoute),
        HomeStatusItem("exam", "考试安排", examDetail, examBadge, Icons.Outlined.School, examTone, examRoute),
        HomeStatusItem("parcel", "快递状态", parcelDetail, parcelBadge, Icons.Outlined.LocalShipping, parcelTone, Route.Express),
    )

    // 4. 今日课程预览（优先从当前或下一节开始展示，最多 3 节）
    val startIdx = agenda.highlight?.let { hi -> agenda.today.indexOf(hi).takeIf { it >= 0 } } ?: 0
    val orderedToday = if (startIdx > 0) agenda.today.drop(startIdx) else agenda.today
    val preview = orderedToday.take(3)
    val remaining = (agenda.today.size - preview.size).coerceAtLeast(0)

    // 5. 水电摘要
    val electric = data.wanxiaoEnergy.meter(0)
    val water = data.wanxiaoEnergy.meter(1)
    val utilityText = when {
        electric != null || water != null -> listOfNotNull(
            electric?.let { "电余量 ${trimNumber(it.odd)} kWh" },
            water?.let { "水余量 ${trimNumber(it.odd)} t" },
        ).joinToString(" · ")
        data.hotWater.room.isNotBlank() || data.hotWater.updatedAt.isNotBlank() || data.hotWater.bills.isNotEmpty() ->
            "热水余额 ¥${"%.2f".format(data.hotWater.balance)} · ${data.hotWater.room.ifBlank { "房间未填写" }}"
        else -> "登录完美校园后查看水电余量与账单"
    }

    return HomeDigest(
        statusItems = statusItems,
        previewCourses = preview,
        remainingCourseCount = remaining,
        utilityText = utilityText,
    )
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
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = t.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UserAvatar(nickname, avatarUri, t.spacing.touch, ring = false, onClick = onProfile)
        Column(Modifier.weight(1f).padding(horizontal = t.spacing.md)) {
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
                lineHeight = 17.sp,
                color = p.textDim,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onAnnouncement, modifier = Modifier.size(t.spacing.touch)) {
            Icon(Icons.Outlined.Campaign, contentDescription = "校园公告", tint = p.accent)
        }
    }
}

@Composable
private fun ServiceSearch(query: String, onQuery: (String) -> Unit) {
    val p = PtuTheme.palette
    PtuTextField(
        value = query,
        onValueChange = onQuery,
        placeholder = "搜索图书馆、教务、空教室、校园网、今日校园、快递…",
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = p.textDim) },
        trailingIcon = if (query.isEmpty()) null else {
            {
                IconButton(onClick = { onQuery("") }) {
                    Icon(Icons.Outlined.Close, contentDescription = "清除搜索", tint = p.textDim)
                }
            }
        },
    )
}

@Composable
private fun SearchResultCard(results: List<QuickApp>, onPick: (QuickApp) -> Unit) {
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
        results.forEachIndexed { index, app ->
            if (index > 0) GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
            PtuListRow(
                title = app.label,
                subtitle = app.subtitle,
                leadingIcon = app.icon,
                onClick = { onPick(app) },
            )
        }
    }
}

@Composable
private fun AgendaFocusCard(
    agenda: DailyAgenda,
    onOpenTimetable: () -> Unit,
    onOpenJw: () -> Unit,
    onOpenImport: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val running = agenda.heading == "正在上课"
    val hasCourse = agenda.highlight != null
    val badgeText = when {
        agenda.importNeeded -> "待导入"
        running -> "正在上课"
        hasCourse -> "下一节"
        agenda.today.isEmpty() -> "今日无课"
        else -> "今日已完"
    }
    val (badgeTint, badgeBg) = when {
        agenda.importNeeded -> p.pink to p.pinkSoft
        running -> p.green to p.greenSoft
        hasCourse -> p.accent to p.accentSoft
        else -> p.textDim to p.surfaceAlt
    }

    PtuCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = if (agenda.importNeeded) null else onOpenTimetable,
        padding = PaddingValues(t.spacing.lg),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(t.spacing.md),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(t.radii.medium))
                    .background(badgeBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (agenda.importNeeded) Icons.Outlined.Add else Icons.Outlined.EventNote,
                    contentDescription = null,
                    tint = badgeTint,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    "${agenda.day} · ${agenda.clock}",
                    color = p.textDim,
                    fontSize = t.type.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    agenda.week,
                    color = p.accent,
                    fontSize = t.type.caption,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            PtuStatusBadge(text = badgeText, tint = badgeTint, containerColor = badgeBg)
        }

        Spacer(Modifier.height(t.spacing.md))

        Text(
            text = agenda.title,
            fontSize = t.type.title,
            lineHeight = 31.sp,
            color = p.text,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        val detailLine = when {
            agenda.importNeeded -> "登录正方教务一键同步，或通过文件导入安排本周课程"
            agenda.details.isNotBlank() -> agenda.details
            agenda.today.isEmpty() -> "今天没有安排课程，轻触查看本周课表"
            else -> "今日全部课程已结束，轻触查看明日安排"
        }
        Text(
            text = detailLine,
            color = p.textDim,
            fontSize = t.type.body,
            lineHeight = 21.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = t.spacing.xs),
        )

        if (running) {
            LinearProgressIndicator(
                progress = { agenda.progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = t.spacing.md)
                    .height(6.dp)
                    .clip(RoundedCornerShape(50)),
                color = p.green,
                trackColor = p.greenSoft,
            )
        }

        Spacer(Modifier.height(t.spacing.md))

        if (agenda.importNeeded) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
            ) {
                Button(
                    onClick = onOpenJw,
                    modifier = Modifier.weight(1f).heightIn(min = t.spacing.touch),
                    shape = RoundedCornerShape(t.radii.medium),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                ) {
                    Text("教务同步", fontSize = t.type.caption, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onOpenImport,
                    modifier = Modifier.weight(1f).heightIn(min = t.spacing.touch),
                    shape = RoundedCornerShape(t.radii.medium),
                    border = BorderStroke(1.dp, p.line),
                ) {
                    Text("导入文件", color = p.text, fontSize = t.type.caption, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
            ) {
                Text(
                    "查看完整课表",
                    color = p.accent,
                    fontSize = t.type.caption,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Icon(
                    Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = p.accent,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun TodayStatusCard(
    items: List<HomeStatusItem>,
    onOpen: (Route) -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
        Text(
            "今日动态",
            color = p.text,
            fontSize = t.type.section,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = t.spacing.lg, vertical = t.spacing.sm),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        items.forEachIndexed { index, item ->
            if (index > 0) GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
            val (tint, bg) = statusColors(item.tone)
            PtuListRow(
                title = item.title,
                subtitle = item.subtitle,
                leadingIcon = item.icon,
                onClick = { onOpen(item.route) },
                trailing = {
                    PtuStatusBadge(text = item.badge, tint = tint, containerColor = bg)
                },
            )
        }
    }
}

@Composable
private fun statusColors(tone: StatusTone): Pair<Color, Color> {
    val p = PtuTheme.palette
    return when (tone) {
        StatusTone.NORMAL -> p.accent to p.accentSoft
        StatusTone.SUCCESS -> p.green to p.greenSoft
        StatusTone.AMBER -> p.amber to p.amberSoft
        StatusTone.PINK -> p.pink to p.pinkSoft
        StatusTone.DANGER -> p.danger to p.dangerSoft
        StatusTone.MUTED -> p.textDim to p.surfaceAlt
    }
}

@Composable
private fun TodayCoursesCard(
    agenda: DailyAgenda,
    courses: List<Course>,
    remainingCount: Int,
    onOpenTimetable: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
        PtuListRow(
            title = "今日课程",
            subtitle = "共 ${agenda.today.size} 节 · ${agenda.week}",
            leadingIcon = Icons.Outlined.CalendarMonth,
            onClick = onOpenTimetable,
            trailing = {
                Text("全部", color = p.accent, fontSize = t.type.caption, fontWeight = FontWeight.SemiBold)
            },
        )
        courses.forEach { course ->
            GlassDivider(Modifier.padding(horizontal = t.spacing.lg))
            val active = course == agenda.highlight
            val startText = agenda.periodTimes.getOrNull(course.startPeriod - 1)?.first.orEmpty()
            val endText = agenda.periodTimes.getOrNull(course.endPeriod - 1)?.second.orEmpty()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable(onClick = onOpenTimetable)
                    .padding(horizontal = t.spacing.lg, vertical = t.spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
            ) {
                Column(
                    modifier = Modifier.widthIn(min = 52.dp),
                    horizontalAlignment = Alignment.Start,
                ) {
                    Text(
                        startText.ifBlank { "第${course.startPeriod}节" },
                        color = if (active) p.accent else p.text,
                        fontSize = t.type.caption,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                    )
                    if (endText.isNotBlank()) {
                        Text(
                            endText,
                            color = p.textDim,
                            fontSize = t.type.eyebrow,
                            maxLines = 1,
                        )
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        course.name,
                        color = p.text,
                        fontSize = t.type.body,
                        lineHeight = 20.sp,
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
                    val running = agenda.heading == "正在上课"
                    PtuStatusBadge(
                        text = agenda.heading,
                        tint = if (running) p.green else p.accent,
                        containerColor = if (running) p.greenSoft else p.accentSoft,
                    )
                }
            }
        }
        if (remainingCount > 0) {
            GlassDivider(Modifier.padding(horizontal = t.spacing.lg))
            TextButton(
                onClick = onOpenTimetable,
                modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
            ) {
                Text("还有 $remainingCount 节，查看完整课表", color = p.accent, fontSize = t.type.caption, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun QuickServicesCard(
    apps: List<QuickApp>,
    onPick: (QuickApp) -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val fontScale = LocalDensity.current.fontScale
    val columns = when {
        fontScale >= 1.35f -> 2
        fontScale > 1.15f -> 3
        else -> 4
    }
    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(t.spacing.md)) {
        Text(
            "常用服务",
            color = p.text,
            fontSize = t.type.section,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = t.spacing.xs, vertical = t.spacing.xs),
            maxLines = 1,
        )
        Spacer(Modifier.height(t.spacing.xs))
        apps.chunked(columns).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(t.spacing.xs),
            ) {
                row.forEach { app ->
                    val (tint, bg) = when (app.accent) {
                        ServiceAccent.BLUE -> p.accent to p.accentSoft
                        ServiceAccent.TEAL -> p.green to p.greenSoft
                        ServiceAccent.PINK -> p.pink to p.pinkSoft
                        ServiceAccent.AMBER -> p.amber to p.amberSoft
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 84.dp)
                            .clip(RoundedCornerShape(t.radii.medium))
                            .clickable { onPick(app) }
                            .padding(horizontal = t.spacing.xs, vertical = t.spacing.sm),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(t.radii.medium))
                                .background(bg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(app.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.height(t.spacing.xs))
                        Text(
                            app.label,
                            fontSize = t.type.caption,
                            lineHeight = 16.sp,
                            color = p.text,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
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
private fun CampusPulseCard(
    utilityText: String,
    weather: com.ptu.campus.data.WeatherNow?,
    weatherBusy: Boolean,
    weatherFailed: Boolean,
    weatherOpen: Boolean,
    onToggleWeather: () -> Unit,
    onRefreshWeather: () -> Unit,
    onOpenUtilities: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
        Text(
            "校园此刻",
            color = p.text,
            fontSize = t.type.section,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = t.spacing.lg, vertical = t.spacing.sm),
            maxLines = 1,
        )
        PtuListRow(
            title = "宿舍水电",
            subtitle = utilityText,
            leadingIcon = Icons.Outlined.WaterDrop,
            onClick = onOpenUtilities,
        )
        GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
        PtuListRow(
            title = "莆田天气",
            subtitle = when {
                weatherBusy && weather == null -> "正在获取莆田实时天气…"
                weather != null -> "${WeatherClient.describe(weather.code)} · ${weather.temp.toInt()}° · 体感 ${weather.feelsLike.toInt()}°"
                weatherFailed -> "网络获取失败，请检查连接后轻触重试"
                else -> "暂无天气数据，轻触获取"
            },
            onClick = onToggleWeather,
            trailing = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(t.spacing.xs),
                ) {
                    when {
                        weather != null -> {
                            WeatherGlyph(weather.code, Modifier.size(24.dp))
                            Icon(
                                imageVector = if (weatherOpen) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                                contentDescription = if (weatherOpen) "收起天气" else "展开近三日天气",
                                tint = p.textDim,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        weatherFailed -> {
                            PtuStatusBadge(
                                text = "重试",
                                tint = p.danger,
                                containerColor = p.dangerSoft,
                                icon = Icons.Outlined.Refresh,
                            )
                        }
                        else -> {
                            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = p.textDim, modifier = Modifier.size(22.dp))
                        }
                    }
                }
            },
        )
        PtuFadeSlide(visible = weatherOpen && weather != null) {
            weather?.let { wx ->
                val updatedLabel = remember(wx.updatedAt) {
                    if (wx.updatedAt <= 0L) "" else Instant.ofEpochMilli(wx.updatedAt)
                        .atZone(ZoneId.systemDefault())
                        .toLocalTime()
                        .format(HM_FORMATTER)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = t.spacing.lg)
                        .padding(bottom = t.spacing.md),
                ) {
                    GlassDivider(Modifier.padding(bottom = t.spacing.sm))
                    Text(
                        "湿度 ${wx.humidity}% · 风速 ${wx.windKph.toInt()} km/h" +
                            if (updatedLabel.isNotBlank()) " · 更新于 $updatedLabel" else "",
                        color = p.text,
                        fontSize = t.type.caption,
                        lineHeight = 18.sp,
                    )
                    wx.days.take(3).forEach { day ->
                        TimeUtils.parseDate(day.date)?.let { date ->
                            Text(
                                "${TimeUtils.cnDate(date)} · ${WeatherClient.describe(day.code)} · ${day.low.toInt()}°–${day.high.toInt()}°",
                                color = p.textDim,
                                fontSize = t.type.caption,
                                lineHeight = 20.sp,
                                modifier = Modifier.padding(top = t.spacing.xs),
                            )
                        }
                    }
                    TextButton(
                        onClick = onRefreshWeather,
                        modifier = Modifier.heightIn(min = t.spacing.touch).padding(top = t.spacing.xs),
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, tint = p.accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(t.spacing.xs))
                        Text(
                            if (weatherBusy) "正在更新…" else "刷新天气",
                            color = p.accent,
                            fontSize = t.type.caption,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

private fun trimNumber(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else "%.1f".format(value)
