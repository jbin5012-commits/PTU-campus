package com.ptu.campus

import com.ptu.campus.youxi.YouxiClient
import com.ptu.campus.youxi.YouxiResult
import com.ptu.campus.youxi.YouxiWechatPay
import com.ptu.campus.youxi.YouxiWechatPayBridge
import com.ptu.campus.youxi.YouxiWechatPayResult
import com.ptu.campus.youxi.YOUXI_OFFICIAL_ORDER_LIST_URL
import com.ptu.campus.youxi.mapYouxiWechatPayResult
import com.ptu.campus.youxi.parseYouxiWechatPay
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * 悠洗微信支付（payWay = 2）的请求契约、参数解析与回调映射。
 *
 * 这些测试不访问真实悠洗与微信：只校验发往 `/washer/order/pay/v1` 的请求体、
 * 对服务端下发参数（APP 或公众号两套命名）的容错，以及回调 errCode 的分类。
 */
class YouxiWechatPayTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun client() = YouxiClient(baseUrl = server.url("/").toString().trimEnd('/'), token = "aaa.bbb.ccc")

    private fun takeRequest() = server.takeRequest(5, TimeUnit.SECONDS)!!

    private fun appParams() = YouxiWechatPay(
        appId = "wx-app-id",
        partnerId = "1900000109",
        prepayId = "wx2026122100000000000000000000000001",
        packageValue = "Sign=WXPay",
        nonceStr = "n0nc3",
        timeStamp = "1797830000",
        sign = "SIGNVALUE",
        signType = "MD5",
    )

    // ---------------- 请求契约 ----------------

    @Test
    fun `pay request carries official H5 wechat payWay 2 and a null coupon package`() {
        val body = YouxiClient(baseUrl = "http://127.0.0.1:1/", token = "aaa.bbb.ccc").payOrderBody("YX202612210001")
        assertEquals("YX202612210001", body.getString("orderNo"))
        assertEquals(2, body.getInt("payWay"))
        assertEquals(YouxiClient.WECHAT_PAY_WAY, 2)
        assertTrue(body.has("sellCouponPackageId"))
        assertTrue(body.isNull("sellCouponPackageId"))
        // 只允许这三个字段：不夹带余额、优惠券或会员卡字段。
        assertEquals(setOf("orderNo", "payWay", "sellCouponPackageId"), body.keySet())
    }

    @Test
    fun `balance payment uses the official H5 balance payWay 3`() {
        val body = YouxiClient(baseUrl = "http://127.0.0.1:1/", token = "aaa.bbb.ccc")
            .payOrderBody("YX202612210001", YouxiClient.BALANCE_PAY_WAY)
        assertEquals(3, body.getInt("payWay"))
        assertEquals(YouxiClient.BALANCE_PAY_WAY, 3)
    }

    @Test
    fun `official WeChat order page is the H5 router route`() {
        assertEquals("https://wechat.ulife.group/order", YOUXI_OFFICIAL_ORDER_LIST_URL)
    }

    @Test
    fun `payOrder posts to washer order pay v1 with bearer token and parses payData`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"code":1,"message":"success","success":true,"data":{"payData":"{\"appid\":\"wx-app-id\",\"partnerid\":\"1900000109\",\"prepayid\":\"wx123\",\"package\":\"Sign=WXPay\",\"noncestr\":\"abc\",\"timestamp\":\"1797830000\",\"sign\":\"SIG\"}"}}""",
            ),
        )
        val result = client().payOrder("YX202612210001")
        assertTrue("应解析成功：" + result, result is YouxiResult.Ok)
        val pay = (result as YouxiResult.Ok).value
        assertEquals("wx-app-id", pay.appId)
        assertEquals("1900000109", pay.partnerId)
        assertEquals("wx123", pay.prepayId)
        assertEquals("Sign=WXPay", pay.packageValue)
        assertEquals("abc", pay.nonceStr)
        assertEquals("1797830000", pay.timeStamp)
        assertEquals("SIG", pay.sign)
        assertEquals("MD5", pay.signType)
        assertNull(pay.validationError())

        val request = takeRequest()
        assertEquals("POST", request.method)
        assertTrue(request.path!!.endsWith("/washer/order/pay/v1"))
        assertEquals("Bearer aaa.bbb.ccc", request.getHeader("authorization"))
        val sent = JSONObject(request.body.readUtf8())
        assertEquals("YX202612210001", sent.getString("orderNo"))
        assertEquals(2, sent.getInt("payWay"))
        assertTrue(sent.isNull("sellCouponPackageId"))
    }

    @Test
    fun `payOrder surfaces business failure without inventing parameters`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"code":0,"message":"订单状态不正确","success":false,"data":null}"""),
        )
        val result = client().payOrder("YX202612210001")
        assertTrue(result is YouxiResult.Err)
        assertTrue((result as YouxiResult.Err).message.contains("订单状态不正确"))
    }

    @Test
    fun `payOrder treats 401 as unauthorized`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":401,"message":"unauthorized"}"""))
        val result = client().payOrder("YX202612210001")
        assertTrue(result is YouxiResult.Err)
        assertTrue((result as YouxiResult.Err).unauthorized)
    }

    // ---------------- 参数解析 ----------------

    @Test
    fun `app style parameters parse from an object with camelCase keys`() {
        val pay = parseYouxiWechatPay(
            JSONObject(
                """{"appId":"wx-app-id","partnerId":"1900000109","prepayId":"wx123","packageValue":"Sign=WXPay","nonceStr":"abc","timeStamp":1797830000,"sign":"SIG","signType":"MD5"}""",
            ),
        )
        assertNotNull(pay)
        assertEquals("wx-app-id", pay!!.appId)
        assertEquals("1900000109", pay.partnerId)
        assertEquals("wx123", pay.prepayId)
        assertEquals("Sign=WXPay", pay.packageValue)
        assertEquals("abc", pay.nonceStr)
        assertEquals("1797830000", pay.timeStamp)
        assertEquals("SIG", pay.sign)
        assertEquals("MD5", pay.signType)
        assertNull(pay.validationError())
    }

    @Test
    fun `nested payData object is preferred over outer fields`() {
        val pay = parseYouxiWechatPay(
            JSONObject(
                """{"orderNo":"YX1","payData":{"appid":"wx-app-id","partnerid":"1900000109","prepayid":"wx123","package":"Sign=WXPay","noncestr":"abc","timestamp":"1797830000","sign":"SIG"}}""",
            ),
        )
        assertNotNull(pay)
        assertEquals("wx-app-id", pay!!.appId)
        assertEquals("1900000109", pay.partnerId)
        assertEquals("wx123", pay.prepayId)
        assertNull(pay.validationError())
    }

    @Test
    fun `jsapi style parameters without partnerId parse but cannot be sent as an app payment`() {
        // H5 weChatPay 的参数是公众号 JSAPI 形状：只有 appid/prepayid/…/sign，没有商户号。
        val pay = parseYouxiWechatPay(
            JSONObject(
                """{"appid":"wx-app-id","prepayid":"wx123","package":"prepay_id=wx123","noncestr":"abc","timestamp":"1797830000","sign":"SIG","signType":"MD5"}""",
            ),
        )
        assertNotNull(pay)
        assertEquals("wx-app-id", pay!!.appId)
        assertEquals("", pay.partnerId)
        assertTrue(pay.hasJsapiPayParams)
        val error = pay.validationError()
        assertNotNull(error)
        assertTrue(error!!.contains("partnerId"))
        assertTrue(error.contains("悠洗"))
    }

    @Test
    fun `missing signature fields are reported by name`() {
        val pay = parseYouxiWechatPay(JSONObject("""{"appid":"wx-app-id","prepayid":"wx123"}"""))!!
        assertTrue(!pay.hasJsapiPayParams)
        val error = pay.validationError()
        assertNotNull(error)
        assertTrue(error!!.contains("nonceStr"))
        assertTrue(error.contains("timeStamp"))
        assertTrue(error.contains("sign"))
    }

    @Test
    fun `unrecognised or empty payload yields null`() {
        assertNull(parseYouxiWechatPay(null))
        assertNull(parseYouxiWechatPay(""))
        assertNull(parseYouxiWechatPay(JSONObject("""{"orderNo":"YX1"}""")))
        assertNull(parseYouxiWechatPay("not-json"))
    }

    // ---------------- 回调映射与桥 ----------------

    @Test
    fun `errCode mapping distinguishes success cancel and failure`() {
        assertTrue(mapYouxiWechatPayResult(0, null) is YouxiWechatPayResult.Succeeded)
        assertTrue(mapYouxiWechatPayResult(-2, null) is YouxiWechatPayResult.Cancelled)
        for (code in intArrayOf(-1, -3, -4, -5, -6, -7)) {
            val mapped = mapYouxiWechatPayResult(code, null)
            assertTrue("errCode=$code 应为失败", mapped is YouxiWechatPayResult.Failed)
            assertTrue((mapped as YouxiWechatPayResult.Failed).message.isNotBlank())
        }
        val withDetail = mapYouxiWechatPayResult(-1, "签名错误")
        assertTrue(withDetail is YouxiWechatPayResult.Failed)
        assertTrue((withDetail as YouxiWechatPayResult.Failed).message.contains("签名错误"))
    }

    @Test
    fun `bridge emits delivered results to collectors`() = runBlocking {
        val received = mutableListOf<YouxiWechatPayResult>()
        val job = launch {
            YouxiWechatPayBridge.results.collect { received.add(it) }
        }
        delay(50)
        YouxiWechatPayBridge.markLaunched("wx-app-id")
        assertEquals("wx-app-id", YouxiWechatPayBridge.pendingAppId)
        YouxiWechatPayBridge.deliver(0, null)
        YouxiWechatPayBridge.deliver(-2, null)
        delay(100)
        YouxiWechatPayBridge.clearPending()
        job.cancel()
        assertEquals("", YouxiWechatPayBridge.pendingAppId)
        assertTrue("应收到两次回调：" + received, received.size == 2)
        assertTrue(received[0] is YouxiWechatPayResult.Succeeded)
        assertTrue(received[1] is YouxiWechatPayResult.Cancelled)
    }
}
