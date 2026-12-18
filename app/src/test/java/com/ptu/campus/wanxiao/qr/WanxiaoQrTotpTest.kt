package com.ptu.campus.wanxiao.qr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * 合成调试输入的原生 oracle；不含任何真实账户密钥或支付标识。
 * 这些预期值来自真机原生实现的日志字段，独立于 Kotlin 的密码学实现。
 */
class WanxiaoQrTotpTest {
    private val baseDKey = bytes(0x10..0x1F)
    private val baseEKey = bytes(0x20..0x2F)
    private val baseSnr = bytes(1..16)
    private val baseTime = 1_485_143_131_077L

    private data class Oracle(
        val name: String,
        val dKey: ByteArray,
        val eKey: ByteArray,
        val snr: ByteArray,
        val timestampMs: Long,
        val token: String,
        val qr: String,
        val d1: Int,
        val k: Long,
        val macTmp: String,
        val mac: String,
        val iMac: Int,
    )

    private fun bytes(range: IntRange) = ByteArray(range.count()) { (range.first + it).toByte() }

    private fun changed(source: ByteArray, index: Int, value: Int): ByteArray =
        source.copyOf().also { it[index] = value.toByte() }

    private val vectors = listOf(
        Oracle("base", baseDKey, baseEKey, baseSnr, baseTime, "17519202920141026521037537", "05192029201410265210", 502411, 2950229162L, "3165A3C4", "92A1", 37537),
        Oracle("snr0_plus1", baseDKey, baseEKey, changed(baseSnr, 0, 2), baseTime, "17918902789541021541015282", "09189027895410215410", 502411, 2899897514L, "58B76305", "3BB2", 15282),
        Oracle("snr1_plus1", baseDKey, baseEKey, changed(baseSnr, 1, 3), baseTime, "17519902420641029581052615", "05199024206410295810", 502411, 2950294698L, "5C6F91E8", "CD87", 52615),
        Oracle("snr2_plus1", baseDKey, baseEKey, changed(baseSnr, 2, 4), baseTime, "17519202820941020561061290", "05192028209410205610", 502411, 2950228906L, "D2483D22", "EF6A", 61290),
        Oracle("snr3_plus1", baseDKey, baseEKey, changed(baseSnr, 3, 5), baseTime, "17519202920141026531031033", "05192029201410265310", 502411, 2950229163L, "A4A8DD91", "7939", 31033),
        Oracle("snr4_plus1", baseDKey, baseEKey, changed(baseSnr, 4, 6), baseTime, "17519202920141026521037537", "05192029201410265210", 502411, 2950229162L, "3165A3C4", "92A1", 37537),
        Oracle("snr15_41", baseDKey, baseEKey, changed(baseSnr, 15, 65), baseTime, "17519202920141026521037537", "05192029201410265210", 502411, 2950229162L, "3165A3C4", "92A1", 37537),
        Oracle("snr_all_zero", baseDKey, baseEKey, ByteArray(16), baseTime, "17319802353741029501035048", "03198023537410295010", 502411, 2933583790L, "2108A9E0", "88E8", 35048),
        Oracle("snr_all_one", baseDKey, baseEKey, ByteArray(16) { 1 }, baseTime, "17519202640241028571050342", "05192026402410285710", 502411, 2950426287L, "921556B3", "C4A6", 50342),
        Oracle("d0_plus1", changed(baseDKey, 0, 0x11), baseEKey, baseSnr, baseTime, "17017303657609000217354478", "00173036576090002173", 230079, 3707536601L, "DE640AAA", "D4CE", 54478),
        Oracle("e0_plus1", baseDKey, changed(baseEKey, 0, 0x21), baseSnr, baseTime, "17519202920141026521013511", "05192029201410265210", 502411, 2950229162L, "E748D38F", "34C7", 13511),
        Oracle("t_plus60000", baseDKey, baseEKey, baseSnr, baseTime + 60_000, "17211702199584007893164683", "02117021995840078931", 810834, 2129971579L, "5FB2A319", "FCAB", 64683),
        Oracle("t_plus59999", baseDKey, baseEKey, baseSnr, baseTime + 59_999, "17211702199584007893164683", "02117021995840078931", 810834, 2129971579L, "5FB2A319", "FCAB", 64683),
    )

    @Test
    fun baselineMatchesEveryObservedIntermediate() {
        val r = WanxiaoQrTotp.generate(baseDKey, baseEKey, baseSnr, baseTime, 0.1f)
        assertEquals(6, r.periodSeconds)
        assertEquals(1_485_143_131L, r.seconds)
        assertEquals(247_523_855L, r.counter)
        assertEquals(1, r.totalSeconds)
        assertEquals(0, r.minOffset)
        assertEquals(1, r.secOffset)
        assertEquals("000000000EC0EA0F", r.cTime)
        assertEquals("6316ae018be8a5e9387434ab942f902ed19505e1", r.hmacSha1)
        assertEquals(502411, r.d1)
        assertEquals("502411", r.cD1)
        assertEquals("AED9EDAB", r.cardsnr1)
        assertEquals("AFD8ECAA", r.cardsnr1Masked)
        assertEquals(2950229162L, r.cardsnr1K)
        assertEquals("0012950229162502411", r.cNumber19)
        assertEquals("5192029201410265210", r.cNumber19Sort)
        assertEquals("05192029201410265210", r.cNumber20Sort)
        assertEquals("05192029201410265210", r.cQr)
        assertEquals("2021222324252627", r.cDes3Iv)
        assertEquals("28292A2B2C2D2E2F", r.cEkeyLast8)
        assertEquals("28292A2B2C2D2E2FD7D6D5D4D3D2D1D0", r.cDes3Key)
        assertEquals("3165A3C4E899DC3B", r.macBlockHex)
        assertEquals("3165A3C4", r.cMacTmp)
        assertEquals("92A1", r.cMac)
        assertEquals(37537, r.iMac)
        assertEquals("17519202920141026521037537", r.cToken)
    }

