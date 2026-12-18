package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.MoreHoriz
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.BlossomBranch
import com.ptu.campus.ui.GlassCard
import com.ptu.campus.ui.GlassDivider
import com.ptu.campus.ui.GlassIconButton
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route
import com.ptu.campus.util.TimeUtils

private data class LifeEntry(
    val title: String,
    val icon: ImageVector,
    val tint: Color,
    val route: Route,
)

@Composable
fun LifeScreen(vm: AppViewModel, onOpen: (Route) -> Unit) {
    val p = PtuTheme.palette

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()
            .padding(horizontal = 16.dp).padding(bottom = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("生活", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = p.text, modifier = Modifier.weight(1f))
            GlassIconButton(Icons.Outlined.MoreHoriz, "更多服务", onClick = { onOpen(Route.About) }, tint = p.accent)
        }

        val entries = listOf(
            LifeEntry("正方教务系统", Icons.Outlined.School, Color(0xFFE5484D), Route.Jw),
            LifeEntry("空闲教室查询", Icons.Outlined.MeetingRoom, p.accent, Route.Rooms),
            LifeEntry("校园网自动认证", Icons.Outlined.Wifi, Color(0xFF3B82F6), Route.CampusNet),
            LifeEntry("今日校园·自动查寝", Icons.Outlined.FactCheck, Color(0xFF7C3AED), Route.Cpdaily),
            LifeEntry("完美校园·热水与水单", Icons.Outlined.WaterDrop, Color(0xFF0EA5E9), Route.PerfectCampus),
            LifeEntry("NFC 读卡", Icons.Outlined.Nfc, Color(0xFF8B5CF6), Route.Nfc),
            LifeEntry("校园身份码", Icons.Outlined.Badge, Color(0xFF10B981), Route.Identity),
            LifeEntry("付款二维码", Icons.Outlined.QrCode2, Color(0xFFF59E0B), Route.Payment),
            LifeEntry("平台取件码", Icons.Outlined.QrCodeScanner, Color(0xFF14B8A6), Route.PickupCodes),
            LifeEntry("桌面小组件", Icons.Outlined.Widgets, Color(0xFFA855F7), Route.Widgets),
            LifeEntry("关于 PTU", Icons.Outlined.Info, Color(0xFF64748B), Route.About),
        )

        // 目标图：单一玻璃大卡 + 每行独立彩色图标 + 行间细分隔线
        GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
            entries.forEachIndexed { index, e ->
                if (index > 0) GlassDivider(Modifier.padding(start = 46.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .clickable { onOpen(e.route) }
                        .padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LifeIcon(e.icon, e.tint)
                    Spacer(Modifier.width(12.dp))
                    Text(e.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.weight(1f))
                    Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = p.textDim.copy(alpha = 0.65f), modifier = Modifier.size(18.dp))
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(64.dp)) {
            BlossomBranch(Modifier.align(Alignment.CenterEnd).width(120.dp).height(120.dp))
            Text(
                "${TimeUtils.dayPrefix(java.time.LocalDate.now())} · ${vm.data.campus}",
                fontSize = 11.sp, color = p.textDim, modifier = Modifier.align(Alignment.CenterStart).padding(start = 6.dp),
            )
        }
    }
}

/** 生活页行首彩色图标：淡色圆角底 + 线性图标。 */
@Composable
private fun LifeIcon(icon: ImageVector, tint: Color) {
    val p = PtuTheme.palette
    Box(
        Modifier.size(34.dp).clip(RoundedCornerShape(11.dp))
            .background(Brush.verticalGradient(listOf(
                tint.copy(alpha = if (p.dark) 0.26f else 0.16f),
                tint.copy(alpha = if (p.dark) 0.10f else 0.05f),
            ))),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp)) }
}
