package com.ptu.campus.ui.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Assignment
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.EventNote
import androidx.compose.material.icons.rounded.EventBusy
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.AppData
import com.ptu.campus.data.Course
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.UserAvatar
import com.ptu.campus.ui.rememberForegroundMinuteTick
import com.ptu.campus.util.TimeUtils
import com.ptu.campus.util.TodoEntry
import com.ptu.campus.util.TodoKind
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 今天（V2）：与参考稿（iOS 五页稿第一屏）逐像素对齐的版式。
 *
 * 自上而下：头像 + 昵称 / 通知气泡 →「今天」大标题 + 右侧日期 → 搜索框 →
 * 课程卡（今日无课 + 下一节课）/ 最新动态（作业·考试·快递三项，与参考稿同序）→ 常用服务卡片 → 悬浮底栏。
 * 「最新动态」放在「常用服务」之前：参考稿就是这个顺序，这里不再自创。
 * 所有数值来自本机真实数据，没有数据时如实显示空态文案，不写死示例。
 */
@Composable
fun V2TodayPage(vm: AppViewModel, onOpen: (Route) -> Unit, onSelectTab: (Int) -> Unit) {
    val p = v2Palette()
    val data = vm.data
    val now = rememberForegroundMinuteTick()
    val today = now.toLocalDate()
    var query by rememberSaveable { mutableStateOf("") }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val next = remember(data, now) { V2Logic.nextClass(data, now) }
    val todayCourses = remember(data, today) { TimeUtils.coursesOn(data, today) }
    val pending = remember(data.assignments) { V2Logic.pendingAssignments(data) }
    val nearestDue = remember(data.assignments) { V2Logic.nearestAssignmentDue(data) }
    val upcomingExams = remember(data.exams, now) { V2Logic.upcomingExams(data, epochOf(now)) }
    val nearestExam = remember(data.exams, now) { V2Logic.nearestExam(data, epochOf(now)) }
    val q = query.trim()
    // 远程配置读在组合里（Compose 状态）：冷启动网络拉取完成后本页自动重组。
    val remoteConfig = com.ptu.campus.remote.remoteConfig()
    // 首页搜索同样受功能开关约束：被关掉的服务不能被搜出来。
    val searchServices = remember(q, remoteConfig) {
        V2Catalog.search(q).filter { com.ptu.campus.remote.RemoteFeatureGate.isVisible(remoteConfig, it) }
    }
    val searchCourses = remember(q, data.courses) {
        if (q.isEmpty()) emptyList() else data.courses.filter {
            it.name.contains(q, ignoreCase = true) || it.teacher.contains(q, ignoreCase = true) || it.room.contains(q, ignoreCase = true)
        }.distinctBy { it.name + "|" + it.room }
    }
    val searchTodos = remember(q, data.assignments, data.exams, now) {
        if (q.isEmpty()) emptyList() else V2Logic.todoEntries(data, epochOf(now)).filter {
            it.title.contains(q, ignoreCase = true) || it.course.contains(q, ignoreCase = true)
        }.take(6)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(
            start = V2Metrics.hMargin,
            end = V2Metrics.hMargin,
            top = 2.dp,
            bottom = V2Metrics.contentClearance + navBottom,
        ),
    ) {
        item(key = "today_header") {
            TodayHeader(
                nickname = data.nickname,
                avatarUri = data.avatarUri,
                onNotice = { vm.loadAnnouncement(true) },
                onAvatar = { onSelectTab(V2Tab.ME) },
                modifier = Modifier.padding(bottom = 10.dp),
            )
        }
        item(key = "today_search") {
            V2SearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "搜索图书馆、教务、空教室…",
                trailingIcon = Icons.Rounded.QrCodeScanner,
                trailingDescription = "扫码",
                onTrailing = { vm.note("扫码还没有接入：当前版本没有通用的二维码扫描入口，可在各服务页内使用对应的扫码能力。") },
                modifier = Modifier.padding(bottom = 14.dp),
            )
        }

        if (q.isNotEmpty()) {
            item(key = "today_search_results") {
                TodaySearchResults(
                    query = q,
                    data = data,
                    services = searchServices,
                    courses = searchCourses,
                    todos = searchTodos,
                    onOpen = onOpen,
                    onSelectTab = onSelectTab,
                )
            }
        } else {
            item(key = "today_course_card") {
                TodayCourseCard(
                    data = data,
                    next = next,
                    todayCourses = todayCourses,
                    now = now,
                    onOpenTimetable = { onOpen(Route.Timetable) },
                    onImport = { onOpen(Route.Import) },
                    modifier = Modifier.padding(bottom = 26.dp),
                )
            }
            item(key = "today_updates") {
                Column(Modifier.padding(bottom = 26.dp)) {
                    V2SectionHeader(title = "最新动态", modifier = Modifier.padding(bottom = 8.dp))
                    V2Card(padding = PaddingValues(vertical = 0.dp)) {
                        TodayUpdateRow(
                            icon = Icons.Rounded.Assignment,
                            color = p.blue,
                            title = "作业",
                            subtitle = when {
                                pending.isEmpty() -> "暂无未交作业"
                                else -> {
                                    val first = pending.minByOrNull { if (it.dueAt > 0L) it.dueAt else Long.MAX_VALUE }
                                    val left = first?.dueAt?.let { dueCountdown(it, now) }
                                    listOfNotNull(first?.title?.take(18), left).joinToString(" · ").ifBlank { "有作业待提交" }
                                }
                            },
                            trailing = if (pending.isNotEmpty()) "${pending.size} 项未交" else "",
                            trailingChevron = true,
                            onClick = { onOpen(Route.Assignments) },
                        )
                        V2RowDivider()
                        TodayUpdateRow(
                            icon = Icons.Rounded.Schedule,
                            color = p.orange,
                            title = "考试",
                            subtitle = nearestExam?.let { e ->
                                val t = com.ptu.campus.util.TodoAggregator.examEpoch(e)
                                val whenText = if (t > 0L) "${V2Logic.monthDay(t)} ${V2Logic.timeHm(V2Logic.timeOf(t))}" else e.date
                                "${e.name} · $whenText"
                            } ?: if (data.exams.isEmpty()) "暂无考试安排" else "暂无待考科目",
                            trailing = if (upcomingExams.isNotEmpty()) "待考" else "",
                            trailingChevron = true,
                            onClick = { onOpen(Route.Exams) },
                        )
                        V2RowDivider()
                        TodayUpdateRow(
                            icon = Icons.Rounded.LocalShipping,
                            color = p.indigo,
                            title = "快递物流",
                            subtitle = V2Logic.parcelLine(data),
                            trailing = "",
                            trailingChevron = true,
                            onClick = { onOpen(Route.Express) },
                        )
                    }
                }
            }
            item(key = "today_services") {
                Column {
                    V2SectionHeader(
                        title = "常用服务",
                        action = "全部",
                        onAction = { onSelectTab(V2Tab.SERVICES) },
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    V2Card(padding = PaddingValues(vertical = 14.dp, horizontal = 2.dp)) {
                        Row(Modifier.fillMaxWidth()) {
                            // 首页入口与服务页共用同一份功能开关：服务页隐藏的这里也隐藏。
                            V2Catalog.homeRow
                                .filter {
                                    com.ptu.campus.remote.RemoteFeatureGate.isVisible(remoteConfig, it)
                                }
                                .forEach { svc ->
                                TodayServiceItem(svc, Modifier.weight(1f)) { onOpen(svc.route) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun epochOf(now: LocalDateTime): Long =
    now.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

private val SELECTED_DAY = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)

/** 参考稿右上角：「12月20日 星期日」——没有「·」，也没有周次。 */
private fun selectedDayLine(today: LocalDate): String {
    val weekday = TimeUtils.WEEKDAY_CN[today.dayOfWeek.value - 1]
    return "${today.format(SELECTED_DAY)} 星期$weekday"
}

/** 「剩 36 天」/「今天截止」/「已过期」。 */
private fun dueCountdown(dueAt: Long, now: LocalDateTime): String {
    val due = V2Logic.dateOf(dueAt)
    val days = java.time.temporal.ChronoUnit.DAYS.between(now.toLocalDate(), due)
    return when {
        days > 0L -> "剩 $days 天"
        days == 0L -> "今天截止"
        else -> "已过期 ${-days} 天"
    }
}

@Composable
private fun TodayHeader(
    nickname: String,
    avatarUri: String,
    onNotice: () -> Unit,
    onAvatar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = v2Palette()
    val today = rememberForegroundMinuteTick().toLocalDate()
    Column(modifier.fillMaxWidth()) {
        // 第一行：左头像 + 昵称（参考稿的角标行），右通知气泡。
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clip(CircleShape).clickable(onClick = onAvatar)) {
                UserAvatar(name = nickname, avatarUri = avatarUri, size = 30.dp, ring = false)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                nickname.ifBlank { "同学" },
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            V2IconButton(Icons.Rounded.Notifications, "通知与公告", onClick = onNotice, badge = 0, dot = true)
        }
        Spacer(Modifier.height(2.dp))
        // 第二行：大标题 + 右侧日期（基线对齐，日期贴右）。
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text("今天", fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, color = p.text, modifier = Modifier.weight(1f))
            Text(
                selectedDayLine(today),
                fontSize = V2Metrics.captionSp,
                color = p.secondary,
                maxLines = 1,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
    }
}

/**
 * 首卡（参考稿形态）：
 * 第一行「📅 今日无课 / 第16周」（有课则「今日 N 节课」+「正在上课」，图标随状态换色）；
 * 第二行左侧「明天 + 10:05」大号时间，右侧蓝色竖条 + 课程名 + 教室 + 箭头。
 */
@Composable
private fun TodayCourseCard(
    data: AppData,
    next: V2NextClass?,
    todayCourses: List<Course>,
    now: LocalDateTime,
    onOpenTimetable: () -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = v2Palette()
    val today = now.toLocalDate()
    val ongoing = next != null && V2Logic.isOngoing(next, now)
    val remainingToday = todayCourses.count { c ->
        val end = TimeUtils.periodEnd(c.endPeriod, data)
        end != null && end > now.toLocalTime()
    }
    val week = TimeUtils.currentWeek(data)
    val (statusText, statusColor) = when {
        data.courses.isEmpty() -> "还没有课程" to p.tertiary
        ongoing -> "正在上课" to p.blue
        remainingToday > 0 -> "今日 $remainingToday 节课" to p.blue
        else -> "今日无课" to p.red
    }

    V2Card(modifier = modifier, padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(statusColor.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (remainingToday > 0 || ongoing) Icons.Rounded.Schedule else Icons.Rounded.EventBusy,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(16.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(statusText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.weight(1f))
            Text("第${week}周", fontSize = V2Metrics.captionSp, color = p.secondary, maxLines = 1)
        }
        Spacer(Modifier.height(14.dp))
        if (next != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenTimetable)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.width(96.dp)) {
                    Text(
                        V2Logic.relativeDay(next.date, today),
                        fontSize = V2Metrics.captionSp,
                        fontWeight = FontWeight.Medium,
                        color = p.secondary,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        V2Logic.timeHm(next.start),
                        fontSize = 30.sp,
                        lineHeight = 34.sp,
                        fontWeight = FontWeight.Bold,
                        color = p.text,
                        maxLines = 1,
                    )
                }
                Box(Modifier.width(3.dp).height(42.dp).clip(RoundedCornerShape(2.dp)).background(p.accent))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        next.course.name,
                        fontSize = 17.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = p.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        next.course.room.ifBlank { "教室待定" },
                        fontSize = V2Metrics.captionSp,
                        color = p.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.tertiary, modifier = Modifier.size(20.dp))
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = if (data.courses.isEmpty()) onImport else onOpenTimetable)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (data.courses.isEmpty()) "导入或添加课表后，这里显示下一节课" else "本学期已没有后续课程",
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = p.secondary,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (data.courses.isEmpty()) "去导入课表" else "打开日程回看",
                        fontSize = V2Metrics.captionSp,
                        fontWeight = FontWeight.SemiBold,
                        color = p.accent,
                    )
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.tertiary, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** 服务卡里的一格：参考稿是「彩色实心图标 + 深色文字」，没有白色方块底。 */
@Composable
private fun TodayServiceItem(svc: V2Service, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = v2Palette()
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(svc.icon, contentDescription = null, tint = svc.color, modifier = Modifier.size(27.dp))
        Spacer(Modifier.height(8.dp))
        Text(
            svc.label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = p.text,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 动态行（参考稿）：圆底彩色图标 + 标题 + 副标题 + 右侧蓝色短文案 + 灰箭头。
 * 参考稿里图标是「圆形浅色底 + 同色实心符号」，标题与副标题都是左对齐两行。
 */
@Composable
private fun TodayUpdateRow(
    icon: ImageVector,
    color: Color,
    title: String,
    subtitle: String,
    trailing: String,
    trailingChevron: Boolean,
    onClick: () -> Unit,
) {
    val p = v2Palette()
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 62.dp).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(34.dp).clip(CircleShape).background(color),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = p.text, maxLines = 1)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, fontSize = 13.sp, color = p.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailing.isNotBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(trailing, fontSize = V2Metrics.captionSp, fontWeight = FontWeight.Medium, color = p.accent, maxLines = 1)
        }
        if (trailingChevron) {
            Spacer(Modifier.width(2.dp))
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.tertiary, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun TodaySearchResults(
    query: String,
    data: AppData,
    services: List<V2Service>,
    courses: List<Course>,
    todos: List<TodoEntry>,
    onOpen: (Route) -> Unit,
    onSelectTab: (Int) -> Unit,
) {
    val p = v2Palette()
    Column(Modifier.fillMaxWidth()) {
        if (services.isEmpty() && courses.isEmpty() && todos.isEmpty()) {
            V2Card(padding = PaddingValues(vertical = 6.dp)) {
                V2EmptyState(
                    icon = Icons.Rounded.QrCodeScanner,
                    title = "没有找到「$query」",
                    message = "试试课程名、老师、教室，或者服务名称（图书馆、空教室、快递…）。",
                )
            }
        }
        if (services.isNotEmpty()) {
            Text("服务", fontSize = V2Metrics.captionSp, fontWeight = FontWeight.SemiBold, color = p.secondary, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
            V2Card(padding = PaddingValues(vertical = 2.dp), modifier = Modifier.padding(bottom = 16.dp)) {
                services.take(8).forEachIndexed { i, svc ->
                    if (i > 0) V2RowDivider()
                    V2ListRow(
                        title = svc.label,
                        subtitle = svc.subtitle,
                        icon = svc.icon,
                        iconColor = svc.color,
                        onClick = { onOpen(svc.route) },
                    )
                }
            }
        }
        if (courses.isNotEmpty()) {
            Text("课程", fontSize = V2Metrics.captionSp, fontWeight = FontWeight.SemiBold, color = p.secondary, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
            V2Card(padding = PaddingValues(vertical = 2.dp), modifier = Modifier.padding(bottom = 16.dp)) {
                courses.take(6).forEachIndexed { i, c ->
                    if (i > 0) V2RowDivider()
                    V2ListRow(
                        title = c.name,
                        subtitle = "周${TimeUtils.WEEKDAY_CN.getOrElse(c.weekday - 1) { "?" }} · ${TimeUtils.courseTimeLabel(c, data)} · ${c.room.ifBlank { "教室待定" }}",
                        icon = Icons.Rounded.Schedule,
                        iconColor = v2CourseBaseFor(c.name),
                        onClick = { onSelectTab(V2Tab.SCHEDULE) },
                    )
                }
            }
        }
        if (todos.isNotEmpty()) {
            Text("待办", fontSize = V2Metrics.captionSp, fontWeight = FontWeight.SemiBold, color = p.secondary, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
            V2Card(padding = PaddingValues(vertical = 2.dp)) {
                todos.forEachIndexed { i, e ->
                    if (i > 0) V2RowDivider()
                    V2ListRow(
                        title = e.title,
                        subtitle = "${e.course} · ${V2Logic.todoDateLine(e)}",
                        icon = if (e.kind == TodoKind.EXAM) Icons.Rounded.EventNote else Icons.Rounded.Assignment,
                        iconColor = if (e.kind == TodoKind.EXAM) p.orange else p.blue,
                        onClick = { onSelectTab(V2Tab.TODO) },
                    )
                }
            }
        }
    }
}
