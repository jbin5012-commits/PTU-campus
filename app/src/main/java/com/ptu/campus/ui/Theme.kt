package com.ptu.campus.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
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

/** 四套主题共享的设计令牌。页面只消费令牌，不在组件里另造一套间距、圆角或动效。 */
data class PtuSpacing(
    val xxs: Dp = 2.dp, val xs: Dp = 4.dp, val sm: Dp = 8.dp,
    val md: Dp = 12.dp, val lg: Dp = 16.dp, val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp, val page: Dp = 20.dp, val touch: Dp = 48.dp,
)

data class PtuRadii(val small: Dp, val medium: Dp, val card: Dp, val sheet: Dp)

data class PtuTypeScale(
    val eyebrow: androidx.compose.ui.unit.TextUnit = 11.sp,
    val display: androidx.compose.ui.unit.TextUnit = 38.sp,
    val title: androidx.compose.ui.unit.TextUnit = 24.sp,
    val section: androidx.compose.ui.unit.TextUnit = 18.sp,
    val body: androidx.compose.ui.unit.TextUnit = 15.sp,
    val caption: androidx.compose.ui.unit.TextUnit = 12.sp,
)

data class PtuMotion(val fastMs: Int = 140, val normalMs: Int = 220, val slowMs: Int = 320)

data class PtuTokens(
    val spacing: PtuSpacing = PtuSpacing(),
    val radii: PtuRadii,
    val type: PtuTypeScale = PtuTypeScale(),
    val motion: PtuMotion = PtuMotion(),
)

fun tokensFor(styleId: String): PtuTokens {
    val radii = when (normalizedStyleId(styleId)) {
        "campus" -> PtuRadii(8.dp, 12.dp, 18.dp, 24.dp)
        "mochi" -> PtuRadii(12.dp, 18.dp, 26.dp, 30.dp)
        "crane" -> PtuRadii(4.dp, 8.dp, 12.dp, 18.dp)
        else -> PtuRadii(10.dp, 16.dp, 24.dp, 28.dp)
    }
    return PtuTokens(radii = radii)
}

/** 四套设计：晴空蓝（蓝白玻璃拟态）、学院红（红白撞色）、奶油手账（暖调纸感）、朱砂丹青（国风宣纸）。沿用旧 ID，已有设置不失效。 */
val UI_STYLES = listOf(
    UiStyle("sky", "晴空蓝", "蓝白玻璃拟态 · 清透柔和",
        listOf(Color(0xFFDCE9FF), Color(0xFF3E7BFA), Color(0xFF7FB0FF))),
    UiStyle("campus", "学院红", "红白撞色 · 明快利落",
        listOf(Color(0xFFFFE9E8), Color(0xFFD33A45), Color(0xFFF27A86))),
    UiStyle("mochi", "奶油手账", "暖调奶油纸感 · 手账萌宠",
        listOf(Color(0xFFFFF3E0), Color(0xFF5F8D63), Color(0xFF9CC49A))),
    UiStyle("crane", "朱砂丹青", "宣纸朱砂 · 水墨仙鹤",
        listOf(Color(0xFFF8F0E6), Color(0xFFB3261E), Color(0xFF4F7D68))),
)

/** 旧主题自动并入两套新版设计；奶油手账 / 朱砂丹青各自独立，不并入旧主题。 */
fun normalizedStyleId(id: String): String = when (id) {
    "campus", "sakura", "ink", "dusk" -> "campus"
    "mochi" -> "mochi"
    "crane" -> "crane"
    else -> "sky"
}

fun uiStyleOf(id: String): UiStyle = UI_STYLES.first { it.id == normalizedStyleId(id) }

