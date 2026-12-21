package com.ptu.campus.ui.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.PtuTheme

/**
 * V2 界面令牌：固定色板（不随皮肤 / 壁纸取色），浅色背景 #F2F2F7，深色背景纯黑。
 * 只用于 V2 五个主页面与悬浮底栏；其余二级页面继续沿用 PtuTheme。
 */
data class V2Palette(
    val dark: Boolean,
    val bg: Color,
    val card: Color,
    val text: Color,
    val secondary: Color,
    val tertiary: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val hairline: Color,
    /** 搜索框 / 分段控件轨道这类“内嵌”底色。 */
    val fill: Color,
    val orange: Color,
    val blue: Color,
    val green: Color,
    val pink: Color,
    val teal: Color,
    val purple: Color,
    val indigo: Color,
    val red: Color,
)

/**
 * 浅色能不能靠「白卡片 + 浅灰底」立起来，取决于底色的深度：
 * 参考稿的 #F2F2F7 上白卡是浮起来的；晴空蓝 #F3F7FD 这类极浅底上白卡几乎看不见。
 * 所以底色更浅的皮肤改用 #FFFFFF 实色卡 + 投影，卡片边界由阴影而不是色差给出。
 */
enum class V2PaletteTarget { DEEP_GRAY, LIGHT_WHITE }

val LocalV2PaletteTarget = staticCompositionLocalOf { V2PaletteTarget.DEEP_GRAY }

/** 只包一小块子树换 V2 浅色调色板的取卡策略，不动全局皮肤。 */
@Composable
fun V2PaletteHost(target: V2PaletteTarget, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalV2PaletteTarget provides target, content = content)
}

val V2Light = V2Palette(
    dark = false,
    bg = Color(0xFFF2F2F7),
    card = Color(0xFFFFFFFF),
    text = Color(0xFF080809),
    secondary = Color(0xFF64646B),
    tertiary = Color(0xFF9A9AA1),
    accent = Color(0xFF006DF2),
    accentSoft = Color(0xFFD6E7FF),
    onAccent = Color(0xFFFFFFFF),
    hairline = Color(0xFFE4E4E9),
    fill = Color(0xFFE7E7EC),
    orange = Color(0xFFF59A0B),
    blue = Color(0xFF1677FF),
    green = Color(0xFF2FB45A),
    pink = Color(0xFFE33B8E),
    teal = Color(0xFF18A5C4),
    purple = Color(0xFF8A4BE8),
    indigo = Color(0xFF4C5BE8),
    red = Color(0xFFFF4B3E),
)

val V2Dark = V2Palette(
    dark = true,
    bg = Color(0xFF000000),
    card = Color(0xFF1C1C1E),
    text = Color(0xFFFDFDFF),
    secondary = Color(0xFFA2A2A9),
    tertiary = Color(0xFF6E6E75),
    accent = Color(0xFF409FFF),
    accentSoft = Color(0xFF0E2E4E),
    onAccent = Color(0xFFFFFFFF),
    hairline = Color(0xFF2C2C2E),
    fill = Color(0xFF242426),
    orange = Color(0xFFFFA21F),
    blue = Color(0xFF3D9BFF),
    green = Color(0xFF3DD268),
    pink = Color(0xFFFF4FA3),
    teal = Color(0xFF32C4E3),
    purple = Color(0xFFB06CF5),
    indigo = Color(0xFF6D7CFF),
    red = Color(0xFFFF5B4F),
)

/** 白卡变体：底色更浅的皮肤用纯白实色卡，卡片靠投影分层。 */
val V2LightWhite = V2Light.copy(card = Color.White)

@Composable
fun v2Palette(): V2Palette = when {
    PtuTheme.palette.dark -> V2Dark
    LocalV2PaletteTarget.current == V2PaletteTarget.LIGHT_WHITE -> V2LightWhite
    else -> V2Light
}

/** 字号与间距：全部用 sp / dp，随系统字号与屏幕宽度缩放。 */
object V2Metrics {
    val hMargin: Dp = 18.dp
    val cardRadius: Dp = 22.dp
    val cardPadding: Dp = 16.dp
    val sectionGap: Dp = 22.dp
    val itemGap: Dp = 10.dp
    val touch: Dp = 48.dp
    val tabBarHeight: Dp = 66.dp
    val tabBarMargin: Dp = 20.dp
    val tabBarBottom: Dp = 8.dp
    /**
     * 滚动内容底部需要额外留出的底栏高度。
     * 底栏自身 66dp + 下边距 8dp + 与内容的间隙 16dp = 90dp，再留 22dp 余量，
     * 保证最后一张卡片完整露出（参考稿里最后一屏干净地停在底栏上方）。
     */
    val contentClearance: Dp = 112.dp
    val displaySp = 32.sp
    val sectionSp = 20.sp
    val bodySp = 16.sp
    val subSp = 14.sp
    val captionSp = 13.sp
    val microSp = 11.sp
}

