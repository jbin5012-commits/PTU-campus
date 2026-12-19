package com.ptu.campus.util

import com.ptu.campus.data.Assignment
import com.ptu.campus.data.Exam
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 外部平台待办导入（智慧树 / 其他导出内容）。
 *
 * 智慧树没有公开稳定的作业/考试接口，本应用不做伪造登录或逆向私有协议；
 * 这里只解析用户从网页/客户端复制或导出的 JSON / CSV，导入后参与统一待办排序。
 *
 * JSON：
 *   数组（默认按作业解析，带 kind/type=exam 的按考试解析）
 *   或 {"source":"智慧树","assignments":[...],"exams":[...]}
 * 作业字段：subject/course、title/name、dueAt（毫秒）或 due/deadline（yyyy-MM-dd HH:mm）
 * 考试字段：name、date（yyyy-MM-dd）、start（HH:mm）、end、room、seat、method、teacher、campus
 * CSV 作业：课程,标题,截止时间[,已提交]
 */
object ExternalTodoImporter {
    data class Result(
        val source: String,
        val assignments: List<Assignment> = emptyList(),
        val exams: List<Exam> = emptyList(),
        val errors: List<String> = emptyList(),
    ) {
        val total: Int get() = assignments.size + exams.size
    }

    private val DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val DATE_ONLY = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    fun parse(text: String, source: String): Result {
        val label = source.trim().ifBlank { TodoAggregator.SOURCE_ZHS }
        val t = text.trim()
        if (t.isEmpty()) return Result(label, errors = listOf("内容为空"))
        return runCatching {
            if (t.startsWith("[") || t.startsWith("{")) parseJson(t, label) else parseCsv(t, label)
        }.getOrElse { Result(label, errors = listOf("解析失败：${it.message ?: it.javaClass.simpleName}")) }
    }

