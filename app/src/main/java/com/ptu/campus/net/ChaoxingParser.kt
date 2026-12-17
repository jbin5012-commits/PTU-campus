package com.ptu.campus.net

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * 学习通返回体的解析器（纯函数，无 Android 依赖，便于单元测试）。
 *
 * 2026-12 用真实账号抓到的三种返回形态：
 *  - 课程页：mooc2-ans 的 `visit/courses/list` 是服务端渲染的课程卡片
 *    （`<li id="c_课程号">` 内 `<input class="clazzId">` + `<span class="course-name" title="…">`）。
 *  - 作业列表：`phone/moocAnalysis/workList` 是 `<dl class="worksList">` 里的 `<dt data="…" status="N">`，
 *    status=1 才是「做作业」（未提交）；3=待批阅、4=完成（均已提交）。截止时间要进详情页取。
 *  - 考试列表：`phone/moocAnalysis/examList` 是 `<tr data="…" title="…" status="N">`，status=3/4 都是已交卷。
 * 旧版 JSON 路径保留作兼容兜底。
 */
internal object ChaoxingParser {

    // ---------------- 课程 ----------------

    fun parseCourses(html: String): List<ChaoxingClient.CxCourse> {
        if (html.isBlank()) return emptyList()
        val out = LinkedHashMap<String, ChaoxingClient.CxCourse>()

        // 主路径：按课程卡片 <li> 切块，块内同时取 id/classId/name/teacher。
        // 只看块内，避免跨卡片串号；没有 li 包裹的旧页面走后面的 href 扫描。
        val blocks = html.split(Regex("""(?=<li\b)"""))
        blocks.forEach { b ->
            if (!b.contains("course-name")) return@forEach
            val cid = CID_INPUT.find(b)?.groupValues?.getOrNull(1)
                ?: CID_PARAM.find(b)?.groupValues?.getOrNull(1)
            val clz = CLZ_INPUT.find(b)?.groupValues?.getOrNull(1)
                ?: CLZ_PARAM.find(b)?.groupValues?.getOrNull(1)
            if (cid.isNullOrBlank() || clz.isNullOrBlank()) return@forEach
            val key = "$cid/$clz"
            if (out.containsKey(key)) return@forEach
            val name = COURSE_NAME.find(b)?.groupValues?.getOrNull(1)?.let { clean(it) }
                ?.ifBlank { null }
                ?: anchorTitleFor(b, cid)
                ?: "课程 $cid"
            val teacher = TEACHER_ATTR.find(b)?.groupValues?.getOrNull(1)?.let { clean(it) }.orEmpty()
            out[key] = ChaoxingClient.CxCourse(cid, clz, name, teacher)
        }
        if (out.isNotEmpty()) return out.values.toList()

        // 兜底：旧结构，锚点或 href 参数。
        val texts = anchorText(html)
        HREF.findAll(html).forEach { m ->
            val href = m.groupValues[1]
            val params = queryParams(href)
            val courseId = params["courseid"].orEmpty()
            val classId = (params["clazzid"] ?: params["classid"]).orEmpty()
            if (courseId.isBlank() || classId.isBlank()) return@forEach
            val key = "$courseId/$classId"
            if (out.containsKey(key)) return@forEach
            val name = texts[href]?.ifBlank { null }
                ?: titleAttr(html, href)
                ?: "课程 $courseId"
            out[key] = ChaoxingClient.CxCourse(courseId, classId, clean(name))
        }
        return out.values.toList()
    }

    private fun anchorTitleFor(block: String, cid: String): String? {
        val m = Regex("""title\s*=\s*["']([^"']+)["']""").find(block) ?: return null
        return m.groupValues[1].takeIf { it.isNotBlank() && !it.startsWith("http") }
    }

    // ---------------- 作业 ----------------

