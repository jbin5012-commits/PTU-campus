package com.ptu.campus.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.ptu.campus.data.Crypto
import com.ptu.campus.net.CampusNetRuntime
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.EmptyState
import com.ptu.campus.ui.ErrorState
import com.ptu.campus.ui.LoadingState
import com.ptu.campus.ui.PageHeader
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuSwitch
import com.ptu.campus.ui.PtuTextField
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.util.CampusNetClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun CampusNetScreen(vm: AppViewModel, onBack: () -> Unit, onOpenPortal: (String) -> Unit = {}) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val ctx = LocalContext.current
    val cfg = vm.data.net
    val scope = rememberCoroutineScope()
    val id = vm.data.identity
    var portalUrl by remember(cfg.portalUrl) { mutableStateOf(cfg.portalUrl) }
    var gateway by remember(cfg.gateway) { mutableStateOf(cfg.gateway) }
    // 首次进入且未保存过账号时，自动带出教务学号。
    var account by remember(cfg.account, id.studentNo) { mutableStateOf(cfg.account.ifBlank { id.studentNo }) }
    var password by remember { mutableStateOf(Crypto.decrypt(cfg.passwordEnc)) }
    var autoLogin by remember(cfg.autoLogin) { mutableStateOf(cfg.autoLogin) }
    var guard by remember(cfg.backgroundGuard) { mutableStateOf(cfg.backgroundGuard) }
    var ssidKeyword by remember(cfg.ssidKeyword) { mutableStateOf(cfg.ssidKeyword) }
    var carrier by remember(cfg.carrier) { mutableStateOf(cfg.carrier) }
    var probeText by remember { mutableStateOf("点击下方按钮检测当前网络") }
    var probeResult by remember { mutableStateOf<CampusNetClient.Probe?>(null) }
    /** 上次检测/认证拿到的本机内网 IP（认证参数 wlan_user_ip 就是它）。 */
    var localIp by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var wifi by remember { mutableStateOf("检测中…") }
    var portalDetected by remember { mutableStateOf("") }
    var portalVia by remember { mutableStateOf("") }
    var detecting by remember { mutableStateOf(false) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // 授权结果回来后立即刷新 SSID；读取仍在 IO 线程。
        scope.launch { wifi = withContext(Dispatchers.IO) { CampusNetClient.wifiName(ctx) } }
    }

    LaunchedEffect(Unit) {
        wifi = withContext(Dispatchers.IO) { CampusNetClient.wifiName(ctx) }
        localIp = withContext(Dispatchers.IO) { CampusNetClient.localIp(ctx, cfg.portalUrl) }
    }

    fun runProbe() {
        if (busy) return
        scope.launch {
            busy = true
            probeText = "检测中…"
            try {
                wifi = withContext(Dispatchers.IO) { CampusNetClient.wifiName(ctx) }
                localIp = withContext(Dispatchers.IO) { CampusNetClient.localIp(ctx, cfg.portalUrl) }
                val res = withContext(Dispatchers.IO) { CampusNetClient.probe(ctx, cfg) }
                probeResult = res
                probeText = res.title + " · " + res.detail
            } finally {
                busy = false
            }
        }
    }

    fun runLogin() {
        if (busy) return
        scope.launch {
            busy = true
            try {
                val res = withContext(Dispatchers.IO) {
                    val target = cfg.copy(portalUrl = portalUrl.trim(), account = account.trim(), carrier = carrier)
                    val out = CampusNetClient.attempt(ctx, target, password)
                    localIp = out.ip
                    out.res
                }
                probeResult = res
                probeText = res.title + " · " + res.detail
            } finally {
                busy = false
            }
        }
    }

    fun runPortalDetection() {
        if (detecting) return
        scope.launch {
            detecting = true
            try {
                val result = withContext(Dispatchers.IO) { CampusNetClient.detectCaptivePortal(ctx, cfg) }
                portalDetected = result.portalUrl
                portalVia = result.via
                val unavailable = !result.captive && result.via.contains("不可达")
                probeText = if (result.captive) "检测到强制认证页（${result.via}）" else "未检测到强制认证页（${result.via}）"
                probeResult = CampusNetClient.Probe(!unavailable, if (unavailable) "认证页探测失败" else "探测完成", result.via)
            } finally {
                detecting = false
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageHeader(
            title = "校园网",
            eyebrow = "CAMPUS NETWORK",
            subtitle = "自动认证与连接状态",
            modifier = Modifier.statusBarsPadding(),
            onBack = onBack,
        )
        Column(Modifier.padding(horizontal = t.spacing.page).padding(bottom = t.spacing.xxl)) {
            Text(
                "已预置莆田学院认证页：${com.ptu.campus.data.AppData.DEFAULT_PORTAL_URL}\n" +
                    "自动读取并提交认证表单，也可在应用内打开官方认证页手动完成。",
                fontSize = t.type.caption,
                color = p.textDim,
            )
            Spacer(Modifier.height(t.spacing.lg))
            PtuCard(Modifier.fillMaxWidth()) {
                Text("当前网络", fontSize = t.type.caption, color = p.textDim)
                Spacer(Modifier.height(t.spacing.xs))
                when {
                    busy || detecting || wifi == "检测中…" -> LoadingState(
                        message = if (detecting) "正在探测认证页" else "正在检测网络状态",
                    )
                    probeResult?.ok == false -> ErrorState(
                        title = "网络检测未完成",
                        message = probeText,
                        retryLabel = "重新检测",
                        onRetry = { runProbe() },
                    )
                    probeResult?.ok == true && wifi == "未连接 Wi-Fi" -> EmptyState(
                        title = "尚未连接 Wi-Fi",
                        message = "连接学校 Wi-Fi 后重新检测，也可以打开认证页手动认证。",
                        actionLabel = "重新检测",
                        onAction = { runProbe() },
                    )
                    else -> {
                        Text(
                            wifi,
                            fontSize = t.type.section,
                            fontWeight = FontWeight.SemiBold,
                            color = p.text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(t.spacing.xs))
                        Text(probeText, fontSize = t.type.caption, color = p.textDim)
                        // 本机 IP 是自动认证里最容易错、也最难自查的一项（AC 只回一句「IP 被占用」）。
                        // 取不到时必须显式告知，否则用户只会看到「认证未通过」而无从下手。
                        Spacer(Modifier.height(t.spacing.xs))
                        val ipNow = localIp.ifBlank { CampusNetRuntime.localIp }
                        Text(
                            if (ipNow.isBlank()) "本机 IP：未获取（认证必须带本机 IP，请断开 Wi-Fi 重连后再试）"
                            else "本机 IP：$ipNow（认证参数 wlan_user_ip）",
                            fontSize = t.type.caption,
                            color = if (ipNow.isBlank()) p.amber else p.textDim,
                        )
                    }
                }
                if (!hasLocationPermission(ctx)) {
                    Spacer(Modifier.height(t.spacing.sm))
                    Text("未授予定位权限，读不到 Wi-Fi 名称（无法判断是否校园网）", fontSize = t.type.caption, color = p.amber)
                    TextButton(
                        onClick = {
                            val perms = buildList {
                                add(Manifest.permission.ACCESS_FINE_LOCATION)
                                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.NEARBY_WIFI_DEVICES)
                            }
                            permLauncher.launch(perms.toTypedArray())
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                    ) { Text("授予网络识别权限", fontWeight = FontWeight.SemiBold) }
                }
                Spacer(Modifier.height(t.spacing.sm))
                Column(verticalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    Button(
                        onClick = { runProbe() },
                        enabled = !busy && !detecting,
                        modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                        shape = RoundedCornerShape(t.radii.medium),
                        colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    ) { Text(if (busy) "检测中…" else "检测状态") }
                    OutlinedButton(
                        onClick = { runLogin() },
                        enabled = !busy && !detecting,
                        modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                        shape = RoundedCornerShape(t.radii.medium),
                    ) { Text("立即认证") }
                    OutlinedButton(
                        onClick = {
                            vm.setNet(cfg.copy(portalUrl = portalUrl.trim(), account = account.trim(), passwordEnc = Crypto.encrypt(password)))
                            onOpenPortal(portalDetected.ifBlank { portalUrl.trim() })
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                        shape = RoundedCornerShape(t.radii.medium),
                    ) { Text("打开认证页") }
                    OutlinedButton(
                        onClick = { runPortalDetection() },
                        enabled = !detecting && !busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                        shape = RoundedCornerShape(t.radii.medium),
                    ) { Text(if (detecting) "探测中…" else "探测认证页") }
                    if (portalDetected.isNotBlank()) {
                        OutlinedButton(
                            onClick = { onOpenPortal(portalDetected) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                            shape = RoundedCornerShape(t.radii.medium),
                        ) { Text("打开探测到的认证页") }
                    }
                }
                if (portalDetected.isNotBlank()) {
                    Spacer(Modifier.height(t.spacing.sm))
                    Text(
                        "强制门户地址：$portalDetected",
                        fontSize = t.type.caption,
                        color = p.textDim,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (CampusNetRuntime.portalUrl.isNotBlank()) {
                    Spacer(Modifier.height(t.spacing.xs))
                    Text(
                        "守护最近探测到：${CampusNetRuntime.portalUrl}（${CampusNetRuntime.portalVia}）",
                        fontSize = t.type.caption,
                        color = p.accent,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(t.spacing.lg))
            SectionLabel("自动行为")
            PtuCard(Modifier.fillMaxWidth()) {
                SwitchRow("自动认证（推荐）", "只在 SSID 命中校园网关键字（或认证页可达）时自动提交账号密码", autoLogin) { autoLogin = it }
                Spacer(Modifier.height(t.spacing.sm))
                SwitchRow("后台自动守护", "前台服务每 ${cfg.checkIntervalSec.coerceIn(10, 300)} 秒复检，掉线后自动重连", guard) { guard = it }
                Spacer(Modifier.height(t.spacing.md))
                Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
                Spacer(Modifier.height(t.spacing.md))
                val running = CampusNetRuntime.running
                val status = CampusNetRuntime.status
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(t.spacing.sm).clip(RoundedCornerShape(50)).background(if (running) p.green else p.textDim))
                    Spacer(Modifier.width(t.spacing.sm))
                    Text(
                        if (running) "后台守护运行中" else "后台守护未运行",
                        fontSize = t.type.caption,
                        fontWeight = FontWeight.SemiBold,
                        color = if (running) p.green else p.textDim,
                    )
                }
                if (running) {
                    Spacer(Modifier.height(t.spacing.xs))
                    Text("尝试 ${CampusNetRuntime.attemptCount} · 成功 ${CampusNetRuntime.successCount}", fontSize = t.type.caption, color = p.textDim)
                    if (CampusNetRuntime.authenticatedAt > 0L) {
                        val fmt = remember { java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.CHINA) }
                        val leftMin = ((CampusNetRuntime.authenticatedAt + CampusNetRuntime.sessionTtlMs) - System.currentTimeMillis()) / 60_000L
                        Spacer(Modifier.height(t.spacing.xs))
                        Text(
                            "最近认证成功：${fmt.format(java.util.Date(CampusNetRuntime.authenticatedAt))}" +
                                if (leftMin > 0) "（${leftMin.coerceAtLeast(0)} 分钟内不再重复提交，避免把自己踢下线）" else "（会话已到期，下一轮会重新认证）",
                            fontSize = t.type.caption,
                            color = p.textDim,
                        )
                    }
                }
                Spacer(Modifier.height(t.spacing.xs))
                Text(status, fontSize = t.type.caption, color = p.text)
                if (CampusNetRuntime.lastCheckAt > 0L) {
                    val fmt = remember { java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.CHINA) }
                    Spacer(Modifier.height(t.spacing.xs))
                    Text("最近检测：${fmt.format(java.util.Date(CampusNetRuntime.lastCheckAt))}", fontSize = t.type.caption, color = p.textDim)
                }
                Spacer(Modifier.height(t.spacing.xs))
                Text(
                    "开关在点「保存配置」后生效：任一开关打开即启动前台守护（常驻通知栏），全部关闭即停止。",
                    fontSize = t.type.caption,
                    color = p.textDim,
                )
            }

            Spacer(Modifier.height(t.spacing.lg))
            SectionLabel("认证接口与账号")
            PtuCard(Modifier.fillMaxWidth()) {
                PtuTextField(portalUrl, { portalUrl = it }, label = "认证接口地址（学校网络中心提供）", placeholder = "https://…")
                Spacer(Modifier.height(t.spacing.sm))
                PtuTextField(gateway, { gateway = it }, label = "认证网关名称（备注）")
                Spacer(Modifier.height(t.spacing.sm))
                PtuTextField(account, { account = it }, label = "校园网账号")
                Spacer(Modifier.height(t.spacing.xs))
                Text("教务学号登录后自动带出：${id.studentNo.ifBlank { "未登录" }}", fontSize = t.type.caption, color = p.textDim)
                Spacer(Modifier.height(t.spacing.sm))
                PtuTextField(password, { password = it }, label = "校园网密码（AES 加密后保存在本机）")
                Spacer(Modifier.height(t.spacing.sm))
                PtuTextField(
                    ssidKeyword,
                    { ssidKeyword = it },
                    label = "校园 Wi-Fi 名称关键字（多个用 | 分隔）",
                    placeholder = "PTU|PTXY|莆田学院",
                )
                Spacer(Modifier.height(t.spacing.xs))
                Text("自动认证只在名称含关键字的 Wi-Fi 上提交，宿舍/手机热点不会误发账号密码。", fontSize = t.type.caption, color = p.textDim)
                Spacer(Modifier.height(t.spacing.md))
                Text("运营商（Dr.COM 服务类型）", fontSize = t.type.caption, color = p.textDim)
                Spacer(Modifier.height(t.spacing.xs))
                Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.xs)) {
                    listOf(
                        "telecom" to "电信",
                        "cmcc" to "移动",
                        "unicom" to "联通",
                        "campus" to "校园网",
                    ).forEach { (value, label) ->
                        val on = carrier == value
                        OutlinedButton(
                            onClick = { carrier = value },
                            modifier = Modifier.weight(1f).heightIn(min = t.spacing.touch),
                            shape = RoundedCornerShape(t.radii.medium),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (on) p.accent else androidx.compose.ui.graphics.Color.Transparent,
                                contentColor = if (on) p.onAccent else p.text,
                            ),
                        ) { Text(label, fontSize = t.type.caption) }
                    }
                }
                Spacer(Modifier.height(t.spacing.xs))
                Text(
                    "选错会报「账号不存在」：门户把服务类型编进账号后缀（,0,学号@telecom）。宿舍宽带选「校园网」。",
                    fontSize = t.type.caption,
                    color = p.textDim,
                )
            }

            Spacer(Modifier.height(t.spacing.lg))
            Button(
                onClick = {
                    vm.setNet(
                        cfg.copy(
                            portalUrl = portalUrl.trim(),
                            gateway = gateway.trim(),
                            account = account.trim(),
                            passwordEnc = Crypto.encrypt(password),
                            autoLogin = autoLogin,
                            backgroundGuard = guard,
                            ssidKeyword = ssidKeyword.trim().ifBlank { "PTU" },
                            carrier = carrier,
                        )
                    )
                    vm.note("校园网配置已保存")
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                shape = RoundedCornerShape(t.radii.medium),
                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
            ) { Text("保存配置", fontWeight = FontWeight.SemiBold) }
            Spacer(Modifier.height(t.spacing.md))
            Text(
                "密码通过 Android Keystore AES-256-GCM 加密保存在本机 SharedPreferences，不上传第三方。",
                fontSize = t.type.caption,
                color = p.textDim,
            )
        }
    }
}

@Composable
private fun SwitchRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Row(
        Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = t.type.body, fontWeight = FontWeight.Medium, color = p.text)
            Text(desc, fontSize = t.type.caption, color = p.textDim)
        }
        Spacer(Modifier.width(t.spacing.sm))
        PtuSwitch(checked = checked, onCheckedChange = onChange)
    }
}

private fun hasLocationPermission(ctx: Context): Boolean {
    val fine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    return fine || coarse
}
