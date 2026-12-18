package com.ptu.campus.cpdaily

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 只访问 127.0.0.1 的假服务；不发送真实短信、不登录真实账号，也不使用真实凭据。 */
class CpdailyAuthFlowTest {
    private data class Reply(
        val code: Int,
        val body: ByteArray,
        val contentType: String = "application/json; charset=UTF-8",
        val headers: Map<String, String> = emptyMap(),
    )

    private data class Captured(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: ByteArray,
    )

    private fun replyJson(code: Int, json: String) = Reply(code, json.toByteArray(Charsets.UTF_8))

    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + ByteArray(80) { (it + 1).toByte() }

    private fun decryptDes(b64: String, key: String = CpdailySmsSession.SMS_DES_KEY): String {
        val c = Cipher.getInstance("DES/CBC/PKCS5Padding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key.toByteArray(), "DES"), IvParameterSpec(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)))
        return String(c.doFinal(java.util.Base64.getDecoder().decode(b64)), Charsets.UTF_8)
    }

    /** 本地 MockWebServer：每个请求由测试路由返回 Reply，记录方法、路径、请求头和正文。 */
    private class LocalApi(private val route: (String, Map<String, String>) -> Reply) : Dispatcher() {
        private val server = MockWebServer()
        val requests = CopyOnWriteArrayList<Captured>()
        val origin: String get() = server.url("/").toString().trimEnd('/')

        fun start(): LocalApi {
            server.dispatcher = this
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            return this
        }

        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            val headers = request.headers.toMultimap().entries.associate { it.key.lowercase() to it.value.joinToString(",") }
            val captured = Captured(request.method.orEmpty(), path, headers, request.body.readByteArray())
            requests += captured
            val reply = route(path, headers)
            return MockResponse().setResponseCode(reply.code).setHeader("Content-Type", reply.contentType)
                .also { response -> for ((k, v) in reply.headers) response.setHeader(k, v) }
                .setBody(Buffer().write(reply.body))
        }

        fun stop() = server.shutdown()
        fun count(part: String): Int = requests.count { it.path.substringBefore('?') == part }
        fun only(part: String): Captured = requests.single { it.path.substringBefore('?') == part }
    }

    private fun withApi(api: LocalApi, block: (LocalApi) -> Unit) {
        api.start()
        try { block(api) } finally { api.stop() }
    }

    private fun expectFailure(block: () -> Unit): CpdailyLoginException {
        try { block() } catch (e: CpdailyLoginException) { return e }
        throw AssertionError("应当抛出 CpdailyLoginException")
    }

    private fun withCaptchaApi(reply: (Int) -> Reply, block: (CpdailyLoginSession, LocalApi, AtomicInteger) -> Unit) {
        val count = AtomicInteger(0)
        var origin = ""
        val api = LocalApi { target, _ ->
            val path = target.substringBefore('?')
            if (path == "/iap/generateCaptcha") reply(count.incrementAndGet()) else when (path) {
                "/v6/config/guest/tenant/list" ->
                    replyJson(200, """{"errCode":0,"data":[{"id":"tenant-fake","name":"莆田学院商圈"},{"id":"tenant-local","name":"莆田学院"}]}""")
                "/v6/config/guest/tenant/info" -> {
                    assertTrue(target.contains("ids=tenant-local"))
                    replyJson(200, """{"data":[{"id":"tenant-local","name":"莆田学院","joinType":"CLOUD","idsUrl":"$origin/iap"}]}""")
                }
                "/iap/security/lt" -> replyJson(200, """{"result":{"_lt":"lt-test","_encryptSalt":""}}""")
                "/iap/checkNeedCaptcha" -> replyJson(200, """{"needCaptcha":true}""")
                else -> replyJson(404, "{}")
            }
        }
        api.start()
        origin = api.origin
        try {
            val session = CpdailyLoginSession(CpdailyConfig(), "student-local", "${api.origin}/v6/config/guest/tenant/list", "${api.origin}/v6/config/guest/tenant/info")
            block(session, api, count)
        } finally { api.stop() }
    }

