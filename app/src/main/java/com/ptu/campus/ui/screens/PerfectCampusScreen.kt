package com.ptu.campus.ui.screens

import android.content.Context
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.HotWaterInfo
import com.ptu.campus.data.WaterBill
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.DemoNote
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.TopBar
import com.ptu.campus.wanxiao.WanxiaoDestination
import com.ptu.campus.wanxiao.WanxiaoLauncher

/**
 * 完美校园：纯跳转页（与「平台取件码」同一模式）。
 * 只做一键直达官方 App 对应页面，不登录、不代收、不触碰资金；
 * 保留「热水 / 水单」本机记账（数据只存本机）。
 */
@Composable
fun PerfectCampusScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette
    val ctx = LocalContext.current
    var showBill by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("完美校园", onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            DemoNote("充值、校园码、水电缴费等由完美校园官方 App 提供，本页只做一键跳转；未安装时自动打开下载页。")
            Spacer(Modifier.height(14.dp))

            SectionLabel("一键直达")
            Spacer(Modifier.height(6.dp))
            PtuCard(Modifier.fillMaxWidth()) {
                WanxiaoDestination.jumpDestinations.forEachIndexed { index, dest ->
                    if (index > 0) Spacer(Modifier.height(8.dp))
                    WanxiaoRow(dest, ctx)
                }
            }

            Spacer(Modifier.height(14.dp))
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
            "打开",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = p.accent,
            modifier = Modifier
                .clip(CircleShape)
                .clickable { WanxiaoLauncher.open(ctx, dest) }
                .padding(horizontal = 6.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun HotWaterCard(info: HotWaterInfo, onAdd: () -> Unit, onClear: () -> Unit) {
    val p = PtuTheme.palette
    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("热水 / 水单（本机记账）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.weight(1f))
            Text("记一笔", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.accent, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAdd).padding(horizontal = 8.dp, vertical = 6.dp))
        }
        Spacer(Modifier.height(6.dp))
        if (info.bills.isEmpty() && info.balance <= 0.0) {
            Text(
                "官方实时水电数据请用上面的「水电缴费」进完美校园查看；这里保留手动记账，用于记下不在智能水电里的热水洗浴消费。",
                fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
            )
        } else {
            Text("余额 ¥%.2f · 房间 %s".format(info.balance, info.room.ifBlank { "—" }), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
            if (info.updatedAt.isNotEmpty()) {
                Text("更新于 " + info.updatedAt, fontSize = 11.sp, color = p.textDim)
            }
            Spacer(Modifier.height(6.dp))
            info.bills.take(5).forEach { b ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text(b.time, fontSize = 11.sp, color = p.textDim, modifier = Modifier.weight(1f))
                    Text(b.machine + " " + b.location, fontSize = 11.sp, color = p.textDim, modifier = Modifier.weight(1.2f))
                    Text("¥%.2f".format(b.amount), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.text, textAlign = TextAlign.End)
                }
            }
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onClear) { Text("清空记录", fontSize = 12.sp, color = p.textDim) }
        }
    }
}

@Composable
private fun AddWaterBillDialog(
    onDismiss: () -> Unit,
    onSave: (WaterBill, Double, String) -> Unit,
) {
    val p = PtuTheme.palette
    var amount by remember { mutableStateOf("") }
    var balance by remember { mutableStateOf("") }
    var room by remember { mutableStateOf("") }
    var machine by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    val now = remember { java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text("记一笔热水消费", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = p.text) },
        text = {
            Column {
                Text("金额与余额从官方 App 抄下来即可，只存本机。", fontSize = 11.sp, color = p.textDim)
                Spacer(Modifier.height(6.dp))
                Row {
                    OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text("消费金额") }, singleLine = true, modifier = Modifier.weight(1f))
                    Spacer(Modifier.height(0.dp))
                    OutlinedTextField(value = balance, onValueChange = { balance = it }, label = { Text("当前余额") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
                Row {
                    OutlinedTextField(value = room, onValueChange = { room = it }, label = { Text("房间号") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = machine, onValueChange = { machine = it }, label = { Text("设备号") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text("位置（楼栋/楼层）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (err.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Text(err, fontSize = 12.sp, color = p.danger) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val a = amount.trim().toDoubleOrNull()
                val b = balance.trim().toDoubleOrNull() ?: 0.0
                if (a == null || a <= 0) err = "金额填数字，大于 0"
                else {
                    onSave(
                        WaterBill(
                            id = "w" + System.currentTimeMillis(),
                            time = now, amount = a, machine = machine.trim(),
                            location = location.trim(),
                        ),
                        b, room.trim(),
                    )
                }
            }) { Text("保存", color = p.accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", color = p.textDim) } },
    )
}
