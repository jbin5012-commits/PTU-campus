package com.ptu.campus.shared.jw

/**
 * 教务课表 → [com.ptu.campus.shared.TimetableImport] 认识的 JSON 文本。
 *
 * 为什么要有这一步（两端共用）：
 *  iOS 抓完课表后需要把课程写进本地课程表，而 iOS 的落地入口是 `AppStore.importTimetable`
 *  → KMP `TimetableImport.parse`。为了不把「周次/单双周/节次」的归一规则在 Swift 里
 *  再写一遍（写两遍必然与 Android 漂移），iOS 侧只做「拼 JSON」，解析仍走
 *  `TimetableImport`——于是 iOS 与 Android 落地课程时走的是同一份代码。
 *
 *  本对象是纯函数，没有任何平台依赖，可在 commonTest 直接断言。
 *  键名严格限定为 `TimetableImport.parseJson` 支持的：name / teacher / room /
 *  weekday / startPeriod / endPeriod / weeks / parity。
 */
object JwImportJson {

    /** 单条课程的 JSON 对象（键顺序固定，方便单测比较）。 */
    fun lessonObject(row: JwCourseRow): String {
        val weeks = weeksText(row.weekStart, row.weekEnd, row.parity)
        val sb = StringBuilder(192)
        sb.append('{')
        appendKey(sb, "name", row.name)
        sb.append(',')
        appendKey(sb, "teacher", row.teacher)
        sb.append(',')
        appendKey(sb, "room", row.room)
        sb.append(',')
        appendKey(sb, "weekday", row.weekday.toString())
        sb.append(',')
        appendKey(sb, "startPeriod", row.startPeriod.toString())
        sb.append(',')
        appendKey(sb, "endPeriod", row.endPeriod.toString())
        sb.append(',')
        appendKey(sb, "weeks", weeks)
        sb.append(',')
        appendKey(sb, "parity", normalizeParity(row.parity))
        sb.append('}')
        return sb.toString()
    }

    /** 整份导入文件：`{"courses":[ ... ]}`。 */
    fun coursesJson(rows: List<JwCourseRow>): String {
        val sb = StringBuilder(256 + rows.size * 160)
        sb.append("{\"courses\":[")
        for (index in rows.indices) {
            if (index > 0) sb.append(',')
            sb.append(lessonObject(rows[index]))
        }
        sb.append("]}")
        return sb.toString()
    }

    /**
     * 从课表快照生成导入文件：丢掉缺课程名 / 缺星期的行，
     * 并把 `dropped` 一起返回，方便界面提示「N 条已跳过」。
     */
    fun fromTimetable(timetable: JwTimetable): Pair<String, Int> {
        var dropped = timetable.dropped
        val usable = ArrayList<JwCourseRow>(timetable.courses.size)
        for (row in timetable.courses) {
            if (row.name.isBlank() || row.weekday < 1 || row.weekday > 7) {
                dropped++
                continue
            }
            usable.add(row)
        }
        return Pair(coursesJson(usable), dropped)
    }

    /** 周次文本：`1-16` / `1-16单` / `1-16双`；单周等宽时退化成 `3` / `3单`。 */
    fun weeksText(weekStart: Int, weekEnd: Int, parity: String): String {
        val body = if (weekStart == weekEnd) weekStart.toString() else "$weekStart-$weekEnd"
        return when (normalizeParity(parity)) {
            "ODD" -> body + "单"
            "EVEN" -> body + "双"
            else -> body
        }
    }

    /** 只允许 ALL / ODD / EVEN，其它一律当 ALL（与 Course 模型的约束一致）。 */
    fun normalizeParity(parity: String): String = when (parity) {
        "ODD", "EVEN" -> parity
        else -> "ALL"
    }

    // ---------------- 内部工具 ----------------

    private fun appendKey(sb: StringBuilder, key: String, value: String) {
        sb.append('"').append(key).append("\":")
        appendString(sb, value)
    }

    /** JSON 字符串转义：只处理必须转义的字符，其余原样输出（中文保持 UTF-8）。 */
    private fun appendString(sb: StringBuilder, value: String) {
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append("\\u")
                        var code = ch.code
                        val digits = CharArray(4)
                        var i = 3
                        while (i >= 0) {
                            digits[i] = HEX_DIGITS[code and 0xF]
                            code = code shr 4
                            i--
                        }
                        sb.append(digits)
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
    }

    private const val HEX_DIGITS = "0123456789abcdef"
}
