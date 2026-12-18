package com.ptu.campus.ui.screens

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ptu.campus.data.HotWaterInfo
import com.ptu.campus.data.WaterBill
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.DemoNote
import com.ptu.campus.ui.EmptyState
import com.ptu.campus.ui.PageHeader
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuListRow
import com.ptu.campus.ui.PtuTextField
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.wanxiao.WanxiaoDestination
import com.ptu.campus.wanxiao.WanxiaoLauncher

/**
 * 完美校园：纯跳转页（与「平台取件码」同一模式）。
 * 只做一键直达官方 App 对应页面，不登录、不代收、不触碰资金；
 * 保留「热水 / 水单」本机记账（数据只存本机）。
 */
@Composable
fun PerfectCampusScreen(vm: AppViewModel, onBack: () -> Unit) {
    val t = PtuTheme.tokens
    val ctx = LocalContext.current
    var showBill by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageHeader(
            title = "完美校园",
            eyebrow = "CAMPUS SERVICES",
            subtitle = "本机动态码、官方服务直达与热水记账",
            onBack = onBack,
            modifier = Modifier.statusBarsPadding(),
        )
        Column(Modifier.padding(horizontal = t.spacing.page).padding(bottom = t.spacing.xxl)) {
            DemoNote("本机动态码已接入原生还原算法，密钥只驻留内存；充值、缴费等入口仍直达官方 App。")
            Spacer(Modifier.height(t.spacing.xl))

            SectionLabel("本机动态码")
            Spacer(Modifier.height(t.spacing.sm))
            WanxiaoLocalCodeCard(Modifier.fillMaxWidth())

            Spacer(Modifier.height(t.spacing.xl))
            SectionLabel("一键直达")
            Spacer(Modifier.height(t.spacing.sm))
            PtuCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                WanxiaoDestination.jumpDestinations.forEach { dest -> WanxiaoRow(dest, ctx) }
            }

            Spacer(Modifier.height(t.spacing.xl))
            SectionLabel("热水与水单")
            Spacer(Modifier.height(t.spacing.sm))
            HotWaterCard(vm.data.hotWater, onAdd = { showBill = true }, onClear = {
                vm.setHotWater(HotWaterInfo())
                vm.note("已清空本机热水记录")
            })
        }
    }

    if (showBill) {
        AddWaterBillDialog(onDismiss = { showBill = false }) { bill, balance, room ->
            val old = vm.data.hotWater
            vm.setHotWater(
                old.copy(
                    balance = balance,
                    room = room.ifBlank { old.room },
                    updatedAt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date()),
                    isDemo = false,
                    bills = (listOf(bill) + old.bills).take(50),
                )
            )
            showBill = false
            vm.note("已记录一笔热水消费")
        }
    }
}

@Composable
private fun WanxiaoRow(dest: WanxiaoDestination, ctx: Context) {
    val p = PtuTheme.palette
    PtuListRow(
        title = dest.title,
        subtitle = dest.subtitle,
        onClick = { WanxiaoLauncher.open(ctx, dest) },
        trailing = {
            TextButton(
                onClick = { WanxiaoLauncher.open(ctx, dest) },
                modifier = Modifier.heightIn(min = PtuTheme.tokens.spacing.touch),
            ) {
                Text("打开", color = p.accent, maxLines = 1)
                Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = p.accent)
            }
        },
    )
}

@Composable
private fun HotWaterCard(info: HotWaterInfo, onAdd: () -> Unit, onClear: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    if (info.bills.isEmpty() && info.balance <= 0.0) {
        PtuCard(Modifier.fillMaxWidth()) {
            EmptyState(
                title = "还没有热水记录",
                message = "官方实时水电请从上方进入完美校园查看；这里可手动记下热水洗浴消费。",
                actionLabel = "记一笔",
                onAction = onAdd,
                icon = Icons.Outlined.AccountBalanceWallet,
                modifier = Modifier.padding(0.dp),
            )
        }
        return
    }
    PtuCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("热水 / 水单", fontSize = t.type.section, fontWeight = FontWeight.SemiBold, color = p.text)
                Text("仅保存在本机", fontSize = t.type.caption, color = p.textDim)
            }
            TextButton(onClick = onAdd, modifier = Modifier.heightIn(min = t.spacing.touch)) { Text("记一笔", color = p.accent) }
        }
        Spacer(Modifier.height(t.spacing.md))
        Text("¥%.2f".format(info.balance), fontSize = t.type.display, fontWeight = FontWeight.Bold, color = p.accent)
        Text("房间 ${info.room.ifBlank { "未填写" }}", fontSize = t.type.body, color = p.textDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (info.updatedAt.isNotEmpty()) Text("更新于 ${info.updatedAt}", fontSize = t.type.caption, color = p.textDim)
        Spacer(Modifier.height(t.spacing.md))
        info.bills.take(5).forEach { b ->
            Row(Modifier.fillMaxWidth().padding(vertical = t.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = t.spacing.sm)) {
                    Text((b.machine + " " + b.location).trim().ifBlank { "热水消费" }, color = p.text, fontSize = t.type.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(b.time, fontSize = t.type.caption, color = p.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("¥%.2f".format(b.amount), fontSize = t.type.body, fontWeight = FontWeight.SemiBold, color = p.text, textAlign = TextAlign.End)
            }
        }
        TextButton(onClick = onClear, modifier = Modifier.heightIn(min = t.spacing.touch)) { Text("清空记录", color = p.textDim) }
    }
}

@Composable
private fun AddWaterBillDialog(onDismiss: () -> Unit, onSave: (WaterBill, Double, String) -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    var amount by remember { mutableStateOf("") }
    var balance by remember { mutableStateOf("") }
    var room by remember { mutableStateOf("") }
    var machine by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    val now = remember { java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(t.radii.sheet),
        containerColor = p.surface,
        title = { Text("记一笔热水消费", fontWeight = FontWeight.Bold, color = p.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                Text("金额与余额从官方 App 抄下来即可，只存本机。", fontSize = t.type.caption, color = p.textDim)
                PtuTextField(value = amount, onValueChange = { amount = it }, label = "消费金额")
                PtuTextField(value = balance, onValueChange = { balance = it }, label = "当前余额")
                PtuTextField(value = room, onValueChange = { room = it }, label = "房间号")
                PtuTextField(value = machine, onValueChange = { machine = it }, label = "设备号")
                PtuTextField(value = location, onValueChange = { location = it }, label = "位置（楼栋 / 楼层）")
                if (err.isNotEmpty()) Text(err, fontSize = t.type.caption, color = p.danger)
            }
        },
        confirmButton = {
            TextButton(modifier = Modifier.heightIn(min = t.spacing.touch), onClick = {
                val a = amount.trim().toDoubleOrNull()
                val b = balance.trim().toDoubleOrNull() ?: 0.0
                if (a == null || a <= 0) err = "金额填数字，大于 0"
                else onSave(WaterBill(id = "w" + System.currentTimeMillis(), time = now, amount = a, machine = machine.trim(), location = location.trim()), b, room.trim())
            }) { Text("保存", color = p.accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = t.spacing.touch)) { Text("取消", color = p.textDim) } },
    )
}
