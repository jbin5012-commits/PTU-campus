package com.ptu.campus.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalLibrary
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Nfc
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.GlassDivider
import com.ptu.campus.ui.GlassIconButton
import com.ptu.campus.ui.PageHeader
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuListRow
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route
import com.ptu.campus.util.TimeUtils

private data class LifeEntry(
    val title: String,
    val icon: ImageVector,
    val route: Route,
)

@Composable
fun LifeScreen(vm: AppViewModel, onOpen: (Route) -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val entries = listOf(
        LifeEntry("图书馆·馆藏检索与空间预约", Icons.Outlined.LocalLibrary, Route.Library),
        LifeEntry("正方教务系统", Icons.Outlined.School, Route.Jw),
        LifeEntry("空闲教室查询", Icons.Outlined.MeetingRoom, Route.Rooms),
        LifeEntry("校园网自动认证", Icons.Outlined.Wifi, Route.CampusNet),
        LifeEntry("今日校园·自动查寝", Icons.Outlined.FactCheck, Route.Cpdaily),
        LifeEntry("完美校园·热水与水单", Icons.Outlined.WaterDrop, Route.PerfectCampus),
        LifeEntry("NFC 读卡", Icons.Outlined.Nfc, Route.Nfc),
        LifeEntry("校园身份码", Icons.Outlined.Badge, Route.Identity),
        LifeEntry("付款二维码", Icons.Outlined.QrCode2, Route.Payment),
        LifeEntry("平台取件码", Icons.Outlined.QrCodeScanner, Route.PickupCodes),
        LifeEntry("桌面小组件", Icons.Outlined.Widgets, Route.Widgets),
        LifeEntry("关于 PTU", Icons.Outlined.Info, Route.About),
    )

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()
            .padding(horizontal = t.spacing.page).padding(bottom = t.spacing.xl),
    ) {
        PageHeader(
            title = "校园生活",
            eyebrow = "CAMPUS SERVICES",
            subtitle = "常用服务与校园工具，集中在这里",
            actions = {
                GlassIconButton(
                    Icons.Outlined.MoreHoriz,
                    "更多服务",
                    onClick = { onOpen(Route.About) },
                    tint = p.accent,
                )
            },
        )
        Spacer(Modifier.height(t.spacing.md))
        PtuCard(
            Modifier.fillMaxWidth(),
            padding = PaddingValues(vertical = t.spacing.xs),
        ) {
            entries.forEachIndexed { index, entry ->
                if (index > 0) GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
                PtuListRow(
                    title = entry.title,
                    leadingIcon = entry.icon,
                    onClick = { onOpen(entry.route) },
                )
            }
        }
        Spacer(Modifier.height(t.spacing.lg))
        Text(
            "${TimeUtils.dayPrefix(java.time.LocalDate.now())} · ${vm.data.campus}",
            fontSize = t.type.caption,
            color = p.textDim,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
