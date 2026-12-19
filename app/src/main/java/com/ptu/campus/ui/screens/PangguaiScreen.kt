package com.ptu.campus.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalLaundryService
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.pangguai.PangguaiAttachItem
import com.ptu.campus.pangguai.PangguaiClient
import com.ptu.campus.pangguai.PangguaiGoods
import com.ptu.campus.pangguai.PangguaiReserve
import com.ptu.campus.pangguai.PangguaiScan
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.ErrorState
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
import com.ptu.campus.ui.PangguaiUiState
import com.ptu.campus.wanxiao.capture.OfficialQrDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 胖乖生活（v1.6.1）：短信登录 → 识别设备二维码 / 相册识码 / 手动编码 → 只读设备资料。
 * 页面全部复用 PtuTheme 与通用组件；不包含解锁、预约提交、下单或支付。
 */
@Composable
fun PangguaiScreen(vm: AppViewModel, onBack: () -> Unit) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val controller = vm.pangguai
    val ui = controller.ui
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var scanMode by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmLogout by rememberSaveable { mutableStateOf(false) }

    val pickQrImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val decoded = withContext(Dispatchers.IO) { decodeQrImage(context, uri) }
                if (decoded.isNullOrBlank()) {
                    vm.note("没有从图片中识别到二维码，请换一张清晰图片或直接粘贴内容")
                } else {
                    scanMode = null
                    controller.updateLookupInput(decoded)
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
    LaunchedEffect(ui.loggedIn) { scanMode = null }
    BackHandler(enabled = ui.captchaVisible) { controller.cancelCaptcha() }
    val announcement = remember(ui.goods?.announcementContent) {
        ui.goods?.announcementContent?.let { announcementText(it) }.orEmpty()
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            TopBar("胖乖生活", onBack = onBack) {
                Box(Modifier.padding(end = t.spacing.sm)) {
                    PtuStatusBadge("只读查询", tint = p.accent, containerColor = p.accentSoft)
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
                if (!ui.loggedIn) {
                    item(key = "pangguai_login") { PangguaiLoginCard(ui, controller) }
                } else {
                    item(key = "pangguai_account") {
                        PangguaiAccountCard(ui, onLogout = { confirmLogout = true })
                    }
                    item(key = "pangguai_scan") {
                        PangguaiScanCard(
                            ui = ui,
                            scanMode = scanMode,
                            onMode = { if (!ui.lookupBusy) scanMode = it },
                            onPickImage = { if (!ui.lookupBusy) pickQrImage.launch("image/*") },
                            onInputChange = controller::updateLookupInput,
                            onQuery = { controller.lookup(ui.lookupInput, scanMode) },
                        )
                    }
                    ui.scan?.let { scan ->
                        item(key = "pangguai_scan_result") {
                            PangguaiScanSummary(scan, ui.lookupKey)
                        }
                    }
                    if (ui.lookupBusy) {
                        item(key = "pangguai_lookup_loading") {
                            PtuCard(Modifier.fillMaxWidth()) { LoadingState("正在识别设备…") }
                        }
                    }
                    if (ui.goodsLoading) {
                        item(key = "pangguai_goods_loading") {
                            PtuCard(Modifier.fillMaxWidth()) { LoadingState("正在读取设备详情…") }
                        }
                    }
                    if (ui.goodsError.isNotBlank() && !ui.goodsLoading) {
                        item(key = "pangguai_goods_error") {
                            PtuCard(Modifier.fillMaxWidth()) {
                                ErrorState(
                                    message = ui.goodsError,
                                    onRetry = { controller.retryGoods() },
                                    title = "设备详情读取失败",
                                )
                            }
                        }
                    }
                    ui.goods?.let { goods ->
                        item(key = "pangguai_goods") { PangguaiGoodsCard(goods) }
                    }
                    if (announcement.isNotBlank()) {
                        item(key = "pangguai_announcement") { PangguaiAnnouncement(announcement) }
                    }
                    if (ui.attachments.isNotEmpty()) {
                        item(key = "pangguai_attachments") { PangguaiAttachments(ui.attachments) }
                    }
                    if (ui.reserves.isNotEmpty()) {
                        item(key = "pangguai_reserves") { PangguaiReserves(ui.reserves) }
                    }
                }
                item(key = "pangguai_footer") {
                    Text(
                        text = "胖乖生活为独立第三方服务，接口与设备可用性可能随官方版本调整。",
                        fontSize = t.type.caption,
                        lineHeight = 18.sp,
                        color = p.textDim,
                    )
                }
            }
        }
        if (ui.captchaVisible) {
            PangguaiCaptchaOverlay(
                ready = ui.captchaReady,
                onReady = { controller.onCaptchaReady() },
                onVerify = { ticket -> controller.submitCaptcha(ticket) },
                onClose = { controller.cancelCaptcha() },
                onError = { controller.onCaptchaUnavailable() },
                onCancel = { controller.cancelCaptcha() },
            )
        }
    }

    if (confirmLogout) {
        PtuDialog(
            onDismissRequest = { confirmLogout = false },
            title = "退出胖乖生活？",
            text = "将清除本机保存的登录凭证与当前设备查询结果，下次需要重新用短信验证码登录。",
            confirmLabel = "退出登录",
            onConfirm = {
                confirmLogout = false
                controller.logout()
            },
        )
    }
}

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
                    "登录后识别设备二维码，查看设备资料、可选附加项与可预约服务。",
                    color = p.textDim,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                )
            }
        }
        Spacer(Modifier.height(t.spacing.md))
        InlineNotice(
            text = "当前版本仅提供信息查询，不解锁设备、不提交预约、不下单、不支付。",
            tint = p.accent,
            background = p.surfaceAlt,
            icon = Icons.Outlined.Info,
        )
    }
}

