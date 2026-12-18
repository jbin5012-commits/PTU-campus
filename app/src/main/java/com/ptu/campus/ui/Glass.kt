package com.ptu.campus.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.isCrane
import com.ptu.campus.ui.isMochi

/**
 * 组件库：晴空蓝 / 学院红使用玻璃拟态（半透明白卡 + 顶部高光描边 + 渐变胶囊按钮）；
 * 奶油手账 / 朱砂丹青切换为纸感卡片（不透明纸底 + 细线描边 / 浅投影、方角或小圆角），
 * 插画按主题切换为手账小狗 / 丹青仙鹤。全部由 Canvas 绘制，不引入外部图片资源。
 */

/** 主题卡片：旧主题为玻璃卡；纸感主题为不透明纸卡 + 细线描边 / 浅投影。 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(16.dp),
    radius: Dp = PtuTheme.palette.cardRadius,
    color: Color = PtuTheme.palette.surface,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = PtuTheme.palette
    if (p.isPaperTheme) {
        val shape = RoundedCornerShape(radius)
        val paperColor = if (color == p.surface) p.surface else color
        val border = BorderStroke(if (p.isCrane) 1.dp else 1.2.dp, p.line.copy(alpha = if (p.dark) 0.9f else 0.85f))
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
    val shape = RoundedCornerShape(radius)
    val border = BorderStroke(1.dp, if (p.dark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.78f))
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

/** 玻璃胶囊按钮：主题色渐变底、白字，用于各页主操作。 */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 46.dp,
) {
    val p = PtuTheme.palette
    if (p.isPaperTheme) {
        val shape = if (p.isMochi) RoundedCornerShape(50) else RoundedCornerShape(12.dp)
        Box(
            modifier
                .height(height)
                .clip(shape)
                .background(
                    if (enabled) Brush.horizontalGradient(listOf(p.accent, p.accentEnd))
                    else Brush.horizontalGradient(listOf(p.line, p.line))
                )
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, color = p.onAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = if (p.isCrane) 2.sp else 0.sp)
        }
        return
    }
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .height(height)
            .clip(shape)
            .background(
                if (enabled) Brush.horizontalGradient(listOf(p.accent, p.accentEnd))
                else Brush.horizontalGradient(listOf(p.line, p.line))
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = p.onAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** 圆形玻璃图标按钮：白色半透底 + 主题色图标（标题栏右侧用）。 */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = PtuTheme.palette.accent,
    size: Dp = 40.dp,
    gradient: Boolean = false,
) {
    val p = PtuTheme.palette
    if (p.isPaperTheme) {
        val shape = if (p.isMochi) CircleShape else RoundedCornerShape(10.dp)
        Box(
            modifier
                .height(size)
                .clip(shape)
                .background(if (gradient) Brush.linearGradient(listOf(p.accent, p.accentEnd)) else Brush.linearGradient(listOf(p.surface, p.surface)))
                .border(1.dp, if (p.isCrane) p.line else Color.White.copy(alpha = if (p.dark) 0.12f else 0.9f), shape)
                .clickable(onClick = onClick)
                .padding((size - 22.dp) / 2),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = contentDescription, tint = if (gradient) p.onAccent else tint)
        }
        return
    }
    val shape = CircleShape
    Box(
        modifier
            .height(size)
            .clip(shape)
            .background(
                if (gradient) Brush.linearGradient(listOf(p.accent, p.accentEnd))
                else Brush.verticalGradient(listOf(Color.White.copy(alpha = if (p.dark) 0.14f else 0.80f), Color.White.copy(alpha = if (p.dark) 0.06f else 0.45f)))
            )
            .border(1.dp, Color.White.copy(alpha = if (p.dark) 0.12f else 0.85f), shape)
            .clickable(onClick = onClick)
            .padding((size - 22.dp) / 2),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = if (gradient) p.onAccent else tint)
    }
}

/** 半透明细分隔线。 */
@Composable
fun GlassDivider(modifier: Modifier = Modifier) {
    val p = PtuTheme.palette
    Box(modifier.fillMaxWidth().height(1.dp).background(p.line.copy(alpha = if (p.dark) 0.55f else 0.55f)))
}

