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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DryCleaning
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalLaundryService
import androidx.compose.material.icons.outlined.LocalLibrary
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.Nfc
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.outlined.Wifi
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.GlassDivider
import com.ptu.campus.ui.PageHeader
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuExpandableCard
import com.ptu.campus.ui.PtuListRow
import com.ptu.campus.ui.PtuStatusBadge
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.pink
import com.ptu.campus.ui.pinkSoft
import com.ptu.campus.util.TimeUtils
import java.time.LocalDate

private enum class LifeAccent { BLUE, TEAL, PINK, AMBER }

private data class LifeEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val route: Route,
    val accent: LifeAccent = LifeAccent.BLUE,
)

/** 核心高频服务（重点突出图书馆、快递、空教室、校园网、今日校园、完美校园、胖乖生活、身份码）。 */
private val CORE_LIFE_ENTRIES = listOf(
    LifeEntry("library", "图书馆", "馆藏检索与空间预约", Icons.Outlined.LocalLibrary, Route.Library, LifeAccent.BLUE),
    LifeEntry("express", "快递物流", "单号追踪与驿站状态", Icons.Outlined.LocalShipping, Route.Express, LifeAccent.PINK),
    LifeEntry("rooms", "空教室", "按时段查空闲教室", Icons.Outlined.MeetingRoom, Route.Rooms, LifeAccent.TEAL),
    LifeEntry("campusnet", "校园网", "自动认证与后台守护", Icons.Outlined.Wifi, Route.CampusNet, LifeAccent.BLUE),
    LifeEntry("cpdaily", "今日校园", "查寝时段提醒与考勤记录", Icons.Outlined.FactCheck, Route.Cpdaily, LifeAccent.PINK),
    LifeEntry("perfectcampus", "完美校园", "宿舍水电与热水账单", Icons.Outlined.WaterDrop, Route.PerfectCampus, LifeAccent.AMBER),
    LifeEntry("pangguai", "胖乖生活", "扫码查看饮水与洗烘设备", Icons.Outlined.LocalLaundryService, Route.Pangguai, LifeAccent.TEAL),
    LifeEntry("youxi", "悠洗洗衣", "周边洗衣机烘干机实时状态", Icons.Outlined.DryCleaning, Route.Youxi, LifeAccent.BLUE),
    LifeEntry("identity", "校园身份码", "门禁通行与校园身份凭证", Icons.Outlined.Badge, Route.Identity, LifeAccent.TEAL),
)

/** 常用凭证与教务入口。 */
private val PASS_AND_ACADEMIC_ENTRIES = listOf(
    LifeEntry("payment", "付款二维码", "食堂与校园商户快捷支付", Icons.Outlined.QrCode2, Route.Payment),
    LifeEntry("pickup", "平台取件码", "一键直达淘宝、菜鸟、京东与拼多多", Icons.Outlined.QrCodeScanner, Route.PickupCodes),
    LifeEntry("secondclass", "第二课堂", "学分进度、活动与排行", Icons.Outlined.EmojiEvents, Route.SecondClass, LifeAccent.AMBER),
    LifeEntry("jw", "正方教务系统", "课表同步、考场与成绩查询", Icons.Outlined.School, Route.Jw),
)

/** 低频工具与信息（默认折叠，保留全部原有路由）。 */
private val MORE_LIFE_ENTRIES = listOf(
    LifeEntry("nfc", "NFC 读卡", "贴近校园卡读取卡号与信息", Icons.Outlined.Nfc, Route.Nfc),
    LifeEntry("widgets", "桌面小组件", "配置课表与取件快捷桌面卡片", Icons.Outlined.Widgets, Route.Widgets),
    LifeEntry("about", "关于 PTU", "版本说明、开源许可与项目信息", Icons.Outlined.Info, Route.About),
)

