package com.ptu.campus.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 一套皮肤的全部取色。styleId 对应 UI_STYLES 里的五套主题之一。 */
data class PtuPalette(
    val styleId: String,
    val dark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val text: Color,
    val textDim: Color,
    val line: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val chipBg: Color,
    val chipText: Color,
    val danger: Color,
    val dangerSoft: Color,
    val green: Color,
    val greenSoft: Color,
    val amber: Color,
    val amberSoft: Color,
    val cardRadius: Dp = 22.dp,
    val glass: Boolean = true,
)

/** 五套可选皮肤（参考图里的 5 种风格）。 */
data class UiStyle(
    val id: String,
    val name: String,
    val tagline: String,
    val swatch: List<Color>,
)

val UI_STYLES = listOf(
    UiStyle("sky", "晴空蓝", "蓝天白云 · 清透玻璃卡片", listOf(Color(0xFF8FC0FF), Color(0xFF3B82F6), Color(0xFFF8FBFF))),
    UiStyle("sakura", "樱粉", "樱花飘落 · 温柔少女感", listOf(Color(0xFFFFC4D8), Color(0xFFE86A92), Color(0xFFFFF8FB))),
    UiStyle("ink", "水墨书香", "宣纸水墨 · 朱砂印章", listOf(Color(0xFFF1E8D6), Color(0xFFB23A2E), Color(0xFF2B2622))),
    UiStyle("dusk", "暮光紫", "紫霞暮色 · 星光与月牙", listOf(Color(0xFF9F97FF), Color(0xFF6D5DF6), Color(0xFFFFE3F1))),
    UiStyle("campus", "学院红", "校徽朱红 · 典雅学院风", listOf(Color(0xFFC0272D), Color(0xFFFDEBE6), Color(0xFF3A1B1B))),
)

fun uiStyleOf(id: String): UiStyle = UI_STYLES.firstOrNull { it.id == id } ?: UI_STYLES[0]

val SkyLight = PtuPalette(
    styleId = "sky", dark = false,
    bg = Color(0xFFEAF3FF), surface = Color(0xCCFFFFFF), surfaceAlt = Color(0xFFE3EEFF),
    text = Color(0xFF0F2547), textDim = Color(0xFF5B7194), line = Color(0xFFD9E6FA),
    accent = Color(0xFF3B82F6), accentSoft = Color(0xFFE1EDFF), onAccent = Color(0xFFFFFFFF),
    chipBg = Color(0xFFE6EFFC), chipText = Color(0xFF34507A),
    danger = Color(0xFFE5484D), dangerSoft = Color(0xFFFDE7E9),
    green = Color(0xFF0FA36A), greenSoft = Color(0xFFDDF6EA),
    amber = Color(0xFFB4690E), amberSoft = Color(0xFFFEF0D6),
    cardRadius = 24.dp,
)
val SkyDark = PtuPalette(
    styleId = "sky", dark = true,
    bg = Color(0xFF0B1830), surface = Color(0xCC14263F), surfaceAlt = Color(0xFF1B3355),
    text = Color(0xFFEAF2FF), textDim = Color(0xFF9AB4D6), line = Color(0xFF23406A),
    accent = Color(0xFF6FB1FF), accentSoft = Color(0xFF1A3155), onAccent = Color(0xFF06142A),
    chipBg = Color(0xFF1B3355), chipText = Color(0xFFC9DCF7),
    danger = Color(0xFFFF7A7F), dangerSoft = Color(0xFF3D1B22),
    green = Color(0xFF34D399), greenSoft = Color(0xFF11382B),
    amber = Color(0xFFFBBF24), amberSoft = Color(0xFF3A2E12),
    cardRadius = 24.dp,
)

val SakuraLight = PtuPalette(
    styleId = "sakura", dark = false,
    bg = Color(0xFFFFF0F5), surface = Color(0xD9FFFFFF), surfaceAlt = Color(0xFFFFE4EE),
    text = Color(0xFF4A1D33), textDim = Color(0xFF8A5A70), line = Color(0xFFF7D6E3),
    accent = Color(0xFFE86A92), accentSoft = Color(0xFFFFE0EB), onAccent = Color(0xFFFFFFFF),
    chipBg = Color(0xFFFFE3EE), chipText = Color(0xFF8A3D5C),
    danger = Color(0xFFD93A55), dangerSoft = Color(0xFFFFE0E6),
    green = Color(0xFF2E9E6B), greenSoft = Color(0xFFDDF6EA),
    amber = Color(0xFFB4690E), amberSoft = Color(0xFFFEF0D6),
    cardRadius = 24.dp,
)
val SakuraDark = PtuPalette(
    styleId = "sakura", dark = true,
    bg = Color(0xFF2A1420), surface = Color(0xCC3B2030), surfaceAlt = Color(0xFF4A2A3D),
    text = Color(0xFFFFEAF2), textDim = Color(0xFFD3A5B9), line = Color(0xFF5A3448),
    accent = Color(0xFFFF8FB3), accentSoft = Color(0xFF4D2A3B), onAccent = Color(0xFF2A1420),
    chipBg = Color(0xFF4A2A3D), chipText = Color(0xFFF7D2E0),
    danger = Color(0xFFFF7A8A), dangerSoft = Color(0xFF4A1F2A),
    green = Color(0xFF34D399), greenSoft = Color(0xFF14382B),
    amber = Color(0xFFFBBF24), amberSoft = Color(0xFF3A2E12),
    cardRadius = 24.dp,
)

