package com.ptu.campus.shared.wanxiao

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 手写 AES-128-ECB / 3DES-CBC 的向量校验。
 *
 * 期望值由 Python `cryptography` 生成（key=ASCII 字符串、IV="66666666"、PKCS7/PKCS5 填充），
 * 其中 AES 第一条与 Android 端 WanxiaoEnergyTest 抓到的真实服务端密文完全一致，
 * 说明两端协议参数（16 字符 ASCII key / ECB / PKCS7）没有偏差。
 */
class WanxiaoCryptoTest {

    // ------------------------------------------------------------ Base64

    @Test
    fun base64_roundtrip_matches_known_values() {
        assertEquals("", WanxiaoCrypto.base64Encode(ByteArray(0)))
        assertEquals("YQ==", WanxiaoCrypto.base64Encode("a".encodeToByteArray()))
        assertEquals("YWI=", WanxiaoCrypto.base64Encode("ab".encodeToByteArray()))
        assertEquals("YWJj", WanxiaoCrypto.base64Encode("abc".encodeToByteArray()))
        assertEquals("5Lit5paH", WanxiaoCrypto.base64Encode("中文".encodeToByteArray()))
        assertEquals("中文", WanxiaoCrypto.base64Decode("5Lit5paH").decodeToString())
        // 带换行的 Base64（部分网关会折行）也要能解
        assertEquals("abc", WanxiaoCrypto.base64Decode("YWJj\n").decodeToString())
    }

    // ------------------------------------------------------------ AES-128-ECB

    @Test
    fun aes_ecb_matches_server_vector() {
        // 真实服务端（SWAEEncryptServlet）抓包向量，Android 端同一条断言。
        assertEquals(
            "avG6zXf1reHnPbuQWkCjczXD6K5IjdhLEhUpODNbyb8=",
            WanxiaoCrypto.aesEncrypt("{\"cmd\":\"getbindroom\"}", "179699ABCDEFGHIJ"),
        )
    }

    @Test
    fun aes_ecb_matches_generated_vectors() {
        assertEquals(
            "x9UaSF3xcZdkPronipafnoz471rhwMzysiDS5azZpkU=",
            WanxiaoCrypto.aesEncrypt("1234567890123456", "202612ABCDEFGHIJ"),
        )
        assertEquals("uSEmWvdGy0EsAB9yvoxuSg==", WanxiaoCrypto.aesEncrypt("", "179699ABCDEFGHIJ"))
        assertEquals(
            "t60CK0Fzkr9W5M1GviZcZtftxMgU2/8nPP18NL970M8=",
            WanxiaoCrypto.aesEncrypt("Tou-6M\"86,KwTdzTK", "ocb7spShMFlRFsvr"),
        )
        assertEquals(
            "9PUlIMULyClbWmf2dvyOSyShRFMhiGyuiadPCaDPPok=",
            WanxiaoCrypto.aesEncrypt("eRU}UT62WTUnBb2pI", "fDWJcdSxFvqcOePA"),
        )
        assertEquals(
            "s8uM1nsEyPZGnGm63gAps3d0AtxI5g6uv3rtNt3aHTI=",
            WanxiaoCrypto.aesEncrypt("uRRIS-deac3oCn3Hi", "YNoUFaw4SiOkbK7r"),
        )
    }

    @Test
    fun aes_ecb_roundtrip() {
        val plain = "{\"param\":\"{\\\"cmd\\\":\\\"getbindroom\\\"}\",\"customercode\":\"1355\"}"
        val cipher = WanxiaoCrypto.aesEncrypt(plain, "202612ABCDEFGHIJ")
        assertEquals(plain, WanxiaoCrypto.aesDecrypt(cipher, "202612ABCDEFGHIJ"))
        assertEquals(
            "{\"cmd\":\"getbindroom\"}",
            WanxiaoCrypto.aesDecrypt("avG6zXf1reHnPbuQWkCjczXD6K5IjdhLEhUpODNbyb8=", "179699ABCDEFGHIJ"),
        )
    }

    // ------------------------------------------------------------ 3DES/CBC

