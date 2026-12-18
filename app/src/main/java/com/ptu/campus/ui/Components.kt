package com.ptu.campus.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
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
    val p = PtuTheme.palette
    if (p.isPaperTheme) {
        val shape = RoundedCornerShape(p.cardRadius)
        val paperColor = if (color == p.surface) p.surface else color
        val border = androidx.compose.foundation.BorderStroke(if (p.isCrane) 1.dp else 1.2.dp, p.line.copy(alpha = if (p.dark) 0.9f else 0.85f))
        val shadow = if (p.dark) 0.dp else if (p.isMochi) 3.dp else 1.dp
        if (onClick != null) {
            Surface(onClick = onClick, modifier = modifier, shape = shape, color = paperColor, border = border, shadowElevation = shadow) {
                Column(Modifier.padding(padding), content = content)
            }
        } else {
            Surface(modifier = modifier, shape = shape, color = paperColor, border = border, shadowElevation = shadow) {
                Column(Modifier.padding(padding), content = content)
            }
        }
        return
    }
    val shape = RoundedCornerShape(p.cardRadius)
    val border = if (p.glass) androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = if (p.dark) 0.10f else 0.65f)) else null
    if (onClick != null) {
        Surface(onClick = onClick, modifier = modifier, shape = shape, color = color, border = border, shadowElevation = 0.dp) {
            Column(Modifier.padding(padding), content = content)
        }
    } else {
        Surface(modifier = modifier, shape = shape, color = color, border = border, shadowElevation = 0.dp) {
            Column(Modifier.padding(padding), content = content)
        }
    }
}

@Composable
fun TopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val p = PtuTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .height(52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = p.text)
            }
        } else {
            Spacer(Modifier.width(8.dp))
        }
        Text(
            title,
            modifier = Modifier.weight(1f),
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = p.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
        modifier = modifier,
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
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (sel) p.surface else Color.Transparent)
                    .clickable { onSelect(i) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontSize = 13.sp,
                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (sel) p.text else p.textDim,
                    maxLines = 1,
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

/** Code128 barcode drawn on a white plate. */
@Composable
fun BarcodeView(
    value: String,
    modifier: Modifier = Modifier,
    background: Color = Color.White,
    foreground: Color = Color.Black,
    quietModules: Int = 10,
) {
    val modules = remember(value) { Code128.encode(value) }
    Canvas(modifier = modifier.background(background)) {
        val total = modules.size + quietModules * 2
        val unit = size.width / total
        var x = quietModules * unit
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

/** QR code drawn on a white plate. */
@Composable
fun QrCodeView(
    value: String,
    modifier: Modifier = Modifier,
    background: Color = Color.White,
    foreground: Color = Color.Black,
) {
    val matrix = remember(value) {
        runCatching {
            val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.CHARACTER_SET to "UTF-8")
            QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 256, 256, hints)
        }.getOrNull()
    }
    Canvas(modifier = modifier.background(background)) {
        val m = matrix ?: return@Canvas
        val cell = minOf(size.width / m.width, size.height / m.height)
        val ox = (size.width - cell * m.width) / 2f
        val oy = (size.height - cell * m.height) / 2f
        for (y in 0 until m.height) {
            for (x in 0 until m.width) {
                if (m.get(x, y)) {
                    drawRect(color = foreground, topLeft = Offset(ox + x * cell, oy + y * cell), size = Size(cell + 0.5f, cell + 0.5f))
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
            Text(label, color = Color(0xFF111827), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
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
            Text(code, color = Color(0xFF111827), fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Spacer(Modifier.height(8.dp))
            Text(hint, color = Color(0xFF6B7280), fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
fun StepDivider(modifier: Modifier = Modifier, thickness: Dp = 1.dp) {
    Box(modifier.fillMaxWidth().height(thickness).background(PtuTheme.palette.line))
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
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
    ) { Text(label, fontSize = 13.sp) }
}
