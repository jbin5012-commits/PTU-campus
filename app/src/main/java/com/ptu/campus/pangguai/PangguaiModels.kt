package com.ptu.campus.pangguai

/** 胖乖生活接口的统一结果；[code] 为服务端业务码，网络错误时为 null。 */
sealed class PangguaiResult<out T> {
    data class Ok<T>(val value: T) : PangguaiResult<T>()
    data class Err(
        val message: String,
        val code: Int? = null,
        val unauthorized: Boolean = false,
    ) : PangguaiResult<Nothing>()
}

data class PangguaiLogin(
    val token: String,
    val newRegister: Boolean,
    /** 原 App 要求强制绑定手机号；本页不持有可用的绑定票据，遇到时提示用户到官方客户端处理。 */
    val forcedBind: Boolean,
)

/** `/goods/scan/v2`：二维码中的设备标识换到的设备入口。 */
data class PangguaiScan(
    val id: String,
    val categoryCode: String,
    val categoryName: String,
    val type: String,
    val shopId: String,
    val shopCanReserve: Boolean,
)

/** `/goods/normal/details` 中本页展示的只读字段。 */
data class PangguaiGoods(
    val goodsId: String,
    val name: String,
    val categoryCode: String,
    val brandName: String,
    val orgName: String,
    val shopId: String,
    val machineId: String,
    val goodsType: String,
    val payTypes: List<Int>,
    val isBluetooth: Int,
    val isReserve: Int,
    val remainTime: Int,
    val deviceErrorCode: String,
    val deviceErrorMsg: String,
    val announcementContent: String,
    val serviceTelephone: String,
) {
    val hasDeviceNotice: Boolean
        get() = deviceErrorMsg.isNotBlank() ||
            (deviceErrorCode.isNotBlank() && deviceErrorCode != "0")
}

/** `/goods/attachList/v3` 返回的耗材 / 附加项。 */
data class PangguaiAttachItem(
    val name: String,
    val price: String,
    val description: String,
    val categoryName: String,
    val tags: String,
)

/** `/appointNew/canUseList` 返回的可预约服务。 */
data class PangguaiReserve(
    val functionName: String,
    val functionDescribe: String,
    val shopName: String,
    val deviceName: String,
    val price: String,
    val needMinutes: String,
)

/**
 * `/trade/check_device_status` 返回的设备健康检查结果。
 *
 * `health=false` 表示后端认为这台机器不可用，[faultDesc] 通常带具体故障描述；
 * 接口不给额外信息时两个字段都可能为空，此时只能确认「健康」这一结论本身。
 */
data class PangguaiHealth(
    val healthy: Boolean,
    val faultDesc: String,
    val msgId: String,
)

/**
 * `/shower/goods/lastOrder` 返回的上一次使用记录。
 *
 * 只用于告诉用户「这台机器上次是谁在用/上次订单号」，不参与任何下单流程。
 * 设备从未被使用过时接口可能返回空对象，此时 [orderNo] 为空。
 */
data class PangguaiLastOrder(
    val orderNo: String,
    val goodsId: String,
    val goodsName: String,
)
