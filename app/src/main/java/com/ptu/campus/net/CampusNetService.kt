package com.ptu.campus.net

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.ptu.campus.MainActivity
import com.ptu.campus.data.Crypto
import com.ptu.campus.data.NetConfig
import com.ptu.campus.data.Repository
import com.ptu.campus.notify.NotifTheme
import com.ptu.campus.util.CampusNetClient
import com.ptu.campus.net.CampusNetPortal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 守护服务与界面共享的运行时状态（同进程内 Compose 直接读取即可刷新）。 */
object CampusNetRuntime {
    var running by mutableStateOf(false)
    var status by mutableStateOf("守护未运行")
    var lastCheckAt by mutableStateOf(0L)
    var attemptCount by mutableStateOf(0)
    var successCount by mutableStateOf(0)
    /** 联网后被强制门户劫持时，探测到的认证页地址（空 = 未检测到）。 */
    var portalUrl by mutableStateOf("")
    /** 最近一次门户探测方式说明（调试/展示）。 */
    var portalVia by mutableStateOf("")
}

/**
 * 校园网后台守护：
 * - 监听 Wi-Fi 网络变化（ConnectivityManager.NetworkCallback，仅 TRANSPORT_WIFI）；
 * - Wi-Fi 已连接但系统判定未认证（NET_CAPABILITY_VALIDATED 缺失）时，用 Keystore 解出的账号密码
 *   调 CampusNetClient.login 提交 Dr.COM a79 表单；
 * - 开启「后台自动守护」时按 checkIntervalSec 周期复检，掉线后自动重连；只开「自动认证」时
 *   失败后等待下一次网络事件，不空转重试。
 * 前台服务常驻通知，Android 8+ 后台执行限制下仍可运行。
 */
