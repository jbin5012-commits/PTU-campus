package com.ptu.campus.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.ptu.campus.data.AppData
import kotlin.random.Random

/**
 * 壁纸引擎：五套内置插画（由代码绘制，无外部图片资源）+ 用户相册自定义壁纸。
 * 壁纸按屏幕物理尺寸绘制一次并缓存，旋转/换皮肤/换图时重绘。
 */

private data class Blob(val cx: Float, val cy: Float, val r: Float, val color: Int, val alpha: Float)
private data class Spark(val x: Float, val y: Float, val r: Float, val color: Int, val alpha: Float)

private class Scene(
    val stops: IntArray,
    val blobs: List<Blob>,
    val sparks: List<Spark>,
    val extra: String,
)

private fun sceneFor(styleId: String, dark: Boolean, w: Float, h: Float): Scene {
    val rnd = Random((styleId + dark).hashCode())
    fun blob(x: Float, y: Float, r: Float, color: Int, alpha: Float = 0.5f): Blob =
        Blob(x * w, y * h, r * w, color, alpha)

    fun sparks(n: Int, color: Int, alpha: Float, yFrom: Float = 0f, yTo: Float = 0.55f): List<Spark> =
        List(n) { Spark(rnd.nextFloat() * w, (yFrom + rnd.nextFloat() * (yTo - yFrom)) * h, 0.8f + rnd.nextFloat() * 2.2f, color, alpha * (0.5f + rnd.nextFloat() * 0.5f)) }

    return when (styleId) {
        "mochi" -> if (!dark) Scene(
            stops = intArrayOf(0xFFFDF3E1.toInt(), 0xFFFBEEDB.toInt(), 0xFFF7E7CE.toInt()),
            blobs = listOf(
                blob(0.12f, 0.10f, 0.52f, color = 0xFFFFFDF7.toInt(), alpha = 0.9f),
                blob(0.90f, 0.20f, 0.44f, color = 0xFFDDEBD7.toInt(), alpha = 0.55f),
                blob(0.06f, 0.62f, 0.42f, color = 0xFFF3E2C6.toInt(), alpha = 0.5f),
                blob(0.78f, 0.86f, 0.50f, color = 0xFFFFEFD8.toInt(), alpha = 0.6f),
                blob(0.52f, 0.04f, 0.30f, color = 0xFFF7E3C8.toInt(), alpha = 0.7f),
            ),
            sparks = sparks(10, 0xFFB08A5E.toInt(), 0.35f),
            extra = "paw",
        ) else Scene(
            stops = intArrayOf(0xFF1D1611.toInt(), 0xFF251C16.toInt(), 0xFF2E231B.toInt()),
            blobs = listOf(
                blob(0.86f, 0.14f, 0.38f, color = 0xFF9DC79C.toInt(), alpha = 0.22f),
                blob(0.14f, 0.58f, 0.44f, color = 0xFF6B5340.toInt(), alpha = 0.35f),
            ),
            sparks = sparks(20, 0xFFF0D8B4.toInt(), 0.55f),
            extra = "paw",
        )
        "crane" -> if (!dark) Scene(
            stops = intArrayOf(0xFFFBF3E9.toInt(), 0xFFF8EEE2.toInt(), 0xFFF3E6D6.toInt()),
            blobs = listOf(
                blob(0.18f, 0.12f, 0.50f, color = 0xFFFFFCF6.toInt(), alpha = 0.7f),
                blob(0.92f, 0.44f, 0.44f, color = 0xFFE7D8C6.toInt(), alpha = 0.35f),
                blob(0.40f, 0.92f, 0.55f, color = 0xFFF6ECDD.toInt(), alpha = 0.45f),
            ),
            sparks = emptyList(),
            extra = "crane",
        ) else Scene(
            stops = intArrayOf(0xFF150F0D.toInt(), 0xFF1F1614.toInt(), 0xFF2A1D18.toInt()),
            blobs = listOf(
                blob(0.84f, 0.10f, 0.40f, color = 0xFFE4675A.toInt(), alpha = 0.18f),
                blob(0.10f, 0.66f, 0.44f, color = 0xFF4A332D.toInt(), alpha = 0.4f),
            ),
            sparks = emptyList(),
            extra = "crane",
        )
        "sky" -> if (!dark) Scene(
            stops = intArrayOf(0xFFD7E4FF.toInt(), 0xFFE4EAFF.toInt(), 0xFFF4E8FF.toInt()),
            blobs = listOf(
                blob(0.16f, 0.12f, 0.55f, color = 0xFFFFFFFF.toInt(), alpha = 0.85f),
                blob(0.88f, 0.18f, 0.46f, color = 0xFFFFD9EC.toInt(), alpha = 0.55f),
                blob(0.70f, 0.06f, 0.34f, color = 0xFFCFE0FF.toInt(), alpha = 0.8f),
                blob(0.04f, 0.52f, 0.40f, color = 0xFFC9DCFF.toInt(), alpha = 0.45f),
                blob(0.92f, 0.62f, 0.42f, color = 0xFFE6D4FF.toInt(), alpha = 0.45f),
                blob(0.30f, 0.90f, 0.55f, color = 0xFFFFFFFF.toInt(), alpha = 0.5f),
            ),
            sparks = sparks(14, 0xFFFFFFFF.toInt(), 0.8f),
            extra = "clouds",
        ) else Scene(
            stops = intArrayOf(0xFF0A1026.toInt(), 0xFF121E3E.toInt(), 0xFF1D2B52.toInt()),
            blobs = listOf(
                blob(0.80f, 0.12f, 0.34f, color = 0xFF8FA8FF.toInt(), alpha = 0.35f),
                blob(0.20f, 0.40f, 0.45f, color = 0xFF3A5BB8.toInt(), alpha = 0.45f),
                blob(0.70f, 0.85f, 0.45f, color = 0xFF7A4FC0.toInt(), alpha = 0.30f),
            ),
            sparks = sparks(46, 0xFFFFFFFF.toInt(), 0.9f, 0f, 0.75f),
            extra = "moon",
        )
        "sakura" -> if (!dark) Scene(
            stops = intArrayOf(0xFFFFE3EC.toInt(), 0xFFFFF1F5.toInt(), 0xFFFFF8FA.toInt()),
            blobs = listOf(
                blob(0.10f, 0.10f, 0.50f, color = 0xFFFFC4D8.toInt(), alpha = 0.55f),
                blob(0.92f, 0.30f, 0.48f, color = 0xFFFFD9E6.toInt(), alpha = 0.55f),
                blob(0.50f, 0.95f, 0.60f, color = 0xFFFFE9F0.toInt(), alpha = 0.6f),
            ),
            sparks = sparks(10, 0xFFFF8FB3.toInt(), 0.5f),
            extra = "petals",
        ) else Scene(
            stops = intArrayOf(0xFF24101C.toInt(), 0xFF3A1C2C.toInt(), 0xFF4E2639.toInt()),
            blobs = listOf(
                blob(0.85f, 0.15f, 0.40f, color = 0xFFFF8FB3.toInt(), alpha = 0.22f),
                blob(0.10f, 0.55f, 0.45f, color = 0xFF7A3555.toInt(), alpha = 0.35f),
            ),
            sparks = sparks(34, 0xFFFFD1E0.toInt(), 0.8f),
            extra = "petals",
        )
        "ink" -> if (!dark) Scene(
            stops = intArrayOf(0xFFF7F1E3.toInt(), 0xFFF2E8D5.toInt(), 0xFFEADDC6.toInt()),
            blobs = listOf(
                blob(0.20f, 0.14f, 0.55f, color = 0xFFE6D8BF.toInt(), alpha = 0.45f),
                blob(0.95f, 0.60f, 0.50f, color = 0xFFDCCDB2.toInt(), alpha = 0.35f),
            ),
            sparks = emptyList(),
            extra = "mountains",
        ) else Scene(
            stops = intArrayOf(0xFF16130F.toInt(), 0xFF241F19.toInt(), 0xFF2E2820.toInt()),
            blobs = listOf(
                blob(0.80f, 0.10f, 0.42f, color = 0xFF6A5A48.toInt(), alpha = 0.35f),
                blob(0.10f, 0.70f, 0.45f, color = 0xFF3A3228.toInt(), alpha = 0.5f),
            ),
            sparks = emptyList(),
            extra = "mountains",
        )
        "dusk" -> if (!dark) Scene(
            stops = intArrayOf(0xFFB9B0FF.toInt(), 0xFFDCD4FF.toInt(), 0xFFFFE3F1.toInt()),
            blobs = listOf(
                blob(0.80f, 0.14f, 0.42f, color = 0xFFFFD1E8.toInt(), alpha = 0.55f),
                blob(0.10f, 0.30f, 0.45f, color = 0xFFC6BEFF.toInt(), alpha = 0.5f),
                blob(0.50f, 0.85f, 0.55f, color = 0xFFFFE9F4.toInt(), alpha = 0.55f),
            ),
            sparks = sparks(30, 0xFFFFFFFF.toInt(), 0.9f, 0f, 0.6f),
            extra = "moon",
        ) else Scene(
            stops = intArrayOf(0xFF0E0C2A.toInt(), 0xFF1D1850.toInt(), 0xFF3A2A6E.toInt()),
            blobs = listOf(
                blob(0.82f, 0.12f, 0.30f, color = 0xFFFFD1E8.toInt(), alpha = 0.28f),
                blob(0.15f, 0.45f, 0.45f, color = 0xFF4A3AA0.toInt(), alpha = 0.45f),
            ),
            sparks = sparks(60, 0xFFFFFFFF.toInt(), 0.9f, 0f, 0.8f),
            extra = "moon",
        )
        else -> if (!dark) Scene(
            stops = intArrayOf(0xFFFFF1EF.toInt(), 0xFFFFF7F5.toInt(), 0xFFFFE9E7.toInt()),
            blobs = listOf(
                blob(0.08f, 0.08f, 0.44f, color = 0xFFFFD9D4.toInt(), alpha = 0.42f),
                blob(0.94f, 0.22f, 0.44f, color = 0xFFFFE0DA.toInt(), alpha = 0.50f),
                blob(0.50f, 0.94f, 0.58f, color = 0xFFFFE6E0.toInt(), alpha = 0.50f),
                blob(0.88f, 0.72f, 0.32f, color = 0xFFFFEBD0.toInt(), alpha = 0.28f),
            ),
            sparks = sparks(12, 0xFFFF9A94.toInt(), 0.22f),
            extra = "",
        ) else Scene(
            stops = intArrayOf(0xFF1B0F10.toInt(), 0xFF2B191A.toInt(), 0xFF3A2021.toInt()),
            blobs = listOf(
                blob(0.85f, 0.12f, 0.36f, color = 0xFFFF7A70.toInt(), alpha = 0.2f),
                blob(0.10f, 0.55f, 0.45f, color = 0xFF5A2A2A.toInt(), alpha = 0.4f),
            ),
            sparks = sparks(22, 0xFFFFD9D0.toInt(), 0.6f),
            extra = "",
        )
    }
}

