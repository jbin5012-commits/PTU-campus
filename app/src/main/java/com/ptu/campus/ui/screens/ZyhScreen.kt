package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.ZyhData
import com.ptu.campus.data.ZyhHoursRow
import com.ptu.campus.data.ZyhSummary
import com.ptu.campus.data.ZyhUiGate
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.EmptyState
import com.ptu.campus.ui.ErrorState
import com.ptu.campus.ui.GlassButton
import com.ptu.campus.ui.GlassIconButton
import com.ptu.campus.ui.LoadingState
import com.ptu.campus.ui.PageHeader
import com.ptu.campus.ui.PillChip
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel

/**
 * 志愿汇页面：总时长 / 荣誉时数 / 活动时数 / 我的。
 *
 * 只读。报名、签到、时长申诉一律回官方渠道，这里不提供写操作。
 *
 * 登录态只认「凭据在不在」（[ZyhUiGate]），同步结果只决定内容区文案：
 * 之前这里查的是 `ZyhData.synced`（必须是一次成功的网络同步），
 * 于是登录成功但同步慢 / 失败 / 刚重启还没同步时，整页都回落到「先登录志愿汇」。
 */
@Composable
fun ZyhScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onOpenLogin: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val d = vm.data.zyh
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var confirmSignOut by remember { mutableIntStateOf(0) }

    // 进入页面 / 登录成功后各恢复一次会话并决定要不要打接口；登录页返回时 key 变了会重跑。
    // 注意：这里依赖的 `zyhEpoch` 只在「同步完成且快照变化」或「登录成功」时才递增
    // （见 ZyhSyncPlan），否则数据新鲜时 effect 会被自己重启成无限循环。
    LaunchedEffect(vm.zyhEpoch) { vm.syncZyhIfStale() }

    val loggedIn = ZyhUiGate.loggedIn(vm.zyhHasSession, d)
    val body = ZyhUiGate.body(vm.zyhHasSession, d)

    Column(Modifier.fillMaxSize()) {
        PageHeader(
            title = "志愿汇",
            modifier = Modifier.statusBarsPadding(),
            eyebrow = "时长 · 益币 · 排行",
            subtitle = ZyhUiGate.headline(vm.zyhHasSession, d, vm.zyhBusy),
            onBack = onBack,
            actions = {
                if (loggedIn) {
                    GlassIconButton(
                        icon = Icons.Outlined.Refresh,
                        contentDescription = "刷新",
                        onClick = { vm.syncZyh() },
                        tint = if (vm.zyhBusy) p.textDim else p.accent,
                    )
                }
            },
        )

        if (body == ZyhUiGate.Body.NEED_LOGIN) {
            EmptyState(
                actionLabel = "登录志愿汇",
                onAction = onOpenLogin,
                title = "先登录志愿汇",
                message = "用志愿汇账号登录一次，志愿服务总时长、荣誉时数与活动时数就能在这里离线查看。" +
                    "登录凭据只存在本机，可随时退出。",
                icon = Icons.Outlined.School,
            )
            return@Column
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = t.spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
        ) {
            listOf("概览", "荣誉时数", "活动时数", "我的").forEachIndexed { i, label ->
                PillChip(
                    text = label,
                    selected = tab == i,
                    onClick = { tab = i },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(t.spacing.md))

        when {
            vm.zyhBusy && body == ZyhUiGate.Body.NEED_SYNC ->
                LoadingState("正在拉取志愿汇数据", Modifier.fillMaxSize())

            // 有凭据但一条数据都没有：给「重试」，不是登录卡 —— 用户明明已经登录了。
            body == ZyhUiGate.Body.NEED_SYNC -> ErrorState(
                message = d.error.ifBlank { "还没有取到志愿汇数据" },
                onRetry = { vm.syncZyh() },
                retryLabel = "重试",
            )

            else -> when (tab) {
                0 -> OverviewTab(d)
                1 -> HistoryTab(vm, d, onOpenLogin)
                2 -> ActivityTab(vm, d)
                else -> MineTab(vm, d, onOpenLogin, loggedIn) {
                    if (confirmSignOut == 0) {
                        confirmSignOut = 1
                        vm.note("再点一次「退出登录」确认")
                    } else {
                        confirmSignOut = 0
                        vm.zyhSignOut()
                    }
                }
            }
        }
    }
}

// ---------------- 概览 ----------------

@Composable
private fun OverviewTab(d: ZyhData) {
    val t = PtuTheme.tokens
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = t.spacing.lg, end = t.spacing.lg, top = 0.dp, bottom = t.spacing.xxl,
        ),
        verticalArrangement = Arrangement.spacedBy(t.spacing.md),
    ) {
        item { TotalCard(d.summary, d.profile.realName) }

        if (d.summary.points > 0 || d.summary.ranking.isNotBlank()) {
            item { PointsRow(d.summary) }
        }

        if (d.nav.isNotEmpty()) {
            item { SectionLabel("明细口径", Modifier.padding(top = t.spacing.xs)) }
            item { NavCard(d) }
        }

        if (d.history.isNotEmpty()) {
            item {
                SectionLabel(
                    "最近荣誉时数",
                    Modifier.padding(top = t.spacing.xs),
                )
            }
            items(d.history.take(3)) { row -> HoursRowCard(row) }
        } else if (d.synced) {
            item {
                EmptyState(
                    actionLabel = "",
                    onAction = {},
                    title = "暂无荣誉时数",
                    message = "组织补录的历史服务时长会出现在这里。",
                    icon = Icons.Outlined.EmojiEvents,
                )
            }
        }
    }
}

