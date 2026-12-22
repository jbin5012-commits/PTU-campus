package com.ptu.campus

import com.ptu.campus.net.SecondClassOauthWeb
import com.ptu.campus.net.SecondClassWechatOauth
import com.ptu.campus.wechat.WechatLauncher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 微信授权 WebView 的导航策略（1.9.2 白屏修复）。
 *
 * 白屏的根因是授权 WebView 在 `onPageStarted` 里对**每一个** URL 都 `stopLoading()`，
 * 入口页与微信授权页的正文一帧都没画出来。下面的断言把「什么时候可以停文档」
 * 「哪一跳才算微信带回的结果」钉死，避免以后又被改回「一律停」。
 *
 * 这些用例只跑纯 JVM：`webViewClient` 的回调属于 Android 框架，本机离线无法实例化，
 * 所以把判定逻辑抽在 [SecondClassOauthWeb] 里单独验证。
 */
class SecondClassOauthWebViewTest {

    // ---------------- stopLoading 策略 ----------------

    @Test
    fun stopDocument_neverOnEntryOrAuthorizePage() {
        // 这两类地址都是「要渲染的正文」，停了就是白屏（1.9.2 的实际表现）。
        assertFalse(SecondClassOauthWeb.shouldStopDocument(SecondClassWechatOauth.authEntryUrl()))
        assertFalse(SecondClassOauthWeb.shouldStopDocument("https://wx.cezone.cn/wechat/"))
        assertFalse(
            SecondClassOauthWeb.shouldStopDocument(
                "https://open.weixin.qq.com/connect/oauth2/authorize?appid=wxaf284e19fd510986" +
                    "&redirect_uri=https%3A%2F%2Fwx.cezone.cn%2Fwechat%2F&response_type=code" +
                    "&scope=snsapi_userinfo&state=dskt#wechat_redirect",
            ),
        )
        assertFalse(SecondClassOauthWeb.shouldStopDocument(null))
        assertFalse(SecondClassOauthWeb.shouldStopDocument(""))
    }

    @Test
    fun stopDocument_onlyOnGrantedCallback() {
        assertTrue(
            SecondClassOauthWeb.shouldStopDocument(
                "https://wx.cezone.cn/wechat/?code=0a1B2c3D4e5F6g7H&state=dskt",
            ),
        )
        assertTrue(
            SecondClassOauthWeb.shouldStopDocument(
                "https://wx.cezone.cn/wechat/?code=ZZ99&state=dskt#/ptu/stdnt",
            ),
        )
        // state 在 code 前面也是微信自己的写法之一。
        assertTrue(SecondClassOauthWeb.shouldStopDocument("https://wx.cezone.cn/wechat/?state=dskt&code=Q1"))
        // 微信拒绝授权同样是「带回结果」，停下来立刻报错，不要留白页。
        assertTrue(SecondClassOauthWeb.shouldStopDocument("https://wx.cezone.cn/wechat/?errcode=40029&errmsg=invalid"))
    }

    @Test
    fun callbackMark_ignoresUnrelatedCodeParameters() {
        // 站点自己的 `?code=`（统计/分享码）没有官方 state，不能当授权码。
        assertNull(SecondClassOauthWeb.callbackMark("https://wx.cezone.cn/wechat/?code=share123"))
        // 授权页本身的 `response_type=code` 不是结果。
        assertNull(SecondClassOauthWeb.callbackMark(SecondClassWechatOauth.authorizeUrl()))
        // hash 路由里的 code 字样也不能误判。
        assertNull(SecondClassOauthWeb.callbackMark("https://wx.cezone.cn/wechat/#/ptu/login?code=abc&state=dskt"))
        // 不在学校 / 微信域名下的 code 一律不认。
        assertNull(SecondClassOauthWeb.callbackMark("https://example.com/cb?code=abc&state=dskt"))
        assertNull(SecondClassOauthWeb.callbackMark(null))
    }

    @Test
    fun callbackMark_readsCodeAndError() {
        val ok = SecondClassOauthWeb.callbackMark("https://wx.cezone.cn/wechat/?code=0a1B2c3D4e5F6g7H&state=dskt")
        assertNotNull(ok)
        assertEquals("0a1B2c3D4e5F6g7H", ok!!.code)
        assertEquals("", ok.errorCode)

        val denied = SecondClassOauthWeb.callbackMark(
            "https://wx.cezone.cn/wechat/?errcode=40029&errmsg=invalid%20code",
        )
        assertNotNull(denied)
        assertEquals("40029", denied!!.errorCode)
        assertEquals("invalid code", denied.errorMessage)
        assertTrue(denied.code.isEmpty())
    }

    // ---------------- 重试 / 入口 ----------------

