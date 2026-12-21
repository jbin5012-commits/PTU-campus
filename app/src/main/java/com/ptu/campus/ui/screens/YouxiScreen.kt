package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.DryCleaning
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalLaundryService
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.ErrorState
import com.ptu.campus.ui.YouxiOrderUi
import com.ptu.campus.ui.GlassButton
import com.ptu.campus.ui.GlassDivider
import com.ptu.campus.ui.InfoRow
import com.ptu.campus.ui.LoadingState
import com.ptu.campus.ui.PillChip
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuDialog
import com.ptu.campus.ui.PtuStatusBadge
import com.ptu.campus.ui.PtuTextField
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.TopBar
import com.ptu.campus.youxi.YouxiDevice
import com.ptu.campus.youxi.YouxiCaptcha
import com.ptu.campus.youxi.YouxiDeviceSnapshot
import com.ptu.campus.youxi.YouxiDeviceStatus
import com.ptu.campus.youxi.YouxiDeviceType
import com.ptu.campus.youxi.YouxiLoadStatus
import com.ptu.campus.youxi.YouxiLoginClient
import com.ptu.campus.youxi.YouxiMarketUser
import com.ptu.campus.youxi.YouxiRentMode
import com.ptu.campus.youxi.YouxiPhone
import com.ptu.campus.youxi.YouxiUser
import com.ptu.campus.youxi.formatYouxiYuan
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.ContentScale

/**
 * 悠洗（校园洗衣机 / 烘干机实时状态，下单与启动）：
 * 令牌登录 → 账号概览 → 设备类型切换 → 周边概况 → 设备列表（状态、剩余时间、提示）。
 * 点设备上的「下单 / 启动」打开下单面板：选套餐 → 查价 → 创建待支付订单 → 「微信支付」调起微信收银台
 * （或复制订单号到微信悠洗付款）→ 刷新支付状态 → 已支付后提交启动。
 *
 * 每个区块独立加载、独立重试：账号、设备列表、状态码表互不阻塞。
 * 不包含解锁、预约、余额扣款、优惠券、会员卡、其他支付渠道或退款。
 */
/**
 * 悠洗洗衣页。
 *
 * [showHeader] 为 false 时不再画自己的标题栏——「洗衣房」把悠洗与胖乖合到一页后会提供
 * 统一的标题与页签，子页面再画一次标题就会出现两层「洗衣房 / 悠洗洗衣」。
 */
