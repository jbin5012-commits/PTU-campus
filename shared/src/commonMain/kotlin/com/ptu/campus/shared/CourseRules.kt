package com.ptu.campus.shared

/**
 * Pure course-week rules shared by Android and the iOS client.
 *
 * The Android model stores [weeks] as List<Int>. For the Objective-C/Swift API
 * the exact weeks cross the boundary as a comma-separated, ascending list.
 */
object CourseRules {
    fun isActive(
        weekStart: Int,
        weekEnd: Int,
        parity: String,
        weeksCsv: String,
        week: Int,
    ): Boolean {
        val exact = parseWeeksCsv(weeksCsv)
        if (exact.isNotEmpty()) return week in exact
        if (week < weekStart || week > weekEnd) return false
        return when (parity) {
            "ODD" -> week % 2 == 1
            "EVEN" -> week % 2 == 0
            else -> true
        }
    }

    fun parityLabel(parity: String): String = when (parity) {
        "ODD" -> "单周"
        "EVEN" -> "双周"
        else -> "每周"
    }

    fun weeksLabel(
        weekStart: Int,
        weekEnd: Int,
        parity: String,
        weeksCsv: String,
    ): String {
        val exact = parseWeeksCsv(weeksCsv)
        if (exact.isEmpty()) {
            val tail = if (parity == "ODD" || parity == "EVEN") parityLabel(parity) else ""
            return "第${weekStart}-${weekEnd}周$tail"
        }
        if (exact.isEmpty()) return "周次待定"
        val parts = ArrayList<String>()
        var a = exact.first()
        var b = a
        for (w in exact.drop(1)) {
            if (w == b + 1) {
                b = w
                continue
            }
            parts += rangeLabel(a, b)
            a = w
            b = w
        }
        parts += rangeLabel(a, b)
        return "第${parts.joinToString("、")}周"
    }

    private fun rangeLabel(a: Int, b: Int): String = when {
        a == b -> "$a"
        b == a + 1 -> "$a、$b"
        else -> "$a-$b"
    }

    private fun parseWeeksCsv(csv: String): List<Int> =
        csv.split(',').mapNotNull { it.trim().toIntOrNull() }
            .filter { it > 0 }
            .distinct()
            .sorted()
}
