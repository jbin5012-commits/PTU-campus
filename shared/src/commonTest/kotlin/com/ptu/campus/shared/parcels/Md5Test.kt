package com.ptu.campus.shared.parcels

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * MD5 的 RFC 1321 官方向量 + padding 边界（55 / 56 / 64 字节）+ 多分组长输入。
 *
 * 这些用例同时保护一件事：实现必须能在 common 里跑，不能依赖
 * `java.security.MessageDigest`（那会让 iOS 目标编译失败）。
 */
class Md5Test {

    @Test
    fun rfc1321Vectors() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", Md5.hex(""))
        assertEquals("0cc175b9c0f1b6a831c399e269772661", Md5.hex("a"))
        assertEquals("900150983cd24fb0d6963f7d28e17f72", Md5.hex("abc"))
        assertEquals("f96b697d7cb7938d525a2f31aaf161d0", Md5.hex("message digest"))
        assertEquals("c3fcd3d76192e4007dfb496cca67e13b", Md5.hex("abcdefghijklmnopqrstuvwxyz"))
        assertEquals(
            "57edf4a22be3c955ac49da2e2107b67a",
            Md5.hex("12345678901234567890123456789012345678901234567890123456789012345678901234567890")
        )
    }

    @Test
    fun paddingBoundaries() {
        // 55 字节：刚好还能塞进一个分组（末位长度字段前）
        assertEquals("ef1772b6dff9a122358552954ad0df65", Md5.hex("a".repeat(55)))
        // 56 字节：必须多开一个分组
        assertEquals("3b0c8ac703f828b04c6c197006d17218", Md5.hex("a".repeat(56)))
        // 64 字节：整分组
        assertEquals("014842d480b571495a4a0363793f7367", Md5.hex("a".repeat(64)))
        // 多分组
        assertEquals("cabe45dcc9ae5b66ba86600cca6b8ba8", Md5.hex("a".repeat(1000)))
    }

    @Test
    fun utf8Input() {
        assertEquals("089b4943ea034acfa445d050c7913e55", Md5.hex("中文测试"))
        assertEquals(Md5.hex("中文测试"), Md5.hex("中文测试".encodeToByteArray()))
    }
}
