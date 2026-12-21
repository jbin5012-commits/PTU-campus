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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.AlertDialog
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
import com.ptu.campus.cpdaily.CpdailySchedule
import com.ptu.campus.cpdaily.CpdailySmsSession
import com.ptu.campus.cpdaily.CpdailyTaskRow
import com.ptu.campus.cpdaily.CpdailyUiState
import com.ptu.campus.ui.CpdailyViewModel
import com.ptu.campus.data.Activation
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.TopBar
import com.ptu.campus.ui.activationStatusText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 今日校园。
 *
 * 默认视图只做「提醒签到」：看时段、看倒计时、发本地提醒，不需要登录，也不涉及任何提交。
 * 需要签到能力时点页面上的「输入激活码」解锁完整模块——解锁不等于启用：
 * 账号登录、自动签到调度、照片池与记录都必须在本页手动配置后才产生任何请求。
 * 两层分开是为了让这个入口看起来就是个查寝提醒工具：平时打开看到的就是提醒本身。
 *
 * 激活码统一走激活码服务器（[AppViewModel.submitActivationCode]），本地不判断码是否正确；
 * 有效期内的记录同时表示「今日校园已解锁」（[AppViewModel.cpdailyUnlocked]）。
 */
@Composable
fun CpdailyScreen(onBack: () -> Unit, vm: AppViewModel = viewModel()) {
    val p = PtuTheme.palette
    val ctx = LocalContext.current
    val cvm: CpdailyViewModel = viewModel()
    val ui by cvm.ui.collectAsState()
    val cfg = ui.config

    // 解锁态来自激活码有效期的本地记录：有效期内默认解锁，可手动「退出完整模式」临时收回。
    var unlocked by rememberSaveable(vm.activationRecord?.code) {
        mutableStateOf(vm.cpdailyUnlocked)
    }
    var unlockDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (vm.activationRecord != null) vm.refreshActivation()
    }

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
            cvm.note("未授予通知权限，自动签到未开启；授权后再打开开关")
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("今日校园", onBack = onBack) {
            Box(
                Modifier.padding(end = 8.dp).clip(RoundedCornerShape(50))
                    .background(if (unlocked) p.greenSoft else p.accentSoft)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            ) {
                Text(
                    if (unlocked) "已解锁" else "提醒模式",
                    fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    color = if (unlocked) p.green else p.accent,
                )
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().imePadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "intro") {
                Text(
                    if (unlocked) {
                        "完整模块：先登录（短信验证码或统一身份认证），随后才会发现当天任务；" +
                            "自动签到默认关闭，打开开关后才会在时段内轮询、取围栏坐标、上传照片并提交。所有步骤都会写进下方「记录」——包括失败、会话失效与漏签。"
                    } else {
                        "莆田学院 · 查寝提醒。查寝一般在 22:00 后发布，在窗口内主动提醒你，其余时间不看、不发请求。"
                    },
                    fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
                )
            }

            if (unlocked) {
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
            } else {
                item(key = "reminder") { CpdailyReminderCard(ui, onRemind = { cvm.remindSignWindow() }) }
                item(key = "lock") {
                    CpdailyLockCard(
                        status = activationStatusText(vm.activationRecord),
                        expired = vm.activationRecord != null && !vm.cpdailyUnlocked,
                        onUnlock = { unlockDialog = true },
                    )
                }
            }

            item(key = "tasks-title") { SectionLabel("今日查寝任务") }
            val tasks = ui.tasks
            if (tasks.isEmpty()) {
                item(key = "tasks-empty") { EmptyTasksCard(ui.config.cookie.isBlank(), locked = !unlocked) }
            } else {
                items(tasks, key = { it.wid + '|' + it.signWid }) { t ->
                    TaskRowCard(
                        t,
                        busy = ui.busy || ui.loginBusy || ui.smsBusy,
                        // 未解锁只能看不能签：签到按钮仅在解锁后出现。
                        onSign = if (unlocked) ({ cvm.signNow(t.wid) }) else null,
                    )
                }
            }

            if (unlocked) {
                item(key = "photos") { PhotoPoolCard(ui, cvm, onPick = { pickPhoto.launch(arrayOf("image/*")) }) }
                item(key = "history") { HistoryCard(ui, onRefresh = { cvm.refreshTasks() }) }
                item(key = "relock") {
                    OutlinedButton(
                        onClick = { unlocked = false; cvm.note("已退出完整模式（激活码仍然有效，重新输码即可恢复）") },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("退出完整模式", fontSize = 13.sp) }
                }
            }

            item(key = "footer") {
                Text(
                    "PTU · 今日校园模块 · 提醒模式 / 完整模式",
                    fontSize = 10.5.sp, color = p.textDim, modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (unlockDialog) {
        CpdailyUnlockDialog(
            vm = vm,
            onDismiss = { unlockDialog = false },
            onUnlocked = {
                unlockDialog = false
                unlocked = true
                cvm.note("完整模式已启用")
            },
        )
    }
}

@Composable
private fun EmptyTasksCard(noLogin: Boolean, locked: Boolean) {
    val p = PtuTheme.palette
    PtuCard(Modifier.fillMaxWidth()) {
        Text(
            when {
                locked -> "今天还没有可显示的查寝任务。任务发布后这里会列出时长与围栏，签到需要在完整模式里操作。"
                noLogin -> "登录后点「刷新任务」查看当天查寝任务。"
                else -> "暂无待签任务。查寝通常在 22:00 后发布；开启后在时段内会自行发现。"
            },
            fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
        )
    }
}

// ---------------- 提醒模式 ----------------

/**
 * 提醒模式主卡：只回答「什么时候该去查寝」。
 *
 * 时段取自本机配置（不需要 Cookie、不发网络请求），跨午夜也按同一套规则算。
 * 窗口内显示「还剩多久结束」，窗口外显示「还有多久开始」。
 */
@Composable
private fun CpdailyReminderCard(ui: CpdailyUiState, onRemind: () -> Unit) {
    val p = PtuTheme.palette
    val windows = remember(ui.config.windowsText) { CpdailySchedule.effective(ui.config.windowsText) }
    // 30 秒一跳即可：这是分钟级提醒，秒级重组没有意义。
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(30_000L)
        }
    }
    val inWin = remember(windows, nowMs) { CpdailySchedule.inWindow(windows, nowMs) }
    val endAt = remember(windows, nowMs) { CpdailySchedule.currentWindowEnd(windows, nowMs) }
    val startAt = remember(windows, nowMs) { CpdailySchedule.nextWindowStart(windows, nowMs) }

    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(9.dp).clip(CircleShape).background(if (inWin) p.green else p.textDim)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                if (inWin) "现在在查寝时段内" else "现在不在查寝时段",
                fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.text,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "提醒时段 " + windows.joinToString("、") { it.text },
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.accent,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            when {
                inWin && endAt != null -> "本时段约 ${countdownLabel((endAt - nowMs).coerceAtLeast(0L))}后结束，别错过。"
                !inWin && startAt != null -> "距下一个时段开始约 ${countdownLabel((startAt - nowMs).coerceAtLeast(0L))}。"
                else -> "还没有配置提醒时段。"
            },
            fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onRemind, shape = RoundedCornerShape(12.dp)) {
            Text("给我一个签到提醒", fontSize = 13.sp)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "提醒只是一个本地通知，点开自己处理，不会替你提交任何东西。",
            fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
        )
    }
}

