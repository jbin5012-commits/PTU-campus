package com.ptu.campus.pangguai

import android.location.Location
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 「附近设备」列表中的一行。
 *
 * 这里**没有任何字段是本地编造的**：每个值都来自接口真实返回的字段。
 * - [goodsId] 是继续走设备详情流程所需的设备 ID，与 `/goods/scan/v2` 返回的 `id` 同源，
 *   因此点击这一行等价于用 `goodsId` 扫一次码；
 * - [shopId] 是这一行所属门店，`/appointNew/newNearByList` 的入参就是它；
 * - [latitude]/[longitude] 只有接口真的下发坐标时才有值，其余情况为 `null`，
 *   界面据此决定是否显示距离——宁可少显示，也不用猜出来的假坐标充数。
 */
data class PangguaiNearbyDevice(
    val goodsId: String,
    val name: String,
    val categoryCode: String,
    val categoryName: String,
    val shopId: String,
    val shopName: String,
    /** 服务端明确给出在线/健康状态时才有值；未给出时是 `null`，界面不写「在线」。 */
    val online: Boolean?,
    /** 服务端给的原始状态串（如 `workStatus`），只为展示，不做业务判断。 */
    val statusText: String,
    val latitude: Double?,
    val longitude: Double?,
) {
    /** 设备类别标签：优先用服务端给的 `categoryName`，没有才按 `categoryCode` 兜底。 */
    val categoryLabel: String
        get() = PangguaiNearbyRules.categoryLabel(categoryCode, categoryName)

    /** 列表里展示的名字；服务端连名字都没给时退化成设备号，而不是空白行。 */
    val displayName: String
        get() = name.ifBlank { "设备 $goodsId" }

    /** 与用户当前位置的距离文案；没有坐标或没有定位时为空串。 */
    fun distanceText(origin: PangguaiNearbyOrigin?): String {
        val from = origin ?: return ""
        val lat = latitude ?: return ""
        val lng = longitude ?: return ""
        return PangguaiNearbyRules.formatDistance(
            PangguaiNearbyRules.distanceMeters(from.lat, from.lng, lat, lng),
        )
    }
}

/** 用户当前位置；只有拿到真实定位时才会存在，失败/拒绝权限一律是 `null`。 */
data class PangguaiNearbyOrigin(val lat: Double, val lng: Double)

/** 一次设备列表请求的解析结果，用 [recognized] 区分「确实是空列表」和「结构不认识」。 */
internal data class PangguaiNearbyPayload(
    val devices: List<PangguaiNearbyDevice>,
    val recognized: Boolean,
)

/** 一次定位尝试得到的坐标精度；精度未知时是 `null`，界面照样显示坐标但不承诺米级准确。 */
data class LocationSnapshot(
    val lat: Double,
    val lng: Double,
    val accuracyMeters: Float? = null,
    /** `Location.getTime()`：系统定位时间的毫秒时间戳，用来提示「这份坐标有多旧」。 */
    val ageMs: Long = 0L,
) {
    val origin: PangguaiNearbyOrigin
        get() = PangguaiNearbyOrigin(lat, lng)

    companion object {
        /**
         * 严格校验：非有限数、越界经纬度、(0,0) 一律拒绝。
         *
         * `(0,0)` 是几内亚湾海面，绝大多数时刻意味着「定位服务没有给出任何值」而不是用户真的在那里；
         * 用它算距离只会得到一条离谱的几千公里，界面不如直接说「定位失败」。
         */
        fun of(lat: Double, lng: Double, accuracyMeters: Float? = null, ageMs: Long = 0L): LocationSnapshot? {
            if (!lat.isFinite() || !lng.isFinite()) return null
            if (lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) return null
            if (lat == 0.0 && lng == 0.0) return null
            val accuracy = accuracyMeters?.takeIf { it.isFinite() && it >= 0f }
            return LocationSnapshot(lat, lng, accuracy, ageMs.coerceAtLeast(0L))
        }

        /** 只保留 Android 系统定位对象的坐标部分；分辨率、供应商字段一概不带进纯数据层。 */
        fun fromLocation(location: Location): LocationSnapshot? = of(
            lat = location.latitude,
            lng = location.longitude,
            accuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
            ageMs = location.time,
        )
    }
}

