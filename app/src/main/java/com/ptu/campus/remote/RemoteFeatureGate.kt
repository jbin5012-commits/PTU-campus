package com.ptu.campus.remote

import com.ptu.campus.ui.v2.V2Service

/**
 * 功能开关 → 服务入口的映射。
 *
 * 一个 flag 可能同时出现在「服务页」和「首页」，两处必须一起隐藏，
 * 所以这里只描述「服务标识 -> flag」，由 [visible] 统一过滤，页面不再各自判断。
 *
 * 注意：这里只管**入口显隐**，不执行任何远程动作。
 */
object RemoteFeatureGate {

    /**
     * 服务标识 → 功能标识。
     *
     * 有些服务在不同分组里复用了多个 id（例如「洗衣房」既有 `laundry` 又有 `youxi-query`），
     * 全部列出来，才能保证「服务页卡片」和「首页入口」同时隐藏。
     */
    private val SERVICE_FLAG: Map<String, String> = mapOf(
        // today_campus：今日校园（查寝 / 考勤）。
        "cpdaily" to "today_campus",
        "cpdaily-check" to "today_campus",
        "school-cpdaily" to "today_campus",
        // second_class：第二课堂。
        "secondclass" to "second_class",
        // volunteer：志愿汇。
        "zyh" to "volunteer",
        // pangguai：胖乖生活。
        "pangguai" to "pangguai",
        // library：图书馆（主入口 + 学校合集里的那份）。
        "library" to "library",
        "school-library" to "library",
        // youxi_laundry：洗衣房（悠洗 + 胖乖合并入口，以及快捷查询里的那条）。
        "laundry" to "youxi_laundry",
        "youxi" to "youxi_laundry",
        "youxi-query" to "youxi_laundry",
    )

    /** 这个服务标识受哪个 flag 控制；不受控返回 null（永远可见）。 */
    fun flagOf(serviceId: String): String? = SERVICE_FLAG[serviceId]

    /** 该服务在当前配置下是否应当显示（不受控的入口永远可见）。 */
    fun isVisible(config: RemoteConfig?, serviceId: String): Boolean {
        val flag = flagOf(serviceId) ?: return true
        return RemoteConfigPolicy.isFeatureEnabled(config, flag)
    }

    /** 该服务在当前配置下是否应当显示。 */
    fun isVisible(config: RemoteConfig?, service: V2Service): Boolean = isVisible(config, service.id)

    /** 批量过滤：保持原有顺序。 */
    fun <T> visible(config: RemoteConfig?, items: List<T>, idOf: (T) -> String): List<T> =
        items.filter { isVisible(config, idOf(it)) }

    /**
     * 服务入口最终打开的网址：远程合法覆盖优先，否则包内默认。
     *
     * 没有配置过的服务返回 null，调用方沿用自己原来的跳转逻辑（路由 / Intent）。
     */
    fun serviceUrl(config: RemoteConfig?, serviceId: String): String? =
        RemoteConfigPolicy.effectiveServiceUrl(config, serviceId)
}