@Composable
private fun PangguaiLoginCard(ui: PangguaiUiState, controller: com.ptu.campus.ui.PangguaiController) {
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
        Spacer(Modifier.height(t.spacing.md))
        PtuTextField(
            value = ui.phoneInput,
            onValueChange = controller::updatePhone,
            label = "手机号",
            placeholder = "请输入 11 位手机号",
            enabled = !ui.busy,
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
        if (ui.error.isNotBlank()) {
            Spacer(Modifier.height(t.spacing.sm))
            InlineNotice(
                text = ui.error,
                tint = p.danger,
                background = p.dangerSoft,
                icon = Icons.Outlined.ErrorOutline,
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
            enabled = !ui.busy && ui.smsCooldown == 0,
            modifier = Modifier.fillMaxWidth(),
        )
        if (ui.smsSentTo.isNotBlank()) {
            Spacer(Modifier.height(t.spacing.sm))
            GlassButton(
                text = "登录",
                onClick = { controller.verifySms() },
                enabled = !ui.busy && ui.codeInput.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(t.spacing.md))
        Text(
            "短信验证码仅用于本次登录，不会保存；登录凭证由系统密钥库加密后保存在本机。",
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

@Composable
private fun PangguaiScanCard(
    ui: PangguaiUiState,
    scanMode: String?,
    onMode: (String?) -> Unit,
    onPickImage: () -> Unit,
    onInputChange: (String) -> Unit,
    onQuery: () -> Unit,
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    PtuCard(Modifier.fillMaxWidth()) {
        Text("识别设备", color = p.text, fontSize = t.type.section, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            "粘贴设备二维码链接或从相册识码；也可以选择字段后手动输入编码。",
            color = p.textDim,
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
        Spacer(Modifier.height(t.spacing.md))
        PtuTextField(
            value = ui.lookupInput,
            onValueChange = onInputChange,
            label = "二维码链接 / 设备编码",
            placeholder = "粘贴包含 NQT、IMEI 或 SN 的链接",
            enabled = !ui.lookupBusy,
            singleLine = false,
            leadingIcon = { Icon(Icons.Outlined.QrCode2, contentDescription = null, tint = p.textDim) },
        )
        Spacer(Modifier.height(t.spacing.sm))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
        ) {
            PillChip(
                text = "自动识别",
                selected = scanMode == null,
                onClick = { onMode(null) },
            )
            PangguaiClient.SCAN_KEYS.forEach { key ->
                PillChip(
                    text = if (key == "goodsId") "商品 ID" else key,
                    selected = scanMode == key,
                    onClick = { onMode(key) },
                )
            }
        }
        Spacer(Modifier.height(t.spacing.sm))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(t.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassButton(
                text = if (ui.lookupBusy) "查询中…" else "查询设备",
                onClick = onQuery,
                enabled = !ui.lookupBusy && ui.lookupInput.isNotBlank(),
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = onPickImage,
                enabled = !ui.lookupBusy,
                modifier = Modifier.weight(1f).heightIn(min = t.spacing.touch),
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, p.line),
                contentPadding = PaddingValues(horizontal = t.spacing.sm),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color.Transparent,
                    contentColor = p.accent,
                    disabledContentColor = p.textDim,
                ),
            ) {
                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("相册识码", fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (ui.lookupError.isNotBlank()) {
            Spacer(Modifier.height(t.spacing.sm))
            InlineNotice(
                text = ui.lookupError,
                tint = p.danger,
                background = p.dangerSoft,
                icon = Icons.Outlined.ErrorOutline,
            )
        }
        Spacer(Modifier.height(t.spacing.sm))
        Text(
            "自动识别读取二维码中的设备参数；手动输入时请先选择对应字段。",
            color = p.textDim,
            fontSize = t.type.caption,
            lineHeight = 18.sp,
        )
    }
}

@Composable
private fun PangguaiScanSummary(scan: PangguaiScan, lookupKey: String) {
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
        InfoRow(Icons.Outlined.Tag, "识别方式：${if (lookupKey == "goodsId") "商品 ID" else lookupKey}")
        if (scan.categoryCode.isNotBlank()) {
            InfoRow(Icons.Outlined.Sell, "品类编码：${scan.categoryCode}")
        }
        if (scan.shopId.isNotBlank() && scan.shopId != "0") {
            InfoRow(Icons.Outlined.Storefront, "门店编号：${scan.shopId}")
        }
        if (scan.shopCanReserve) {
            InfoRow(Icons.Outlined.EventAvailable, "该门店支持预约")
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
    SectionLabel("设备详情")
    Spacer(Modifier.height(t.spacing.xs))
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
    SectionLabel("可选附加项")
    Spacer(Modifier.height(t.spacing.xs))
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
    SectionLabel("可预约服务")
    Spacer(Modifier.height(t.spacing.xs))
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