val SkyLight = PtuPalette(
    styleId = "sky", dark = false,
    bg = Color(0xFFF3F7FD), surface = Color(0xF2FFFFFF), surfaceAlt = Color(0xFFEAF1FA),
    text = Color(0xFF14213D), textDim = Color(0xFF53627D), line = Color(0xFFD4DFEE),
    accent = Color(0xFF2563EB), accentSoft = Color(0xFFE1EBFF), onAccent = Color.White,
    chipBg = Color(0xFFE8EEF8), chipText = Color(0xFF33466C),
    danger = Color(0xFFC7333D), dangerSoft = Color(0xFFFCE5E7),
    green = Color(0xFF0F766E), greenSoft = Color(0xFFDDF2EC),
    amber = Color(0xFF9A5B08), amberSoft = Color(0xFFFFECD2),
    cardRadius = 24.dp, glass = true, accentEnd = Color(0xFF2563EB),
)

val SkyDark = PtuPalette(
    styleId = "sky", dark = true,
    bg = Color(0xFF101827), surface = Color(0xF2172435), surfaceAlt = Color(0xFF223047),
    text = Color(0xFFF3F7FF), textDim = Color(0xFFAAB8CF), line = Color(0xFF34445D),
    accent = Color(0xFF8AB4FF), accentSoft = Color(0xFF203656), onAccent = Color(0xFF102347),
    chipBg = Color(0xFF223047), chipText = Color(0xFFD3E0F4),
    danger = Color(0xFFFF7A80), dangerSoft = Color(0xFF3A1E22),
    green = Color(0xFF4FD1A5), greenSoft = Color(0xFF173A31),
    amber = Color(0xFFF5B25C), amberSoft = Color(0xFF3B2A16),
    cardRadius = 24.dp, glass = true, accentEnd = Color(0xFF8AB4FF),
)

val CampusLight = PtuPalette(
    styleId = "campus", dark = false,
    bg = Color(0xFFFFF8F6), surface = Color(0xFFFFFFFF), surfaceAlt = Color(0xFFFCEBE8),
    text = Color(0xFF2B1719), textDim = Color(0xFF72575A), line = Color(0xFFEDD5D2),
    accent = Color(0xFFB42332), accentSoft = Color(0xFFF9DEDF), onAccent = Color.White,
    chipBg = Color(0xFFF8E7E4), chipText = Color(0xFF71383D),
    danger = Color(0xFFC0272D), dangerSoft = Color(0xFFFCE1E1),
    green = Color(0xFF1E9E76), greenSoft = Color(0xFFD9F5EA),
    amber = Color(0xFFE08A2E), amberSoft = Color(0xFFFFEBD6),
    cardRadius = 18.dp, glass = false, accentEnd = Color(0xFFB42332),
)

val CampusDark = PtuPalette(
    styleId = "campus", dark = true,
    bg = Color(0xFF1C1214), surface = Color(0xFF2A1B1E), surfaceAlt = Color(0xFF3A2529),
    text = Color(0xFFFFF4F2), textDim = Color(0xFFCBAEAE), line = Color(0xFF51353A),
    accent = Color(0xFFF07882), accentSoft = Color(0xFF4A2228), onAccent = Color(0xFF351014),
    chipBg = Color(0xFF352226), chipText = Color(0xFFF2D6D3),
    danger = Color(0xFFFF8A80), dangerSoft = Color(0xFF3E1F22),
    green = Color(0xFF5FD3A8), greenSoft = Color(0xFF173A31),
    amber = Color(0xFFF2B25C), amberSoft = Color(0xFF3B2A16),
    cardRadius = 18.dp, glass = false, accentEnd = Color(0xFFF07882),
)

/** 奶油手账：暖奶油纸底 + 鼠尾草绿主色 + 焦糖点缀。不透明纸卡、大圆角、无玻璃高光。 */
val MochiLight = PtuPalette(
    styleId = "mochi", dark = false,
    bg = Color(0xFFFBF4E8), surface = Color(0xFFFFFDF8), surfaceAlt = Color(0xFFF3E8D7),
    text = Color(0xFF3F3127), textDim = Color(0xFF746451), line = Color(0xFFE3D5BF),
    accent = Color(0xFF4F754F), accentSoft = Color(0xFFE0ECD9), onAccent = Color.White,
    chipBg = Color(0xFFF3E7D2), chipText = Color(0xFF6B5540),
    danger = Color(0xFFD0584F), dangerSoft = Color(0xFFFBE2DC),
    green = Color(0xFF4E9A6E), greenSoft = Color(0xFFD9F0E1),
    amber = Color(0xFFD98E4F), amberSoft = Color(0xFFFBE8D2),
    cardRadius = 26.dp, glass = false, accentEnd = Color(0xFF4F754F),
)

