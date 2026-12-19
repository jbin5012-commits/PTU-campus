package com.ptu.campus.ui

import android.app.Application
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ptu.campus.pangguai.PangguaiAttachItem
import com.ptu.campus.pangguai.PangguaiClient
import com.ptu.campus.pangguai.PangguaiGoods
import com.ptu.campus.pangguai.PangguaiQr
import com.ptu.campus.pangguai.PangguaiReserve
import com.ptu.campus.pangguai.PangguaiResult
import com.ptu.campus.pangguai.PangguaiScan
import com.ptu.campus.pangguai.PangguaiSession
import com.ptu.campus.pangguai.PangguaiSessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PangguaiUiState(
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
    val error: String = "",
    val notice: String = "",
    val lookupInput: String = "",
    val lookupBusy: Boolean = false,
    val lookupError: String = "",
    val lookupKey: String = "",
    val lookupValue: String = "",
    val scan: PangguaiScan? = null,
    val goodsLoading: Boolean = false,
    val goodsError: String = "",
    val goods: PangguaiGoods? = null,
    val attachments: List<PangguaiAttachItem> = emptyList(),
    val reserves: List<PangguaiReserve> = emptyList(),
)

/**
 * 胖乖生活页面的状态机：短信登录（含阿里云验证码 WebView）与只读设备查询。
 * 不提供解锁、下单、支付等写操作；查询结果仅保留在内存中。
 */
