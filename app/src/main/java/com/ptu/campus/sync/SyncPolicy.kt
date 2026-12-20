package com.ptu.campus.sync

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import com.ptu.campus.data.Repository
import com.ptu.campus.util.TimeUtils

/**
 * 当前环境快照：决定「这次该多久同步一次」的全部外部因素。
 *
 * 单独建模是为了让调度策略成为纯函数，可以在 JVM 单测里直接验证。
 */
data class SyncEnvironment(
    val hourOfDay: Int,
    val screenOn: Boolean = true,
    val foreground: Boolean = true,
    val batteryLow: Boolean = false,
    val powerSave: Boolean = false,
    val charging: Boolean = false,
    /** 最近的作业 / 考试截止还有多少分钟；null 表示近期没有截止。 */
    val minutesToDeadline: Long? = null,
) {
    companion object {
        /** 从系统读取真实环境（电量、省电模式、亮屏、最近截止）。 */
        fun current(ctx: Context, now: Long = System.currentTimeMillis()): SyncEnvironment {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val level = runCatching { bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1 }.getOrDefault(-1)
            val charging = runCatching {
                ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    ?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    ?.let { it == BatteryManager.BATTERY_STATUS_CHARGING || it == BatteryManager.BATTERY_STATUS_FULL }
                    ?: false
            }.getOrDefault(false)
            // 电量 <=15% 且没在充电，就按「低电量」放宽同步间隔
            val low = level in 0..15 && !charging
            val deadline = runCatching {
                val data = Repository(ctx).load()
                val near = (TimeUtils.pendingAssignments(data).map { it.dueAt } + data.exams.mapNotNull { e ->
                    TimeUtils.examDateTime(e.date, e.start)?.atZone(java.time.ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
                }).filter { it > now }.minOrNull()
                near?.let { (it - now) / 60_000L }
            }.getOrNull()
            return SyncEnvironment(
                hourOfDay = java.util.Calendar.getInstance().apply { timeInMillis = now }
                    .get(java.util.Calendar.HOUR_OF_DAY),
                screenOn = runCatching { pm?.isInteractive ?: true }.getOrDefault(true),
                // 后台 JobService 天然不是前台；前台由调用方显式指定
                foreground = false,
                batteryLow = low,
                powerSave = runCatching { pm?.isPowerSaveMode ?: false }.getOrDefault(false),
                charging = charging,
                minutesToDeadline = deadline,
            )
        }
    }
}

/**
 * 自适应同步与失败退避（纯逻辑）。
 *
 * 原则：不无条件高频轮询。前台、临近截止时适当加密；夜间、息屏、低电量、省电模式时放宽；
 * 连续失败按指数退避，成功即恢复。所有判断都能在单测里复现。
 */
object SyncPolicy {

    /** JobScheduler 的周期下限就是 15 分钟，低于它没有意义。 */
    const val MIN_MINUTES = 15
    const val MAX_MINUTES = 24 * 60

    /** 夜间（23:00–07:00）放宽倍数。 */
    const val NIGHT_FACTOR = 2.5

    fun isNight(hourOfDay: Int): Boolean = hourOfDay >= 23 || hourOfDay < 7

    /**
     * 计算下一次自动同步的间隔（分钟）。
     *
     * @param baseMinutes 用户设置的基准间隔
     * @param failures 该数据源连续失败次数（0 表示正常）
     */
    fun intervalMinutes(
        baseMinutes: Int,
        env: SyncEnvironment,
        failures: Int = 0,
    ): Int {
        require(baseMinutes > 0) { "baseMinutes must be positive" }
        var m = baseMinutes.toDouble()
        env.minutesToDeadline?.let { left ->
            // 临近截止：越近越密，但不低于 10 分钟；一天内有截止也适度加密
            when {
                left in 0..60 -> m = minOf(m, 10.0)
                left in 0..180 -> m = minOf(m, 15.0)
                left in 0..1440 -> m = minOf(m, 30.0)
            }
        }
        if (env.foreground) m *= 0.5
        if (isNight(env.hourOfDay)) m *= NIGHT_FACTOR
        if (!env.screenOn) m *= 1.5
        if (env.batteryLow || env.powerSave) m *= 3.0
        if (failures > 0) m *= backoffFactor(failures)
        return m.toInt().coerceIn(MIN_MINUTES, MAX_MINUTES)
    }

    /** 连续失败后的放大倍数：2、4、8、16、32 封顶。 */
    fun backoffFactor(failures: Int): Int = if (failures <= 0) 1 else (1 shl failures.coerceAtMost(5))

    /** 单源重试等待：60s 起，翻倍，6 小时封顶。 */
    fun retryDelayMs(failures: Int): Long {
        if (failures <= 0) return 0L
        val cap = 6 * 60 * 60_000L
        return (60_000L shl (failures - 1).coerceIn(0, 12)).coerceAtMost(cap)
    }

    /**
     * 这次要不要跳过该数据源。
     *
     * 登录过期时不要拿失效凭据反复请求：两小时内直接跳过，等用户重新登录
     * 或手动刷新（手动刷新传 force=true，不受退避影响）。
     */
    fun shouldSkip(
        failures: Int,
        status: SyncHealthStatus,
        lastAttemptAt: Long,
        now: Long,
    ): Boolean {
        if (lastAttemptAt <= 0L) return false
        val elapsed = now - lastAttemptAt
        if (elapsed < 0L) return false
        if (status == SyncHealthStatus.EXPIRED && elapsed < 2 * 60 * 60_000L) return true
        if (failures <= 0) return false
        return elapsed < retryDelayMs(failures)
    }

    /** 界面上展示的退避说明，例如「已连续失败 3 次，约 8 分钟后重试」。 */
    fun backoffHint(failures: Int, lastAttemptAt: Long, now: Long): String {
        if (failures <= 0) return ""
        val wait = retryDelayMs(failures) - (now - lastAttemptAt)
        if (wait <= 0L) return "已连续失败 $failures 次，下次同步会重试"
        val minutes = (wait + 59_999L) / 60_000L
        return "已连续失败 $failures 次，约 $minutes 分钟后重试"
    }
}
