package com.ptu.campus

import com.ptu.campus.data.Activation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 激活码（v1.7.0）：接口返回解析、文案映射、重试策略、本地记录的纯逻辑测试。
 * 真实接口与证书固定由模拟器联调覆盖，这里只锁死可回归的部分。
 */
class ActivationTest {

    private val activeBody = """
        {"ok":true,"valid":true,"reason":"active","code":"PTU-4EG7-N598-EQ54-MHF3",
         "note":"毕业季活动","expires_at":"2027-03-20T19:55:01+08:00",
         "expires_at_ts":1805543701,"remaining_days":89}
    """.trimIndent()

    @Test
    fun parsesActiveResponse() {
        val r = Activation.parse(activeBody)!!
        assertTrue(r.valid)
        assertEquals(Activation.Reason.ACTIVE, r.reason)
        assertEquals("PTU-4EG7-N598-EQ54-MHF3", r.code)
        assertEquals(1805543701L, r.expiresAtTs)
        assertEquals(89, r.remainingDays)
        assertEquals("激活成功", Activation.message(Activation.Result.Ok(r)))
    }

    @Test
    fun parsesExpiringAndKeepsItUsable() {
        val r = Activation.parse(
            """{"ok":true,"valid":true,"reason":"expiring","code":"PTU-AAAA-BBBB-CCCC-DDDD",
               "expires_at_ts":1799999999,"remaining_days":3}"""
        )!!
        assertTrue(r.reason.activatable)
        assertEquals("激活成功，将于 3 天后到期", Activation.messageFor(r))
    }

    @Test
    fun parsesPermanentCodeWithNulls() {
        val r = Activation.parse(
            """{"ok":true,"valid":true,"reason":"active","code":"PTU-AAAA-BBBB-CCCC-DDDD",
               "expires_at":null,"expires_at_ts":null,"remaining_days":null}"""
        )!!
        assertNull(r.expiresAtTs)
        assertNull(r.remainingDays)
        assertTrue(Activation.recordFrom("x", r, 1L).activeAt(Long.MAX_VALUE / 2))
    }

    @Test
    fun mapsReasonsToCopy() {
        fun copyOf(reason: String): String {
            val body = """{"ok":true,"valid":false,"reason":"$reason"}"""
            return Activation.message(Activation.Result.Ok(Activation.parse(body)!!))
        }
        assertEquals("激活码已过期", copyOf("expired"))
        assertEquals("激活码已被停用", copyOf("disabled"))
        assertEquals("激活码不存在，请检查后重试", copyOf("not_found"))
        assertEquals("激活码格式不正确", copyOf("malformed"))
        // 未知 reason 且 valid=false：不允许被当成成功。
        assertEquals("激活失败，请稍后重试", copyOf("who_knows"))
        assertEquals(Activation.Reason.UNKNOWN, Activation.Reason.of("who_knows"))
    }

    @Test
    fun rejectsBrokenBodies() {
        assertNull(Activation.parse(""))
        assertNull(Activation.parse("not json"))
        assertNull(Activation.parse("""{"ok":false}"""))
        assertNull(Activation.parse("""{"valid":true}"""))
    }

    @Test
    fun formatsInputForDisplayOnly() {
        assertEquals("PTU-4EG7-N598-EQ54-MHF3", Activation.formatForDisplay("ptu4eg7n598eq54mhf3"))
        assertEquals("PTU-4EG7-N598-EQ54-MHF3", Activation.formatForDisplay("PTU 4EG7 N598 EQ54 MHF3"))
        assertEquals("PTU-4EG7-N598-EQ54-MHF3", Activation.formatForDisplay("ptu-4eg7-n598-eq54-mhf3"))
        assertEquals("PTU-ABC", Activation.formatForDisplay("abc"))
        assertEquals("", Activation.formatForDisplay("   "))
    }

    @Test
    fun recordRoundTripsThroughJson() {
        val record = Activation.Record("PTU-4EG7-N598-EQ54-MHF3", 1_700_000_000L, 1_805_543_701L)
        val back = Activation.Record.fromJson(record.toJson())!!
        assertEquals(record, back)

        val forever = Activation.Record("PTU-4EG7-N598-EQ54-MHF3", 1_700_000_000L, null)
        val foreverBack = Activation.Record.fromJson(forever.toJson())!!
        assertEquals(forever, foreverBack)
        assertNull(foreverBack.expiresAtTs)
    }

    @Test
    fun recordRejectsGarbage() {
        assertNull(Activation.Record.fromJson(null))
        assertNull(Activation.Record.fromJson(""))
        assertNull(Activation.Record.fromJson("{"))
        assertNull(Activation.Record.fromJson("""{"activated_at":5}"""))
    }

    @Test
    fun recordExpiresAtBoundary() {
        val record = Activation.Record("code", 100L, 1_000L)
        assertTrue(record.activeAt(999L))
        // 到点即失效：expires_at_ts 本身不算有效。
        assertFalse(record.activeAt(1_000L))
        assertFalse(record.activeAt(1_001L))
        assertEquals(0, record.daysLeft(1_000L))
        assertEquals(1, record.daysLeft(1_000L - 86_400L))
    }

    @Test
    fun onlyNetworkErrorsAreRetried() {
        assertTrue(Activation.shouldRetry(Activation.Result.NetworkError("timeout")))
        assertFalse(Activation.shouldRetry(Activation.Result.RateLimited))
        assertFalse(Activation.shouldRetry(Activation.Result.HttpError(500)))
        assertFalse(Activation.shouldRetry(Activation.Result.BadResponse))
        assertFalse(Activation.shouldRetry(Activation.Result.Ok(Activation.Response(true, Activation.Reason.ACTIVE, "c", null, null))))
    }

    @Test
    fun resultMessagesCoverEveryBranch() {
        assertEquals("操作太频繁，请稍后再试", Activation.message(Activation.Result.RateLimited))
        assertEquals("服务器暂时不可用（HTTP 500），请稍后重试", Activation.message(Activation.Result.HttpError(500)))
        assertEquals("服务器返回异常，请稍后重试", Activation.message(Activation.Result.BadResponse))
        assertEquals("网络连接失败，请检查网络后重试", Activation.message(Activation.Result.NetworkError("x")))
    }

    @Test
    fun recordFallsBackToUserInputWhenServerOmitsCode() {
        val response = Activation.Response(true, Activation.Reason.ACTIVE, null, null, null)
        assertEquals("  PTU-AAAA-BBBB-CCCC-DDDD ".trim(), Activation.recordFrom("  PTU-AAAA-BBBB-CCCC-DDDD ", response, 7L).code)
        assertEquals(7L, Activation.recordFrom("x", response, 7L).activatedAt)
    }

    @Test
    fun downgradeOnlyWhenTalkingAboutTheStoredCode() {
        val stored = "PTU-4EG7-N598-EQ54-MHF3"
        // 静默复核：一定撤。
        assertTrue(Activation.shouldDowngrade(stored, "whatever", silent = true))
        // 手动输入同一个码（大小写/横线不同也算同一个）：撤。
        assertTrue(Activation.shouldDowngrade(stored, "ptu4eg7n598eq54mhf3", silent = false))
        assertTrue(Activation.shouldDowngrade(stored, "PTU 4EG7 N598 EQ54 MHF3", silent = false))
        // 手动输入另一个码失败：不撤，正在生效的激活保留。
        assertFalse(Activation.shouldDowngrade(stored, "PTU-9999-9999-9999-9999", silent = false))
        // 本地本来就没有记录：无处可撤。
        assertFalse(Activation.shouldDowngrade(null, stored, silent = false))
    }
}
