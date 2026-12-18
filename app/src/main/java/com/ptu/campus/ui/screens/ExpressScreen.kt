package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import com.ptu.campus.data.Parcel
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.DemoNote
import com.ptu.campus.ui.EmptyHint
import com.ptu.campus.ui.FullscreenBarcode
import com.ptu.campus.ui.GlassButton
import com.ptu.campus.ui.GlassCard
import com.ptu.campus.ui.GlassIconButton
import com.ptu.campus.ui.ParcelIllustration
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.Segmented

@Composable
fun ExpressScreen(vm: AppViewModel, onOpen: (Route) -> Unit) {
    val p = PtuTheme.palette

    val parcels = vm.data.parcels
    val pickup = parcels.count { it.status == "PICKUP" }
    val transit = parcels.count { it.moving() }
    val signed = parcels.count { it.status == "SIGNED" }
    var keyword by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var fullPickup by remember { mutableStateOf<Parcel?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var platformFilter by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()
            .padding(horizontal = 16.dp).padding(bottom = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("快递", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = p.text, modifier = Modifier.weight(1f))
            GlassIconButton(
                icon = Icons.Outlined.Refresh,
                contentDescription = "刷新物流",
                onClick = { vm.backgroundSyncNow() },
                gradient = true,
                size = 40.dp,
            )
        }

        // 平台取件码 hero 卡：淡蓝渐变玻璃底 + 纸箱定位插画 + 蓝色渐变胶囊按钮
        val heroShape = RoundedCornerShape(28.dp)
        Box(
            Modifier.fillMaxWidth().clip(heroShape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            if (p.dark) p.surfaceAlt.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.78f),
                            if (p.dark) p.surface.copy(alpha = 0.80f) else p.accentSoft.copy(alpha = 0.85f),
                        )
                    )
                )
                .border(1.dp, Color.White.copy(alpha = if (p.dark) 0.10f else 0.80f), heroShape)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                ParcelIllustration(Modifier.fillMaxWidth().height(148.dp))
                Text("平台取件码", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (pickup > 0) "$pickup" else "—",
                    fontSize = 24.sp, fontWeight = FontWeight.Bold, color = p.text,
                )
                Spacer(Modifier.height(10.dp))
                GlassButton("查看取件码", onClick = { onOpen(Route.PickupCodes) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp))
            }
        }

        Spacer(Modifier.height(12.dp))
        TrackCard(vm)

        Spacer(Modifier.height(10.dp))
        KdAccountCard(vm)

        Spacer(Modifier.height(12.dp))
        PtuCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("输入取件码 / 单号后四位", fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        if (keyword.isBlank()) vm.note("输入取件码或单号后四位")
                        else {
                            val hit = parcels.any { it.tracking.contains(keyword.trim(), true) || it.pickupCode.contains(keyword.trim()) }
                            vm.note(if (hit) "已定位到匹配包裹" else "当前列表中没有该包裹")
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                ) { Text("查询", fontSize = 13.sp) }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCell("待取件", pickup, p.amber, Modifier.weight(1f))
            StatCell("运输中", transit, p.accent, Modifier.weight(1f))
            StatCell("已签收", signed, p.green, Modifier.weight(1f))
        }

        Spacer(Modifier.height(12.dp))
        SectionLabel("平台筛选")
        PtuCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SyncChip("全部", platformFilter == null, Modifier.weight(1f)) { platformFilter = null }
                listOf("淘宝", "拼多多", "京东", "顺丰").forEach { name ->
                    SyncChip(name, platformFilter == name, Modifier.weight(1f)) { platformFilter = if (platformFilter == name) null else name }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("只看所选平台/快递公司的包裹，与搜索框可叠加使用。取件码与待取列表请走「平台取件码」官方跳转。", fontSize = 11.sp, color = p.textDim)
        }

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("按驿站聚合", modifier = Modifier.weight(1f))
            TextButton(onClick = { showAdd = true }) { Text("手动添加包裹", fontSize = 12.sp) }
        }

        val filtered = parcels.filter {
            (platformFilter == null || it.platform.contains(platformFilter!!, true) || it.carrier.contains(platformFilter!!, true)) &&
                (keyword.isBlank() || it.tracking.contains(keyword.trim(), true) || it.pickupCode.contains(keyword.trim()) || it.station.contains(keyword.trim()))
        }
        if (filtered.isEmpty()) {
            EmptyHint("没有匹配的包裹")
        } else {
            val stations = filtered.groupBy { it.station }.toList().sortedBy { (_, items) -> if (items.any { it.status == "PICKUP" }) 0 else 1 }
            stations.forEach { (station, items) ->
                PtuCard(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(p.accent))
                        Spacer(Modifier.width(8.dp))
                        Text(station, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.weight(1f))
                        Text("${items.size} 件", fontSize = 11.sp, color = p.textDim)
                    }
                    Spacer(Modifier.height(8.dp))
                    items.forEachIndexed { idx, item ->
                        if (idx > 0) Spacer(Modifier.height(8.dp))
                        ParcelRow(
                            item = item,
                            p = p,
                            onFullscreen = { fullPickup = item },
                            onPicked = {
                                vm.setParcels(vm.data.parcels.map { if (it.id == item.id) it.copy(status = "SIGNED") else it })
                                vm.note("已标记「${item.pickupCode.ifBlank { item.tracking.takeLast(4) }}」为已取件")
                            },
                            onDelete = { vm.removeParcel(item.id) },
                        )
                    }
                }
            }
        }
    }

    fullPickup?.let { parcel ->
        if (parcel.pickupCode.isNotBlank()) {
            FullscreenBarcode(
                code = parcel.pickupCode,
                label = "${parcel.station} · ${parcel.platform}（${parcel.carrier}）",
                onClose = { fullPickup = null },
            )
        } else {
            vm.note("该包裹没有取件码")
            fullPickup = null
        }
    }

    if (showAdd) {
        AddParcelDialog(
            onDismiss = { showAdd = false },
            onSave = { parcel ->
                vm.addParcel(parcel)
                showAdd = false
                vm.note("已添加包裹")
            },
        )
    }
}

