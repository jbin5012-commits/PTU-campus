package com.ptu.campus.shared.jw

/**
 * 绩点同步计算引擎（纯逻辑，放 :shared 以便 Android 单测在 JVM 上直跑，iOS 也编译进 framework）。
 *
 * 为什么要在 App 里「重算」而不是直接用教务的 `jd`：
 *  1. 教务接口对五级制课程（优秀/良好/中等/及格/不及格）不返回 `jd`，图表里的「总绩点」
 *     只剩有 jd 的那几门课的算术平均，学分权重被抹平，数字会明显偏高或偏低；
 *  2. 原来的口径是 `grades.mapNotNull { jd }.average()`——纯算术平均，不是学分加权绩点，
 *     而且没有 jd 时直接掉到 0.0，看起来像「挂科清零」；
 *  3. 用户可能想按别的标准看（学校 4.0 制 / 通用 5.0 制 / 百分制加权），需要可切换。
 *
 * 所以这里做三件事：按可配置的档位表把每门课换算成绩点 → 学分加权汇总（含学期拆分）
 * → 与教务自己的 `jd` 做加权对比，给出差值，让页面能写「按本校 4.0 制重算 3.52（教务 3.48，差 +0.04）」。
 *
 * 全部函数都是确定性的，任何输入都不会抛异常：坏数据只会变成「无法评分」的行。
 */
object GpaCalculator {

    // ---------------- 计算模式 ----------------

    /**
     * 绩点算法。
     *
     * [School4] 是正态教务（莆田学院）现行的 4.0 制档位；[Generic5] 是国内高校常见的
     * 5.0 制（每 10 分 1 分、不及格也有绩点），只在用户确认自己学校用 5.0 制时才算；
     * [PercentWeight] 不算绩点，直接输出学分加权平均分——教务处公示「加权均分」时才用得上。
     */
    enum class Mode(val label: String, val short: String) {
        // 注意：中文串用码点拼——Windows 上的 Gradle 在非 UTF-8 代码页环境里会把源文件里的
        // 中文字面量读坏（见 JwImportJsonTest.kt 末尾的约定），码点构造在任意机器上都对。
        School4("\u672C\u6821 4.0 \u5236", "4.0"),
        Generic5("\u901A\u7528 5.0 \u5236", "5.0"),
        PercentWeight("\u767E\u5206\u5236\u52A0\u6743", "\u767E\u5206"),
        ;

        /** 该模式是否输出绩点（[PercentWeight] 输出的是均分，不是绩点）。 */
        val isGpa: Boolean get() = this != PercentWeight
    }

    // ---------------- 档位模型 ----------------

    /** 一条档位：(分数下限, 绩点)。下限按「≥ 该分」判定，表按降序扫描。 */
    data class Band(val minScore: Double, val gpa: Double)

    /**
     * 五级制等第的**等效百分制**，用于 [PercentWeight] 的加权均分。
     * 默认 优秀=95 / 良好=85 / 中等=75 / 及格=65 / 不及格=50：
     * 不及格取 50 而不是 0，是因为它表示「该区间中位」；挂科本身已由档位表换成 0 绩点，
     * 均分里再记 0 会把整学期压塌，与教务「五级制不参与绩点」的实际口径更接近。
     * 「合格/通过」按及格档计分，兼容只给两档（合格/不合格）的专业。
     *
     * 位置很关键：它被 [Rule] 的默认参数引用，而 [School4] 又在 object 初始化时就构造 [Rule]。
     * Kotlin 的 object 属性按声明顺序初始化，若把它放在 [School4] 之后，`<clinit>` 里
     * 求默认参数时它还是 null，会抛 `NullPointerException: Parameter specified as non-null is null:
     * ... GpaCalculator$Rule.<init>, parameter levelScores`，整个 object 初始化失败
     * （症状是后续所有调用都变成 `NoClassDefFoundError: Could not initialize class`）。
     * 所以它必须声明在第一个 [Rule] 构造之前。
     */
    val DEFAULT_LEVEL_SCORES: Map<String, Double> = mapOf(
        "\u4F18\u79C0" to 95.0, // 优秀
        "\u826F\u597D" to 85.0, // 良好
        "\u4E2D\u7B49" to 75.0, // 中等
        "\u53CA\u683C" to 65.0, // 及格
        "\u4E0D\u53CA\u683C" to 50.0, // 不及格
        "\u4E0D\u5408\u683C" to 50.0, // 不合格
        "\u5408\u683C" to 65.0, // 合格
        "\u901A\u8FC7" to 65.0, // 通过
        "\u4E0D\u901A\u8FC7" to 50.0, // 不通过
    )

