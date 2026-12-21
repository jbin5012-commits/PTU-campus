package com.ptu.campus.ui.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Assignment
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.EventNote
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.AppData
import com.ptu.campus.data.Assignment
import com.ptu.campus.data.Exam
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.rememberForegroundMinuteTick
import com.ptu.campus.util.TodoEntry
import com.ptu.campus.util.TodoKind
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 待办（V2）：与参考稿逐块对齐。
 *
 * 版式：左上「编辑」胶囊 + 右上搜索 / 更多两个气泡；「待办」大标题；
 * 2×2 四张摘要卡（未交作业 / 待考科目 / 逾期作业 / 时间待定）；
 * 「全部待办」+ 右侧「按截止时间 ▾」；列表行是「空心圆 + 标题 + 日期 · 地点 + 右侧圆点分类」；
 * 底部「+ 新建待办」与「≡ 全部 N」。
 * 空心圆就是勾选位：作业点一下标记已交，考试点一下移除待办。
 */
@Composable
fun V2TodoPage(vm: AppViewModel, onOpen: (Route) -> Unit) {
    val p = v2Palette()
    val data = vm.data
    val now = rememberForegroundMinuteTick()
    val nowMs = remember(now) { now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var desc by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var manage by rememberSaveable { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var moreOpen by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<TodoEntry?>(null) }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val all = remember(data.assignments, data.exams, nowMs) { V2Logic.todoEntries(data, nowMs) }
    val pendingCount = remember(data.assignments) { V2Logic.pendingAssignments(data).size }
    val exams = remember(data.exams, nowMs) { V2Logic.upcomingExams(data, nowMs) }
    val overdue = V2Logic.overdueCount(all, nowMs)
    val tbd = V2Logic.tbdCount(all)

    val filtered = remember(all, mode, query, desc) {
        val q = query.trim()
        val byMode = when (mode) {
            1 -> all.filter { it.kind == TodoKind.EXAM }
            2 -> all.filter { it.kind == TodoKind.ASSIGNMENT }
            else -> all
        }
        val byQuery = if (q.isEmpty()) byMode else byMode.filter { it.title.contains(q, ignoreCase = true) || it.course.contains(q, ignoreCase = true) }
        byQuery.sortedWith(
            if (desc) compareByDescending<TodoEntry> { it.dueAt > 0L }.thenByDescending { V2Logic.todoSortKey(it) }.thenBy { it.title }
            else compareBy<TodoEntry> { V2Logic.todoSortKey(it) }.thenBy { it.title },
        )
    }
    val visible = if (expanded) filtered else filtered.take(4)

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(
            start = V2Metrics.hMargin,
            end = V2Metrics.hMargin,
            top = 2.dp,
            bottom = V2Metrics.contentClearance + navBottom,
        ),
    ) {
        item(key = "todo_header") {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                SoftPill(if (manage) "完成" else "编辑", onClick = { manage = !manage })
                Spacer(Modifier.weight(1f))
                V2IconButton(Icons.Rounded.Search, if (searching) "关闭搜索" else "搜索待办", onClick = {
                    searching = !searching
                    if (!searching) query = ""
                })
                Spacer(Modifier.width(2.dp))
                V2IconButton(Icons.Rounded.MoreHoriz, "更多：筛选与排序", onClick = { moreOpen = true })
            }
            Text(
                "待办",
                fontSize = 34.sp,
                lineHeight = 40.sp,
                fontWeight = FontWeight.Bold,
                color = p.text,
                modifier = Modifier.padding(top = 2.dp, bottom = 14.dp),
            )
        }

        if (searching) {
            item(key = "todo_search") {
                V2SearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "搜索待办标题或课程",
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
        }

        item(key = "todo_summary") {
            Column(Modifier.padding(bottom = 22.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TodoStatCard(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Rounded.Assignment,
                        color = p.blue,
                        count = pendingCount,
                        label = "未交作业",
                        onClick = { onOpen(Route.Assignments) },
                    )
                    TodoStatCard(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Rounded.EventNote,
                        color = p.orange,
                        count = exams.size,
                        label = "待考科目",
                        onClick = { onOpen(Route.Exams) },
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TodoStatCard(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Rounded.WarningAmber,
                        color = p.red,
                        count = overdue,
                        label = "逾期作业",
                        onClick = { mode = 2; expanded = true },
                    )
                    TodoStatCard(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Rounded.Schedule,
                        color = p.tertiary,
                        count = tbd,
                        label = "时间待定",
                        onClick = { mode = 0; expanded = true },
                    )
                }
            }
        }

        item(key = "todo_section") {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 34.dp).padding(start = 2.dp, end = 2.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    when (mode) {
                        1 -> "待考科目"
                        2 -> "未交作业"
                        else -> "全部待办"
                    },
                    fontSize = V2Metrics.sectionSp,
                    fontWeight = FontWeight.Bold,
                    color = p.text,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { desc = !desc; expanded = false }
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("按截止时间", fontSize = V2Metrics.captionSp, fontWeight = FontWeight.Medium, color = p.accent)
                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = if (desc) "改为正序" else "改为倒序", tint = p.accent, modifier = Modifier.size(20.dp))
                }
            }
        }

        item(key = "todo_list") {
            Column(Modifier.fillMaxWidth()) {
                if (filtered.isEmpty()) {
                    V2Card {
                        V2EmptyState(
                            icon = Icons.Rounded.Assignment,
                            title = when {
                                query.isNotBlank() -> "没有找到「${query.trim()}」"
                                mode == 1 -> "暂无待考科目"
                                mode == 2 -> "暂无未交作业"
                                else -> "没有待办事项"
                            },
                            message = when {
                                query.isNotBlank() -> "换个关键词试试，或清空搜索查看全部待办。"
                                data.assignments.isEmpty() && data.exams.isEmpty() -> "学习通同步作业、教务同步考试后，会按截止时间出现在这里。"
                                else -> "当前筛选下没有内容。"
                            },
                            actionText = if (query.isNotBlank() || mode != 0) "查看全部" else "去教务同步",
                            onAction = {
                                if (query.isNotBlank() || mode != 0) { query = ""; mode = 0 } else onOpen(Route.Jw)
                            },
                        )
                    }
                } else {
                    V2Card(padding = PaddingValues(vertical = 2.dp)) {
                        visible.forEachIndexed { i, e ->
                            if (i > 0) V2RowDivider()
                            TodoRow(
                                e = e,
                                nowMs = nowMs,
                                manage = manage,
                                onToggle = {
                                    if (e.kind == TodoKind.EXAM) {
                                        vm.setExams(data.exams.filterNot { it.id == e.id })
                                        vm.note("已把「${e.title}」从待办里移除")
                                    } else {
                                        vm.toggleSubmitted(e.id)
                                        vm.note("已把「${e.title}」标记为已提交")
                                    }
                                },
                                onClick = { detail = e },
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { adding = true }
                                .padding(horizontal = 2.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = p.accent, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("新建待办", fontSize = V2Metrics.bodySp, fontWeight = FontWeight.Medium, color = p.accent)
                        }
                        Spacer(Modifier.weight(1f))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { expanded = !expanded }
                                .padding(horizontal = 2.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.FormatListBulleted, contentDescription = null, tint = p.accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                if (expanded) "收起" else "全部 ${filtered.size}",
                                fontSize = V2Metrics.bodySp,
                                fontWeight = FontWeight.Medium,
                                color = p.accent,
                            )
                        }
                    }
                }
            }
        }
    }

    if (adding) {
        TodoAddDialog(vm, data) { adding = false }
    }
    val d = detail
    if (d != null) {
        TodoDetailDialog(vm, data, d) { detail = null }
    }
    if (moreOpen) {
        TodoFilterDialog(
            mode = mode,
            desc = desc,
            onMode = { mode = it; expanded = false },
            onDesc = { desc = it; expanded = false },
            onDismiss = { moreOpen = false },
        )
    }
}