/** 单号查询物流：自动识别快递公司 → 拉取轨迹 → 到达驿站/快递柜自动标记待取件。 */
@Composable
private fun TrackCard(vm: AppViewModel) {
    val p = PtuTheme.palette
    val t = vm.track
    var number by remember { mutableStateOf(t.number) }
    var phone by remember { mutableStateOf("") }
    var showHistory by remember { mutableStateOf(false) }

    val inputColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = p.accent.copy(alpha = 0.70f),
        unfocusedBorderColor = if (p.dark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.90f),
        focusedContainerColor = if (p.dark) p.surfaceAlt.copy(alpha = 0.60f) else Color.White.copy(alpha = 0.72f),
        unfocusedContainerColor = if (p.dark) p.surfaceAlt.copy(alpha = 0.50f) else Color.White.copy(alpha = 0.60f),
        focusedTextColor = p.text,
        unfocusedTextColor = p.text,
        cursorColor = p.accent,
    )

    GlassCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp, 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("物流查询", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.weight(1f))
            Text("快递100 自动识别 · 判到达", fontSize = 10.sp, color = p.textDim)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = number,
            onValueChange = { number = it.filter { ch -> ch.isLetterOrDigit() } },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("粘贴快递单号（如 7 开头的 15 位单号）", fontSize = 13.sp, color = p.textDim) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = inputColors,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = phone,
            onValueChange = { phone = it.filter { ch -> ch.isDigit() }.take(4) },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("收件人手机后四位（仅顺丰等需要，可空）", fontSize = 13.sp, color = p.textDim) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = inputColors,
        )
        Spacer(Modifier.height(12.dp))
        GlassButton(
            text = if (t.busy) "查询中…" else "查询物流",
            onClick = { vm.trackParcel(number, "", phone) },
            enabled = !t.busy,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        )
        if (t.result != null || t.error.isNotBlank() || t.carriers.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = { vm.clearTrack() }) { Text("清除结果", fontSize = 12.sp, color = p.textDim) }
            }
        }

        // 自动识别到的公司候选：可手动切换重查
        if (t.carriers.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("识别到的快递公司（点选重查）", fontSize = 11.sp, color = p.textDim)
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                t.carriers.take(4).forEach { c ->
                    val on = t.result?.carrierCode == c.code || (t.result == null && t.company == c.code)
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (on) p.accent else p.surfaceAlt)
                            .clickable { vm.trackParcelAs(number, c.code, phone) }.padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(c.name, fontSize = 11.sp, color = if (on) p.onAccent else p.text, maxLines = 1) }
                }
            }
        }

        if (t.error.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(t.error, fontSize = 12.sp, color = p.danger)
        }

        t.result?.let { r ->
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${r.carrierName} · ${r.number}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.weight(1f))
                val (label, color, bg) = when (r.status) {
                    "PICKUP" -> Triple("已到达 · 待取件", p.amber, p.amberSoft)
                    "SIGNED" -> Triple("已签收", p.green, p.greenSoft)
                    "TRANSIT", "DELIVERING" -> Triple(if (r.status == "DELIVERING") "派件中" else "运输中", p.accent, p.accentSoft)
                    else -> Triple("异常 / 退回", p.danger, p.dangerSoft)
                }
                Text(label, modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 8.dp, vertical = 3.dp), fontSize = 10.sp, color = color, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(2.dp))
            Text("状态：${com.ptu.campus.net.ParcelTracker.stateLabel(r.state)} · 共 ${r.events.size} 条轨迹", fontSize = 11.sp, color = p.textDim)
            Spacer(Modifier.height(6.dp))
            r.events.take(if (showHistory) 40 else 3).forEachIndexed { i, e ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text(e.time, fontSize = 10.sp, color = if (i == 0) p.accent else p.textDim, modifier = Modifier.width(96.dp))
                    Text(e.context, fontSize = 12.sp, color = if (i == 0) p.text else p.textDim, lineHeight = 17.sp, modifier = Modifier.weight(1f))
                }
            }
            if (r.events.size > 3) {
                TextButton(onClick = { showHistory = !showHistory }, contentPadding = PaddingValues(0.dp)) {
                    Text(if (showHistory) "收起轨迹" else "展开全部 ${r.events.size} 条轨迹", fontSize = 12.sp)
                }
            }
        }
    }
}

