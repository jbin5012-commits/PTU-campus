package com.ptu.campus.ui

import android.app.Application
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ptu.campus.pangguai.PangguaiApi
import com.ptu.campus.pangguai.PangguaiClient
import com.ptu.campus.pangguai.PangguaiCountdown
import com.ptu.campus.pangguai.PangguaiDeviceQuery
import com.ptu.campus.pangguai.PangguaiDeviceSnapshot
import com.ptu.campus.pangguai.PangguaiFavorite
import com.ptu.campus.pangguai.PangguaiFavoriteRules
import com.ptu.campus.pangguai.PangguaiFavoritesStore
import com.ptu.campus.pangguai.PangguaiQr
import com.ptu.campus.pangguai.PangguaiResult
import com.ptu.campus.pangguai.PangguaiSession
import com.ptu.campus.pangguai.PangguaiSessionLoad
import com.ptu.campus.pangguai.PangguaiSessionStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class PangguaiUiState(
    /** 启动时正在从系统密钥库解密本机凭证。 */
    val sessionLoading: Boolean = true,
    /** 旧凭证暂时读不出来：绝不当作未登录覆盖，提示用户重试。 */
    val sessionLoadFailed: Boolean = false,
    val loggedIn: Boolean = false,
    val maskedPhone: String = "",
    val phoneInput: String = "",
    val codeInput: String = "",
    val smsSentTo: String = "",
    val smsCooldown: Int = 0,
    val busy: Boolean = false,
    val busyLabel: String = "",
    val captchaVisible: Boolean = false,
    val captchaReady: Boolean = false,
    /** 增减这个值会让安全验证 WebView 原地重建（加载失败/超时后重试）。 */
    val captchaAttempt: Int = 0,
    val error: String = "",
    val notice: String = "",
    val lookupInput: String = "",
    /** null 表示从二维码链接自动识别；否则为用户在高级输入里选定的字段。 */
    val lookupMode: String? = null,
    /** 输入本身无法解析为设备参数的提示（接口错误在 device.lookupError 中）。 */
    val lookupInputError: String = "",
    val device: PangguaiDeviceSnapshot = PangguaiDeviceSnapshot(),
    val favorites: List<PangguaiFavorite> = emptyList(),
    val favoritesLoading: Boolean = false,
)

/**
 * 胖乖生活页面的状态机：短信登录（含阿里云验证码 WebView）与只读设备查询。
 * 不提供解锁、下单、支付等写操作；查询结果只保留在内存中。
 *
 * 所有协程都运行在传入的 [scope]（AppViewModel 的 viewModelScope）上：
 * 页面销毁 / ViewModel 清理时，登录、验证码、倒计时和设备查询任务都会随之取消，
 * OkHttp 的 enqueue 回调通过 invokeOnCancellation 取消到底层 Call。
 */
