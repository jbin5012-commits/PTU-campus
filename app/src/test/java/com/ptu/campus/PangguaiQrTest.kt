package com.ptu.campus

import com.ptu.campus.pangguai.PangguaiQr
import com.ptu.campus.pangguai.PangguaiTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 设备二维码解析回归：只接受原 App 使用的四个设备字段。 */
class PangguaiQrTest {
    @Test
    fun fullUrl_prefersNqtOverOtherFields() {
        val target = PangguaiQr.parse("https://example.test/scan?IMEI=860000000000001&SN=SN-2&NQT=nqt-123&goodsId=g-1")
        assertEquals(PangguaiTarget("NQT", "nqt-123"), target)
    }

    @Test
    fun missingNqt_fallsBackToImeiThenSnThenGoodsId() {
        assertEquals(PangguaiTarget("IMEI", "860000000000001"), PangguaiQr.parse("https://x/scan?SN=S&IMEI=860000000000001"))
        assertEquals(PangguaiTarget("SN", "SN-2"), PangguaiQr.parse("https://x/scan?goodsId=g-1&SN=SN-2"))
        assertEquals(PangguaiTarget("goodsId", "g-1"), PangguaiQr.parse("https://x/scan?goodsId=g-1"))
    }

    @Test
    fun rawQueryAndCaseInsensitiveNames_areAccepted() {
        assertEquals(PangguaiTarget("NQT", "abc"), PangguaiQr.parse("nqt=abc&imei=123"))
        assertEquals(PangguaiTarget("IMEI", "123"), PangguaiQr.parse("SN=&IMEI=123"))
        assertEquals(PangguaiTarget("NQT", "abc"), PangguaiQr.parse("https://x/p?NQT=abc#fragment"))
    }

    @Test
    fun percentEncodedValues_areDecodedAndTrimmed() {
        val target = PangguaiQr.parse("https://x/p?NQT=%20abc%2B123%2F%3D%20")
        assertEquals(PangguaiTarget("NQT", "abc+123/="), target)
    }

    @Test
    fun unknownBlankOversizedAndControlValues_areRejected() {
        assertNull(PangguaiQr.parse(""))
        assertNull(PangguaiQr.parse("plain text without fields"))
        assertNull(PangguaiQr.parse("https://x/p?foo=bar"))
        assertNull(PangguaiQr.parse("https://x/p?NQT="))
        assertNull(PangguaiQr.parse("https://x/p?NQT=%20%20"))
        assertNull(PangguaiQr.parse("https://x/p?NQT=" + "a".repeat(513)))
        assertNull(PangguaiQr.parse("https://x/p?NQT=abc%0Adef"))
        assertNull(PangguaiQr.parse("https://x/p?NQT=abc" + "x".repeat(2048)))
        // 前一个字段无效时仍可继续使用低优先级字段。
        assertEquals(PangguaiTarget("SN", "ok"), PangguaiQr.parse("NQT=&SN=ok"))
    }

    @Test
    fun explicitMode_allowsOnlyOfficialFieldsAndTrimsValue() {
        assertEquals(PangguaiTarget("NQT", "abc"), PangguaiQr.explicit("NQT", " abc "))
        assertEquals(PangguaiTarget("goodsId", "g-1"), PangguaiQr.explicit("goodsId", "g-1"))
        assertNull(PangguaiQr.explicit("foo", "abc"))
        assertNull(PangguaiQr.explicit("NQT", ""))
        assertNull(PangguaiQr.explicit("NQT", "a\nb"))
        assertNull(PangguaiQr.explicit("IMEI", "1".repeat(513)))
    }
}
