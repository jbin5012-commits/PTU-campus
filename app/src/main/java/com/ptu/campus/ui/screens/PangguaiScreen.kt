package com.ptu.campus.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalLaundryService
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ptu.campus.pangguai.PangguaiAttachItem
import com.ptu.campus.pangguai.PangguaiCameraPolicy
import com.ptu.campus.pangguai.PangguaiClient
import com.ptu.campus.pangguai.PangguaiFavorite
import com.ptu.campus.pangguai.PangguaiFavoriteRules
import com.ptu.campus.pangguai.PangguaiGoods
import com.ptu.campus.pangguai.PangguaiLoadStatus
import com.ptu.campus.pangguai.PangguaiReserve
import com.ptu.campus.pangguai.PangguaiScan
import com.ptu.campus.pangguai.CameraGate
import com.ptu.campus.pangguai.PangguaiHealth
import com.ptu.campus.pangguai.PangguaiLastOrder
import com.ptu.campus.pangguai.PangguaiSku
import androidx.compose.material.icons.outlined.History
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.ErrorState
import com.ptu.campus.ui.GlassButton
import com.ptu.campus.ui.GlassDivider
import com.ptu.campus.ui.InfoRow
import com.ptu.campus.ui.LoadingState
import com.ptu.campus.ui.PangguaiController
import com.ptu.campus.ui.PangguaiOrderUi
import com.ptu.campus.ui.isUnlockCategory
import com.ptu.campus.ui.PangguaiUiState
import com.ptu.campus.ui.PillChip
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuDialog
import com.ptu.campus.ui.PtuStatusBadge
import com.ptu.campus.ui.PtuTextField
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.TopBar
import com.ptu.campus.pangguai.PangguaiNearbyDevice
import com.ptu.campus.pangguai.PangguaiNearbyOutcome
import com.ptu.campus.pangguai.PangguaiNearbyRules
import com.ptu.campus.pangguai.LocationGate
import com.ptu.campus.pangguai.LocationSnapshot
import com.ptu.campus.ui.PangguaiNearbyLoadStatus
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Refresh
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import com.ptu.campus.wanxiao.capture.OfficialQrDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 胖乖生活（v1.6.2）：
 * 账号与登录状态 → 相机扫码（主操作）/ 相册识码 / 粘贴链接 / 折叠的手动编码输入 →
 * 本机收藏 → 设备查询 → 规格选择 → 按设备类型解锁或下单。
 */
/**
 * 胖乖生活页。
 *
 * [showHeader] 为 false 时跳过自己的标题栏，供「洗衣房」把它与悠洗合到同一页时复用。
 */
