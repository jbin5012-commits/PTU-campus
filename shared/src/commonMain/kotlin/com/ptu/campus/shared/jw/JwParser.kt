package com.ptu.campus.shared.jw

import com.ptu.campus.shared.MiniJson

/**
 * 教务解析逻辑的纯逻辑实现，移植自 Android 的 `JwParser.kt`
 * （字段名、解析规则、兜底行为逐条对齐）。
 *
 * 放在 :shared 而不是 Swift 的原因：周次拆分、单双周、考试时间切片、成绩字段兼容、
 * 滑块位移打分全是纯函数，Android 单测可以在 Windows/CI 上直接跑，覆盖 iOS 同一份逻辑
 * （KMP 会把它编译进 iOS framework）。
 */

// ---------------- 数据模型 ----------------

/** 课表 kbList 一行；周次已拆成「连续区间 + 奇偶」。 */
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
    /** ALL / ODD / EVEN */
    val parity: String,
    val courseCode: String,
    val credit: String,
    val category: String,
)

/** 实践课 / 网络课（sjkList）：没有星期节次，只能列清单。 */
data class JwPracticeRow(
    val name: String,
    val teacher: String,
    val weeks: String,
    val campus: String,
    val credit: String,
    val category: String,
)

/** 解析结果：rows 为有效行，dropped 为被丢弃的条目数（缺课程名 / 缺星期 / 周次不可表达）。 */
data class JwParseResult<T>(val rows: List<T>, val dropped: Int)

/** 课表整体解析结果。 */
data class JwTimetable(
    val courses: List<JwCourseRow>,
    val practice: List<JwPracticeRow>,
    val dropped: Int,
    /** kbList 字段是否存在：用来区分「本学期没课」与「响应根本不是课表」。 */
    val hasKbList: Boolean,
)

/** 考试 items 一行。 */
data class JwExamRow(
    val name: String,
    /** yyyy-MM-dd；解析不出日期时为 ""，调用方应跳过。 */
    val date: String,
    /** HH:mm */
    val start: String,
    /** HH:mm */
    val end: String,
    val room: String,
    val seat: String,
    /** 考核方式（ksmc），空时兜底「考试」。 */
    val method: String,
    /** 监考/教师，已把 jsxx 的「工号/姓名」列表归一成「姓名1,姓名2」。 */
    val teacher: String,
    val campus: String,
    val examName: String,
    val courseCode: String,
)

/** 成绩 items 一行。 */
data class JwGradeRow(
    val id: String,
    val name: String,
    val code: String,
    val credit: String,
    val score: String,
    val gpa: String,
    val category: String,
    val nature: String,
    val term: String,
    val examType: String,
)

/** 空教室 items 一行。 */
data class JwRoomRow(
    val name: String,
    val building: String,
    val category: String,
    val seats: Int,
    val campus: String,
    val code: String,
)

/** 学期下拉项：xnm = 2026，xqm = "3"(第1学期) / "12"(第2学期)。 */
data class JwTerm(val xnm: String, val xqm: String, val label: String)

/** 一段「连续周次 + 奇偶」，可直接映射到 Course(weekStart, weekEnd, parity)。 */
data class JwWeekPiece(val start: Int, val end: Int, val parity: String)

/** kbList 里的学生信息（姓名 + 班级/专业/学期串）。 */
data class JwStudentInfo(val name: String, val classInfo: String)

object JwParse {

    // ================= 课表 =================

