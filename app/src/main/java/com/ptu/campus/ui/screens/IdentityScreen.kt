package com.ptu.campus.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Nfc
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ptu.campus.data.IdentityInfo
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.BarcodeView
import com.ptu.campus.ui.EmptyState
import com.ptu.campus.ui.FullscreenBarcode
import com.ptu.campus.ui.OfficialLinkButton
import com.ptu.campus.ui.PageHeader
import com.ptu.campus.ui.PtuCard
import com.ptu.campus.ui.PtuTextField
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.QrCodeView
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.Segmented
import com.ptu.campus.ui.TopBar
import com.ptu.campus.ui.IdCardBackgroundCard
import com.ptu.campus.ui.rememberImagePicker
import com.ptu.campus.wanxiao.WanxiaoDestination
import com.ptu.campus.wanxiao.WanxiaoLauncher
import com.ptu.campus.wanxiao.capture.OfficialCampusCodeStore
import kotlinx.coroutines.delay

@Composable
fun IdentityScreen(vm: AppViewModel, onBack: () -> Unit, startOnPayment: Boolean, onOpenNfc: () -> Unit = {}) {
    Column(Modifier.fillMaxSize()) {
        PageHeader(
            title = if (startOnPayment) "付款二维码" else "校园身份码",
            eyebrow = if (startOnPayment) "PAYMENT CODE" else "CAMPUS IDENTITY",
            subtitle = "本机保存码值，白底黑码全屏展示",
            onBack = onBack,
            modifier = Modifier.statusBarsPadding(),
        )
        IdentityBody(vm = vm, initialOnPayment = startOnPayment, modifier = Modifier.weight(1f), onOpenNfc = onOpenNfc)
    }
}

