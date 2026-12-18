package com.ptu.campus.net

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

/**
 * 正方教务（莆田学院「教学管理信息服务平台」）响应解析：纯函数，不碰网络与 Android API。
 *
 * 实测字段（2026-12-17，智慧莆院 SSO → WebVPN → jwglxt）：
 *  - 课表 kbList: kcmc / xm / cdmc / xqmc / xqj(1..7) / jcs("3-4") / zcd("3-18周" 或 "2-7周,12-13周")
 *  - 课表 sjkList: 实践课 / 网络课，只有 qsjsz("16周" 或 "1-18周")，没有星期节次
 *  - 考试 items: kcmc / kssj("2026-11-11(19:00-21:00)") / cdmc / cdxqmc / zwh / ksmc / jsxx / xf / kch
 *  - 空教室 items: cdmc / cdlbmc / cdbh / zws / xqmc / lh
 */
object JwParser {

    // ---------------- 课表 ----------------

    data class JwCourseRow(
        val name: String,
        val teacher: String,
        val room: String,
        val campus: String,
        val weekday: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val weekStart: Int,
        val weekEnd: Int,
        val parity: String,
        val courseCode: String = "",
        val credit: String = "",
        val category: String = "",
    )

    /** 一条课表记录 → 课程行列表；周次不规则时按「单周 / 双周」规则拆成多段，无法用该规则表达的散周忽略并在 dropped 计数。 */
    data class ParseResult<T>(val rows: List<T>, val dropped: Int = 0)