@Composable
fun YouxiScreen(vm: AppViewModel, onBack: () -> Unit, showHeader: Boolean = true) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val controller = vm.youxi
    val ui = controller.ui
    val clipboard = LocalClipboardManager.current

    var confirmLogout by rememberSaveable { mutableStateOf(false) }
    var tokenHelp by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(ui.notice) {
        if (ui.notice.isNotBlank()) {
            vm.note(ui.notice)
            controller.clearNotice()
        }
    }

    // 进入/回到本页时补一次刷新：切后台久了 OkHttp 复用的连接已失效，
    // 不重连就会一直停在「网络请求失败」的空列表上。控制器内部只在已登录且没在查询时才会真的发请求。
    LaunchedEffect(Unit) {
        controller.onShown()
    }

    if (confirmLogout) {
        PtuDialog(
            onDismissRequest = { confirmLogout = false },
            title = "退出悠洗？",
            text = "退出后会清除本机保存的悠洗令牌，下次进入需要重新粘贴令牌登录。",
            confirmLabel = "退出登录",
            onConfirm = {
                confirmLogout = false
                controller.logout()
            },
            dismissLabel = "取消",
        )
    }
    if (tokenHelp) {
        PtuDialog(
            onDismissRequest = { tokenHelp = false },
            title = "令牌从哪里获取",
            text = "悠洗的设备接口只能通过它的微信 H5 会话访问，登录态由微信公众号授权下发，App 无法直接替你登录。\n\n" +
                "获取方式：在微信里打开悠洗 → 进入「洗衣」首页 → 用抓包工具或浏览器开发者工具查看任一 api.ulife.group 请求 → " +
                "复制请求头 authorization 的完整值（形如 Bearer eyJ…，三段式 JWT）。\n\n" +
                "校验通过后令牌会加密保存在本机，有效期约半年。令牌只用于本页的查询、下单、微信支付参数与启动；微信支付在收银台由你本人确认；余额支付会在本页二次确认后直接扣余额（主余额 + 赠金），不预约。",
            confirmLabel = "知道了",
            onConfirm = { tokenHelp = false },
            dismissLabel = "关闭",
        )
    }

    Column(Modifier.fillMaxSize().background(p.bg)) {
        if (showHeader) {
            TopBar("悠洗洗衣", onBack = onBack) {
                Box(Modifier.padding(end = t.spacing.sm)) {
                    PtuStatusBadge("查询 · 下单", tint = p.accent, containerColor = p.accentSoft)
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
            item(key = "youxi_hero") { YouxiHero() }

            when {
                ui.sessionLoading -> item(key = "youxi_session_loading") {
                    PtuCard(Modifier.fillMaxWidth()) { LoadingState("正在读取登录状态…") }
                }

                ui.sessionLoadFailed -> item(key = "youxi_session_error") {
                    PtuCard(Modifier.fillMaxWidth()) {
                        ErrorState(
                            message = "本机保存的悠洗令牌暂时无法读取，可能是系统密钥库刚更新。令牌没有被删除，重试即可恢复。",
                            onRetry = { controller.retryLoadSession() },
                            title = "读取登录状态失败",
                        )
                    }
                }

                !ui.loggedIn -> item(key = "youxi_login") {
                    YouxiLoginCard(
                        token = ui.tokenInput,
                        busy = ui.busy,
                        busyLabel = ui.busyLabel,
                        error = ui.error,
                        smsLogin = ui.smsLogin,
                        phone = ui.phoneInput,
                        captchaInput = ui.captchaInput,
                        smsCode = ui.smsCodeInput,
                        captcha = ui.captcha,
                        captchaLoading = ui.captchaLoading,
                        smsSent = ui.smsSent,
                        smsCooldown = ui.smsCooldown,
                        onSwitchMode = { controller.switchLoginMode(it) },
                        onPhoneChange = { controller.updatePhone(it) },
                        onCaptchaChange = { controller.updateCaptchaInput(it) },
                        onSmsCodeChange = { controller.updateSmsCode(it) },
                        onRefreshCaptcha = { controller.refreshCaptcha() },
                        onSendSms = { controller.sendSms() },
                        onSubmitSms = { controller.submitSmsLogin() },
                        onTokenChange = { controller.updateToken(it) },
                        onSubmit = { controller.submitToken() },
                        onHelp = { tokenHelp = true },
                        onClearError = { controller.clearError() },
                        onPaste = {
                            val clip = clipboard.getText()?.text?.trim().orEmpty()
                            if (clip.isBlank()) {
                                vm.note("剪贴板里没有文本内容")
                            } else {
                                controller.updateToken(clip)
                                vm.note("已粘贴令牌，点击「校验并登录」开始校验")
                            }
                        },
                    )
                }

                else -> {
                    item(key = "youxi_account") {
                        YouxiAccountCard(
                            status = ui.device.userStatus,
                            user = ui.device.user,
                            market = ui.device.marketUser,
                            error = ui.device.userError,
                            onRetry = controller::retryUser,
                            onLogout = { confirmLogout = true },
                        )
                    }

                    item(key = "youxi_device_type") {
                        Column {
                            SectionLabel("设备类型")
                            Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                                YouxiDeviceType.ALL.forEach { type ->
                                    PillChip(
                                        text = YouxiDeviceType.label(type),
                                        selected = ui.deviceType == type,
                                        onClick = { controller.switchDeviceType(type) },
                                    )
                                }
                            }
                        }
                    }

                    item(key = "youxi_summary") { YouxiSummaryCard(ui.device) }

                    if (ui.order.open) {
                        item(key = "youxi_order") {
                            YouxiOrderCard(
                                order = ui.order,
                                onRetryOffer = controller::retryOrderOffer,
                                onRetryPrice = controller::retryOrderPrice,
                                onSelectModel = controller::selectOrderModel,
                                onCreate = controller::createOrder,
                                onPay = controller::payOrderWithWechat,
                                onBalancePay = controller::requestBalancePay,
                                onBalanceConfirm = controller::confirmBalancePay,
                                onBalanceCancel = controller::cancelBalancePay,
                                onRefreshPay = controller::refreshOrderPayState,
                                onStart = controller::startOrderDevice,
                                onDismiss = controller::dismissOrder,
                                onCopyOrder = { number ->
                                    clipboard.setText(AnnotatedString(number))
                                    vm.note("已复制订单号")
                                },
                            )
                        }
                    }

                    val snapshot = ui.device
                    when (snapshot.devicesStatus) {
                        YouxiLoadStatus.IDLE, YouxiLoadStatus.LOADING -> item(key = "youxi_devices_loading") {
                            PtuCard(Modifier.fillMaxWidth()) { LoadingState("正在查找周边设备…") }
                        }

                        YouxiLoadStatus.ERROR -> item(key = "youxi_devices_error") {
                            PtuCard(Modifier.fillMaxWidth()) {
                                ErrorState(
                                    message = snapshot.devicesError.ifBlank { "请稍后重试" },
                                    onRetry = controller::retryDevices,
                                    title = "设备列表读取失败",
                                )
                            }
                        }

                        YouxiLoadStatus.LOADED -> {
                            if (snapshot.devices.isEmpty()) {
                                item(key = "youxi_devices_empty") {
                                    YouxiEmptyDevices(ui.deviceType, onRefresh = controller::refresh)
                                }
                            } else {
                                items(snapshot.devices, key = { "dev_${it.id}" }) { device ->
                                    YouxiDeviceCard(
                                        device = device,
                                        snapshot = snapshot,
                                        onRetryDict = controller::retryStates,
                                        orderOpen = ui.order.open && ui.order.imei == device.imei,
                                        onOrder = { controller.openOrder(device) },
                                    )
                                }
                            }
                        }
                    }

                    item(key = "youxi_footer") {
                        YouxiFooter(
                            dictFailed = snapshot.dictStatus == YouxiLoadStatus.ERROR,
                            dictError = snapshot.dictError,
                            onRetryDict = controller::retryStates,
                            onRefresh = controller::refresh,
                            busy = snapshot.isBusy,
                        )
                    }
                }
            }
        }
    }
}

