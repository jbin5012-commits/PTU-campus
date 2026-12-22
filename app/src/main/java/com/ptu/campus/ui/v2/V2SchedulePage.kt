package com.ptu.campus.ui.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.AppData
import com.ptu.campus.data.Course
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PeriodTimesDialog
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.rememberForegroundMinuteTick
import com.ptu.campus.util.TimeUtils
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs

/**
 * 日程（V2）：与参考稿逐块对齐。
 *
 * 版式：左上「‹ 2026年」胶囊 + 右上「校历」胶囊与加号气泡；「12月」大标题 + 右侧「‹ 本周 ›」；
 * 「第16周 ˅」+ 右侧「双周 · 紫霄校区」；表头首列是列表图标，其余是「一 二 三 …」与日期，
 * 今天用红色实心圆；网格无卡片底色，只有浅灰细线，左列「08:20 / 1」竖排时间，
 * 午休用虚线分隔、晚间行标「晚课」；课程块是同色系浅底 + 左侧 3dp 实色条，文字用同色深色。
 */
@Composable
fun V2SchedulePage(vm: AppViewModel, onOpen: (Route) -> Unit) {
    val data = vm.data
    val now = rememberForegroundMinuteTick()
    val today = now.toLocalDate()
    val currentWeek = remember(data.semesterStart, data.totalWeeks) { TimeUtils.currentWeek(data) }
    var week by rememberSaveable { mutableIntStateOf(currentWeek) }
    var manualWhole by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var selected by remember { mutableStateOf<Course?>(null) }
    var editing by remember { mutableStateOf<Course?>(null) }
    var adding by remember { mutableStateOf(false) }
    var weekMenu by remember { mutableStateOf(false) }
    var showPeriods by remember { mutableStateOf(false) }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val safeWeek = week.coerceIn(1, data.totalWeeks.coerceAtLeast(1))
    val monday = remember(data.semesterStart, safeWeek) { TimeUtils.mondayOfWeek(data, safeWeek) }
    val weekCourses = remember(data.courses, safeWeek) { data.courses.filter { it.activeInWeek(safeWeek) } }
    val weekendCourses = weekCourses.filter { it.weekday >= 6 }
    val autoWhole = data.courses.isEmpty() || weekendCourses.isNotEmpty()
    val whole = manualWhole ?: autoWhole
    val days = if (whole) (1..7).toList() else (1..5).toList()

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(
            start = V2Metrics.hMargin,
            end = V2Metrics.hMargin,
            top = 2.dp,
            bottom = V2Metrics.contentClearance + navBottom,
        ),
    ) {
        item(key = "sched_top") {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                SoftChip(onClick = onOpen.let { { onOpen(Route.Calendar) } }) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = null, tint = v2Palette().text, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("${monday.year}年", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = v2Palette().text)
                }
                Spacer(Modifier.weight(1f))
                SoftChip(onClick = { onOpen(Route.Calendar) }) {
                    Text("校历", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = v2Palette().text)
                }
                Spacer(Modifier.width(6.dp))
                SoftCircle(onClick = { adding = true }, description = "添加课程") {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = v2Palette().text, modifier = Modifier.size(21.dp))
                }
            }
        }

        item(key = "sched_title") {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${monday.monthValue}月",
                    fontSize = 34.sp,
                    lineHeight = 40.sp,
                    fontWeight = FontWeight.Bold,
                    color = v2Palette().text,
                    modifier = Modifier.weight(1f),
                )
                WeekPager(
                    label = if (safeWeek == currentWeek) "本周" else "第${safeWeek}周",
                    onPrev = { week = (safeWeek - 1).coerceAtLeast(1) },
                    onNext = { week = (safeWeek + 1).coerceAtMost(data.totalWeeks.coerceAtLeast(1)) },
                    onReset = { week = currentWeek },
                )
            }
        }

        item(key = "sched_week") {
            val p = v2Palette()
            Row(Modifier.fillMaxWidth().heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { weekMenu = true }
                            .padding(vertical = 4.dp)
                            .semantics { contentDescription = "第${safeWeek}周，点击选择周次" },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("第${safeWeek}周", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.text)
                        Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, tint = p.text, modifier = Modifier.size(20.dp))
                    }
                    DropdownMenu(expanded = weekMenu, onDismissRequest = { weekMenu = false }, containerColor = p.card) {
                        for (w in 1..data.totalWeeks.coerceAtLeast(1)) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (w == currentWeek) "第${w}周 · 本周" else "第${w}周",
                                        fontSize = 15.sp,
                                        color = if (w == safeWeek) p.accent else p.text,
                                        fontWeight = if (w == safeWeek) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                },
                                onClick = { week = w; weekMenu = false },
                            )
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                // 节次时间入口放在周次工具条上：与「本周」同一屏，不用先滚完十节网格才能找到。
                SoftChip(onClick = { showPeriods = true }) {
                    Icon(Icons.Rounded.Schedule, contentDescription = null, tint = p.secondary, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("节次时间", fontSize = V2Metrics.captionSp, fontWeight = FontWeight.Medium, color = p.text)
                }
                Spacer(Modifier.weight(1f))
                // 单双周只在窄屏放得下时显示；节次时间入口优先，不与它抢位置。
                Text(
                    listOf(if (safeWeek % 2 == 0) "双周" else "单周", data.campus.ifBlank { "校区未设置" }).joinToString(" · "),
                    fontSize = V2Metrics.captionSp,
                    color = p.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }

        item(key = "sched_grid") {
            ScheduleGrid(
                data = data,
                week = safeWeek,
                monday = monday,
                today = today,
                nowTime = now.toLocalTime(),
                days = days,
                courses = weekCourses,
                onCourseClick = { selected = it },
                onToggleDays = { manualWhole = !whole },
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        if (weekendCourses.isNotEmpty() && !whole) {
            item(key = "sched_hint") {
                val p = v2Palette()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.fill)
                        .clickable { manualWhole = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("周末还有 ${weekendCourses.size} 门课被折叠", fontSize = V2Metrics.captionSp, color = p.text, modifier = Modifier.weight(1f))
                    Text("显示整周", fontSize = V2Metrics.captionSp, fontWeight = FontWeight.SemiBold, color = p.accent)
                }
            }
        }
    }

    val sel = selected
    if (sel != null) {
        CourseDetailDialog(
            course = sel,
            data = data,
            week = safeWeek,
            weekCourses = weekCourses,
            onDismiss = { selected = null },
            onEdit = { editing = sel; selected = null },
            onDelete = { vm.removeCourse(sel.id); selected = null },
        )
    }
    val edit = editing
    if (edit != null) {
        CourseEditorDialog(
            initial = edit,
            data = data,
            onDismiss = { editing = null },
            onSave = { updated ->
                vm.removeCourse(edit.id)
                vm.addCourse(updated)
                editing = null
            },
        )
    }
    if (adding) {
        CourseEditorDialog(
            initial = null,
            data = data,
            defaultWeekday = today.dayOfWeek.value,
            onDismiss = { adding = false },
            onSave = { created ->
                vm.addCourse(created)
                adding = false
            },
        )
    }
    if (showPeriods) {
        PeriodTimesDialog(
            initial = TimeUtils.periodStrings(data),
            onDismiss = { showPeriods = false },
            onSave = { rows ->
                vm.setPeriodTimes(rows)
                showPeriods = false
                vm.note("节次时间已保存")
            },
        )
    }
}

