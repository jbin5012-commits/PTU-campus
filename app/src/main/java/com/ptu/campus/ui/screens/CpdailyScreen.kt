package com.ptu.campus.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ptu.campus.cpdaily.CpdailyHistoryEntry
import com.ptu.campus.cpdaily.CpdailyManager
import com.ptu.campus.cpdaily.CpdailyPhotoInfo
import com.ptu.campus.cpdaily.CpdailyProtocol
import com.ptu.campus.cpdaily.CpdailyTaskRow
import com.ptu.campus.cpdaily.CpdailyUiState
import com.ptu.campus.ui.CpdailyViewModel
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.TopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 今日校园 · 自动查寝模块（v1.4.0）。
 * 凭据登录 / 手动 Cookie → 今日查寝任务 → 照片池 → 自动调度 → 历史记录。
 *
 * v1.4 交互 / 性能优化：
 *  - 顶栏固定、内容改 LazyColumn：任务、照片、历史按需组合与回收，长列表不再一次性全部测量布局；
 *  - 下次唤醒倒计时每秒刷新，不再停在进入页面那一刻；
 *  - 数字输入统一走数字键盘，账号表单支持 IME Next / Done 连续填写；
 *  - 调度参数错误就地红字提示；缩略图走 LruCache，滚动回来不重复解码。
 */