/**
 * 快递100 账号同步：手机号 + 图形验证码 + 短信验证码登录（官方 m 站协议），
 * 登录后一键把账号下「我的查件」里的全平台包裹（淘宝 / 拼多多 / 京东 / 抖音 / 顺丰…）拉到本机并刷新轨迹。
 * 未登录时仍可用上面的单号查询；顺丰等需收件人手机后四位的单号，查轨迹时在 TrackCard 里填后四位即可。
 */
@Composable
private fun KdAccountCard(vm: AppViewModel) {
    val p = PtuTheme.palette
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val stamp = vm.syncStamp
    var logged by remember(stamp) { mutableStateOf(vm.kdLoggedIn()) }
    var phone by remember { mutableStateOf("") }
    var imageCode by remember { mutableStateOf("") }
    var smsCode by remember { mutableStateOf("") }
    var captchaBytes by remember { mutableStateOf<ByteArray?>(null) }
    var busy by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var cooldown by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf("") }
    var syncing by remember { mutableStateOf(false) }

    fun refreshCaptcha() {
        if (phone.trim().length < 11) { status = "先填 11 位手机号，再取图形验证码"; return }
        if (busy) return
        busy = true
        status = "正在获取图形验证码…"
        scope.launch {
            val r = vm.kdFetchCaptcha(phone.trim())
            busy = false
            if (r.ok && r.value != null) {
                captchaBytes = r.value
                status = "图形验证码已加载，点图片可换一张"
            } else {
                status = "图形验证码获取失败：${r.message}"
            }
        }
    }

    fun sendSms() {
        if (busy || sending) return
        if (phone.trim().length < 11) { status = "请填写 11 位手机号"; return }
        if (imageCode.trim().length < 4) { status = "先填图形验证码（点「获取验证码」前需要）"; return }
        busy = true
        sending = true
        status = "正在发送短信验证码…"
        scope.launch {
            val r = vm.kdSendSms(phone.trim(), imageCode.trim())
            busy = false
            sending = false
            if (r.ok) {
                status = "短信验证码已发送，请查收（${r.value.orEmpty()}）"
                cooldown = 60
            } else {
                status = "发送失败：${r.message}"
                if (r.code == "CAPTCHA") refreshCaptcha()
            }
        }
    }

    fun doLogin() {
        if (busy) return
        if (phone.trim().length < 11 || smsCode.trim().length < 4) { status = "请填写手机号和短信验证码"; return }
        busy = true
        status = "正在登录快递100…"
        scope.launch {
            val r = vm.kdLogin(phone.trim(), smsCode.trim())
            busy = false
            if (r.ok) {
                logged = true
                status = "登录成功，正在同步账号下的全平台包裹…"
                vm.kdSyncAccount()
            } else {
                status = "登录失败：${r.message}"
            }
        }
    }

    LaunchedEffect(cooldown) {
        if (cooldown > 0) {
            kotlinx.coroutines.delay(1000)
            cooldown -= 1
        }
    }

    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("快递100 账号同步", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.weight(1f))
            Text(if (logged) "已登录" else "未登录", fontSize = 10.sp, color = if (logged) p.green else p.textDim)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "登录后自动拉取「我的查件」里的全平台包裹（淘宝 / 拼多多 / 京东 / 抖音 / 顺丰…）并刷新轨迹；顺丰等需收件人手机后四位验证的单号，仍可在上方单号查询里填后四位补全。",
            fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
        )
        Spacer(Modifier.height(8.dp))

        if (logged) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { if (!syncing) { syncing = true; vm.kdSyncAccount(); status = "已请求同步，完成后会有提示" } },
                    enabled = !syncing,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    modifier = Modifier.weight(1f),
                ) { Text(if (syncing) "同步中…" else "同步账号包裹", fontSize = 13.sp) }
                OutlinedButton(
                    onClick = { vm.kdLogout(); logged = false; captchaBytes = null; status = "已退出快递100 账号" },
                    shape = RoundedCornerShape(12.dp),
                ) { Text("退出登录", fontSize = 12.sp) }
            }
            LaunchedEffect(vm.syncStamp) { syncing = false }
        } else {
            OutlinedTextField(
                value = phone,
                onValueChange = { phone = it.filter { ch -> ch.isDigit() }.take(11) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("手机号（快递100 登录账号）", fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
            )
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = imageCode,
                    onValueChange = { imageCode = it.filter { ch -> ch.isLetterOrDigit() }.take(6) },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("图形验证码", fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                )
                Box(
                    Modifier.size(width = 96.dp, height = 44.dp).clip(RoundedCornerShape(10.dp)).background(p.surfaceAlt)
                        .clickable { refreshCaptcha() },
                    contentAlignment = Alignment.Center,
                ) {
                    val bmp = remember(captchaBytes) {
                        captchaBytes?.let { bytes -> runCatching { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() }
                    }
                    if (bmp != null) {
                        androidx.compose.foundation.Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "图形验证码",
                            modifier = Modifier.fillMaxSize().padding(2.dp),
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                        )
                    } else {
                        Text(if (busy) "加载中…" else "取图形码", fontSize = 11.sp, color = p.accent)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = smsCode,
                    onValueChange = { smsCode = it.filter { ch -> ch.isDigit() }.take(6) },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("短信验证码", fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                )
                OutlinedButton(
                    onClick = { sendSms() },
                    enabled = !busy && cooldown == 0,
                    shape = RoundedCornerShape(12.dp),
                ) { Text(if (cooldown > 0) "${cooldown}s" else "获取验证码", fontSize = 12.sp) }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { doLogin() },
                    enabled = !busy,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    modifier = Modifier.weight(1f),
                ) { Text(if (busy) "处理中…" else "短信登录并同步", fontSize = 13.sp) }
                OutlinedButton(onClick = { refreshCaptcha() }, enabled = !busy, shape = RoundedCornerShape(12.dp)) { Text("换图形码", fontSize = 12.sp) }
            }
        }
        if (status.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(status, fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp)
        }
    }
}

