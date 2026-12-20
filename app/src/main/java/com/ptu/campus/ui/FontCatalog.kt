package com.ptu.campus.ui

import android.content.Context
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.ptu.campus.data.FontStyle
import com.ptu.campus.data.UserFont
import com.ptu.campus.data.UserFonts
import java.io.File

/**
 * 字体目录。v1.7.0 起**不再随包内置任何字体文件**：
 *  - 系统族：默认（跟随系统，接近 iOS 观感，0 体积）/ 黑体 / 宋体 / 等宽；
 *  - 用户字体：由用户通过系统文件选择器导入，存进 App 私有目录，id 形如 `user:<id>`。
 *
 * 旧版随包字体的 id（xiaowei/kuaile/… ）统一由 [FontStyle.normalize] 回退到 default，
 * 因此升级后不会崩溃、不会白屏，也不会清掉用户的其他设置。
 */
data class FontOption(
    val id: String,
    val label: String,
    val description: String,
    val category: String,
) {
    companion object {
        const val CATEGORY_SYSTEM = "系统字体"
        const val CATEGORY_USER = "我导入的字体"
    }
}

object FontCatalog {
    const val DEFAULT = FontStyle.DEFAULT

    /** 不占包体的系统字体族（安全回退永远存在）。 */
    val options: List<FontOption> = listOf(
        FontOption(DEFAULT, "默认（iOS 风格）", "跟随手机系统字体，接近 iOS 的清秀排版，0 体积", FontOption.CATEGORY_SYSTEM),
        FontOption("sans", "黑体", "系统无衬线字体，清晰利落", FontOption.CATEGORY_SYSTEM),
        FontOption("serif", "宋体", "系统衬线字体，适合长时间阅读", FontOption.CATEGORY_SYSTEM),
        FontOption("mono", "等宽", "系统等宽字体，数字与代码更整齐", FontOption.CATEGORY_SYSTEM),
    )

    fun displayName(id: String, fonts: List<UserFont> = emptyList()): String {
        val n = normalize(id, fonts)
        options.firstOrNull { it.id == n }?.let { return it.label }
        return fonts.firstOrNull { it.styleId == n }?.label
            ?: options.first().label
    }

    /** 未知 id / 旧的内置字体 id → 默认字体；用户字体已删除时同样回退。 */
    fun normalize(id: String, fonts: List<UserFont> = emptyList()): String = FontStyle.normalize(id, fonts)

    /** 解析字体族。系统族直接映射；用户字体优先走 Compose 的文件字体，失败再退回 Typeface。 */
    fun familyFor(id: String, fonts: List<UserFont> = emptyList(), ctx: Context? = null): FontFamily {
        return when (val n = normalize(id, fonts)) {
            "sans" -> FontFamily.SansSerif
            "serif" -> FontFamily.Serif
            "mono" -> FontFamily.Monospace
            DEFAULT -> FontFamily.Default
            else -> {
                val font = fonts.firstOrNull { it.styleId == n } ?: return FontFamily.Default
                if (ctx == null) FontFamily.Default else userFamily(ctx, font)
            }
        }
    }

    /** 单个用户字体的字体族，带进程内缓存（按 文件名+大小 做键，重新导入会自然失效）。 */
    fun userFamily(ctx: Context, font: UserFont): FontFamily {
        val file = UserFonts.fileFor(ctx, font) ?: return FontFamily.Default
        if (!file.isFile) return FontFamily.Default
        val key = font.fileName + ":" + file.length()
        familyCache[key]?.let { return it }
        val family = loadFamily(file)
        if (family !== FontFamily.Default) familyCache[key] = family
        return family
    }

    /** 预览用：直接给一个文件生成字体族（不要求已入库）。 */
    fun familyForFile(file: File): FontFamily =
        if (file.isFile) loadFamily(file) else FontFamily.Default

    private fun loadFamily(file: File): FontFamily {
        // 单一字重：Compose 会为缺失字重做合成（粗体/斜体），缺字时由系统 fallback 链补齐，
        // 因此不会出现大面积方框或文字消失。
        runCatching { FontFamily(Font(file, FontWeight.Normal)) }.getOrNull()?.let { return it }
        return runCatching { FontFamily(android.graphics.Typeface.createFromFile(file)) }
            .getOrDefault(FontFamily.Default)
    }

    private val familyCache = HashMap<String, FontFamily>()

    /** 旧版随包字体 id（只用于文案/迁移测试，没有对应资源）。 */
    val legacyBundledIds: Set<String> get() = FontStyle.LEGACY_BUNDLED
}
