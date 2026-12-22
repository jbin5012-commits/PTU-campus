package com.ptu.campus

import com.ptu.campus.pangguai.PangguaiClient
import com.ptu.campus.pangguai.PangguaiResult
import com.ptu.campus.ui.isValidPhone
import com.ptu.campus.ui.maskPhone
import com.ptu.campus.ui.normalizePhone
import okhttp3.OkHttpClient
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/** 胖乖生活只读接入的协议、解析与失败分支回归；不访问真实服务、不发送短信。 */
class PangguaiClientTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun client(token: String = "tok_123") = PangguaiClient(
        baseUrl = server.url("/").toString().trimEnd('/'),
        token = token,
        http = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .build(),
        clock = { 1700000000000L },
        brand = "OnePlus",
        androidRelease = "17",
        deviceId = "",
    )

    private fun ok(data: String) = MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "application/json; charset=utf-8")
        .setBody("""{"code":0,"msg":"成功","data":$data}""")

    @Test
    fun signedRequest_matches_python_client_reference() {
        val client = PangguaiClient(baseUrl = "https://userapi.qiekj.com", token = "tok_123", brand = "OnePlus", androidRelease = "17")
        val signed = client.signedRequest("/goods/scan/v2", listOf("NQT" to "ABC123"), timestamp = 1700000000000L)
        assertEquals("https://userapi.qiekj.com/goods/scan/v2", signed.url)
        assertEquals("f58f08d14892bd157839890c681c1658ae29d00ebc1169c397c91adc5d10ca3c", signed.headers["sign"])
        assertEquals("NQT=ABC123&token=tok_123", signed.body)
        assertEquals("tok_123", signed.headers["Authorization"])
        assertEquals("1.153.0", signed.headers["Version"])
        assertEquals("android_app", signed.headers["channel"])
        assertEquals("OnePlus", signed.headers["phoneBrand"])
        assertEquals("1700000000000", signed.headers["timestamp"])
        assertTrue(signed.headers.getValue("User-Agent").startsWith("QEUser/1.153.0 (com.qiekj.user; build:405; Android 17;"))
        assertEquals("application/x-www-form-urlencoded;charset=UTF-8", signed.headers["Content-Type"])
    }

    @Test
    fun scan_posts_field_and_parses_device_entry() {
        server.enqueue(ok("""{"id":"goods-77","categoryCode":"water","categoryName":"饮水机","type":"1","shopId":123,"shopCanReserve":true}"""))
        val result = client().scan("NQT", "ABC123")
        val scan = (result as? PangguaiResult.Ok)?.value ?: error("scan should succeed")
        assertEquals("goods-77", scan.id)
        assertEquals("water", scan.categoryCode)
        assertEquals("饮水机", scan.categoryName)
        assertEquals("123", scan.shopId)
        assertTrue(scan.shopCanReserve)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/goods/scan/v2", request.path)
        assertEquals("NQT=ABC123&token=tok_123", request.body.readUtf8())
        assertEquals("tok_123", request.getHeader("Authorization"))
        assertEquals("1700000000000", request.getHeader("timestamp"))
        assertEquals(64, request.getHeader("sign")?.length)
    }

    @Test
    fun goodsDetails_parses_fields_and_device_notice() {
        server.enqueue(
            ok(
                """{"goodsId":"g-1","name":" 东苑饮水机 ","categoryCode":"water","brandName":"美的","orgName":"校园运营","shopId":"9","machineId":"M-9","payTypes":[2,"32","x"],"isBluetooth":1,"isReserve":1,"remainTime":42,"deviceErrorCode":"0","deviceErrorMsg":"","announcementContent":" <p>请自带水杯</p> ","serviceTelephone":"400-000-0000"}""",
            ),
        )
        val result = client().goodsDetails("g-1")
        val goods = (result as? PangguaiResult.Ok)?.value ?: error("details should succeed")
        assertEquals("g-1", goods.goodsId)
        assertEquals("东苑饮水机", goods.name)
        assertEquals("美的", goods.brandName)
        assertEquals("校园运营", goods.orgName)
        assertEquals("9", goods.shopId)
        assertEquals("M-9", goods.machineId)
        assertEquals(listOf(2, 32), goods.payTypes)
        assertEquals(1, goods.isBluetooth)
        assertEquals(1, goods.isReserve)
        assertEquals(42, goods.remainTime)
        assertEquals("<p>请自带水杯</p>", goods.announcementContent)
        assertEquals("400-000-0000", goods.serviceTelephone)
        assertFalse(goods.hasDeviceNotice)

        val request = server.takeRequest()
        assertEquals("/goods/normal/details", request.path)
        assertEquals("goodsId=g-1&token=tok_123", request.body.readUtf8())

        val faulty = com.ptu.campus.pangguai.PangguaiGoods(
            goodsId = "g", name = "n", categoryCode = "", brandName = "", orgName = "", shopId = "",
            machineId = "", goodsType = "", payTypes = emptyList(), isBluetooth = 0, isReserve = 0,
            remainTime = 0, deviceErrorCode = "500", deviceErrorMsg = "", announcementContent = "", serviceTelephone = "",
        )
        assertTrue(faulty.hasDeviceNotice)
    }

    @Test
    fun checkDeviceStatus_reports_health_and_fault_text() {
        server.enqueue(ok("""{"health":false,"faultDesc":"滤芯已到期","msgId":"m-1"}"""))
        val result = client().checkDeviceStatus("g-1")
        val health = (result as? PangguaiResult.Ok)?.value ?: error("health should succeed")
        assertFalse(health.healthy)
        assertEquals("滤芯已到期", health.faultDesc)
        assertEquals("m-1", health.msgId)

        val request = server.takeRequest()
        assertEquals("/trade/check_device_status", request.path)
        assertEquals("goodsId=g-1&token=tok_123", request.body.readUtf8())
    }

    @Test
    fun checkDeviceStatus_without_health_field_stays_healthy() {
        // 缺 health 字段时按健康处理：把「服务端没给结论」误报成故障比漏报更扰人。
        server.enqueue(ok("""{"faultDesc":"","msgId":"m-2"}"""))
        val result = client().checkDeviceStatus("g-2")
        val health = (result as? PangguaiResult.Ok)?.value ?: error("health should succeed")
        assertTrue(health.healthy)
    }

    @Test
    fun lastOrder_parses_previous_order_fields() {
        server.enqueue(ok("""{"lastOrderNo":"SO20241219001","lastGoodsId":"g-1","lastGoodsName":"东苑饮水机"}"""))
        val result = client().lastOrder("g-1")
        val order = (result as? PangguaiResult.Ok)?.value ?: error("lastOrder should succeed")
        assertEquals("SO20241219001", order.orderNo)
        assertEquals("g-1", order.goodsId)
        assertEquals("东苑饮水机", order.goodsName)

        val request = server.takeRequest()
        assertEquals("/shower/goods/lastOrder", request.path)
        assertEquals("goodsId=g-1&token=tok_123", request.body.readUtf8())
    }

    @Test
    fun login_uses_verify_code_without_auth_token_and_parses_forced_bind() {
        server.enqueue(ok("""{"token":"session-abc","newRegister":true,"forcedBind":true,"forcedBindToken":"bind"}"""))
        val result = client(token = "").login("13800138000", "123456")
        val login = (result as? PangguaiResult.Ok)?.value ?: error("login should succeed")
        assertEquals("session-abc", login.token)
        assertTrue(login.newRegister)
        assertTrue(login.forcedBind)

        val request = server.takeRequest()
        assertEquals("/user/reg", request.path)
        assertEquals("channel=android_app&phone=13800138000&verify=123456", request.body.readUtf8())
        assertEquals("", request.getHeader("Authorization"))
    }

    @Test
    fun captcha_and_sms_use_expected_paths_and_fields() {
        server.enqueue(ok("""{"needCaptcha":true}"""))
        server.enqueue(ok("""{"result":false}"""))
        server.enqueue(ok("null"))

        val anonymous = client(token = "")
        val need = anonymous.needCaptcha("13800138000")
        assertEquals(true, (need as? PangguaiResult.Ok)?.value)
        val needRequest = server.takeRequest()
        assertEquals("/captcha/isNeedCaptcha", needRequest.path)
        assertEquals(
            "phone=13800138000&businessType=ACCOUNT_AUTHORIZATION&authorizationClientType=401",
            needRequest.body.readUtf8(),
        )

        val checked = anonymous.checkCaptcha("13800138000", "param+with spaces")
        assertEquals(false, (checked as? PangguaiResult.Ok)?.value)
        val checkRequest = server.takeRequest()
        assertEquals("/captcha/checkCaptchaValid", checkRequest.path)
        assertEquals(
            "phone=13800138000&businessType=ACCOUNT_AUTHORIZATION&authorizationClientType=401&captchaVerifyParam=param%2Bwith%20spaces",
            checkRequest.body.readUtf8(),
        )

        val sent = anonymous.sendSmsCode("13800138000")
        assertTrue(sent is PangguaiResult.Ok)
        val smsRequest = server.takeRequest()
        assertEquals("/common/sms/sendCode/captcha", smsRequest.path)
        assertEquals(
            "phone=13800138000&businessType=ACCOUNT_AUTHORIZATION&authorizationClientType=401",
            smsRequest.body.readUtf8(),
        )

        val blank = anonymous.checkCaptcha("13800138000", " ")
        assertTrue(blank is PangguaiResult.Err)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun attachment_and_reserve_lists_are_parsed_and_blank_rows_ignored() {
        server.enqueue(
            ok(
                """[{"name":"滤芯","price":"5.00","description":"可选耗材","categoryName":"滤芯类","tags":"推荐"},{"name":"  ","skuId":"sku-empty"},{"name":"杯盖","skuId":"sku-2","price":"2"}]""",
            ),
        )
        val attach = (client().attachList("g-1") as? PangguaiResult.Ok)?.value ?: error("attach should succeed")
        assertEquals(2, attach.size)
        assertEquals("滤芯", attach[0].name)
        assertEquals("5.00", attach[0].price)
        assertEquals("可选耗材", attach[0].description)
        assertEquals("杯盖", attach[1].name)
        assertEquals("/goods/attachList/v3", server.takeRequest().path)

        server.enqueue(
            ok(
                """{"items":[{"functionName":"桶自洁","functionDescribe":"高温清洗","shopName":"东苑洗衣房","deviceName":"3号机","price":"0","needMinutes":"10"},{"functionName":""}],"total":2}""",
            ),
        )
        val reserves = (client().canUseList("g-1") as? PangguaiResult.Ok)?.value ?: error("reserve should succeed")
        assertEquals(1, reserves.size)
        assertEquals("桶自洁", reserves[0].functionName)
        assertEquals("东苑洗衣房", reserves[0].shopName)
        assertEquals("10", reserves[0].needMinutes)
        assertEquals("/appointNew/canUseList", server.takeRequest().path)
    }

    @Test
    fun error_envelopes_distinguish_business_failure_and_expired_session() {
        server.enqueue(ok("""{"token":"","newRegister":false}"""))
        val missingToken = client(token = "").login("13800138000", "123456")
        assertTrue(missingToken is PangguaiResult.Err)
        assertEquals("/user/reg", server.takeRequest().path)

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":1001,"msg":"短信验证码不正确","data":null}"""))
        val wrongCode = client(token = "").login("13800138000", "000000")
        assertEquals("短信验证码不正确", (wrongCode as? PangguaiResult.Err)?.message)
        assertEquals(1001, (wrongCode as? PangguaiResult.Err)?.code)
        assertFalse((wrongCode as PangguaiResult.Err).unauthorized)
        server.takeRequest()

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":401,"msg":"token失效","data":null}"""))
        val expired = client().goodsDetails("g-1")
        val expiredError = expired as? PangguaiResult.Err ?: error("expired session must fail")
        assertTrue(expiredError.unauthorized)
        assertEquals(401, expiredError.code)
        assertEquals("token失效", expiredError.message)
        server.takeRequest()

        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"msg":"unauthorized"}"""))
        val httpExpired = client().scan("NQT", "A")
        val httpExpiredError = httpExpired as? PangguaiResult.Err ?: error("HTTP 401 must fail")
        assertTrue(httpExpiredError.unauthorized)
        assertEquals("登录已过期，请重新登录", httpExpiredError.message)
        server.takeRequest()

        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"msg":"服务繁忙"}"""))
        val unavailable = client().goodsDetails("g-1")
        val failure = unavailable as PangguaiResult.Err
        assertFalse(failure.unauthorized)
        assertTrue(failure.message.contains("服务繁忙"))
        server.takeRequest()
    }

    @Test
    fun malformed_or_incomplete_responses_are_errors_not_successes() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("not-json"))
        assertTrue(client().goodsDetails("g-1") is PangguaiResult.Err)
        server.takeRequest()

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"msg":"缺少状态码"}"""))
        assertTrue(client().goodsDetails("g-1") is PangguaiResult.Err)
        server.takeRequest()

        server.enqueue(ok("""{"unexpected":true}"""))
        val badShape = client().goodsDetails("g-1")
        assertTrue(badShape is PangguaiResult.Err)
        assertTrue((badShape as PangguaiResult.Err).message.contains("格式异常"))
        server.takeRequest()

        server.enqueue(ok("""{"id":""}"""))
        assertTrue(client().scan("NQT", "A") is PangguaiResult.Err)
        server.takeRequest()

        server.enqueue(ok("""{"result":false}"""))
        val badCaptcha = client(token = "").needCaptcha("13800138000")
        assertTrue(badCaptcha is PangguaiResult.Err)
        server.takeRequest()

        server.shutdown()
        val offline = client().goodsDetails("g-1")
        val failure = offline as? PangguaiResult.Err ?: error("offline call must fail")
        assertTrue(failure.message.startsWith("网络请求失败"))
        assertFalse(failure.unauthorized)
    }

    @Test
    fun payUnified_postsOrderNoAndOfficialPayType_and_parses_pay_receipt() = runBlocking {
        // 官方 walletPay：payType 是 PayTypeEnum 码（2=余额），不是悠洗的 payWay。
        server.enqueue(ok("""{"orderId":"pay-1","orderNo":"T20261222001"}"""))
        val result = client().payUnified("T20261222001", 2)
        val pay = (result as? PangguaiResult.Ok)?.value ?: error("payUnified should succeed")
        assertEquals("T20261222001", pay.orderNo)
        assertEquals("pay-1", pay.orderId)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/pay/unify/pay", request.path)
        assertEquals("orderNo=T20261222001&payType=2&token=tok_123", request.body.readUtf8())
        assertEquals("tok_123", request.getHeader("Authorization"))
    }

    @Test
    fun payUnified_withoutData_isStillAccepted_as_paid() = runBlocking {
        // code=0 且 data 为空：服务端已受理扣款，不能把形状异常误报成支付失败。
        server.enqueue(ok("null"))
        val result = client().payUnified("T20261222001", 2)
        assertEquals("/pay/unify/pay", server.takeRequest().path)
        val pay = (result as? PangguaiResult.Ok)?.value ?: error("payUnified should succeed")
        assertEquals("T20261222001", pay.orderNo)
    }

    @Test
    fun payUnified_businessFailure_isErr_withServerMessage() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":1004,"msg":"余额不足","data":null}"""))
        val result = client().payUnified("T20261222001", 2)
        val failure = result as? PangguaiResult.Err ?: error("余额不足必须是 Err")
        assertEquals("余额不足", failure.message)
        assertFalse(failure.unauthorized)
        assertEquals("/pay/unify/pay", server.takeRequest().path)
    }

    @Test
    fun deviceIsStart_acceptsBooleanObjectAndTextShapes_andPostsOrderNo() = runBlocking {
        server.enqueue(ok("true"))
        assertEquals(true, (client().deviceIsStart("T20261222001") as? PangguaiResult.Ok)?.value)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/machine/device_is_start", request.path)
        assertEquals("orderNo=T20261222001&token=tok_123", request.body.readUtf8())

        server.enqueue(ok("""{"isStart":true}"""))
        assertEquals(true, (client().deviceIsStart("T20261222001") as? PangguaiResult.Ok)?.value)
        assertEquals("/machine/device_is_start", server.takeRequest().path)

        server.enqueue(ok("""{"isStart":false}"""))
        assertEquals(false, (client().deviceIsStart("T20261222001") as? PangguaiResult.Ok)?.value)
        assertEquals("/machine/device_is_start", server.takeRequest().path)

        server.enqueue(ok("false"))
        assertEquals(false, (client().deviceIsStart("T20261222001") as? PangguaiResult.Ok)?.value)
        assertEquals("/machine/device_is_start", server.takeRequest().path)
    }

    @Test
    fun phone_input_helpers_normalize_and_mask() {
        assertEquals("13800138000", normalizePhone("+86 138-0013-8000"))
        assertEquals("13800138000", normalizePhone("8613800138000"))
        assertTrue(isValidPhone("13800138000"))
        assertFalse(isValidPhone("12800138000"))
        assertFalse(isValidPhone("1380013800"))
        assertEquals("138****8000", maskPhone("13800138000"))
    }
}