@Composable
fun CpdailyScreen(onBack: () -> Unit) {
    val p = PtuTheme.palette
    val ctx = LocalContext.current
    val cvm: CpdailyViewModel = viewModel()
    val ui by cvm.ui.collectAsState()
    val cfg = ui.config

    LaunchedEffect(Unit) {
        if (cfg.cookie.isNotBlank() && ui.alive == null && !ui.busy) cvm.refresh()
    }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) cvm.addPhoto(uri)
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            cvm.setAutoEnabled(true)
        } else {
            cvm.setAutoEnabled(false)
            cvm.note("未授予通知权限，自动查寝未开启；授权后再打开开关")
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("今日校园 · 自动查寝", onBack = onBack) {
            Box(
                Modifier.padding(end = 8.dp).clip(RoundedCornerShape(50)).background(p.accentSoft)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            ) { Text("v1.4", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.accent) }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().imePadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "intro") {
                Text(
                    "莆田学院 · 今日校园查寝签到。自动发现当天任务、取围栏坐标、上传照片并提交 first_v4 加密表单；cookie 由 CAS 续签自动写回。",
                    fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
                )
            }
            item(key = "status") { StatusCard(ui, onRefresh = { cvm.refreshTasks() }) }
            item(key = "account") { AccountCard(ui, cvm) }
            item(key = "schedule") {
                ScheduleCard(ui, cvm, onToggle = { want ->
                    if (want && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) {
                        permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        cvm.setAutoEnabled(want)
                    }
                })
            }
            item(key = "tasks-title") { SectionLabel("今日查寝任务") }
            val tasks = ui.tasks
            if (tasks.isEmpty()) {
                item(key = "tasks-empty") { EmptyTasksCard(ui.config.cookie.isBlank()) }
            } else {
                items(tasks, key = { it.wid + '|' + it.signWid }) { t ->
                    TaskRowCard(t, ui.busy || ui.loginBusy, onSign = { cvm.signNow(t.wid) })
                }
            }
            item(key = "photos") { PhotoPoolCard(ui, cvm, onPick = { pickPhoto.launch(arrayOf("image/*")) }) }
            item(key = "history") { HistoryCard(ui) }
            item(key = "footer") {
                Text(
                    "PTU v1.4.0 · 今日校园模块 · 协议来自 cpl-sign（first_v4 / AES-128-CBC + DES-CBC）",
                    fontSize = 10.5.sp, color = p.textDim, modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun EmptyTasksCard(noLogin: Boolean) {
    val p = PtuTheme.palette
    PtuCard(Modifier.fillMaxWidth()) {
        Text(
            if (noLogin) "登录后点「刷新任务」查看当天查寝任务。"
            else "暂无待签任务。查寝通常在 22:00 后发布；自动查寝开启后会在时段内自行发现。",
            fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
        )
    }
}

private val fmtLock = Any()
private val fmtCache = HashMap<String, SimpleDateFormat>()
private fun fmtTime(ms: Long, pattern: String = "HH:mm:ss"): String {
    if (ms <= 0L) return ""
    synchronized(fmtLock) {
        val f = fmtCache[pattern] ?: SimpleDateFormat(pattern, Locale.CHINA).also { fmtCache[pattern] = it }
        return f.format(Date(ms))
    }
}

/** 倒计时剩余毫秒：每秒自减，只在 StatusCard 内重组。 */
@Composable
private fun rememberCountdown(targetAt: Long): Long {
    var left by remember(targetAt) { mutableStateOf((targetAt - System.currentTimeMillis()).coerceAtLeast(0L)) }
    LaunchedEffect(targetAt) {
        while (true) {
            val now = System.currentTimeMillis()
            left = (targetAt - now).coerceAtLeast(0L)
            if (left <= 0L) break
            delay(1000L)
        }
    }
    return left
}

private fun countdownLabel(ms: Long): String {
    val sec = (ms / 1000).coerceAtLeast(0L)
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return when {
        h > 0 -> "$h 小时 $m 分"
        m > 0 -> "$m 分 ${s.toString().padStart(2, '0')} 秒"
        else -> "$s 秒"
    }
}

@Composable
private fun StatusCard(ui: CpdailyUiState, onRefresh: () -> Unit) {
    val p = PtuTheme.palette
    val cfg = ui.config
    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(9.dp).clip(CircleShape).background(
                    when (ui.alive) {
                        true -> p.green
                        false -> p.danger
                        else -> p.amber
                    }
                )
            )
            Spacer(Modifier.width(7.dp))
            Text(
                ui.authText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .background(if (ui.running) p.greenSoft else p.surfaceAlt)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            ) {
                Text(
                    if (ui.running) "自动查寝运行中" else "服务未运行",
                    fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    color = if (ui.running) p.green else p.textDim,
                )
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(ui.statusText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.text, lineHeight = 21.sp)
        if (ui.running && ui.nextWakeAt > 0) {
            Spacer(Modifier.height(3.dp))
            val left = rememberCountdown(ui.nextWakeAt)
            Text(
                "下次唤醒 ${fmtTime(ui.nextWakeAt, "MM-dd HH:mm:ss")}（约 ${countdownLabel(left)} 后）",
                fontSize = 11.5.sp, color = p.textDim,
            )
        }
        if (ui.lastCheckAt > 0) {
            Spacer(Modifier.height(2.dp))
            Text("最近检查 ${fmtTime(ui.lastCheckAt)}", fontSize = 11.sp, color = p.textDim)
        }
        if (ui.message.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(p.accentSoft)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            ) { Text(ui.message, fontSize = 12.sp, color = p.accent, lineHeight = 17.sp) }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = onRefresh, enabled = !ui.busy && !ui.loginBusy,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
            ) { Text(if (ui.busy) "执行中…" else "刷新任务", fontSize = 13.sp) }
            Spacer(Modifier.width(8.dp))
            Text(
                if (cfg.hasCookie) "Cookie ${cfg.cookie.length} 字符" + if (cfg.hasPassword) " · 密码已保存" else ""
                else if (cfg.hasPassword) "已保存密码，尚未取到 Cookie" else "尚未登录",
                fontSize = 11.sp, color = p.textDim,
            )
        }
    }
}