    /** 解析课表 JSON：kbList → 课程行（按单双周/散周拆成多段），sjkList → 实践课清单。 */
    fun parseTimetable(json: String): JwTimetable {
        val root = parseObject(json) ?: return JwTimetable(emptyList(), emptyList(), 0, false)
        val kb = root["kbList"] as? List<*>
        val sj = root["sjkList"] as? List<*>
        val out = ArrayList<JwCourseRow>()
        var dropped = 0
        if (kb != null) {
            for (item in kb) {
                val o = item as? Map<*, *> ?: continue
                val name = str(o, "kcmc")
                if (name.isEmpty()) continue
                val weekday = str(o, "xqj").toIntOrNull() ?: continue
                if (weekday < 1 || weekday > 7) continue
                val periods = parsePeriods(str(o, "jcs"))
                val weeks = parseWeeks(str(o, "zcd"))
                if (weeks.isEmpty()) {
                    dropped++
                    continue
                }
                val pieces = splitWeeks(weeks)
                if (pieces.isEmpty()) {
                    dropped++
                    continue
                }
                val teacher = str(o, "xm")
                val room = str(o, "cdmc")
                val campus = str(o, "xqmc")
                val code = str(o, "kch")
                val credit = str(o, "xf")
                val category = str(o, "khfsmc")
                for (piece in pieces) {
                    out.add(
                        JwCourseRow(
                            name = name,
                            teacher = teacher,
                            room = room,
                            campus = campus,
                            weekday = weekday,
                            startPeriod = periods.first,
                            endPeriod = periods.second,
                            weekStart = piece.start,
                            weekEnd = piece.end,
                            parity = piece.parity,
                            courseCode = code,
                            credit = credit,
                            category = category,
                        ),
                    )
                }
            }
        }
        val practice = ArrayList<JwPracticeRow>()
        if (sj != null) {
            for (item in sj) {
                val o = item as? Map<*, *> ?: continue
                val name = str(o, "kcmc")
                if (name.isEmpty()) continue
                practice.add(
                    JwPracticeRow(
                        name = name,
                        teacher = str(o, "jsxm"),
                        weeks = str(o, "qsjsz"),
                        campus = str(o, "xqmc"),
                        credit = str(o, "xf"),
                        category = str(o, "kclb"),
                    ),
                )
            }
        }
        return JwTimetable(out, practice, dropped, kb != null)
    }

    /** "3-4" / "3" / "3-4节" → (3,4)；越界夹到 1..10，顺序颠倒时交换。 */
    fun parsePeriods(raw: String): Pair<Int, Int> {
        val nums = numbers(raw)
        val a = (nums.getOrNull(0) ?: 1).coerceIn(1, 10)
        val b = (nums.getOrNull(1) ?: a).coerceIn(1, 10)
        return if (a <= b) Pair(a, b) else Pair(b, a)
    }

    /**
     * "3-18周" → [3..18]；"2-7周,12-13周,16-17周" → 并集；"第1-16周(单)" → 单周；"9周" → [9]。
     * 也接受中文逗号、顿号、全角括号；"单/双" 作用于整串。结果升序去重，范围 1..30。
     */
    fun parseWeeks(raw: String): List<Int> {
        val set = mutableSetOf<Int>()
        val cleaned = raw.replace('（', '(').replace('）', ')')
        val parityOdd = cleaned.contains("单")
        val parityEven = cleaned.contains("双")
        for (seg in cleaned.split(',', '，', '、')) {
            val nums = numbers(seg)
            if (nums.isEmpty()) continue
            val a = nums[0]
            val b = nums.getOrNull(1) ?: a
            var lo = if (a < b) a else b
            var hi = if (a < b) b else a
            if (lo < 1) lo = 1
            if (lo > 30) lo = 30
            if (hi < 1) hi = 1
            if (hi > 30) hi = 30
            for (w in lo..hi) {
                if (parityOdd && w % 2 == 0) continue
                if (parityEven && w % 2 == 1) continue
                set.add(w)
            }
        }
        return set.sorted()
    }

    /**
     * 把周次集合拆成若干段「连续区间 + 奇偶」，与 Android `JwParser.splitWeeks` 完全一致：
     *  - 先试步长 2 的连续段（3,5,7,9）→ ODD/EVEN
     *  - 再试步长 1 的连续段 → ALL
     */
    fun splitWeeks(weeks: List<Int>): List<JwWeekPiece> {
        if (weeks.isEmpty()) return emptyList()
        val sorted = ArrayList<Int>()
        for (w in weeks) if (w > 0 && !sorted.contains(w)) sorted.add(w)
        sorted.sort()
        val out = ArrayList<JwWeekPiece>()
        var i = 0
        while (i < sorted.size) {
            var j = i
            while (j + 1 < sorted.size && sorted[j + 1] - sorted[j] == 2) j++
            if (j > i) {
                val parity = if (sorted[i] % 2 == 1) "ODD" else "EVEN"
                out.add(JwWeekPiece(sorted[i], sorted[j], parity))
                i = j + 1
                continue
            }
            j = i
            while (j + 1 < sorted.size && sorted[j + 1] - sorted[j] == 1) j++
            out.add(JwWeekPiece(sorted[i], sorted[j], "ALL"))
            i = j + 1
        }
        return out
    }

