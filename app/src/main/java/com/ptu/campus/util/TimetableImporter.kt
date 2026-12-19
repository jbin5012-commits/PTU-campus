package com.ptu.campus.util

import com.ptu.campus.data.Course
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 课表多来源导入解析器（正方教务 / 学习通 / 实验平台 / 手工整理）。
 * - JSON：数组或 {"courses":[...]}
 * - CSV/TSV：课程名, 周几, 开始节, 结束节, 周次, 地点, 教师
 * 实验课可额外提供 labCenter（实验室）、labProject（实验项目）、labGroup（分组/批次）；
 * CSV 对应第 8/9/10 列。周次可为 "1-15单" 范围，或 "3,5,7" / [3,5,7] 精确到周。
 * 支持的数据来自教务/学习通/实验平台导出或手工整理，解析后统一成 Course。
 */
object TimetableImporter {
    data class Result(val courses: List<Course>, val errors: List<String>)

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun parse(text: String, source: String): Result {
        val t = text.trim()
        if (t.isEmpty()) return Result(emptyList(), listOf("内容为空"))
        return if (t.startsWith("[") || t.startsWith("{")) parseJson(t, source) else parseCsv(t, source)
    }

    private fun parseWeekday(v: Any?): Int? {
        if (v == null) return null
        if (v is Number) return v.toInt().takeIf { it in 1..7 }
        val s = v.toString().trim()
        s.toIntOrNull()?.let { if (it in 1..7) return it }
        val idx = listOf("一", "二", "三", "四", "五", "六", "日", "天").indexOfFirst { s.contains("周$it") || s.contains("星期$it") }
        return if (idx >= 0) (idx % 7) + 1 else null
    }

    private data class WeekSpec(val start: Int, val end: Int, val parity: String, val exact: List<Int>)

    private fun parseWeeks(v: Any?): WeekSpec {
        if (v is JSONArray) {
            val list = (0 until v.length()).mapNotNull { v.optInt(it, -1).takeIf { x -> x > 0 && x <= 30 } }
                .distinct().sorted()
            return if (list.isEmpty()) WeekSpec(1, 20, "ALL", emptyList())
            else WeekSpec(list.first(), list.last(), "ALL", list)
        }
        val s = v?.toString() ?: "1-20"
        var parity = "ALL"
        var body = s
        if (s.contains("单")) parity = "ODD"
        if (s.contains("双")) parity = "EVEN"
        body = body.replace(Regex("[^0-9\\-~—,，;；]"), "").replace("—", "-").replace("~", "-").replace(";", ",").replace("；", ",")
        val tokens = body.split(",", "，").map { it.trim() }.filter { it.isNotEmpty() }
        val expanded = ArrayList<Int>()
        var allRanges = tokens.isNotEmpty()
        for (tok in tokens) {
            val bounds = tok.split("-").mapNotNull { it.trim().toIntOrNull() }
            when (bounds.size) {
                1 -> { if (bounds[0] in 1..30) expanded += bounds[0] else allRanges = false }
                2 -> {
                    val a = bounds[0].coerceIn(1, 30); val b = bounds[1].coerceIn(1, 30)
                    if (a <= b) expanded += a..b else allRanges = false
                }
                else -> allRanges = false
            }
        }
        if (expanded.isEmpty()) return WeekSpec(1, 20, parity, emptyList())
        val sorted = expanded.distinct().sorted()
        // 只有 "连续范围 + 单双周" 才用范围表示；零散周次（如 3,5,7）必须保留精确集合。
        return if (tokens.size == 1 && allRanges) WeekSpec(sorted.first(), sorted.last(), parity, emptyList())
        else WeekSpec(sorted.first(), sorted.last(), parity, sorted)
    }