val MochiDark = PtuPalette(
    styleId = "mochi", dark = true,
    bg = Color(0xFF211915), surface = Color(0xFF2F241D), surfaceAlt = Color(0xFF3B2E25),
    text = Color(0xFFF8ECDC), textDim = Color(0xFFC4AF96), line = Color(0xFF524033),
    accent = Color(0xFFA9C99B), accentSoft = Color(0xFF34443A), onAccent = Color(0xFF1D291B),
    chipBg = Color(0xFF3B2E25), chipText = Color(0xFFE9D7C0),
    danger = Color(0xFFFF9387), dangerSoft = Color(0xFF46241F),
    green = Color(0xFF7FD0A0), greenSoft = Color(0xFF1D3A2C),
    amber = Color(0xFFF0B271), amberSoft = Color(0xFF43301C),
    cardRadius = 26.dp, glass = false, accentEnd = Color(0xFFA9C99B),
)

/** 朱砂丹青：宣纸米白底 + 朱砂红主色 + 竹青 / 赭金点缀。纸卡直角小圆角、细线描边。 */
val CraneLight = PtuPalette(
    styleId = "crane", dark = false,
    bg = Color(0xFFF7F1E7), surface = Color(0xFFFFFDF8), surfaceAlt = Color(0xFFF1E5D7),
    text = Color(0xFF2B211D), textDim = Color(0xFF715D53), line = Color(0xFFDECDBC),
    accent = Color(0xFF9F2D25), accentSoft = Color(0xFFF5DED6), onAccent = Color(0xFFFFF8F0),
    chipBg = Color(0xFFF3E5D8), chipText = Color(0xFF6E4A44),
    danger = Color(0xFFB3261E), dangerSoft = Color(0xFFF9E0DB),
    green = Color(0xFF4F7D68), greenSoft = Color(0xFFDCEBE2),
    amber = Color(0xFFC1964B), amberSoft = Color(0xFFF6EAD0),
    cardRadius = 12.dp, glass = false, accentEnd = Color(0xFF9F2D25),
)

val CraneDark = PtuPalette(
    styleId = "crane", dark = true,
    bg = Color(0xFF17100F), surface = Color(0xFF241917), surfaceAlt = Color(0xFF31221E),
    text = Color(0xFFF6EBE1), textDim = Color(0xFFC3ABA0), line = Color(0xFF4A332D),
    accent = Color(0xFFDF7B6A), accentSoft = Color(0xFF43231F), onAccent = Color(0xFF2A100C),
    chipBg = Color(0xFF31221E), chipText = Color(0xFFEBD8CB),
    danger = Color(0xFFFF8E80), dangerSoft = Color(0xFF45211E),
    green = Color(0xFF86C3A2), greenSoft = Color(0xFF1D3A2E),
    amber = Color(0xFFE6BE7C), amberSoft = Color(0xFF3E2F18),
    cardRadius = 12.dp, glass = false, accentEnd = Color(0xFFDF7B6A),
)

fun paletteFor(styleId: String, dark: Boolean): PtuPalette = when (normalizedStyleId(styleId)) {
    "campus" -> if (dark) CampusDark else CampusLight
    "mochi" -> if (dark) MochiDark else MochiLight
    "crane" -> if (dark) CraneDark else CraneLight
    else -> if (dark) SkyDark else SkyLight
}

/** 两套纸感新主题的判定（旧主题一律返回 false，旧外观分支保持原样）。 */
val PtuPalette.isMochi: Boolean get() = styleId == "mochi"
val PtuPalette.isCrane: Boolean get() = styleId == "crane"
val PtuPalette.isPaperTheme: Boolean get() = isMochi || isCrane

