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

data class PtuPalette(
    val styleId: String, val dark: Boolean, val bg: Color, val surface: Color,
    val surfaceAlt: Color, val text: Color, val textDim: Color, val line: Color,
    val accent: Color, val accentSoft: Color, val onAccent: Color, val chipBg: Color,
    val chipText: Color, val danger: Color, val dangerSoft: Color, val green: Color,
    val greenSoft: Color, val amber: Color, val amberSoft: Color,
    val cardRadius: Dp, val glass: Boolean,
    val accentEnd: Color = accent,
)

data class UiStyle(val id: String, val name: String, val tagline: String, val swatch: List<Color>)

/** 两套新版设计：晴空蓝（蓝白玻璃拟态）与学院红（红白撞色）。沿用旧 ID，已有设置不失效。 */
val UI_STYLES = listOf(
    UiStyle("sky", "晴空蓝", "蓝白玻璃拟态 · 清透柔和",
        listOf(Color(0xFFDCE9FF), Color(0xFF3E7BFA), Color(0xFF7FB0FF))),
    UiStyle("campus", "学院红", "红白撞色 · 明快利落",
        listOf(Color(0xFFFFE9E8), Color(0xFFD33A45), Color(0xFFF27A86))),
)

/** 旧主题自动并入两套新设计。 */
fun normalizedStyleId(id: String): String = when (id) {
    "campus", "sakura", "ink", "dusk" -> "campus"
    else -> "sky"
}

fun uiStyleOf(id: String): UiStyle = UI_STYLES.first { it.id == normalizedStyleId(id) }

val SkyLight = PtuPalette(
    styleId = "sky", dark = false,
    bg = Color(0xFFDDE8FF), surface = Color(0x94FFFFFF), surfaceAlt = Color(0x5CFFFFFF),
    text = Color(0xFF17264B), textDim = Color(0xFF66769C), line = Color(0xFFCFDCF6),
    accent = Color(0xFF3E7BFA), accentSoft = Color(0xFFDCE8FF), onAccent = Color.White,
    chipBg = Color(0x80FFFFFF), chipText = Color(0xFF3A4C7A),
    danger = Color(0xFFE5484D), dangerSoft = Color(0xFFFFE1E4),
    green = Color(0xFF1E9E76), greenSoft = Color(0xFFD9F5EA),
    amber = Color(0xFFF08A2E), amberSoft = Color(0xFFFFEBD6),
    cardRadius = 26.dp, glass = true, accentEnd = Color(0xFF7FB0FF),
)

val SkyDark = PtuPalette(
    styleId = "sky", dark = true,
    bg = Color(0xFF0A1124), surface = Color(0xB81A2440), surfaceAlt = Color(0x9924304F),
    text = Color(0xFFEEF3FF), textDim = Color(0xFF9FB0D0), line = Color(0xFF33405F),
    accent = Color(0xFF6FA5FF), accentSoft = Color(0xFF1E2D52), onAccent = Color.White,
    chipBg = Color(0xFF1E2A48), chipText = Color(0xFFC6D4F2),
    danger = Color(0xFFFF7A80), dangerSoft = Color(0xFF3A1E22),
    green = Color(0xFF4FD1A5), greenSoft = Color(0xFF173A31),
    amber = Color(0xFFF5B25C), amberSoft = Color(0xFF3B2A16),
    cardRadius = 26.dp, glass = true, accentEnd = Color(0xFFA78BFA),
)

val CampusLight = PtuPalette(
    styleId = "campus", dark = false,
    bg = Color(0xFFFFF4F2), surface = Color(0xD1FFFFFF), surfaceAlt = Color(0xFFFFF0EE),
    text = Color(0xFF2A1A1C), textDim = Color(0xFF8C7376), line = Color(0xFFF2DAD7),
    accent = Color(0xFFD33A45), accentSoft = Color(0xFFFDE4E4), onAccent = Color.White,
    chipBg = Color(0xFFFBEAE8), chipText = Color(0xFF7D3F44),
    danger = Color(0xFFC0272D), dangerSoft = Color(0xFFFCE1E1),
    green = Color(0xFF1E9E76), greenSoft = Color(0xFFD9F5EA),
    amber = Color(0xFFE08A2E), amberSoft = Color(0xFFFFEBD6),
    cardRadius = 26.dp, glass = true, accentEnd = Color(0xFFF27A86),
)