    /** kbList 里的 xsxx → 姓名 + 班级/专业/学期串（缺失字段自动跳过）；都没有返回 null。 */
    fun parseStudentInfo(json: String): JwStudentInfo? {
        val root = parseObject(json) ?: return null
        val xs = root["xsxx"] as? Map<*, *> ?: return null
        val name = str(xs, "XM")
        val parts = ArrayList<String>()
        for (key in listOf("BJMC", "ZYMC", "XNMC", "XQMMC")) {
            val v = str(xs, key)
            if (v.isNotEmpty()) parts.add(v)
        }
        if (name.isEmpty() && parts.isEmpty()) return null
        return JwStudentInfo(name, parts.joinToString(" · "))
    }

    // ================= 考试 =================

    /** 解析考试 JSON：items → 考试行。kssj 形如 "2026-11-11(19:00-21:00)"；没有日期/时间的行被丢弃。 */
    fun parseExams(json: String): List<JwExamRow> {
        val root = parseObject(json) ?: return emptyList()
        val arr = root["items"] as? List<*> ?: return emptyList()
        val out = ArrayList<JwExamRow>()
        for (item in arr) {
            val o = item as? Map<*, *> ?: continue
            val name = str(o, "kcmc")
            if (name.isEmpty()) continue
            val kssj = str(o, "kssj")
            val date = normalizeDate(kssj)
            if (date.isEmpty()) continue
            val times = Regex("(\\d{1,2}:\\d{2})\\s*-\\s*(\\d{1,2}:\\d{2})").find(kssj)
            val startRaw = times?.groupValues?.getOrNull(1)?.let { normalizeTime(it) }.orEmpty()
            val start = if (startRaw.isEmpty()) "00:00" else startRaw
            val endRaw = times?.groupValues?.getOrNull(2)?.let { normalizeTime(it) }.orEmpty()
            val end = if (endRaw.isEmpty()) start else endRaw
            val ksmc = str(o, "ksmc")
            val cdxq = str(o, "cdxqmc")
            out.add(
                JwExamRow(
                    name = name,
                    date = date,
                    start = start,
                    end = end,
                    room = str(o, "cdmc"),
                    seat = str(o, "zwh"),
                    method = if (ksmc.isEmpty()) "考试" else ksmc,
                    teacher = teacherNames(str(o, "jsxx")),
                    campus = if (cdxq.isEmpty()) str(o, "xqmc") else cdxq,
                    examName = ksmc,
                    courseCode = str(o, "kch"),
                ),
            )
        }
        return out
    }

    /** jsxx = "PTU000371/李文芳;PTU202554/翁朝阳" → "李文芳,翁朝阳"。 */
    fun teacherNames(raw: String): String {
        val names = ArrayList<String>()
        for (seg in raw.split(';', '；')) {
            val name = seg.substringAfter('/', "").trim()
            if (name.isNotEmpty()) names.add(name)
        }
        return names.joinToString(",")
    }

    // ================= 成绩 =================

