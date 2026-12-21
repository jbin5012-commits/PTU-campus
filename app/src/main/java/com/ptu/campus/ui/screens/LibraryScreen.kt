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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ptu.campus.net.LibBusySlot
import com.ptu.campus.net.LibReserve
import com.ptu.campus.net.LibRoom
import com.ptu.campus.net.LibRule
import com.ptu.campus.net.LibRules
import com.ptu.campus.net.LibSlotPlanner
import com.ptu.campus.net.LibSpace
import com.ptu.campus.net.LibtopClock
import com.ptu.campus.net.OpacClient
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.DemoNote
import com.ptu.campus.ui.EmptyHint
import com.ptu.campus.ui.ErrorState
import com.ptu.campus.ui.InfoRow
import com.ptu.campus.ui.LibraryController
import com.ptu.campus.ui.LoadingState
import com.ptu.campus.ui.PageHeader
import com.ptu.campus.ui.PillChip
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuDialog
import com.ptu.campus.ui.PtuTextField
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Segmented
import java.time.Duration
import java.time.LocalDate

/**
 * 图书馆：一个页面三个标签。
 *  - 馆藏检索：超星发现匿名检索（mfindptu.libsp.cn），补充在架/电子书数量，无需登录
 *  - 空间预约：智慧莆院统一认证后查询静音舱/研讨室，选日期与时段提交预约
 *  - 我的预约：列表、状态、开门密码（官方返回时展示）、取消
 */
@Composable
fun LibraryScreen(vm: AppViewModel, onBack: () -> Unit, onOpenLogin: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val ctl = vm.library
    val lib = vm.lib
    val opac = vm.opac

    LaunchedEffect(Unit) { ctl.refreshSession() }
    LaunchedEffect(lib.notice) {
        if (lib.notice.isNotBlank()) {
            vm.note(lib.notice)
            ctl.consumeNotice()
        }
    }
    LaunchedEffect(ctl.lastNotice) {
        if (ctl.lastNotice.isNotBlank()) {
            vm.note(ctl.lastNotice)
            ctl.consumeLastNotice()
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        PageHeader(
            title = "图书馆",
            eyebrow = "LIBRARY",
            subtitle = "馆藏检索 · 空间预约",
            onBack = onBack,
        )
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = t.spacing.page).padding(bottom = t.spacing.xxl),
        ) {
            Segmented(
                options = listOf("馆藏检索", "空间预约", "我的预约"),
                selected = lib.tab,
                onSelect = { ctl.selectTab(it) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(t.spacing.lg))
            when (lib.tab) {
                0 -> OpacPane(vm, ctl, opac)
                1 -> SpacesPane(vm, ctl, onOpenLogin)
                else -> ReservesPane(vm, ctl, onOpenLogin)
            }
        }
    }
}

// ======================= 馆藏检索 =======================

