package com.ptu.campus.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.ptu.campus.BuildConfig
import com.ptu.campus.net.AnnouncementChecker
import com.ptu.campus.net.RemoteCheckPolicy
import com.ptu.campus.net.UpdateChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

// =====================================================================================
// 共用队列
// =====================================================================================

/** 远程弹窗类型；优先级：协议 > 强制更新 > 公告 > 普通更新。 */
enum class RemoteDialogKind { AGREEMENT, FORCE_UPDATE, ANNOUNCEMENT, UPDATE }

/**
 * 纯函数：按优先级挑选下一个应展示的弹窗；返回 null 表示当前没有待展示项。
 * 三个弹窗共用这一份决策，保证同一时间只弹一个。
 */
fun nextRemoteDialog(
    needsAgreement: Boolean,
    hasAnnouncement: Boolean,
    hasUpdate: Boolean,
    waitingForAnnouncement: Boolean = false,
    hasForcedUpdate: Boolean = false,
): RemoteDialogKind? = when {
    needsAgreement -> RemoteDialogKind.AGREEMENT
    hasForcedUpdate -> RemoteDialogKind.FORCE_UPDATE
    hasAnnouncement -> RemoteDialogKind.ANNOUNCEMENT
    hasUpdate && !waitingForAnnouncement -> RemoteDialogKind.UPDATE
    else -> null
}

/**
 * 远程能力总入口：MainActivity 只调用这一处。
 *
 * 1. 协议门禁：首次启动或 [Agreement.AGREEMENT_VERSION] 变化时，在 `content()` 渲染前拦截弹窗，
 *    未同意前不渲染主界面，避免闪出首页；同意后写入 SharedPreferences 并渲染内容；不同意则 finish()。
 * 2. 启动 500ms 及 ON_RESUME：自动检查更新（30 分钟一次）+ 拉取公告（1 小时一次）。
 * 3. 共用队列：协议由门禁独占；公告最多阻塞普通更新 5 秒；同一时间最多只弹一个。
 *
 * @param content 主界面内容，仅在协议已同意后渲染。
 */