@Composable
fun IdentityBody(
    vm: AppViewModel,
    initialOnPayment: Boolean = false,
    modifier: Modifier = Modifier,
    onOpenNfc: () -> Unit = {},
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    val id = vm.data.identity
    // 两个官方入口的地址统一走远程配置（service_links）：远程合法覆盖优先，否则包内默认。
    val officialSiteUrl = com.ptu.campus.remote.rememberServiceUrl(com.ptu.campus.remote.ServiceLinks.OFFICIAL_SITE)
    val payPlatformUrl = com.ptu.campus.remote.rememberServiceUrl(com.ptu.campus.remote.ServiceLinks.PAY_PLATFORM)
    var page by remember { mutableStateOf(if (initialOnPayment) 1 else 0) }
    var fullCode by remember { mutableStateOf<String?>(null) }
    var fullLabel by remember { mutableStateOf("") }
    var showBind by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val capture by OfficialCampusCodeStore.state.collectAsStateWithLifecycle()
    val now by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(250L)
        }
    }
    val liveOfficial = capture.activeCode(now)
    var officialFullscreen by remember { mutableStateOf(false) }
    LaunchedEffect(liveOfficial) {
        if (liveOfficial == null) officialFullscreen = false
    }

    val campusCode = id.campusCode
    val payCode = id.paymentCode
    val hasOfficial = id.loggedIn && campusCode.isNotBlank()
    // 身份卡背景：与 V2 服务页顶部那张卡共用同一份 AppData 字段。
    val data = vm.data
    var pendingBackgroundUri by remember { mutableStateOf<String?>(null) }
    val pickIdCardBg = rememberImagePicker { uri ->
        pendingBackgroundUri = uri
    }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = t.spacing.page).padding(bottom = 110.dp),
    ) {
        Segmented(
            options = listOf("校园身份码", "付款二维码"),
            selected = page,
            onSelect = { page = it },
            modifier = Modifier.padding(top = 6.dp),
        )
        Spacer(Modifier.height(12.dp))

        if (page == 0) {
            if (hasOfficial) {
                PtuCard(Modifier.fillMaxWidth(), onClick = { fullCode = campusCode; fullLabel = "莆田学院 · 校园身份码" }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.width(40.dp).height(40.dp).clip(RoundedCornerShape(12.dp)).background(p.accentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(id.name.take(1), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.accent)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(id.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.text, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Text("${id.studentNo} · ${id.college}", fontSize = 12.sp, color = p.textDim, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Text("${id.major} ${id.className}", fontSize = 12.sp, color = p.textDim, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).padding(horizontal = 10.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BarcodeView(value = campusCode, modifier = Modifier.fillMaxWidth().height(96.dp))
                        Spacer(Modifier.height(10.dp))
                    Text(campusCode, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFF111827), letterSpacing = 1.sp, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("轻触卡片全屏显示条码", fontSize = 11.sp, color = p.textDim)
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { fullCode = campusCode; fullLabel = "莆田学院 · 校园身份码" },
                    modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                ) { Text("全屏显示身份码", fontSize = 14.sp) }
            } else {
                PtuCard(Modifier.fillMaxWidth()) {
                    EmptyState(
                        title = "尚未绑定校园身份码",
                        message = "读取校园卡、手环或另一台手机的 NFC 标签；也可在下方手动录入官方码值。",
                        actionLabel = "NFC 读卡写入",
                        onAction = onOpenNfc,
                        icon = Icons.Outlined.Nfc,
                    )
                }
                Spacer(Modifier.height(10.dp))
                PtuCard(Modifier.fillMaxWidth()) {
                    Text("官方入口", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                    Spacer(Modifier.height(8.dp))
                    if (officialSiteUrl != null) OfficialLinkButton("打开莆田学院官网", officialSiteUrl)
                }
            }
            Spacer(Modifier.height(10.dp))
            // 两个分支之后都挂同一张设置卡：无论是否绑定码，都能把身份卡换成自己的图片。
            PtuCard(Modifier.fillMaxWidth()) {
                IdCardBackgroundCard(
                    data = data,
                    onPickImage = pickIdCardBg,
                    onReset = {
                        vm.setIdCardImageUri("")
                        vm.note("身份卡背景已恢复默认波浪图")
                    },
                    onScrim = vm::setIdCardScrim,
                    onFit = vm::setIdCardFit,
                )
            }
            pendingBackgroundUri?.let { uri ->
                var cropScale by remember(uri) { mutableStateOf(1f) }
                var cropOffset by remember(uri) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                var cropError by remember(uri) { mutableStateOf(false) }
                var cropViewport by remember(uri) { mutableStateOf(androidx.compose.ui.geometry.Size.Zero) }
                val preview = com.ptu.campus.ui.rememberUriImage(uri, 2048)
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { pendingBackgroundUri = null },
                    title = { Text("预览身份卡背景") },
                    text = {
                        if (preview != null) {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(2.4f).clip(RoundedCornerShape(12.dp))
                                    .onSizeChanged { cropViewport = androidx.compose.ui.geometry.Size(it.width.toFloat(), it.height.toFloat()) }
                                    .pointerInput(uri) {
                                        detectDragGestures { change, drag ->
                                            change.consume()
                                            cropOffset = com.ptu.campus.ui.IdCardCropGeometry.clampTranslation(
                                                preview.width.toFloat(), preview.height.toFloat(), size.width.toFloat(), size.height.toFloat(),
                                                cropScale, cropOffset.x + drag.x, cropOffset.y + drag.y,
                                            ).let { androidx.compose.ui.geometry.Offset(it.x, it.y) }
                                        }
                                    }
                            ) {
                                androidx.compose.foundation.Image(
                                    bitmap = preview,
                                    contentDescription = "待保存身份卡背景，拖动调整裁剪位置",
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().graphicsLayer {
                                        scaleX = cropScale
                                        scaleY = cropScale
                                        translationX = cropOffset.x
                                        translationY = cropOffset.y
                                    },
                                )
                                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                                    drawRoundRect(color = androidx.compose.ui.graphics.Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()), cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()))
                                }
                                Text(
                                    "拖动调整框选区域 · 缩放 ${"%.1f".format(cropScale)}×",
                                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp),
                                    color = Color.White, fontSize = 10.sp,
                                )
                            }
                            androidx.compose.material3.Slider(
                                value = cropScale,
                                onValueChange = {
                                    cropScale = it
                                    if (cropViewport.width > 0f && cropViewport.height > 0f) {
                                        cropOffset = com.ptu.campus.ui.IdCardCropGeometry.clampTranslation(
                                            preview.width.toFloat(), preview.height.toFloat(), cropViewport.width, cropViewport.height,
                                            it, cropOffset.x, cropOffset.y,
                                        ).let { bounded -> androidx.compose.ui.geometry.Offset(bounded.x, bounded.y) }
                                    }
                                },
                                valueRange = 1f..2.5f,
                            )
                            if (cropError) Text("图片保存失败，请重新选择其他图片。", color = Color(0xFFB3261E), fontSize = 12.sp)
                        } else Text("图片无法读取或格式无效，请重新选择。")
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            runCatching {
                                val normalized = com.ptu.campus.ui.IdCardCropGeometry.clampTranslation(
                                    preview?.width?.toFloat() ?: error("图片无法解码"), preview.height.toFloat(),
                                    cropViewport.width, cropViewport.height, cropScale, cropOffset.x, cropOffset.y,
                                )
                                com.ptu.campus.ui.cropPreviewUri(
                                    ctx, uri, cropScale,
                                    com.ptu.campus.ui.IdCardCropGeometry.normalizedOffset(normalized.x, cropViewport.width),
                                    com.ptu.campus.ui.IdCardCropGeometry.normalizedOffset(normalized.y, cropViewport.height),
                                    targetW = (cropViewport.width * 2f).toInt().coerceAtLeast(2),
                                    targetH = (cropViewport.height * 2f).toInt().coerceAtLeast(2),
                                )
                            }.onSuccess { croppedUri ->
                                val previous = vm.data.idCardImageUri
                                vm.setIdCardImageUri(croppedUri)
                                if (previous != croppedUri) com.ptu.campus.ui.deleteGeneratedIdCardCrop(ctx, previous)
                                vm.setIdCardFit("crop")
                                pendingBackgroundUri = null
                                vm.note("身份卡背景已更新")
                            }.onFailure { cropError = true }
                        }, enabled = preview != null && cropViewport.width > 0f && cropViewport.height > 0f) { Text("保存裁剪预览") }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingBackgroundUri = null }) { Text("取消") }
                    },
                )
            }
        } else {
            OfficialCampusCodeCard(
                capture = capture,
                nowMillis = now,
                onOpenFullscreen = { officialFullscreen = true },
                onOpenOfficial = { WanxiaoLauncher.open(ctx, WanxiaoDestination.CAMPUS_CODE) },
            )
            Spacer(Modifier.height(12.dp))
            if (liveOfficial != null) {
                // 实时码优先：静态旧码暂不展示，避免用户或扫码枪误扫已过期的码；存储的数据并未删除。
                PtuCard(Modifier.fillMaxWidth()) {
                    Text("实时码优先", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "上方是刚从官方前台画面识别出的当前动态码。它在有效期内，本页暂不显示本机保存的旧付款码，避免误扫过期码；原有码值未删除，实时码失效后会恢复原显示。",
                        fontSize = 11.sp, color = p.textDim, lineHeight = 17.sp,
                    )
                }
            } else {
                if (id.loggedIn && payCode.isNotBlank()) {
                    PtuCard(Modifier.fillMaxWidth(), onClick = { fullCode = payCode; fullLabel = "莆田学院 · 校内付款码" }) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                            Box(
                                Modifier.size(200.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                QrCodeView(payCode, Modifier.fillMaxSize())
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(payCode, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text, letterSpacing = 0.5.sp)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { fullCode = payCode; fullLabel = "莆田学院 · 校内付款码" },
                        modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    ) { Text("全屏显示付款码", fontSize = 14.sp) }
                } else {
                    PtuCard(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("完美校园 · 校园码", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = p.text, modifier = Modifier.weight(1f))
                            Text("17code · 动态 TOTP", fontSize = 10.sp, color = p.accent)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "付款码用的是完美校园的校园码（虚拟卡 17code）。它是完美校园 App 在本机用卡片密钥按时间生成的动态码（HCE），服务端没有取码接口，本机也无法离线伪造。下面按钮直达完美校园 App 的校园码页面；也可以用 NFC 从另一台手机读码，或把 App 里显示的码值录入。",
                            fontSize = 12.sp, color = p.textDim, lineHeight = 18.sp,
                        )
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { WanxiaoLauncher.open(ctx, WanxiaoDestination.CAMPUS_CODE) },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                                modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                            ) { Text("打开完美校园校园码", fontSize = 13.sp) }
                            OutlinedButton(
                                onClick = { showBind = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                            ) { Text("录入校园码", fontSize = 13.sp) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            SectionLabel("官方入口")
            PtuCard(Modifier.fillMaxWidth()) {
                Text("莆田学院缴费平台", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                Spacer(Modifier.height(4.dp))
                Text(payPlatformUrl.orEmpty(), fontSize = 12.sp, color = p.textDim, maxLines = 2)
                Spacer(Modifier.height(8.dp))
                if (payPlatformUrl != null) OfficialLinkButton("打开官方缴费平台", payPlatformUrl)
            }
        }

        Spacer(Modifier.height(12.dp))
        PtuCard(Modifier.fillMaxWidth()) {
            Text(if (id.loggedIn) "更新 / 解绑官方码" else "已经拿到官方码？", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.text)
            Spacer(Modifier.height(4.dp))
            Text(
                "来源：" + when (id.codeSource) { "nfc" -> "NFC 读卡（${id.tagType.ifBlank { "未知卡片" }} · UID ${id.tagUid.ifBlank { "—" }}）"; "manual" -> "手动录入"; "official" -> "官方渠道"; else -> "未设置" } +
                    "。把学校官方渠道显示的校园身份码 / 付款码原样录入，本机离线生成 Code128 条码与二维码展示。码值只保存在本机，不上传；失效后请重新读卡或录入更新。",
                fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp,
            )
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onOpenNfc,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                ) { Text("NFC 读卡", fontSize = 13.sp) }
                Button(
                    onClick = { showBind = true },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                ) { Text(if (id.loggedIn) "更新码值" else "录入官方码", fontSize = 13.sp) }
                if (id.loggedIn) {
                    OutlinedButton(
                        onClick = {
                            vm.setIdentity(id.copy(loggedIn = false, campusCode = "", paymentCode = "", codeUpdatedAt = 0L))
                            vm.note("已解绑并清除本机保存的码值")
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = t.spacing.touch),
                    ) { Text("解绑并清除", fontSize = 13.sp) }
                }
            }
            if (id.codeUpdatedAt > 0L) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "码值更新时间：" + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(id.codeUpdatedAt)),
                    fontSize = 11.sp, color = p.textDim,
                )
            }
        }
    }

    val code = fullCode
    if (code != null) {
        FullscreenBarcode(code = code, label = fullLabel, onClose = { fullCode = null })
    }
    if (officialFullscreen && liveOfficial != null) {
        FullscreenOfficialCampusCode(payload = liveOfficial, expiresAt = capture.expiresAt, onClose = { officialFullscreen = false })
    }
    if (showBind) {
        BindIdentityDialog(vm, id, onDismiss = { showBind = false })
    }
}

