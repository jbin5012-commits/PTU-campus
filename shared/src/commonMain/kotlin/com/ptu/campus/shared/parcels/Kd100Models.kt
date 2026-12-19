package com.ptu.campus.shared.parcels

/** 快递公司（快递100 的 comCode + 中文名）。 */
data class KdCarrier(val code: String, val name: String)

/** 一条物流轨迹节点。time 形如 "2026-12-20 10:12:33"，status 为快递100 给的节点状态。 */
data class KdTrackEvent(
    val time: String,
    val status: String,
    val context: String,
    val location: String,
)

/** 单次轨迹查询的结果，字段与 Android ParcelTracker.TrackResult 一一对应。 */
data class KdTrackResult(
    val ok: Boolean,
    val number: String,
    val comCode: String,
    val comName: String,
    val state: Int,
    val status: String,
    val isCheck: Boolean,
    val events: List<KdTrackEvent>,
    val message: String,
)

/**
 * 合并 / 去重后的本地包裹（iOS 侧仅用于「最近查询」与会话内列表）。
 * id 规则与 Android 一致："trk-<单号大写>"。
 */
data class TrackedParcel(
    val id: String,
    val number: String,
    val platform: String,
    val carrierCode: String,
    val carrierName: String,
    val status: String,
    val station: String,
    val summary: String,
    val updatedText: String,
    val eventCount: Int,
    val events: List<KdTrackEvent>,
)

/** 常见快递公司代码 → 中文名，autoComNum 没识别出来时兜底（与 Android 列表一致）。 */
object Kd100Carriers {
    val all: List<KdCarrier> = listOf(
        KdCarrier("zhongtong", "中通快递"),
        KdCarrier("yuantong", "圆通速递"),
        KdCarrier("yunda", "韵达快递"),
        KdCarrier("shentong", "申通快递"),
        KdCarrier("shunfeng", "顺丰速运"),
        KdCarrier("jd", "京东物流"),
        KdCarrier("ems", "EMS"),
        KdCarrier("youzhengguonei", "邮政快递包裹"),
        KdCarrier("jtexpress", "极兔速递"),
        KdCarrier("debangkuaidi", "德邦快递"),
        KdCarrier("huitongkuaidi", "百世快递"),
        KdCarrier("tiantian", "天天快递"),
        KdCarrier("zhaijisong", "宅急送"),
        KdCarrier("youshuwuliu", "优速快递"),
        KdCarrier("kuaijiesudi", "快捷速递"),
        KdCarrier("suning", "苏宁物流"),
        KdCarrier("danniao", "丹鸟"),
        KdCarrier("caiguan", "菜鸟速递"),
    )

    fun nameOf(code: String): String {
        val key = code.trim()
        return all.firstOrNull { it.code == key }?.name ?: key
    }

    /** 中文名 → 代码（快递100 账号列表给的是 comName）；查不到原样返回。 */
    fun codeOf(name: String): String {
        val key = name.trim()
        if (key.isEmpty()) return ""
        all.firstOrNull {
            it.name == key || it.code == key || it.name.contains(key) || key.contains(it.name)
        }?.let { return it.code }
        return when {
            key.contains("顺丰") -> "shunfeng"
            key.contains("中通") -> "zhongtong"
            key.contains("圆通") -> "yuantong"
            key.contains("韵达") -> "yunda"
            key.contains("申通") -> "shentong"
            key.contains("京东") -> "jd"
            key.contains("极兔") -> "jtexpress"
            key.contains("邮政") || key.contains("EMS", ignoreCase = true) -> "youzhengguonei"
            key.contains("德邦") -> "debangkuaidi"
            key.contains("丹鸟") -> "danniao"
            key.contains("菜鸟") -> "caiguan"
            else -> key
        }
    }
}
