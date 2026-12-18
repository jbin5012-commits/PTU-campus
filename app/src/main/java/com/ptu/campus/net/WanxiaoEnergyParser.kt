package com.ptu.campus.net

import com.ptu.campus.data.WanxiaoEnergy
import com.ptu.campus.data.WxMeter
import com.ptu.campus.data.WxMeterDay
import com.ptu.campus.data.WxMeterMonth
import com.ptu.campus.data.WxRecharge
import com.ptu.campus.data.WxRechargeMonth
import com.ptu.campus.data.WxUseDay
import com.ptu.campus.data.WxUseMonth
import org.json.JSONArray
import org.json.JSONObject

/** 智能水电 SWAE 响应体（已解密并展开 body 字符串）的纯函数解析，单测直接喂真实样本。 */
object WanxiaoEnergyParser {

    data class BindRoom(
        val exists: Boolean,
        val roomVerify: String,
        val roomFullName: String,
        val accountNum: String = "",
        /** businesstype(0 电 / 1 水) → 累计用量（电 kWh / 水 t）。 */
        val totalUse: Map<Int, Double> = emptyMap(),
    )

    private fun d(o: JSONObject, key: String): Double =
        o.optString(key).trim().toDoubleOrNull() ?: o.optDouble(key, 0.0).takeIf { !it.isNaN() } ?: 0.0

