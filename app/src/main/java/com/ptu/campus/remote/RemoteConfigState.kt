package com.ptu.campus.remote

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * 远程配置在 Compose 里的订阅入口。
 *
 * 所有受远程配置影响的页面（今天 / 服务 / 关于作者 / 赞助作者 / 学校功能）都读同一个
 * [RemoteConfigStore] 状态：冷启动先是包内默认（或上一份本地缓存），网络拉取成功后
 * [RemoteConfigStore] 发布一次新状态，正在显示的页面直接重组，不需要重进页面、也不需要
 * 各自再发一次请求。首屏永远不等待网络。
 */

/** 当前生效的远程配置；配置发布后调用方会重组。 */
@Composable
fun remoteConfig(): RemoteConfig? = RemoteConfigStore.observe()

/**
 * 某个官方网页入口当前应打开的地址。
 *
 * 远程合法覆盖 → 远程地址；远程非法 / 缺失 → 包内默认；未知 id → null（不渲染入口）。
 */
@Composable
fun rememberServiceUrl(serviceId: String): String? {
    val config = remoteConfig()
    return remember(config, serviceId) { ServiceLinks.url(config, serviceId) }
}
