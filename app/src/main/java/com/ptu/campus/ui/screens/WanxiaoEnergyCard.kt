package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ptu.campus.data.WxMeter
import com.ptu.campus.data.WxUseMonth
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTextField
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.wanxiao.qr.WanxiaoAutoManager
import java.util.Calendar

/**
 * 智能水电：余额、今日/累计用量与近两月日用量。
 * 会话来自独立短信登录（WanxiaoAutoManager），接口为完美校园 SWAE，不依赖官方 App。
 */
@Composable
fun WanxiaoEnergyCard(vm: AppViewModel, modifier: Modifier = Modifier) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val state by WanxiaoAutoManager.state.collectAsStateWithLifecycle()
    val energy = vm.data.wanxiaoEnergy
    val panel = vm.wanxiao
    var manualOutId by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    val cachedOutId = vm.data.wanxiaoAuth.accountId.trim()
    val hasOutId = WanxiaoAutoManager.currentOutId().isNotBlank() || cachedOutId.isNotBlank()

    PtuCard(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("智能水电", fontSize = t.type.section, fontWeight = FontWeight.Bold, color = p.text)
                Text(
                    energy.roomFullName.ifBlank { "电费与水量实时读数" },
                    fontSize = t.type.caption, color = p.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(t.spacing.sm))
            Box(
                Modifier.clip(RoundedCornerShape(20.dp)).background(p.accentSoft)
                    .padding(horizontal = 9.dp, vertical = 5.dp),
            ) {
                Text(
                    when {
                        panel.busy -> "同步中"
                        !state.hasAccount -> "未登录"
                        energy.isEmpty -> "待同步"
                        else -> "已同步"
                    },
                    fontSize = 10.sp, fontWeight = FontWeight.Bold, color = p.accent,
                )
            }
        }

        if (!state.hasAccount) {
            Spacer(Modifier.height(t.spacing.sm))
            Text("先在上方「独立账号」用本人手机号登录，再用同一会话同步水电。", fontSize = t.type.caption, color = p.textDim, lineHeight = t.type.caption * 1.5)
            return@PtuCard
        }

        if (!hasOutId) {
            Spacer(Modifier.height(t.spacing.sm))
            PtuTextField(
                value = manualOutId,
                onValueChange = { manualOutId = it.filter { c -> c.isDigit() }.take(32) },
                label = "校园卡账户号",
                placeholder = "登录资料未带账户号时手动填写",
            )
        }

        Spacer(Modifier.height(t.spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = { vm.wanxiaoSyncEnergy(manualOutId) },
                enabled = !panel.busy && (hasOutId || manualOutId.isNotBlank()),
                shape = RoundedCornerShape(t.radii.medium),
                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                modifier = Modifier.height(t.spacing.touch),
            ) { Text(if (panel.busy) "同步中…" else "同步水电", fontSize = 13.sp) }
            if (!energy.isEmpty) {
                TextButton(onClick = { vm.wanxiaoClearEnergy() }, modifier = Modifier.height(t.spacing.touch)) {
                    Text("清除缓存", color = p.textDim, fontSize = 12.sp)
                }
            }
        }
        if (panel.stage.isNotBlank()) Text(panel.stage, fontSize = t.type.caption, color = p.textDim)
        if (panel.error.isNotBlank()) Text(panel.error, fontSize = t.type.caption, color = p.danger, lineHeight = t.type.caption * 1.5)

        if (!energy.isEmpty) {
            Spacer(Modifier.height(t.spacing.md))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                MeterBlock(Modifier.weight(1f), energy.meter(0), "电", "kWh")
                MeterBlock(Modifier.weight(1f), energy.meter(1), "水", "t")
            }
            if (energy.updatedAt.isNotBlank()) {
                Spacer(Modifier.height(t.spacing.xs))
                Text("更新于 ${energy.updatedAt}", fontSize = t.type.caption, color = p.textDim)
            }
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.height(t.spacing.touch)) {
                Text(if (expanded) "收起日用量" else "查看近两月日用量", color = p.accent, fontSize = 12.sp)
            }
            if (expanded) UseMonthPanel(vm, energy.useMonths)
        } else if (panel.error.isBlank()) {
            Spacer(Modifier.height(t.spacing.sm))
            Text("尚未同步。首次同步会读取绑定的房间、电/水余量与近两月用量。", fontSize = t.type.caption, color = p.textDim, lineHeight = t.type.caption * 1.5)
        }
    }
}

@Composable
private fun MeterBlock(modifier: Modifier, meter: WxMeter?, label: String, unit: String) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Column(
        modifier.clip(RoundedCornerShape(t.radii.medium)).background(p.surfaceAlt)
            .padding(horizontal = t.spacing.md, vertical = t.spacing.sm),
    ) {
        Text("$label 剩余", fontSize = t.type.caption, color = p.textDim)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                if (meter == null) "--" else "%.2f".format(meter.odd),
                fontSize = 26.sp, fontWeight = FontWeight.Bold, color = p.text,
            )
            Spacer(Modifier.width(3.dp))
            Text(unit, fontSize = 11.sp, color = p.textDim, modifier = Modifier.padding(bottom = 4.dp))
        }
        if (meter != null) {
            Text("自购 %.2f · 补贴 %.2f".format(meter.sumBuy, meter.sumSub), fontSize = 10.sp, color = p.textDim)
            Text("今日 %.2f · 累计 %.2f".format(meter.todayUse, meter.totalUse), fontSize = 10.sp, color = p.textDim)
        }
    }
}

@Composable
private fun UseMonthPanel(vm: AppViewModel, cached: List<WxUseMonth>) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val months = remember {
        val now = Calendar.getInstance()
        val thisMonth = "%04d-%02d".format(now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1)
        val prev = (now.clone() as Calendar).apply { add(Calendar.MONTH, -1) }
        listOf(thisMonth, "%04d-%02d".format(prev.get(Calendar.YEAR), prev.get(Calendar.MONTH) + 1))
    }
    Column(verticalArrangement = Arrangement.spacedBy(t.spacing.xs)) {
        listOf(0 to "电", 1 to "水").forEach { (kind, name) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, fontSize = t.type.body, color = p.text, modifier = Modifier.width(24.dp))
                months.forEach { month ->
                    TextButton(
                        onClick = { vm.wanxiaoLoadUseMonth(kind, month) },
                        modifier = Modifier.height(t.spacing.touch),
                    ) { Text(month.takeLast(5), color = p.accent, fontSize = 11.sp) }
                }
            }
            cached.filter { it.kind == kind }.sortedByDescending { it.month }.take(2).forEach { u ->
                Text(
                    "${u.month} 用量 %.2f · %d 天".format(u.monthUse, u.days.size),
                    fontSize = t.type.caption, color = p.textDim,
                )
            }
        }
    }
}