// ---------------------------------------------------------------------------
// 插画：塔楼山水（首页 hero）
// ---------------------------------------------------------------------------

/** 首页 hero 右侧的塔楼山水插画：远山、宝塔、云雾、花枝。 */
@Composable
fun PagodaScene(modifier: Modifier = Modifier) {
    val p = PtuTheme.palette
    if (p.isMochi) { MochiDogScene(modifier); return }
    if (p.isCrane) { CraneHeroScene(modifier); return }
    val dark = p.dark
    Canvas(modifier) {
        // 200 x 150 设计坐标
        scale(size.width / 200f, size.height / 150f, pivot = Offset.Zero) {
            // 远山（蓝紫渐变）
            drawPath(Path().apply {
                moveTo(0f, 150f); lineTo(0f, 108f)
                cubicTo(28f, 70f, 52f, 96f, 78f, 86f)
                cubicTo(100f, 78f, 112f, 104f, 136f, 96f)
                cubicTo(160f, 88f, 178f, 112f, 200f, 100f)
                lineTo(200f, 150f); close()
            }, Brush.verticalGradient(listOf(if (dark) Color(0xFF33467A) else Color(0xFFB7C6EE), if (dark) Color(0xFF1E2A4E) else Color(0xFFE3E9FB)), startY = 60f, endY = 150f))
            // 近山
            drawPath(Path().apply {
                moveTo(0f, 150f); lineTo(0f, 124f)
                cubicTo(36f, 104f, 70f, 128f, 104f, 118f)
                cubicTo(134f, 110f, 168f, 126f, 200f, 118f)
                lineTo(200f, 150f); close()
            }, Brush.verticalGradient(listOf(if (dark) Color(0xFF2E3D6C) else Color(0xFF9FB4E6), if (dark) Color(0xFF1A2444) else Color(0xFFD3DDF8)), startY = 100f, endY = 150f))

            // 宝塔：五层，自下而上收窄
            val body = if (dark) Color(0xFF8C5B66) else Color(0xFFF0B4AE)
            val bodyShade = if (dark) Color(0xFF6E4450) else Color(0xFFE39A9A)
            val roof = if (dark) Color(0xFF5C6E9C) else Color(0xFF8FA2D6)
            val roofLight = if (dark) Color(0xFF7E90BE) else Color(0xFFB4C3EE)
            val window = if (dark) Color(0xFF3B2230) else Color(0xFFB86A72)
            val cx = 132f
            val baseY = 132f
            var y = baseY
            val widths = listOf(54f, 46f, 38f, 30f, 22f)
            val heights = listOf(20f, 17f, 15f, 13f, 12f)
            for (i in 0 until 5) {
                val w = widths[i]
                val h = heights[i]
                // 塔身
                drawRect(Brush.verticalGradient(listOf(body, bodyShade), startY = y - h, endY = y), Offset(cx - w * 0.34f, y - h), Size(w * 0.68f, h))
                // 拱窗
                drawRoundRect(window, Offset(cx - 2.6f, y - h * 0.72f), Size(5.2f, h * 0.6f), CornerRadius(2.6f, 2.6f))
                // 檐（两端翘起的飞檐）
                val eave = w * 0.62f
                val ry = y - h
                drawPath(Path().apply {
                    moveTo(cx - eave - 6f, ry + 2.5f)
                    quadraticTo(cx - eave + 2f, ry - 1f, cx - eave * 0.5f, ry - 4.5f)
                    lineTo(cx + eave * 0.5f, ry - 4.5f)
                    quadraticTo(cx + eave - 2f, ry - 1f, cx + eave + 6f, ry + 2.5f)
                    lineTo(cx + eave, ry + 3.5f)
                    lineTo(cx - eave, ry + 3.5f)
                    close()
                }, roof)
                drawLine(roofLight, Offset(cx - eave + 1f, ry + 1.8f), Offset(cx + eave - 1f, ry + 1.8f), 1.4f, cap = StrokeCap.Round)
                y = ry
            }
            // 塔刹
            drawLine(roof, Offset(cx, y - 4.5f), Offset(cx, y - 22f), 2.4f, cap = StrokeCap.Round)
            drawCircle(if (dark) Color(0xFFE6C27A) else Color(0xFFF4D58F), 2.6f, Offset(cx, y - 22f))

            // 云雾（底部柔白椭圆叠层，遮住塔基）
            val mist = if (dark) Color(0x66B9C7F0) else Color(0xCCFFFFFF)
            drawOval(mist, Offset(14f, 112f), Size(100f, 26f))
            drawOval(mist.copy(alpha = mist.alpha * 0.8f), Offset(76f, 124f), Size(120f, 26f))
            drawOval(mist.copy(alpha = mist.alpha * 0.7f), Offset(0f, 130f), Size(150f, 20f))

            // 花枝（左下与右下粉色花团）
            blossomCluster(Offset(24f, 128f), 16f, if (dark) Color(0xFFE58FA8) else Color(0xFFF7A8B8), if (dark) Color(0xFFFFC2D2) else Color(0xFFFFD0DA), 5)
            blossomCluster(Offset(182f, 132f), 14f, if (dark) Color(0xFFE58FA8) else Color(0xFFF7A8B8), if (dark) Color(0xFFFFC2D2) else Color(0xFFFFD0DA), 4)
            // 落花
            val petal = if (dark) Color(0x99FFB3C6) else Color(0xCCFFB8C8)
            drawOval(petal, Offset(92f, 104f), Size(4f, 2.4f))
            drawOval(petal, Offset(170f, 92f), Size(3.6f, 2.2f))
            drawOval(petal, Offset(60f, 116f), Size(3f, 2f))
        }
    }
}

