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
}