@Composable
fun PangguaiScreen(vm: AppViewModel, onBack: () -> Unit, showHeader: Boolean = true) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val controller = vm.pangguai
    val ui = controller.ui
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var advancedOpen by rememberSaveable { mutableStateOf(false) }
    var confirmLogout by rememberSaveable { mutableStateOf(false) }
    // 相机只在一个明确的用户点击后打开，离开本页/旋转屏幕即 dispose 释放。
    var cameraOpen by remember { mutableStateOf(false) }
    var cameraPermissionRequested by rememberSaveable { mutableStateOf(false) }
    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var cameraPermissionDialog by remember { mutableStateOf<CameraGate?>(null) }
    var addFavoriteDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<PangguaiFavorite?>(null) }
    var deleteTarget by remember { mutableStateOf<PangguaiFavorite?>(null) }

    // ---------------- 附近设备：定位（1.8.3） ----------------

    var locationGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var locationAskedBefore by rememberSaveable { mutableStateOf(false) }
    // 权限框只由一个明确的用户动作（点「附近设备 · 刷新」）拉起，不在进页面时偷偷弹。
    var pendingNearbyRefresh by remember { mutableStateOf(false) }
    // 本次定位的结果/失败原因；控制器通过注入的回调读取，避免把 LocationManager 下沉到纯逻辑层。
    var lastLocation by remember { mutableStateOf<LocationSnapshot?>(null) }
    var lastLocationError by remember { mutableStateOf<PangguaiNearbyOutcome?>(null) }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        locationAskedBefore = true
        locationGranted = granted
        if (granted) {
            if (pendingNearbyRefresh) {
                pendingNearbyRefresh = false
                controller.refreshNearby()
            }
        } else {
            pendingNearbyRefresh = false
            lastLocation = null
            val activity = context.findActivity()
            val canAskAgain = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.ACCESS_FINE_LOCATION,
            )
            lastLocationError = PangguaiNearbyOutcome.PermissionDenied(
                PangguaiNearbyRules.permissionGate(
                    granted = false,
                    askedBefore = true,
                    canAskAgain = canAskAgain,
                ),
            )
            // 直接把这次失败落到卡片上：控制器这轮根本没被调用，需要主动展示原因。
            controller.refreshNearby()
        }
    }

    // 从系统设置页返回时重新读取定位权限（系统设置不会回调权限 launcher）。
    // 这里单独取一次而不是复用下方相机块的局部变量：Kotlin 局部变量必须先声明后用，
    // 而相机块在同一函数后面，跨段落共享会把它变成隐式依赖。
    val nearbyLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(nearbyLifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                locationGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        nearbyLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { nearbyLifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 控制器每轮刷新前会调用它：已有权限就地取一次坐标，没权限就返回上一次的结论让卡片显示原因。
    DisposableEffect(controller) {
        controller.nearbyLocate = {
            if (!locationGranted) {
                lastLocation = null
                val activity = context.findActivity()
                val canAskAgain = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(
                    activity,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                )
                lastLocationError = PangguaiNearbyOutcome.PermissionDenied(
                    PangguaiNearbyRules.permissionGate(
                        granted = false,
                        askedBefore = locationAskedBefore,
                        canAskAgain = canAskAgain,
                    ),
                )
                null
            } else {
                lastLocationError = null
                val snapshot = readLastKnownLocation(context)
                lastLocation = snapshot
                if (snapshot == null) {
                    lastLocationError = PangguaiNearbyOutcome.LocationFailed(
                        "系统暂时给不出位置（定位服务可能已关闭，或室内没有信号）。可以再试一次，或手动填门店号。",
                    )
                }
                snapshot
            }
        }
        controller.nearbyLocateError = { lastLocationError }
        onDispose {
            controller.nearbyLocate = null
            controller.nearbyLocateError = null
        }
    }

    // 用户点「附近设备 · 刷新」：先要权限（首次），再让控制器跑一轮。
    val requestNearby: () -> Unit = requestNearby@{
        if (!ui.loggedIn || ui.sessionLoading) return@requestNearby
        if (locationGranted) {
            controller.refreshNearby()
        } else {
            val activity = context.findActivity()
            val canAskAgain = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.ACCESS_FINE_LOCATION,
            )
            when (
                PangguaiNearbyRules.permissionGate(
                    granted = false,
                    askedBefore = locationAskedBefore,
                    canAskAgain = canAskAgain,
                )
            ) {
                LocationGate.REQUEST_PERMISSION, LocationGate.REQUEST_AGAIN -> {
                    pendingNearbyRefresh = true
                    locationAskedBefore = true
                    locationPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                }
                LocationGate.OPEN_SETTINGS -> {
                    vm.note("定位权限已被永久拒绝，可在系统设置里开启；也可以直接手动填门店号")
                    openAppSettings(context)
                }
                LocationGate.OPEN -> controller.refreshNearby()
            }
        }
    }

    val hasCamera = remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    }

    // 从系统设置页返回时重新读取相机权限（系统设置不会回调权限 launcher）。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                cameraGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        nearbyLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { nearbyLifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        cameraPermissionRequested = true
        cameraGranted = granted
        if (granted) {
            cameraOpen = true
        } else {
            val activity = context.findActivity()
            val canAskAgain = activity != null &&
                ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
            if (canAskAgain) {
                vm.note("未授予相机权限，仍可使用相册识码或粘贴二维码链接")
            } else {
                cameraPermissionDialog = CameraGate.OPEN_SETTINGS
            }
        }
    }

    val openCameraRequest: () -> Unit = openAt@{
        if (cameraOpen || ui.sessionLoading || !ui.loggedIn) return@openAt
        val activity = context.findActivity()
        val canAskAgain = activity != null &&
            ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
        when (
            PangguaiCameraPolicy.decision(
                hasCamera = hasCamera,
                granted = cameraGranted,
                permissionRequestedBefore = cameraPermissionRequested,
                canAskAgain = canAskAgain,
            )
        ) {
            CameraGate.OPEN -> cameraOpen = true
            CameraGate.REQUEST_PERMISSION -> {
                cameraPermissionRequested = true
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
            CameraGate.REQUEST_AGAIN -> cameraPermissionDialog = CameraGate.REQUEST_AGAIN
            CameraGate.OPEN_SETTINGS -> cameraPermissionDialog = CameraGate.OPEN_SETTINGS
            CameraGate.NO_CAMERA -> vm.note("此设备没有可用的相机，请使用相册识码或粘贴二维码链接")
        }
    }

    val pickQrImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val decoded = withContext(Dispatchers.IO) { decodeQrImage(context, uri) }
                if (decoded.isNullOrBlank()) {
                    vm.note("没有从图片中识别到二维码，请换一张清晰图片或直接粘贴内容")
                } else {
                    advancedOpen = false
                    controller.submitScannedCode(decoded)
                }
            }
        }
    }

    LaunchedEffect(ui.notice) {
        if (ui.notice.isNotBlank()) {
            vm.note(ui.notice)
            controller.clearNotice()
        }
    }
    LaunchedEffect(ui.loggedIn) {
        advancedOpen = false
        if (!ui.loggedIn) cameraOpen = false
    }
    BackHandler(enabled = ui.captchaVisible) { controller.cancelCaptcha() }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (showHeader) {
                TopBar("胖乖生活", onBack = onBack) {
                    Box(Modifier.padding(end = t.spacing.sm)) {
                        PtuStatusBadge("查询 · 解锁 · 下单", tint = p.accent, containerColor = p.accentSoft)
                    }
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize().imePadding(),
                contentPadding = PaddingValues(
                    start = t.spacing.page,
                    end = t.spacing.page,
                    top = t.spacing.sm,
                    bottom = t.spacing.xxl,
                ),
                verticalArrangement = Arrangement.spacedBy(t.spacing.md),
            ) {
                item(key = "pangguai_hero") { PangguaiHero() }

                when {
                    ui.sessionLoading -> {
                        item(key = "pangguai_session_loading") {
                            PtuCard(Modifier.fillMaxWidth()) { LoadingState("正在读取登录状态…") }
                        }
                    }

                    ui.loggedIn -> {
                        item(key = "pangguai_account") {
                            PangguaiAccountCard(ui, onLogout = { confirmLogout = true })
                        }
                        item(key = "pangguai_nearby") {
                            PangguaiNearbyCard(
                                ui = ui,
                                controller = controller,
                                onRefresh = requestNearby,
                                onOpenSettings = { openAppSettings(context) },
                            )
                        }
                        item(key = "pangguai_scan") {
                            PangguaiScanCard(
                                ui = ui,
                                controller = controller,
                                advancedOpen = advancedOpen,
                                onToggleAdvanced = { advancedOpen = !advancedOpen },
                                onOpenCamera = openCameraRequest,
                                onPickImage = { pickQrImage.launch("image/*") },
                                onPaste = {
                                    val clip = clipboard.getText()?.text?.trim().orEmpty()
                                    if (clip.isBlank()) {
                                        vm.note("剪贴板里没有文本内容")
                                    } else {
                                        controller.setLookupMode(null)
                                        controller.updateLookupInput(clip.take(2048))
                                        vm.note("已粘贴到输入框，点击「查询设备」开始识别")
                                    }
                                },
                            )
                        }
                        item(key = "pangguai_favorites") {
                            PangguaiFavoritesCard(
                                ui = ui,
                                onLookup = controller::lookupFavorite,
                                onRename = { renameTarget = it },
                                onDelete = { deleteTarget = it },
                            )
                        }

                        val device = ui.device
                        if (device.lookupBusy) {
                            item(key = "pangguai_lookup_loading") {
                                PtuCard(Modifier.fillMaxWidth()) { LoadingState("正在识别设备…") }
                            }
                        }
                        if (ui.lookupInputError.isNotBlank()) {
                            item(key = "pangguai_lookup_input_error") {
                                InlineNotice(
                                    text = ui.lookupInputError,
                                    tint = p.danger,
                                    background = p.dangerSoft,
                                    icon = Icons.Outlined.ErrorOutline,
                                )
                            }
                        }
                        if (device.lookupError.isNotBlank() && !device.lookupBusy) {
                            item(key = "pangguai_lookup_error") {
                                PtuCard(Modifier.fillMaxWidth()) {
                                    ErrorState(
                                        message = device.lookupError,
                                        onRetry = { controller.lookup() },
                                        title = "设备识别失败",
                                    )
                                }
                            }
                        }
                        device.scan?.let { scan ->
                            item(key = "pangguai_scan_result") {
                                val favorite = ui.favorites.firstOrNull {
                                    it.key == device.lookupKey && it.value == device.lookupValue
                                }
                                PangguaiScanSummary(
                                    scan = scan,
                                    lookupKey = device.lookupKey,
                                    favorite = favorite,
                                    onAddFavorite = { addFavoriteDialog = true },
                                    onRemoveFavorite = { favorite?.let { controller.removeFavorite(it.id) } },
                                )
                            }
                            item(key = "pangguai_details_${device.detailsStatus.name}") {
                                PangguaiDetailsSection(
                                    status = device.detailsStatus,
                                    goods = device.goods,
                                    error = device.detailsError,
                                    onRetry = controller::retryDetails,
                                    onOpenOrder = { controller.openOrder() },
                                    orderOpen = ui.order.open,
                                )
                            }
                            if (ui.order.open) {
                                item(key = "pangguai_order") {
                                    PangguaiOrderPanelCard(ui = ui, controller = controller)
                                }
                            }
                            item(key = "pangguai_status_${device.statusStatus.name}") {
                                PangguaiStatusSection(
                                    status = device.statusStatus,
                                    health = device.health,
                                    lastOrder = device.lastOrder,
                                    error = device.statusError,
                                    onRetry = controller::retryStatus,
                                )
                            }
                            item(key = "pangguai_attachments_${device.attachmentsStatus.name}") {
                                PangguaiAttachmentsSection(
                                    status = device.attachmentsStatus,
                                    items = device.attachments,
                                    error = device.attachmentsError,
                                    onRetry = controller::retryAttachments,
                                )
                            }
                            item(key = "pangguai_reserves_${device.reservesStatus.name}") {
                                PangguaiReservesSection(
                                    status = device.reservesStatus,
                                    items = device.reserves,
                                    error = device.reservesError,
                                    onRetry = controller::retryReserves,
                                )
                            }
                        }
                    }

                    else -> {
                        if (ui.sessionLoadFailed) {
                            item(key = "pangguai_session_error") {
                                PtuCard(Modifier.fillMaxWidth()) {
                                    ErrorState(
                                        message = "本机登录凭证暂时无法读取（系统密钥库可能暂时不可用）。原凭证未被修改，可重试读取；也可以直接在当前页面重新登录。",
                                        onRetry = { controller.retryLoadSession() },
                                        title = "登录状态读取失败",
                                        retryLabel = "重试读取",
                                    )
                                }
                            }
                        }
                        item(key = "pangguai_login") {
                            PangguaiLoginCard(ui, controller)
                        }
                    }
                }

                item(key = "pangguai_footer") {
                    Text(
                        text = "胖乖生活为独立第三方服务，接口与设备可用性可能随官方版本调整。" +
                            "解锁/下单请求会真实影响设备与账户，提交前请核对规格与支付方式。",
                        fontSize = t.type.caption,
                        lineHeight = 18.sp,
                        color = p.textDim,
                    )
                }
            }
        }

        if (ui.captchaVisible) {
            key(ui.captchaAttempt) {
                PangguaiCaptchaOverlay(
                    ready = ui.captchaReady,
                    onReady = { controller.onCaptchaReady() },
                    onVerify = { ticket -> controller.submitCaptcha(ticket) },
                    onClose = { controller.cancelCaptcha() },
                    onError = { controller.onCaptchaUnavailable() },
                    onCancel = { controller.cancelCaptcha() },
                    onReload = { controller.reloadCaptcha() },
                )
            }
        }

        if (cameraOpen && ui.loggedIn) {
            PangguaiCameraScanner(
                onDecoded = { raw ->
                    cameraOpen = false
                    advancedOpen = false
                    controller.submitScannedCode(raw)
                },
                onCancel = { cameraOpen = false },
                onError = { message -> if (message.isNotBlank()) vm.note(message) },
            )
        }
    }

    if (confirmLogout) {
        PtuDialog(
            onDismissRequest = { confirmLogout = false },
            title = "退出胖乖生活？",
            text = "将清除本机保存的登录凭证、当前设备查询结果和内存中的收藏。本机收藏记录仍按账号隔离保存在这台设备上，下次登录同一账号可继续使用；再次使用需要重新短信验证码登录。",
            confirmLabel = "退出登录",
            onConfirm = {
                confirmLogout = false
                cameraOpen = false
                controller.logout()
            },
        )
    }

    if (cameraPermissionDialog == CameraGate.REQUEST_AGAIN) {
        PtuDialog(
            onDismissRequest = { cameraPermissionDialog = null },
            title = "需要相机权限",
            text = "扫描设备二维码需要使用相机。相机只会在你点击「扫描设备二维码」后开启，识别到内容即关闭；也可以继续使用相册识码或粘贴链接。",
            confirmLabel = "继续授权",
            onConfirm = {
                cameraPermissionDialog = null
                cameraPermissionRequested = true
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            },
            dismissLabel = "暂不授权",
        )
    }

    if (cameraPermissionDialog == CameraGate.OPEN_SETTINGS) {
        PtuDialog(
            onDismissRequest = { cameraPermissionDialog = null },
            title = "相机权限已被拒绝",
            text = "可以在系统设置中为本应用开启相机权限，然后返回本页再次扫描。也可以直接使用相册识码或粘贴二维码链接。",
            confirmLabel = "去设置",
            onConfirm = {
                cameraPermissionDialog = null
                openAppSettings(context)
            },
            dismissLabel = "取消",
        )
    }

    if (addFavoriteDialog) {
        PangguaiFavoriteNameDialog(
            title = "收藏设备",
            initial = "",
            confirmLabel = "收藏",
            onDismiss = { addFavoriteDialog = false },
            onConfirm = { name ->
                addFavoriteDialog = false
                controller.addFavorite(name)
            },
        )
    }

    renameTarget?.let { target ->
        PangguaiFavoriteNameDialog(
            title = "重命名收藏",
            initial = target.name,
            confirmLabel = "保存",
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                renameTarget = null
                controller.renameFavorite(target.id, name)
            },
        )
    }

    deleteTarget?.let { target ->
        PtuDialog(
            onDismissRequest = { deleteTarget = null },
            title = "取消收藏？",
            text = "将删除收藏「${target.displayName}」。仅删除这台设备上的收藏记录，不会影响你的胖乖账号或设备。",
            confirmLabel = "删除",
            onConfirm = {
                deleteTarget = null
                controller.removeFavorite(target.id)
            },
        )
    }
}