private fun renderScene(styleId: String, dark: Boolean, w: Int, h: Int): Bitmap {
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val W = w.toFloat()
    val H = h.toFloat()
    val s = sceneFor(styleId, dark, W, H)

    c.drawRect(0f, 0f, W, H, Paint().apply {
        shader = LinearGradient(0f, 0f, W * 0.2f, H, s.stops, null, Shader.TileMode.CLAMP)
    })
    for (b in s.blobs) {
        val rgb = b.color and 0x00FFFFFF
        val a = (b.alpha * 255).toInt().coerceIn(0, 255)
        c.drawCircle(b.cx, b.cy, b.r, Paint().apply {
            val a2 = (a * 0.45f).toInt().coerceIn(0, 255)
            shader = RadialGradient(b.cx, b.cy, b.r, intArrayOf((a shl 24) or rgb, (a2 shl 24) or rgb, (0 shl 24) or rgb), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            isAntiAlias = true
        })
    }

    when (s.extra) {
        "clouds" -> {
            val p = Paint().apply { isAntiAlias = true }
            fun cloud(x: Float, y: Float, k: Float, alpha: Int) {
                p.color = android.graphics.Color.argb(alpha, 255, 255, 255)
                c.drawOval(x - 110 * k, y - 28 * k, x + 110 * k, y + 28 * k, p)
                c.drawOval(x - 70 * k, y - 55 * k, x + 40 * k, y + 20 * k, p)
                c.drawOval(x - 20 * k, y - 72 * k, x + 90 * k, y + 25 * k, p)
                c.drawOval(x - 130 * k, y - 20 * k, x - 30 * k, y + 24 * k, p)
                c.drawOval(x + 30 * k, y - 24 * k, x + 140 * k, y + 24 * k, p)
            }
            cloud(W * 0.82f, H * 0.055f, 0.9f, 210)
            cloud(W * 0.12f, H * 0.105f, 0.7f, 190)
            cloud(W * 0.60f, H * 0.165f, 0.55f, 140)
            cloud(W * 0.95f, H * 0.22f, 0.5f, 120)
        }
        "moon" -> {
            val cx = W * 0.84f
            val cy = H * 0.105f
            val r = W * 0.085f
            c.drawCircle(cx, cy, r * 2.6f, Paint().apply {
                shader = RadialGradient(cx, cy, r * 2.6f, intArrayOf(0x66FFF2D0, 0x00FFF2D0), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
                isAntiAlias = true
            })
            // 月牙：整圆减去偏移圆（Path 布尔差集），不依赖背景色，任何皮肤/明暗下都干净
            val full = Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
            val cutOut = Path().apply { addCircle(cx + r * 0.55f, cy - r * 0.35f, r * 0.92f, Path.Direction.CW) }
            full.op(cutOut, Path.Op.DIFFERENCE)
            c.drawPath(full, Paint().apply {
                color = if (dark) 0xFFFFF3D6.toInt() else 0xFFFFFBF0.toInt()
                isAntiAlias = true
                if (!dark) setShadowLayer(r * 0.5f, 0f, 0f, 0x66FFF7E0)
            })
        }
        "petals" -> {
            val rnd = Random(if (dark) 71 else 17)
            repeat(26) {
                val x = rnd.nextFloat() * W
                val y = rnd.nextFloat() * H * 0.92f
                val sz = 5f + rnd.nextFloat() * 9f
                val rot = rnd.nextFloat() * 360f
                val col = if (dark) android.graphics.Color.argb(200, 255, 170, 200) else android.graphics.Color.argb(190, 255, 140, 175)
                c.save()
                c.rotate(rot, x, y)
                c.drawOval(x - sz, y - sz * 0.55f, x + sz, y + sz * 0.55f, Paint().apply { color = col; isAntiAlias = true })
                c.restore()
            }
        }
        "mountains" -> {
            fun ridge(baseY: Float, amp: Float, seed: Int, color: Int, alpha: Float) {
                val rnd = Random(seed)
                val path = Path()
                path.moveTo(0f, H)
                var x = 0f
                var y = baseY
                path.lineTo(0f, y)
                while (x < W) {
                    val nx = x + W / 5f + rnd.nextFloat() * W / 8f
                    val ny = baseY - rnd.nextFloat() * amp
                    path.quadTo((x + nx) / 2f, y - amp * 0.35f, nx, ny)
                    x = nx
                    y = ny
                }
                path.lineTo(W, H)
                path.close()
                c.drawPath(path, Paint().apply {
                    this.color = color
                    this.alpha = (alpha * 255).toInt().coerceIn(0, 255)
                    isAntiAlias = true
                })
            }
            ridge(H * 0.46f, H * 0.20f, 3, if (dark) 0xFF4A4034.toInt() else 0xFFCDBFA6.toInt(), 0.55f)
            ridge(H * 0.55f, H * 0.16f, 8, if (dark) 0xFF322B23.toInt() else 0xFFB7A88D.toInt(), 0.65f)
            ridge(H * 0.66f, H * 0.12f, 13, if (dark) 0xFF1F1A15.toInt() else 0xFF8E7F68.toInt(), 0.75f)
            // 朱砂印章
            val seal = Paint().apply { color = if (dark) 0xFFE06B5A.toInt() else 0xFFB23A2E.toInt(); isAntiAlias = true }
            val sx = W * 0.86f
            val sy = H * 0.19f
            val ss = W * 0.075f
            c.drawRoundRect(sx, sy, sx + ss, sy + ss, 6f, 6f, seal)
            val cut = Paint().apply { color = if (dark) 0xFF241F19.toInt() else 0xFFF2E8D5.toInt(); isAntiAlias = true; strokeWidth = 3f; style = Paint.Style.STROKE }
            c.drawLine(sx + ss * 0.28f, sy + ss * 0.28f, sx + ss * 0.72f, sy + ss * 0.72f, cut)
            c.drawLine(sx + ss * 0.72f, sy + ss * 0.28f, sx + ss * 0.28f, sy + ss * 0.72f, cut)
            c.drawRect(sx + ss * 0.28f, sy + ss * 0.28f, sx + ss * 0.72f, sy + ss * 0.72f, cut)
        }
        "arch" -> {
            // 学院红壁纸不再绘制拱门线条：保留纯渐变 + 柔光斑，避免与卡片/文字抢视觉。
        }
        "paw" -> {
            // 奶油手账：角落脚印与细格纹，低透明度，不抢卡片。
            val rnd = Random(if (dark) 233 else 91)
            val ink = if (dark) 0xFFF0D8B4.toInt() else 0xFFB08A5E.toInt()
            repeat(5) {
                val x = W * (0.12f + rnd.nextFloat() * 0.76f)
                val y = H * (0.10f + rnd.nextFloat() * 0.78f)
                val k = (W * 0.030f) * (0.8f + rnd.nextFloat() * 0.5f)
                val rot = rnd.nextFloat() * 60f - 30f
                c.save()
                c.rotate(rot, x, y)
                val p = Paint().apply { color = ink; alpha = if (dark) 40 else 52; isAntiAlias = true }
                c.drawOval(x - k * 0.62f, y - k * 0.52f, x + k * 0.62f, y + k * 0.52f, p)
                for (i in 0 until 4) {
                    val a = (-140f + i * 30f) * Math.PI.toFloat() / 180f
                    val tx = x + kotlin.math.cos(a) * k * 1.15f
                    val ty = y + kotlin.math.sin(a) * k * 1.05f
                    c.drawCircle(tx, ty, k * 0.24f, p)
                }
                c.restore()
            }
            // 手账格纹（极淡）
            val grid = Paint().apply { color = ink; alpha = if (dark) 14 else 20; strokeWidth = 1f }
            var gy = H * 0.06f
            while (gy < H) { c.drawLine(0f, gy, W, gy, grid); gy += H * 0.052f }
        }
        "crane" -> {
            // 朱砂丹青：远山淡墨 + 竹枝 + 仙鹤剪影 + 朱砂印章。
            fun ridge(baseY: Float, amp: Float, seed: Int, color: Int, alpha: Float) {
                val rnd = Random(seed)
                val path = Path()
                path.moveTo(0f, H)
                path.lineTo(0f, baseY)
                var x = 0f
                var y = baseY
                while (x < W) {
                    val nx = x + W / 4f + rnd.nextFloat() * W / 10f
                    val ny = baseY - rnd.nextFloat() * amp
                    path.quadTo((x + nx) / 2f, y - amp * 0.4f, nx, ny)
                    x = nx
                    y = ny
                }
                path.lineTo(W, H)
                path.close()
                c.drawPath(path, Paint().apply {
                    this.color = color
                    this.alpha = (alpha * 255).toInt().coerceIn(0, 255)
                    isAntiAlias = true
                })
            }
            ridge(H * 0.52f, H * 0.14f, 5, if (dark) 0xFF3A2C27.toInt() else 0xFFD9C9B8.toInt(), 0.5f)
            ridge(H * 0.62f, H * 0.11f, 11, if (dark) 0xFF2A1F1B.toInt() else 0xFFC0AD9A.toInt(), 0.6f)
            // 竹枝
            val bamboo = Paint().apply {
                color = if (dark) 0xFF86C3A2.toInt() else 0xFF4F7D68.toInt()
                alpha = if (dark) 90 else 70
                strokeWidth = W * 0.008f
                isAntiAlias = true
            }
            val bx = W * 0.88f
            c.drawLine(bx, H, bx - W * 0.02f, H * 0.24f, bamboo)
            for (i in 0 until 5) {
                val ly = H * (0.30f + i * 0.13f)
                c.drawLine(bx - W * 0.012f, ly, bx - W * 0.075f, ly - H * 0.03f, bamboo)
                c.drawOval(bx - W * 0.10f, ly - H * 0.036f, bx - W * 0.058f, ly - H * 0.016f, bamboo)
            }
            // 仙鹤剪影（右上）
            val crane = Paint().apply {
                color = if (dark) 0xFFF6EBE1.toInt() else 0xFF2C1E1C.toInt()
                alpha = if (dark) 46 else 38
                isAntiAlias = true
            }
            val cx = W * 0.70f
            val cy = H * 0.16f
            val cr = W * 0.055f
            c.drawOval(cx - cr * 0.55f, cy - cr * 0.55f, cx + cr * 0.55f, cy + cr * 0.55f, crane)     // 头
            c.drawOval(cx - cr * 1.5f, cy - cr * 0.2f, cx + cr * 0.9f, cy + cr * 1.1f, crane)        // 身
            c.drawLine(cx + cr * 0.45f, cy - cr * 0.1f, cx + cr * 1.5f, cy - cr * 0.25f, crane)      // 喙
            c.drawLine(cx - cr * 0.4f, cy + cr * 0.5f, cx - cr * 0.9f, cy + cr * 2.4f, crane)        // 腿
            c.drawLine(cx + cr * 0.2f, cy + cr * 0.6f, cx + cr * 0.1f, cy + cr * 2.4f, crane)
            // 朱砂印章
            val seal = Paint().apply { color = if (dark) 0xFFE4675A.toInt() else 0xFFB3261E.toInt(); alpha = 150; isAntiAlias = true }
            val ss = W * 0.062f
            val sx = W * 0.10f
            val sy = H * 0.80f
            c.drawRoundRect(sx, sy, sx + ss, sy + ss, 3f, 3f, seal)
            val cut = Paint().apply { color = if (dark) 0xFF17100F.toInt() else 0xFFF8F0E6.toInt(); isAntiAlias = true; strokeWidth = 2f; style = Paint.Style.STROKE }
            c.drawRect(sx + ss * 0.22f, sy + ss * 0.22f, sx + ss * 0.78f, sy + ss * 0.78f, cut)
        }
    }

    // 细碎光点
    for (sp in s.sparks) {
        c.drawCircle(sp.x, sp.y, sp.r, Paint().apply {
            color = sp.color
            alpha = (sp.alpha * 255).toInt().coerceIn(0, 255)
            isAntiAlias = true
        })
    }
    // 底部柔光渐隐，保证底部内容可读
    c.drawRect(0f, H * 0.72f, W, H, Paint().apply {
        shader = LinearGradient(0f, H * 0.72f, 0f, H, intArrayOf(0x00000000, if (dark) 0x66000000 else 0x33FFFFFF), null, Shader.TileMode.CLAMP)
    })
    return bmp
}

private object WallpaperCache {
    private val cache = object : android.util.LruCache<String, ImageBitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    fun get(key: String, build: () -> Bitmap): ImageBitmap =
        cache.get(key) ?: build().asImageBitmap().also { cache.put(key, it) }
}

/** 当前生效的内置壁纸皮肤：wallpaperPreset=auto 时跟随 uiStyle。 */
fun effectiveWallpaperStyle(data: AppData): String = when (data.wallpaperPreset) {
    "auto", "" -> normalizedStyleId(data.uiStyle)
    "plain" -> "plain"
    else -> normalizedStyleId(data.wallpaperPreset)
}

/** 壁纸当前状态的一句中文描述，供「我的」列表行与深度设置页共用。 */
fun wallpaperSummary(data: AppData): String = when {
    data.wallpaperUri.isNotBlank() -> "自定义相册图片"
    data.wallpaperPreset == "plain" -> "纯色背景"
    data.wallpaperPreset.isBlank() || data.wallpaperPreset == "auto" -> "跟随皮肤 · ${uiStyleOf(data.uiStyle).name}"
    else -> "内置插画 · ${uiStyleOf(data.wallpaperPreset).name}"
}

/** 身份卡当前背景的一句中文描述。 */
fun idCardBackgroundSummary(data: AppData): String =
    if (data.idCardImageUri.isNotBlank()) "自定义图片（${if (data.idCardFit == "fit") "完整显示" else "铺满卡面"}）" else "默认波浪图"

/** 全屏壁纸背景：优先用户自定义图片，其次内置插画，最后纯色。 */
@Composable
fun WallpaperBackdrop(
    data: AppData,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val p = PtuTheme.palette
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val dark = p.dark
    val custom = data.wallpaperUri
    val preset = effectiveWallpaperStyle(data)
    val w = ctx.resources.displayMetrics.widthPixels.coerceIn(360, 1440)
    val h = ctx.resources.displayMetrics.heightPixels.coerceIn(640, 3200)

    // 没有自定义壁纸时不去碰解码协程，避免每次重组都空跑一个 IO 任务。
    val bitmap = if (custom.isNotBlank()) rememberUriImage(custom, 1080) else null
    // 晴空蓝 / 学院红：内置渐变光斑壁纸；plain 为纯底色；旧皮肤 ID 经 normalizedStyleId 归并到两套新壁纸。
    val builtin = if (preset == "plain" || bitmap != null) null else
        androidx.compose.runtime.key(preset, dark, w, h) {
            androidx.compose.runtime.produceState<ImageBitmap?>(null) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    WallpaperCache.get("$preset|$dark|$w|$h") { renderScene(preset, dark, w, h) }
                }
            }.value
        }

    Box(modifier.fillMaxSize().clipToBounds()) {
        // 底色（纯色壁纸或图片加载前）
        Box(Modifier.fillMaxSize().background(p.bg))
        val shown = bitmap ?: builtin
        if (shown != null) {
            Image(
                bitmap = shown,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // 可读性蒙层：玻璃卡片在壁纸上仍有对比度
        if (bitmap != null) {
            // 自定义照片千差万别：叠一层主题底色薄纱，保证卡片文字始终可读。
            // 用户在「页面壁纸」里调过强度时用手动值覆盖（0f..1f），否则按暗色给默认值。
            val scrim = if (data.wallpaperScrim in 0f..1f) data.wallpaperScrim else if (dark) 0.62f else 0.52f
            Box(Modifier.fillMaxSize().background(p.bg.copy(alpha = scrim)))
        }
        if (shown != null) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.42f to (if (dark) Color(0x66000000) else Color(0x00FFFFFF)),
                        1f to (if (dark) Color(0x99000000) else Color(0x55FFFFFF)),
                    )
                )
            )
        }
        content()
    }
}