    /**
     * 一套绩点规则。
     *
     * @param mode 算法（决定档位表与是否需要加权均分）
     * @param bands 分数档位，按 [Band.minScore] 降序；低于最后一档下限的一律 0（挂科）
     * @param levelScores 五级制等第 → 等效百分制分数（只用于 [PercentWeight] 的加权均分）
     * @param levelGpas 五级制等第 → 绩点（4.0/5.0 制下可直接给；不填时由 [levelScores] 查档位表导出）
     */
    data class Rule(
        val mode: Mode,
        val bands: List<Band>,
        val levelScores: Map<String, Double> = DEFAULT_LEVEL_SCORES,
        val levelGpas: Map<String, Double> = emptyMap(),
    ) {
        /** 分数 → 绩点；查不到档位时返回 0（不及格区间），不返回 null，避免把挂科算成「缺数据」。 */
        fun gpaForScore(score: Double): Double {
            if (score.isNaN() || score.isInfinite()) return 0.0
            for (b in bands) {
                if (score >= b.minScore) return b.gpa
            }
            return 0.0
        }

        /** 五级制等第（已 trim）→ 绩点；未知等第返回 null。 */
        fun gpaForLevel(level: String): Double? {
            val hit = levelGpas[level]
            if (hit != null) return hit
            val score = levelScores[level] ?: return null
            return gpaForScore(score)
        }
    }

    /** 学校 4.0 制：90-100⇒4.0，85-89⇒3.7，82-84⇒3.3，78-81⇒3.0，75-77⇒2.7，72-74⇒2.3，68-71⇒2.0，64-67⇒1.5，60-63⇒1.0，<60⇒0。 */
    val School4: Rule = Rule(
        mode = Mode.School4,
        bands = listOf(
            Band(90.0, 4.0),
            Band(85.0, 3.7),
            Band(82.0, 3.3),
            Band(78.0, 3.0),
            Band(75.0, 2.7),
            Band(72.0, 2.3),
            Band(68.0, 2.0),
            Band(64.0, 1.5),
            Band(60.0, 1.0),
            Band(0.0, 0.0),
        ),
    )

    /**
     * 通用 5.0 制：每 10 分 1 分（90-100⇒5.0，80-89⇒4.0，70-79⇒3.0，65-69⇒2.0，60-64⇒1.0，<60⇒0）。
     * 与 4.0 制分开维护：两表边界不同，学校改口径时只需改一处。
     */
    val Generic5: Rule = Rule(
        mode = Mode.Generic5,
        bands = listOf(
            Band(90.0, 5.0),
            Band(80.0, 4.0),
            Band(70.0, 3.0),
            Band(65.0, 2.0),
            Band(60.0, 1.0),
            Band(0.0, 0.0),
        ),
    )

    /**
     * 百分制加权：不算绩点，输出 Σ(等效分×学分)/Σ学分。
     * 档位表留一条恒等档（0⇒0），让「分数⇒成绩」的换算在 [scoreToGpa] 里走同一条分支。
     */
    val PercentWeight: Rule = Rule(
        mode = Mode.PercentWeight,
        bands = listOf(Band(0.0, 0.0)),
    )

    /** 默认规则：学校 4.0 制（落盘默认值也是这个）。 */
    val DEFAULT: Rule get() = School4

    /** 规则 key → Rule，用来把用户选择落盘 / 还原；未知 key 一律回落到 4.0 制（不抛异常）。 */
    fun ruleFor(key: String): Rule = when (key.trim().lowercase()) {
        "school4", "4", "4.0" -> School4
        "generic5", "5", "5.0" -> Generic5
        "percent", "100" -> PercentWeight
        else -> School4
    }

    /** Rule → 落盘 key。 */
    fun keyOf(rule: Rule): String = when (rule.mode) {
        Mode.School4 -> "school4"
        Mode.Generic5 -> "generic5"
        Mode.PercentWeight -> "percent"
    }

