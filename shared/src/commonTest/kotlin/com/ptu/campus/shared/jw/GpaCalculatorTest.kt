package com.ptu.campus.shared.jw

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [GpaCalculator] 的回归测试。
 *
 * 断言写法约定（见 JwImportJsonTest.kt 末尾）：不比较源码里的非 ASCII 字面量与期望值
 * ——Windows + JDK17 + Kotlin 1.9.24 上会把中文字面量读坏。这里等第一律用码点拼字符串。
 */
class GpaCalculatorTest {

    private fun row(
        name: String = "course",
        code: String = "C1",
        credit: String = "3",
        score: String = "90",
        gpa: String = "",
        term: String = "2026-2027 学年 第1学期",
    ): JwGradeRow = JwGradeRow(
        id = "$code-$term",
        name = name,
        code = code,
        credit = credit,
        score = score,
        gpa = gpa,
        category = "",
        nature = "",
        term = term,
        examType = "",
    )

    /** 由码点拼中文字符串：优秀 / 良好 / 中等 / 及格 / 不及格 / 缺考 / 无成绩。 */
    private fun cps(vararg units: Int): String {
        val chars = CharArray(units.size)
        for (i in units.indices) chars[i] = units[i].toChar()
        return chars.concatToString()
    }

    private val lvExcellent = cps(0x4F18, 0x79C0) // 优秀
    private val lvGood = cps(0x826F, 0x597D) // 良好
    private val lvMedium = cps(0x4E2D, 0x7B49) // 中等
    private val lvPass = cps(0x53CA, 0x683C) // 及格
    private val lvFail = cps(0x4E0D, 0x53CA, 0x683C) // 不及格
    private val absent = cps(0x7F3A, 0x8003) // 缺考

    private fun eq(expected: Double, actual: Double?, tol: Double = 1e-9) {
        assertNotNull(actual, "expected $expected but was null")
        assertTrue(
            (if (actual - expected < 0) -(actual - expected) else actual - expected) <= tol,
            "expected $expected but was $actual",
        )
    }

    // ---------------- 档位表 ----------------

    @Test
    fun bandTableMatchesSpec() {
        val r = GpaCalculator.School4
        eq(4.0, r.gpaForScore(90.0))
        eq(4.0, r.gpaForScore(100.0))
        eq(3.7, r.gpaForScore(89.0))
        eq(3.7, r.gpaForScore(85.0))
        eq(3.3, r.gpaForScore(84.0))
        eq(3.3, r.gpaForScore(82.0))
        eq(3.0, r.gpaForScore(81.0))
        eq(3.0, r.gpaForScore(78.0))
        eq(2.7, r.gpaForScore(77.0))
        eq(2.7, r.gpaForScore(75.0))
        eq(2.3, r.gpaForScore(74.0))
        eq(2.3, r.gpaForScore(72.0))
        eq(2.0, r.gpaForScore(71.0))
        eq(2.0, r.gpaForScore(68.0))
        eq(1.5, r.gpaForScore(67.0))
        eq(1.5, r.gpaForScore(64.0))
        eq(1.0, r.gpaForScore(63.0))
        eq(1.0, r.gpaForScore(60.0))
        eq(0.0, r.gpaForScore(59.9))
        eq(0.0, r.gpaForScore(0.0))
    }

    @Test
    fun fivePointTable() {
        val r = GpaCalculator.Generic5
        eq(5.0, r.gpaForScore(91.0))
        eq(4.0, r.gpaForScore(85.0))
        eq(3.0, r.gpaForScore(75.0))
        eq(2.0, r.gpaForScore(66.0))
        eq(1.0, r.gpaForScore(60.0))
        eq(0.0, r.gpaForScore(59.0))
    }

    // ---------------- 加权 vs 算术 ----------------

    @Test
    fun creditWeightedDiffersFromUnweightedMean() {
        // 4 学分 90 分(4.0) + 1 学分 60 分(1.0)：加权 (4*4+1*1)/5 = 3.4，算术 (4+1)/2 = 2.5
        val rows = listOf(
            row(code = "A", credit = "4", score = "90"),
            row(code = "B", credit = "1", score = "60"),
        )
        val rep = GpaCalculator.compute(rows)
        eq(3.4, rep.overall.gpa)
        eq(2.5, rep.overall.mean)
        eq(5.0, rep.overall.credits)
        assertEquals(2, rep.overall.counted)
        assertEquals(2, rep.overall.passed)
        assertEquals(0, rep.overall.failed)
    }

    @Test
    fun failedCourseCountsInGpaButNotInPassedCredits() {
        val rows = listOf(
            row(code = "A", credit = "3", score = "85"),
            row(code = "B", credit = "2", score = "50"),
        )
        val rep = GpaCalculator.compute(rows)
        eq((3.7 * 3 + 0.0 * 2) / 5.0, rep.overall.gpa)
        eq(3.0, rep.overall.passedCredits)
        eq(3.0, rep.overall.earnedCredits)
        assertEquals(1, rep.overall.passed)
        assertEquals(1, rep.overall.failed)
    }

