package com.ptu.campus.shared

/** One course decoded from the Android-compatible JSON / CSV timetable format. */
data class ImportedLesson(
    val name: String,
    val teacher: String,
    val room: String,
    val weekday: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val weekStart: Int,
    val weekEnd: Int,
    val parity: String,
    val weeksCsv: String,
    val labCenter: String,
    val labProject: String,
    val labGroup: String,
)

data class ImportBatch(
    val lessons: List<ImportedLesson>,
    val errors: List<String>,
)

/**
 * Shared importer for the formats accepted by v1.6.2's TimetableImporter.
 * It deliberately has no JVM/Android dependencies so the same parser runs in
 * Android unit tests and in the iOS framework.
 */
object TimetableImport {
    fun parse(text: String): ImportBatch {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ImportBatch(emptyList(), listOf("内容为空"))
        return if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            parseJson(trimmed)
        } else {
            parseCsv(trimmed)
        }
    }

    private data class WeekSpec(
        val start: Int,
        val end: Int,
        val parity: String,
        val exact: List<Int>,
    )

    private fun parseWeekday(value: Any?): Int? {
        if (value == null) return null
        if (value is Number) {
            val n = value.toDouble().toInt()
            return n.takeIf { it in 1..7 }
        }
        val s = textOf(value).trim()
        s.toIntOrNull()?.let { if (it in 1..7) return it }
        val days = listOf("一", "二", "三", "四", "五", "六", "日", "天")
        val idx = days.indexOfFirst { s.contains("周$it") || s.contains("星期$it") }
        return if (idx >= 0) (idx % 7) + 1 else null
    }

    private fun parseWeeks(value: Any?): WeekSpec {
        if (value is List<*>) {
            val list = value.mapNotNull { item ->
                val n = when (item) {
                    is Number -> item.toDouble().toInt()
                    is String -> item.trim().toIntOrNull()
                    else -> null
                }
                n?.takeIf { it in 1..30 }
            }.distinct().sorted()
            return if (list.isEmpty()) {
                WeekSpec(1, 20, "ALL", emptyList())
            } else {
                WeekSpec(list.first(), list.last(), "ALL", list)
            }
        }

        val raw = if (value == null) "1-20" else textOf(value)
        var parity = "ALL"
        if (raw.contains("单")) parity = "ODD"
        if (raw.contains("双")) parity = "EVEN"
        val body = raw
            .replace(Regex("[^0-9\\-~—,，;；]"), "")
            .replace("—", "-")
            .replace("~", "-")
            .replace(";", ",")
            .replace("；", ",")
        val tokens = body.split(",", "，").map { it.trim() }.filter { it.isNotEmpty() }
        val expanded = ArrayList<Int>()
        var allRanges = tokens.isNotEmpty()
        for (tok in tokens) {
            val bounds = tok.split("-").mapNotNull { it.trim().toIntOrNull() }
            when (bounds.size) {
                1 -> {
                    if (bounds[0] in 1..30) expanded += bounds[0] else allRanges = false
                }
                2 -> {
                    val a = bounds[0].coerceIn(1, 30)
                    val b = bounds[1].coerceIn(1, 30)
                    if (a <= b) {
                        for (w in a..b) expanded += w
                    } else {
                        allRanges = false
                    }
                }
                else -> allRanges = false
            }
        }
        if (expanded.isEmpty()) return WeekSpec(1, 20, parity, emptyList())
        val sorted = expanded.distinct().sorted()
        // Only a single contiguous range keeps the range + parity form. A sparse
        // list such as 3,5,7 must remain an exact set, matching v2.0 semantics.
        return if (tokens.size == 1 && allRanges) {
            WeekSpec(sorted.first(), sorted.last(), parity, emptyList())
        } else {
            WeekSpec(sorted.first(), sorted.last(), parity, sorted)
        }
    }

    private fun parseJson(text: String): ImportBatch {
        val errors = ArrayList<String>()
        val lessons = ArrayList<ImportedLesson>()
        try {
            val root = MiniJson.parse(text)
            val arr: List<*> = when (root) {
                is List<*> -> root
                is Map<*, *> -> (root["courses"] as? List<*>) ?: (root["list"] as? List<*>) ?: emptyList<Any?>()
                else -> emptyList<Any?>()
            }
            for (i in arr.indices) {
                val o = arr[i] as? Map<*, *> ?: continue
                val name = textOf(o["name"]).ifEmpty {
                    textOf(o["course"]).ifEmpty { textOf(o["kcmc"]) }
                }
                if (name.isEmpty()) {
                    errors.add("第 ${i + 1} 条缺少课程名")
                    continue
                }
                val weekday = parseWeekday(o["weekday"] ?: o["day"] ?: o["xqj"])
                if (weekday == null) {
                    errors.add("「$name」缺少开课星期")
                    continue
                }
                val startRaw = o["startPeriod"] ?: o["start"] ?: o["qs"]
                val sp = intOf(startRaw) ?: 1
                val endRaw = o["endPeriod"] ?: o["end"] ?: o["js"]
                val ep = intOf(endRaw) ?: (sp + 1)
                val weekSpec = parseWeeks(o["weeks"] ?: o["weekRange"] ?: o["weekList"] ?: o["zcd"])
                val parityRaw = textOf(o["parity"]).ifEmpty { textOf(o["weekType"]) }
                val finalParity = when {
                    parityRaw.equals("ODD", ignoreCase = true) || parityRaw.contains("单") -> "ODD"
                    parityRaw.equals("EVEN", ignoreCase = true) || parityRaw.contains("双") -> "EVEN"
                    else -> weekSpec.parity
                }
                val exact = if (finalParity == "ALL") {
                    weekSpec.exact
                } else {
                    weekSpec.exact.filter { if (finalParity == "ODD") it % 2 == 1 else it % 2 == 0 }
                }
                lessons.add(
                    ImportedLesson(
                        name = name,
                        teacher = textOf(o["teacher"]).ifEmpty { textOf(o["xm"]) },
                        room = textOf(o["room"]).ifEmpty {
                            textOf(o["place"]).ifEmpty {
                                textOf(o["cdmc"]).ifEmpty { textOf(o["labRoom"]) }
                            }
                        },
                        weekday = weekday,
                        startPeriod = sp.coerceIn(1, 10),
                        endPeriod = ep.coerceIn(1, 10),
                        weekStart = weekSpec.start.coerceIn(1, 30),
                        weekEnd = weekSpec.end.coerceIn(1, 30),
                        parity = if (exact.isNotEmpty()) "ALL" else finalParity,
                        weeksCsv = exact.joinToString(","),
                        labCenter = textOf(o["labCenter"]).ifEmpty {
                            textOf(o["platformName"]).ifEmpty { textOf(o["center"]) }
                        },
                        labProject = textOf(o["labProject"]).ifEmpty {
                            textOf(o["experimentName"]).ifEmpty { textOf(o["project"]) }
                        },
                        labGroup = textOf(o["labGroup"]).ifEmpty {
                            textOf(o["batch"]).ifEmpty { textOf(o["group"]) }
                        },
                    ),
                )
            }
        } catch (e: Exception) {
            errors.add("JSON 解析失败：${e.message}")
        }
        return ImportBatch(lessons, errors)
    }

    private fun parseCsv(text: String): ImportBatch {
        val errors = ArrayList<String>()
        val lessons = ArrayList<ImportedLesson>()
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        lines.forEachIndexed { idx, line ->
            val cols = if (line.contains("\t")) line.split("\t") else line.split(",")
            if (cols.size < 5) {
                errors.add("第 ${idx + 1} 行字段不足")
                return@forEachIndexed
            }
            if (idx == 0 && (cols[0].contains("课程") || cols[0].contains("name", ignoreCase = true))) {
                return@forEachIndexed
            }
            val weekday = parseWeekday(cols[1])
            if (weekday == null) {
                errors.add("第 ${idx + 1} 行星期无法识别")
                return@forEachIndexed
            }
            val sp = cols[2].trim().toIntOrNull() ?: 1
            val ep = cols[3].trim().toIntOrNull() ?: (sp + 1)
            val weekSpec = parseWeeks(cols[4])
            lessons.add(
                ImportedLesson(
                    name = cols[0].trim(),
                    teacher = cols.getOrElse(6) { "" }.trim(),
                    room = cols.getOrElse(5) { "" }.trim(),
                    weekday = weekday,
                    startPeriod = sp.coerceIn(1, 10),
                    endPeriod = ep.coerceIn(1, 10),
                    weekStart = weekSpec.start.coerceIn(1, 30),
                    weekEnd = weekSpec.end.coerceIn(1, 30),
                    parity = if (weekSpec.exact.isNotEmpty()) "ALL" else weekSpec.parity,
                    weeksCsv = weekSpec.exact.joinToString(","),
                    labCenter = cols.getOrElse(7) { "" }.trim(),
                    labProject = cols.getOrElse(8) { "" }.trim(),
                    labGroup = cols.getOrElse(9) { "" }.trim(),
                ),
            )
        }
        return ImportBatch(lessons, errors)
    }

    private fun intOf(value: Any?): Int? = when (value) {
        is Number -> value.toDouble().toInt()
        is String -> value.trim().toIntOrNull()
        else -> null
    }

    private fun textOf(value: Any?): String = when (value) {
        null -> ""
        is String -> value
        is Double -> if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
        else -> value.toString()
    }
}