// ---------------- 页头 ----------------

@Composable
private fun YouxiHero() {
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
                    "洗衣机 · 烘干机 · 实时状态",
                    color = p.text,
                    fontSize = t.type.section,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "连接悠洗账号后查看周边设备是否空闲、剩余时间与设备提示；选好设备可直接下单，并用微信支付完成付款。",
                    color = p.textDim,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                )
            }
        }
        Spacer(Modifier.height(t.spacing.md))
        InlineNotice(
            text = "查询 + 自助下单：创建待支付订单后点「微信支付」在收银台付款，或用「余额支付」确认后直接扣余额；付完回到这里刷新并启动设备。不预约。",
            tint = p.accent,
            background = p.accentSoft,
            icon = Icons.Outlined.Info,
        )
    }
}

// ---------------- 登录 ----------------

@Composable
private fun YouxiLoginCard(
    token: String,
    busy: Boolean,
    busyLabel: String,
    error: String,
    smsLogin: Boolean,
    phone: String,
    captchaInput: String,
    smsCode: String,
    captcha: YouxiCaptcha?,
    captchaLoading: Boolean,
    smsSent: Boolean,
    smsCooldown: Int,
    onSwitchMode: (Boolean) -> Unit,
    onPhoneChange: (String) -> Unit,
    onCaptchaChange: (String) -> Unit,
    onSmsCodeChange: (String) -> Unit,
    onRefreshCaptcha: () -> Unit,
    onSendSms: () -> Unit,
    onSubmitSms: () -> Unit,
    onTokenChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onHelp: () -> Unit,
    onClearError: () -> Unit,
    onPaste: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "连接悠洗账号",
                color = p.text,
                fontSize = t.type.section,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            GlassButton(text = "令牌怎么取", onClick = onHelp)
        }
        Spacer(Modifier.height(t.spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
            PillChip(
                text = "短信登录",
                selected = smsLogin,
                onClick = { if (!busy) onSwitchMode(true) },
            )
            PillChip(
                text = "令牌登录",
                selected = !smsLogin,
                onClick = { if (!busy) onSwitchMode(false) },
            )
        }
        Spacer(Modifier.height(t.spacing.sm))
        Text(
            if (smsLogin) {
                "输入手机号与图中验证码获取短信验证码，登录后即可查询设备状态与下单。登录令牌加密保存在本机。"
            } else {
                "粘贴悠洗微信 H5 会话里的 authorization 令牌，校验通过后即可查询设备、创建订单并启动。令牌加密保存在本机，仅用于本页请求。"
            },
            color = p.textDim,
            fontSize = 13.sp,
            lineHeight = 20.sp,
        )
        Spacer(Modifier.height(t.spacing.md))

        if (smsLogin) {
            PtuTextField(
                value = phone,
                onValueChange = onPhoneChange,
                label = "手机号",
                placeholder = "11 位手机号",
                enabled = !busy,
                isError = error.isNotBlank() && !YouxiPhone.isValidMainlandMobile(phone),
                leadingIcon = {
                    Icon(
                        Icons.Outlined.Smartphone,
                        contentDescription = null,
                        tint = p.textDim,
                        modifier = Modifier.size(18.dp),
                    )
                },
            )
            Spacer(Modifier.height(t.spacing.sm))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PtuTextField(
                    value = captchaInput,
                    onValueChange = onCaptchaChange,
                    label = "图形码",
                    placeholder = "输入图中字符",
                    enabled = !busy && captcha != null,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(t.spacing.sm))
                YouxiCaptchaImage(
                    captcha = captcha,
                    loading = captchaLoading,
                    onRefresh = onRefreshCaptcha,
                    enabled = !busy,
                )
            }
            Spacer(Modifier.height(t.spacing.sm))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PtuTextField(
                    value = smsCode,
                    onValueChange = onSmsCodeChange,
                    label = "短信验证码",
                    placeholder = if (smsSent) "输入短信中的数字" else "先获取验证码",
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(t.spacing.sm))
                GlassButton(
                    text = when {
                        smsCooldown > 0 -> "${smsCooldown}s"
                        captchaLoading -> "加载中"
                        smsSent -> "重新获取"
                        else -> "获取验证码"
                    },
                    onClick = onSendSms,
                    enabled = !busy && !captchaLoading && smsCooldown == 0,
                )
            }
        } else {
            PtuTextField(
                value = token,
                onValueChange = onTokenChange,
                label = "悠洗令牌",
                placeholder = "Bearer eyJhbGciOi…",
                enabled = !busy,
                singleLine = false,
                isError = error.isNotBlank(),
            )
        }

        if (error.isNotBlank()) {
            Spacer(Modifier.height(t.spacing.sm))
            InlineNotice(
                text = error,
                tint = p.danger,
                background = p.dangerSoft,
                icon = Icons.Outlined.ErrorOutline,
            )
        }
        Spacer(Modifier.height(t.spacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
            if (smsLogin) {
                GlassButton(
                    text = if (busy) busyLabel.ifBlank { "正在登录…" } else "登录",
                    onClick = onSubmitSms,
                    enabled = !busy && smsCode.length >= 4,
                    modifier = Modifier.weight(1f),
                )
            } else {
                GlassButton(
                    text = if (busy) busyLabel.ifBlank { "正在校验…" } else "校验并登录",
                    onClick = onSubmit,
                    enabled = !busy && token.isNotBlank(),
                    modifier = Modifier.weight(1f),
                )
                GlassButton(
                    text = "粘贴",
                    onClick = onPaste,
                    enabled = !busy,
                )
            }
            if (error.isNotBlank() && !busy) {
                GlassButton(text = "清除", onClick = onClearError)
            }
        }
    }
}

