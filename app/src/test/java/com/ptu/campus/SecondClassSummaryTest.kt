package com.ptu.campus

import com.ptu.campus.data.ScActivity
import com.ptu.campus.data.ScScore
import com.ptu.campus.data.SecondClassData
import com.ptu.campus.data.SecondClassSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「学校功能」合集页上第二课堂那一行摘要的文案规则。
 *
 * 只测纯函数：不碰 Compose，也不依赖 Android 运行时。
 */
class SecondClassSummaryTest {

    private fun activity(id: String) = ScActivity(id = id, title = "活动 $id")

    @Test
    fun noCacheYieldsEmptySoCallerCanFallBack() {
        assertEquals("", SecondClassSummary.text(SecondClassData()))
        // synced 但没有学分也没有活动：hasCache 为 false，仍然交回调用方降级。
        assertEquals("", SecondClassSummary.text(SecondClassData(synced = true)))
    }

    @Test
    fun showsTotalAndRequiredWhenBothKnown() {
        val data = SecondClassData(
            synced = true,
            score = ScScore(total = 3.0, required = 6.0),
            activities = listOf(activity("1"), activity("2")),
        )
        assertEquals("已修 3 / 6 学分 · 2 个活动", SecondClassSummary.text(data))
    }

    @Test
    fun keepsOneDecimalWhenNeeded() {
        val data = SecondClassData(
            synced = true,
            score = ScScore(total = 3.45, required = 6.0),
            activities = emptyList(),
        )
        assertEquals("已修 3.5 / 6 学分 · 0 个活动", SecondClassSummary.text(data))
    }

    @Test
    fun fallsBackToTotalOnlyWhenRequiredMissing() {
        val data = SecondClassData(
            synced = true,
            score = ScScore(total = 2.0),
            activities = listOf(activity("1")),
        )
        assertEquals("已修 2 学分 · 1 个活动", SecondClassSummary.text(data))
    }

    /** 学分与要求都为 0、但有活动缓存时，只报活动数量，不写「已修 0 学分」。 */
    @Test
    fun activityOnlyDataOmitsZeroCredit() {
        val data = SecondClassData(
            synced = true,
            activities = listOf(activity("1"), activity("2"), activity("3")),
        )
        assertEquals("3 个活动", SecondClassSummary.text(data))
        assertTrue("有活动缓存时必须给出非空摘要", SecondClassSummary.text(data).isNotBlank())
    }
}
