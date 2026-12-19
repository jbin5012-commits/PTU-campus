package com.ptu.campus.shared.parcels

import com.ptu.campus.shared.MiniJson

/**
 * 快递100 响应解析（纯函数，Android/JVM 与 iOS 共用）。
 *
 * 只做「字符串 JSON → 模型」的转换，不发请求；网络层在各自的客户端里
 * （Android: ParcelTracker / Kd100Client，iOS: ParcelTrackService）。
 */
object Kd100Parser {

    /**
     * 解析 autoComNum 的响应；识别不出来时返回空列表。
     * 兼容两种形态：标准 `{"auto":[...]}`，以及个别单号只回 `{"comCode":"...","comName":"..."}`。
     */
    fun parseAuto(json: String): List<KdCarrier> {
        val root = runCatching { MiniJson.parse(json) }.getOrNull() as? Map<*, *> ?: return emptyList()
        val out = ArrayList<KdCarrier>()
        val auto = root["auto"] as? List<*>
        if (auto != null) {
            for (item in auto) {
                val obj = item as? Map<*, *> ?: continue
                val code = text(obj["comCode"])
                if (code.isEmpty()) continue
                val name = text(obj["name"]).ifEmpty { Kd100Carriers.nameOf(code) }
                if (out.none { it.code == code }) out.add(KdCarrier(code, name))
            }
        }
        if (out.isEmpty()) {
            val code = text(root["comCode"])
            if (code.isNotEmpty()) {
                val name = text(root["comName"]).ifEmpty { Kd100Carriers.nameOf(code) }
                out.add(KdCarrier(code, name))
            }
        }
        return out
    }

    /**
     * 解析 /query 与 poll/query.do 的响应（两者字段基本一致）。
     *
     * 失败约定与 Android 一致：
     *  - status 不是 200 且拿不到 data → ok=false，message 用服务端 message；
     *  - 拿到 data 但全是空文本 / 「查无结果」→ ok=false，status="NO_DATA"。
     */
    fun parseQuery(json: String, number: String = ""): KdTrackResult {
        val root = runCatching { MiniJson.parse(json) }.getOrNull() as? Map<*, *>
            ?: return KdTrackResult(
                ok = false,
                number = number,
                comCode = "",
                comName = "",
                state = -1,
                status = "",
                isCheck = false,
                events = emptyList(),
                message = "物流接口返回的不是 JSON：${json.take(60)}",
            )

        val com = text(root["com"])
        val nu = text(root["nu"]).ifEmpty { number.trim() }
        val state = intOf(root["state"], -1)
        val isCheck = text(root["ischeck"]) == "1"
        val statusText = text(root["status"])
        val serverMessage = text(root["message"])
        val returnCode = text(root["returnCode"])

        val events = ArrayList<KdTrackEvent>()
        val data = root["data"] as? List<*>
        if (data != null) {
            for (item in data) {
                val obj = item as? Map<*, *> ?: continue
                val context = text(obj["context"])
                if (context.isEmpty() || context == "查无结果") continue
                events.add(
                    KdTrackEvent(
                        time = text(obj["ftime"]).ifEmpty { text(obj["time"]) },
                        status = text(obj["status"]),
                        context = context,
                        location = text(obj["areaName"]).ifEmpty { text(obj["location"]) },
                    ),
                )
            }
        }

        val accepted = statusText == "200" || statusText == "201" ||
            returnCode == "200" || returnCode == "0000"

        if (!accepted && events.isEmpty()) {
            val message = serverMessage.ifEmpty {
                if (statusText.isNotEmpty()) "查询失败（status=$statusText）" else "查询失败（无 status 字段）"
            }
            return KdTrackResult(
                ok = false,
                number = nu,
                comCode = com,
                comName = Kd100Carriers.nameOf(com),
                state = state,
                status = "",
                isCheck = isCheck,
                events = emptyList(),
                message = message,
            )
        }

        if (events.isEmpty()) {
            return KdTrackResult(
                ok = false,
                number = nu,
                comCode = com,
                comName = Kd100Carriers.nameOf(com),
                state = state,
                status = "NO_DATA",
                isCheck = isCheck,
                events = emptyList(),
                message = "暂无物流轨迹（单号可能未揽收或不存在）",
            )
        }

        val latest = events.first().context
        return KdTrackResult(
            ok = true,
            number = nu,
            comCode = com,
            comName = Kd100Carriers.nameOf(com),
            state = state,
            status = ParcelAggregator.mapStatus(state, isCheck, latest),
            isCheck = isCheck,
            events = events,
            message = "查询成功",
        )
    }

    private fun text(value: Any?): String = when (value) {
        null -> ""
        is String -> value.trim()
        is Double -> if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
        is Boolean -> if (value) "1" else "0"
        else -> value.toString().trim()
    }

    private fun intOf(value: Any?, fallback: Int): Int = when (value) {
        is Number -> value.toDouble().toInt()
        is String -> value.trim().toIntOrNull() ?: fallback
        else -> fallback
    }
}
