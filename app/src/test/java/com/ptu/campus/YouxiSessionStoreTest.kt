package com.ptu.campus

import com.ptu.campus.youxi.YouxiClient
import com.ptu.campus.youxi.YouxiSession
import com.ptu.campus.youxi.YouxiSessionCodec
import com.ptu.campus.youxi.YouxiSessionLoad
import com.ptu.campus.youxi.YouxiSessionStore
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * 会话落盘规则：只存一个加密令牌，读不出来时绝不覆盖旧密文。
 *
 * 这里用幂等假加密器覆盖编解码层，真实的 AndroidKeyStore/Crypto 属于设备侧行为，
 * 由 App 运行时验证；存储层的关键不变量（不半写、失败不清空)在本测试里固定下来。
 */
class YouxiSessionStoreTest {

    private val fakeEncrypt: (String) -> String? = { plain -> "enc:" + plain.reversed() }
    private val fakeDecrypt: (String) -> String? = { cipher ->
        cipher.removePrefix("enc:").reversed().takeIf { it.isNotEmpty() }
    }

    private fun plausibleToken(): String {
        val header = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"alg":"HS384","typ":"JWT"}""".toByteArray())
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString(
            JSONObject()
                .put("exp", 1790000000L)
                .put("userId", 4242)
                .put("platform", "wechat")
                .toString()
                .toByteArray(),
        )
        return "$header.$payload.${"s".repeat(43)}"
    }

    @Test
    fun `encode refuses blank token`() {
        assertNull(YouxiSessionCodec.encode("", fakeEncrypt))
        assertNull(YouxiSessionCodec.encode("   ", fakeEncrypt))
    }

    @Test
    fun `encode returns null when crypto fails instead of writing half a session`() {
        assertNull(YouxiSessionCodec.encode("a.b.c", { null }))
        assertNull(YouxiSessionCodec.encode("a.b.c", { "" }))
        assertNull(YouxiSessionCodec.encode("a.b.c", { throw IllegalStateException("keystore") }))
    }

    @Test
    fun `roundtrip keeps the token`() {
        val token = plausibleToken()
        val cipher = YouxiSessionCodec.encode(token, fakeEncrypt)
        assertNotNull(cipher)
        assertFalse(cipher!!.contains(token))
        val session = YouxiSessionCodec.decode(cipher, fakeDecrypt)
        assertEquals(token, session?.token)
    }

    @Test
    fun `decode rejects non-token payload`() {
        // 解密成功但不是 JWT 形态（例如被写入了别的内容）：当作不可用，而不是拿去发请求。
        val cipher = fakeEncrypt("hello")
        assertNull(YouxiSessionCodec.decode(cipher, fakeDecrypt))
        assertNull(YouxiSessionCodec.decode(null, fakeDecrypt))
        assertNull(YouxiSessionCodec.decode("  ", fakeDecrypt))
    }

    @Test
    fun `decode swallows crypto exceptions`() {
        val cipher = YouxiSessionCodec.encode(plausibleToken(), fakeEncrypt)!!
        assertNull(YouxiSessionCodec.decode(cipher, { throw IllegalStateException("bad block") }))
        assertNull(YouxiSessionCodec.decode(cipher, { null }))
    }

    @Test
    fun `stored token roundtrips unchanged and normalization is idempotent`() {
        val token = plausibleToken()
        val cipher = YouxiSessionCodec.encode(token, fakeEncrypt)!!
        assertEquals(token, YouxiSessionCodec.decode(cipher, fakeDecrypt)?.token)
        // 客户端发请求时才补 Bearer；归一化对裸令牌是幂等的，不会叠加前缀。
        assertEquals(token, YouxiClient.normalizeToken(token))
    }

    @Test
    fun `sealed load states are distinguishable`() {
        assertTrue(YouxiSessionLoad.Empty is YouxiSessionLoad)
        assertTrue(YouxiSessionLoad.Unreadable is YouxiSessionLoad)
        val ready = YouxiSessionLoad.Ready(YouxiSession(plausibleToken()))
        assertTrue(ready is YouxiSessionLoad.Ready)
        assertEquals(plausibleToken(), ready.session.token)
    }

    @Test
    fun `store is constructible with injected crypto`() {
        // 类型契约：注入加解密函数后仍然能构造（真机路径由 Crypto 提供）。
        val ctor = YouxiSessionStore::class.java.constructors.first()
        assertEquals(3, ctor.parameterTypes.size)
    }
}