    @Test fun captchaRecoversAfterOneMistypedSuccessResponse() = withCaptchaApi({ attempt ->
        if (attempt == 1) Reply(200, "<html>upstream busy</html>".toByteArray(), "text/html") else Reply(200, png, "image/png")
    }) { session, api, count ->
        val challenge = session.prepare()
        assertTrue(challenge.needCaptcha)
        assertNotNull(challenge.captcha)
        assertEquals("image/png", challenge.captcha!!.mime)
        assertTrue(challenge.captcha!!.bytes.contentEquals(png))
        assertEquals(2, count.get())
        assertEquals(1, api.count("/iap/checkNeedCaptcha"))
        // 重试必须复用当前挑战的 lt，不能重新请求 lt 或产生额外登录。
        assertEquals(1, api.count("/iap/security/lt"))
        assertEquals(0, api.count("/iap/doLogin"))
    }

    @Test fun captchaDoesNotLoopWhenUpstreamKeepsReturningHtml() = withCaptchaApi({ Reply(200, "<html>not an image</html>".toByteArray(), "text/html") }) { session, api, count ->
        repeat(3) { round ->
            val error = expectFailure { session.prepare() }
            assertEquals("CAPTCHA_INVALID_IMAGE", error.reasonCode)
            // 每次用户点“换一张”只允许两个连续请求，不会旧 lt 重试/后台循环。
            assertEquals((round + 1) * 2, count.get())
            assertNull(session.challenge)
        }
        assertEquals(3, api.count("/iap/security/lt"))
    }

    @Test fun captchaRetriesOneTransientHttpFailure() = withCaptchaApi({ attempt ->
        if (attempt == 1) Reply(503, "upstream unavailable".toByteArray(), "text/plain") else Reply(200, png, "image/png")
    }) { session, _, count ->
        val challenge = session.prepare()
        assertNotNull(challenge.captcha)
        assertTrue(challenge.captcha!!.bytes.contentEquals(png))
        assertEquals(2, count.get())
    }

    @Test fun captchaFourOhFourStopsWithoutDuplicateRequests() = withCaptchaApi({ Reply(404, "missing".toByteArray(), "text/plain") }) { session, _, count ->
        val error = expectFailure { session.prepare() }
        assertEquals("CAPTCHA_HTTP_404", error.reasonCode)
        assertEquals(1, count.get())
        assertNull(session.challenge)
    }

    @Test fun captchaEmptyAndTruncatedPngAreRejected() = withCaptchaApi({ Reply(200, png.copyOf(24), "image/png") }) { session, _, count ->
        val error = expectFailure { session.prepare() }
        assertEquals("CAPTCHA_INVALID_IMAGE", error.reasonCode)
        assertEquals("图形验证码接口返回的不是有效图片，请点「换一张」重试", error.message)
        assertEquals(2, count.get())
    }