    /**
     * 解析作业列表。
     *  - `<dt>` 行：status=1 未提交（dueAt 先放 0，由客户端进详情页补真实截止时间）；status=3/4 已提交，dueAt 取列表日期。
     *  - JSON / 旧锚点：兼容保留。
     */
    fun parseAssignments(text: String, subject: String): List<ChaoxingClient.CxAssignment> {
        if (text.isBlank()) return emptyList()
        val out = LinkedHashMap<String, ChaoxingClient.CxAssignment>()

        WORK_DT.findAll(text).forEach { m ->
            val data = m.groupValues[1]
            val status = m.groupValues[2].toIntOrNull() ?: return@forEach
            val inner = m.groupValues[3]
            val rawTitle = H3.find(inner)?.groupValues?.getOrNull(1) ?: return@forEach
            val title = clean(rawTitle)
            if (title.isBlank() || title.length > 120) return@forEach
            val taskRef = taskRefOf(data)
            val listDate = P.find(inner)?.groupValues?.getOrNull(1)?.let { clean(it) }.orEmpty()
            val submitted = status != 1
            val due = if (submitted) parseTime(listDate) else 0L
            val id = stableId("cxw", taskRef.ifBlank { subject + "|" + title }, title)
            out[subject + "|" + title] = ChaoxingClient.CxAssignment(
                id = id, subject = subject, title = title, dueAt = due,
                submitted = submitted, taskRef = taskRef,
                detailPath = data.replace("&amp;", "&"),
                score = if (submitted) clean(SCORE.find(inner)?.groupValues?.getOrNull(1).orEmpty()) else "",
                listDate = listDate,
            )
        }
        if (out.isNotEmpty()) return out.values.toList()

        val json = runCatching { JSONObject(text) }.getOrNull()
        val array = runCatching { JSONArray(text) }.getOrNull()
        if (json != null || array != null) {
            val holders = mutableListOf<JSONObject>()
            walk(json ?: array, holders)
            val items = holders.mapNotNull { o ->
                val title = pick(o, TITLE_KEYS) ?: return@mapNotNull null
                val time = parseTime(pick(o, END_KEYS))
                if (time <= 0L) return@mapNotNull null
                val id = pick(o, ID_KEYS) ?: (subject + title)
                ChaoxingClient.CxAssignment(stableId("cxw", id, title), subject, clean(title), time)
            }
            if (items.isNotEmpty()) return items
        }
        WORK_ANCHOR.findAll(text).forEach { m ->
            val title = clean(m.groupValues[2])
            if (title.isBlank() || title.length > 120) return@forEach
            val tail = text.substring(m.range.last + 1, minOf(text.length, m.range.last + 401))
            val time = parseTime(DATE_IN_TEXT.find(tail)?.value)
            if (time <= 0L) return@forEach
            out[subject + "|" + title] = ChaoxingClient.CxAssignment(stableId("cxw", m.groupValues[1], title), subject, title, time)
        }
        return out.values.toList()
    }

    /** 作业详情页（task-work）里的截止时间：`aria-label="截止时间2027年03月06日14时41分55秒"` 或 `截止时间：2027-03-06 14:41`。 */
    fun parseWorkDeadline(html: String, now: Long = System.currentTimeMillis()): Long {
        if (html.isBlank()) return 0L
        val aria = WORK_DEADLINE_ARIA.find(html)?.groupValues?.getOrNull(1)
        if (aria != null) {
            val t = parseTime(aria.trim())
            if (t > 0L) return t
            val t2 = parseCnDateTime(aria, now)
            if (t2 > 0L) return t2
        }
        val plain = WORK_DEADLINE_TEXT.find(html)?.groupValues?.getOrNull(1)
        if (plain != null) {
            val t = parseTime(plain.trim())
            if (t > 0L) return t
            val t2 = parseCnDateTime(plain.trim(), now)
            if (t2 > 0L) return t2
        }
        return 0L
    }

