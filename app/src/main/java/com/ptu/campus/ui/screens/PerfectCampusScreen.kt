package com.ptu.campus.ui.screens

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

/**
 * 完美校园服务：独立短信登录、本机动态码、智能水电与一卡通只读同步。
 * 全部走本应用自己的会话与接口，不依赖官方 App；充值仍不是本应用功能。
 */
@Composable
fun PerfectCampusScreen(vm: AppViewModel, onBack: () -> Unit, onOpenYkt: () -> Unit) {
    val t = PtuTheme.tokens
    var showBill by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageHeader(
            title = "完美校园",
            eyebrow = "CAMPUS SERVICES",
            subtitle = "独立账号 · 水电 · 一卡通 · 本机动态码",
            onBack = onBack,
            modifier = Modifier.statusBarsPadding(),
        )
        Column(Modifier.padding(horizontal = t.spacing.page).padding(bottom = t.spacing.xxl)) {
            DemoNote("用本人手机号短信登录一次，本应用自行建立会话：动态码由该会话经 TSM 同步取料、本机实时生成，水电与一卡通余额用同一会话只读同步。不再需要安装或打开完美校园，密钥只驻留内存，会话加密保存在本机。本应用不代收、不触碰资金。")
            Spacer(Modifier.height(t.spacing.lg))
            SectionLabel("独立账号与续期")
            Spacer(Modifier.height(t.spacing.sm))
            WanxiaoIndependentAccountCard(Modifier.fillMaxWidth())
            Spacer(Modifier.height(t.spacing.xl))

            SectionLabel("智能水电")
            Spacer(Modifier.height(t.spacing.sm))
            WanxiaoEnergyCard(vm, Modifier.fillMaxWidth())
            Spacer(Modifier.height(t.spacing.xl))

            SectionLabel("一卡通")
            Spacer(Modifier.height(t.spacing.sm))
            YktSummaryCard(vm, onOpenYkt)
            Spacer(Modifier.height(t.spacing.xl))

            SectionLabel("本机动态码")
            Spacer(Modifier.height(t.spacing.sm))
            WanxiaoLocalCodeCard(Modifier.fillMaxWidth())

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
private fun YktSummaryCard(vm: AppViewModel, onOpenYkt: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val card = vm.data.ykt.card
    val hasCache = card.total > 0.0 || vm.data.ykt.trades.isNotEmpty()
    val summary = if (hasCache) "余额 ¥${"%.2f".format(card.total)} · ${vm.data.ykt.trades.size} 笔流水" else "尚未同步余额与流水"
    PtuListRow(
        title = "一卡通余额与消费流水",
        subtitle = summary,
        onClick = onOpenYkt,
        trailing = {
            TextButton(
                onClick = onOpenYkt,
                modifier = Modifier.heightIn(min = t.spacing.touch),
            ) {
                Text("查看", color = p.accent, maxLines = 1)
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
                message = "实时水电已在上方「智能水电」同步；这里可手动记下热水洗浴消费。",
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