class PangguaiController(
    private val app: Application,
    private val scope: CoroutineScope,
    private val nowElapsedRealtime: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private val store by lazy { PangguaiSessionStore(app) }
    private val favoritesStore by lazy { PangguaiFavoritesStore(app) }
    private val storeMutex = Mutex()
    private val favoritesMutex = Mutex()

    private var client: PangguaiClient = newClient("")

    /** 供设备查询编排器调用；始终转发到当前登录态的 client，而不是创建时的旧实例。 */
    private val deviceApi: PangguaiApi = object : PangguaiApi {
        override suspend fun scanDevice(key: String, value: String) = client.scanDevice(key, value)
        override suspend fun deviceDetails(goodsId: String) = client.deviceDetails(goodsId)
        override suspend fun deviceAttachments(goodsId: String) =
            client.deviceAttachments(goodsId)

        override suspend fun deviceReserves(goodsId: String) = client.deviceReserves(goodsId)

        override suspend fun deviceHealth(goodsId: String) = client.deviceHealth(goodsId)

        override suspend fun deviceLastOrder(goodsId: String) = client.deviceLastOrder(goodsId)
    }

    /** 当前已登录手机号（只驻留内存，用于收藏隔离与过期后预填；退出时清空）。 */
    private var currentPhone: String = ""

    /** 登录、退出、过期时递增；异步收藏/清凭证任务据此丢弃过期的界面更新。 */
    private var accountEpoch = 0L

    /** 每次发起或作废登录会话流程都会递增，迟到的响应一律丢弃。 */
    private var authGeneration = 0L
    private var authJob: Job? = null
    private var cooldownJob: Job? = null
    private var smsDeadlineElapsed: Long? = null
    private var sessionLoadGeneration = 0L

    var ui by mutableStateOf(PangguaiUiState())
        private set

    private val query = PangguaiDeviceQuery(
        scope = scope,
        api = deviceApi,
        onState = { snapshot -> ui = ui.copy(device = snapshot) },
        onUnauthorized = { expireSession() },
    )

    init {
        startSessionLoad()
    }

    private fun newClient(token: String): PangguaiClient {
        val brand = Build.BRAND.orEmpty()
            .takeIf { it.isNotBlank() && it.all { c -> c.code in 32..126 } }
            ?: "OnePlus"
        return PangguaiClient(
            token = token,
            brand = brand,
            androidRelease = Build.VERSION.RELEASE.orEmpty().ifBlank { "14" },
        )
    }

    // ---------------- 登录状态加载 ----------------

    private fun startSessionLoad() {
        val generation = ++sessionLoadGeneration
        ui = ui.copy(sessionLoading = true, sessionLoadFailed = false, error = "")
        scope.launch {
            val load = withContext(Dispatchers.IO) {
                try {
                    store.loadState()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    PangguaiSessionLoad.Unreadable
                }
            }
            if (generation != sessionLoadGeneration) return@launch
            when (load) {
                is PangguaiSessionLoad.Empty -> {
                    ui = ui.copy(sessionLoading = false)
                }
                is PangguaiSessionLoad.Unreadable -> {
                    // 凭证密文保持原样，等用户在合适时机重试；不覆盖、不清除。
                    ui = ui.copy(sessionLoading = false, sessionLoadFailed = true)
                }
                is PangguaiSessionLoad.Ready -> {
                    val phone = load.session.phone
                    val favorites = if (phone.isNotBlank()) {
                        withContext(Dispatchers.IO) { favoritesStore.load(phone) }
                    } else {
                        emptyList()
                    }
                    if (generation != sessionLoadGeneration) return@launch
                    accountEpoch++
                    query.reset()
                    client = newClient(load.session.token)
                    currentPhone = phone
                    ui = PangguaiUiState(
                        sessionLoading = false,
                        loggedIn = true,
                        maskedPhone = maskPhone(phone),
                        favorites = favorites,
                    )
                }
            }
        }
    }

    /** 启动时凭证读取失败后的重试入口。 */
    fun retryLoadSession() {
        if (ui.sessionLoading || ui.loggedIn) return
        startSessionLoad()
    }

    // ---------------- 登录表单 ----------------

    fun updatePhone(value: String) {
        if (ui.loggedIn || ui.sessionLoading || ui.captchaVisible) return
        val cleaned = value.filter { it.isDigit() || it == '+' || it == ' ' || it == '-' }.take(20)
        val changed = normalizePhone(cleaned) != normalizePhone(ui.phoneInput)
        if (!changed) {
            if (cleaned != ui.phoneInput) ui = ui.copy(phoneInput = cleaned, error = "")
            return
        }
        // 手机号变了：取消在途登录请求与旧验证码倒计时，重置旧验证码状态。
        cancelAuthWork()
        smsDeadlineElapsed = null
        ui = ui.copy(
            phoneInput = cleaned,
            codeInput = "",
            smsSentTo = "",
            smsCooldown = 0,
            busy = false,
            busyLabel = "",
            captchaVisible = false,
            captchaReady = false,
            error = "",
        )
    }

    fun updateCode(value: String) {
        if (ui.busy || ui.loggedIn) return
        ui = ui.copy(codeInput = value.filter { it.isDigit() }.take(8), error = "")
    }

    fun clearError() {
        if (ui.error.isNotBlank()) ui = ui.copy(error = "")
    }

    fun clearNotice() {
        if (ui.notice.isNotBlank()) ui = ui.copy(notice = "")
    }

    /** 取消所有在途登录/验证码请求与倒计时协程，并让它们的迟到结果失效。 */
    private fun cancelAuthWork() {
        authGeneration++
        authJob?.cancel()
        authJob = null
        cooldownJob?.cancel()
        cooldownJob = null
    }

    private suspend fun <T> callAuthAsync(block: suspend () -> PangguaiResult<T>): PangguaiResult<T> {
        return try {
            withContext(Dispatchers.IO) { block() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            PangguaiResult.Err("服务暂时不可用，请稍后重试")
        }
    }

    /** 判断账号是否需要阿里云验证码；需要时由页面弹出 WebView。 */
    fun requestSms() {
        if (ui.loggedIn || ui.sessionLoading || ui.busy || ui.captchaVisible) return
        val phone = normalizePhone(ui.phoneInput)
        if (!isValidPhone(phone)) {
            ui = ui.copy(error = "请输入正确的 11 位手机号")
            return
        }
        // 倒计时只看单调时钟截止时间，不信任可能在后台休眠期间过期的缓存数字。
        val remaining = PangguaiCountdown.remainingSeconds(smsDeadlineElapsed, nowElapsedRealtime())
        if (remaining > 0) {
            if (ui.smsCooldown != remaining) ui = ui.copy(smsCooldown = remaining)
            return
        }
        if (smsDeadlineElapsed != null) {
            smsDeadlineElapsed = null
            if (ui.smsCooldown != 0) ui = ui.copy(smsCooldown = 0)
        }
        authGeneration++
        authJob?.cancel()
        val generation = authGeneration
        ui = ui.copy(phoneInput = phone, error = "", notice = "", busy = true, busyLabel = "正在检查登录环境…")
        authJob = scope.launch {
            val result = callAuthAsync { client.needCaptchaAsync(phone) }
            if (generation != authGeneration) return@launch
            when (result) {
                is PangguaiResult.Ok -> {
                    if (result.value) {
                        ui = ui.copy(busy = false, busyLabel = "", captchaVisible = true, captchaReady = false)
                    } else {
                        ui = ui.copy(busy = false, busyLabel = "")
                        deliverSms(phone)
                    }
                }
                is PangguaiResult.Err -> loginFailed(result)
            }
        }
    }

    private suspend fun deliverSms(phone: String) {
        ui = ui.copy(busy = true, busyLabel = "正在发送短信验证码…")
        when (val result = callAuthAsync { client.sendSmsCodeAsync(phone) }) {
            is PangguaiResult.Ok -> {
                val deadline = PangguaiCountdown.deadlineAfter(nowElapsedRealtime())
                smsDeadlineElapsed = deadline
                ui = ui.copy(
                    busy = false,
                    busyLabel = "",
                    smsSentTo = phone,
                    smsCooldown = PangguaiCountdown.remainingSeconds(deadline, nowElapsedRealtime()),
                    notice = "验证码已发送至 ${maskPhone(phone)}，请注意查收",
                )
                startCooldownTicker()
            }
            is PangguaiResult.Err -> loginFailed(result)
        }
    }

    /** 用单调时钟截止时间 + 精确到下一秒边界的 delay 刷新展示秒数，避免逐秒减一漂移。 */
    private fun startCooldownTicker() {
        cooldownJob?.cancel()
        val deadline = smsDeadlineElapsed ?: return
        cooldownJob = scope.launch {
            while (true) {
                val now = nowElapsedRealtime()
                val remaining = PangguaiCountdown.remainingSeconds(deadline, now)
                if (ui.smsCooldown != remaining) ui = ui.copy(smsCooldown = remaining)
                if (remaining <= 0) break
                delay(PangguaiCountdown.millisUntilNextTick(deadline, now))
            }
            if (smsDeadlineElapsed == deadline) smsDeadlineElapsed = null
        }
    }

    private fun loginFailed(result: PangguaiResult.Err) {
        ui = ui.copy(busy = false, busyLabel = "", error = result.message)
    }

    // ---------------- 阿里云验证码桥接 ----------------

    fun onCaptchaReady() {
        if (ui.captchaVisible && !ui.captchaReady) ui = ui.copy(captchaReady = true)
    }

    /** 安全验证 WebView 加载失败 / 超时后，原地重建它再试一次。 */
    fun reloadCaptcha() {
        if (!ui.captchaVisible || ui.busy) return
        ui = ui.copy(captchaReady = false, error = "", captchaAttempt = ui.captchaAttempt + 1)
    }

    /** JS 成功回调带来的票据只在内存中短暂存在，校验后立即丢弃。 */
    fun submitCaptcha(verifyParam: String) {
        if (!ui.captchaVisible || ui.busy) return
        val phone = normalizePhone(ui.phoneInput)
        if (!isValidPhone(phone)) {
            ui = ui.copy(captchaVisible = false, captchaReady = false, error = "手机号无效，请重新输入")
            return
        }
        if (verifyParam.isBlank()) return
        authGeneration++
        authJob?.cancel()
        val generation = authGeneration
        ui = ui.copy(
            captchaVisible = false,
            captchaReady = false,
            busy = true,
            busyLabel = "正在校验安全验证…",
            error = "",
        )
        authJob = scope.launch {
            when (val result = callAuthAsync { client.checkCaptchaAsync(phone, verifyParam) }) {
                is PangguaiResult.Ok -> {
                    if (generation != authGeneration) return@launch
                    if (result.value) {
                        ui = ui.copy(busy = false, busyLabel = "")
                        deliverSms(phone)
                    } else {
                        ui = ui.copy(busy = false, busyLabel = "", error = "安全验证未通过，请重新获取验证码")
                    }
                }
                is PangguaiResult.Err -> loginFailed(result)
            }
        }
    }

    fun cancelCaptcha() {
        if (!ui.captchaVisible) return
        ui = ui.copy(
            captchaVisible = false,
            captchaReady = false,
            busy = false,
            busyLabel = "",
        )
    }

    fun onCaptchaUnavailable() {
        if (!ui.captchaVisible) return
        ui = ui.copy(
            captchaVisible = false,
            captchaReady = false,
            busy = false,
            busyLabel = "",
            error = "安全验证加载失败，请检查网络后重试",
        )
    }

    // ---------------- 短信登录 ----------------

    fun verifySms() {
        if (ui.busy || ui.loggedIn || ui.sessionLoading) return
        val phone = normalizePhone(ui.phoneInput)
        val code = ui.codeInput.trim()
        val problem = when {
            !isValidPhone(phone) -> "请输入正确的 11 位手机号"
            ui.smsSentTo.isBlank() -> "请先获取短信验证码"
            ui.smsSentTo != phone -> "手机号已变更，请重新获取验证码"
            !code.matches(Regex("^\\d{4,8}$")) -> "请输入短信中的验证码"
            else -> ""
        }
        if (problem.isNotBlank()) {
            ui = ui.copy(error = problem)
            return
        }
        authGeneration++
        authJob?.cancel()
        val generation = authGeneration
        ui = ui.copy(busy = true, busyLabel = "正在登录…", error = "", notice = "")
        authJob = scope.launch {
            when (val result = callAuthAsync { client.loginAsync(phone, code) }) {
                is PangguaiResult.Ok -> {
                    if (generation != authGeneration) return@launch
                    val login = result.value
                    if (login.forcedBind) {
                        ui = ui.copy(
                            busy = false,
                            busyLabel = "",
                            error = "该账号需先在胖乖生活官方客户端完成手机号绑定",
                        )
                        return@launch
                    }
                    // 保存是磁盘 + Keystore 操作，放 IO；所有凭证写入串行化，避免与旧会话清理竞争。
                    val saved = storeMutex.withLock {
                        withContext(Dispatchers.IO) { store.save(PangguaiSession(login.token, phone)) }
                    }
                    if (generation != authGeneration) return@launch
                    val epoch = ++accountEpoch
                    cooldownJob?.cancel()
                    cooldownJob = null
                    smsDeadlineElapsed = null
                    query.reset()
                    client = newClient(login.token)
                    currentPhone = phone
                    val base = if (login.newRegister) {
                        "登录成功，已创建胖乖账号"
                    } else {
                        "登录成功"
                    }
                    ui = PangguaiUiState(
                        sessionLoading = false,
                        loggedIn = true,
                        maskedPhone = maskPhone(phone),
                        favoritesLoading = true,
                        // 凭证保存失败也不能丢掉刚获得的登录态：保留内存会话并明确告知。
                        notice = if (saved) base else "$base，但登录凭证保存失败，本次登录仅在本次运行期间有效",
                    )
                    val favorites = withContext(Dispatchers.IO) { favoritesStore.load(phone) }
                    if (epoch == accountEpoch) {
                        ui = ui.copy(favorites = favorites, favoritesLoading = false)
                    }
                }
                is PangguaiResult.Err -> loginFailed(result)
            }
        }
    }

    /**
     * 退出登录：立即清空内存中的 token、手机号、当前设备结果与收藏，
     * 再在 IO 线程清除本机上保存的凭证密文。
     */
    fun logout() {
        if (!ui.loggedIn) return
        ++accountEpoch
        cancelAuthWork()
        smsDeadlineElapsed = null
        query.reset()
        client = newClient("")
        currentPhone = ""
        sessionLoadGeneration++
        val epoch = accountEpoch
        ui = PangguaiUiState(sessionLoading = false, notice = "已退出胖乖生活")
        scope.launch {
            val cleared = storeMutex.withLock {
                withContext(Dispatchers.IO) { store.clear() }
            }
            if (epoch == accountEpoch && !cleared) {
                ui = ui.copy(notice = "已退出胖乖生活，但本机登录凭证清理失败，请重试或清除应用数据")
            }
        }
    }

    /**
     * 任意只读接口返回 401：丢弃内存会话与设备结果，清掉本机旧凭证，
     * 保留手机号便于用户在登录卡片里直接重新获取验证码。
     */
    private fun expireSession() {
        if (!ui.loggedIn) return
        val previousPhone = currentPhone
        ++accountEpoch
        cancelAuthWork()
        smsDeadlineElapsed = null
        query.reset()
        client = newClient("")
        currentPhone = ""
        val epoch = accountEpoch
        ui = PangguaiUiState(
            sessionLoading = false,
            phoneInput = previousPhone,
            error = "登录已过期，请重新登录",
        )
        scope.launch {
            val cleared = storeMutex.withLock {
                withContext(Dispatchers.IO) { store.clear() }
            }
            if (epoch == accountEpoch && !cleared) {
                ui = ui.copy(error = "登录已过期，请重新登录。本机旧凭证清理失败，请稍后重试。")
            }
        }
    }

    // ---------------- 设备只读查询 ----------------

    fun updateLookupInput(value: String) {
        if (!ui.loggedIn) return
        val next = value.take(2048)
        if (next == ui.lookupInput) return
        // 输入变了：取消在途查询并清空旧设备结果，避免旧响应覆盖新输入。
        query.reset()
        ui = ui.copy(lookupInput = next, lookupInputError = "")
    }

    /** 切换“自动识别 / 字段”选择；切换会作废旧查询，避免用新字段解释旧结果。 */
    fun setLookupMode(mode: String?) {
        if (!ui.loggedIn) return
        val checked = mode?.takeIf { it in PangguaiClient.SCAN_KEYS }
        if (checked == ui.lookupMode) return
        query.reset()
        ui = ui.copy(lookupMode = checked, lookupInputError = "")
    }

    /**
     * 相机/相册识别成功：自动填入二维码原始链接并按“自动识别”查询。
     * 即使之前选中过手动字段，也回到自动识别语义。
     */
    fun submitScannedCode(raw: String) {
        if (!ui.loggedIn || ui.sessionLoading) return
        val trimmed = raw.trim().take(2048)
        query.reset()
        ui = ui.copy(lookupInput = trimmed, lookupMode = null, lookupInputError = "")
        lookup(trimmed, null)
    }

    /**
     * @param explicitKey 为 null 时从二维码链接自动识别；否则按用户选择的字段提交输入值。
     */
    fun lookup(input: String = ui.lookupInput, explicitKey: String? = ui.lookupMode) {
        if (!ui.loggedIn || ui.sessionLoading) return
        val trimmed = input.trim().take(2048)
        val checkedMode = explicitKey?.takeIf { it in PangguaiClient.SCAN_KEYS }
        val target = if (checkedMode == null) {
            PangguaiQr.parse(trimmed)
        } else {
            PangguaiQr.explicit(checkedMode, trimmed)
        }
        if (target == null) {
            query.reset()
            ui = ui.copy(
                lookupMode = checkedMode,
                lookupInputError = if (checkedMode == null) {
                    "未识别到设备参数。请粘贴胖乖设备二维码链接，或展开“手动输入设备编码”选择类型后输入。"
                } else {
                    "请输入有效的设备编码。"
                },
            )
            return
        }
        ui = ui.copy(lookupInput = trimmed, lookupMode = checkedMode, lookupInputError = "")
        query.lookup(target)
    }

    fun retryDetails() {
        if (ui.loggedIn) query.retryDetails()
    }

    fun retryAttachments() {
        if (ui.loggedIn) query.retryAttachments()
    }

    fun retryReserves() {
        if (ui.loggedIn) query.retryReserves()
    }

    fun retryStatus() {
        if (ui.loggedIn) query.retryStatus()
    }

    // ---------------- 本机收藏（按账号隔离） ----------------

    /** 收藏当前已识别的设备；返回前已把结果写入 UI 状态，失败会回滚并提示。 */
    fun addFavorite(customName: String = "") {
        if (!ui.loggedIn) return
        val phone = currentPhone
        if (phone.isBlank()) {
            ui = ui.copy(notice = "当前账号登录信息不完整，暂不能使用本机收藏")
            return
        }
        val snapshot = ui.device
        if (snapshot.scan == null || snapshot.lookupKey.isBlank() || snapshot.lookupValue.isBlank()) {
            ui = ui.copy(notice = "请先成功识别一台设备，再添加收藏")
            return
        }
        val target = PangguaiQr.explicit(snapshot.lookupKey, snapshot.lookupValue) ?: return
        val epoch = accountEpoch
        scope.launch {
            favoritesMutex.withLock {
                if (epoch != accountEpoch) return@withLock
                val existing = ui.favorites
                if (existing.any { it.key == target.key && it.value == target.value }) {
                    ui = ui.copy(notice = "该设备已在收藏中")
                    return@withLock
                }
                val next = PangguaiFavoriteRules.add(
                    items = existing,
                    target = target,
                    customName = customName,
                    nowMs = System.currentTimeMillis(),
                )
                if (next == null) {
                    ui = ui.copy(
                        notice = "最多可收藏 ${PangguaiFavoriteRules.MAX_FAVORITES} 台设备，请先删除不需要的收藏",
                    )
                    return@withLock
                }
                val added = next.last()
                ui = ui.copy(favorites = next)
                val saved = withContext(Dispatchers.IO) { favoritesStore.save(phone, next) }
                if (epoch != accountEpoch) return@withLock
                if (!saved) {
                    ui = ui.copy(favorites = existing, notice = "收藏保存失败，请重试")
                } else {
                    ui = ui.copy(notice = "已收藏：${added.displayName}")
                }
            }
        }
    }

    fun renameFavorite(id: String, newName: String) {
        if (!ui.loggedIn) return
        val phone = currentPhone
        if (phone.isBlank()) return
        val epoch = accountEpoch
        scope.launch {
            favoritesMutex.withLock {
                if (epoch != accountEpoch) return@withLock
                val existing = ui.favorites
                if (existing.none { it.id == id }) return@withLock
                val cleaned = PangguaiFavoriteRules.sanitizeName(newName)
                val next = PangguaiFavoriteRules.rename(existing, id, cleaned)
                if (next == existing) {
                    return@withLock
                }
                ui = ui.copy(favorites = next)
                val saved = withContext(Dispatchers.IO) { favoritesStore.save(phone, next) }
                if (epoch != accountEpoch) return@withLock
                if (!saved) {
                    ui = ui.copy(favorites = existing, notice = "重命名保存失败，请重试")
                } else {
                    ui = ui.copy(notice = if (cleaned.isBlank()) "已恢复默认名称" else "已更新收藏名称")
                }
            }
        }
    }

    fun removeFavorite(id: String) {
        if (!ui.loggedIn) return
        val phone = currentPhone
        if (phone.isBlank()) return
        val epoch = accountEpoch
        scope.launch {
            favoritesMutex.withLock {
                if (epoch != accountEpoch) return@withLock
                val existing = ui.favorites
                val next = PangguaiFavoriteRules.remove(existing, id)
                if (next.size == existing.size) return@withLock
                ui = ui.copy(favorites = next)
                val saved = withContext(Dispatchers.IO) { favoritesStore.save(phone, next) }
                if (epoch != accountEpoch) return@withLock
                if (!saved) {
                    ui = ui.copy(favorites = existing, notice = "取消收藏失败，请重试")
                } else {
                    ui = ui.copy(notice = "已取消收藏")
                }
            }
        }
    }

    /** 点击收藏重新查询：使用保存时校验过的 key/value，不依赖完整二维码链接。 */
    fun lookupFavorite(favorite: PangguaiFavorite) {
        if (!ui.loggedIn) return
        val target = PangguaiQr.explicit(favorite.key, favorite.value) ?: return
        query.reset()
        ui = ui.copy(
            lookupInput = favorite.value,
            lookupMode = favorite.key,
            lookupInputError = "",
        )
        query.lookup(target)
    }

    /** ViewModel 清理时释放在途任务；viewModelScope 本身由系统取消。 */
    fun onCleared() {
        ++authGeneration
        ++sessionLoadGeneration
        cancelAuthWork()
        query.reset()
    }
}

internal fun normalizePhone(raw: String): String {
    var value = raw.filter { it.isDigit() || it == '+' }
    if (value.startsWith("+86")) value = value.removePrefix("+86")
    if (value.length == 13 && value.startsWith("86")) value = value.removePrefix("86")
    return value.filter { it.isDigit() }
}

internal fun isValidPhone(phone: String): Boolean = phone.matches(Regex("^1[3-9]\\d{9}$"))

internal fun maskPhone(phone: String): String =
    if (phone.length == 11) "${phone.take(3)}****${phone.takeLast(4)}" else "已登录"