/** 申请定位权限前给出的决策；与相机权限的 [CameraGate] 同构，只是少了「没有硬件」这一档。 */
enum class LocationGate {
    /** 已有权限：直接定位，不弹任何系统框。 */
    OPEN,

    /** 从未申请过：先弹一次系统权限框。 */
    REQUEST_PERMISSION,

    /** 拒绝过但还能再弹：先解释用途再申请。 */
    REQUEST_AGAIN,

    /** 系统不再弹框（「不再询问」/ 多次拒绝）：只能引导去应用设置。 */
    OPEN_SETTINGS,
}

/**
 * 「附近设备」的纯计算规则：距离、类别文案、响应解析、权限决策。
 *
 * 放在无 Android 依赖的部分里，JVM 单测可以直接覆盖，不需要模拟器；
 * 只有 [LocationSnapshot.fromLocation] 与 [PangguaiNearbyLookup] 触碰 Android 定位服务。
 */
internal object PangguaiNearbyRules {
    /** 一次刷新最多解析几个候选门店：多一个门店就多一轮设备列表请求，不能无限放大。 */
    const val MAX_SHOPS = 3

    /** 单次刷新最多展示多少台设备；超出的丢弃，保证列表可读、请求可控。 */
    const val MAX_DEVICES = 30

    /**
     * 手动门店号的最大长度。
     *
     * 之所以允许手填：`/appointNew/newNearByList` 的唯一入参就是 `shopId`，而接口目录里没有
     * 「按坐标找门店」的接口（见 `pangguai_api.json → supplementary_endpoints`，分组「门店/附近设备」
     * 的每一项都要 `shopId`）。不手填就只能靠用户最近用过的设备反推门店。
     */
    const val MAX_MANUAL_SHOP_LENGTH = 24

    /** 一次刷新要串行发多少个请求（门店数 + 必要的详情补全）：给编排器算预计耗时的上界。 */
    fun requestBudget(shopCount: Int): Int = shopCount.coerceIn(0, MAX_SHOPS) * 2

    private const val EARTH_RADIUS_M = 6_371_008.8