val InkLight = PtuPalette(
    styleId = "ink", dark = false,
    bg = Color(0xFFF5EEE0), surface = Color(0xE6FFFDF7), surfaceAlt = Color(0xFFEFE6D6),
    text = Color(0xFF2B2622), textDim = Color(0xFF7A6E60), line = Color(0xFFE3D7C3),
    accent = Color(0xFFB23A2E), accentSoft = Color(0xFFF6E0D8), onAccent = Color(0xFFFFF8F0),
    chipBg = Color(0xFFEFE6D6), chipText = Color(0xFF5A4A3A),
    danger = Color(0xFFB23A2E), dangerSoft = Color(0xFFF6DAD5),
    green = Color(0xFF3F7D5A), greenSoft = Color(0xFFDDEEDF),
    amber = Color(0xFFA66A1E), amberSoft = Color(0xFFF7E9CF),
    cardRadius = 16.dp,
)
val InkDark = PtuPalette(
    styleId = "ink", dark = true,
    bg = Color(0xFF1C1917), surface = Color(0xD92B2621), surfaceAlt = Color(0xFF3A332B),
    text = Color(0xFFF2E9DC), textDim = Color(0xFFB3A695), line = Color(0xFF443B31),
    accent = Color(0xFFE06B5A), accentSoft = Color(0xFF3F2723), onAccent = Color(0xFF1C1917),
    chipBg = Color(0xFF3A332B), chipText = Color(0xFFE0D2BF),
    danger = Color(0xFFFF8A7A), dangerSoft = Color(0xFF44231E),
    green = Color(0xFF6FCF97), greenSoft = Color(0xFF1B3A2B),
    amber = Color(0xFFE8B04B), amberSoft = Color(0xFF3A2E12),
    cardRadius = 16.dp,
)

val DuskLight = PtuPalette(
    styleId = "dusk", dark = false,
    bg = Color(0xFFEDE8FF), surface = Color(0xB8FFFFFF), surfaceAlt = Color(0xFFE9E3FF),
    text = Color(0xFF241C55), textDim = Color(0xFF6A5F9C), line = Color(0xFFDCD3FA),
    accent = Color(0xFF6D5DF6), accentSoft = Color(0xFFE5E0FF), onAccent = Color(0xFFFFFFFF),
    chipBg = Color(0xFFE8E2FF), chipText = Color(0xFF4B3E96),
    danger = Color(0xFFE0486A), dangerSoft = Color(0xFFFFE0E8),
    green = Color(0xFF2E9E8B), greenSoft = Color(0xFFD9F5EF),
    amber = Color(0xFFB4690E), amberSoft = Color(0xFFFEF0D6),
    cardRadius = 26.dp,
)
val DuskDark = PtuPalette(
    styleId = "dusk", dark = true,
    bg = Color(0xFF141230), surface = Color(0xC0262052), surfaceAlt = Color(0xFF2E2860),
    text = Color(0xFFEDEAFF), textDim = Color(0xFFA8A0D8), line = Color(0xFF3A3472),
    accent = Color(0xFFA99BFF), accentSoft = Color(0xFF2E2860), onAccent = Color(0xFF141230),
    chipBg = Color(0xFF2E2860), chipText = Color(0xFFD9D2FF),
    danger = Color(0xFFFF7A9A), dangerSoft = Color(0xFF431F2E),
    green = Color(0xFF4FD1B5), greenSoft = Color(0xFF143A34),
    amber = Color(0xFFFBBF24), amberSoft = Color(0xFF3A2E12),
    cardRadius = 26.dp,
)