@Composable
private fun OpacPane(vm: AppViewModel, ctl: LibraryController, opac: com.ptu.campus.ui.OpacUiState) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    var q by remember { mutableStateOf(opac.query) }

    PtuTextField(
        value = q,
        onValueChange = { q = it },
        modifier = Modifier.fillMaxWidth(),
        label = "书名 / 作者 / 关键词",
        placeholder = "例如：高等数学",
        leadingIcon = { androidx.compose.material3.Icon(Icons.Outlined.Search, contentDescription = null, tint = p.textDim) },
        trailingIcon = {
            TextButton(onClick = { ctl.search(q) }, enabled = !opac.loading) {
                Text("检索", color = p.accent, fontWeight = FontWeight.SemiBold)
            }
        },
    )
    Spacer(Modifier.height(t.spacing.md))
    DemoNote("馆藏检索来自图书馆发现系统（mfindptu.libsp.cn），匿名即可查询；在架数量为查询时快照，以馆内实际为准。")

    Spacer(Modifier.height(t.spacing.md))
    when {
        opac.loading -> LoadingState("正在检索馆藏…")
        opac.error.isNotBlank() && opac.items.isEmpty() -> ErrorState(
            message = opac.error,
            onRetry = { ctl.search(q) },
            title = "检索失败",
        )
        !opac.searched -> PtuCard(Modifier.fillMaxWidth()) {
            Text("查馆藏", fontSize = t.type.section, fontWeight = FontWeight.SemiBold, color = p.text)
            Spacer(Modifier.height(t.spacing.xs))
            Text("输入书名、作者或关键词后点「检索」，可查看馆藏册数、在架情况与电子书数量。", fontSize = t.type.body, color = p.textDim, lineHeight = t.type.body * 1.5)
        }
        opac.items.isEmpty() -> EmptyHint("没有找到相关馆藏，换个关键词试试")
        else -> {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("共 ${opac.total} 条 · 已显示 ${opac.items.size} 条", fontSize = t.type.caption, color = p.textDim, modifier = Modifier.weight(1f))
                if (opac.loadingMore) Text("正在加载…", fontSize = t.type.caption, color = p.accent)
            }
            Spacer(Modifier.height(t.spacing.sm))
            opac.items.forEach { book ->
                OpacBookCard(book)
                Spacer(Modifier.height(t.spacing.sm))
            }
            if (opac.error.isNotBlank()) {
                Text(opac.error, fontSize = t.type.caption, color = p.danger, lineHeight = t.type.caption * 1.5)
                Spacer(Modifier.height(t.spacing.xs))
            }
            if (!opac.finished) {
                OutlinedButton(
                    onClick = { ctl.loadMoreOpac() },
                    enabled = !opac.loadingMore,
                    modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                ) { Text(if (opac.loadingMore) "加载中…" else "加载更多", color = p.accent) }
            } else if (opac.items.isNotEmpty()) {
                Text("已显示全部结果", fontSize = t.type.caption, color = p.textDim, modifier = Modifier.padding(top = t.spacing.xs))
            }
        }
    }
}

@Composable
private fun OpacBookCard(book: OpacClient.Book) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    var expanded by remember(book.recordId) { mutableStateOf(false) }
    PtuCard(Modifier.fillMaxWidth()) {
        Text(book.title.ifBlank { "（无题名）" }, fontSize = t.type.section, fontWeight = FontWeight.SemiBold, color = p.text, lineHeight = t.type.section * 1.4)
        val byline = listOf(book.author, book.publisher, book.publishYear).filter { it.isNotBlank() }.joinToString(" · ")
        if (byline.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(byline, fontSize = t.type.caption, color = p.textDim, lineHeight = t.type.caption * 1.5, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val codes = buildList {
            if (book.docName.isNotBlank()) add(book.docName)
            if (book.isbn.isNotBlank()) add("ISBN ${book.isbn}")
            if (book.callNo.isNotBlank()) add("索书号 ${book.callNo}")
        }
        if (codes.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(codes.joinToString(" · "), fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp)
        }
        Spacer(Modifier.height(t.spacing.xs))
        val holdings = buildList {
            if (book.hasPhysical) add("馆藏 ${book.physicalCount} 册")
            if (book.hasOnShelf) add("在架 ${book.onShelfCount} 册")
            if (book.hasEbook) add("电子书 ${book.eCount}")
        }
        if (holdings.isNotEmpty()) {
            Text(
                holdings.joinToString(" · "),
                fontSize = t.type.caption,
                fontWeight = FontWeight.Medium,
                color = if (book.hasOnShelf) p.green else p.accent,
            )
        }
        if (book.abstractText.isNotBlank()) {
            Spacer(Modifier.height(t.spacing.xs))
            Text(
                book.abstractText,
                fontSize = t.type.caption,
                color = p.textDim,
                lineHeight = t.type.caption * 1.55,
                maxLines = if (expanded) 12 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (expanded) "收起简介" else "展开简介",
                fontSize = 11.sp,
                color = p.accent,
                modifier = Modifier.padding(top = 4.dp).clickable { expanded = !expanded },
            )
        }
    }
}

// ======================= 登录提示 =======================

@Composable
private fun LoginPrompt(ctl: LibraryController, onOpenLogin: () -> Unit, message: String = "") {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth()) {
        Text("登录后查询与预约", fontSize = t.type.section, fontWeight = FontWeight.SemiBold, color = p.text)
        Spacer(Modifier.height(t.spacing.xs))
        Text(
            "用智慧莆院学号与密码登录图书馆系统，可查询静音舱、研讨室的空闲时段并提交预约、查看或取消自己的预约。密码只用于向学校统一认证提交一次，不保存在本机；滑块验证码在本页内拖动完成。",
            fontSize = t.type.body, color = p.textDim, lineHeight = t.type.body * 1.5,
        )
        if (message.isNotBlank()) {
            Spacer(Modifier.height(t.spacing.xs))
            Text(message, fontSize = t.type.caption, color = p.danger, lineHeight = t.type.caption * 1.5)
        }
        Spacer(Modifier.height(t.spacing.md))
        Button(
            onClick = onOpenLogin,
            colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
            modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
        ) { Text("登录图书馆") }
    }
}

