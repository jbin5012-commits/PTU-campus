package com.ptu.campus.util

import com.ptu.campus.data.Exam
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * 考试数据导入：支持 JSON 数组（或 {"exams":[...]}）与 CSV / TSV（首行表头）。
 *
 * JSON 字段别名：name/subject/kcmc/科目/课程名/考试科目, date/日期/ksrq,
 * start/开始/kssj/开始时间, end/结束/jssj/结束时间, room/考场/地点/cdmc, seat/座位/zwh,
 * method/考核方式/ksfs, teacher/教师/监考/js, campus/校区。
 * CSV 表头同上（中英文均可），分隔符支持逗号与制表符，字段可用双引号包裹。
 */
object ExamImporter {
    data class Result(val exams: List<Exam>, val errors: List<String>)

    private val dateOut = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val timeOut = DateTimeFormatter.ofPattern("HH:mm")

    private val aliases: Map<String, String> = mapOf(
        "name" to "name", "subject" to "name", "kcmc" to "name", "科目" to "name", "课程名" to "name", "考试科目" to "name", "课程" to "name",
        "date" to "date", "日期" to "date", "ksrq" to "date", "考试日期" to "date",
        "start" to "start", "开始" to "start", "kssj" to "start", "开始时间" to "start", "起始时间" to "start",
        "end" to "end", "结束" to "end", "jssj" to "end", "结束时间" to "end",
        "room" to "room", "考场" to "room", "地点" to "room", "cdmc" to "room", "教室" to "room", "考试地点" to "room",
        "seat" to "seat", "座位" to "seat", "zwh" to "seat", "座号" to "seat", "座位号" to "seat",
        "method" to "method", "考核方式" to "method", "ksfs" to "method", "形式" to "method", "考试形式" to "method",
        "teacher" to "teacher", "教师" to "teacher", "监考" to "teacher", "js" to "teacher", "监考教师" to "teacher",
        "campus" to "campus", "校区" to "campus",
    )

    fun parse(text: String, defaultCampus: String = "紫霄校区"): Result {
        val t = text.trim()
        if (t.isEmpty()) return Result(emptyList(), listOf("内容为空"))
        return if (t.startsWith("[") || t.startsWith("{")) parseJson(t, defaultCampus) else parseDelimited(t, defaultCampus)
    }

