package com.ptu.campus.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ptu.campus.youxi.YouxiApi
import com.ptu.campus.youxi.YouxiClient
import com.ptu.campus.youxi.YouxiDevice
import com.ptu.campus.youxi.YouxiDeviceQuery
import com.ptu.campus.youxi.YouxiDeviceSnapshot
import com.ptu.campus.youxi.YouxiDeviceType
import com.ptu.campus.youxi.YouxiDeviceOffer
import com.ptu.campus.youxi.YouxiLoadStatus
import com.ptu.campus.youxi.YouxiOrderStatus
import com.ptu.campus.youxi.YouxiRentMode
import com.ptu.campus.youxi.formatYouxiYuan
import com.ptu.campus.youxi.YouxiCaptcha
import com.ptu.campus.youxi.YouxiLoginClient
import com.ptu.campus.youxi.YouxiPhone
import com.ptu.campus.youxi.YouxiResult
import com.ptu.campus.youxi.YouxiSession
import com.ptu.campus.youxi.YouxiSessionLoad
import com.ptu.campus.youxi.YouxiSessionStore
import com.ptu.campus.youxi.YouxiTokenExpiry
import com.ptu.campus.youxi.YouxiWechatPay
import com.ptu.campus.youxi.YouxiWechatPayBridge
import com.ptu.campus.youxi.YouxiWechatPayLauncher
import com.ptu.campus.youxi.YouxiWechatPayResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class YouxiUiState(
    /** 启动时正在从系统密钥库解密本机令牌。 */
    val sessionLoading: Boolean = true,
    /** 旧令牌暂时读不出来：不清除、不当作未登录，提示重试。 */
    val sessionLoadFailed: Boolean = false,
    val loggedIn: Boolean = false,
    /** 用户粘贴中的令牌；登录成功后清空，不在内存里留副本。 */
    val tokenInput: String = "",
    /** 登录方式：true = 手机号 + 短信验证码（默认），false = 令牌粘贴（兵底）。 */
    val smsLogin: Boolean = true,
    val phoneInput: String = "",
    val captchaInput: String = "",
    val smsCodeInput: String = "",
    /** 可选的微信授权码：从 `/login?wxCode=…` 带进来自动填。 */
    val wxCode: String = "",
    /** 当前图形码；null 表示还没取或加载失败。 */
    val captcha: YouxiCaptcha? = null,
    val captchaLoading: Boolean = false,
    /** 短信已下发，可以输入验证码。 */
    val smsSent: Boolean = false,
    /** 距离下次允许发送短信的秒数；> 0 时按钮禁用。 */
    val smsCooldown: Int = 0,
    val busy: Boolean = false,
    val busyLabel: String = "",
    val error: String = "",
    val notice: String = "",
    val deviceType: Int = YouxiDeviceType.WASHER,
    val device: YouxiDeviceSnapshot = YouxiDeviceSnapshot(),
    /** 下单面板：只在用户点了某台设备的「下单」后才有内容。 */
    val order: YouxiOrderUi = YouxiOrderUi(),
)

/**
 * 下单面板的状态。流程与官方 H5 `mode-pay` / `washer-ball` 一致：
 * 设备详情（套餐）→ 查价 → 创建待支付订单 → App 内调起微信支付（或复制订单号到微信悠洗付款）
 * → 查支付状态 → 提交启动。
 */
data class YouxiOrderUi(
    val imei: String = "",
    val deviceName: String = "",
    val deviceType: Int = YouxiDeviceType.WASHER,
    val loading: Boolean = false,
    /** 设备详情（套餐）读取失败。 */
    val error: String = "",
    val offer: YouxiDeviceOffer? = null,
    val modelCode: String = "",
    /** 已格式化的应付金额（两位小数）；空串表示还没拿到。 */
    val price: String = "",
    val priceLoading: Boolean = false,
    val priceError: String = "",
    val creating: Boolean = false,
    val orderNumber: String = "",
    val checking: Boolean = false,
    /** 最近一次查到的 payState；null 表示还没查过。 */
    val payState: Int? = null,
    val orderStateName: String = "",
    val starting: Boolean = false,
    /** 正在向悠洗请求微信支付参数或等待微信客户端回调。 */
    val paying: Boolean = false,
    /** 余额支付请求在途。 */
    val balancePaying: Boolean = false,
    /** 弹出余额支付二次确认：余额支付直接扣款，没有收银台可反悔。 */
    val balanceConfirm: Boolean = false,
    val started: Boolean = false,
    /** 创建订单 / 查支付状态 / 支付 / 启动失败的原因。 */
    val actionError: String = "",
    /** 操作进展提示（成功文案）。 */
    val message: String = "",
) {
    val open: Boolean get() = imei.isNotBlank()
    val paid: Boolean get() = payState == YouxiOrderStatus.PAID
    val selectedMode: YouxiRentMode? get() = offer?.mode(modelCode)
    /** 创建、查单、支付、启动任一在途时，套餐与按钮都锁住，避免重复提交。 */
    val busy: Boolean get() = creating || checking || starting || paying || balancePaying
}