    @Test fun smsEndToEndUsesValidatedSessionAndReturnsOnlySanitizedCasCookie() {
        val phone = "13800138000"
        val otp = "246810"
        val rawSession = "raw-session+/="
        val validatedSession = "validated-session+/="
        val rawTgc = "raw-tgc+/="
        val updatedTgc = "updated-tgc+/="
        val cas = "ST-iap:local-user:cas=="
        val campusPath = "/wec-portal-mobile/client/userStoreAppList"
        val api = LocalApi { target, _ ->
            when (target) {
                "/v6/config/guest/tenant/list" -> replyJson(200, """{"data":[{"id":"tenant-local","name":"莆田学院商圈"},{"id":"tenant-local-2","name":"莆田学院"}]}""")
                "/v6/auth/authentication/mobile/messageCode" -> replyJson(200, """{"errCode":0,"errMsg":"success"}""")
                "/v6/auth/authentication/mobileLogin" -> replyJson(200, """{"errCode":"200","data":{"sessionToken":"$rawSession","tgc":"$rawTgc","name":"本地测试","tenantName":"莆田学院","deviceStatus":"INITIAL"}}""")
                "/v6/auth/authentication/validation" -> replyJson(200, """{"errCode":0,"data":{"sessionToken":"$validatedSession","tgc":"$updatedTgc","deviceStatus":"BOUND"}}""")
                campusPath -> Reply(200, "{}".toByteArray(), headers = mapOf("Set-Cookie" to "MOD_AUTH_CAS=$cas; Path=/; HttpOnly"))
                else -> replyJson(404, "{}")
            }
        }
        withApi(api) {
            val session = CpdailySmsSession(CpdailyConfig(), api.origin, api.origin)
            session.sendCode(phone)
            assertEquals("tenant-local-2", session.tenantId)
            val result = session.login(phone, otp)
            val message = JSONObject(api.only("/v6/auth/authentication/mobile/messageCode").body.toString(Charsets.UTF_8))
            assertEquals(phone, decryptDes(message.getString("mobile")))
            val login = JSONObject(api.only("/v6/auth/authentication/mobileLogin").body.toString(Charsets.UTF_8))
            assertEquals(otp, login.getString("loginToken"))
            assertEquals(phone, login.getString("loginId"))
            // 设备确认请求携带登录下发的 tgc；后续换取 Cookie 必须改用确认接口刷新后的 tgc。
            assertEquals(rawTgc, decryptDes(JSONObject(api.only("/v6/auth/authentication/validation").body.toString(Charsets.UTF_8)).getString("tgc")))

            for (path in listOf("/v6/auth/authentication/mobile/messageCode", "/v6/auth/authentication/mobileLogin", "/v6/auth/authentication/validation")) {
                val headers = api.only(path).headers
                assertEquals("tenant-local-2", headers["tenantid"])
                assertEquals("cpdaily_student", headers["clienttype"])
                assertEquals("9.9.28", headers["retrofitheader"])
                assertEquals(CpdailySmsSession.CPD_SESSION_TOKEN, headers["sessiontoken"])
                assertFalse(headers["cpdaily-extension"].isNullOrEmpty())
                assertEquals("android", JSONObject(decryptDes(headers.getValue("cpdaily-extension"))).getString("systemName"))
            }
            val campusHeaders = api.only(campusPath).headers
            assertEquals("GET", api.only(campusPath).method)
            assertEquals(validatedSession, decryptDes(campusHeaders.getValue("sessiontoken")))
            assertEquals(updatedTgc, decryptDes(campusHeaders.getValue("tgc")))
            assertFalse(campusHeaders.getValue("sessiontoken").contains(validatedSession))
            val amp = JSONObject(decryptDes(campusHeaders.getValue("ampcookies")))
            assertEquals(validatedSession, amp.getJSONArray("AMP1").getJSONObject(0).getString("value"))
            assertEquals("sessionToken", amp.getJSONArray("AMP2").getJSONObject(0).getString("name"))
            assertEquals(1, api.count(campusPath))
            assertEquals("MOD_AUTH_CAS=$cas", result.cookie)
            assertEquals(validatedSession, result.sessionToken)
            assertEquals(updatedTgc, result.tgc)
            assertEquals("BOUND", result.deviceStatus)
            assertEquals("本地测试", result.name)
            assertEquals("莆田学院", result.tenantName)
        }
    }

    @Test fun smsRejectsInvalidInputsBeforeAnyNetworkRequest() {
        assertEquals(true, CpdailySmsSession.isPhoneValid("13800138000"))
        assertFalse(CpdailySmsSession.isPhoneValid("1380013800"))
        assertFalse(CpdailySmsSession.isPhoneValid("1380013800a"))
        assertTrue(CpdailySmsSession.isSuccessCode(0))
        assertTrue(CpdailySmsSession.isSuccessCode("200"))
        assertFalse(CpdailySmsSession.isSuccessCode(null))
        val api = LocalApi { _, _ -> error("form validation must not call server") }
        withApi(api) {
            val session = CpdailySmsSession(CpdailyConfig(), api.origin, api.origin)
            assertEquals("SMS_PHONE", expectFailure { session.sendCode("123") }.reasonCode)
            assertEquals("SMS_PHONE", expectFailure { session.login("1380013800", "123456") }.reasonCode)
            assertEquals("SMS_CODE", expectFailure { session.login("13800138000", "  ") }.reasonCode)
            val nonDigits = expectFailure { session.login("13800138000", "12a456") }
            assertEquals("SMS_CODE", nonDigits.reasonCode)
            assertEquals("短信验证码应为数字", nonDigits.message)
            assertTrue(api.requests.isEmpty())
        }
    }