    /**
     * 两点间大圆距离（haversine），单位米。
     *
     * 坐标非法（非有限数、超出经纬度范围）时返回 `null` 而不是 0：0 米会被误读成
     * 「就在你脚下」，比不显示距离更容易误导人。
     */
    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double? {
        if (!lat1.isFinite() || !lng1.isFinite() || !lat2.isFinite() || !lng2.isFinite()) return null
        if (lat1 < -90.0 || lat1 > 90.0 || lat2 < -90.0 || lat2 > 90.0) return null
        if (lng1 < -180.0 || lng1 > 180.0 || lng2 < -180.0 || lng2 > 180.0) return null
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val sinLat = sin(dLat / 2)
        val sinLng = sin(dLng / 2)
        val a = sinLat * sinLat +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sinLng * sinLng
        return 2 * EARTH_RADIUS_M * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /**
     * 距离文案：1 公里内按整数米，超出按一位小数公里。
     * 用 [Locale.ROOT] 固定小数点，避免某些区域设置把 `1.2 km` 写成 `1,2 km`。
     */
    fun formatDistance(meters: Double?): String {
        if (meters == null || !meters.isFinite() || meters < 0) return ""
        return if (meters < 1000.0) {
            "${meters.roundToInt()} m"
        } else {
            String.format(Locale.ROOT, "%.1f km", meters / 1000.0)
        }
    }

    /** 定位精度文案；精度未知时返回空串（不写「精度未知」这种噪音）。 */
    fun formatAccuracy(accuracyMeters: Float?): String {
        val value = accuracyMeters ?: return ""
        if (!value.isFinite() || value <= 0f) return ""
        return "约 ±${value.roundToInt()} m"
    }

    /**
     * 类别文案：服务端 `categoryName` 优先（它才是权威名称），没给才用 `categoryCode` 兜底。
     * 认识不了的编码返回空串，界面显示通用「设备」——不猜一个可能错的名字。
     */
    fun categoryLabel(categoryCode: String, categoryName: String): String {
        if (categoryName.isNotBlank()) return categoryName.trim()
        val code = categoryCode.trim().lowercase(Locale.ROOT)
        if (code.isEmpty()) return ""
        return when {
            code == "water" -> "饮水机"
            code.startsWith("shower") || code == "bath" -> "淋浴"
            "dry" in code -> "烘干机"
            "wash" in code || "laundry" in code -> "洗衣机"
            else -> ""
        }
    }

    /** 手动门店号只允许数字：目录里 `/appointNew/newNearByList` 的 `shopId` 与 `ScanV2Bean.shopId` 都是整数。 */
    fun sanitizeShopId(raw: String): String =
        raw.filter { it.isDigit() }.trim().take(MAX_MANUAL_SHOP_LENGTH)

    /**
     * 同一台设备可能出现在多个门店列表里（`goodsId` 相同），按 `goodsId` 去重并保留首个。
     * 去重后再截断到 [MAX_DEVICES]，避免同一批数据把列表撑爆。
     */
    fun merge(devices: List<PangguaiNearbyDevice>): List<PangguaiNearbyDevice> {
        val seen = HashSet<String>()
        val out = ArrayList<PangguaiNearbyDevice>()
        for (device in devices) {
            if (device.goodsId.isBlank()) continue
            if (!seen.add(device.goodsId)) continue
            out.add(device)
            if (out.size >= MAX_DEVICES) break
        }
        return out
    }

    /** 有定位时按距离从近到远；没有定位时保持服务端顺序（不假装知道远近）。 */
    fun sortByDistance(
        devices: List<PangguaiNearbyDevice>,
        origin: PangguaiNearbyOrigin?,
    ): List<PangguaiNearbyDevice> {
        val from = origin ?: return devices
        return devices.sortedBy { device ->
            val lat = device.latitude
            val lng = device.longitude
            if (lat == null || lng == null) {
                Double.MAX_VALUE
            } else {
                distanceMeters(from.lat, from.lng, lat, lng) ?: Double.MAX_VALUE
            }
        }
    }

    /**
     * 定位权限决策。参数与页面取值一一对应：
     * - granted = ContextCompat.checkSelfPermission(ACCESS_FINE_LOCATION) == PERMISSION_GRANTED
     * - askedBefore = 本次或在之前的会话里已经发起过申请（rememberSaveable / SharedPreferences）
     * - canAskAgain = ActivityCompat.shouldShowRequestPermissionRationale(activity, ACCESS_FINE_LOCATION)
     *
     * 首次申请前 `canAskAgain` 通常是 false，所以必须先看 [askedBefore]，否则第一次就会误判成「去设置」。
     */
    fun permissionGate(granted: Boolean, askedBefore: Boolean, canAskAgain: Boolean): LocationGate = when {
        granted -> LocationGate.OPEN
        !askedBefore -> LocationGate.REQUEST_PERMISSION
        canAskAgain -> LocationGate.REQUEST_AGAIN
        else -> LocationGate.OPEN_SETTINGS
    }
}

/**
 * 解析 `/appointNew/newNearByList` 的 `data`（以及结构相同的 `/shower/goods/nearByList`）。
 *
 * 该接口在 `pangguai_api.json → supplementary_endpoints` 里只登记了 `path` 与必填表单（`shopId`），
 * **没有登记响应 schema**，而 `schemas` 里也没有对应的 Bean，所以这里只接受结构明确的几种形态：
 * 裸数组，或含 `items/list/records/machines/goodsList/data` 数组的对象（`ItemsList<T>` 的 `items`
 * 是被 `pangguai_api.json` 记录过的分页壳）。
 *
 * 结构对不上时返回 `recognized = false`，由上层转成「接口格式可能已更新」的提示，
 * 而不是当成「附近没有设备」——那是两件完全不同的事。
 * `data` 本身是 null 或基本类型时返回 `null`：连容器都不是，谈不上「解析成空列表」。
 */
internal fun parseNearbyPayload(data: Any?, fallbackShopId: String): PangguaiNearbyPayload? {
    val array: JSONArray = when (data) {
        is JSONArray -> data
        is JSONObject -> nearbyArrayOf(data) ?: return PangguaiNearbyPayload(
            devices = emptyList(),
            recognized = false,
        )
        else -> return null
    }
    val devices = buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            nearbyDeviceOf(obj, fallbackShopId)?.let { add(it) }
        }
    }
    return PangguaiNearbyPayload(devices = devices, recognized = true)
}

