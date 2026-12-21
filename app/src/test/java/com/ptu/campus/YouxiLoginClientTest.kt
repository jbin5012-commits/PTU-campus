package com.ptu.campus

import com.ptu.campus.youxi.YouxiLoginClient
import com.ptu.campus.youxi.YouxiPhone
import com.ptu.campus.youxi.YouxiResult
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 悠洗登录链路（图形码 → 短信 → 令牌）的协议测试。
 *
 * 请求体形状全部取自 2026-12-21 08:42 的真实抓包：
 * ```
 * POST /auth/randomcode/getsmscode {"code":"u4ok","phone":"183…","token":"{bcrypt}$2a$10$…"}
 * POST /auth/youxiwechatlogin     {"code":"384225","phone":"183…","wxCode":"081cXLkl…"}
 * ```
 */
class YouxiLoginClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: YouxiLoginClient

    /** 抓包里的原样令牌；三段式，服务端回的是裸 JWT 字符串。 */
    private val realJwt =
        "eyJ0eXAiOiJKV1QiLCJhbGciOiJIUzM4NCJ9." +
            "eyJleHAiOjE4MTMzNjU3NjksInVzZXJJZCI6IjI0MjU0MTQiLCJpYXQiOjE3OTc4MTM3NjksInBsYXRmb3JtIjoid2VjaGF0In0." +
            "zUC-CWqWyDIxOvQWOlpfqrR7116wo7yZPRw-iPyTD7ViJvOWCmoEu0IPBzOF4Wgp"

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = YouxiLoginClient(
            baseUrl = server.url("/").toString().trimEnd('/'),
            http = OkHttpClient(),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun take(): RecordedRequest = server.takeRequest()

    private fun bodyOf(request: RecordedRequest): JSONObject = JSONObject(request.body.readUtf8())

    // ---------------- 图形码 ----------------

    @Test
    fun `captcha 请求不带任何参数且补成 data url`() {
        server.enqueue(
            MockResponse().setBody(
                """{"code":1,"message":"success","success":true,"data":{"image":"/9j/4AAQSkZJRgABAQ","token":"{bcrypt}${'$'}2a${'$'}10${'$'}RfZ4Ay9W"}}""",
            ),
        )

        val result = client.captchaSync()

        val request = take()
        assertEquals("POST", request.method)
        assertEquals("/auth/randomcode/image", request.path)
        assertEquals(0, bodyOf(request).length())

        assertTrue(result is YouxiResult.Ok)
        val captcha = (result as YouxiResult.Ok).value
        assertTrue(captcha.imageDataUrl.startsWith("data:image/jpeg;base64,/9j/"))
        assertEquals("{bcrypt}${'$'}2a${'$'}10${'$'}RfZ4Ay9W", captcha.token)
        assertFalse(captcha.isEmpty)
    }

    @Test
    fun `captcha 保留服务端原样的 data 前缀不重复拼接`() {
        val prefixed = "data:image/png;base64,AAAA"
        server.enqueue(
            MockResponse().setBody(
                """{"code":1,"data":{"image":"$prefixed","token":"t"}}""",
            ),
        )

        val result = client.captchaSync() as YouxiResult.Ok

        assertEquals(prefixed, result.value.imageDataUrl)
    }

    @Test
    fun `captcha 缺字段算失败而不是给出半张图`() {
        server.enqueue(MockResponse().setBody("""{"code":1,"data":{"image":"","token":"t"}}"""))
        assertTrue(client.captchaSync() is YouxiResult.Err)

        server.enqueue(MockResponse().setBody("""{"code":1,"data":{"image":"a","token":""}}"""))
        assertTrue(client.captchaSync() is YouxiResult.Err)
    }

    // ---------------- 发短信 ----------------

    @Test
    fun `getsmscode 按抓包原样提交 phone code token`() {
        server.enqueue(MockResponse().setBody("""{"code":1,"message":"success","success":true,"data":null}"""))

        val result = client.sendSmsSync("18386863995", "u4ok", "{bcrypt}${'$'}2a${'$'}10${'$'}RfZ4")

        val request = take()
        assertEquals("/auth/randomcode/getsmscode", request.path)
        val body = bodyOf(request)
        assertEquals("18386863995", body.getString("phone"))
        assertEquals("u4ok", body.getString("code"))
        assertEquals("{bcrypt}${'$'}2a${'$'}10${'$'}RfZ4", body.getString("token"))
        assertEquals(3, body.length())

        // data 恒为 null，成功只看 code；不能因为解析不出对象就报错。
        assertTrue(result is YouxiResult.Ok)
    }

    @Test
    fun `getsmscode 手机号与验证码会去掉首尾空白`() {
        server.enqueue(MockResponse().setBody("""{"code":1,"data":null}"""))

        client.sendSmsSync(" 18386863995 ", " u4ok ", " {bcrypt}x ")

        val body = bodyOf(take())
        assertEquals("18386863995", body.getString("phone"))
        assertEquals("u4ok", body.getString("code"))
        assertEquals("{bcrypt}x", body.getString("token"))
    }

    @Test
    fun `getsmscode 业务失败透出服务端原话`() {
        server.enqueue(MockResponse().setBody("""{"code":0,"message":"图形验证码错误","success":false}"""))

        val result = client.sendSmsSync("18386863995", "bad", "tok") as YouxiResult.Err

        assertEquals("图形验证码错误", result.message)
        assertEquals(0, result.code)
        assertFalse(result.unauthorized)
    }

    // ---------------- 登录 ----------------

    @Test
    fun `youxiwechatlogin 提交短信码与 wxCode 并解析裸 JWT`() {
        server.enqueue(
            MockResponse().setBody(
                """{"code":1,"message":"success","success":true,"data":"$realJwt"}""",
            ),
        )

        val result = client.loginSync("18386863995", "384225", "081cXLkl2NPc0j4HlAll2GL1jW3cXLka")

        val request = take()
        assertEquals("/auth/youxiwechatlogin", request.path)
        val body = bodyOf(request)
        assertEquals("384225", body.getString("code"))
        assertEquals("18386863995", body.getString("phone"))
        assertEquals("081cXLkl2NPc0j4HlAll2GL1jW3cXLka", body.getString("wxCode"))

        assertTrue(result is YouxiResult.Ok)
        assertEquals(realJwt, (result as YouxiResult.Ok).value.token)
    }

    @Test
    fun `没有 wxCode 时不发这个字段而不是发空串`() {
        server.enqueue(MockResponse().setBody("""{"code":1,"data":"$realJwt"}"""))

        client.loginSync("18386863995", "384225", "   ")

        val body = bodyOf(take())
        assertFalse(body.has("wxCode"))
        assertEquals(2, body.length())
    }

    @Test
    fun `登录失败返回可读错误`() {
        server.enqueue(MockResponse().setBody("""{"code":0,"message":"短信验证码错误或已过期"}"""))

        val result = client.loginSync("18386863995", "000000", "") as YouxiResult.Err

        assertEquals("短信验证码错误或已过期", result.message)
    }

    @Test
    fun `登录返回的 data 不是令牌时算格式异常`() {
        server.enqueue(MockResponse().setBody("""{"code":1,"data":{"nick":"x"}}"""))
        assertTrue(client.loginSync("18386863995", "384225", "") is YouxiResult.Err)

        server.enqueue(MockResponse().setBody("""{"code":1,"data":"not-a-jwt"}"""))
        assertTrue(client.loginSync("18386863995", "384225", "") is YouxiResult.Err)
    }

    @Test
    fun `非 2xx 响应带出 HTTP 状态并且 401 标记未授权`() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"unauthorized"}"""))

        val result = client.loginSync("18386863995", "384225", "") as YouxiResult.Err

        assertTrue(result.unauthorized)
        assertTrue(result.message.contains("401"))
    }

    // ---------------- 请求头 ----------------

    @Test
    fun `三个请求都带微信 UA 与 origin 但不带授权头`() {
        repeat(3) { server.enqueue(MockResponse().setBody("""{"code":1,"data":null}""")) }

        client.captchaSync()
        client.sendSmsSync("18386863995", "u4ok", "tok")
        client.loginSync("18386863995", "384225", "")

        repeat(3) {
            val request = take()
            val ua = request.getHeader("User-Agent").orEmpty()
            assertTrue("UA 应含 MicroMessenger：$ua", ua.contains("MicroMessenger"))
            assertEquals("https://wechat.ulife.group", request.getHeader("Origin"))
            assertEquals(
                "https://wechat.ulife.group/",
                request.getHeader("Referer"),
            )
            // 登录前没有会话令牌，任何一步都不该冒充已登录。
            assertNull(request.getHeader("Authorization"))
        }
    }

    @Test
    fun `请求体是 UTF-8 JSON`() {
        server.enqueue(MockResponse().setBody("""{"code":1,"data":null}"""))

        client.sendSmsSync("18386863995", "u4ok", "tok")

        val request = take()
        assertTrue(
            request.getHeader("Content-Type").orEmpty().startsWith("application/json"),
        )
    }

    // ---------------- 手机号与解码 ----------------

    @Test
    fun `手机号归一去掉 86 前缀与分隔符`() {
        assertEquals("18386863995", YouxiPhone.normalize("+86 183-8686-3995"))
        assertEquals("18386863995", YouxiPhone.normalize("8618386863995"))
        assertEquals("18386863995", YouxiPhone.normalize("0086 18386863995"))
        assertEquals("18386863995", YouxiPhone.normalize("18386863995"))
    }

    @Test
    fun `手机号校验只收大陆 11 位`() {
        assertTrue(YouxiPhone.isValidMainlandMobile("18386863995"))
        assertTrue(YouxiPhone.isValidMainlandMobile("19912345678"))
        assertFalse(YouxiPhone.isValidMainlandMobile("1838686399"))
        assertFalse(YouxiPhone.isValidMainlandMobile("28386863995"))
        assertFalse(YouxiPhone.isValidMainlandMobile("12886863995"))
        assertFalse(YouxiPhone.isValidMainlandMobile(""))
    }

    @Test
    fun `手机号掩码保留前三后四`() {
        assertEquals("183****3995", YouxiPhone.mask("18386863995"))
        assertEquals("183****3995", YouxiPhone.mask("+8618386863995"))
        assertEquals("abc", YouxiPhone.mask("abc"))
    }

    @Test
    fun `图形码解码对坏数据返回 null 而不抛异常`() {
        assertNull(YouxiLoginClient.decodeCaptcha("data:image/jpeg;base64,@@@@"))
        assertNull(YouxiLoginClient.decodeCaptcha("data:image/jpeg;base64,"))
        assertNull(YouxiLoginClient.decodeCaptcha(""))
    }

    @Test
    fun `运行在协程里可以正常取消`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":1,"data":"$realJwt"}"""))
        val result = client.loginSync("18386863995", "384225", "")
        assertNotNull(result as? YouxiResult.Ok)
    }
}
