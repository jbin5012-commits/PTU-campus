package com.ptu.campus

import com.ptu.campus.net.CasLogin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/** 智慧莆院统一认证原生登录的协议细节（滑块求解、AES 凭据、ticket 解析）。 */
class CasLoginTest {

    // ---------------- 滑块求解 ----------------

    /**
     * 构造一张 310x155 的底图：缺口位置 x=[target, target+40) 的像素是缺口底色 (113,123,143)，
     * 拼图块是 40x40 全不透明。求解必须落在 target 上（允许 ±1 的均值误差）。
     */
    @Test
    fun solveOffset_findsGapColorBand() {
        val w = 310
        val h = 155
        val jw = 40
        val jh = 40
        val target = 173
        val px = IntArray(w * h) { i ->
            val x = i % w
            if (x in target until target + jw) 0xFF717B8F.toInt() else 0xFFE8E8E8.toInt()
        }
        val jpx = IntArray(jw * jh) { 0xFFFFFFFF.toInt() }
        val solved = CasLogin.solveOffset(px, w, h, jpx, jw, jh)
        assertTrue("solved=$solved 应接近 $target", kotlin.math.abs(solved - target) <= 1)
    }

    /** 拼图全透明（取图异常）时不能崩，返回 0。 */
    @Test
    fun solveOffset_transparentJigsawReturnsZero() {
        val px = IntArray(100 * 50) { 0xFF000000.toInt() }
        val jpx = IntArray(20 * 20) { 0 }
        assertEquals(0, CasLogin.solveOffset(px, 100, 50, jpx, 20, 20))
    }

    /** 位移上限受底图与拼图宽度约束，不会给出越界值。 */
    @Test
    fun solveOffset_neverExceedsMaxDx() {
        val w = 60
        val h = 40
        val jw = 47
        val jh = 40
        val px = IntArray(w * h) { 0xFF717B8F.toInt() }
        val jpx = IntArray(jw * jh) { 0xFFFFFFFF.toInt() }
        val solved = CasLogin.solveOffset(px, w, h, jpx, jw, jh)
        assertTrue("solved=$solved", solved in 0..(w - jw))
    }

    // ---------------- 加密凭据 ----------------

    /** 滑块明文坐标固定 y=5，与官网一致。 */
    @Test
    fun pointJson_isFixedYFive() {
        assertEquals("{\"x\":123,\"y\":5}", CasLogin.pointJson(123))
    }

    /** captchaVerification = AES-ECB(secretKey, "<token>---<明文坐标>") 的 base64。 */
    @Test
    fun verification_isAesOfTokenAndPoint() {
        val secret = "AbCdEfGh12345678"
        val token = "deadbeefdeadbeefdeadbeefdeadbeef"
        val ver = CasLogin.verification(token, 208, secret)

        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(secret.toByteArray(), "AES"))
        val plain = String(cipher.doFinal(Base64.getDecoder().decode(ver)))
        assertEquals("$token---{\"x\":208,\"y\":5}", plain)
    }

    // ---------------- ticket ----------------

    @Test
    fun ticketOf_readsQueryParameter() {
        assertEquals("ST-123-abc", CasLogin.ticketOf("https://mptu.ic.libtop.com/?ticket=ST-123-abc"))
        assertEquals("ST-9", CasLogin.ticketOf("https://mptu.ic.libtop.com/mine?x=1&ticket=ST-9#/home"))
        assertEquals("ST-1", CasLogin.ticketOf("https://mptu.ic.libtop.com/?ticket=ST-1&state=wechat"))
    }

    @Test
    fun ticketOf_returnsNullWhenAbsent() {
        assertNull(CasLogin.ticketOf("https://mptu.ic.libtop.com/"))
        assertNull(CasLogin.ticketOf(""))
        assertNull(CasLogin.ticketOf("https://mptu.ic.libtop.com/?ticket="))
    }
}