    @Test
    fun des_ede_cbc_matches_generated_vectors() {
        val iv = "66666666"
        assertEquals(
            "NeE1GoSSrKXNSOhbAgeo+esAbmdHaX6q",
            WanxiaoCrypto.desEdeEncrypt("2gACmCPxXEqh i5PPLEpM7J", "o0SAhh2OiWsGtI9gVovUqMcQ", iv),
        )
        assertEquals(
            "ufmiyLZl+mI=",
            WanxiaoCrypto.desEdeEncrypt("xZ9w1hL", "8Mx7A1I9VsKIB1JhwCDV6PMI", iv),
        )
        assertEquals(
            "QzDR94b2svYTfdXNTMNxeAbG/XlJnKFqUY5jjhklORR2TgjDfuKh/+AoEwmlwIXwnAxvfGHhnck=",
            WanxiaoCrypto.desEdeEncrypt(
                ",IU5:v,e7Pb905Cd9YnQFqIP2aqQM97hbOGYwaTQtCeqcfHBXX",
                "HDA3OXtYUJlFgIslWfEt0CRZ",
                iv,
            ),
        )
        assertEquals("5vFJLCeDqAw=", WanxiaoCrypto.desEdeEncrypt("-", "ra7j931P6t4GtDPVtTdwsLiA", iv))
        assertEquals(
            "7BAIMaQ+d0f+nqCdXC3T+z2Mcu0vLaG3",
            WanxiaoCrypto.desEdeEncrypt("4kzJdMz5UB8P3 EZgMnUiLw", "XOdesvwRSNBQpKqG4ppAC8QC", iv),
        )
        assertEquals("COahwQsfsCrw/cfI2InGrw==", WanxiaoCrypto.desEdeEncrypt("CP3O5iB0", "hvHTS0lulRPpbckvwNvTR14H", iv))
        assertEquals(
            "dhyz7qbaXpXd2oGzg9ZpeQJW2Sc4PTQf",
            WanxiaoCrypto.desEdeEncrypt("zgR{lnBb{CQiFklx", "BIyWPI4YgLVHkUmnIWXaNPdk", iv),
        )
        assertEquals("WxztjgUTI/4=", WanxiaoCrypto.desEdeEncrypt("Q", "twasgVj9zcCDEPsytaJUnlpZ", iv))
        assertEquals(
            "d2mY4iYrO+L5sJB+UhlEpFrYhARpKnA4",
            WanxiaoCrypto.desEdeEncrypt("ueS,h{gpzZ,}Sh-Ez4y{15j", "WulzAIeSTPtWSUoJqYarcpe0", iv),
        )
        assertEquals("XR7XiK9WRAA=", WanxiaoCrypto.desEdeEncrypt("R", "iKaLZyVDu24GeKTqEax5zS0B", iv))
    }

    @Test
    fun des_ede_cbc_roundtrip() {
        val key = "HDA3OXtYUJlFgIslWfEt0CRZ"
        val iv = "66666666"
        val plain = "{\"appCode\":\"M002\",\"deviceId\":\"device-1\",\"requestMethod\":\"cam_iface46/loginnew.action\"}"
        val cipher = WanxiaoCrypto.desEdeEncrypt(plain, key, iv)
        assertEquals(plain, WanxiaoCrypto.desEdeDecrypt(cipher, key, iv))
    }

    @Test
    fun des_ede_decrypts_known_vector() {
        assertEquals(
            "xZ9w1hL",
            WanxiaoCrypto.desEdeDecrypt("ufmiyLZl+mI=", "8Mx7A1I9VsKIB1JhwCDV6PMI", "66666666"),
        )
    }

    @Test
    fun align_padding_is_always_added() {
        // 8 字节整块的明文也要补满一整块（PKCS5 与 Java 默认行为一致）
        val cipher = WanxiaoCrypto.desEdeEncrypt("0123456789ABCDEF", "0123456789abcdef01234567", "66666666")
        assertEquals("zH9lzSrEpOgpB8HxpK69h0zQWT7hUw01", cipher)
    }

    @Test
    fun rejects_short_keys() {
        var threw = false
        try {
            WanxiaoCrypto.aesEncrypt("x", "short")
        } catch (e: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw, "AES 密钥不足 16 字节应抛 IllegalArgumentException")
    }
}
