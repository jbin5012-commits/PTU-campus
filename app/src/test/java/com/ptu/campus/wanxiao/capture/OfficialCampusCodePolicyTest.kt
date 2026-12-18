package com.ptu.campus.wanxiao.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfficialCampusCodePolicyTest {
    private val t0 = 1_800_000_000_000L // 整分钟边界
    private val codeA = "OFFICIAL-QR-PAYLOAD-A?x=1"
    private val codeB = "OFFICIAL-QR-PAYLOAD-B?x=2"

    @Test
    fun newCode_isShownUntilNextMinuteBoundary() {
        val s = OfficialCodePolicy.publish(OfficialCaptureState(), codeA, t0 + 12_345L)
        assertEquals(codeA, s.payload)
        assertEquals(codeA, s.activeCode(t0 + 12_345L))
        assertEquals(codeA, s.activeCode(t0 + 59_999L))
        assertEquals(t0 + 60_000L, s.expiresAt)
        assertEquals(OfficialCaptureOutcome.CAPTURED, s.outcome)
        assertEquals(48L, s.remainingSeconds(t0 + 12_345L))
    }

    @Test
    fun expiryIsExclusive_atBoundaryOldCodeIsInvalid() {
        val s = OfficialCodePolicy.publish(OfficialCaptureState(), codeA, t0)
        assertNull(s.activeCode(s.expiresAt))
        assertEquals(0L, s.remainingSeconds(s.expiresAt))
        assertFalse(s.activeCode(s.expiresAt - 1L).isNullOrBlank())
    }

    @Test
    fun repeatedObservation_sameLiveCodeNeverExtendsTtl() {
        val first = OfficialCodePolicy.publish(OfficialCaptureState(), codeA, t0 + 1_000L)
        val second = OfficialCodePolicy.publish(first, codeA, t0 + 25_000L)
        val third = OfficialCodePolicy.publish(second, codeA, t0 + 59_500L)
        assertEquals(first.capturedAt, third.capturedAt)
        assertEquals(first.expiresAt, third.expiresAt)
        assertEquals(OfficialCaptureOutcome.CAPTURED, third.outcome)
        assertNull(third.activeCode(t0 + 60_000L))
    }

    @Test
    fun expiredCodeStillOnScreen_isNotRepublishedOrExtended() {
        val first = OfficialCodePolicy.publish(OfficialCaptureState(), codeA, t0 + 5_000L)
        val stale = OfficialCodePolicy.publish(first, codeA, t0 + 60_100L)
        assertNull(stale.activeCode(t0 + 60_100L))
        assertEquals(first.expiresAt, stale.expiresAt)
        assertEquals(OfficialCaptureOutcome.WAITING, stale.outcome)
        assertNull(stale.activeCode(t0 + 90_000L))
        // 只有真正的新内容才会获得新的期限。
        val fresh = OfficialCodePolicy.publish(stale, codeB, t0 + 90_000L)
        assertEquals(codeB, fresh.activeCode(t0 + 90_001L))
        assertEquals(t0 + 120_000L, fresh.expiresAt)
    }

    @Test
    fun changedPayload_replacesLiveCodeImmediately() {
        val a = OfficialCodePolicy.publish(OfficialCaptureState(), codeA, t0 + 100L)
        val b = OfficialCodePolicy.publish(a, codeB, t0 + 15_000L)
        assertEquals(codeB, b.activeCode(t0 + 15_000L))
        assertEquals(codeA, a.payload) // 输入状态不可变
        assertEquals(t0 + 60_000L, b.expiresAt)
        val c = OfficialCodePolicy.publish(b, codeA, t0 + 60_500L)
        assertEquals(codeA, c.activeCode(t0 + 60_500L))
        assertEquals(t0 + 120_000L, c.expiresAt)
    }

    @Test
    fun blankDecodeNeverErasesOrFabricatesCode() {
        val none = OfficialCodePolicy.publish(OfficialCaptureState(), "   ", t0)
        assertNull(none.payload)
        assertEquals(OfficialCaptureOutcome.NO_QR, none.outcome)

        val live = OfficialCodePolicy.publish(OfficialCaptureState(), codeA, t0 + 5_000L)
        val noQr = OfficialCodePolicy.publish(live, "", t0 + 20_000L)
        assertEquals(codeA, noQr.payload)
        assertEquals(live.expiresAt, noQr.expiresAt)
        assertEquals(OfficialCaptureOutcome.NO_QR, noQr.outcome)
        assertEquals(codeA, noQr.activeCode(t0 + 20_000L))
    }

    @Test
    fun screenshotFailurePreservesTtlAndReportsReason() {
        val live = OfficialCodePolicy.publish(OfficialCaptureState(), codeA, t0 + 5_000L)
        val blocked = OfficialCodePolicy.outcome(live, OfficialCaptureOutcome.SECURE_WINDOW, 6)
        assertEquals(live.expiresAt, blocked.expiresAt)
        assertEquals(codeA, blocked.activeCode(t0 + 20_000L))
        assertEquals(OfficialCaptureOutcome.SECURE_WINDOW, blocked.outcome)
        assertEquals(6, blocked.errorCode)
    }

    @Test
    fun serviceLifecycleDoesNotEraseShortLivedSnapshot() {
        val live = OfficialCodePolicy.publish(OfficialCaptureState(), codeA, t0 + 5_000L)
        val disconnected = OfficialCodePolicy.disconnected(
            OfficialCodePolicy.connected(live, supported = true, nowMillis = t0 + 6_000L)
        )
        assertFalse(disconnected.serviceConnected)
        assertEquals(live.expiresAt, disconnected.expiresAt)
        assertEquals(codeA, disconnected.activeCode(t0 + 7_000L))
        assertNull(disconnected.activeCode(t0 + 60_000L))
    }

    @Test
    fun unsupportedPlatformReportsUnsupported() {
        val s = OfficialCodePolicy.connected(OfficialCaptureState(), supported = false, nowMillis = t0)
        assertTrue(s.serviceConnected)
        assertEquals(OfficialCaptureOutcome.UNSUPPORTED, s.outcome)
    }

    @Test
    fun waitingOnlyMarksEmptyState_andLeavesLiveCodeCaptured() {
        val waiting = OfficialCodePolicy.markWaiting(OfficialCaptureState(), t0)
        assertEquals(OfficialCaptureOutcome.WAITING, waiting.outcome)
        val live = OfficialCodePolicy.publish(waiting, codeA, t0 + 1_000L)
        val again = OfficialCodePolicy.markWaiting(live, t0 + 2_000L)
        assertEquals(OfficialCaptureOutcome.CAPTURED, again.outcome)
        assertEquals(live, again)
    }
}
