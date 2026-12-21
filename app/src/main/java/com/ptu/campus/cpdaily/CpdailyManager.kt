package com.ptu.campus.cpdaily

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.ptu.campus.data.Crypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

data class CpdailyCycleResult(
    val alive: Boolean?,
    val total: Int,
    val done: Int,
    val msg: String,
)

data class CpdailySnapshot(
    val alive: Boolean?,
    val code: String,
    val tasks: List<CpdailyTaskItem>,
    val base: String,
    val at: Long,
    val error: String = "",
)

/**
 * 今日校园模块的大脑（进程内单例）。
 * - 凭据：Keystore 加密密码；cookie 支持 IAP 密码登录或手动导入，服务端续签自动落盘
 * - 任务：当天任务 → 详情 → 围栏坐标 → 照片池 LRU → first_v4 加密提交
 * - 调度：时段内轮询、窗口前预热（只读）、失败分类退避、签完即休眠、窗口结束记录漏签
 * UI（CpdailyViewModel）与前台服务（CpdailyAutoService）共用同一状态流。
 */
object CpdailyManager {
    private const val TAG = "Cpdaily"
    private const val TTL_MS = 8000L
    private const val SMS_RESEND_MS = 60_000L
    private val _ui = MutableStateFlow(CpdailyUiState())
    val ui: StateFlow<CpdailyUiState> = _ui.asStateFlow()