@Composable
private fun AccountCard(ui: CpdailyUiState, cvm: CpdailyViewModel) {
    val p = PtuTheme.palette
    val cfg = ui.config
    val focus = LocalFocusManager.current
    var username by remember(cfg.username) { mutableStateOf(cfg.username) }
    var password by remember(cfg.username, cfg.passwordEnc) { mutableStateOf(CpdailyManager.decryptPassword()) }
    var userId by remember(cfg.userId) { mutableStateOf(cfg.userId) }
    var captchaText by remember { mutableStateOf("") }
    var cookieInput by remember { mutableStateOf("") }
    LaunchedEffect(ui.captcha) { captchaText = "" }

    PtuCard(Modifier.fillMaxWidth()) {
        Text("账号与登录", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.text)
        Spacer(Modifier.height(2.dp))
        Text("学校统一身份认证（IAP）密码登录，或从手机抓包粘贴 MOD_AUTH_CAS。", fontSize = 11.5.sp, color = p.textDim)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = username, onValueChange = { username = it }, label = { Text("手机号 / 学号") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = password, onValueChange = { password = it }, label = { Text("统一身份认证密码") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = userId, onValueChange = { userId = it }, label = { Text("学号 / userId（可选，设备指纹用）") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = { cvm.login(username, password, captchaText) },
                enabled = !ui.loginBusy,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
            ) { Text(if (ui.loginBusy) "登录中…" else "保存并登录", fontSize = 13.sp) }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = { cvm.saveAccount(username, password, userId) },
                enabled = !ui.loginBusy, shape = RoundedCornerShape(12.dp),
            ) { Text("仅保存账号", fontSize = 13.sp) }
        }
        val cap = ui.captcha
        if (cap != null) {
            Spacer(Modifier.height(10.dp))
            Text("图形验证码（点图片换一张）", fontSize = 12.sp, color = p.textDim)
            Spacer(Modifier.height(5.dp))
            val bmp = remember(cap) {
                runCatching { BitmapFactory.decodeByteArray(cap.bytes, 0, cap.bytes.size)?.asImageBitmap() }.getOrNull()
            }
            if (bmp != null) {
                Box(
                    Modifier.clip(RoundedCornerShape(10.dp)).border(1.dp, p.line, RoundedCornerShape(10.dp))
                        .clickable { cvm.refreshCaptcha(username) },
                ) { Image(bmp, contentDescription = "图形验证码，点击刷新", contentScale = ContentScale.Fit, modifier = Modifier.height(58.dp)) }
            } else {
                Text("验证码图解码失败，点右侧重取", fontSize = 11.sp, color = p.amber)
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = captchaText, onValueChange = { captchaText = it }, label = { Text("图中字符") },
                    singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                )
                Spacer(Modifier.width(6.dp))
                TextButton(onClick = { cvm.refreshCaptcha(username) }, enabled = !ui.loginBusy) { Text("换一张", fontSize = 12.sp) }
            }
            Text("填完验证码后再点上面的「保存并登录」。", fontSize = 11.sp, color = p.textDim)
        }
        Spacer(Modifier.height(12.dp))
        Text("或手动 Cookie", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = cookieInput, onValueChange = { cookieInput = it },
            label = { Text("MOD_AUTH_CAS=…（手机抓包签到页请求头）") },
            minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { cvm.saveCookie(cookieInput); cookieInput = "" },
                enabled = cookieInput.isNotBlank(), shape = RoundedCornerShape(12.dp),
            ) { Text("应用 Cookie", fontSize = 13.sp) }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = { cvm.saveCookie("") }) { Text("清除 Cookie", fontSize = 12.sp, color = p.textDim) }
            Spacer(Modifier.weight(1f))
            Text(
                if (cfg.cookie.isBlank()) "未保存" else "已保存 ${cfg.cookie.length} 字符",
                fontSize = 11.sp, color = p.textDim,
            )
        }
    }
}

/** 调度参数数字输入：统一过滤非数字并拉起数字键盘。 */
@Composable
private fun DigitField(value: String, label: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = { onChange(it.filter(Char::isDigit)) },
        label = { Text(label, fontSize = 12.sp) }, singleLine = true, modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}