    /**
     * 成绩查询 `/cjcx/cjcx_cxXsgrcj.html` 的 items：
     * kcmc 课程名、kch 课程号、xf 学分、bfzcj/cj 成绩、jd 绩点、kcxzmc 课程性质、
     * kcbj 课程标记、xnmmc/xqmmc 学年学期、ksxz 考试性质。接口不返回成绩时 rows 为空，不抛异常。
     */
    fun parseGrades(json: String): JwParseResult<JwGradeRow> {
        val root = parseObject(json) ?: return JwParseResult(emptyList(), 0)
        val arr = root["items"] as? List<*> ?: return JwParseResult(emptyList(), 0)
        val out = ArrayList<JwGradeRow>()
        var dropped = 0
        for (item in arr) {
            val o = item as? Map<*, *> ?: continue
            val name = str(o, "kcmc")
            if (name.isEmpty()) {
                dropped++
                continue
            }
            val rawScore = str(o, "bfzcj").ifEmpty { str(o, "cj") }
            val score = when {
                rawScore.isEmpty() -> ""
                rawScore.endsWith(".0") && rawScore.toDoubleOrNull() != null -> rawScore.dropLast(2)
                else -> rawScore
            }
            val code = str(o, "kch")
            val term = str(o, "xnmmc").ifEmpty { str(o, "xnm") }
            val xqm = str(o, "xqmmc").ifEmpty { str(o, "xqm") }
            val termText = listOf(term, xqm).filter { it.isNotEmpty() }.joinToString(" ")
            out.add(
                JwGradeRow(
                    id = stableHex(if (code.isEmpty()) name else code) + "-" + term + "-" + xqm,
                    name = name,
                    code = code,
                    credit = str(o, "xf"),
                    score = score,
                    gpa = str(o, "jd"),
                    category = str(o, "kcxzmc"),
                    nature = str(o, "kcbj"),
                    term = termText,
                    examType = str(o, "ksxz"),
                ),
            )
        }
        return JwParseResult(out, dropped)
    }

    /**
     * Java `String.hashCode()` 的**无符号**十六进制形式。
     * Android 的成绩 id 是 `code.ifBlank { name }.hashCode().toUInt().toString(16)`；
     * 这里逐位一致，保证两端对同一门课得到相同 id（备份互通）。
     */
    fun stableHex(text: String): String {
        var h = 0
        for (ch in text) {
            h = h * 31 + ch.code
        }
        val unsigned = h.toLong() and 0xFFFFFFFFL
        return unsigned.toString(16)
    }

    // ================= 空教室（可选能力） =================

    fun parseRooms(json: String): List<JwRoomRow> {
        val root = parseObject(json) ?: return emptyList()
        val arr = root["items"] as? List<*> ?: return emptyList()
        val out = ArrayList<JwRoomRow>()
        for (item in arr) {
            val o = item as? Map<*, *> ?: continue
            val name = str(o, "cdmc")
            if (name.isEmpty()) continue
            val building = str(o, "jxlmc")
            out.add(
                JwRoomRow(
                    name = name,
                    building = if (building.isEmpty()) str(o, "lh") else building,
                    category = str(o, "cdlbmc"),
                    seats = str(o, "zws").toIntOrNull() ?: 0,
                    campus = str(o, "xqmc"),
                    code = str(o, "cdbh"),
                ),
            )
        }
        return out
    }

    // ================= 学期 / 格式化工具 =================

    /**
     * 学年学期下拉：8 月及以后算新学年第一学期。返回当前学年与上一学年共 4 项，
     * 顺序与 Android `JwParser.termOptions()` 一致（最近的排最前）。
     * 年/月由调用方传入，避免 :shared 依赖平台时钟。
     */
    fun termOptions(year: Int, month: Int): List<JwTerm> {
        val startYear = if (month >= 8) year else year - 1
        val out = ArrayList<JwTerm>()
        var yy = startYear
        while (yy >= startYear - 1) {
            out.add(JwTerm(yy.toString(), "3", "$yy-${yy + 1} 学年 第1学期"))
            out.add(JwTerm(yy.toString(), "12", "$yy-${yy + 1} 学年 第2学期"))
            yy--
        }
        return out
    }

    /** 学期名（如 "2026-2027 学年 第1学期"）能否匹配某个选项，用于优先同步当前学期。 */
    fun matchesSemesterName(term: JwTerm, semesterName: String): Boolean {
        val first = term.label.substringBefore(" ")
        val rest = term.label.substringAfter(" ", "")
        if (first.isEmpty() || rest.isEmpty()) return false
        return semesterName.contains(first) && semesterName.contains(rest)
    }