    @Test fun smsSendFailureDoesNotExposeRawServerMessage() {
        val api = LocalApi { _, _ -> replyJson(200, """{"errCode":2011,"errMsg":"upstream raw private detail"}""") }
        withApi(api) {
            val session = CpdailySmsSession(CpdailyConfig(), api.origin, api.origin)
            val error = expectFailure { session.sendCode("13800138000") }
            assertEquals("SMS_SEND_2011", error.reasonCode)
            assertEquals("验证码发送失败，请检查手机号是否正确，或稍后再试", error.message)
            assertFalse(error.message.orEmpty().contains("upstream raw"))
            // tenant/list 非阻断；唯一业务请求应是发送验证码。
            assertEquals(1, api.count("/v6/auth/authentication/mobile/messageCode"))
        }
    }

    @Test fun smsRejectedCodeReportsErrorAndNeverExchangesCookie() {
        val api = LocalApi { target, _ -> when (target) {
            "/v6/auth/authentication/mobileLogin" -> replyJson(200, """{"errCode":"1001","errMsg":"验证码错误或已过期","data":null}""")
            else -> replyJson(200, """{"data":[]}""")
        } }
        withApi(api) {
            val session = CpdailySmsSession(CpdailyConfig(), api.origin, api.origin)
            val error = expectFailure { session.login("13800138000", "000000") }
            assertEquals("SMS_LOGIN_1001", error.reasonCode)
            assertEquals("验证码错误或已过期（错误码 1001）", error.message)
            assertEquals(0, api.count("/wec-portal-mobile/client/userStoreAppList"))
        }
    }

    @Test fun smsSuccessWithoutSessionNeverPretendsLoggedIn() {
        val api = LocalApi { target, _ -> if (target == "/v6/auth/authentication/mobileLogin") replyJson(200, """{"errCode":0,"data":{}}""") else replyJson(200, """{"data":[]}""") }
        withApi(api) {
            val session = CpdailySmsSession(CpdailyConfig(), api.origin, api.origin)
            assertEquals("SMS_NO_SESSION", expectFailure { session.login("13800138000", "123456") }.reasonCode)
            assertEquals(0, api.count("/wec-portal-mobile/client/userStoreAppList"))
        }
    }

    @Test fun smsMissingCasCookieFailsAndOnlyTriesKnownEntrancesOnceEach() {
        val api = LocalApi { target, _ -> when (target) {
            "/v6/auth/authentication/mobileLogin" -> replyJson(200, """{"errCode":0,"data":{"sessionToken":"session","tgc":""}}""")
            else -> replyJson(200, """{"data":[]}""")
        } }
        withApi(api) {
            val session = CpdailySmsSession(CpdailyConfig(), api.origin, api.origin)
            val error = expectFailure { session.login("13800138000", "123456") }
            assertEquals("SMS_COOKIE", error.reasonCode)
            assertEquals("登录成功，但未能换取签到 Cookie（MOD_AUTH_CAS），请稍后重试", error.message)
            assertEquals(0, api.count("/v6/auth/authentication/validation"))
            assertEquals(3, api.requests.count { it.path.startsWith("/wec-") })
        }
    }

    @Test fun casRenewalCannotOverwriteANewerLoginOrWriteBlankCookie() {
        assertTrue(canAcceptCookieRenewal("session-old", "session-old", "session-old-renewed"))
        assertFalse(canAcceptCookieRenewal("session-new", "session-old", "session-old-renewed"))
        assertFalse(canAcceptCookieRenewal("session-old", "session-old", "  "))
        assertFalse(canAcceptCookieRenewal("", "", "renewed"))
    }
}
