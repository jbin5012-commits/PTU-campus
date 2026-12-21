package com.ptu.campus.ui.screens

import android.webkit.CookieManager

/**
 * 学习通网页模式的会话 Cookie 汇总。
 *
 * 网页登录后会话 Cookie 常常只落在 passport2 / mooc1-api，只读 i.chaoxing.com 会得到空串，
 * 导入之后就是「界面显示已登录、同步立刻说未登录」。三个域都读，去重后用 `; ` 拼成
 * 标准 Cookie 请求头交给 [com.ptu.campus.net.ChaoxingClient.importCookieHeader]。
 */
internal fun cxCookieHeader(): String = runCatching {
    val cm = CookieManager.getInstance()
    cm.flush()
    listOf("https://i.chaoxing.com", "https://passport2.chaoxing.com", "https://mooc1.chaoxing.com")
        .flatMap { url -> cm.getCookie(url).orEmpty().split(';') }
        .map { it.trim() }
        .filter { it.isNotEmpty() && it.contains('=') }
        .distinctBy { it.substringBefore('=').trim() }
        .joinToString("; ")
}.getOrDefault("")
