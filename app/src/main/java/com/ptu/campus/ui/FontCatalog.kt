package com.ptu.campus.ui

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.ptu.campus.R

/**
 * 内置字体目录。除系统默认 / 黑体 / 宋体 / 等宽这些系统族外，
 * 其余 6 款是随应用打包的 SIL Open Font License 开源中文字体（许可见 assets/licenses/OFL-fonts.txt）。
 * id 会持久化到 AppData.fontStyle；未知 id 一律回退到 default。
 */
data class FontOption(val id: String, val label: String, val description: String, val category: String)

object FontCatalog {
    const val DEFAULT = "default"
    val options: List<FontOption> = listOf(
        FontOption(DEFAULT, "系统默认", "跟随手机系统界面字体", "系统"),
        FontOption("sans", "黑体", "系统无衬线字体，清晰利落", "系统"),
        FontOption("serif", "宋体", "系统衬线字体，适合长时间阅读", "系统"),
        FontOption("xiaowei", "小薇宋体", "站酷小薇体 · 清雅宋体标题与正文", "开源"),
        FontOption("kuaile", "快乐体", "站酷快乐体 · 圆润活泼的校园手账感", "开源"),
        FontOption("mashan", "马善政楷书", "楷书笔意 · 端正而有书卷气", "开源"),
        FontOption("longcang", "龙藏体", "行楷手写 · 轻盈舒展", "开源"),
        FontOption("maocao", "刘建毛草", "草书手写 · 个性张扬", "开源"),
        FontOption("zhimang", "志莽行书", "行书手写 · 潇洒利落", "开源"),
        FontOption("mono", "等宽", "系统等宽字体，数字与代码更整齐", "系统"),
    )

    fun displayName(id: String): String = options.firstOrNull { it.id == id }?.label ?: options.first().label

    /** 归一化持久化值：未知字体 id 回退系统默认。 */
    fun normalize(id: String): String = if (options.any { it.id == id }) id else DEFAULT

    /** 解析字体族。仅支持字重合成：开源字体均为 Regular 单一字重。 */
    fun familyFor(id: String): FontFamily = when (normalize(id)) {
        "sans" -> FontFamily.SansSerif
        "serif" -> FontFamily.Serif
        "mono" -> FontFamily.Monospace
        "xiaowei" -> FontFamily(Font(R.font.zcool_xiaowei_regular, FontWeight.Normal))
        "kuaile" -> FontFamily(Font(R.font.zcool_kuaile_regular, FontWeight.Normal))
        "mashan" -> FontFamily(Font(R.font.mashanzheng_regular, FontWeight.Normal))
        "longcang" -> FontFamily(Font(R.font.longcang_regular, FontWeight.Normal))
        "maocao" -> FontFamily(Font(R.font.liujian_maocao_regular, FontWeight.Normal))
        "zhimang" -> FontFamily(Font(R.font.zhimangxing_regular, FontWeight.Normal))
        else -> FontFamily.Default
    }

    /** 需要下载/随包分发的字体资源名（用于 LICENSE/RESOURCES 校验）。 */
    val bundledResIds: Map<String, Int> = mapOf(
        "xiaowei" to R.font.zcool_xiaowei_regular,
        "kuaile" to R.font.zcool_kuaile_regular,
        "mashan" to R.font.mashanzheng_regular,
        "longcang" to R.font.longcang_regular,
        "maocao" to R.font.liujian_maocao_regular,
        "zhimang" to R.font.zhimangxing_regular,
    )
}