    /** 可切换的规则列表（UI 的顺序）。 */
    val RULES: List<Rule> get() = listOf(School4, Generic5, PercentWeight)

    /** 该规则下「理论满分」：4.0 制 4.0，5.0 制 5.0，百分制 100。 */
    fun scale(rule: Rule): Double = when (rule.mode) {
        Mode.School4 -> 4.0
        Mode.Generic5 -> 5.0
        Mode.PercentWeight -> 100.0
    }

    // ---------------- 汇总模型 ----------------

    /**
     * 一门课在一次计算中的结果。
     *
     * @param eScore 参与计算的等效百分制分数（数字分原样；五级制查等第表；缺考/无成绩为 null）
     * @param gpa 按规则算出的绩点（[Mode.PercentWeight] 下等于 [eScore]）
     * @param serverGpa 教务返回的 jd（解析不出为 null）
     * @param retakeKept 同一课程号有多条记录时，这条是否被「取最高分」选中
     * @param skipReason 无法参与计算的展示文案（缺考 / 缓考 / 无成绩 / 无法评分 / 无学分），能算时为 ""
     */
    data class Course(
        val row: JwGradeRow,
        val credit: Double,
        val eScore: Double?,
        val gpa: Double?,
        val serverGpa: Double?,
        val retakeKept: Boolean,
        val skipReason: String,
        val excluded: Boolean,
    ) {
        val name: String get() = row.name
        val rawScore: String get() = row.score
        val term: String get() = row.term
        val noCredit: Boolean get() = credit <= 0.0

        /** 是否计入加权分母：有分、有学分、且没被重修去重挤掉。 */
        val counted: Boolean get() = gpa != null && credit > 0.0 && !excluded
    }

    /** 一个区间（全体或某学期）的聚合结果。 */
    data class Bucket(
        /** 加权值（[Mode.PercentWeight] 下是加权均分）；无有效数据为 null */
        val gpa: Double?,
        /** 学分权重为零时的退化值：绩点算术平均；同样无数据为 null */
        val mean: Double?,
        val credits: Double,
        val passedCredits: Double,
        /** 本口径下与 [passedCredits] 相同：未及格不计入。留独立字段是为了 UI 文案「已获得学分」。 */
        val earnedCredits: Double,
        val counted: Int,
        val passed: Int,
        val failed: Int,
        /** 因缺学分只能进均分、不能进加权的门数 */
        val noCreditCount: Int,
    ) {
        val isEmpty: Boolean get() = counted == 0
    }

    /** 单学期拆分；[courses] 与报告同序。 */
    data class Term(val name: String, val bucket: Bucket, val courses: List<Course>)

    /**
     * 与教务 `jd` 的对比。
     *
     * @param serverGpa Σ(jd×学分)/Σ学分（只统计有 jd 且学分 > 0 的行）；无 jd 时 null
     * @param delta 重算值 − 教务值；任一侧缺失时 null
     * @param agrees 差值是否小到可认为「一致」（|delta| ≤ 0.005，两位小数下的半个单位）
     */
    data class Match(val serverGpa: Double?, val delta: Double?, val agrees: Boolean)

    /**
     * 一次完整计算结果。
     *
     * @param overall 全体汇总（只有本学期时也就是「总绩点」）
     * @param terms 按学期拆分，顺序沿用 [JwParse.groupGradesByTerm]（首次出现顺序）
     * @param courses 每门课一行，顺序同入参（含被重修去重挤掉的行，便于在明细里解释原因）
     * @param unscored 无法评分且**未被去重挤掉**的行数（UI 用来在表头提示「N 门未计入」）
     */
    data class Report(
        val rule: Rule,
        val overall: Bucket,
        val terms: List<Term>,
        val courses: List<Course>,
        val match: Match,
        val unscored: Int,
    ) {
        /** 展示位数用：4.0 / 5.0 / 100。 */
        val scale: Double get() = GpaCalculator.scale(rule)

        /** 是否有任何可计算的课程。 */
        val isEmpty: Boolean get() = overall.isEmpty

        /** 该课程是否被重修去重挤掉（供 UI 标灰）。 */
        fun isDropped(c: Course): Boolean = c.excluded
    }

    // ---------------- 入口 ----------------

