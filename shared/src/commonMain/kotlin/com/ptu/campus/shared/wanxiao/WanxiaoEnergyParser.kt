package com.ptu.campus.shared.wanxiao

/**
 * 智能水电（完美校园 → 用户水电 H5 SWAEEncryptServlet）响应体解析。
 *
 * 与 Android `app/src/main/java/com/ptu/campus/net/WanxiaoEnergyParser.kt` 逐条对应，
 * 差异只有一处：这里用 [JsonValue] 而不是 org.json，因此 `getusedetail` 里重复的 "status" 键
 * 天然保留（[JsonValue.Obj.get] 取最后一个），不需要 dedupeStatus 预处理。
 *
 * 所有函数都是纯函数：入参是「已经解密 + 已展开 body」的 JSON 文本，出参是数据类，
 * 单测可以直接喂 app/src/test/resources/wanxiao 里的真实样本（本测试目录内有一份拷贝）。
 */
object WanxiaoEnergyParser {

    data class BindRoom(
        val exists: Boolean,
        val roomVerify: String,
        val roomFullName: String,
        val accountNum: String,
        /** businesstype(0 电 / 1 水) → 累计用量（电 kWh / 水 吨）。 */
        val totalUse: Map<Int, Double>,
        val message: String = "",
    )

    data class MeterDay(val date: String, val use: Double)

    data class MeterMonth(val month: String, val use: Double)

    data class Meter(
        /** 0 电 / 1 水。 */
        val kind: Int,
        val name: String,
        val deviceName: String,
        val mac: String,
        val price: Double,
        val odd: Double,
        val sumBuy: Double,
        val sumSub: Double,
        val todayUse: Double,
        val totalUse: Double,
        val status: String,
        val week: List<MeterDay>,
        val months: List<MeterMonth>,
        val showPay: Boolean,
        val chargeSwitch: Boolean,
        val projectCode: String,
        val accode: String,
        val ecardAccCode: String,
        val moneyCeiling: Double,
    )

    data class Recharge(
        val time: String,
        val name: String,
        val kind: Int,
        val quantity: Double,
        val fare: Double,
        val orderId: String,
        val chargeType: Int,
    )

    data class RechargeMonth(
        val month: String,
        val totalFare: Double,
        val totalQuantity: Double,
        val items: List<Recharge>,
    )

    data class UseDay(
        val date: String,
        val use: Double,
        val firstCollect: String,
        val lastCollect: String,
    )

    data class UseMonth(
        val month: String,
        val kind: Int,
        val monthUse: Double,
        val days: List<UseDay>,
    )

    // ------------------------------------------------------------ 信封 & 错误

    /**
     * 响应信封 {"code_","result_","body","message_"}；result_ 为 false 时抛业务错误。
     * 注意线上 `result_` 有时是布尔、有时是字符串 "true"/"false"，所以这里按字符串比较。
     */
    fun checkEnvelope(text: String): JsonValue.Obj {
        val root = JsonValueLite.parseOrNull(text)
            ?: throw WanxiaoError.protocol("SWAE 响应不是 JSON：${text.take(80)}")
        val obj = root as? JsonValue.Obj ?: throw WanxiaoError.protocol("SWAE 响应不是对象")
        val failed = obj.has("result_") && !obj.bool("result_", default = true)
        if (failed) {
            throw WanxiaoError.business(
                obj.str("message_").ifBlank { obj.str("message").ifBlank { "服务端返回失败" } },
                obj.str("code_"),
            )
        }
        return obj
    }

    /** 把信封展开成 body 对象；body 是字符串时再解析一次。业务 `result != "0"` 抛错。 */
    fun unwrapBody(envelope: JsonValue.Obj): JsonValue.Obj = innerBody(envelope, checkResult = true)

    /** 只做拆包不做 result 判定（bind 房间的 existflag 分支要自己读 message）。 */
    fun innerBody(envelope: JsonValue.Obj, checkResult: Boolean): JsonValue.Obj {
        val bodyText = envelope.str("body")
        val inner: JsonValue.Obj = if (bodyText.isNotBlank()) {
            val parsed = JsonValueLite.parseOrNull(bodyText)
            when (parsed) {
                is JsonValue.Obj -> parsed
                is JsonValue.Str -> JsonValueLite.parseOrNull(parsed.value) as? JsonValue.Obj
                    ?: throw WanxiaoError.protocol("SWAE body 不是对象")
                null -> throw WanxiaoError.protocol("SWAE body 不是 JSON：${bodyText.take(80)}")
                else -> throw WanxiaoError.protocol("SWAE body 不是对象")
            }
        } else {
            envelope
        }
        // body 里的 result 既可能是字符串也可能是数字；只在「有该键且取值为非 0」时才判失败。
        // 成功时 message 是「操作成功」这类提示，不能当错误。
        val r = if (inner.has("result")) inner.str("result").trim() else inner.str("_result").trim()
        if (checkResult && r.isNotBlank() && r.trim() != "0") {
            val msg = inner.str("message").trim()
            throw WanxiaoError.business(msg.ifBlank { "result=" + r })
        }
        return inner
    }

