package com.ptu.campus.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Source
import androidx.compose.material.icons.outlined.WarningAmber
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.AppData
import com.ptu.campus.data.Course
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.DataScenario
import com.ptu.campus.ui.EmptyState
import com.ptu.campus.ui.GlassDivider
import com.ptu.campus.ui.InfoRow
import com.ptu.campus.ui.PageHeader
import com.ptu.campus.ui.PillChip
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuStatusBadge
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.courseColors
import com.ptu.campus.ui.dataStateCopy
import com.ptu.campus.ui.pink
import com.ptu.campus.ui.pinkSoft
import com.ptu.campus.ui.rememberForegroundMinuteTick
import com.ptu.campus.ui.scenarioOf
import com.ptu.campus.sync.SyncHealth
import com.ptu.campus.sync.SyncModule
import com.ptu.campus.util.TimeUtils
import com.ptu.campus.util.TimetableBlock
import com.ptu.campus.util.TimetableLayout
import java.time.LocalDate
import java.time.LocalTime

private data class WeekConflictSummary(
    val conflictedKeys: Set<String>,
    val groups: List<Pair<Int, List<Course>>>,
) {
    val hasConflicts: Boolean get() = conflictedKeys.isNotEmpty()
    val dayCount: Int get() = groups.size
    val courseCount: Int get() = conflictedKeys.size
}