// ---------------- 引导与登录 ----------------

@Composable
private fun PangguaiHero() {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(t.spacing.md),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(t.radii.medium))
                    .background(p.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.LocalLaundryService,
                    contentDescription = null,
                    tint = p.accent,
                    modifier = Modifier.size(24.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "饮水 · 洗烘 · 校园设备",
                    color = p.text,
                    fontSize = t.type.section,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "登录后扫描设备二维码查看设备详情，并按设备类型解锁或下单。",
                    color = p.textDim,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                )
            }
        }
        Spacer(Modifier.height(t.spacing.md))
        InlineNotice(
            text = "解锁 / 下单已开放。请先扫描设备二维码，再到设备详情卡片下方点击「解锁 / 下单」。",
            tint = p.accent,
            background = p.surfaceAlt,
            icon = Icons.Outlined.Info,
        )
    }
}

@Composable
private fun PangguaiLoginCard(ui: PangguaiUiState, controller: PangguaiController) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth()) {
        Text(
            "手机号登录",
            color = p.text,
            fontSize = t.type.section,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "使用胖乖生活账号，通过短信验证码登录。出现安全验证时，请按页面提示手动拖动滑块；通过后会自动发送短信，再输入短信验证码。",
            color = p.textDim,
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
        Spacer(Modifier.height(t.spacing.sm))
        InlineNotice(
            text = "未在胖乖生活注册过的手机号登录时，官方接口可能自动为你创建一个新账号，请确认手机号属于你本人。",
            tint = p.amber,
            background = p.amberSoft,
            icon = Icons.Outlined.WarningAmber,
        )
        if (ui.error.isNotBlank()) {
            Spacer(Modifier.height(t.spacing.sm))
            InlineNotice(
                text = ui.error,
                tint = p.danger,
                background = p.dangerSoft,
                icon = Icons.Outlined.ErrorOutline,
            )
        }
        Spacer(Modifier.height(t.spacing.md))
        PtuTextField(
            value = ui.phoneInput,
            onValueChange = controller::updatePhone,
            label = "手机号",
            placeholder = "请输入 11 位手机号",
            enabled = !ui.busy && !ui.captchaVisible,
            leadingIcon = { Icon(Icons.Outlined.PhoneAndroid, contentDescription = null, tint = p.textDim) },
        )
        if (ui.smsSentTo.isNotBlank()) {
            Spacer(Modifier.height(t.spacing.sm))
            PtuTextField(
                value = ui.codeInput,
                onValueChange = controller::updateCode,
                label = "短信验证码",
                placeholder = "请输入短信验证码",
                enabled = !ui.busy,
                leadingIcon = { Icon(Icons.Outlined.Sms, contentDescription = null, tint = p.textDim) },
            )
        }
        if (ui.busy) {
            Spacer(Modifier.height(t.spacing.md))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = p.accent,
                    strokeWidth = 2.dp,
                )
                Text(ui.busyLabel, color = p.textDim, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(t.spacing.md))
        GlassButton(
            text = when {
                ui.smsSentTo.isBlank() -> "获取验证码"
                ui.smsCooldown > 0 -> "重新获取（${ui.smsCooldown}s）"
                else -> "重新获取验证码"
            },
            onClick = { controller.requestSms() },
            enabled = !ui.busy && ui.smsCooldown == 0 && !ui.captchaVisible,
            modifier = Modifier.fillMaxWidth(),
        )
        if (ui.smsSentTo.isNotBlank()) {
            Spacer(Modifier.height(t.spacing.sm))
            GlassButton(
                text = if (ui.busy) "请稍候…" else "登录",
                onClick = { controller.verifySms() },
                enabled = !ui.busy && ui.codeInput.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(t.spacing.md))
        Text(
            "短信验证码仅用于本次登录，不会保存；登录凭证与手机号由系统密钥库加密后保存在本机，退出登录时清除。",
            color = p.textDim,
            fontSize = t.type.caption,
            lineHeight = 18.sp,
        )
    }
}

@Composable
private fun PangguaiAccountCard(ui: PangguaiUiState, onLogout: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(t.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(t.radii.medium))
                    .background(p.greenSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.AccountCircle, contentDescription = null, tint = p.green, modifier = Modifier.size(23.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("胖乖账号", color = p.text, fontSize = t.type.body, fontWeight = FontWeight.SemiBold)
                Text(ui.maskedPhone, color = p.textDim, fontSize = 13.sp)
            }
            PtuStatusBadge("已登录", tint = p.green, containerColor = p.greenSoft, icon = Icons.Outlined.CheckCircle)
        }
        Spacer(Modifier.height(t.spacing.sm))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "凭证已加密保存在本机",
                color = p.textDim,
                fontSize = t.type.caption,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onLogout,
                modifier = Modifier.heightIn(min = t.spacing.touch),
            ) {
                Text("退出登录", color = p.danger, fontSize = 13.sp)
            }
        }
    }
}

// ---------------- 附近设备 ----------------

/**
 * 读一次系统位置：先要最后一个已知位置，没有再等一次单次更新。
 *
 * 只在前台、只在用户动作之后调用，`minTime/maxTime` 都设为 0 表示「要一次就走」，
 * 不注册后台定位、不申请 `ACCESS_BACKGROUND_LOCATION`。整体用 [withTimeoutOrNull] 兜底：
 * 室内/无信号时系统可能永远不回调，界面不能因此一直转圈。
 *
 * 调用方负责保证已经持有定位权限；这里不做权限判断，权限判断集中在页面与
 * [PangguaiNearbyRules.permissionGate]，避免两处各判一次、结论不一致。
 */