@Composable
private fun TotalCard(s: ZyhSummary, name: String) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
            if (name.isNotBlank()) {
                Text(name, fontSize = t.type.caption, color = p.textDim)
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    fmtHours(s.total),
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.accent,
                )
                Spacer(Modifier.width(6.dp))
                Text("小时", fontSize = t.type.body, color = p.textDim, modifier = Modifier.padding(bottom = 7.dp))
            }
            Text("志愿服务总时长", fontSize = t.type.caption, color = p.textDim)

            Row(
                Modifier.fillMaxWidth().padding(top = t.spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
            ) {
                MiniStat("信用时数", fmtHours(s.system), Modifier.weight(1f))
                MiniStat("荣誉时数", fmtHours(s.history), Modifier.weight(1f))
                MiniStat("培训时长", fmtHours(s.train), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, modifier: Modifier = Modifier) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Column(
        modifier
            .clip(RoundedCornerShape(t.radii.medium))
            .background(p.surfaceAlt)
            .padding(vertical = t.spacing.sm, horizontal = t.spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, fontSize = t.type.title, fontWeight = FontWeight.SemiBold, color = p.text)
        Text(label, fontSize = t.type.caption, color = p.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PointsRow(s: ZyhSummary) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(t.spacing.md),
    ) {
        if (s.points > 0) {
            PtuCard(modifier = Modifier.weight(1f)) {
                Column {
                    Text("公益益币", fontSize = t.type.caption, color = p.textDim)
                    Text(
                        if (s.points % 1.0 == 0.0) s.points.toLong().toString() else fmtHours(s.points),
                        fontSize = t.type.title,
                        fontWeight = FontWeight.SemiBold,
                        color = p.text,
                    )
                }
            }
        }
        if (s.ranking.isNotBlank()) {
            PtuCard(modifier = Modifier.weight(1f)) {
                Column {
                    Text("个人排名", fontSize = t.type.caption, color = p.textDim)
                    Text(s.ranking, fontSize = t.type.title, fontWeight = FontWeight.SemiBold, color = p.text)
                }
            }
        }
    }
}

@Composable
private fun NavCard(d: ZyhData) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
            d.nav.forEach { item ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.name,
                        modifier = Modifier.weight(1f),
                        fontSize = t.type.body,
                        color = p.text,
                    )
                    Text(
                        item.value,
                        fontSize = t.type.body,
                        fontWeight = FontWeight.SemiBold,
                        color = p.accent,
                    )
                }
            }
        }
    }
}

// ---------------- 荣誉时数 ----------------

