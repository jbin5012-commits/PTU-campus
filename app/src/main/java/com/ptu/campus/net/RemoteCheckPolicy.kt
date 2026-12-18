package com.ptu.campus.net

/** Pure timing policy shared by launch, foreground and retry checks. */
object RemoteCheckPolicy {
    const val STARTUP_DELAY_MS = 500L
    const val ANNOUNCEMENT_YIELD_MS = 5_000L
    val RETRY_DELAYS_MS = listOf(10_000L, 30_000L, 60_000L)

    /** [failureCount] is the number of consecutive failed launch cycles. */
    fun retryDelayMs(failureCount: Int): Long? = RETRY_DELAYS_MS.getOrNull(failureCount - 1)

    fun shouldBypassThrottle(versionChanged: Boolean, consecutiveFailures: Int): Boolean =
        versionChanged || consecutiveFailures > 0

    /**
     * 前台（非定时器）触发的启动检查是否应放行。
     * 退避等待期内前台触发直接忽略，不重置计时也不新增一轮；超过 3 次失败后仅允许强制更新绕过。
     */
    fun shouldAllowForegroundCheck(retryPending: Boolean, forced: Boolean, consecutiveFailures: Int): Boolean =
        if (forced) true else !retryPending && consecutiveFailures < RETRY_DELAYS_MS.size
}
