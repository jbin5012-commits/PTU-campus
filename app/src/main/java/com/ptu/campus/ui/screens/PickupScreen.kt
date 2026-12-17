package com.ptu.campus.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.pickup.PickupDestination
import com.ptu.campus.pickup.PickupLauncher
import com.ptu.campus.pickup.PickupShortcuts
import com.ptu.campus.ui.DemoNote
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.TopBar

@Composable
fun PickupScreen(onBack: () -> Unit) {
    val p = PtuTheme.palette
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("平台取件码", onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            DemoNote("取件码与待取列表由各平台官方 App / 网页提供，本页只做一键跳转；未装 App 时自动落到网页。")
            Spacer(Modifier.height(14.dp))

            SectionLabel("取件码")
            Spacer(Modifier.height(6.dp))
            PtuCard(Modifier.fillMaxWidth()) {
                PickupDestination.codeDestinations.forEachIndexed { index, dest ->
                    if (index > 0) Spacer(Modifier.height(8.dp))
                    PickupRow(dest, ctx)
                }
            }

            Spacer(Modifier.height(14.dp))
            SectionLabel("查看待取")
            Spacer(Modifier.height(6.dp))
            PtuCard(Modifier.fillMaxWidth()) {
                PickupDestination.pendingDestinations.forEachIndexed { index, dest ->
                    if (index > 0) Spacer(Modifier.height(8.dp))
                    PickupRow(dest, ctx)
                }
            }

            Spacer(Modifier.height(14.dp))
            SectionLabel("添加到桌面")
            Spacer(Modifier.height(6.dp))
            DemoNote("点一行右侧「钉到桌面」，桌面会多一个直达快捷方式，点一下直接拉起对应 App。")
        }
    }
}

@Composable
private fun PickupRow(dest: PickupDestination, ctx: Context) {
    val p = PtuTheme.palette
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(p.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Text(dest.mark, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.accent)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(dest.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.text)
            Text(dest.subtitle, fontSize = 12.sp, color = p.textDim)
        }
        Text(
            "钉到桌面",
            fontSize = 12.sp,
            color = p.textDim,
            modifier = Modifier
                .clip(CircleShape)
                .clickable {
                    if (!PickupShortcuts.pin(ctx, dest)) {
                        Toast.makeText(ctx, "当前桌面不支持固定快捷入口", Toast.LENGTH_SHORT).show()
                    }
                }
                .padding(horizontal = 6.dp, vertical = 6.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            "打开",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = p.accent,
            modifier = Modifier
                .clip(CircleShape)
                .clickable { PickupLauncher.open(ctx, dest) }
                .padding(horizontal = 6.dp, vertical = 6.dp),
        )
    }
}
