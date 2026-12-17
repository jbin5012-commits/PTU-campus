package com.ptu.campus.net

import com.ptu.campus.data.Parcel
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Random

/**
 * 快递物流查询：快递100 公共查询接口（无需 AppKey）。
 *  1) autoComNum 按单号识别快递公司（返回 comCode + name）
 *  2) query 按公司+单号拉取轨迹（顺丰/部分件需收件人手机后四位 phone）
 * 结果映射到 Parcel.status：PICKUP（到达驿站/待取）/ SIGNED（已签收）/ TRANSIT（运输中）/ PROBLEM（疑难）。
 */
object ParcelTracker {
    private const val UA = "Mozilla/5.0 (Linux; Android 15; PKG110) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"
    private const val AUTO = "https://www.kuaidi100.com/autonumber/autoComNum?resultv2=1&text="
    private const val QUERY = "https://www.kuaidi100.com/query"

    data class Carrier(val code: String, val name: String)
    data class TrackEvent(val time: String, val context: String)
    data class TrackResult(
        val ok: Boolean,
        val carrierCode: String = "",
        val carrierName: String = "",
        val number: String = "",
        val state: Int = -1,
        val status: String = "",
        val isCheck: Boolean = false,
        val events: List<TrackEvent> = emptyList(),
        val message: String = "",
    )

    /** 常见快递公司代码 → 中文名（autoComNum 没识别出来时兜底）。 */
    val CARRIERS: List<Carrier> = listOf(
        Carrier("zhongtong", "中通快递"), Carrier("yuantong", "圆通速递"), Carrier("yunda", "韵达快递"),
        Carrier("shentong", "申通快递"), Carrier("shunfeng", "顺丰速运"), Carrier("jd", "京东物流"),
        Carrier("ems", "EMS"), Carrier("youzhengguonei", "邮政快递包裹"), Carrier("jtexpress", "极兔速递"),
        Carrier("debangkuaidi", "德邦快递"), Carrier("huitongkuaidi", "百世快递"), Carrier("tiantian", "天天快递"),
        Carrier("zhaijisong", "宅急送"), Carrier("youshuwuliu", "优速快递"), Carrier("kuaijiesudi", "快捷速递"),
        Carrier("suning", "苏宁物流"), Carrier("danniao", "丹鸟"), Carrier("caiguan", "菜鸟速递"),
    )

