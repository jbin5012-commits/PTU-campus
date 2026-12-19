package com.ptu.campus

import com.ptu.campus.pangguai.EncodedPangguaiSession
import com.ptu.campus.pangguai.PangguaiSession
import com.ptu.campus.pangguai.PangguaiSessionCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 胖乖会话编解码纯函数测试：注入假加解密 lambda，不触碰 AndroidKeyStore / SharedPreferences。
 * PangguaiSessionStore 依赖 Context，其提交语义由调用方在主代码层验证。
 */
class PangguaiSessionStoreTest {
    private val session = PangguaiSession(token = "token-abc", phone = "13800138000")

    // ------------------------------------------------------------------ encode

    @Test
    fun encode_encryptsTokenThenPhone_andReturnsBothCiphertexts() {
        val seen = mutableListOf<String>()
        val encoded = PangguaiSessionCodec.encode(session) { plain ->
            seen += plain
            "enc:$plain"
        }
        assertEquals(EncodedPangguaiSession(token = "enc:token-abc", phone = "enc:13800138000"), encoded)
        assertEquals(listOf("token-abc", "13800138000"), seen)
        // 编码结果必须是密文，不能把明文原样当密文。
        assertNotEquals(session.token, encoded!!.token)
        assertNotEquals(session.phone, encoded.phone)
    }

    @Test
    fun encode_rejectsBlankTokenOrPhone_withoutCallingEncrypt() {
        val invalidSessions = listOf(
            PangguaiSession("", "13800138000"),
            PangguaiSession("   ", "13800138000"),
            PangguaiSession("token-abc", ""),
            PangguaiSession("token-abc", " \t "),
            PangguaiSession("", ""),
        )
        for (bad in invalidSessions) {
            val calls = mutableListOf<String>()
            assertNull("session=$bad", PangguaiSessionCodec.encode(bad) { calls += it; "enc:$it" })
            assertTrue("不应加密无效会话 $bad，实际调用 $calls", calls.isEmpty())
        }
    }

    @Test
    fun encode_returnsNullWhenTokenEncryptReturnsNullBlankOrThrows() {
        for (outcome in listOf("null", "empty", "blank", "throw")) {
            val calls = mutableListOf<String>()
            val result = PangguaiSessionCodec.encode(session) { plain ->
                calls += plain
                when (outcome) {
                    "null" -> null
                    "empty" -> ""
                    "blank" -> "   "
                    else -> throw IllegalStateException("keystore unavailable")
                }
            }
            assertNull("token encrypt outcome=$outcome", result)
            // token 失败后不应再去加密 phone。
            assertEquals("outcome=$outcome", listOf("token-abc"), calls)
        }
    }

    @Test
    fun encode_returnsNullWhenPhoneEncryptFailsAfterTokenWasEncrypted() {
        for (outcome in listOf("null", "empty", "blank", "throw")) {
            val seen = mutableListOf<String>()
            val result = PangguaiSessionCodec.encode(session) { plain ->
                seen += plain
                if (plain == session.token) {
                    "enc-token"
                } else {
                    when (outcome) {
                        "null" -> null
                        "empty" -> ""
                        "blank" -> "   "
                        else -> throw IllegalStateException("phone encrypt failed")
                    }
                }
            }
            // phone 失败时整体必须为 null：不能拿只有 token 密文的结果去提交。
            assertNull("phone encrypt outcome=$outcome", result)
            // token 已加密过，phone 也尝试了；失败的半成品不得返回。
            assertEquals("outcome=$outcome", listOf("token-abc", "13800138000"), seen)
        }
    }

    // ------------------------------------------------------------------ decode

    @Test
    fun encodeThenDecode_roundTripsWithInjectedCiphers() {
        val encrypt: (String) -> String? = { plain -> "enc:$plain" }
        val decrypt: (String) -> String? = { cipher ->
            if (cipher.startsWith("enc:")) cipher.removePrefix("enc:") else null
        }
        val encoded = PangguaiSessionCodec.encode(session, encrypt)
        assertNotNull(encoded)
        assertEquals(session, PangguaiSessionCodec.decode(encoded!!.token, encoded.phone, decrypt))
    }

    @Test
    fun decode_decryptsTokenAndPhone_usingInjectedDecrypt() {
        val seen = mutableListOf<String>()
        val decoded = PangguaiSessionCodec.decode("enc:token-abc", "enc:13800138000") { cipher ->
            seen += cipher
            cipher.removePrefix("enc:")
        }
        assertEquals(session, decoded)
        assertEquals(listOf("enc:token-abc", "enc:13800138000"), seen)
    }

    @Test
    fun decode_rejectsMissingBlankOrUnreadableToken_withoutDecryptingPhone() {
        for (tokenCipher in listOf(null, "", "   ")) {
            val calls = mutableListOf<String>()
            assertNull(PangguaiSessionCodec.decode(tokenCipher, "enc:phone") { calls += it; "dec:$it" })
            assertTrue("token 无效时不应解密 phone，实际调用 $calls", calls.isEmpty())
        }

        val calls = mutableListOf<String>()
        assertNull(
            PangguaiSessionCodec.decode("bad-token", "enc:phone") { cipher ->
                calls += cipher
                if (cipher == "bad-token") null else "dec:$cipher"
            },
        )
        assertEquals(listOf("bad-token"), calls)

        // 抛异常、空串、纯空白都视为 token 解密失败，整体为 null（Unreadable）。
        assertNull(PangguaiSessionCodec.decode("tok", "enc:phone") { "" })
        assertNull(PangguaiSessionCodec.decode("tok", "enc:phone") { "   " })
        assertNull(PangguaiSessionCodec.decode("tok", "enc:phone") { throw IllegalStateException("key invalidated") })
        assertNull(PangguaiSessionCodec.decode("tok", null) { throw IllegalStateException("key invalidated") })
    }

    @Test
    fun decode_missingOrBlankPhoneCipher_yieldsEmptyPhoneWithValidToken() {
        val calls = mutableListOf<String>()
        val missing = PangguaiSessionCodec.decode("enc:token-abc", null) { cipher ->
            calls += cipher
            cipher.removePrefix("enc:")
        }
        assertEquals(PangguaiSession("token-abc", ""), missing)
        assertEquals(listOf("enc:token-abc"), calls) // 没有 phone 密文时不调用解密

        calls.clear()
        val blank = PangguaiSessionCodec.decode("enc:token-abc", "   ") { cipher ->
            calls += cipher
            cipher.removePrefix("enc:")
        }
        assertEquals(PangguaiSession("token-abc", ""), blank)
        assertEquals(listOf("enc:token-abc"), calls)
    }

    @Test
    fun decode_unreadablePhone_keepsValidTokenWithEmptyPhone() {
        val tokenCipher = "enc:token-abc"
        val phoneCipher = "enc:phone"
        fun decodeWith(phoneDecrypt: (String) -> String?): PangguaiSession? =
            PangguaiSessionCodec.decode(tokenCipher, phoneCipher) { cipher ->
                if (cipher == tokenCipher) "token-abc" else phoneDecrypt(cipher)
            }

        // phone 解密返回 null / 空串 / 空白 / 抛异常，都只把 phone 降级为空串，token 仍有效。
        assertEquals(PangguaiSession("token-abc", ""), decodeWith { null })
        assertEquals(PangguaiSession("token-abc", ""), decodeWith { "" })
        assertEquals(PangguaiSession("token-abc", ""), decodeWith { "   " })
        assertEquals(
            PangguaiSession("token-abc", ""),
            decodeWith { throw IllegalStateException("phone cipher broken") },
        )
    }
}