/**
 * 悠洗页面的状态机：登录 + 周边洗烘设备查询 + 下单与支付后启动。
 *
 * 悠洗的设备接口只能通过其微信 H5 会话访问（登录态由微信公众号授权下发），
 * 因此本模块不做短信/微信登录，而是让用户粘贴自己账号的会话令牌，
 * 校验通过后加密保存在本机。创建订单后可在本模块调起微信支付：向悠洗取参数（payWay = 2）
 * 后原样交给微信 OpenSDK；不扣余额、不碰优惠券与会员卡、不预约，也不保存任何支付签名。
 *
 * 所有协程都跑在传入的 [scope]（AppViewModel.viewModelScope）上：
 * 页面销毁时查询任务随之取消，OkHttp 异步 Call 通过 invokeOnCancellation 取消到底层请求。
 */
class YouxiController(
    private val app: Application,
    private val scope: CoroutineScope,
) {
    private val store by lazy { YouxiSessionStore(app) }
    private val loginClient = YouxiLoginClient()
    private val storeMutex = Mutex()

    private var client: YouxiClient = YouxiClient()

    /** 供查询编排器调用：始终转发到当前登录态的 client，而不是创建时的旧实例。 */
    private val deviceApi: YouxiApi = object : YouxiApi {
        override suspend fun userInfo() = client.userInfo()
        override suspend fun marketUser() = client.marketUser()
        override suspend fun devices(deviceType: Int) = client.devices(deviceType)
        override suspend fun states() = client.states()
    }

    /** 登录、退出、过期时递增；异步保存/清理任务据此丢弃过期的界面更新。 */
    private var accountEpoch = 0L
    private var authGeneration = 0L
    private var authJob: Job? = null
    private var sessionLoadGeneration = 0L
    /** 下单面板的代次：收起、重开、换设备、退出时递增，迟到的查价/查单响应据此丢弃。 */
    private var orderToken = 0L
    private var priceToken = 0L
    /** 最近一次调起微信支付时的订单号；微信结果回来时据此丢弃不属于当前面板的迟到回调。 */
    @Volatile
    private var payingOrderNumber = ""

    var ui by mutableStateOf(YouxiUiState())
        private set

    private val query = YouxiDeviceQuery(
        scope = scope,
        api = deviceApi,
        onState = { snapshot -> ui = ui.copy(device = snapshot) },
        onUnauthorized = { expireSession() },
    )

    init {
        startSessionLoad()
        // 微信支付回调页（WXPayEntryActivity）经桥投递结果；控制器随 AppViewModel 存活。
        scope.launch {
            YouxiWechatPayBridge.results.collect { result -> onWechatPayResult(result) }
        }
    }

    // ---------------- 会话加载 ----------------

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
                    YouxiSessionLoad.Unreadable
                }
            }
            if (generation != sessionLoadGeneration) return@launch
            when (load) {
                is YouxiSessionLoad.Empty -> {
                    ui = ui.copy(sessionLoading = false)
                }

                is YouxiSessionLoad.Unreadable -> {
                    // 密文保持原样，等用户重试；不覆盖、不清除。
                    ui = ui.copy(sessionLoading = false, sessionLoadFailed = true)
                }

                is YouxiSessionLoad.Ready -> {
                    accountEpoch++
                    client = YouxiClient(token = load.session.token)
                    ui = YouxiUiState(
                        sessionLoading = false,
                        loggedIn = true,
                        deviceType = ui.deviceType,
                        device = YouxiDeviceSnapshot(deviceType = ui.deviceType),
                    )
                    query.refresh(ui.deviceType)
                }

                is YouxiSessionLoad.Expired -> {
                    // 令牌确实过期了：保留密文（不删、不清空），只把界面切回登录卡片并说清原因。
                    ui = YouxiUiState(
                        sessionLoading = false,
                        deviceType = ui.deviceType,
                        error = "本机保存的悠洗令牌已过期（有效期约半年），请重新登录",
                    )
                }
            }
        }
    }

    /** 启动时令牌读取失败后的重试入口。 */
    fun retryLoadSession() {
        if (ui.sessionLoading || ui.loggedIn) return
        startSessionLoad()
    }

    /**
     * 回到悠洗页时补一次刷新。
     *
     * 切后台久了再回来，OkHttp 复用的那条连接多半已经死掉，用户看到的是空的设备列表且永远不会自己恢复；
     * 之前已经报过「网络请求失败」的，回页时直接重试。这里只处理查询，不碰 legacy 的读盘流程：
     * [startSessionLoad] 从不覆盖内存里的 [client]，所以重试不会把刚登录的会话盖成旧令牌。
     */
    fun onShown() {
        if (!ui.loggedIn || ui.sessionLoading) return
        val device = ui.device
        if (device.isBusy) return
        val failedByNetwork = device.devicesStatus == YouxiLoadStatus.ERROR &&
            (device.devicesError.contains("网络") || device.devicesError.contains("超时"))
        val neverLoaded = device.devicesStatus == YouxiLoadStatus.IDLE &&
            device.userStatus == YouxiLoadStatus.IDLE
        if (!failedByNetwork && !neverLoaded) return
        query.refresh(ui.deviceType)
    }

    // ---------------- 令牌登录 ----------------

    // ---------------- 短信登录（图形码 → 短信 → 令牌） ----------------

    /** 手机号输入：只保留数字，实时去掉空格与 +86，避免用户粘贴带格式的号码。 */
    fun updatePhone(value: String) {
        if (ui.loggedIn || ui.sessionLoading || ui.busy) return
        val next = YouxiPhone.normalize(value.take(MAX_PHONE_INPUT))
        if (next == ui.phoneInput) return
        ui = ui.copy(phoneInput = next, error = "")
    }

    fun updateCaptchaInput(value: String) {
        if (ui.loggedIn || ui.sessionLoading || ui.busy) return
        val next = value.filter { !it.isWhitespace() && !it.isISOControl() }.take(MAX_CAPTCHA_INPUT)
        if (next == ui.captchaInput) return
        ui = ui.copy(captchaInput = next, error = "")
    }

    fun updateSmsCode(value: String) {
        if (ui.loggedIn || ui.sessionLoading || ui.busy) return
        val next = value.filter { it.isDigit() }.take(MAX_SMS_INPUT)
        if (next == ui.smsCodeInput) return
        ui = ui.copy(smsCodeInput = next, error = "")
    }

    /** 从 `/login?wxCode=…` 带进来的授权码；空串表示纯短信登录（服务端接受）。 */
    fun updateWxCode(value: String) {
        if (ui.busy) return
        val next = value.trim().take(MAX_WX_INPUT)
        if (next == ui.wxCode) return
        ui = ui.copy(wxCode = next)
    }

    fun switchLoginMode(sms: Boolean) {
        if (ui.loggedIn || ui.busy) return
        if (ui.smsLogin == sms) return
        ui = ui.copy(smsLogin = sms, error = "", notice = "")
    }

    /** 拉一张新的图形码；每次发短信失败后都必须重新拉，因为 token 与 code 是成对的。 */
    fun refreshCaptcha() {
        if (ui.loggedIn || ui.sessionLoading || ui.captchaLoading) return
        val generation = ++authGeneration
        ui = ui.copy(captchaLoading = true, error = "", captchaInput = "", captcha = null)
        scope.launch {
            val result = callAsync { loginClient.captchaSync() }
            if (generation != authGeneration) return@launch
            ui = when (result) {
                is YouxiResult.Ok -> ui.copy(
                    captchaLoading = false,
                    captcha = result.value,
                    captchaInput = "",
                )

                is YouxiResult.Err -> ui.copy(
                    captchaLoading = false,
                    captcha = null,
                    error = result.message,
                )
            }
        }
    }

    /** 发送短信：需要手机号 + 图形码 + 图形码 token 三者齐全。 */
    fun sendSms() {
        if (ui.loggedIn || ui.sessionLoading || ui.busy || ui.captchaLoading) return
        if (ui.smsCooldown > 0) return
        val phone = YouxiPhone.normalize(ui.phoneInput)
        if (!YouxiPhone.isValidMainlandMobile(phone)) {
            ui = ui.copy(error = "请填写 11 位中国大陆手机号")
            return
        }
        val captcha = ui.captcha
        if (captcha == null || captcha.isEmpty) {
            ui = ui.copy(error = "图形码还没加载出来，请点击刷新")
            return
        }
        if (ui.captchaInput.isBlank()) {
            ui = ui.copy(error = "请输入图中的图形码")
            return
        }
        val generation = ++authGeneration
        ui = ui.copy(busy = true, busyLabel = "正在发送短信…", error = "", notice = "")
        scope.launch {
            val result = callAsync {
                loginClient.sendSmsSync(phone, ui.captchaInput, captcha.token)
            }
            if (generation != authGeneration) return@launch
            when (result) {
                is YouxiResult.Ok -> {
                    ui = ui.copy(
                        busy = false,
                        busyLabel = "",
                        smsSent = true,
                        smsCooldown = SMS_COOLDOWN_SEC,
                        notice = "验证码已发送至 ${YouxiPhone.mask(phone)}",
                    )
                    startCooldown(generation)
                }

                is YouxiResult.Err -> {
                    // 图形码多数是一次性的：失败后立刻换一张，免得用户对着旧图反复试。
                    ui = ui.copy(busy = false, busyLabel = "", error = result.message)
                    refreshCaptcha()
                }
            }
        }
    }

    /** 用短信验证码换令牌；成功后与令牌粘贴走同一条落盘路径。 */
    fun submitSmsLogin() {
        if (ui.loggedIn || ui.sessionLoading || ui.busy) return
        val phone = YouxiPhone.normalize(ui.phoneInput)
        if (!YouxiPhone.isValidMainlandMobile(phone)) {
            ui = ui.copy(error = "请填写 11 位中国大陆手机号")
            return
        }
        if (ui.smsCodeInput.length < MIN_SMS_LENGTH) {
            ui = ui.copy(error = "请输入短信里的验证码")
            return
        }
        val generation = ++authGeneration
        authJob?.cancel()
        ui = ui.copy(busy = true, busyLabel = "正在登录…", error = "", notice = "")
        authJob = scope.launch {
            val result = callAsync {
                loginClient.loginSync(phone, ui.smsCodeInput, ui.wxCode)
            }
            if (generation != authGeneration) return@launch
            when (result) {
                is YouxiResult.Ok -> adoptSession(result.value.token, "悠洗登录成功，令牌已加密保存在本机")
                is YouxiResult.Err -> ui = ui.copy(busy = false, busyLabel = "", error = result.message)
            }
        }
    }

    private fun startCooldown(generation: Long) {
        scope.launch {
            var left = SMS_COOLDOWN_SEC
            while (left > 0) {
                kotlinx.coroutines.delay(1_000)
                if (generation != authGeneration) return@launch
                left -= 1
                ui = ui.copy(smsCooldown = left)
            }
        }
    }

    /** 会话落地：验证令牌可用 → 保存 → 切换到已登录态。短信登录与令牌登录共用。 */
    private suspend fun adoptSession(token: String, savedNotice: String) {
        // 短信登录刚换来的令牌不可能过期；这里只防时钟异常/服务端下发旧票，免得白跑一次校验再落盘。
        if (YouxiTokenExpiry.isExpired(token)) {
            ui = ui.copy(busy = false, busyLabel = "", error = "服务端返回的令牌已过期，请重新登录")
            return
        }
        val verifier = YouxiClient(token = token)
        val result = callAsync { verifier.userInfo() }
        when (result) {
            is YouxiResult.Ok -> {
                val saved = storeMutex.withLock {
                    withContext(Dispatchers.IO) { store.save(YouxiSession(token)) }
                }
                accountEpoch++
                client = verifier
                val type = ui.deviceType
                query.reset()
                ui = YouxiUiState(
                    sessionLoading = false,
                    loggedIn = true,
                    deviceType = type,
                    device = YouxiDeviceSnapshot(deviceType = type),
                    notice = if (saved) savedNotice else "登录成功，但令牌保存失败：本次运行内有效",
                )
                query.refresh(type)
            }

            is YouxiResult.Err -> ui = ui.copy(
                busy = false,
                busyLabel = "",
                error = if (result.unauthorized) "登录已通过但令牌不被接受，请重试" else result.message,
            )
        }
    }

    fun updateToken(value: String) {
        if (ui.loggedIn || ui.sessionLoading) return
        val next = value.filter { !it.isISOControl() }.take(MAX_TOKEN_INPUT)
        if (next == ui.tokenInput) return
        ui = ui.copy(tokenInput = next, error = "")
    }

    fun clearError() {
        if (ui.error.isNotBlank()) ui = ui.copy(error = "")
    }

    fun clearNotice() {
        if (ui.notice.isNotBlank()) ui = ui.copy(notice = "")
    }

    /**
     * 用 `/auth/user/info` 验证令牌：只有服务端确认能用才写入本机，
     * 避免把一条过期令牌加密存下来再反复显示「已登录但查不到数据」。
     */
    fun submitToken() {
        if (ui.busy || ui.loggedIn || ui.sessionLoading) return
        val token = YouxiClient.normalizeToken(ui.tokenInput)
        if (!YouxiClient.looksLikeToken(token)) {
            ui = ui.copy(error = "令牌格式不正确：应为官方 H5 的 authorization 值（三段式 JWT，可带「Bearer 」前缀）")
            return
        }
        if (YouxiTokenExpiry.isExpired(token)) {
            ui = ui.copy(error = "这条令牌已经过期，请从官方 H5 重新复制一条新的 authorization")
            return
        }
        val generation = ++authGeneration
        authJob?.cancel()
        ui = ui.copy(busy = true, busyLabel = "正在校验令牌…", error = "", notice = "")
        authJob = scope.launch {
            val verifier = YouxiClient(token = token)
            val result = callAsync { verifier.userInfo() }
            if (generation != authGeneration) return@launch
            when (result) {
                is YouxiResult.Ok -> {
                    val saved = storeMutex.withLock {
                        withContext(Dispatchers.IO) { store.save(YouxiSession(token)) }
                    }
                    if (generation != authGeneration) return@launch
                    accountEpoch++
                    client = verifier
                    val type = ui.deviceType
                    query.reset()
                    ui = YouxiUiState(
                        sessionLoading = false,
                        loggedIn = true,
                        deviceType = type,
                        device = YouxiDeviceSnapshot(deviceType = type),
                        // 保存失败也不能丢掉刚验证过的会话：保留内存态并明确告知。
                        notice = if (saved) {
                            "悠洗令牌已验证并加密保存在本机"
                        } else {
                            "令牌已验证，但本机保存失败，本次登录仅在本次运行期间有效"
                        },
                    )
                    query.refresh(type)
                }

                is YouxiResult.Err -> {
                    ui = ui.copy(
                        busy = false,
                        busyLabel = "",
                        error = if (result.unauthorized) {
                            "令牌已失效或不属于悠洗账号，请重新从官方 H5 复制"
                        } else {
                            result.message
                        },
                    )
                }
            }
        }
    }

    // ---------------- 设备查询 ----------------

    fun switchDeviceType(type: Int) {
        if (!ui.loggedIn) return
        val next = if (type in YouxiDeviceType.ALL) type else YouxiDeviceType.WASHER
        if (next == ui.deviceType && ui.device.devicesStatus != YouxiLoadStatus.IDLE) return
        ui = ui.copy(deviceType = next)
        query.refresh(next)
    }

    fun refresh() {
        if (!ui.loggedIn) return
        query.refresh(ui.deviceType)
    }

    fun retryDevices() {
        if (ui.loggedIn) query.retryDevices()
    }

    fun retryStates() {
        if (ui.loggedIn) query.retryStates()
    }

    fun retryUser() {
        if (ui.loggedIn) query.retryUser()
    }

    // ---------------- 下单与启动 ----------------

    /**
     * 打开某台设备的下单面板并读取设备详情（套餐、工作状态、是否支持立即启动）。
     * 已有一笔未启动的订单时不切换到别的设备，避免丢掉订单号。
     */
    fun openOrder(device: YouxiDevice) {
        if (!ui.loggedIn) return
        val current = ui.order
        if (current.creating || current.starting || current.paying || current.balancePaying) return
        if (current.orderNumber.isNotBlank() && !current.started) {
            if (current.imei != device.imei) {
                ui = ui.copy(notice = "还有一笔订单（${current.orderNumber}）未启动，请先完成或收起它再下单其他设备")
            }
            return
        }
        if (current.imei == device.imei && current.offer != null && !current.started) return
        if (device.imei.isBlank()) {
            ui = ui.copy(notice = "这台设备没有返回设备编号，暂时无法下单")
            return
        }
        val epoch = accountEpoch
        val token = ++orderToken
        priceToken++
        ui = ui.copy(
            order = YouxiOrderUi(
                imei = device.imei,
                deviceName = device.displayTitle,
                deviceType = if (device.deviceType in YouxiDeviceType.ALL) device.deviceType else YouxiDeviceType.WASHER,
                loading = true,
            ),
        )
        scope.launch {
            val result = callAsync { client.deviceOffer(device.imei) }
            if (epoch != accountEpoch || token != orderToken) return@launch
            when (result) {
                is YouxiResult.Ok -> {
                    val offer = result.value
                    val mode = offer.defaultMode
                    ui = ui.copy(
                        order = ui.order.copy(
                            loading = false,
                            error = "",
                            offer = offer,
                            modelCode = mode?.modelCode.orEmpty(),
                            price = "",
                            priceLoading = mode != null,
                            priceError = "",
                        ),
                    )
                    if (mode != null) loadOrderPrice(epoch, token, device.imei, mode.modelCode)
                }

                is YouxiResult.Err -> {
                    if (result.unauthorized) {
                        expireSession()
                    } else {
                        ui = ui.copy(order = ui.order.copy(loading = false, error = result.message))
                    }
                }
            }
        }
    }

    /** 详情读取失败后的重试（沿用同一个 imei）。 */
    fun retryOrderOffer() {
        val order = ui.order
        if (!ui.loggedIn || !order.open || order.loading) return
        val epoch = accountEpoch
        val token = ++orderToken
        ui = ui.copy(order = order.copy(loading = true, error = ""))
        scope.launch {
            val result = callAsync { client.deviceOffer(order.imei) }
            if (epoch != accountEpoch || token != orderToken) return@launch
            when (result) {
                is YouxiResult.Ok -> {
                    val offer = result.value
                    val mode = offer.defaultMode
                    ui = ui.copy(
                        order = ui.order.copy(
                            loading = false,
                            offer = offer,
                            modelCode = mode?.modelCode.orEmpty(),
                            price = "",
                            priceLoading = mode != null,
                            priceError = "",
                        ),
                    )
                    if (mode != null) loadOrderPrice(epoch, token, order.imei, mode.modelCode)
                }

                is YouxiResult.Err -> {
                    if (result.unauthorized) expireSession()
                    else ui = ui.copy(order = ui.order.copy(loading = false, error = result.message))
                }
            }
        }
    }

    private fun loadOrderPrice(epoch: Long, token: Long, imei: String, model: String) {
        val priceGen = ++priceToken
        ui = ui.copy(order = ui.order.copy(priceLoading = true, priceError = "", price = ""))
        scope.launch {
            val result = callAsync { client.orderPrice(imei, model) }
            if (epoch != accountEpoch || token != orderToken || priceGen != priceToken) return@launch
            if (ui.order.modelCode != model) return@launch
            when (result) {
                is YouxiResult.Ok -> ui = ui.copy(
                    order = ui.order.copy(priceLoading = false, price = formatYouxiYuan(result.value)),
                )

                is YouxiResult.Err -> {
                    if (result.unauthorized) {
                        expireSession()
                    } else {
                        ui = ui.copy(order = ui.order.copy(priceLoading = false, priceError = result.message))
                    }
                }
            }
        }
    }

    /** 查价失败后重试当前套餐。 */
    fun retryOrderPrice() {
        val order = ui.order
        if (!ui.loggedIn || order.busy || order.priceLoading) return
        if (order.offer == null || order.modelCode.isBlank()) return
        loadOrderPrice(accountEpoch, orderToken, order.imei, order.modelCode)
    }

    /** 切换套餐并重新查价。订单一旦生成就不能再改套餐。 */
    fun selectOrderModel(modelCode: String) {
        val order = ui.order
        if (!ui.loggedIn || order.busy || order.orderNumber.isNotBlank()) return
        val offer = order.offer ?: return
        if (offer.mode(modelCode) == null || modelCode == order.modelCode) return
        ui = ui.copy(order = order.copy(modelCode = modelCode, actionError = "", message = ""))
        loadOrderPrice(accountEpoch, orderToken, order.imei, modelCode)
    }

    /**
     * 创建待支付订单。`orderMinutes`：设备允许立即启动时传 0，否则不预约（空串）。
     * 只创建订单、不扣款；支付由用户点「微信支付」或自行到微信悠洗完成。
     */
    fun createOrder() {
        val order = ui.order
        if (!ui.loggedIn || order.busy || order.orderNumber.isNotBlank()) return
        val offer = order.offer ?: return
        if (!offer.canOrder) {
            ui = ui.copy(order = order.copy(actionError = "设备当前不是空闲状态，暂时不能下单"))
            return
        }
        val mode = order.selectedMode
        if (mode == null) {
            ui = ui.copy(order = order.copy(actionError = "请先选择洗涤套餐"))
            return
        }
        val epoch = accountEpoch
        val token = orderToken
        val orderMinutes = if (offer.immediateStart) 0 else null
        ui = ui.copy(order = order.copy(creating = true, actionError = "", message = ""))
        scope.launch {
            val result = callAsync { client.createOrder(order.imei, mode.modelCode, orderMinutes) }
            if (epoch != accountEpoch || token != orderToken) return@launch
            when (result) {
                is YouxiResult.Ok -> ui = ui.copy(
                    order = ui.order.copy(
                        creating = false,
                        orderNumber = result.value,
                        payState = null,
                        orderStateName = "",
                        message = "订单已创建，未扣款。点「微信支付」在微信收银台付款，也可以复制订单号到微信悠洗付款",
                    ),
                )

                is YouxiResult.Err -> {
                    if (result.unauthorized) {
                        expireSession()
                    } else {
                        ui = ui.copy(
                            order = ui.order.copy(
                                creating = false,
                                actionError = result.message + "。若请求可能已到达服务端，请先到微信悠洗的订单列表确认是否已生成，避免重复下单",
                            ),
                        )
                    }
                }
            }
        }
    }

    /** 用户从微信付款回来后手动刷新支付状态（`payState == 1` 才算已支付）。 */
    fun refreshOrderPayState() {
        val order = ui.order
        if (!ui.loggedIn || order.busy || order.orderNumber.isBlank()) return
        val epoch = accountEpoch
        val token = orderToken
        ui = ui.copy(order = order.copy(checking = true, actionError = "", message = ""))
        scope.launch {
            val result = callAsync { client.orderState(order.orderNumber) }
            if (epoch != accountEpoch || token != orderToken) return@launch
            when (result) {
                is YouxiResult.Ok -> {
                    val status = result.value
                    ui = ui.copy(
                        order = ui.order.copy(
                            checking = false,
                            payState = status.payState,
                            orderStateName = status.orderStateName,
                            message = if (status.paid) "已支付，可以启动设备了" else "尚未查到支付成功，完成支付后再刷新",
                        ),
                    )
                }

                is YouxiResult.Err -> {
                    if (result.unauthorized) {
                        expireSession()
                    } else {
                        ui = ui.copy(order = ui.order.copy(checking = false, actionError = result.message))
                    }
                }
            }
        }
    }

    /** 对已支付的订单提交启动（`/washer/operate/start`）；成功后刷新设备列表。 */
    fun startOrderDevice() {
        val order = ui.order
        if (!ui.loggedIn || order.starting || order.started || order.busy) return
        if (order.orderNumber.isBlank()) return
        if (!order.paid) {
            ui = ui.copy(order = order.copy(actionError = "还没有查到支付成功，请先完成微信支付并刷新支付状态"))
            return
        }
        val epoch = accountEpoch
        val token = orderToken
        ui = ui.copy(order = order.copy(starting = true, actionError = "", message = ""))
        scope.launch {
            val result = callAsync { client.startDevice(order.imei, order.orderNumber, order.deviceType) }
            if (epoch != accountEpoch || token != orderToken) return@launch
            when (result) {
                is YouxiResult.Ok -> {
                    ui = ui.copy(
                        order = ui.order.copy(
                            starting = false,
                            started = true,
                            message = "已提交启动：如果没有马上启动，请耐心等待 3 分钟，系统会自动启动",
                        ),
                    )
                    // 设备状态变了：重新拉一遍周边设备与状态码表。
                    query.refresh(ui.deviceType)
                }

                is YouxiResult.Err -> {
                    if (result.unauthorized) {
                        expireSession()
                    } else {
                        ui = ui.copy(order = ui.order.copy(starting = false, actionError = result.message))
                    }
                }
            }
        }
    }

    /**
     * 对当前待支付订单调起微信支付：向悠洗取参数（`/washer/order/pay/v1`）后交给微信 OpenSDK。
     *
     * 请求在途或等待微信回调期间 [YouxiOrderUi.paying] 为 true，重复点击无效。
 * 悠洗只返回公众号 JSAPI 参数时自动打开微信内官方订单页，并复制待支付订单号。
     */
    fun payOrderWithWechat() {
        val order = ui.order
        if (!ui.loggedIn || order.busy || order.started || order.paid) return
        val number = order.orderNumber
        if (number.isBlank()) return
        val epoch = accountEpoch
        val token = orderToken
        payingOrderNumber = number
        // 切到微信支付时收起余额确认框：两种通道只会走一条。
        ui = ui.copy(
            order = order.copy(
                paying = true,
                balanceConfirm = false,
                actionError = "",
                message = "正在向悠洗获取微信支付参数…",
            ),
        )
        scope.launch {
            // 官方微信 H5 支付通道是 JSAPI（payWay = 2）。不请求别的支付通道，
            // JSAPI 参数必须在微信内使用，缺少 APP 商户号时转到官方订单列表。
            val result = callAsync { client.payOrder(number, YouxiClient.WECHAT_PAY_WAY) }
            if (epoch != accountEpoch || token != orderToken) return@launch
            when (result) {
                is YouxiResult.Ok -> {
                    val pay = result.value
                    val problem = pay.validationError()
                    if (pay.hasJsapiPayParams) {
                        payingOrderNumber = ""
                        val wechatInstalled = YouxiWechatPayLauncher.isWechatInstalled(app)
                        val opened = wechatInstalled && YouxiWechatPayLauncher.openOfficialOrderList(app, number)
                        ui = ui.copy(
                            order = ui.order.copy(
                                paying = false,
                                message = when {
                                    opened -> "已打开微信悠洗收银台，订单号已复制。在微信内完成付款后返回本页刷新支付状态。"
                                    !wechatInstalled -> "本机未安装微信，无法调起微信支付。可以改用「余额支付」，或安装微信后重试。"
                                    else -> "微信收银台未能自动打开。订单号已复制，请手动打开微信悠洗完成付款，再回到本页刷新支付状态。"
                                },
                                actionError = "",
                            ),
                        )
                    } else if (problem != null) {
                        payingOrderNumber = ""
                        ui = ui.copy(order = ui.order.copy(paying = false, message = "", actionError = problem))
                    } else {
                        ui = ui.copy(order = ui.order.copy(message = "正在打开微信收银台…"))
                        val launchError = YouxiWechatPayLauncher.send(app, pay)
                        if (epoch != accountEpoch || token != orderToken) return@launch
                        if (launchError != null) {
                            payingOrderNumber = ""
                            ui = ui.copy(order = ui.order.copy(paying = false, message = "", actionError = launchError))
                        } else {
                            // 兜底：微信没有回调（进程被回收、回调页未收到）时不能一直锁在「等待支付」。
                            scope.launch {
                                delay(PAY_CALLBACK_TIMEOUT_MS)
                                if (epoch == accountEpoch && token == orderToken &&
                                    payingOrderNumber == number && ui.order.paying
                                ) {
                                    payingOrderNumber = ""
                                    ui = ui.copy(
                                        order = ui.order.copy(
                                            paying = false,
                                            message = "",
                                            actionError = "没有收到微信支付结果。如果已经付过款，请点「刷新支付状态」确认；否则可以重新点「微信支付」",
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }

                is YouxiResult.Err -> {
                    if (result.unauthorized) {
                        expireSession()
                    } else {
                        payingOrderNumber = ""
                        ui = ui.copy(order = ui.order.copy(paying = false, message = "", actionError = result.message))
                    }
                }
            }
        }
    }

    // ---------------- 余额支付 ----------------

    /**
     * 弹出余额支付确认。余额支付由服务端当场扣主余额 + 赠金，没有微信收银台那一步可反悔，
     * 所以点按钮不直接扣款，先核对金额与可用余额，用户再点一次「确认支付」。
     */
    fun requestBalancePay() {
        val order = ui.order
        if (!ui.loggedIn || order.busy || order.started || order.paid) return
        if (order.orderNumber.isBlank()) {
            ui = ui.copy(order = order.copy(actionError = "还没有生成待支付订单，请先点「创建订单」"))
            return
        }
        val user = ui.device.user
        val problem = when {
            user == null -> "还没有读到账号余额，先点「刷新账号」再试余额支付"
            else -> user.balanceProblem(order.price)
        }
        if (problem != null) {
            ui = ui.copy(order = order.copy(balanceConfirm = false, actionError = problem))
            return
        }
        ui = ui.copy(order = order.copy(balanceConfirm = true, actionError = "", message = ""))
    }

    /** 关掉余额支付确认框（用户改主意，或切到微信支付前）。 */
    fun cancelBalancePay() {
        if (ui.order.balanceConfirm) ui = ui.copy(order = ui.order.copy(balanceConfirm = false))
    }

    /**
     * 确认后用余额支付当前订单：`/washer/order/pay/v1 {orderNo, payWay:1}`。
     *
     * 余额支付是写请求、会实扣，所以：① 只允许在 [requestBalancePay] 置位的确认状态下调用；
     * ② 请求期间 `balancePaying` 锁住全部按钮，杜绝重复扣款；③ 无论服务端回什么，都用
     * `/washer/order/state` 复核 `payState`，并立即刷新账号余额与设备列表。
     */
    fun confirmBalancePay() {
        val order = ui.order
        if (!ui.loggedIn || !order.balanceConfirm || order.balancePaying || order.started || order.paid) return
        val number = order.orderNumber
        if (number.isBlank()) return
        val epoch = accountEpoch
        val token = orderToken
        payingOrderNumber = ""
        ui = ui.copy(
            order = order.copy(
                balanceConfirm = false,
                balancePaying = true,
                actionError = "",
                message = "正在从悠洗余额扣款（¥${order.price}）…",
            ),
        )
        scope.launch {
            val result = callAsync { client.payOrderWithBalance(number) }
            if (epoch != accountEpoch || token != orderToken) return@launch
            // 扣款请求已发出，无论成败都刷新余额：成功会减少，失败也不该继续显示旧值。
            query.retryUser()
            when (result) {
                is YouxiResult.Ok -> {
                    ui = ui.copy(
                        order = ui.order.copy(
                            balancePaying = false,
                            message = "余额支付已受理，正在向悠洗确认支付状态…",
                        ),
                    )
                    refreshOrderPayState()
                }

                is YouxiResult.Err -> {
                    if (result.unauthorized) {
                        expireSession()
                    } else {
                        ui = ui.copy(
                            order = ui.order.copy(
                                balancePaying = false,
                                message = "",
                                actionError = "余额支付未成功：${result.message}。余额不足请到微信悠洗充值，或改用微信支付；" +
                                    "不确定是否扣款时先点「刷新支付状态」核对",
                            ),
                        )
                    }
                }
            }
        }
    }

    /** 微信回调：只有 errCode = 0 才自动查单确认到账；取消/失败保持待支付并提示。 */
    private fun onWechatPayResult(result: YouxiWechatPayResult) {
        val order = ui.order
        val expected = payingOrderNumber
        if (expected.isBlank() || order.orderNumber != expected || !order.paying) return
        payingOrderNumber = ""
        when (result) {
            YouxiWechatPayResult.Succeeded -> {
                ui = ui.copy(
                    order = ui.order.copy(
                        paying = false,
                        actionError = "",
                        message = "微信已返回支付成功，正在向悠洗确认支付状态…",
                    ),
                )
                refreshOrderPayState()
            }

            YouxiWechatPayResult.Cancelled -> ui = ui.copy(
                order = ui.order.copy(
                    paying = false,
                    message = "",
                    actionError = "已取消微信支付，订单仍待支付；可以重新点「微信支付」或到微信悠洗付款",
                ),
            )

            is YouxiWechatPayResult.Failed -> ui = ui.copy(
                order = ui.order.copy(paying = false, message = "", actionError = result.message),
            )
        }
    }

    /** 收起下单面板。创建/启动请求在途时不收起，避免丢失订单号。 */
    fun dismissOrder() {
        val order = ui.order
        if (!order.open || order.creating || order.starting || order.busy) return
        ++orderToken
        priceToken++
        payingOrderNumber = ""
        ui = ui.copy(
            order = YouxiOrderUi(),
            notice = if (order.orderNumber.isNotBlank() && !order.started) {
                "已收起订单面板；订单 ${order.orderNumber} 仍待支付，可再次打开下单面板或在微信悠洗里继续支付"
            } else {
                ui.notice
            },
        )
    }

    // ---------------- 退出与过期 ----------------

    fun logout() {
        if (!ui.loggedIn) return
        ++accountEpoch
        ++authGeneration
        ++orderToken
        priceToken++
        payingOrderNumber = ""
        authJob?.cancel()
        authJob = null
        query.reset()
        client = YouxiClient()
        sessionLoadGeneration++
        val type = ui.deviceType
        val epoch = accountEpoch
        ui = YouxiUiState(sessionLoading = false, notice = "已退出悠洗", deviceType = type)
        scope.launch {
            val cleared = storeMutex.withLock {
                withContext(Dispatchers.IO) { store.clear() }
            }
            if (epoch == accountEpoch && !cleared) {
                ui = ui.copy(notice = "已退出悠洗，但本机令牌清理失败，请重试或清除应用数据")
            }
        }
    }

    /** 任意只读接口返回 401/403：丢弃内存会话并清掉本机旧令牌。 */
    private fun expireSession() {
        if (!ui.loggedIn) return
        ++accountEpoch
        ++authGeneration
        ++orderToken
        priceToken++
        payingOrderNumber = ""
        authJob?.cancel()
        authJob = null
        query.reset()
        client = YouxiClient()
        val type = ui.deviceType
        val epoch = accountEpoch
        ui = YouxiUiState(
            sessionLoading = false,
            deviceType = type,
            error = "登录已过期，请重新粘贴悠洗令牌",
        )
        scope.launch {
            val cleared = storeMutex.withLock {
                withContext(Dispatchers.IO) { store.clear() }
            }
            if (epoch == accountEpoch && !cleared) {
                ui = ui.copy(error = "登录已过期，请重新粘贴悠洗令牌。本机旧令牌清理失败，请稍后重试。")
            }
        }
    }

    fun onCleared() {
        ++authGeneration
        ++sessionLoadGeneration
        ++orderToken
        priceToken++
        payingOrderNumber = ""
        authJob?.cancel()
        authJob = null
        query.reset()
    }

    private suspend fun <T> callAsync(block: suspend () -> YouxiResult<T>): YouxiResult<T> = try {
        withContext(Dispatchers.IO) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        YouxiResult.Err("服务暂时不可用，请稍后重试")
    }

    private companion object {
        const val MAX_TOKEN_INPUT = 4096
        const val MAX_PHONE_INPUT = 24
        const val MAX_CAPTCHA_INPUT = 8
        const val MAX_SMS_INPUT = 8
        const val MAX_WX_INPUT = 512
        /** 服务端限制内保守取值：60 秒内不给重复下发。 */
        const val SMS_COOLDOWN_SEC = 60
        const val MIN_SMS_LENGTH = 4
        /** 等待微信客户端回调的上限；超时后解锁按钮，以查单结果为准。 */
        const val PAY_CALLBACK_TIMEOUT_MS = 3 * 60 * 1000L
    }
}

internal fun maskYouxiId(id: Long): String = if (id <= 0L) "" else "ID $id"
