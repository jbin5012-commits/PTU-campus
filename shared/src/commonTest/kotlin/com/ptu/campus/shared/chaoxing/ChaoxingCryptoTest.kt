package com.ptu.campus.shared.chaoxing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * 学习通登录加密的已知答案测试。
 *
 * 期望值用 Python `cryptography` 的 AES-128-CBC/PKCS7 生成（key = iv = login.js 常量），
 * 与 Android `CxAes` 的输出一致；这里把它钉住，避免哪天换实现时静默改变密文。
 */
class ChaoxingCryptoTest {

    @Test
    fun `login field encryption matches recorded ciphertext`() {
        assertEquals("q8bAMVGZKPm31QE8CjKBpw==", ChaoxingCrypto.encryptLoginField("test123"))
        assertEquals("LBnlA+eOkb5lq0LKf4LmcQ==", ChaoxingCrypto.encryptLoginField("张三"))
        assertEquals(
            "hmUF/tdyZDwfeahGBesCEAAvdr+vfwefCe/qjDPK7dA=",
            ChaoxingCrypto.encryptLoginField("0123456789abcdef"),
        )
    }

    @Test
    fun `rejects keys that are not 16 bytes`() {
        assertNull(ChaoxingCrypto.aesCbcEncrypt("x", "short", "short"))
        assertNull(ChaoxingCrypto.aesCbcEncrypt("x", ChaoxingCrypto.LOGIN_KEY, "bad"))
    }

    @Test
    fun `endpoints mirror the android client`() {
        assertEquals(
            "https://passport2.chaoxing.com/login?fid=2187&refer=https%3A%2F%2Fi.chaoxing.com",
            ChaoxingEndpoints.loginPage("2187"),
        )
        assertEquals(
            "https://mooc1-api.chaoxing.com/phone/moocAnalysis/workList?courseId=1&classId=2",
            ChaoxingEndpoints.workList("1", "2"),
        )
        assertEquals(
            "https://mooc1-api.chaoxing.com/work/phone/task-work?taskrefId=1",
            ChaoxingEndpoints.detailUrl("/work/phone/task-work?taskrefId=1"),
        )
        assertEquals(
            "https://mooc1-api.chaoxing.com/work/phone/task-work?taskrefId=1",
            ChaoxingEndpoints.detailUrl("work/phone/task-work?taskrefId=1"),
        )
        assertEquals("https://x.example/a", ChaoxingEndpoints.detailUrl("https://x.example/a"))
    }
}