@Composable
fun RemoteDialogs(vm: AppViewModel, content: @Composable () -> Unit) {
    val ctx = LocalContext.current

    // ---------- 协议门禁（最高优先级，同意前不渲染主界面） ----------
    var agreed by remember { mutableStateOf(!Agreement.needsAgreement(ctx)) }
    if (!agreed) {
        var text by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(Unit) {
            val a = Agreement.readAssetText(ctx, Agreement.ASSET_AGREEMENT)
            val b = Agreement.readAssetText(ctx, Agreement.ASSET_PRIVACY)
            text = if (a.isBlank() || b.isBlank()) "" else "用户协议\n\n$a\n\n隐私政策\n\n$b"
        }
        AgreementDialog(
            text = text,
            onAgree = {
                Agreement.accept(ctx)
                agreed = true
            },
            onDisagree = { ctx.findActivity()?.finish() },
        )
        return
    }

    // ---------- 主界面内容 ----------
    content()

    // ---------- 启动与回到前台检查（checker 节流，VM 防重入） ----------
    val lifecycleOwner = LocalLifecycleOwner.current
    // 观察者注册时若宿主已 RESUMED 会同步回调一次 ON_RESUME；该次由启动 LaunchedEffect 负责，跳过避免双触发。
    var observerArmed by remember { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && observerArmed) vm.checkOnLaunch()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        observerArmed = true
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        delay(RemoteCheckPolicy.STARTUP_DELAY_MS)
        vm.checkOnLaunch()
    }

    // ---------- 共用队列：公告最多让普通更新等待 5 秒 ----------
    val ann = vm.remoteAnnouncement
    val upd = vm.remoteUpdate
    var announcementWaitExpired by remember { mutableStateOf(false) }
    LaunchedEffect(vm.announcementBusy) {
        announcementWaitExpired = false
        if (vm.announcementBusy) {
            delay(RemoteCheckPolicy.ANNOUNCEMENT_YIELD_MS)
            announcementWaitExpired = true
        }
    }
    val scope = rememberCoroutineScope()
    val downloadState = remember { UpdateDownloadState() }
    // 版本变化时隔离旧下载状态，避免安装上一版本的 APK。
    LaunchedEffect(upd?.version) {
        if (upd == null || upd?.version != downloadState.ownerVersion) downloadState.reset()
        upd?.let { downloadState.ownerVersion = it.version }
    }
    // 下载中 / 已下载待安装期间，ON_RESUME 不得重启远程会话清掉可安装包入口。
    LaunchedEffect(downloadState.downloading, downloadState.downloaded) {
        vm.setRemoteDownloadActive(downloadState.downloading || downloadState.downloaded != null)
    }
    when (nextRemoteDialog(
        false, ann != null, upd != null, vm.announcementBusy && !announcementWaitExpired,
        hasForcedUpdate = vm.remoteUpdateForced,
    )) {
        RemoteDialogKind.FORCE_UPDATE -> UpdateDialog(
            info = upd,
            forced = true,
            forceMessage = vm.forceUpdateMessage,
            minimumSupportedVersion = vm.minimumSupportedVersion,
            forceOffline = vm.forceUpdateOffline,
            forceError = vm.forceUpdateError,
            checking = vm.remoteChecking || vm.announcementBusy,
            onForcedRetry = {
                if (upd == null) downloadState.reset()
                vm.checkOnLaunch()
            },
            state = downloadState,
            scope = scope,
        )
        RemoteDialogKind.ANNOUNCEMENT -> AnnouncementDialog(ann!!, vm.announcementOffline) { vm.dismissRemoteAnnouncement() }
        RemoteDialogKind.UPDATE -> UpdateDialog(
            info = upd!!,
            state = downloadState,
            scope = scope,
            onLater = {
                downloadState.reset()
                vm.dismissRemoteUpdate()
            },
            onSkip = {
                UpdateChecker.skipVersion(ctx, upd.version)
                downloadState.reset()
                vm.dismissRemoteUpdate()
            },
        )
        else -> Unit
    }
}

// =====================================================================================
// 更新弹窗
// =====================================================================================

/** 下载/安装的瞬时状态；提升到队列层持有，公告抢占导致弹窗暂时离开组合时不丢失进度。 */
@Stable
class UpdateDownloadState {
    /** 当前下载状态对应的版本号，用于版本变化时隔离状态。 */
    var ownerVersion: String? = null
        internal set
    var downloading by mutableStateOf(false)
        private set
    /** -1 表示总大小未知。 */
    var progress by mutableStateOf(-1f)
        private set
    var downloaded by mutableStateOf<File?>(null)
        private set
    var error by mutableStateOf("")
        private set
    /** 本次下载完成后是否已自动调起过一次安装。 */
    var autoInstallDone by mutableStateOf(false)
        internal set

    private var downloader: UpdateChecker.ApkDownloader? = null
    private var job: Job? = null

    fun start(ctx: Context, info: UpdateChecker.ReleaseInfo, scope: CoroutineScope) {
        if (downloading) return
        error = ""
        downloaded = null
        autoInstallDone = false
        progress = -1f
        val d = UpdateChecker.ApkDownloader.create(ctx, info.version)
        downloader = d
        downloading = true
        job = scope.launch {
            var last = -2
            val result = UpdateChecker.downloadDetailed(d, info.apkUrl) { p ->
                val i = if (p < 0f) -1 else p.toInt().coerceIn(0, 100)
                if (i != last) {
                    last = i
                    progress = i.toFloat()
                }
            }
            downloading = false
            when (result) {
                UpdateChecker.DownloadResult.Success -> {
                    if (d.target.exists() && d.target.length() > 0L) {
                        progress = 100f
                        downloaded = d.target
                    } else {
                        progress = -1f
                        error = "下载文件为空或已损坏，请重试"
                    }
                }
                UpdateChecker.DownloadResult.Cancelled -> progress = -1f
                is UpdateChecker.DownloadResult.Failed -> {
                    progress = -1f
                    error = result.message
                }
            }
        }
    }