/**
 * 图形码：直接渲染接口返回的 base64 图片，点击即可刷新。
 * 解码失败时退化为「点击刷新」提示，不让一张坏图卡住整个登录流程。
 */
@Composable
private fun YouxiCaptchaImage(
    captcha: YouxiCaptcha?,
    loading: Boolean,
    onRefresh: () -> Unit,
    enabled: Boolean,
) {
    val p = PtuTheme.palette
    val shape = RoundedCornerShape(10.dp)
    val bitmap = remember(captcha?.imageDataUrl) {
        captcha?.let { YouxiLoginClient.decodeCaptcha(it.imageDataUrl) }
    }
    Box(
        modifier = Modifier
            .width(108.dp)
            .height(44.dp)
            .clip(shape)
            .background(p.surfaceAlt, shape)
            .clickable(enabled = enabled, onClick = onRefresh),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loading -> Text("加载中", color = p.textDim, fontSize = 12.sp)
            bitmap != null -> Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "图形验证码，点击刷新",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
            else -> Text("点击刷新", color = p.accent, fontSize = 12.sp)
        }
    }
}

// ---------------- 账号 ----------------

@Composable
private fun YouxiAccountCard(
    status: YouxiLoadStatus,
    user: YouxiUser?,
    market: YouxiMarketUser?,
    error: String,
    onRetry: () -> Unit,
    onLogout: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth()) {
        when (status) {
            YouxiLoadStatus.IDLE, YouxiLoadStatus.LOADING -> LoadingState("正在读取账号信息…")

            YouxiLoadStatus.ERROR -> Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = p.danger,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(t.spacing.sm))
                    Text(
                        "账号信息读取失败",
                        color = p.text,
                        fontSize = t.type.section,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.height(t.spacing.xs))
                Text(
                    error.ifBlank { "请稍后重试，或退出后重新粘贴令牌。" },
                    color = p.textDim,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                )
                Spacer(Modifier.height(t.spacing.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    GlassButton(text = "重试", onClick = onRetry)
                    GlassButton(text = "退出登录", onClick = onLogout)
                }
            }

            YouxiLoadStatus.LOADED -> Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(p.accentSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.AccountCircle,
                            contentDescription = null,
                            tint = p.accent,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Spacer(Modifier.width(t.spacing.sm))
                    Column(Modifier.weight(1f)) {
                        Text(
                            user?.displayName?.ifBlank { "悠洗用户" } ?: "悠洗用户",
                            color = p.text,
                            fontSize = t.type.section,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        Text(
                            user?.maskedPhone?.ifBlank { "未绑定手机号" } ?: "未绑定手机号",
                            color = p.textDim,
                            fontSize = t.type.caption,
                            maxLines = 1,
                        )
                    }
                    val rank = market?.rankName.orEmpty().ifBlank { user?.rankName.orEmpty() }
                    if (rank.isNotBlank()) {
                        PtuStatusBadge(rank, tint = p.accent, containerColor = p.accentSoft)
                    }
                }
                Spacer(Modifier.height(t.spacing.md))
                Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.lg)) {
                    YouxiMetric("余额", user?.formatMoney(user.balance).orEmpty().ifBlank { "—" })
                    YouxiMetric("赠送余额", user?.formatMoney(user.giftBalance).orEmpty().ifBlank { "—" })
                    YouxiMetric("优惠券", (user?.couponCount ?: 0).let { if (it > 0) "$it 张" else "—" })
                }
                Spacer(Modifier.height(t.spacing.md))
                GlassDivider()
                Spacer(Modifier.height(t.spacing.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                    GlassButton(text = "退出登录", onClick = onLogout)
                }
            }
        }
    }
}