private fun nearbyArrayOf(obj: JSONObject): JSONArray? {
    for (key in NEARBY_LIST_KEYS) {
        obj.optJSONArray(key)?.let { return it }
    }
    return null
}

private val NEARBY_LIST_KEYS = listOf("items", "list", "records", "machines", "goodsList", "data")

/**
 * 单台设备：`goodsId`（或 `id`）是唯一硬性要求——没有它就无法进入详情流程，整行直接丢弃。
 *
 * 刻意**不**把 `machineId` 当设备 ID：`GoodsDetail` 里 `machineId` 是机器编号，
 * `/goods/normal/details` 要的是 `goodsId`，混用会让点击后查不到设备。
 */
private fun nearbyDeviceOf(obj: JSONObject, fallbackShopId: String): PangguaiNearbyDevice? {
    val goodsId = nearbyFirstText(obj, "goodsId", "goods_id", "id")
    if (goodsId.isBlank()) return null
    val relation = nearbyCoordinatesOf(obj)
    return PangguaiNearbyDevice(
        goodsId = goodsId,
        name = nearbyFirstText(obj, "name", "goodsName", "deviceName", "machineName", "title"),
        categoryCode = nearbyFirstText(obj, "categoryCode", "category_code", "type"),
        categoryName = nearbyFirstText(obj, "categoryName", "category_name", "typeName", "functionName"),
        shopId = nearbyFirstText(obj, "shopId", "shop_id").ifBlank { fallbackShopId },
        shopName = nearbyFirstText(obj, "shopName", "shop_name", "orgName", "positionName"),
        online = nearbyOnlineOf(obj),
        statusText = nearbyFirstText(obj, "statusText", "workStatus", "deviceWorkStatus", "state", "status"),
        latitude = relation.first,
        longitude = relation.second,
    )
}

/**
 * 读出「经纬度成对成立」的坐标。
 *
 * 这里就是上一版写错的地方：`latitude.takeIf { longitude != null }` 里的 `it` 是**纬度自己**，
 * 永远非空，于是只要纬度存在就会把纬度留下，形成「有纬度没经度」的半截坐标，
 * 下游 `distanceText` 会算出 `NaN` 距离并把 `null` 塞进 `sortedBy` 的比较。
 *
 * 现在改成一次判断两个值都成立才一起返回，语义是「坐标以成对的形式存在或干脆不存在」：
 * 门店/设备后端下发坐标时两个字段总是同时出现，只有一个说明结构变了或字段含义不是坐标，
 * 这时宁可当作没有坐标，也不要拿半个坐标去画距离。另外把 (0,0) 当空值——那是定位缺失的哨兵值。
 */
internal fun nearbyCoordinatesOf(obj: JSONObject): Pair<Double?, Double?> {
    val lat = nearbyFirstDouble(obj, "latitude", "lat")
    val lng = nearbyFirstDouble(obj, "longitude", "lng", "lon")
    val bothPresent = lat != null && lng != null
    if (!bothPresent) return null to null
    val snapshot = LocationSnapshot.of(lat!!, lng!!) ?: return null to null
    return snapshot.lat to snapshot.lng
}