// ======================= 空间预约 =======================

@Composable
private fun SpacesPane(vm: AppViewModel, ctl: LibraryController, onOpenLogin: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val lib = vm.lib

    if (!lib.loggedIn) {
        LoginPrompt(ctl, onOpenLogin, message = lib.spacesError)
        return
    }

    // 用户条
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(lib.user.name.ifBlank { "已登录" }, fontSize = t.type.body, fontWeight = FontWeight.SemiBold, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = buildList {
                if (lib.user.username.isNotBlank()) add(lib.user.username)
                add(lib.user.identText)
                if (lib.user.deptName.isNotBlank()) add(lib.user.deptName)
                if (lib.user.violationsCount > 0) add("违约 ${lib.user.violationsCount} 次")
            }.joinToString(" · ")
            Text(sub, fontSize = t.type.caption, color = p.textDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = { ctl.logout() }, enabled = !lib.submitting) { Text("退出", color = p.textDim) }
    }
    Spacer(Modifier.height(t.spacing.sm))

    val space = lib.spaces.firstOrNull { it.id == lib.selectedSpaceId }
    if (space == null) {
        DemoNote("选择一个空间类型查看房间。开放时间、单次时长、人数要求均取自图书馆预约规则，并已按你的身份匹配。")
        Spacer(Modifier.height(t.spacing.md))
        when {
            lib.spacesLoading && lib.spaces.isEmpty() -> LoadingState("正在读取空间列表…")
            lib.spacesError.isNotBlank() && lib.spaces.isEmpty() -> ErrorState(
                message = lib.spacesError, onRetry = { ctl.loadSpaces() }, title = "空间列表加载失败",
            )
            lib.spaces.isEmpty() -> EmptyHint("图书馆暂未开放可预约空间")
            else -> {
                lib.spaces.forEach { s ->
                    SpaceCard(s, identCode = lib.user.identCode, onClick = { ctl.openSpace(s.id) })
                    Spacer(Modifier.height(t.spacing.sm))
                }
                if (lib.spacesError.isNotBlank()) {
                    Text(lib.spacesError, fontSize = t.type.caption, color = p.danger)
                }
                TextButton(onClick = { ctl.loadSpaces() }, enabled = !lib.spacesLoading) {
                    Text(if (lib.spacesLoading) "刷新中…" else "刷新空间与规则", color = p.accent)
                }
            }
        }
        return
    }

    // 房间列表
    var roomQuery by remember(lib.selectedSpaceId) { mutableStateOf(lib.roomsQuery) }
    var booking by remember(lib.selectedSpaceId) { mutableStateOf<LibRoom?>(null) }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { ctl.closeSpace() }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)) {
            Text("‹ 全部空间", color = p.accent)
        }
        Text(space.name, fontSize = t.type.section, fontWeight = FontWeight.SemiBold, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        TextButton(onClick = { ctl.loadSpaces() }, enabled = !lib.spacesLoading) { Text("刷新", color = p.accent) }
    }
    val rule = LibRules.forUser(space.rules, lib.user.identCode)
    if (rule != null) {
        PtuCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
            RuleLines(rule)
        }
        Spacer(Modifier.height(t.spacing.sm))
    }
    if (lib.spacesError.isNotBlank()) {
        Text(lib.spacesError, fontSize = t.type.caption, color = p.danger)
        Spacer(Modifier.height(t.spacing.xs))
    }

    PtuTextField(
        value = roomQuery,
        onValueChange = { roomQuery = it },
        modifier = Modifier.fillMaxWidth(),
        label = "房间号 / 名称",
        placeholder = "例如：${space.name}-508 或直接留空",
        leadingIcon = { androidx.compose.material3.Icon(Icons.Outlined.Search, contentDescription = null, tint = p.textDim) },
        trailingIcon = {
            TextButton(onClick = { ctl.searchRooms(roomQuery) }, enabled = !lib.roomsLoading) {
                Text("搜索", color = p.accent, fontWeight = FontWeight.SemiBold)
            }
        },
    )
    Spacer(Modifier.height(t.spacing.sm))
    when {
        lib.roomsLoading && lib.rooms.isEmpty() -> LoadingState("正在读取房间…")
        lib.roomsError.isNotBlank() && lib.rooms.isEmpty() -> ErrorState(
            message = lib.roomsError, onRetry = { ctl.retryRooms() }, title = "房间列表加载失败",
        )
        lib.rooms.isEmpty() -> EmptyHint(if (lib.roomsQuery.isBlank()) "该空间暂无可预约房间" else "没有匹配「${lib.roomsQuery}」的房间")
        else -> {
            Text("共 ${lib.roomsTotal} 间 · 已显示 ${lib.rooms.size} 间", fontSize = t.type.caption, color = p.textDim)
            Spacer(Modifier.height(t.spacing.xs))
            lib.rooms.forEach { room ->
                RoomCard(room, lib.campusLabels, onClick = { booking = room })
                Spacer(Modifier.height(t.spacing.sm))
            }
            if (lib.roomsError.isNotBlank()) {
                Text(lib.roomsError, fontSize = t.type.caption, color = p.danger)
                Spacer(Modifier.height(t.spacing.xs))
            }
            if (!lib.roomsFinished) {
                OutlinedButton(
                    onClick = { ctl.loadMoreRooms() },
                    enabled = !lib.roomsLoading,
                    modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                ) { Text(if (lib.roomsLoading) "加载中…" else "加载更多房间", color = p.accent) }
            }
        }
    }

    booking?.let { room ->
        BookingDialog(vm, ctl, room, space, rule, onDismiss = { booking = null })
    }
}

