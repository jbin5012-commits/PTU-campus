package com.ptu.campus.wanxiao.qr

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class WanxiaoAutoUiState(
    val hasAccount: Boolean = false,
    val maskedPhone: String = "",
    val enabled: Boolean = false,
    val busy: Boolean = false,
    val status: String = "使用本人手机号独立登录，不读取官方登录态",
    val lastSuccessMs: Long? = null,
    val nextRenewAtMs: Long? = null,
)

/**
 * 自研 App 的独立账号/在线续期协调器。会话只保存在加密保险库与内存；
 * 动态码密钥由独立 TSM 会话在内存中换取，随即交给不落盘的 LocalCodeStore。
 * 所有阻塞网络操作都在 IO 调度器，互斥锁避免重复短信或并发刷新覆盖新材料。
 */
object WanxiaoAutoManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(WanxiaoAutoUiState())
    val state: StateFlow<WanxiaoAutoUiState> = _state.asStateFlow()
    private lateinit var app: Context
    private lateinit var vault: WanxiaoAccountVault
    @Volatile
    private var account: WanxiaoAutonomousAccount? = null
    private var enabled = false
    private var initialized = false
    private var deviceId = ""
    private var failures = 0
    private var nextRenewAtMs = 0L
    private var lastSuccessMs: Long? = null
    private val mutex = Mutex()
    private val auth = WanxiaoIndependentAuth()

    private const val PREFS = "wanxiao_autonomous_settings"
    private const val KEY_DEVICE = "login_device_id"
    private const val KEY_ENABLED = "auto_renew_enabled"
    private const val RENEW_INTERVAL_MS = 15L * 60L * 1000L
    private const val RETRY_BASE_MS = 15_000L
    private const val RETRY_MAX_MS = 5L * 60L * 1000L

    /** 在 Application.onCreate 调用；只读本地保险库，不做网络请求。 */
    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        app = context.applicationContext
        vault = WanxiaoAccountVault(app)
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        deviceId = prefs.getString(KEY_DEVICE, "")?.takeIf { UUID_PATTERN.matches(it) } ?: UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_DEVICE, it).apply()
        }
        account = vault.load()
        enabled = account != null && prefs.getBoolean(KEY_ENABLED, false)
        if (account == null) enabled = false
        initialized = true
        _state.value = WanxiaoAutoUiState(
            hasAccount = account != null, maskedPhone = account?.maskedPhone().orEmpty(), enabled = enabled,
            status = when {
                account == null -> "使用本人手机号独立登录，不读取官方登录态"
                enabled -> "正在启动独立续期…"
                else -> "独立账号已保存，自动续期已暂停"
            },
        )
        if (enabled) startService()
    }

    fun isEnabled(): Boolean = enabled && account != null

    /**
     * 仅内存可见的独立会话，供水电、一卡通、云缴费等本应用接口使用。
     * 不要写入日志、界面或未加密的持久化存储。
     */
    fun currentSession(): String? = account?.session?.takeIf { it.isNotBlank() }

    /** 独立账号对应的校园卡账户号（水电缴费账户 / 一卡通 outid）。 */
    fun currentOutId(): String = account?.outId.orEmpty()

    fun hasAccount(): Boolean = account != null

    /** 首次成功同步水电后记住账户号，之后自动使用；只更新档案，不触碰会话。 */
    fun rememberOutId(raw: String) {
        val id = raw.trim()
        if (id.isEmpty() || id.length > 32 || !id.all { it in '0'..'9' }) return
        scope.launch {
            mutex.withLock {
                val current = account ?: return@withLock
                if (current.outId == id) return@withLock
                val updated = current.copy(outId = id)
                if (vault.save(updated)) account = updated
            }
        }
    }

    suspend fun sendSms(rawPhone: String): Result<Unit> = withContextIo {
        val phone = normalizePhone(rawPhone)
        mutex.withLock {
            _state.update { it.copy(busy = true, status = "正在请求短信验证码…") }
            try {
                val r = auth.sendSms(phone, deviceId)
                if (r.accepted) {
                    _state.update { it.copy(busy = false, status = "验证码已发送，请查看本人手机短信") }
                    Result.success(Unit)
                } else {
                    val msg = "验证码请求未通过" + if (r.message.isBlank()) "" else "：${r.message}"
                    _state.update { it.copy(busy = false, status = msg) }
                    Result.failure(WanxiaoAuthException(msg))
                }
            } catch (e: Exception) {
                val msg = safeAuthError(e, "验证码请求失败")
                _state.update { it.copy(busy = false, status = msg) }
                Result.failure(Exception(msg))
            }
        }
    }

    /** 登录并安全保存账号；之后立即尝试一次真实独立取料。 */
    suspend fun login(rawPhone: String, rawCode: String): Result<Unit> = withContextIo {
        val phone = normalizePhone(rawPhone)
        val code = rawCode.trim()
        mutex.withLock {
            _state.update { it.copy(busy = true, status = "正在独立验证短信并建立会话…") }
            try {
                val result = auth.login(phone, code, deviceId)
                val mapped = WanxiaoAutonomousAccount.fromLogin(phone, deviceId, result)
                if (mapped == null) {
                    val msg = "登录成功，但账号没有可用的已绑定校园卡档案"
                    _state.update { it.copy(busy = false, status = msg) }
                    return@withLock Result.failure<Unit>(Exception(msg))
                }
                if (!vault.save(mapped)) {
                    val msg = "登录成功，但本机无法安全保存独立会话"
                    _state.update { it.copy(busy = false, status = msg) }
                    return@withLock Result.failure<Unit>(Exception(msg))
                }
                account = mapped
                enabled = true
                failures = 0
                nextRenewAtMs = 0L
                lastSuccessMs = null
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, true).apply()
                _state.value = WanxiaoAutoUiState(
                    hasAccount = true, maskedPhone = mapped.maskedPhone(), enabled = true, busy = false,
                    status = "独立登录成功，正在同步校园卡并获取本机密钥…",
                )
                startService()
                val renewed = renewLocked()
                if (renewed.isFailure) {
                    // 登录档案已保存；返回成功让界面保持已登录状态并显示可重试的续期错误。
                    Result.success(Unit)
                } else Result.success(Unit)
            } catch (e: Exception) {
                account = null
                enabled = false
                val msg = safeAuthError(e, "独立登录失败")
                _state.update { it.copy(hasAccount = false, busy = false, enabled = false, status = msg) }
                Result.failure(Exception(msg))
            }
        }
    }

    fun setAutoRenew(on: Boolean) {
        scope.launch {
            mutex.withLock {
                if (account == null) return@withLock
                enabled = on
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, on).apply()
                if (on) {
                    failures = 0
                    if (nextRenewAtMs == 0L) nextRenewAtMs = 0L
                    _state.update { it.copy(enabled = true, status = "独立续期已开启") }
                    startService()
                } else {
                    nextRenewAtMs = 0L
                    stopService()
                    _state.update { it.copy(enabled = false, busy = false, status = "自动续期已暂停", nextRenewAtMs = null) }
                }
            }
        }
    }

    suspend fun renewNow(): Result<Unit> = withContextIo {
        mutex.withLock {
            if (account == null) Result.failure(Exception("请先独立登录"))
            else renewLocked()
        }
    }

    /** 前台服务每 5 秒调用；到期或上次失败后按退避时间再续期。 */
    suspend fun backgroundTick() {
        if (!isEnabled()) return
        withContextIo {
            mutex.withLock {
                if (enabled && account != null && System.currentTimeMillis() >= nextRenewAtMs) {
                    renewLocked()
                }
            }
        }
    }

    fun logout() {
        scope.launch {
            mutex.withLock {
                account = null
                enabled = false
                failures = 0
                nextRenewAtMs = 0L
                lastSuccessMs = null
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, false).apply()
                vault.clear()
                WanxiaoLocalCodeStore.clear()
                stopService()
                _state.value = WanxiaoAutoUiState(status = "已退出独立账号并擦除本机密钥与会话")
            }
        }
    }

    /** 仅登录成功时调用；此刻仍持有 mutex。 */
    private suspend fun renewLocked(): Result<Unit> {
        val acc = account ?: return Result.failure(Exception("未登录"))
        _state.update { it.copy(busy = true, status = "正在向 TSM 同步校园卡…") }
        var material: WanxiaoTsmMaterial? = null
        var snr: ByteArray? = null
        try {
            val client = WanxiaoTsmClient(acc.toProfile())
            // 查指纹证明独立会话被接受；同步后必须用服务端返回的新串号取料。
            client.fetchFingerprint().fill(0)
            val sync = client.syncCard()
            snr = sync.snr
            val keyStarted = System.nanoTime()
            val m = client.fetchKey(snr)
            material = m
            val receivedAt = System.currentTimeMillis()
            val rttMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - keyStarted).coerceAtLeast(0L)
            val offset = WanxiaoTsmProtocol.estimateClockOffsetMs(m, receivedAt, rttMs)
            val installed = WanxiaoLocalCodeStore.ingestBytes(m.dKey, m.eKey, snr, m.t3Minutes, offset, receivedAt)
            if (!installed) throw IllegalStateException("TSM 已返回材料，但本机动态码校验未通过")
            val now = System.currentTimeMillis()
            failures = 0
            lastSuccessMs = now
            nextRenewAtMs = now + RENEW_INTERVAL_MS
            val clock = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(now))
            _state.update {
                it.copy(busy = false, enabled = enabled, hasAccount = true, maskedPhone = acc.maskedPhone(),
                    lastSuccessMs = now, nextRenewAtMs = nextRenewAtMs, status = "独立通道运行中 · 上次续期 $clock")
            }
            return Result.success(Unit)
        } catch (e: Exception) {
            failures++
            val now = System.currentTimeMillis()
            val wait = (RETRY_BASE_MS shl (failures - 1).coerceIn(0, 5)).coerceAtMost(RETRY_MAX_MS)
            nextRenewAtMs = now + wait
            val msg = safeRenewError(e)
            _state.update {
                it.copy(busy = false, enabled = enabled, hasAccount = account != null,
                    maskedPhone = account?.maskedPhone().orEmpty(), nextRenewAtMs = nextRenewAtMs, status = msg)
            }
            return Result.failure(Exception(msg))
        } finally {
            material?.dKey?.fill(0)
            material?.eKey?.fill(0)
            snr?.fill(0)
        }
    }

    private fun startService() {
        runCatching { ContextCompat.startForegroundService(app, Intent(app, WanxiaoAutoService::class.java)) }
            .onFailure { _state.update { s -> s.copy(status = "独立续期服务启动失败，请打开应用后重试") } }
    }

    private fun stopService() {
        runCatching { app.stopService(Intent(app, WanxiaoAutoService::class.java)) }
    }

    private fun normalizePhone(raw: String): String {
        val p = raw.trim().replace(" ", "").replace("-", "")
        if (!Regex("\\+?\\d{6,16}").matches(p)) throw WanxiaoAuthException("请输入格式正确的手机号")
        return p
    }

    private fun safeAuthError(e: Exception, fallback: String): String = when (e) {
        is WanxiaoAuthException -> e.message?.take(160) ?: fallback
        else -> "$fallback（${e.javaClass.simpleName}）"
    }

    private fun safeRenewError(e: Exception): String = when (e) {
        is WanxiaoTsmRemoteException -> when (e.code) {
            "800122006" -> "独立会话已过期，请重新获取短信验证码登录"
            "110001" -> "TSM 卡信息异常（110001）；已启用同步但暂未取到密钥，稍后自动重试"
            else -> "TSM 拒绝请求（${e.code.take(24)}）"
        }
        is IllegalStateException -> e.message?.take(120) ?: "独立续期失败"
        else -> "独立续期失败（${e.javaClass.simpleName}）"
    }

    private suspend fun <T> withContextIo(block: suspend () -> T): T = kotlinx.coroutines.withContext(Dispatchers.IO) { block() }

    private val UUID_PATTERN = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
}
