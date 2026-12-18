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

    /** 测试端独立做 ckey_cpdaily 的 AES，发出的 `a` 必须能解出 App 的原始表单。 */
    private fun decryptSmsPayload(a: String): String {
        val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(CpdailyCrypto.SMS_AES_KEY, "AES"), IvParameterSpec(CpdailyCrypto.ATT_AES_IV))
        return String(c.doFinal(java.util.Base64.getMimeDecoder().decode(a)), Charsets.UTF_8)
    }

    private fun encryptSmsResponse(json: String, wrapped: Boolean = false): String {
        val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(CpdailyCrypto.SMS_AES_KEY, "AES"), IvParameterSpec(CpdailyCrypto.ATT_AES_IV))
        val b64 = java.util.Base64.getEncoder().encodeToString(c.doFinal(json.toByteArray(Charsets.UTF_8)))
        return if (wrapped) b64.chunked(60).joinToString(" ") else b64
    }

    private fun String.headerValue(name: String): String =
        split(";").map { it.trim() }.firstOrNull { it.startsWith("$name=") }?.substringAfter("=").orEmpty()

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

    @Test fun smsV4SendLoginValidateAndCasExchange() {
        val phone = "13800138000"
        val otp = "246810"
        val rawSession = "raw-session-local-uuid"
        val validatedSession = "validated-session-local-uuid"
        val rawTgc = "iap-1021394143690382-TGT-raw-local-0001"
        val updatedTgc = "iap-1021394143690382-TGT-updated-local-0002"
        val cas = "ST-iap:local-user:ST:local-ticket:20261218220000"
        val campusPath = "/wec-smmp-mobile/navbar/mobile/listnavbar/v4"
        val cfg = CpdailyConfig(
            deviceId = "11111111-2222-3333-4444-555555555555",
            tenantId = "fallback-tenant",
        )
        val loginData = JSONObject()
            .put("sessionToken", rawSession)
            .put("tgc", rawTgc)
            .put("name", "本地测试")
            .put("tenantName", "莆田学院")
            .put("deviceStatus", "noexception")
            .toString()
        val sealedLogin = encryptSmsResponse(loginData, wrapped = true)
        val validated = JSONObject()
            .put("errCode", 0)
            .put("data", JSONObject()
                .put("sessionToken", validatedSession)
                .put("tgc", updatedTgc)
                .put("name", "本地测试")
                .put("tenantName", "莆田学院")
                .put("deviceStatus", "BOUND"))
            .toString()
        var origin = ""
        val api = LocalApi { target, _ ->
            val path = target.substringBefore('?')
            when (path) {
                CpdailySmsSession.TENANT_LIST ->
                    replyJson(200, """{"data":[{"id":"tenant-fake","name":"莆田学院商圈"},{"id":"tenant-local","name":"莆田学院"}]}""")
                CpdailySmsSession.SMS_MESSAGE_CODE ->
                    replyJson(200, """{"errCode":0,"errMsg":null,"data":{"countdown":60,"tipMsg":"","status":200}}""")
                CpdailySmsSession.SMS_MOBILE_LOGIN ->
                    replyJson(200, JSONObject().put("errCode", 0).put("data", sealedLogin).toString())
                CpdailySmsSession.SMS_VALIDATION -> replyJson(200, validated)
                campusPath -> if (target.contains("ticket=")) {
                    Reply(200, "{}".toByteArray(), headers = mapOf("Set-Cookie" to "MOD_AUTH_CAS=$cas; Path=/; HttpOnly"))
                } else {
                    Reply(302, ByteArray(0), headers = mapOf("Location" to "$origin/iap/login?service=local"))
                }
                "/iap/login" ->
                    Reply(302, ByteArray(0), headers = mapOf("Location" to "$origin$campusPath?ticket=ST-iap:local-ticket"))
                else -> replyJson(404, "{}")
            }
        }
        withApi(api) {
            origin = api.origin
            val session = CpdailySmsSession(cfg, api.origin, api.origin)
            session.sendCode(phone)
            assertEquals("tenant-local", session.tenantId)
            val result = session.login(phone, otp)

            // 1) 发码：a=AES(纯手机号)、b=first_v4；游客态头必须与新版 App 一致。
            val send = api.only(CpdailySmsSession.SMS_MESSAGE_CODE)
            val sendBody = JSONObject(send.body.toString(Charsets.UTF_8))
            assertEquals("first_v4", sendBody.getString("b"))
            assertEquals(phone, decryptSmsPayload(sendBody.getString("a")))
            for (headers in listOf(send.headers, api.only(CpdailySmsSession.SMS_MOBILE_LOGIN).headers)) {
                assertEquals("tenant-local", headers["tenantid"])
                assertEquals("cpdaily_student", headers["clienttype"])
                assertEquals("CPDAILY", headers["cpdailyclienttype"])
                assertEquals("1", headers["devicetype"])
                assertEquals("zh", headers["accept-language"])
                assertEquals("0", headers["cpdailystandalone"])
                assertEquals(CpdailySmsSession.CPD_SESSION_TOKEN, headers["sessiontoken"])
                assertEquals(CpdailySmsSession.CPD_SESSION_TOKEN, headers["sessiontokenkey"])
                assertNull(headers["cpdaily-extension"])
                assertNull(headers["retrofitheader"])
                val info = JSONObject(decryptDes(headers.getValue("cpdailyinfo"), CpdailyCrypto.CPD_INFO_DES_KEY))
                assertEquals("android", info.getString("systemName"))
                assertEquals("9.9.28", info.getString("cpdailyVersion"))
                assertEquals(cfg.deviceId, info.getString("deviceId"))
                assertEquals(0, info.getInt("lon"))
                assertEquals(0, info.getInt("lat"))
                assertEquals("", info.getString("userId"))
            }

            // 2) 登录：a=AES({c,d,e,f})；data 是新版 AES 密文，需解密后才能用会话。
            val login = JSONObject(api.only(CpdailySmsSession.SMS_MOBILE_LOGIN).body.toString(Charsets.UTF_8))
            assertEquals("first_v4", login.getString("b"))
            val form = JSONObject(decryptSmsPayload(login.getString("a")))
            assertEquals(phone, form.getString("c"))
            assertEquals(otp, form.getString("d"))
            assertEquals("CPDAILY", form.getString("e"))
            assertEquals("86", form.getString("f"))

            // 3) 设备校验：已登录态必须带 DES(sessionToken) 头 + 明文 sessionToken Cookie。
            val validation = api.only(CpdailySmsSession.SMS_VALIDATION)
            assertEquals(rawTgc, decryptDes(JSONObject(validation.body.toString(Charsets.UTF_8)).getString("tgc")))
            assertEquals(rawSession, decryptDes(validation.headers.getValue("sessiontoken")))
            assertEquals(validation.headers["sessiontoken"], validation.headers["sessiontokenkey"])
            val validationCookie = validation.headers.getValue("cookie")
            assertEquals(rawSession, validationCookie.headerValue("sessionToken"))
            assertEquals("cpdaily_student", validationCookie.headerValue("clientType"))
            assertEquals("tenant-local", validationCookie.headerValue("tenantId"))
            assertEquals("0", validationCookie.headerValue("standAlone"))

            // 4) 换票：使用 validation 刷新后的 sessionToken / tgc，跟随 IAP 跳转并收 MOD_AUTH_CAS。
            val campus = api.requests.filter { it.path.substringBefore('?') == campusPath }
            assertEquals(2, campus.size) // 首次带会话头访问 + 带 ticket 的回调
            val initial = campus.first()
            assertEquals("GET", initial.method)
            assertEquals(validatedSession, decryptDes(initial.headers.getValue("sessiontoken")))
            assertEquals(initial.headers["sessiontoken"], initial.headers["sessiontokenkey"])
            val campusCookie = initial.headers.getValue("cookie")
            assertEquals("cpdaily_student", campusCookie.headerValue("clientType"))
            assertEquals("tenant-local", campusCookie.headerValue("tenantId"))
            assertEquals("0", campusCookie.headerValue("standAlone"))
            assertEquals(validatedSession, campusCookie.headerValue("sessionToken"))
            assertEquals(updatedTgc, campusCookie.headerValue("CASTGC"))
            assertEquals(updatedTgc, campusCookie.headerValue("AUTHTGC"))
            val iapCookie = api.only("/iap/login").headers.getValue("cookie")
            assertEquals(updatedTgc, iapCookie.headerValue("CASTGC"))
            assertEquals(updatedTgc, iapCookie.headerValue("AUTHTGC"))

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

    @Test fun smsRateLimitedStatusIsNotTreatedAsSent() {
        val api = LocalApi { _, _ -> replyJson(200, """{"errCode":0,"errMsg":null,"data":{"countdown":31,"tipMsg":"请勿频繁获取验证码！","status":1}}""") }
        withApi(api) {
            val session = CpdailySmsSession(CpdailyConfig(), api.origin, api.origin)
            val error = expectFailure { session.sendCode("13800138000") }
            assertEquals("SMS_SEND_STATUS_1", error.reasonCode)
            assertEquals("请勿频繁获取验证码！（31 秒后可重试）", error.message)
            assertEquals(1, api.count(CpdailySmsSession.SMS_MESSAGE_CODE))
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
            // tenant/list 非阻断；唯一业务请求应是新版发送接口。
            assertEquals(1, api.count(CpdailySmsSession.SMS_MESSAGE_CODE))
        }
    }

    @Test fun smsRejectedCodeReportsErrorAndNeverExchangesCookie() {
        val api = LocalApi { target, _ -> when (target) {
            CpdailySmsSession.SMS_MOBILE_LOGIN -> replyJson(200, """{"errCode":2005,"errMsg":"验证码错误次数上限5次,您已输错1次","data":null}""")
            else -> replyJson(200, """{"data":[]}""")
        } }
        withApi(api) {
            val session = CpdailySmsSession(CpdailyConfig(), api.origin, api.origin)
            val error = expectFailure { session.login("13800138000", "000000") }
            assertEquals("SMS_LOGIN_2005", error.reasonCode)
            assertEquals("验证码错误次数上限5次,您已输错1次（错误码 2005）", error.message)
            assertEquals(0, api.count(CpdailySmsSession.SMS_VALIDATION))
            assertTrue(api.requests.none { it.path.startsWith("/wec-") || it.path.startsWith("/iap/") })
        }
    }

    @Test fun smsSuccessWithoutSessionNeverPretendsLoggedIn() {
        val sealed = encryptSmsResponse("""{"sessionToken":"","tgc":""}""")
        val api = LocalApi { target, _ -> when (target) {
            CpdailySmsSession.SMS_MOBILE_LOGIN -> replyJson(200, JSONObject().put("errCode", 0).put("data", sealed).toString())
            else -> replyJson(200, """{"data":[]}""")
        } }
        withApi(api) {
            val session = CpdailySmsSession(CpdailyConfig(), api.origin, api.origin)
            assertEquals("SMS_NO_SESSION", expectFailure { session.login("13800138000", "123456") }.reasonCode)
            assertEquals(0, api.count(CpdailySmsSession.SMS_VALIDATION))
            assertTrue(api.requests.none { it.path.startsWith("/wec-") || it.path.startsWith("/iap/") })
        }
    }

    @Test fun smsMalformedSealedLoginDataNeverPretendsLoggedIn() {
        val api = LocalApi { target, _ -> when (target) {
            CpdailySmsSession.SMS_MOBILE_LOGIN -> replyJson(200, """{"errCode":0,"data":"not-valid-aes"}""")
            else -> replyJson(200, """{"data":[]}""")
        } }
        withApi(api) {
            val session = CpdailySmsSession(CpdailyConfig(), api.origin, api.origin)
            assertEquals("SMS_BAD_SESSION", expectFailure { session.login("13800138000", "123456") }.reasonCode)
            assertEquals(0, api.count(CpdailySmsSession.SMS_VALIDATION))
        }
    }

    @Test fun smsValidationFailureDoesNotExchangeCookie() {
        val sealed = encryptSmsResponse("""{"sessionToken":"session-local","tgc":"iap-1021394143690382-TGT-local-0001","name":"本地测试"}""")
        val api = LocalApi { target, _ -> when (target) {
            CpdailySmsSession.SMS_MOBILE_LOGIN -> replyJson(200, JSONObject().put("errCode", 0).put("data", sealed).toString())
            CpdailySmsSession.SMS_VALIDATION -> replyJson(200, """{"errCode":500,"errMsg":"设备校验失败"}""")
            else -> replyJson(200, """{"data":[]}""")
        } }
        withApi(api) {
            val session = CpdailySmsSession(CpdailyConfig(), api.origin, api.origin)
            val error = expectFailure { session.login("13800138000", "123456") }
            assertEquals("SMS_VALIDATE_500", error.reasonCode)
            assertEquals("设备校验失败（错误码 500）", error.message)
            assertTrue(api.requests.none { it.path.startsWith("/wec-") || it.path.startsWith("/iap/") })
        }
    }

    @Test fun smsMissingCasCookieAfterIapRetryFailsHonestly() {
        val sealed = encryptSmsResponse("""{"sessionToken":"session-local","tgc":"iap-1021394143690382-TGT-local-0001","name":"本地测试"}""")
        val api = LocalApi { target, _ -> when (target.substringBefore('?')) {
            CpdailySmsSession.SMS_MOBILE_LOGIN -> replyJson(200, JSONObject().put("errCode", 0).put("data", sealed).toString())
            CpdailySmsSession.SMS_VALIDATION -> replyJson(200, """{"errCode":0,"data":{"sessionToken":"session-local","tgc":"iap-1021394143690382-TGT-local-0001","deviceStatus":"noexception"}}""")
            else -> replyJson(200, """{"data":[]}""")
        } }
        withApi(api) {
            val session = CpdailySmsSession(CpdailyConfig(), api.origin, api.origin)
            val error = expectFailure { session.login("13800138000", "123456") }
            assertEquals("SMS_COOKIE", error.reasonCode)
            assertEquals("登录成功，但未能换取签到 Cookie（MOD_AUTH_CAS），请稍后重试", error.message)
            assertEquals(1, api.count(CpdailySmsSession.SMS_VALIDATION))
            assertEquals(1, api.requests.count { it.path.startsWith("/wec-") })
        }
    }

    @Test fun casRenewalCannotOverwriteANewerLoginOrWriteBlankCookie() {
        assertTrue(canAcceptCookieRenewal("session-old", "session-old", "session-old-renewed"))
        assertFalse(canAcceptCookieRenewal("session-new", "session-old", "session-old-renewed"))
        assertFalse(canAcceptCookieRenewal("session-old", "session-old", "  "))
        assertFalse(canAcceptCookieRenewal("", "", "renewed"))
    }
}