/** 参考稿的白胶囊：无描边、极轻投影。 */
@Composable
private fun SoftChip(onClick: () -> Unit, content: @Composable () -> Unit) {
    val p = v2Palette()
    Row(
        modifier = Modifier
            .heightIn(min = 38.dp)
            .shadow(
                elevation = 4.dp,
                shape = RoundedCornerShape(50),
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (p.dark) 0.5f else 0.06f),
                spotColor = Color.Black.copy(alpha = if (p.dark) 0.5f else 0.05f),
            )
            .clip(RoundedCornerShape(50))
            .background(if (p.dark) Color(0xFF2C2C2E) else Color.White)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun SoftCircle(onClick: () -> Unit, description: String, content: @Composable () -> Unit) {
    val p = v2Palette()
    Box(
        modifier = Modifier
            .size(38.dp)
            .shadow(
                elevation = 4.dp,
                shape = CircleShape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (p.dark) 0.5f else 0.06f),
                spotColor = Color.Black.copy(alpha = if (p.dark) 0.5f else 0.05f),
            )
            .clip(CircleShape)
            .background(if (p.dark) Color(0xFF2C2C2E) else Color.White)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** 「‹ 本周 ›」：两侧箭头翻周，中间文字点回本周。 */
@Composable
private fun WeekPager(label: String, onPrev: () -> Unit, onNext: () -> Unit, onReset: () -> Unit) {
    val p = v2Palette()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier.size(30.dp).clip(CircleShape).clickable(onClick = onPrev).semantics { contentDescription = "上一周" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.ChevronLeft, contentDescription = null, tint = p.text, modifier = Modifier.size(21.dp))
        }
        Text(
            label,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = p.text,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onReset)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
        Box(
            modifier = Modifier.size(30.dp).clip(CircleShape).clickable(onClick = onNext).semantics { contentDescription = "下一周" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.text, modifier = Modifier.size(21.dp))
        }
    }
}

