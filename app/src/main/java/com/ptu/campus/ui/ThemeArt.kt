package com.ptu.campus.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale

/**
 * 两套新增主题的专属插画（全部 Canvas 代码绘制，无外部图片资源）：
 * - 奶油手账：暖奶油底上的趴睡小狗、线球、爪印与绿芽。
 * - 朱砂丹青：朱砂红日、淡墨远山、飞鹤、竹枝与印章。
 * 旧主题（sky / campus）不会调用这里，外观保持原样。
 */

/** 奶油手账首页主视觉：趴睡的小狗 + 线球 + 爪印 + 小嫩芽。200×150 设计坐标。 */
@Composable
fun MochiDogScene(modifier: Modifier = Modifier) {
    val p = PtuTheme.palette
    val dark = p.dark
    Canvas(modifier) {
        scale(size.width / 200f, size.height / 150f, pivot = Offset.Zero) {
            val outline = if (dark) Color(0xFF3A2B20) else Color(0xFF7A5C3E)
            val fur = if (dark) Color(0xFFF3E3CC) else Color(0xFFFFFDF7)
            val furShade = if (dark) Color(0xFFD9C3A4) else Color(0xFFF3E4CE)
            val ear = if (dark) Color(0xFFC99B6C) else Color(0xFFE7B98A)
            val earInner = if (dark) Color(0xFFE6BFA0) else Color(0xFFF8D6B8)
            val cheek = if (dark) Color(0xFFD98A7E) else Color(0xFFF7B5A6)
            val leaf = if (dark) Color(0xFF9DC79C) else Color(0xFF6FA873)
            val ball = if (dark) Color(0xFFE0A36E) else Color(0xFFE9A06B)

            // 地面暖影
            drawOval(Color(0x22A67C52), Offset(46f, 122f), Size(118f, 20f))

            // 线球（右侧）
            drawCircle(ball, 15f, Offset(170f, 120f))
            drawCircle(ball.copy(alpha = 0.55f), 15f, Offset(170f, 120f), style = Stroke(width = 1.6f))
            drawArc(outline.copy(alpha = 0.35f), 200f, 120f, false, Offset(159f, 109f), Size(22f, 22f), style = Stroke(width = 1.6f, cap = StrokeCap.Round))
            drawArc(outline.copy(alpha = 0.35f), 20f, 130f, false, Offset(160f, 112f), Size(20f, 20f), style = Stroke(width = 1.6f, cap = StrokeCap.Round))
            drawLine(outline.copy(alpha = 0.45f), Offset(183f, 128f), Offset(196f, 140f), 1.6f, cap = StrokeCap.Round)

            // 尾巴（在身体后面，向上卷）
            val tail = Path().apply {
                moveTo(72f, 118f)
                cubicTo(52f, 114f, 46f, 92f, 60f, 86f)
                cubicTo(70f, 82f, 74f, 94f, 66f, 98f)
            }
            drawPath(tail, outline, style = Stroke(width = 12f, cap = StrokeCap.Round))
            drawPath(tail, fur, style = Stroke(width = 8f, cap = StrokeCap.Round))

            // 身体（坐姿椭圆）
            drawOval(outline, Offset(66f, 78f), Size(82f, 62f))
            drawOval(fur, Offset(69f, 80f), Size(76f, 57f))
            // 肚子浅色
            drawOval(furShade.copy(alpha = 0.75f), Offset(92f, 100f), Size(42f, 36f))
            // 后腿弧线
            drawArc(outline.copy(alpha = 0.35f), 20f, 100f, false, Offset(74f, 104f), Size(30f, 26f), style = Stroke(width = 2f, cap = StrokeCap.Round))

            // 前爪
            drawOval(outline, Offset(84f, 124f), Size(28f, 17f))
            drawOval(fur, Offset(86f, 124f), Size(24f, 14f))
            drawOval(outline, Offset(112f, 124f), Size(28f, 17f))
            drawOval(fur, Offset(114f, 124f), Size(24f, 14f))
            // 爪缝
            drawLine(outline.copy(alpha = 0.5f), Offset(93f, 131f), Offset(93f, 136f), 1.6f, cap = StrokeCap.Round)
            drawLine(outline.copy(alpha = 0.5f), Offset(100f, 131f), Offset(100f, 136f), 1.6f, cap = StrokeCap.Round)
            drawLine(outline.copy(alpha = 0.5f), Offset(121f, 131f), Offset(121f, 136f), 1.6f, cap = StrokeCap.Round)
            drawLine(outline.copy(alpha = 0.5f), Offset(128f, 131f), Offset(128f, 136f), 1.6f, cap = StrokeCap.Round)

            // 项圈 + 小铃铛
            drawArc(leaf, 15f, 150f, false, Offset(74f, 74f), Size(66f, 30f), style = Stroke(width = 5f, cap = StrokeCap.Round))
            drawCircle(Color(0xFFF2C14E), 5.2f, Offset(107f, 94f))
            drawCircle(outline.copy(alpha = 0.55f), 5.2f, Offset(107f, 94f), style = Stroke(width = 1.4f))
            drawCircle(outline.copy(alpha = 0.55f), 1.4f, Offset(107f, 95.5f))

            // 垂耳（左右，先画耳后画头）
            rotate(-24f, Offset(72f, 58f)) {
                drawOval(outline, Offset(52f, 38f), Size(30f, 50f))
                drawOval(ear, Offset(55f, 41f), Size(24f, 44f))
                drawOval(earInner.copy(alpha = 0.7f), Offset(61f, 52f), Size(12f, 26f))
            }
            rotate(24f, Offset(142f, 58f)) {
                drawOval(outline, Offset(120f, 38f), Size(30f, 50f))
                drawOval(ear, Offset(123f, 41f), Size(24f, 44f))
                drawOval(earInner.copy(alpha = 0.7f), Offset(129f, 52f), Size(12f, 26f))
            }

            // 头
            drawCircle(outline, 44f, Offset(107f, 62f))
            drawCircle(fur, 41.5f, Offset(107f, 62f))
            // 头顶浅棕斑
            drawOval(ear.copy(alpha = 0.75f), Offset(92f, 22f), Size(30f, 20f))

            // 头顶绿芽
            drawLine(leaf, Offset(107f, 22f), Offset(107f, 10f), 3f, cap = StrokeCap.Round)
            drawOval(leaf, Offset(107f, 4f), Size(15f, 9f))
            drawOval(leaf.copy(alpha = 0.75f), Offset(93f, 6f), Size(15f, 9f))

            // 眼睛（弯月笑眼）
            drawArc(outline, 200f, 140f, false, Offset(80f, 52f), Size(20f, 18f), style = Stroke(width = 3.4f, cap = StrokeCap.Round))
            drawArc(outline, 200f, 140f, false, Offset(114f, 52f), Size(20f, 18f), style = Stroke(width = 3.4f, cap = StrokeCap.Round))
            // 腮红
            drawOval(cheek.copy(alpha = 0.65f), Offset(72f, 70f), Size(18f, 10f))
            drawOval(cheek.copy(alpha = 0.65f), Offset(124f, 70f), Size(18f, 10f))
            // 鼻子与嘴
            drawOval(outline, Offset(101f, 63f), Size(12f, 9f))
            drawOval(Color(0x55FFFFFF), Offset(103f, 64f), Size(4f, 2.4f))
            drawLine(outline, Offset(107f, 72f), Offset(107f, 77f), 2.4f, cap = StrokeCap.Round)
            drawArc(outline, 20f, 140f, false, Offset(96f, 72f), Size(12f, 12f), style = Stroke(width = 2.4f, cap = StrokeCap.Round))
            drawArc(outline, 20f, 140f, false, Offset(106f, 72f), Size(12f, 12f), style = Stroke(width = 2.4f, cap = StrokeCap.Round))

            // 漂浮爪印（左上）
            mochiPaw(Offset(34f, 40f), 8f, leaf.copy(alpha = 0.55f))
            mochiPaw(Offset(152f, 28f), 6.5f, ear.copy(alpha = 0.65f))
            // 小星点
            drawCircle(leaf.copy(alpha = 0.5f), 2.2f, Offset(26f, 82f))
            drawCircle(ear.copy(alpha = 0.55f), 2.2f, Offset(176f, 64f))
            drawCircle(leaf.copy(alpha = 0.45f), 1.8f, Offset(164f, 82f))
        }
    }
}

