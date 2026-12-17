package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Info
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route
import com.ptu.campus.util.TimeUtils

private data class LifeEntry(
    val title: String,
    val desc: String,
    val icon: ImageVector,
    val tint: Color,
    val route: Route,
)

@Composable
fun LifeScreen(vm: AppViewModel, onOpen: (Route) -> Unit) {
    val p = PtuTheme.palette
    val data = vm.data
    val pending = TimeUtils.pendingAssignments(data)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()
            .padding(horizontal = 16.dp).padding(bottom = 110.dp),
    ) {
        Spacer(Modifier.height(14.dp))
        Text("生活", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = p.text)
        Spacer(Modifier.height(4.dp))
        Text("${data.campus} · 今天有 ${pending.size} 项作业没交", fontSize = 12.sp, color = p.textDim)

        Spacer(Modifier.height(16.dp))

        val entries = listOf(
            LifeEntry("正方教务系统", "智慧莆院 SSO 一键登录 · 同步课表 / 考试 / 实时空教室", Icons.Outlined.School, Color(0xFFDC2626), Route.Jw),
            LifeEntry("空闲教室查询", "选楼栋、选节次，马上找到能自习的教室", Icons.Outlined.MeetingRoom, p.accent, Route.Rooms),
            LifeEntry("校园网自动认证", "预置莆田学院认证页 · 自动识别表单登录", Icons.Outlined.Wifi, Color(0xFF2563EB), Route.CampusNet),
            LifeEntry("完美校园·热水与水单", "完美校园账号登录 · 查账号、热水、账单", Icons.Outlined.WaterDrop, Color(0xFF0EA5E9), Route.PerfectCampus),
            LifeEntry("NFC 读卡", "手机贴卡读 NDEF 文本 / UID，写入校园身份码或付款码", Icons.Outlined.Nfc, Color(0xFF7C3AED), Route.Nfc),
            LifeEntry("校园身份码", "贴卡读取或手动录入 · 进出校、图书馆、食堂扫码", Icons.Outlined.Badge, p.green, Route.Identity),
            LifeEntry("付款二维码", "校内消费付款码 + 官方缴费入口", Icons.Outlined.QrCode2, p.amber, Route.Payment),
            LifeEntry("平台取件码", "菜鸟 / 淘宝 / 拼多多取件码，各平台待取列表一键直达", Icons.Outlined.QrCodeScanner, Color(0xFF0F766E), Route.PickupCodes),
            LifeEntry("桌面小组件", "6 款桌面小组件，课表不进 App 也能看", Icons.Outlined.Widgets, Color(0xFF8B5CF6), Route.Widgets),
            LifeEntry("关于 PTU", "数据说明、官方入口、版本信息", Icons.Outlined.Info, p.textDim, Route.About),
        )

        entries.forEach { e ->
            PtuCard(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), onClick = { onOpen(e.route) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(e.icon, contentDescription = null, tint = e.tint, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                        Spacer(Modifier.height(2.dp))
                        Text(e.desc, fontSize = 12.sp, color = p.textDim)
                    }
                    Text("›", fontSize = 18.sp, color = p.textDim)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.accentSoft).padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                "校区：${data.campus} · 福建省莆田市 · 官方缴费平台 sfpt.ptu.edu.cn",
                fontSize = 11.sp, color = p.accent,
            )
        }
    }
}
