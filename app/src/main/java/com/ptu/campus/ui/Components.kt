package com.ptu.campus.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.ptu.campus.util.Code128

@Composable
fun PtuCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(16.dp),
    color: Color = PtuTheme.palette.surface,
    content: @Composable ColumnScope.() -> Unit,
) {
    GlassCard(
        modifier = modifier,
        onClick = onClick,
        padding = padding,
        radius = PtuTheme.tokens.radii.card,
        color = color,
        content = content,
    )
}

@Composable
fun TopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    PageHeader(
        title = title,
        modifier = Modifier.statusBarsPadding(),
        onBack = onBack,
        actions = actions,
    )
}

/** 统一页面标题；TopBar 是它的状态栏适配版本。 */
@Composable
fun PageHeader(
    title: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val p = PtuTheme.palette
    val t = PtuTheme.tokens
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = t.spacing.sm, vertical = t.spacing.xs)
            .heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = p.text)
            }
        } else {
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = t.spacing.xs)) {
            if (!eyebrow.isNullOrBlank()) {
                Text(
                    eyebrow,
                    color = p.accent,
                    fontSize = t.type.eyebrow,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                title,
                fontSize = t.type.title,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Bold,
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    color = p.textDim,
                    fontSize = t.type.caption,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        actions()
    }
}

@Composable
fun PillChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = PtuTheme.palette
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = PtuTheme.tokens.spacing.touch),
        shape = RoundedCornerShape(50),
        color = if (selected) p.accent else p.chipBg,
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) p.onAccent else p.chipText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun Segmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = PtuTheme.palette
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(p.surfaceAlt)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { i, label ->
            val sel = i == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = PtuTheme.tokens.spacing.touch)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (sel) p.surface else Color.Transparent)
                    .clickable { onSelect(i) }
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontSize = 13.sp,
                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (sel) p.text else p.textDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
fun DemoNote(text: String, modifier: Modifier = Modifier) {
    val p = PtuTheme.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(p.surfaceAlt)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(p.accent))
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 12.sp, color = p.textDim, lineHeight = 17.sp)
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(start = 4.dp, top = 6.dp, bottom = 2.dp),
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = PtuTheme.palette.textDim,
    )
}

@Composable
fun InfoRow(icon: ImageVector, text: String, modifier: Modifier = Modifier, color: Color? = null) {
    val p = PtuTheme.palette
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = color ?: p.textDim, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 12.sp, color = color ?: p.textDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun EmptyHint(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 36.dp), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 13.sp, color = PtuTheme.palette.textDim)
    }
}

/** 有明确下一步操作的空态。 */
@Composable
fun EmptyState(
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "暂无内容",
    message: String? = null,
    icon: ImageVector = Icons.Outlined.Inbox,
) {
    val p = PtuTheme.palette
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = p.textDim, modifier = Modifier.size(32.dp))
        Text(title, color = p.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        if (!message.isNullOrBlank()) {
            Text(message, color = p.textDim, fontSize = 14.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
        }
        GlassButton(actionLabel, onClick = onAction)
    }
}

@Composable
fun LoadingState(
    message: String = "正在加载",
    modifier: Modifier = Modifier,
) {
    val p = PtuTheme.palette
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        CircularProgressIndicator(color = p.accent, trackColor = p.surfaceAlt)
        Text(message, color = p.textDim, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}

/** 错误态始终提供重试入口。 */
@Composable
fun ErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "加载失败",
    retryLabel: String = "重试",
    icon: ImageVector = Icons.Outlined.ErrorOutline,
) {
    val p = PtuTheme.palette
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = p.danger, modifier = Modifier.size(32.dp))
        Text(title, color = p.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(message, color = p.textDim, fontSize = 14.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
        GlassButton(retryLabel, onClick = onRetry)
    }
}