    /** 取消下载并清理半成品。 */
    fun cancel() {
        downloader?.cancel()
        job?.cancel()
        job = null
        downloading = false
        progress = -1f
    }

    /** 关闭弹窗时重置全部状态。 */
    fun reset() {
        cancel()
        downloaded = null
        autoInstallDone = false
        error = ""
    }
}

/**
 * 更新弹窗：显示新版本号、更新说明、安装包大小；「立即更新」「稍后提醒」「跳过此版本」。
 * 下载时显示进度条与百分比，可取消；下载完成自动用 FileProvider URI 拉起系统安装器；
 * 无「未知来源安装」权限时跳转设置页，返回后继续安装。
 */
@Composable
fun UpdateDialog(
    info: UpdateChecker.ReleaseInfo?,
    forced: Boolean = false,
    forceMessage: String = "",
    minimumSupportedVersion: String = "",
    forceOffline: Boolean = false,
    forceError: String = "",
    checking: Boolean = false,
    onForcedRetry: () -> Unit = {},
    onLater: () -> Unit = {},
    onSkip: () -> Unit = {},
    state: UpdateDownloadState = remember { UpdateDownloadState() },
    scope: CoroutineScope = rememberCoroutineScope(),
) {
    if (info == null && !forced) return
    val p = PtuTheme.palette
    val ctx = LocalContext.current
    var installError by remember { mutableStateOf("") }
    var pendingFile by remember { mutableStateOf<File?>(null) }

    // 从「安装未知应用」设置页返回：已授权则继续安装。
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val f = pendingFile
        pendingFile = null
        if (f != null && f.exists()) {
            installError = ""
            when (UpdateChecker.install(ctx, f)) {
                UpdateChecker.InstallState.Started -> Unit
                UpdateChecker.InstallState.NeedPermission -> installError = "尚未授予安装权限，点「安装」后请在系统设置中允许"
                UpdateChecker.InstallState.Failed -> installError = "无法调起系统安装器，请稍后重试"
            }
        }
    }

    fun requestInstall(file: File) {
        installError = ""
        when (UpdateChecker.install(ctx, file)) {
            UpdateChecker.InstallState.Started -> Unit
            UpdateChecker.InstallState.NeedPermission -> {
                pendingFile = file
                val ok = runCatching {
                    permissionLauncher.launch(
                        Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${ctx.packageName}"),
                        )
                    )
                }.isSuccess
                if (!ok) {
                    pendingFile = null
                    installError = "无法打开「安装未知应用」设置，请手动授权后重试"
                }
            }
            UpdateChecker.InstallState.Failed -> installError = "无法调起系统安装器，请稍后重试"
        }
    }

    val downloading = state.downloading
    val downloaded = state.downloaded
    val progress = state.progress
    // 强制状态下最新版仍低于最低支持版：不允许安装，否则装完依旧被强制弹窗拦住。
    val blockedBelowMin = forced && info != null &&
        AnnouncementChecker.isBelowMinimum(info.version, minimumSupportedVersion)
    LaunchedEffect(blockedBelowMin) {
        if (blockedBelowMin) {
            state.reset()
        }
    }

    // 下载完成：自动调起一次系统安装器（被公告抢占后回来不重复弹）。
    LaunchedEffect(downloaded?.absolutePath) {
        val f = downloaded
        if (f != null && f.exists() && !state.autoInstallDone) {
            state.autoInstallDone = true
            requestInstall(f)
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (forced) return@AlertDialog
            if (state.downloading) state.cancel()
            onLater()
        },
        properties = DialogProperties(
            dismissOnBackPress = !forced,
            dismissOnClickOutside = !forced,
        ),
        containerColor = p.surface.copy(alpha = 1f),
        shape = RoundedCornerShape(p.cardRadius),
        title = {
            Text(
                if (forced) "需要更新 PTU Campus" else "发现新版本 ${info!!.version}",
                fontSize = 18.sp, fontWeight = FontWeight.Bold, color = p.text,
            )
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("当前版本 ${BuildConfig.VERSION_NAME}", fontSize = 14.sp, color = p.textDim)
                    Text(
                        info?.let { "安装包 ${it.sizeText()}" }
                            ?: if (forced) "最低支持版本 ${minimumSupportedVersion.ifBlank { "—" }}" else "目标版本 ${minimumSupportedVersion.ifBlank { "最新版" }}",
                        fontSize = 14.sp, color = p.textDim,
                    )
                }
                if (forced) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        // 最新 Release 仍低于最低支持版时不把它当作目标；明确告知暂无可用安装包。
                        when {
                            info == null || blockedBelowMin -> "目标版本 暂无可用安装包（最低支持 ${minimumSupportedVersion.ifBlank { "—" }}）"
                            else -> "目标版本 ${info.version}"
                        },
                        fontSize = 14.sp, color = p.textDim,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text("更新说明", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        forced && forceMessage.isNotBlank() -> forceMessage
                        forced -> "当前版本已停止支持。为保障账号与数据安全，请更新后再继续使用。"
                        else -> info?.notes?.ifBlank { "新版本已发布。" } ?: "新版本已发布。"
                    },
                    fontSize = 16.sp, color = p.text, lineHeight = 25.sp,
                    modifier = Modifier.weight(1f, fill = false).heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
                )
                if (downloading) {
                    Spacer(Modifier.height(14.dp))
                    if (progress >= 0f) {
                        LinearProgressIndicator(
                            progress = { (progress / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (progress >= 0f) "正在下载 ${progress.toInt()}%" else "正在下载…",
                        fontSize = 14.sp, color = p.textDim,
                    )
                }
                if (checking && !downloading) {
                    Spacer(Modifier.height(14.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Text("正在连接更新服务…", fontSize = 14.sp, color = p.textDim)
                }
                if (forced && forceOffline && forceError.isNotBlank() && !checking) {
                    Spacer(Modifier.height(10.dp))
                    Text(forceError, fontSize = 14.sp, color = p.danger)
                }
                if (state.error.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(state.error, fontSize = 14.sp, color = p.danger)
                }
                if (downloaded != null && !downloading) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (installError.isBlank()) "安装包已下载完成，正在调起系统安装器…" else installError,
                        fontSize = 14.sp, lineHeight = 18.sp,
                        color = if (installError.isBlank()) p.green else p.danger,
                    )
                }
                if (forced && downloaded == null && installError.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(installError, fontSize = 14.sp, color = p.danger)
                }
            }
        },
        confirmButton = {
            when {
                forced && info == null -> Button(
                    onClick = onForcedRetry,
                    enabled = !checking,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                ) { Text(if (checking) "正在连接" else "重试连接") }
                downloading -> TextButton(onClick = { state.cancel() }) { Text("取消下载", color = p.danger) }
                downloaded != null -> Button(
                    onClick = { requestInstall(downloaded) },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                ) { Text(if (installError.isBlank()) "安装" else "重试") }
                else -> Button(
        enabled = !blockedBelowMin,
        onClick = { if (!blockedBelowMin) info?.let { state.start(ctx, it, scope) } },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
    ) { Text(if (blockedBelowMin) "暂无可用版本" else if (forced && state.error.isNotBlank()) "重试" else "立即更新") }
            }
        },
        dismissButton = {
            if (forced && !downloading && !checking &&
                (info == null || state.error.isNotBlank() || installError.isNotBlank())
            ) {
                TextButton(onClick = {
                    if (!UpdateChecker.openReleasesPage(ctx)) installError = "无法打开下载页，请检查浏览器后重试"
                }) { Text("打开下载页", fontSize = 14.sp, color = p.textDim) }
            } else if (!forced && !downloading) {
                Row {
                    TextButton(onClick = { state.reset(); onSkip() }) { Text("跳过此版本", fontSize = 14.sp, color = p.textDim) }
                    TextButton(onClick = { state.reset(); onLater() }) { Text("稍后提醒", fontSize = 14.sp, color = p.textDim) }
                }
            }
        },
    )
}
