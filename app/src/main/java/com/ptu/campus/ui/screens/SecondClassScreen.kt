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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.ScActivity
import com.ptu.campus.data.ScCateStat
import com.ptu.campus.data.ScCreditStat
import com.ptu.campus.data.ScRankRow
import com.ptu.campus.data.ScScore
import com.ptu.campus.data.SecondClassData
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.EmptyState
import com.ptu.campus.ui.ErrorState
import com.ptu.campus.ui.GlassButton
import com.ptu.campus.ui.GlassDivider
import com.ptu.campus.ui.GlassIconButton
import com.ptu.campus.ui.LoadingState
import com.ptu.campus.ui.PageHeader
import com.ptu.campus.ui.PillChip
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuStatusBadge
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel

/**
 * 第二课堂（学分 / 活动 / 排行）。
 *
 * 数据来源是官方 H5（`wx.cezone.cn`）背后那套 `wxms.cezone.cn` 接口，
 * 本页**只读**：报名、签到、评论、收藏都会真正改动学校的学分记录，
 * 一律留在官方页面由用户本人在微信里完成——这里只把「能看什么」做顺，
 * 并提供一键跳官方页面的入口。
 *
 * 三个页签：
 *  - 学分：总览进度、按学年分项、按分类进度、排行；
 *  - 活动：分页列表 + 筛选 + 详情展开（报名状态 / 名额 / 学分）；
 *  - 我的：会话状态、身份、最近同步、跳官方页面与退出。
 */
@Composable
fun SecondClassScreen(vm: AppViewModel, onBack: () -> Unit, onOpenLogin: () -> Unit) {
    val d = vm.data.secondClass
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val p = PtuTheme.palette
    val t = PtuTheme.tokens

    // 进页面按需同步：5 分钟内不重复打接口；没有会话时什么都不做。
    LaunchedEffect(Unit) { vm.syncSecondClassIfStale() }

    Column(Modifier.fillMaxSize()) {
        PageHeader(
            title = "第二课堂",
            modifier = Modifier.statusBarsPadding(),
            eyebrow = "学分 · 活动 · 排行",
            subtitle = when {
                vm.scBusy -> "正在同步…"
                d.sessionValid == false -> "会话已失效，请重新登录"
                d.error.isNotBlank() -> d.error
                d.synced -> "更新于 ${relativeTime(d.updatedAt)}"
                vm.scHasSession -> "还没有同步"
                else -> "需要先在官方页面登录一次"
            },
            onBack = onBack,
            actions = {
                GlassIconButton(
                    icon = Icons.Outlined.Refresh,
                    contentDescription = "刷新",
                    onClick = { vm.syncSecondClass() },
                    tint = if (vm.scBusy) p.textDim else p.accent,
                )
            },
        )

        if (!vm.scHasSession && !d.hasCache) {
            // 未登录：直接给登录引导，不显示空页签。
            EmptyState(
                actionLabel = "去登录",
                onAction = onOpenLogin,
                title = "先登录第二课堂",
                message = "用学校统一身份认证在官方页面登录一次，之后的学分与活动就能在这里离线查看。登录凭据只存在本机，可随时退出。",
                icon = Icons.Outlined.School,
            )
            return@Column
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = t.spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
        ) {
            listOf("学分", "活动", "我的").forEachIndexed { i, label ->
                PillChip(text = label, selected = tab == i, onClick = { tab = i }, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(t.spacing.md))

        if (vm.scBusy && !d.synced) {
            LoadingState("正在拉取第二课堂数据", Modifier.fillMaxSize())
            return@Column
        }

        when (tab) {
            0 -> CreditTab(vm, d, onOpenLogin)
            1 -> ActivityTab(vm, d)
            else -> MineTab(vm, d, onOpenLogin)
        }
    }
}

// ---------------- 学分 ----------------

@Composable
private fun CreditTab(vm: AppViewModel, d: SecondClassData, onOpenLogin: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    var rankCate by rememberSaveable { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = t.spacing.lg, end = t.spacing.lg,
            top = 0.dp, bottom = t.spacing.xxl,
        ),
        verticalArrangement = Arrangement.spacedBy(t.spacing.md),
    ) {
        if (d.error.isNotBlank() && !d.hasCache) {
            item {
                ErrorState(
                    message = d.error,
                    onRetry = { if (vm.scHasSession) vm.syncSecondClass() else onOpenLogin() },
                    retryLabel = if (vm.scHasSession) "重试" else "去登录",
                )
            }
            return@LazyColumn
        }

        item { ScoreCard(d.score) }

        if (d.stat.runningCount > 0 || d.checkIns.isNotEmpty()) {
            item { RunningCard(d) }
        }

        if (d.cateStats.isNotEmpty()) {
            item { SectionLabel("按分类", Modifier.padding(top = t.spacing.xs)) }
            item { CateStatsCard(d.cateStats) }
        }

        if (d.creditStats.isNotEmpty()) {
            item { SectionLabel("按学年", Modifier.padding(top = t.spacing.xs)) }
            item { CreditStatsCard(d.creditStats, d.schoolYearId) { id -> vm.secondClassCreditYear(id) } }
        }

        item { SectionLabel("排行榜", Modifier.padding(top = t.spacing.xs)) }
        if (d.categories.isNotEmpty()) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    item {
                        PillChip("全部", selected = rankCate.isBlank(), onClick = {
                            rankCate = ""
                            vm.secondClassRank("")
                        })
                    }
                    items(d.categories, key = { it.id }) { c ->
                        PillChip(c.name, selected = rankCate == c.id, onClick = {
                            rankCate = c.id
                            vm.secondClassRank(c.id)
                        })
                    }
                }
            }
        }
        item { RankCard(d.rank) }
        item { OfficialHint("学分认定口径以学校第二课堂管理系统的审核结果为准。") }
    }
}