    private fun http(url: String): String {
        val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 12_000; readTimeout = 15_000
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Referer", "https://www.kuaidi100.com/")
            setRequestProperty("Accept", "application/json, text/plain, */*")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("物流接口 HTTP $code")
            return text
        } finally { conn.disconnect() }
    }

    /** 按单号自动识别快递公司（可能多个候选）。 */
    fun detect(number: String): List<Carrier> {
        val n = number.trim()
        if (n.length < 8) return emptyList()
        return try {
            val j = JSONObject(http(AUTO + java.net.URLEncoder.encode(n, "UTF-8")))
            val arr = j.optJSONArray("auto") ?: return emptyList()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val code = o.optString("comCode")
                if (code.isBlank()) null else Carrier(code, o.optString("name").ifBlank { nameOf(code) })
            }
        } catch (_: Exception) { emptyList() }
    }

    fun nameOf(code: String): String = CARRIERS.firstOrNull { it.code == code }?.name ?: code

    /** 中文名 → 代码（快递100 账号列表给的是 comName，如「顺丰速运」→ shunfeng）；查不到原样返回。 */
    fun codeOf(name: String): String {
        val n = name.trim()
        if (n.isBlank()) return ""
        CARRIERS.firstOrNull { it.name == n || it.code == n || it.name.contains(n) || n.contains(it.name) }?.let { return it.code }
        return when {
            n.contains("顺丰") -> "shunfeng"
            n.contains("中通") -> "zhongtong"
            n.contains("圆通") -> "yuantong"
            n.contains("韵达") -> "yunda"
            n.contains("申通") -> "shentong"
            n.contains("京东") -> "jd"
            n.contains("极兔") -> "jtexpress"
            n.contains("邮政") || n.contains("EMS", true) -> "youzhengguonei"
            n.contains("德邦") -> "debangkuaidi"
            n.contains("丹鸟") -> "danniao"
            n.contains("菜鸟") -> "caiguan"
            else -> n
        }
    }

    /** 查询轨迹。company 为空时先自动识别。phone 为收件人手机后四位（顺丰必填）。 */
    fun query(number: String, company: String = "", phone: String = ""): TrackResult {
        val n = number.trim()
        if (n.length < 8) return TrackResult(false, message = "单号长度不足")
        val code = company.ifBlank { detect(n).firstOrNull()?.code.orEmpty() }
        if (code.isBlank()) return TrackResult(false, number = n, message = "无法识别快递公司，请手动选择")
        return try {
            val sb = StringBuilder(QUERY).append("?type=").append(java.net.URLEncoder.encode(code, "UTF-8"))
                .append("&postid=").append(java.net.URLEncoder.encode(n, "UTF-8"))
                .append("&temp=").append(Random().nextDouble())
                .append("&resultv2=1")
            if (phone.isNotBlank()) sb.append("&phone=").append(java.net.URLEncoder.encode(phone.trim(), "UTF-8"))
            val j = JSONObject(http(sb.toString()))
            val status = j.optString("status")
            val msg = j.optString("message")
            if (status != "200") {
                return TrackResult(false, carrierCode = code, carrierName = nameOf(code), number = n, message = msg.ifBlank { "查询失败（status=$status）" })
            }
            val arr = j.optJSONArray("data") ?: org.json.JSONArray()
            val events = ArrayList<TrackEvent>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val ctx = o.optString("context")
                if (ctx.isBlank() || ctx == "查无结果") continue
                events.add(TrackEvent(o.optString("ftime").ifBlank { o.optString("time") }, ctx))
            }
            val state = j.optInt("state", -1)
            val check = j.optString("ischeck") == "1"
            if (events.isEmpty()) {
                return TrackResult(false, code, nameOf(code), n, state, "NO_DATA", check, emptyList(), "暂无物流轨迹（单号可能未揽收或不存在）")
            }
            val latest = events.first().context
            val mapped = mapStatus(state, check, latest)
            TrackResult(true, code, nameOf(code), n, state, mapped, check, events, "查询成功")
        } catch (e: Exception) {
            TrackResult(false, carrierCode = code, carrierName = nameOf(code), number = n, message = e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * 轨迹状态 → 包裹状态。快递100 的 ischeck/state 对未签收件也常返回 1/3，不能单凭它判签收：
     *  - 最新轨迹含「签收/已签收/代签」且不含「待签收/未签收」→ SIGNED
     *  - 最新轨迹含「退回/退回中」→ RETURN
     *  - 最新轨迹含驿站/快递柜/代收点/取件码/待取/已投递/已代收 → PICKUP（即使 state=3 也只是「已到达代收点」）
     *  - state 2/4 → PROBLEM，state 5 → DELIVERING
     *  - 其余 → TRANSIT
     */
    fun mapStatus(state: Int, isCheck: Boolean, latest: String): String {
        val c = latest
        val signedWord = (c.contains("已签收") || c.contains("本人签收") || c.contains("代签") || (c.contains("签收") && !c.contains("待签收") && !c.contains("未签收")))
        if (signedWord && !c.contains("驿站") && !c.contains("快递柜") && !c.contains("丰巢")) return "SIGNED"
        if (c.contains("退回")) return "RETURN"
        if (isArrived(c)) return "PICKUP"
        if (signedWord) return "SIGNED"
        return when (state) {
            2, 4 -> "PROBLEM"
            5 -> "DELIVERING"
            else -> "TRANSIT"
        }
    }

    /** 最新轨迹里出现这些词，说明已到站/可取件。 */
    private fun isArrived(context: String): Boolean {
        val k = listOf("驿站", "代收点", "菜鸟", "丰巢", "快递柜", "已签收", "已投递", "取件码", "待取", "已代收", "门口", "前台")
        return k.any { context.contains(it) }
    }

    fun stateLabel(state: Int): String = when (state) {
        0 -> "运输中"; 1 -> "已揽收"; 2 -> "疑难"; 3 -> "已签收"; 4 -> "退签"; 5 -> "派件中"; 6 -> "退回"; 10 -> "待清关"; 11 -> "清关中"; 12 -> "已清关"; 13 -> "拒签"; 14 -> "派件异常"
        else -> if (state < 0) "未知" else "状态 $state"
    }

    /** 把一次查询结果合并进已有包裹（同单号更新，新单号插入）。 */
    fun merge(parcels: List<Parcel>, r: TrackResult, platformHint: String = "单号查询"): List<Parcel> {
        if (!r.ok) return parcels
        val now = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date())
        val existing = parcels.firstOrNull { it.tracking.equals(r.number, true) }
        val summary = r.events.firstOrNull()?.context.orEmpty().take(80)
        val station = guessStation(r.events.map { it.context })
        val updated = existing?.copy(
            carrier = r.carrierName, status = r.status, station = station.ifBlank { existing.station },
            summary = summary, timeText = now,
        ) ?: Parcel(
            id = "trk-" + r.number, platform = platformHint, carrier = r.carrierName, tracking = r.number,
            status = r.status, station = station.ifBlank { "未知驿站 / 待确认" }, pickupCode = "",
            summary = summary, timeText = now,
        )
        return if (existing != null) parcels.map { if (it.id == existing.id) updated else it } else listOf(updated) + parcels
    }

    private fun guessStation(contexts: List<String>): String {
        val re = Regex("(?:到达|派送至|存放在|已存放至|送至|签收于)([\\u4e00-\\u9fa5A-Za-z0-9]{2,20}(?:驿站|代收点|快递柜|服务点|营业部|网点))")
        for (c in contexts) re.find(c)?.let { return it.groupValues[1] }
        for (c in contexts) if (c.contains("驿站") || c.contains("丰巢") || c.contains("快递柜")) return c.take(24)
        return ""
    }
}
