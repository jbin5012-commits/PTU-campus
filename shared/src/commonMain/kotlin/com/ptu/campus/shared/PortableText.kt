package com.ptu.campus.shared

/** Small text helpers whose output must stay identical on Android and iOS. */
object PortableText {
    fun countdown(dueAt: Long, now: Long): String {
        if (dueAt <= 0L) return "未标明截止"
        val diff = dueAt - now
        if (diff <= 0) return "已截止"
        val d = diff / 86_400_000L
        val h = (diff % 86_400_000L) / 3_600_000L
        val m = (diff % 3_600_000L) / 60_000L
        return when {
            d >= 1 -> "剩 $d 天 $h 小时"
            h >= 1 -> "剩 $h 小时 $m 分"
            else -> "剩 $m 分钟"
        }
    }
}