    /** 学期展示文案：xnm=2026, xqm=3 → "2026-2027 学年 第1学期"。 */
    fun termLabel(xnm: String, xqm: String): String {
        val y = xnm.toIntOrNull() ?: return "$xnm 学年 第$xqm 学期"
        val name = when (xqm) {
            "3", "1" -> "第1学期"
            "12", "2" -> "第2学期"
            else -> "第$xqm 学期"
        }
        return "$y-${y + 1} 学年 $name"
    }

    /** 从任意含年/月/日的文本里取第一个日期并规范成 yyyy-MM-dd；取不到或越界返回 ""。 */
    fun normalizeDate(raw: String): String {
        val m = Regex("(\\d{4})\\D+(\\d{1,2})\\D+(\\d{1,2})").find(raw) ?: return ""
        val y = m.groupValues[1].toInt()
        val mo = m.groupValues[2].toInt()
        val d = m.groupValues[3].toInt()
        if (mo < 1 || mo > 12 || d < 1 || d > 31) return ""
        return pad(y, 4) + "-" + pad(mo, 2) + "-" + pad(d, 2)
    }

    /** "9:5" / "09:05" → "09:05"；非法返回 ""。 */
    fun normalizeTime(raw: String): String {
        val m = Regex("(\\d{1,2}):(\\d{2})").find(raw) ?: return ""
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        if (h < 0 || h > 23 || min < 0 || min > 59) return ""
        return pad(h, 2) + ":" + pad(min, 2)
    }

    /** 周次位掩码（空教室 zcd 参数）：第 N 周 → bit (N-1)，1..30。 */
    fun weekMask(week: Int): Long = if (week >= 1 && week <= 30) 1L shl (week - 1) else 0L

    /** 节次位掩码（空教室 jcd 参数）：第 N 节 → bit (N-1)，1..10。 */
    fun periodMask(periods: Collection<Int>): Long {
        var mask = 0L
        for (p in periods) {
            if (p >= 1 && p <= 10) mask = mask or (1L shl (p - 1))
        }
        return mask
    }

    /** 由周次位掩码反推第一周（bit0 → 1）；全 0 返回 1。 */
    fun firstWeekFromMask(mask: Long): Int {
        for (i in 0 until 30) {
            if ((mask shr i) and 1L == 1L) return i + 1
        }
        return 1
    }

    /** 考试结束时间缺省时补 +2h；跨零点回绕。 */
    fun endPlusHours(start: String, hours: Int): String {
        val m = Regex("(\\d{1,2}):(\\d{2})").find(start) ?: return start
        val total = (m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt() + hours * 60) % (24 * 60)
        val normalized = if (total < 0) total + 24 * 60 else total
        return pad(normalized / 60, 2) + ":" + pad(normalized % 60, 2)
    }

    // ================= 成绩聚合（排序 / 分组 / 汇总） =================

    /** 成绩可参与加权计算的数值分；"优秀/合格" 等非数字返回 null。 */
    fun numericScore(score: String): Double? {
        val v = score.trim()
        if (v.isEmpty()) return null
        val d = v.toDoubleOrNull() ?: return null
        if (d.isNaN() || d.isInfinite()) return null
        return d
    }

    /** 是否及格：数值 ≥ 60；五级制「优秀/良好/中等/及格/合格/通过」算过。无法判断返回 null。 */
    fun gradePassed(score: String): Boolean? {
        val v = score.trim()
        if (v.isEmpty()) return null
        val d = numericScore(v)
        if (d != null) return d >= 60.0
        if (v == "优秀" || v == "良好" || v == "中等" || v == "及格") return true
        if (v == "合格" || v == "通过" || v == "P") return true
        if (v == "不合格" || v == "不及格" || v == "不通过" || v == "F") return false
        if (v.contains("不及格") || v.contains("不合格")) return false
        return null
    }