@Composable
private fun HistoryTab(vm: AppViewModel, d: ZyhData, onOpenLogin: () -> Unit) {
    val t = PtuTheme.tokens
    val loggedIn = ZyhUiGate.loggedIn(vm.zyhHasSession, d)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = t.spacing.lg, end = t.spacing.lg, top = 0.dp, bottom = t.spacing.xxl,
        ),
        verticalArrangement = Arrangement.spacedBy(t.spacing.md),
    ) {
        if (d.error.isNotBlank() && !d.synced) {
            item {
                ErrorState(
                    message = d.error,
                    onRetry = { if (loggedIn) vm.syncZyh() else onOpenLogin() },
                    retryLabel = if (loggedIn) "重试" else "重新登录",
                )
            }
            return@LazyColumn
        }

        item {
            Text(
                "共 ${if (d.historyTotal > 0) d.historyTotal else d.history.size} 条 · 合计 ${fmtHours(d.summary.history)} 小时",
                fontSize = t.type.caption,
                color = PtuTheme.palette.textDim,
            )
        }

        if (d.history.isEmpty()) {
            item {
                EmptyState(
                    actionLabel = "刷新",
                    onAction = { vm.syncZyh() },
                    title = "没有荣誉时数",
                    message = "荣誉时数由组织补录，官方审核通过后才会计入。",
                    icon = Icons.Outlined.AccessTime,
                )
            }
        } else {
            items(d.history) { row -> HoursRowCard(row) }
        }

        if (d.hasMore) {
            item {
                GlassButton(
                    text = if (vm.zyhBusy) "加载中…" else "加载更多",
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !vm.zyhBusy,
                    onClick = { vm.zyhLoadMore() },
                )
            }
        }
    }
}

// ---------------- 活动时数 ----------------

@Composable
private fun ActivityTab(vm: AppViewModel, d: ZyhData) {
    val t = PtuTheme.tokens
    val p = PtuTheme.palette
    val thisYear = remember { java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) }
    val years = remember(thisYear) { (thisYear downTo thisYear - 4).toList() }

    Column(Modifier.fillMaxSize()) {
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = t.spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
        ) {
            items(years) { y ->
                PillChip(text = "$y", selected = vm.zyhYear == y, onClick = { vm.zyhSetYear(y) })
            }
        }
        Spacer(Modifier.height(t.spacing.md))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = t.spacing.lg, end = t.spacing.lg, top = 0.dp, bottom = t.spacing.xxl,
            ),
            verticalArrangement = Arrangement.spacedBy(t.spacing.md),
        ) {
            val rows = if (d.year == vm.zyhYear) d.activity else emptyList()
            if (rows.isEmpty()) {
                item {
                    Text(
                        "公益益币 ${d.summary.points.let { if (it % 1.0 == 0.0) it.toLong().toString() else fmtHours(it) }}" +
                            "　·　排名 ${d.summary.ranking.ifBlank { "—" }}",
                        fontSize = t.type.caption,
                        color = p.textDim,
                    )
                }
                item {
                    EmptyState(
                        actionLabel = "刷新",
                        onAction = { vm.zyhSetYear(vm.zyhYear) },
                        title = "${vm.zyhYear} 年暂无活动记录",
                        message = "信用时数按活动结算，报名与签到请回官方 App 或小程序。",
                        icon = Icons.Outlined.EmojiEvents,
                    )
                }
            } else {
                item {
                    Text(
                        "${vm.zyhYear} 年 · ${rows.size} 条 · 合计 ${fmtHours(rows.sumOf { it.hours })} 小时",
                        fontSize = t.type.caption,
                        color = p.textDim,
                    )
                }
                items(rows) { row -> HoursRowCard(row) }
            }
        }
    }
}

// ---------------- 我的 ----------------