val CampusDark = PtuPalette(
    styleId = "campus", dark = true,
    bg = Color(0xFF1A0F11), surface = Color(0xC72A1B1E), surfaceAlt = Color(0xFF352226),
    text = Color(0xFFFFF1EE), textDim = Color(0xFFC9A9A8), line = Color(0xFF4A2F33),
    accent = Color(0xFFE0505C), accentSoft = Color(0xFF4A2228), onAccent = Color.White,
    chipBg = Color(0xFF352226), chipText = Color(0xFFF2D6D3),
    danger = Color(0xFFFF8A80), dangerSoft = Color(0xFF3E1F22),
    green = Color(0xFF5FD3A8), greenSoft = Color(0xFF173A31),
    amber = Color(0xFFF2B25C), amberSoft = Color(0xFF3B2A16),
    cardRadius = 26.dp, glass = true, accentEnd = Color(0xFFFF8F8F),
)

fun paletteFor(styleId: String, dark: Boolean): PtuPalette = when (normalizedStyleId(styleId)) {
    "campus" -> if (dark) CampusDark else CampusLight
    else -> if (dark) SkyDark else SkyLight
}

val LightPalette = SkyLight
val DarkPalette = SkyDark
val LocalPtu = staticCompositionLocalOf { SkyLight }

object PtuTheme {
    val palette: PtuPalette
        @Composable get() = LocalPtu.current
}

private val SkyCourseLight = listOf(
    Color(0xFFD6E4FF) to Color(0xFF1D3F8F), Color(0xFFE4DBFF) to Color(0xFF46318F),
    Color(0xFFD3F1F4) to Color(0xFF12586A), Color(0xFFFFE0EA) to Color(0xFF8F2C52),
)
private val SkyCourseDark = listOf(
    Color(0xFF1E2D52) to Color(0xFFBFD4FF), Color(0xFF2E2550) to Color(0xFFD9CCFF),
    Color(0xFF163A44) to Color(0xFFB5E8F0), Color(0xFF42202E) to Color(0xFFFFC6D8),
)
private val CampusCourseLight = listOf(
    Color(0xFFFDE0E0) to Color(0xFF8F1F28), Color(0xFFFFE4D6) to Color(0xFF8A4416),
    Color(0xFFF3DDF2) to Color(0xFF7A2E72), Color(0xFFE5E9F8) to Color(0xFF35477E),
)
private val CampusCourseDark = listOf(
    Color(0xFF4A2228) to Color(0xFFFFC4C8), Color(0xFF3E2A1C) to Color(0xFFFFD2AE),
    Color(0xFF3A2440) to Color(0xFFEBC6EE), Color(0xFF232B45) to Color(0xFFC7D3F5),
)

@Composable
fun courseColors(index: Int, dark: Boolean = PtuTheme.palette.dark): Pair<Color, Color> {
    val p = PtuTheme.palette
    val list = when {
        p.styleId == "campus" && dark -> CampusCourseDark
        p.styleId == "campus" -> CampusCourseLight
        dark -> SkyCourseDark
        else -> SkyCourseLight
    }
    return list[Math.floorMod(index, list.size)]
}

@Composable
fun PtuTheme(mode: String, styleId: String = "sky", content: @Composable () -> Unit) {
    val dark = when (mode) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
    val p = paletteFor(styleId, dark)
    val scheme = if (dark) darkColorScheme(
        primary = p.accent, onPrimary = p.onAccent, background = p.bg, surface = p.surface,
        onBackground = p.text, onSurface = p.text, surfaceVariant = p.surfaceAlt,
        onSurfaceVariant = p.textDim, outline = p.line, error = p.danger,
    ) else lightColorScheme(
        primary = p.accent, onPrimary = p.onAccent, background = p.bg, surface = p.surface,
        onBackground = p.text, onSurface = p.text, surfaceVariant = p.surfaceAlt,
        onSurfaceVariant = p.textDim, outline = p.line, error = p.danger,
    )
    val typography = Typography(
        headlineMedium = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        headlineSmall = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
        titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
        titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
        labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    )
    CompositionLocalProvider(LocalPtu provides p) {
        val view = androidx.compose.ui.platform.LocalView.current
        if (!view.isInEditMode) androidx.compose.runtime.SideEffect {
            val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            val controller = androidx.core.view.WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}