@Composable
private fun YouxiMetric(label: String, value: String) {
    val p = PtuTheme.palette
    Column {
        Text(
            value,
            color = p.text,
            fontSize = t_section(),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        Text(label, color = p.textDim, fontSize = PtuTheme.tokens.type.caption, maxLines = 1)
    }
}

@Composable
private fun t_section() = PtuTheme.tokens.type.section

// ---------------- 概况 ----------------

@Composable
private fun YouxiSummaryCard(snapshot: YouxiDeviceSnapshot) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val total = snapshot.devices.size
    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "周边概况",
                color = p.text,
                fontSize = t.type.section,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (snapshot.devicesStatus == YouxiLoadStatus.LOADED && total > 0) "共 $total 台" else "—",
                color = p.textDim,
                fontSize = t.type.caption,
            )
        }
        Spacer(Modifier.height(t.spacing.sm))
        if (snapshot.devicesStatus != YouxiLoadStatus.LOADED || total == 0) {
            Text(
                "加载完成后这里显示空闲 / 使用中 / 不可用的台数。",
                color = p.textDim,
                fontSize = 13.sp,
                lineHeight = 20.sp,
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.xl)) {
                YouxiCount(snapshot.countOf(YouxiDeviceStatus.AVAILABLE), "空闲", p.green)
                YouxiCount(
                    snapshot.countOf(YouxiDeviceStatus.IN_USE) + snapshot.countOf(YouxiDeviceStatus.CLEANING),
                    "使用中",
                    p.amber,
                )
                YouxiCount(
                    snapshot.countOf(YouxiDeviceStatus.FAULT) + snapshot.countOf(YouxiDeviceStatus.DISABLED),
                    "不可用",
                    p.danger,
                )
            }
        }
    }
}

@Composable
private fun YouxiCount(value: Int, label: String, tint: Color) {
    val p = PtuTheme.palette
    Column {
        Text(
            value.toString(),
            color = tint,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(label, color = p.textDim, fontSize = PtuTheme.tokens.type.caption, maxLines = 1)
    }
}

// ---------------- 空态与页脚 ----------------

@Composable
private fun YouxiEmptyDevices(deviceType: Int, onRefresh: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth(), color = p.surfaceAlt) {
        Text(
            "附近暂时没有${YouxiDeviceType.label(deviceType)}",
            color = p.text,
            fontSize = t.type.section,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(t.spacing.xs))
        Text(
            "悠洗只返回与手机位置相关的设备（同一洗衣房 / 楼栋）。走到洗衣房附近再刷新，或切换到另一种设备类型看看。",
            color = p.textDim,
            fontSize = 13.sp,
            lineHeight = 20.sp,
        )
        Spacer(Modifier.height(t.spacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
            GlassButton(text = "刷新", onClick = onRefresh, height = 40.dp)
        }
    }
}

@Composable
private fun YouxiFooter(
    dictFailed: Boolean,
    dictError: String,
    onRetryDict: () -> Unit,
    onRefresh: () -> Unit,
    busy: Boolean,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth(), color = p.surfaceAlt) {
        if (dictFailed) {
            InlineNotice(
                text = "状态码表读取失败（${dictError.ifBlank { "未知原因" }}），当前使用内置码表显示设备状态。",
                tint = p.amber,
                background = p.amberSoft,
                icon = Icons.Outlined.WarningAmber,
            )
            Spacer(Modifier.height(t.spacing.sm))
            Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                GlassButton(text = "重新拉取码表", onClick = onRetryDict, height = 40.dp)
                GlassButton(text = "刷新全部", onClick = onRefresh, enabled = !busy, height = 40.dp)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                GlassButton(
                    text = "刷新全部",
                    onClick = onRefresh,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    height = 40.dp,
                )
            }
        }
        Spacer(Modifier.height(t.spacing.sm))
        InfoRow(Icons.Outlined.Info, "状态由设备上报；下单前请在设备前确认桶内无衣物积水。")
        InfoRow(Icons.Outlined.Info, "下单只会生成待支付订单，不扣款；付款用微信支付（收银台确认）或余额支付（本页二次确认后扣余额）。")
        InfoRow(Icons.Outlined.Info, "数据来自 api.ulife.group，与微信悠洗一致。")
    }
}

// ---------------- 设备卡 ----------------

