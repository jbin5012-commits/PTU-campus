package com.ptu.campus

import com.ptu.campus.ui.UI_STYLES
import com.ptu.campus.ui.courseColorsFor
import com.ptu.campus.ui.paletteFor
import com.ptu.campus.ui.tokensFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTokensTest {
    @Test
    fun fourStableStylesHaveLightAndDarkTokens() {
        assertEquals(listOf("sky", "campus", "mochi", "crane"), UI_STYLES.map { it.id })
        UI_STYLES.forEach { style ->
            listOf(false, true).forEach { dark ->
                val palette = paletteFor(style.id, dark)
                assertEquals(style.id, palette.styleId)
                assertEquals(dark, palette.dark)
                assertTrue(tokensFor(style.id).spacing.touch.value >= 48f)
            }
        }
    }

    @Test
    fun bodySecondaryAndPrimaryColorsMeetContrastFloor() {
        UI_STYLES.forEach { style ->
            listOf(false, true).forEach { dark ->
                val p = paletteFor(style.id, dark)
                assertTrue("${style.id}/$dark body", contrast(p.text.rgb, p.bg.rgb) >= 4.5)
                assertTrue("${style.id}/$dark secondary", contrast(p.textDim.rgb, p.bg.rgb) >= 4.5)
                assertTrue("${style.id}/$dark primary", contrast(p.onAccent.rgb, p.accent.rgb) >= 4.5)
            }
        }
    }

    @Test
    fun timetableBlocksAreReadableOnEveryPalette() {
        UI_STYLES.forEach { style ->
            listOf(false, true).forEach { dark ->
                val colors = courseColorsFor(style.id, dark)
                assertEquals(4, colors.size)
                colors.forEachIndexed { index, (bg, fg) ->
                    val ratio = contrast(fg.rgb, bg.rgb)
                    assertTrue("${style.id}/$dark course $index only $ratio", ratio >= 4.5)
                }
            }
        }
    }

    private val androidx.compose.ui.graphics.Color.rgb: Triple<Double, Double, Double>
        get() = Triple(red.toLinear(), green.toLinear(), blue.toLinear())

    private fun Float.toLinear(): Double = toDouble().let {
        if (it <= 0.04045) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4)
    }

    private fun contrast(a: Triple<Double, Double, Double>, b: Triple<Double, Double, Double>): Double {
        val l1 = a.luminance()
        val l2 = b.luminance()
        val high = maxOf(l1, l2)
        val low = minOf(l1, l2)
        return (high + 0.05) / (low + 0.05)
    }

    private fun Triple<Double, Double, Double>.luminance(): Double =
        0.2126 * first + 0.7152 * second + 0.0722 * third
}