    /**
     * 成绩排序：默认按课程名排序（同一门课的重修记录相邻）；[byScore] 为真时按数值分降序、
     * 非数值分排末尾，同分再按课程名。
     */
    fun sortGrades(rows: List<JwGradeRow>, byScore: Boolean): List<JwGradeRow> {
        if (rows.size < 2) return rows
        return if (byScore) {
            rows.sortedWith(
                compareByDescending<JwGradeRow> { numericScore(it.score) ?: -1.0 }
                    .thenBy { it.name },
            )
        } else {
            rows.sortedWith(compareBy { it.name })
        }
    }

    /**
     * 学期分组：按学期文本首次出现的顺序分组，组内保持传入顺序；
     * 学年学期为空的行归入「学期未标注」。
     */
    fun groupGradesByTerm(rows: List<JwGradeRow>): List<Pair<String, List<JwGradeRow>>> {
        val order = ArrayList<String>()
        val map = LinkedHashMap<String, MutableList<JwGradeRow>>()
        for (row in rows) {
            val key = if (row.term.isEmpty()) "学期未标注" else row.term
            val bucket = map[key]
            if (bucket == null) {
                val created = ArrayList<JwGradeRow>()
                created.add(row)
                map[key] = created
                order.add(key)
            } else {
                bucket.add(row)
            }
        }
        val out = ArrayList<Pair<String, List<JwGradeRow>>>()
        for (key in order) {
            out.add(Pair(key, map[key]?.toList() ?: emptyList<JwGradeRow>()))
        }
        return out
    }

    /** 成绩汇总：门数、学分合计、加权均分、平均绩点、及格数。 */
    data class GradeSummary(
        val count: Int,
        val credits: Double,
        val weightedAverage: Double,
        val averageGpa: Double,
        val passed: Int,
    )

    /**
     * 与 Android `GradesScreen` 同一口径：
     *  - 加权均分 = Σ(数值分 × 学分) / Σ学分；学分全为 0 时退化成数值分平均。
     *  - 平均绩点 = 有 jd 的行的算术平均；无数据时为 0。
     */
    fun summarizeGrades(rows: List<JwGradeRow>): GradeSummary {
        var credits = 0.0
        var weighted = 0.0
        var numericSum = 0.0
        var numericCount = 0
        var gpaSum = 0.0
        var gpaCount = 0
        var passed = 0
        for (row in rows) {
            val credit = row.credit.toDoubleOrNull() ?: 0.0
            credits += credit
            val score = numericScore(row.score)
            if (score != null) {
                numericSum += score
                numericCount++
                weighted += score * credit
            }
            val gpa = row.gpa.toDoubleOrNull()
            if (gpa != null && !gpa.isNaN() && !gpa.isInfinite()) {
                gpaSum += gpa
                gpaCount++
            }
            if (gradePassed(row.score) == true) passed++
        }
        var avg = 0.0
        if (credits > 0.0) avg = weighted / credits else if (numericCount > 0) avg = numericSum / numericCount
        if (avg.isNaN() || avg.isInfinite()) avg = 0.0
        var gpaAvg = if (gpaCount > 0) gpaSum / gpaCount else 0.0
        if (gpaAvg.isNaN() || gpaAvg.isInfinite()) gpaAvg = 0.0
        return GradeSummary(rows.size, credits, avg, gpaAvg, passed)
    }

    // ================= 考试排序 / 分组 =================

    /** 考试排序：日期 + 开始时间升序，同时间按课程名；无日期的排最后。 */
    fun sortExams(rows: List<JwExamRow>): List<JwExamRow> =
        rows.sortedWith(
            compareBy<JwExamRow>({ if (it.date.isEmpty()) "9999-99-99" else it.date }, { it.start }, { it.name }),
        )

    /** 把考试分成「未开考 / 已结束」两组（today=yyyy-MM-dd，nowTime=HH:mm），组内按时间升序。 */
    fun splitExamsByTime(rows: List<JwExamRow>, today: String, nowTime: String): Pair<List<JwExamRow>, List<JwExamRow>> {
        val upcoming = ArrayList<JwExamRow>()
        val past = ArrayList<JwExamRow>()
        for (row in sortExams(rows)) {
            val ended = row.date < today || (row.date == today && row.start < nowTime)
            if (ended) past.add(row) else upcoming.add(row)
        }
        return Pair(upcoming, past)
    }