class CampusNetService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var loop: Job? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var cm: ConnectivityManager? = null
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var lastThemeKey: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        cm = getSystemService(ConnectivityManager::class.java)
        createChannel()
        val n = buildNotification("守护已启动")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, n)
        }
        CampusNetRuntime.running = true
        CampusNetRuntime.status = "守护已启动，等待网络状态…"
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                wake.trySend(Unit)
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                wake.trySend(Unit)
            }

            override fun onLost(network: Network) {
                wake.trySend(Unit)
            }
        }
        callback = cb
        runCatching {
            cm?.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build(),
                cb,
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (loop?.isActive != true) {
            loop = scope.launch { runLoop() }
        }
        return START_STICKY
    }

    private suspend fun runLoop() {
        // 连续失败计数：只开「自动认证」时不再无限等网络事件，而是按 5/15/30/60 秒退避重试。
        // 旧实现失败一次就 `withTimeoutOrNull(Long.MAX_VALUE)` 死等，热点抖动、DHCP 慢、
        // 认证页偶发 502 都会让守护整晚不再尝试——这是「校园网不会自动连」的第二号原因。
        var failStreak = 0
        // 本轮是否刚刚认证成功：下一轮开头催系统复检一次联网状态。
        var justAuthenticated = false
        while (currentCoroutineContext().isActive) {
            val cfg = Repository(this).load().net
            if (!cfg.autoLogin && !cfg.backgroundGuard) break
            refreshIfThemeChanged()
            // 必须看「Wi-Fi 这张网」而不是 activeNetwork：开着移动数据时 activeNetwork 常常是蜂窝，
            // 旧写法据此判成「未连接 Wi-Fi」，校园网根本没被认证过——这是「不会自动连」的第三号原因。
            val wifiNet = cm?.let { c ->
                val active = c.activeNetwork
                if (c.getNetworkCapabilities(active)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                    active
                } else {
                    @Suppress("DEPRECATION")
                    c.allNetworks.firstOrNull { n ->
                        c.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
                    }
                }
            }
            val caps = wifiNet?.let { n -> cm?.getNetworkCapabilities(n) }
            val onWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            val now = System.currentTimeMillis()

            if (!onWifi) {
                update("未连接 Wi-Fi，等待接入校园网", now)
                failStreak = 0
            } else if (validated) {
                update("Wi-Fi 已认证，网络正常", now)
                failStreak = 0
                if (CampusNetRuntime.portalUrl.isNotBlank()) {
                    CampusNetRuntime.portalUrl = ""
                    notifyPortal("", "", clear = true)
                }
            } else {
                val ssid = withContext(Dispatchers.IO) { CampusNetClient.wifiSsid(this@CampusNetService) }
                val ssidHit = CampusNetClient.matchesSsid(ssid, cfg.ssidKeyword)
                // 联网后被强制门户（Captive Portal）劫持：访问联网校验地址看是否被 302 到认证页，拿到真实认证页地址。
                val captive = withContext(Dispatchers.IO) { CampusNetClient.detectCaptivePortal(this@CampusNetService, cfg) }
                val detected = captive.portalUrl.trim()
                val previousPortal = CampusNetRuntime.portalUrl
                CampusNetRuntime.portalUrl = detected
                CampusNetRuntime.portalVia = captive.via
                val portalReachable = if (captive.captive && detected.isNotBlank()) true else if (!ssidHit) {
                    withContext(Dispatchers.IO) { CampusNetClient.probe(this@CampusNetService, cfg).ok }
                } else true
                if (!captive.captive && !ssidHit && !portalReachable) {
                    update("Wi-Fi「${ssid ?: "未知"}」不是校园网（关键字 ${cfg.ssidKeyword}），跳过自动认证", now)
                } else if (!captive.captive && !portalReachable) {
                    // 已连 Wi-Fi 但未通过联网校验，也探测不到强制门户：多半是刚连上还在 DHCP / 系统校验中。
                    // 计入失败退避，5/15/30/60 秒后再探，而不是死等网络事件。
                    failStreak++
                    update("Wi-Fi 已连接但尚未通过联网校验，未探测到强制认证页（${captive.via}），${CampusNetPortal.backoffMs(failStreak) / 1000}s 后重试", now)
                } else {
                    // 优先用探测到的认证页地址提交；探测不到才用配置里的固定地址。
                    val effective = if (detected.isNotBlank()) cfg.copy(portalUrl = detected) else cfg
                    if (captive.captive && detected.isNotBlank()) {
                        update("检测到强制认证页：$detected（${captive.via}）", now)
                    }
                    val pwd = Crypto.decrypt(cfg.passwordEnc)
                    if (cfg.account.isBlank() || pwd.isBlank()) {
                        // 没有保存账号密码：发通知让用户打开认证页手动认证
                        notifyPortal(detected.ifBlank { effective.portalUrl }, "已连校园网但尚未认证：点此打开认证页登录")
                        update("已连校园网但尚未认证：缺少账号或密码，请点通知打开认证页手动登录", now)
                    } else {
                        update("检测到校园网未认证（${ssid ?: "认证页可达"}），正在提交认证…", now)
                        val res = withContext(Dispatchers.IO) { CampusNetClient.login(this@CampusNetService, effective, pwd) }
                        CampusNetRuntime.attemptCount++
                        if (res.ok) {
                            CampusNetRuntime.successCount++
                            failStreak = 0
                            justAuthenticated = true
                            CampusNetRuntime.portalUrl = ""
                            notifyPortal("", "", clear = true)
                        } else {
                            failStreak++
                            // 自动提交失败：发通知引导用户在 WebView 里完成认证页（可能带滑块/短信/二次确认）
                            // 只在首次失败或换了认证页时提醒，避免每分钟一条。
                            if (failStreak == 1 || previousPortal != detected) {
                                notifyPortal(detected.ifBlank { effective.portalUrl }, "自动认证未通过，点此打开认证页完成登录")
                            }
                        }
                        val at = System.currentTimeMillis()
                        update(res.title + " · " + res.detail, at)
                        // 失败后一律走退避重试（即使只开了「自动认证」）：网络事件可能不再来。
                        // 成功则回到「等网络事件」的安静状态。
                    }
                }
            }

            val intervalMs = cfg.checkIntervalSec.coerceIn(10, 300) * 1000L
            val waitMs = when {
                cfg.backgroundGuard -> intervalMs
                failStreak > 0 -> CampusNetPortal.backoffMs(failStreak)
                // 刚认证成功：3 秒后再看一次，确认 VALIDATED 真的补上了。
                justAuthenticated -> 3_000L
                else -> Long.MAX_VALUE
            }
            withTimeoutOrNull(waitMs) { wake.receive() }

            // 上一轮刚认证成功：本轮要求系统立即复检联网状态。VALIDATED 由系统异步刷新，
            // 不催一次的话通知栏会一直停在「未认证」，用户以为没连上又去点一次。
            if (justAuthenticated) {
                justAuthenticated = false
                wifiNet?.let { n -> runCatching { cm?.reportNetworkConnectivity(n, true) } }
            }
        }
        stopSelf()
    }

    private fun update(text: String, at: Long) {
        CampusNetRuntime.status = text
        CampusNetRuntime.lastCheckAt = at
        lastThemeKey = themeKey(this)
        runCatching { getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, buildNotification(text)) }
    }

    private fun themeKey(ctx: Context): String {
        val t = NotifTheme.resolve(ctx)
        return t.style + "|" + t.dark
    }

    /** 跟随系统深浅色时，系统切换深色模式后下一轮检查即重绘常驻通知。 */
    private fun refreshIfThemeChanged() {
        if (!CampusNetRuntime.running) return
        val key = themeKey(this)
        if (key != lastThemeKey) {
            lastThemeKey = key
            runCatching {
                getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, buildNotification(CampusNetRuntime.status.ifBlank { "守护运行中" }))
            }
        }
    }

    /**
     * 认证页通知：联网后被强制门户拦下时弹出，点击直接在应用内 WebView 打开探测到的认证页地址
     * （MainActivity 收到 route=portal + portal_url 后跳转 WebLoginScreen(PORTAL, url)）。
     */
    private fun notifyPortal(portalUrl: String, text: String, clear: Boolean = false) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (clear || portalUrl.isBlank()) {
            runCatching { nm.cancel(PORTAL_NOTIF_ID) }
            return
        }
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("route", "portal")
            putExtra("portal_url", portalUrl)
        }
        val pi = PendingIntent.getActivity(
            this, 2, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        ensurePortalChannel()
        val n = NotifTheme.build(
            ctx = this,
            channelId = PORTAL_CHANNEL_ID,
            title = "校园网需要认证",
            text = text,
            bigText = "$text\n认证页：$portalUrl",
            contentIntent = pi,
            priority = NotificationCompat.PRIORITY_HIGH,
            category = NotificationCompat.CATEGORY_EVENT,
            action = "打开认证页" to pi,
            autoCancel = true,
        )
        runCatching { nm.notify(PORTAL_NOTIF_ID, n) }
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(CHANNEL_ID, "校园网自动认证守护", NotificationManager.IMPORTANCE_LOW)
        ch.setShowBadge(false)
        nm.createNotificationChannel(ch)
    }

    /** 强制门户提醒用高优先级渠道：联网后立刻弹出，带「打开认证页」动作。 */
    private fun ensurePortalChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(PORTAL_CHANNEL_ID) == null) {
            val ch = NotificationChannel(PORTAL_CHANNEL_ID, "校园网需要认证提醒", NotificationManager.IMPORTANCE_HIGH)
            ch.description = "检测到联网后被强制认证页拦截时提醒，点击直接打开认证页"
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification = buildNotification(this, text)

    override fun onDestroy() {
        callback?.let { cb -> runCatching { cm?.unregisterNetworkCallback(cb) } }
        loop?.cancel()
        scope.cancel()
        CampusNetRuntime.running = false
        CampusNetRuntime.status = "守护未运行"
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "ptu_net_guard"
        private const val PORTAL_CHANNEL_ID = "ptu_net_portal"
        private const val NOTIF_ID = 4301
        private const val PORTAL_NOTIF_ID = 4303

        private fun buildNotification(ctx: Context, text: String): Notification {
            val intent = Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("route", "campusnet")
            }
            val pi = PendingIntent.getActivity(
                ctx, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            return NotifTheme.build(
                ctx = ctx,
                channelId = CHANNEL_ID,
                title = "校园网自动守护",
                text = text,
                contentIntent = pi,
                ongoing = true,
                silent = true,
                onlyAlertOnce = true,
                autoCancel = false,
                foregroundImmediate = true,
            )
        }

        /** 主题切换后立即按新主题重绘常驻守护通知（服务未运行时不动）。 */
        fun refreshTheme(ctx: Context) {
            if (!CampusNetRuntime.running) return
            val text = CampusNetRuntime.status.ifBlank { "守护运行中" }
            runCatching { ctx.getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, buildNotification(ctx.applicationContext, text)) }
        }

        /** 按配置启动或停止守护：autoLogin 或 backgroundGuard 任一开启即运行。 */
        fun sync(ctx: Context, cfg: NetConfig) {
            val app = ctx.applicationContext
            if (cfg.autoLogin || cfg.backgroundGuard) start(app) else stop(app)
        }

        fun start(ctx: Context) {
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, CampusNetService::class.java)) }
        }

        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, CampusNetService::class.java)) }
        }
    }
}