private fun courseStableKey(c: Course): String =
    c.id.ifBlank { "${c.name}|${c.weekday}|${c.startPeriod}|${c.endPeriod}|${c.weekStart}|${c.weekEnd}|${c.parity}|${c.room}" }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimetableScreen(
    vm: AppViewModel,
    onOpen: (Route) -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val data = vm.data
    val ctx = LocalContext.current
    // 课表为空时要分清「没登录 / 登录过期 / 同步失败 / 确实没有课」，四种处境的下一步完全不同。
    val emptyScenario = remember(data.jwLoggedIn, vm.syncStamp) {
        scenarioOf(data.jwLoggedIn, SyncHealth.entry(ctx, SyncModule.JW))
    }
    val now = rememberForegroundMinuteTick()
    val today = now.toLocalDate()
    val nowTime = now.toLocalTime()
    val totalWeeks = data.totalWeeks.coerceAtLeast(1)
    val currentWeek = remember(data.semesterStart, totalWeeks, today) { TimeUtils.currentWeek(data).coerceIn(1, totalWeeks) }
    var week by rememberSaveable(data.semesterStart, totalWeeks) { mutableIntStateOf(currentWeek) }
    val displayWeek = week.coerceIn(1, totalWeeks)

    var showSheet by remember { mutableStateOf(false) }
    var showWeekMenu by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var editingCourse by remember { mutableStateOf<Course?>(null) }
    var showPeriods by remember { mutableStateOf(false) }
    var showConflictDialog by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Course?>(null) }
    val sheetState = rememberModalBottomSheetState()

    val periodTable = remember(data.periodTimes) { TimeUtils.periodTable(data) }
    val monday = remember(data.semesterStart, displayWeek) { TimeUtils.mondayOfWeek(data, displayWeek) }
    val byDay = remember(data.courses, displayWeek) { TimetableLayout.blocksForWeek(data.courses, displayWeek) }
    val conflicts = remember(byDay) { analyzeWeekConflicts(byDay) }

    val runningCourses = remember(data.courses, data.periodTimes, today, nowTime) {
        TimeUtils.coursesOn(data, today).filter { c ->
            val s = TimeUtils.periodStart(c.startPeriod, data)
            val e = TimeUtils.periodEnd(c.endPeriod, data)
            s != null && e != null && !nowTime.isBefore(s) && nowTime.isBefore(e)
        }
    }
    val runningKeys = remember(runningCourses) { runningCourses.mapTo(HashSet(), ::courseStableKey) }
    val currentPeriodIndex = remember(periodTable, nowTime) {
        periodTable.indexOfFirst { (s, e) ->
            val start = TimeUtils.minutesOf(s)
            val end = TimeUtils.minutesOf(e)
            val cur = nowTime.hour * 60 + nowTime.minute
            start != null && end != null && cur in start until end
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = t.spacing.lg),
    ) {
        PageHeader(
            title = "课程表",
            eyebrow = "WEEKLY TIMETABLE",
            subtitle = "${today.monthValue}月${today.dayOfMonth}日 ${TimeUtils.dayPrefix(today)} · 第${currentWeek}周 · ${data.campus}",
            onBack = onBack,
            actions = {
                IconButton(
                    onClick = { showSheet = true },
                    modifier = Modifier.size(t.spacing.touch).clip(CircleShape).background(p.accent),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "课表操作", tint = p.onAccent)
                }
            },
        )

        // ---- 周次切换工具条 ----
        WeekToolbar(
            week = displayWeek,
            currentWeek = currentWeek,
            totalWeeks = totalWeeks,
            menuExpanded = showWeekMenu,
            onMenuExpand = { showWeekMenu = it },
            onSelectWeek = { week = it.coerceIn(1, totalWeeks) },
            onOpenCalendar = { onOpen(Route.Calendar) },
        )

        // ---- 正在上课快捷横幅 ----
        val primaryRunning = runningCourses.firstOrNull()
        if (primaryRunning != null) {
            Spacer(Modifier.height(t.spacing.sm))
            RunningCourseBanner(
                course = primaryRunning,
                extraCount = (runningCourses.size - 1).coerceAtLeast(0),
                timeLabel = TimeUtils.courseTimeLabel(primaryRunning, data),
                onClick = { detail = primaryRunning },
            )
        }

        // ---- 本周课程冲突提示条 ----
        if (conflicts.hasConflicts) {
            Spacer(Modifier.height(t.spacing.sm))
            ConflictBanner(
                summary = conflicts,
                onClick = { showConflictDialog = true },
            )
        }

        Spacer(Modifier.height(t.spacing.sm))

        if (data.courses.isEmpty()) {
            val copy = dataStateCopy(
                scenario = emptyScenario,
                subject = "教务",
                emptyTitle = "尚未导入课表",
                emptyMessage = "从教务系统同步，或使用导出文件、手动录入安排这一周。",
                emptyAction = "从教务系统同步",
                error = SyncHealth.entry(ctx, SyncModule.JW)?.lastError,
            )
            PtuCard(Modifier.fillMaxWidth().padding(horizontal = t.spacing.page), padding = PaddingValues(0.dp)) {
                EmptyState(
                    title = copy.title,
                    message = copy.message,
                    actionLabel = copy.actionLabel,
                    onAction = {
                        // 同步失败先看同步健康中心（那里能重试），登录问题直接去登录页。
                        if (emptyScenario == DataScenario.SYNC_FAILED) onOpen(Route.SyncHealth) else onOpen(Route.Jw)
                    },
                    icon = Icons.Outlined.CalendarMonth,
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = t.spacing.md).padding(bottom = t.spacing.sm),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    TextButton(onClick = { onOpen(Route.Import) }, modifier = Modifier.heightIn(min = t.spacing.touch)) {
                        Text("从文件导入", color = p.accent)
                    }
                    TextButton(onClick = { showAdd = true }, modifier = Modifier.heightIn(min = t.spacing.touch)) {
                        Text("手动添加", color = p.accent)
                    }
                }
            }
        } else {
            TimetableGrid(
                data = data,
                monday = monday,
                periodTable = periodTable,
                byDay = byDay,
                today = today,
                isCurrentWeek = displayWeek == currentWeek,
                currentPeriodIndex = currentPeriodIndex,
                runningKeys = runningKeys,
                conflictKeys = conflicts.conflictedKeys,
                dark = p.dark,
                onCourseClick = { detail = it },
            )
        }
    }

    if (showSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSheet = false },
            sheetState = sheetState,
            containerColor = p.surface.copy(alpha = 1f),
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = t.spacing.lg).padding(bottom = t.spacing.xl)) {
                Text("课表管理", fontSize = t.type.section, fontWeight = FontWeight.Bold, color = p.text)
                Spacer(Modifier.height(t.spacing.md))
                SheetRow(Icons.Outlined.School, "登录正方教务 · 自动同步", "智慧莆院账号一键拉取课表、考试、实践课") {
                    showSheet = false; onOpen(Route.Jw)
                }
                SheetRow(Icons.Outlined.Edit, "手动添加课程", "填写课程名、周几、节次与周次") {
                    showSheet = false; showAdd = true
                }
                SheetRow(Icons.Outlined.CloudDownload, "导入课表（正方教务 / 学习通）", "粘贴 JSON / CSV、文件或接口地址") {
                    showSheet = false; onOpen(Route.Import)
                }
                SheetRow(Icons.Outlined.CalendarMonth, "校历 · 学期周次对照", "当前第${currentWeek}周 · 共${totalWeeks}周") {
                    showSheet = false; onOpen(Route.Calendar)
                }
                SheetRow(
                    Icons.Outlined.Schedule,
                    "节次时间 · 自定义上下课时间",
                    if (periodTable.isEmpty()) "尚未设置" else "第1节 ${periodTable[0].first} 上课 · 改一节后续自动顺延",
                ) {
                    showSheet = false; showPeriods = true
                }
            }
        }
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

    if (showConflictDialog && conflicts.hasConflicts) {
        ConflictOverviewDialog(
            week = displayWeek,
            summary = conflicts,
            data = data,
            onDismiss = { showConflictDialog = false },
            onSelectCourse = { course ->
                showConflictDialog = false
                detail = course
            },
        )
    }

    detail?.let { c ->
        val isConflict = courseStableKey(c) in conflicts.conflictedKeys
        val isRunning = courseStableKey(c) in runningKeys
        CourseDetailDialog(
            c = c,
            data = data,
            isRunning = isRunning,
            isConflict = isConflict,
            onDismiss = { detail = null },
            onEdit = {
                detail = null
                editingCourse = c
            },
            onDelete = {
                vm.removeCourse(c.id)
                detail = null
                vm.note("已删除「${c.name}」")
            },
        )
    }

    if (showAdd) {
        CourseEditorDialog(
            initial = null,
            existing = data.courses,
            maxPeriod = periodTable.size.coerceAtLeast(10),
            maxWeek = totalWeeks.coerceAtLeast(30),
            onDismiss = { showAdd = false },
            onSave = { c ->
                vm.addCourse(c)
                showAdd = false
                vm.note("已添加「${c.name}」")
            },
        )
    }

    editingCourse?.let { target ->
        CourseEditorDialog(
            initial = target,
            existing = data.courses,
            maxPeriod = periodTable.size.coerceAtLeast(10),
            maxWeek = totalWeeks.coerceAtLeast(30),
            onDismiss = { editingCourse = null },
            onSave = { updated ->
                vm.set { d ->
                    d.copy(
                        courses = d.courses.map { item ->
                            val same = if (target.id.isNotBlank()) item.id == target.id else item == target
                            if (same) updated else item
                        },
                    )
                }
                editingCourse = null
                vm.note("已更新「${updated.name}」")
            },
        )
    }
}