    // ================= 滑块位移识别（生成 iOS 与 Android 同一答案） =================

    /**
     * 滑块期望横向位移：拼图块里 alpha > 128 的像素，落在底图目标色 (113,123,143) 附近的命中比例，
     * 取分数最高的 3 个候选 dx 求平均并四舍五入，与 Android `JwClient.solveAuto` 一致。
     *
     * @param background 底图 ARGB 像素（行优先，长度 ≥ bgWidth × bgHeight）
     * @param jigsaw 拼图块 ARGB 像素（行优先，长度 ≥ jigWidth × jigHeight）
     */
    fun solveSlideOffset(
        background: IntArray,
        bgWidth: Int,
        bgHeight: Int,
        jigsaw: IntArray,
        jigWidth: Int,
        jigHeight: Int,
    ): Int? = solveSlideOffsetInternalArea(background, bgWidth, bgHeight, jigsaw, jigWidth, jigHeight, SLIDE_TARGET_RGB)

    /** 滑块目标色默认值 (113,123,143)：底图缺口处的 RGB，与 Android 实现保持一致。 */
    private val SLIDE_TARGET_RGB: IntArray get() = intArrayOf(113, 123, 143)

    /** 与 [solveSlideOffset] 相同，但内部区域取 47×47 正方形（与 iOS 端服务端裁剪尺寸一致）。 */
    fun solveSlideOffsetInternalArea(
        background: IntArray,
        bgWidth: Int,
        bgHeight: Int,
        jigsaw: IntArray,
        jigWidth: Int,
        jigHeight: Int,
        targetRgb: IntArray,
    ): Int? = solveSlideOffsetForTarget(background, bgWidth, bgHeight, jigsaw, jigWidth, jigHeight, targetRgb, true)

    /**
     * 与 [solveSlideOffset] 相同，但目标色由调用方给出（顺序 r,g,b）。
     * 真实底图的缺口像素不一定精确落在默认色上，iOS 端可先用默认值、失败再换色重试。
     *
     * 候选 dx 的上限沿用 Android 的 `bgWidth - 47`（内部区域宽度），不使用拼图块自身宽度。
     */
    fun solveSlideOffsetForTarget(
        background: IntArray,
        bgWidth: Int,
        bgHeight: Int,
        jigsaw: IntArray,
        jigWidth: Int,
        jigHeight: Int,
        targetRgb: IntArray,
    ): Int? = solveSlideOffsetForTarget(background, bgWidth, bgHeight, jigsaw, jigWidth, jigHeight, targetRgb, false)

