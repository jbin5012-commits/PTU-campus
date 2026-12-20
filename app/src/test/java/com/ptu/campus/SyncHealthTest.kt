package com.ptu.campus

import com.ptu.campus.sync.SyncHealthCodec
import com.ptu.campus.sync.SyncHealthEntry
import com.ptu.campus.sync.SyncHealthPolicy
import com.ptu.campus.sync.SyncHealthStatus
import com.ptu.campus.sync.SyncOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 同步健康中心的纯逻辑：状态判定、并发裁决、脱敏与序列化。 */
class SyncHealthTest {

    @Test
    fun classifyDistinguishesSkipFromSuccessAndFailure() {
        assertEquals(SyncHealthStatus.OK, SyncHealthPolicy.classify(true, "同步完成：3 条"))
        // 「未登录，跳过」不是成功：否则健康中心会显示「正常」却没有任何数据
        assertEquals(SyncHealthStatus.NOT_LOGGED_IN, SyncHealthPolicy.classify(true, "未登录，跳过"))
        assertEquals(SyncHealthStatus.EXPIRED, SyncHealthPolicy.classify(false, "登录已过期，请重新登录"))
        assertEquals(SyncHealthStatus.EXPIRED, SyncHealthPolicy.classify(false, "HTTP 401"))
        assertEquals(SyncHealthStatus.FAILED, SyncHealthPolicy.classify(false, "网络超时"))
    }

    @Test
    fun statusNeedsAttentionOnlyForBrokenStates() {
        assertTrue(SyncHealthStatus.EXPIRED.needsAttention)
        assertTrue(SyncHealthStatus.FAILED.needsAttention)
        assertTrue(SyncHealthStatus.NOT_LOGGED_IN.needsAttention)
        assertTrue(!SyncHealthStatus.OK.needsAttention)
        assertTrue(!SyncHealthStatus.SYNCING.needsAttention)
        assertTrue(!SyncHealthStatus.UNKNOWN.needsAttention)
        assertEquals(SyncHealthStatus.UNKNOWN, SyncHealthStatus.of("不存在的状态"))
        assertEquals(SyncHealthStatus.EXPIRED, SyncHealthStatus.of("expired"))
    }

    @Test
    fun beginMarksRunningWithoutLosingHistory() {
        val old = SyncHealthEntry(moduleId = "qw", status = SyncHealthStatus.OK, lastSuccessAt = 100L, lastAttemptAt = 100L)
        val next = SyncHealthPolicy.applyBegin(old, "qw", token = 7L, at = 200L)
        assertEquals(SyncHealthStatus.SYNCING, next.status)
        assertEquals(7L, next.runningToken)
        assertEquals(100L, next.lastSuccessAt)
        assertEquals(200L, next.lastAttemptAt)
        assertEquals("", next.lastError)
    }

    @Test
    fun lateResultFromOlderTaskIsRejected() {
        val current = SyncHealthEntry(moduleId = "cx", status = SyncHealthStatus.OK, appliedToken = 9L, lastSuccessAt = 900L)
        // 8 < 9：这是一个晚到的旧任务，不能把新状态回滚
        assertNull(
            SyncHealthPolicy.applyFinish(
                current, "cx", token = 8L,
                outcome = SyncOutcome(false, "网络超时", at = 950L),
            ),
        )
        val applied = SyncHealthPolicy.applyFinish(
            current, "cx", token = 10L,
            outcome = SyncOutcome(false, "网络超时", at = 1000L),
        )
        assertEquals(SyncHealthStatus.FAILED, applied!!.status)
        assertEquals(900L, applied.lastSuccessAt) // 失败不清掉上一次成功时间
        assertEquals(1000L, applied.lastAttemptAt)
    }

    @Test
    fun successClearsPreviousErrorAndStampsSuccess() {
        val broken = SyncHealthEntry(
            moduleId = "jw", status = SyncHealthStatus.FAILED, lastError = "网络超时",
            lastErrorAt = 10L, lastSuccessAt = 5L, appliedToken = 3L, runningToken = 4L,
        )
        val fixed = SyncHealthPolicy.applyFinish(
            broken, "jw", token = 4L, outcome = SyncOutcome(true, "同步完成", at = 20L),
        )!!
        assertEquals(SyncHealthStatus.OK, fixed.status)
        assertEquals("", fixed.lastError)
        assertEquals(20L, fixed.lastSuccessAt)
        assertEquals(0L, fixed.runningToken) // 本次尝试结束后不再显示「同步中」
        assertEquals(4L, fixed.appliedToken)
    }