private fun DrawScope.blossomCluster(center: Offset, radius: Float, c1: Color, c2: Color, n: Int) {
    // 枝
    drawLine(c1.copy(alpha = 0.55f), Offset(center.x - radius * 0.2f, center.y + radius * 1.4f), Offset(center.x, center.y + radius * 0.3f), 2.2f, cap = StrokeCap.Round)
    val pts = listOf(
        Offset(0f, 0f), Offset(-0.8f, 0.25f), Offset(0.75f, 0.3f), Offset(-0.35f, -0.6f), Offset(0.45f, -0.55f),
        Offset(-0.95f, -0.25f), Offset(0.95f, -0.1f),
    )
    for (i in 0 until n.coerceAtMost(pts.size)) {
        val o = pts[i]
        val r = radius * (0.62f - i * 0.045f)
        val c = Offset(center.x + o.x * radius, center.y + o.y * radius)
        for (k in 0 until 5) {
            val a = k * (Math.PI * 2 / 5).toFloat() + i * 0.5f
            drawCircle(if (k % 2 == 0) c1 else c2, r * 0.52f, Offset(c.x + kotlin.math.cos(a) * r * 0.55f, c.y + kotlin.math.sin(a) * r * 0.55f))
        }
        drawCircle(c2, r * 0.34f, c)
        drawCircle(Color(0xFFFFF2D8), r * 0.14f, c)
    }
}

// ---------------------------------------------------------------------------
// 插画：花枝（我的 / 生活 页角落）
// ---------------------------------------------------------------------------

/** 角落花枝：从右下角伸出的樱花团，低透明度装饰。 */
@Composable
fun BlossomBranch(modifier: Modifier = Modifier) {
    val p = PtuTheme.palette
    val dark = p.dark
    Canvas(modifier) {
        scale(size.width / 160f, size.height / 160f, pivot = Offset.Zero) {
            val stem = if (dark) Color(0xAA8C5B66) else Color(0xAA9A7A84)
            // 枝干
            val branch = Path().apply {
                moveTo(160f, 160f)
                cubicTo(140f, 132f, 128f, 110f, 106f, 92f)
                cubicTo(92f, 80f, 78f, 74f, 62f, 66f)
            }
            drawPath(branch, stem, style = Stroke(width = 4f, cap = StrokeCap.Round))
            drawLine(stem, Offset(118f, 106f), Offset(140f, 84f), 3f, cap = StrokeCap.Round)
            drawLine(stem, Offset(100f, 88f), Offset(88f, 58f), 2.6f, cap = StrokeCap.Round)
            drawLine(stem, Offset(132f, 122f), Offset(110f, 134f), 2.4f, cap = StrokeCap.Round)
            // 叶
            val leaf = if (dark) Color(0xFF4F7A6A) else Color(0xFF9CC3A8)
            drawOval(leaf, Offset(140f, 100f), Size(20f, 9f))
            drawOval(leaf, Offset(76f, 70f), Size(18f, 8f))
            drawOval(leaf, Offset(96f, 120f), Size(16f, 8f))
            // 花团
            val c1 = if (dark) Color(0xFFE58FA8) else Color(0xFFF9A3B4)
            val c2 = if (dark) Color(0xFFFFC2D2) else Color(0xFFFFCFD8)
            blossomCluster(Offset(108f, 88f), 18f, c1, c2, 6)
            blossomCluster(Offset(140f, 84f), 14f, c1, c2, 4)
            blossomCluster(Offset(84f, 56f), 13f, c1, c2, 4)
            blossomCluster(Offset(70f, 68f), 11f, c1, c2, 3)
            blossomCluster(Offset(110f, 132f), 12f, c1, c2, 3)
        }
    }
}

