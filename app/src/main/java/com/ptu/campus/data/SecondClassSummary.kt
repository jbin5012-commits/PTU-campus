package com.ptu.campus.data

/**
 * 第二课堂在「学校功能」合集页上的一行摘要。
 *
 * 抽成不带 Compose 依赖的纯函数有两个原因：
 * 1. JVM 单测可以直接断言，不需要起 Android 运行时；
 * 2. 摘要文案只依赖 [SecondClassData] 里已缓存的事实，界面层不做二次计算，
 *    避免「合集页显示的学分」和「第二课堂页显示的学分」因为各自的取整规则而不一致。
 */
object SecondClassSummary {

    /** 有缓存时返回摘要，无缓存返回空串，由调用方降级成「未登录 / 去同步」文案。 */
    fun text(data: SecondClassData): String {
        if (!data.hasCache) return ""
        val total = data.score.total
        val required = data.score.required
        val acts = data.activities.size
        return when {
            required > 0.0 -> "已修 ${trim(total)} / ${trim(required)} 学分 · $acts 个活动"
            total > 0.0 -> "已修 ${trim(total)} 学分 · $acts 个活动"
            else -> "$acts 个活动"
        }
    }

    /** 去掉无意义的 `.0`：3.0 → 3，3.45 → 3.5（保留一位小数）。 */
    private fun trim(value: Double): String {
        val rounded = Math.round(value * 10.0) / 10.0
        return if (rounded % 1.0 == 0.0) rounded.toInt().toString() else rounded.toString()
    }
}
