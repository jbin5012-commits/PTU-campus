package com.ptu.campus.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.data.HotWaterInfo
import com.ptu.campus.data.WanxiaoEnergy
import com.ptu.campus.data.WaterBill
import com.ptu.campus.data.WxMeter
import com.ptu.campus.data.WxUseMonth
import com.ptu.campus.net.WanxiaoClient
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.TopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val WANXIAO_PKG = "com.newcapec.mobile.ncp"

@Composable
fun PerfectCampusScreen(vm: AppViewModel, onBack: () -> Unit, onLogin: () -> Unit = {}, onOpenYkt: () -> Unit = {}) {
    val p = PtuTheme.palette
    val ctx = LocalContext.current
    val data = vm.data
    val logged = data.wanxiaoAuth.isValid
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var profileJson by remember { mutableStateOf("") }
    var showBill by remember { mutableStateOf(false) }
    var outId by remember { mutableStateOf(data.wanxiaoAuth.accountId.ifBlank { data.wanxiaoAccount }) }
    val scope = rememberCoroutineScope()

    fun runAsync(label: String, block: suspend () -> String) {
        if (busy) return
        busy = true
        status = label
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { block() }.getOrElse { it.message ?: it.javaClass.simpleName }
            }
            status = result
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("完美校园 · 真实数据", onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            if (!logged) {
                PtuCard(Modifier.fillMaxWidth()) {
                    Text("完美校园登录", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.text)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "真实协议：RSA 1024 交换会话密钥 → 3DES-CBC + SHA-256 campusSign 登录 → 返回会话 token。" +
                            "手机号、密码仅用于本次登录请求，不写入本地。",
                        fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "设备标识（deviceId）由本机首次使用时自动生成并保存，无需手填；" +
                            "新设备首次登录会被要求短信验证。登录后同一账号不要再在官方 App 内重新登录，否则会话会掉线。",
                        fontSize = 11.sp, color = p.amber, lineHeight = 16.sp,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    WanxiaoAction("打开完美校园 App", true, Modifier.weight(1f)) { openWanxiaoApp(ctx, vm) }
                    WanxiaoAction("协议登录（进阶）", false, Modifier.weight(1f)) { onLogin() }
                }
                status.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, fontSize = 12.sp, color = p.textDim)
                }
            } else {
                val auth = data.wanxiaoAuth
                val energy = data.wanxiaoEnergy
                PtuCard(Modifier.fillMaxWidth()) {
                    Text("完美校园已登录", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.green)
                    Spacer(Modifier.height(4.dp))
                    Text("账号 ${auth.phone.ifBlank { data.wanxiaoAccount }}", fontSize = 12.sp, color = p.text)
                    if (auth.deviceId.isNotBlank()) Text("deviceId：${auth.deviceId}", fontSize = 11.sp, color = p.textDim)
                    if (auth.school.isNotBlank()) Text("学校：${auth.school}", fontSize = 11.sp, color = p.textDim)
                    if (auth.displayName.isNotBlank()) Text("用户：${auth.displayName}", fontSize = 11.sp, color = p.text)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = outId, onValueChange = { outId = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("水电账号（学号/工号）") },
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        WanxiaoAction(
                            if (vm.wanxiao.busy) "同步中…" else if (energy.isEmpty) "同步水电数据" else "刷新水电数据",
                            true, Modifier.weight(1f),
                        ) { vm.wanxiaoSyncEnergy(outId) }
                        WanxiaoAction("退出登录", false, Modifier.weight(1f)) {
                            vm.clearWanxiaoAuth()
                            vm.note("已退出完美校园")
                        }
                    }
                    vm.wanxiao.stage.takeIf { it.isNotBlank() }?.let {
                        Spacer(Modifier.height(6.dp)); Text(it, fontSize = 12.sp, color = p.textDim)
                    }
                    vm.wanxiao.error.takeIf { it.isNotBlank() }?.let {
                        Spacer(Modifier.height(6.dp)); Text("失败：$it", fontSize = 12.sp, color = p.danger)
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (energy.isEmpty) {
                    PtuCard(Modifier.fillMaxWidth()) {
                        Text("还没有水电数据", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "点上面的「同步水电数据」，用当前完美校园会话向智能水电（xqh5.17wanxiao.com）拉取：绑定房间、电/水剩余量与今日用量、近 7 天用量、充值记录、近两月逐日用量。会话失效会自动提示重新登录。",
                            fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
                        )
                    }
                } else {
                    EnergyCard(energy)
                    Spacer(Modifier.height(10.dp))
                    RechargeCard(energy)
                    Spacer(Modifier.height(10.dp))
                    CloudPayCard(vm, outId)
                    Spacer(Modifier.height(10.dp))
                    YktQuickCard(vm, onOpenYkt)
                    Spacer(Modifier.height(10.dp))
                    UseMonthCard(energy, vm)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        WanxiaoAction("打开完美校园 App", false, Modifier.weight(1f)) { openWanxiaoApp(ctx, vm) }
                        WanxiaoAction("重新登录", false, Modifier.weight(1f)) {
                            vm.clearWanxiaoAuth(); onLogin()
                        }
                    }
                    status.takeIf { it.isNotBlank() }?.let {
                        Spacer(Modifier.height(8.dp)); Text(it, fontSize = 12.sp, color = p.textDim)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            HotWaterCard(data.hotWater, onAdd = { showBill = true }, onClear = {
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

private fun fmt(v: Double): String = if (v == v.toLong().toDouble()) v.toLong().toString() else "%.1f".format(v)

@Composable
private fun EnergyCard(energy: WanxiaoEnergy) {
    val p = PtuTheme.palette
    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(energy.roomFullName.ifBlank { "智能水电" }, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.text, modifier = Modifier.weight(1f))
            Text("更新于 ${energy.updatedAt}", fontSize = 11.sp, color = p.textDim)
        }
        if (energy.accountNum.isNotBlank()) {
            Text("水电账号 ${energy.accountNum}", fontSize = 11.sp, color = p.textDim)
        }
        Spacer(Modifier.height(8.dp))
        for (m in energy.meters) MeterBlock(m)
        if (energy.meters.isEmpty()) {
            Text("接口没有返回电表/水表读数。", fontSize = 12.sp, color = p.textDim)
        }
    }
}

@Composable
private fun MeterBlock(m: WxMeter) {
    val p = PtuTheme.palette
    val unit = if (m.kind == 0) "kWh" else "t"
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
            Text("${m.name} · 剩余", fontSize = 12.sp, color = p.textDim, modifier = Modifier.weight(1f))
            Text("${fmt(m.odd)} $unit", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = if (m.odd < 10 && m.kind == 0) p.amber else p.text)
        }
        Spacer(Modifier.height(2.dp))
        Row(Modifier.fillMaxWidth()) {
            Text("今日 ${fmt(m.todayUse)} $unit", fontSize = 12.sp, color = p.text, modifier = Modifier.weight(1f))
            Text("自购 ${fmt(m.sumBuy)} · 补贴 ${fmt(m.sumSub)}", fontSize = 12.sp, color = p.text, modifier = Modifier.weight(1.4f))
            Text("累计 ${fmt(m.totalUse)}", fontSize = 12.sp, color = p.textDim, modifier = Modifier.weight(1f))
        }
        Text("单价 ${m.price} 元/$unit · 表号 ${m.mac.ifBlank { "—" }} · ${m.deviceName.ifBlank { "—" }}", fontSize = 11.sp, color = p.textDim)
        if (m.status.isNotBlank()) Text("状态：${m.status}", fontSize = 11.sp, color = p.textDim)
        if (m.week.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text("近 ${m.week.size} 天", fontSize = 11.sp, color = p.textDim)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (d in m.week.takeLast(7)) {
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(p.surfaceAlt).padding(vertical = 5.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                        Text(d.date.takeLast(5), fontSize = 10.sp, color = p.textDim)
                        Text(fmt(d.use), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                    }
                }
            }
        }
    }
}

@Composable
private fun RechargeCard(energy: WanxiaoEnergy) {
    val p = PtuTheme.palette
    if (energy.recharge.isEmpty()) return
    PtuCard(Modifier.fillMaxWidth()) {
        Text("充值 / 缴费记录", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
        Spacer(Modifier.height(4.dp))
        for (g in energy.recharge.take(6)) {
            Text("${g.month} · 合计 ¥%.2f · 共 ${g.items.size} 笔".format(g.totalFare), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.text)
            Spacer(Modifier.height(2.dp))
            for (r in g.items.take(6)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text(r.time, fontSize = 11.sp, color = p.textDim, modifier = Modifier.weight(1.3f))
                    Text(r.name, fontSize = 11.sp, color = p.text, modifier = Modifier.weight(1.4f))
                    Text("${fmt(r.quantity)} ${if (r.kind == 0) "kWh" else "t"} · ¥%.2f".format(r.fare), fontSize = 11.sp, color = p.text, modifier = Modifier.weight(1.3f), textAlign = TextAlign.End)
                }
            }
            if (g.items.size > 6) Text("… 其余 ${g.items.size - 6} 笔已省略", fontSize = 11.sp, color = p.textDim)
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun CloudPayCard(vm: AppViewModel, outId: String) {
    val p = PtuTheme.palette
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val projects = vm.wanxiao.payProjects
    var selected by remember { mutableStateOf<com.ptu.campus.net.CloudPayClient.PayProject?>(null) }
    var amount by remember { mutableStateOf("50") }
    PtuCard(Modifier.fillMaxWidth()) {
        Text("购水 · 购电 · 充值（完美校园云缴费）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
        Spacer(Modifier.height(4.dp))
        Text(
            "真实流程：完美校园会话 → 云缴费下单 → 呼起官方收银台（微信支付等）。本应用不代收、不保存支付密码。",
            fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
        )
        Spacer(Modifier.height(8.dp))
        if (projects.isEmpty()) {
            WanxiaoAction(if (vm.wanxiao.busy) "加载中…" else "加载缴费项目", true, Modifier.fillMaxWidth()) {
                vm.wanxiaoPayProjects()
            }
        } else {
            Text("选择缴费项目", fontSize = 12.sp, color = p.textDim)
            Spacer(Modifier.height(4.dp))
            for (proj in projects) {
                val isSel = selected?.id == proj.id
                Text(
                    proj.name + (if (proj.payamt.isNotBlank()) "（默认 ¥${proj.payamt}）" else ""),
                    fontSize = 13.sp, color = if (isSel) p.onAccent else p.text,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSel) p.accent else p.surfaceAlt)
                        .clickable {
                            selected = proj
                            amount = proj.payamt.ifBlank { "50" }
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
            val sel = selected
            if (sel != null) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = amount, onValueChange = { amount = it }, modifier = Modifier.fillMaxWidth(),
                    singleLine = true, label = { Text("金额（元）") },
                )
                Spacer(Modifier.height(8.dp))
                val isWaterOrElec = sel.name.contains("购水") || sel.name.contains("购电") || sel.txcode == "1" || sel.txcode == "2"
                val account = if (isWaterOrElec) vm.data.wanxiaoEnergy.roomVerify else outId
                val accountType = if (isWaterOrElec) "0" else "1"
                val accountName = if (isWaterOrElec) vm.data.wanxiaoEnergy.roomFullName else outId
                if (account.isBlank()) {
                    Text("缺少缴费账户：请先同步水电绑定房间，或填写学号/工号。", fontSize = 11.sp, color = p.danger)
                } else {
                    Text("缴费账户：${accountName.ifBlank { account }}", fontSize = 11.sp, color = p.textDim)
                    Spacer(Modifier.height(6.dp))
                    WanxiaoAction(if (vm.wanxiao.busy) "下单中…" else "去支付 ¥${amount.trim()}", true, Modifier.fillMaxWidth()) {
                        val yuan = amount.trim().toDoubleOrNull()
                        if (yuan == null || yuan <= 0) {
                            vm.note("金额填数字，大于 0")
                        } else {
                            scope.launch {
                                val order = vm.wanxiaoCreateOrder(
                                    projectId = sel.id, amountYuan = yuan,
                                    thirdAccount = account, thirdAccountType = accountType, thirdAccountName = accountName,
                                )
                                if (order != null) {
                                    val link = com.ptu.campus.net.CloudPayClient.cashDeskDeepLink(order.cashDeskData)
                                    val ok = runCatching {
                                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        true
                                    }.getOrDefault(false)
                                    if (!ok) vm.note("已下单（${order.orderName} ¥${order.orderAmt}），但本机无法呼起完美校园收银台")
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            WanxiaoAction("刷新缴费项目", false, Modifier.fillMaxWidth()) { vm.wanxiaoPayProjects() }
        }
        vm.wanxiao.error.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(6.dp)); Text("云缴费：$it", fontSize = 12.sp, color = p.danger)
        }
        vm.wanxiao.payOrder?.let { o ->
            Spacer(Modifier.height(6.dp))
            Text("最近订单：${o.orderName} · ¥${o.orderAmt} · ${o.orderNo}", fontSize = 11.sp, color = p.textDim)
        }
    }
}

/** 一卡通快捷入口：显示最近一次余额，点击进入余额/消费流水页。 */
@Composable
private fun YktQuickCard(vm: AppViewModel, onOpenYkt: () -> Unit) {
    val p = PtuTheme.palette
    val ykt = vm.data.ykt
    PtuCard(Modifier.fillMaxWidth(), onClick = onOpenYkt) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("一卡通余额 / 消费记录", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Spacer(Modifier.height(3.dp))
                if (ykt.card.isBlank) {
                    Text("点这里同步余额与近期消费流水（与完美校园同一登录态）", fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp)
                } else {
                    Text("余额 ¥${"%.2f".format(ykt.card.total)} · 已缓存 ${ykt.trades.size} 笔流水", fontSize = 11.sp, color = p.textDim)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("查看 ›", fontSize = 12.sp, color = p.accent)
        }
    }
}

@Composable
private fun UseMonthCard(energy: WanxiaoEnergy, vm: AppViewModel) {    val p = PtuTheme.palette
    PtuCard(Modifier.fillMaxWidth()) {
        Text("逐日用量明细", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
        Spacer(Modifier.height(4.dp))
        for (kind in listOf(0, 1)) {
            val months = energy.useMonths.filter { it.kind == kind }.sortedByDescending { it.month }
            if (months.isEmpty()) continue
            val label = if (kind == 0) "电" else "水"
            val unit = if (kind == 0) "kWh" else "t"
            Text("$label · 选择月份查询", fontSize = 12.sp, color = p.textDim)
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (u in months) {
                    val t = "$label ${u.month}（${fmt(u.monthUse)} $unit）"
                    Text(
                        t, fontSize = 11.sp, color = p.accent,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(p.surfaceAlt)
                            .clickable { vm.wanxiaoLoadUseMonth(kind, u.month) }.padding(horizontal = 8.dp, vertical = 5.dp),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        val shown: List<WxUseMonth> = energy.useMonths.sortedByDescending { it.month }
        if (shown.isEmpty()) {
            Text("暂无逐日明细（接口未返回或尚未同步）。", fontSize = 11.sp, color = p.textDim)
        }
        for (u in shown) {
            val unit = if (u.kind == 0) "kWh" else "t"
            Text("${u.month} · ${if (u.kind == 0) "电" else "水"} · 当月 ${fmt(u.monthUse)} $unit · ${u.days.size} 天", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.text)
            Spacer(Modifier.height(2.dp))
            for (d in u.days.take(12)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                    Text(d.date, fontSize = 11.sp, color = p.textDim, modifier = Modifier.weight(1f))
                    Text("${fmt(d.use)} $unit", fontSize = 11.sp, color = p.text, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
                }
            }
            if (u.days.size > 12) Text("… 其余 ${u.days.size - 12} 天已省略", fontSize = 11.sp, color = p.textDim)
            Spacer(Modifier.height(6.dp))
        }
        if (vm.wanxiao.busy) Text(vm.wanxiao.stage, fontSize = 11.sp, color = p.textDim)
    }
}

@Composable
private fun HotWaterCard(info: HotWaterInfo, onAdd: () -> Unit, onClear: () -> Unit) {
    val p = PtuTheme.palette
    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("热水 / 水单（本机记账）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.weight(1f))
            Text("记一笔", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.accent, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAdd).padding(horizontal = 8.dp, vertical = 6.dp))
        }
        Spacer(Modifier.height(6.dp))
        if (info.bills.isEmpty() && info.balance <= 0.0) {
            Text(
                "上面的「智能水电」是官方实时数据；这里保留手动记账，用于记下不在智能水电里的热水洗浴消费。",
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
                    Text("¥%.2f".format(b.amount), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.text)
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

@Composable
private fun WanxiaoAction(label: String, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = PtuTheme.palette
    Text(
        label,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (primary) p.accent else p.surfaceAlt)
            .clickable(onClick = onClick)
            .padding(vertical = 13.dp),
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = if (primary) p.onAccent else p.text,
        textAlign = TextAlign.Center,
    )
}

private fun openWanxiaoApp(ctx: Context, vm: AppViewModel) {
    val pm = ctx.packageManager
    val installed = runCatching { pm.getPackageInfo(WANXIAO_PKG, 0) }.isSuccess
    if (!installed) {
        openUrl(ctx, "https://a.app.qq.com/o/simple.jsp?pkgname=$WANXIAO_PKG")
        vm.note("本机没装完美校园，已打开应用商店页")
        return
    }
    // getLaunchIntentForPackage 在部分 ROM 上返回 null（launcher activity 没导出 / 被冻结），
    // 再按 ACTION_MAIN + CATEGORY_LAUNCHER 查一遍，最后按包名直接拉起主 Activity。
    val intent = pm.getLaunchIntentForPackage(WANXIAO_PKG)
        ?: pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(WANXIAO_PKG), 0,
        ).firstOrNull()?.activityInfo?.let { ai ->
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(ai.packageName, ai.name)
        }
    val ok = intent != null && runCatching {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        ctx.startActivity(intent)
        true
    }.getOrDefault(false)
    if (!ok) {
        openUrl(ctx, "market://details?id=$WANXIAO_PKG")
        vm.note("完美校园已安装但系统拒绝启动，已尝试打开应用商店（可从这里点「打开」）")
    }
}

private fun openUrl(ctx: Context, url: String) {
    runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