// ---------------------------------------------------------------------------
// 插画：快递纸箱 + 定位气泡（快递页顶部卡）
// ---------------------------------------------------------------------------

/** 快递页顶部插画：透明气泡里的纸箱、蓝色定位标、粉色花瓣。 */
@Composable
fun ParcelIllustration(modifier: Modifier = Modifier) {
    val p = PtuTheme.palette
    val dark = p.dark
    Canvas(modifier) {
        // 220 x 150 设计坐标
        scale(size.width / 220f, size.height / 150f, pivot = Offset.Zero) {
            val cx = 110f
            // 底部光晕椭圆
            drawOval(
                Brush.radialGradient(listOf(Color.White.copy(alpha = if (dark) 0.18f else 0.85f), Color.Transparent), center = Offset(cx, 112f), radius = 110f),
                Offset(0f, 88f), Size(220f, 56f)
            )
            // 气泡球体
            drawCircle(
                Brush.radialGradient(
                    listOf(Color.White.copy(alpha = if (dark) 0.22f else 0.70f), Color(0xFFBFD4FF).copy(alpha = if (dark) 0.22f else 0.35f), Color(0xFF9DBBFF).copy(alpha = if (dark) 0.10f else 0.18f)),
                    center = Offset(cx - 20f, 50f), radius = 86f
                ), 62f, Offset(cx, 66f)
            )
            drawCircle(Color.White.copy(alpha = if (dark) 0.30f else 0.75f), 62f, Offset(cx, 66f), style = Stroke(width = 1.6f))
            // 高光弧
            drawArc(Color.White.copy(alpha = if (dark) 0.35f else 0.9f), startAngle = 200f, sweepAngle = 70f, useCenter = false, topLeft = Offset(cx - 52f, 14f), size = Size(104f, 104f), style = Stroke(width = 3.2f, cap = StrokeCap.Round))

            // 纸箱（等轴测：顶面菱形、左面浅、右面深）
            val top = if (dark) Color(0xFFE9C3B4) else Color(0xFFFFE6D6)
            val left = if (dark) Color(0xFFD8A99A) else Color(0xFFFFD2BC)
            val right = if (dark) Color(0xFFB98A80) else Color(0xFFF4B8A6)
            val tape = if (dark) Color(0xFFF4A6A6) else Color(0xFFFF9E9E)
            val bx = 96f
            val by = 72f
            // 顶面
            drawPath(Path().apply { moveTo(bx, by - 26f); lineTo(bx + 34f, by - 8f); lineTo(bx, by + 8f); lineTo(bx - 34f, by - 8f); close() }, top)
            // 左面
            drawPath(Path().apply { moveTo(bx - 34f, by - 8f); lineTo(bx, by + 8f); lineTo(bx, by + 44f); lineTo(bx - 34f, by + 26f); close() }, left)
            // 右面
            drawPath(Path().apply { moveTo(bx + 34f, by - 8f); lineTo(bx, by + 8f); lineTo(bx, by + 44f); lineTo(bx + 34f, by + 26f); close() }, right)
            // 封箱胶带（顶面中缝 + 延伸到右面）
            drawPath(Path().apply { moveTo(bx - 8f, by - 23.5f); lineTo(bx + 8f, by - 15f); lineTo(bx + 8f, by + 21f); lineTo(bx - 8f, by + 12f); close() }, tape)
            drawPath(Path().apply { moveTo(bx - 34f, by + 6f); lineTo(bx - 18f, by + 14f); lineTo(bx - 18f, by + 30f); lineTo(bx - 34f, by + 22f); close() }, tape.copy(alpha = 0.55f))
            // 右面高光
            drawLine(Color.White.copy(alpha = 0.45f), Offset(bx + 34f, by - 8f), Offset(bx, by + 8f), 1.4f)

            // 蓝色定位标（纸箱右前方）
            val pinX = 146f
            val pinY = 74f
            val pin = if (dark) Color(0xFF6FA5FF) else Color(0xFF4F8DF7)
            drawPath(Path().apply {
                moveTo(pinX, pinY + 30f)
                cubicTo(pinX - 8f, pinY + 18f, pinX - 17f, pinY + 8f, pinX - 17f, pinY - 2f)
                cubicTo(pinX - 17f, pinY - 12f, pinX - 9f, pinY - 19f, pinX, pinY - 19f)
                cubicTo(pinX + 9f, pinY - 19f, pinX + 17f, pinY - 12f, pinX + 17f, pinY - 2f)
                cubicTo(pinX + 17f, pinY + 8f, pinX + 8f, pinY + 18f, pinX, pinY + 30f)
                close()
            }, Brush.verticalGradient(listOf(Color(0xFF7FB0FF), pin), startY = pinY - 20f, endY = pinY + 30f))
            drawCircle(Color.White.copy(alpha = 0.95f), 6.2f, Offset(pinX, pinY - 2f))

            // 粉色花瓣（四周飘散）
            val petal = if (dark) Color(0x99FFB3C6) else Color(0xDDFFB0C4)
            val petalLight = if (dark) Color(0x66FFD0DC) else Color(0xCCFFD3DD)
            for ((pos, sz, rot) in listOf(
                Triple(Offset(30f, 104f), 9f, -30f), Triple(Offset(184f, 70f), 8f, 25f),
                Triple(Offset(46f, 70f), 6f, 15f), Triple(Offset(176f, 112f), 7f, -20f),
                Triple(Offset(198f, 40f), 5f, 40f), Triple(Offset(16f, 128f), 5f, 10f),
            )) {
                rotate(rot, pos) {
                    drawOval(petal, Offset(pos.x - sz, pos.y - sz * 0.55f), Size(sz * 2f, sz * 1.1f))
                    drawOval(petalLight, Offset(pos.x - sz * 0.6f, pos.y - sz * 0.5f), Size(sz * 1.1f, sz * 0.6f))
                }
            }
        }
    }
}