@Composable
private fun YouxiDeviceCard(
    device: YouxiDevice,
    snapshot: YouxiDeviceSnapshot,
    onRetryDict: () -> Unit,
    orderOpen: Boolean,
    onOrder: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val status = device.status(snapshot.states)
    val tint: Color
    val container: Color
    when (status) {
        YouxiDeviceStatus.AVAILABLE -> {
            tint = p.green
            container = p.greenSoft
        }
        YouxiDeviceStatus.IN_USE,
        YouxiDeviceStatus.PENDING_PAY,
        YouxiDeviceStatus.CLEANING -> {
            tint = p.amber
            container = p.amberSoft
        }
        YouxiDeviceStatus.FAULT,
        YouxiDeviceStatus.DISABLED -> {
            tint = p.danger
            container = p.dangerSoft
        }
        YouxiDeviceStatus.UNKNOWN -> {
            tint = p.textDim
            container = p.surfaceAlt
        }
    }
    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(t.radii.medium))
                    .background(container),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (device.deviceType == YouxiDeviceType.DRYER) Icons.Outlined.DryCleaning
                    else Icons.Outlined.LocalLaundryService,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(t.spacing.sm))
            Column(Modifier.weight(1f)) {
                Text(
                    device.displayTitle,
                    color = p.text,
                    fontSize = t.type.body,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                val subtitle = device.displaySubtitle
                if (subtitle.isNotBlank()) {
                    Text(
                        subtitle,
                        color = p.textDim,
                        fontSize = t.type.caption,
                        lineHeight = 17.sp,
                        maxLines = 2,
                    )
                }
            }
            Spacer(Modifier.width(t.spacing.sm))
            PtuStatusBadge(device.stateLabel(snapshot.states), tint = tint, containerColor = container)
        }
        val detail = device.statusDetail()
        if (detail.isNotBlank()) {
            Spacer(Modifier.height(t.spacing.sm))
            Text(detail, color = p.textDim, fontSize = 13.sp, lineHeight = 20.sp)
        }
        if (device.surplusTime > 0) {
            Spacer(Modifier.height(t.spacing.xs))
            InfoRow(
                icon = Icons.Outlined.Schedule,
                text = if (device.status(snapshot.states) == YouxiDeviceStatus.AVAILABLE) {
                    "${device.surplusTime} 分钟"
                } else {
                    "预计剩余 ${device.surplusTime} 分钟"
                },
                color = tint,
            )
        }
        if (device.isForbidden && device.forbiddenMessage.isNotBlank()) {
            Spacer(Modifier.height(t.spacing.sm))
            InlineNotice(
                text = device.forbiddenMessage,
                tint = p.danger,
                background = p.dangerSoft,
                icon = Icons.Outlined.ErrorOutline,
            )
        }
        if (device.orderReminder.isNotBlank()) {
            Spacer(Modifier.height(t.spacing.sm))
            InfoRow(Icons.Outlined.Info, device.orderReminder)
        }
        if (device.imei.isNotBlank() && !device.isForbidden) {
            Spacer(Modifier.height(t.spacing.sm))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GlassButton(
                    text = if (orderOpen) "下单面板已打开" else "下单 / 启动",
                    onClick = onOrder,
                    enabled = !orderOpen,
                    height = 36.dp,
                )
            }
        }
        if (snapshot.dictStatus == YouxiLoadStatus.ERROR) {
            Spacer(Modifier.height(t.spacing.sm))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "状态码表不可用，显示为内置码表",
                    color = p.amber,
                    fontSize = t.type.caption,
                    modifier = Modifier.weight(1f),
                )
                GlassButton(text = "重试", onClick = onRetryDict, height = 34.dp)
            }
        }
    }
}

// ---------------- 下单面板 ----------------

/**
 * 下单与启动：设备详情（套餐）→ 查价 → 创建待支付订单 → 微信内官方支付（payWay = 2）
 * 或余额支付（payWay = 3）→ 刷新支付状态 → 已支付后提交启动。
 *
 * 余额支付由服务端当场扣主余额 + 赠金，所以必须在卡片里先确认一次再发写请求；
 * 两种通道都不碰优惠券、会员卡与预约，支付参数与签名一律由悠洗服务端下发并原样透传。
 */
