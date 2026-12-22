package com.ptu.campus.data

/**
 * 志愿汇「登录态」的唯一判定口径。
 *
 * 修复的线上问题：登录成功后页面仍然显示「先登录志愿汇 / 未登录」。
 * 根因是登录态被两个**不可靠**的来源拼出来：
 *  - 页头按 `ZyhData.sessionValid` 判断，而它只在 `refresh()` 成功的分支里被写成 `true`
 *    （`ZyhSync.kt:83`），网络一挂 / 登录返回后还没同步完就一直是 `null`；
 *  - 学校功能卡片与「学校功能」入口按 `zyh.synced`（必须是一次成功的网络同步）判断，
 *    所以凭据已落盘、但同步失败时仍显示「未登录」（`MainActivity.kt:321`、`ZyhScreen.kt:103`）。
 *
 * 现在的口径：**凭据在不在才是登录态**（[hasSession]，即 [com.ptu.campus.net.ZyhSessionStore.hasSession]
 * 的结果），同步状态只决定内容区降级成什么文案。只有服务端明确回 0602 / E5000
 * （`ZyhData.sessionValid == false`）才翻回未登录，网络失败不翻。
 *
 * 这里只放纯函数：不碰 Android 运行时，JVM 单测能直接断言，界面各处也不再各写一套 `when`。
 */
object ZyhUiGate {

    /**
     * 是否按「已登录」渲染。
     *
     * @param hasSession 本机是否存齐 token / at / zyzid 三件套。
     * @param data 当前快照，只用来读 `sessionValid == false`（被顶下线）这一个信号。
     */
    fun loggedIn(hasSession: Boolean, data: ZyhData): Boolean =
        hasSession && data.sessionValid != false

    /** 页头副标题：会话失效才提「重新登录」，同步失败只降级成「同步失败」。 */
    fun headline(
        hasSession: Boolean,
        data: ZyhData,
        busy: Boolean,
        now: Long = System.currentTimeMillis(),
    ): String = when {
        busy -> "正在同步…"
        // 被顶下线要压过「正在同步」：0602 之后不会再有一轮同步把状态改回来。
        data.sessionValid == false -> "会话已失效，请重新登录"
        !loggedIn(hasSession, data) -> "登录后即可查看志愿服务时长"
        data.error.isNotBlank() -> data.error
        data.updatedAt > 0L -> "更新于 ${ago(now - data.updatedAt)}"
        else -> "登录成功，正在拉取时长…"
    }

    /** 内容区状态：空态（未登录）/ 骨架（已登录但还没有任何数据）/ 正常。 */
    enum class Body {
        /** 没有凭据，或凭据被服务端明确作废：显示登录引导。 */
        NEED_LOGIN,

        /** 有凭据但一条数据都没有（首登、或同步还没成功过）：显示「同步失败 / 重试」，不是登录卡。 */
        NEED_SYNC,

        /** 有缓存：正常渲染各页签。 */
        READY,
    }

    fun body(hasSession: Boolean, data: ZyhData): Body = when {
        !loggedIn(hasSession, data) -> Body.NEED_LOGIN
        data.synced && hasCache(data) -> Body.READY
        else -> Body.NEED_SYNC
    }

    /** 「学校功能」合集页那一行的文案：有摘要用摘要，已登录用功能说明，否则才是入驻引导。 */
    fun hubLine(hasSession: Boolean, data: ZyhData, subtitle: String, loggedOutHint: String): String = when {
        ZyhHeadline.text(data).isNotBlank() -> ZyhHeadline.text(data)
        loggedIn(hasSession, data) -> subtitle
        else -> loggedOutHint
    }

    /** 是否需要打网络：有凭据且（没同步过 / 快照过期 / 上次同步失败）。 */
    fun needsSync(hasSession: Boolean, data: ZyhData, now: Long, staleMs: Long = STALE_MS): Boolean {
        if (!loggedIn(hasSession, data)) return false
        if (data.sessionValid == false) return false
        if (!data.synced) return true
        if (data.error.isNotBlank()) return true
        if (now - data.updatedAt !in 0L until staleMs) return true
        return false
    }

    /**
     * 缓存是否「有内容」。
     *
     * 只看 `synced` 不够：登录成功、汇总接口却先挂了的时候，快照里全是 0，
     * 直接渲染会显示「总时长 0 小时」的人造数据。
     */
    fun hasCache(data: ZyhData): Boolean =
        data.profile.zyzid.isNotBlank() ||
            data.summary.total > 0.0 ||
            data.history.isNotEmpty() ||
            data.nav.isNotEmpty()

    /** 快照默认保鲜期：10 分钟内的重复进入不重复打接口。 */
    const val STALE_MS = 10 * 60_000L

    private fun ago(delta: Long): String {
        if (delta < 60_000L) return "刚刚"
        val min = delta / 60_000L
        if (min < 60) return "${min} 分钟前"
        val hour = min / 60
        if (hour < 24) return "${hour} 小时前"
        return "${hour / 24} 天前"
    }
}