private fun DrawScope.mochiPaw(center: Offset, k: Float, color: Color) {
    drawOval(color, Offset(center.x - k, center.y - k * 0.8f), Size(k * 2f, k * 1.6f))
    for (i in 0 until 4) {
        val a = (-140f + i * 33f) * Math.PI.toFloat() / 180f
        drawCircle(color, k * 0.42f, Offset(center.x + kotlin.math.cos(a) * k * 1.45f, center.y + kotlin.math.sin(a) * k * 1.35f))
    }
}

/** 朱砂丹青首页主视觉：朱砂红日 + 淡墨远山 + 飞鹤 + 竹枝 + 印章。200×150 设计坐标。 */
@Composable
fun CraneHeroScene(modifier: Modifier = Modifier) {
    val p = PtuTheme.palette
    val dark = p.dark
    Canvas(modifier) {
        scale(size.width / 200f, size.height / 150f, pivot = Offset.Zero) {
            val red = if (dark) Color(0xFFE4675A) else Color(0xFFB3261E)
            val ink = if (dark) Color(0xFF2E2420) else Color(0xFF3B2D29)
            val paper = if (dark) Color(0xFFF6EBE1) else Color(0xFFFFFBF5)
            val bamboo = if (dark) Color(0xFF86C3A2) else Color(0xFF4F7D68)
            val gold = if (dark) Color(0xFFE6BE7C) else Color(0xFFC1964B)

            // 朱砂红日 + 光晕
            drawCircle(
                Brush.radialGradient(listOf(red.copy(alpha = 0.26f), Color.Transparent), center = Offset(148f, 40f), radius = 44f),
                44f, Offset(148f, 40f)
            )
            drawCircle(red, 24f, Offset(148f, 40f))

            // 远山（三层淡墨）
            fun ridge(baseY: Float, amp: Float, color: Color, alpha: Float, shift: Float) {
                val path = Path()
                path.moveTo(0f, 150f)
                path.lineTo(0f, baseY)
                var x = 0f
                var y = baseY
                val pts = listOf(
                    Triple(18f, -0.5f, 0.6f), Triple(22f, -1.0f, 0.35f), Triple(20f, -0.55f, 0.7f),
                    Triple(24f, -0.9f, 0.4f), Triple(22f, -0.5f, 0.6f), Triple(26f, -0.85f, 0.5f),
                    Triple(20f, -0.4f, 0.6f), Triple(24f, -0.7f, 0.5f), Triple(24f, -0.35f, 0.6f),
                )
                for ((dx, dy, ctrl) in pts) {
                    val nx = (x + dx * (1f + shift)).coerceAtMost(200f)
                    val ny = baseY + dy * amp
                    path.quadraticBezierTo((x + nx) / 2f, y + dy * amp * ctrl, nx, ny)
                    x = nx
                    y = ny
                    if (x >= 200f) break
                }
                path.lineTo(200f, 150f)
                path.close()
                drawPath(path, color.copy(alpha = alpha))
            }
            ridge(104f, 34f, Color(0xFF9C8A80), 0.30f, 0.2f)
            ridge(116f, 30f, Color(0xFF7A6860), 0.42f, 0.35f)
            ridge(128f, 24f, ink, 0.62f, 0.45f)

            // 祥云（红日下方，细线卷云）
            fun cloudLine(start: Offset, len: Float, color: Color, alpha: Float) {
                val c = color.copy(alpha = alpha)
                drawLine(c, start, Offset(start.x + len, start.y), 1.6f, cap = StrokeCap.Round)
                drawArc(c, 180f, 180f, false, Offset(start.x + len * 0.18f, start.y - len * 0.22f), Size(len * 0.26f, len * 0.22f), style = Stroke(width = 1.6f, cap = StrokeCap.Round))
                drawArc(c, 180f, 180f, false, Offset(start.x + len * 0.52f, start.y - len * 0.30f), Size(len * 0.30f, len * 0.30f), style = Stroke(width = 1.6f, cap = StrokeCap.Round))
            }
            cloudLine(Offset(120f, 72f), 54f, gold, 0.75f)
            cloudLine(Offset(26f, 40f), 40f, gold, 0.55f)

            // 竹枝（左侧向上）
            val stem = Path().apply {
                moveTo(14f, 150f)
                cubicTo(22f, 118f, 20f, 86f, 34f, 52f)
            }
            drawPath(stem, bamboo, style = Stroke(width = 3.2f, cap = StrokeCap.Round))
            drawLine(bamboo, Offset(20f, 126f), Offset(22f, 125f), 3.2f)
            drawLine(bamboo, Offset(24f, 98f), Offset(26f, 97f), 3.2f)
            drawLine(bamboo, Offset(28f, 74f), Offset(30f, 73f), 3.2f)
            fun bambooLeaf(at: Offset, angle: Float, len: Float, color: Color) {
                rotate(angle, at) {
                    drawOval(color, Offset(at.x - len, at.y - len * 0.22f), Size(len * 2f, len * 0.44f))
                }
            }
            bambooLeaf(Offset(24f, 110f), -28f, 13f, bamboo.copy(alpha = 0.9f))
            bambooLeaf(Offset(22f, 118f), 22f, 12f, bamboo.copy(alpha = 0.75f))
            bambooLeaf(Offset(28f, 82f), -32f, 14f, bamboo.copy(alpha = 0.9f))
            bambooLeaf(Offset(27f, 90f), 18f, 11f, bamboo.copy(alpha = 0.75f))
            bambooLeaf(Offset(34f, 56f), -36f, 13f, bamboo.copy(alpha = 0.85f))

            // 飞鹤（右上，朝向红日）
            val cx = 108f
            val cy = 56f
            // 远翅（上举，先画）
            val farWing = Path().apply {
                moveTo(cx + 2f, cy - 1f)
                cubicTo(cx + 12f, cy - 24f, cx + 34f, cy - 36f, cx + 50f, cy - 38f)
                cubicTo(cx + 44f, cy - 26f, cx + 36f, cy - 12f, cx + 22f, cy + 3f)
                close()
            }
            drawPath(farWing, paper.copy(alpha = 0.96f))
            // 翅尖墨色
            val farTip = Path().apply {
                moveTo(cx + 36f, cy - 27f)
                cubicTo(cx + 42f, cy - 33f, cx + 47f, cy - 37f, cx + 50f, cy - 38f)
                cubicTo(cx + 48f, cy - 32f, cx + 44f, cy - 26f, cx + 40f, cy - 22f)
                close()
            }
            drawPath(farTip, ink)
            // 尾羽
            val tail = Path().apply {
                moveTo(cx - 12f, cy + 2f)
                lineTo(cx - 34f, cy + 10f)
                lineTo(cx - 30f, cy + 14f)
                lineTo(cx - 10f, cy + 7f)
                close()
            }
            drawPath(tail, ink.copy(alpha = 0.85f))
            // 腿（后伸）
            drawLine(ink.copy(alpha = 0.8f), Offset(cx - 6f, cy + 8f), Offset(cx - 40f, cy + 20f), 1.8f, cap = StrokeCap.Round)
            drawLine(ink.copy(alpha = 0.8f), Offset(cx - 2f, cy + 9f), Offset(cx - 36f, cy + 24f), 1.8f, cap = StrokeCap.Round)
            // 身体
            drawOval(paper, Offset(cx - 20f, cy - 8f), Size(40f, 20f))
            drawOval(ink.copy(alpha = 0.08f), Offset(cx - 18f, cy + 2f), Size(34f, 8f))
            // 颈（S 曲线）与头
            val neck = Path().apply {
                moveTo(cx + 14f, cy - 2f)
                cubicTo(cx + 26f, cy - 6f, cx + 30f, cy - 16f, cx + 36f, cy - 20f)
            }
            drawPath(neck, paper, style = Stroke(width = 6.5f, cap = StrokeCap.Round))
            drawCircle(paper, 6.2f, Offset(cx + 38f, cy - 21f))
            // 丹顶
            drawCircle(red, 3f, Offset(cx + 39.5f, cy - 25.5f))
            // 喙
            drawLine(ink, Offset(cx + 43f, cy - 21f), Offset(cx + 54f, cy - 20f), 2.2f, cap = StrokeCap.Round)
            // 眼
            drawCircle(ink, 1.3f, Offset(cx + 40f, cy - 22.5f))
            // 近翅（下压，覆盖身体）
            val nearWing = Path().apply {
                moveTo(cx + 6f, cy + 1f)
                cubicTo(cx + 4f, cy - 14f, cx + 18f, cy - 26f, cx + 32f, cy - 28f)
                cubicTo(cx + 26f, cy - 14f, cx + 20f, cy + 4f, cx + 6f, cy + 8f)
                close()
            }
            drawPath(nearWing, paper)
            val nearTip = Path().apply {
                moveTo(cx + 24f, cy - 21f)
                cubicTo(cx + 28f, cy - 25f, cx + 30f, cy - 27f, cx + 32f, cy - 28f)
                cubicTo(cx + 30f, cy - 23f, cx + 27f, cy - 17f, cx + 24f, cy - 13f)
                close()
            }
            drawPath(nearTip, ink)
            drawPath(nearWing, ink.copy(alpha = 0.35f), style = Stroke(width = 1.2f))

            // 朱砂印章（左上）
            val ss = 17f
            val sx = 20f
            val sy = 14f
            drawRoundRect(red, Offset(sx, sy), Size(ss, ss), CornerRadius(3f, 3f))
            val cut = Stroke(width = 2f)
            drawRect(paper, Offset(sx + ss * 0.24f, sy + ss * 0.24f), Size(ss * 0.52f, ss * 0.52f), style = cut)
            drawLine(paper, Offset(sx + ss * 0.50f, sy + ss * 0.24f), Offset(sx + ss * 0.50f, sy + ss * 0.76f), 1.8f)
            drawLine(paper, Offset(sx + ss * 0.24f, sy + ss * 0.50f), Offset(sx + ss * 0.76f, sy + ss * 0.50f), 1.8f)

            // 落款小字点（右下角，抽象墨点）
            drawCircle(ink.copy(alpha = 0.45f), 1.8f, Offset(176f, 128f))
            drawCircle(ink.copy(alpha = 0.35f), 1.4f, Offset(182f, 132f))
            drawCircle(ink.copy(alpha = 0.3f), 1.2f, Offset(178f, 136f))
        }
    }
}

/** 纸感主题的顶部通知卡片背景资源映射（供 NotifTheme 使用）。 */
fun paperNotifCardRes(style: String, dark: Boolean): Int? = when (style) {
    "mochi" -> if (dark) com.ptu.campus.R.drawable.notif_bg_mochi_dark else com.ptu.campus.R.drawable.notif_bg_mochi_light
    "crane" -> if (dark) com.ptu.campus.R.drawable.notif_bg_crane_dark else com.ptu.campus.R.drawable.notif_bg_crane_light
    else -> null
}

fun paperNotifActionRes(style: String, dark: Boolean): Int? = when (style) {
    "mochi" -> if (dark) com.ptu.campus.R.drawable.notif_action_mochi_dark else com.ptu.campus.R.drawable.notif_action_mochi_light
    "crane" -> if (dark) com.ptu.campus.R.drawable.notif_action_crane_dark else com.ptu.campus.R.drawable.notif_action_crane_light
    else -> null
}