    private fun parseJson(text: String, defaultCampus: String): Result {
        val arr: JSONArray = try {
            if (text.startsWith("[")) JSONArray(text)
            else {
                val o = JSONObject(text)
                o.optJSONArray("exams") ?: JSONArray().put(o)
            }
        } catch (e: Exception) {
            return Result(emptyList(), listOf("JSON 解析失败：${e.message ?: e.javaClass.simpleName}"))
        }
        val out = ArrayList<Exam>()
        val errs = ArrayList<String>()
        val stamp = System.currentTimeMillis()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o == null) {
                errs.add("第 ${i + 1} 项不是对象")
                continue
            }
            val fields = HashMap<String, String>()
            o.keys().forEach { k -> canonical(k)?.let { fields[it] = o.optString(k).trim() } }
            val (exam, err) = build(fields, defaultCampus)
            if (exam != null) out.add(exam.copy(id = "im${stamp}_$i")) else errs.add("第 ${i + 1} 项：$err")
        }
        return Result(out, errs)
    }

    private fun parseDelimited(text: String, defaultCampus: String): Result {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size < 2) return Result(emptyList(), listOf("至少需要一行表头 + 一行数据"))
        val sep = if (lines[0].contains('\t')) '\t' else ','
        val headers = splitCsv(lines[0], sep).map { it.trim() }
        val mapped = headers.map { canonical(it) }
        if ("name" !in mapped || "date" !in mapped) {
            return Result(emptyList(), listOf("首行需要表头，至少包含「科目」与「日期」（如：科目,日期,开始,结束,考场,座位,考核方式,教师,校区）"))
        }
        val out = ArrayList<Exam>()
        val errs = ArrayList<String>()
        val stamp = System.currentTimeMillis()
        lines.drop(1).forEachIndexed { idx, line ->
            val cells = splitCsv(line, sep)
            val fields = HashMap<String, String>()
            mapped.forEachIndexed { i, key -> if (key != null && i < cells.size) fields[key] = cells[i].trim() }
            val (exam, err) = build(fields, defaultCampus)
            if (exam != null) out.add(exam.copy(id = "im${stamp}_$idx")) else errs.add("第 ${idx + 2} 行：$err")
        }
        return Result(out, errs)
    }

    private fun canonical(header: String): String? = aliases[header.trim().lowercase()] ?: aliases[header.trim()]

    private fun splitCsv(line: String, sep: Char): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == sep && !inQuotes -> { out.add(sb.toString()); sb.setLength(0) }
                else -> sb.append(ch)
            }
        }
        out.add(sb.toString())
        return out
    }

    private fun build(f: Map<String, String>, defaultCampus: String): Pair<Exam?, String?> {
        val name = f["name"].orEmpty().trim()
        if (name.isEmpty()) return null to "缺少科目名称"
        val dateRaw = f["date"].orEmpty().trim()
        val date = normDate(dateRaw) ?: return null to "日期无法识别「$dateRaw」（需 yyyy-MM-dd / yyyy/M/d / M月d日）"
        val startRaw = f["start"].orEmpty().trim()
        val start = normTime(startRaw) ?: return null to "开始时间无法识别「$startRaw」（需 HH:mm）"
        val endRaw = f["end"].orEmpty().trim()
        val end = if (endRaw.isEmpty()) plusTwoHours(start) else normTime(endRaw) ?: return null to "结束时间无法识别「$endRaw」（需 HH:mm）"
        val room = f["room"].orEmpty().trim()
        return Exam(
            id = "",
            name = name,
            date = date.format(dateOut),
            start = start.format(timeOut),
            end = end.format(timeOut),
            room = room,
            seat = f["seat"].orEmpty().trim(),
            method = f["method"].orEmpty().trim().ifEmpty { "闭卷" },
            teacher = f["teacher"].orEmpty().trim(),
            campus = f["campus"].orEmpty().trim().ifEmpty { defaultCampus },
        ) to null
    }

    /** 接受 yyyy-MM-dd、yyyy/M/d、yyyy.M.d、yyyy年M月d日、M月d日（补当前年/下一年）。 */
    fun normDate(raw: String): LocalDate? {
        val s = raw.trim().replace('年', '-').replace('月', '-').replace('日', ' ').replace('/', '-').replace('.', '-').trim()
        val m = Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})""").find(s)
        if (m != null) {
            return runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull()
        }
        val md = Regex("""^(\d{1,2})-(\d{1,2})$""").find(s) ?: return null
        val now = LocalDate.now()
        val month = md.groupValues[1].toInt()
        val day = md.groupValues[2].toInt()
        val year = if (month < now.monthValue - 6) now.year + 1 else now.year
        return runCatching { LocalDate.of(year, month, day) }.getOrNull()
    }

    /** 接受 HH:mm、H:mm、HHmm、H点mm、H点。 */
    fun normTime(raw: String): LocalTime? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        Regex("""^(\d{1,2})[:：](\d{1,2})$""").find(s)?.let { m ->
            return runCatching { LocalTime.of(m.groupValues[1].toInt(), m.groupValues[2].toInt()) }.getOrNull()
        }
        Regex("""^(\d{1,2})点(?:(\d{1,2})分?)?$""").find(s)?.let { m ->
            return runCatching { LocalTime.of(m.groupValues[1].toInt(), m.groupValues[2].ifEmpty { "0" }.toInt()) }.getOrNull()
        }
        val digits = s.filter(Char::isDigit)
        return when (digits.length) {
            3 -> runCatching { LocalTime.of(digits[0].digitToInt(), digits.substring(1).toInt()) }.getOrNull()
            4 -> runCatching { LocalTime.of(digits.substring(0, 2).toInt(), digits.substring(2).toInt()) }.getOrNull()
            else -> null
        }
    }

    private fun plusTwoHours(t: LocalTime): LocalTime = t.plusHours(2).let { if (it.isBefore(t)) LocalTime.of(23, 59) else it }
}
