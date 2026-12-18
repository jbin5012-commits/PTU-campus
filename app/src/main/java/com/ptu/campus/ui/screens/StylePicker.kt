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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.UI_STYLES
import com.ptu.campus.ui.normalizedStyleId

/**
 * 外观风格选择器：两张横向排列的圆角预览卡。
 * 晴空蓝：蓝白渐变底 + 白色小面板（标题条 / 双列小块 / 行条），选中态蓝色描边 + 对勾圆标。
 * 学院红：红粉渐变底 + 白色小面板 + 红色图标与行条，选中态红色描边 + 对勾圆标。
 */
@Composable
internal fun StylePicker(selected: String, onPick: (String) -> Unit) {
    val p = PtuTheme.palette
    val current = normalizedStyleId(selected)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        UI_STYLES.forEach { style ->
            val active = current == style.id
            val sky = style.id == "sky"
            val accent = if (sky) Color(0xFF3E7BFA) else Color(0xFFD33A45)
            val shape = RoundedCornerShape(22.dp)
            val bgBrush = if (sky) {
                Brush.verticalGradient(listOf(Color(0xFFE6F0FF), Color(0xFFD3E3FF), Color(0xFFF1F6FF)))
            } else {
                Brush.verticalGradient(listOf(Color(0xFFFFE4E4), Color(0xFFFBD3D6), Color(0xFFFFF1EF)))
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
                            if (sky) drawSkyPreview() else drawCampusPreview()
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
                    color = if (sky) Color(0xFF17264B) else Color(0xFF2A1A1C),
                )
                Text(
                    style.tagline,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 2.dp),
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = if (sky) Color(0xFF5B6B90) else Color(0xFF8C7376),
                    maxLines = 1,
                )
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