private suspend fun readLastKnownLocation(context: Context): LocationSnapshot? {
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    // 1) 先看缓存：定位服务已关闭时 `getLastKnownLocation` 仍然可能给出上一次的位置。
    for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
        try {
            if (!manager.isProviderEnabled(provider)) continue
            val last = manager.getLastKnownLocation(provider) ?: continue
            LocationSnapshot.fromLocation(last)?.let { return it }
        } catch (_: SecurityException) {
            return null
        } catch (_: IllegalArgumentException) {
            // 少数机型在没有该 provider 时会抛 IllegalArgumentException，换下一个。
        }
    }
    // 2) 缓存为空：等一次实时更新，最多 8 秒。
    return withTimeoutOrNull(8_000L) {
        suspendCancellableCoroutine { cont ->
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    manager.removeUpdates(this)
                    if (cont.isActive) cont.resume(LocationSnapshot.fromLocation(location))
                }

                // API 28 之前没有这两个默认实现，必须显式覆盖成空实现，否则老系统上会崩。
                @Deprecated("Android 10 之前的状态回调")
                override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit

                override fun onProviderEnabled(provider: String) = Unit

                override fun onProviderDisabled(provider: String) = Unit
            }
            try {
                // LocationManager 的回调必须带 Looper；这里用主线程 Looper，回调里只做取值+resume。
                val looper = Looper.getMainLooper()
                manager.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    0L,
                    0f,
                    listener,
                    looper,
                )
            } catch (_: SecurityException) {
                if (cont.isActive) cont.resume(null)
                return@suspendCancellableCoroutine
            } catch (_: IllegalArgumentException) {
                if (cont.isActive) cont.resume(null)
                return@suspendCancellableCoroutine
            }
            cont.invokeOnCancellation { manager.removeUpdates(listener) }
        }
    }
}

/**
 * 「附近设备」卡片。
 *
 * 先讲清楚一件事：胖乖接口没有「按坐标找门店」的能力（见 `pangguai_api.json →
 * supplementary_endpoints` 分组「门店/附近设备」，每一项都要 `shopId`），所以这里展示的是
 * 「你能查到的门店里有哪些设备」，距离只在服务端真的返回了坐标时才显示。
 * 卡片文案必须让用户看懂这一点，否则「附近」两个字会给出一个查不到的承诺。
 */
