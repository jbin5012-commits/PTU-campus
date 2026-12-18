package com.ptu.campus.wanxiao.qr

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WanxiaoLocalCodeStoreTest {
    private val dHex = "101112131415161718191A1B1C1D1E1F"
    private val eHex = "202122232425262728292A2B2C2D2E2F"
    private val snrHex = "0102030405060708090A0B0C0D0E0F10"
    private val adjustedTime = 1_485_143_131_077L
    private val phoneNow = adjustedTime + 973L

    @Before fun resetBefore() = WanxiaoLocalCodeStore.clear()
    @After fun resetAfter() = WanxiaoLocalCodeStore.clear()

    @Test fun syntheticOracleTravelsThroughMemoryStore() {
        assertTrue(WanxiaoLocalCodeStore.ingestHex(dHex, eHex, snrHex, "0.1", "-973", phoneNow))
        val state = WanxiaoLocalCodeStore.state.value
        assertTrue(state.hasMaterial)
        assertNull(state.error)
        assertNotNull(state.code)
        val code = state.code!!
        assertEquals("05192029201410265210", code.cQr)
        assertEquals("17519202920141026521037537", code.cToken)
        assertEquals(6, code.periodSeconds)
        assertEquals(1, code.totalSeconds)
        assertEquals(5, code.remainingSeconds)
        assertEquals(adjustedTime, code.calculatedAtMs)
    }

    @Test fun refreshAdvancesWithinSameWindowAndAtBoundary() {
        assertTrue(WanxiaoLocalCodeStore.ingestHex(dHex, eHex, snrHex, "0.1", "-973", phoneNow))
        val first = WanxiaoLocalCodeStore.state.value.code!!
        WanxiaoLocalCodeStore.refresh(phoneNow + 1_000L)
        val second = WanxiaoLocalCodeStore.state.value.code!!
        assertEquals(2, second.totalSeconds)
        assertEquals(2, second.secOffset)
        assertNotEquals(first.cQr, second.cQr)
        assertNotEquals(first.cToken, second.cToken)
        WanxiaoLocalCodeStore.refresh(phoneNow + 5_000L)
        val boundary = WanxiaoLocalCodeStore.state.value.code!!
        assertEquals(0, boundary.totalSeconds)
        assertEquals(6, boundary.remainingSeconds)
        assertNotEquals(second.cQr, boundary.cQr)
    }

    @Test fun officialWindowIsSynchronisedWithPositivePhoneOffset() {
        val deviceNow = 1_797_600_677_590L
        val nativeTimestamp = 1_797_600_767_590L
        assertTrue(WanxiaoLocalCodeStore.ingestHex(dHex, eHex, snrHex, "3.0", "90000", deviceNow))
        val code = WanxiaoLocalCodeStore.state.value.code!!
        assertEquals(180, code.periodSeconds)
        assertEquals(nativeTimestamp, code.calculatedAtMs)
        assertEquals(nativeTimestamp / 1000L % 180L, code.totalSeconds.toLong())
    }

    @Test fun badInputCannotReplaceGoodMaterial() {
        assertTrue(WanxiaoLocalCodeStore.ingestHex(dHex, eHex, snrHex, "0.1", "-973", phoneNow))
        val generation = WanxiaoLocalCodeStore.state.value.generation
        val good = WanxiaoLocalCodeStore.state.value.code!!
        val badCalls = listOf(
            arrayOf("", eHex, snrHex, "0.1", "-973"),
            arrayOf(dHex.dropLast(1), eHex, snrHex, "0.1", "-973"),
            arrayOf("zz" + dHex.drop(2), eHex, snrHex, "0.1", "-973"),
            arrayOf(dHex, eHex, "0102", "0.1", "-973"),
            arrayOf(dHex, eHex, snrHex, "NaN", "-973"),
            arrayOf(dHex, eHex, snrHex, "-1", "-973"),
            arrayOf(dHex, eHex, snrHex, "0", "-973"),
            arrayOf(dHex, eHex, snrHex, "0.1", "-973.5"),
            arrayOf(dHex, eHex, snrHex, "0.1", null),
        )
        for (call in badCalls) {
            assertFalse(call.contentToString(), WanxiaoLocalCodeStore.ingestHex(call[0], call[1], call[2], call[3], call[4], phoneNow))
        }
        assertEquals(generation, WanxiaoLocalCodeStore.state.value.generation)
        assertEquals(good, WanxiaoLocalCodeStore.state.value.code)
    }

    @Test fun clearRemovesLiveCodeAndExpireProducesStableReason() {
        assertTrue(WanxiaoLocalCodeStore.ingestHex(dHex, eHex, snrHex, "0.1", "-973", phoneNow))
        WanxiaoLocalCodeStore.clear()
        assertFalse(WanxiaoLocalCodeStore.state.value.hasMaterial)
        assertNull(WanxiaoLocalCodeStore.state.value.code)
        assertNull(WanxiaoLocalCodeStore.state.value.error)

        assertTrue(WanxiaoLocalCodeStore.ingestHex(dHex, eHex, snrHex, "0.1", "-973", phoneNow))
        WanxiaoLocalCodeStore.expire()
        assertFalse(WanxiaoLocalCodeStore.state.value.hasMaterial)
        assertNull(WanxiaoLocalCodeStore.state.value.code)
        assertNotNull(WanxiaoLocalCodeStore.state.value.error)
        assertNull(WanxiaoLocalCodeStore.refresh(phoneNow).code)
    }
}
