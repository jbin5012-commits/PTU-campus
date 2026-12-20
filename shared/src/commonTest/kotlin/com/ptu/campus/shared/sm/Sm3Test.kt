package com.ptu.campus.shared.sm

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * SM3 已知答案向量（向量由 OpenSSL 3 的 `hashlib.new("sm3")` 独立算出），
 * 以及 SM2 加密的基本形状检查。真正的正确性校验在 `androidUnitTest` 里用
 * BouncyCastle 反向解密完成，因为 commonTest 不能引 JVM 依赖。
 */
class Sm3Test {

    private fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { b ->
            val v = b.toInt() and 0xFF
            "0123456789abcdef"[v ushr 4].toString() + "0123456789abcdef"[v and 0x0F]
        }

    @Test
    fun matchesKnownVectors() {
        val cases = listOf(
            "" to "1ab21d8355cfa17f8e61194831e81a8f22bec8c728fefb747ed035eb5082aa2b",
            "a" to "623476ac18f65a2909e43c7fec61b49c7e764a91a18ccb82f1917a29c86c5e88",
            "abc" to "66c7f0f462eeedd9d1f2d46bdc10e4e24167c4875cf2f7a2297da02b8f4ba8e0",
            "abcd".repeat(16) to "debe9ff92275b8a138604889c18e5a4d6fdb70e5387e5765293dcba39c0c5732",
            "a".repeat(64) to "616ec433c359e7c2b19f360e2b8f2a1b6e9ed76b8dc1a7d207b31a5341c611e9",
            "x".repeat(1000) to "f698c23cad9bf84f65509038c7000bc7ab60e7a1206cb4e4e21674952e3d028d",
            "莆田学院" to "c88d3745cf5dd87053f60851a2586cf071c99fa72301bd1f9e2c21540f2a18aa",
        )
        for ((input, expected) in cases) {
            assertEquals(expected, hex(Sm3.digest(input.encodeToByteArray())), "SM3($input)")
        }
    }

    @Test
    fun hashesAreAlways32Bytes() {
        for (size in 0..80) {
            assertEquals(32, Sm3.digest(ByteArray(size) { it.toByte() }).size)
        }
    }

    @Test
    fun kdfStepDependsOnCounter() {
        val z = ByteArray(64) { it.toByte() }
        val first = Sm3.kdfStep(z, 1)
        val second = Sm3.kdfStep(z, 2)
        assertEquals(32, first.size)
        assertTrue(!first.contentEquals(second))
    }
}

/**
 * 只做「能跑通、形状对」的检查：真正的密文要能被别人的实现解开，见 androidUnitTest。
 */
class Sm2ShapeTest {

    private val schoolKey =
        "0446fd55c96538b12444b091cfeca8fcb507cecd20c2c72e08986142f65dd3a37a" +
            "399faef1d4487ecb4ca6f80aebac831594933ae042cf2ede3d80026206a808fc"

    @Test
    fun encryptsWithTheSchoolPublicKey() {
        val plain = "2023123456"
        val cipher = Sm2.encrypt(plain, schoolKey)
        assertNotNull(cipher)
        // 04 || X || Y (65) + C3 (32) + C2 = 明文长度
        assertEquals((65 + 32 + plain.length) * 2, cipher.length)
        assertTrue(cipher.startsWith("04"))
        assertTrue(cipher.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun randomKProducesDifferentCiphertexts() {
        val a = Sm2.encrypt("hello", schoolKey)
        val b = Sm2.encrypt("hello", schoolKey)
        assertNotNull(a)
        assertNotNull(b)
        assertTrue(a != b, "两次加密应使用不同的随机 k")
    }

    @Test
    fun rejectsBrokenKeys() {
        assertNull(Sm2.encrypt("x", ""))
        assertNull(Sm2.encrypt("x", "04"))
        // 不在曲线上的点
        assertNull(Sm2.encrypt("x", "04" + "00".repeat(64)))
        assertNull(Sm2.encrypt("", schoolKey))
    }
}