private fun analyzeWeekConflicts(byDay: Array<List<TimetableBlock>>): WeekConflictSummary {
    val conflictedKeys = LinkedHashSet<String>()
    val groups = ArrayList<Pair<Int, List<Course>>>()
    byDay.forEachIndexed { dayIndex, blocks ->
        val active = blocks.filter { it.active }
        val dayConflicted = LinkedHashSet<Course>()
        for (i in active.indices) {
            val a = active[i].course
            for (j in i + 1 until active.size) {
                val b = active[j].course
                if (a.startPeriod <= b.endPeriod && b.startPeriod <= a.endPeriod) {
                    dayConflicted.add(a)
                    dayConflicted.add(b)
                    conflictedKeys.add(courseStableKey(a))
                    conflictedKeys.add(courseStableKey(b))
                }
            }
        }
        if (dayConflicted.isNotEmpty()) {
            groups.add(dayIndex to dayConflicted.sortedBy { it.startPeriod })
        }
    }
    return WeekConflictSummary(conflictedKeys, groups)
}

@Composable
private fun WeekToolbar(
    week: Int,
    currentWeek: Int,
    totalWeeks: Int,
    menuExpanded: Boolean,
    onMenuExpand: (Boolean) -> Unit,
    onSelectWeek: (Int) -> Unit,
    onOpenCalendar: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val isCurrent = week == currentWeek
    val parityText = if (week % 2 == 1) "单周" else "双周"

    PtuCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = t.spacing.md),
        padding = PaddingValues(horizontal = t.spacing.sm, vertical = t.spacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(t.spacing.xs),
        ) {
            PillChip(
                text = if (isCurrent) "本周" else "回本周",
                selected = isCurrent,
                onClick = { onSelectWeek(currentWeek) },
            )
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                IconButton(
                    onClick = { onSelectWeek(week - 1) },
                    enabled = week > 1,
                    modifier = Modifier.size(t.spacing.touch),
                ) {
                    Icon(
                        Icons.Outlined.ChevronLeft,
                        contentDescription = "上一周",
                        tint = if (week > 1) p.text else p.textDim.copy(alpha = 0.35f),
                    )
                }
                Box(contentAlignment = Alignment.Center) {
                    Column(
                        modifier = Modifier
                            .heightIn(min = t.spacing.touch)
                            .widthIn(min = 84.dp)
                            .clip(RoundedCornerShape(t.radii.small))
                            .clickable { onMenuExpand(true) }
                            .padding(horizontal = t.spacing.sm, vertical = t.spacing.xs),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "第${week}周",
                                fontSize = 16.sp,
                                color = p.text,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Icon(
                                Icons.Outlined.KeyboardArrowDown,
                                contentDescription = "选择周次",
                                tint = p.textDim,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Text(
                            text = if (isCurrent) "当前周 · $parityText" else "预览 · $parityText",
                            fontSize = t.type.eyebrow,
                            color = if (isCurrent) p.accent else p.pink,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { onMenuExpand(false) },
                        modifier = Modifier.heightIn(max = 320.dp),
                    ) {
                        (1..totalWeeks).forEach { w ->
                            val isNow = w == currentWeek
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "第${w}周" + if (isNow) "（当前周）" else "",
                                        fontSize = 13.sp,
                                        fontWeight = if (w == week || isNow) FontWeight.Bold else FontWeight.Normal,
                                        color = if (w == week) p.accent else p.text,
                                    )
                                },
                                onClick = {
                                    onSelectWeek(w)
                                    onMenuExpand(false)
                                },
                            )
                        }
                    }
                }
                IconButton(
                    onClick = { onSelectWeek(week + 1) },
                    enabled = week < totalWeeks,
                    modifier = Modifier.size(t.spacing.touch),
                ) {
                    Icon(
                        Icons.Outlined.ChevronRight,
                        contentDescription = "下一周",
                        tint = if (week < totalWeeks) p.text else p.textDim.copy(alpha = 0.35f),
                    )
                }
            }
            Surface(
                onClick = onOpenCalendar,
                shape = RoundedCornerShape(t.radii.medium),
                color = p.surfaceAlt,
                border = BorderStroke(1.dp, p.line.copy(alpha = 0.7f)),
                modifier = Modifier.heightIn(min = t.spacing.touch),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = t.spacing.md, vertical = t.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(t.spacing.xs),
                ) {
                    Icon(Icons.Outlined.CalendarMonth, contentDescription = null, tint = p.accent, modifier = Modifier.size(16.dp))
                    Text("校历", fontSize = t.type.caption, color = p.text, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun RunningCourseBanner(
    course: Course,
    extraCount: Int,
    timeLabel: String,
    onClick: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = t.spacing.md),
        shape = RoundedCornerShape(t.radii.medium),
        color = p.greenSoft,
        border = BorderStroke(1.dp, p.green.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = t.spacing.touch)
                .padding(horizontal = t.spacing.md, vertical = t.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
        ) {
            PtuStatusBadge(text = "正在上课", tint = p.onAccent, containerColor = p.green)
            Column(Modifier.weight(1f)) {
                Text(
                    text = course.name + if (extraCount > 0) "（另有${extraCount}门同时）" else "",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOf(timeLabel, course.room.ifBlank { "地点待定" }).filter(String::isNotBlank).joinToString(" · ")
                Text(
                    text = meta,
                    fontSize = t.type.eyebrow,
                    color = p.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = p.green, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun ConflictBanner(
    summary: WeekConflictSummary,
    onClick: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = t.spacing.md),
        shape = RoundedCornerShape(t.radii.medium),
        color = p.pinkSoft,
        border = BorderStroke(1.dp, p.pink.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = t.spacing.touch)
                .padding(horizontal = t.spacing.md, vertical = t.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
        ) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = p.pink, modifier = Modifier.size(18.dp))
            Text(
                text = "本周有 ${summary.dayCount} 天存在课程冲突（${summary.courseCount} 门），点击查看详情",
                fontSize = t.type.caption,
                fontWeight = FontWeight.SemiBold,
                color = p.pink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = p.pink, modifier = Modifier.size(18.dp))
        }
    }
}

private fun parityMatches(parity: String, week: Int): Boolean = when (parity) {
    "ODD" -> week % 2 == 1
    "EVEN" -> week % 2 == 0
    else -> true
}

@Composable
private fun SheetRow(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(t.radii.medium))
            .clickable(onClick = onClick)
            .padding(vertical = t.spacing.sm, horizontal = t.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(t.radii.small)).background(p.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = p.accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(t.spacing.md))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = t.type.caption, color = p.textDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = p.textDim, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun TimetableGrid(
    data: AppData,
    monday: LocalDate,
    periodTable: List<Pair<String, String>>,
    byDay: Array<List<TimetableBlock>>,
    today: LocalDate,
    isCurrentWeek: Boolean,
    currentPeriodIndex: Int,
    runningKeys: Set<String>,
    conflictKeys: Set<String>,
    dark: Boolean,
    onCourseClick: (Course) -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val fontScale = LocalDensity.current.fontScale
    val rowH: Dp = when {
        fontScale >= 1.3f -> 78.dp
        fontScale > 1.12f -> 70.dp
        else -> 64.dp
    }
    val timeColW: Dp = if (fontScale > 1.2f) 48.dp else 44.dp
    val rows = periodTable.size.coerceAtLeast(1)
    // 固定整周 7 列后，窄屏单列只剩 40dp 左右，冲突课并排时文字被挤成竖条。
    // 表头与网格放进同一个横向滚动容器，整块一起滑，日期和课程块不会错位。
    val hScroll = rememberScrollState()
    val density = LocalDensity.current
    val screenW = LocalConfiguration.current.screenWidthDp
    val padPx = with(density) { t.spacing.sm.roundToPx() }
    val timePx = with(density) { timeColW.roundToPx() }
    // 每列至少 48dp：手机上放得下「周X + 两位日期」和冲突课的两行字。
    val minCol = with(density) { 48.dp.roundToPx() }
    val available = with(density) { screenW.dp.roundToPx() } - timePx - padPx * 2
    val dayColW = with(density) { maxOf(minCol, available / 7).coerceAtMost(72.dp.roundToPx()).toDp() }

    // 横向不通栏：否则滚动内容中线对齐会把整张表居中，压缩后两侧留白又错位。
    Column(Modifier.horizontalScroll(hScroll).padding(horizontal = t.spacing.sm)) {
        // 星期 + 日期表头
        Row(Modifier.padding(bottom = t.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(timeColW), contentAlignment = Alignment.Center) {
                Text(
                    "${monday.monthValue}月",
                    fontSize = t.type.eyebrow,
                    fontWeight = FontWeight.SemiBold,
                    color = p.textDim,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            for (d in 0 until 7) {
                val date = monday.plusDays(d.toLong())
                val isToday = date == today
                Column(
                    modifier = Modifier
                        .width(dayColW)
                        .clip(RoundedCornerShape(t.radii.small))
                        .background(if (isToday) p.accentSoft else Color.Transparent)
                        .padding(vertical = t.spacing.xs),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "周${TimeUtils.WEEKDAY_CN[d]}",
                        fontSize = 11.sp,
                        color = if (isToday) p.accent else p.textDim,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Spacer(Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(if (isToday) p.accent else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            date.dayOfMonth.toString(),
                            fontSize = 12.sp,
                            color = if (isToday) p.onAccent else p.text,
                            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }

        // 周视图主体：左侧节次 + 起止时间，右侧七天课程块
        Row(Modifier.height(rowH * rows)) {
            // 时间列
            Column(Modifier.width(timeColW)) {
                for (i in 1..rows) {
                    val slot = periodTable.getOrNull(i - 1)
                    val isNowPeriod = isCurrentWeek && (i - 1 == currentPeriodIndex)
                    Column(
                        modifier = Modifier
                            .height(rowH)
                            .fillMaxWidth()
                            .padding(end = 2.dp, top = 1.dp, bottom = 1.dp)
                            .clip(RoundedCornerShape(t.radii.small))
                            .background(if (isNowPeriod) p.accentSoft else Color.Transparent),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            "$i",
                            fontSize = 14.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isNowPeriod) p.accent else p.text,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Text(
                            slot?.first.orEmpty(),
                            fontSize = 9.sp,
                            lineHeight = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (isNowPeriod) p.accent else p.textDim,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Text(
                            slot?.second.orEmpty(),
                            fontSize = 9.sp,
                            lineHeight = 11.sp,
                            color = if (isNowPeriod) p.accent.copy(alpha = 0.85f) else p.textDim,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
            // 每日列
            for (d in 0 until 7) {
                val weekend = d >= 5
                val isToday = monday.plusDays(d.toLong()) == today
                val columnShape = RoundedCornerShape(t.radii.small)
                Box(
                    modifier = Modifier
                        .width(dayColW)
                        .fillMaxHeight()
                        .padding(horizontal = 1.5.dp)
                        .clip(columnShape)
                        .background(
                            when {
                                isToday -> p.accentSoft.copy(alpha = if (dark) 0.56f else 0.72f)
                                weekend -> p.surfaceAlt.copy(alpha = 0.42f)
                                else -> p.surface.copy(alpha = if (dark) 0.48f else 0.62f)
                            },
                        )
                        .then(
                            if (isToday) Modifier.border(1.dp, p.accent.copy(alpha = 0.35f), columnShape)
                            else Modifier,
                        ),
                ) {
                    // 节次分隔线
                    Column(Modifier.fillMaxSize()) {
                        for (i in 1..rows) {
                            Box(Modifier.fillMaxWidth().height(rowH)) {
                                Box(Modifier.fillMaxWidth().height(1.dp).background(p.line.copy(alpha = 0.4f)))
                            }
                        }
                    }
                    byDay[d].forEach { block ->
                        val c = block.course
                        val startIndex = (c.startPeriod - 1).coerceIn(0, rows - 1)
                        val span = (c.endPeriod - c.startPeriod + 1).coerceAtLeast(1).coerceAtMost(rows - startIndex)
                        val key = courseStableKey(c)
                        val isRunning = isToday && block.active && key in runningKeys
                        val isConflict = block.active && key in conflictKeys
                        val startText = periodTable.getOrNull(c.startPeriod - 1)?.first.orEmpty()
                        val endText = periodTable.getOrNull(c.endPeriod - 1)?.second.orEmpty()
                        val compactTime = when {
                            startText.isBlank() -> "${c.startPeriod}-${c.endPeriod}节"
                            block.lanes > 1 || span == 1 -> startText
                            endText.isNotBlank() -> "$startText-$endText"
                            else -> startText
                        }
                        CourseBlock(
                            block = block,
                            span = span,
                            compactTime = compactTime,
                            fullTimeLabel = TimeUtils.courseTimeLabel(c, data),
                            isRunning = isRunning,
                            isConflict = isConflict,
                            dark = dark,
                            onClick = { onCourseClick(c) },
                            modifier = Modifier
                                .layout { measurable, constraints ->
                                    val laneW = (constraints.maxWidth / block.lanes).coerceAtLeast(1)
                                    val placeable = measureLane(measurable, constraints, laneW)
                                    layout(constraints.maxWidth, placeable.height) { placeable.place(block.lane * laneW, 0) }
                                }
                                .offset(y = rowH * startIndex + 1.5.dp)
                                .height(rowH * span - 3.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun measureLane(measurable: Measurable, constraints: Constraints, laneW: Int) =
    measurable.measure(constraints.copy(minWidth = laneW, maxWidth = laneW))

@Composable
private fun CourseBlock(
    block: TimetableBlock,
    span: Int,
    compactTime: String,
    fullTimeLabel: String,
    isRunning: Boolean,
    isConflict: Boolean,
    dark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = PtuTheme.palette
    val c = block.course
    val (rawBg, rawFg) = courseColors(c.colorIndex, dark)
    val bg = if (block.active) rawBg else rawBg.copy(alpha = 0.34f)
    val fg = if (block.active) rawFg else rawFg.copy(alpha = 0.58f)
    val metaColor = if (block.active) rawFg.copy(alpha = 0.88f) else rawFg.copy(alpha = 0.56f)
    val shape = RoundedCornerShape(PtuTheme.tokens.radii.small)
    val borderStroke = when {
        isConflict -> BorderStroke(1.5.dp, p.pink)
        isRunning -> BorderStroke(2.dp, p.green)
        else -> null
    }
    val hasTopTag = isRunning || isConflict
    val maxNameLines = when {
        !block.active -> if (span >= 3) 3 else 2
        block.lanes > 1 -> if (span >= 3) 4 else if (span == 2) 3 else 1
        span == 1 -> if (hasTopTag) 1 else 2
        span == 2 -> if (hasTopTag) 2 else 3
        else -> 5
    }
    val label = buildString {
        append(c.name)
        if (fullTimeLabel.isNotBlank()) append("，").append(fullTimeLabel)
        if (c.room.isNotBlank()) append("，").append(c.room)
        if (c.teacher.isNotBlank()) append("，").append(c.teacher)
        if (isRunning) append("，正在上课")
        if (isConflict) append("，时间冲突")
        if (!block.active) append("，非本周")
    }
    Column(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .then(if (borderStroke != null) Modifier.border(borderStroke, shape) else Modifier)
            .clickable(onClickLabel = "查看课程详情", onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .padding(horizontal = 3.dp, vertical = 4.dp),
    ) {
        if (isRunning) {
            Text(
                text = "上课中",
                fontSize = 8.sp,
                lineHeight = 10.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(p.green)
                    .padding(horizontal = 3.dp, vertical = 1.dp),
            )
            Spacer(Modifier.height(2.dp))
        } else if (isConflict) {
            Text(
                text = "冲突",
                fontSize = 8.sp,
                lineHeight = 10.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(p.pink)
                    .padding(horizontal = 3.dp, vertical = 1.dp),
            )
            Spacer(Modifier.height(2.dp))
        }

        Text(
            text = c.name,
            fontSize = if (block.lanes > 1) 10.sp else 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
            maxLines = maxNameLines,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(Modifier.weight(1f))

        if (compactTime.isNotBlank()) {
            Text(
                text = compactTime,
                fontSize = 9.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.Medium,
                color = metaColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (c.room.isNotBlank()) {
            Text(
                text = "@${c.room}",
                fontSize = 9.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = fg,
                maxLines = if (span == 1 || !block.active) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (block.active && c.isLab && span >= 2) {
            Text(
                text = "实验",
                fontSize = 9.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.Bold,
                color = metaColor,
                maxLines = 1,
            )
        }

        if (!block.active) {
            Text(
                text = "非本周",
                fontSize = 9.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.Bold,
                color = metaColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ConflictOverviewDialog(
    week: Int,
    summary: WeekConflictSummary,
    data: AppData,
    onDismiss: () -> Unit,
    onSelectCourse: (Course) -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        shape = RoundedCornerShape(t.radii.sheet),
        title = {
            Text("第${week}周冲突课程", fontSize = t.type.section, fontWeight = FontWeight.Bold, color = p.text)
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(t.spacing.sm),
            ) {
                summary.groups.forEachIndexed { idx, (dayIndex, list) ->
                    if (idx > 0) GlassDivider()
                    Text(
                        "周${TimeUtils.WEEKDAY_CN.getOrElse(dayIndex) { "" }}",
                        fontSize = t.type.caption,
                        fontWeight = FontWeight.Bold,
                        color = p.pink,
                    )
                    list.forEach { course ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = t.spacing.touch)
                                .clip(RoundedCornerShape(t.radii.small))
                                .background(p.surfaceAlt)
                                .clickable { onSelectCourse(course) }
                                .padding(horizontal = t.spacing.md, vertical = t.spacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    course.name,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = p.text,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "第${course.startPeriod}-${course.endPeriod}节 · ${TimeUtils.courseTimeLabel(course, data)}" +
                                        if (course.room.isNotBlank()) " · ${course.room}" else "",
                                    fontSize = t.type.eyebrow,
                                    color = p.textDim,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = p.textDim, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = t.spacing.touch)) {
                Text("知道了", color = p.accent, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

@Composable
private fun CourseDetailDialog(
    c: Course,
    data: AppData,
    isRunning: Boolean,
    isConflict: Boolean,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val dayLabel = TimeUtils.WEEKDAY_CN.getOrElse(c.weekday - 1) { "" }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        shape = RoundedCornerShape(t.radii.sheet),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(t.spacing.xs)) {
                Text(c.name, fontSize = t.type.section, fontWeight = FontWeight.Bold, color = p.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (isRunning || isConflict) {
                    Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.xs)) {
                        if (isRunning) PtuStatusBadge("正在上课", p.green, p.greenSoft)
                        if (isConflict) PtuStatusBadge("本周时间冲突", p.pink, p.pinkSoft)
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                InfoRow(Icons.Outlined.Schedule, "周$dayLabel 第${c.startPeriod}-${c.endPeriod}节 · ${TimeUtils.courseTimeLabel(c, data)}")
                InfoRow(Icons.Outlined.LocationOn, c.room.ifEmpty { "未填写地点" })
                InfoRow(Icons.Outlined.Person, c.teacher.ifEmpty { "未填写教师" })
                InfoRow(Icons.Outlined.DateRange, c.weeksLabel())
                InfoRow(Icons.Outlined.Source, "来源：${c.source.ifBlank { "手动添加" }}")
                if (c.labCenter.isNotBlank()) InfoRow(Icons.Outlined.Science, "实验室：${c.labCenter}")
                if (c.labProject.isNotBlank()) InfoRow(Icons.Outlined.Science, "实验项目：${c.labProject}")
                if (c.labGroup.isNotBlank()) InfoRow(Icons.Outlined.Person, "分组/批次：${c.labGroup}")
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.xs)) {
                TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = t.spacing.touch)) {
                    Text("编辑", color = p.accent, fontWeight = FontWeight.SemiBold)
                }
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = t.spacing.touch)) {
                    Text("关闭", color = p.textDim)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = t.spacing.touch)) {
                Text("删除", color = p.danger)
            }
        },
    )
}

@Composable
private fun CourseEditorDialog(
    initial: Course?,
    existing: List<Course>,
    maxPeriod: Int,
    maxWeek: Int,
    onDismiss: () -> Unit,
    onSave: (Course) -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val isEdit = initial != null
    var name by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var room by remember(initial) { mutableStateOf(initial?.room.orEmpty()) }
    var teacher by remember(initial) { mutableStateOf(initial?.teacher.orEmpty()) }
    var weekday by remember(initial) { mutableIntStateOf(initial?.weekday?.coerceIn(1, 7) ?: 1) }
    var start by remember(initial) { mutableStateOf((initial?.startPeriod ?: 1).toString()) }
    var end by remember(initial) { mutableStateOf((initial?.endPeriod ?: 2).toString()) }
    var weekStart by remember(initial) { mutableStateOf((initial?.weekStart ?: 1).toString()) }
    var weekEnd by remember(initial) { mutableStateOf((initial?.weekEnd ?: 16).toString()) }
    var parity by remember(initial) { mutableStateOf(initial?.parity ?: "ALL") }
    var err by remember(initial) { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        shape = RoundedCornerShape(t.radii.sheet),
        title = {
            Text(if (isEdit) "编辑课程" else "添加课程", fontSize = t.type.section, fontWeight = FontWeight.Bold, color = p.text)
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; err = "" },
                    label = { Text("课程名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    OutlinedTextField(
                        value = room,
                        onValueChange = { room = it },
                        label = { Text("教室/地点") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = teacher,
                        onValueChange = { teacher = it },
                        label = { Text("教师") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text("星期", fontSize = t.type.caption, color = p.textDim, fontWeight = FontWeight.Medium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(t.spacing.xs)) {
                    (1..7).forEach { d ->
                        val sel = weekday == d
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 42.dp)
                                .clip(RoundedCornerShape(t.radii.small))
                                .background(if (sel) p.accent else p.chipBg)
                                .clickable { weekday = d; err = "" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                TimeUtils.WEEKDAY_CN[d - 1],
                                fontSize = t.type.caption,
                                color = if (sel) p.onAccent else p.chipText,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    OutlinedTextField(
                        value = start,
                        onValueChange = { start = it.filter(Char::isDigit).take(2); err = "" },
                        label = { Text("开始节") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = end,
                        onValueChange = { end = it.filter(Char::isDigit).take(2); err = "" },
                        label = { Text("结束节") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    OutlinedTextField(
                        value = weekStart,
                        onValueChange = { weekStart = it.filter(Char::isDigit).take(2); err = "" },
                        label = { Text("起始周") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = weekEnd,
                        onValueChange = { weekEnd = it.filter(Char::isDigit).take(2); err = "" },
                        label = { Text("结束周") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    PillChip("每周", parity == "ALL", onClick = { parity = "ALL"; err = "" }, modifier = Modifier.weight(1f))
                    PillChip("单周", parity == "ODD", onClick = { parity = "ODD"; err = "" }, modifier = Modifier.weight(1f))
                    PillChip("双周", parity == "EVEN", onClick = { parity = "EVEN"; err = "" }, modifier = Modifier.weight(1f))
                }
                if (err.isNotEmpty()) {
                    Text(err, fontSize = t.type.caption, lineHeight = 18.sp, color = p.danger)
                }
            }
        },
        confirmButton = {
            TextButton(
                modifier = Modifier.heightIn(min = t.spacing.touch),
                onClick = {
                    val s = start.toIntOrNull() ?: 0
                    val e = end.toIntOrNull() ?: 0
                    val ws = weekStart.toIntOrNull() ?: 1
                    val we = weekEnd.toIntOrNull() ?: 16
                    when {
                        name.isBlank() -> err = "请填写课程名"
                        s !in 1..maxPeriod || e !in 1..maxPeriod || e < s -> err = "节次需在 1-$maxPeriod 之间，且结束节不早于开始节"
                        ws !in 1..maxWeek || we !in 1..maxWeek || we < ws -> err = "周次范围需在 1-$maxWeek 之间"
                        else -> {
                            val conflict = existing.firstOrNull { c ->
                                val isSelf = initial != null && (if (initial.id.isNotBlank()) c.id == initial.id else c == initial)
                                !isSelf && c.weekday == weekday && c.startPeriod <= e && c.endPeriod >= s &&
                                    (ws..we).any { w -> parityMatches(parity, w) && c.activeInWeek(w) }
                            }
                            if (conflict != null) {
                                val cDay = TimeUtils.WEEKDAY_CN.getOrElse(conflict.weekday - 1) { "" }
                                err = "与「${conflict.name}」时间冲突（周$cDay 第${conflict.startPeriod}-${conflict.endPeriod}节，第${conflict.weekStart}-${conflict.weekEnd}周 ${conflict.parityLabel()}）"
                            } else {
                                val saved = if (initial != null) {
                                    initial.copy(
                                        name = name.trim(),
                                        teacher = teacher.trim(),
                                        room = room.trim(),
                                        weekday = weekday,
                                        startPeriod = s,
                                        endPeriod = e,
                                        weekStart = ws,
                                        weekEnd = we,
                                        parity = parity,
                                    )
                                } else {
                                    Course(
                                        id = "",
                                        name = name.trim(),
                                        teacher = teacher.trim(),
                                        room = room.trim(),
                                        weekday = weekday,
                                        startPeriod = s,
                                        endPeriod = e,
                                        weekStart = ws,
                                        weekEnd = we,
                                        parity = parity,
                                        source = "手动添加",
                                        colorIndex = (name.hashCode() and 0x7fffffff) % 10,
                                    )
                                }
                                onSave(saved)
                            }
                        }
                    }
                },
            ) {
                Text("保存", color = p.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = t.spacing.touch)) {
                Text("取消", color = p.textDim)
            }
        },
    )
}

/**
 * 节次时间自定义：每节起止时间可编辑。
 * 改某一节的「开始」-> 该节时长不变、后面各节整体顺延同样分钟数；
 * 改某一节的「结束」-> 只改这一节时长、后面各节同样顺延。
 */
@Composable
private fun PeriodTimesDialog(
    initial: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val seed = remember(initial) {
        val parsed = initial.mapNotNull { TimeUtils.decodePeriod(it) }
        (if (parsed.isEmpty()) TimeUtils.PERIOD_TIMES else parsed).toMutableList()
    }
    val rows = remember(initial) { mutableStateListOf<Pair<String, String>>().apply { addAll(seed) } }
    val drafts = remember(initial) {
        mutableStateListOf<String>().apply { seed.forEach { (s, e) -> add(s); add(e) } }
    }
    val err = remember { mutableStateOf("") }

    fun commit(index: Int, isStart: Boolean, raw: String) {
        val slot = index * 2 + if (isStart) 0 else 1
        drafts[slot] = raw.filter { it.isDigit() || it == ':' }.take(5)
        err.value = ""
        val parsed = TimeUtils.minutesOf(drafts[slot]) ?: return
        val (cs, ce) = rows[index]
        val startMin = TimeUtils.minutesOf(cs) ?: return
        val endMin = TimeUtils.minutesOf(ce) ?: return
        if (isStart) {
            if (parsed >= endMin) { err.value = "第${index + 1}节的开始时间必须早于结束时间"; return }
            val duration = endMin - startMin
            rows[index] = TimeUtils.formatHm(parsed) to TimeUtils.formatHm(parsed + duration)
        } else {
            if (parsed <= startMin) { err.value = "第${index + 1}节的结束时间必须晚于开始时间"; return }
            rows[index] = cs to TimeUtils.formatHm(parsed)
        }
        val delta = parsed - (if (isStart) startMin else endMin)
        if (delta != 0) {
            for (j in index + 1 until rows.size) {
                val (rs, re) = rows[j]
                rows[j] = TimeUtils.shiftHm(rs, delta) to TimeUtils.shiftHm(re, delta)
                drafts[j * 2] = rows[j].first
                drafts[j * 2 + 1] = rows[j].second
            }
        }
        drafts[slot] = if (isStart) rows[index].first else rows[index].second
        if (isStart) drafts[index * 2 + 1] = rows[index].second
    }

    fun resetToDefault() {
        rows.clear(); rows.addAll(TimeUtils.PERIOD_TIMES)
        drafts.clear(); TimeUtils.PERIOD_TIMES.forEach { (s, e) -> drafts.add(s); drafts.add(e) }
        err.value = ""
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        shape = RoundedCornerShape(t.radii.sheet),
        title = { Text("节次时间", fontSize = t.type.section, fontWeight = FontWeight.Bold, color = p.text) },
        text = {
            Column {
                Text(
                    "修改开始时间时本节时长不变、后续各节自动顺延；修改结束时间则调整本节时长并顺延后续。",
                    fontSize = t.type.caption,
                    color = p.textDim,
                    lineHeight = 17.sp,
                )
                Spacer(Modifier.height(t.spacing.sm))
                Column(
                    modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(t.spacing.sm),
                ) {
                    rows.forEachIndexed { i, row ->
                        val len = ((TimeUtils.minutesOf(row.second) ?: 0) - (TimeUtils.minutesOf(row.first) ?: 0)).coerceAtLeast(0)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(t.radii.small))
                                .background(p.surfaceAlt)
                                .padding(horizontal = t.spacing.sm, vertical = t.spacing.sm),
                            verticalArrangement = Arrangement.spacedBy(t.spacing.xs),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("第 ${i + 1} 节", fontSize = t.type.caption, fontWeight = FontWeight.SemiBold, color = p.text)
                                Text("${len} 分钟", fontSize = t.type.eyebrow, color = p.textDim)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(t.spacing.xs),
                            ) {
                                OutlinedTextField(
                                    value = drafts.getOrElse(i * 2) { "" },
                                    onValueChange = { commit(i, true, it) },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        fontSize = 13.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = p.text,
                                        textAlign = TextAlign.Center,
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                                Text("–", fontSize = 14.sp, color = p.textDim)
                                OutlinedTextField(
                                    value = drafts.getOrElse(i * 2 + 1) { "" },
                                    onValueChange = { commit(i, false, it) },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        fontSize = 13.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = p.text,
                                        textAlign = TextAlign.Center,
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
                if (err.value.isNotEmpty()) {
                    Spacer(Modifier.height(t.spacing.xs))
                    Text(err.value, fontSize = t.type.caption, color = p.danger)
                }
            }
        },
        confirmButton = {
            TextButton(
                modifier = Modifier.heightIn(min = t.spacing.touch),
                onClick = {
                    val bad = rows.firstOrNull {
                        val s = TimeUtils.minutesOf(it.first); val e = TimeUtils.minutesOf(it.second)
                        s == null || e == null || s >= e
                    }
                    if (bad != null) {
                        err.value = "还有节次时间格式不正确，请检查后再保存"
                    } else {
                        onSave(rows.map { (s, e) -> TimeUtils.encodePeriod(s, e) })
                    }
                },
            ) {
                Text("保存", color = p.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { resetToDefault() }, modifier = Modifier.heightIn(min = t.spacing.touch)) {
                    Text("恢复默认", color = p.textDim)
                }
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = t.spacing.touch)) {
                    Text("取消", color = p.textDim)
                }
            }
        },
    )
}
