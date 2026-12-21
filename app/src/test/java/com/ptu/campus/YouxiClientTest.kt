package com.ptu.campus

import com.ptu.campus.youxi.YouxiClient
import com.ptu.campus.youxi.YouxiDeviceStatus
import com.ptu.campus.youxi.YouxiDeviceType
import com.ptu.campus.youxi.YouxiResult
import com.ptu.campus.youxi.YouxiStateDict
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * 悠洗只读接口的传输与解析契约。
 *
 * 重点覆盖抓包里三种「看起来像异常」的正常响应：
 * `data: null`（附近无设备）、`code: 0` 但 HTTP 200（业务失败）、401（会话过期）。
 */
class YouxiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: YouxiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = YouxiClient(token = "aaa.bbb.ccc")
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun newClient() = YouxiClient(baseUrl = server.url("/").toString().trimEnd('/'), token = "aaa.bbb.ccc")

    private fun enqueue(body: String, code: Int = 200) {
        server.enqueue(MockResponse().setResponseCode(code).setBody(body))
    }

    private fun takeRequest(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS)!!

    // ---------------- 附近无设备 ----------------

    @Test
    fun `null data means no nearby device, not a failure`() {
        enqueue("""{"code":1,"message":"success","success":true,"data":null}""")
        val result = newClient().devicesSync(YouxiDeviceType.WASHER)
        assertTrue(result is YouxiResult.Ok)
        assertTrue((result as YouxiResult.Ok).value.isEmpty())
    }

    @Test
    fun `surround request carries deviceType and displayPort`() {
        enqueue("""{"code":1,"message":"success","success":true,"data":[]}""")
        newClient().devicesSync(YouxiDeviceType.DRYER)
        val request = takeRequest()
        assertEquals("POST", request.method)
        assertTrue("路径应以 /washer/device/surround 结尾：" + request.path, request.path!!.endsWith("/washer/device/surround"))
        val body = request.body.readUtf8()
        assertTrue("缺少 deviceType=2：" + body, body.contains("\"deviceType\":2"))
        assertTrue("缺少 displayPort：" + body, body.contains("\"displayPort\":\"3\""))
    }

    @Test
    fun `authorization header keeps a single bearer prefix`() {
        enqueue("""{"code":1,"message":"success","success":true,"data":null}""")
        newClient().devicesSync(YouxiDeviceType.WASHER)
        assertEquals("Bearer aaa.bbb.ccc", takeRequest().getHeader("authorization"))
    }

    @Test
    fun `bearer prefix pasted by the user is normalized before sending`() {
        enqueue("""{"code":1,"message":"success","success":true,"data":null}""")
        val pasted = YouxiClient(baseUrl = server.url("/").toString().trimEnd('/'), token = "Bearer aaa.bbb.ccc")
        pasted.devicesSync(YouxiDeviceType.WASHER)
        assertEquals("Bearer aaa.bbb.ccc", takeRequest().getHeader("authorization"))
    }

    @Test
    fun `request without token sends no authorization header`() {
        enqueue("""{"code":1,"message":"success","success":true,"data":null}""")
        YouxiClient(baseUrl = server.url("/").toString().trimEnd('/')).devicesSync(YouxiDeviceType.WASHER)
        // 明确不发送空 Bearer：需要鉴权的接口会回 401，而不是解析错误。
        assertEquals(null, takeRequest().getHeader("authorization"))
    }

    @Test
    fun `browser-ish headers match the H5 client`() {
        enqueue("""{"code":1,"message":"success","success":true,"data":null}""")
        newClient().devicesSync(YouxiDeviceType.WASHER)
        val request = takeRequest()
        assertTrue(request.getHeader("content-type")!!.contains("application/json"))
        assertEquals("https://wechat.ulife.group", request.getHeader("origin"))
    }

    // ---------------- 设备解析 ----------------

    @Test
    fun `device fields map to display model`() {
        enqueue(
            """
            {"code":1,"message":"success","success":true,"data":[
              {"id":987,"deviceCode":"PTU-14-510","deviceName":"14号楼510洗衣机","state":0,
               "workStateName":"可用","model":"波轮","location":"14号楼 5层 510",
               "office":"莆田学院","branchOffice":"紫霄校区西区","surplusTime":0,
               "isForbidden":false,"orderReminder":"在设备面前检查桶内是否有未取走的衣物或积水",
               "estimatedFinishTime":"","errorState":"","deviceType":1}
            ]}
            """.trimIndent(),
        )
        val device = (newClient().devicesSync(YouxiDeviceType.WASHER) as YouxiResult.Ok).value.single()
        assertEquals(987L, device.id)
        assertEquals("14号楼 5层 510", device.displayTitle)
        assertTrue(device.displaySubtitle.contains("莆田学院"))
        assertTrue(device.displaySubtitle.contains("波轮"))
        assertEquals("可用", device.stateLabel())
        assertEquals(YouxiDeviceStatus.AVAILABLE, device.status())
    }

    @Test
    fun `busy device reports remaining minutes and falls back to the code table`() {
        enqueue(
            """
            {"code":1,"message":"success","success":true,"data":[
              {"id":1,"deviceName":"烘干机 A","state":11,"workStateName":"","surplusTime":37,
               "isForbidden":false,"deviceType":2}
            ]}
            """.trimIndent(),
        )
        val device = (newClient().devicesSync(YouxiDeviceType.DRYER) as YouxiResult.Ok).value.single()
        assertEquals(37, device.surplusTime)
        // 后端 workStateName 为空时必须回落到码表，不能显示空标签。
        assertEquals("工作中", device.stateLabel())
        assertEquals(YouxiDeviceStatus.IN_USE, device.status())
    }

    // ---------------- 错误分支 ----------------

    @Test
    fun `http 200 with business code 0 is an error carrying the server message`() {
        enqueue("""{"code":0,"data":null,"message":"亲，你点的太快了","success":false}""")
        val err = newClient().devicesSync(YouxiDeviceType.WASHER) as YouxiResult.Err
        assertEquals("亲，你点的太快了", err.message)
        assertEquals(0, err.code)
        assertFalse(err.unauthorized)
    }

    @Test
    fun `http 401 marks the session as expired`() {
        enqueue("""{"code":401,"message":"token expired"}""", code = 401)
        assertTrue((newClient().userInfoSync() as YouxiResult.Err).unauthorized)
    }

    @Test
    fun `business code 401 also marks the session as expired`() {
        enqueue("""{"code":401,"data":null,"message":"未登录","success":false}""")
        assertTrue((newClient().userInfoSync() as YouxiResult.Err).unauthorized)
    }

    @Test
    fun `network failure becomes a friendly error instead of throwing`() {
        val dead = newClient()
        server.shutdown()
        val err = dead.statesSync() as YouxiResult.Err
        assertFalse(err.unauthorized)
        assertTrue(err.message.isNotBlank())
    }

    // ---------------- 账号、等级与码表 ----------------

    @Test
    fun `user info keeps the masked phone only`() {
        enqueue(
            """
            {"code":1,"message":"success","success":true,"data":{
              "id":42,"userName":"小悠","phone":"13800001111","cellphone":"138****1111",
              "balance":"12.50","giftBalance":"0","freshBalance":"3","couponCount":2,
              "rankName":"环保达人","createTime":"2024-01-01 00:00:00","lastTime":"2026-12-20 23:00:00"}}
            """.trimIndent(),
        )
        val user = (newClient().userInfoSync() as YouxiResult.Ok).value
        assertEquals(42L, user.id)
        assertEquals("小悠", user.displayName)
        assertEquals("138****1111", user.maskedPhone)
        assertFalse(user.maskedPhone.contains("0000"))
        assertEquals("¥12.50", user.formatMoney(user.balance))
        assertEquals(2, user.couponCount)
        assertTrue(user.hasMoney)
    }

    @Test
    fun `user info without cellphone falls back to local masking`() {
        enqueue(
            """
            {"code":1,"message":"success","success":true,"data":{"id":7,"userName":"","phone":"13812345678"}}
            """.trimIndent(),
        )
        val user = (newClient().userInfoSync() as YouxiResult.Ok).value
        assertEquals("138****5678", user.maskedPhone)
        assertEquals("用户 7", user.displayName)
    }

    @Test
    fun `market rank is read from the market endpoint`() {
        enqueue(
            """
            {"code":1,"message":"success","success":true,"data":{"rankName":"环保达人中阶","couponCount":5,
              "showVipCard":false,"showMyVipCard":false}}
            """.trimIndent(),
        )
        val market = (newClient().marketUserSync() as YouxiResult.Ok).value
        assertEquals("环保达人中阶", market.rankName)
        assertEquals(5, market.couponCount)
    }

    @Test
    fun `state dictionary maps paramValue to a label keyed by code`() {
        enqueue(
            """
            {"code":1,"message":"success","success":true,"data":[
              {"groupName":"WASHER_STATE","paramName":"可用","paramValue":"0"},
              {"groupName":"WASHER_STATE","paramName":"工作中","paramValue":"11"}
            ]}
            """.trimIndent(),
        )
        val dict = (newClient().statesSync() as YouxiResult.Ok).value
        assertEquals("可用", dict[0])
        assertEquals("工作中", dict[11])
        assertEquals(2, dict.size)
    }

    @Test
    fun `dictionary request asks for the washer state group`() {
        enqueue("""{"code":1,"message":"success","success":true,"data":[]}""")
        newClient().statesSync()
        val body = takeRequest().body.readUtf8()
        assertTrue(body, body.contains("\"group\":\"WASHER_STATE\""))
    }

    // ---------------- 令牌形状 ----------------

    @Test
    fun `token normalization strips quotes and the bearer prefix`() {
        assertEquals("a.b.c", YouxiClient.normalizeToken("  Bearer a.b.c  "))
        assertEquals("a.b.c", YouxiClient.normalizeToken("\"a.b.c\""))
        assertEquals("a.b.c", YouxiClient.normalizeToken("bearer a.b.c"))
        assertEquals("a.b.c", YouxiClient.normalizeToken("a.b.c"))
    }

    @Test
    fun `token shape validation rejects malformed input`() {
        val plausible = "a".repeat(40) + "." + "b".repeat(40) + "." + "c".repeat(20)
        assertTrue(YouxiClient.looksLikeToken(plausible))
        assertFalse(YouxiClient.looksLikeToken(""))
        assertFalse(YouxiClient.looksLikeToken("abc"))
        assertFalse(YouxiClient.looksLikeToken("a.b"))
        assertFalse(YouxiClient.looksLikeToken("a b.c.d"))
        assertFalse(YouxiClient.looksLikeToken("x".repeat(5000) + ".b.c"))
    }

    @Test
    fun `built-in code table backs up an empty server dictionary`() {
        enqueue("""{"code":1,"message":"success","success":true,"data":[]}""")
        val dict = (newClient().statesSync() as YouxiResult.Ok).value
        val effective = dict.ifEmpty { YouxiStateDict.defaults }
        assertEquals("可用", effective[0])
        assertEquals("维修中", effective[35])
    }
}