@Composable
private fun ScoreCard(s: ScScore) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val total = s.total
    val required = s.required
    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                formatScore(total),
                color = p.accent,
                fontSize = 40.sp,
                lineHeight = 44.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                if (required > 0.0) " / ${formatScore(required)} 分" else " 分",
                color = p.textDim,
                fontSize = 15.sp,
                modifier = Modifier.padding(bottom = 7.dp),
            )
            Spacer(Modifier.weight(1f))
            if (s.pending > 0.0) {
                PtuStatusBadge("待审核 ${formatScore(s.pending)}", tint = p.amber, containerColor = p.amberSoft)
            }
        }
        Spacer(Modifier.height(t.spacing.sm))
        // 进度条：required 为 0 时不画（画一条 0% 的横线容易被误读成「没有学分」）。
        if (required > 0.0) {
            ProgressBar(
                progress = (total / required).toFloat().coerceIn(0f, 1f),
                track = p.surfaceAlt,
                fill = p.accent,
                modifier = Modifier.fillMaxWidth().height(8.dp),
            )
            Spacer(Modifier.height(t.spacing.xs))
            Text(
                "还差 ${formatScore((required - total).coerceAtLeast(0.0))} 分",
                color = p.textDim,
                fontSize = t.type.caption,
            )
        }
        if (s.audited > 0.0 || s.activity > 0.0 || s.course > 0.0) {
            Spacer(Modifier.height(t.spacing.sm))
            GlassDivider()
            Spacer(Modifier.height(t.spacing.sm))
            Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.lg)) {
                if (s.audited > 0.0) MiniScore("已认定", s.audited)
                if (s.activity > 0.0) MiniScore("活动", s.activity)
                if (s.course > 0.0) MiniScore("课程", s.course)
            }
        }
    }
}

@Composable
private fun MiniScore(label: String, value: Double) {
    val p = PtuTheme.palette
    Column {
        Text(label, color = p.textDim, fontSize = 11.sp)
        Text(formatScore(value), color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun RunningCard(d: SecondClassData) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
            Icon(Icons.Outlined.AccessTime, contentDescription = null, tint = p.amber, modifier = Modifier.size(18.dp))
            Text("待处理", color = p.text, fontSize = t.type.body, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            if (d.stat.runningCount > 0) {
                PtuStatusBadge("${d.stat.runningCount} 个进行中", tint = p.green, containerColor = p.greenSoft)
            }
        }
        if (d.checkIns.isNotEmpty()) {
            Spacer(Modifier.height(t.spacing.sm))
            d.checkIns.take(4).forEach { c ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
                ) {
                    PtuStatusBadge(c.hint, tint = p.amber, containerColor = p.amberSoft)
                    Text(
                        c.title.ifBlank { "活动 ${c.activityId.take(6)}" },
                        color = p.text,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Text(
                "签到 / 签退需要在官方页面完成（通常要求现场定位）。",
                color = p.textDim,
                fontSize = 11.sp,
                lineHeight = 16.sp,
            )
        }
    }
}

@Composable
private fun CateStatsCard(list: List<ScCateStat>) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth()) {
        list.forEachIndexed { i, c ->
            if (i > 0) Spacer(Modifier.height(t.spacing.md))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    c.name.ifBlank { "未分类" },
                    color = p.text,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (c.max > 0.0) "${formatScore(c.score)} / ${formatScore(c.max)}" else formatScore(c.score),
                    color = p.textDim,
                    fontSize = 13.sp,
                )
            }
            if (c.max > 0.0) {
                Spacer(Modifier.height(6.dp))
                ProgressBar(
                    progress = (c.score / c.max).toFloat().coerceIn(0f, 1f),
                    track = p.surfaceAlt,
                    fill = cateColor(c.color, p.accent),
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                )
            }
        }
    }
}