    /**
     * 计算入口：永远不会抛异常。空列表 → 全 null 的合法报告（UI 不需要额外判空分支）。
     *
     * 重跑去重规则：`code` 非空且重复时，保留**等效分最高**的那条计入汇总，其余标记
     * [Course.excluded] 只在明细里展示。这样同一门课重修两次不会把学分算进分母两次。
     * `code` 为空的行无法判定是否同一门，各自独立计入。
     */
    fun compute(rows: List<JwGradeRow>, rule: Rule = School4): Report {
        val safeRows = rows
        val best = HashMap<String, Int>()
        for (i in safeRows.indices) {
            val code = safeRows[i].code.trim()
            if (code.isEmpty()) continue
            val prev = best[code]
            if (prev == null) {
                best[code] = i
                continue
            }
            val curScore = effectiveScore(safeRows[i], rule)
            val prevScore = effectiveScore(safeRows[prev], rule)
            if (curScore != null && (prevScore == null || curScore > prevScore)) best[code] = i
        }
        val courses = ArrayList<Course>(safeRows.size)
        for (i in safeRows.indices) {
            val row = safeRows[i]
            val code = row.code.trim()
            val credit = validCredit(row.credit)
            val eScore = effectiveScore(row, rule)
            val gpa = if (eScore == null) null else scoreToGpa(eScore, rule)
            val kept = code.isEmpty() || best[code] == i
            val skip = when {
                eScore == null -> unscoredReason(row.score)
                credit <= 0.0 -> "\u65E0\u5B66\u5206" // 无学分
                else -> ""
            }
            courses.add(
                Course(
                    row = row,
                    credit = credit,
                    eScore = eScore,
                    gpa = gpa,
                    serverGpa = finiteOrNull(row.gpa),
                    retakeKept = !code.isEmpty() && kept,
                    skipReason = skip,
                    excluded = !kept,
                ),
            )
        }
        val overall = aggregate(courses)
        // 学期拆分直接复用 JwParse.groupGradesByTerm：它的分组键与顺序就是页面一直用的口径，
        // 在这里重写一遍只会让「学期未标注」这类兜底与列表页漂移。
        // courses 与 safeRows 一一对应、顺序相同（上面那个循环就是按下标建的），
        // groupGradesByTerm 又保持输入顺序，因此只要游标推进即可切出每学期的课程，
        // 不必用 id/name/score 拼字符串再去匹配——那样既慢，也会在两门同名同分不同课程号时错配。
        val terms = ArrayList<Term>()
        var cursor = 0
        for ((name, group) in JwParse.groupGradesByTerm(safeRows)) {
            val slice = ArrayList<Course>(group.size)
            for (j in group.indices) {
                if (cursor < courses.size) slice.add(courses[cursor])
                cursor++
            }
            terms.add(Term(name, aggregate(slice), slice))
        }
        val server = serverWeighted(courses)
        val recomputed = overall.gpa
        return Report(
            rule = rule,
            overall = overall,
            terms = terms,
            courses = courses,
            match = Match(server, delta(recomputed, server), agrees(recomputed, server)),
            unscored = courses.count { it.eScore == null && !it.excluded },
        )
    }

    /** 单门课按规则换算成绩点；无法评分返回 null。百分制模式返回分数本身。 */
    fun scoreToGpa(eScore: Double, rule: Rule): Double {
        if (eScore.isNaN() || eScore.isInfinite()) return 0.0
        if (rule.mode == Mode.PercentWeight) return eScore
        return rule.gpaForScore(eScore)
    }

    /**
     * 把一行的原始成绩换算成等效百分制分数。
     *
     * 判定顺序：纯数字（"95" / "95.0" 都能过 `toDoubleOrNull`）→ 等第（优秀…）→ null。
     * 注意「缺考」「缓考」不在等第表里，会自然落到 null，由 [unscoredReason] 给出文案。
     */
    fun effectiveScore(row: JwGradeRow, rule: Rule = School4): Double? {
        val raw = row.score.trim()
        if (raw.isEmpty()) return null
        val num = raw.toDoubleOrNull()
        if (num != null) return if (num.isNaN() || num.isInfinite()) null else num
        return rule.levelScores[raw] ?: DEFAULT_LEVEL_SCORES[raw]
    }