/** 课程色板：同一门课按 colorIndex 稳定取色。 */
val V2CourseBases: List<Color> = listOf(
    Color(0xFF2E9E6B),
    Color(0xFF3B82F6),
    Color(0xFF7C5CE0),
    Color(0xFFE0576F),
    Color(0xFFD9912B),
    Color(0xFF1FA0BE),
    Color(0xFFB4653F),
    Color(0xFF5B6BD6),
)

fun v2CourseBase(index: Int): Color {
    val n = V2CourseBases.size
    return V2CourseBases[((index % n) + n) % n]
}

/**
 * 按课名取色：同一门课永远同色，不同课在 8 色板里分散。
 * colorIndex 由同步端用 `name.hashCode() % 10` 生成，10 与色板长度 8 不对齐时
 * 会让整周课表退化成同一个绿色，所以网格里改用这个函数。
 */
fun v2CourseBaseFor(name: String): Color {
    var h = 0
    for (ch in name) h = h * 31 + ch.code
    return v2CourseBase(h)
}

/** 线性混色：Compose 在部分版本里没有 Color.lerp 扩展，这里自己算，避免版本差异。 */
private fun mix(a: Color, b: Color, t: Float): Color {
    val u = t.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * u,
        green = a.green + (b.green - a.green) * u,
        blue = a.blue + (b.blue - a.blue) * u,
        alpha = a.alpha + (b.alpha - a.alpha) * u,
    )
}

/** 课程块底色：浅色是极淡的同色底，深色是压暗的同色底；左色条与文字用 [v2CourseInk]。 */
fun v2CourseFill(base: Color, dark: Boolean): Color =
    if (dark) mix(Color(0xFF121214), base, 0.26f) else mix(Color.White, base, 0.12f)

fun v2CourseInk(base: Color, dark: Boolean): Color =
    if (dark) mix(base, Color.White, 0.38f) else mix(base, Color.Black, 0.28f)

/** 实色卡片：V2 主要内容卡片全部不透明。 */
@Composable
fun V2Card(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(V2Metrics.cardPadding),
    color: Color = v2Palette().card,
    shape: Shape = RoundedCornerShape(V2Metrics.cardRadius),
    /** 参考稿的白卡没有描边，靠极轻的投影与底色分层；深色下不投影，保持纯黑氛围。 */
    elevated: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = v2Palette()
    val lift = if (elevated && !p.dark) {
        Modifier.shadow(
            elevation = 8.dp,
            shape = shape,
            clip = false,
            ambientColor = Color.Black.copy(alpha = 0.06f),
            spotColor = Color.Black.copy(alpha = 0.05f),
        )
    } else {
        Modifier
    }
    val base = modifier
        .then(lift)
        .fillMaxWidth()
        .clip(shape)
        .background(color)
    Column(
        modifier = (if (onClick != null) base.clickable(onClick = onClick) else base).padding(padding),
        content = content,
    )
}

/**
 * 液态玻璃：半透明底 + 细亮边 + 顶部内高光 + 柔阴影。
 * 不读回屏幕内容、不做逐帧模糊；靠提高底色不透明度保证文字可读。
 */
fun Modifier.v2Glass(p: V2Palette, shape: Shape, strong: Boolean = false): Modifier {
    val fill = if (p.dark) {
        Color(0xFF2A2A2D).copy(alpha = if (strong) 0.88f else 0.74f)
    } else {
        Color.White.copy(alpha = if (strong) 0.88f else 0.72f)
    }
    val rim = Brush.linearGradient(
        listOf(
            Color.White.copy(alpha = if (p.dark) 0.34f else 0.95f),
            Color.White.copy(alpha = if (p.dark) 0.05f else 0.30f),
            Color.White.copy(alpha = if (p.dark) 0.16f else 0.60f),
        ),
    )
    val sheen = Brush.verticalGradient(
        0f to Color.White.copy(alpha = if (p.dark) 0.10f else 0.34f),
        0.55f to Color.Transparent,
        1f to Color.Transparent,
    )
    return this
        .shadow(
            elevation = 16.dp,
            shape = shape,
            clip = false,
            ambientColor = Color.Black.copy(alpha = if (p.dark) 0.55f else 0.16f),
            spotColor = Color.Black.copy(alpha = if (p.dark) 0.55f else 0.18f),
        )
        .clip(shape)
        .background(fill)
        .drawBehind { drawRect(brush = sheen) }
        .border(1.dp, rim, shape)
}
