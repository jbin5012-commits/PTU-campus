package com.ptu.campus.pickup

/**
 * 平台取件直达表：从「快递取件2.1」(cn.pickup.launcher v2.1.0) 反编译还原的 7 个入口。
 * 每条先试 appUris 里的 scheme 深链，再按需打开官方 App 首页，最后降级到网页。
 */
enum class PickupDestination(
    val key: String,
    val title: String,
    val subtitle: String,
    val mark: String,
    val shortLabel: String,
    val packageName: String,
    val appUris: List<String>,
    val webUri: String,
    val openAppWhenDeepLinkUnavailable: Boolean = false,
) {
    CAINIAO(
        key = "cainiao",
        title = "菜鸟身份码",
        subtitle = "优先打开身份码，失败时进入菜鸟 App",
        mark = "菜",
        shortLabel = "菜鸟码",
        packageName = "com.cainiao.wireless",
        appUris = listOf("cainiao://desktop/station_code"),
        webUri = "https://market.m.taobao.com/app/cn-yz/multi-activity/authCode.html?bizEntry=ALIPAY_GUOGUO",
        openAppWhenDeepLinkUnavailable = true,
    ),
    TAOBAO(
        key = "taobao",
        title = "淘宝取件码",
        subtitle = "打开淘宝取件码页面",
        mark = "淘",
        shortLabel = "淘宝码",
        packageName = "com.taobao.taobao",
        appUris = listOf(
            "taobao://m.taobao.com/tbopen/index.html?h5Url=https%3A%2F%2Fpages-fast.m.taobao.com%2Fwow%2Fz%2Funiapp%2F1011717%2Flast-mile-fe%2Fend-collect-platform%2Fidentity-code%3Fx-ssr%3Dtrue",
            "tbopen://m.taobao.com/tbopen/index.html?h5Url=https%3A%2F%2Fpages-fast.m.taobao.com%2Fwow%2Fz%2Funiapp%2F1011717%2Flast-mile-fe%2Fend-collect-platform%2Fidentity-code%3Fx-ssr%3Dtrue",
        ),
        webUri = "https://pages-fast.m.taobao.com/wow/z/uniapp/1011717/last-mile-fe/end-collect-platform/identity-code?x-ssr=true",
    ),
    PINDUODUO(
        key = "pinduoduo",
        title = "拼多多身份码",
        subtitle = "打开多多买菜取件身份码",
        mark = "拼",
        shortLabel = "拼多多码",
        packageName = "com.xunmeng.pinduoduo",
        appUris = listOf(
            "pinduoduo://com.xunmeng.pinduoduo/mdkd/package?tab=ID_CODE&entry_source=11&refer_page_name=login&refer_page_sn=10169",
            "pinduoduo://com.xunmeng.pinduoduo/mdkd/package?tab=ID_CODE&entry_source=11",
            "pinduoduo://com.xunmeng.pinduoduo/mdkd/package",
        ),
        webUri = "https://m.pinduoduo.net/mdkd/package?entry_source=18&extra_params=from_wx_jump%3D1&p_channel=0",
    ),
    TAOBAO_PENDING(
        key = "taobao_pending",
        title = "淘宝待取快递",
        subtitle = "打开淘宝末端驿站待取列表",
        mark = "淘",
        shortLabel = "淘宝待取",
        packageName = "com.taobao.taobao",
        appUris = listOf(
            "taobao://m.taobao.com/tbopen/index.html?h5Url=https%3A%2F%2Fpages-fast.m.taobao.com%2Fwow%2Fz%2Funiapp%2F1100333%2Flast-mile-fe%2Fm-end-school-tab%2Fhome",
            "tbopen://m.taobao.com/tbopen/index.html?h5Url=https%3A%2F%2Fpages-fast.m.taobao.com%2Fwow%2Fz%2Funiapp%2F1100333%2Flast-mile-fe%2Fm-end-school-tab%2Fhome",
        ),
        webUri = "https://pages-fast.m.taobao.com/wow/z/uniapp/1100333/last-mile-fe/m-end-school-tab/home",
    ),
    PINDUODUO_PENDING(
        key = "pinduoduo_pending",
        title = "拼多多待取快递",
        subtitle = "打开拼多多包裹待取列表",
        mark = "拼",
        shortLabel = "拼多多待取",
        packageName = "com.xunmeng.pinduoduo",
        appUris = listOf("pinduoduo://com.xunmeng.pinduoduo/mdkd/package"),
        webUri = "https://m.pinduoduo.net/mdkd/package?entry_source=18&extra_params=from_wx_jump%3D1&p_channel=0",
    ),
    JD(
        key = "jd",
        title = "京东待取快递",
        subtitle = "打开京东订单列表",
        mark = "京",
        shortLabel = "京东待取",
        packageName = "com.jingdong.app.mall",
        appUris = listOf("openjd://virtual?params=%7B%22category%22%3A%22jump%22%2C%22des%22%3A%22orderlist%22%7D"),
        webUri = "https://order.jd.com/center/list.action",
    ),
    XHS(
        key = "xhs",
        title = "小红书待取快递",
        subtitle = "打开小红书订单列表",
        mark = "书",
        shortLabel = "小红书待取",
        packageName = "com.xingin.xhs",
        appUris = listOf("xhsdiscover://rn/lancer-order/order/list"),
        webUri = "https://www.xiaohongshu.com/",
    );

    val isPending: Boolean get() = this == TAOBAO_PENDING || this == PINDUODUO_PENDING || this == JD || this == XHS

    companion object {
        val codeDestinations: List<PickupDestination> = listOf(CAINIAO, TAOBAO, PINDUODUO)
        val pendingDestinations: List<PickupDestination> = listOf(TAOBAO_PENDING, PINDUODUO_PENDING, JD, XHS)

        fun fromKey(key: String?): PickupDestination? =
            if (key.isNullOrEmpty()) null
            else values().firstOrNull { it.key.equals(key, ignoreCase = true) }
    }
}