/** 首页天气小太阳 / 月亮图标（橙色线稿）。 */
@Composable
fun WeatherGlyph(code: Int, modifier: Modifier = Modifier) {
    val p = PtuTheme.palette
    val sun = p.amber
    Canvas(modifier) {
        scale(size.width / 28f, size.height / 28f, pivot = Offset.Zero) {
            val c = Offset(14f, 14f)
            val r = 5.6f
            drawCircle(sun, r, c)
            for (i in 0 until 8) {
                val a = i * Math.PI.toFloat() / 4f
                drawLine(sun, Offset(c.x + kotlin.math.cos(a) * (r + 3.2f), c.y + kotlin.math.sin(a) * (r + 3.2f)),
                    Offset(c.x + kotlin.math.cos(a) * (r + 6.6f), c.y + kotlin.math.sin(a) * (r + 6.6f)), 2.2f, cap = StrokeCap.Round)
            }
        }
    }
}

/** 圆角方形彩色图标底座：给首页服务格 / 学习页快捷入口使用。 */
@Composable
fun TintedIcon(icon: ImageVector, tint: Color, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val p = PtuTheme.palette
    val shape = RoundedCornerShape(size * 0.32f)
    Box(
        modifier.height(size).clip(shape)
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (p.dark) 0.10f else 0.72f), tint.copy(alpha = if (p.dark) 0.20f else 0.10f)))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.padding(0.dp).height(size * 0.52f))
    }
}

/** 供外部复用的裁剪画笔（避免重复构造）。 */
internal fun glassHighlight(): Brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.08f)))
