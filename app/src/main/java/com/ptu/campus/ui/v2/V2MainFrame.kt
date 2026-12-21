package com.ptu.campus.ui.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.ptu.campus.data.AppData
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.Route

/**
 * V2 主壳的底色与系统栏外观。
 *
 * 参考稿的五页是「纯色浅底 + 实色卡片」，没有壁纸：所以在 V2 模式下，主壳自己铺一层底色、
 * 卡片用纯白实色 + 轻投影，二级页面仍交给 v1 的壁纸底，保持原有观感。
 */
@Composable
private fun v2Backdrop(data: AppData, dark: Boolean) = when (data.uiStyle) {
    // 晴空蓝是最浅的一套，直接落到参考稿的中性灰白，卡片与底色的对比才立得住。
    "sky", "" -> if (dark) V2Dark.bg else V2Light.bg
    else -> PtuTheme.palette.bg
}

@Composable
fun V2MainFrame(vm: AppViewModel, onOpen: (Route) -> Unit, content: @Composable () -> Unit) {
    val data = vm.data
    val dark = PtuTheme.palette.dark
    val view = LocalView.current
    val ctx = LocalContext.current
    val bg = v2Backdrop(data, dark)
    // 浅色统一走「纯白实卡 + 投影」：参考稿的白卡在任何浅底上都靠阴影分层，不受皮肤底色影响。
    val target = V2PaletteTarget.LIGHT_WHITE

    // 主壳是浅色底时状态栏要黑字；v1 的皮肤切换逻辑只管自己那套，这里按主壳实际底色再校正一次。
    LaunchedEffect(dark) {
        val window = (ctx as? android.app.Activity)?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
        @Suppress("DEPRECATION")
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
    }

    V2PaletteHost(target = target) {
        Box(Modifier.fillMaxSize().background(bg)) {
            content()
        }
    }
}