@Composable
private fun ScheduleGrid(
    data: AppData,
    week: Int,
    monday: LocalDate,
    today: LocalDate,
    nowTime: LocalTime,
    days: List<Int>,
    courses: List<Course>,
    onCourseClick: (Course) -> Unit,
    onToggleDays: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = v2Palette()
    val table = remember(data.periodTimes) { TimeUtils.periodTable(data) }
    val periods = table.size
    // 午休：第一个 12:00 之后开始的节次之前插入独立分隔
    val noonIndex = remember(table) {
        val idx = table.indexOfFirst { it.first.isNotBlank() && it.first >= "12:00" }
        if (idx in 1 until periods) idx else -1
    }
    val eveningIndex = remember(table) {
        val idx = table.indexOfFirst { it.first.isNotBlank() && it.first >= "18:00" }
        if (idx in 0 until periods) idx else -1
    }
    val rowH = 50.dp
    val breakH = 18.dp
    val timeColW = 34.dp

    fun yFor(period: Int): Dp {
        val base = rowH * (period - 1)
        val extra = if (noonIndex in 1 until period) breakH else 0.dp
        return base + extra
    }

    val lineColor = if (p.dark) Color(0xFF262628) else Color(0xFFEDEDF1)
    val blocks = remember(courses, days) { layoutBlocks(courses, days) }
    val todayIdx = if (TimeUtils.weekOf(data, today) == week) today.dayOfWeek.value else -1
    val todayColor = if (p.dark) Color(0xFFFF453A) else Color(0xFFF5333F)
    // 当前节次跟着生效节次表走：保存自定义时间后，高亮马上落到新的时段上。
    val currentPeriodIndex = remember(table, nowTime) {
        val cur = nowTime.hour * 60 + nowTime.minute
        table.indexOfFirst { (s, e) ->
            val start = TimeUtils.minutesOf(s)
            val end = TimeUtils.minutesOf(e)
            start != null && end != null && cur in start until end
        }
    }

    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
            Box(
                modifier = Modifier
                    .width(timeColW)
                    .heightIn(min = 46.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onToggleDays)
                    .semantics { contentDescription = if (days.size == 7) "切换为工作日" else "切换为整周" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.FormatListBulleted, contentDescription = null, tint = p.secondary, modifier = Modifier.size(19.dp))
            }
            days.forEach { d ->
                val date = monday.plusDays((d - 1).toLong())
                val isToday = d == todayIdx
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        TimeUtils.WEEKDAY_CN[d - 1],
                        fontSize = 13.sp,
                        color = if (isToday) todayColor else p.secondary,
                        fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    Spacer(Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(if (isToday) todayColor else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "${date.dayOfMonth}",
                            fontSize = 18.sp,
                            lineHeight = 20.sp,
                            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                            color = if (isToday) Color.White else p.text,
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            // 左列：起止时间 + 节次
            Column(Modifier.width(timeColW)) {
                for (i in 1..periods) {
                    val start = table[i - 1].first.ifBlank { "--:--" }
                    val isNowPeriod = todayIdx != -1 && i - 1 == currentPeriodIndex
                    Column(
                        modifier = Modifier
                            .height(rowH)
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isNowPeriod) p.accentSoft else Color.Transparent)
                            .padding(top = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            start,
                            fontSize = 9.sp,
                            lineHeight = 11.sp,
                            color = if (isNowPeriod) p.accent else p.secondary,
                            fontWeight = if (isNowPeriod) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Text(
                            if (i - 1 == eveningIndex) "晚课" else "$i",
                            fontSize = 9.sp,
                            lineHeight = 12.sp,
                            color = if (isNowPeriod) p.accent else p.tertiary,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    if (i == noonIndex) {
                        Box(Modifier.height(breakH), contentAlignment = Alignment.Center) {
                            Text("午休", fontSize = 9.sp, color = p.tertiary, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
            BoxWithConstraints(Modifier.weight(1f)) {
                val colW = maxWidth / days.size
                val totalH = rowH * periods + (if (noonIndex > 0) breakH else 0.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(totalH)
                        .drawBehind {
                            val sw = 1.dp.toPx()
                            // 列线画在「两列之间」：7 天时列宽非整数 dp，用 width/天数 而非累加。
                            val colPx = size.width / days.size
                            for (c in 1 until days.size) {
                                val x = colPx * c
                                drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = sw)
                            }
                            for (r in 1 until periods) {
                                val y = yFor(r + 1).toPx()
                                drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = sw)
                            }
                            // 午休虚线
                            if (noonIndex > 0) {
                                val y = (rowH * noonIndex + breakH * 0.5f).toPx()
                                var x = 0f
                                while (x < size.width) {
                                    drawLine(lineColor, Offset(x, y), Offset((x + 3.dp.toPx()).coerceAtMost(size.width), y), strokeWidth = sw)
                                    x += 6.dp.toPx()
                                }
                            }
                        },
                ) {
                    blocks.forEach { b ->
                        val span = b.course.endPeriod - b.course.startPeriod + 1
                        // 冲突课程：整周 7 列时列宽只有 ~42dp，横切半列会把课名挤成一个字，
                        // 所以改为在同一格里纵向等分（各占满列宽、高度均分），课名与教室都能读。
                        val laneW = colW
                        val colIndex = days.indexOf(b.course.weekday).coerceAtLeast(0)
                        val blockH = yFor(b.course.endPeriod + 1) - yFor(b.course.startPeriod)
                        val slotH = blockH / b.lanes
                        val top = yFor(b.course.startPeriod) + slotH * b.lane.toFloat()
                        val base = v2CourseBaseFor(b.course.name)
                        val fill = if (p.dark) base.copy(alpha = 0.22f) else base.copy(alpha = 0.12f)
                        val ink = v2CourseInk(base, p.dark)
                        Row(
                            modifier = Modifier
                                .offset(x = colW * colIndex.toFloat(), y = top)
                                .width(laneW)
                                .height(slotH)
                                .padding(horizontal = 1.5.dp, vertical = 1.5.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(fill)
                                .clickable { onCourseClick(b.course) }
                                .semantics { contentDescription = "${b.course.name}，周${TimeUtils.WEEKDAY_CN.getOrElse(b.course.weekday - 1) { "" }} 第${b.course.startPeriod}到${b.course.endPeriod}节，${b.course.room.ifBlank { "教室待定" }}" },
                        ) {
                            Box(Modifier.width(3.dp).fillMaxHeight().background(base))
                            Column(Modifier.weight(1f).padding(start = 4.dp, end = 2.dp, top = 3.dp, bottom = 2.dp)) {
                                Text(
                                    b.course.name,
                                    // 7 列时列宽只有 ~41dp，去掉 3dp 色条与左右内边距后正文只剩 ~32dp：
                                    // 单节课 50dp 高、冲突格纵向对半后更矮，所以冲突课降到 9sp 才放得下 3 行 × 3 字，
                                    // 「计算机网络实验」这类 7 字课名能整段显示而不是退化成「计算机…」。
                                    fontSize = if (b.lanes > 1) 9.sp else 10.sp,
                                    lineHeight = if (b.lanes > 1) 11.sp else 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = ink,
                                    maxLines = if (b.lanes > 1) 3 else if (span >= 3) 5 else 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (b.course.room.isNotBlank() && span >= 2 && b.lanes == 1) {
                                    Spacer(Modifier.weight(1f))
                                    Text(
                                        b.course.room,
                                        fontSize = 9.sp,
                                        lineHeight = 11.sp,
                                        color = ink.copy(alpha = 0.85f),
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

private data class GridBlock(val course: Course, val lane: Int, val lanes: Int)

/** 同一格里时间重叠的课程并排：贪心分泳道，再按与它重叠的课程数决定等宽份数。 */
private fun layoutBlocks(courses: List<Course>, days: List<Int>): List<GridBlock> {
    val out = mutableListOf<GridBlock>()
    days.forEach { d ->
        val list = courses.filter { it.weekday == d }.sortedWith(compareBy<Course> { it.startPeriod }.thenBy { it.endPeriod }.thenBy { it.name })
        if (list.isEmpty()) return@forEach
        val laneOf = HashMap<String, Int>()
        val laneEnds = mutableListOf<Int>()
        list.forEach { c ->
            var placed = -1
            for (i in laneEnds.indices) {
                if (laneEnds[i] < c.startPeriod) {
                    placed = i
                    break
                }
            }
            if (placed < 0) {
                placed = laneEnds.size
                laneEnds.add(c.endPeriod)
            } else {
                laneEnds[placed] = c.endPeriod
            }
            laneOf[c.id + "@" + c.startPeriod + "@" + c.room] = placed
        }
        list.forEach { c ->
            val overlapping = list.filter { o -> o.startPeriod <= c.endPeriod && c.startPeriod <= o.endPeriod }
            val lanes = (overlapping.maxOfOrNull { laneOf[it.id + "@" + it.startPeriod + "@" + it.room] ?: 0 } ?: 0) + 1
            out += GridBlock(c, laneOf[c.id + "@" + c.startPeriod + "@" + c.room] ?: 0, lanes)
        }
    }
    return out
}

@Composable
private fun CourseDetailDialog(
    course: Course,
    data: AppData,
    week: Int,
    weekCourses: List<Course>,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = v2Palette()
    val table = TimeUtils.periodTable(data)
    val startText = table.getOrNull(course.startPeriod - 1)?.first.orEmpty()
    val endText = table.getOrNull(course.endPeriod - 1)?.second.orEmpty()
    val conflicts = weekCourses.filter { o ->
        o.weekday == course.weekday && o.id != course.id && o.startPeriod <= course.endPeriod && course.startPeriod <= o.endPeriod
    }
    V2DialogSurface(onDismiss = onDismiss, title = course.name) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DetailLine("时间", "周${TimeUtils.WEEKDAY_CN.getOrElse(course.weekday - 1) { "?" }} 第${course.startPeriod}–${course.endPeriod}节  $startText–$endText")
            DetailLine("周次", "${course.weeksLabel()} · ${course.parityLabel()} · 当前第${week}周")
            DetailLine("教室", course.room.ifBlank { "未填写" })
            if (course.teacher.isNotBlank()) DetailLine("教师", course.teacher)
            if (course.isLab) {
                DetailLine("实验", listOf(course.labCenter, course.labProject, course.labGroup).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "实验课" })
            }
            if (conflicts.isNotEmpty()) {
                Text(
                    "与 ${conflicts.joinToString("、") { it.name + "（" + it.room.ifBlank { "教室待定" } + "）" }} 在同一时段，请确认是否需要调课。",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = p.orange,
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                V2PillButton("编辑 / 调课", onClick = onEdit, modifier = Modifier.weight(1f))
                V2PillButtonOutline("删除", onClick = onDelete, modifier = Modifier.weight(1f))
            }
            Box(
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(50)).clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Text("关闭", fontSize = 15.sp, color = p.secondary, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    val p = v2Palette()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, fontSize = 13.sp, color = p.secondary, modifier = Modifier.width(36.dp))
        Text(value, fontSize = 14.sp, lineHeight = 20.sp, color = p.text, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun CourseEditorDialog(
    initial: Course?,
    data: AppData,
    onDismiss: () -> Unit,
    onSave: (Course) -> Unit,
    defaultWeekday: Int = 1,
) {
    val p = v2Palette()
    val periods = remember(data.periodTimes) { TimeUtils.periodCount(data) }
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var teacher by remember { mutableStateOf(initial?.teacher ?: "") }
    var room by remember { mutableStateOf(initial?.room ?: "") }
    var weekday by remember { mutableIntStateOf(initial?.weekday ?: defaultWeekday) }
    var start by remember { mutableIntStateOf(initial?.startPeriod ?: 1) }
    var end by remember { mutableIntStateOf(initial?.endPeriod ?: 2) }
    var weekStart by remember { mutableIntStateOf(initial?.weekStart ?: 1) }
    var weekEnd by remember { mutableIntStateOf(initial?.weekEnd ?: data.totalWeeks) }
    var parity by remember { mutableStateOf(initial?.parity ?: "ALL") }
    val fieldColors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
        focusedTextColor = p.text,
        unfocusedTextColor = p.text,
        focusedBorderColor = p.accent,
        unfocusedBorderColor = p.hairline,
        cursorColor = p.accent,
        focusedLabelColor = p.accent,
        unfocusedLabelColor = p.secondary,
    )

    V2DialogSurface(onDismiss = onDismiss, title = if (initial == null) "添加课程" else "编辑课程") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = name, onValueChange = { name = it }, label = { Text("课程名") }, singleLine = true,
                colors = fieldColors, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = room, onValueChange = { room = it }, label = { Text("教室") }, singleLine = true,
                    colors = fieldColors, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                )
                OutlinedTextField(
                    value = teacher, onValueChange = { teacher = it }, label = { Text("教师") }, singleLine = true,
                    colors = fieldColors, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                )
            }
            Text("星期", fontSize = 13.sp, color = p.secondary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (1..7).forEach { d ->
                    val sel = d == weekday
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (sel) p.accent else p.fill)
                            .clickable { weekday = d },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(TimeUtils.WEEKDAY_CN[d - 1], fontSize = 14.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal, color = if (sel) p.onAccent else p.text)
                    }
                }
            }
            StepperRow("节次", "第 $start – $end 节") { delta ->
                when (delta) {
                    -2 -> start = (start - 1).coerceAtLeast(1)
                    2 -> end = (end + 1).coerceAtMost(periods)
                    -1 -> { start = (start - 1).coerceAtLeast(1); if (end < start) end = start }
                    1 -> { end = (end + 1).coerceAtMost(periods); if (start > end) start = end }
                }
            }
            StepperRow("周次", "第 $weekStart – $weekEnd 周") { delta ->
                when (delta) {
                    -2 -> weekStart = (weekStart - 1).coerceAtLeast(1)
                    2 -> weekEnd = (weekEnd + 1).coerceAtMost(data.totalWeeks)
                    -1 -> { weekStart = (weekStart - 1).coerceAtLeast(1); if (weekEnd < weekStart) weekEnd = weekStart }
                    1 -> { weekEnd = (weekEnd + 1).coerceAtMost(data.totalWeeks); if (weekStart > weekEnd) weekStart = weekEnd }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("ALL" to "全部", "ODD" to "单周", "EVEN" to "双周").forEach { (k, label) ->
                    val sel = parity == k
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (sel) p.accentSoft else p.fill)
                            .clickable { parity = k },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, fontSize = 14.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) p.accent else p.text)
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                V2PillButtonOutline("取消", onClick = onDismiss, modifier = Modifier.weight(1f))
                V2PillButton(
                    "保存",
                    onClick = {
                        val n = name.trim()
                        if (n.isNotEmpty()) {
                            val id = initial?.id ?: "v2-${System.currentTimeMillis()}"
                            onSave(
                                Course(
                                    id = id,
                                    name = n,
                                    teacher = teacher.trim(),
                                    room = room.trim(),
                                    weekday = weekday,
                                    startPeriod = start,
                                    endPeriod = end,
                                    weekStart = weekStart,
                                    weekEnd = weekEnd,
                                    parity = parity,
                                    source = initial?.source?.ifBlank { "手动" } ?: "手动",
                                    colorIndex = initial?.colorIndex ?: (abs(n.hashCode()) % V2CourseBases.size),
                                ),
                            )
                        }
                    },
                    enabled = name.isNotBlank(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 步进行：左侧标签与当前值，右侧 − / + 两个按钮，避免弹输入法。 */
@Composable
private fun StepperRow(label: String, value: String, onChange: (Int) -> Unit) {
    val p = v2Palette()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 12.sp, color = p.secondary)
            Text(value, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = p.text)
        }
        StepButton("−", "减少$label", onClick = { onChange(-1) })
        StepButton("+", "增加$label", onClick = { onChange(1) })
    }
}

@Composable
private fun StepButton(text: String, description: String, onClick: () -> Unit) {
    val p = v2Palette()
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(p.fill)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = p.text, textAlign = TextAlign.Center)
    }
}
