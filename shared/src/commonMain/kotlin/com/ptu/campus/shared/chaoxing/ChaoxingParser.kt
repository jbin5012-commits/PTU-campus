package com.ptu.campus.shared.chaoxing

import com.ptu.campus.shared.MiniJson

/**
 * 学习通返回体的解析器（纯函数，无平台依赖）。
 *
 * 2026-12 用真实账号抓到的三种返回形态：
 *  - 课程页：mooc2-ans 的 `visit/courses/list` 是服务端渲染的课程卡片
 *    （`<li id="c_课程号">` 内 `<input class="clazzId">` + `<span class="course-name" title="…">`）。
 *  - 作业列表：`phone/moocAnalysis/workList` 是 `<dl class="worksList">` 里的 `<dt data="…" status="N">`，
 *    status=1 才是「做作业」（未提交）；3=待批阅、4=完成（均已提交）。截止时间要进详情页取。
 *  - 考试列表：`phone/moocAnalysis/examList` 是 `<tr data="…" title="…" status="N">`，status=3/4 都是已交卷。
 * 旧版 JSON 路径保留作兼容兜底。
 */
object ChaoxingParser {

    // ---------------- 课程 ----------------

    fun parseCourses(html: String): List<CxCourse> {
        if (html.isBlank()) return emptyList()
        val out = LinkedHashMap<String, CxCourse>()

        // 主路径：按课程卡片 <li> 切块，块内同时取 id/classId/name/teacher。
        // 只看块内，避免跨卡片串号；没有 li 包裹的旧页面走后面的 href 扫描。
        val blocks = html.split(Regex("(?=<li\\b)"))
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
                ?: anchorTitleFor(b)
                ?: "课程 $cid"
            val teacher = TEACHER_ATTR.find(b)?.groupValues?.getOrNull(1)?.let { clean(it) }.orEmpty()
            out[key] = CxCourse(cid, clz, name, teacher)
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
            out[key] = CxCourse(courseId, classId, clean(name))
        }
        return out.values.toList()
    }

    // ---------------- 作业 ----------------

    /**
     * 解析作业列表。
     *  - `<dt>` 行：status=1 未提交（dueAt 先放 0，由客户端进详情页补真实截止时间）；
     *    status=3/4 已提交，dueAt 取列表日期。
     *  - JSON / 旧锚点：兼容保留。
     */
    fun parseAssignments(text: String, subject: String): List<CxAssignment> {
        if (text.isBlank()) return emptyList()
        val out = LinkedHashMap<String, CxAssignment>()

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
            val due = if (submitted) CxTime.parse(listDate, 0L) else 0L
            val id = stableId("cxw", taskRef.ifBlank { subject + "|" + title }, title)
            out["$subject|$title"] = CxAssignment(
                id = id, subject = subject, title = title, dueAt = due,
                submitted = submitted, taskRef = taskRef,
                detailPath = data.replace("&amp;", "&"),
                score = if (submitted) clean(SCORE.find(inner)?.groupValues?.getOrNull(1).orEmpty()) else "",
                listDate = listDate,
            )
        }
        if (out.isNotEmpty()) return out.values.toList()

        val holders = jsonHolders(text)
        if (holders != null) {
            val now = 0L
            val items = holders.mapNotNull { o ->
                val title = pick(o, TITLE_KEYS) ?: return@mapNotNull null
                val time = CxTime.parse(pick(o, END_KEYS), now)
                if (time <= 0L) return@mapNotNull null
                val id = pick(o, ID_KEYS) ?: (subject + title)
                CxAssignment(stableId("cxw", id, title), subject, clean(title), time)
            }
            if (items.isNotEmpty()) return items
        }
        WORK_ANCHOR.findAll(text).forEach { m ->
            val title = clean(m.groupValues[2])
            if (title.isBlank() || title.length > 120) return@forEach
            val tail = text.substring(m.range.last + 1, minOf(text.length, m.range.last + 401))
            val time = CxTime.parse(DATE_IN_TEXT.find(tail)?.value, 0L)
            if (time <= 0L) return@forEach
            out["$subject|$title"] = CxAssignment(
                stableId("cxw", m.groupValues[1], title), subject, title, time,
            )
        }
        return out.values.toList()
    }

    /**
     * 作业详情页（task-work）里的截止时间：
     * `aria-label="截止时间2027年03月06日14时41分55秒"` 或 `截止时间：2027-03-06 14:41`。
     */
    fun parseWorkDeadline(html: String, nowMillis: Long): Long {
        if (html.isBlank()) return 0L
        val aria = WORK_DEADLINE_ARIA.find(html)?.groupValues?.getOrNull(1)
        if (aria != null) {
            val t = CxTime.parse(aria.trim(), nowMillis)
            if (t > 0L) return t
            val t2 = CxTime.parseCnDateTime(aria, nowMillis)
            if (t2 > 0L) return t2
        }
        val plain = WORK_DEADLINE_TEXT.find(html)?.groupValues?.getOrNull(1)
        if (plain != null) {
            val t = CxTime.parse(plain.trim(), nowMillis)
            if (t > 0L) return t
            val t2 = CxTime.parseCnDateTime(plain.trim(), nowMillis)
            if (t2 > 0L) return t2
        }
        return 0L
    }

    // ---------------- 考试 ----------------

    /**
     * 考试列表只有「已发布任务」：status=4 已完成（有分）、status=3 待批阅，两者都表示已交卷，不是待考。
     * 所以 HTML 路径只返回「尚未完成」的（这里为空），旧 JSON 带明确开考时间的仍保留。
     */
    fun parseExams(text: String, subject: String): List<CxExam> {
        if (text.isBlank()) return emptyList()
        val holders = jsonHolders(text)
        if (holders != null) {
            val items = holders.mapNotNull { o ->
                val name = pick(o, TITLE_KEYS) ?: return@mapNotNull null
                val start = CxTime.parse(pick(o, START_KEYS), 0L)
                val end = CxTime.parse(pick(o, END_KEYS), 0L)
                if (start <= 0L && end <= 0L) return@mapNotNull null
                val room = pick(o, ROOM_KEYS).orEmpty()
                val id = pick(o, ID_KEYS) ?: (subject + name)
                CxExam(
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
        val out = mutableListOf<CxExam>()
        EXAM_ANCHOR.findAll(text).forEach { m ->
            val name = clean(m.groupValues[2])
            if (name.isBlank() || name.length > 120) return@forEach
            val tail = text.substring(m.range.last + 1, minOf(text.length, m.range.last + 401))
            val d = DATE_IN_TEXT.find(tail)?.value ?: return@forEach
            val start = CxTime.parse(d, 0L)
            if (start <= 0L) return@forEach
            out += CxExam(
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

    // ---------------- 内部工具 ----------------

    /** 解析 JSON 并把所有对象节点摊平；不是 JSON 时返回 null。 */
    private fun jsonHolders(text: String): List<Map<String, Any?>>? {
        val root = runCatching { MiniJson.parse(text) }.getOrNull()
        if (root !is Map<*, *> && root !is List<*>) return null
        val out = mutableListOf<Map<String, Any?>>()
        walk(root, out)
        return out
    }

    private fun walk(value: Any?, out: MutableList<Map<String, Any?>>) {
        when (value) {
            is Map<*, *> -> {
                @Suppress("UNCHECKED_CAST")
                out += value as Map<String, Any?>
                value.values.forEach { walk(it, out) }
            }
            is List<*> -> value.forEach { walk(it, out) }
        }
    }

    private fun pick(o: Map<String, Any?>, keys: List<String>): String? {
        for (k in keys) {
            val s = textOf(o[k]) ?: continue
            if (s.isNotEmpty() && s != "null" && s != "0") return s
        }
        return null
    }

    private fun textOf(value: Any?): String? = when (value) {
        null -> null
        is Double -> if (value % 1.0 == 0.0 && value > -1e15 && value < 1e15) {
            value.toLong().toString()
        } else {
            value.toString()
        }
        else -> value.toString().trim()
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

    private fun anchorTitleFor(block: String): String? {
        val m = Regex("""title\s*=\s*["']([^"']+)["']""").find(block) ?: return null
        return m.groupValues[1].takeIf { it.isNotBlank() && !it.startsWith("http") }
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

    /** 与 Android 相同的稳定 id：`prefix + hash(parts)` 的无符号十六进制。 */
    internal fun stableId(prefix: String, vararg parts: String): String =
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

    private val CID_INPUT = Regex("""class="courseId"[^>]*value="(\d+)"""")
    private val CLZ_INPUT = Regex("""class="clazzId"[^>]*value="(\d+)"""")
    private val CID_PARAM = Regex("""courseid=(\d+)""")
    private val CLZ_PARAM = Regex("""clazzid=(\d+)""")
    private val COURSE_NAME = Regex("""class="course-name[^"]*"[^>]*title="([^"]+)"""")
    private val TEACHER_ATTR = Regex("""class="line2 color3"[^>]*title="([^"]+)"""")

    private val WORK_DT = Regex(
        """<dt\b[^>]*data="([^"]+)"[^>]*status="(\d+)"[^>]*>(.*?)</dt>""",
        setOf(RegexOption.DOT_MATCHES_ALL),
    )
    private val H3 = Regex("""<h3>\s*(.*?)\s*</h3>""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val P = Regex("""<p>\s*(.*?)\s*</p>""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val SCORE = Regex("""workRight[^"]*"[^>]*>\s*(.*?)\s*</span>""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val WORK_DEADLINE_ARIA = Regex("""aria-label="截止时间([^"]+)"""")
    private val WORK_DEADLINE_TEXT = Regex(
        """截止时间[：:]\s*([0-9]{4}[-/][0-9]{1,2}[-/][0-9]{1,2}[ T][0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?)""",
    )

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

/**
 * 学习通的时间解析。全部按固定 UTC+8（福建无夏令时），不依赖平台时区数据库。
 */
internal object CxTime {
    private const val OFFSET_MS = 8L * 3_600_000L

    private val DATE_TIME = Regex(
        """^(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})(?:[ T](\d{1,2}):(\d{2})(?::(\d{2}))?)?$""",
    )
    private val MONTH_DAY = Regex(
        """^(\d{1,2})[-/.](\d{1,2})(?:[ T](\d{1,2}):(\d{2})(?::(\d{2}))?)?$""",
    )
    private val CN_DT = Regex(
        """(?:(\d{4})年)?(\d{1,2})月(\d{1,2})日(\d{1,2})时(\d{1,2})分(?:(\d{1,2})秒)?""",
    )

    fun parse(raw: String?, nowMillis: Long): Long {
        if (raw == null) return 0L
        val s = raw.trim().trim('"')
        if (s.isEmpty() || s == "null" || s == "0") return 0L
        s.toLongOrNull()?.let { return if (s.length <= 10) it * 1000L else it }
        s.toDoubleOrNull()?.let { if (it > 1_000_000_000) return (it * 1000).toLong() }
        DATE_TIME.matchEntire(s)?.let { m ->
            val y = m.groupValues[1].toIntOrNull() ?: return 0L
            val mo = m.groupValues[2].toIntOrNull() ?: return 0L
            val d = m.groupValues[3].toIntOrNull() ?: return 0L
            val h = m.groupValues[4].toIntOrNull() ?: 0
            val mi = m.groupValues[5].toIntOrNull() ?: 0
            val sec = m.groupValues[6].toIntOrNull() ?: 0
            if (!valid(mo, d, h, mi, sec)) return 0L
            return epoch(y, mo, d, h, mi, sec)
        }
        MONTH_DAY.matchEntire(s)?.let { m ->
            val mo = m.groupValues[1].toIntOrNull() ?: return 0L
            val d = m.groupValues[2].toIntOrNull() ?: return 0L
            val h = m.groupValues[3].toIntOrNull() ?: 0
            val mi = m.groupValues[4].toIntOrNull() ?: 0
            val sec = m.groupValues[5].toIntOrNull() ?: 0
            if (!valid(mo, d, h, mi, sec)) return 0L
            val currentYear = civilFromDays((nowMillis + OFFSET_MS) / 86_400_000L).first
            var value = epoch(currentYear, mo, d, h, mi, sec)
            // 「12-30」这种没有年份的写法，如果算出来比现在晚半年以上，多半是去年的。
            if (nowMillis > 0 && value - nowMillis > 180L * 86_400_000L) {
                value = epoch(currentYear - 1, mo, d, h, mi, sec)
            }
            return value
        }
        return 0L
    }

    /** 「2027年03月06日14时41分55秒」/「12月17日23时32分04秒」（无年份按当前年，跨年回退一年）。 */
    fun parseCnDateTime(raw: String, nowMillis: Long): Long {
        val m = CN_DT.find(raw) ?: return 0L
        val y = m.groupValues[1].toIntOrNull()
        val mo = m.groupValues[2].toIntOrNull() ?: return 0L
        val d = m.groupValues[3].toIntOrNull() ?: return 0L
        val h = m.groupValues[4].toIntOrNull() ?: 0
        val mi = m.groupValues[5].toIntOrNull() ?: 0
        val s = m.groupValues[6].toIntOrNull() ?: 0
        if (!valid(mo, d, h, mi, s)) return 0L
        val year = y ?: civilFromDays((nowMillis + OFFSET_MS) / 86_400_000L).first
        var value = epoch(year, mo, d, h, mi, s)
        if (y == null && nowMillis > 0 && value - nowMillis > 180L * 86_400_000L) {
            value = epoch(year - 1, mo, d, h, mi, s)
        }
        return value
    }

    private fun valid(mo: Int, d: Int, h: Int, mi: Int, s: Int): Boolean =
        mo in 1..12 && d in 1..31 && h in 0..23 && mi in 0..59 && s in 0..59

    fun epoch(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int): Long =
        daysFromCivil(y, mo, d) * 86_400_000L +
            h * 3_600_000L + mi * 60_000L + s * 1000L - OFFSET_MS

    /** Howard Hinnant 的 days_from_civil。 */
    fun daysFromCivil(y0: Int, m: Int, d: Int): Long {
        val y = if (m <= 2) y0 - 1 else y0
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val mp = (m + 9) % 12
        val doy = (153 * mp + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era.toLong() * 146097L + doe - 719468L
    }

    /** 逆运算：days -> (year, month, day)。 */
    fun civilFromDays(days0: Long): Triple<Int, Int, Int> {
        val z = days0 + 719468L
        val era = (if (z >= 0) z else z - 146096L) / 146097L
        val doe = z - era * 146097L
        val yoe = (doe - doe / 1460L + doe / 36524L - doe / 146096L) / 365L
        val y = yoe + era * 400L
        val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
        val mp = (5L * doy + 2L) / 153L
        val d = doy - (153L * mp + 2L) / 5L + 1L
        val m = if (mp < 10L) mp + 3L else mp - 9L
        val yy = if (m <= 2L) y + 1L else y
        return Triple(yy.toInt(), m.toInt(), d.toInt())
    }
}
