package com.ptu.campus.util

import com.ptu.campus.data.Course
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 课表双来源导入解析器。
 * - JSON：数组或 {"courses":[...]}
 * - CSV/TSV：课程名, 周几, 开始节, 结束节, 周次, 地点, 教师
 * 支持的数据来自正方教务导出、学习通导出或手工整理，解析后统一成 Course。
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

    private fun parseWeeks(v: Any?): Triple<Int, Int, String> {
        val s = when (v) {
            null -> "1-20"
            is JSONArray -> {
                val list = (0 until v.length()).mapNotNull { v.optInt(it, -1).takeIf { x -> x > 0 } }
                if (list.isEmpty()) "1-20" else "${list.minOrNull()}-${list.maxOrNull()}"
            }
            else -> v.toString()
        }
        var parity = "ALL"
        var body = s
        if (s.contains("单")) parity = "ODD"
        if (s.contains("双")) parity = "EVEN"
        body = body.replace(Regex("[^0-9\\-~—,，]"), "").replace("—", "-").replace("~", "-")
        val nums = body.split(",", "，").flatMap { part ->
            part.split("-").mapNotNull { it.trim().toIntOrNull() }
        }
        return if (nums.size >= 2) Triple(nums.first(), nums.last(), parity)
        else if (nums.size == 1) Triple(nums[0], nums[0], parity)
        else Triple(1, 20, parity)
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
                val (ws, we, parity) = parseWeeks(o.opt("weeks") ?: o.opt("weekRange") ?: o.opt("zcd"))
                val parityRaw = o.optString("parity").ifEmpty { o.optString("weekType") }
                val finalParity = when {
                    parityRaw.equals("ODD", true) || parityRaw.contains("单") -> "ODD"
                    parityRaw.equals("EVEN", true) || parityRaw.contains("双") -> "EVEN"
                    else -> parity
                }
                courses.add(
                    Course(
                        id = "", name = name, teacher = o.optString("teacher").ifEmpty { o.optString("xm") },
                        room = o.optString("room").ifEmpty { o.optString("place").ifEmpty { o.optString("cdmc") } },
                        weekday = weekday, startPeriod = sp.coerceIn(1, 10), endPeriod = ep.coerceIn(1, 10),
                        weekStart = ws.coerceIn(1, 30), weekEnd = we.coerceIn(1, 30), parity = finalParity, source = source,
                        colorIndex = i % 10,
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
            val (ws, we, parity) = parseWeeks(cols[4])
            courses.add(
                Course(
                    id = "", name = cols[0].trim(), weekday = weekday, startPeriod = sp.coerceIn(1, 10),
                    endPeriod = ep.coerceIn(1, 10), weekStart = ws.coerceIn(1, 30), weekEnd = we.coerceIn(1, 30),
                    parity = parity, room = cols.getOrElse(5) { "" }.trim(), teacher = cols.getOrElse(6) { "" }.trim(),
                    source = source, colorIndex = idx % 10,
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