@Composable
private fun PangguaiNearbyCard(
    ui: PangguaiUiState,
    controller: PangguaiController,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val nearby = ui.nearby

    // 首次进入懒加载一次：只在本卡片第一次组合时触发，之后交给刷新按钮；
    // 控制器内部按 job 去重，所以「进入页面」和「用户点刷新」撞在一起也只跑一轮。
    LaunchedEffect(Unit) {
        if (ui.loggedIn && nearby.status == PangguaiNearbyLoadStatus.IDLE) onRefresh()
    }

    PtuCard(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
        ) {
            Icon(Icons.Outlined.MyLocation, contentDescription = null, tint = p.accent, modifier = Modifier.size(20.dp))
            Text(
                "附近设备",
                color = p.text,
                fontSize = t.type.section,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            if (nearby.devices.isNotEmpty()) {
                PtuStatusBadge("${nearby.devices.size} 台", tint = p.accent, containerColor = p.accentSoft)
            }
            IconButton(onClick = onRefresh, enabled = !nearby.loading) {
                Icon(
                    Icons.Outlined.Refresh,
                    contentDescription = "刷新附近设备",
                    tint = if (nearby.loading) p.textDim else p.accent,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "胖乖接口不支持「按坐标找门店」，这里列出你扫码过的门店设备；" +
                "有定位时按距离从近到远排序并显示距离，没有定位就按门店返回顺序展示。",
            color = p.textDim,
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
        Spacer(Modifier.height(t.spacing.sm))

        when {
            nearby.loading -> LoadingState("正在查找附近设备…")

            nearby.status == PangguaiNearbyLoadStatus.ERROR -> {
                // 权限被拒给「去设置」，其余给「重试」——两种失败用户能做的事不同。
                if (nearby.gate == LocationGate.OPEN_SETTINGS && nearby.devices.isEmpty()) {
                    ErrorState(
                        title = "未获取定位权限",
                        message = nearby.error,
                        onRetry = onOpenSettings,
                        retryLabel = "去设置开启",
                    )
                } else {
                    ErrorState(
                        title = "暂时查不到附近设备",
                        message = nearby.error,
                        onRetry = onRefresh,
                        retryLabel = "重试",
                    )
                }
            }

            nearby.devices.isEmpty() -> {
                Text(
                    nearby.note.ifBlank {
                        if (nearby.attempted) {
                            "没有查到设备。可以先去设备旁扫一次二维码，或手动填入门店号。"
                        } else {
                            "点击右上角刷新，开始查找附近设备。"
                        }
                    },
                    color = p.textDim,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            }

            else -> {
                nearby.devices.forEachIndexed { index, device ->
                    if (index > 0) GlassDivider(Modifier.padding(horizontal = t.spacing.xs))
                    PangguaiNearbyRow(
                        device = device,
                        origin = nearby.origin,
                        onClick = { controller.lookupNearbyDevice(device) },
                    )
                }
                if (nearby.note.isNotBlank()) {
                    Spacer(Modifier.height(t.spacing.xs))
                    Text(nearby.note, color = p.textDim, fontSize = t.type.caption, lineHeight = 18.sp)
                }
            }
        }

        // 没有位置时的退路：手填门店号。这样即使一直拒绝定位权限，卡片也不是死路。
        Spacer(Modifier.height(t.spacing.xs))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = t.spacing.touch)
                .clip(RoundedCornerShape(t.spacing.sm))
                .clickable(onClick = controller::toggleNearbyManualShop),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                if (nearby.manualShopOpen) "收起「手动填门店号」" else "没有定位？手动填门店号",
                color = p.accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.width(2.dp))
            Icon(
                imageVector = if (nearby.manualShopOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = p.accent,
                modifier = Modifier.size(20.dp),
            )
        }
        if (nearby.manualShopOpen) {
            Text(
                "门店号可从设备二维码或门店铭牌上找到，一般是纯数字，例如 1234。",
                color = p.textDim,
                fontSize = t.type.caption,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(t.spacing.sm))
            PtuTextField(
                value = nearby.manualShop,
                onValueChange = controller::updateNearbyManualShop,
                label = "门店号",
                placeholder = "请输入数字门店号",
                singleLine = true,
                isError = nearby.manualShopError.isNotBlank(),
            )
            if (nearby.manualShopError.isNotBlank()) {
                Spacer(Modifier.height(t.spacing.xs))
                Text(nearby.manualShopError, color = p.danger, fontSize = t.type.caption)
            }
            Spacer(Modifier.height(t.spacing.sm))
            GlassButton(
                text = if (nearby.loading) "查询中…" else "查询该门店设备",
                onClick = controller::applyNearbyManualShop,
                enabled = !nearby.loading && nearby.manualShop.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * 附近设备的一行。
 *
 * 只显示服务端真的给了的东西：没给类别就不写类别、没给在线状态就不写状态、
 * 没有坐标就没有距离。留白比编一个好看的值更诚实，也不会让用户按错误信息去跑一趟。
 */
@Composable
private fun PangguaiNearbyRow(
    device: PangguaiNearbyDevice,
    origin: com.ptu.campus.pangguai.PangguaiNearbyOrigin?,
    onClick: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val distance = remember(device, origin) { device.distanceText(origin) }
    val category = device.categoryLabel
    val secondary = buildList {
        if (category.isNotBlank()) add(category)
        if (device.shopName.isNotBlank()) add(device.shopName)
        if (device.shopName.isBlank() && device.shopId.isNotBlank()) add("门店 ${device.shopId}")
        if (device.statusText.isNotBlank()) add(device.statusText)
    }.joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = t.spacing.touch)
            .clip(RoundedCornerShape(t.radii.medium))
            .clickable(onClick = onClick)
            .padding(vertical = t.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(start = t.spacing.xs),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                device.displayName,
                color = p.text,
                fontSize = t.type.body,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (secondary.isNotBlank()) {
                Text(
                    secondary,
                    color = p.textDim,
                    fontSize = t.type.caption,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // 在线状态只在服务端明确给布尔值时才出现，不给就不写「未知」占位。
        device.online?.let { online ->
            PtuStatusBadge(
                text = if (online) "在线" else "离线",
                tint = if (online) p.green else p.textDim,
                containerColor = if (online) p.greenSoft else p.chipBg,
            )
            Spacer(Modifier.width(t.spacing.xs))
        }
        if (distance.isNotBlank()) {
            Text(distance, color = p.accent, fontSize = t.type.caption, fontWeight = FontWeight.SemiBold)
        }
        Icon(
            Icons.Outlined.ExpandMore,
            contentDescription = "查看 ${device.displayName}",
            tint = p.textDim,
            modifier = Modifier.size(20.dp),
        )
    }
}

// ---------------- 识别设备（相机为主操作） ----------------

@Composable
private fun PangguaiScanCard(
    ui: PangguaiUiState,
    controller: PangguaiController,
    advancedOpen: Boolean,
    onToggleAdvanced: () -> Unit,
    onOpenCamera: () -> Unit,
    onPickImage: () -> Unit,
    onPaste: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val device = ui.device
    val mode = ui.lookupMode
    val modeLabel = mode?.let { if (it == "goodsId") "商品 ID" else it }

    PtuCard(Modifier.fillMaxWidth()) {
        Text("识别设备", color = p.text, fontSize = t.type.section, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            "请扫描设备身上的胖乖二维码。也可以从相册选图、粘贴二维码链接，或在下方手动输入设备编码。",
            color = p.textDim,
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
        Spacer(Modifier.height(t.spacing.md))

        GlassButton(
            text = "扫描设备二维码",
            onClick = onOpenCamera,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(t.spacing.sm))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PangguaiOutlineButton(
                text = "相册识别",
                icon = Icons.Outlined.PhotoLibrary,
                onClick = onPickImage,
                modifier = Modifier.weight(1f),
            )
            PangguaiOutlineButton(
                text = "粘贴链接",
                icon = Icons.Outlined.ContentPaste,
                onClick = onPaste,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(t.spacing.md))

        PtuTextField(
            value = ui.lookupInput,
            onValueChange = controller::updateLookupInput,
            label = if (modeLabel == null) "设备二维码链接 / 二维码内容" else "设备编码（$modeLabel）",
            placeholder = if (modeLabel == null) "粘贴胖乖设备二维码链接" else "请输入 $modeLabel 对应的设备编码",
            singleLine = false,
            isError = ui.lookupInputError.isNotBlank() || device.lookupError.isNotBlank(),
            leadingIcon = { Icon(Icons.Outlined.QrCode2, contentDescription = null, tint = p.textDim) },
        )
        Spacer(Modifier.height(t.spacing.sm))

        GlassButton(
            text = if (device.lookupBusy) "查询中…" else "查询设备",
            onClick = { controller.lookup() },
            enabled = !device.lookupBusy && ui.lookupInput.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(t.spacing.xs))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = t.spacing.touch)
                .clip(RoundedCornerShape(t.spacing.sm))
                .clickable(onClick = onToggleAdvanced),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("手动输入设备编码（高级）", color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(2.dp))
            Icon(
                imageVector = if (advancedOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = if (advancedOpen) "收起高级输入" else "展开高级输入",
                tint = p.accent,
                modifier = Modifier.size(20.dp),
            )
        }

        if (advancedOpen) {
            Text(
                "选择设备字段后，在上方输入框填写对应的原始编码。不确定时保持「自动识别」，粘贴完整二维码链接即可。",
                color = p.textDim,
                fontSize = t.type.caption,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(t.spacing.sm))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
            ) {
                PillChip(
                    text = "自动识别",
                    selected = mode == null,
                    onClick = { controller.setLookupMode(null) },
                )
                PangguaiClient.SCAN_KEYS.forEach { key ->
                    PillChip(
                        text = if (key == "goodsId") "商品 ID" else key,
                        selected = mode == key,
                        onClick = { controller.setLookupMode(key) },
                    )
                }
            }
            Spacer(Modifier.height(t.spacing.xs))
        }

        Spacer(Modifier.height(t.spacing.sm))
        Text(
            "自动识别读取二维码中的设备参数；手动输入时请先选择对应字段。切换字段或修改编码会取消正在进行的查询并清空旧结果。",
            color = p.textDim,
            fontSize = t.type.caption,
            lineHeight = 18.sp,
        )
    }
}

@Composable
private fun PangguaiOutlineButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = t.spacing.touch),
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, p.line),
        contentPadding = PaddingValues(horizontal = t.spacing.sm),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = Color.Transparent,
            contentColor = p.accent,
            disabledContentColor = p.textDim,
        ),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------- 收藏设备 ----------------

@Composable
private fun PangguaiFavoritesCard(
    ui: PangguaiUiState,
    onLookup: (PangguaiFavorite) -> Unit,
    onRename: (PangguaiFavorite) -> Unit,
    onDelete: (PangguaiFavorite) -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
        ) {
            Icon(Icons.Outlined.StarBorder, contentDescription = null, tint = p.accent, modifier = Modifier.size(20.dp))
            Text("收藏设备", color = p.text, fontSize = t.type.section, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (ui.favorites.isNotEmpty()) {
                PtuStatusBadge("${ui.favorites.size} 台", tint = p.accent, containerColor = p.accentSoft)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "仅保存在本机，按胖乖账号隔离；不保存完整二维码链接。点击收藏的设备即可重新查询。",
            color = p.textDim,
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
        when {
            ui.favoritesLoading -> {
                LoadingState("正在读取本机收藏…")
            }
            ui.favorites.isEmpty() -> {
                Spacer(Modifier.height(t.spacing.sm))
                Text(
                    "还没有收藏设备。成功识别设备后，可在结果卡片里点击「收藏设备」，也可以给设备起个好记的名字。",
                    color = p.textDim,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            }
            else -> {
                Spacer(Modifier.height(t.spacing.xs))
                ui.favorites.forEachIndexed { index, favorite ->
                    if (index > 0) GlassDivider(Modifier.padding(horizontal = t.spacing.xs))
                    PangguaiFavoriteRow(favorite, onLookup, onRename, onDelete)
                }
            }
        }
    }
}

@Composable
private fun PangguaiFavoriteRow(
    favorite: PangguaiFavorite,
    onLookup: (PangguaiFavorite) -> Unit,
    onRename: (PangguaiFavorite) -> Unit,
    onDelete: (PangguaiFavorite) -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = t.spacing.touch)
            .clip(RoundedCornerShape(t.radii.medium))
            .clickable { onLookup(favorite) }
            .padding(vertical = t.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(start = t.spacing.xs),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                favorite.displayName,
                color = p.text,
                fontSize = t.type.body,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${keyLabel(favorite.key)} · ${PangguaiFavoriteRules.maskValue(favorite.value)}",
                color = p.textDim,
                fontSize = t.type.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = { onRename(favorite) }) {
            Icon(Icons.Outlined.Edit, contentDescription = "重命名 ${favorite.displayName}", tint = p.textDim)
        }
        IconButton(onClick = { onDelete(favorite) }) {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除 ${favorite.displayName}", tint = p.danger)
        }
    }
}

@Composable
private fun PangguaiFavoriteNameDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    var name by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(t.radii.sheet),
        containerColor = p.surface,
        titleContentColor = p.text,
        textContentColor = p.textDim,
        title = { Text(title, color = p.text) },
        text = {
            Column {
                Text(
                    "给设备起个好记的名字（可选）。留空会使用默认名称：字段类型与脱敏后的设备编码。最多 ${PangguaiFavoriteRules.MAX_NAME_LENGTH} 个字符。",
                    color = p.textDim,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
                Spacer(Modifier.height(t.spacing.sm))
                PtuTextField(
                    value = name,
                    onValueChange = { name = it.take(PangguaiFavoriteRules.MAX_NAME_LENGTH) },
                    label = "收藏名称（可选）",
                    placeholder = "例如：三号楼洗衣机",
                    leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null, tint = p.textDim) },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name) },
                modifier = Modifier.heightIn(min = t.spacing.touch),
            ) {
                Text(confirmLabel, color = p.accent)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = t.spacing.touch),
            ) {
                Text("取消", color = p.textDim)
            }
        },
    )
}

// ---------------- 设备查询结果 ----------------