    private fun parseJson(text: String, source: String): Result {
        val errors = ArrayList<String>()
        val courses = ArrayList<Course>()
        try {
            val arr = if (text.trim().startsWith("[")) JSONArray(text) else {
                val root = JSONObject(text)
                root.optJSONArray("courses") ?: root.optJSONArray("list") ?: JSONArray()
            }
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name").ifEmpty { o.optString("course").ifEmpty { o.optString("kcmc") } }
                if (name.isEmpty()) { errors.add("第 ${i + 1} 条缺少课程名"); continue }
                val weekday = parseWeekday(o.opt("weekday") ?: o.opt("day") ?: o.opt("xqj"))
                if (weekday == null) { errors.add("「$name」缺少开课星期"); continue }
                val sp = (o.opt("startPeriod") ?: o.opt("start") ?: o.opt("qs")).toString().toIntOrNull() ?: 1
                val ep = (o.opt("endPeriod") ?: o.opt("end") ?: o.opt("js")).toString().toIntOrNull() ?: (sp + 1)
                val weekSpec = parseWeeks(o.opt("weeks") ?: o.opt("weekRange") ?: o.opt("weekList") ?: o.opt("zcd"))
                val parityRaw = o.optString("parity").ifEmpty { o.optString("weekType") }
                val finalParity = when {
                    parityRaw.equals("ODD", true) || parityRaw.contains("单") -> "ODD"
                    parityRaw.equals("EVEN", true) || parityRaw.contains("双") -> "EVEN"
                    else -> weekSpec.parity
                }
                val exact = if (finalParity == "ALL") weekSpec.exact else weekSpec.exact.filter {
                    if (finalParity == "ODD") it % 2 == 1 else it % 2 == 0
                }
                courses.add(
                    Course(
                        id = "", name = name, teacher = o.optString("teacher").ifEmpty { o.optString("xm") },
                        room = o.optString("room").ifEmpty { o.optString("place").ifEmpty { o.optString("cdmc").ifEmpty { o.optString("labRoom") } } },
                        weekday = weekday, startPeriod = sp.coerceIn(1, 10), endPeriod = ep.coerceIn(1, 10),
                        weekStart = weekSpec.start.coerceIn(1, 30), weekEnd = weekSpec.end.coerceIn(1, 30),
                        parity = if (exact.isNotEmpty()) "ALL" else finalParity, source = source,
                        colorIndex = i % 10,
                        weeks = exact,
                        labCenter = o.optString("labCenter").ifEmpty { o.optString("platformName").ifEmpty { o.optString("center") } },
                        labProject = o.optString("labProject").ifEmpty { o.optString("experimentName").ifEmpty { o.optString("project") } },
                        labGroup = o.optString("labGroup").ifEmpty { o.optString("batch").ifEmpty { o.optString("group") } },
                    )
                )
            }
        } catch (e: Exception) {
            errors.add("JSON 解析失败：${e.message}")
        }
        return Result(courses, errors)
    }

    private fun parseCsv(text: String, source: String): Result {
        val errors = ArrayList<String>()
        val courses = ArrayList<Course>()
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        lines.forEachIndexed { idx, line ->
            val cols = if (line.contains("\t")) line.split("\t") else line.split(",")
            if (cols.size < 5) { errors.add("第 ${idx + 1} 行字段不足"); return@forEachIndexed }
            if (idx == 0 && (cols[0].contains("课程") || cols[0].contains("name", true))) return@forEachIndexed
            val weekday = parseWeekday(cols[1])
            if (weekday == null) { errors.add("第 ${idx + 1} 行星期无法识别"); return@forEachIndexed }
            val sp = cols[2].trim().toIntOrNull() ?: 1
            val ep = cols[3].trim().toIntOrNull() ?: (sp + 1)
            val weekSpec = parseWeeks(cols[4])
            courses.add(
                Course(
                    id = "", name = cols[0].trim(), weekday = weekday, startPeriod = sp.coerceIn(1, 10),
                    endPeriod = ep.coerceIn(1, 10), weekStart = weekSpec.start.coerceIn(1, 30), weekEnd = weekSpec.end.coerceIn(1, 30),
                    parity = if (weekSpec.exact.isNotEmpty()) "ALL" else weekSpec.parity,
                    room = cols.getOrElse(5) { "" }.trim(), teacher = cols.getOrElse(6) { "" }.trim(),
                    source = source, colorIndex = idx % 10, weeks = weekSpec.exact,
                    labCenter = cols.getOrElse(7) { "" }.trim(), labProject = cols.getOrElse(8) { "" }.trim(),
                    labGroup = cols.getOrElse(9) { "" }.trim(),
                )
            )
        }
        return Result(courses, errors)
    }

    /** 从给定的教务/学习通数据地址抓取（需要本人 Cookie 或公开导出地址）。 */
    fun fetch(url: String, cookie: String, source: String): Result {
        if (url.isBlank()) return Result(emptyList(), listOf("请填写数据地址"))
        return try {
            val req = Request.Builder().url(url.trim()).apply {
                if (cookie.isNotBlank()) header("Cookie", cookie.trim())
                header("User-Agent", "PTUCampus/1.0")
            }.build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return Result(emptyList(), listOf("HTTP ${resp.code}：拉取失败（${resp.message}）"))
                parse(body, source)
            }
        } catch (e: Exception) {
            Result(emptyList(), listOf("拉取失败：${e.javaClass.simpleName} ${e.message ?: ""}"))
        }
    }
}