/**
 * 在线状态只在服务端明确给出布尔字段时才有值：
 * `health`（`/trade/check_device_status` 同名的健康位）或 `online`。
 * 数字 `status` 的逐值含义没有在线验证过，不拿来做推断，只放进 [PangguaiNearbyDevice.statusText] 展示。
 */
private fun nearbyOnlineOf(obj: JSONObject): Boolean? {
    for (key in listOf("online", "health", "isOnline", "canUse")) {
        if (!obj.has(key) || obj.isNull(key)) continue
        return when (val value = obj.opt(key)) {
            is Boolean -> value
            is String -> when (value.trim().lowercase(Locale.ROOT)) {
                "true", "1" -> true
                "false", "0" -> false
                else -> continue
            }
            is Number -> value.toInt() != 0
            else -> continue
        }
    }
    return null
}

private fun nearbyFirstText(obj: JSONObject, vararg names: String): String {
    for (name in names) {
        if (!obj.has(name) || obj.isNull(name)) continue
        val value = obj.optString(name, "").trim()
        if (value.isNotEmpty()) return value
    }
    return ""
}

private fun nearbyFirstDouble(obj: JSONObject, vararg names: String): Double? {
    for (name in names) {
        if (!obj.has(name) || obj.isNull(name)) continue
        val value = when (val raw = obj.opt(name)) {
            is Number -> raw.toDouble()
            is String -> raw.trim().toDoubleOrNull()
            else -> null
        }
        if (value != null && value.isFinite()) return value
    }
    return null
}

/**
 * 解析 `/shower/appoint/list` 的 `data`（目录登记为 `ItemsList<AppointOrder>`）。
 *
 * 目录只有外壳（`{items:[…],total:n}`）与「含 id/status/machine/shop」的文字说明，没有逐字段 schema，
 * 所以门店号沿 `shop.shopId` → `shop.id` → 顶层 `shopId` 三条路径依次探；
 * 一条都取不到就是空串，由 [planShops] 跳过，而不是编一个门店号去撞接口。
 *
 * `items` 缺失或不是数组 → 空列表：历史为空（新用户没预约过）是完全正常的状态，
 * 把它当错误会让首次使用的用户先看到一条吓人的报错。
 * 只有 `data` 根本不是对象/数组（结构异常）时才返回 `null`，调用方降级成空列表。
 */
internal fun parseAppointments(data: Any?): List<PangguaiAppointment>? {
    val items: JSONArray = when (data) {
        is JSONArray -> data
        // 外壳在、列表不在：历史为空，按空列表返回（见上方 KDoc）。
        is JSONObject -> data.optJSONArray("items")
            ?: data.optJSONArray("list")
            ?: data.optJSONArray("records")
            ?: return emptyList()
        else -> return null
    }
    val out = ArrayList<PangguaiAppointment>(items.length())
    for (i in 0 until items.length()) {
        val obj = items.optJSONObject(i) ?: continue
        val machine = obj.optJSONObject("machine")
        val shop = obj.optJSONObject("shop")
        val appointOrderId = nearbyFirstText(obj, "id", "appointOrderId", "orderNo")
        val goodsId = nearbyFirstText(obj, "goodsId")
            .ifBlank { nearbyFirstText(machine ?: JSONObject(), "goodsId", "id") }
        // 既没有设备也没有单号的记录对「找门店」毫无用处，直接丢弃。
        if (goodsId.isBlank() && appointOrderId.isBlank()) continue
        out.add(
            PangguaiAppointment(
                appointOrderId = appointOrderId,
                goodsId = goodsId,
                deviceName = nearbyFirstText(obj, "deviceName", "goodsName", "machineName")
                    .ifBlank { nearbyFirstText(machine ?: JSONObject(), "deviceName", "name", "goodsName") },
                shopName = nearbyFirstText(obj, "shopName")
                    .ifBlank { nearbyFirstText(shop ?: JSONObject(), "shopName", "name", "orgName") },
                shopId = nearbyFirstText(shop ?: JSONObject(), "shopId", "id")
                    .ifBlank { nearbyFirstText(obj, "shopId") },
            ),
        )
    }
    return out
}

