package com.ptu.campus.remote

/**
 * 远程 `service_links` 的**唯一消费入口**。
 *
 * 这里列出的每一项都必须同时满足三个条件，否则不该存在：
 * 1. 界面上真有一个「打开某个公开网页」的按钮（[com.ptu.campus.ui.OfficialLinkButton] 这类）；
 * 2. 那个按钮的地址来自 [url]，而不是页面里写死的字符串；
 * 3. 那个网页本身不需要任何登录凭据——原生协议客户端（图书馆 libtop、第二课堂 cezone、
 *    志愿汇、胖乖、悠洗、教务、一卡通）的 API / 鉴权 / 证书边界一律写死在代码里，
 *    远程配置只能改「用浏览器打开的公开页面」，永远不能改原生请求的终点。
 *
 * `ServiceLinksTest` 会读界面源码核对第 2 条：把某个 id 的调用点删掉，或者某处又把
 * 官方地址写回字符串常量，单测立刻失败。
 */
object ServiceLinks {

    /** 莆田学院官网（关于页、身份码页）。 */
    const val OFFICIAL_SITE = "official-site"

    /** 智慧校园服务平台（关于页）。 */
    const val SMART_CAMPUS = "smart-campus"

    /** 官方缴费平台（身份码 / 付款码页）。 */
    const val PAY_PLATFORM = "pay-platform"

    /** 允许出现在 `service_links` 里的全部 id，顺序即默认链接表的顺序。 */
    val ALL: List<String> = listOf(OFFICIAL_SITE, SMART_CAMPUS, PAY_PLATFORM)

    /**
     * 某个官方入口当前应打开的地址：远程合法覆盖优先，否则包内默认。
     *
     * 未知 id 返回 null——调用方应当不渲染这个入口，而不是自己编一个地址。
     */
    fun url(config: RemoteConfig?, serviceId: String): String? =
        RemoteConfigPolicy.effectiveServiceUrl(config, serviceId)
}
