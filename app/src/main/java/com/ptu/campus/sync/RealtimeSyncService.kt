package com.ptu.campus.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.ptu.campus.MainActivity
import com.ptu.campus.data.Repository
import com.ptu.campus.net.JwClient
import com.ptu.campus.notify.NotifTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/** 实时同步开关 / 间隔（SharedPreferences `ptu_realtime_sync`）。 */
object RealtimeSync {
    const val PREFS = "ptu_realtime_sync"
    const val KEY_ENABLED = "enabled"
    const val KEY_INTERVAL_SEC = "interval_sec"
    const val DEFAULT_INTERVAL_SEC = 60

    fun isEnabled(ctx: Context): Boolean = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    fun intervalSec(ctx: Context): Int = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_INTERVAL_SEC, DEFAULT_INTERVAL_SEC).coerceIn(15, 600)

    /** 各数据源的轮询周期（秒）：学习通 = 基础间隔；教务 = 2×；水电 = 5×（最低 300s）；快递 = 2×。 */
    data class Cadence(val cxSec: Int, val jwSec: Int, val wxSec: Int, val parcelSec: Int)

    fun cadence(ctx: Context): Cadence {
        val base = intervalSec(ctx)
        return Cadence(cxSec = base, jwSec = base * 2, wxSec = (base * 5).coerceAtLeast(300), parcelSec = base * 2)
    }

    fun setEnabled(ctx: Context, on: Boolean) {
        val app = ctx.applicationContext
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, on).apply()
        if (on) RealtimeSyncService.start(app) else RealtimeSyncService.stop(app)
    }

    fun setIntervalSec(ctx: Context, sec: Int) {
        val app = ctx.applicationContext
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_INTERVAL_SEC, sec.coerceIn(15, 600)).apply()
    }
}

/** 实时同步运行时状态：服务写，界面读；数据写盘后通知 ViewModel 重载。 */
object RealtimeState {
    var running by mutableStateOf(false)
    var lastTickAt by mutableStateOf(0L)
    var lastText by mutableStateOf("")
    var roundCount by mutableStateOf(0)
    /** 本轮各源耗时（毫秒），键为「学习通 / 正方教务 / 完美校园 / 快递物流」。 */
    var lastDurations by mutableStateOf<Map<String, Long>>(emptyMap())
    internal val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun addListener(l: () -> Unit) { listeners.addIfAbsent(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    internal fun notifyDataChanged() {
        listeners.forEach { runCatching { it() } }
    }
}

/**
 * 实时同步前台服务：Wi-Fi / 移动网络已通过系统联网校验（NET_CAPABILITY_VALIDATED）时，
 * 按各自周期轮询四个数据源并把结果写回 Repository，写完立刻通知界面重载。
 *  - 学习通：每 baseSec（默认 60s）作业 + 考试 + 截止时间（详情页有本地缓存）
 *  - 正方教务：每 2×baseSec 课表 + 考试
 *  - 完美校园水电：每 5×baseSec（最低 300s）读数 / 充值 / 日用量
 *  - 快递物流：每 2×baseSec 账号列表 + 在途轨迹
 * 前台服务类型 specialUse（Android 14+），不受 Android 15 dataSync 6 小时限制；常驻低优先级通知。
 */
class RealtimeSyncService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var loop: Job? = null
    private val lastRun = HashMap<String, Long>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val n = buildNotification("实时同步已启动")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
        RealtimeState.running = true
        RealtimeState.lastText = "实时同步已启动，等待联网…"
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (loop?.isActive != true) loop = scope.launch { runLoop() }
        return START_STICKY
    }