@Composable
private fun BindIdentityDialog(vm: AppViewModel, initial: IdentityInfo, onDismiss: () -> Unit) {
    val p = PtuTheme.palette
    var name by remember { mutableStateOf(initial.name) }
    var studentNo by remember { mutableStateOf(initial.studentNo) }
    var college by remember { mutableStateOf(initial.college) }
    var major by remember { mutableStateOf(initial.major) }
    var className by remember { mutableStateOf(initial.className) }
    var campusCode by remember { mutableStateOf(initial.campusCode) }
    var paymentCode by remember { mutableStateOf(initial.paymentCode) }
    var err by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text("录入官方码", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = p.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("只填写你从学校官方渠道实际拿到的内容，留空的项不会显示。", fontSize = 11.sp, color = p.textDim, lineHeight = 16.sp)
                Spacer(Modifier.height(6.dp))
                PtuTextField(value = name, onValueChange = { name = it }, label = "姓名")
                Spacer(Modifier.height(6.dp))
                PtuTextField(value = studentNo, onValueChange = { studentNo = it }, label = "学号")
                Spacer(Modifier.height(6.dp))
                PtuTextField(value = college, onValueChange = { college = it }, label = "学院")
                Spacer(Modifier.height(6.dp))
                PtuTextField(value = major, onValueChange = { major = it }, label = "专业")
                Spacer(Modifier.height(6.dp))
                PtuTextField(value = className, onValueChange = { className = it }, label = "班级")
                Spacer(Modifier.height(6.dp))
                PtuTextField(
                    value = campusCode, onValueChange = { campusCode = it.filter { ch -> ch.code in 32..126 } },
                    label = "校园身份码（官方条码下方数字/字母）",
                )
                Spacer(Modifier.height(6.dp))
                PtuTextField(
                    value = paymentCode, onValueChange = { paymentCode = it.trim() },
                    label = "付款二维码内容（可留空）",
                )
                if (err.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Text(err, fontSize = 12.sp, color = p.danger) }
            }
        },
        confirmButton = {
            TextButton(modifier = Modifier.heightIn(min = PtuTheme.tokens.spacing.touch), onClick = {
                val c = campusCode.trim()
                val pay = paymentCode.trim()
                when {
                    name.isBlank() -> err = "请填写姓名"
                    c.isEmpty() && pay.isEmpty() -> err = "身份码与付款码至少填一项"
                    c.isNotEmpty() && c.length > 48 -> err = "身份码过长（Code128 最多 48 个 ASCII 字符）"
                    else -> {
                        vm.setIdentity(
                            initial.copy(
                                name = name.trim(), studentNo = studentNo.trim(), college = college.trim(),
                                major = major.trim(), className = className.trim(),
                                campusCode = c, paymentCode = pay,
                                codeUpdatedAt = System.currentTimeMillis(), loggedIn = true,
                                codeSource = "manual", tagType = "", tagUid = "", tagTech = "",
                            )
                        )
                        vm.note("已保存官方码值")
                        onDismiss()
                    }
                }
            }) { Text("保存", color = p.accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = PtuTheme.tokens.spacing.touch)) { Text("取消", color = p.textDim) } },
    )
}
