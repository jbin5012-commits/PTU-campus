package com.ptu.campus.youxi

/**
 * 悠洗（api.ulife.group）接口的统一结果。
 *
 * 悠洗用 `code == 1` 表示业务成功（与胖乖的 `code == 0` 相反），
 * [code] 保留服务端原始业务码，网络错误时为 null。
 */
sealed class YouxiResult<out T> {
    data class Ok<T>(val value: T) : YouxiResult<T>()

    data class Err(
        val message: String,
        val code: Int? = null,
        /** 服务端明确拒绝会话（HTTP 401 或业务码 401），需要重新登录。 */
        val unauthorized: Boolean = false,
    ) : YouxiResult<Nothing>()
}

/** `/auth/user/info` 中本模块展示的只读字段。 */
data class YouxiUser(
    val id: Long,
    val userName: String,
    /** 服务端同时返回明文 phone 与脱敏 cellphone；这里只保留脱敏值。 */
    val maskedPhone: String,
    val balance: String,
    val giftBalance: String,
    val freshBalance: String,
    /** 服务端是否关闭了余额支付（`balancePayDisabled`）；不关闭才在本模块提供余额付款。 */
    val balancePayDisabled: Boolean = false,
    val couponCount: Int,
    val rankName: String,
    val createTime: String,
    val lastTime: String,
) {
    val displayName: String
        get() = userName.ifBlank { if (id > 0) "用户 $id" else "悠洗用户" }

    /** 余额、赠金、洗衣金三项中任一非零就值得展示。 */
    val hasMoney: Boolean
        get() = listOf(balance, giftBalance, freshBalance).any { it.isNotBlank() && it.toDoubleOrNull()?.let { v -> v > 0.0 } == true }

    /** 金额原样来自服务端（字符串），统一补人民币符号；空值显示为「—」。 */
    fun formatMoney(raw: String): String {
        val value = raw.trim()
        if (value.isEmpty()) return "—"
        if (value.startsWith("¥") || value.startsWith("￥")) return value
        return if (value.toDoubleOrNull() != null) "¥$value" else value
    }

    /**
     * 主余额 + 赠金（+ 洗衣金），H5 余额支付时都会参与抵扣。
     *
     * 1.8.2：`giftBalance` / `freshBalance` 可能是数字、空串或 null，`toDoubleOrNull` 拿 null 时按 0 计。
     */
    val balanceTotal: Double
        get() = listOf(balance, giftBalance, freshBalance).sumOf { it.trim().toDoubleOrNull() ?: 0.0 }

    /** 余额支付前在本机做的可用性判断：不满足就不发写请求，避免服务端返回难懂的扣款错误。 */
    fun balanceProblem(price: String): String? {
        val amount = price.trim().toDoubleOrNull()
        if (amount == null || amount <= 0.0) return "还没有拿到这台设备的应付金额，先点套餐查价再试余额支付"
        if (balance.isBlank() && giftBalance.isBlank()) return "账号信息里没有余额字段，先点「刷新账号」再看一次"
        if (balancePayDisabled) return "这个账号已被悠洗关闭余额支付，请改用微信支付"
        if (balanceTotal + 1e-9 < amount) {
            val available = formatMoney(balanceTotal.toString())
            return "余额不足：可用 $available，本次需 ¥$price；请先到微信悠洗充值，或改用微信支付"
        }
        return null
    }
}

/**
 * `/washer/device/surround` 返回的一台洗烘设备。
 *
 * 接口会把设备档案整份返回（含运营商、合同、清洁状态等后台字段），
 * 这里只挑用户在设备旁边真正需要看的信息，避免把内部字段透到界面上。
 */
