package com.ptu.campus.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import com.ptu.campus.pangguai.PangguaiLoadStatus
import com.ptu.campus.pangguai.PangguaiLocation
import com.ptu.campus.pangguai.PangguaiOrder
import com.ptu.campus.pangguai.PangguaiQr
import com.ptu.campus.pangguai.PangguaiResult
import com.ptu.campus.pangguai.PangguaiSku
import com.ptu.campus.pangguai.PangguaiSession
import com.ptu.campus.pangguai.PangguaiSessionLoad
import com.ptu.campus.pangguai.PangguaiSessionStore
import com.ptu.campus.pangguai.PangguaiTarget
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
    /** 解锁 / 下单面板（1.8.2）。 */
    val order: PangguaiOrderUi = PangguaiOrderUi(),
)

/**
 * 胖乖生活解锁 / 下单面板的状态。
 *
 * 流程：扫码拿到 goodsId → 读规格（`/goods/normal/skus`）→ 选规格 → 解锁（饮水/淋浴，`unlock`）
 * 或创建待支付订单（洗烘，`/trade/create`）→ 复制单号到官方付款 → 结束（`endWater` / `remoteEnd`）。
 * 所有写请求都带风控签名，坐标默认留空（`needLocation=false` 的机房可直接用）。
 */
data class PangguaiOrderUi(
    val open: Boolean = false,
    val categoryCode: String = "",
    val skus: List<PangguaiSku> = emptyList(),
    val skusStatus: PangguaiLoadStatus = PangguaiLoadStatus.IDLE,
    val skusError: String = "",
    val skuId: String = "",
    /** 官方 `PayTypeEnum`：2 = 余额（WALLET），32 = 微信（WECHAT）；不是悠洗的 payWay。 */
    val payType: Int = PAY_TYPE_BALANCE,
    val lat: String = "",
    val lng: String = "",
    val busy: Boolean = false,
    val busyLabel: String = "",
    val error: String = "",
    val message: String = "",
    val preview: PangguaiOrder? = null,
    val order: PangguaiOrder? = null,
    /** 用户已确认（二次确认）后才发写请求；余额/微信解锁都会实扣，必须先确认。 */
    val confirming: Boolean = false,
    val lastMsg: String = "",
) {
    val selectedSku: PangguaiSku? get() = skus.firstOrNull { it.skuId == skuId }
    val canAct: Boolean get() = !busy && skuId.isNotBlank()
    val done: Boolean get() = order != null && order.number.isNotBlank()

    companion object {
        /** 官方 `PayTypeEnum.WALLET`：余额支付，`/pay/unify/pay` 与 unlock 都用这个码。 */
        const val PAY_TYPE_BALANCE = 2

        /** 官方 `PayTypeEnum.WECHAT`：微信支付（本应用仍引导到官方小程序完成付款）。 */
        const val PAY_TYPE_WECHAT = 32
    }

}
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

    /** 解锁/下单面板的代次：换设备、收起、退出时递增，迟到的规格与写请求回执据此丢弃。 */
    private var orderToken = 0L

    /** 最近一次打开面板时的风控设备事实（imei / 坐标 / 类别码）。 */
    private var orderLocation: PangguaiLocation = PangguaiLocation.NO_LOCATION

    /** 写接口统一入口：把请求串到 scope 上，取消时 OkHttp 层也会取消。 */
    private suspend fun <T> runWrite(block: suspend () -> PangguaiResult<T>): PangguaiResult<T> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        PangguaiResult.Err(e.message?.takeIf { it.isNotBlank() } ?: "请求未完成，请稍后重试")
    }

    // ---------------- 解锁 / 下单（1.8.2） ----------------

    /** 打开解锁面板并读取规格；[categoryCode] 来自扫码结果（决定走 unlock 还是 trade/create）。 */
    fun openOrder(categoryCode: String = ui.device.goods?.categoryCode.orEmpty()) {
        if (!ui.loggedIn) return
        val goodsId = ui.device.goods?.goodsId.orEmpty()
        if (goodsId.isBlank()) {
            ui = ui.copy(order = ui.order.copy(open = false, error = "先扫码查到设备，再解锁或下单"))
            return
        }
        val control = riskControlFor(goodsId, ui.device.lookupKey, ui.device.lookupValue, categoryCode)
        ui = ui.copy(
            order = PangguaiOrderUi(
                open = true,
                categoryCode = categoryCode,
                payType = when {
                    ui.device.goods?.payTypes?.contains(PangguaiOrderUi.PAY_TYPE_BALANCE) == true ->
                        PangguaiOrderUi.PAY_TYPE_BALANCE
                    ui.device.goods?.payTypes?.contains(PangguaiOrderUi.PAY_TYPE_WECHAT) == true ->
                        PangguaiOrderUi.PAY_TYPE_WECHAT
                    else -> PangguaiOrderUi.PAY_TYPE_BALANCE
                },
                skusStatus = PangguaiLoadStatus.LOADING,
            ),
        )
        orderLocation = control
        loadSkus(goodsId)
    }

    /** 只读的规格列表（normal/skus）；失败不影响设备详情展示。 */
    fun retrySkus() {
        val goodsId = ui.device.goods?.goodsId.orEmpty()
        if (goodsId.isBlank() || ui.order.skusStatus == PangguaiLoadStatus.LOADING) return
        ui = ui.copy(order = ui.order.copy(skusStatus = PangguaiLoadStatus.LOADING, skusError = ""))
        loadSkus(goodsId)
    }

    fun closeOrder() {
        ++orderToken
        ui = ui.copy(order = PangguaiOrderUi())
    }

    fun selectSku(skuId: String) {
        if (ui.order.busy) return
        ui = ui.copy(order = ui.order.copy(skuId = skuId, error = "", message = "", preview = null, confirming = false))
    }

    fun selectPayType(payType: Int) {
        if (ui.order.busy) return
        if (payType != PangguaiOrderUi.PAY_TYPE_BALANCE && payType != PangguaiOrderUi.PAY_TYPE_WECHAT) return
        ui = ui.copy(order = ui.order.copy(payType = payType))
    }

    /** 手填坐标（lat,lng），只有机房校验定位时才需要；传空串清除。 */
    fun updateCoordinates(raw: String) {
        val parts = raw.split(',', '，', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val lat = parts.getOrNull(0).orEmpty()
        val lng = parts.getOrNull(1).orEmpty()
        val valid = (lat.isBlank() && lng.isBlank()) || (lat.toDoubleOrNull() != null && lng.toDoubleOrNull() != null)
        if (!valid) {
            ui = ui.copy(order = ui.order.copy(error = "坐标格式应为「纬度,经度」，例如 25.4598,119.0105"))
            return
        }
        ui = ui.copy(order = ui.order.copy(lat = lat, lng = lng, error = ""))
    }

    /**
     * 第一步：请求二次确认（解锁/下单都会实扣或占用金额，不能点一下就直接发）。
     * 洗烘先试预览（trade/preview）拿金额；预览失败只是没有金额，不阻断。
     */
    fun requestConfirm() {
        val order = ui.order
        if (!ui.loggedIn || order.busy) return
        val sku = order.selectedSku
        if (sku == null) {
            ui = ui.copy(order = order.copy(error = "先选择一个规格"))
            return
        }
        val goodsId = ui.device.goods?.goodsId.orEmpty()
        if (goodsId.isBlank()) return
        val epoch = accountEpoch
        val token = orderToken
        ui = ui.copy(order = order.copy(busy = true, busyLabel = "正在向胖乖确认金额…", error = "", message = ""))
        scope.launch {
            val location = orderLocation
            val isUnlock = isUnlockCategory(order.categoryCode)
            val result: PangguaiResult<PangguaiOrder>? = if (isUnlock) null else
                runWrite { client.previewOrder(goodsId, sku.skuId, location) }
            if (epoch != accountEpoch || token != orderToken) return@launch
            val preview = (result as? PangguaiResult.Ok)?.value
            ui = ui.copy(
                order = ui.order.copy(
                    busy = false,
                    busyLabel = "",
                    preview = preview,
                    confirming = true,
                    message = if (preview?.price?.isNotBlank() == true) {
                        "预计 ¥${preview.price}，确认后提交"
                    } else {
                        "金额以胖乖收银台为准，确认后提交"
                    },
                ),
            )
        }
    }

    fun cancelConfirm() {
        if (ui.order.busy) return
        ui = ui.copy(order = ui.order.copy(confirming = false, message = ""))
    }

    /** 第二步：确认后才发写请求——饮水/淋浴走 unlock，洗烘走 trade/create。 */
    fun confirmOrder() {
        val order = ui.order
        if (!ui.loggedIn || order.busy || !order.confirming) return
        val sku = order.selectedSku
        val goodsId = ui.device.goods?.goodsId.orEmpty()
        if (sku == null || goodsId.isBlank()) return
        val epoch = accountEpoch
        val token = orderToken
        val location = orderLocation
        val unlock = isUnlockCategory(order.categoryCode)
        val payType = order.payType
        val categoryCode = order.categoryCode
        val label = if (unlock) "正在提交解锁…" else "正在创建订单…"
        ui = ui.copy(order = order.copy(busy = true, busyLabel = label, error = "", message = "", confirming = false))
        scope.launch {
            val result = runWrite {
                when {
                    categoryCode == CATEGORY_WATER -> client.unlockWater(goodsId, sku.skuId, payType, location)
                    unlock -> client.unlockShower(goodsId, sku.skuId, payType, location)
                    else -> client.createOrder(goodsId, sku.skuId, location)
                }
            }
            if (epoch != accountEpoch || token != orderToken) return@launch
            when (result) {
                is PangguaiResult.Ok -> {
                    val created = result.value
                    // 洗烘 + 余额：当场走 /pay/unify/pay 扣款（官方 walletPay）。
                    // 微信仍是小程序 JSAPI，参数拿不到，只能生成订单后去官方小程序付款。
                    if (!unlock && payType == PangguaiOrderUi.PAY_TYPE_BALANCE && created.number.isNotBlank()) {
                        ui = ui.copy(
                            order = ui.order.copy(
                                order = created,
                                busy = true,
                                busyLabel = "正在用余额支付…",
                                error = "",
                                message = "订单已创建，单号 ${created.number}，正在用余额支付…",
                            ),
                        )
                        payBalanceOrder(created.number)
                        return@launch
                    }
                    ui = ui.copy(
                        order = ui.order.copy(
                            busy = false,
                            busyLabel = "",
                            order = created,
                            message = buildString {
                                append(if (unlock) "已解锁" else "订单已创建")
                                if (created.number.isNotBlank()) append("，单号 ${created.number}")
                                if (!unlock) append("，请在胖乖生活完成付款")
                            },
                        ),
                    )
                    if (created.msgId.isNotBlank()) pollMsg(created.msgId)
                    query.retryDetails()
                }

                is PangguaiResult.Err -> {
                    if (result.unauthorized) {
                        expireSession()
                    } else {
                        ui = ui.copy(order = ui.order.copy(busy = false, busyLabel = "", error = result.message))
                    }
                }
            }
        }
    }

    /**
     * 「去微信付款」：把待支付单号复制到剪贴板，并把微信拉到前台。
     *
     * 胖乖的微信支付是小程序内的 JSAPI，参数只在胖乖自己的小程序里生成，
     * 本应用拿不到 `partnerId` / `prepayId`，因此不能像 APP 支付那样直接 `sendReq`。
     * 能做的一步是：复制单号 + 打开微信，用户点进胖乖生活小程序即可用微信支付完成付款。
     * 微信未安装时给出明确原因，不再让用户以为「点了没反应」。
     */
    fun openWechatToPay() {
        val order = ui.order
        val number = order.order?.number.orEmpty()
        if (number.isNotBlank()) {
            runCatching {
                val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("胖乖订单号", number))
            }
        }
        if (!com.ptu.campus.wechat.WechatLauncher.isInstalled(app)) {
            ui = ui.copy(
                order = order.copy(
                    error = "本机未安装微信，无法用微信支付。可以改用余额支付，或先安装微信后重试。",
                ),
            )
            return
        }
        val opened = com.ptu.campus.wechat.WechatLauncher.openWechat(app)
        ui = ui.copy(
            order = order.copy(
                error = "",
                message = if (opened) {
                    "已打开微信，订单号已复制。请在胖乖生活小程序里完成微信支付，付完回到本页点「刷新设备状态」。"
                } else {
                    "微信未能自动打开。订单号已复制（$number），请手动打开微信 → 胖乖生活小程序付款。"
                },
            ),
        )
    }

    /** 结束使用：饮水 endWater，淋浴/洗烘 remoteEnd（有单号就带上）。 */
    fun endCurrent() {
        val order = ui.order
        if (!ui.loggedIn || order.busy) return
        val goodsId = ui.device.goods?.goodsId.orEmpty()
        if (goodsId.isBlank()) return
        val epoch = accountEpoch
        val token = orderToken
        val orderNo = order.order?.number.orEmpty()
        val categoryCode = order.categoryCode.ifBlank { ui.device.goods?.categoryCode.orEmpty() }
        ui = ui.copy(order = order.copy(busy = true, busyLabel = "正在提交结束…", error = "", message = ""))
        scope.launch {
            val result = runWrite {
                if (categoryCode == CATEGORY_WATER) client.endWater(goodsId) else client.endShower(goodsId, orderNo)
            }
            if (epoch != accountEpoch || token != orderToken) return@launch
            when (result) {
                is PangguaiResult.Ok -> {
                    ui = ui.copy(order = ui.order.copy(busy = false, busyLabel = "", message = result.value))
                    query.retryDetails()
                    query.retryStatus()
                }

                is PangguaiResult.Err -> {
                    if (result.unauthorized) {
                        expireSession()
                    } else {
                        ui = ui.copy(order = ui.order.copy(busy = false, busyLabel = "", error = result.message))
                    }
                }
            }
        }
    }

    private fun loadSkus(goodsId: String) {
        val epoch = accountEpoch
        val token = orderToken
        scope.launch {
            val result = runWrite { client.deviceSkus(goodsId) }
            if (epoch != accountEpoch || token != orderToken) return@launch
            when (result) {
                is PangguaiResult.Ok -> {
                    val list = result.value
                    val keep = list.firstOrNull { it.skuId == ui.order.skuId } ?: list.firstOrNull()
                    ui = ui.copy(
                        order = ui.order.copy(
                            skus = list,
                            skusStatus = PangguaiLoadStatus.LOADED,
                            skusError = if (list.isEmpty()) "胖乖没有返回可售规格，请稍后重试" else "",
                            skuId = keep?.skuId.orEmpty(),
                        ),
                    )
                }

                is PangguaiResult.Err -> {
                    if (result.unauthorized) {
                        expireSession()
                    } else {
                        ui = ui.copy(
                            order = ui.order.copy(
                                skusStatus = PangguaiLoadStatus.ERROR,
                                skusError = result.message,
                            ),
                        )
                    }
                }
            }
        }
    }

    /** 指令回执轮询：machine/msg/sync，最多 6 次、每次 2 秒；取消随控件生命周期。 */
    private fun pollMsg(msgId: String) {
        val epoch = accountEpoch
        val token = orderToken
        scope.launch {
            repeat(6) { attempt ->
                delay(if (attempt == 0) 800L else 2_000L)
                if (epoch != accountEpoch || token != orderToken) return@launch
                val state = runWrite { client.msgSync(msgId) }
                if (epoch != accountEpoch || token != orderToken) return@launch
                if (state is PangguaiResult.Ok) {
                    ui = ui.copy(order = ui.order.copy(lastMsg = state.value))
                    if (state.value.contains("成功") || state.value.contains("完成")) return@launch
                }
            }
        }
    }

    /**
     * 洗烘余额支付：`/pay/unify/pay`（官方 walletPay，payType=2）当场扣款，
     * 成功后轮询 `/machine/device_is_start` 确认设备启动。
     * 支付失败时订单仍保留，提示改用微信支付（去小程序）或稍后重试。
     */
    private fun payBalanceOrder(orderNo: String) {
        val epoch = accountEpoch
        val token = orderToken
        scope.launch {
            val result = runWrite { client.payUnified(orderNo, PangguaiOrderUi.PAY_TYPE_BALANCE) }
            if (epoch != accountEpoch || token != orderToken) return@launch
            when (result) {
                is PangguaiResult.Ok -> {
                    ui = ui.copy(
                        order = ui.order.copy(
                            busy = false,
                            busyLabel = "",
                            message = "余额支付已提交（单号 $orderNo），正在确认设备启动…",
                        ),
                    )
                    pollDeviceStart(orderNo)
                    query.retryDetails()
                }

                is PangguaiResult.Err -> {
                    if (result.unauthorized) {
                        expireSession()
                    } else {
                        ui = ui.copy(
                            order = ui.order.copy(
                                busy = false,
                                busyLabel = "",
                                error = "余额支付失败：${result.message}。订单已保留（单号 $orderNo），可改选微信支付去小程序付款，或稍后重试。",
                            ),
                        )
                    }
                }
            }
        }
    }

    /**
     * 余额扣款后确认设备启动：`/machine/device_is_start`，最多 10 次、首次 0.8 秒后每隔 2 秒；
     * 超时提示已扣款但未确认启动，由用户刷新设备状态或联系客服，不做任何自动补款。
     */
    private fun pollDeviceStart(orderNo: String) {
        val epoch = accountEpoch
        val token = orderToken
        scope.launch {
            repeat(10) { attempt ->
                delay(if (attempt == 0) 800L else 2_000L)
                if (epoch != accountEpoch || token != orderToken) return@launch
                val state = runWrite { client.deviceIsStart(orderNo) }
                if (epoch != accountEpoch || token != orderToken) return@launch
                when (state) {
                    is PangguaiResult.Ok -> if (state.value) {
                        ui = ui.copy(
                            order = ui.order.copy(
                                message = "设备已启动（单号 $orderNo），开始使用。",
                                lastMsg = "已确认启动",
                            ),
                        )
                        query.retryDetails()
                        return@launch
                    }

                    is PangguaiResult.Err -> if (state.unauthorized) {
                        expireSession()
                        return@launch
                    }
                }
            }
            if (epoch != accountEpoch || token != orderToken) return@launch
            ui = ui.copy(
                order = ui.order.copy(
                    message = "余额已扣款，但约 20 秒内未确认设备启动（单号 $orderNo）。请稍后点「刷新设备状态」；若设备仍未启动，请联系客服处理。",
                ),
            )
        }
    }

    /** 风控签名用的设备事实：优先扫描时的 IMEI/SN，其次 goodsId；坐标取面板里填的值。 */
    private fun riskControlFor(goodsId: String, key: String, value: String, categoryCode: String): PangguaiLocation {
        val target = PangguaiTarget(key = key.ifBlank { "goodsId" }, value = value.ifBlank { goodsId })
        return PangguaiLocation.of(
            target = target,
            goodsId = goodsId,
            lat = ui.order.lat,
            lng = ui.order.lng,
            categoryCode = categoryCode.ifBlank { ui.device.goods?.categoryCode.orEmpty() },
        )
    }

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
/** 胖乖设备类别：饮水机走 unlock / endWater，淋浴与洗烘走 shower unlock / remoteEnd 与 trade 系列。 */
internal const val CATEGORY_WATER = "water"

/** 需要「解锁」而不是「下单」的类别：饮水与淋浴。 */
internal fun isUnlockCategory(categoryCode: String): Boolean {
    val code = categoryCode.trim().lowercase()
    return code.isNotEmpty() && (code == CATEGORY_WATER || code.startsWith("shower") || code == "bath")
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
