package com.ptu.campus.shared.wanxiao

/**
 * 一卡通（YKT，server.59wanmei.com）余额与流水的解析。
 *
 * 请求：POST `https://server.59wanmei.com/YKT_Interface/xyk`
 *   表单 token=<完美校园 session>、method=XYK_BASE_INFO / XYK_TRADE_DETAIL、param=<JSON 字符串>
 * 响应：{"code_":0,"message_":"","body": <对象或 JSON 字符串>}
 *   内层 `_result == 1` 表示成功；余额字段 mainFare / subsidyFare / outid / dpcode / status / customerName。
 *
 * 与 Android `net/YktClient.kt` 相同；充值官方只提供 App 深链，本项目不碰资金。
 */
object YktParser {

    data class CardInfo(
        val mainFareText: String,
        val subsidyFareText: String,
        val mainFare: Double,
        val subsidyFare: Double,
        val outId: String,
        val dpCode: String,
        val status: String,
        val holder: String,
        val school: String,
    ) {
        val total: Double get() = mainFare + subsidyFare
        val available: Boolean get() = !(status == "3" || (total == 0.0 && outId.isEmpty()))
    }

    data class Trade(
        val id: String,
        val time: String,
        val name: String,
        val amount: Double,
        val income: Boolean,
        val channel: String,
        val balanceAfter: String,
        val remark: String,
    )

    data class Account(
        val card: CardInfo,
        val trades: List<Trade>,
        val totalConsume: Double,
    )

    /** 拆外层信封并做 Android `post` 的三条通用判据。 */
    fun body(root: JsonValue.Obj): JsonValue.Obj {
        val code = if (root.has("code_")) root.int("code_") else -1
        if (code != 0) {
            throw WanxiaoError.business(
                root.str("message_").ifBlank { "一卡通接口失败（code_ $code）" },
                code.toString(),
            )
        }
        val raw = root.get("body")
        val inner = when (raw) {
            is JsonValue.Obj -> raw
            is JsonValue.Str -> {
                val parsed = JsonValueLite.parseOrNull(raw.value)
                parsed as? JsonValue.Obj ?: throw WanxiaoError.protocol("一卡通 body 不是 JSON：${raw.value.take(80)}")
            }
            null, is JsonValue.Null -> throw WanxiaoError.protocol("一卡通未返回数据")
            else -> throw WanxiaoError.protocol("一卡通 body 不是对象")
        }
        return inner
    }

    private fun resultCode(obj: JsonValue.Obj): Int =
        obj.str("_result").trim().toIntOrNull() ?: 0

    fun parseBalance(responseText: String): CardInfo {
        val root = WanxiaoProtocol.parseObjectOrThrow(responseText, "一卡通")
        val obj = body(root)
        val code = resultCode(obj)
        if (code != 1 && code != 0) {
            throw WanxiaoError.business(obj.str("_message").ifBlank { "一卡通余额查询失败" })
        }
        val mainText = obj.str("mainFare").trim()
        val subsidyText = obj.str("subsidyFare").trim()
        return CardInfo(
            mainFareText = mainText,
            subsidyFareText = subsidyText,
            mainFare = WanxiaoProtocol.fareToYuan(mainText),
            subsidyFare = WanxiaoProtocol.fareToYuan(subsidyText),
            outId = obj.str("outid").trim().ifBlank { obj.str("outId").trim() },
            dpCode = obj.str("dpcode").trim().ifBlank { obj.str("dpCode").trim() },
            status = obj.str("status").trim(),
            holder = obj.str("name").trim().ifBlank { obj.str("XM").trim() }.ifBlank { obj.str("customerName").trim() },
            school = obj.str("school").trim().ifBlank { obj.str("customerName").trim() },
        )
    }

    fun parseTrades(responseText: String): List<Trade> {
        val root = WanxiaoProtocol.parseObjectOrThrow(responseText, "一卡通流水")
        val obj = body(root)
        if (resultCode(obj) != 1) {
            throw WanxiaoError.business(obj.str("_message").ifBlank { "一卡通流水查询失败" })
        }
        val out = ArrayList<Trade>()
        for (o in obj.objs("data")) {
            val opfare = o.str("opfare").trim()
            val income = opfare.startsWith("+") || o.int("flag") == 1
            val amount = opfare.replace("+", "").replace("-", "").replace(",", "").toDoubleOrNull() ?: 0.0
            out.add(
                Trade(
                    id = o.str("id").ifBlank { o.str("termName") + o.str("opdt") },
                    time = o.str("opdt").ifBlank { o.str("termName") },
                    name = o.str("termName").ifBlank { o.str("dscrp") },
                    amount = amount,
                    income = income,
                    channel = o.str("type").ifBlank { o.str("typeText") },
                    balanceAfter = o.str("bal"),
                    remark = o.str("remark").ifBlank { o.str("message") },
                )
            )
        }
        return out
    }

    fun parseAccount(balanceText: String, tradesText: String): Account {
        val card = parseBalance(balanceText)
        val trades = try {
            parseTrades(tradesText)
        } catch (e: WanxiaoError) {
            emptyList()
        }
        return Account(
            card = card,
            trades = trades,
            totalConsume = trades.filter { !it.income }.sumOf { it.amount },
        )
    }
}
