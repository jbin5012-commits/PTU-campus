package com.ptu.campus.shared.library

/**
 * 学校无关的"剥壳"工具：JSON 包装层、HTML 标签、日期计算。
 *
 * 全部是纯字符串运算，没有平台 API，所以能在 JVM 单测里跑，
 * 也能在 iOS 侧通过 Generated `Shared` framework 直接调用。
 */
object LibraryParse {

    /** 页面上出现的高亮标记（汇文/超星会把命中的关键词包成 <span>/<em>）。 */
    private val HIGHLIGHT_TAG = Regex("<\\s*/?\\s*(span|em|strong|font|i|b|mark)[^>]*>",
        RegexOption.IGNORE_CASE)

    private val ANY_TAG = Regex("<[^>]*>")

    private val BLANK_RUN = Regex("[\\s\\u00A0\\u3000]+")

    /** 反向实体：先处理数值实体，再处理命名实体。 */
    fun unescapeHtml(text: String): String {
        if (text.indexOf('&') < 0) return text
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c != '&') {
                sb.append(c)
                i++
                continue
            }
            val end = text.indexOf(';', i + 1)
            if (end < 0 || end - i > 12) {
                sb.append(c)
                i++
                continue
            }
            val body = text.substring(i + 1, end)
            val decoded = decodeEntity(body)
            if (decoded == null) {
                sb.append(c)
                i++
            } else {
                sb.append(decoded)
                i = end + 1
            }
        }
        return sb.toString()
    }

    private fun decodeEntity(body: String): String? {
        if (body.isEmpty()) return null
        if (body[0] == '#') {
            val isHex = body.length > 1 && (body[1] == 'x' || body[1] == 'X')
            val digits = if (isHex) body.substring(2) else body.substring(1)
            val code = digits.toIntOrNull(if (isHex) 16 else 10) ?: return null
            if (code <= 0) return null
            // 超过 BMP 的码点按 UTF-16 代理对写出，Kotlin/Java/Swift 都能还原。
            if (code <= 0xFFFF) return code.toChar().toString()
            val adjusted = code - 0x10000
            val high = (0xD800 + (adjusted shr 10)).toChar()
            val low = (0xDC00 + (adjusted and 0x3FF)).toChar()
            return high.toString() + low.toString()
        }
        return when (body.lowercase()) {
            "nbsp" -> " "
            "ensp" -> " "
            "emsp" -> " "
            "thinsp" -> " "
            "lt" -> "<"
            "gt" -> ">"
            "amp" -> "&"
            "quot" -> "\""
            "apos" -> "'"
            "ldquo" -> "\u201C"
            "rdquo" -> "\u201D"
            "lsquo" -> "\u2018"
            "rsquo" -> "\u2019"
            "hellip" -> "\u2026"
            "mdash" -> "\u2014"
            "ndash" -> "\u2013"
            "middot" -> "\u00B7"
            "bull" -> "\u2022"
            "times" -> "\u00D7"
            "divide" -> "\u00F7"
            "copy" -> "\u00A9"
            "reg" -> "\u00AE"
            "yen" -> "\u00A5"
            "deg" -> "\u00B0"
            else -> null
        }
    }

    /** 把服务器可能返回的 "null"/"undefined"/"-" 视为空串。 */
    fun cleanText(value: String?): String {
        if (value == null) return ""
        val text = unescapeHtml(value).replace(ANY_TAG, " ")
        val collapsed = BLANK_RUN.replace(text, " ").trim()
        if (collapsed == "null" || collapsed == "NULL" || collapsed == "undefined" || collapsed == "-") {
            return ""
        }
        return collapsed
    }

    /** 去掉检索结果里的高亮标签，但保留其它文本（<br> 变成空格）。 */
    fun stripHighlight(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        val replaced = HIGHLIGHT_TAG.replace(value, "")
        return cleanText(replaced)
    }

    /**
     * 中文排版用：把"书名/作者/出版社"这类整段文本里的标签直接删掉，
     * 不做任何补空格（高亮 span 夹在中文词中间时补空格会变成"数据 结构"）。
     * 需要保留 <br> 分隔的场景才用 [cleanText]。
     */
    fun textOnly(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        val replaced = ANY_TAG.replace(value, "")
        val collapsed = BLANK_RUN.replace(replaced, " ").trim()
        if (collapsed == "null" || collapsed == "NULL" || collapsed == "undefined" || collapsed == "-") {
            return ""
        }
        return collapsed
    }

    /**
     * 把可能为 null/数字/字符串的 JSON 值转成展示文本。
     * - null → ""
     * - Double 且恰为整数 → 去掉 ".0"（服务器很多 id 是数字类型）
     */
    fun scalarText(value: Any?): String {
        when (value) {
            null -> return ""
            is String -> return value
            is Boolean -> return if (value) "true" else "false"
            is Double -> {
                if (value == value.toLong().toDouble()) return value.toLong().toString()
                return value.toString()
            }
            is Number -> return value.toString()
            is List<*> -> return value.mapNotNull { scalarText(it).takeIf { t -> t.isNotEmpty() } }
                .joinToString(",")
            is Map<*, *> -> return ""
            else -> return value.toString()
        }
    }

    /**
     * 转成"安全的文本字段"：先标量化成字符串，再过 [cleanText]。
     */
    fun textField(value: Any?): String = cleanText(scalarText(value))

    /** 数字字段 → Int；解析失败为 0。 */
    fun intField(value: Any?): Int {
        when (value) {
            null -> return 0
            is Double -> return value.toInt()
            is Number -> return value.toInt()
        }
        val text = scalarText(value).trim()
        if (text.isEmpty()) return 0
        return text.toDoubleOrNull()?.toInt() ?: 0
    }

    /** 数字字段 → Double；解析失败为 0。 */
    fun doubleField(value: Any?): Double {
        when (value) {
            null -> return 0.0
            is Double -> return value
            is Number -> return value.toDouble()
        }
        val text = scalarText(value).trim().replace("¥", "").replace("￥", "")
        if (text.isEmpty()) return 0.0
        return text.toDoubleOrNull() ?: 0.0
    }

    /** 一位小数的金额串：3.0 → "3.00"。 */
    fun moneyText(value: Double): String {
        // 先四舍五入到"分"的整数，再拆整数位与两位小数。
        // 注意 kotlin.math.round 是"银行家舍入"(rint)：1234.5 会变 1234，
        // 金额场景必须用 floor(x + 0.5) 做普通的四舍五入。
        val totalCents = kotlin.math.floor(value * 100.0 + 0.5).toLong()
        val negative = totalCents < 0
        val absCents = if (negative) -totalCents else totalCents
        val whole = absCents / 100
        val frac = absCents % 100
        val sign = if (negative) "-" else ""
        return sign + whole.toString() + "." + (if (frac < 10) "0" + frac.toString() else frac.toString())
    }

    // MARK: - JSON 顶层取值

    @Suppress("UNCHECKED_CAST")
    fun asMap(value: Any?): Map<String, Any?>? {
        if (value is Map<*, *>) return value as Map<String, Any?>
        return null
    }

    fun asList(value: Any?): List<Any?>? {
        if (value is List<*>) return value
        return null
    }

    /** 取对象的 `data` 字段。 */
    fun dataOf(root: Any?): Any? {
        val map = asMap(root) ?: return null
        return map["data"]
    }

    /** 成功标志：success == true。 */
    fun isSuccess(root: Any?): Boolean {
        val map = asMap(root) ?: return false
        val flag = map["success"]
        if (flag is Boolean) return flag
        if (flag is String) return flag == "true"
        return false
    }

    /**
     * 错误码：接口同时存在 errCode 与 errorCode，401 是"未登录/会话过期"，
     * 其余非 0 且非 200 视为业务错误。
     */
    fun errCode(root: Any?): Int {
        val map = asMap(root) ?: return 0
        val a = intField(map["errCode"])
        if (a != 0) return a
        return intField(map["errorCode"])
    }

    /** 服务器 message；常为 null，此时返回空串。 */
    fun message(root: Any?): String {
        val map = asMap(root) ?: return ""
        val text = textField(map["message"])
        if (text.isNotEmpty()) return text
        return textField(map["msg"])
    }

    /**
     * data 里 `["xxx"]` 形式的错误提示：汇文在参数校验失败时会返回
     * `{"success":false,"data":["页码不能为空"]}`。
     */
    fun dataMessages(root: Any?): String {
        val list = asList(dataOf(root)) ?: return ""
        val parts = ArrayList<String>()
        for (item in list) {
            val text = textField(item)
            if (text.isNotEmpty()) parts.add(text)
        }
        return parts.joinToString("；")
    }

    /**
     * 页面/接口里的列表：常见包装是 `data.searchResult`、`data.result`、
     * `data.loanList`、`data.list`，或者 data 本身就是数组。
     */
    fun listOf(root: Any?): List<Any?> {
        val data = dataOf(root) ?: return emptyList()
        asList(data)?.let { return it }
        val map = asMap(data) ?: return emptyList()
        for (key in LIST_KEYS) {
            val value = asList(map[key])
            if (value != null) return value
        }
        return emptyList()
    }

    private val LIST_KEYS = listOf(
        "searchResult", "result", "loanList", "list", "records", "rows", "items",
    )

    /**
     * 总数：`data.numFound` / `data.totalNum` / `data.total`，缺失时退回 `count`。
     */
    fun totalOf(root: Any?, fallback: Int): Int {
        val data = dataOf(root)
        val map = asMap(data)
        if (map != null) {
            for (key in TOTAL_KEYS) {
                if (map.containsKey(key)) {
                    val n = intField(map[key])
                    if (n > 0) return n
                }
            }
        }
        return fallback
    }

    private val TOTAL_KEYS = listOf("numFound", "totalNum", "total", "totalCount", "count")

    // MARK: - 日期

    /**
     * 把 "2026-12-01" / "2026/12/1" / "2026-12-01 00:00:00" 归一成 "2026-12-01"。
     * 无法识别时原样返回（展示用处）。
     */
    fun normalizeDate(value: String?): String {
        val text = cleanText(value)
        if (text.isEmpty()) return ""
        val match = DATE_RE.find(text) ?: return text
        val year = match.groupValues[1]
        val month = match.groupValues[2].padStart(2, '0')
        val day = match.groupValues[3].padStart(2, '0')
        return year + "-" + month + "-" + day
    }

    private val DATE_RE = Regex("(\\d{4})[-/.年](\\d{1,2})[-/.月](\\d{1,2})")

    /**
     * 两个 "yyyy-MM-dd" 之间相差的天数（`to - from`）。
     * 任一解析失败返回 null。用公历儒略日算法，不依赖平台日期库。
     */
    fun daysBetween(from: String, to: String): Int? {
        val a = parseYmd(from) ?: return null
        val b = parseYmd(to) ?: return null
        return dayNumber(b) - dayNumber(a)
    }

    /** "yyyy-MM-dd" → (y, m, d)。 */
    fun parseYmd(text: String): Triple<Int, Int, Int>? {
        val norm = normalizeDate(text)
        val match = DATE_RE.find(norm) ?: return null
        val y = match.groupValues[1].toIntOrNull() ?: return null
        val m = match.groupValues[2].toIntOrNull() ?: return null
        val d = match.groupValues[3].toIntOrNull() ?: return null
        if (m !in 1..12 || d !in 1..31) return null
        return Triple(y, m, d)
    }

    /** 公历日序号（1970-01-01 = 0），用公历儒略日公式（Fliegel–Van Flandern 变体）。 */
    private fun dayNumber(date: Triple<Int, Int, Int>): Int {
        // 先按月份调整年度，再代入公式；顺序写反会让 1、2 月错一整年。
        val year = date.first
        val month = date.second
        val day = date.third
        val a = (14 - month) / 12
        val y = year + 4800 - a
        val m = month + 12 * a - 3
        val jdn = day + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045
        return jdn - 2440588
    }

    /**
     * 借阅提醒：服务器只给应还日期,这里算出"还剩 N 天 / 已超期 N 天"，
     * 与汇文前端 `moment(normReturnDate).diff(today, "day")` 的口径保持一致
     * （剩余天数 <= 3 天提示、<0 视为超期）。
     */
    fun dueText(dueDate: String, today: String): String {
        val due = normalizeDate(dueDate)
        if (due.isEmpty()) return ""
        val remain = daysBetween(today, due) ?: return "应还 " + due
        if (remain > 3) return "还剩 " + remain + " 天"
        if (remain > 0) return "仅剩 " + remain + " 天"
        if (remain == 0) return "今天到期"
        return "已超期 " + (-remain) + " 天"
    }

    /** 剩余天数：>0 未到期，0 今天到期，<0 超期；日期无效 null。 */
    fun daysRemaining(dueDate: String, today: String): Int? {
        val due = normalizeDate(dueDate)
        if (due.isEmpty()) return null
        return daysBetween(today, due)
    }
}