    /**
     * 便捷方法：HTTP 响应文本 → body 对象。
     *
     * 线上 SWAEEncryptServlet 返回 {randomStr,timestamp,jmData} 加密信封，必须先派生 key 解密；
     * 但服务端在 token 失效、参数错误时也会直接回明文 {code_,result_,body,message_}，
     * 所以这里按“有 jmData/encryptData 才解密”判断，避免把明文当密文报协议错误。
     */
    fun bodyOf(envelopeText: String): JsonValue.Obj {
        // 先按信封判定成功/失败：服务端在 token 失效、参数错误时直接回明文
        // {code_,result_,body,message_}，此时 body 为空，必须在这里就抛业务错误
        // （否则展开后拿到空 body，调用方会误以为「查询成功但没有数据」）。
        val obj = checkEnvelope(envelopeText)
        // 按「键是否存在」判断：宽松解析器里 str("jmData") 在缺键时会落到第一个字符串值上。
        val encrypted = obj.has("jmData") || obj.has("encryptData")
        val plain = if (encrypted) WanxiaoSwae.decryptEnvelope(envelopeText) else obj
        return unwrapBody(plain)
    }

    // ------------------------------------------------------------ 各接口

    fun parseBindRoom(body: JsonValue.Obj): BindRoom {
        val usage = LinkedHashMap<Int, Double>()
        for (item in body.objs("detaillist")) {
            val kindText = item.str("businesstype").trim()
            val kind = kindText.toIntOrNull() ?: continue
            usage[kind] = item.double("use")
        }
        return BindRoom(
            exists = body.str("existflag").trim() == "1",
            roomVerify = body.str("roomverify"),
            roomFullName = body.str("roomfullname"),
            accountNum = body.str("account_num"),
            totalUse = usage,
            message = body.str("message"),
        )
    }

    /** accode 前缀：511xx 电、512xx 水；字段 bussnesstype 仅作兜底。 */
    private fun kindOf(meter: JsonValue.Obj): Int {
        val accode = meter.str("accode").trim()
        if (accode.startsWith("511")) return 0
        if (accode.startsWith("512")) return 1
        return meter.str("bussnesstype").trim().toIntOrNull() ?: 0
    }

    fun parseIndex(body: JsonValue.Obj, bind: BindRoom? = null): List<Meter> {
        val out = ArrayList<Meter>()
        for (m in body.objs("modlist")) {
            val kind = kindOf(m)
            val week = ArrayList<MeterDay>()
            for (o in m.objs("weekuselist")) {
                val use = if (o.has("use")) o.double("use") else o.double("dayuse")
                val date = o.str("date").ifBlank { o.str("daydate") }
                week.add(MeterDay(date = date, use = use))
            }
            val months = ArrayList<MeterMonth>()
            for (o in m.objs("monthuselist")) {
                months.add(MeterMonth(month = o.str("yearmonth"), use = o.double("monthuse")))
            }
            val statuses = ArrayList<String>()
            for (o in m.objs("linestatus")) {
                val desc = o.str("desc").trim()
                if (desc.isNotEmpty()) statuses.add(desc)
            }
            for (o in m.objs("modstatus")) {
                val desc = o.str("desc").trim()
                if (desc.isNotEmpty()) statuses.add(desc)
            }
            out.add(
                Meter(
                    kind = kind,
                    name = if (kind == 0) "电" else "水",
                    deviceName = m.str("devicename"),
                    mac = m.str("mac").ifBlank { m.str("blunum") },
                    price = m.double("price"),
                    odd = m.double("odd"),
                    sumBuy = m.double("sumbuy"),
                    sumSub = m.double("sumsub"),
                    todayUse = m.double("todayuse"),
                    totalUse = bind?.totalUse?.get(kind) ?: 0.0,
                    status = statuses.joinToString(" · "),
                    week = week,
                    months = months,
                    showPay = m.str("isshowpay").trim() == "1" || m.bool("isshowpay"),
                    chargeSwitch = m.str("charge_switch").trim() == "1" || m.bool("charge_switch"),
                    projectCode = m.str("projectcode").trim(),
                    accode = m.str("accode").trim(),
                    ecardAccCode = m.str("ecardacccode").trim(),
                    moneyCeiling = m.double("moneyceiling"),
                )
            )
        }
        return out.sortedBy { it.kind }
    }

    fun parseRecharge(body: JsonValue.Obj): List<RechargeMonth> {
        val out = ArrayList<RechargeMonth>()
        for (group in body.objs("list")) {
            val items = ArrayList<Recharge>()
            for (o in group.objs("dayrechargelist")) {
                items.add(
                    Recharge(
                        time = o.str("daytime"),
                        name = o.str("name"),
                        kind = o.str("businesstype").trim().toIntOrNull() ?: 0,
                        quantity = o.double("sumbuy"),
                        fare = o.double("sumbuyfare"),
                        orderId = o.str("orderid"),
                        chargeType = o.str("chargetype").trim().toIntOrNull() ?: 0,
                    )
                )
            }
            out.add(
                RechargeMonth(
                    month = group.str("yearmonth"),
                    totalFare = group.double("monthsumbuyfare"),
                    totalQuantity = group.double("monthsumbuy"),
                    items = items,
                )
            )
        }
        return out
    }

    fun parseUseDetail(body: JsonValue.Obj, kind: Int): UseMonth {
        val days = ArrayList<UseDay>()
        for (o in body.objs("dayuselist")) {
            days.add(
                UseDay(
                    date = o.str("date").ifBlank { o.str("daydate") },
                    use = o.double("use"),
                    firstCollect = o.str("firstcolldate"),
                    lastCollect = o.str("lastcolldate"),
                )
            )
        }
        return UseMonth(
            month = body.str("yearmonth"),
            kind = kind,
            monthUse = body.double("monthuse"),
            days = days.sortedByDescending { it.date },
        )
    }
}
