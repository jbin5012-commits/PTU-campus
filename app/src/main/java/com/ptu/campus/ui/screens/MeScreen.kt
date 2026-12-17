package com.ptu.campus.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.BuildConfig
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.Segmented
import com.ptu.campus.sync.SyncScheduler
import com.ptu.campus.sync.SyncState
import com.ptu.campus.sync.RealtimeState
import com.ptu.campus.sync.RealtimeSync
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MeScreen(vm: AppViewModel, onOpen: (Route) -> Unit) {
    val p = PtuTheme.palette
    val data = vm.data
    val id = data.identity
    var theme by remember(data.themeMode) { mutableStateOf(data.themeMode) }
    var campus by remember(data.campus) { mutableStateOf(data.campus) }
    var showReset by remember { mutableStateOf(false) }
    var editingName by remember { mutableStateOf(false) }
    var nameDraft by remember(data.nickname) { mutableStateOf(data.nickname) }
    val ctx = LocalContext.current
    val effective = com.ptu.campus.ui.effectiveWallpaperStyle(data)
    val pickAvatar = com.ptu.campus.ui.rememberImagePicker { uri ->
        vm.setAvatarUri(uri)
        vm.note("头像已更新")
    }
    val pickWallpaper = com.ptu.campus.ui.rememberImagePicker { uri ->
        vm.setWallpaperUri(uri)
        vm.note("壁纸已更新为自定义图片")
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()
            .padding(horizontal = 16.dp).padding(bottom = 110.dp),
    ) {
        Spacer(Modifier.height(14.dp))
        Text("我的", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = p.text)

        Spacer(Modifier.height(14.dp))
        PtuCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                com.ptu.campus.ui.UserAvatar(
                    name = data.nickname, avatarUri = data.avatarUri, size = 64.dp,
                    onClick = { pickAvatar() },
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(data.nickname, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = p.text, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "✎ 改名", fontSize = 11.sp, color = p.accent,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { nameDraft = data.nickname; editingName = true }.padding(4.dp),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MiniPill("更换头像") { pickAvatar() }
                        MiniPill("清除头像", enabled = data.avatarUri.isNotBlank()) { vm.setAvatarUri(""); vm.note("已恢复默认头像") }
                    }
                    Spacer(Modifier.height(4.dp))
                    if (id.loggedIn) {
                        Text("身份：${id.name} · ${id.studentNo} · ${id.college}", fontSize = 11.sp, color = p.textDim, maxLines = 1)
                    } else {
                        Text("校园身份未登录 · 点头像下方更换头像", fontSize = 11.sp, color = p.amber)
                    }
                }
                Text("›", fontSize = 18.sp, color = p.textDim, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onOpen(Route.Identity) }.padding(6.dp))
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionLabel("个性化外观 · 五套皮肤任选")
        PtuCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                com.ptu.campus.ui.UI_STYLES.forEach { st ->
                    val sel = data.uiStyle == st.id
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                            .background(if (sel) p.accentSoft else Color.Transparent)
                            .then(if (sel) Modifier.background(p.accentSoft) else Modifier)
                            .clickable {
                                vm.setUiStyle(st.id)
                                vm.note("已切换皮肤：${st.name}")
                            }
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(40.dp).clip(RoundedCornerShape(50))
                                .background(androidx.compose.ui.graphics.Brush.linearGradient(st.swatch)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (sel) Text("✓", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(st.name, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal, color = if (sel) p.accent else p.text, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            val cur = com.ptu.campus.ui.uiStyleOf(data.uiStyle)
            Text("当前：${cur.name} — ${cur.tagline}", fontSize = 11.sp, color = p.textDim)
            Spacer(Modifier.height(10.dp))
            Segmented(
                options = listOf("跟随系统", "浅色", "深色"),
                selected = when (theme) { "light" -> 1; "dark" -> 2; else -> 0 },
                onSelect = {
                    val mode = when (it) { 1 -> "light"; 2 -> "dark"; else -> "system" }
                    theme = mode
                    vm.setTheme(mode)
                },
            )
            Spacer(Modifier.height(8.dp))
            Text("皮肤决定整套配色与卡片质感；深浅模式决定明暗，两套可自由组合。", fontSize = 11.sp, color = p.textDim)
        }

        Spacer(Modifier.height(12.dp))
        SectionLabel("壁纸")
        PtuCard(Modifier.fillMaxWidth()) {
            Text("内置壁纸", fontSize = 12.sp, color = p.textDim)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val presets = listOf("auto" to "跟随皮肤", "plain" to "纯色") +
                    com.ptu.campus.ui.UI_STYLES.map { it.id to it.name }
                val effective = com.ptu.campus.ui.effectiveWallpaperStyle(data)
                presets.forEach { (pid, label) ->
                    val sel = data.wallpaperUri.isBlank() && (if (pid == "auto") data.wallpaperPreset == "auto" || data.wallpaperPreset.isBlank() else data.wallpaperPreset == pid)
                    val st = com.ptu.campus.ui.UI_STYLES.firstOrNull { it.id == if (pid == "auto") data.uiStyle else pid }
                    Box(
                        Modifier.clip(RoundedCornerShape(12.dp))
                            .background(if (sel) p.accent else p.surfaceAlt)
                            .clickable { vm.setWallpaperUri(""); vm.setWallpaperPreset(pid); vm.note("壁纸：$label") }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (st != null) {
                                Box(Modifier.size(14.dp).clip(RoundedCornerShape(50)).background(androidx.compose.ui.graphics.Brush.linearGradient(st.swatch)))
                                Spacer(Modifier.width(5.dp))
                            }
                            Text(label, fontSize = 12.sp, color = if (sel) p.onAccent else p.text, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { pickWallpaper() },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                ) { Text(if (data.wallpaperUri.isBlank()) "从相册选壁纸" else "更换自定义壁纸", fontSize = 13.sp) }
                OutlinedButton(
                    onClick = { vm.setWallpaperUri(""); vm.setWallpaperPreset("auto"); vm.note("已恢复跟随皮肤的内置壁纸") },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    enabled = data.wallpaperUri.isNotBlank() || data.wallpaperPreset != "auto",
                ) { Text("恢复内置", fontSize = 13.sp) }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                when {
                    data.wallpaperUri.isNotBlank() -> "当前：自定义壁纸（相册图片，已申请持久读取权限）"
                    effective == "plain" -> "当前：纯色背景（跟随皮肤配色）"
                    else -> "当前：内置壁纸「${com.ptu.campus.ui.uiStyleOf(effective).name}」"
                },
                fontSize = 11.sp, color = p.textDim,
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionLabel("校区")
        PtuCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("紫霄校区", "学园校区").forEach { c ->
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                            .background(if (campus == c) p.accent else p.surfaceAlt)
                            .clickable { campus = c; vm.setCampus(c) }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(c, fontSize = 13.sp, fontWeight = if (campus == c) FontWeight.SemiBold else FontWeight.Normal, color = if (campus == c) p.onAccent else p.text)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("当前校区：${data.campus}（影响空闲教室默认校区）", fontSize = 11.sp, color = p.textDim)
        }

        Spacer(Modifier.height(12.dp))
        SectionLabel("数据概览")
        PtuCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat("课程", data.courses.size)
                Stat("考试", data.exams.size)
                Stat("作业", data.assignments.size)
                Stat("包裹", data.parcels.size)
                Stat("水单", data.hotWater.bills.size)
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionLabel("自动同步")
        AutoSyncCard(vm)

        Spacer(Modifier.height(12.dp))
        SectionLabel("更多")
        PtuCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), onClick = { onOpen(Route.Jw) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.School, contentDescription = null, tint = Color(0xFFDC2626), modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    if (data.jwLoggedIn) "正方教务 · 已登录" + (if (data.jwStudentName.isNotBlank()) "（${data.jwStudentName}）" else "") else "正方教务（智慧莆院登录 · 课表 / 考试 / 空教室）",
                    fontSize = 14.sp, color = p.text, modifier = Modifier.weight(1f),
                )
                Text("›", fontSize = 18.sp, color = p.textDim)
            }
        }
        PtuCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), onClick = { onOpen(Route.Chaoxing) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.School, contentDescription = null, tint = p.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    if (data.chaoxingLoggedIn) "学习通账号 · 已登录" else "学习通账号（作业 / 考试同步）",
                    fontSize = 14.sp, color = p.text, modifier = Modifier.weight(1f),
                )
                Text("›", fontSize = 18.sp, color = p.textDim)
            }
        }
        PtuCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), onClick = { onOpen(Route.Widgets) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Widgets, contentDescription = null, tint = p.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("桌面小组件（6 款）", fontSize = 14.sp, color = p.text, modifier = Modifier.weight(1f))
                Text("›", fontSize = 18.sp, color = p.textDim)
            }
        }
        PtuCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), onClick = { onOpen(Route.About) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Info, contentDescription = null, tint = p.textDim, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("关于 PTU", fontSize = 14.sp, color = p.text, modifier = Modifier.weight(1f))
                Text("›", fontSize = 18.sp, color = p.textDim)
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionLabel("数据管理")
        PtuCard(Modifier.fillMaxWidth()) {
            Text(
                "所有数据只保存在本机。换机或重装前可导出 JSON 备份，复制到新设备的剪贴板后点「从剪贴板恢复」即可还原。",
                fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val json = vm.exportBackup()
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("ptu-campus-backup", json))
                        vm.note("备份 JSON 已复制到剪贴板（${json.length} 字符）")
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                ) { Text("导出备份", fontSize = 13.sp) }
                OutlinedButton(
                    onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val text = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim().orEmpty()
                        when {
                            text.isEmpty() -> vm.note("剪贴板为空，先把备份 JSON 复制到剪贴板")
                            vm.importBackup(text) -> vm.note("备份已恢复")
                            else -> vm.note("剪贴板内容不是有效的备份 JSON，原数据未改动")
                        }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                ) { Text("从剪贴板恢复", fontSize = 13.sp) }
            }
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = { showReset = true }) { Text("清空全部本地数据…", color = p.danger, fontSize = 13.sp) }
        }

        Spacer(Modifier.height(14.dp))
        Text("PTU · 原生 Android · v${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）", fontSize = 11.sp, color = p.textDim)
    }

    if (showReset) {
        AlertDialog(
            onDismissRequest = { showReset = false },
            containerColor = p.surface,
            title = { Text("清空全部本地数据？", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = p.text) },
            text = { Text("将删除本机保存的课程、考试、作业、包裹、身份码、校园网配置与登录状态，且不可恢复。建议先「导出备份」。", fontSize = 13.sp, color = p.textDim, lineHeight = 19.sp) },
            confirmButton = {
                TextButton(onClick = {
                    vm.resetAll()
                    showReset = false
                    vm.note("已清空全部本地数据")
                }) { Text("清空", color = p.danger) }
            },
            dismissButton = { TextButton(onClick = { showReset = false }) { Text("取消", color = p.textDim) } },
        )
    }

    if (editingName) {
        AlertDialog(
            onDismissRequest = { editingName = false },
            containerColor = p.surface,
            title = { Text("修改昵称", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = p.text) },
            text = {
                Column {
                    Text("首页问候与「我的」页会立即显示新昵称（最多 20 字）。", fontSize = 12.sp, color = p.textDim)
                    Spacer(Modifier.height(10.dp))
                    androidx.compose.material3.OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { if (it.length <= 20) nameDraft = it },
                        singleLine = true,
                        placeholder = { Text("例如：PTUer", fontSize = 14.sp) },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.setNickname(nameDraft)
                    editingName = false
                    vm.note("昵称已改为「${vm.data.nickname}」")
                }) { Text("保存", color = p.accent) }
            },
            dismissButton = { TextButton(onClick = { editingName = false }) { Text("取消", color = p.textDim) } },
        )
    }
}