@Composable
private fun RuleLines(rule: LibRule) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val open = LibSlotPlanner.fmt(LibSlotPlanner.openMinutes(rule))
    val close = LibSlotPlanner.fmt(LibSlotPlanner.closeMinutes(rule))
    val lines = buildList {
        add("开放时间 $open–$close · 单次 ${rule.durationText()}")
        add("预约人数 ${rule.minParti}–${rule.maxParti} 人 · 至少 ${rule.minSign} 人签到")
        add("可约今天起 ${rule.maxReserveDays.coerceIn(1, 31)} 天" + (if (rule.numWeek > 0) " · 每周 ${rule.numWeek} 次" else ""))
        add("适用对象：${rule.identText()}" + (if (rule.aheadOfTime > 0) " · 可提前 ${rule.aheadOfTime} 分钟入场" else ""))
    }
    lines.forEachIndexed { i, line ->
        if (i > 0) Spacer(Modifier.height(3.dp))
        Text(line, fontSize = 12.sp, color = if (i == 0) p.text else p.textDim, lineHeight = 17.sp)
    }
}

@Composable
private fun SpaceCard(s: LibSpace, identCode: String, onClick: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Icon(Icons.Outlined.MenuBook, contentDescription = null, tint = p.accent, modifier = Modifier.width(22.dp).height(22.dp))
            Spacer(Modifier.width(t.spacing.sm))
            Text(s.name, fontSize = t.type.section, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.weight(1f))
            Text("查看房间 ›", fontSize = t.type.caption, color = p.accent)
        }
        if (s.summary.isNotBlank()) {
            Spacer(Modifier.height(t.spacing.xs))
            Text(s.summary, fontSize = t.type.caption, color = p.textDim, lineHeight = t.type.caption * 1.55, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val rule = LibRules.forUser(s.rules, identCode)
        Spacer(Modifier.height(t.spacing.sm))
        if (rule == null) {
            Text("该空间暂未返回预约规则", fontSize = t.type.caption, color = p.textDim)
        } else {
            RuleLines(rule)
        }
    }
}

