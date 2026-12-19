package com.ptu.campus.shared.parcels

/**
 * 轨迹聚合 / 去重 / 签收判定，逐条对应 Android ParcelTracker 的 mapStatus / isArrived /
 * stateLabel / merge / guessStation。
 *
 * 快递100 的 ischeck/state 对未签收件也常返回 1/3，因此不能单凭它判签收：
 *  - 最新轨迹含「签收/已签收/代签」且不含「待签收/未签收」，且不含驿站/快递柜/丰巢 → SIGNED
 *  - 最新轨迹含「退回」→ RETURN
 *  - 最新轨迹含驿站/快递柜/代收点/取件码/待取/已投递/已代收 → PICKUP
 *  - state 2/4 → PROBLEM，state 5 → DELIVERING
 *  - 其余 → TRANSIT
 */
object ParcelAggregator {

    /** 最新轨迹里出现这些词，说明已到站/可取件。 */
    private val ARRIVED_WORDS = listOf(
        "驿站", "代收点", "菜鸟", "丰巢", "快递柜", "已签收", "已投递", "取件码", "待取", "已代收", "门口", "前台",
    )

    private val STATION_REGEX =
        Regex("(?:到达|派送至|存放在|已存放至|送至|签收于)([\\u4e00-\\u9fa5A-Za-z0-9]{2,20}(?:驿站|代收点|快递柜|服务点|营业部|网点))")

    fun isArrived(context: String): Boolean = ARRIVED_WORDS.any { context.contains(it) }

    // isCheck 保留为参数：与 Android ParcelTracker.mapStatus 的签名一致，而判定刻意不依赖它
    // （快递100 对未签收件也常回 ischeck=1）。
    @Suppress("UNUSED_PARAMETER")
    fun mapStatus(state: Int, isCheck: Boolean, latest: String): String {
        val context = latest
        val signedWord = context.contains("已签收") ||
            context.contains("本人签收") ||
            context.contains("代签") ||
            (context.contains("签收") && !context.contains("待签收") && !context.contains("未签收"))
        if (signedWord && !context.contains("驿站") && !context.contains("快递柜") && !context.contains("丰巢")) {
            return "SIGNED"
        }
        if (context.contains("退回")) return "RETURN"
        if (isArrived(context)) return "PICKUP"
        if (signedWord) return "SIGNED"
        return when (state) {
            2, 4 -> "PROBLEM"
            5 -> "DELIVERING"
            else -> "TRANSIT"
        }
    }

    fun stateLabel(state: Int): String = when (state) {
        0 -> "运输中"
        1 -> "已揽收"
        2 -> "疑难"
        3 -> "已签收"
        4 -> "退签"
        5 -> "派件中"
        6 -> "退回"
        10 -> "待清关"
        11 -> "清关中"
        12 -> "已清关"
        13 -> "拒签"
        14 -> "派件异常"
        else -> if (state < 0) "未知" else "状态 $state"
    }

    /** 界面上的中文状态（比 status 代号更适合直接展示）。 */
    fun statusLabel(status: String): String = when (status) {
        "PICKUP" -> "已到达 · 待取件"
        "SIGNED" -> "已签收"
        "DELIVERING" -> "派件中"
        "TRANSIT" -> "运输中"
        "PROBLEM" -> "派送异常"
        "RETURN" -> "已退回"
        "NO_DATA" -> "暂无轨迹"
        else -> if (status.isEmpty()) "未知" else status
    }

    /** 从轨迹文本里猜驿站 / 快递柜名，猜不到返回空串。 */
    fun guessStation(contexts: List<String>): String {
        for (context in contexts) {
            val match = STATION_REGEX.find(context)
            if (match != null) return match.groupValues[1]
        }
        for (context in contexts) {
            if (context.contains("驿站") || context.contains("丰巢") || context.contains("快递柜")) {
                return context.take(24)
            }
        }
        return ""
    }

    /** 最新一条轨迹的摘要（最多 80 字）。 */
    fun summaryOf(result: KdTrackResult): String =
        result.events.firstOrNull()?.context.orEmpty().take(80)

    /**
     * 把一次查询结果并入已有列表：同单号（忽略大小写）更新，新单号插到最前面。
     * query 失败时原样返回，避免一次网络抖动把已缓存的轨迹清空。
     */
    fun merge(
        existing: List<TrackedParcel>,
        result: KdTrackResult,
        platformHint: String,
        nowText: String,
    ): List<TrackedParcel> {
        if (!result.ok) return existing
        val number = result.number.trim()
        if (number.isEmpty()) return existing
        val key = number.uppercase()
        val summary = summaryOf(result)
        val station = guessStation(result.events.map { it.context })
        val index = existing.indexOfFirst { it.number.uppercase() == key }

        if (index >= 0) {
            val old = existing[index]
            val updated = TrackedParcel(
                id = old.id,
                number = old.number,
                platform = if (old.platform.isEmpty()) platformHint else old.platform,
                carrierCode = result.comCode.ifEmpty { old.carrierCode },
                carrierName = result.comName.ifEmpty { old.carrierName },
                status = result.status,
                station = if (station.isEmpty()) old.station else station,
                summary = summary,
                updatedText = nowText,
                eventCount = result.events.size,
                events = result.events,
            )
            return existing.toMutableList().also { it[index] = updated }
        }

        val created = TrackedParcel(
            id = "trk-" + key,
            number = number,
            platform = platformHint,
            carrierCode = result.comCode,
            carrierName = result.comName.ifEmpty { Kd100Carriers.nameOf(result.comCode) },
            status = result.status,
            station = if (station.isEmpty()) "未知驿站 / 待确认" else station,
            summary = summary,
            updatedText = nowText,
            eventCount = result.events.size,
            events = result.events,
        )
        return listOf(created) + existing
    }

    /** 按单号去重（保留第一次出现的条目），顺序不变。 */
    fun dedupe(parcels: List<TrackedParcel>): List<TrackedParcel> {
        val seen = HashSet<String>()
        val out = ArrayList<TrackedParcel>(parcels.size)
        for (parcel in parcels) {
            val key = parcel.number.trim().uppercase()
            if (key.isEmpty() || !seen.add(key)) continue
            out.add(parcel)
        }
        return out
    }

    /** 单号基本校验：去掉空格后至少 8 位，且只含字母数字。 */
    fun isPlausibleNumber(number: String): Boolean {
        val trimmed = number.trim()
        if (trimmed.length < 8) return false
        return trimmed.all { it.isLetterOrDigit() }
    }
}