    fun parseBindRoom(body: JSONObject): BindRoom {
        val usage = mutableMapOf<Int, Double>()
        val arr = body.optJSONArray("detaillist") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val it = arr.optJSONObject(i) ?: continue
            val kind = it.optString("businesstype").toIntOrNull() ?: continue
            usage[kind] = d(it, "use")
        }
        return BindRoom(
            exists = body.optString("existflag") == "1",
            roomVerify = body.optString("roomverify"),
            roomFullName = body.optString("roomfullname"),
            accountNum = body.optString("account_num"),
            totalUse = usage,
        )
    }

    /** accode 前缀：511xx 电，512xx 水；字段 bussnesstype 仅作兜底。 */
    private fun kindOf(m: JSONObject): Int {
        val accode = m.optString("accode")
        if (accode.startsWith("511")) return 0
        if (accode.startsWith("512")) return 1
        return m.optString("bussnesstype").toIntOrNull() ?: 0
    }

    fun parseIndex(body: JSONObject, bind: BindRoom? = null): List<WxMeter> {
        val arr = body.optJSONArray("modlist") ?: JSONArray()
        val out = ArrayList<WxMeter>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val kind = kindOf(m)
            val week = ArrayList<WxMeterDay>()
            m.optJSONArray("weekuselist")?.let { w ->
                for (j in 0 until w.length()) {
                    val o = w.optJSONObject(j) ?: continue
                    val use = if (o.has("use")) d(o, "use") else d(o, "dayuse")
                    week.add(WxMeterDay(date = o.optString("date").ifBlank { o.optString("daydate") }, use = use))
                }
            }
            val months = ArrayList<WxMeterMonth>()
            m.optJSONArray("monthuselist")?.let { w ->
                for (j in 0 until w.length()) {
                    val o = w.optJSONObject(j) ?: continue
                    months.add(WxMeterMonth(month = o.optString("yearmonth"), use = d(o, "monthuse")))
                }
            }
            val statuses = ArrayList<String>()
            m.optJSONArray("linestatus")?.let { w ->
                for (j in 0 until w.length()) w.optJSONObject(j)?.optString("desc")?.takeIf { it.isNotBlank() }?.let { statuses.add(it) }
            }
            m.optJSONArray("modstatus")?.let { w ->
                for (j in 0 until w.length()) w.optJSONObject(j)?.optString("desc")?.takeIf { it.isNotBlank() }?.let { statuses.add(it) }
            }
            out.add(
                WxMeter(
                    kind = kind,
                    name = if (kind == 0) "电" else "水",
                    deviceName = m.optString("devicename"),
                    mac = m.optString("mac").ifBlank { m.optString("blunum") },
                    price = d(m, "price"),
                    odd = d(m, "odd"),
                    sumBuy = d(m, "sumbuy"),
                    sumSub = d(m, "sumsub"),
                    todayUse = d(m, "todayuse"),
                    totalUse = bind?.totalUse?.get(kind) ?: 0.0,
                    status = statuses.joinToString(" · "),
                    week = week,
                    months = months,
                    showPay = m.optString("isshowpay").trim() == "1" || m.optBoolean("isshowpay", false),
                    chargeSwitch = m.optString("charge_switch").trim() == "1" || m.optBoolean("charge_switch", false),
                    projectCode = m.optString("projectcode").trim(),
                    accode = m.optString("accode").trim(),
                    ecardAccCode = m.optString("ecardacccode").trim(),
                    moneyCeiling = d(m, "moneyceiling"),
                )
            )
        }
        return out.sortedBy { it.kind }
    }

    fun parseRecharge(body: JSONObject): List<WxRechargeMonth> {
        val out = ArrayList<WxRechargeMonth>()
        val arr = body.optJSONArray("list") ?: return out
        for (i in 0 until arr.length()) {
            val g = arr.optJSONObject(i) ?: continue
            val items = ArrayList<WxRecharge>()
            g.optJSONArray("dayrechargelist")?.let { w ->
                for (j in 0 until w.length()) {
                    val o = w.optJSONObject(j) ?: continue
                    items.add(
                        WxRecharge(
                            time = o.optString("daytime"),
                            name = o.optString("name"),
                            kind = o.optString("businesstype").toIntOrNull() ?: 0,
                            quantity = d(o, "sumbuy"),
                            fare = d(o, "sumbuyfare"),
                            orderId = o.optString("orderid"),
                            chargeType = o.optString("chargetype").toIntOrNull() ?: 0,
                        )
                    )
                }
            }
            out.add(
                WxRechargeMonth(
                    month = g.optString("yearmonth"),
                    totalFare = d(g, "monthsumbuyfare"),
                    totalQuantity = d(g, "monthsumbuy"),
                    items = items,
                )
            )
        }
        return out
    }

    fun parseUseDetail(body: JSONObject, kind: Int): WxUseMonth {
        val days = ArrayList<WxUseDay>()
        body.optJSONArray("dayuselist")?.let { w ->
            for (j in 0 until w.length()) {
                val o = w.optJSONObject(j) ?: continue
                days.add(
                    WxUseDay(
                        date = o.optString("date").ifBlank { o.optString("daydate") },
                        use = d(o, "use"),
                        firstCollect = o.optString("firstcolldate"),
                        lastCollect = o.optString("lastcolldate"),
                    )
                )
            }
        }
        return WxUseMonth(
            month = body.optString("yearmonth"),
            kind = kind,
            monthUse = d(body, "monthuse"),
            days = days.sortedByDescending { it.date },
        )
    }

    /** 把外层信封 {"result_":true,"body":"<json string>"} 拆成 body 对象；result_ 为 false 或 body 缺失时抛错。 */
    fun unwrapBody(envelope: JSONObject): JSONObject {
        val bodyText = envelope.optString("body")
        val inner = if (bodyText.isNotBlank()) JSONObject(dedupeStatus(bodyText)) else envelope
        val r = inner.optString("result")
        if (r.isNotBlank() && r != "0") {
            throw IllegalStateException(inner.optString("message").ifBlank { "result=$r" })
        }
        return inner
    }

    /**
     * getusedetail 的 dayuselist 元素带两个 "status" 键（先数字后字符串），org.json 会抛 Duplicate key。
     * 这里只处理这种已知形态：对象内重复的 "status":<值> 保留第一个，其余重复项删除。
     */
    fun dedupeStatus(body: String): String {
        if (body.indexOf("\"status\":") < 0) return body
        val marker = "\"dayuselist\":["
        val start = body.indexOf(marker)
        if (start < 0) return body
        val sb = StringBuilder(body.substring(0, start))
        sb.append(marker)
        var i = start + marker.length
        val keyRe = Regex("\"([a-zA-Z_]+)\":")
        while (i < body.length) {
            if (body[i] != '{') { sb.append(body[i]); i++; continue }
            val end = body.indexOf('}', i)
            if (end < 0) { sb.append(body, i, body.length); break }
            val obj = body.substring(i, end + 1)
            val out = StringBuilder("{")
            var pos = 1
            val seen = HashSet<String>()
            var first = true
            while (pos < obj.length - 1) {
                val m = keyRe.find(obj, pos) ?: break
                val key = m.groupValues[1]
                val vs = m.range.last + 1
                var ve = vs
                if (vs < obj.length && obj[vs] == '"') {
                    ve = obj.indexOf('"', vs + 1)
                    if (ve < 0) ve = obj.length - 2
                } else {
                    while (ve < obj.length - 1 && obj[ve] != ',' && obj[ve] != '}') ve++
                    ve--
                }
                if (seen.add(key)) {
                    if (!first) out.append(',')
                    out.append(obj, m.range.first, ve + 1)
                    first = false
                }
                pos = ve + 1
                while (pos < obj.length - 1 && (obj[pos] == ',' || obj[pos] == ' ')) pos++
            }
            out.append('}')
            sb.append(out)
            i = end + 1
        }
        return sb.toString()
    }

    fun emptyEnergy(): WanxiaoEnergy = WanxiaoEnergy()
}