    /** 「2027年03月06日14时41分55秒」/「12月17日23时32分04秒」（无年份用当前年，跨年回退一年）。 */
    fun parseCnDateTime(raw: String, now: Long = System.currentTimeMillis()): Long {
        val m = CN_DT.find(raw) ?: return 0L
        val y = m.groupValues[1].toIntOrNull()
        val mo = m.groupValues[2].toIntOrNull() ?: return 0L
        val d = m.groupValues[3].toIntOrNull() ?: return 0L
        val h = m.groupValues[4].toIntOrNull() ?: 0
        val mi = m.groupValues[5].toIntOrNull() ?: 0
        val s = m.groupValues[6].toIntOrNull() ?: 0
        if (mo !in 1..12 || d !in 1..31 || h !in 0..23 || mi !in 0..59) return 0L
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.MONTH, mo - 1)
            set(Calendar.DAY_OF_MONTH, d)
            set(Calendar.HOUR_OF_DAY, h)
            set(Calendar.MINUTE, mi)
            set(Calendar.SECOND, s)
            set(Calendar.MILLISECOND, 0)
        }
        if (y != null) cal.set(Calendar.YEAR, y) else if (cal.timeInMillis - now > 180L * 86_400_000L) cal.add(Calendar.YEAR, -1)
        return cal.timeInMillis
    }

    // ---------------- 考试 ----------------

    /**
     * 考试列表只有「已发布任务」：status=4 已完成（有分）、status=3 待批阅，两者都表示已交卷，不是待考。
     * 所以 HTML 路径只返回「尚未完成」的（这里为空），旧 JSON 带明确开考时间的仍保留。
     */
    fun parseExams(text: String, subject: String): List<ChaoxingClient.CxExam> {
        if (text.isBlank()) return emptyList()
        val json = runCatching { JSONObject(text) }.getOrNull()
        val array = runCatching { JSONArray(text) }.getOrNull()
        if (json != null || array != null) {
            val holders = mutableListOf<JSONObject>()
            walk(json ?: array, holders)
            val items = holders.mapNotNull { o ->
                val name = pick(o, TITLE_KEYS) ?: return@mapNotNull null
                val start = parseTime(pick(o, START_KEYS))
                val end = parseTime(pick(o, END_KEYS))
                if (start <= 0L && end <= 0L) return@mapNotNull null
                val room = pick(o, ROOM_KEYS).orEmpty()
                val id = pick(o, ID_KEYS) ?: (subject + name)
                ChaoxingClient.CxExam(
                    id = stableId("cxe", id, name),
                    name = clean(name),
                    subject = subject,
                    startAt = if (start > 0L) start else end,
                    endAt = if (end > 0L) end else start,
                    room = clean(room),
                )
            }
            if (items.isNotEmpty()) return items
        }
        val out = mutableListOf<ChaoxingClient.CxExam>()
        EXAM_ANCHOR.findAll(text).forEach { m ->
            val name = clean(m.groupValues[2])
            if (name.isBlank() || name.length > 120) return@forEach
            val tail = text.substring(m.range.last + 1, minOf(text.length, m.range.last + 401))
            val d = DATE_IN_TEXT.find(tail)?.value ?: return@forEach
            val start = parseTime(d)
            if (start <= 0L) return@forEach
            out += ChaoxingClient.CxExam(
                id = stableId("cxe", m.groupValues[1], name),
                name = name,
                subject = subject,
                startAt = start,
                endAt = start,
                room = ROOM_IN_TEXT.find(tail)?.groupValues?.getOrNull(1)?.let { clean(it) }.orEmpty(),
            )
        }
        return out
    }

    fun parseTime(raw: String?): Long {
        if (raw == null) return 0L
        val s = raw.trim().trim('"')
        if (s.isEmpty() || s == "null" || s == "0") return 0L
        s.toLongOrNull()?.let { return if (s.length <= 10) it * 1000L else it }
        s.toDoubleOrNull()?.let { if (it > 1_000_000_000) return (it * 1000).toLong() }
        for (f in TIME_FORMATS) {
            val parsed = runCatching {
                SimpleDateFormat(f, Locale.CHINA).apply { isLenient = false }.parse(s)?.time
            }.getOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        return 0L
    }

    // ---------------- 内部工具 ----------------

    private fun walk(value: Any?, out: MutableList<JSONObject>) {
        when (value) {
            is JSONObject -> {
                out += value
                value.keys().forEach { k -> walk(value.opt(k), out) }
            }
            is JSONArray -> for (i in 0 until value.length()) walk(value.opt(i), out)
        }
    }

    private fun pick(o: JSONObject, keys: List<String>): String? {
        for (k in keys) {
            val v = o.opt(k)
            if (v == null || v == JSONObject.NULL) continue
            val s = v.toString().trim()
            if (s.isNotEmpty() && s != "null" && s != "0") return s
        }
        return null
    }

    private fun taskRefOf(data: String): String =
        Regex("""(?:taskrefId|taskrefid|taskRefId)=(\d+)""").find(data)?.groupValues?.getOrNull(1).orEmpty()

    private fun anchorText(html: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        ANCHOR.findAll(html).forEach { m ->
            val href = m.groupValues[1]
            val text = clean(m.groupValues[2])
            if (text.isNotBlank()) map[href] = text
        }
        return map
    }

    private fun titleAttr(html: String, href: String): String? {
        val idx = html.indexOf(href)
        if (idx < 0) return null
        val start = html.lastIndexOf("<a", idx).takeIf { it >= 0 } ?: return null
        val tag = html.substring(start, minOf(html.length, idx + href.length + 4))
        return TITLE_ATTR.find(tag)?.groupValues?.getOrNull(1)?.let { clean(it) }
    }

    private fun queryParams(href: String): Map<String, String> {
        val q = href.substringAfter('?', "")
        if (q.isBlank()) return emptyMap()
        return q.split('&').mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else part.substring(0, i).lowercase() to part.substring(i + 1).substringBefore('#')
        }.toMap()
    }

    fun clean(s: String): String =
        s.replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun stableId(prefix: String, vararg parts: String): String =
        prefix + parts.joinToString("|").hashCode().toUInt().toString(16)

    private val TITLE_KEYS = listOf(
        "title", "jobTitle", "jobtitle", "jobName", "jobname", "workName", "workname",
        "examName", "name", "courseName", "examTitle",
    )
    private val END_KEYS = listOf(
        "endTime", "endtime", "endTimeStr", "endtimestr", "deadline", "deadLine", "expireTime",
        "endDate", "end_date", "end",
    )
    private val START_KEYS = listOf(
        "startTime", "starttime", "startTimeStr", "starttimestr", "beginTime", "startDate", "start", "begin",
    )
    private val ROOM_KEYS = listOf("room", "place", "position", "examPlace", "address", "location")
    private val ID_KEYS = listOf("jobid", "jobId", "workId", "workid", "examId", "examid", "id")

    private val TIME_FORMATS = listOf(
        "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd",
        "yyyy/MM/dd HH:mm:ss", "yyyy/MM/dd HH:mm", "yyyy/MM/dd", "yyyy.MM.dd HH:mm",
        "MM-dd HH:mm", "MM-dd",
    )

    private val CID_INPUT = Regex("""class="courseId"[^>]*value="(\d+)"""")
    private val CLZ_INPUT = Regex("""class="clazzId"[^>]*value="(\d+)"""")
    private val CID_PARAM = Regex("""courseid=(\d+)""")
    private val CLZ_PARAM = Regex("""clazzid=(\d+)""")
    private val COURSE_NAME = Regex("""class="course-name[^"]*"[^>]*title="([^"]+)"""")
    private val TEACHER_ATTR = Regex("""class="line2 color3"[^>]*title="([^"]+)"""")

    private val WORK_DT = Regex("""<dt\b[^>]*data="([^"]+)"[^>]*status="(\d+)"[^>]*>(.*?)</dt>""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val H3 = Regex("""<h3>\s*(.*?)\s*</h3>""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val P = Regex("""<p>\s*(.*?)\s*</p>""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val SCORE = Regex("""workRight[^"]*"[^>]*>\s*(.*?)\s*</span>""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val WORK_DEADLINE_ARIA = Regex("""aria-label="截止时间([^"]+)"""")
    private val WORK_DEADLINE_TEXT = Regex("""截止时间[：:]\s*([0-9]{4}[-/][0-9]{1,2}[-/][0-9]{1,2}[ T][0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?)""")
    private val CN_DT = Regex("""(?:(\d{4})年)?(\d{1,2})月(\d{1,2})日(\d{1,2})时(\d{1,2})分(?:(\d{1,2})秒)?""")

    private val HREF = Regex("""href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val ANCHOR = Regex(
        """<a\b[^>]*href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val TITLE_ATTR = Regex("""title\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val WORK_ANCHOR = Regex(
        """<a\b[^>]*href\s*=\s*["']([^"']*(?:workId|workid|jobid|jobId)[^"']*)["'][^>]*>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val EXAM_ANCHOR = Regex(
        """<a\b[^>]*href\s*=\s*["']([^"']*(?:examId|examid|exam_id)[^"']*)["'][^>]*>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val DATE_IN_TEXT = Regex(
        """\d{4}[-/.年]\d{1,2}[-/.月]\d{1,2}日?(?:\s+\d{1,2}:\d{2}(?::\d{2})?)?""",
    )
    private val ROOM_IN_TEXT = Regex(
        """(?:地点|考场|教室)[：:]\s*([\u4e00-\u9fa5A-Za-z0-9\-]{2,24})""",
    )
}
