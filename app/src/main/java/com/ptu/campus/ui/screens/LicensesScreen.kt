package com.ptu.campus.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.ptu.campus.ui.Agreement
import com.ptu.campus.ui.AgreementTextScreen

/**
 * 开源字体许可全文。
 *
 * 六款内置中文字体均由 Google Fonts 以 SIL Open Font License 1.1 分发，
 * 许可原文随 APK 放在 assets/licenses/ 下，这里按字体逐段拼接展示。
 */
private val FONT_LICENSES = listOf(
    "zcoolkuaile_OFL.txt" to "站酷快乐体 ZCOOL KuaiLe",
    "zcoolxiaowei_OFL.txt" to "站酷小薇体 ZCOOL XiaoWei",
    "mashanzheng_OFL.txt" to "马善政楷书 Ma Shan Zheng",
    "longcang_OFL.txt" to "龙藏体 Long Cang",
    "liujianmaocao_OFL.txt" to "刘建毛草 Liu Jian Mao Cao",
    "zhimangxing_OFL.txt" to "志莽行书 Zhi Mang Xing",
)

@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        val sb = StringBuilder()
        sb.append("本应用内置的六款中文字体均以 SIL Open Font License 1.1 分发。\n")
        sb.append("你可以自由使用、修改并再分发这些字体，但不得单独售卖字体文件本身。\n\n")
        FONT_LICENSES.forEachIndexed { index, (file, name) ->
            if (index > 0) sb.append("\n\n────────────────────────\n\n")
            sb.append("【").append(name).append("】\n\n")
            val body = Agreement.readAssetText(ctx, "licenses/$file")
            sb.append(body.ifBlank { "许可原文读取失败：assets/licenses/$file" })
        }
        text = sb.toString()
    }
    AgreementTextScreen(title = "开源字体许可", text = text ?: "正在加载许可原文…", onBack = onBack)
}