/**
 * 「附近设备」的刷新结果。每种失败都有自己的原因，界面据此显示不同文案，
 * 绝不把失败渲染成「附近没有设备」。
 */
sealed interface PangguaiNearbyOutcome {
    /**
     * 成功。`devices` 可能为空（真的没有设备），此时 [note] 说明为什么是空的；
     * `shops` 是这一轮实际查过的门店号，界面回显它让用户知道查的是哪里。
     */
    data class Loaded(
        val devices: List<PangguaiNearbyDevice>,
        val shops: List<String>,
        val origin: PangguaiNearbyOrigin?,
        val note: String = "",
    ) : PangguaiNearbyOutcome

    /** 连门店号都凑不出来（没定位、也没有历史门店、也没有手填）：给用户指路。 */
    data class NeedShop(val message: String) : PangguaiNearbyOutcome

    /** 权限被拒；[gate] 决定按钮是「重新申请」还是「去设置」。 */
    data class PermissionDenied(val gate: LocationGate) : PangguaiNearbyOutcome

    /** 有权限但系统给不出坐标：定位服务关闭、室内无信号、模拟器都可能。 */
    data class LocationFailed(val message: String) : PangguaiNearbyOutcome

    /** 网络/业务错误；`unauthorized` 为真时上层必须走会话过期流程，而不是本地报错。 */
    data class Failed(
        val message: String,
        val unauthorized: Boolean = false,
    ) : PangguaiNearbyOutcome
}

/** 一次刷新的原始材料：定位结果 + 用户手填的门店号（可空）。 */
internal data class PangguaiNearbyRequest(
    val location: LocationSnapshot?,
    val manualShopId: String = "",
    /** 上一次成功查到的门店号，用于「刷新时优先查我上次看的门店」。 */
    val lastShopId: String = "",
)

/**
 * 拼出这一轮要查的门店号。
 *
 * 顺序即优先级：手填 > 上次成功 > 最近设备 > 历史预约。去重后最多 [PangguaiNearbyRules.MAX_SHOPS] 个。
 * 只用「至少一种真实来源」，凑不出就返回空列表交给上层提示，而不是编一个门店号去撞接口。
 */
internal fun planShops(
    request: PangguaiNearbyRequest,
    history: PangguaiResult<List<PangguaiAppointment>>,
): List<String> {
    val out = ArrayList<String>()
    fun add(raw: String) {
        val shop = PangguaiNearbyRules.sanitizeShopId(raw)
        if (shop.isBlank() || shop == "0") return
        if (shop in out) return
        if (out.size >= PangguaiNearbyRules.MAX_SHOPS) return
        out.add(shop)
    }
    add(request.manualShopId)
    add(request.lastShopId)
    for (item in (history as? PangguaiResult.Ok)?.value.orEmpty()) {
        add(item.shopId)
        if (out.size >= PangguaiNearbyRules.MAX_SHOPS) break
    }
    return out
}

/**
 * 把多轮接口结果收敛成界面要的那一份列表。
 *
 * 只要有一轮「结构不认识」，就把 `formatChanged` 带上：此时列表可能不全，
 * 界面必须说清楚「接口格式可能已更新」，不能假装这是完整结果。
 */
internal fun assembleNearby(
    shops: List<String>,
    payloads: List<PangguaiNearbyPayload?>,
    origin: PangguaiNearbyOrigin?,
): Pair<List<PangguaiNearbyDevice>, Boolean> {
    val devices = ArrayList<PangguaiNearbyDevice>()
    var unrecognized = 0
    payloads.forEach { payload ->
        when {
            payload == null -> unrecognized++
            !payload.recognized -> unrecognized++
            else -> devices.addAll(payload.devices)
        }
    }
    val merged = PangguaiNearbyRules.sortByDistance(PangguaiNearbyRules.merge(devices), origin)
    return merged to (unrecognized > 0)
}

