package com.ptu.campus.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.UI_STYLES
import com.ptu.campus.ui.SectionLabel
import com.ptu.campus.ui.normalizedStyleId

/**
 * 外观风格选择器：2×2 圆角预览卡，四套设计各一张。
 * 晴空蓝 / 学院红：沿用原蓝白、红白预览，外观不变。
 * 奶油手账：奶油纸底 + 手账横线 + 爪印 + 绿色标签块。
 * 朱砂丹青：宣纸底 + 朱砂标题条 + 竹青行条 + 仙鹤与印章。
 */
@Composable
internal fun StylePicker(
    selected: String,
    onPick: (String) -> Unit,
    mode: String? = null,
    onModePick: ((String) -> Unit)? = null,
) {
    val current = normalizedStyleId(selected)
    if (onModePick != null && mode != null) {
        val p = PtuTheme.palette
        SectionLabel("明暗")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色").forEach { (id, label) ->
                val on = mode == id
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = PtuTheme.tokens.spacing.touch)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (on) p.accent else p.surfaceAlt)
                        .selectable(on, role = Role.RadioButton) { onModePick(id) }
                        .padding(horizontal = 6.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = if (on) p.onAccent else p.text,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        UI_STYLES.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { style ->
                    val active = current == style.id
                    val accent = when (style.id) {
                        "sky" -> Color(0xFF3E7BFA)
                        "campus" -> Color(0xFFD33A45)
                        "mochi" -> Color(0xFF5F8D63)
                        else -> Color(0xFFB3261E)
                    }
                    val shape = RoundedCornerShape(22.dp)
                    val bgBrush = when (style.id) {
                        "sky" -> Brush.verticalGradient(listOf(Color(0xFFE6F0FF), Color(0xFFD3E3FF), Color(0xFFF1F6FF)))
                        "campus" -> Brush.verticalGradient(listOf(Color(0xFFFFE4E4), Color(0xFFFBD3D6), Color(0xFFFFF1EF)))
                        "mochi" -> Brush.verticalGradient(listOf(Color(0xFFFDF4E4), Color(0xFFF7EAD3), Color(0xFFFFFBF2)))
                        else -> Brush.verticalGradient(listOf(Color(0xFFFBF2E6), Color(0xFFF3E6D6), Color(0xFFFFFBF5)))
                    }
                    val labelColor = when (style.id) {
                        "sky" -> Color(0xFF17264B)
                        "campus" -> Color(0xFF2A1A1C)
                        "mochi" -> Color(0xFF4A382A)
                        else -> Color(0xFF2C1E1C)
                    }
                    val subColor = when (style.id) {
                        "sky" -> Color(0xFF5B6B90)
                        "campus" -> Color(0xFF8C7376)
                        "mochi" -> Color(0xFF8A7358)
                        else -> Color(0xFF8C7571)
                    }
                    Column(
                        Modifier.weight(1f).clip(shape).background(bgBrush)
                            .border(
                                if (active) 2.dp else 1.dp,
                                if (active) accent else Color.White.copy(alpha = 0.75f),
                                shape,
                            )
                            .selectable(active, role = Role.RadioButton) { onPick(style.id) }
                            .padding(10.dp),
                    ) {
                        Box(Modifier.fillMaxWidth().height(96.dp)) {
                            Canvas(Modifier.fillMaxWidth().height(96.dp)) {
                                scale(size.width / 150f, size.height / 96f, pivot = Offset.Zero) {
                                    when (style.id) {
                                        "sky" -> drawSkyPreview()
                                        "campus" -> drawCampusPreview()
                                        "mochi" -> drawMochiPreview()
                                        else -> drawCranePreview()
                                    }
                                }
                            }
                            if (active) {
                                Box(
                                    Modifier.align(Alignment.TopEnd).size(20.dp).clip(RoundedCornerShape(50)).background(accent),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Outlined.Check, contentDescription = "已选中", tint = Color.White, modifier = Modifier.size(13.dp))
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            style.name,
                            modifier = Modifier.padding(start = 4.dp),
                            fontSize = 15.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                            // 预览卡底色恒为浅色渐变，深色模式下也必须用深色字，避免白字白底。
                            color = labelColor,
                        )
                        Text(
                            style.tagline,
                            modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 2.dp),
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = subColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}


/** 晴空蓝预览：白玻璃主面板 + 顶部蓝条与灰条 + 四个淡蓝小格 + 两条行条。 */
private fun DrawScope.drawSkyPreview() {
    val panel = Color.White.copy(alpha = 0.78f)
    val blue = Color(0xFF4F8DF7)
    val blueSoft = Color(0xFFD6E6FF)
    val blueLine = Color(0xFFB9D3FF)
    val grey = Color(0xFFC7D5EE)
    // 主面板
    drawRoundRect(panel, Offset(8f, 6f), Size(134f, 84f), CornerRadius(16f, 16f))
    // 顶部标题条（蓝）+ 副条（灰）
    drawRoundRect(blue, Offset(20f, 16f), Size(52f, 7f), CornerRadius(3.5f, 3.5f))
    drawRoundRect(grey.copy(alpha = 0.7f), Offset(20f, 27f), Size(30f, 4f), CornerRadius(2f, 2f))
    // 右上角小圆点
    drawCircle(blue.copy(alpha = 0.45f), 4f, Offset(126f, 20f))
    // 四个淡蓝小块（2x2）
    val cellW = 50f
    val cellH = 16f
    for (r in 0 until 2) for (c in 0 until 2) {
        val x = 20f + c * (cellW + 8f)
        val y = 36f + r * (cellH + 5f)
        drawRoundRect(blueSoft, Offset(x, y), Size(cellW, cellH), CornerRadius(6f, 6f))
        drawRoundRect(blue.copy(alpha = 0.75f), Offset(x + 6f, y + 5f), Size(14f, 6f), CornerRadius(3f, 3f))
        drawRoundRect(blueLine, Offset(x + 24f, y + 6f), Size(cellW - 30f, 4f), CornerRadius(2f, 2f))
    }
    // 底部两条行条
    drawRoundRect(blueLine, Offset(20f, 74f), Size(96f, 5f), CornerRadius(2.5f, 2.5f))
    drawRoundRect(blueLine.copy(alpha = 0.6f), Offset(20f, 82f), Size(64f, 4f), CornerRadius(2f, 2f))
    // 右侧装饰光晕
    drawCircle(Color.White.copy(alpha = 0.55f), 22f, Offset(128f, 78f))
}

/** 学院红预览：白面板 + 红色圆角图标块 + 右侧红条与灰条 + 两行红点行条。 */
private fun DrawScope.drawCampusPreview() {
    val panel = Color.White.copy(alpha = 0.86f)
    val red = Color(0xFFD33A45)
    val redSoft = Color(0xFFF9C9CC)
    val redLine = Color(0xFFF0B4B8)
    val grey = Color(0xFFE2D2D2)
    // 主面板
    drawRoundRect(panel, Offset(8f, 6f), Size(134f, 84f), CornerRadius(16f, 16f))
    // 右上装饰红晕
    drawCircle(redSoft.copy(alpha = 0.55f), 18f, Offset(128f, 14f))
    // 红色图标块（圆角方）
    drawRoundRect(red, Offset(20f, 16f), Size(30f, 30f), CornerRadius(10f, 10f))
    drawCircle(Color.White.copy(alpha = 0.85f), 6f, Offset(35f, 31f))
    // 图标块右侧两条
    drawRoundRect(red, Offset(58f, 20f), Size(48f, 7f), CornerRadius(3.5f, 3.5f))
    drawRoundRect(grey, Offset(58f, 32f), Size(34f, 5f), CornerRadius(2.5f, 2.5f))
    // 三行红点 + 行条
    for (i in 0 until 3) {
        val y = 56f + i * 11f
        drawCircle(if (i == 0) red else red.copy(alpha = 0.55f), 3.2f, Offset(24f, y))
        drawRoundRect(if (i == 0) redLine else grey, Offset(33f, y - 2.5f), Size(if (i == 2) 62f else 86f, 5f), CornerRadius(2.5f, 2.5f))
    }
    // 底部一条浅红强调条
    drawRoundRect(redSoft.copy(alpha = 0.8f), Offset(20f, 86f - 4f), Size(40f, 0f), CornerRadius(0f, 0f))
}

/** 奶油手账预览：奶油纸面板 + 横线 + 顶部绿色标题块 + 爪印 + 两张便签。 */
private fun DrawScope.drawMochiPreview() {
    val paper = Color(0xFFFFFCF5)
    val cream = Color(0xFFF5E7CE)
    val green = Color(0xFF5F8D63)
    val greenSoft = Color(0xFFDDEBD7)
    val line = Color(0xFFE9D9BE)
    val ink = Color(0xFFB08A5E)
    // 纸张
    drawRoundRect(paper, Offset(8f, 6f), Size(134f, 84f), CornerRadius(18f, 18f))
    // 手账横线
    var y = 30f
    while (y < 84f) {
        drawLine(line, Offset(20f, y), Offset(130f, y), 1f)
        y += 9f
    }
    // 顶部绿色标题块 + 白字条
    drawRoundRect(green, Offset(18f, 14f), Size(46f, 12f), CornerRadius(6f, 6f))
    drawRoundRect(Color.White.copy(alpha = 0.85f), Offset(23f, 18f), Size(30f, 4f), CornerRadius(2f, 2f))
    // 两张便签
    drawRoundRect(greenSoft, Offset(20f, 40f), Size(52f, 22f), CornerRadius(8f, 8f))
    drawRoundRect(cream, Offset(78f, 40f), Size(52f, 22f), CornerRadius(8f, 8f))
    drawRoundRect(green.copy(alpha = 0.55f), Offset(26f, 47f), Size(24f, 4f), CornerRadius(2f, 2f))
    drawRoundRect(ink.copy(alpha = 0.55f), Offset(84f, 47f), Size(30f, 4f), CornerRadius(2f, 2f))
    // 爪印（右下角）
    val px = 116f
    val py = 74f
    val k = 5.2f
    drawOval(ink.copy(alpha = 0.55f), Offset(px - k, py - k * 0.85f), Size(k * 2f, k * 1.7f))
    for (i in 0 until 3) {
        val a = (-150f + i * 45f) * Math.PI.toFloat() / 180f
        drawCircle(ink.copy(alpha = 0.55f), k * 0.45f, Offset(px + kotlin.math.cos(a) * k * 1.5f, py + kotlin.math.sin(a) * k * 1.5f))
    }
    // 底部两条行条
    drawRoundRect(green.copy(alpha = 0.5f), Offset(20f, 70f), Size(56f, 4f), CornerRadius(2f, 2f))
    drawRoundRect(line, Offset(20f, 78f), Size(40f, 3f), CornerRadius(1.5f, 1.5f))
}

/** 朱砂丹青预览：宣纸面板 + 朱砂标题条 + 竹青行条 + 仙鹤剪影 + 印章。 */
private fun DrawScope.drawCranePreview() {
    val paper = Color(0xFFFFFBF5)
    val red = Color(0xFFB3261E)
    val redSoft = Color(0xFFF9E2DC)
    val bamboo = Color(0xFF4F7D68)
    val ink = Color(0xFF2C1E1C)
    val line = Color(0xFFE6D2C3)
    // 纸张
    drawRoundRect(paper, Offset(8f, 6f), Size(134f, 84f), CornerRadius(10f, 10f))
    // 顶部朱砂标题条
    drawRoundRect(red, Offset(20f, 16f), Size(60f, 6f), CornerRadius(3f, 3f))
    drawRoundRect(line, Offset(20f, 26f), Size(36f, 3f), CornerRadius(1.5f, 1.5f))
    // 朱砂方印（右上）
    drawRoundRect(red, Offset(114f, 14f), Size(18f, 18f), CornerRadius(2f, 2f))
    drawRoundRect(paper, Offset(118f, 18f), Size(10f, 10f), CornerRadius(1f, 1f))
    // 三行：竹青点 + 行条
    for (i in 0 until 3) {
        val y = 46f + i * 11f
        drawCircle(if (i == 0) red else bamboo, 3f, Offset(24f, y))
        drawRoundRect(if (i == 0) redSoft else line, Offset(33f, y - 2.5f), Size(if (i == 2) 56f else 78f, 5f), CornerRadius(2.5f, 2.5f))
    }
    // 仙鹤剪影（右下）
    val cx = 108f
    val cy = 70f
    val cr = 6f
    drawOval(ink.copy(alpha = 0.45f), Offset(cx - cr * 0.55f, cy - cr * 0.55f), Size(cr * 1.1f, cr * 1.1f))
    drawOval(ink.copy(alpha = 0.45f), Offset(cx - cr * 1.6f, cy - cr * 0.15f), Size(cr * 2.2f, cr * 1.1f))
    drawLine(ink.copy(alpha = 0.45f), Offset(cx + cr * 0.4f, cy), Offset(cx + cr * 1.6f, cy - cr * 0.15f), 1.4f)
    drawLine(ink.copy(alpha = 0.45f), Offset(cx - cr * 0.5f, cy + cr * 0.5f), Offset(cx - cr * 0.8f, cy + cr * 2.2f), 1.2f)
    drawLine(ink.copy(alpha = 0.45f), Offset(cx + cr * 0.2f, cy + cr * 0.5f), Offset(cx + cr * 0.4f, cy + cr * 2.2f), 1.2f)
}