@Composable
private fun MiniPill(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val p = PtuTheme.palette
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(p.accentSoft)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, fontSize = 11.sp, color = if (enabled) p.accent else p.textDim.copy(alpha = 0.5f), fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Stat(label: String, count: Int) {
    val p = PtuTheme.palette
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$count", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = p.text)
        Text(label, fontSize = 11.sp, color = p.textDim)
    }
}

/** 自动同步开关、间隔、上次结果、立即同步。状态用 tick 触发重组，从 prefs 重新读。 */
@Composable
private fun AutoSyncCard(vm: AppViewModel) {
    val p = PtuTheme.palette
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    val stamp = vm.syncStamp
    val key = tick to stamp
    var enabled by remember(key) { mutableStateOf(SyncScheduler.isEnabled(ctx)) }
    var interval by remember(key) { mutableStateOf(SyncScheduler.intervalHours(ctx)) }
    val lastRun = remember(key) { SyncState.lastRun(ctx) }
    val lastSummary = remember(key) { SyncState.lastSummary(ctx) }

    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("后台自动同步", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Text("学习通作业/考试、正方课表/考试、完美校园水电；仅在有网且电量不低时运行，重启后保持。", fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp)
            }
            Spacer(Modifier.width(8.dp))
            androidx.compose.material3.Switch(
                checked = enabled,
                onCheckedChange = { on ->
                    enabled = on
                    vm.setAutoSyncEnabled(on)
                    tick++
                },
            )
        }
        Spacer(Modifier.height(8.dp))
        Text("同步间隔", fontSize = 12.sp, color = p.textDim)
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(1, 2, 4, 6, 12).forEach { h ->
                val on = interval == h
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                        .background(if (on) p.accent else p.surfaceAlt)
                        .clickable { interval = h; vm.setAutoSyncInterval(h); tick++ }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${h}h", fontSize = 12.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = if (on) p.onAccent else p.text)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (lastRun > 0L) "上次同步：" + SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(lastRun)) + " · " + lastSummary.ifBlank { "—" }
            else "尚未自动同步过；登录账号后会按间隔在后台刷新。",
            fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { vm.backgroundSyncNow(); tick++ },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                modifier = Modifier.weight(1f),
            ) { Text("立即同步全部", fontSize = 13.sp) }
            OutlinedButton(
                onClick = { tick++ },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f),
            ) { Text("刷新状态", fontSize = 13.sp) }
        }
    }

    Spacer(Modifier.height(10.dp))
    RealtimeSyncCard(vm)
}