/**
 * 一段可播报的提示文案（`note`）。
 *
 * 空列表的三种成因说得越具体越好：「查过 N 个门店、确实没设备」和「接口结构变了」是两种不同的空。
 */
internal fun nearbyNote(
    deviceCount: Int,
    shopCount: Int,
    formatChanged: Boolean,
    usedLocation: Boolean,
): String = when {
    formatChanged -> "接口返回的设备列表格式和预期不一致，可能官方接口已更新；下面只展示能识别的部分。"
    deviceCount > 0 && !usedLocation -> "未获取定位，列表按门店返回顺序展示，不含距离。"
    deviceCount > 0 -> ""
    shopCount == 0 -> "还没有可查询的门店。请先去设备旁扫码，或展开「手动填门店号」。"
    usedLocation -> "已查询 $shopCount 个门店，这些门店没有返回设备。说明：附近设备要靠门店号查询，授课楼栋的门店号可从设备二维码获得。"
    else -> "已查询 $shopCount 个门店，没有返回设备。"
}

/**
 * 「附近设备」的数据层：串联「定位 → 找门店 → 拉设备列表 → 解析」，不碰任何界面状态。
 *
 * 与 [PangguaiDeviceQuery] 是同一层级的编排器，但职责更窄：它只产出一份 [PangguaiNearbyOutcome]，
 * 由控制器决定怎么落到 `ui` 上。单次调用是**串行**的（门店之间不并发），
 * 因为每个门店都是同一个会话下的只读请求，串行能保证取消时立刻停在可预期的那一步。
 *
 * @param locate 取得一次定位；返回 `null` 表示权限缺失或系统给不出坐标，由 [locateError] 说明原因。
 * @param locateError 与 [locate] 配套的错误来源，避免把两种失败塞进同一个返回值。
 */
internal class PangguaiNearbyLookup(
    private val api: PangguaiNearbyApi,
    private val locate: suspend (requested: Boolean) -> LocationSnapshot?,
    private val locateError: () -> PangguaiNearbyOutcome?,
) {
    /**
     * 执行一次刷新。[requested] 表示这次是否允许发起定位（用户点「刷新」时传 true，
     * 进页面自动加载时也传 true——只在用户可见的页面里发生，不会后台定位）。
     */
    suspend fun refresh(request: PangguaiNearbyRequest): PangguaiNearbyOutcome {
        val needsLocation = request.location == null && request.manualShopId.isBlank() &&
            request.lastShopId.isBlank()
        val location = request.location ?: if (needsLocation) locate(true) else null
        val locationError = if (location == null && needsLocation) locateError() else null
        if (location == null && needsLocation && locationError != null) {
            // 权限被拒/定位失败时立刻停下：没有坐标、没有手填门店就无从查起，
            // 让用户在界面上直接看到原因，而不是先等一轮空查询。
            return locationError
        }

        val recent = api.recentDevice()
        if (recent is PangguaiResult.Err && recent.unauthorized) {
            return PangguaiNearbyOutcome.Failed(recent.message, unauthorized = true)
        }
        val history = api.appointmentHistory()
        if (history is PangguaiResult.Err && history.unauthorized) {
            return PangguaiNearbyOutcome.Failed(history.message, unauthorized = true)
        }

        val shops = planShops(
            request = PangguaiNearbyRequest(
                location = location,
                manualShopId = request.manualShopId,
                lastShopId = request.lastShopId,
            ),
            history = history,
        )
        if (shops.isEmpty()) {
            return PangguaiNearbyOutcome.NeedShop(
                "附近设备需要门店号才能查询，而胖乖接口不提供「按坐标找门店」。请先扫描设备二维码，或在下方手动填入门店号。",
            )
        }

        val payloads = ArrayList<PangguaiNearbyPayload?>(shops.size)
        for (shop in shops) {
            val result = api.shopDevices(shop)
            if (result is PangguaiResult.Err) {
                if (result.unauthorized) {
                    return PangguaiNearbyOutcome.Failed(result.message, unauthorized = true)
                }
                // 单个门店失败不推翻整轮：记成「结构不认识」，最后统一提示列表可能不全。
                payloads.add(null)
                continue
            }
            payloads.add((result as PangguaiResult.Ok).value)
        }

        val origin = location?.origin
        val (devices, formatChanged) = assembleNearby(shops, payloads, origin)
        return PangguaiNearbyOutcome.Loaded(
            devices = devices,
            shops = shops,
            origin = origin,
            note = nearbyNote(
                deviceCount = devices.size,
                shopCount = shops.size,
                formatChanged = formatChanged,
                usedLocation = origin != null,
            ),
        )
    }
}