@Composable
private fun ScheduleCard(ui: CpdailyUiState, cvm: CpdailyViewModel, onToggle: (Boolean) -> Unit) {
    val p = PtuTheme.palette
    val cfg = ui.config
    var windows by remember(cfg.windowsText) { mutableStateOf(cfg.windowsText) }
    var poll by remember(cfg.pollInsideSec) { mutableStateOf(cfg.pollInsideSec.toString()) }
    var warm by remember(cfg.warmMinutes) { mutableStateOf(cfg.warmMinutes.toString()) }
    var jitter by remember(cfg.jitterMeters) { mutableStateOf(cfg.jitterMeters.toInt().toString()) }
    var delayMin by remember(cfg.delayMinSec) { mutableStateOf(cfg.delayMinSec.toString()) }
    var delayMax by remember(cfg.delayMaxSec) { mutableStateOf(cfg.delayMaxSec.toString()) }
    var stopAfterDone by remember(cfg.stopAfterDone) { mutableStateOf(cfg.stopAfterDone) }
    var error by remember { mutableStateOf("") }

    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("自动查寝", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.text)
                Text("仅时段内扫描；窗口外不发任何请求，签完即休眠。", fontSize = 11.5.sp, color = p.textDim)
            }
            Switch(
                checked = cfg.autoEnabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.accent),
            )
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = windows, onValueChange = { windows = it },
            label = { Text("签到时段（可多个，逗号分隔，支持跨午夜）") },
            supportingText = { Text("例：21:50-23:10 或 08:00-08:30, 21:50-23:10", fontSize = 10.5.sp) },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DigitField(poll, "时段内间隔(秒)", Modifier.weight(1f)) { poll = it }
            DigitField(warm, "窗口前预热(分)", Modifier.weight(1f)) { warm = it }
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DigitField(delayMin, "提交前最短等待(秒)", Modifier.weight(1f)) { delayMin = it }
            DigitField(delayMax, "提交前最长等待(秒)", Modifier.weight(1f)) { delayMax = it }
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            DigitField(jitter, "围栏内随机抖动(米)", Modifier.weight(1f)) { jitter = it }
            Spacer(Modifier.width(6.dp))
            Row(Modifier.weight(1f).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = stopAfterDone, onCheckedChange = { stopAfterDone = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.accent),
                )
                Spacer(Modifier.width(4.dp))
                Text("签完即休眠", fontSize = 12.sp, color = p.textDim)
            }
        }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                val pollV = poll.toIntOrNull()
                val warmV = warm.toIntOrNull()
                val jitterV = jitter.toDoubleOrNull()
                val dmin = delayMin.toIntOrNull()
                val dmax = delayMax.toIntOrNull()
                if (pollV == null || warmV == null || jitterV == null || dmin == null || dmax == null) {
                    error = "间隔 / 预热 / 抖动 / 等待时间都要填数字"
                    cvm.note(error)
                } else if (dmin > dmax) {
                    error = "提交前最短等待不能大于最长等待"
                    cvm.note(error)
                } else {
                    error = ""
                    cvm.saveSettings(windows, pollV, warmV, jitterV, dmin, dmax, stopAfterDone)
                }
            },
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
        ) { Text("保存调度设置", fontSize = 13.sp) }
        if (error.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(error, fontSize = 11.5.sp, color = p.danger)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "默认 21:50-23:10，窗口内每 30 秒一轮；提交前随机等 45~150 秒。失败按类型退避 5~240 分钟，手动「立即签到」不写退避。",
            fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
        )
    }
}

@Composable
private fun TaskRowCard(t: CpdailyTaskRow, busy: Boolean, onSign: () -> Unit) {
    val p = PtuTheme.palette
    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.weight(1f))
            val done = t.signed == true
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .background(if (done) p.greenSoft else if (t.signed == null) p.surfaceAlt else p.amberSoft)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    if (done) "已签到" else if (t.signed == null) "状态未知" else "待签到",
                    fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    color = if (done) p.green else if (t.signed == null) p.textDim else p.amber,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        if (t.begin.isNotBlank() || t.end.isNotBlank()) {
            Text("签到时间 ${t.begin.ifBlank { "—" }} ~ ${t.end.ifBlank { "—" }}", fontSize = 11.5.sp, color = p.textDim)
        }
        if (t.place.isNotBlank()) {
            Text("围栏 ${t.place}", fontSize = 11.5.sp, color = p.textDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(2.dp))
        Text(
            buildString {
                append("任务 ${t.wid}")
                if (t.signWid.isNotBlank()) append(" · 签到 ${t.signWid}")
                if (t.isPhoto) append(" · 需要照片")
            },
            fontSize = 10.5.sp, color = p.textDim.copy(alpha = 0.85f),
        )
        if (t.signed != true) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onSign, enabled = !busy, shape = RoundedCornerShape(10.dp),
            ) { Text(if (busy) "执行中…" else "立即签到（绕过时段与退避）", fontSize = 12.sp) }
        }
    }
}

