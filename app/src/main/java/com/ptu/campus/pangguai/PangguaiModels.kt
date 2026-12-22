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

/**
 * `/goods/normal/skus` 返回的可售规格（洗烘下单要的 `skuId` 就来自这里）。
 *
 * 原 App 的下单请求字段是 `skuId` + `promotions`；只读阶段拿不到 `promotions` 时就传空串，
 * 由服务端按默认活动结算，界面把 [name]/[price] 展示给用户确认。
 */
data class PangguaiSku(
    val skuId: String,
    val name: String,
    val categoryName: String,
    val price: String,
    val originPrice: String,
    val unit: String,
    val description: String,
    val canUse: Boolean,
) {
    val displayName: String
        get() = name.ifBlank { categoryName }.ifBlank { "默认规格" }

    val priceText: String
        get() = when {
            price.isBlank() -> ""
            price.startsWith("¥") || price.startsWith("￥") -> price
            else -> "¥$price"
        }
}

/**
 * 下单结果（`/trade/preview/v4` → 确认金额；`/trade/create` → 订单）。
 *
 * 洗烘的 `/trade/create` 返回 `orderId` / `tradeNo`，`tradeNo` 才是支付时用的单号；
 * 饮水/淋浴的 `unlock` 返回 `orderNo` + `msgId`（启动指令回执），两者都塞进同一个模型。
 */
data class PangguaiOrder(
    val orderNo: String,
    val orderId: String,
    val msgId: String,
    val price: String,
    val originPrice: String,
    val discountPrice: String,
    val startCmd: Boolean,
    val rawType: String,
) {
    val number: String
        get() = orderNo.ifBlank { orderId }
}

/** `/shower/appoint/list` 里与「附近设备」相关的只读字段。 */
data class PangguaiAppointment(
    val appointOrderId: String,
    val goodsId: String,
    val deviceName: String,
    val shopName: String,
    /**
     * 门店号。
     *
     * `pangguai_api.json` 只登记了 `ItemsList<AppointOrder>` 这个壳与「含 id/status/... /machine/shop/...」
     * 的说明，没有逐字段 schema，所以这里从多个常见键里取第一个能用的；
     * 取不到就是空串，[PangguaiNearby] 会转而依赖 `/shower/goods/lastOrder` 与手动门店号。
     */
    val shopId: String,
)

/** `/goods/normal/details` 里下单要用到的支付/控制字段（1.8.2 新增，只读阶段没有持有）。 */
data class PangguaiDeviceControl(
    val categoryCode: String,
    val payTypes: List<Int>,
    /** 服务端下发的活动串，原样回传；空串表示按默认活动结算。 */
    val promotions: String,
    /** 风控签名需要的商品类别编码（部分接口叫 `categoryCode`，洗烘叫 `categoryCode`/`goodsType`）。 */
    val riskCategoryCode: String,
    val isBluetooth: Int,
    val needLocation: Boolean,
)