/** 提醒模式底部的锁：说明完整模式里有什么，点了要输激活码；已核实则显示有效期。 */
@Composable
private fun CpdailyLockCard(status: String, expired: Boolean, onUnlock: () -> Unit) {
    val p = PtuTheme.palette
    PtuCard(Modifier.fillMaxWidth()) {
        Text("更多功能", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.text)
        Spacer(Modifier.height(2.dp))
        Text(
            if (expired) {
                "激活码已到期，签到、自动调度与照片管理暂时锁定，重新输入即可恢复。"
            } else {
                "签到、自动调度与照片管理收在下面，需要活动发放的激活码。"
            },
            fontSize = 11.5.sp, color = p.textDim, lineHeight = 17.sp,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "激活码状态：$status",
            fontSize = 11.5.sp,
            color = if (expired) p.danger else p.textDim,
            lineHeight = 17.sp,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onUnlock, shape = RoundedCornerShape(12.dp)) {
            Text(if (expired) "重新输入激活码" else "输入激活码", fontSize = 13.sp)
        }
    }
}

/**
 * 激活码输入框：交给激活码服务器校验（[AppViewModel.submitActivationCode]），
 * 本地不存也不判断码是否正确；校验成功后带有效期落盘，下次打开仍在有效期内就直接解锁。
 */