    private fun parseJson(text: String, source: String): Result {
        val errors = ArrayList<String>()
        val assignments = ArrayList<Assignment>()
        val exams = ArrayList<Exam>()
        val arr: JSONArray = if (text.startsWith("[")) JSONArray(text) else {
            val root = JSONObject(text)
            // 显式给出来源时以用户选择为准，否则采用文件里的 source
            val bodyAssignments = root.optJSONArray("assignments") ?: root.optJSONArray("works")
            val bodyExams = root.optJSONArray("exams")
            if (bodyAssignments != null || bodyExams != null) {
                bodyAssignments?.let { a -> assignments += parseAssignments(a, source, errors) }
                bodyExams?.let { a -> exams += parseExams(a, source, errors) }
                return Result(
                    source, assignments.distinctBy { it.subject + it.title + it.dueAt },
                    exams.distinctBy { it.name + it.date + it.start }, errors.take(20),
                )
            }
            root.optJSONArray("list") ?: root.optJSONArray("items") ?: JSONArray()
        }
        val assignmentArr = JSONArray()
        val examArr = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val kind = (o.optString("kind").ifEmpty { o.optString("type") }).lowercase()
            if (kind == "exam" || kind == "考试" || o.has("date") && o.has("start")) examArr.put(o) else assignmentArr.put(o)
        }
        assignments += parseAssignments(assignmentArr, source, errors)
        exams += parseExams(examArr, source, errors)
        return Result(
            source, assignments.distinctBy { it.subject + it.title + it.dueAt },
            exams.distinctBy { it.name + it.date + it.start }, errors.take(20),
        )
    }

    private fun parseAssignments(arr: JSONArray, source: String, errors: MutableList<String>): List<Assignment> {
        val out = ArrayList<Assignment>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val subject = o.optString("subject").ifEmpty { o.optString("course").ifEmpty { o.optString("courseName") } }
                .ifBlank { "未分课程" }
            val title = o.optString("title").ifEmpty { o.optString("name").ifEmpty { o.optString("taskName") } }
            if (title.isBlank()) { errors += "第 ${i + 1} 条作业缺少标题"; continue }
            val due = parseDue(o.opt("dueAt") ?: o.opt("due") ?: o.opt("deadline") ?: o.opt("endTime"))
            if (due <= 0L) { errors += "「$title」缺少可识别的截止时间"; continue }
            out += Assignment(
                id = "", subject = subject, title = title, dueAt = due, source = source,
                submitted = o.optBoolean("submitted", false),
            )
        }
        return out
    }

    private fun parseExams(arr: JSONArray, source: String, errors: MutableList<String>): List<Exam> {
        val out = ArrayList<Exam>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name").ifEmpty { o.optString("title").ifEmpty { o.optString("examName") } }
            if (name.isBlank()) { errors += "第 ${i + 1} 条考试缺少名称"; continue }
            val date = normalizeDate(o.optString("date").ifEmpty { o.optString("examDate") })
            val start = normalizeTime(o.optString("start").ifEmpty { o.optString("startTime") })
            if (date.isBlank() || start.isBlank()) { errors += "「$name」缺少考试日期或开始时间"; continue }
            out += Exam(
                id = "", name = name, date = date, start = start,
                end = normalizeTime(o.optString("end").ifEmpty { o.optString("endTime") }).ifBlank { start },
                room = o.optString("room").ifEmpty { o.optString("place") },
                seat = o.optString("seat").ifEmpty { o.optString("seatNo") },
                method = o.optString("method").ifBlank { "待定" },
                teacher = o.optString("teacher"),
                campus = o.optString("campus").ifBlank { "紫霄校区" },
                source = source,
            )
        }
        return out
    }

    private fun parseCsv(text: String, source: String): Result {
        val errors = ArrayList<String>()
        val out = ArrayList<Assignment>()
        text.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEachIndexed { idx, line ->
            val cols = if (line.contains("\t")) line.split("\t") else line.split(",")
            if (idx == 0 && (cols[0].contains("课程") || cols[0].contains("subject", true) || cols[1].contains("标题"))) return@forEachIndexed
            if (cols.size < 3) { errors += "第 ${idx + 1} 行字段不足（课程,标题,截止时间）"; return@forEachIndexed }
            val title = cols[1].trim()
            if (title.isBlank()) { errors += "第 ${idx + 1} 行缺少标题"; return@forEachIndexed }
            val due = parseDue(cols[2].trim())
            if (due <= 0L) { errors += "「$title」截止时间无法识别"; return@forEachIndexed }
            val submitted = cols.getOrNull(3)?.trim()?.let {
                val v = it.lowercase()
                v == "1" || v == "是" || v == "已交" || v == "已提交" || v == "完成" || v == "yes" || v == "true"
            } ?: false
            out += Assignment(
                id = "", subject = cols[0].trim().ifBlank { "未分课程" }, title = title, dueAt = due,
                source = source, submitted = submitted,
            )
        }
        return Result(source, out.distinctBy { it.subject + it.title + it.dueAt }, emptyList(), errors.take(20))
    }

    fun parseDue(v: Any?): Long {
        if (v == null) return 0L
        if (v is Number) {
            val n = v.toLong()
            return if (n > 100_000_000_000L) n else if (n > 1_000_000_000L) n * 1000L else 0L
        }
        val s = v.toString().trim()
        if (s.isEmpty()) return 0L
        s.toLongOrNull()?.let { return parseDue(it) }
        val normalized = s.replace('/', '-').replace('T', ' ').replace("：", ":").trim()
        // 只有日期的截止时间按当天 23:59 处理；单独判断，避免与日期时间格式混淆。
        val dateOnly = try {
            LocalDate.parse(normalized, DATE_ONLY)
        } catch (_: Exception) {
            null
        }
        if (dateOnly != null) {
            return dateOnly.atTime(23, 59).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
        val patterns = listOf(
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DATE_TIME,
        )
        for (fmt in patterns) {
            // 注意：不能在 runCatching 里 return —— 它会吞掉内联 lambda 的非局部返回。
            val parsed = try {
                LocalDateTime.parse(normalized, fmt)
            } catch (_: Exception) {
                null
            }
            if (parsed != null) return parsed.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
        // "12-20 18:00" 这类缺年份的写法按当前年份补全
        return try {
            val withYear = "${LocalDate.now().year}-$normalized"
            LocalDateTime.parse(withYear, DATE_TIME).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        } catch (_: Exception) {
            0L
        }
    }

    private fun normalizeDate(raw: String): String {
        val s = raw.trim().replace('/', '-')
        if (Regex("\\d{4}-\\d{1,2}-\\d{1,2}").matches(s)) {
            val p = s.split("-")
            return "%04d-%02d-%02d".format(p[0].toInt(), p[1].toInt(), p[2].toInt())
        }
        // 2026年12月20日
        val m = Regex("(\\d{4})年(\\d{1,2})月(\\d{1,2})日").find(s)
        if (m != null) return "%04d-%02d-%02d".format(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        return ""
    }

    private fun normalizeTime(raw: String): String {
        val s = raw.trim().replace("：", ":")
        val m = Regex("(\\d{1,2}):(\\d{1,2})").find(s) ?: return ""
        return "%02d:%02d".format(m.groupValues[1].toInt(), m.groupValues[2].toInt())
    }

    /** 供导入弹窗演示格式的示例（日期相对今天，避免示例一打开就已逾期）。 */
    fun sample(today: LocalDate = LocalDate.now()): String {
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        val firstDue = today.plusDays(1).atTime(23, 59).format(fmt)
        val secondDue = today.plusDays(3).atTime(18, 0).format(fmt)
        val examDate = today.plusDays(6).toString()
        return JSONObject().apply {
            put("source", "智慧树")
            put("assignments", JSONArray().apply {
                put(JSONObject().apply { put("subject", "数据科学"); put("title", "第3章作业"); put("due", firstDue) })
                put(JSONObject().apply { put("subject", "大学英语"); put("title", "单元测试"); put("due", secondDue) })
            })
            put("exams", JSONArray().apply {
                put(JSONObject().apply {
                    put("name", "数据科学期末考试"); put("date", examDate); put("start", "09:00"); put("end", "11:00")
                    put("room", "待定"); put("seat", ""); put("method", "闭卷")
                })
            })
        }.toString(2)
    }
}
