package com.ptu.campus.youxi

/**
 * 悠洗洗涤机状态码表。
 *
 * 后端本身提供 `/auth/tools/dictionary {"group":"WASHER_STATE"}`，
 * 这里内置抓包得到的同一份码表作为**离线和字典加载失败时的回退**：
 * 设备列表和状态字典是两个独立请求，字典挂了不能连带让状态一栏变成乱码。
 *
 * 同时负责把码值归类成 [YouxiDeviceStatus]，让界面不必理解具体报警码。
 */
object YouxiStateDict {
    /** 抓包确认的 WASHER_STATE 全量码表（paramValue → paramName）。 */
    private val DEFAULT_CODES: List<Pair<Int, String>> = listOf(
        0 to "可用",
        1 to "不可用",
        10 to "清洁中",
        11 to "工作中",
        12 to "占用中",
        13 to "待启动",
        14 to "待支付",
        15 to "占用中",
        20 to "设备异常",
        21 to "进水超时",
        22 to "排水超时",
        23 to "脱水不平衡",
        24 to "门开关报警",
        25 to "水位传感器异常",
        26 to "预约开门",
        27 to "电机故障报警",
        28 to "童锁开门",
        29 to "存储器故障",
        30 to "离线警报",
        31 to "高温警报",
        32 to "温度传感器警报",
        33 to "手动修正提示",
        34 to "溢水报警",
        35 to "维修中",
    )

    val defaults: Map<Int, String> = linkedMapOf<Int, String>().apply {
        DEFAULT_CODES.forEach { (code, name) -> put(code, name) }
    }

    /** 明确属于「正常运行中」的码，未列出的码一律按故障/未知处理，不对用户承诺可用。 */
    private val IN_USE = setOf(11, 12, 13, 15, 26)

    private val CLEANING = setOf(10, 35)

    /** 20–29、31–34 是各类报警；30 离线；其余落在区间外的未知码不猜。 */
    private fun isAlarm(code: Int): Boolean =
        code in 20..29 || code in 31..34

    /**
     * 解析状态码；无法解析时返回 null（调用方据此显示原始 `workStateName` 或「未知状态」）。
     */
    fun parseCode(raw: String): Int? = raw.trim().toIntOrNull()

    /** 码 → 文案：优先用服务端字典，缺失时回退内置码表。 */
    fun label(code: Int, dict: Map<Int, String> = emptyMap()): String =
        dict[code] ?: defaults[code] ?: "未知状态（$code）"

    /** 码 → 语义分类。 */
    fun status(code: Int, dict: Map<Int, String> = emptyMap()): YouxiDeviceStatus = when {
        code == 0 -> YouxiDeviceStatus.AVAILABLE
        code == 1 -> YouxiDeviceStatus.DISABLED
        code == 14 -> YouxiDeviceStatus.PENDING_PAY
        code in IN_USE -> YouxiDeviceStatus.IN_USE
        code in CLEANING -> YouxiDeviceStatus.CLEANING
        code == 30 -> YouxiDeviceStatus.FAULT
        isAlarm(code) -> YouxiDeviceStatus.FAULT
        // 未知码但服务端字典明确写了「可用」时按可用处理，否则不下结论。
        dict[code] == "可用" -> YouxiDeviceStatus.AVAILABLE
        else -> YouxiDeviceStatus.UNKNOWN
    }

    /**
     * 状态的一句话解释；不需要额外说明的码返回空串，避免界面上堆无信息量的文案。
     *
     * 只依赖码位：服务端字典给的是**标签**，解释文本属于本地产品文案，
     * 因此这里刻意不接受 dict 参数（否则参数永远是死参）。
     */
    fun detail(code: Int): String = when (code) {
        14 -> "已下单未支付，超时后设备会自动释放"
        21, 22, 23, 25, 27, 29, 31, 32, 34 -> "设备报警，请联系运维或换一台"
        20 -> "设备异常，暂不可用"
        24, 28 -> "门未关好或被童锁锁定"
        30 -> "设备已离线，数据可能不是最新的"
        26 -> "设备处于预约开门状态"
        35 -> "设备正在维修，暂不可用"
        33 -> "设备提示手动修正，状态可能短暂不准"
        else -> ""
    }

    /**
     * 把服务端字典响应解析成 码 → 文案。
     *
     * 响应形如 `[{"groupName":"WASHER_STATE","paramName":"可用","paramValue":"0"}, …]`；
     * 非法项直接跳过，不让一条脏数据毁掉整张表。
     */
    fun parseDictionary(rows: List<Pair<String, String>>): Map<Int, String> {
        val out = LinkedHashMap<Int, String>()
        rows.forEach { (name, value) ->
            val code = value.trim().toIntOrNull() ?: return@forEach
            val cleaned = name.trim()
            if (cleaned.isEmpty()) return@forEach
            out.putIfAbsent(code, cleaned)
        }
        // 调用方已经把 group 过滤在请求里；空结果等价于「服务端没有码表」，交给上层决定是否回退，
        // 这样界面能真实显示「码表不可用」，而不是静默变成内置表。
        return out
    }
}
