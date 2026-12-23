package com.ptu.campus.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.remote.RemoteFeatureGate
import com.ptu.campus.remote.remoteConfig
import com.ptu.campus.ui.GlassDivider
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.TopBar
import com.ptu.campus.ui.v2.V2Catalog
import com.ptu.campus.ui.v2.V2Service

/**
 * 学校功能合集：把教务、图书馆、校园卡、校园网、第二课堂等校内系统收在一页。
 *
 * 这些入口原本分散在服务页的 8 宫格、「更多服务」和搜索里，新用户很难判断哪个才是
 * 学校自己的系统。本页只做汇总陈列，每一项点进去仍是原来的页面，不复用也不改写任何
 * 业务逻辑；[V2Catalog.school] 是唯一数据源，加一项入口只改目录。
 *
 * 顶部单独列出「第二课堂」：它是本版新接入的模块，需要比其它项更显眼，
 * 且未登录时要给出明确的一键登录路径。
 *
 * 功能开关：本页与服务页 / 今天页共用 [RemoteFeatureGate] 的同一份判定——
 * `second_class` 关掉后主推位与列表里都不再有第二课堂（列表里本来就会跳过它），
 * `volunteer` 同理管志愿汇，`library` / `today_campus` 管列表里的图书馆与今日校园。
 * 过滤后的列表、主推卡片与点击回调都从同一个 `entries` / 同一组布尔值来，
 * 不会出现「列表里没了、主推卡片还在」这种半隐藏状态。
 */
@Composable
fun SchoolHubScreen(
    onBack: () -> Unit,
    onOpen: (Route) -> Unit,
    secondClassSummary: String = "",
    secondClassLoggedIn: Boolean = false,
    zyhSummary: String = "",
    zyhLoggedIn: Boolean = false,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    // 功能开关与其它页面同源：读同一份远程配置状态，配置更新时本页一起重组。
    val config = remoteConfig()
    // 第二课堂 / 志愿汇在合集里也出现，主推位单列，列表里跳过它们避免重复。
    val secondClassVisible = RemoteFeatureGate.isVisible(config, V2Catalog.secondClass)
    val zyhVisible = RemoteFeatureGate.isVisible(config, V2Catalog.zyh)
    val entries = RemoteFeatureGate.visible(config, V2Catalog.school) { it.id }
        .filter { it.route != Route.SecondClass && it.route != Route.Zyh }

    Column(Modifier.fillMaxSize()) {
        TopBar("学校功能", onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = t.spacing.page, vertical = t.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(t.spacing.md),
        ) {
            PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(t.spacing.lg)) {
                Text(
                    "校内系统一站式入口",
                    color = p.text,
                    fontSize = t.type.section,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(t.spacing.xs))
                Text(
                    "教务、图书馆、校园卡、校园网与第二课堂都汇总在这里；点任意一项进入对应页面，登录状态与「服务」页共用。",
                    color = p.textDim,
                    fontSize = t.type.caption,
                    lineHeight = 18.sp,
                )
            }

            if (secondClassVisible) {
                PtuCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onOpen(Route.SecondClass) },
                    padding = PaddingValues(t.spacing.lg),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        HubIconTile(V2Catalog.secondClass)
                        Spacer(Modifier.width(t.spacing.md))
                        Column(Modifier.weight(1f)) {
                            Text(
                                V2Catalog.secondClass.label,
                                color = p.text,
                                fontSize = t.type.section,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                when {
                                    secondClassSummary.isNotBlank() -> secondClassSummary
                                    secondClassLoggedIn -> V2Catalog.secondClass.subtitle
                                    else -> "未登录 · 点此登录后查看学分与活动"
                                },
                                color = if (secondClassLoggedIn || secondClassSummary.isNotBlank()) p.textDim else p.accent,
                                fontSize = t.type.caption,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (zyhVisible) {
                PtuCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onOpen(Route.Zyh) },
                    padding = PaddingValues(t.spacing.lg),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        HubIconTile(V2Catalog.zyh)
                        Spacer(Modifier.width(t.spacing.md))
                        Column(Modifier.weight(1f)) {
                            Text(
                                V2Catalog.zyh.label,
                                color = p.text,
                                fontSize = t.type.section,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                when {
                                    zyhSummary.isNotBlank() -> zyhSummary
                                    zyhLoggedIn -> V2Catalog.zyh.subtitle
                                    else -> "未登录 · 点此登录后查看志愿服务时长"
                                },
                                color = if (zyhLoggedIn || zyhSummary.isNotBlank()) p.textDim else p.accent,
                                fontSize = t.type.caption,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (entries.isNotEmpty()) {
                PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
                    entries.forEachIndexed { index, svc ->
                        if (index > 0) GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
                        SchoolHubRow(svc) { onOpen(svc.route) }
                    }
                }
            }

            Text(
                "洗衣、快递、外卖等第三方校园服务不在此页，可在「服务」页或「更多服务」里找到。",
                color = p.textDim,
                fontSize = t.type.caption,
                lineHeight = 17.sp,
                modifier = Modifier.padding(horizontal = t.spacing.xs, vertical = t.spacing.xs),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SchoolHubRow(svc: V2Service, onClick: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onClick)
            .padding(horizontal = t.spacing.lg, vertical = t.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HubIconTile(svc)
        Spacer(Modifier.width(t.spacing.md))
        Column(Modifier.weight(1f)) {
            Text(svc.label, color = p.text, fontSize = t.type.body, fontWeight = FontWeight.Medium)
            Text(
                svc.subtitle,
                color = p.textDim,
                fontSize = t.type.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 17.sp,
            )
        }
    }
}

/** 与 V2 服务页同款的圆角方块图标，保证两页观感一致。 */
@Composable
private fun HubIconTile(svc: V2Service) {
    Box(
        modifier = Modifier
            .size(42.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(svc.color.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(svc.icon, contentDescription = null, tint = svc.color, modifier = Modifier.size(23.dp))
    }
}