class PangguaiController(private val app: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store = PangguaiSessionStore(app)
    private var client: PangguaiClient
    private var smsJob: Job? = null
    private var lookupGeneration = 0

    var ui by mutableStateOf(PangguaiUiState())
        private set

    init {
        val saved = store.load()
        client = newClient(saved?.token.orEmpty())
        if (saved != null) {
            ui = PangguaiUiState(loggedIn = true, maskedPhone = maskPhone(saved.phone))
        }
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

    // ---------------- 登录表单 ----------------

    fun updatePhone(value: String) {
        if (ui.busy || ui.loggedIn) return
        val cleaned = value.filter { it.isDigit() || it == '+' || it == ' ' || it == '-' }.take(20)
        val changed = normalizePhone(cleaned) != normalizePhone(ui.phoneInput)
        if (changed) {
            smsJob?.cancel()
            smsJob = null
        }
        ui = ui.copy(
            phoneInput = cleaned,
            codeInput = if (changed) "" else ui.codeInput,
            smsSentTo = if (changed) "" else ui.smsSentTo,
            smsCooldown = if (changed) 0 else ui.smsCooldown,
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

    /** 判断账号是否需要阿里云验证码；需要时由页面弹出 WebView。 */
    fun requestSms() {
        if (ui.busy || ui.loggedIn || ui.captchaVisible || ui.smsCooldown > 0) return
        val phone = normalizePhone(ui.phoneInput)
        if (!isValidPhone(phone)) {
            ui = ui.copy(error = "请输入正确的 11 位手机号")
            return
        }
        ui = ui.copy(phoneInput = phone, error = "", notice = "", busy = true, busyLabel = "正在检查登录环境…")
        scope.launch {
            when (val result = withContext(Dispatchers.IO) { client.needCaptcha(phone) }) {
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
        when (val result = withContext(Dispatchers.IO) { client.sendSmsCode(phone) }) {
            is PangguaiResult.Ok -> {
                ui = ui.copy(
                    busy = false,
                    busyLabel = "",
                    smsSentTo = phone,
                    smsCooldown = 60,
                    notice = "验证码已发送至 ${maskPhone(phone)}，请注意查收",
                )
                startCooldown(phone)
            }
            is PangguaiResult.Err -> loginFailed(result)
        }
    }

    private fun startCooldown(phone: String) {
        smsJob?.cancel()
        smsJob = scope.launch {
            for (remaining in 59 downTo 1) {
                delay(1_000)
                if (ui.smsSentTo != phone) break
                ui = ui.copy(smsCooldown = remaining)
            }
            if (ui.smsSentTo == phone) ui = ui.copy(smsCooldown = 0)
        }
    }

    private fun loginFailed(result: PangguaiResult.Err) {
        ui = ui.copy(busy = false, busyLabel = "", error = result.message)
    }

    // ---------------- 阿里云验证码桥接 ----------------

    fun onCaptchaReady() {
        if (ui.captchaVisible && !ui.captchaReady) ui = ui.copy(captchaReady = true)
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
        ui = ui.copy(
            captchaVisible = false,
            captchaReady = false,
            busy = true,
            busyLabel = "正在校验安全验证…",
            error = "",
        )
        scope.launch {
            when (val result = withContext(Dispatchers.IO) { client.checkCaptcha(phone, verifyParam) }) {
                is PangguaiResult.Ok -> {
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
        ui = ui.copy(captchaVisible = false, captchaReady = false, busy = false, busyLabel = "")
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
        if (ui.busy || ui.loggedIn) return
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
        ui = ui.copy(busy = true, busyLabel = "正在登录…", error = "", notice = "")
        scope.launch {
            when (val result = withContext(Dispatchers.IO) { client.login(phone, code) }) {
                is PangguaiResult.Ok -> {
                    val login = result.value
                    if (login.forcedBind) {
                        ui = ui.copy(
                            busy = false,
                            busyLabel = "",
                            error = "该账号需先在胖乖生活官方客户端完成手机号绑定",
                        )
                        return@launch
                    }
                    store.save(PangguaiSession(login.token, phone))
                    client = newClient(login.token)
                    smsJob?.cancel()
                    smsJob = null
                    lookupGeneration++
                    ui = PangguaiUiState(
                        loggedIn = true,
                        maskedPhone = maskPhone(phone),
                        notice = if (login.newRegister) "登录成功，已创建胖乖账号" else "登录成功",
                    )
                }
                is PangguaiResult.Err -> loginFailed(result)
            }
        }
    }

    fun logout() {
        smsJob?.cancel()
        smsJob = null
        lookupGeneration++
        store.clear()
        client = newClient("")
        ui = PangguaiUiState(notice = "已退出胖乖生活")
    }

    private fun expireSession() {
        smsJob?.cancel()
        smsJob = null
        lookupGeneration++
        store.clear()
        client = newClient("")
        ui = PangguaiUiState(error = "登录已过期，请重新登录")
    }

    // ---------------- 设备只读查询 ----------------

    fun updateLookupInput(value: String) {
        if (ui.lookupBusy || !ui.loggedIn) return
        ui = ui.copy(lookupInput = value.take(2048), lookupError = "")
    }

    /**
     * @param explicitKey 为 null 时从二维码链接自动识别；否则按用户选择的字段提交输入值。
     */
    fun lookup(input: String = ui.lookupInput, explicitKey: String? = null) {
        if (!ui.loggedIn || ui.lookupBusy) return
        val target = if (explicitKey == null) PangguaiQr.parse(input) else PangguaiQr.explicit(explicitKey, input)
        if (target == null) {
            ui = ui.copy(
                lookupError = if (explicitKey == null) {
                    "未识别到设备参数。请粘贴胖乖设备二维码链接，或选择下方类型后输入编码。"
                } else {
                    "请输入有效的设备编码。"
                },
            )
            return
        }
        val generation = ++lookupGeneration
        ui = ui.copy(
            lookupInput = input.trim().take(2048),
            lookupBusy = true,
            lookupError = "",
            lookupKey = target.key,
            lookupValue = target.value,
            scan = null,
            goodsLoading = false,
            goodsError = "",
            goods = null,
            attachments = emptyList(),
            reserves = emptyList(),
        )
        scope.launch {
            val result = withContext(Dispatchers.IO) { client.scan(target.key, target.value) }
            if (generation != lookupGeneration) return@launch
            when (result) {
                is PangguaiResult.Ok -> {
                    ui = ui.copy(lookupBusy = false, scan = result.value, goodsLoading = true)
                    loadDevice(result.value.id, generation)
                }
                is PangguaiResult.Err -> {
                    if (result.unauthorized) expireSession()
                    else ui = ui.copy(lookupBusy = false, lookupError = result.message)
                }
            }
        }
    }

    fun retryGoods() {
        val id = ui.scan?.id ?: return
        if (ui.goodsLoading || !ui.loggedIn) return
        // 让可能仍在返回途中的上一轮附加项 / 预约服务响应失效。
        val generation = ++lookupGeneration
        ui = ui.copy(
            goodsLoading = true,
            goodsError = "",
            goods = null,
            attachments = emptyList(),
            reserves = emptyList(),
        )
        scope.launch { loadDevice(id, generation) }
    }

    private suspend fun loadDevice(id: String, generation: Int) {
        val details = withContext(Dispatchers.IO) { client.goodsDetails(id) }
        if (generation != lookupGeneration) return
        when (details) {
            is PangguaiResult.Err -> {
                if (details.unauthorized) expireSession()
                else ui = ui.copy(goodsLoading = false, goodsError = details.message)
            }
            is PangguaiResult.Ok -> {
                ui = ui.copy(goodsLoading = false, goods = details.value)
                // 附加项与可预约服务只用于丰富展示；个别品类不支持时静默省略，不影响已读取的详情。
                val (attach, reserve) = coroutineScope {
                    val a = async(Dispatchers.IO) { client.attachList(id) }
                    val b = async(Dispatchers.IO) { client.canUseList(id) }
                    a.await() to b.await()
                }
                if (generation != lookupGeneration) return
                if (attach is PangguaiResult.Err && attach.unauthorized ||
                    reserve is PangguaiResult.Err && reserve.unauthorized
                ) {
                    expireSession()
                    return
                }
                ui = ui.copy(
                    attachments = (attach as? PangguaiResult.Ok)?.value.orEmpty(),
                    reserves = (reserve as? PangguaiResult.Ok)?.value.orEmpty(),
                )
            }
        }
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
