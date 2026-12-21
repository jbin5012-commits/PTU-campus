package com.ptu.campus.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FontDownload
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.BuildConfig
import com.ptu.campus.data.Backup
import com.ptu.campus.reminder.ChangeAlerts
import com.ptu.campus.reminder.ChangeKind
import com.ptu.campus.sync.RealtimeState
import com.ptu.campus.sync.RealtimeSync
import com.ptu.campus.sync.SyncScheduler
import com.ptu.campus.sync.SyncState
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.ActivationCard
import com.ptu.campus.ui.FontCatalog
import com.ptu.campus.ui.GlassDivider
import com.ptu.campus.ui.GlassIconButton
import com.ptu.campus.ui.PageHeader
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuDialog
import com.ptu.campus.ui.PtuExpandableCard
import com.ptu.campus.ui.PtuListRow
import com.ptu.campus.ui.PtuStatusBadge
import com.ptu.campus.ui.PtuSwitch
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.UI_STYLES
import com.ptu.campus.ui.UserAvatar
import com.ptu.campus.ui.rememberImagePicker
import com.ptu.campus.ui.uiStyleOf
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class LogoutTarget(val label: String, val desc: String) {
    JW("正方教务", "将清除本机保存的教务登录态与同步的课表/考试记录。"),
    CHAOXING("学习通", "将清除本机保存的学习通登录态与自动同步的作业记录。"),
    WANXIAO("完美校园", "将清除本机保存的完美校园水电授权与缓存数据。"),
    KD100("快递100", "将退出快递100 账号（已保存的本地包裹列表保留）。"),
}

private enum class SyncUiPhase { LOADING, SUCCESS, FAILED, IDLE }

private val SYNC_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private val CLOCK_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
private val BACKUP_FILE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")

private val SYNC_HOUR_OPTIONS = listOf(1, 2, 4, 6, 12)
private val REALTIME_SEC_OPTIONS = listOf(30, 60, 120, 300)
private val REMINDER_LEAD_OPTIONS = listOf(
    "关闭" to 0,
    "15分钟" to 15,
    "30分钟" to 30,
    "1小时" to 60,
    "2小时" to 120,
    "1天" to 1440,
    "2天" to 2880,
)
private val THEME_THUMB_COLORS = mapOf(
    "sky" to listOf(Color(0xFFD7E4FF), Color(0xFF6FA5FF)),
    "campus" to listOf(Color(0xFFFFE1DE), Color(0xFFE0505C)),
    "mochi" to listOf(Color(0xFFFDF4E4), Color(0xFF9CC49A)),
    "crane" to listOf(Color(0xFFFBF2E6), Color(0xFFE4675A)),
)

private fun formatEpoch(ms: Long, fmt: DateTimeFormatter): String =
    if (ms <= 0L) "" else Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(fmt)