@Composable
private fun PangguaiScanSummary(
    scan: PangguaiScan,
    lookupKey: String,
    favorite: PangguaiFavorite?,
    onAddFavorite: () -> Unit,
    onRemoveFavorite: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(t.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(t.radii.medium))
                    .background(p.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, tint = p.accent, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    scan.categoryName.ifBlank { "已识别设备" },
                    color = p.text,
                    fontSize = t.type.section,
                    fontWeight = FontWeight.SemiBold,
                )
                Text("设备编号 ${scan.id}", color = p.textDim, fontSize = t.type.caption)
            }
        }
        Spacer(Modifier.height(t.spacing.sm))
        InfoRow(Icons.Outlined.Tag, "识别方式：${keyLabel(lookupKey)}")
        if (scan.categoryCode.isNotBlank()) {
            InfoRow(Icons.Outlined.Sell, "品类编码：${scan.categoryCode}")
        }
        if (scan.shopId.isNotBlank() && scan.shopId != "0") {
            InfoRow(Icons.Outlined.Storefront, "门店编号：${scan.shopId}")
        }
        if (scan.shopCanReserve) {
            InfoRow(Icons.Outlined.EventAvailable, "该门店支持预约")
        }
        Spacer(Modifier.height(t.spacing.sm))
        GlassDivider()
        Spacer(Modifier.height(t.spacing.sm))
        if (favorite != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
            ) {
                PtuStatusBadge(
                    "已收藏",
                    tint = p.accent,
                    containerColor = p.accentSoft,
                    icon = Icons.Outlined.Star,
                )
                Text(
                    favorite.displayName,
                    color = p.textDim,
                    fontSize = t.type.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onRemoveFavorite,
                    modifier = Modifier.heightIn(min = t.spacing.touch),
                ) {
                    Text("取消收藏", color = p.danger, fontSize = 13.sp)
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
            ) {
                Text(
                    "下次可直接从本机收藏重新查询",
                    color = p.textDim,
                    fontSize = t.type.caption,
                    modifier = Modifier.weight(1f),
                )
                PangguaiOutlineButton(
                    text = "收藏设备",
                    icon = Icons.Outlined.StarBorder,
                    onClick = onAddFavorite,
                )
            }
        }
    }
}

@Composable
private fun PangguaiDetailsSection(
    status: PangguaiLoadStatus,
    goods: PangguaiGoods?,
    error: String,
    onRetry: () -> Unit,
    onOpenOrder: () -> Unit = {},
    orderOpen: Boolean = false,
) {
    if (status == PangguaiLoadStatus.IDLE) return
    val t = PtuTheme.tokens
    val p = PtuTheme.palette
    Column(Modifier.fillMaxWidth()) {
        SectionLabel("设备详情")
        when (status) {
            PangguaiLoadStatus.LOADING -> PtuCard(Modifier.fillMaxWidth()) {
                LoadingState("正在读取设备详情…")
            }
            PangguaiLoadStatus.ERROR -> PtuCard(Modifier.fillMaxWidth()) {
                ErrorState(
                    title = "设备详情读取失败",
                    message = error.ifBlank { "服务暂时不可用，请稍后重试" },
                    onRetry = onRetry,
                    retryLabel = "重试详情",
                )
            }
            PangguaiLoadStatus.LOADED -> if (goods == null) {
                PtuCard(Modifier.fillMaxWidth()) {
                    Text("接口未返回设备详情。", color = p.textDim, fontSize = 13.sp)
                }
            } else {
                PangguaiGoodsCard(goods)
                Spacer(Modifier.height(t.spacing.sm))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    PangguaiOutlineButton(
                        text = if (orderOpen) "解锁/下单面板已打开" else "解锁 / 下单",
                        icon = if (orderOpen) Icons.Outlined.CheckCircle else Icons.Outlined.Bolt,
                        onClick = onOpenOrder,
                        enabled = !orderOpen && goods.goodsId.isNotBlank(),
                    )
                }
                val announcement = remember(goods.announcementContent) {
                    announcementText(goods.announcementContent)
                }
                if (announcement.isNotBlank()) {
                    Spacer(Modifier.height(t.spacing.md))
                    PangguaiAnnouncement(announcement)
                }
            }
            PangguaiLoadStatus.IDLE -> Unit
        }
    }
}

@Composable
private fun PangguaiAttachmentsSection(
    status: PangguaiLoadStatus,
    items: List<PangguaiAttachItem>,
    error: String,
    onRetry: () -> Unit,
) {
    if (status == PangguaiLoadStatus.IDLE) return
    val p = PtuTheme.palette
    Column(Modifier.fillMaxWidth()) {
        SectionLabel("可选附加项")
        when (status) {
            PangguaiLoadStatus.LOADING -> PtuCard(Modifier.fillMaxWidth()) {
                LoadingState("正在读取可选附加项…")
            }
            PangguaiLoadStatus.ERROR -> PtuCard(Modifier.fillMaxWidth()) {
                ErrorState(
                    title = "附加项读取失败",
                    message = error.ifBlank { "服务暂时不可用，请稍后重试" },
                    onRetry = onRetry,
                    retryLabel = "重试附加项",
                )
            }
            PangguaiLoadStatus.LOADED -> if (items.isEmpty()) {
                PtuCard(Modifier.fillMaxWidth()) {
                    Text("接口未返回可选附加项。", color = p.textDim, fontSize = 13.sp)
                }
            } else {
                PangguaiAttachments(items)
            }
            PangguaiLoadStatus.IDLE -> Unit
        }
    }
}

@Composable
private fun PangguaiReservesSection(
    status: PangguaiLoadStatus,
    items: List<PangguaiReserve>,
    error: String,
    onRetry: () -> Unit,
) {
    if (status == PangguaiLoadStatus.IDLE) return
    val p = PtuTheme.palette
    Column(Modifier.fillMaxWidth()) {
        SectionLabel("可预约服务")
        when (status) {
            PangguaiLoadStatus.LOADING -> PtuCard(Modifier.fillMaxWidth()) {
                LoadingState("正在读取可预约服务…")
            }
            PangguaiLoadStatus.ERROR -> PtuCard(Modifier.fillMaxWidth()) {
                ErrorState(
                    title = "可预约服务读取失败",
                    message = error.ifBlank { "服务暂时不可用，请稍后重试" },
                    onRetry = onRetry,
                    retryLabel = "重试预约服务",
                )
            }
            PangguaiLoadStatus.LOADED -> if (items.isEmpty()) {
                PtuCard(Modifier.fillMaxWidth()) {
                    Text("接口未返回可预约服务。", color = p.textDim, fontSize = 13.sp)
                }
            } else {
                PangguaiReserves(items)
            }
            PangguaiLoadStatus.IDLE -> Unit
        }
    }
}

/**
 * 设备状态：健康检查 + 上次使用记录。
 *
 * 两个结论分开呈现——健康检查失败会让整节进入错误态并可重试，
 * 上次订单只是补充信息，拿不到就整行不显示，不干扰「设备是否可用」这一判断。
 */
@Composable
private fun PangguaiStatusSection(
    status: PangguaiLoadStatus,
    health: PangguaiHealth?,
    lastOrder: PangguaiLastOrder?,
    error: String,
    onRetry: () -> Unit,
) {
    if (status == PangguaiLoadStatus.IDLE) return
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Column(Modifier.fillMaxWidth()) {
        SectionLabel("设备状态")
        when (status) {
            PangguaiLoadStatus.LOADING -> PtuCard(Modifier.fillMaxWidth()) {
                LoadingState("正在检查设备状态…")
            }
            PangguaiLoadStatus.ERROR -> PtuCard(Modifier.fillMaxWidth()) {
                ErrorState(
                    title = "设备状态读取失败",
                    message = error.ifBlank { "服务暂时不可用，请稍后重试" },
                    onRetry = onRetry,
                    retryLabel = "重试设备状态",
                )
            }
            PangguaiLoadStatus.LOADED -> PtuCard(Modifier.fillMaxWidth()) {
                val healthy = health?.healthy ?: true
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(9.dp).clip(CircleShape)
                            .background(if (healthy) p.green else p.danger)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        if (healthy) "设备状态正常" else "设备当前不可用",
                        color = p.text,
                        fontSize = t.type.body,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        if (healthy) Icons.Outlined.CheckCircle else Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = if (healthy) p.green else p.danger,
                        modifier = Modifier.size(18.dp),
                    )
                }
                val fault = health?.faultDesc.orEmpty()
                if (!healthy && fault.isNotBlank()) {
                    Spacer(Modifier.height(t.spacing.xs))
                    InlineNotice(
                        text = fault,
                        tint = p.danger,
                        background = p.dangerSoft,
                        icon = Icons.Outlined.WarningAmber,
                    )
                }
                if (lastOrder != null && lastOrder.orderNo.isNotBlank()) {
                    Spacer(Modifier.height(t.spacing.sm))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.History,
                            contentDescription = null,
                            tint = p.textDim,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "上次使用订单 ${lastOrder.orderNo}",
                            color = p.textDim,
                            fontSize = t.type.caption,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(t.spacing.xs))
                Text(
                    "健康检查只反映胖乖服务端此刻的判断，机器被他人占用时仍可能显示正常。",
                    color = p.textDim,
                    fontSize = t.type.caption,
                    lineHeight = 16.sp,
                )
            }
            PangguaiLoadStatus.IDLE -> Unit
        }
    }
}