    // ---------------- 三种模式 ----------------

    @Test
    fun percentWeightModeReturnsWeightedAverageScore() {
        val rows = listOf(
            row(code = "A", credit = "3", score = "90"),
            row(code = "B", credit = "1", score = "70"),
        )
        val rep = GpaCalculator.compute(rows, GpaCalculator.PercentWeight)
        eq((90.0 * 3 + 70.0) / 4.0, rep.overall.gpa)
        eq(100.0, rep.scale)
    }

    @Test
    fun fivePointModeIsUsedWhenSelected() {
        val rows = listOf(row(code = "A", credit = "1", score = "85"))
        eq(3.7, GpaCalculator.compute(rows, GpaCalculator.School4).overall.gpa)
        eq(4.0, GpaCalculator.compute(rows, GpaCalculator.Generic5).overall.gpa)
    }

    // ---------------- 五级制 ----------------

    @Test
    fun fiveLevelMappingUsesScoreEquivalents() {
        val rows = listOf(
            row(code = "A", credit = "1", score = lvExcellent),
            row(code = "B", credit = "1", score = lvGood),
            row(code = "C", credit = "1", score = lvMedium),
            row(code = "D", credit = "1", score = lvPass),
            row(code = "E", credit = "1", score = lvFail),
        )
        val rep = GpaCalculator.compute(rows)
        // 95⇒4.0, 85⇒3.7, 75⇒2.7, 65⇒1.5, 50⇒0
        eq((4.0 + 3.7 + 2.7 + 1.5 + 0.0) / 5.0, rep.overall.gpa)
        assertEquals(5, rep.overall.counted)
        assertEquals(4, rep.overall.passed)

        val pct = GpaCalculator.compute(rows, GpaCalculator.PercentWeight)
        eq((95.0 + 85.0 + 75.0 + 65.0 + 50.0) / 5.0, pct.overall.gpa)
    }

    // ---------------- 学分异常 ----------------

    @Test
    fun blankAndZeroCreditFallBackToMean() {
        val rows = listOf(
            row(code = "A", credit = "", score = "90"),
            row(code = "B", credit = "0", score = "80"),
        )
        val rep = GpaCalculator.compute(rows)
        eq(0.0, rep.overall.credits)
        assertEquals(2, rep.overall.noCreditCount)
        // 没有学分权重 ⇒ 退化成算术平均。90 分⇒4.0，80 分⇒3.0（School4 的 85-89 档是 3.7，
        // 80 落在 78-81 档=3.0），所以是 (4.0 + 3.0)/2 = 3.5，不是 4.0。
        eq(3.5, rep.overall.gpa)
    }

    @Test
    fun negativeAndGarbageCreditTreatedAsZero() {
        val rep = GpaCalculator.compute(listOf(row(code = "A", credit = "-3", score = "90")))
        eq(0.0, rep.overall.credits)
        eq(4.0, rep.overall.gpa)
    }

    // ---------------- 重修去重 ----------------

    @Test
    fun retakeKeepsBestScoreOnlyOnce() {
        val rows = listOf(
            row(code = "PHY", credit = "3", score = "55"),
            row(code = "PHY", credit = "3", score = "88"),
            row(code = "MATH", credit = "4", score = "92"),
        )
        val rep = GpaCalculator.compute(rows)
        assertEquals(3, rep.courses.size)
        assertEquals(1, rep.courses.count { it.excluded })
        eq(3.7, rep.courses[1].gpa) // 88 ⇒ 3.7，是选中的那条
        assertTrue(rep.courses[1].retakeKept)
        // 分母只算一次 3 学分： (3.7*3 + 4.0*4)/7
        eq((3.7 * 3 + 4.0 * 4) / 7.0, rep.overall.gpa)
        eq(7.0, rep.overall.credits)
    }

    @Test
    fun retakeWithBlankCodeIsNotMerged() {
        val rows = listOf(
            row(code = "", credit = "1", score = "60"),
            row(code = "", credit = "1", score = "90"),
        )
        val rep = GpaCalculator.compute(rows)
        assertEquals(0, rep.courses.count { it.excluded })
        eq(2.0, rep.overall.credits)
    }

    // ---------------- 学期拆分 ----------------

    @Test
    fun termBreakdownSumsToOverall() {
        val t1 = "2026-2027 学年 第1学期"
        val t2 = "2026-2027 学年 第2学期"
        val rows = listOf(
            row(code = "A", credit = "2", score = "90", term = t1),
            row(code = "B", credit = "2", score = "80", term = t2),
            row(code = "C", credit = "1", score = "60", term = t2),
        )
        val rep = GpaCalculator.compute(rows)
        assertEquals(2, rep.terms.size)
        assertEquals(t1, rep.terms[0].name)
        eq(4.0, rep.terms[0].bucket.gpa)
        // 80 分落在 School4 的 78-81 档（3.0），不是 4.0；(3.0×2 + 1.0×1)/3 = 7/3。
        eq((3.0 * 2 + 1.0 * 1) / 3.0, rep.terms[1].bucket.gpa)
        eq(rep.overall.credits, rep.terms[0].bucket.credits + rep.terms[1].bucket.credits)
        assertEquals(1, rep.terms[0].courses.size)
        assertEquals(2, rep.terms[1].courses.size)
    }