/**
 * 「附近设备」用到的只读接口。
 *
 * 三个接口都在 `pangguai_api.json` 里有过登记；实现只读，绝不会触到解锁/下单/支付。
 * 做成接口而不是直接调 [PangguaiClient]，是为了让 JVM 单测能注入假实现，
 * 不必为「附近设备」拉起 MockWebServer 就能覆盖排序、去重、空列表这些规则。
 */
internal interface PangguaiNearbyApi {
    /** `/shower/goods/lastOrder`：用户上一次用过的设备，用来反推门店号（不参与下单）。 */
    suspend fun recentDevice(): PangguaiResult<PangguaiLastOrder>

    /** `/shower/appoint/list`：历史预约，里面带 `shop`（含 shopId），是用来推断常用门店的第二来源。 */
    suspend fun appointmentHistory(): PangguaiResult<List<PangguaiAppointment>>

    /** `/appointNew/newNearByList`：某门店的设备列表；响应结构未登记，按 [parseNearbyPayload] 宽松解析。 */
    suspend fun shopDevices(shopId: String): PangguaiResult<PangguaiNearbyPayload>
}

/**
 * 基于 [PangguaiClient] 的只读实现。
 *
 * 三个请求都走客户端已有的 `callAsync`（协程取消会连带 cancel OkHttp Call），
 * 因此换页/退页时不会留下后台请求，也不需要新增任何客户端方法。
 *
 * 路径在这里写死而不是放进 [PangguaiClient] 的 companion：`PangguaiClient` 是所有功能共享的核心文件，
 * 附近设备这种单一功能的路径常量留在功能自己的文件里，改动半径最小。
 */
internal class PangguaiNearbyClient(
    private val client: PangguaiClient,
) : PangguaiNearbyApi {
    override suspend fun recentDevice(): PangguaiResult<PangguaiLastOrder> =
        client.recentDeviceAsync()

    override suspend fun appointmentHistory(): PangguaiResult<List<PangguaiAppointment>> =
        client.appointmentListAsync()

    override suspend fun shopDevices(shopId: String): PangguaiResult<PangguaiNearbyPayload> =
        client.nearbyDevicesAsync(shopId)

    companion object {
        /**
         * 门店设备列表（`pangguai_api.json → supplementary_endpoints`，group「门店/附近设备」）。
         *
         * 选它而不是同组的 `/shower/goods/nearByList`、`/machineModel/near/machines`、`/appointNew/near/newMachines`：
         * 目录里它的 `required_form` 只有 `shopId`，是这一组里唯一不需要坐标 / `positionId` / `machineTypeId`
         * 就能调用的。本 App 拿不到「按坐标找门店」的接口，所以先把能查到的门店查全，是唯一可行的路子。
         */
        const val NEARBY_PATH = "/appointNew/newNearByList"

        /** 历史预约：用来从 `shop.shopId` 反推用户常去的门店。 */
        const val APPOINT_LIST_PATH = "/shower/appoint/list"

        /** 预约列表的分页大小；只关心最近几家门店，不做翻页。 */
        const val APPOINT_PAGE_SIZE = 10
    }
}