/**
 * 实时同步：前台服务按源错峰轮询（学习通每 base 秒、教务 2×base、完美校园 max(5×base,300) 秒、快递 2×base），
 * 数据一落盘就回调 ViewModel 重载，界面无需手动刷新；关掉后回到上面的 JobScheduler 定时同步。
 */
@Composable
private fun RealtimeSyncCard(vm: AppViewModel) {
    val p = PtuTheme.palette
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    val key = tick to vm.syncStamp
    var on by remember(key) { mutableStateOf(RealtimeSync.isEnabled(ctx)) }
    var baseSec by remember(key) { mutableStateOf(RealtimeSync.intervalSec(ctx)) }
    val running = RealtimeState.running
    val lastTick = RealtimeState.lastTickAt
    val lastText = RealtimeState.lastText
    val rounds = RealtimeState.roundCount
    val durations = RealtimeState.lastDurations
    val cad = RealtimeSync.cadence(ctx)

    // 前台服务状态变化时自动重组（轮询状态本身不是 SnapshotState，用轻量定时器拉一下）
    androidx.compose.runtime.LaunchedEffect(on) {
        while (on) {
            kotlinx.coroutines.delay(2000)
            tick++
        }
    }

    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("实时同步（前台常驻）", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Text(
                    "开启后前台服务按源错峰轮询：学习通作业/考试、正方课表/考试、完美校园水电、快递轨迹；数据一落盘界面自动刷新。关掉则回退为上面的后台定时同步。",
                    fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
                )
            }
            Spacer(Modifier.width(8.dp))
            androidx.compose.material3.Switch(
                checked = on,
                onCheckedChange = { v ->
                    on = v
                    vm.setRealtimeSyncEnabled(v)
                    tick++
                },
            )
        }
        Spacer(Modifier.height(8.dp))
        Text("学习通 / 快递轮询间隔（秒）", fontSize = 12.sp, color = p.textDim)
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(30, 60, 120, 300).forEach { s ->
                val sel = baseSec == s
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                        .background(if (sel) p.accent else p.surfaceAlt)
                        .clickable { baseSec = s; vm.setRealtimeIntervalSec(s); tick++ }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${s}s", fontSize = 12.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) p.onAccent else p.text)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "当前节奏：学习通 ${cad.cxSec}s · 教务 ${cad.jwSec}s · 快递 ${cad.parcelSec}s · 完美校园 ${cad.wxSec}s",
            fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (on) "服务状态：" + (if (running) "运行中 · 已轮询 $rounds 轮" else "启动中…") +
                (if (lastTick > 0L) " · 最近 " + SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date(lastTick)) else "") +
                (if (lastText.isNotBlank()) "\n$lastText" else "")
            else "服务未开启（仅后台定时同步）",
            fontSize = 11.sp, color = if (on && running) p.green else p.textDim, lineHeight = 16.sp,
        )
        if (durations.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                durations.entries.joinToString(" · ") { (src, ms) -> "$src ${ms}ms" },
                fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
            )
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { tick++ }, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Text("刷新实时同步状态", fontSize = 13.sp)
        }
    }
}