@Composable
private fun StatCell(label: String, count: Int, color: Color, modifier: Modifier = Modifier) {
    val p = PtuTheme.palette
    PtuCard(modifier = modifier, padding = PaddingValues(vertical = 12.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$count", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = color)
            Text(label, fontSize = 11.sp, color = p.textDim)
        }
    }
}

@Composable
private fun SyncChip(label: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = PtuTheme.palette
    Box(
        modifier = modifier.clip(RoundedCornerShape(12.dp)).background(if (on) p.accentSoft else p.surfaceAlt)
            .clickable(onClick = onClick).padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label + if (on) " ✓" else "", fontSize = 12.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = if (on) p.accent else p.textDim)
    }
}

@Composable
private fun ParcelRow(
    item: Parcel,
    p: com.ptu.campus.ui.PtuPalette,
    onFullscreen: () -> Unit,
    onPicked: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surfaceAlt).padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${item.platform} · ${item.carrier}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.weight(1f))
            val color = when (item.status) {
                "PICKUP" -> p.amber
                "TRANSIT", "DELIVERING" -> p.accent
                "PROBLEM", "RETURN" -> p.danger
                else -> p.green
            }
            val bg = when (item.status) {
                "PICKUP" -> p.amberSoft
                "TRANSIT", "DELIVERING" -> p.accentSoft
                "PROBLEM", "RETURN" -> p.dangerSoft
                else -> p.greenSoft
            }
            Text(
                item.statusLabel(),
                modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 8.dp, vertical = 3.dp),
                fontSize = 10.sp, color = color, fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text("单号 **** ${item.tracking.takeLast(4)}  ${item.summary}", fontSize = 11.sp, color = p.textDim)
        if (item.pickupCode.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("取件码", fontSize = 10.sp, color = p.textDim)
                    Text(item.pickupCode, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = p.text, letterSpacing = 1.sp)
                }
                if (item.status == "PICKUP") {
                    OutlinedButton(
                        onClick = onFullscreen,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) { Text("全屏取件码", fontSize = 11.sp) }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            if (item.status == "PICKUP") {
                Text("已取件", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = p.accent,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onPicked).padding(horizontal = 8.dp, vertical = 4.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text("删除", fontSize = 11.sp, color = p.textDim,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onDelete).padding(horizontal = 8.dp, vertical = 4.dp))
        }
    }
}