    private suspend fun runLoop() {
        val app = applicationContext
        while (currentCoroutineContext().isActive) {
            if (!RealtimeSync.isEnabled(app)) break
            refreshIfThemeChanged()
            val cm = getSystemService(ConnectivityManager::class.java)
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            // 只要系统给了 INTERNET 能力就尝试同步：校园网认证前通常也带 INTERNET（只是被强制门户劫持），
            // 部分设备/模拟器永远不给 VALIDATED；单源失败会按源回报，不会卡死在「等待联网」。
            val online = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            if (!online) {
                setText("等待联网（当前无可用网络）")
                delay(5_000L)
                continue
            }
            val cad = RealtimeSync.cadence(app)
            val now = System.currentTimeMillis()
            val due = ArrayList<Pair<String, Long>>() // source key, cadence ms
            if (isDue("cx", now, cad.cxSec * 1000L)) due.add("cx" to cad.cxSec * 1000L)
            if (isDue("jw", now, cad.jwSec * 1000L)) due.add("jw" to cad.jwSec * 1000L)
            if (isDue("wx", now, cad.wxSec * 1000L)) due.add("wx" to cad.wxSec * 1000L)
            if (isDue("parcel", now, cad.parcelSec * 1000L)) due.add("parcel" to cad.parcelSec * 1000L)
            if (due.isEmpty()) {
                delay(1_500L)
                continue
            }
            val durations = LinkedHashMap<String, Long>()
            val parts = ArrayList<String>()
            for ((key, _) in due) {
                lastRun[key] = System.currentTimeMillis()
                val t0 = System.currentTimeMillis()
                val res = withContext(Dispatchers.IO) {
                    runCatching { AutoSync.runAll(app, only = key) }.getOrElse {
                        Log.w(AutoSync.TAG, "realtime $key failed: ${it.message}")
                        emptyList()
                    }
                }
                val cost = System.currentTimeMillis() - t0
                val r = res.firstOrNull() ?: continue
                if (r.message.contains("跳过")) continue
                durations[r.source] = cost
                parts.add("${r.source} ${if (r.ok) "✓" else "✗"} ${r.message}（${cost}ms）")
            }
            val at = System.currentTimeMillis()
            RealtimeState.lastTickAt = at
            RealtimeState.roundCount++
            RealtimeState.lastDurations = durations
            if (parts.isNotEmpty()) {
                setText("实时同步 " + SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date(at)) + " · " + parts.joinToString("；"))
                RealtimeState.notifyDataChanged()
            } else {
                setText("实时同步运行中 · 上次检查 " + SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date(at)) + "（各源未登录或无需更新）")
            }
            delay(1_500L)
        }
        stopSelf()
    }

    private fun isDue(key: String, now: Long, periodMs: Long): Boolean {
        val last = lastRun[key] ?: 0L
        return last == 0L || now - last >= periodMs
    }

    private fun setText(text: String) {
        RealtimeState.lastText = text
        lastThemeKey = themeKey(this)
        runCatching { getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, buildNotification(text)) }
    }

    /** 跟随系统深浅色时，系统切换深色模式后下一次轮询即重绘通知。 */
    private fun themeKey(ctx: Context): String {
        val t = NotifTheme.resolve(ctx)
        return t.style + "|" + t.dark
    }

    private fun refreshIfThemeChanged() {
        if (!RealtimeState.running) return
        val key = themeKey(this)
        if (key != lastThemeKey) {
            setText(RealtimeState.lastText.ifBlank { "实时同步运行中" })
        }
    }

    private var lastThemeKey: String = ""

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(CHANNEL_ID, "校园数据实时同步", NotificationManager.IMPORTANCE_LOW)
        ch.setShowBadge(false)
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(text: String): Notification = buildNotification(this, text)

    override fun onDestroy() {
        loop?.cancel()
        scope.cancel()
        RealtimeState.running = false
        RealtimeState.lastText = "实时同步未运行"
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "ptu_realtime_sync"
        private const val NOTIF_ID = 4302

        private fun buildNotification(ctx: Context, text: String): Notification {
            val intent = Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(ctx, 1, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            return NotifTheme.build(
                ctx = ctx,
                channelId = CHANNEL_ID,
                title = "校园数据实时同步",
                text = text,
                contentIntent = pi,
                ongoing = true,
                silent = true,
                onlyAlertOnce = true,
                autoCancel = false,
                foregroundImmediate = true,
            )
        }

        /** 主题切换后立即按新主题重绘常驻通知（服务未运行时不动）。 */
        fun refreshTheme(ctx: Context) {
            if (!RealtimeState.running) return
            val text = RealtimeState.lastText.ifBlank { "实时同步运行中" }
            runCatching { ctx.getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, buildNotification(ctx.applicationContext, text)) }
        }

        fun start(ctx: Context) {
            val app = ctx.applicationContext
            runCatching { ContextCompat.startForegroundService(app, Intent(app, RealtimeSyncService::class.java)) }
                .onFailure { Log.w(AutoSync.TAG, "realtime start failed: ${it.message}") }
        }

        fun stop(ctx: Context) {
            val app = ctx.applicationContext
            runCatching { app.stopService(Intent(app, RealtimeSyncService::class.java)) }
        }

        /** 进程启动时调用：开关打开则拉起服务，否则确保已停止。 */
        fun sync(ctx: Context) {
            if (RealtimeSync.isEnabled(ctx)) start(ctx) else stop(ctx)
        }
    }
}