val LightPalette = SkyLight
val DarkPalette = SkyDark
val LocalPtu = staticCompositionLocalOf { SkyLight }
val LocalPtuTokens = staticCompositionLocalOf { tokensFor("sky") }

object PtuTheme {
    val palette: PtuPalette
        @Composable get() = LocalPtu.current
    val tokens: PtuTokens
        @Composable get() = LocalPtuTokens.current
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
private val MochiCourseLight = listOf(
    Color(0xFFE3EFD9) to Color(0xFF3F6B47), Color(0xFFFBE6D4) to Color(0xFF9A5626),
    Color(0xFFFDE7E1) to Color(0xFFA34E3D), Color(0xFFECE6F5) to Color(0xFF5A4A8A),
)
private val MochiCourseDark = listOf(
    Color(0xFF33473A) to Color(0xFFC3E3C4), Color(0xFF4A3524) to Color(0xFFF5C79A),
    Color(0xFF4A2F29) to Color(0xFFF6B6A6), Color(0xFF363152) to Color(0xFFCDC2F0),
)
private val CraneCourseLight = listOf(
    Color(0xFFFBE3DE) to Color(0xFF9E221B), Color(0xFFE7EFE8) to Color(0xFF35614C),
    Color(0xFFF6ECD6) to Color(0xFF816021), Color(0xFFEEE8E3) to Color(0xFF4D3B37),
)
private val CraneCourseDark = listOf(
    Color(0xFF4A2320) to Color(0xFFFFC0B3), Color(0xFF203A2E) to Color(0xFFB7DCC7),
    Color(0xFF44351C) to Color(0xFFF0D49A), Color(0xFF302421) to Color(0xFFD8C6BC),
)

@Composable
fun courseColors(index: Int, dark: Boolean = PtuTheme.palette.dark): Pair<Color, Color> {
    val p = PtuTheme.palette
    val list = when {
        p.styleId == "campus" && dark -> CampusCourseDark
        p.styleId == "campus" -> CampusCourseLight
        p.styleId == "mochi" && dark -> MochiCourseDark
        p.styleId == "mochi" -> MochiCourseLight
        p.styleId == "crane" && dark -> CraneCourseDark
        p.styleId == "crane" -> CraneCourseLight
        dark -> SkyCourseDark
        else -> SkyCourseLight
    }
    return list[Math.floorMod(index, list.size)]
}

@Composable
fun PtuTheme(mode: String, styleId: String = "sky", content: @Composable () -> Unit) {
    val dark = when (mode) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
    val p = paletteFor(styleId, dark)
    val tokens = remember(p.styleId) { tokensFor(p.styleId) }
    // v1.4：配色与字体只在主题 / 明暗真正变化时各构建一次，重组不再重复分配整套 Typography、ColorScheme。
    val scheme = remember(dark, p) {
        if (dark) darkColorScheme(
            primary = p.accent, onPrimary = p.onAccent, background = p.bg, surface = p.surface,
            onBackground = p.text, onSurface = p.text, surfaceVariant = p.surfaceAlt,
            onSurfaceVariant = p.textDim, outline = p.line, error = p.danger,
        ) else lightColorScheme(
            primary = p.accent, onPrimary = p.onAccent, background = p.bg, surface = p.surface,
            onBackground = p.text, onSurface = p.text, surfaceVariant = p.surfaceAlt,
            onSurfaceVariant = p.textDim, outline = p.line, error = p.danger,
        )
    }
    val typography = remember(p.styleId) {
        val titleTracking = when (p.styleId) {
            "crane" -> 1.sp
            "mochi" -> 0.2.sp
            else -> (-0.3).sp
        }
        Typography(
            displaySmall = TextStyle(fontSize = tokens.type.display, lineHeight = 46.sp, fontWeight = FontWeight.Bold, letterSpacing = titleTracking),
            headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, letterSpacing = titleTracking),
            headlineSmall = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
            titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
            titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
            bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
            bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
            bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
            labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
        )
    }
    CompositionLocalProvider(LocalPtu provides p, LocalPtuTokens provides tokens) {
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
