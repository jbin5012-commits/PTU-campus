package com.ptu.campus

import com.ptu.campus.pangguai.PangguaiQr
import com.ptu.campus.pangguai.PangguaiTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 补充 PangguaiQrTest 未覆盖的解析边界：重复参数、非法转义、值内 '='、首尾空白与长度上界。 */
class PangguaiQrEdgeTest {
    @Test
    fun duplicateParameters_keepFirstExactMatch() {
        assertEquals(PangguaiTarget("NQT", "first"), PangguaiQr.parse("https://x/p?NQT=first&NQT=second"))
        assertEquals(PangguaiTarget("SN", "first"), PangguaiQr.parse("SN=first&SN=second&SN=third"))
        // 空值不会占位，后续同名字段的合法值仍可用。
        assertEquals(PangguaiTarget("NQT", "later"), PangguaiQr.parse("NQT=&NQT=later"))
        // 高优先级字段压过其它字段，但同一字段的重复项仍取第一个。
        assertEquals(
            PangguaiTarget("NQT", "one"),
            PangguaiQr.parse("IMEI=first-imei&NQT=one&IMEI=second-imei&NQT=two"),
        )
    }

    @Test
    fun malformedPercentEscapes_fallBackToRawValueWithoutThrowing() {
        // URLDecoder 抛 IllegalArgumentException 时回退到原始字符串（不崩溃、不丢弃字段）。
        assertEquals(PangguaiTarget("NQT", "abc%ZZdef"), PangguaiQr.parse("https://x/p?NQT=abc%ZZdef"))
        assertEquals(PangguaiTarget("IMEI", "123%2"), PangguaiQr.parse("IMEI=123%2"))
        assertEquals(PangguaiTarget("NQT", "100%"), PangguaiQr.parse("NQT=100%"))
        // 截断的 UTF-8 转义会解码为替换字符，但不应抛异常。
        assertEquals(PangguaiTarget("NQT", "\uFFFD"), PangguaiQr.parse("NQT=%FF"))
    }

    @Test
    fun equalsSignsInsideValue_andRawQueryWithFragment_areHandled() {
        // 只按第一个 '=' 拆 key/value，value 中的 '=' 保留。
        assertEquals(PangguaiTarget("NQT", "a=b=c"), PangguaiQr.parse("https://x/p?NQT=a=b=c"))
        assertEquals(PangguaiTarget("NQT", "a=b"), PangguaiQr.parse("NQT=a=b"))
        // 没有 '?' 的裸 query 也会在 '#' 处截断 fragment。
        assertEquals(PangguaiTarget("NQT", "abc"), PangguaiQr.parse("NQT=abc#fragment"))
        assertEquals(PangguaiTarget("goodsId", "g-1"), PangguaiQr.parse("goodsId=g-1#frag?NQT=ignored"))
    }

    @Test
    fun surroundingWhitespaceAndKeyNameWhitespace_areTrimmed() {
        assertEquals(PangguaiTarget("NQT", "abc"), PangguaiQr.parse("   https://x/p?NQT=abc   "))
        assertEquals(PangguaiTarget("NQT", "abc"), PangguaiQr.parse(" NQT = abc "))
        assertEquals(PangguaiTarget("SN", "sn-1"), PangguaiQr.parse(" \tSN=  sn-1 \n "))
        assertNull(PangguaiQr.parse("   "))
    }

    @Test
    fun valueLengthBoundary_512Accepted_513Rejected() {
        val ok = "a".repeat(512)
        assertEquals(PangguaiTarget("NQT", ok), PangguaiQr.parse("NQT=$ok"))
        assertEquals(PangguaiTarget("NQT", ok), PangguaiQr.explicit("NQT", "  $ok  "))
        assertNull(PangguaiQr.parse("NQT=${ok}a"))
        assertNull(PangguaiQr.explicit("NQT", "${ok}a"))
    }
}
