package com.ptu.campus.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.TopBar
import com.ptu.campus.ui.v2.V2Segmented

/**
 * 洗衣房：把「悠洗」与「胖乖生活」两个洗衣 / 饮水入口合成一个页面。
 *
 * 两家是不同厂商（悠洗 wechat.ulife.group、胖乖生活），登录态、设备查询与下单逻辑互不相通，
 * 所以这里**只合并入口，不合并业务**：页内用分段控件切换，两边各自渲染原来的
 * [YouxiScreen] / [PangguaiScreen]，因此既有行为（令牌登录、扫码、解锁下单、微信支付）保持不变。
 *
 * 注意：
 *  - 两个子页面都有自己的标题栏与返回按钮，本页只加一条命名 + 分段控件，不画第二层标题；
 *  - 切换页签时子页面重新组合，其 `LaunchedEffect(onShown)` 会再跑一次，即「切过去就刷新」；
 *  - 未登录时子页面自己渲染登录卡片，本页不拦截。
 */
@Composable
fun LaundryScreen(vm: AppViewModel, onBack: () -> Unit, initialTab: Int = 0) {
    // rememberSaveable：旋转屏幕或从后台回来时停在原来的页签。
    var tab by rememberSaveable { mutableIntStateOf(initialTab.coerceIn(0, 1)) }

    Column(Modifier.fillMaxSize()) {
        TopBar("洗衣房", onBack)
        V2Segmented(
            options = listOf("悠洗", "胖乖生活"),
            selected = tab,
            onSelect = { tab = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(8.dp))
        // 子页面自带标题栏，返回一律退出洗衣房，两层返回行为一致。
        when (tab) {
            0 -> YouxiScreen(vm, onBack, showHeader = false)
            else -> PangguaiScreen(vm, onBack, showHeader = false)
        }
    }
}