@Composable
fun LifeScreen(vm: AppViewModel, onOpen: (Route) -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val data = vm.data
    var moreExpanded by rememberSaveable { mutableStateOf(false) }

    val parcelBadge = remember(data.parcels) {
        val problem = data.parcels.count { it.status == "PROBLEM" || it.status == "RETURN" }
        val pickup = data.parcels.count { it.status == "PICKUP" }
        val moving = data.parcels.count { it.moving() }
        when {
            problem > 0 -> "$problem 件异常" to true
            pickup > 0 -> "$pickup 件待取" to false
            moving > 0 -> "$moving 件在途" to false
            else -> null
        }
    }
    val footerLine = remember(data.campus) {
        "${TimeUtils.dayPrefix(LocalDate.now())} · ${data.campus}"
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(bottom = t.spacing.xl),
        verticalArrangement = Arrangement.spacedBy(t.spacing.md),
    ) {
        item(key = "life_header") {
            PageHeader(
                title = "校园生活",
                eyebrow = "CAMPUS SERVICES",
                subtitle = "常用校园服务集中展示，低频工具可按需展开",
            )
        }

        item(key = "life_core") {
            Column(
                modifier = Modifier.padding(horizontal = t.spacing.page),
                verticalArrangement = Arrangement.spacedBy(t.spacing.sm),
            ) {
                SectionLabel("高频服务")
                CoreLifeGrid(
                    entries = CORE_LIFE_ENTRIES,
                    parcelBadge = parcelBadge,
                    onOpen = onOpen,
                )
            }
        }

        item(key = "life_pass") {
            Column(
                modifier = Modifier.padding(horizontal = t.spacing.page),
                verticalArrangement = Arrangement.spacedBy(t.spacing.xs),
            ) {
                SectionLabel("校园凭证与教务")
                PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
                    PASS_AND_ACADEMIC_ENTRIES.forEachIndexed { index, entry ->
                        if (index > 0) GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
                        PtuListRow(
                            title = entry.title,
                            subtitle = entry.subtitle,
                            leadingIcon = entry.icon,
                            onClick = { onOpen(entry.route) },
                        )
                    }
                }
            }
        }

        item(key = "life_more") {
            Box(Modifier.padding(horizontal = t.spacing.page)) {
                PtuExpandableCard(
                    title = "更多工具",
                    subtitle = "NFC 读卡、桌面小组件与关于信息",
                    leadingIcon = Icons.Outlined.Apps,
                    badge = "${MORE_LIFE_ENTRIES.size} 项",
                    expanded = moreExpanded,
                    onToggle = { moreExpanded = !moreExpanded },
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        MORE_LIFE_ENTRIES.forEachIndexed { index, entry ->
                            if (index > 0) GlassDivider(Modifier.padding(start = t.spacing.xl + t.spacing.md))
                            PtuListRow(
                                title = entry.title,
                                subtitle = entry.subtitle,
                                leadingIcon = entry.icon,
                                onClick = { onOpen(entry.route) },
                            )
                        }
                    }
                }
            }
        }

        item(key = "life_footer") {
            Text(
                text = footerLine,
                fontSize = t.type.caption,
                color = p.textDim,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = t.spacing.page),
            )
        }
    }
}

@Composable
private fun CoreLifeGrid(
    entries: List<LifeEntry>,
    parcelBadge: Pair<String, Boolean>?,
    onOpen: (Route) -> Unit,
) {
    val t = PtuTheme.tokens
    val columns = if (LocalDensity.current.fontScale >= 1.35f) 1 else 2
    val pairs = entries.chunked(columns)

    Column(verticalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
        pairs.forEach { row ->
            if (row.size == 1) {
                val entry = row.first()
                CoreLifeWideCard(
                    entry = entry,
                    badge = if (entry.id == "express") parcelBadge else null,
                    onClick = { onOpen(entry.route) },
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
                ) {
                    row.forEach { entry ->
                        CoreLifeTile(
                            entry = entry,
                            badge = if (entry.id == "express") parcelBadge else null,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpen(entry.route) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun lifeAccentColors(accent: LifeAccent): Pair<Color, Color> {
    val p = PtuTheme.palette
    return when (accent) {
        LifeAccent.BLUE -> p.accent to p.accentSoft
        LifeAccent.TEAL -> p.green to p.greenSoft
        LifeAccent.PINK -> p.pink to p.pinkSoft
        LifeAccent.AMBER -> p.amber to p.amberSoft
    }
}

@Composable
private fun CoreLifeTile(
    entry: LifeEntry,
    badge: Pair<String, Boolean>?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val (tint, bg) = lifeAccentColors(entry.accent)
    PtuCard(
        modifier = modifier.heightIn(min = 104.dp),
        onClick = onClick,
        padding = PaddingValues(t.spacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(t.radii.medium))
                    .background(bg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(entry.icon, contentDescription = null, tint = tint, modifier = Modifier.size(21.dp))
            }
            if (badge != null) {
                val (text, isDanger) = badge
                PtuStatusBadge(
                    text = text,
                    tint = if (isDanger) p.danger else p.pink,
                    containerColor = if (isDanger) p.dangerSoft else p.pinkSoft,
                )
            }
        }
        Spacer(Modifier.height(t.spacing.sm))
        Text(
            text = entry.title,
            fontSize = t.type.body,
            fontWeight = FontWeight.SemiBold,
            color = p.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = entry.subtitle,
            fontSize = t.type.eyebrow,
            lineHeight = 16.sp,
            color = p.textDim,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CoreLifeWideCard(
    entry: LifeEntry,
    badge: Pair<String, Boolean>?,
    onClick: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val (tint, bg) = lifeAccentColors(entry.accent)
    PtuCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        padding = PaddingValues(horizontal = t.spacing.lg, vertical = t.spacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(t.spacing.md),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(t.radii.medium))
                    .background(bg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(entry.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = entry.title,
                    fontSize = t.type.body,
                    fontWeight = FontWeight.SemiBold,
                    color = p.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = entry.subtitle,
                    fontSize = t.type.caption,
                    color = p.textDim,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (badge != null) {
                val (text, isDanger) = badge
                PtuStatusBadge(
                    text = text,
                    tint = if (isDanger) p.danger else p.pink,
                    containerColor = if (isDanger) p.dangerSoft else p.pinkSoft,
                )
            }
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = p.textDim, modifier = Modifier.size(20.dp))
        }
    }
}