@Composable
private fun PangguaiGoodsCard(goods: PangguaiGoods) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val rows = buildList {
        if (goods.brandName.isNotBlank()) add(Icons.Outlined.Sell to "品牌：${goods.brandName}")
        if (goods.orgName.isNotBlank()) add(Icons.Outlined.Business to "运营方：${goods.orgName}")
        if (goods.shopId.isNotBlank() && goods.shopId != "0") add(Icons.Outlined.Storefront to "门店编号：${goods.shopId}")
        if (goods.machineId.isNotBlank()) add(Icons.Outlined.Memory to "机器编号：${goods.machineId}")
        if (goods.goodsId.isNotBlank()) add(Icons.Outlined.Tag to "设备编号：${goods.goodsId}")
        if (goods.isReserve == 1) add(Icons.Outlined.EventAvailable to "支持预约")
        if (goods.isBluetooth == 1) add(Icons.Outlined.Bluetooth to "蓝牙设备")
        if (goods.serviceTelephone.isNotBlank()) add(Icons.Outlined.Phone to "客服电话：${goods.serviceTelephone}")
    }
    PtuCard(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(t.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(t.radii.medium))
                    .background(p.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.LocalLaundryService, contentDescription = null, tint = p.accent, modifier = Modifier.size(23.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    goods.name.ifBlank { "设备 ${goods.goodsId}" },
                    color = p.text,
                    fontSize = t.type.section,
                    fontWeight = FontWeight.SemiBold,
                )
                if (goods.categoryCode.isNotBlank()) {
                    Text("品类 ${goods.categoryCode}", color = p.textDim, fontSize = t.type.caption)
                }
            }
        }
        if (goods.hasDeviceNotice) {
            Spacer(Modifier.height(t.spacing.md))
            InlineNotice(
                text = goods.deviceErrorMsg.ifBlank { "设备返回异常码：${goods.deviceErrorCode}" },
                tint = p.danger,
                background = p.dangerSoft,
                icon = Icons.Outlined.WarningAmber,
            )
        }
        if (rows.isNotEmpty()) {
            Spacer(Modifier.height(t.spacing.sm))
            rows.forEachIndexed { index, (icon, text) ->
                if (index > 0) Spacer(Modifier.height(t.spacing.xs))
                InfoRow(icon, text)
            }
        }
    }
}

@Composable
private fun PangguaiAnnouncement(text: String) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth(), color = p.amberSoft) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(Icons.Outlined.Campaign, contentDescription = null, tint = p.amber, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("设备公告", color = p.text, fontSize = t.type.body, fontWeight = FontWeight.SemiBold)
                Text(text, color = p.text, fontSize = 13.sp, lineHeight = 20.sp)
            }
        }
    }
}

@Composable
private fun PangguaiAttachments(items: List<PangguaiAttachItem>) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
        items.forEachIndexed { index, item ->
            if (index > 0) GlassDivider(Modifier.padding(horizontal = t.spacing.lg))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = t.spacing.lg, vertical = t.spacing.md),
                horizontalArrangement = Arrangement.spacedBy(t.spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(item.name, color = p.text, fontSize = t.type.body, fontWeight = FontWeight.SemiBold)
                    val detail = listOf(item.categoryName, item.description)
                        .filter { it.isNotBlank() }
                        .distinct()
                        .joinToString(" · ")
                    if (detail.isNotBlank()) {
                        Text(detail, color = p.textDim, fontSize = t.type.caption, lineHeight = 18.sp)
                    }
                }
                val price = formatYuan(item.price)
                if (price.isNotBlank()) {
                    Text(price, color = p.accent, fontSize = t.type.body, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun PangguaiReserves(items: List<PangguaiReserve>) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = t.spacing.xs)) {
        items.forEachIndexed { index, item ->
            if (index > 0) GlassDivider(Modifier.padding(horizontal = t.spacing.lg))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = t.spacing.lg, vertical = t.spacing.md),
                horizontalArrangement = Arrangement.spacedBy(t.spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(item.functionName, color = p.text, fontSize = t.type.body, fontWeight = FontWeight.SemiBold)
                    val detail = listOf(item.functionDescribe, item.shopName, item.deviceName)
                        .filter { it.isNotBlank() }
                        .distinct()
                        .joinToString(" · ")
                    if (detail.isNotBlank()) {
                        Text(detail, color = p.textDim, fontSize = t.type.caption, lineHeight = 18.sp)
                    }
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val price = formatYuan(item.price)
                    if (price.isNotBlank()) {
                        Text(price, color = p.accent, fontSize = t.type.body, fontWeight = FontWeight.SemiBold)
                    }
                    if (item.needMinutes.isNotBlank()) {
                        val minutes = if ("分" in item.needMinutes) item.needMinutes else "${item.needMinutes} 分钟"
                        Text(minutes, color = p.textDim, fontSize = t.type.caption, maxLines = 1)
                    }
                }
            }
        }
    }
}

// ---------------- 小组件与工具函数 ----------------

// ---------------- 解锁 / 下单面板（1.8.2） ----------------

/**
 * 解锁与下单：规格（`/goods/normal/skus`）→ 支付方式 → 二次确认 → 写请求
 * （饮水 `unlock`、淋浴 `shower unlock`、洗烘 `/trade/create`）→ 复制单号到官方完成付款，
 * 需要时再「结束使用」。所有写请求都带风控签名，坐标可留空（`needLocation=false` 的机房）。
 */