val CampusLight = PtuPalette(
    styleId = "campus", dark = false,
    bg = Color(0xFFFDF4F1), surface = Color(0xE6FFFFFF), surfaceAlt = Color(0xFFF7E9E6),
    text = Color(0xFF3A1B1B), textDim = Color(0xFF8A6363), line = Color(0xFFF0DAD6),
    accent = Color(0xFFC0272D), accentSoft = Color(0xFFFBE3E1), onAccent = Color(0xFFFFF8F5),
    chipBg = Color(0xFFF7E7E4), chipText = Color(0xFF7A3A38),
    danger = Color(0xFFC0272D), dangerSoft = Color(0xFFFBE0DE),
    green = Color(0xFF2E8B57), greenSoft = Color(0xFFDDF3E6),
    amber = Color(0xFFB4690E), amberSoft = Color(0xFFFEF0D6),
    cardRadius = 20.dp,
)
val CampusDark = PtuPalette(
    styleId = "campus", dark = true,
    bg = Color(0xFF1E1213), surface = Color(0xCC2C1B1C), surfaceAlt = Color(0xFF3C2526),
    text = Color(0xFFFBE9E7), textDim = Color(0xFFC9A3A1), line = Color(0xFF4A2E2F),
    accent = Color(0xFFFF7A70), accentSoft = Color(0xFF452324), onAccent = Color(0xFF1E1213),
    chipBg = Color(0xFF3C2526), chipText = Color(0xFFF2CFCB),
    danger = Color(0xFFFF7A70), dangerSoft = Color(0xFF4A1F1E),
    green = Color(0xFF4FD1A0), greenSoft = Color(0xFF14382B),
    amber = Color(0xFFFBBF24), amberSoft = Color(0xFF3A2E12),
    cardRadius = 20.dp,
)

fun paletteFor(styleId: String, dark: Boolean): PtuPalette = when (styleId) {
    "sakura" -> if (dark) SakuraDark else SakuraLight
    "ink" -> if (dark) InkDark else InkLight
    "dusk" -> if (dark) DuskDark else DuskLight
    "campus" -> if (dark) CampusDark else CampusLight
    else -> if (dark) SkyDark else SkyLight
}

/** 兼容旧引用：默认皮肤为晴空蓝。 */
val LightPalette = SkyLight
val DarkPalette = SkyDark

val LocalPtu = staticCompositionLocalOf { SkyLight }

object PtuTheme {
    val palette: PtuPalette
        @Composable get() = LocalPtu.current
}

/** Course block colors: index -> (background, foreground) per theme. */
private val CourseLight = listOf(
    Color(0xFFE3ECFF) to Color(0xFF1E3A8A),
    Color(0xFFDDF3E4) to Color(0xFF14532D),
    Color(0xFFFDEFC8) to Color(0xFF78350F),
    Color(0xFFF1E4FF) to Color(0xFF581C87),
    Color(0xFFFDE2E8) to Color(0xFF881337),
    Color(0xFFD9F3F7) to Color(0xFF0E4A5A),
    Color(0xFFE0E7FF) to Color(0xFF312E81),
    Color(0xFFFEE2D5) to Color(0xFF7C2D12),
    Color(0xFFDDF5EF) to Color(0xFF134E4A),
    Color(0xFFF3E8D8) to Color(0xFF5B3A12),
)

private val CourseDark = listOf(
    Color(0xFF1E2A44) to Color(0xFFA9C4FF),
    Color(0xFF1B3227) to Color(0xFF9BE7B4),
    Color(0xFF3A3018) to Color(0xFFF5D480),
    Color(0xFF32214A) to Color(0xFFD9BBFF),
    Color(0xFF3D1E2A) to Color(0xFFF7A8BC),
    Color(0xFF14343C) to Color(0xFF9DDDEA),
    Color(0xFF242A55) to Color(0xFFB9C2FF),
    Color(0xFF40261C) to Color(0xFFF4B594),
    Color(0xFF123B37) to Color(0xFF96E3D3),
    Color(0xFF3A2E1A) to Color(0xFFE8CDA0),
)

@Composable
fun courseColors(index: Int, dark: Boolean = PtuTheme.palette.dark): Pair<Color, Color> {
    val list = if (dark) CourseDark else CourseLight
    return list[((index % list.size) + list.size) % list.size]
}

@Composable
fun PtuTheme(mode: String, styleId: String = "sky", content: @Composable () -> Unit) {
    val dark = when (mode) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val p = paletteFor(styleId, dark)
    val scheme = if (dark) {
        darkColorScheme(
            primary = p.accent, onPrimary = p.onAccent, background = p.bg, surface = p.surface,
            onBackground = p.text, onSurface = p.text, surfaceVariant = p.surfaceAlt, onSurfaceVariant = p.textDim,
            outline = p.line, error = p.danger,
        )
    } else {
        lightColorScheme(
            primary = p.accent, onPrimary = p.onAccent, background = p.bg, surface = p.surface,
            onBackground = p.text, onSurface = p.text, surfaceVariant = p.surfaceAlt, onSurfaceVariant = p.textDim,
            outline = p.line, error = p.danger,
        )
    }
    val typography = Typography(
        headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        headlineSmall = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
        titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
        titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = TextStyle(fontSize = 15.sp),
        bodyMedium = TextStyle(fontSize = 13.sp),
        bodySmall = TextStyle(fontSize = 12.sp),
        labelSmall = TextStyle(fontSize = 11.sp),
    )
    CompositionLocalProvider(LocalPtu provides p) {
        val view = androidx.compose.ui.platform.LocalView.current
        if (!view.isInEditMode) {
            androidx.compose.runtime.SideEffect {
                val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
                val controller = androidx.core.view.WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
        }
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}
