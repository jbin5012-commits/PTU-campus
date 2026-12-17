package com.ptu.campus

import com.ptu.campus.util.NfcParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** NFC 解析纯函数单测（JVM，不依赖 Android 运行时）：RTD_TEXT / RTD_URI 载荷解码。 */
class NfcParserTest {

    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    @Test
    fun textPayloadUtf8Chinese() {
        // status=0x02（UTF-8，语言码长度 2） + "zh" + "校园卡202600000000"
        val text = "校园卡202600000000"
        val tb = text.toByteArray(Charsets.UTF_8)
        val payload = ByteArray(3 + tb.size)
        payload[0] = 0x02
        payload[1] = 'z'.code.toByte()
        payload[2] = 'h'.code.toByte()
        System.arraycopy(tb, 0, payload, 3, tb.size)
        assertEquals(text, NfcParser.decodeTextPayload(payload))
    }

    @Test
    fun textPayloadEmptyIsNull() {
        assertNull(NfcParser.decodeTextPayload(ByteArray(0)))
        // 只有状态字节 + 语言码、无正文 → 空串 → null
        assertNull(NfcParser.decodeTextPayload(bytes(0x02, 'z'.code, 'h'.code)))
    }

    @Test
    fun textPayloadLanguageLengthOutOfRangeIsNull() {
        // langLen=5 但只有 3 字节
        assertNull(NfcParser.decodeTextPayload(bytes(0x05, 'z'.code, 'h'.code)))
    }

    @Test
    fun textPayloadLatin1Fallback() {
        // status=0x80（bit7=1 → ISO-8859-1） + "en" + "A1B2"
        val payload = bytes(0x82, 'e'.code, 'n'.code, 'A'.code, '1'.code, 'B'.code, '2'.code)
        assertEquals("A1B2", NfcParser.decodeTextPayload(payload))
    }

    @Test
    fun uriPayloadHttpsPrefix() {
        // NFC Forum URI RTD：0x02 = "https://www."，0x04 = "https://"
        val rest = "ptu.edu.cn/card?id=202600000000".toByteArray(Charsets.UTF_8)
        val payload = ByteArray(1 + rest.size)
        payload[0] = 0x02
        System.arraycopy(rest, 0, payload, 1, rest.size)
        assertEquals("https://www.ptu.edu.cn/card?id=202600000000", NfcParser.decodeUriPayload(payload))

        val rest2 = "www.ptu.edu.cn/card?id=202600000000".toByteArray(Charsets.UTF_8)
        val payload2 = ByteArray(1 + rest2.size)
        payload2[0] = 0x04
        System.arraycopy(rest2, 0, payload2, 1, rest2.size)
        assertEquals("https://www.ptu.edu.cn/card?id=202600000000", NfcParser.decodeUriPayload(payload2))
    }

    @Test
    fun uriPayloadTelPrefix() {
        // 0x05 = tel:
        val rest = "13800138000".toByteArray(Charsets.UTF_8)
        val payload = ByteArray(1 + rest.size)
        payload[0] = 0x05
        System.arraycopy(rest, 0, payload, 1, rest.size)
        assertEquals("tel:13800138000", NfcParser.decodeUriPayload(payload))
    }

    @Test
    fun uriPayloadNoPrefixCode() {
        // 0x00 = 无前缀，直接是 URI 正文
        val rest = "CAMPUS-2026-0001".toByteArray(Charsets.UTF_8)
        val payload = ByteArray(1 + rest.size)
        payload[0] = 0x00
        System.arraycopy(rest, 0, payload, 1, rest.size)
        assertEquals("CAMPUS-2026-0001", NfcParser.decodeUriPayload(payload))
    }

    @Test
    fun uriPayloadEmptyIsNull() {
        assertNull(NfcParser.decodeUriPayload(ByteArray(0)))
        // 0x00 无前缀 + 空正文 → 空串 → null；只有前缀码无正文 → 前缀本身非空，保留前缀
    }
}