@Composable
fun MeScreen(vm: AppViewModel, onOpen: (Route) -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val data = vm.data
    val id = data.identity
    val ctx = LocalContext.current

    var theme by remember(data.themeMode) { mutableStateOf(data.themeMode) }
    var campus by remember(data.campus) { mutableStateOf(data.campus) }
    var showReset by remember { mutableStateOf(false) }
    var showClearGrades by remember { mutableStateOf(false) }
    var logoutTarget by remember { mutableStateOf<LogoutTarget?>(null) }
    var editingName by remember { mutableStateOf(false) }
    var nameDraft by remember(data.nickname) { mutableStateOf(data.nickname) }
    var pendingExportJson by remember { mutableStateOf("") }
    var accountTick by remember { mutableIntStateOf(0) }
    var crashTick by remember { mutableIntStateOf(0) }
    var showCrashLog by remember { mutableStateOf(false) }

    var realtimeExpanded by rememberSaveable { mutableStateOf(false) }
    var changeAlertExpanded by rememberSaveable { mutableStateOf(false) }
    var wallpaperExpanded by rememberSaveable { mutableStateOf(false) }
    var campusReminderExpanded by rememberSaveable { mutableStateOf(false) }
    var dataStorageExpanded by rememberSaveable { mutableStateOf(false) }
    // 恢复备份前先确认：备份会整体替换课表/成绩/外观设置，且不含登录态。
    var pendingRestoreText by remember { mutableStateOf<String?>(null) }

    val kdLoggedIn = remember(vm.syncStamp, accountTick) { vm.kdLoggedIn() }
    val crashCount = remember(crashTick) { vm.crashLogCount() }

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
            if (text.isNullOrBlank()) vm.note("备份文件为空或无法读取") else pendingRestoreText = text
        }
    }
    val pickAvatar = rememberImagePicker { uri ->
        vm.setAvatarUri(uri)
        vm.note("头像已更新")
    }
    val pickWallpaper = rememberImagePicker { uri ->
        vm.setWallpaperUri(uri)
        vm.note("壁纸已更新为自定义图片")
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(bottom = t.spacing.xl),
        verticalArrangement = Arrangement.spacedBy(t.spacing.md),
    ) {
        item(key = "me_header") {
            PageHeader(
                title = "我的",
                eyebrow = "PROFILE & SETTINGS",
                subtitle = "账号状态、数据同步、成绩与个性化设置",
                actions = {
                    GlassIconButton(
                        icon = Icons.Outlined.Notifications,
                        contentDescription = "校园公告",
                        onClick = { vm.loadAnnouncement(manual = true) },
                        tint = p.text,
                    )
                    GlassIconButton(
                        icon = Icons.Outlined.QrCodeScanner,
                        contentDescription = "NFC 读卡",
                        onClick = { onOpen(Route.Nfc) },
                        tint = p.text,
                    )
                },
            )
        }

        // ---- 分组 1：账号状态 ----
        item(key = "me_account") {
            Column(
                modifier = Modifier.padding(horizontal = t.spacing.page),
                verticalArrangement = Arrangement.spacedBy(t.spacing.sm),
            ) {
                SectionLabel("账号状态")
                ProfileCard(
                    nickname = data.nickname,
                    avatarUri = data.avatarUri,
                    loggedIn = id.loggedIn,
                    identityLine = if (id.loggedIn) "${id.name} · ${id.studentNo} · ${id.college}" else "未绑定校园身份 · 轻触前往绑定",
                    onPickAvatar = pickAvatar,
                    onResetAvatar = {
                        vm.setAvatarUri("")
                        vm.note("已恢复默认头像")
                    },
                    onEditName = {
                        nameDraft = data.nickname
                        editingName = true
                    },
                    onOpenIdentity = { onOpen(Route.Identity) },
                )
                LinkedAccountsCard(
                    jwLoggedIn = data.jwLoggedIn,
                    jwName = data.jwStudentName,
                    cxLoggedIn = data.chaoxingLoggedIn,
                    wanxiaoLoggedIn = data.wanxiaoLoggedIn,
                    wanxiaoAccount = data.wanxiaoAccount,
                    kdLoggedIn = kdLoggedIn,
                    onOpen = onOpen,
                    onRequestLogout = { logoutTarget = it },
                )
            }
        }

        // ---- 分组 2：学习与成绩 ----
        item(key = "me_study_grades") {
            Column(
                modifier = Modifier.padding(horizontal = t.spacing.page),
                verticalArrangement = Arrangement.spacedBy(t.spacing.sm),
            ) {
                SectionLabel("成绩与数据")
                PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
                    PtuListRow(
                        title = "成绩查询",
                        subtitle = if (data.grades.isNotEmpty()) {
                            "本机已缓存 ${data.grades.size} 门课程成绩" +
                                if (data.gradesTerm.isNotBlank()) " · ${data.gradesTerm}" else ""
                        } else {
                            "查看各学期成绩与绩点统计"
                        },
                        leadingIcon = Icons.Outlined.Assessment,
                        onClick = { onOpen(Route.Grades) },
                    )
                    GlassDivider(Modifier.padding(horizontal = t.spacing.lg))
                    DataStatsBar(
                        courses = data.courses.size,
                        exams = data.exams.size,
                        assignments = data.assignments.size,
                        parcels = data.parcels.size,
                        bills = data.hotWater.bills.size,
                    )
                }
            }
        }

        // ---- 分组 3：同步状态 ----
        item(key = "me_sync") {
            Column(
                modifier = Modifier.padding(horizontal = t.spacing.page),
                verticalArrangement = Arrangement.spacedBy(t.spacing.sm),
            ) {
                SectionLabel("同步状态")
                PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
                    PtuListRow(
                        title = "同步健康中心",
                        subtitle = "查看各模块登录 / 同步状态与最近失败原因",
                        leadingIcon = Icons.Outlined.Sync,
                        onClick = { onOpen(Route.SyncHealth) },
                    )
                }
                AutoSyncCard(vm)
                RealtimeSyncExpandableCard(
                    vm = vm,
                    expanded = realtimeExpanded,
                    onToggle = { realtimeExpanded = !realtimeExpanded },
                )
                ChangeAlertExpandableCard(
                    expanded = changeAlertExpanded,
                    onToggle = { changeAlertExpanded = !changeAlertExpanded },
                )
            }
        }

        // ---- 分组 4：外观与设置 ----
        item(key = "me_appearance") {
            Column(
                modifier = Modifier.padding(horizontal = t.spacing.page),
                verticalArrangement = Arrangement.spacedBy(t.spacing.sm),
            ) {
                SectionLabel("外观与字体")
                PtuCard(Modifier.fillMaxWidth()) {
                    StylePicker(
                        selected = data.uiStyle,
                        onPick = vm::setUiStyle,
                        mode = theme,
                        onModePick = { theme = it; vm.setTheme(it) },
                    )
                }
                PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
                    PtuListRow(
                        title = "界面字体",
                        subtitle = "当前：${FontCatalog.displayName(data.fontStyle, data.userFonts)} · " +
                            if (data.userFonts.isEmpty()) "系统字体 / 可自行导入"
                            else "已导入 ${data.userFonts.size} 款",
                        leadingIcon = Icons.Outlined.FontDownload,
                        onClick = { onOpen(Route.FontPicker) },
                    )
                }
            }
        }

        // ---- 低频设置折叠组（全部保留不删除） ----
        item(key = "me_low_freq") {
            Column(
                modifier = Modifier.padding(horizontal = t.spacing.page),
                verticalArrangement = Arrangement.spacedBy(t.spacing.sm),
            ) {
                SectionLabel("更多设置")
                WallpaperExpandableCard(
                    wallpaperUri = data.wallpaperUri,
                    wallpaperPreset = data.wallpaperPreset,
                    expanded = wallpaperExpanded,
                    onToggle = { wallpaperExpanded = !wallpaperExpanded },
                    onSelectPreset = { idPreset, label ->
                        vm.setWallpaperUri("")
                        vm.setWallpaperPreset(idPreset)
                        vm.note("壁纸已切换为$label")
                    },
                    onPickCustom = pickWallpaper,
                )
                CampusAndReminderExpandableCard(
                    campus = campus,
                    assignmentLead = data.assignmentLeadMinutes,
                    examLead = data.examLeadMinutes,
                    expanded = campusReminderExpanded,
                    onToggle = { campusReminderExpanded = !campusReminderExpanded },
                    onPickCampus = {
                        campus = it
                        vm.setCampus(it)
                    },
                    onPickAssignmentLead = vm::setAssignmentLead,
                    onPickExamLead = vm::setExamLead,
                )
                DataAndCacheExpandableCard(
                    gradesCount = data.grades.size,
                    crashCount = crashCount,
                    expanded = dataStorageExpanded,
                    onToggle = { dataStorageExpanded = !dataStorageExpanded },
                    onExportFile = {
                        pendingExportJson = vm.exportBackup()
                        val name = "ptu-campus-backup-${LocalDateTime.now().format(BACKUP_FILE_FMT)}.json"
                        runCatching { createBackupDoc.launch(name) }
                            .onFailure { vm.note("无法打开文件保存器：${it.message ?: "未知错误"}") }
                    },
                    onImportFile = {
                        runCatching { openBackupDoc.launch(arrayOf("*/*")) }
                            .onFailure { vm.note("无法打开文件选择器：${it.message ?: "未知错误"}") }
                    },
                    onCopyBackup = {
                        val json = vm.exportBackup()
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("ptu-campus-backup", json))
                        vm.note("备份 JSON 已复制到剪贴板（${json.length} 字符）")
                    },
                    onRestoreClipboard = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val text = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim().orEmpty()
                        if (text.isEmpty()) vm.note("剪贴板为空，请先复制备份 JSON") else pendingRestoreText = text
                    },
                    onClearGrades = { showClearGrades = true },
                    onViewCrashLog = { showCrashLog = true },
                    onClearCrashLog = {
                        val n = vm.clearCrashLogs()
                        crashTick++
                        vm.note(if (n > 0) "已清空 $n 份崩溃日志" else "没有可清空的崩溃日志")
                    },
                    onResetAll = { showReset = true },
                )
                PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
                    PtuListRow(
                        title = "反馈诊断",
                        subtitle = "生成脱敏诊断文本，预览后自行复制",
                        leadingIcon = Icons.Outlined.BugReport,
                        onClick = { onOpen(Route.Diagnostics) },
                    )
                }
                PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
                    PtuListRow(
                        title = "新手引导",
                        subtitle = "重新查看三步上手说明（登录教务、学习通、生活服务）",
                        leadingIcon = Icons.Outlined.MenuBook,
                        onClick = { vm.reopenOnboarding() },
                    )
                }
                // 激活状态：有效期、更换激活码（v1.7.0）
                ActivationCard(vm)
            }
        }

        // ---- 分组 5：关于与协议 ----
        item(key = "me_about") {
            Column(
                modifier = Modifier.padding(horizontal = t.spacing.page),
                verticalArrangement = Arrangement.spacedBy(t.spacing.xs),
            ) {
                SectionLabel("关于与协议")
                PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
                    PtuListRow(
                        title = "桌面小组件（6 款）",
                        subtitle = "课表与快递取件桌面挂件",
                        leadingIcon = Icons.Outlined.Widgets,
                        onClick = { onOpen(Route.Widgets) },
                    )
                    GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
                    PtuListRow(
                        title = "检查更新",
                        subtitle = vm.remoteCheckStatus.ifBlank { "当前版本 v${BuildConfig.VERSION_NAME}" },
                        leadingIcon = Icons.Outlined.SystemUpdateAlt,
                        onClick = { vm.checkUpdate(manual = true) },
                        trailing = if (vm.remoteChecking) {
                            {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(t.spacing.xs)) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = p.accent)
                                    Text("检查中", fontSize = t.type.caption, color = p.textDim)
                                }
                            }
                        } else null,
                    )
                    GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
                    PtuListRow(
                        title = "关于 PTU",
                        leadingIcon = Icons.Outlined.Info,
                        onClick = { onOpen(Route.About) },
                    )
                    GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
                    PtuListRow(
                        title = "关于作者",
                        subtitle = "项目介绍与交流群信息",
                        leadingIcon = Icons.Outlined.Info,
                        onClick = { onOpen(Route.Author) },
                    )
                    GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
                    PtuListRow(
                        title = "赞助作者",
                        subtitle = "自愿支持项目维护",
                        leadingIcon = Icons.Outlined.FavoriteBorder,
                        onClick = { onOpen(Route.Sponsor) },
                    )
                    GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
                    PtuListRow(
                        title = "用户协议",
                        leadingIcon = Icons.Outlined.Description,
                        onClick = { onOpen(Route.Agreement) },
                    )
                    GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
                    PtuListRow(
                        title = "隐私政策",
                        leadingIcon = Icons.Outlined.Lock,
                        onClick = { onOpen(Route.Privacy) },
                    )
                }
            }
        }

        item(key = "me_footer") {
            Text(
                text = "PTU · 原生 Android · v${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）",
                fontSize = t.type.eyebrow,
                color = p.textDim,
                modifier = Modifier.padding(horizontal = t.spacing.page),
            )
        }
    }

    // ---- 退出账号确认弹窗 ----
    logoutTarget?.let { target ->
        PtuDialog(
            onDismissRequest = { logoutTarget = null },
            title = "退出${target.label}账号？",
            text = target.desc,
            confirmLabel = "退出登录",
            onConfirm = {
                when (target) {
                    LogoutTarget.JW -> { vm.jwLogout(); vm.note("已退出正方教务账号") }
                    LogoutTarget.CHAOXING -> { vm.cxLogout(); vm.note("已退出学习通账号") }
                    LogoutTarget.WANXIAO -> { vm.clearWanxiaoAuth(); vm.note("已退出完美校园账号") }
                    LogoutTarget.KD100 -> { vm.kdLogout(); accountTick++ }
                }
                logoutTarget = null
            },
        )
    }

    if (showClearGrades) {
        PtuDialog(
            onDismissRequest = { showClearGrades = false },
            title = "清理本地成绩缓存？",
            text = "仅清除本机缓存的成绩记录，不影响教务系统数据，后续可重新同步。",
            confirmLabel = "清理",
            onConfirm = {
                vm.clearGrades()
                showClearGrades = false
                vm.note("已清理本地成绩缓存")
            },
        )
    }

    if (showReset) {
        AlertDialog(
            onDismissRequest = { showReset = false },
            containerColor = p.surface,
            shape = RoundedCornerShape(t.radii.sheet),
            title = { Text("清空全部本地数据？", fontSize = t.type.section, fontWeight = FontWeight.Bold, color = p.text) },
            text = {
                Text(
                    "将删除本机保存的课程、考试、作业、包裹、身份码、校园网配置与登录状态，且不可恢复。建议先导出备份。",
                    fontSize = 13.sp,
                    color = p.textDim,
                    lineHeight = 20.sp,
                )
            },
            confirmButton = {
                TextButton(
                    modifier = Modifier.heightIn(min = t.spacing.touch),
                    onClick = {
                        vm.resetAll()
                        accountTick++
                        showReset = false
                        vm.note("已清空全部本地数据")
                    },
                ) { Text("清空", color = p.danger, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showReset = false }, modifier = Modifier.heightIn(min = t.spacing.touch)) {
                    Text("取消", color = p.textDim)
                }
            },
        )
    }

    if (pendingRestoreText != null) {
        PtuDialog(
            onDismissRequest = { pendingRestoreText = null },
            title = "用备份替换当前数据？",
            text = "备份会整体替换课表、考试、作业、成绩与外观设置，当前数据不会保留。" +
                "备份里不含账号、密码与 Cookie，恢复后需要重新登录各模块；" +
                "用户导入的字体文件不在备份内，缺失时自动回退默认字体。",
            confirmLabel = "覆盖并恢复",
            onConfirm = {
                val text = pendingRestoreText.orEmpty()
                pendingRestoreText = null
                when (val r = vm.importBackup(text)) {
                    is Backup.Import.Ok -> {
                        accountTick++
                        vm.note("备份已恢复：${r.data.courses.size} 门课程 / ${r.data.exams.size} 场考试，请重新登录各模块")
                    }
                    is Backup.Import.Failed -> vm.note("恢复失败：${r.reason}（原数据未改动）")
                }
            },
        )
    }

    if (editingName) {
        AlertDialog(
            onDismissRequest = { editingName = false },
            containerColor = p.surface,
            shape = RoundedCornerShape(t.radii.sheet),
            title = { Text("修改昵称", fontSize = t.type.section, fontWeight = FontWeight.Bold, color = p.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    Text("首页问候与「我的」页会立即显示新昵称（最多 20 字）。", fontSize = t.type.caption, color = p.textDim)
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { if (it.length <= 20) nameDraft = it },
                        singleLine = true,
                        placeholder = { Text("例如：PTUer", fontSize = 14.sp) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    modifier = Modifier.heightIn(min = t.spacing.touch),
                    onClick = {
                        vm.setNickname(nameDraft)
                        editingName = false
                        vm.note("昵称已改为「${vm.data.nickname}」")
                    },
                ) { Text("保存", color = p.accent, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { editingName = false }, modifier = Modifier.heightIn(min = t.spacing.touch)) {
                    Text("取消", color = p.textDim)
                }
            },
        )
    }

    if (showCrashLog) {
        val text = remember(crashTick) { vm.crashLogText().ifBlank { "（无日志内容）" } }
        val dlgCtx = LocalContext.current
        AlertDialog(
            onDismissRequest = { showCrashLog = false },
            containerColor = p.surface,
            shape = RoundedCornerShape(t.radii.sheet),
            title = { Text("崩溃日志", fontSize = t.type.section, fontWeight = FontWeight.Bold, color = p.text) },
            text = {
                Text(
                    text,
                    fontSize = 11.sp,
                    color = p.textDim,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(
                    modifier = Modifier.heightIn(min = t.spacing.touch),
                    onClick = {
                        val cm = dlgCtx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("ptu-crash-log", text))
                        vm.note("崩溃日志已复制到剪贴板")
                    },
                ) { Text("复制", color = p.accent, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showCrashLog = false }, modifier = Modifier.heightIn(min = t.spacing.touch)) {
                    Text("关闭", color = p.textDim)
                }
            },
        )
    }
}

@Composable
private fun ProfileCard(
    nickname: String,
    avatarUri: String,
    loggedIn: Boolean,
    identityLine: String,
    onPickAvatar: () -> Unit,
    onResetAvatar: () -> Unit,
    onEditName: () -> Unit,
    onOpenIdentity: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            UserAvatar(name = nickname, avatarUri = avatarUri, size = 64.dp, onClick = onPickAvatar)
            Spacer(Modifier.width(t.spacing.md))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(t.spacing.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        nickname.ifBlank { "PTUer" },
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = p.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (loggedIn) {
                        Spacer(Modifier.width(t.spacing.xs))
                        PtuStatusBadge(
                            text = "已实名",
                            tint = p.accent,
                            containerColor = p.accentSoft,
                            icon = Icons.Outlined.Verified,
                        )
                    }
                    IconButton(onClick = onEditName, modifier = Modifier.size(t.spacing.touch)) {
                        Icon(Icons.Outlined.Edit, contentDescription = "修改昵称", tint = p.accent, modifier = Modifier.size(18.dp))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    AvatarActionPill("更换头像", onClick = onPickAvatar)
                    if (avatarUri.isNotBlank()) {
                        AvatarActionPill("恢复默认", onClick = onResetAvatar)
                    }
                }
            }
        }
        Spacer(Modifier.height(t.spacing.md))
        GlassDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = t.spacing.touch)
                .clip(RoundedCornerShape(t.radii.small))
                .clickable(onClick = onOpenIdentity)
                .padding(top = t.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = identityLine,
                fontSize = t.type.caption,
                color = if (loggedIn) p.textDim else p.amber,
                fontWeight = if (loggedIn) FontWeight.Normal else FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = p.textDim, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun AvatarActionPill(text: String, onClick: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Box(
        modifier = Modifier
            .heightIn(min = t.spacing.touch)
            .clip(RoundedCornerShape(50))
            .background(p.accentSoft)
            .clickable(onClick = onClick)
            .padding(horizontal = t.spacing.md, vertical = t.spacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = t.type.caption,
            color = p.accent,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun LinkedAccountsCard(
    jwLoggedIn: Boolean,
    jwName: String,
    cxLoggedIn: Boolean,
    wanxiaoLoggedIn: Boolean,
    wanxiaoAccount: String,
    kdLoggedIn: Boolean,
    onOpen: (Route) -> Unit,
    onRequestLogout: (LogoutTarget) -> Unit,
) {
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
        AccountRow(
            title = "正方教务",
            subtitle = if (jwLoggedIn) "已登录" + if (jwName.isNotBlank()) " · $jwName" else "" else "未登录 · 同步课表、考试与空教室",
            icon = Icons.Outlined.School,
            loggedIn = jwLoggedIn,
            onOpen = { onOpen(Route.Jw) },
            onLogout = { onRequestLogout(LogoutTarget.JW) },
        )
        GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
        AccountRow(
            title = "学习通",
            subtitle = if (cxLoggedIn) "已登录 · 同步作业与考试" else "未登录 · 同步课程作业与截止提醒",
            icon = Icons.Outlined.MenuBook,
            loggedIn = cxLoggedIn,
            onOpen = { onOpen(Route.Chaoxing) },
            onLogout = { onRequestLogout(LogoutTarget.CHAOXING) },
        )
        GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
        AccountRow(
            title = "完美校园",
            subtitle = if (wanxiaoLoggedIn) "已登录" + if (wanxiaoAccount.isNotBlank()) " · $wanxiaoAccount" else "" else "未登录 · 查询宿舍水电与一卡通",
            icon = Icons.Outlined.WaterDrop,
            loggedIn = wanxiaoLoggedIn,
            onOpen = { onOpen(Route.PerfectCampus) },
            onLogout = { onRequestLogout(LogoutTarget.WANXIAO) },
        )
        GlassDivider(Modifier.padding(start = t.spacing.xxl + t.spacing.lg))
        AccountRow(
            title = "快递100",
            subtitle = if (kdLoggedIn) "已登录 · 同步全平台包裹轨迹" else "未登录 · 仍可手动输入单号追踪",
            icon = Icons.Outlined.LocalShipping,
            loggedIn = kdLoggedIn,
            onOpen = { onOpen(Route.Express) },
            onLogout = { onRequestLogout(LogoutTarget.KD100) },
        )
    }
}

@Composable
private fun AccountRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    loggedIn: Boolean,
    onOpen: () -> Unit,
    onLogout: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuListRow(
        title = title,
        subtitle = subtitle,
        leadingIcon = icon,
        onClick = onOpen,
        trailing = {
            if (loggedIn) {
                TextButton(
                    onClick = onLogout,
                    modifier = Modifier.heightIn(min = t.spacing.touch),
                ) {
                    Text("退出", color = p.danger, fontSize = t.type.caption, fontWeight = FontWeight.SemiBold)
                }
            } else {
                PtuStatusBadge(text = "去登录", tint = p.accent, containerColor = p.accentSoft)
            }
        },
    )
}

@Composable
private fun DataStatsBar(courses: Int, exams: Int, assignments: Int, parcels: Int, bills: Int) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val items = listOf(
        "课程" to courses,
        "考试" to exams,
        "作业" to assignments,
        "包裹" to parcels,
        "水单" to bills,
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = t.spacing.md, vertical = t.spacing.md),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        items.forEach { (label, count) ->
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$count", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = p.text, maxLines = 1)
                Text(label, fontSize = t.type.eyebrow, color = p.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoSyncCard(vm: AppViewModel) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val key = tick to vm.syncStamp
    var enabled by remember(key) { mutableStateOf(SyncScheduler.isEnabled(ctx)) }
    var interval by remember(key) { mutableIntStateOf(SyncScheduler.intervalHours(ctx)) }
    val lastRun = remember(key) { SyncState.lastRun(ctx) }
    val lastSummary = remember(key) { SyncState.lastSummary(ctx) }

    val phase = when {
        vm.syncingAll -> SyncUiPhase.LOADING
        lastSummary.contains("✗") -> SyncUiPhase.FAILED
        lastRun > 0L && lastSummary.contains("✓") -> SyncUiPhase.SUCCESS
        else -> SyncUiPhase.IDLE
    }
    val (badgeText, badgeTint, badgeBg, badgeIcon) = when (phase) {
        SyncUiPhase.LOADING -> listOf("同步中", p.accent, p.accentSoft, Icons.Outlined.Sync)
        SyncUiPhase.SUCCESS -> listOf("同步成功", p.green, p.greenSoft, Icons.Outlined.Check)
        SyncUiPhase.FAILED -> listOf("部分失败", p.danger, p.dangerSoft, Icons.Outlined.ErrorOutline)
        SyncUiPhase.IDLE -> listOf("待同步", p.amber, p.amberSoft, Icons.Outlined.Sync)
    }

    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    Text("自动同步", fontSize = t.type.body, fontWeight = FontWeight.SemiBold, color = p.text)
                    PtuStatusBadge(
                        text = badgeText as String,
                        tint = badgeTint as Color,
                        containerColor = badgeBg as Color,
                        icon = badgeIcon as ImageVector,
                    )
                }
                Text(
                    "后台按间隔同步学习通、正方教务与完美校园水电",
                    fontSize = t.type.caption,
                    color = p.textDim,
                    lineHeight = 17.sp,
                )
            }
            Spacer(Modifier.width(t.spacing.sm))
            PtuSwitch(
                checked = enabled,
                onCheckedChange = { on ->
                    enabled = on
                    vm.setAutoSyncEnabled(on)
                    tick++
                },
            )
        }

        Spacer(Modifier.height(t.spacing.md))
        Text("同步间隔", fontSize = t.type.caption, color = p.textDim, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(t.spacing.xs))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(t.spacing.xs),
            verticalArrangement = Arrangement.spacedBy(t.spacing.xs),
        ) {
            SYNC_HOUR_OPTIONS.forEach { h ->
                val on = interval == h
                Box(
                    modifier = Modifier
                        .heightIn(min = t.spacing.touch)
                        .clip(RoundedCornerShape(t.radii.small))
                        .background(if (on) p.accent else p.surfaceAlt)
                        .clickable {
                            interval = h
                            vm.setAutoSyncInterval(h)
                            tick++
                        }
                        .padding(horizontal = t.spacing.lg, vertical = t.spacing.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${h}h",
                        fontSize = t.type.caption,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (on) p.onAccent else p.text,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        Spacer(Modifier.height(t.spacing.md))
        val statusText = when {
            vm.syncingAll -> "正在连接已登录数据源并同步最新数据…"
            lastRun > 0L -> "上次同步：${formatEpoch(lastRun, SYNC_TIME_FMT)}" +
                if (lastSummary.isNotBlank()) "\n$lastSummary" else ""
            else -> "尚未同步过；登录后可点击下方立即同步。"
        }
        Text(
            text = statusText,
            fontSize = t.type.caption,
            color = if (phase == SyncUiPhase.FAILED) p.danger else p.textDim,
            lineHeight = 18.sp,
        )

        Spacer(Modifier.height(t.spacing.md))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
        ) {
            val btnContainer = if (phase == SyncUiPhase.FAILED) p.danger else p.accent
            val btnContent = if (phase == SyncUiPhase.FAILED) Color.White else p.onAccent
            Button(
                onClick = {
                    vm.backgroundSyncNow()
                    tick++
                },
                enabled = !vm.syncingAll,
                shape = RoundedCornerShape(t.radii.medium),
                colors = ButtonDefaults.buttonColors(
                    containerColor = btnContainer,
                    contentColor = btnContent,
                    disabledContainerColor = p.accentSoft,
                    disabledContentColor = p.accent,
                ),
                modifier = Modifier.weight(1.4f).heightIn(min = t.spacing.touch),
            ) {
                if (vm.syncingAll) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = p.accent,
                    )
                    Spacer(Modifier.width(t.spacing.sm))
                    Text("正在同步…", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                } else {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(t.spacing.xs))
                    Text(
                        text = when (phase) {
                            SyncUiPhase.FAILED -> "重试同步"
                            SyncUiPhase.SUCCESS -> "立即同步"
                            else -> "立即同步全部"
                        },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            OutlinedButton(
                onClick = { tick++ },
                shape = RoundedCornerShape(t.radii.medium),
                border = BorderStroke(1.dp, p.line),
                modifier = Modifier.weight(1f).heightIn(min = t.spacing.touch),
            ) {
                Text("刷新状态", fontSize = 13.sp, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * 数据变化提醒：课表 / 考试 / 作业 / 成绩发生变化时提醒一次。
 *
 * 与「作业 / 考试截止提醒」是两套：这里是「同步后发现内容变了」，截止提醒是「时间点到了」。
 */
@Composable
private fun ChangeAlertExpandableCard(expanded: Boolean, onToggle: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val on = remember(tick) { ChangeAlerts.isEnabled(ctx) }

    PtuExpandableCard(
        title = "数据变化提醒",
        subtitle = "课表 / 考试 / 作业 / 成绩变了才提醒，首次同步不打扰",
        leadingIcon = Icons.Outlined.NotificationsActive,
        badge = if (on) "已开启" else "已关闭",
        expanded = expanded,
        onToggle = onToggle,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("总开关", fontSize = t.type.body, fontWeight = FontWeight.Medium, color = p.text)
                Text(
                    "关闭后不再提示任何变化；重新开启不会补发关闭期间的变化",
                    fontSize = t.type.eyebrow, color = p.textDim, lineHeight = 16.sp,
                )
            }
            PtuSwitch(
                checked = on,
                onCheckedChange = { v ->
                    ChangeAlerts.setEnabled(ctx, v)
                    tick++
                },
            )
        }
        Spacer(Modifier.height(t.spacing.sm))
        GlassDivider()
        Spacer(Modifier.height(t.spacing.sm))
        ChangeKind.entries.forEach { kind ->
            val checked = remember(tick, kind) { ChangeAlerts.isKindEnabled(ctx, kind) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    kind.label + "变化",
                    fontSize = t.type.caption,
                    color = if (on) p.text else p.textDim,
                    modifier = Modifier.weight(1f),
                )
                PtuSwitch(
                    checked = checked && on,
                    enabled = on,
                    onCheckedChange = { v ->
                        ChangeAlerts.setKindEnabled(ctx, kind, v)
                        tick++
                    },
                )
            }
        }
        Spacer(Modifier.height(t.spacing.xs))
        Text(
            "首次同步只建立基线不会提醒；同一条变化（重复同步、重启、后台任务重跑）只提醒一次。" +
                "点击提醒会直接打开对应页面，找不到时打开对应列表。",
            fontSize = t.type.eyebrow, color = p.textDim, lineHeight = 16.sp,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RealtimeSyncExpandableCard(
    vm: AppViewModel,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val key = tick to vm.syncStamp
    var on by remember(key) { mutableStateOf(RealtimeSync.isEnabled(ctx)) }
    var baseSec by remember(key) { mutableIntStateOf(RealtimeSync.intervalSec(ctx)) }
    val running = RealtimeState.running
    val lastTick = RealtimeState.lastTickAt
    val lastText = RealtimeState.lastText
    val rounds = RealtimeState.roundCount
    val durations = RealtimeState.lastDurations
    val cad = remember(key) { RealtimeSync.cadence(ctx) }

    PtuExpandableCard(
        title = "实时同步（前台常驻）",
        subtitle = "按源错峰轮询，关闭后回退至后台定时同步",
        leadingIcon = Icons.Outlined.Sync,
        badge = when {
            on && running -> "运行中"
            on -> "已开启"
            else -> "未开启"
        },
        expanded = expanded,
        onToggle = onToggle,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("开启前台实时同步", fontSize = t.type.body, fontWeight = FontWeight.Medium, color = p.text, modifier = Modifier.weight(1f))
            PtuSwitch(
                checked = on,
                onCheckedChange = { v ->
                    on = v
                    vm.setRealtimeSyncEnabled(v)
                    tick++
                },
            )
        }
        Spacer(Modifier.height(t.spacing.sm))
        Text("学习通 / 快递轮询间隔（秒）", fontSize = t.type.caption, color = p.textDim)
        Spacer(Modifier.height(t.spacing.xs))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(t.spacing.xs),
            verticalArrangement = Arrangement.spacedBy(t.spacing.xs),
        ) {
            REALTIME_SEC_OPTIONS.forEach { s ->
                val sel = baseSec == s
                Box(
                    modifier = Modifier
                        .heightIn(min = t.spacing.touch)
                        .clip(RoundedCornerShape(t.radii.small))
                        .background(if (sel) p.accent else p.surfaceAlt)
                        .clickable {
                            baseSec = s
                            vm.setRealtimeIntervalSec(s)
                            tick++
                        }
                        .padding(horizontal = t.spacing.lg, vertical = t.spacing.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${s}s", fontSize = t.type.caption, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) p.onAccent else p.text)
                }
            }
        }
        Spacer(Modifier.height(t.spacing.sm))
        Text(
            "当前节奏：学习通 ${cad.cxSec}s · 教务 ${cad.jwSec}s · 快递 ${cad.parcelSec}s · 完美校园 ${cad.wxSec}s",
            fontSize = t.type.caption,
            color = p.textDim,
            lineHeight = 17.sp,
        )
        Spacer(Modifier.height(t.spacing.xs))
        Text(
            if (on) {
                "服务状态：" + (if (running) "运行中 · 已轮询 $rounds 轮" else "启动中…") +
                    (if (lastTick > 0L) " · 最近 ${formatEpoch(lastTick, CLOCK_TIME_FMT)}" else "") +
                    (if (lastText.isNotBlank()) "\n$lastText" else "")
            } else {
                "服务未开启（当前使用后台定时同步）"
            },
            fontSize = t.type.caption,
            color = if (on && running) p.green else p.textDim,
            lineHeight = 17.sp,
        )
        if (durations.isNotEmpty()) {
            Spacer(Modifier.height(t.spacing.xs))
            Text(
                durations.entries.joinToString(" · ") { (src, ms) -> "$src ${ms}ms" },
                fontSize = t.type.eyebrow,
                color = p.textDim,
                lineHeight = 16.sp,
            )
        }
        Spacer(Modifier.height(t.spacing.sm))
        OutlinedButton(
            onClick = { tick++ },
            shape = RoundedCornerShape(t.radii.medium),
            border = BorderStroke(1.dp, p.line),
            modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
        ) {
            Text("刷新实时同步状态", fontSize = 13.sp, color = p.text)
        }
    }
}

@Composable
private fun WallpaperExpandableCard(
    wallpaperUri: String,
    wallpaperPreset: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    onSelectPreset: (String, String) -> Unit,
    onPickCustom: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val columns = if (LocalDensity.current.fontScale > 1.2f) 3 else 4
    val autoColors = when (p.styleId) {
        "campus" -> listOf(Color(0xFFFFE1DE), Color(0xFFD33A45))
        "mochi" -> listOf(Color(0xFFFDF4E4), Color(0xFF5F8D63))
        "crane" -> listOf(Color(0xFFFBF2E6), Color(0xFFB3261E))
        else -> listOf(Color(0xFFD7E4FF), Color(0xFF3E7BFA))
    }
    val currentLabel = when {
        wallpaperUri.isNotBlank() -> "自定义"
        wallpaperPreset == "plain" -> "纯色"
        wallpaperPreset.isBlank() || wallpaperPreset == "auto" -> "跟随皮肤"
        else -> uiStyleOf(wallpaperPreset).name
    }

    PtuExpandableCard(
        title = "页面壁纸",
        subtitle = "内置主题壁纸、纯色背景或相册自定义图片",
        leadingIcon = Icons.Outlined.Wallpaper,
        badge = currentLabel,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        val cells: List<@Composable () -> Unit> = buildList {
            add {
                WallpaperThumb(
                    label = "跟随皮肤",
                    selected = wallpaperUri.isBlank() && (wallpaperPreset == "auto" || wallpaperPreset.isBlank()),
                    color = autoColors.first(),
                    onClick = { onSelectPreset("auto", "跟随皮肤") },
                )
            }
            UI_STYLES.forEach { style ->
                add {
                    WallpaperThumb(
                        label = style.name,
                        selected = wallpaperUri.isBlank() && wallpaperPreset == style.id,
                        color = (THEME_THUMB_COLORS[style.id] ?: autoColors).first(),
                        onClick = { onSelectPreset(style.id, style.name) },
                    )
                }
            }
            add {
                WallpaperThumb(
                    label = "纯色",
                    selected = wallpaperUri.isBlank() && wallpaperPreset == "plain",
                    color = p.bg,
                    onClick = { onSelectPreset("plain", "纯色") },
                )
            }
            add {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch).clickable(onClick = onPickCustom),
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(p.surfaceAlt)
                            .border(if (wallpaperUri.isNotBlank()) 2.dp else 1.dp, if (wallpaperUri.isNotBlank()) p.accent else p.line, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.AddPhotoAlternate,
                            contentDescription = "从相册选壁纸",
                            tint = if (wallpaperUri.isNotBlank()) p.accent else p.textDim,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Spacer(Modifier.height(t.spacing.xs))
                    Text(
                        "自定义",
                        fontSize = t.type.eyebrow,
                        color = if (wallpaperUri.isNotBlank()) p.accent else p.textDim,
                        fontWeight = if (wallpaperUri.isNotBlank()) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(t.spacing.md)) {
            cells.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(t.spacing.xs)) {
                    row.forEach { item -> Box(Modifier.weight(1f)) { item() } }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun WallpaperThumb(label: String, selected: Boolean, color: Color, onClick: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch).clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(color)
                .border(if (selected) 2.dp else 1.dp, if (selected) p.accent else p.line, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(
                    modifier = Modifier.size(18.dp).clip(CircleShape).background(p.accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Check, contentDescription = "已选中", tint = Color.White, modifier = Modifier.size(12.dp))
                }
            }
        }
        Spacer(Modifier.height(t.spacing.xs))
        Text(
            label,
            fontSize = t.type.eyebrow,
            color = if (selected) p.accent else p.textDim,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CampusAndReminderExpandableCard(
    campus: String,
    assignmentLead: Int,
    examLead: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    onPickCampus: (String) -> Unit,
    onPickAssignmentLead: (Int) -> Unit,
    onPickExamLead: (Int) -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuExpandableCard(
        title = "校区与提醒提前量",
        subtitle = "切换所在校区，自定义作业和考试闹钟提前量",
        leadingIcon = Icons.Outlined.NotificationsActive,
        badge = campus,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        Text("所在校区", fontSize = t.type.caption, color = p.textDim, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(t.spacing.xs))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
            listOf("紫霄校区", "学园校区").forEach { c ->
                val sel = campus == c
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = t.spacing.touch)
                        .clip(RoundedCornerShape(t.radii.medium))
                        .background(if (sel) p.accent else p.surfaceAlt)
                        .clickable { onPickCampus(c) }
                        .padding(horizontal = t.spacing.sm, vertical = t.spacing.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        c,
                        fontSize = 13.sp,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (sel) p.onAccent else p.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(t.spacing.md))
        Text("作业提醒提前量", fontSize = t.type.caption, color = p.textDim, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(t.spacing.xs))
        LeadFlowChips(current = assignmentLead, onPick = onPickAssignmentLead)
        Spacer(Modifier.height(t.spacing.md))
        Text("考试提醒提前量", fontSize = t.type.caption, color = p.textDim, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(t.spacing.xs))
        LeadFlowChips(current = examLead, onPick = onPickExamLead)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LeadFlowChips(current: Int, onPick: (Int) -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(t.spacing.xs),
        verticalArrangement = Arrangement.spacedBy(t.spacing.xs),
    ) {
        REMINDER_LEAD_OPTIONS.forEach { (label, minutes) ->
            val on = current == minutes
            Box(
                modifier = Modifier
                    .heightIn(min = t.spacing.touch)
                    .clip(RoundedCornerShape(t.radii.small))
                    .background(if (on) p.accent else p.surfaceAlt)
                    .clickable { onPick(minutes) }
                    .padding(horizontal = t.spacing.md, vertical = t.spacing.sm),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontSize = t.type.caption,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (on) p.onAccent else p.text,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun DataAndCacheExpandableCard(
    gradesCount: Int,
    crashCount: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    onExportFile: () -> Unit,
    onImportFile: () -> Unit,
    onCopyBackup: () -> Unit,
    onRestoreClipboard: () -> Unit,
    onClearGrades: () -> Unit,
    onViewCrashLog: () -> Unit,
    onClearCrashLog: () -> Unit,
    onResetAll: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuExpandableCard(
        title = "备份、清理缓存与日志",
        subtitle = "本地 JSON 备份恢复、清理成绩缓存、崩溃日志与重置",
        leadingIcon = Icons.Outlined.CleaningServices,
        badge = if (crashCount > 0) "$crashCount 份日志" else null,
        expanded = expanded,
        onToggle = onToggle,
    ) {
        Text(
            "所有数据仅保存在本机。换机或重装前可导出 JSON 备份文件或复制到剪贴板，在新设备恢复即可。",
            fontSize = t.type.caption,
            color = p.textDim,
            lineHeight = 18.sp,
        )
        Spacer(Modifier.height(t.spacing.md))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
            Button(
                onClick = onExportFile,
                modifier = Modifier.weight(1f).heightIn(min = t.spacing.touch),
                shape = RoundedCornerShape(t.radii.medium),
                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
            ) { Text("导出文件", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            OutlinedButton(
                onClick = onImportFile,
                modifier = Modifier.weight(1f).heightIn(min = t.spacing.touch),
                shape = RoundedCornerShape(t.radii.medium),
                border = BorderStroke(1.dp, p.line),
            ) { Text("文件恢复", fontSize = 13.sp, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Spacer(Modifier.height(t.spacing.sm))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
            OutlinedButton(
                onClick = onCopyBackup,
                modifier = Modifier.weight(1f).heightIn(min = t.spacing.touch),
                shape = RoundedCornerShape(t.radii.medium),
                border = BorderStroke(1.dp, p.line),
            ) { Text("复制备份", fontSize = 13.sp, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            OutlinedButton(
                onClick = onRestoreClipboard,
                modifier = Modifier.weight(1f).heightIn(min = t.spacing.touch),
                shape = RoundedCornerShape(t.radii.medium),
                border = BorderStroke(1.dp, p.line),
            ) { Text("剪贴板恢复", fontSize = 13.sp, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }

        Spacer(Modifier.height(t.spacing.md))
        GlassDivider()
        Spacer(Modifier.height(t.spacing.md))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
        ) {
            Column(Modifier.weight(1f)) {
                Text("成绩缓存", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = p.text)
                Text(
                    if (gradesCount > 0) "当前缓存 $gradesCount 门课程成绩" else "暂无本地成绩缓存",
                    fontSize = t.type.caption,
                    color = p.textDim,
                )
            }
            OutlinedButton(
                onClick = onClearGrades,
                enabled = gradesCount > 0,
                shape = RoundedCornerShape(t.radii.small),
                border = BorderStroke(1.dp, p.line),
                modifier = Modifier.heightIn(min = t.spacing.touch),
            ) { Text("清理缓存", fontSize = t.type.caption) }
        }

        Spacer(Modifier.height(t.spacing.md))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
        ) {
            Column(Modifier.weight(1f)) {
                Text("崩溃日志", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = p.text)
                Text(
                    if (crashCount > 0) "已记录 $crashCount 份崩溃日志" else "暂无崩溃记录",
                    fontSize = t.type.caption,
                    color = p.textDim,
                )
            }
            OutlinedButton(
                onClick = onViewCrashLog,
                shape = RoundedCornerShape(t.radii.small),
                border = BorderStroke(1.dp, p.line),
                modifier = Modifier.heightIn(min = t.spacing.touch),
            ) { Text("查看", fontSize = t.type.caption) }
            OutlinedButton(
                onClick = onClearCrashLog,
                enabled = crashCount > 0,
                shape = RoundedCornerShape(t.radii.small),
                border = BorderStroke(1.dp, p.line),
                modifier = Modifier.heightIn(min = t.spacing.touch),
            ) { Text("清空", fontSize = t.type.caption) }
        }

        Spacer(Modifier.height(t.spacing.sm))
        TextButton(
            onClick = onResetAll,
            modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
        ) {
            Text("清空全部本地数据…", color = p.danger, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