    @Test
    fun blankTermGoesToUnlabelledBucket() {
        val rep = GpaCalculator.compute(listOf(row(code = "A", score = "90", term = "")))
        assertEquals(1, rep.terms.size)
        assertTrue(rep.terms[0].courses.isNotEmpty())
    }

    // ---------------- 与教务值对比 ----------------

    @Test
    fun deltaAgainstServerJd() {
        val rows = listOf(
            row(code = "A", credit = "3", score = "88", gpa = "3.6"),
            row(code = "B", credit = "1", score = "92", gpa = "4.0"),
        )
        val rep = GpaCalculator.compute(rows)
        eq((3.6 * 3 + 4.0) / 4.0, rep.match.serverGpa)
        eq(rep.overall.gpa!! - rep.match.serverGpa!!, rep.match.delta)
        assertTrue(!rep.match.agrees)
        assertTrue(GpaCalculator.agrees(3.5, 3.504))
        assertTrue(!GpaCalculator.agrees(3.5, 3.52))
    }

    @Test
    fun noServerJdMeansNullServerValue() {
        val rep = GpaCalculator.compute(listOf(row(code = "A", credit = "2", score = lvExcellent)))
        assertNull(rep.match.serverGpa)
        assertNull(rep.match.delta)
        assertTrue(rep.match.agrees)
    }

    // ---------------- 垃圾输入 ----------------

    @Test
    fun garbageInputNeverThrows() {
        val rows = listOf(
            row(code = "A", credit = "abc", score = absent),
            row(code = "B", credit = "NaN", score = ""),
            row(code = "C", credit = "Infinity", score = "NaN"),
            row(code = "D", credit = "2", score = absent, gpa = "NaN"),
            row(code = "E", credit = "2", score = "95.0", gpa = "Infinity"),
            row(code = "F", credit = "2", score = "95"),
        )
        val rep = GpaCalculator.compute(rows)
        assertEquals(6, rep.courses.size)
        // 只有 E(95.0) 与 F(95) 能算；两者 code 不同，各自独立
        assertEquals(2, rep.overall.counted)
        eq(4.0, rep.overall.gpa)
        eq(4.0, rep.overall.mean)
        assertNull(rep.match.serverGpa) // jd 全是 NaN/∞ ⇒ 无有效教务值
        assertEquals(4, rep.unscored)
    }

    @Test
    fun emptyInputProducesEmptyReport() {
        val rep = GpaCalculator.compute(emptyList())
        assertNull(rep.overall.gpa)
        assertNull(rep.overall.mean)
        assertEquals(0, rep.terms.size)
        assertEquals(0, rep.courses.size)
        assertTrue(rep.isEmpty)
    }

    @Test
    fun scoreTextVariantsParseIdentically() {
        eq(95.0, GpaCalculator.effectiveScore(row(score = "95")))
        eq(95.0, GpaCalculator.effectiveScore(row(score = "95.0")))
        eq(95.0, GpaCalculator.effectiveScore(row(score = " 95 ")))
        assertNull(GpaCalculator.effectiveScore(row(score = "")))
        assertNull(GpaCalculator.effectiveScore(row(score = absent)))
        assertNull(GpaCalculator.effectiveScore(row(score = "NaN")))
    }

    @Test
    fun ruleKeyRoundTrip() {
        for (r in GpaCalculator.RULES) {
            assertEquals(GpaCalculator.keyOf(r), GpaCalculator.keyOf(GpaCalculator.ruleFor(GpaCalculator.keyOf(r))))
        }
        assertEquals(GpaCalculator.Mode.School4, GpaCalculator.ruleFor("nonsense").mode)
    }

    @Test
    fun unscoredReasonDistinguishesAbsenceFromMissingScore() {
        assertEquals(cps(0x65E0, 0x6210, 0x7EE9), GpaCalculator.unscoredReason(""))
        assertEquals(absent, GpaCalculator.unscoredReason(absent))
        // 有分但缺学分：不叫「无法评分」，而要在明细里说清是「无学分」。
        val rep = GpaCalculator.compute(listOf(row(code = "A", credit = "", score = "90")))
        assertEquals(cps(0x65E0, 0x5B66, 0x5206), rep.courses[0].skipReason)
        assertEquals(0, rep.unscored) // 有分不算 unscored，只是进不了加权
        assertEquals(1, rep.overall.noCreditCount)
    }
}