    @Test
    fun reenterFromEntry_whenUrlIsNotOfficialH5() {
        // 落到微信授权页或出错页：应从官方入口重新进，别复用已消费的 state。
        assertTrue(SecondClassOauthWeb.shouldReenterFromEntry("https://open.weixin.qq.com/connect/oauth2/authorize?appid=wx"))
        assertTrue(SecondClassOauthWeb.shouldReenterFromEntry("about:blank"))
        assertTrue(SecondClassOauthWeb.shouldReenterFromEntry(""))
        // 已经在官方 H5 里：原地 reload 就够。
        assertFalse(SecondClassOauthWeb.shouldReenterFromEntry(SecondClassWechatOauth.authEntryUrl()))
    }

    // ---------------- UA ----------------

    @Test
    fun wechatUa_isAppendedOnceAndStableAcrossRuns() {
        val system = "Mozilla/5.0 (Linux; Android 14; PKG110) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"
        val once = SecondClassOauthWeb.applyWechatUa(system)
        assertTrue(once, once.startsWith(system))
        assertTrue(once, once.contains("MicroMessenger/"))
        assertTrue(once, once.contains("WeChat/"))
        // 同一个 WebSettings 第二次读出来的已经是补过的 UA：必须原样返回，不能拼出两段。
        assertEquals(once, SecondClassOauthWeb.applyWechatUa(once))
        assertEquals(once, SecondClassOauthWeb.applyWechatUa(once + " "))
        assertEquals(1, Regex("MicroMessenger/").findAll(once).count())
    }

    @Test
    fun wechatUa_keepsSystemDalvikSegment() {
        // 1.9.2 首版把整串换成官方 H5 的 UA（丢了 Dalvik 段），微信侧直接回空文档。
        val system = "Mozilla/5.0 (Linux; U; Android 13; zh-cn; PKG110 Build/TP1A) AppleWebKit/537.36"
        assertTrue(SecondClassOauthWeb.applyWechatUa(system).startsWith(system))
    }

    @Test
    fun wechatUa_alreadyWechatUaIsUntouched() {
        // SecondClassClient.UA 本身就是微信内核 UA，再补一段就是重复标记。
        val already = com.ptu.campus.net.SecondClassClient.UA
        assertTrue(SecondClassOauthWeb.looksLikeWechat(already))
        assertEquals(already, SecondClassOauthWeb.applyWechatUa(already))
        assertFalse(SecondClassOauthWeb.looksLikeWechat("Mozilla/5.0 (Linux; Android 14)"))
        assertFalse(SecondClassOauthWeb.looksLikeWechat(null))
    }

    // ---------------- 白屏判定 ----------------

    @Test
    fun blankDocument_readsJavaScriptResult() {
        // evaluateJavascript 交回的是 JSON 字面量。
        assertTrue(SecondClassOauthWeb.looksBlank("\"\""))
        assertTrue(SecondClassOauthWeb.looksBlank("\"   \""))
        assertTrue(SecondClassOauthWeb.looksBlank("null"))
        assertFalse(SecondClassOauthWeb.looksBlank("\"x\""))
        assertFalse(SecondClassOauthWeb.looksBlank("\"\\u4e2d\\u6587\""))
    }

    @Test
    fun blankPageHint_alwaysActionable() {
        val authorize = SecondClassOauthWeb.blankPageHint("https://open.weixin.qq.com/connect/oauth2/authorize?x=1")
        assertTrue(authorize, authorize.contains("微信授权页"))
        assertTrue(authorize, authorize.contains("重试"))
        val h5 = SecondClassOauthWeb.blankPageHint("https://wx.cezone.cn/wechat/")
        assertTrue(h5, h5.contains("官方页面"))
        assertTrue(h5, h5.contains("换一条路"))
        // 任何输入都要给出一句话，绝不允许空白提示。
        assertTrue(SecondClassOauthWeb.blankPageHint(null).isNotBlank())
        assertTrue(SecondClassOauthWeb.blankPageHint("https://example.com/").isNotBlank())
    }

    // ---------------- 深链交给微信 ----------------

    @Test
    fun wechatScheme_onlyWechatLinksAreHandedOff() {
        assertTrue(WechatLauncher.isWechatScheme("weixin://"))
        assertTrue(WechatLauncher.isWechatScheme("weixin://wap/pay?prepayid=1"))
        // 公众号自定义 scheme：wx + AppID。
        assertTrue(WechatLauncher.isWechatScheme("wx${SecondClassWechatOauth.DEFAULT_APP_ID}://oauth?state=dskt"))
        assertFalse(WechatLauncher.isWechatScheme("https://open.weixin.qq.com/connect/oauth2/authorize"))
        assertFalse(WechatLauncher.isWechatScheme("wxms.cezone.cn"))
        assertFalse(WechatLauncher.isWechatScheme("about:blank"))
        assertFalse(WechatLauncher.isWechatScheme(""))
    }
}