@Composable
private fun MineTab(
    vm: AppViewModel,
    d: ZyhData,
    onOpenLogin: () -> Unit,
    loggedIn: Boolean,
    onSignOut: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val prof = d.profile
    // 被顶下线（0602）时凭据已经清掉了，这里额外说明原因，避免用户以为白退出。
    val expired = loggedIn && d.sessionValid == false
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = t.spacing.lg, end = t.spacing.lg, top = 0.dp, bottom = t.spacing.xxl,
        ),
        verticalArrangement = Arrangement.spacedBy(t.spacing.md),
    ) {
        item {
            PtuCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    Text(
                        prof.nickname.ifBlank { prof.realName.ifBlank { "志愿者" } },
                        fontSize = t.type.title,
                        fontWeight = FontWeight.SemiBold,
                        color = p.text,
                    )
                    InfoLine("志愿者编号", prof.vcode)
                    InfoLine("注册时间", fmtDate(prof.createTime))
                    InfoLine("所在地区", listOf(prof.provinceName, prof.cityName, prof.countyName)
                        .filter { it.isNotBlank() }.joinToString(" "))
                    InfoLine("星级", if (prof.starLevel > 0) "${prof.starLevel} 星" else "")
                    InfoLine("账号", vm.zyhMobile)
                }
            }
        }

        item {
            PtuCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    InfoLine("总时长", "${fmtHours(d.summary.total)} 小时")
                    InfoLine("信用时数", "${fmtHours(d.summary.system)} 小时")
                    InfoLine("荣誉时数", "${fmtHours(d.summary.history)} 小时")
                    InfoLine("培训时长", "${fmtHours(d.summary.train)} 小时")
                    InfoLine("同步于", fmtDateTime(d.updatedAt))
                }
            }
        }

        item {
            GlassButton(
                text = if (loggedIn) "退出登录" else "重新登录",
                modifier = Modifier.fillMaxWidth(),
                onClick = { if (loggedIn) onSignOut() else onOpenLogin() },
            )
        }

        if (expired) {
            item {
                Text(
                    "登录已失效，请重新登录志愿汇",
                    fontSize = t.type.caption,
                    color = p.danger,
                    lineHeight = 18.sp,
                )
            }
        }

        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                Icon(Icons.AutoMirrored.Outlined.Logout, null, Modifier.size(14.dp), tint = p.textDim)
                Text(
                    "退出会清掉本机的 token 与缓存时长。志愿汇同一时间只允许一个设备在线，" +
                        "在别处登录后这里会提示重新登录。",
                    fontSize = t.type.caption,
                    color = p.textDim,
                    lineHeight = 17.sp,
                )
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    if (value.isBlank()) return
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(label, modifier = Modifier.width(84.dp), fontSize = t.type.caption, color = p.textDim)
        Text(value, modifier = Modifier.weight(1f), fontSize = t.type.body, color = p.text)
    }
}

// ---------------- 列表行 ----------------

@Composable
private fun HoursRowCard(row: ZyhHoursRow) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(t.spacing.xs)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    row.title.ifBlank { "志愿服务" },
                    modifier = Modifier.weight(1f),
                    fontSize = t.type.body,
                    fontWeight = FontWeight.SemiBold,
                    color = p.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(t.spacing.sm))
                Text(
                    "+${fmtHours(row.hours)}h",
                    fontSize = t.type.body,
                    fontWeight = FontWeight.Bold,
                    color = p.accent,
                )
            }
            if (row.deptName.isNotBlank()) {
                Text(
                    row.deptName,
                    fontSize = t.type.caption,
                    color = p.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(fmtDate(row.createTime), fontSize = t.type.caption, color = p.textDim)
                Spacer(Modifier.width(t.spacing.sm))
                if (row.type == 4) Tag("荣誉时数") else Tag("信用时数")
                if (row.createUser.isNotBlank()) {
                    Spacer(Modifier.width(t.spacing.sm))
                    Text(
                        "录入 ${row.createUser}",
                        fontSize = t.type.caption,
                        color = p.textDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun Tag(text: String) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Box(
        Modifier
            .clip(RoundedCornerShape(t.radii.small))
            .background(p.accent.copy(alpha = if (p.dark) 0.20f else 0.10f))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        Text(text, fontSize = 10.sp, color = p.accent, fontWeight = FontWeight.Medium)
    }
}

// ---------------- 格式化 ----------------

/** 时长格式化：整数不带小数，非整数保留一位。 */
internal fun fmtHours(v: Double): String =
    if (v % 1.0 == 0.0) v.toLong().toString() else String.format("%.1f", v)

/** 毫秒时间戳 → `yyyy-MM-dd`；0 或异常返回空串。 */
internal fun fmtDate(ms: Long): String {
    if (ms <= 0L) return ""
    return java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
        .format(java.util.Date(ms))
}

/** 毫秒时间戳 → `yyyy-MM-dd HH:mm`。 */
internal fun fmtDateTime(ms: Long): String {
    if (ms <= 0L) return ""
    return java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.CHINA)
        .format(java.util.Date(ms))
}