    private lateinit var app: Context
    private lateinit var store: CpdailyStore
    @Volatile private var initialized = false
    @Volatile private var client: CpdailyClient? = null
    private var loginSession: CpdailyLoginSession? = null
    private val cycleMutex = Mutex()
    /** 图形码、密码提交、短信发送与短信登录共用一把门闩：禁止并发 prepare 和重复提交。 */
    private val loginMutex = Mutex()
    @Volatile private var lastSnapshot: CpdailySnapshot? = null
    @Volatile private var wasInWindow = false

    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val wakeFmt = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.US)
    private val clockFmt = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)

    @Synchronized
    fun init(ctx: Context) {
        if (initialized) return
        app = ctx.applicationContext
        store = CpdailyStore(app)
        var cfg = store.config()
        if (cfg.deviceId.isBlank()) {
            // 持久化一个本机 deviceId：请求头与 body 必须始终是同一个，否则等于「设备换了」。
            cfg = cfg.copy(deviceId = UUID.randomUUID().toString()).also { store.saveConfig(it) }
        }
        val st = store.state()
        _ui.value = CpdailyUiState(
            config = cfg,
            history = st.history.reversed(),
            photos = photoInfos(cfg),
            statusText = if (cfg.autoEnabled) "签到调度已开启，等待服务启动" else "签到调度未开启",
        )
        initialized = true
    }

    private fun ensure() {
        if (!initialized) throw IllegalStateException("CpdailyManager 未初始化")
    }

    fun config(): CpdailyConfig {
        ensure(); return store.config()
    }

    fun setServiceRunning(running: Boolean) {
        ensure()
        _ui.update { s ->
            s.copy(
                running = running,
                phase = if (running) s.phase else "idle",
                statusText = if (!running && !s.config.autoEnabled) "签到调度未开启" else s.statusText,
            )
        }
    }

    fun reportServiceError(text: String) {
        ensure()
        _ui.update { it.copy(statusText = text) }
    }

    fun note(text: String) {
        ensure()
        _ui.update { it.copy(message = text) }
    }

    /**
     * 提醒模式：发一条本地签到提醒。
     *
     * 与签到链路完全无关——不读 Cookie、不建客户端、不发请求，
     * 只是把「现在该去查寝了」变成一条通知。所以未登录也能用。
     */
    fun remindSignWindow() {
        ensure()
        val cfg = store.config()
        val wins = CpdailySchedule.effective(cfg.windowsText)
        val now = System.currentTimeMillis()
        val inWin = CpdailySchedule.inWindow(wins, now)
        val text = if (inWin) {
            "当前在签到时段内，记得去今日校园完成查寝签到。"
        } else {
            val next = CpdailySchedule.nextWindowStart(wins, now)
            "签到时段 " + wins.joinToString("、") { it.text } +
                if (next != null) "，下一次开始于 " + formatClock(next) else ""
        }
        CpdailyNotifier.result(app, "查寝提醒", text)
        note("已发出查寝提醒")
    }

    private fun formatClock(ms: Long): String = runCatching {
        java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(ms))
    }.getOrDefault("")

    // ------------------------------------------------------------------ 配置 / 凭据
    fun saveAccount(username: String, password: String, userId: String) {
        ensure()
        val old = store.config()
        val enc = if (password.isNotEmpty()) Crypto.encrypt(password) else old.passwordEnc
        val cfg = store.updateConfig {
            it.copy(username = username.trim(), passwordEnc = enc, userId = userId.trim())
        }
        client = null
        _ui.update { it.copy(config = cfg, photos = photoInfos(cfg)) }
    }

    fun saveCookie(raw: String) {
        ensure()
        val cookie = CpdailyProtocol.cleanCookie(raw)
        val cfg = store.updateConfig { it.copy(cookie = cookie) }
        client = null
        loginSession = null
        _ui.update {
            it.copy(
                config = cfg, captcha = null,
                alive = if (cookie.isBlank()) null else it.alive,
                authText = if (cookie.isBlank()) "未配置 Cookie" else "Cookie 已更新，点刷新验证",
                message = if (cookie.isBlank()) "已清除 Cookie" else "Cookie 已保存（${cookie.length} 字符），点「刷新任务」验证",
            )
        }
    }

    fun decryptPassword(): String {
        ensure()
        return runCatching { Crypto.decrypt(store.config().passwordEnc) }.getOrDefault("")
    }

    /** 保存调度/风控参数；返回 null 表示成功，否则是校验错误。 */
    fun saveSettings(
        windowsText: String,
        pollInsideSec: Int,
        warmMinutes: Int,
        jitterMeters: Double,
        delayMinSec: Int,
        delayMaxSec: Int,
        stopAfterDone: Boolean,
    ): String? {
        ensure()
        CpdailySchedule.validate(windowsText)?.let { return it }
        val lo = delayMinSec.coerceIn(0, 600)
        val hi = delayMaxSec.coerceIn(lo, 900)
        val cfg = store.updateConfig {
            it.copy(
                windowsText = CpdailySchedule.normalize(windowsText),
                pollInsideSec = pollInsideSec.coerceIn(10, 3600),
                warmMinutes = warmMinutes.coerceIn(0, 120),
                jitterMeters = jitterMeters.coerceIn(0.0, 500.0),
                delayMinSec = lo,
                delayMaxSec = hi,
                stopAfterDone = stopAfterDone,
            )
        }
        _ui.update { it.copy(config = cfg, message = "设置已保存") }
        return null
    }

    fun setAutoEnabled(enabled: Boolean) {
        ensure()
        val cfg = store.updateConfig { it.copy(autoEnabled = enabled) }
        _ui.update {
            it.copy(
                config = cfg,
                statusText = if (enabled) "正在启动签到服务…" else "签到调度未开启",
                phase = if (enabled) it.phase else "idle",
            )
        }
        if (enabled) CpdailyAutoService.start(app) else CpdailyAutoService.stop(app)
    }

    private fun obtainClient(cfg: CpdailyConfig): CpdailyClient {
        synchronized(this) {
            val cur = client
            if (cur != null && cur.cookie == cfg.cookie) return cur
            var issuedCookie = cfg.cookie
            val c = CpdailyClient(cfg) { newCookie ->
                // CAS 每次响应都可能续签 MOD_AUTH_CAS：立即写回，下次冷启动直接用新鲜值。
                // 只接受从本客户端最近一次已保存 Cookie 续签的结果。若用户已通过短信/Cookie
                // 登录换成新会话，旧客户端稍后返回的响应不得覆盖新凭据。
                var accepted = false
                val updated = synchronized(this) {
                    store.updateConfig { saved ->
                        if (canAcceptCookieRenewal(saved.cookie, issuedCookie, newCookie)) {
                            issuedCookie = newCookie
                            accepted = true
                            saved.copy(cookie = newCookie)
                        } else saved
                    }
                }
                _ui.update { it.copy(config = updated) }
                if (accepted) Log.d(TAG, "cookie 续签已写回（${newCookie.length} 字符）")
            }
            client = c
            return c
        }
    }

    private fun resetClient() {
        synchronized(this) { client = null }
    }

    // ------------------------------------------------------------------ 登录：短信验证码（主）/ IAP 图形码（备用）
    private fun loginBusyOutcome(): CpdailyLoginOutcome {
        val msg = "正在登录或获取验证码，请稍候"
        _ui.update { it.copy(message = msg) }
        return CpdailyLoginOutcome(false, message = msg)
    }

    private fun smsFailure(e: Exception, prefix: String): String =
        if (e is CpdailyLoginException) e.message ?: prefix else "$prefix：${e.message ?: e.javaClass.simpleName}"

    /** 发送短信验证码；只有服务端确认受理后才开始 60 秒重发冷却。 */
    suspend fun sendSmsCode(phoneRaw: String): CpdailyLoginOutcome {
        ensure()
        if (!loginMutex.tryLock()) return loginBusyOutcome()
        return try {
            withContext(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                val wait = _ui.value.smsCooldownUntil - now
                if (wait > 0) {
                    val msg = "请在 ${(wait + 999) / 1000} 秒后重发验证码"
                    _ui.update { it.copy(message = msg) }
                    return@withContext CpdailyLoginOutcome(false, message = msg)
                }
                _ui.update { it.copy(smsBusy = true, message = "正在发送短信验证码…") }
                try {
                    val phone = phoneRaw.trim()
                    CpdailySmsSession(store.config()).sendCode(phone)
                    val deadline = System.currentTimeMillis() + SMS_RESEND_MS
                    val msg = "验证码已发送至 ${CpdailySmsSession.maskPhone(phone)}，请查收短信"
                    _ui.update { it.copy(smsCooldownUntil = deadline, message = msg) }
                    CpdailyLoginOutcome(true, message = msg)
                } catch (e: CpdailyLoginException) {
                    val msg = smsFailure(e, "发送验证码失败")
                    _ui.update { it.copy(message = msg) }
                    CpdailyLoginOutcome(false, message = msg)
                } catch (e: Exception) {
                    val msg = smsFailure(e, "发送验证码失败")
                    _ui.update { it.copy(message = msg) }
                    CpdailyLoginOutcome(false, message = msg)
                } finally {
                    _ui.update { it.copy(smsBusy = false) }
                }
            }
        } finally {
            loginMutex.unlock()
        }
    }

    /**
     * 手机号 + 短信验证码登录。验证通过 → 换 MOD_AUTH_CAS → commit 写盘 → 替换内存客户端。
     * 手机号作为账号保存；清除旧的 IAP 密码密文，避免下次退化成已失效的密码自动重登。
     */
    suspend fun loginBySms(phoneRaw: String, codeRaw: String): CpdailyLoginOutcome {
        ensure()
        if (!loginMutex.tryLock()) return loginBusyOutcome()
        return try {
            withContext(Dispatchers.IO) {
                _ui.update { it.copy(loginBusy = true, message = "正在校验短信验证码…") }
                try {
                    val phone = phoneRaw.trim()
                    val session = CpdailySmsSession(store.config())
                    val result = session.login(phone, codeRaw.trim())
                    val updated = try {
                        store.updateConfigDurably {
                            it.copy(
                                username = phone,
                                passwordEnc = "",
                                cookie = result.cookie,
                                tenantId = session.tenantId.ifBlank { it.tenantId },
                            )
                        }
                    } catch (e: Exception) {
                        // commit 失败时不能把未落盘的状态宣传为已保存；重置客户端以重新读取实际配置。
                        resetClient()
                        val msg = e.message ?: "保存登录 Cookie 失败，请重试"
                        _ui.update { it.copy(config = store.config(), alive = null, authText = "登录成功，但 Cookie 未保存", message = msg) }
                        return@withContext CpdailyLoginOutcome(false, message = msg)
                    }
                    loginSession = null
                    resetClient()
                    val msg = "登录成功，Cookie 已自动保存"
                    _ui.update {
                        it.copy(
                            config = updated, captcha = null, alive = true, authText = "短信登录成功 · Cookie 已保存",
                            tasks = emptyList(), smsCooldownUntil = 0L, message = msg,
                        )
                    }
                    Log.i(TAG, "短信登录成功，Cookie 已持久化（${result.cookie.length} 字符）")
                    CpdailyLoginOutcome(true, message = msg)
                } catch (e: CpdailyLoginException) {
                    val msg = smsFailure(e, "短信登录失败")
                    _ui.update { it.copy(message = msg) }
                    CpdailyLoginOutcome(false, message = msg)
                } catch (e: Exception) {
                    val msg = smsFailure(e, "短信登录失败")
                    _ui.update { it.copy(message = msg) }
                    CpdailyLoginOutcome(false, message = msg)
                } finally {
                    _ui.update { it.copy(loginBusy = false) }
                }
            }
        } finally {
            loginMutex.unlock()
        }
    }

    /** 备用：IAP 密码 + 图形验证码。串行入口避免连点发起多个并行 prepare。 */
    suspend fun login(usernameRaw: String, passwordRaw: String, captchaRaw: String): CpdailyLoginOutcome {
        ensure()
        if (!loginMutex.tryLock()) return loginBusyOutcome()
        return try {
            loginSerial(usernameRaw, passwordRaw, captchaRaw)
        } finally {
            loginMutex.unlock()
        }
    }

    private suspend fun loginSerial(usernameRaw: String, passwordRaw: String, captchaRaw: String): CpdailyLoginOutcome =
        withContext(Dispatchers.IO) {
            ensure()
            val username = usernameRaw.trim()
            val password = passwordRaw
            if (username.isEmpty() || password.isEmpty()) {
                return@withContext CpdailyLoginOutcome(false, message = "请填写手机号/学号和密码")
            }
            _ui.update { it.copy(loginBusy = true, message = "正在登录统一身份认证…") }
            try {
                val cfg = store.config()
                var session = loginSession
                if (session == null || session.username != username) {
                    session = CpdailyLoginSession(cfg, username)
                    val ch = session.prepare()
                    loginSession = session
                    _ui.update { it.copy(captcha = ch.captcha) }
                    if (ch.needCaptcha && captchaRaw.isBlank()) {
                        val msg = if (ch.captcha == null) "需要图形验证码，但验证码图获取失败，点登录重试" else "需要图形验证码，请输入图中字符"
                        _ui.update { it.copy(message = msg) }
                        return@withContext CpdailyLoginOutcome(false, needCaptcha = true, message = msg)
                    }
                }
                if (session.needCaptcha && captchaRaw.isBlank()) {
                    return@withContext CpdailyLoginOutcome(false, needCaptcha = true, message = "请输入图形验证码")
                }
                val (cookie, tenant) = session.submit(password, captchaRaw)
                val updated = store.updateConfigDurably {
                    it.copy(
                        username = username,
                        passwordEnc = Crypto.encrypt(password),
                        cookie = cookie,
                        tenantId = tenant.tenantId.ifBlank { it.tenantId },
                    )
                }
                loginSession = null
                resetClient()
                _ui.update {
                    it.copy(
                        config = updated, captcha = null, alive = true, authText = "登录态有效",
                        tasks = emptyList(), smsCooldownUntil = 0L, message = "登录成功，cookie 已自动保存",
                    )
                }
                CpdailyLoginOutcome(true, message = "登录成功")
            } catch (e: CpdailyLoginException) {
                loginSession = null
                var newCaptcha: CpdailyCaptcha? = null
                var need = false
                var refreshError = ""
                val shouldReplace = e.reasonCode in setOf("CAPTCHA_NOTMATCH", "LT_NOTMATCH")
                if (shouldReplace) {
                    try {
                        val s = CpdailyLoginSession(store.config(), username)
                        val ch = s.prepare()
                        loginSession = s
                        newCaptcha = ch.captcha
                        need = ch.needCaptcha
                    } catch (refresh: Exception) {
                        // 自动换图只尝试一次并保留真正的错误原因；不递归、不在后台继续狂刷图形码。
                        refreshError = refresh.message ?: "网络或接口异常"
                    }
                }
                val base = when (e.reasonCode) {
                    "CAPTCHA_NOTMATCH" -> "图形验证码错误或已过期"
                    "LT_NOTMATCH" -> "登录会话已过期"
                    "FAIL_UPNOTMATCH" -> "用户名或密码不对，可改用短信验证码登录"
                    else -> e.message ?: "登录失败"
                }
                val msg = when {
                    !shouldReplace -> base
                    refreshError.isNotEmpty() -> "$base；自动换图失败：$refreshError。请点「换一张」重试"
                    newCaptcha != null -> "$base，已换新图"
                    need -> "$base，但没取到新的图形码，请点「换一张」重试"
                    else -> "$base，已重新检测登录方式，请再试一次"
                }
                _ui.update { it.copy(captcha = newCaptcha, message = msg) }
                CpdailyLoginOutcome(false, need, msg)
            } catch (e: Exception) {
                loginSession = null
                resetClient()
                val msg = "登录失败：${e.message ?: e.javaClass.simpleName}"
                _ui.update { it.copy(message = msg) }
                CpdailyLoginOutcome(false, message = msg)
            } finally {
                _ui.update { it.copy(loginBusy = false) }
            }
        }

    /** 主动换一张图形验证码（作废旧 lt）；一次只允许一个请求在途。 */
    suspend fun refreshCaptcha(usernameRaw: String): CpdailyLoginOutcome {
        ensure()
        if (!loginMutex.tryLock()) return loginBusyOutcome()
        return try {
            refreshCaptchaSerial(usernameRaw)
        } finally {
            loginMutex.unlock()
        }
    }

    private suspend fun refreshCaptchaSerial(usernameRaw: String): CpdailyLoginOutcome = withContext(Dispatchers.IO) {
        ensure()
        val username = usernameRaw.trim()
        if (username.isEmpty()) return@withContext CpdailyLoginOutcome(false, message = "先填手机号/学号")
        _ui.update { it.copy(loginBusy = true) }
        try {
            val s = CpdailyLoginSession(store.config(), username)
            val ch = s.prepare()
            loginSession = s
            _ui.update { it.copy(captcha = ch.captcha, message = if (ch.needCaptcha) "已换新验证码" else "当前登录无需图形验证码") }
            CpdailyLoginOutcome(true, ch.needCaptcha, if (ch.needCaptcha) "已换新验证码" else "")
        } catch (e: Exception) {
            loginSession = null
            _ui.update { it.copy(captcha = null, message = "获取验证码失败：${e.message}") }
            CpdailyLoginOutcome(false, message = e.message ?: "获取验证码失败")
        } finally {
            _ui.update { it.copy(loginBusy = false) }
        }
    }

    /** 旧 IAP 账号的自动重登仅当无需图形码时可行；短信登录已清除旧密码密文，不会走这里。 */
    private fun tryAutoRelogin(cfg: CpdailyConfig): Boolean {
        val pwd = runCatching { Crypto.decrypt(cfg.passwordEnc) }.getOrDefault("")
        if (cfg.username.isBlank() || pwd.isBlank()) return false
        return try {
            val s = CpdailyLoginSession(cfg, cfg.username)
            val ch = s.prepare()
            if (ch.needCaptcha) {
                Log.w(TAG, "cookie 失效，自动重登需要图形验证码，等待手动登录")
                return false
            }
            val (cookie, tenant) = s.submit(pwd, "")
            val updated = store.updateConfigDurably {
                it.copy(cookie = cookie, tenantId = tenant.tenantId.ifBlank { it.tenantId })
            }
            resetClient()
            _ui.update { it.copy(config = updated, captcha = null) }
            Log.i(TAG, "cookie 失效，已用保存的账号密码自动重登")
            true
        } catch (e: Exception) {
            Log.w(TAG, "自动重登失败：${e.message}")
            false
        }
    }

    // ------------------------------------------------------------------ 照片池（应用私有目录，按账号隔离）
    private val photoRoot: File get() = File(app.filesDir, "cpdaily_photos")

    private fun supported(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in setOf("jpg", "jpeg", "png", "webp", "heic")
    }

    private fun collect(dir: File): List<File> {
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()?.filter { it.isFile && supported(it.name) }?.sortedBy { it.name } ?: emptyList()
    }

    private fun accountDir(cfg: CpdailyConfig): File? {
        val acct = CpdailyProtocol.safeAccount(cfg.username)
        return if (acct.isEmpty()) null else File(photoRoot, acct)
    }

    /** 账号子目录有图就只用它；否则退回根目录（兼容先放图后填账号）。 */
    private fun candidates(cfg: CpdailyConfig): List<File> {
        val sub = accountDir(cfg)
        if (sub != null) {
            val hit = collect(sub)
            if (hit.isNotEmpty()) return hit
        }
        return collect(photoRoot)
    }

    private fun photoInfos(cfg: CpdailyConfig): List<CpdailyPhotoInfo> {
        val usage = store.state().photoUsage
        return candidates(cfg).map { CpdailyPhotoInfo(it.name, it.absolutePath, it.length(), usage[it.name] ?: 0L) }
    }

    private fun publishPhotos(cfg: CpdailyConfig = store.config()) {
        _ui.update { it.copy(photos = photoInfos(cfg)) }
    }

    private fun resolvePhoto(cfg: CpdailyConfig): File? {
        val files = candidates(cfg).sortedBy { store.state().photoUsage[it.name] ?: 0L }
        if (files.isEmpty()) return null
        val half = max(1, files.size / 2)
        return if (half < files.size) files[Random.nextInt(half)] else files.first()
    }

    private fun markPhotoUsed(file: File) {
        val now = System.currentTimeMillis()
        store.updateState { it.copy(photoUsage = it.photoUsage + (file.name to now)) }
    }

    private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "heic" -> "image/heic"
        else -> "image/png"
    }

    /** 从系统文件选择器复制照片进应用私有目录（不依赖长期 URI 授权）。 */
    fun addPhoto(uri: Uri): Pair<Boolean, String> {
        ensure()
        return try {
            val resolver = app.contentResolver
            var display = ""
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) display = c.getString(0).orEmpty()
            }
            display = display.substringAfterLast('/').substringAfterLast('\\')
            val mime = resolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
            var ext = display.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (ext !in setOf("jpg", "jpeg", "png", "webp", "heic")) {
                ext = when {
                    "png" in mime -> "png"
                    "webp" in mime -> "webp"
                    "heic" in mime || "heif" in mime -> "heic"
                    else -> "jpg"
                }
            }
            val rawStem = display.substringBeforeLast('.', display).ifBlank { "photo_${System.currentTimeMillis()}" }
            val stem = rawStem.replace(Regex("""[^\w.\-\u4e00-\u9fa5]"""), "_").take(40).ifBlank { "photo" }
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return false to "读取图片失败"
            if (bytes.isEmpty()) return false to "图片是空文件"
            if (bytes.size > 30 * 1024 * 1024) return false to "图片超过 30 MB，请换一张"
            val cfg = store.config()
            val dir = accountDir(cfg).let { it ?: photoRoot }!!.let { d -> if (!d.exists()) d.mkdirs(); d }
            var name = "$stem.$ext"
            var n = 1
            while (File(dir, name).exists()) {
                name = "${stem}_$n.$ext"
                n += 1
            }
            File(dir, name).writeBytes(bytes)
            publishPhotos(cfg)
            true to "已添加照片 $name（${bytes.size / 1024} KB）"
        } catch (e: Exception) {
            false to "添加照片失败：${e.message}"
        }
    }

    fun removePhoto(name: String): Pair<Boolean, String> {
        ensure()
        val safe = File(name).name
        if (safe != name || name.isBlank()) return false to "文件名不合法"
        val cfg = store.config()
        val dirs = listOfNotNull(accountDir(cfg), photoRoot)
        var deleted = false
        for (d in dirs) {
            val f = File(d, safe)
            if (f.isFile && f.delete()) deleted = true
        }
        if (!deleted) return false to "照片不存在"
        store.updateState { it.copy(photoUsage = it.photoUsage - safe) }
        publishPhotos(cfg)
        return true to "已删除 $safe"
    }

    // ------------------------------------------------------------------ 状态 / 历史
    private fun authLabel(alive: Boolean?, cfg: CpdailyConfig): String = when {
        alive == true -> "登录态有效"
        alive == false -> "登录态已失效，请重新登录或更新 Cookie"
        cfg.cookie.isBlank() -> "未登录（无 Cookie）"
        else -> "网络异常，登录态未知"
    }

    private fun publishSnapshot(snap: CpdailySnapshot, cfg: CpdailyConfig) {
        lastSnapshot = snap
        _ui.update { s ->
            s.copy(
                config = cfg,
                tasks = if (snap.alive == false) emptyList() else snap.tasks.map { it.toRow() },
                alive = snap.alive,
                authText = authLabel(snap.alive, cfg),
                lastCheckAt = snap.at,
                photos = if (s.photos.isEmpty()) photoInfos(cfg) else s.photos,
            )
        }
    }

    private fun addHistory(
        kind: String, wid: String, ok: Boolean, msg: String, taskName: String, dedupMs: Long = 0,
    ): Boolean {
        val now = System.currentTimeMillis()
        var added = false
        val st = store.updateState { s ->
            if (dedupMs > 0) {
                val last = s.history.lastOrNull()
                if (last != null && last.kind == kind && last.wid == wid && now - last.at < dedupMs) return@updateState s
            }
            added = true
            s.copy(history = (s.history + CpdailyHistoryEntry(now, taskName.take(80), wid, ok, msg.take(300), kind)).takeLast(CpdailyState.MAX_HISTORY))
        }
        _ui.update { it.copy(history = st.history.reversed()) }
        if (added) Log.i(TAG, "记录[$kind] ok=$ok 任务=${taskName.ifBlank { wid }}：$msg")
        return added
    }

    private fun isAlreadySigned(wid: String): Boolean = store.state().signed.containsKey(wid)

    private fun markSigned(wid: String, taskName: String, msg: String, kind: String = "sign") {
        val now = System.currentTimeMillis()
        val first = store.state().signed[wid] == null
        store.updateState { s ->
            s.copy(
                signed = s.signed + (wid to (s.signed[wid] ?: CpdailySignedRecord(now, msg.take(120), taskName.take(80)))),
                attempts = s.attempts - wid,
            )
        }
        _ui.update { s ->
            s.copy(tasks = s.tasks.map {
                if (it.wid == wid) it.copy(signed = true, signStatus = it.signStatus.ifBlank { "1" }) else it
            })
        }
        if (first) {
            // 签到成功必须在记录里留痕：本地轮次提交成功、以及服务端回包显示已签到时都记一次。
            Log.i(TAG, "签到完成 $wid ${taskName.ifBlank { "（无任务名）" }}：$msg")
            addHistory(kind, wid, true, msg, taskName, dedupMs = 20_000L)
        } else {
            Log.i(TAG, "签到状态已存在 $wid，不重复记录（$msg）")
        }
    }

    private fun recordAttempt(wid: String, kind: String, msg: String) {
        val now = System.currentTimeMillis()
        val minutes = CpdailyProtocol.backoffMinutes(kind)
        store.updateState { s ->
            s.copy(attempts = s.attempts + (wid to CpdailyAttempt(now, kind, msg.take(200), now + minutes * 60_000L)))
        }
        Log.i(TAG, "失败分类=$kind，${minutes} 分钟内不再自动尝试任务 $wid")
    }

    // ------------------------------------------------------------------ 拉取当天任务 + 详情
    private fun fetchSnapshot(cli: CpdailyClient, cfg: CpdailyConfig): CpdailySnapshot {
        val now = System.currentTimeMillis()
        val today = cli.fetchToday()
        if (today.alive != true) {
            return CpdailySnapshot(today.alive, today.code, emptyList(), cli.base, now, if (today.alive == null) "网络异常" else "code=${today.code}")
        }
        val raw = CpdailyProtocol.parseTasks(today.js)
        val rows = raw.map { t ->
            var detail: JSONObject? = null
            var datas: JSONObject? = null
            try {
                detail = cli.getDetail(t.wid, t.signWid)
                if (detail.opt("code")?.toString() == "0") datas = detail.optJSONObject("datas")
            } catch (_: Exception) {
            }
            val place = datas?.optJSONArray("signPlaceSelected")?.optJSONObject(0)?.let { p ->
                CpdailyProtocol.firstString(p, "address", "placeAddress").ifBlank { CpdailyProtocol.firstString(p, "placeName") }
            }.orEmpty()
            CpdailyTaskItem(
                wid = t.wid,
                signWid = t.signWid,
                taskName = CpdailyProtocol.firstString(datas, "taskName").ifBlank { t.taskName },
                bucket = t.bucket,
                signed = if (datas != null) CpdailyProtocol.isDetailSigned(datas) else null,
                signStatus = CpdailyProtocol.firstString(datas, "signStatus", "signStatusName"),
                begin = CpdailyProtocol.firstString(datas, "singleTaskBeginTime", "taskBeginTime", "beginTime"),
                end = CpdailyProtocol.firstString(datas, "singleTaskEndTime", "taskEndTime", "endTime"),
                isPhoto = datas?.let { CpdailyProtocol.isPhotoRequired(it) } ?: false,
                place = place,
                detail = detail,
            )
        }
        return CpdailySnapshot(true, today.code, rows, cli.base, now)
    }

    private fun fetchWithAuth(cfg0: CpdailyConfig): Pair<CpdailyClient, CpdailySnapshot> {
        var cfg = cfg0
        var cli = obtainClient(cfg)
        var snap = fetchSnapshot(cli, cfg)
        if (snap.alive == false && cli.banUntil <= System.currentTimeMillis()) {
            _ui.update { it.copy(authText = "Cookie 已失效，尝试自动重登…") }
            if (tryAutoRelogin(cfg)) {
                cfg = store.config()
                cli = obtainClient(cfg)
                snap = fetchSnapshot(cli, cfg)
            }
        }
        if (snap.alive == true && snap.base != cfg.baseUrl) {
            // 记住探测成功的域名，下次冷启动少一次 405 轮换。
            cfg = store.updateConfig { it.copy(baseUrl = snap.base) }
            _ui.update { it.copy(config = cfg) }
        }
        return cli to snap
    }

    /** 面板「刷新任务」：只读，不提交。 */
    suspend fun refreshTasks(): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        Log.i(TAG, "刷新任务：开始")
        ensure()
        val cfg = store.config()
        if (cfg.cookie.isBlank() && cfg.username.isBlank()) {
            val msg = "还没有登录：填账号密码登录，或粘贴 MOD_AUTH_CAS"
            _ui.update { it.copy(message = msg) }
            return@withContext (false to msg)
        }
        _ui.update { it.copy(busy = true, message = "正在拉取今日任务…") }
        try {
            val cli = obtainClient(cfg)
            val now = System.currentTimeMillis()
            if (cli.banUntil > now) {
                val msg = "HTTP 418：出口 IP 被今日校园封禁，冷却约 ${CpdailyProtocol.humanDuration(cli.banUntil - now)}"
                _ui.update { it.copy(message = msg, statusText = msg) }
                return@withContext (false to msg)
            }
            val (c, snap) = fetchWithAuth(cfg)
            publishSnapshot(snap, store.config())
            val msg = when (snap.alive) {
                true -> if (snap.tasks.isEmpty()) "登录态有效，今天暂时没有待签任务" else
                    "共 ${snap.tasks.size} 个任务：待签 ${snap.tasks.count { it.signed != true }} 个"
                false -> "登录态已失效，请重新登录或更新 Cookie"
                null -> "网络异常，任务接口没响应"
            }
            _ui.update { it.copy(message = msg) }
            (snap.alive == true) to msg
        } catch (e: Exception) {
            val msg = "刷新失败：${e.message ?: e.javaClass.simpleName}"
            _ui.update { it.copy(message = msg) }
            false to msg
        } finally {
            _ui.update { it.copy(busy = false) }
            val elapsed = System.currentTimeMillis() - startedAt
            if (elapsed > 1500) Log.w(TAG, "刷新任务耗时 ${elapsed}ms（超过 1.5s，主线程可能被IO拖慢）")
            else Log.i(TAG, "刷新任务：结束，耗时 ${elapsed}ms")
        }
    }

    // ------------------------------------------------------------------ 签一个任务
    private suspend fun signOne(
        cli: CpdailyClient, cfg: CpdailyConfig, t: CpdailyTaskItem, force: Boolean, skipDelay: Boolean,
    ): CpdailySignResult {
        val wid = t.wid
        val sw = t.signWid
        cli.refererSignWid = sw
        cli.refererInstanceWid = wid
        var detail = t.detail
        if (detail == null || detail.opt("code")?.toString() != "0") {
            detail = try {
                cli.getDetail(wid, sw)
            } catch (e: Exception) {
                val msg = "详情请求异常：${e.message ?: e.javaClass.simpleName}"
                if (!force) recordAttempt(wid, "network", msg)
                addHistory("fail", wid, false, msg, t.taskName)
                return CpdailySignResult(false, msg, "network", t.taskName)
            }
        }
        val detailObj = detail ?: JSONObject()
        if (detailObj.opt("code")?.toString() != "0") {
            val msg = detailObj.optString("message").ifBlank { "详情失败" }
            if (!force) recordAttempt(wid, "task_gone", msg)
            addHistory("fail", wid, false, msg, t.taskName)
            return CpdailySignResult(false, msg, "task_gone", t.taskName)
        }
        val datas = detailObj.optJSONObject("datas") ?: JSONObject()
        val name = CpdailyProtocol.firstString(datas, "taskName").ifBlank { t.taskName.ifBlank { wid } }
        if (CpdailyProtocol.isDetailSigned(datas)) {
            markSigned(wid, name, "服务端显示已签到")
            return CpdailySignResult(true, "已签到", "already", name, CpdailyProtocol.firstString(datas, "signStatus"))
        }
        val now = System.currentTimeMillis()
        val (okWin, why) = CpdailyProtocol.inTimeWindow(datas, now, zone)
        if (!okWin && !force) return CpdailySignResult(false, why, "not_in_window", name)
        if (!force) {
            val last = store.state().attempts[wid]
            if (last != null && last.retryAt > now) {
                return CpdailySignResult(false, "刚失败过，等退避（${last.msg.take(40)}）", last.kind.ifBlank { "backoff" }, name)
            }
        }

        val needPhoto = CpdailyProtocol.isPhotoRequired(datas)
        var photoUrl = ""
        val photo = resolvePhoto(cfg)
        if (photo != null) {
            try {
                photoUrl = cli.uploadPhoto(photo.name, photo.readBytes(), mimeOf(photo.name))
                markPhotoUsed(photo)
                Log.i(TAG, "照片 ${photo.name} 已上传")
            } catch (e: Exception) {
                val msg = "照片上传失败：${e.message ?: e.javaClass.simpleName}"
                if (needPhoto) {
                    if (!force) recordAttempt(wid, "upload", msg)
                    addHistory("fail", wid, false, msg, name)
                    return CpdailySignResult(false, msg, "upload", name)
                }
                Log.w(TAG, "$msg（任务不强制照片，继续）")
            }
        } else if (needPhoto) {
            val msg = "任务需要照片，但照片池里还没有图片"
            if (!force) recordAttempt(wid, "no_photo", msg)
            addHistory("fail", wid, false, msg, name)
            return CpdailySignResult(false, msg, "no_photo", name)
        }

        val loc = CpdailyProtocol.pickLocation(cfg, datas) ?: run {
            val msg = "任务没有可用围栏坐标，且默认位置未配置"
            addHistory("fail", wid, false, msg, name)
            return CpdailySignResult(false, msg, "config", name)
        }

        // 防「开窗第一秒就交卷」：自动与手动都按配置随机停一会儿，再提交。
        val lo = min(cfg.delayMinSec, cfg.delayMaxSec).coerceAtLeast(0)
        val hi = max(cfg.delayMinSec, cfg.delayMaxSec).coerceAtLeast(0)
        if (!skipDelay && hi > 0) {
            val wait = lo + Random.nextDouble() * (hi - lo)
            val waitText = "「$name」按真人节奏等待 ${wait.toInt()} 秒后提交…"
            _ui.update { it.copy(statusText = waitText, message = waitText) }
            Log.i(TAG, waitText)
            delay((wait * 1000).toLong())
        }

        val res = try {
            cli.submitSign(datas, cfg, loc, photoUrl)
        } catch (e: Exception) {
            val msg = "提交异常：${e.message ?: e.javaClass.simpleName}"
            val kind = CpdailyProtocol.classify(msg).let { if (it == "unknown") "network" else it }
            if (!force) recordAttempt(wid, kind, msg)
            addHistory("fail", wid, false, msg, name)
            return CpdailySignResult(false, msg, kind, name)
        }
        if (res.ok) {
            val msg = res.msg.ifBlank { "提交成功" }
            markSigned(wid, name, msg)
            _ui.update { it.copy(statusText = "查寝签到成功：$name", message = "查寝签到成功：$name · $msg") }
            CpdailyNotifier.result(app, "查寝签到成功", "$name\n$msg")
            Log.i(TAG, "签到成功 $wid $name $msg")
            return CpdailySignResult(true, msg, "ok", name)
        }
        val msg = res.msg.ifBlank { "提交失败" }
        val kind = CpdailyProtocol.classify(msg)
        if (!force) recordAttempt(wid, kind, msg)
        addHistory("fail", wid, false, msg, name)
        _ui.update { it.copy(statusText = "查寝签到未成功：$msg", message = "查寝签到未成功：$msg") }
        if (!force && kind in setOf("ticket", "risk", "device")) {
            CpdailyNotifier.result(app, "查寝签到需要人工处理", "$name\n$msg")
        }
        return CpdailySignResult(false, msg, kind, name)
    }

    /**
     * 跑一轮：拉任务（失败自动重登）→ 逐个签未签任务。
     * force=true 用于面板手动触发：跳过时段/退避，失败不写 attempts（不锁自动轮询）。
     */
    suspend fun runCycle(
        probeOnly: Boolean = false,
        force: Boolean = false,
        onlyWid: String? = null,
        skipDelay: Boolean = false,
    ): CpdailyCycleResult = cycleMutex.withLock {
        val startedAt = System.currentTimeMillis()
        Log.i(TAG, "签到轮次：开始（force=$force onlyWid=$onlyWid skipDelay=$skipDelay）")
        ensure()
        val cfg0 = store.config()
        if (cfg0.cookie.isBlank() && cfg0.passwordEnc.isBlank()) {
            val msg = "还没有登录今日校园"
            if (force) _ui.update { it.copy(busy = false, message = msg, statusText = msg, phase = "idle") }
            return@withLock CpdailyCycleResult(false, 0, 0, msg)
        }
        if (force) _ui.update { it.copy(busy = true) }
        try {
            val cli0 = obtainClient(cfg0)
            val now0 = System.currentTimeMillis()
            if (cli0.banUntil > now0) {
                val msg = "HTTP 418：出口 IP 被今日校园封禁，冷却约 ${CpdailyProtocol.humanDuration(cli0.banUntil - now0)}"
                _ui.update { it.copy(statusText = msg, message = msg) }
                return@withLock CpdailyCycleResult(false, 0, 0, msg)
            }
            val (cli, snap0) = fetchWithAuth(cfg0)
            publishSnapshot(snap0, store.config())
            if (snap0.alive == null) {
                val msg = "网络异常，任务接口没响应"
                _ui.update { it.copy(statusText = msg, message = msg) }
                return@withLock CpdailyCycleResult(null, 0, 0, msg)
            }
            if (snap0.alive == false) {
                val msg = "登录态失效，需要重新登录今日校园"
                _ui.update { it.copy(statusText = msg, message = msg, authText = "登录态已失效，请重新登录", phase = "idle") }
                addHistory("session", "", false, msg, "", 10 * 60_000L)
                return@withLock CpdailyCycleResult(false, 0, 0, msg)
            }
            if (probeOnly) {
                val msg = "预热探测：${snap0.tasks.size} 个任务（只读，不提交）"
                Log.i(TAG, msg)
                return@withLock CpdailyCycleResult(true, snap0.tasks.size, 0, msg)
            }
            val targets = if (onlyWid != null) snap0.tasks.filter { it.wid == onlyWid } else snap0.tasks
            if (onlyWid != null && targets.isEmpty()) {
                val msg = "任务不在当天列表里（可能已被签到或被撤回）"
                _ui.update { it.copy(message = msg) }
                return@withLock CpdailyCycleResult(true, 0, 0, msg)
            }
            var done = 0
            var failed = 0
            var lastMsg = ""
            val cfg = store.config()
            for (t in targets) {
                if (t.signed == true) {
                    if (store.state().signed[t.wid] == null) markSigned(t.wid, t.taskName, "拉取任务时已是签到状态")
                    done += 1
                    continue
                }
                val r = signOne(cli, cfg, t, force, skipDelay)
                lastMsg = r.msg
                if (r.ok) done += 1 else failed += 1
            }
            val total = targets.size
            val msg = when {
                total == 0 -> "今天暂时没有待签任务"
                onlyWid != null -> lastMsg.ifBlank { if (done > 0) "成功" else "未成功" }
                else -> "$total 个任务，成功 $done" + if (failed > 0) "，未成功 $failed" else ""
            }
            if (force) _ui.update { it.copy(message = msg) }
            CpdailyCycleResult(true, total, done, msg)
        } catch (e: Exception) {
            val msg = "执行异常：${e.message ?: e.javaClass.simpleName}"
            Log.w(TAG, msg)
            _ui.update { it.copy(message = msg, statusText = if (force) msg else it.statusText) }
            CpdailyCycleResult(null, 0, 0, msg)
        } finally {
            if (force) _ui.update { it.copy(busy = false) }
            Log.i(TAG, "签到轮次：结束，总耗时 ${System.currentTimeMillis() - startedAt}ms")
        }
    }

    /** 面板「立即签到」：绕过时段、退避与真人等待，手动点击后立刻提交。 */
    suspend fun manualSign(wid: String): CpdailyCycleResult =
        runCycle(force = true, onlyWid = wid, skipDelay = true)

    // ------------------------------------------------------------------ 自动调度（前台服务每 tick 调一次）
    private fun dayDone(snap: CpdailySnapshot?): Boolean {
        if (snap == null || snap.alive != true) return false
        if (snap.tasks.isEmpty()) return false
        return snap.tasks.all { it.signed == true }
    }

    private fun formatWake(at: Long): String =
        Instant.ofEpochMilli(at).atZone(zone).format(wakeFmt)

    private fun recordMissedIfAny() {
        val snap = lastSnapshot ?: return
        val pending = snap.tasks.filter { it.signed != true }
        if (pending.isEmpty()) return
        for (t in pending) {
            addHistory("missed", t.wid, false, "窗口结束仍未签到", t.taskName.ifBlank { t.wid }, 12 * 3600_000L)
        }
        CpdailyNotifier.result(app, "查寝签到可能漏签", "签到时段已结束，仍有 ${pending.size} 个任务未签到，请尽快打开今日校园手动处理")
        Log.w(TAG, "窗口已结束，仍有 ${pending.size} 个任务没签上")
    }

    /**
     * 签到调度的一次推进，返回下一次醒来前等待的毫秒数。
     * 对应 cpl_service._watch_loop：sleep / warm / scan / day_done / missed。
     */
    suspend fun autoTick(): Long {
        ensure()
        val cfg = store.config()
        if (!cfg.autoEnabled) return -1L
        val wins = CpdailySchedule.effective(cfg.windowsText)
        val now = System.currentTimeMillis()
        val winText = wins.joinToString(", ") { it.text }
        val inWin = CpdailySchedule.inWindow(wins, now, zone)

        if (!inWin) {
            if (wasInWindow) {
                wasInWindow = false
                recordMissedIfAny()
            }
            val next = CpdailySchedule.nextWindowStart(wins, now, zone) ?: (now + 30 * 60_000L)
            val secs = next - now
            val warmMs = cfg.warmMinutes * 60_000L
            if (warmMs > 0 && secs <= warmMs) {
                val interval = max(60_000L, min(300_000L, secs))
                _ui.update {
                    it.copy(
                        phase = "warm", nextWakeAt = now + interval,
                        statusText = "窗口前预热探测（只读）· 距开始 ${CpdailyProtocol.humanDuration(secs)}",
                    )
                }
                val probe = runCycle(probeOnly = true)
                if (probe.alive == false) {
                    _ui.update { it.copy(statusText = "登录态失效，预热探测跳过；请重新登录今日校园") }
                }
                return interval
            }
            _ui.update {
                it.copy(
                    phase = "sleep", nextWakeAt = next,
                    statusText = "休眠中 · 时段 $winText · ${formatWake(next)} 唤醒",
                )
            }
            return max(1000L, secs)
        }

        // 时段内：先判今天是否已签完
        if (cfg.stopAfterDone && dayDone(lastSnapshot)) {
            val next = CpdailySchedule.nextWindowStart(wins, now + 60_000L, zone) ?: (now + 60_000L)
            wasInWindow = false
            _ui.update {
                it.copy(
                    phase = "sleep", nextWakeAt = next,
                    statusText = "今日已签完 · ${formatWake(next)} 再唤醒",
                )
            }
            return max(60_000L, next - now)
        }

        wasInWindow = true
        _ui.update { it.copy(phase = "scan", statusText = "时段内扫描中 · $winText") }
        val res = runCycle(probeOnly = false)
        val after = System.currentTimeMillis()
        if (cfg.stopAfterDone && dayDone(lastSnapshot)) {
            val next = CpdailySchedule.nextWindowStart(wins, after + 60_000L, zone) ?: (after + 60_000L)
            wasInWindow = false
            _ui.update {
                it.copy(
                    phase = "sleep", nextWakeAt = next,
                    statusText = "今日已签完（${res.msg}）· ${formatWake(next)} 再唤醒",
                )
            }
            return max(60_000L, next - after)
        }
        val wait = cfg.pollInsideSec.coerceIn(10, 3600) * 1000L
        val clock = Instant.ofEpochMilli(after).atZone(zone).format(clockFmt)
        _ui.update {
            it.copy(
                nextWakeAt = after + wait,
                statusText = when (res.alive) {
                    false -> "登录态失效，签到已暂停提交，请在模块里重新登录"
                    null -> "网络异常，$clock 重试"
                    else -> "$clock 已扫描：${res.msg} · ${wait / 1000} 秒后再查"
                },
            )
        }
        return wait
    }
}