@Composable
private fun PangguaiOrderPanelCard(ui: PangguaiUiState, controller: PangguaiController) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val clipboard = LocalClipboardManager.current
    val order = ui.order
    val goods = ui.device.goods
    val unlock = isUnlockCategory(order.categoryCode.ifBlank { goods?.categoryCode.orEmpty() })
    val payTypes = goods?.payTypes.orEmpty()
    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (unlock) "解锁 · ${goods?.name.orEmpty().ifBlank { "设备" }}" else "下单 · ${goods?.name.orEmpty().ifBlank { "设备" }}",
                    color = p.text,
                    fontSize = t.type.body,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (order.done) "已提交，单号 ${order.order?.number.orEmpty()}" else "规格 ${order.skus.size} 个",
                    color = p.textDim,
                    fontSize = t.type.caption,
                )
            }
            Spacer(Modifier.width(t.spacing.sm))
            PtuStatusBadge(
                text = when {
                    order.busy -> "提交中"
                    order.done -> "待支付"
                    order.confirming -> "待确认"
                    else -> "选择中"
                },
                tint = when {
                    order.done -> p.amber
                    order.busy || order.confirming -> p.accent
                    else -> p.textDim
                },
                containerColor = when {
                    order.done -> p.amberSoft
                    else -> p.accentSoft
                },
            )
        }

        when {
            order.skusStatus == PangguaiLoadStatus.LOADING -> {
                Spacer(Modifier.height(t.spacing.sm))
                LoadingState("正在读取可售规格…")
            }

            order.skusStatus == PangguaiLoadStatus.ERROR -> {
                Spacer(Modifier.height(t.spacing.sm))
                InlineNotice(order.skusError, p.danger, p.dangerSoft, Icons.Outlined.ErrorOutline)
                Spacer(Modifier.height(t.spacing.sm))
                GlassButton(text = "重试规格", onClick = controller::retrySkus, height = 40.dp)
            }

            else -> {
                if (order.skusError.isNotBlank()) {
                    Spacer(Modifier.height(t.spacing.sm))
                    InlineNotice(order.skusError, p.amber, p.amberSoft, Icons.Outlined.WarningAmber)
                }
                if (order.skus.isNotEmpty()) {
                    Spacer(Modifier.height(t.spacing.sm))
                    Column(verticalArrangement = Arrangement.spacedBy(t.spacing.xs)) {
                        order.skus.forEach { sku ->
                            PangguaiSkuRow(
                                sku = sku,
                                selected = sku.skuId == order.skuId,
                                enabled = !order.busy && !order.done,
                                onClick = { controller.selectSku(sku.skuId) },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(t.spacing.sm))
                Text("支付方式", color = p.textDim, fontSize = t.type.caption, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(t.spacing.xs))
                Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    val hasBalance = payTypes.isEmpty() || payTypes.contains(PangguaiOrderUi.PAY_TYPE_BALANCE)
                    val hasWechat = payTypes.isEmpty() || payTypes.contains(PangguaiOrderUi.PAY_TYPE_WECHAT)
                    if (hasBalance) {
                        PillChip(
                            text = "余额支付",
                            selected = order.payType == PangguaiOrderUi.PAY_TYPE_BALANCE,
                            onClick = { controller.selectPayType(PangguaiOrderUi.PAY_TYPE_BALANCE) },
                        )
                    }
                    if (hasWechat) {
                        PillChip(
                            text = "微信支付",
                            selected = order.payType == PangguaiOrderUi.PAY_TYPE_WECHAT,
                            onClick = { controller.selectPayType(PangguaiOrderUi.PAY_TYPE_WECHAT) },
                        )
                    }
                }

                Spacer(Modifier.height(t.spacing.sm))
                PtuTextField(
                    value = if (order.lat.isBlank()) "" else "${order.lat},${order.lng}",
                    onValueChange = { controller.updateCoordinates(it) },
                    label = "定位坐标（可选，纬度,经度）",
                    placeholder = "25.4598,119.0105",
                    enabled = !order.busy && !order.done,
                )

                val price = order.preview?.price.orEmpty()
                if (price.isNotBlank()) {
                    Spacer(Modifier.height(t.spacing.xs))
                    InfoRow(Icons.Outlined.Payments, "预计金额 ¥$price（以胖乖收银台为准）")
                }

                if (order.error.isNotBlank()) {
                    Spacer(Modifier.height(t.spacing.sm))
                    InlineNotice(order.error, p.danger, p.dangerSoft, Icons.Outlined.ErrorOutline)
                }
                if (order.message.isNotBlank()) {
                    Spacer(Modifier.height(t.spacing.sm))
                    InlineNotice(order.message, p.accent, p.accentSoft, Icons.Outlined.Info)
                }
                if (order.lastMsg.isNotBlank()) {
                    Spacer(Modifier.height(t.spacing.xs))
                    InfoRow(Icons.Outlined.Schedule, "设备回执：${order.lastMsg}")
                }

                if (order.confirming) {
                    Spacer(Modifier.height(t.spacing.sm))
                    InlineNotice(
                        text = "确认提交？" + when {
                            unlock -> "解锁会立即开始计费（${if (order.payType == PangguaiOrderUi.PAY_TYPE_BALANCE) "余额" else "微信"}支付）。"
                            order.payType == PangguaiOrderUi.PAY_TYPE_BALANCE -> "将用余额当场扣款，扣款成功后设备启动。"
                            else -> "将生成待支付订单，付款后才开始使用。"
                        },
                        tint = p.danger,
                        background = p.dangerSoft,
                        icon = Icons.Outlined.ErrorOutline,
                    )
                    Spacer(Modifier.height(t.spacing.xs))
                    Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                        GlassButton(
                            text = if (order.busy) "提交中…" else "确认提交",
                            onClick = controller::confirmOrder,
                            enabled = !order.busy,
                            modifier = Modifier.weight(1f),
                            height = 42.dp,
                        )
                        GlassButton(text = "取消", onClick = controller::cancelConfirm, enabled = !order.busy, height = 42.dp)
                    }
                } else {
                    Spacer(Modifier.height(t.spacing.md))
                    Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                        GlassButton(
                            text = when {
                                order.busy -> order.busyLabel.ifBlank { "提交中…" }
                                unlock -> "解锁"
                                else -> "创建订单"
                            },
                            onClick = controller::requestConfirm,
                            enabled = order.canAct && !order.done,
                            modifier = Modifier.weight(1f),
                            height = 42.dp,
                        )
                        if (order.done) {
                            GlassButton(
                                text = "复制单号",
                                onClick = { clipboard.setText(AnnotatedString(order.order?.number.orEmpty())) },
                                height = 42.dp,
                            )
                            // 选了微信付款才给「去微信付款」：余额支付当场扣款，没有后续付款步骤。
                            if (order.payType == PangguaiOrderUi.PAY_TYPE_WECHAT) {
                                GlassButton(
                                    text = "去微信付款",
                                    onClick = controller::openWechatToPay,
                                    height = 42.dp,
                                )
                            }
                        }
                        GlassButton(
                            text = if (order.busy) "结束中…" else "结束",
                            onClick = controller::endCurrent,
                            enabled = !order.busy,
                            height = 42.dp,
                        )
                    }
                }

                if (order.done) {
                    Spacer(Modifier.height(t.spacing.xs))
                    Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                        GlassButton(text = "收起", onClick = controller::closeOrder, enabled = !order.busy, height = 42.dp)
                        GlassButton(
                            text = "刷新设备状态",
                            onClick = controller::retryDetails,
                            enabled = !order.busy,
                            modifier = Modifier.weight(1f),
                            height = 42.dp,
                        )
                    }
                } else {
                    Spacer(Modifier.height(t.spacing.xs))
                    GlassButton(text = "收起面板", onClick = controller::closeOrder, enabled = !order.busy, height = 42.dp)
                }
            }
        }

        Spacer(Modifier.height(t.spacing.sm))
        InfoRow(
            Icons.Outlined.Info,
            "请求都带胖乖风控签名（orderRiskSign）；付款在胖乖生活 App / 小程序完成，本页只负责解锁、生成订单、提交结束。",
        )
    }
}

@Composable
private fun PangguaiSkuRow(
    sku: PangguaiSku,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(t.radii.medium),
        color = if (selected) p.accentSoft else p.surfaceAlt,
        border = BorderStroke(1.dp, if (selected) p.accent else p.line.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = t.spacing.sm, vertical = t.spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (selected) Icons.Outlined.RadioButtonChecked else Icons.Outlined.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (selected) p.accent else p.textDim,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(t.spacing.xs))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(sku.displayName, color = p.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                val detail = listOf(sku.categoryName, sku.unit, sku.description).filter { it.isNotBlank() }.joinToString(" · ")
                if (detail.isNotBlank()) {
                    Text(detail, color = p.textDim, fontSize = t.type.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (sku.priceText.isNotBlank()) {
                Text(sku.priceText, color = p.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun InlineNotice(text: String, tint: Color, background: Color, icon: ImageVector) {
    val t = PtuTheme.tokens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(t.radii.medium))
            .background(background)
            .padding(horizontal = t.spacing.md, vertical = t.spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(text, color = tint, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
    }
}

private fun keyLabel(key: String): String = if (key == "goodsId") "商品 ID" else key

private fun formatYuan(raw: String): String {
    val value = raw.trim()
    if (value.isEmpty()) return ""
    if (value.startsWith("¥") || value.startsWith("￥")) return value
    return if (value.toDoubleOrNull() != null) "¥$value" else value
}

/** 公告字段可能来自富文本，界面按纯文本展示，不执行其中任何 HTML。 */
private fun announcementText(raw: String): String = raw
    .replace(Regex("(?i)<br\\s*/?>"), "\n")
    .replace(Regex("(?i)</p\\s*>"), "\n")
    .replace(Regex("<[^>]+>"), "")
    .replace("&nbsp;", " ")
    .replace("&amp;", "&")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&quot;", "\"")
    .replace("&#39;", "'")
    .replace(Regex("\\n{3,}"), "\n\n")
    .trim()

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private fun openAppSettings(context: Context) {
    runCatching {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

private fun decodeQrImage(context: Context, uri: Uri): String? = runCatching {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
    var sample = 1
    while (bounds.outWidth / sample > 1800 || bounds.outHeight / sample > 1800) sample *= 2
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: return@runCatching null
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= 0) {
        bitmap.recycle()
        return@runCatching null
    }
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    bitmap.recycle()
    OfficialQrDecoder.decodeArgb(pixels, width, height)
}.getOrNull()