@Composable
private fun CpdailyUnlockDialog(vm: AppViewModel, onDismiss: () -> Unit, onUnlocked: () -> Unit) {
    val p = PtuTheme.palette
    var input by remember { mutableStateOf("") }
    val busy = vm.activationBusy
    val submit = {
        if (!busy && input.isNotBlank()) vm.submitActivationCode(input)
    }
    // 只消费新产生的校验结果，重组不会反复触发；成功后关窗并解锁。
    var seenSeq by remember { mutableIntStateOf(vm.activationResultSeq) }
    LaunchedEffect(vm.activationResultSeq) {
        if (vm.activationResultSeq != seenSeq) {
            seenSeq = vm.activationResultSeq
            if (vm.activationResultActivated) {
                input = ""
                onUnlocked()
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("输入激活码") },
        text = {
            Column {
                OutlinedTextField(
                    value = input,
                    onValueChange = { raw ->
                        if (busy) return@OutlinedTextField
                        // 输入过程中不改写字符，16 位打齐（或整段粘贴）后才补齐横线，避免光标乱跳。
                        val compact = raw.uppercase().filter { it.isLetterOrDigit() }.removePrefix("PTU")
                        input = if (compact.length == 16) Activation.formatForDisplay(compact) else raw.uppercase()
                    },
                    singleLine = true,
                    enabled = !busy,
                    label = { Text("激活码") },
                    placeholder = { Text("PTU-XXXX-XXXX-XXXX-XXXX") },
                    isError = vm.activationMessage.isNotEmpty() && !vm.activationMessageOk,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    activationStatusText(vm.activationRecord),
                    fontSize = 12.sp,
                    color = p.textDim,
                    lineHeight = 17.sp,
                )
                if (vm.activationMessage.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        vm.activationMessage,
                        fontSize = 12.sp,
                        color = if (vm.activationMessageOk) p.green else p.danger,
                        lineHeight = 17.sp,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = submit, enabled = !busy && input.isNotBlank()) {
                Text(if (busy) "校验中…" else "激活")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") } },
    )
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
                    if (ui.running) "签到调度运行中" else "服务未运行",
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
                onClick = onRefresh, enabled = !ui.busy && !ui.loginBusy && !ui.smsBusy,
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
    var phone by remember(cfg.username) {
        mutableStateOf(if (CpdailySmsSession.isPhoneValid(cfg.username)) cfg.username else "")
    }
    var smsCode by remember { mutableStateOf("") }
    var showFallback by remember { mutableStateOf(false) }
    var username by remember(cfg.username) { mutableStateOf(cfg.username) }
    var password by remember(cfg.username, cfg.passwordEnc) { mutableStateOf(CpdailyManager.decryptPassword()) }
    var userId by remember(cfg.userId) { mutableStateOf(cfg.userId) }
    var captchaText by remember { mutableStateOf("") }
    var cookieInput by remember { mutableStateOf("") }
    LaunchedEffect(ui.captcha) { captchaText = "" }
    LaunchedEffect(cfg.cookie) { smsCode = ""; captchaText = "" }
    val authBusy = ui.loginBusy || ui.smsBusy
    val phoneOk = CpdailySmsSession.isPhoneValid(phone)
    val smsLeft = rememberCountdown(ui.smsCooldownUntil)

    PtuCard(Modifier.fillMaxWidth()) {
        Text("账号与登录", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.text)
        Spacer(Modifier.height(2.dp))
        Text("使用今日校园 App 的手机号 + 短信验证码登录。验证通过后自动保存登录态，下次启动无需重新登录。", fontSize = 11.5.sp, color = p.textDim, lineHeight = 17.sp)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = phone,
            onValueChange = { phone = it.filter(Char::isDigit).take(11) },
            label = { Text("手机号") },
            singleLine = true,
            enabled = !authBusy,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = smsCode,
                onValueChange = { smsCode = it.filter(Char::isDigit).take(8) },
                label = { Text("短信验证码") },
                singleLine = true,
                enabled = !authBusy,
                modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = { cvm.sendSmsCode(phone) },
                enabled = phoneOk && !authBusy && smsLeft <= 0L,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    when {
                        ui.smsBusy -> "发送中…"
                        smsLeft > 0L -> "${(smsLeft + 999L) / 1000L} 秒后重发"
                        else -> "获取验证码"
                    },
                    fontSize = 12.sp, maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { cvm.loginBySms(phone, smsCode) },
            enabled = phoneOk && smsCode.isNotBlank() && !authBusy,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
        ) { Text(if (ui.loginBusy) "验证中…" else "验证并登录", fontSize = 13.sp) }
        Spacer(Modifier.height(4.dp))
        Text("登录成功后自动保存 Cookie；无需输入统一身份认证密码。", fontSize = 10.5.sp, color = p.textDim, lineHeight = 15.sp)

        Spacer(Modifier.height(8.dp))
        TextButton(onClick = { showFallback = !showFallback }) {
            Text(if (showFallback) "收起备用登录方式" else "其他登录方式（图形验证码 / 手动 Cookie）", fontSize = 12.sp)
        }
        if (showFallback) {
            Spacer(Modifier.height(2.dp))
            Text("备用 · 学校统一身份认证（IAP）", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = p.text)
            Spacer(Modifier.height(5.dp))
            OutlinedTextField(
                value = username, onValueChange = { username = it }, label = { Text("学号 / 统一身份认证账号") },
                singleLine = true, enabled = !authBusy, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = password, onValueChange = { password = it }, label = { Text("统一身份认证密码") },
                singleLine = true, enabled = !authBusy, visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = userId, onValueChange = { userId = it }, label = { Text("学号 / userId（可选，设备指纹用）") },
                singleLine = true, enabled = !authBusy, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { cvm.login(username, password, captchaText) },
                    enabled = !authBusy,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                ) { Text(if (ui.loginBusy) "登录中…" else "保存并登录", fontSize = 13.sp) }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = { cvm.saveAccount(username, password, userId) },
                    enabled = !authBusy, shape = RoundedCornerShape(12.dp),
                ) { Text("仅保存账号", fontSize = 13.sp) }
            }
            val cap = ui.captcha
            Spacer(Modifier.height(10.dp))
            Text(
                if (cap == null) "图形验证码（点下方「获取验证码」；不需要时可直接点上方「保存并登录」）"
                else "图形验证码（点图片或「换一张」）",
                fontSize = 12.sp, color = p.textDim,
            )
            if (cap != null) {
                Spacer(Modifier.height(5.dp))
                val bmp = remember(cap) {
                    runCatching { BitmapFactory.decodeByteArray(cap.bytes, 0, cap.bytes.size)?.asImageBitmap() }.getOrNull()
                }
                if (bmp != null) {
                    Box(
                        Modifier.clip(RoundedCornerShape(10.dp)).border(1.dp, p.line, RoundedCornerShape(10.dp))
                            .clickable(enabled = !authBusy) { cvm.refreshCaptcha(username) },
                    ) { Image(bmp, contentDescription = "图形验证码，点击刷新", contentScale = ContentScale.Fit, modifier = Modifier.height(58.dp)) }
                } else {
                    Text("验证码图解码失败，请点「换一张」重取", fontSize = 11.sp, color = p.amber)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = captchaText, onValueChange = { captchaText = it },
                    label = { Text(if (cap == null) "图中字符（如需验证码）" else "图中字符") },
                    singleLine = true, enabled = !authBusy, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                )
                Spacer(Modifier.width(6.dp))
                TextButton(
                    onClick = { cvm.refreshCaptcha(username) },
                    enabled = !authBusy && username.isNotBlank(),
                ) {
                    Text(if (ui.loginBusy) "获取中…" else if (cap == null) "获取验证码" else "换一张", fontSize = 12.sp)
                }
            }
            Text("填完验证码后再点上面的「保存并登录」。验证码错误或过期时只自动换一次图，不会循环刷新。", fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp)
            Spacer(Modifier.height(12.dp))
            Text("或手动 Cookie", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = cookieInput, onValueChange = { cookieInput = it },
                label = { Text("MOD_AUTH_CAS=…（签到页请求头）") },
                minLines = 2, maxLines = 4, enabled = !authBusy, modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = { cvm.saveCookie(cookieInput); cookieInput = "" },
                    enabled = cookieInput.isNotBlank() && !authBusy, shape = RoundedCornerShape(12.dp),
                ) { Text("应用 Cookie", fontSize = 13.sp) }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { cvm.saveCookie("") }, enabled = !authBusy) { Text("清除 Cookie", fontSize = 12.sp, color = p.textDim) }
                Spacer(Modifier.weight(1f))
                Text(
                    if (cfg.cookie.isBlank()) "未保存" else "已保存 ${cfg.cookie.length} 字符",
                    fontSize = 11.sp, color = p.textDim,
                )
            }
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
                Text("签到调度", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.text)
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
/** [onSign] 传 null 表示当前未解锁：只读展示任务，不提供签到入口。 */
private fun TaskRowCard(t: CpdailyTaskRow, busy: Boolean, onSign: (() -> Unit)?) {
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
        if (t.signed != true && onSign != null) {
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
private fun HistoryCard(ui: CpdailyUiState, onRefresh: () -> Unit) {
    val p = PtuTheme.palette
    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("记录", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.text, modifier = Modifier.weight(1f))
            Text(
                "刷新任务",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = p.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !ui.busy) { onRefresh() }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        if (ui.history.isEmpty()) {
            Text("还没有记录。签到成功、失败、会话失效与漏签都会留痕。", fontSize = 12.sp, color = p.textDim)
        } else {
            // 每次提交/失败都会立即入列，这里始终是最新一次的结果在最上面。
            ui.history.take(20).forEachIndexed { idx, h ->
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