@Composable
private fun AddParcelDialog(onDismiss: () -> Unit, onSave: (Parcel) -> Unit) {
    val p = PtuTheme.palette
    var platform by remember { mutableStateOf("淘宝") }
    var carrier by remember { mutableStateOf("ZTO") }
    var tracking by remember { mutableStateOf("") }
    var station by remember { mutableStateOf("紫霄校区 菜鸟驿站（东区食堂旁）") }
    var code by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("PICKUP") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text("添加包裹", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(tracking, { tracking = it }, label = { Text("快递单号", fontSize = 12.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(code, { code = it }, label = { Text("取件码（如 1-1-1001）", fontSize = 12.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(station, { station = it }, label = { Text("驿站 / 站点", fontSize = 12.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text("平台", fontSize = 11.sp, color = p.textDim)
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("淘宝", "拼多多", "京东", "顺丰").forEach { x ->
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (platform == x) p.accent else p.surfaceAlt)
                                .clickable { platform = x }.padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) { Text(x, fontSize = 11.sp, color = if (platform == x) p.onAccent else p.text, maxLines = 1) }
                    }
                }
                Text("快递公司", fontSize = 11.sp, color = p.textDim)
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("ZTO", "YTO", "SF", "JD").forEach { x ->
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (carrier == x) p.accent else p.surfaceAlt)
                                .clickable { carrier = x }.padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) { Text(x, fontSize = 11.sp, color = if (carrier == x) p.onAccent else p.text, maxLines = 1) }
                    }
                }
                Text("状态", fontSize = 11.sp, color = p.textDim)
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("PICKUP" to "待取件", "TRANSIT" to "运输中", "SIGNED" to "已签收").forEach { (k, label) ->
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (status == k) p.accent else p.surfaceAlt)
                                .clickable { status = k }.padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) { Text(label, fontSize = 11.sp, color = if (status == k) p.onAccent else p.text, maxLines = 1) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (tracking.isBlank()) return@TextButton
                onSave(
                    Parcel(
                        id = "p" + System.currentTimeMillis(),
                        platform = platform,
                        carrier = carrier,
                        tracking = tracking.trim(),
                        status = status,
                        station = station.trim(),
                        pickupCode = code.trim(),
                        summary = "手动录入",
                        timeText = "刚刚",
                    )
                )
            }) { Text("保存", color = p.accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", color = p.textDim) } },
    )
}