@Composable
private fun RoomCard(room: LibRoom, campusLabels: Map<String, String>, onClick: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(room.name, fontSize = t.type.section, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("预约 ›", fontSize = t.type.caption, color = p.accent, fontWeight = FontWeight.SemiBold)
        }
        val place = buildList {
            val campus = campusLabels[room.campusCode].orEmpty()
            if (campus.isNotBlank()) add(campus)
            if (room.floor.isNotBlank()) add("${room.floor} 楼")
            if (room.information.isNotBlank()) add(room.information)
        }.joinToString(" · ")
        if (place.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            InfoRow(Icons.Outlined.Place, place)
        }
        val rule = room.rules.firstOrNull()
        if (rule != null) {
            Spacer(Modifier.height(4.dp))
            InfoRow(
                Icons.Outlined.Schedule,
                "${LibSlotPlanner.fmt(LibSlotPlanner.openMinutes(rule))}–${LibSlotPlanner.fmt(LibSlotPlanner.closeMinutes(rule))} · 单次 ${rule.durationText()} · ${rule.minParti}–${rule.maxParti} 人",
            )
        }
    }
}

/** 预约弹窗：日期、开始/结束时段（按规则生成），展示已占用时段，二次确认后提交。 */
@Composable
private fun BookingDialog(
    vm: AppViewModel,
    ctl: LibraryController,
    room: LibRoom,
    space: LibSpace,
    rule: LibRule?,
    onDismiss: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val lib = vm.lib
    var submitError by remember { mutableStateOf("") }
    var confirming by remember { mutableStateOf(false) }
    val today = remember(room.id) { LibtopClock.today() }

    Dialog(onDismissRequest = { if (!lib.submitting) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(20.dp), color = p.surface) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = t.spacing.lg).padding(top = t.spacing.lg, bottom = t.spacing.md)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text("预约 ${room.name}", fontSize = t.type.title, fontWeight = FontWeight.Bold, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(t.spacing.xs))
                if (rule == null) {
                    Text("该房间暂无可用的预约规则，无法预约。", fontSize = t.type.body, color = p.danger)
                    Spacer(Modifier.height(t.spacing.md))
                    TextButton(onClick = onDismiss) { Text("关闭", color = p.accent) }
                    return@Column
                }
                RuleLines(rule)
                Spacer(Modifier.height(t.spacing.md))

                val dates = LibSlotPlanner.dates(rule, today)
                var date by remember(room.id) { mutableStateOf(dates.first()) }
                SectionTitle("日期")
                ChipGrid(dates.map { "${LibSlotPlanner.dayLabel(it, today)} ${it.monthValue}-${it.dayOfMonth}" }, dates.indexOf(date)) { idx -> date = dates[idx]; submitError = "" }
                Spacer(Modifier.height(t.spacing.xs))

                // 选中日期即查询占用；结果回来前不放开提交。
                LaunchedEffect(room.id, date) { ctl.loadBusy(room, date) }
                val fresh = lib.busyRoomId == room.id && lib.busyDate == date.toString()
                val busy: List<LibBusySlot> = if (fresh) lib.busy else emptyList()
                val busyLoading = !fresh || lib.busyLoading
                val busyError = if (fresh) lib.busyError else ""

                val allStarts = LibSlotPlanner.startOptions(rule)
                val availableStarts = if (busyLoading || busyError.isNotBlank()) emptyList() else allStarts.filter { s ->
                    LibSlotPlanner.endOptions(rule, s).any { e -> !LibSlotPlanner.overlaps(busy, date, s, e) }
                }
                var start by remember(room.id) { mutableStateOf<Int?>(null) }
                LaunchedEffect(date, busyLoading, availableStarts) {
                    if (!busyLoading && (start == null || start !in availableStarts)) start = availableStarts.firstOrNull()
                }
                val availableEnds = if (start != null && !busyLoading && busyError.isBlank()) {
                    LibSlotPlanner.endOptions(rule, start!!).filter { e -> !LibSlotPlanner.overlaps(busy, date, start!!, e) }
                } else emptyList()
                var end by remember(room.id) { mutableStateOf<Int?>(null) }
                LaunchedEffect(start, busyLoading, availableEnds) {
                    if (end == null || end !in availableEnds) end = availableEnds.firstOrNull()
                }

                when {
                    busyLoading -> Text("正在查询当天已被预约的时段…", fontSize = t.type.caption, color = p.textDim)
                    busyError.isNotBlank() -> Text("占用时段查询失败：$busyError。请关闭重试，暂不能提交。", fontSize = t.type.caption, color = p.danger, lineHeight = t.type.caption * 1.5)
                    busy.isEmpty() -> Text("当天暂未被预约，以下时段均可选择（以提交时服务端校验为准）。", fontSize = t.type.caption, color = p.textDim, lineHeight = t.type.caption * 1.5)
                    else -> {
                        val occupied = busy.mapNotNull { slot ->
                            val s = LibSlotPlanner.parseDateTime(slot.startDate)?.toLocalTime()?.let { it.hour * 60 + it.minute } ?: return@mapNotNull null
                            val e = LibSlotPlanner.parseDateTime(slot.endDate)?.toLocalTime()?.let { it.hour * 60 + it.minute } ?: return@mapNotNull null
                            "${LibSlotPlanner.fmt(s)}–${LibSlotPlanner.fmt(if (e == 0) 24 * 60 else e)}"
                        }.distinct()
                        if (occupied.isNotEmpty()) {
                            InfoRow(Icons.Outlined.EventAvailable, "已被预约：${occupied.joinToString("、")}", color = p.amber)
                        }
                    }
                }
                Spacer(Modifier.height(t.spacing.md))

                SectionTitle("开始时间")
                if (busyLoading) {
                    Text("加载中…", fontSize = t.type.caption, color = p.textDim)
                } else if (busyError.isBlank() && availableStarts.isEmpty()) {
                    Text("当天已没有可预约的时段，请换一天。", fontSize = t.type.body, color = p.danger)
                } else if (availableStarts.isNotEmpty()) {
                    ChipGrid(availableStarts.map { LibSlotPlanner.fmt(it) }, availableStarts.indexOf(start)) { idx -> start = availableStarts[idx]; submitError = "" }
                }

                SectionTitle("结束时间")
                if (availableEnds.isNotEmpty()) {
                    ChipGrid(availableEnds.map { LibSlotPlanner.fmt(it) }, availableEnds.indexOf(end)) { idx -> end = availableEnds[idx]; submitError = "" }
                } else if (!busyLoading && availableStarts.isNotEmpty()) {
                    Text("请先选择开始时间", fontSize = t.type.caption, color = p.textDim)
                }

                val s = start
                val e = end
                if (s != null && e != null) {
                    Spacer(Modifier.height(t.spacing.sm))
                    Text(
                        "$date ${LibSlotPlanner.fmt(s)}–${LibSlotPlanner.fmt(e)} · 共 ${LibSlotPlanner.durationText(e - s)}",
                        fontSize = t.type.body, fontWeight = FontWeight.SemiBold, color = p.accent,
                    )
                }
                if (rule.maxParti > 0) {
                    Spacer(Modifier.height(t.spacing.xs))
                    InfoRow(Icons.Outlined.Group, "本次预约人数上限 ${rule.maxParti} 人；邀请成员、签到与开门请以图书馆官方页面为准。")
                }

                if (submitError.isNotBlank()) {
                    Spacer(Modifier.height(t.spacing.sm))
                    Text(submitError, fontSize = t.type.caption, color = p.danger, lineHeight = t.type.caption * 1.5)
                }
                Spacer(Modifier.height(t.spacing.lg))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    OutlinedButton(onClick = onDismiss, enabled = !lib.submitting, modifier = Modifier.weight(1f).heightIn(min = t.spacing.touch)) {
                        Text("取消", color = p.textDim)
                    }
                    Button(
                        onClick = {
                            submitError = ""
                            if (s == null || e == null) {
                                submitError = "请选择开始与结束时间"
                            } else {
                                val err = LibSlotPlanner.validate(rule, date, s, e, today, if (date == today) LibtopClock.nowMinutes() else null)
                                    ?: if (LibSlotPlanner.overlaps(busy, date, s, e)) "所选时段已被占用，请换个时间" else null
                                if (err != null) submitError = err else confirming = true
                            }
                        },
                        enabled = !lib.submitting && !busyLoading && busyError.isBlank() && s != null && e != null,
                        colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                        modifier = Modifier.weight(1f).heightIn(min = t.spacing.touch),
                    ) { Text(if (lib.submitting) "提交中…" else "确认预约") }
                }
                Spacer(Modifier.height(t.spacing.xs))
                Text("提交后进入图书馆审核，审核结果与开门码以官方系统为准。", fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp)

                if (confirming && s != null && e != null) {
                    PtuDialog(
                        onDismissRequest = { confirming = false },
                        title = "确认提交预约",
                        text = "${room.name}\n$date ${LibSlotPlanner.fmt(s)}–${LibSlotPlanner.fmt(e)}（${LibSlotPlanner.durationText(e - s)}）\n提交后由图书馆系统审核；累计违约会影响后续预约权限。",
                        confirmLabel = "提交预约",
                        onConfirm = {
                            confirming = false
                            ctl.reserve(room, space, date, s, e) { err ->
                                if (err == null) onDismiss() else submitError = err
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = PtuTheme.palette.textDim,
        modifier = Modifier.padding(bottom = 4.dp),
    )
}

/** 多选一的小胶囊网格：每行固定 [columns] 个，等宽铺满。 */
@Composable
private fun ChipGrid(labels: List<String>, selectedIndex: Int, columns: Int = 4, onSelect: (Int) -> Unit) {
    val t = PtuTheme.tokens
    Column(Modifier.fillMaxWidth()) {
        labels.chunked(columns).forEachIndexed { rowIdx, row ->
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEachIndexed { colIdx, label ->
                    val idx = rowIdx * columns + colIdx
                    PillChip(text = label, selected = idx == selectedIndex, onClick = { onSelect(idx) }, modifier = Modifier.weight(1f))
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// ======================= 我的预约 =======================

@Composable
private fun ReservesPane(vm: AppViewModel, ctl: LibraryController, onOpenLogin: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val lib = vm.lib
    var cancelTarget by remember { mutableStateOf<LibReserve?>(null) }

    if (!lib.loggedIn) {
        LoginPrompt(ctl, onOpenLogin, message = lib.reservesError)
        return
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("我的预约", fontSize = t.type.section, fontWeight = FontWeight.SemiBold, color = p.text)
            if (lib.reservesTotal > 0) Text("共 ${lib.reservesTotal} 条 · 已显示 ${lib.reserves.size} 条", fontSize = t.type.caption, color = p.textDim)
        }
        TextButton(onClick = { ctl.loadReserves(reset = true) }, enabled = !lib.reservesLoading) {
            androidx.compose.material3.Icon(Icons.Outlined.Refresh, contentDescription = null, tint = p.accent, modifier = Modifier.width(18.dp).height(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(if (lib.reservesLoading) "刷新中…" else "刷新", color = p.accent)
        }
    }
    Spacer(Modifier.height(t.spacing.xs))

    when {
        lib.reservesLoading && lib.reserves.isEmpty() -> LoadingState("正在读取预约记录…")
        lib.reservesError.isNotBlank() && lib.reserves.isEmpty() -> ErrorState(
            message = lib.reservesError, onRetry = { ctl.loadReserves(reset = true) }, title = "预约记录加载失败",
        )
        lib.reserves.isEmpty() -> PtuCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(vertical = t.spacing.md), horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.material3.Icon(Icons.Outlined.CalendarMonth, contentDescription = null, tint = p.textDim, modifier = Modifier.width(32.dp).height(32.dp))
                Spacer(Modifier.height(t.spacing.sm))
                Text("还没有预约记录", fontSize = t.type.body, fontWeight = FontWeight.SemiBold, color = p.text)
                Spacer(Modifier.height(4.dp))
                Text("在「空间预约」里选择空间、房间与时段提交预约，提交后会显示在这里。", fontSize = t.type.caption, color = p.textDim, lineHeight = t.type.caption * 1.5)
            }
        }
        else -> {
            lib.reserves.forEach { r ->
                ReserveCard(
                    r,
                    statusLabel = lib.statusLabels[r.statusId] ?: defaultStatusLabel(r.statusId),
                    cancelling = lib.cancellingId == r.id,
                    onCancel = { cancelTarget = r },
                )
                Spacer(Modifier.height(t.spacing.sm))
            }
            if (lib.reservesError.isNotBlank()) {
                Text(lib.reservesError, fontSize = t.type.caption, color = p.danger, lineHeight = t.type.caption * 1.5)
                Spacer(Modifier.height(t.spacing.xs))
            }
            if (!lib.reservesFinished) {
                OutlinedButton(
                    onClick = { ctl.loadMoreReserves() },
                    enabled = !lib.reservesLoading,
                    modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                ) { Text(if (lib.reservesLoading) "加载中…" else "加载更多", color = p.accent) }
            }
        }
    }
    Spacer(Modifier.height(t.spacing.sm))
    DemoNote("状态与开门密码均来自图书馆系统；预约开始前可取消（等待审核 / 审核通过且未到结束时间），审核结果以官方为准。")

    cancelTarget?.let { target ->
        PtuDialog(
            onDismissRequest = { cancelTarget = null },
            title = "取消预约",
            text = "确定取消 ${target.roomName} ${target.startDate} 至 ${target.endDate.substringAfter(' ', "")} 的预约吗？取消后名额会释放，是否可重新预约以系统为准。",
            confirmLabel = "确认取消预约",
            onConfirm = {
                cancelTarget = null
                ctl.cancelReserve(target.id)
            },
        )
    }
}

private fun defaultStatusLabel(id: String): String = when (id) {
    "1" -> "等待审核"
    "2" -> "审核通过"
    "3" -> "审核不通过"
    "4" -> "已取消"
    "5" -> "审核超时"
    else -> "状态 $id"
}

@Composable
private fun ReserveCard(r: LibReserve, statusLabel: String, cancelling: Boolean, onCancel: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val statusColor: Color = when (r.statusId) {
        "2" -> p.green
        "1" -> p.accent
        "3" -> p.amber
        else -> p.textDim
    }
    val start = LibSlotPlanner.parseDateTime(r.startDate)
    val end = LibSlotPlanner.parseDateTime(r.endDate)
    val canCancel = !r.isCancelled && (r.statusId == "1" || r.statusId == "2") &&
        end != null && end.isAfter(LibtopClock.now().withSecond(0).withNano(0))

    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(r.roomName.ifBlank { "图书馆空间" }, fontSize = t.type.section, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Box(Modifier.background(p.surfaceAlt, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                Text(statusLabel, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = statusColor, maxLines = 1)
            }
        }
        if (r.openPass.isNotBlank()) {
            Spacer(Modifier.height(t.spacing.xs))
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Icon(Icons.Outlined.LockOpen, contentDescription = null, tint = p.accent, modifier = Modifier.width(16.dp).height(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("开门密码 ${r.openPass}", fontSize = t.type.body, fontWeight = FontWeight.SemiBold, color = p.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(t.spacing.xs))
        val endText = r.endDate.substringAfter(' ', r.endDate)
        Text("${r.startDate} – $endText", fontSize = t.type.body, color = p.text, lineHeight = t.type.body * 1.4)
        if (start != null && end != null) {
            val mins = Duration.between(start, end).toMinutes()
            if (mins > 0) Text("时长 ${LibSlotPlanner.durationText(mins.toInt())}", fontSize = t.type.caption, color = p.textDim)
        }
        val people = buildList {
            if (r.maxParti > 0) add("最高 ${r.maxParti} 人")
            if (r.minParti > 0) add("最低 ${r.minParti} 人")
            if (r.numberCurrent > 0) add("当前 ${r.numberCurrent} 人")
        }.joinToString(" · ")
        if (people.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(people, fontSize = t.type.caption, color = p.textDim)
        }
        if (r.createTime.isNotBlank()) {
            Text("提交于 ${r.createTime}", fontSize = 11.sp, color = p.textDim)
        }
        if (canCancel) {
            Spacer(Modifier.height(t.spacing.sm))
            OutlinedButton(
                onClick = onCancel,
                enabled = !cancelling,
                modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
            ) { Text(if (cancelling) "正在取消…" else "取消预约", color = p.danger) }
        }
    }
}