    @Test
    fun allThirteenNativeOracleCallsMatch() {
        for (case in vectors) {
            val r = WanxiaoQrTotp.generate(case.dKey, case.eKey, case.snr, case.timestampMs, 0.1f)
            assertEquals(case.name, case.token, r.cToken)
            assertEquals(case.name, case.qr, r.cQr)
            assertEquals(case.name, case.d1, r.d1)
            assertEquals(case.name, case.k, r.cardsnr1K)
            assertEquals(case.name, case.macTmp, r.cMacTmp)
            assertEquals(case.name, case.mac, r.cMac)
            assertEquals(case.name, case.iMac, r.iMac)
            assertEquals(26, r.cToken.length)
            assertEquals(20, r.cQr.length)
        }
    }

    @Test
    fun timestampsShareTheTOTPWindowButNotTheCardMask() {
        val begin = WanxiaoQrTotp.generate(baseDKey, baseEKey, baseSnr, baseTime, 0.1f)
        val later = WanxiaoQrTotp.generate(baseDKey, baseEKey, baseSnr, baseTime + 4922, 0.1f)
        assertEquals(begin.counter, later.counter)
        assertEquals(begin.hmacSha1, later.hmacSha1)
        assertEquals(5, later.totalSeconds)
        assertNotEquals(begin.cardsnr1Masked, later.cardsnr1Masked)
        assertNotEquals(begin.cToken, later.cToken)
        assertEquals(
            247_523_856L,
            WanxiaoQrTotp.generate(baseDKey, baseEKey, baseSnr, baseTime + 5000, 0.1f).counter,
        )
    }

    @Test
    fun onlyFirstFourSerialBytesAreUsed() {
        val reference = WanxiaoQrTotp.generate(baseDKey, baseEKey, baseSnr, baseTime, 0.1f)
        val modified = WanxiaoQrTotp.generate(
            baseDKey, baseEKey, baseSnr.copyOfRange(0, 4) + ByteArray(12), baseTime, 0.1f,
        )
        assertEquals(reference, modified)
    }

    @Test
    fun longWindowMasksWithSecondOffset() {
        // 真实官方调用暴露了 totalSeconds >= 60 的分支；不嵌入真实密钥。
        val r = WanxiaoQrTotp.generate(
            baseDKey, baseEKey, baseSnr.copyOfRange(0, 4), baseTime + 120_000, 3.0f,
        )
        assertEquals(180, r.periodSeconds)
        assertEquals(151, r.totalSeconds)
        assertEquals(2, r.minOffset)
        assertEquals(31, r.secOffset)
        assertEquals("6BF9C96E", r.cardsnr1)
        assertEquals("74E6D671", r.cardsnr1Masked)
        assertEquals(1961285233L, r.cardsnr1K)
        assertEquals("6198315212452039335", r.cNumber19Sort)
        assertEquals("37893B81", r.cMacTmp)
        assertEquals(3080, r.iMac)
        assertEquals("17619831521245203933503080", r.cToken)
        assertEquals("06198315212452039335", r.cQr)
    }

    @Test
    fun periodUsesFloat32Truncation() {
        assertEquals(6, WanxiaoQrTotp.nativePeriodSeconds(0.1))
        assertEquals(60, WanxiaoQrTotp.nativePeriodSeconds(1.0))
        assertEquals(90, WanxiaoQrTotp.nativePeriodSeconds(1.5))
        assertThrows(IllegalArgumentException::class.java) { WanxiaoQrTotp.nativePeriodSeconds(0.0) }
        assertThrows(IllegalArgumentException::class.java) { WanxiaoQrTotp.nativePeriodSeconds(Double.NaN) }
        assertThrows(IllegalArgumentException::class.java) { WanxiaoQrTotp.nativePeriodSeconds(Double.POSITIVE_INFINITY) }
        assertThrows(IllegalArgumentException::class.java) { WanxiaoQrTotp.nativePeriodSeconds(-1.0) }
    }

    @Test
    fun rejectsInvalidMaterialAndDoesNotExposeKeysInToString() {
        assertThrows(IllegalArgumentException::class.java) {
            WanxiaoQrTotp.generate(ByteArray(15), baseEKey, baseSnr, baseTime)
        }
        assertThrows(IllegalArgumentException::class.java) {
            WanxiaoQrTotp.generate(baseDKey, baseEKey, byteArrayOf(1, 2, 3), baseTime)
        }
        assertThrows(IllegalArgumentException::class.java) {
            WanxiaoQrTotp.generate(baseDKey, baseEKey, baseSnr, -1L)
        }
        val rendered = WanxiaoQrTotp.generate(baseDKey, baseEKey, baseSnr, baseTime).toString()
        assertFalse(rendered.contains("101112131415"))
        assertFalse(rendered.contains("28292A2B2C2D"))
    }
}
