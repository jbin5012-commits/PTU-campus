package com.ptu.campus.ui.screens

import androidx.compose.runtime.Composable
import com.ptu.campus.ui.AgreementTextScreen

/**
 * 开源许可与字体说明。
 *
 * v1.7.0 起应用不再随包分发任何第三方字体文件（此前内置的 6 款 OFL 中文字体已全部移除，
 * 安装包因此减少约 26 MB）。界面默认使用系统字体；需要其它字体时由用户自行导入，
 * 字体授权由用户自行确认，应用只负责在本机保存与渲染。
 */
private val LICENSE_TEXT = """
本应用不再内置第三方字体文件

v1.6.4 及更早版本随安装包内置了 6 款以 SIL Open Font License 1.1 分发的中文字体
（站酷快乐体、站酷小薇体、马善政楷书、龙藏体、刘建毛草、志莽行书），合计约 27 MB。
为了让安装包更小、把字体选择权交回用户，v1.7.0 起这些字体已全部移除，
相应的许可文本也一并从安装包中删除。

现在的字体方案

1. 默认字体：跟随手机系统字体，在 Android 上呈现接近 iOS 的清秀排版，且不占安装包体积。
2. 系统字体：黑体 / 宋体 / 等宽，同样不占体积，永远可以作为安全回退。
3. 用户导入字体：在「我的 → 外观与字体 → 界面字体」里通过系统文件选择器导入 .ttf / .otf。
   导入的文件只复制到本应用的私有目录，仅本机使用，不上传服务器，也不会进入系统备份
   或导出的备份文件。

关于用户导入字体的授权

导入字体仅供你个人在本机使用。请自行确认所导入字体的授权范围：
商用字体、需要授权的商业字库、从其它系统或应用提取的字体文件，可能存在使用限制；
本应用不对你导入的字体文件主张任何权利，也无法代为授权。
如字体版权方要求，请自行删除已导入的字体（「界面字体」页面 → 删除）。

第三方组件

除字体外，本应用使用的第三方开源组件（Kotlin 协程、Jetpack Compose、OkHttp、
BouncyCastle 等）均以其原始开源许可分发，完整清单可参考仓库中的依赖说明。
""".trimIndent()

@Composable
fun LicensesScreen(onBack: () -> Unit) {
    AgreementTextScreen(title = "开源许可与字体说明", text = LICENSE_TEXT, onBack = onBack)
}