/** 通用列表行；可点击及禁用状态均保留 48dp 以上触控区域和可读文字。 */
@Composable
fun PtuListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leadingIcon: ImageVector? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    val p = PtuTheme.palette
    val clickModifier = if (onClick == null) Modifier else Modifier.clickable(enabled = enabled, onClick = onClick)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(clickModifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (leadingIcon != null) {
            Icon(
                leadingIcon,
                contentDescription = null,
                tint = if (enabled) p.accent else p.textDim,
                modifier = Modifier.size(24.dp),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                color = if (enabled) p.text else p.textDim,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    color = p.textDim,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            trailing()
        } else if (onClick != null) {
            Icon(
                Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = p.textDim,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/** 与四主题令牌一致的输入框。 */
@Composable
fun PtuTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    isError: Boolean = false,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val p = PtuTheme.palette
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().heightIn(min = PtuTheme.tokens.spacing.touch),
        enabled = enabled,
        singleLine = singleLine,
        isError = isError,
        label = label?.let { text -> { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        placeholder = placeholder?.let { text -> { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        shape = RoundedCornerShape(PtuTheme.tokens.radii.medium),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = p.text,
            unfocusedTextColor = p.text,
            disabledTextColor = p.textDim,
            focusedContainerColor = p.surface,
            unfocusedContainerColor = p.surface,
            disabledContainerColor = p.surfaceAlt,
            cursorColor = p.accent,
            focusedBorderColor = p.accent,
            unfocusedBorderColor = p.line,
            disabledBorderColor = p.line,
            focusedLabelColor = p.accent,
            unfocusedLabelColor = p.textDim,
            disabledLabelColor = p.textDim,
            focusedPlaceholderColor = p.textDim,
            unfocusedPlaceholderColor = p.textDim,
            disabledPlaceholderColor = p.textDim,
        ),
    )
}

@Composable
fun PtuSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val p = PtuTheme.palette
    Box(modifier.sizeIn(minWidth = PtuTheme.tokens.spacing.touch, minHeight = PtuTheme.tokens.spacing.touch), contentAlignment = Alignment.Center) {
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = p.onAccent,
                checkedTrackColor = p.accent,
                uncheckedThumbColor = p.textDim,
                uncheckedTrackColor = p.surfaceAlt,
                uncheckedBorderColor = p.line,
                disabledCheckedThumbColor = p.surface,
                disabledCheckedTrackColor = p.textDim,
                disabledUncheckedThumbColor = p.textDim,
                disabledUncheckedTrackColor = p.surfaceAlt,
                disabledUncheckedBorderColor = p.line,
            ),
        )
    }
}

/** 统一确认弹窗；按钮保持 48dp 最小高度。 */
@Composable
fun PtuDialog(
    onDismissRequest: () -> Unit,
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    dismissLabel: String = "取消",
) {
    val p = PtuTheme.palette
    AlertDialog(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        shape = RoundedCornerShape(PtuTheme.tokens.radii.sheet),
        containerColor = p.surface,
        titleContentColor = p.text,
        textContentColor = p.textDim,
        title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = { Text(text, lineHeight = 22.sp) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = PtuTheme.tokens.spacing.touch)) {
                Text(confirmLabel, color = p.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest, modifier = Modifier.heightIn(min = PtuTheme.tokens.spacing.touch)) {
                Text(dismissLabel, color = p.textDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
    )
}

private const val MAX_BARCODE_CHARS = 64
private const val MAX_QR_CODE_CHARS = 512

private data class CodeResult<T>(val content: T? = null, val error: String? = null)

private fun encodeBarcode(value: String): CodeResult<BooleanArray> {
    if (value.isBlank()) return CodeResult(error = "条码内容为空，请重新获取")
    if (value.length > MAX_BARCODE_CHARS) return CodeResult(error = "条码内容过长，最多支持 $MAX_BARCODE_CHARS 个字符")
    if (value.any { it.code !in 32..126 }) return CodeResult(error = "条码仅支持 ASCII 可见字符，请改用二维码")
    return runCatching { CodeResult<BooleanArray>(content = Code128.encode(value)) }
        .getOrElse { CodeResult(error = "条码生成失败，请重新获取") }
}

private fun encodeQrCode(value: String): CodeResult<BitMatrix> {
    if (value.isBlank()) return CodeResult(error = "二维码内容为空，请重新获取")
    if (value.length > MAX_QR_CODE_CHARS) return CodeResult(error = "二维码内容过长，最多支持 $MAX_QR_CODE_CHARS 个字符")
    return runCatching {
        val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.CHARACTER_SET to "UTF-8")
        CodeResult<BitMatrix>(content = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 256, 256, hints))
    }.getOrElse { CodeResult(error = "二维码生成失败，请重新获取") }
}

@Composable
private fun CodeFailure(message: String, modifier: Modifier = Modifier) {
    Box(modifier.padding(12.dp), contentAlignment = Alignment.Center) {
        Text(
            message,
            color = Color(0xFF9F2D25),
            fontSize = 12.sp,
            lineHeight = 17.sp,
            textAlign = TextAlign.Center,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Code128 barcode drawn on a white plate. */
@Composable
fun BarcodeView(
    value: String,
    modifier: Modifier = Modifier,
    background: Color = Color.White,
    foreground: Color = Color.Black,
    quietModules: Int = 10,
) {
    val result = remember(value) { encodeBarcode(value) }
    Box(modifier.background(background), contentAlignment = Alignment.Center) {
        val modules = result.content
        if (modules == null) {
            CodeFailure(result.error ?: "条码生成失败，请重新获取", Modifier.fillMaxSize())
            return@Box
        }
        Canvas(modifier = Modifier.fillMaxSize()) {
            val quiet = quietModules.coerceAtLeast(0)
            val total = modules.size + quiet * 2
            if (total <= 0) return@Canvas
            val unit = size.width / total
            var x = quiet * unit
            var i = 0
            while (i < modules.size) {
                if (modules[i]) {
                    var run = 1
                    while (i + run < modules.size && modules[i + run]) run++
                    drawRect(color = foreground, topLeft = Offset(x, 0f), size = Size(unit * run, size.height))
                    x += unit * run
                    i += run
                } else {
                    x += unit
                    i++
                }
            }
        }
    }
}

/** QR code drawn on a white plate. */
@Composable
fun QrCodeView(
    value: String,
    modifier: Modifier = Modifier,
    background: Color = Color.White,
    foreground: Color = Color.Black,
) {
    val result = remember(value) { encodeQrCode(value) }
    Box(modifier.background(background), contentAlignment = Alignment.Center) {
        val matrix = result.content
        if (matrix == null) {
            CodeFailure(result.error ?: "二维码生成失败，请重新获取", Modifier.fillMaxSize())
            return@Box
        }
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cell = minOf(size.width / matrix.width, size.height / matrix.height)
            val ox = (size.width - cell * matrix.width) / 2f
            val oy = (size.height - cell * matrix.height) / 2f
            for (y in 0 until matrix.height) {
                for (x in 0 until matrix.width) {
                    if (matrix.get(x, y)) {
                        drawRect(color = foreground, topLeft = Offset(ox + x * cell, oy + y * cell), size = Size(cell + 0.5f, cell + 0.5f))
                    }
                }
            }
        }
    }
}

/** Fullscreen barcode page: white plate, vertical bars filling the height, code text at the bottom. */
@Composable
fun FullscreenBarcode(
    code: String,
    label: String,
    hint: String = "扫码枪对准条码 · 轻触任意位置退出",
    onClose: () -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.White)
                .clickable(onClick = onClose)
                .padding(horizontal = 18.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                label,
                color = Color(0xFF111827),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(18.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                BarcodeView(
                    value = code,
                    modifier = Modifier.fillMaxSize(),
                    background = Color.White,
                    foreground = Color.Black,
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                code,
                modifier = Modifier.fillMaxWidth(),
                color = Color(0xFF111827),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Text(hint, color = Color(0xFF6B7280), fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
fun StepDivider(modifier: Modifier = Modifier, thickness: Dp = 1.dp) {
    Box(modifier.fillMaxWidth().height(thickness).background(PtuTheme.palette.line))
}

/** 克制的页面/区块进入动画，时长完全来自当前主题令牌。 */
@Composable
fun ptuFadeSlideEnter(): EnterTransition {
    val duration = PtuTheme.tokens.motion.normalMs
    return fadeIn(animationSpec = tween(durationMillis = duration)) +
        slideInVertically(animationSpec = tween(durationMillis = duration)) { height -> height / 16 }
}

/** 与进入动画配对的淡出和轻微上移。 */
@Composable
fun ptuFadeSlideExit(): ExitTransition {
    val duration = PtuTheme.tokens.motion.fastMs
    return fadeOut(animationSpec = tween(durationMillis = duration)) +
        slideOutVertically(animationSpec = tween(durationMillis = duration)) { height -> -height / 24 }
}

@Composable
fun PtuFadeSlide(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = ptuFadeSlideEnter(),
        exit = ptuFadeSlideExit(),
        content = content,
    )
}

/** Opens an official school site in the system browser. */
@Composable
fun OfficialLinkButton(label: String, url: String, modifier: Modifier = Modifier) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val p = PtuTheme.palette
    androidx.compose.material3.Button(
        onClick = {
            runCatching {
                ctx.startActivity(
                    android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        },
        modifier = modifier.fillMaxWidth().heightIn(min = PtuTheme.tokens.spacing.touch),
        shape = RoundedCornerShape(14.dp),
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
    ) { Text(label, fontSize = 13.sp) }
}