@Composable
private fun YouxiOrderCard(
    order: YouxiOrderUi,
    onRetryOffer: () -> Unit,
    onRetryPrice: () -> Unit,
    onSelectModel: (String) -> Unit,
    onCreate: () -> Unit,
    onPay: () -> Unit,
    onBalancePay: () -> Unit,
    onBalanceConfirm: () -> Unit,
    onBalanceCancel: () -> Unit,
    onRefreshPay: () -> Unit,
    onStart: () -> Unit,
    onDismiss: () -> Unit,
    onCopyOrder: (String) -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val offer = order.offer
    val locked = order.busy || order.orderNumber.isNotBlank()
    val badgeText: String
    val badgeTint: Color
    val badgeBg: Color
    when {
        order.started -> {
            badgeText = "已提交启动"
            badgeTint = p.green
            badgeBg = p.greenSoft
        }
        order.paid -> {
            badgeText = "已支付"
            badgeTint = p.green
            badgeBg = p.greenSoft
        }
        order.orderNumber.isNotBlank() -> {
            badgeText = "待支付"
            badgeTint = p.amber
            badgeBg = p.amberSoft
        }
        else -> {
            badgeText = "选套餐"
            badgeTint = p.accent
            badgeBg = p.accentSoft
        }
    }
    PtuCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "下单 · ${order.deviceName.ifBlank { order.imei }}",
                    color = p.text,
                    fontSize = t.type.body,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    if (order.deviceType == YouxiDeviceType.DRYER) "烘干机" else "洗衣机",
                    color = p.textDim,
                    fontSize = t.type.caption,
                )
            }
            Spacer(Modifier.width(t.spacing.sm))
            PtuStatusBadge(badgeText, tint = badgeTint, containerColor = badgeBg)
        }

        when {
            order.loading -> {
                Spacer(Modifier.height(t.spacing.sm))
                Text("正在读取设备套餐…", color = p.textDim, fontSize = 13.sp)
            }

            order.error.isNotBlank() -> {
                Spacer(Modifier.height(t.spacing.sm))
                InlineNotice(order.error, p.danger, p.dangerSoft, Icons.Outlined.ErrorOutline)
                Spacer(Modifier.height(t.spacing.sm))
                GlassButton(text = "重新读取套餐", onClick = onRetryOffer, height = 40.dp)
            }

            offer != null -> {
                if (!offer.canOrder) {
                    Spacer(Modifier.height(t.spacing.sm))
                    InlineNotice(
                        "设备当前不是空闲状态，暂时不能下单。等它空闲后再刷新。",
                        p.amber,
                        p.amberSoft,
                        Icons.Outlined.WarningAmber,
                    )
                }
                if (offer.forbiddenMessage.isNotBlank()) {
                    Spacer(Modifier.height(t.spacing.sm))
                    InlineNotice(offer.forbiddenMessage, p.danger, p.dangerSoft, Icons.Outlined.ErrorOutline)
                }
                if (offer.orderReminder.isNotBlank() && order.orderNumber.isBlank()) {
                    Spacer(Modifier.height(t.spacing.sm))
                    InfoRow(Icons.Outlined.Info, offer.orderReminder)
                }

                if (order.orderNumber.isBlank()) {
                    Spacer(Modifier.height(t.spacing.sm))
                    Text("选择洗涤套餐", color = p.textDim, fontSize = t.type.caption, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(t.spacing.xs))
                    val modes = offer.selectableModes
                    if (modes.isEmpty()) {
                        InlineNotice("这台设备暂时没有可选套餐。", p.amber, p.amberSoft, Icons.Outlined.WarningAmber)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(t.spacing.xs)) {
                            modes.forEach { mode ->
                                YouxiModeRow(
                                    mode = mode,
                                    selected = mode.modelCode == order.modelCode,
                                    enabled = !locked,
                                    onClick = { onSelectModel(mode.modelCode) },
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(t.spacing.sm))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("应付金额", color = p.textDim, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        when {
                            order.priceLoading -> Text("查询中…", color = p.textDim, fontSize = 13.sp)
                            order.priceError.isNotBlank() -> Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "查价失败",
                                    color = p.danger,
                                    fontSize = 13.sp,
                                    modifier = Modifier.clickable(enabled = !order.busy) { onRetryPrice() },
                                )
                            }
                            order.price.isNotBlank() -> Text(
                                "¥${order.price}",
                                color = p.accent,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            else -> Text("—", color = p.textDim, fontSize = 13.sp)
                        }
                    }
                    if (order.priceError.isNotBlank()) {
                        Spacer(Modifier.height(t.spacing.xs))
                        InlineNotice(order.priceError, p.danger, p.dangerSoft, Icons.Outlined.ErrorOutline)
                    }
                    Spacer(Modifier.height(t.spacing.xs))
                    InfoRow(
                        Icons.Outlined.Info,
                        if (offer.immediateStart) {
                            "创建订单不扣款；付款后点「启动设备」立即开始（orderMinutes = 0）。"
                        } else {
                            "创建订单不扣款；本设备不支持支付后立即启动，订单不会预约（orderMinutes 为空）。"
                        },
                    )
                    if (order.actionError.isNotBlank()) {
                        Spacer(Modifier.height(t.spacing.sm))
                        InlineNotice(order.actionError, p.danger, p.dangerSoft, Icons.Outlined.ErrorOutline)
                    }
                    if (order.message.isNotBlank()) {
                        Spacer(Modifier.height(t.spacing.sm))
                        InlineNotice(order.message, p.accent, p.accentSoft, Icons.Outlined.Info)
                    }
                    Spacer(Modifier.height(t.spacing.md))
                    Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                        GlassButton(
                            text = if (order.creating) "正在创建订单…" else "创建订单（不扣款）",
                            onClick = onCreate,
                            enabled = offer.canOrder && order.selectedMode != null && !order.busy &&
                                !order.priceLoading && order.priceError.isBlank(),
                            modifier = Modifier.weight(1f),
                            height = 42.dp,
                        )
                        GlassButton(text = "收起", onClick = onDismiss, enabled = !order.busy, height = 42.dp)
                    }
                } else {
                    Spacer(Modifier.height(t.spacing.sm))
                    Text("订单号", color = p.textDim, fontSize = t.type.caption, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            order.orderNumber,
                            color = p.text,
                            fontSize = t.type.body,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .weight(1f)
                                // 1.8.2：接口换了订单号字段后长度可能变化，一律折行显示，不截断。
                                .clickable { onCopyOrder(order.orderNumber) },
                            maxLines = 2,
                        )
                        GlassButton(
                            text = "复制",
                            onClick = { onCopyOrder(order.orderNumber) },
                            height = 36.dp,
                        )
                    }
                    val mode = order.selectedMode
                    if (mode != null) {
                        Spacer(Modifier.height(t.spacing.xs))
                        InfoRow(Icons.Outlined.Info, "套餐：${mode.displayName}")
                    }
                    if (order.orderStateName.isNotBlank()) {
                        InfoRow(Icons.Outlined.Info, "订单状态：${order.orderStateName}")
                    }
                    if (order.payState != null && order.payState != 1 && !order.paid) {
                        // 1.8.2：查单拿到了明确状态（例如 0 = 未支付），告诉用户服务端还认为没付。
                        Spacer(Modifier.height(t.spacing.xs))
                        InfoRow(Icons.Outlined.Info, "悠洗记录的支付状态码：${order.payState}（1 = 已支付）")
                    }

                    Spacer(Modifier.height(t.spacing.sm))
                    InlineNotice(
                        text = if (order.paid) {
                            "已查到支付成功。点「启动设备」让这台机器开始工作。"
                        } else {
                            "点「微信支付」在收银台付款，或用「余额支付」扣余额；也可以复制订单号到微信悠洗付款，付完点「刷新支付状态」确认到账。"
                        },
                        tint = if (order.paid) p.green else p.accent,
                        background = if (order.paid) p.greenSoft else p.accentSoft,
                        icon = if (order.paid) Icons.Outlined.Info else Icons.Outlined.Info,
                    )
                    if (order.actionError.isNotBlank()) {
                        Spacer(Modifier.height(t.spacing.sm))
                        InlineNotice(order.actionError, p.danger, p.dangerSoft, Icons.Outlined.ErrorOutline)
                    }
                    if (order.message.isNotBlank()) {
                        Spacer(Modifier.height(t.spacing.sm))
                        InlineNotice(order.message, p.accent, p.accentSoft, Icons.Outlined.Info)
                    }
                    Spacer(Modifier.height(t.spacing.md))
                    Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                        if (!order.paid && !order.started) {
                            GlassButton(
                                text = if (order.paying) "等待支付结果…" else "微信支付",
                                onClick = onPay,
                                enabled = !order.busy,
                                modifier = Modifier.weight(1f),
                                height = 42.dp,
                            )
                            GlassButton(
                                text = if (order.balancePaying) "余额扣款中…" else "余额支付",
                                onClick = onBalancePay,
                                enabled = !order.busy && order.orderNumber.isNotBlank() && !order.balanceConfirm,
                                modifier = Modifier.weight(1f),
                                height = 42.dp,
                            )
                        }
                        GlassButton(
                            text = if (order.checking) "查询中…" else "刷新支付状态",
                            onClick = onRefreshPay,
                            enabled = !order.busy,
                            modifier = Modifier.weight(1f),
                            height = 42.dp,
                        )
                    }
                    if (order.balanceConfirm) {
                        Spacer(Modifier.height(t.spacing.sm))
                        InlineNotice(
                            text = "确认用悠洗余额支付 ¥${order.price}？扣款成功后订单立即生效，余额不足会被服务端拒绝。",
                            tint = p.danger,
                            background = p.dangerSoft,
                            icon = Icons.Outlined.ErrorOutline,
                        )
                        Spacer(Modifier.height(t.spacing.xs))
                        Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                            GlassButton(
                                text = "确认余额支付",
                                onClick = onBalanceConfirm,
                                enabled = !order.busy,
                                modifier = Modifier.weight(1f),
                                height = 42.dp,
                            )
                            GlassButton(
                                text = "取消",
                                onClick = onBalanceCancel,
                                enabled = !order.busy,
                                height = 42.dp,
                            )
                        }
                    }
                    Spacer(Modifier.height(t.spacing.xs))
                    Row(horizontalArrangement = Arrangement.spacedBy(t.spacing.sm)) {
                        GlassButton(
                            text = when {
                                order.starting -> "启动中…"
                                order.started -> "已提交启动"
                                else -> "启动设备"
                            },
                            onClick = onStart,
                            enabled = order.paid && !order.started && !order.busy,
                            modifier = Modifier.weight(1f),
                            height = 42.dp,
                        )
                        GlassButton(
                            text = "收起",
                            onClick = onDismiss,
                            enabled = !order.busy,
                            height = 42.dp,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(t.spacing.sm))
        InfoRow(Icons.Outlined.Info, "点「微信支付」会复制订单号并打开微信悠洗订单页（payWay = 2）；余额支付（payWay = 3）会先在本页二次确认。到账以悠洗查单为准。")
    }
}

@Composable
private fun YouxiModeRow(
    mode: YouxiRentMode,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val amount = mode.activityPrice ?: mode.price
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(t.radii.medium))
            .background(if (selected) p.accentSoft else p.surfaceAlt)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = t.spacing.md, vertical = t.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            mode.displayName,
            color = if (selected) p.accent else p.text,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        if (mode.activityPrice != null && mode.activityPrice < mode.price) {
            Text(
                "¥${formatYouxiYuan(mode.price)}",
                color = p.textDim,
                fontSize = 12.sp,
                modifier = Modifier.padding(end = t.spacing.xs),
            )
        }
        Text(
            "¥${formatYouxiYuan(amount)}",
            color = if (selected) p.accent else p.text,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

// ---------------- 小组件 ----------------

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