    @Test
    fun loggedOutKeepsLastSuccessButFlagState() {
        val e = SyncHealthPolicy.applyLoggedOut(
            SyncHealthEntry(moduleId = "wx", status = SyncHealthStatus.OK, lastSuccessAt = 42L), "wx", at = 50L,
        )
        assertEquals(SyncHealthStatus.NOT_LOGGED_IN, e.status)
        assertEquals(42L, e.lastSuccessAt)
        assertEquals(50L, e.lastAttemptAt)
    }

    @Test
    fun sanitizeMasksSecretsAndTruncates() {
        val phone = SyncHealthPolicy.sanitizeMessage("登录失败 13812345678")
        assertTrue(phone.contains("13812345678").not())
        assertTrue(SyncHealthPolicy.sanitizeMessage("token=abc123def456").contains("token=***"))
        assertTrue(SyncHealthPolicy.sanitizeMessage("Cookie: SESSION=deadbeefdeadbeef").contains("SESSION=***"))
        assertTrue(SyncHealthPolicy.sanitizeMessage("邮箱 a.b@example.com 无效").contains("a.b@example.com").not())
        // 长票据串（base64 风格的 cookie 值）整体打码
        val blob = "abcdefghijklmnopqrstuvwxyz012345"
        assertTrue(SyncHealthPolicy.sanitizeMessage("sid $blob").contains(blob).not())
        // 多行错误只保留首行，避免把整个 HTML 响应塞进界面
        assertEquals("第一行", SyncHealthPolicy.sanitizeMessage("第一行\n第二行"))
        assertEquals("", SyncHealthPolicy.sanitizeMessage(null))
        assertTrue(SyncHealthPolicy.sanitizeMessage("错".repeat(400)).length <= 120)
    }

    @Test
    fun codecRoundTripKeepsFieldsAndSequence() {
        val entries = mapOf(
            "cx" to SyncHealthEntry(
                moduleId = "cx", status = SyncHealthStatus.EXPIRED, lastSuccessAt = 1L, lastAttemptAt = 2L,
                lastError = "登录已过期", lastErrorAt = 2L, appliedToken = 5L, runningToken = 0L,
            ),
            "jw" to SyncHealthEntry(moduleId = "jw", status = SyncHealthStatus.OK, lastSuccessAt = 3L),
        )
        val (back, seq) = SyncHealthCodec.fromJson(SyncHealthCodec.toJson(entries, 5L))
        assertEquals(5L, seq)
        assertEquals(2, back.size)
        assertEquals(SyncHealthStatus.EXPIRED, back["cx"]!!.status)
        assertEquals("登录已过期", back["cx"]!!.lastError)
        assertEquals(5L, back["cx"]!!.appliedToken)
        assertEquals(3L, back["jw"]!!.lastSuccessAt)
    }

    @Test
    fun codecSurvivesCorruptPayload() {
        val (empty, seq) = SyncHealthCodec.fromJson("{ not json")
        assertTrue(empty.isEmpty())
        assertEquals(0L, seq)
        assertTrue(SyncHealthCodec.fromJson(null).first.isEmpty())
        // 未知状态降级为「无记录」，坏模块条目被跳过而不是整库失败
        val partial = SyncHealthCodec.fromJson("""{"seq":3,"modules":{"cx":{"status":"weird"},"jw":"bad"}}""")
        assertEquals(3L, partial.second)
        assertEquals(SyncHealthStatus.UNKNOWN, partial.first["cx"]!!.status)
        assertEquals(null, partial.first["jw"])
    }

    @Test
    fun sortPutsBrokenModulesFirstThenRecent() {
        val list = listOf(
            SyncHealthEntry("a", SyncHealthStatus.OK, lastAttemptAt = 100L),
            SyncHealthEntry("b", SyncHealthStatus.FAILED, lastAttemptAt = 10L),
            SyncHealthEntry("c", SyncHealthStatus.OK, lastAttemptAt = 200L),
            SyncHealthEntry("d", SyncHealthStatus.EXPIRED, lastAttemptAt = 50L),
        )
        val sorted = SyncHealthPolicy.sort(list, listOf("a", "b", "c", "d")).map { it.moduleId }
        assertEquals(listOf("d", "b", "c", "a"), sorted)
    }
}