@Composable
private fun PhotoPoolCard(ui: CpdailyUiState, cvm: CpdailyViewModel, onPick: () -> Unit) {
    val p = PtuTheme.palette
    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("照片池", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.text)
                Text("存在应用私有目录，按账号隔离；每轮取最久未用的一半里随机一张。", fontSize = 11.5.sp, color = p.textDim)
            }
            OutlinedButton(onClick = onPick, shape = RoundedCornerShape(12.dp)) { Text("添加照片", fontSize = 13.sp) }
        }
        Spacer(Modifier.height(8.dp))
        if (ui.photos.isEmpty()) {
            Text("还没有照片。放真实宿舍自拍，多张轮换更自然；任务需要照片时必须至少有一张。", fontSize = 12.sp, color = p.textDim, lineHeight = 17.sp)
        } else {
            LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(ui.photos, key = { it.name }) { ph -> PhotoThumb(ph, onRemove = { cvm.removePhoto(ph.name) }) }
            }
            Spacer(Modifier.height(4.dp))
            Text("共 ${ui.photos.size} 张。最近使用时间仅记录在本机。", fontSize = 11.sp, color = p.textDim)
        }
    }
}

/** 缩略图内存缓存（key = 路径#字节数），滚动回看不重复解码；上限 64 张 180px 小图。 */
private val thumbCache = LruCache<String, ImageBitmap>(64)

@Composable
private fun PhotoThumb(ph: CpdailyPhotoInfo, onRemove: () -> Unit) {
    val p = PtuTheme.palette
    val key = ph.path + '#' + ph.size
    val bmp by produceState<ImageBitmap?>(initialValue = thumbCache.get(key), key) {
        if (value == null) {
            val loaded = withContext(Dispatchers.IO) { decodeThumb(ph.path, 180) }
            if (loaded != null) thumbCache.put(key, loaded)
            value = loaded
        }
    }
    Column(Modifier.width(86.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(82.dp).clip(RoundedCornerShape(12.dp)).background(p.surfaceAlt)
                .border(1.dp, p.line, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            val b = bmp
            if (b != null) Image(b, contentDescription = ph.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Text("加载中", fontSize = 10.sp, color = p.textDim)
        }
        Spacer(Modifier.height(2.dp))
        Text(ph.name, fontSize = 10.sp, color = p.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${ph.size / 1024} KB", fontSize = 9.5.sp, color = p.textDim)
        TextButton(onClick = onRemove, modifier = Modifier.height(28.dp)) { Text("删除", fontSize = 11.sp, color = p.danger) }
    }
}

private fun decodeThumb(path: String, maxSide: Int): ImageBitmap? {
    return try {
        val f = File(path)
        if (!f.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        val w = bounds.outWidth
        val h = bounds.outHeight
        while (w / sample > maxSide || h / sample > maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(path, opts)?.asImageBitmap()
    } catch (_: Throwable) {
        null
    }
}

@Composable
private fun HistoryCard(ui: CpdailyUiState) {
    val p = PtuTheme.palette
    PtuCard(Modifier.fillMaxWidth()) {
        Text("最近记录", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.text)
        Spacer(Modifier.height(6.dp))
        if (ui.history.isEmpty()) {
            Text("还没有记录。签到成功、失败、会话失效与漏签都会留痕。", fontSize = 12.sp, color = p.textDim)
        } else {
            ui.history.take(14).forEachIndexed { idx, h ->
                if (idx > 0) Spacer(Modifier.height(8.dp))
                HistoryRow(h)
            }
        }
    }
}

@Composable
private fun HistoryRow(h: CpdailyHistoryEntry) {
    val p = PtuTheme.palette
    val color = when {
        h.ok -> p.green
        h.kind == "missed" || h.kind == "fail" -> p.danger
        h.kind == "session" -> p.amber
        h.kind == "skip" -> p.textDim
        else -> p.accent
    }
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 5.dp).size(7.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    h.taskName.ifBlank { if (h.kind == "session") "登录会话" else "任务 ${h.wid}" },
                    fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(fmtTime(h.at, "MM-dd HH:mm:ss"), fontSize = 10.5.sp, color = p.textDim)
            }
            Text("${kindLabel(h.kind)} · ${h.msg}", fontSize = 11.5.sp, color = if (h.ok) p.textDim else color.copy(alpha = 0.95f), lineHeight = 16.sp)
        }
    }
}

private fun kindLabel(kind: String): String = when (kind) {
    "sign" -> "签到成功"
    "fail" -> "失败"
    "skip" -> "跳过"
    "missed" -> "漏签"
    "session" -> "登录态"
    else -> kind
}