    /** 无法评分时的展示文案：区分「缺考/缓考」这样的明确状态与「无成绩」这样的数据缺失。 */
    fun unscoredReason(raw: String): String {
        val v = raw.trim()
        if (v.isEmpty()) return "\u65E0\u6210\u7EE9" // 无成绩
        if (v.contains("\u7F3A\u8003")) return "\u7F3A\u8003" // 缺考
        if (v.contains("\u65F7\u8003")) return "\u65F7\u8003" // 旷考
        if (v.contains("\u7F13\u8003")) return "\u7F13\u8003" // 缓考
        if (v.contains("\u514D\u4FEE")) return "\u514D\u4FEE" // 免修
        return "\u65E0\u6CD5\u8BC4\u5206" // 无法评分
    }

    /** 学分文本 → 正数；空白 / 非数字 / 0 / 负 / NaN / ∞ 一律 0.0（相当于「无学分」）。 */
    fun validCredit(raw: String): Double {
        val d = raw.trim().toDoubleOrNull() ?: return 0.0
        if (d.isNaN() || d.isInfinite() || d <= 0.0) return 0.0
        return d
    }

    /** 教务绩点文本 → 有限 Double；坏值 null。 */
    fun finiteOrNull(raw: String): Double? {
        val d = raw.trim().toDoubleOrNull() ?: return null
        if (d.isNaN() || d.isInfinite()) return null
        return d
    }

    /**
     * 聚合：
     *  - 加权值 = Σ(绩点×学分)/Σ学分，只统计 [Course.counted] 的行；
     *  - Σ学分 = 0（全部缺学分）时退化成绩点算术平均，但 [Bucket.noCreditCount] 会提示原因；
     *  - 通过 = 等效分 ≥ 60（与 [JwParse.gradePassed] 的数值口径一致）。
     */
    fun aggregate(courses: List<Course>): Bucket {
        var weightedNum = 0.0
        var weight = 0.0
        var gpaSum = 0.0
        var gpaCount = 0
        var credits = 0.0
        var passedCredits = 0.0
        var passed = 0
        var failed = 0
        var noCredit = 0
        for (c in courses) {
            if (c.excluded) continue
            val g = c.gpa ?: continue
            val ok = c.eScore != null && c.eScore >= 60.0
            gpaSum += g
            gpaCount++
            if (ok) passed++ else failed++
            if (c.credit <= 0.0) {
                noCredit++
                continue
            }
            credits += c.credit
            if (ok) passedCredits += c.credit
            weightedNum += g * c.credit
            weight += c.credit
        }
        return Bucket(
            gpa = sanitize(if (weight > 0.0) weightedNum / weight else if (gpaCount > 0) gpaSum / gpaCount else null),
            mean = sanitize(if (gpaCount > 0) gpaSum / gpaCount else null),
            credits = credits,
            passedCredits = passedCredits,
            earnedCredits = passedCredits,
            counted = gpaCount,
            passed = passed,
            failed = failed,
            noCreditCount = noCredit,
        )
    }

    /** 教务口径加权：Σ(jd×学分)/Σ学分，只统计有 jd 且有学分的行；无数据 null。 */
    fun serverWeighted(courses: List<Course>): Double? {
        var num = 0.0
        var den = 0.0
        for (c in courses) {
            if (c.excluded) continue
            val s = c.serverGpa ?: continue
            if (c.credit <= 0.0) continue
            num += s * c.credit
            den += c.credit
        }
        if (den <= 0.0) return null
        return sanitize(num / den)
    }

    /** 重算值 − 教务值；任一侧非有限值时为 null。 */
    fun delta(recomputed: Double?, server: Double?): Double? {
        if (recomputed == null || server == null) return null
        val d = recomputed - server
        if (d.isNaN() || d.isInfinite()) return null
        return d
    }

    /** |差值| ≤ 0.005 视为一致；任一侧缺失时保守返回 true（不提示偏差，避免默认就报警）。 */
    fun agrees(recomputed: Double?, server: Double?): Boolean {
        val d = delta(recomputed, server) ?: return true
        return if (d < 0) -d <= 0.005 else d <= 0.005
    }

    // ---------------- 内部工具 ----------------

    private fun sanitize(v: Double?): Double? {
        if (v == null) return null
        if (v.isNaN() || v.isInfinite()) return null
        return v
    }
}
