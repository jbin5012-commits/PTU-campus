package com.ptu.campus.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.ui.graphics.Brush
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
import com.ptu.campus.ui.UI_STYLES
import com.ptu.campus.ui.uiStyleOf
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
    var pendingExportJson by remember { mutableStateOf("") }
    val createBackupDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val ok = runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(pendingExportJson.toByteArray(Charsets.UTF_8)) }
            }.isSuccess
            vm.note(if (ok) "备份已保存到文件" else "写入备份文件失败")
        }
    }
    val openBackupDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            when {
                text.isNullOrBlank() -> vm.note("备份文件为空或无法读取")
                vm.importBackup(text) -> vm.note("备份已从文件恢复")
                else -> vm.note("文件内容不是有效的备份 JSON，原数据未改动")
            }
        }
    }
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
            .padding(horizontal = 16.dp).padding(bottom = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("我的", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = p.text, modifier = Modifier.weight(1f))
            com.ptu.campus.ui.GlassIconButton(
                icon = Icons.Outlined.Notifications,
                contentDescription = "消息通知",
                onClick = { vm.loadAnnouncement(manual = true) },
                tint = p.text,
                size = 40.dp,
            )
            Spacer(Modifier.width(10.dp))
            com.ptu.campus.ui.GlassIconButton(
                icon = Icons.Outlined.QrCodeScanner,
                contentDescription = "扫一扫",
                onClick = { onOpen(Route.Nfc) },
                tint = p.text,
                size = 40.dp,
            )
        }

        // ---- 头像卡：大圆头像 + 昵称 + 实名徽章 + 小胶囊操作 + 状态副标题 ----
        com.ptu.campus.ui.GlassCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(16.dp, 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                com.ptu.campus.ui.UserAvatar(
                    name = data.nickname, avatarUri = data.avatarUri, size = 66.dp,
                    onClick = { pickAvatar() },
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(data.nickname, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = p.text, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                        if (id.loggedIn) {
                            Spacer(Modifier.width(6.dp))
                            Row(
                                Modifier.clip(RoundedCornerShape(50)).background(p.accentSoft.copy(alpha = 0.85f)).padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.Verified, contentDescription = null, tint = p.accent, modifier = Modifier.size(11.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("已实名", fontSize = 10.sp, color = p.accent, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "✎", fontSize = 12.sp, color = p.accent,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { nameDraft = data.nickname; editingName = true }.padding(4.dp),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MiniPill("更换头像") { pickAvatar() }
                        MiniPill("编辑头像") { pickAvatar() }
                        if (data.avatarUri.isNotBlank()) {
                            MiniPill("恢复默认", enabled = true) { vm.setAvatarUri(""); vm.note("已恢复默认头像") }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                if (id.loggedIn) "${id.name} · ${id.studentNo} · ${id.college}" else "未登录校园身份 · 点击右侧完成绑定",
                fontSize = 11.sp, color = if (id.loggedIn) p.textDim else p.amber, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onOpen(Route.Identity) }.padding(vertical = 2.dp),
            )
        }

        Spacer(Modifier.height(14.dp))
        SectionLabel("外观")
        StylePicker(data.uiStyle, vm::setUiStyle)
        Spacer(Modifier.height(10.dp))
        // 模式切换胶囊条：半透明玻璃底
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(p.chipBg.copy(alpha = if (p.dark) 0.55f else 0.55f)).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf("跟随系统", "浅色", "深色").forEachIndexed { index, label ->
                val on = when (theme) { "light" -> index == 1; "dark" -> index == 2; else -> index == 0 }
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(50))
                        .background(if (on) p.accent else Color.Transparent)
                        .clickable {
                            val mode = when (index) { 1 -> "light"; 2 -> "dark"; else -> "system" }
                            theme = mode
                            vm.setTheme(mode)
                        }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, fontSize = 12.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = if (on) p.onAccent else p.textDim)
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        SectionLabel("壁纸")
        // 内置壁纸按主题分组，每行 4 个：跟随皮肤 / 各主题壁纸 / 纯色 / 自定义。
        val autoColors = when (p.styleId) {
            "campus" -> listOf(Color(0xFFFFE1DE), Color(0xFFD33A45))
            "mochi" -> listOf(Color(0xFFFDF4E4), Color(0xFF5F8D63))
            "crane" -> listOf(Color(0xFFFBF2E6), Color(0xFFB3261E))
            else -> listOf(Color(0xFFD7E4FF), Color(0xFF3E7BFA))
        }
        val themeThumbColors = mapOf(
            "sky" to listOf(Color(0xFFD7E4FF), Color(0xFF6FA5FF)),
            "campus" to listOf(Color(0xFFFFE1DE), Color(0xFFE0505C)),
            "mochi" to listOf(Color(0xFFFDF4E4), Color(0xFF9CC49A)),
            "crane" to listOf(Color(0xFFFBF2E6), Color(0xFFE4675A)),
        )
        val cells: List<Pair<String, (@Composable () -> Unit)>> = buildList {
            add("auto" to {
                WallpaperThumb(
                    id = "auto", label = "跟随皮肤", selected = data.wallpaperUri.isBlank() && (data.wallpaperPreset == "auto" || data.wallpaperPreset == ""),
                    colors = autoColors, modifier = Modifier.fillMaxWidth(),
                ) { vm.setWallpaperUri(""); vm.setWallpaperPreset("auto"); vm.note("壁纸已跟随当前皮肤") }
            })
            UI_STYLES.forEach { style ->
                add(style.id to {
                    WallpaperThumb(
                        id = style.id, label = style.name, selected = data.wallpaperUri.isBlank() && data.wallpaperPreset == style.id,
                        colors = themeThumbColors[style.id] ?: autoColors, modifier = Modifier.fillMaxWidth(),
                    ) { vm.setWallpaperUri(""); vm.setWallpaperPreset(style.id); vm.note("壁纸已切换为${style.name}") }
                })
            }
            add("plain" to {
                WallpaperThumb(
                    id = "plain", label = "纯色", selected = data.wallpaperUri.isBlank() && data.wallpaperPreset == "plain",
                    colors = listOf(p.bg, p.accent.copy(alpha = 0.35f)), modifier = Modifier.fillMaxWidth(),
                ) { vm.setWallpaperUri(""); vm.setWallpaperPreset("plain"); vm.note("壁纸已切换为纯色") }
            })
            add("custom" to {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Box(
                        Modifier.size(54.dp).clip(androidx.compose.foundation.shape.CircleShape)
                            .background(Brush.linearGradient(listOf(p.chipBg.copy(alpha = 0.90f), p.accentSoft.copy(alpha = 0.85f))))
                            .border(1.dp, Color.White.copy(alpha = 0.70f), androidx.compose.foundation.shape.CircleShape)
                            .clickable { pickWallpaper() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = "从相册选壁纸", tint = if (data.wallpaperUri.isNotBlank()) p.accent else p.textDim, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("自定义", fontSize = 10.sp, color = if (data.wallpaperUri.isNotBlank()) p.accent else p.textDim, fontWeight = if (data.wallpaperUri.isNotBlank()) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                }
            })
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            cells.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    row.forEach { (_, content) -> Box(Modifier.weight(1f)) { content() } }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            when {
                data.wallpaperUri.isNotBlank() -> "当前使用自定义图片 · 点右侧 + 更换，点「跟随皮肤」恢复内置"
                else -> "当前壁纸：跟随皮肤（${uiStyleOf(p.styleId).name}）· 点 + 从相册选自定义图片"
            },
            fontSize = 11.sp, color = p.textDim,
        )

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
        PtuCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), onClick = { vm.checkUpdate(manual = true) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.SystemUpdateAlt, contentDescription = null, tint = p.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("检查更新", fontSize = 14.sp, color = p.text)
                    if (vm.remoteCheckStatus.isNotBlank()) {
                        Text(vm.remoteCheckStatus, fontSize = 11.sp, color = p.textDim)
                    }
                }
                if (vm.remoteChecking) Text("检查中…", fontSize = 11.sp, color = p.textDim)
                else Text("›", fontSize = 18.sp, color = p.textDim)
            }
        }
        PtuCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), onClick = { onOpen(Route.Agreement) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Description, contentDescription = null, tint = p.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("用户协议", fontSize = 14.sp, color = p.text, modifier = Modifier.weight(1f))
                Text("›", fontSize = 18.sp, color = p.textDim)
            }
        }
        PtuCard(Modifier.fillMaxWidth().padding(vertical = 4.dp), onClick = { onOpen(Route.Privacy) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = p.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("隐私政策", fontSize = 14.sp, color = p.text, modifier = Modifier.weight(1f))
                Text("›", fontSize = 18.sp, color = p.textDim)
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionLabel("提醒提前量")
        ReminderLeadCard(vm)

        Spacer(Modifier.height(12.dp))
        SectionLabel("数据管理")
        PtuCard(Modifier.fillMaxWidth()) {
            Text(
                "所有数据只保存在本机。换机或重装前可导出 JSON 备份文件（也可复制到剪贴板），在新设备上选择该文件恢复即可还原。",
                fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        pendingExportJson = vm.exportBackup()
                        val name = "ptu-campus-backup-" + java.text.SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date()) + ".json"
                        runCatching { createBackupDoc.launch(name) }.onFailure { vm.note("无法打开文件保存器：${it.message ?: "未知错误"}") }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                ) { Text("导出到文件", fontSize = 13.sp) }
                OutlinedButton(
                    onClick = {
                        runCatching { openBackupDoc.launch(arrayOf("*/*")) }.onFailure { vm.note("无法打开文件选择器：${it.message ?: "未知错误"}") }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                ) { Text("从文件恢复", fontSize = 13.sp) }
            }
            Spacer(Modifier.height(6.dp))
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
                ) { Text("复制到剪贴板", fontSize = 13.sp) }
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

        Spacer(Modifier.height(12.dp))
        SectionLabel("崩溃日志")
        CrashLogCard(vm)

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

/** 壁纸缩略图：圆形渐变圆片 + 下方名称，选中态主题色描边 + 对勾。 */
@Composable
private fun WallpaperThumb(id: String, label: String, selected: Boolean, colors: List<Color>, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = PtuTheme.palette
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Box(
            Modifier.size(54.dp).clip(androidx.compose.foundation.shape.CircleShape)
                .background(Brush.linearGradient(colors))
                .border(if (selected) 2.dp else 1.dp, if (selected) p.accent else Color.White.copy(alpha = 0.70f), androidx.compose.foundation.shape.CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(Modifier.size(18.dp).clip(androidx.compose.foundation.shape.CircleShape).background(p.accent), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Check, contentDescription = "已选中", tint = Color.White, modifier = Modifier.size(12.dp))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 10.sp, color = if (selected) p.accent else p.textDim, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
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
 * 作业 / 考试提醒提前量：分钟数档位选择，0 表示关闭，保存后立即重排本地闹钟。
 */
@Composable
private fun ReminderLeadCard(vm: AppViewModel) {
    val p = PtuTheme.palette
    val data = vm.data
    val options = listOf(
        Pair("关闭", 0), Pair("15分钟", 15), Pair("30分钟", 30), Pair("1小时", 60), Pair("2小时", 120),
        Pair("1天", 1440), Pair("2天", 2880),
    )

    PtuCard(Modifier.fillMaxWidth()) {
        Text("作业与考试提醒提前量", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text)
        Spacer(Modifier.height(4.dp))
        Text("默认提前 1 小时提醒；可改为任意档位或关闭，改后立即生效。", fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp)
        Spacer(Modifier.height(10.dp))

        Text("作业提醒", fontSize = 12.sp, color = p.textDim)
        Spacer(Modifier.height(4.dp))
        LeadChips(data.assignmentLeadMinutes, options) { vm.setAssignmentLead(it) }
        Spacer(Modifier.height(12.dp))
        Text("考试提醒", fontSize = 12.sp, color = p.textDim)
        Spacer(Modifier.height(4.dp))
        LeadChips(data.examLeadMinutes, options) { vm.setExamLead(it) }
    }
}

@Composable
private fun LeadChips(current: Int, options: List<Pair<String, Int>>, onPick: (Int) -> Unit) {
    val p = PtuTheme.palette
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (label, minutes) ->
            val on = current == minutes
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .background(if (on) p.accent else p.surfaceAlt)
                    .clickable { onPick(minutes) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label, fontSize = 11.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (on) p.onAccent else p.text,
                )
            }
        }
    }
}

/** 崩溃日志：查看本地未捕获异常与非致命错误记录，可复制或清空。 */
@Composable
private fun CrashLogCard(vm: AppViewModel) {
    val p = PtuTheme.palette
    var showLog by remember { mutableStateOf(false) }
    val count = vm.crashLogCount()

    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("崩溃日志", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Text(
                    if (count > 0) "本机已记录 $count 份崩溃日志，出问题时可复制反馈" else "暂无崩溃记录；应用异常退出会自动记录在案",
                    fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
                )
            }
            Spacer(Modifier.width(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { showLog = true }, shape = RoundedCornerShape(10.dp)) { Text("查看", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = {
                        val n = vm.clearCrashLogs()
                        vm.note(if (n > 0) "已清空 $n 份崩溃日志" else "没有可清空的崩溃日志")
                    },
                    shape = RoundedCornerShape(10.dp), enabled = count > 0,
                ) { Text("清空", fontSize = 12.sp) }
            }
        }
    }

    if (showLog) {
        val text = vm.crashLogText().ifBlank { "（无日志内容）" }
        val dlgCtx = LocalContext.current
        AlertDialog(
            onDismissRequest = { showLog = false },
            containerColor = p.surface,
            title = { Text("崩溃日志", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.text) },
            text = {
                Text(text, fontSize = 11.sp, color = p.textDim, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, modifier = Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton(onClick = {
                    val cm = dlgCtx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("ptu-crash-log", text))
                    vm.note("崩溃日志已复制到剪贴板")
                }) { Text("复制", color = p.accent) }
            },
            dismissButton = { TextButton(onClick = { showLog = false }) { Text("关闭", color = p.textDim) } },
        )
    }
}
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

    // RealtimeState 的字段是 SnapshotState，服务写入即触发重组，无需 2 秒轮询定时器。
    // 保留 tick 仅用于手动刷新按钮强制重读 prefs。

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