@Composable
private fun CreditStatsCard(list: List<ScCreditStat>, selectedId: String, onSelect: (String) -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth()) {
        list.forEachIndexed { i, y ->
            if (i > 0) Spacer(Modifier.height(t.spacing.sm))
            val selected = y.id == selectedId && y.id.isNotBlank()
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(t.radii.small))
                    .clickable(enabled = y.id.isNotBlank()) { onSelect(y.id) }
                    .padding(vertical = 6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        y.name.ifBlank { "学年" },
                        color = if (selected) p.accent else p.text,
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        if (y.required > 0.0) "${formatScore(y.total)} / ${formatScore(y.required)}" else formatScore(y.total),
                        color = p.textDim,
                        fontSize = 13.sp,
                    )
                }
                if (y.children.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Column(Modifier.padding(start = t.spacing.sm)) {
                        y.children.forEach { c ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                Text(
                                    c.name.ifBlank { "学期" },
                                    color = p.textDim,
                                    fontSize = 12.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(formatScore(c.total), color = p.textDim, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RankCard(rows: List<ScRankRow>) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    if (rows.isEmpty()) {
        PtuCard(Modifier.fillMaxWidth()) {
            Text("暂无排行数据", color = p.textDim, fontSize = 13.sp)
        }
        return
    }
    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
        rows.take(30).forEach { r ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(if (r.me) p.accentSoft else Color.Transparent)
                    .padding(horizontal = t.spacing.lg, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(t.spacing.md),
            ) {
                Text(
                    if (r.rank > 0) r.rank.toString() else "–",
                    color = if (r.rank in 1..3) p.amber else p.textDim,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.width(28.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        r.name.ifBlank { "同学" } + if (r.me) "（我）" else "",
                        color = p.text,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (r.className.isNotBlank()) {
                        Text(r.className, color = p.textDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Text(formatScore(r.score), color = p.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

// ---------------- 活动 ----------------

@Composable
private fun ActivityTab(vm: AppViewModel, d: SecondClassData) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    var cateId by rememberSaveable { mutableStateOf("") }
    var state by rememberSaveable { mutableStateOf("") }
    var page by rememberSaveable { mutableIntStateOf(1) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = t.spacing.lg, end = t.spacing.lg, bottom = t.spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(t.spacing.md),
    ) {
        if (d.categories.isNotEmpty() || d.levels.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                        item {
                            PillChip("全部", selected = cateId.isBlank(), onClick = {
                                cateId = ""
                                page = 1
                                vm.secondClassQuery(bigCateId = "", signUpState = state)
                            })
                        }
                        items(d.categories, key = { "c" + it.id }) { c ->
                            PillChip(c.name, selected = cateId == c.id, onClick = {
                                cateId = c.id
                                page = 1
                                vm.secondClassQuery(bigCateId = c.id, signUpState = state)
                            })
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                        val states = listOf(
                            "" to "全部状态",
                            "1" to "已报名",
                            "0" to "可报名",
                            "4" to "已截止",
                        )
                        items(states, key = { it.first.ifBlank { "all" } }) { (value, label) ->
                            PillChip(label, selected = state == value, onClick = {
                                state = value
                                page = 1
                                vm.secondClassQuery(bigCateId = cateId, signUpState = value)
                            })
                        }
                    }
                }
            }
        }

        if (vm.scNotice.isNotBlank()) {
            item {
                PtuCard(Modifier.fillMaxWidth(), color = p.dangerSoft) {
                    Text(vm.scNotice, color = p.danger, fontSize = 13.sp)
                }
            }
        }

        if (d.activities.isEmpty()) {
            item {
                val loading = vm.scBusy
                if (loading) {
                    LoadingState("正在加载活动")
                } else {
                    EmptyState(
                        actionLabel = "刷新",
                        onAction = { vm.syncSecondClass() },
                        title = "没有符合条件的活动",
                        message = d.error.ifBlank { "换一个分类或状态再试试。" },
                    )
                }
            }
            return@LazyColumn
        }

        items(d.activities, key = { it.key }) { act ->
            ActivityCard(
                act = act,
                busy = vm.scDetailBusy == act.id,
                onExpand = { if (!act.detailed) vm.secondClassDetail(act.id) },
            )
        }

        if (d.hasMore) {
            item {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    GlassButton(
                        text = if (vm.scBusy) "加载中…" else "加载更多",
                        onClick = {
                            page += 1
                            vm.secondClassLoadMore(page)
                        },
                        enabled = !vm.scBusy,
                    )
                }
            }
        } else {
            item {
                Text(
                    "已经到底了 · 共 ${d.activities.size} 个活动",
                    color = p.textDim,
                    fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().padding(vertical = t.spacing.md),
                )
            }
        }
    }
}

@Composable
private fun ActivityCard(act: ScActivity, busy: Boolean, onExpand: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    var expanded by rememberSaveable(act.id) { mutableStateOf(false) }
    PtuCard(
        Modifier.fillMaxWidth(),
        onClick = {
            expanded = !expanded
            if (expanded) onExpand()
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                act.title.ifBlank { "未命名活动" },
                color = p.text,
                fontSize = t.type.body,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 22.sp,
                maxLines = if (expanded) 3 else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (act.score > 0.0) {
                Spacer(Modifier.width(t.spacing.sm))
                PtuStatusBadge("${formatScore(act.score)} 分", tint = p.accent, containerColor = p.accentSoft)
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
            when {
                act.running -> PtuStatusBadge("进行中", tint = p.green, containerColor = p.greenSoft)
                act.ended -> PtuStatusBadge("已结束", tint = p.textDim, containerColor = p.chipBg)
                else -> PtuStatusBadge(act.signUpStateText, tint = p.amber, containerColor = p.amberSoft)
            }
            if (act.cateName.isNotBlank()) {
                Text(act.cateName, color = p.textDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (act.levelName.isNotBlank()) {
                Text(act.levelName, color = p.textDim, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(Icons.Outlined.AccessTime, contentDescription = null, tint = p.textDim, modifier = Modifier.size(13.dp))
            Text(
                "${shortTime(act.startTime)} – ${shortTime(act.endTime)}",
                color = p.textDim,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (expanded) {
            if (act.orgName.isNotBlank() || act.place.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Outlined.LocationOn, contentDescription = null, tint = p.textDim, modifier = Modifier.size(13.dp))
                    Text(
                        listOf(act.orgName, act.place).filter { it.isNotBlank() }.joinToString(" · "),
                        color = p.textDim,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (act.summary.isNotBlank()) {
                Spacer(Modifier.height(t.spacing.sm))
                Text(act.summary, color = p.text, fontSize = 13.sp, lineHeight = 20.sp, maxLines = 8, overflow = TextOverflow.Ellipsis)
            }
            if (act.capacity > 0) {
                Spacer(Modifier.height(t.spacing.sm))
                ProgressBar(
                    progress = act.fillRate,
                    track = p.surfaceAlt,
                    fill = if (act.fillRate >= 1f) p.danger else p.accent,
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "${act.joined} / ${act.capacity} 人已报名",
                    color = p.textDim,
                    fontSize = 11.sp,
                )
            }
            if (busy) {
                Spacer(Modifier.height(t.spacing.sm))
                Text("正在加载详情…", color = p.textDim, fontSize = 12.sp)
            }
            if (act.signedUp || act.checkedIn || act.collected) {
                Spacer(Modifier.height(t.spacing.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.xs)) {
                    if (act.signedUp) PtuStatusBadge("已报名", tint = p.accent, containerColor = p.accentSoft, icon = Icons.Outlined.CheckCircle)
                    if (act.checkedIn) PtuStatusBadge("已签到", tint = p.green, containerColor = p.greenSoft, icon = Icons.Outlined.CheckCircle)
                    if (act.collected) PtuStatusBadge("已收藏", tint = p.amber, containerColor = p.amberSoft)
                }
            }
        }
    }
}

// ---------------- 我的 ----------------

@Composable
private fun MineTab(vm: AppViewModel, d: SecondClassData, onOpenLogin: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    var showPaste by rememberSaveable { mutableStateOf(false) }
    var pasted by rememberSaveable { mutableStateOf("") }
    var uidInput by rememberSaveable { mutableStateOf(vm.secondClassUid()) }
    var schoolInput by rememberSaveable { mutableStateOf(vm.secondClassSchoolId()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = t.spacing.lg, end = t.spacing.lg, bottom = t.spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(t.spacing.md),
    ) {
        item {
            PtuCard(Modifier.fillMaxWidth()) {
                Text("会话", color = p.text, fontSize = t.type.body, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(t.spacing.xs))
                val status = when {
                    vm.scBusy -> "同步中"
                    d.sessionValid == false -> "已失效，需要重新登录"
                    vm.scHasSession -> "已登录"
                    else -> "未登录"
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    PtuStatusBadge(
                        status,
                        tint = if (vm.scHasSession && d.sessionValid != false) p.green else p.amber,
                        containerColor = if (vm.scHasSession && d.sessionValid != false) p.greenSoft else p.amberSoft,
                    )
                    if (d.updatedAt > 0L) {
                        Text("更新于 ${relativeTime(d.updatedAt)}", color = p.textDim, fontSize = 11.sp)
                    }
                }
                if (d.profile.name.isNotBlank() || d.profile.studentNo.isNotBlank()) {
                    Spacer(Modifier.height(t.spacing.sm))
                    Text(
                        listOf(d.profile.name, d.profile.studentNo, d.profile.className)
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        color = p.textDim,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                }
                Spacer(Modifier.height(t.spacing.md))
                Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    GlassButton(if (vm.scHasSession) "重新登录" else "登录", onClick = onOpenLogin, enabled = !vm.scBusy)
                    GlassButton("刷新", onClick = { vm.syncSecondClass() }, enabled = !vm.scBusy && vm.scHasSession)
                }
            }
        }

        item {
            PtuCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    Icon(Icons.Outlined.Tune, contentDescription = null, tint = p.accent, modifier = Modifier.size(18.dp))
                    Text("身份", color = p.text, fontSize = t.type.body, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    Text("手动修正", color = p.accent, fontSize = 12.sp, modifier = Modifier.clickable { showPaste = !showPaste })
                }
                Spacer(Modifier.height(t.spacing.xs))
                Text(
                    "学生 id：${vm.secondClassUid().ifBlank { "（未识别）" }}",
                    color = p.textDim,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
                Text(
                    "学校 id：${vm.secondClassSchoolId()}",
                    color = p.textDim,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
                if (showPaste) {
                    Spacer(Modifier.height(t.spacing.sm))
                    PtuInput("studentUserId（32 位）", uidInput) { uidInput = it }
                    Spacer(Modifier.height(t.spacing.sm))
                    PtuInput("schoolId", schoolInput) { schoolInput = it }
                    Spacer(Modifier.height(t.spacing.sm))
                    GlassButton("保存身份", onClick = {
                        vm.setSecondClassIdentity(uidInput.trim(), schoolInput.trim())
                        vm.note("身份已保存")
                    })
                }
            }
        }

        item {
            PtuCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    Icon(Icons.Outlined.Info, contentDescription = null, tint = p.accent, modifier = Modifier.size(18.dp))
                    Text("登录凭据", color = p.text, fontSize = t.type.body, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(t.spacing.xs))
                Text(
                    "正常流程是「登录」→ 在官方页面用统一身份认证登录，本应用从那次网页请求里取 Authorization 与 Cookie。" +
                        "如果网页拦不到，也可以自己粘贴，格式是四段用冒号隔开的字符串。",
                    color = p.textDim,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
                Spacer(Modifier.height(t.spacing.sm))
                PtuInput("粘贴 Authorization", pasted, { pasted = it })
                Spacer(Modifier.height(t.spacing.sm))
                GlassButton("导入会话", onClick = {
                    if (vm.importSecondClassAuth(pasted.trim())) {
                        pasted = ""
                        vm.note("会话已导入，开始同步")
                    } else {
                        vm.note("格式不对：应为 时间戳:随机串:签名:盐")
                    }
                }, enabled = pasted.isNotBlank())
            }
        }

        item {
            PtuCard(Modifier.fillMaxWidth()) {
                Text("官方页面", color = p.text, fontSize = t.type.body, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(t.spacing.xs))
                Text(
                    "报名、签到、评价、收藏都要在官方页面完成——它们会直接写进学校系统，本应用只读不写。",
                    color = p.textDim,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
                Spacer(Modifier.height(t.spacing.md))
                Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    GlassButton("打开官方页面", onClick = onOpenLogin)
                }
            }
        }

        item {
            PtuCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { vm.secondClassSignOut() },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
                ) {
                    Icon(Icons.Outlined.Logout, contentDescription = null, tint = p.danger, modifier = Modifier.size(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text("退出第二课堂", color = p.danger, fontSize = t.type.body, fontWeight = FontWeight.Medium)
                        Text("只清本机凭据与缓存，学校里的记录不受影响", color = p.textDim, fontSize = 11.sp)
                    }
                }
            }
        }

        item { OfficialHint("数据来自 wxms.cezone.cn；课程学分与第二课堂学分是两套口径，不要把这里的数字当毕业学分。") }
    }
}

// ---------------- 小组件 ----------------

/** 细进度条：Compose 的 LinearProgressIndicator 在低版本里样式不统一，这里自绘。 */
@Composable
private fun ProgressBar(progress: Float, track: Color, fill: Color, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(50)).background(track)) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .heightIn(min = 0.dp)
                .fillMaxSize()
                .clip(RoundedCornerShape(50))
                .background(fill),
        )
    }
}

@Composable
private fun PtuInput(label: String, value: String, onChange: (String) -> Unit) {
    com.ptu.campus.ui.PtuTextField(
        value = value,
        onValueChange = onChange,
        label = label,
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun OfficialHint(text: String) {
    val p = PtuTheme.palette
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(Icons.Outlined.Info, contentDescription = null, tint = p.textDim, modifier = Modifier.size(14.dp))
        Text(text, color = p.textDim, fontSize = 11.sp, lineHeight = 16.sp)
    }
}

// ---------------- 纯函数 ----------------

/** 学分数字统一格式：整数不显示 `.0`，小数最多两位。 */
internal fun formatScore(v: Double): String {
    if (v.isNaN() || v.isInfinite()) return "0"
    val rounded = Math.round(v * 100.0) / 100.0
    return if (rounded == Math.floor(rounded) && Math.abs(rounded) < 1e9) {
        rounded.toLong().toString()
    } else {
        String.format(java.util.Locale.US, "%.2f", rounded).trimEnd('0').trimEnd('.')
    }
}

/**
 * 活动时间：接口给的是 `2026-12-21 19:00:00` 这类整串，列表里只留「月-日 时:分」。
 * 解析不了就原样返回，不吞掉信息。
 */
internal fun shortTime(raw: String): String {
    val s = raw.trim()
    if (s.length < 16) return s
    val date = s.take(10).replace('/', '-')
    val time = s.substring(11, 16)
    return if (date.length == 10) "${date.substring(5)} $time" else s
}

/** 「3 分钟前 / 2 小时前 / 昨天」。0 返回空串。 */
internal fun relativeTime(at: Long): String {
    if (at <= 0L) return ""
    val diff = System.currentTimeMillis() - at
    return when {
        diff < 60_000L -> "刚刚"
        diff < 3_600_000L -> "${diff / 60_000L} 分钟前"
        diff < 86_400_000L -> "${diff / 3_600_000L} 小时前"
        diff < 7 * 86_400_000L -> "${diff / 86_400_000L} 天前"
        else -> java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(at))
    }
}

/** 分类进度条颜色：接口给的是 `#RRGGBB` 之类的串，解析失败就退回主题色。 */
internal fun cateColor(raw: String, fallback: Color): Color {
    val s = raw.trim()
    if (s.isEmpty()) return fallback
    val hex = s.removePrefix("#")
    return runCatching {
        when (hex.length) {
            6 -> Color(0xFF000000L or hex.toLong(16))
            3 -> {
                val r = hex[0].toString().repeat(2)
                val g = hex[1].toString().repeat(2)
                val b = hex[2].toString().repeat(2)
                Color(0xFF000000L or ("$r$g$b").toLong(16))
            }
            else -> fallback
        }
    }.getOrDefault(fallback)
}
