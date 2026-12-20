package com.ptu.campus.shared.sm

import org.bouncycastle.asn1.gm.GMNamedCurves
import org.bouncycastle.crypto.AsymmetricCipherKeyPair
import org.bouncycastle.crypto.engines.SM2Engine
import org.bouncycastle.crypto.generators.ECKeyPairGenerator
import org.bouncycastle.crypto.params.ECDomainParameters
import org.bouncycastle.crypto.params.ECKeyGenerationParameters
import org.bouncycastle.crypto.params.ECPrivateKeyParameters
import org.bouncycastle.crypto.params.ECPublicKeyParameters
import java.math.BigInteger
import java.security.SecureRandom
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 用 BouncyCastle（与 Android 客户端同一份实现）当参照物：
 *  - 我们算出来的公钥必须与 BC 的点乘结果逐字节相同；
 *  - 我们用 BC 生成的公钥加密，BC 必须能用对应私钥解回原文。
 *
 * 这是 SM2 实现唯一可信的验证方式：单靠「加密后长度对」抓不到点运算或 KDF 的错误。
 */
class Sm2BcTest {

    private fun domain(): ECDomainParameters {
        val x9 = GMNamedCurves.getByName("sm2p256v1")
        return ECDomainParameters(x9.curve, x9.g, x9.n, x9.h, x9.seed)
    }

    private fun newPair(): Pair<AsymmetricCipherKeyPair, ECDomainParameters> {
        val d = domain()
        val generator = ECKeyPairGenerator()
        generator.init(ECKeyGenerationParameters(d, SecureRandom()))
        return generator.generateKeyPair() to d
    }

    private fun hexOf(value: BigInteger, width: Int = 64): String =
        value.toString(16).padStart(width, '0')

    private fun publicKeyHex(pair: AsymmetricCipherKeyPair): String {
        val q = (pair.public as ECPublicKeyParameters).q
        return "04" + hexOf(q.affineXCoord.toBigInteger()) + hexOf(q.affineYCoord.toBigInteger())
    }

    private fun unhex(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            out[i] = ((Character.digit(hex[i * 2], 16) shl 4) or Character.digit(hex[i * 2 + 1], 16)).toByte()
        }
        return out
    }

    private fun decrypt(pair: AsymmetricCipherKeyPair, domain: ECDomainParameters, cipher: ByteArray): ByteArray {
        val engine = SM2Engine(SM2Engine.Mode.C1C3C2)
        engine.init(false, ECPrivateKeyParameters((pair.private as ECPrivateKeyParameters).d, domain))
        return engine.processBlock(cipher, 0, cipher.size)
    }

    @Test
    fun derivedPublicKeyMatchesBouncyCastle() {
        repeat(3) {
            val (pair, _) = newPair()
            val privateHex = hexOf((pair.private as ECPrivateKeyParameters).d)
            val ours = Sm2.derivePublicKeyHex(privateHex)
            assertNotNull(ours)
            assertEquals(publicKeyHex(pair).lowercase(), ours.lowercase())
        }
    }

    @Test
    fun ciphertextDecryptsWithBouncyCastle() {
        val (pair, domain) = newPair()
        val pub = publicKeyHex(pair)
        val texts = listOf(
            "a",
            "2023123456",
            "correct horse battery staple",
            "莆田学院 · 教务系统",
            "x".repeat(200),
        )
        for (text in texts) {
            val cipher = Sm2.encrypt(text, pub)
            assertNotNull(cipher, "加密失败：$text")
            val plain = decrypt(pair, domain, unhex(cipher))
            assertEquals(text, plain.toString(Charsets.UTF_8))
        }
    }

    @Test
    fun ciphertextUsesC1C3C2Layout() {
        val (pair, domain) = newPair()
        val text = "layout"
        val cipher = Sm2.encrypt(text, publicKeyHex(pair))
        assertNotNull(cipher)
        val raw = unhex(cipher)
        assertEquals(65 + 32 + text.length, raw.size)
        assertEquals(0x04.toByte(), raw[0])

        // 把布局写错成 C1C2C3 之类的实现，BC 这里会直接抛异常或解出乱码。
        assertEquals(text, decrypt(pair, domain, raw).toString(Charsets.UTF_8))
    }

    @Test
    fun acceptsKeyWithoutUncompressedPrefix() {
        val (pair, domain) = newPair()
        val withPrefix = publicKeyHex(pair)
        val cipher = Sm2.encrypt("hello", withPrefix.substring(2))
        assertNotNull(cipher)
        assertEquals("hello", decrypt(pair, domain, unhex(cipher)).toString(Charsets.UTF_8))
    }

    @Test
    fun rejectsAPointThatIsNotOnTheCurve() {
        val bad = "04" + "11".repeat(64)
        assertNull(Sm2.encrypt("hello", bad))
    }

    @Test
    fun rejectsOversizedPrivateKey() {
        // n 本身不是合法私钥（要求 1 <= d < n）
        val n = domain().n
        assertNull(Sm2.derivePublicKeyHex(hexOf(n)))
        assertTrue(Sm2.derivePublicKeyHex(hexOf(BigInteger.ZERO)) == null)
    }
}
