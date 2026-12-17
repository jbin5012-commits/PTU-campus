package com.ptu.campus.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.ptu.campus.data.Crypto
import com.ptu.campus.net.CampusNetRuntime
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.DemoNote
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.TopBar
import com.ptu.campus.util.CampusNetClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun CampusNetScreen(vm: AppViewModel, onBack: () -> Unit, onOpenPortal: (String) -> Unit = {}) {
    val p = PtuTheme.palette
    val ctx = LocalContext.current
    val cfg = vm.data.net
    val scope = rememberCoroutineScope()
    val id = vm.data.identity
    var portalUrl by remember(cfg.portalUrl) { mutableStateOf(cfg.portalUrl) }
    var gateway by remember(cfg.gateway) { mutableStateOf(cfg.gateway) }
    // 首次进入且未保存过账号时，自动带出教务学号
    var account by remember(cfg.account, id.studentNo) { mutableStateOf(cfg.account.ifBlank { id.studentNo }) }
    var password by remember { mutableStateOf(Crypto.decrypt(cfg.passwordEnc)) }
    var autoLogin by remember(cfg.autoLogin) { mutableStateOf(cfg.autoLogin) }
    var guard by remember(cfg.backgroundGuard) { mutableStateOf(cfg.backgroundGuard) }
    var ssidKeyword by remember(cfg.ssidKeyword) { mutableStateOf(cfg.ssidKeyword) }
    var probeText by remember { mutableStateOf("点击下方按钮检测当前网络") }
    var busy by remember { mutableStateOf(false) }
    var wifi by remember { mutableStateOf("检测中…") }
    var portalDetected by remember { mutableStateOf("") }
    var portalVia by remember { mutableStateOf("") }
    var detecting by remember { mutableStateOf(false) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // 授权结果回来后立即刷新 SSID；读取仍在 IO 线程
        scope.launch { wifi = withContext(Dispatchers.IO) { CampusNetClient.wifiName(ctx) } }
    }

    LaunchedEffect(Unit) {
        wifi = withContext(Dispatchers.IO) { CampusNetClient.wifiName(ctx) }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("校园网自动认证", onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
            Text(
                "莆田学院认证页已预置：${com.ptu.campus.data.AppData.DEFAULT_PORTAL_URL}\n" +
                    "「立即认证」会自动读取认证页表单并提交账号密码；也可以在应用内打开认证页手动完成认证。",
                fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
            )

            Spacer(Modifier.height(12.dp))
            PtuCard(Modifier.fillMaxWidth()) {
                Text("当前网络", fontSize = 12.sp, color = p.textDim)
                Spacer(Modifier.height(2.dp))
                Text(wifi, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                if (!hasLocationPermission(ctx)) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("未授予定位权限，读不到 Wi-Fi 名称（无法判断是否校园网）", fontSize = 11.sp, color = p.amber, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            val perms = buildList {
                                add(Manifest.permission.ACCESS_FINE_LOCATION)
                                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.NEARBY_WIFI_DEVICES)
                            }
                            permLauncher.launch(perms.toTypedArray())
                        }) { Text("授予", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(probeText, fontSize = 12.sp, color = p.textDim)
                Spacer(Modifier.height(10.dp))
                Row {
                    Button(
                        onClick = {
                            scope.launch {
                                busy = true
                                probeText = "检测中…"
                                wifi = withContext(Dispatchers.IO) { CampusNetClient.wifiName(ctx) }
                                val res = withContext(Dispatchers.IO) { CampusNetClient.probe(ctx, cfg) }
                                probeText = res.title + " · " + res.detail
                                busy = false
                            }
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    ) { Text(if (busy) "检测中…" else "检测状态", fontSize = 13.sp) }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                busy = true
                                val res = withContext(Dispatchers.IO) {
                                    CampusNetClient.login(ctx, cfg.copy(portalUrl = portalUrl.trim(), account = account.trim()), password)
                                }
                                probeText = res.title + " · " + res.detail
                                busy = false
                            }
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(12.dp),
                    ) { Text("立即认证", fontSize = 13.sp) }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = {
                            vm.setNet(cfg.copy(portalUrl = portalUrl.trim(), account = account.trim(), passwordEnc = Crypto.encrypt(password)))
                            onOpenPortal(portalDetected.ifBlank { portalUrl.trim() })
                        },
                        shape = RoundedCornerShape(12.dp),
                    ) { Text("打开认证页", fontSize = 13.sp) }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = {
                            scope.launch {
                                detecting = true
                                val c = withContext(Dispatchers.IO) { CampusNetClient.detectCaptivePortal(ctx, cfg) }
                                portalDetected = c.portalUrl
                                portalVia = c.via
                                probeText = if (c.captive) "检测到强制认证页（${c.via}）" else "未检测到强制认证页（${c.via}）"
                                detecting = false
                            }
                        },
                        enabled = !detecting,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    ) { Text(if (detecting) "探测中…" else "探测认证页", fontSize = 13.sp) }
                    Spacer(Modifier.width(8.dp))
                    if (portalDetected.isNotBlank()) {
                        OutlinedButton(
                            onClick = { onOpenPortal(portalDetected) },
                            shape = RoundedCornerShape(12.dp),
                        ) { Text("打开探测到的认证页", fontSize = 13.sp) }
                    }
                }
                if (portalDetected.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text("强制门户地址：$portalDetected", fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp)
                }
                if (CampusNetRuntime.portalUrl.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text("守护最近探测到：${CampusNetRuntime.portalUrl}（${CampusNetRuntime.portalVia}）", fontSize = 11.sp, color = p.accent, lineHeight = 16.sp)
                }
            }

            Spacer(Modifier.height(12.dp))
            SectionLabel("自动行为")
            PtuCard(Modifier.fillMaxWidth()) {
                SwitchRow("自动认证（推荐）", "只在 SSID 命中校园网关键字（或认证页可达）时自动提交账号密码", autoLogin) { autoLogin = it }
                Spacer(Modifier.height(8.dp))
                SwitchRow("后台自动守护", "前台服务每 ${cfg.checkIntervalSec.coerceIn(10, 300)} 秒复检，掉线后自动重连", guard) { guard = it }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
                Spacer(Modifier.height(10.dp))
                val running = CampusNetRuntime.running
                val status = CampusNetRuntime.status
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(if (running) p.green else p.textDim))
                    Spacer(Modifier.width(6.dp))
                    Text(if (running) "后台守护运行中" else "后台守护未运行", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (running) p.green else p.textDim, modifier = Modifier.weight(1f))
                    if (running) {
                        Text("尝试 ${CampusNetRuntime.attemptCount} · 成功 ${CampusNetRuntime.successCount}", fontSize = 11.sp, color = p.textDim)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(status, fontSize = 12.sp, color = p.text, lineHeight = 17.sp)
                if (CampusNetRuntime.lastCheckAt > 0L) {
                    val fmt = remember { java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.CHINA) }
                    Text("最近检测：${fmt.format(java.util.Date(CampusNetRuntime.lastCheckAt))}", fontSize = 11.sp, color = p.textDim)
                }
                Spacer(Modifier.height(4.dp))
                Text("开关在点「保存配置」后生效：任一开关打开即启动前台守护（常驻通知栏），全部关闭即停止。", fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp)
            }

            Spacer(Modifier.height(12.dp))
            SectionLabel("认证接口与账号")
            PtuCard(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = portalUrl,
                    onValueChange = { portalUrl = it },
                    label = { Text("认证接口地址（学校网络中心提供）", fontSize = 12.sp) },
                    placeholder = { Text("https://…", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = gateway,
                    onValueChange = { gateway = it },
                    label = { Text("认证网关名称（备注）", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = account,
                    onValueChange = { account = it },
                    label = { Text("校园网账号", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text("教务学号登录后自动带出：${id.studentNo.ifBlank { "未登录" }}", fontSize = 11.sp, color = p.textDim)
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("校园网密码（AES 加密后保存在本机）", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = ssidKeyword,
                    onValueChange = { ssidKeyword = it },
                    label = { Text("校园 Wi-Fi 名称关键字（多个用 | 分隔）", fontSize = 12.sp) },
                    placeholder = { Text("PTU|PTXY|莆田学院", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text("自动认证只在名称含关键字的 Wi-Fi 上提交，宿舍/手机热点不会误发账号密码。", fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp)
            }

            Spacer(Modifier.height(12.dp))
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
                        )
                    )
                    vm.note("校园网配置已保存")
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
            ) { Text("保存配置", fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }

            Spacer(Modifier.height(10.dp))
            Text(
                "密码通过 Android Keystore AES-256-GCM 加密保存在本机 SharedPreferences，不上传第三方。",
                fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
            )
        }
    }
}

@Composable
private fun SwitchRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val p = PtuTheme.palette
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = p.text)
            Text(desc, fontSize = 11.sp, color = p.textDim)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.accent),
        )
    }
}

private fun hasLocationPermission(ctx: Context): Boolean {
    val fine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    return fine || coarse
}