data class YouxiDevice(
    val id: Long,
    /** 设备 IMEI：下单、查详情、启动都要用它，`surround` 列表里就有。 */
    val imei: String = "",
    /** 设备所在区域编码；详情接口会再返回一次。 */
    val areaCode: String = "",
    val deviceName: String,
    val deviceCode: String,
    val deviceType: Int,
    val model: String,
    val state: Int,
    /** H5 判断能否下单用的工作状态：0 / 14 空闲，其余为占用。未知时为 -1。 */
    val workState: Int = -1,
    val workStateName: String,
    val errorState: String,
    val location: String,
    val building: String,
    val office: String,
    val branchOffice: String,
    val floor: Int,
    val roomNum: String,
    /** 剩余可用时长（分钟）；0 表示没有正在计时的任务。 */
    val surplusTime: Int,
    val orderCount: Int,
    val isForbidden: Boolean,
    val forbiddenMessage: String,
    /** 下单前提示（例如「检查桶内是否有未取走的衣物」）。 */
    val orderReminder: String,
    /** 设备上张贴的使用须知。 */
    val notice: String,
    val estimatedFinishTime: String,
) {
    /** 界面主标题：优先设备自述位置，其次楼栋房间，最后设备名。 */
    val displayTitle: String
        get() = listOf(location, listOf(building, listOf(floor.takeIf { it > 0 }?.let { "${it}层" }.orEmpty(), roomNum).filter { it.isNotBlank() }.joinToString(" ")).filter { it.isNotBlank() }.joinToString(" "))
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            ?: deviceName.ifBlank { "设备 $id" }

    /** 二级说明：校区 / 设备型号 / 设备码，逐项剔除空值。 */
    val displaySubtitle: String
        get() = listOf(
            listOf(office, branchOffice).filter { it.isNotBlank() }.joinToString(" "),
            model,
            deviceName,
        ).filter { it.isNotBlank() }.distinct().joinToString(" · ")

    /** 后端工作状态名；为空时由 [YouxiStateDict] 用码表回退。 */
    fun stateLabel(dict: Map<Int, String> = emptyMap()): String =
        workStateName.ifBlank { YouxiStateDict.label(state, dict) }

    fun status(dict: Map<Int, String> = emptyMap()): YouxiDeviceStatus =
        YouxiStateDict.status(state, dict)

    fun statusDetail(): String = when {
        isForbidden && forbiddenMessage.isNotBlank() -> forbiddenMessage
        errorState.isNotBlank() && errorState != "0" -> "设备返回异常码 $errorState"
        else -> YouxiStateDict.detail(state)
    }
}

/** 设备在界面上的语义分类；只由状态码/状态名推导，不猜测设备是否真的可以立刻启动。 */
enum class YouxiDeviceStatus {
    /** 空闲，理论上可下单。 */
    AVAILABLE,
    /** 正在洗涤/烘干/待启动/预约开门，被占用。 */
    IN_USE,
    /** 待支付（下单后未付）。 */
    PENDING_PAY,
    /** 清洁中/维修中，运维侧占用。 */
    CLEANING,
    /** 设备异常、报警、离线。 */
    FAULT,
    /** 后端说不可用但没有给出原因。 */
    DISABLED,
    /** 码表里没有这个状态。 */
    UNKNOWN,
}

/** `/market/user/getMarketUserInfo`：商城侧的等级与券数量。 */
data class YouxiMarketUser(
    val rankName: String,
    val couponCount: Int,
)

/** 一次设备查询的完整快照；空列表是明确的「附近没有设备」，不是失败。 */
data class YouxiDeviceSnapshot(
    val deviceType: Int = 1,
    val devicesStatus: YouxiLoadStatus = YouxiLoadStatus.IDLE,
    val devices: List<YouxiDevice> = emptyList(),
    val devicesError: String = "",
    val dictStatus: YouxiLoadStatus = YouxiLoadStatus.IDLE,
    val states: Map<Int, String> = emptyMap(),
    val dictError: String = "",
    val userStatus: YouxiLoadStatus = YouxiLoadStatus.IDLE,
    val user: YouxiUser? = null,
    val marketUser: YouxiMarketUser? = null,
    val userError: String = "",
) {
    val isBusy: Boolean
        get() = devicesStatus == YouxiLoadStatus.LOADING ||
            dictStatus == YouxiLoadStatus.LOADING ||
            userStatus == YouxiLoadStatus.LOADING

    /** 状态计数，用于页面顶部「可用 N / 使用中 M」。 */
    fun countOf(status: YouxiDeviceStatus): Int =
        devices.count { it.status(states) == status }
}

/** 每个只读结果模块独立的加载状态。 */
enum class YouxiLoadStatus { IDLE, LOADING, LOADED, ERROR }

/** 设备类型；接口用整数区分。 */
object YouxiDeviceType {
    const val WASHER = 1
    const val DRYER = 2

    val ALL = listOf(WASHER, DRYER)

    fun label(type: Int): String = when (type) {
        WASHER -> "洗衣机"
        DRYER -> "烘干机"
        else -> "设备 $type"
    }
}