    fun parseCourses(json: String): ParseResult<JwCourseRow> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return ParseResult(emptyList(), 0)
        val arr = root.optJSONArray("kbList") ?: return ParseResult(emptyList(), 0)
        val out = ArrayList<JwCourseRow>()
        var dropped = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.str("kcmc").trim()
            if (name.isEmpty()) continue
            val weekday = o.str("xqj").trim().toIntOrNull() ?: continue
            if (weekday !in 1..7) continue
            val (sp, ep) = parsePeriods(o.str("jcs"))
            val weeks = parseWeeks(o.str("zcd"))
            if (weeks.isEmpty()) { dropped++; continue }
            val teacher = o.str("xm").trim()
            val room = o.str("cdmc").trim()
            val campus = o.str("xqmc").trim()
            val code = o.str("kch").trim()
            val credit = o.str("xf").trim()
            val category = o.str("khfsmc").trim()
            val pieces = splitWeeks(weeks)
            if (pieces.isEmpty()) { dropped++; continue }
            pieces.forEach { (range, parity) ->
                out += JwCourseRow(
                    name = name, teacher = teacher, room = room, campus = campus,
                    weekday = weekday, startPeriod = sp, endPeriod = ep,
                    weekStart = range.first, weekEnd = range.last, parity = parity,
                    courseCode = code, credit = credit, category = category,
                )
            }
        }
        return ParseResult(out, dropped)
    }

    /** "3-4" / "3" / "3-4节" → (3,4)；越界夹到 1..10。 */
    fun parsePeriods(raw: String): Pair<Int, Int> {
        val nums = Regex("\\d+").findAll(raw).map { it.value.toIntOrNull() ?: 0 }.toList()
        val a = (nums.getOrNull(0) ?: 1).coerceIn(1, 10)
        val b = (nums.getOrNull(1) ?: a).coerceIn(1, 10)
        return if (a <= b) a to b else b to a
    }

    /**
     * "3-18周" → [3..18]；"2-7周,12-13周,16-17周" → 并集；"第1-16周(单)" → 单周；"9周" → [9]。
     * 也接受不带「周」的写法。
     */
    fun parseWeeks(raw: String): List<Int> {
        val set = sortedSetOf<Int>()
        val cleaned = raw.replace("（", "(").replace("）", ")")
        val parityOdd = cleaned.contains("单")
        val parityEven = cleaned.contains("双")
        val segs = cleaned.split(',', '，', '、')
        for (seg in segs) {
            val nums = Regex("\\d+").findAll(seg).map { it.value.toIntOrNull() ?: 0 }.toList()
            if (nums.isEmpty()) continue
            val a = nums[0]
            val b = nums.getOrNull(1) ?: a
            val lo = minOf(a, b).coerceIn(1, 30)
            val hi = maxOf(a, b).coerceIn(1, 30)
            for (w in lo..hi) {
                if (parityOdd && w % 2 == 0) continue
                if (parityEven && w % 2 == 1) continue
                set.add(w)
            }
        }
        return set.toList()
    }

    /**
     * 把任意周次集合拆成若干段「连续区间 + 奇偶」：
     *  - 全连续 → ALL
     *  - 连续区间内只有奇数位 → ODD（如 3,5,7,9 或 1..17 单周）
     *  - 只有偶数位 → EVEN
     *  - 不规则（如 2-7,12-13,16-17）→ 拆成多个 ALL 段；无法整段表达的散点丢弃
     */
    fun splitWeeks(weeks: List<Int>): List<Pair<IntRange, String>> {
        if (weeks.isEmpty()) return emptyList()
        val sorted = weeks.distinct().sorted()
        val out = ArrayList<Pair<IntRange, String>>()
        var i = 0
        while (i < sorted.size) {
            // 尝试「奇偶步长 2」的连续段
            var j = i
            while (j + 1 < sorted.size && sorted[j + 1] - sorted[j] == 2) j++
            if (j > i) {
                val parity = if (sorted[i] % 2 == 1) "ODD" else "EVEN"
                out += sorted[i]..sorted[j] to parity
                i = j + 1
                continue
            }
            // 连续步长 1
            j = i
            while (j + 1 < sorted.size && sorted[j + 1] - sorted[j] == 1) j++
            out += sorted[i]..sorted[j] to "ALL"
            i = j + 1
        }
        return out
    }

    /** 实践课 / 网络课（sjkList）：无星期节次，只能列出课程名、教师、周次供展示。 */
    data class JwPracticeRow(val name: String, val teacher: String, val weeks: String, val campus: String, val credit: String, val category: String)

    fun parsePractice(json: String): List<JwPracticeRow> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("sjkList") ?: return emptyList()
        val out = ArrayList<JwPracticeRow>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.str("kcmc").trim()
            if (name.isEmpty()) continue
            out += JwPracticeRow(
                name = name, teacher = o.str("jsxm").trim(), weeks = o.str("qsjsz").trim(),
                campus = o.str("xqmc").trim(), credit = o.str("xf").trim(), category = o.str("kclb").trim(),
            )
        }
        return out
    }

    // ---------------- 考试 ----------------

    data class JwExamRow(
        val name: String, val date: String, val start: String, val end: String,
        val room: String, val seat: String, val method: String, val teacher: String, val campus: String,
        val examName: String = "", val courseCode: String = "",
    )

    fun parseExams(json: String): List<JwExamRow> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("items") ?: return emptyList()
        val out = ArrayList<JwExamRow>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.str("kcmc").trim()
            if (name.isEmpty()) continue
            val kssj = o.str("kssj").trim() // 2026-11-11(19:00-21:00)
            val date = Regex("\\d{4}-\\d{1,2}-\\d{1,2}").find(kssj)?.value?.let { normalizeDate(it) } ?: ""
            val times = Regex("(\\d{1,2}:\\d{2})\\s*-\\s*(\\d{1,2}:\\d{2})").find(kssj)
            val start = times?.groupValues?.getOrNull(1)?.let { normalizeTime(it) } ?: "00:00"
            val end = times?.groupValues?.getOrNull(2)?.let { normalizeTime(it) } ?: start
            if (date.isEmpty()) continue
            out += JwExamRow(
                name = name, date = date, start = start, end = end,
                room = o.str("cdmc").trim(), seat = o.str("zwh").trim(),
                method = o.str("ksmc").trim().ifBlank { "考试" }, teacher = teacherNames(o.str("jsxx")),
                campus = o.str("cdxqmc").trim().ifBlank { o.str("xqmc").trim() },
                examName = o.str("ksmc").trim(), courseCode = o.str("kch").trim(),
            )
        }
        return out
    }

    /** jsxx = "PTU000371/李文芳;PTU202554/翁朝阳" → "李文芳,翁朝阳"。 */
    fun teacherNames(raw: String): String = raw.split(';', '；')
        .mapNotNull { seg -> seg.substringAfter('/', "").trim().ifEmpty { null } }
        .joinToString(",")

    // ---------------- 成绩 ----------------

    /**
     * 正方成绩查询 `/cjcx/cjcx_cxXsgrcj.html?doType=query&gnmkdm=N305005` 的 `items`。
     * 字段兼容：kcmc 课程名、kch 课程号、xf 学分、cj/bfzcj 成绩、jd 绩点、kcxzmc 课程性质、kcbj 课程标记、
     * xnmmc/xqmmc 学年学期、ksxz 考试性质。接口不返回成绩时 rows 为空，不抛异常。
     */
    fun parseGrades(json: String): ParseResult<JwGradeRow> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return ParseResult(emptyList(), 0)
        val arr = root.optJSONArray("items") ?: return ParseResult(emptyList(), 0)
        val out = ArrayList<JwGradeRow>()
        var dropped = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.str("kcmc").trim()
            if (name.isEmpty()) { dropped++; continue }
            val rawScore = o.str("bfzcj").trim().ifEmpty { o.str("cj").trim() }
            val score = when {
                rawScore.isEmpty() -> ""
                rawScore.endsWith(".0") && rawScore.toDoubleOrNull() != null -> rawScore.dropLast(2)
                else -> rawScore
            }
            val credit = o.str("xf").trim()
            val code = o.str("kch").trim()
            val term = o.str("xnmmc").trim().ifBlank { o.str("xnm").trim() }
            val xqm = o.str("xqmmc").trim().ifBlank { o.str("xqm").trim() }
            val id = code.ifBlank { name }.hashCode().toUInt().toString(16) + "-" + term + "-" + xqm
            out += JwGradeRow(
                id = id, name = name, code = code, credit = credit, score = score,
                gpa = o.str("jd").trim(), category = o.str("kcxzmc").trim(), nature = o.str("kcbj").trim(),
                term = listOf(term, xqm).filter { it.isNotBlank() }.joinToString(" "), examType = o.str("ksxz").trim(),
            )
        }
        return ParseResult(out, dropped)
    }

    // ---------------- 空教室 ----------------

    data class JwGradeRow(
        val id: String, val name: String, val code: String, val credit: String, val score: String,
        val gpa: String, val category: String, val nature: String, val term: String, val examType: String,
    )

    data class JwRoomRow(val name: String, val building: String, val category: String, val seats: Int, val campus: String, val code: String = "")

    fun parseRooms(json: String): List<JwRoomRow> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("items") ?: return emptyList()
        val out = ArrayList<JwRoomRow>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.str("cdmc").trim()
            if (name.isEmpty()) continue
            out += JwRoomRow(
                name = name, building = o.str("jxlmc").trim().ifBlank { o.str("lh").trim() },
                category = o.str("cdlbmc").trim(), seats = o.str("zws").trim().toIntOrNull() ?: 0,
                campus = o.str("xqmc").trim(), code = o.str("cdbh").trim(),
            )
        }
        return out
    }

    // ---------------- 工具 ----------------

    private fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k, "")

    fun normalizeDate(raw: String): String {
        val m = Regex("(\\d{4})\\D+(\\d{1,2})\\D+(\\d{1,2})").find(raw) ?: return ""
        return String.format(Locale.US, "%04d-%02d-%02d", m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
    }

    fun normalizeTime(raw: String): String {
        val m = Regex("(\\d{1,2}):(\\d{2})").find(raw) ?: return ""
        val h = m.groupValues[1].toInt(); val min = m.groupValues[2].toInt()
        if (h !in 0..23 || min !in 0..59) return ""
        return String.format(Locale.US, "%02d:%02d", h, min)
    }

    /** 周次位掩码（zcd 参数）：第 N 周 → bit (N-1)。1..30。 */
    fun weekMask(week: Int): Long = if (week in 1..30) (1L shl (week - 1)) else 0L

    /** 节次位掩码（jcd 参数）：第 N 节 → bit (N-1)。1..10。 */
    fun periodMask(periods: Collection<Int>): Long = periods.filter { it in 1..10 }.fold(0L) { acc, p -> acc or (1L shl (p - 1)) }

    /** 解析教务系统学年学期下拉：返回 (xnm, xqm, 名称) 列表，默认覆盖 2024-2027 两个学期。 */
    fun termOptions(nowMillis: Long = System.currentTimeMillis()): List<Triple<String, String, String>> {
        val cal = Calendar.getInstance()
        cal.timeInMillis = nowMillis
        val y = cal.get(Calendar.YEAR)
        val m = cal.get(Calendar.MONTH) + 1
        // 8 月及以后算新学年第一学期
        val startYear = if (m >= 8) y else y - 1
        val out = ArrayList<Triple<String, String, String>>()
        for (yy in startYear downTo startYear - 1) {
            out += Triple("$yy", "3", "$yy-${yy + 1} 学年 第1学期")
            out += Triple("$yy", "12", "$yy-${yy + 1} 学年 第2学期")
        }
        return out
    }

    /** 由周次位掩码反推第一周：bit0 → 1。 */
    fun firstWeekFromMask(mask: Long): Int {
        for (i in 0 until 30) if (mask and (1L shl i) != 0L) return i + 1
        return 1
    }

    /** 考试结束时间缺省时补 +2h（与 Jw 的 kssj 形如 19:00-21:00 对齐）。 */
    fun endPlusHours(start: String, hours: Int = 2): String {
        val m = Regex("(\\d{1,2}):(\\d{2})").find(start) ?: return start
        val total = (m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt() + hours * 60) % (24 * 60)
        return String.format(Locale.US, "%02d:%02d", total / 60, total % 60)
    }
}
