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
    /** 本机在校园网里的 IPv4（认证参数 `wlan_user_ip` 就是它）；空 = 取不到，认证必然失败。 */
    var localIp by mutableStateOf("")
    /** 最近一次认证成功的时刻（0 = 本次守护期间还没成功过）。 */
    var authenticatedAt by mutableStateOf(0L)
    /** 最近一次认证成功后，校园网还能维持的时长（毫秒）；界面上用来显示「还剩多久到期」。 */
    var sessionTtlMs by mutableStateOf(0L)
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
        // 本机 IP 被 AC 判成「已被占用」：同一个 IP 上继续提交只会不断触发风控，
        // 这种失败必须等用户断开重连（换 IP），不能高频重试。
        var ipConflict = false
        // 上次看到的 Wi-Fi 网络：切换（换 AP / 换网段）后 IP 与旧会话全部作废。
        var lastNetworkKey = ""
        while (currentCoroutineContext().isActive) {
            val cfg = Repository(this).load().net
            if (!cfg.autoLogin && !cfg.backgroundGuard) break
            refreshIfThemeChanged()
            // 必须看「Wi-Fi 这张网」而不是 activeNetwork：开着移动数据时 activeNetwork 常常是蜂窝，
            // 旧写法据此判成「未连接 Wi-Fi」，校园网根本没被认证过——这是「不会自动连」的第三号原因。
            // 并且要按「可用性」挑（VALIDATED > INTERNET > 已连接），不是随便取第一个 Wi-Fi。
            val wifiNet = CampusNetClient.wifiNetworks(this).firstOrNull()
            val caps = wifiNet?.let { n -> cm?.getNetworkCapabilities(n) }
            val onWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            val now = System.currentTimeMillis()

            val netKey = wifiNet?.toString().orEmpty()
            if (netKey != lastNetworkKey) {
                // 换网（换 AP / 换网段 / 重连）后旧 IP 与旧会话都作废，退避与宽限一起清零。
                lastNetworkKey = netKey
                failStreak = 0
                ipConflict = false
                justAuthenticated = false
            }

            if (!onWifi) {
                update("未连接 Wi-Fi，等待接入校园网", now)
                failStreak = 0
                ipConflict = false
                CampusNetRuntime.localIp = ""
            } else if (validated) {
                update("Wi-Fi 已认证，网络正常", now)
                failStreak = 0
                ipConflict = false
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
                // 本机 IP 是认证参数里最容易错、也最难自己看出来的一项：每次探测都刷新并展示。
                val ip = withContext(Dispatchers.IO) {
                    CampusNetClient.localIp(this@CampusNetService, detected.ifBlank { cfg.portalUrl })
                }
                CampusNetRuntime.localIp = ip
                // AC 上的会话通常能撑很久（上游脚本标注 24 小时）。校园网的
                // NET_CAPABILITY_VALIDATED 长期为 false 是**常态**（系统 DNS 探测被学校拦掉），
                // 所以不能每轮都重新提交认证——那会把刚生效的会话踢掉，表现成
                // 「能上一会儿，然后一直断」。成功后的宽限期内不主动重登。
                val sinceAuth = if (CampusNetRuntime.authenticatedAt > 0L) now - CampusNetRuntime.authenticatedAt else Long.MAX_VALUE
                val inGrace = sinceAuth < CampusNetRuntime.sessionTtlMs
                val portalReachable = if (captive.captive && detected.isNotBlank()) true else if (!ssidHit) {
                    withContext(Dispatchers.IO) { CampusNetClient.probe(this@CampusNetService, cfg).ok }
                } else true
                if (!captive.captive && !ssidHit && !portalReachable) {
                    update("Wi-Fi「${ssid ?: "未知"}」不是校园网（关键字 ${cfg.ssidKeyword}），跳过自动认证", now)
                } else if (ip.isBlank()) {
                    // 没有本机 IP 就提交认证，AC 只会回「IP 被占用」，连错几次就把账号送进风控。
                    // 与其盲目提交，不如明确告诉用户怎么拿到 IP。
                    failStreak++
                    update(
                        "已连校园网但取不到本机内网 IP（关闭移动数据/代理后断开 Wi-Fi 重连），" +
                            "${CampusNetPortal.backoffMs(failStreak) / 1000}s 后重试",
                        now,
                    )
                } else if (!captive.captive && !portalReachable) {
                    // 已连 Wi-Fi 但未通过联网校验，也探测不到强制门户：多半是刚连上还在 DHCP / 系统校验中。
                    // 计入失败退避，5/15/30/60 秒后再探，而不是死等网络事件。
                    failStreak++
                    update("Wi-Fi 已连接但尚未通过联网校验，未探测到强制认证页（${captive.via}），${CampusNetPortal.backoffMs(failStreak) / 1000}s 后重试", now)
                } else if (inGrace) {
                    // 会话有效期内不重登，只报告状态（等 AC 自己掉线或系统 VALIDATED 补齐）。
                    val leftMin = (CampusNetRuntime.sessionTtlMs - sinceAuth) / 60_000L
                    update("已认证（本机 IP $ip，会话剩余约 ${leftMin} 分钟），等待系统复检…", now)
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
                        update("检测到校园网未认证（${ssid ?: "认证页可达"} · 本机 IP $ip），正在提交认证…", now)
                        val out = withContext(Dispatchers.IO) { CampusNetClient.attempt(this@CampusNetService, effective, pwd) }
                        val res = out.res
                        CampusNetRuntime.attemptCount++
                        if (res.ok) {
                            CampusNetRuntime.successCount++
                            failStreak = 0
                            ipConflict = false
                            justAuthenticated = true
                            CampusNetRuntime.authenticatedAt = System.currentTimeMillis()
                            CampusNetRuntime.sessionTtlMs = SESSION_GRACE_MS
                            CampusNetRuntime.portalUrl = ""
                            notifyPortal("", "", clear = true)
                        } else {
                            failStreak++
                            // 「账号在别的设备在线」与「IP 被占用」都不是重试能解决的：
                            // 前者要用户去自助服务下线，后者要断开重连换 IP。
                            if (out.staleSession) CampusNetRuntime.authenticatedAt = 0L
                            if (CampusNetPortal.looksIpConflict(res.detail)) ipConflict = true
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
                // IP 被占用：重试同一个 IP 没有意义，等用户断开重连（网络事件）或 60 秒后再看。
                ipConflict -> 60_000L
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
        // 会话宽限只属于本次守护：服务停了再起时应重新探一次，而不是沿用旧时间戳。
        CampusNetRuntime.authenticatedAt = 0L
        CampusNetRuntime.sessionTtlMs = 0L
        super.onDestroy()
    }

    companion object {
        /**
         * 认证成功后的会话宽限期：这段时间内即使系统仍报「未通过联网校验」，守护也**不再**提交认证。
         *
         * 为什么必须有它：校园网的 `NET_CAPABILITY_VALIDATED` 长期为 false（系统探测用的那几个
         * 域名被学校 DNS 拦掉），旧逻辑于是每 30 秒重登一次，每次把上一次刚生效的会话踢掉——
         * 用户看到的就是「显示认证成功但网还是断的」。Dr.COM 会话按上游脚本标注能用 24 小时，
         * 这里取 8 分钟：足够覆盖正常用网间隙，又能在真掉线后及时重登。
         */
        private const val SESSION_GRACE_MS = 8 * 60 * 1000L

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