    /**
     * 与 [solveSlideOffset] 相同，但目标色由调用方给出（顺序 r,g,b）。
     * 真实底图的缺口像素不一定精确落在默认色上，iOS 端可先用默认值、失败再换色重试。
     *
     * 候选 dx 的上限沿用 Android 的 `bgWidth - 47`（内部区域宽度），不使用拼图块自身宽度。
     *
     * @param internalArea 为 true 时只对内部 47×47 正方形区域取样（Android 的解法）；
     *   为 false 时对整块拼图取样（兼容旧调用，iOS 侧新代码请用 true）。
     */
    fun solveSlideOffsetForTarget(
        background: IntArray,
        bgWidth: Int,
        bgHeight: Int,
        jigsaw: IntArray,
        jigWidth: Int,
        jigHeight: Int,
        targetRgb: IntArray,
        internalArea: Boolean,
    ): Int? {
        if (bgWidth <= 0 || bgHeight <= 0 || jigWidth <= 0 || jigHeight <= 0) return null
        if (background.size < bgWidth * bgHeight || jigsaw.size < jigWidth * jigHeight) return null
        val targetR = targetRgb.getOrNull(0) ?: 113
        val targetG = targetRgb.getOrNull(1) ?: 123
        val targetB = targetRgb.getOrNull(2) ?: 143
        val xs = ArrayList<Int>()
        val ys = ArrayList<Int>()
        for (y in 0 until jigHeight) {
            for (x in 0 until jigWidth) {
                val alpha = (jigsaw[y * jigWidth + x] ushr 24) and 0xFF
                if (alpha > 128) {
                    // Android 只解内部 47×47 正方形：拼图块右侧是透明羽化边，参与打分反而引入干扰。
                    if (internalArea && (x >= INTERNAL_AREA || y >= INTERNAL_AREA)) continue
                    xs.add(x)
                    ys.add(y)
                }
            }
        }
        if (xs.isEmpty()) return null
        // maxDx 固定按内部区域 47 计算：Android 的 `(w - 47).coerceAtLeast(0)` 用的是内部区域宽度，
        // 不是拼图块自身的宽度；服务端给 300 宽底图时上限就是 253。
        val maxDx = if (bgWidth - INTERNAL_AREA > 0) bgWidth - INTERNAL_AREA else 0
        val scores = ArrayList<Double>(maxDx + 1)
        val dxs = ArrayList<Int>(maxDx + 1)
        for (dx in 0..maxDx) {
            var hit = 0
            var n = 0
            for (i in xs.indices) {
                val x = dx + xs[i]
                if (x >= bgWidth) continue
                val y = ys[i]
                if (y >= bgHeight) continue
                val c = background[y * bgWidth + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val diff = absInt(r - targetR) + absInt(g - targetG) + absInt(b - targetB)
                if (diff < 45) hit++
                n++
            }
            if (n != 0) scores.add(hit.toDouble() / n)
            else scores.add(0.0)
            dxs.add(dx)
        }
        // 分数降序；同分时取更大的 dx（对应 Android 的 thenByDescending）。
        // 这里必须显式构造 List 再排序：直接在 IntRange 上调 sortedWith 会命中
        // IntRange 的箱型计数排序重载，按 dx 本身排序而不是按比较器，结果完全错误。
        val indices = ArrayList<Int>(dxs.size)
        for (i in dxs.indices) indices.add(i)
        indices.sortWith(
            Comparator { a, b ->
                val byScore = scores[b].compareTo(scores[a])
                if (byScore != 0) byScore else dxs[b].compareTo(dxs[a])
            },
        )
        if (indices.isEmpty()) return null
        var take = 3
        if (indices.size < take) take = indices.size
        var sum = 0
        for (k in 0 until take) sum += dxs[indices[k]]
        // 四舍五入到整数（等价 Android 的 roundToInt；dx 恒非负，可以 +0.5 后截断）
        val avg = sum.toDouble() / take
        var result = (avg + 0.5).toInt()
        if (result < 0) result = 0
        if (result > maxDx) result = maxDx
        return result
    }

    // ================= 内部工具 =================

    private fun absInt(v: Int): Int = if (v < 0) -v else v

    /** 滑块内部区域边长：Android 只解 47×47 的正方形，服务端底图 300×150。 */
    private const val INTERNAL_AREA: Int = 47

    private fun pad(v: Int, width: Int): String {
        var s = v.toString()
        while (s.length < width) s = "0$s"
        return s
    }

    private fun numbers(raw: String): List<Int> {
        val out = ArrayList<Int>()
        for (m in Regex("\\d+").findAll(raw)) {
            val v = m.value.toIntOrNull()
            if (v != null) out.add(v)
        }
        return out
    }

    private fun parseObject(json: String): Map<*, *>? {
        val trimmed = json.trim()
        if (trimmed.isEmpty() || !trimmed.startsWith("{")) return null
        return try {
            MiniJson.parse(trimmed) as? Map<*, *>
        } catch (e: Throwable) {
            null
        }
    }

    /** 取字符串字段并 trim；数字按文本处理，null/对象/数组视为空串（对齐 org.json 的 optString）。 */
    private fun str(o: Map<*, *>, key: String): String {
        val v = o[key] ?: return ""
        if (v is String) return v.trim()
        if (v is Double) {
            val text = if (v % 1.0 == 0.0 && v > -9.0e15 && v < 9.0e15) v.toLong().toString() else v.toString()
            return text.trim()
        }
        if (v is Boolean) return v.toString()
        return ""
    }
}
