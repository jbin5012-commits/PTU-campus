package com.ptu.campus.cpdaily

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import com.ptu.campus.MainActivity
import com.ptu.campus.notify.NotifTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 今日校园自动查寝前台服务（specialUse）。
 * 常驻低优先级主题化通知；调度逻辑全在 CpdailyManager.autoTick：
 *   窗口外休眠（不请求）→ 窗口前预热只读 → 窗口内每 poll_inside 秒扫描并提交 → 签完即睡到下一窗口。
 */
class CpdailyAutoService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        CpdailyManager.init(applicationContext)
        createChannel()
        val n = buildNotification(this, CpdailyManager.ui.value.statusText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
        CpdailyManager.setServiceRunning(true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (loop?.isActive != true) {
            loop = scope.launch { runLoop() }
        }
        return START_STICKY
    }

    private suspend fun runLoop() {
        while (currentCoroutineContext().isActive) {
            val cfg = CpdailyManager.config()
            if (!cfg.autoEnabled) break
            val waitMs = try {
                CpdailyManager.autoTick()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "自动查寝调度异常：${e.message}")
                CpdailyManager.reportServiceError("调度异常：${e.message ?: e.javaClass.simpleName}")
                30_000L
            }
            if (waitMs < 0) break
            updateNotification(CpdailyManager.ui.value.statusText)
            delay(waitMs)
        }
        stopSelf()
    }

    private fun updateNotification(text: String) {
        runCatching {
            getSystemService(NotificationManager::class.java)?.notify(
                NOTIF_ID, buildNotification(this, text.ifBlank { "自动查寝运行中" }),
            )
        }
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(CHANNEL_ID, "今日校园自动查寝", NotificationManager.IMPORTANCE_LOW)
        ch.description = "查寝时段内自动签到，常驻显示当前调度状态"
        ch.setShowBadge(false)
        nm.createNotificationChannel(ch)
    }

    override fun onDestroy() {
        loop?.cancel()
        scope.cancel()
        CpdailyManager.setServiceRunning(false)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "Cpdaily"
        private const val CHANNEL_ID = "ptu_cpdaily_auto"
        private const val NOTIF_ID = 4402

        private fun buildNotification(ctx: Context, text: String): Notification {
            val intent = Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("route", "cpdaily")
            }
            val pi = PendingIntent.getActivity(
                ctx, 43, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            return NotifTheme.build(
                ctx = ctx.applicationContext,
                channelId = CHANNEL_ID,
                title = "今日校园自动查寝",
                text = text,
                bigText = text,
                contentIntent = pi,
                ongoing = true,
                silent = true,
                onlyAlertOnce = true,
                autoCancel = false,
                foregroundImmediate = true,
            )
        }

        fun start(ctx: Context) {
            val app = ctx.applicationContext
            runCatching { ContextCompat.startForegroundService(app, Intent(app, CpdailyAutoService::class.java)) }
                .onFailure { Log.w(TAG, "自动查寝服务启动失败：${it.message}") }
        }

        fun stop(ctx: Context) {
            val app = ctx.applicationContext
            runCatching { app.stopService(Intent(app, CpdailyAutoService::class.java)) }
        }

        fun sync(ctx: Context) {
            val app = ctx.applicationContext
            runCatching {
                CpdailyManager.init(app)
                if (CpdailyManager.config().autoEnabled) start(app) else stop(app)
            }
        }
    }
}

/** 开机 / 应用更新后恢复自动查寝前台服务（开关状态持久化在配置里）。 */
class CpdailyBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            CpdailyAutoService.sync(context)
        }
    }
}
