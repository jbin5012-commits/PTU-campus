package com.ptu.campus.pangguai

/**
 * 短信倒计时只依赖单调时钟截止时间，不用“循环 delay(1000) 再减一”，
 * 因此调度延迟、后台挂起或页面重建不会让剩余秒数偏移。
 * 该对象不依赖 Android，可在 JVM 单测中驱动。
 */
internal object PangguaiCountdown {
    const val SMS_COOLDOWN_SECONDS = 60
    private const val MILLIS_PER_SECOND = 1_000L

    fun deadlineAfter(nowElapsedRealtimeMs: Long, seconds: Int = SMS_COOLDOWN_SECONDS): Long =
        nowElapsedRealtimeMs + seconds.coerceAtLeast(0) * MILLIS_PER_SECOND

    /** 向上取整剩余秒数；到点或系统单调时钟回退异常时不返回负数/超长值。 */
    fun remainingSeconds(deadlineElapsedRealtimeMs: Long?, nowElapsedRealtimeMs: Long): Int {
        if (deadlineElapsedRealtimeMs == null) return 0
        val delta = deadlineElapsedRealtimeMs - nowElapsedRealtimeMs
        if (delta <= 0L) return 0
        val seconds = (delta + MILLIS_PER_SECOND - 1L) / MILLIS_PER_SECOND
        return seconds.coerceAtMost(SMS_COOLDOWN_SECONDS.toLong()).toInt()
    }

    /** 等到下一秒显示边界需要的时间（不提前展示更小的秒数）。 */
    fun millisUntilNextTick(deadlineElapsedRealtimeMs: Long, nowElapsedRealtimeMs: Long): Long {
        val remaining = remainingSeconds(deadlineElapsedRealtimeMs, nowElapsedRealtimeMs)
        if (remaining <= 0) return 0L
        val nextBoundary = deadlineElapsedRealtimeMs - (remaining - 1L) * MILLIS_PER_SECOND
        return (nextBoundary - nowElapsedRealtimeMs).coerceAtLeast(1L)
    }
}