/** 参考稿的「编辑」胶囊：白底、无描边、极轻投影，文字 14sp。 */
@Composable
private fun SoftPill(text: String, onClick: () -> Unit) {
    val p = v2Palette()
    Box(
        modifier = Modifier
            .heightIn(min = 36.dp)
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
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = p.text, maxLines = 1)
    }
}

/** 摘要卡（参考稿）：左上彩色圆角图标、右上大数字、下方两字标签。 */
@Composable
private fun TodoStatCard(
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    count: Int,
    label: String,
    onClick: () -> Unit,
) {
    val p = v2Palette()
    V2Card(modifier = modifier, onClick = onClick, padding = PaddingValues(horizontal = 14.dp, vertical = 13.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            V2RoundIcon(icon = icon, color = color, size = 32.dp, iconSize = 18.dp)
            Spacer(Modifier.weight(1f))
            Text("$count", fontSize = 26.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, color = p.text)
        }
        Spacer(Modifier.height(14.dp))
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = p.text, maxLines = 1)
    }
}

/** 列表行（参考稿）：空心圆勾选位 + 标题 + 「日期 时间 · 地点」+ 右侧圆点分类。 */
@Composable
private fun TodoRow(e: TodoEntry, nowMs: Long, manage: Boolean, onToggle: () -> Unit, onClick: () -> Unit) {
    val p = v2Palette()
    val isExam = e.kind == TodoKind.EXAM
    val color = if (isExam) p.orange else p.blue
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .border(1.5.dp, if (p.dark) Color(0xFF4A4A4E) else Color(0xFFCFCFD6), CircleShape)
                .clickable(onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {}
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                e.title,
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.Medium,
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                todoSubtitle(e),
                fontSize = V2Metrics.captionSp,
                color = p.secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (manage) {
            Text(
                "删除",
                fontSize = V2Metrics.captionSp,
                fontWeight = FontWeight.Medium,
                color = p.red,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        } else {
            Box(Modifier.size(6.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(5.dp))
            Text(if (isExam) "考试" else "作业", fontSize = V2Metrics.captionSp, color = color, maxLines = 1)
        }
    }
}

/** 「1月11日 09:00 · 西1楼 309」；作业没有时间就只给日期与来源。 */
private fun todoSubtitle(e: TodoEntry): String {
    if (e.dueAt <= 0L) return listOf("时间待定", e.location.ifBlank { e.course.ifBlank { e.source } }).filter { it.isNotBlank() }.joinToString(" · ")
    val d = V2Logic.dateOf(e.dueAt)
    val dateText = "${d.monthValue}月${d.dayOfMonth}日"
    val timeText = if (e.kind == TodoKind.EXAM) " " + V2Logic.timeHm(V2Logic.timeOf(e.dueAt)) else ""
    val tail = e.location.ifBlank { e.course.ifBlank { e.source } }
    return listOf(dateText + timeText, tail).filter { it.isNotBlank() }.joinToString(" · ")
}

@Composable
private fun TodoFilterDialog(
    mode: Int,
    desc: Boolean,
    onMode: (Int) -> Unit,
    onDesc: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = v2Palette()
    V2DialogSurface(onDismiss = onDismiss, title = "筛选与排序") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("类型", fontSize = 12.sp, color = p.secondary)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("全部" to 0, "考试" to 1, "作业" to 2).forEach { (label, value) ->
                    val sel = mode == value
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (sel) p.accentSoft else p.fill)
                            .clickable { onMode(value) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, fontSize = 15.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) p.accent else p.text)
                    }
                }
            }
            Text("排序", fontSize = 12.sp, color = p.secondary)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("按截止时间 ↑" to false, "按截止时间 ↓" to true).forEach { (label, value) ->
                    val sel = desc == value
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (sel) p.accentSoft else p.fill)
                            .clickable { onDesc(value) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, fontSize = 14.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) p.accent else p.text)
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            V2PillButton("完成", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun TodoDetailDialog(vm: AppViewModel, data: AppData, e: TodoEntry, onDismiss: () -> Unit) {
    val p = v2Palette()
    val isExam = e.kind == TodoKind.EXAM
    V2DialogSurface(onDismiss = onDismiss, title = e.title) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DetailText("类型", if (isExam) "考试" else "作业")
            DetailText("课程 / 科目", e.course.ifBlank { "未分课程" })
            DetailText(if (isExam) "开考时间" else "截止时间", if (e.dueAt > 0L) V2Logic.todoDateLine(e).substringAfter(" ") else "时间待定")
            DetailText("来源", e.source)
            if (isExam) {
                if (e.location.isNotBlank()) DetailText("考场", e.location)
                if (e.seat.isNotBlank()) DetailText("座位", e.seat)
                if (e.method.isNotBlank()) DetailText("方式", e.method)
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isExam) {
                    V2PillButton("标记已完成", onClick = { vm.toggleSubmitted(e.id); onDismiss() }, modifier = Modifier.weight(1f))
                } else {
                    V2PillButton("查看全部考试", onClick = { onDismiss(); vm.note("在「考试安排」里查看完整考试信息") }, modifier = Modifier.weight(1f))
                }
                V2PillButtonOutline("删除", onClick = {
                    if (isExam) vm.setExams(data.exams.filterNot { it.id == e.id }) else vm.removeAssignment(e.id)
                    onDismiss()
                }, modifier = Modifier.weight(1f))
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
private fun DetailText(label: String, value: String) {
    val p = v2Palette()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, fontSize = 13.sp, color = p.secondary, modifier = Modifier.width(78.dp))
        Text(value, fontSize = 14.sp, lineHeight = 20.sp, color = p.text, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun TodoAddDialog(vm: AppViewModel, data: AppData, onDismiss: () -> Unit) {
    val p = v2Palette()
    var isExam by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    var whenText by remember { mutableStateOf("") }
    var whereText by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val fieldColors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
        focusedTextColor = p.text,
        unfocusedTextColor = p.text,
        focusedBorderColor = p.accent,
        unfocusedBorderColor = p.hairline,
        cursorColor = p.accent,
        focusedLabelColor = p.accent,
        unfocusedLabelColor = p.secondary,
    )
    val fmt = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm") }
    V2DialogSurface(onDismiss = onDismiss, title = "新建待办") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("作业" to false, "考试" to true).forEach { (label, exam) ->
                    val sel = isExam == exam
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (sel) p.accentSoft else p.fill)
                            .clickable { isExam = exam },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, fontSize = 15.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) p.accent else p.text)
                    }
                }
            }
            OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(if (isExam) "考试名称" else "作业标题") }, singleLine = true, colors = fieldColors, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = subject, onValueChange = { subject = it }, label = { Text(if (isExam) "科目（可选）" else "课程 / 科目") }, singleLine = true, colors = fieldColors, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = whenText, onValueChange = { whenText = it; error = "" }, label = { Text("${if (isExam) "开考" else "截止"}时间  yyyy-MM-dd HH:mm") }, singleLine = true, colors = fieldColors, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            if (isExam) {
                OutlinedTextField(value = whereText, onValueChange = { whereText = it }, label = { Text("考场（可选）") }, singleLine = true, colors = fieldColors, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            }
            if (error.isNotBlank()) Text(error, fontSize = 12.sp, color = p.red)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                V2PillButtonOutline("取消", onClick = onDismiss, modifier = Modifier.weight(1f))
                V2PillButton("保存", enabled = title.isNotBlank(), onClick = {
                    val n = title.trim()
                    val dt = runCatching { LocalDateTime.parse(whenText.trim(), fmt) }.getOrNull()
                    if (n.isEmpty()) { error = "请填写标题"; return@V2PillButton }
                    if (dt == null) { error = "时间格式应为 yyyy-MM-dd HH:mm，例如 2026-01-26 23:59"; return@V2PillButton }
                    val epoch = dt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    if (isExam) {
                        val date = dt.toLocalDate().toString()
                        val start = "%02d:%02d".format(dt.hour, dt.minute)
                        val end = "%02d:%02d".format((dt.hour + 2) % 24, dt.minute)
                        vm.setExams(
                            data.exams + Exam(
                                id = "v2-${System.currentTimeMillis()}",
                                name = n,
                                date = date,
                                start = start,
                                end = end,
                                room = whereText.trim(),
                                source = "手动",
                            ),
                        )
                    } else {
                        vm.addAssignment(
                            Assignment(
                                id = "v2-${System.currentTimeMillis()}",
                                subject = subject.trim().ifBlank { "未分课程" },
                                title = n,
                                dueAt = epoch,
                                source = "手动",
                            ),
                        )
                    }
                    onDismiss()
                }, modifier = Modifier.weight(1f))
            }
        }
    }
}
