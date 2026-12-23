package com.ptu.campus

import com.ptu.campus.net.SecondClassAuth
import com.ptu.campus.net.SecondClassLoginClient
import com.ptu.campus.net.SecondClassWechatOauth
import com.ptu.campus.net.SecondClassWebSession
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.9.1 第二课堂原生登录：签名算法与登录响应的纯 JVM 校验。
 *
 * 官方 H5 的请求签名在 `i(turl, token)` 里现签：`base64(ts:random:md5(secret+url+ts+random):token)`。
 * 服务端确实校验它（不带 Authorization 的 `/basic/school/no` 返回 401，带上签名返回 200），
 * 所以这里把算法钉死，避免以后改坏。
 */
class SecondClassLoginTest {

    private val secret = "rndAgtFzYJpyKlRY"

    @Test
    fun signUrl_matchesOfficialAlgorithm() {
        val url = "https://wxms.cezone.cn/student_score/user/list?page=1#frag"
        val header = SecondClassAuth.signUrl(url, token = "tok", nowMs = 1_797_860_616_000, random = "lImHNpYNOMlDuMnv")
        val parts = SecondClassAuth.parse(header)
        assertNotNull(parts)
        parts!!
        assertEquals("1797860616", parts.timestamp)
        assertEquals("lImHNpYNOMlDuMnv", parts.sessionKey)
        // 签名串用「去掉 query 与 hash」的 URL，按 md5(secret + url + ts + random) 算。
        val expected = md5Hex(secret + "https://wxms.cezone.cn/student_score/user/list" + "1797860616" + "lImHNpYNOMlDuMnv")
        assertEquals(expected, parts.signature)
        assertEquals("tok", parts.salt)
        assertEquals("1797860616|lImHNpYNOMlDuMnv|$expected|tok", SecondClassAuth.serialize(parts))
    }

    @Test
    fun signUrl_randomKeyIsSixteenAlphanumerics() {
        repeat(20) {
            val key = SecondClassAuth.randomKey()
            assertEquals(16, key.length)
            assertTrue(key.all { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' })
        }
    }

    @Test
    fun bindResponse_parsesTokenAndIdentity() {
        val body = JSONObject(
            """
            {"code":200,"message":"success","data":{
              "token":"834fe7e61ea3421f9a37113fb4e049c3",
              "id":"0123456789abcdef0123456789abcdef",
              "category":2,
              "studentFile":{"name":"张三","no":"20230001"},
              "schoolId":"2c59acbb385d11eb9ded00163e0e0cc2"}}
            """.trimIndent(),
        )
        val outcome = SecondClassLoginClient().parseAccount(body)
        assertTrue(outcome.ok)
        val account = outcome.account
        assertNotNull(account)
        account!!
        assertEquals("834fe7e61ea3421f9a37113fb4e049c3", account.token)
        assertEquals("0123456789abcdef0123456789abcdef", account.userId)
        assertEquals("2c59acbb385d11eb9ded00163e0e0cc2", account.schoolId)
        assertEquals("张三", account.name)
        assertEquals("20230001", account.studentNo)
    }

    @Test
    fun bindResponse_withoutTokenIsRejected() {
        val body = JSONObject("""{"code":500,"message":"身份信息不匹配，请核对后重试！"}""")
        val outcome = SecondClassLoginClient().parseAccount(body)
        assertNull(outcome.account)
        assertEquals("身份信息不匹配，请核对后重试！", outcome.message)
    }

    @Test
    fun legacyWebStorage_findsOpenIdAndToken() {
        val openId = "o" + "A1b2C3d4E5f6G7h8I9j0K1z"
        val uid = "0123456789abcdef0123456789abcdef"
        val sid = "2c59acbb385d11eb9ded00163e0e0cc2"
        val wxUser = JSONObject()
            .put("openId", openId)
            .put("schoolId", sid)
            .put("wxNickname", "测试")
            .toString()
        val lgInfo = JSONObject()
            .put("openId", openId)
            .put("token", "834fe7e61ea3421f9a37113fb4e049c3")
            .put("id", uid)
            .put("schoolId", sid)
            .toString()
        // evaluateJavascript 返回 JS 对象的 JSON 文本。
        val evalResult = JSONObject()
            .put("wxUser", wxUser)
            .put("lgInfo", lgInfo)
            .put("tokenConfig", "null")
            .toString()
        val found = SecondClassWebSession.parseLocalStorage(evalResult)
        assertEquals(openId, found.openId)
        assertEquals("834fe7e61ea3421f9a37113fb4e049c3", found.token)
        assertEquals(uid, found.userId)
        assertEquals(sid, found.schoolId)
        // 有些 WebView 版本会把 JSON.stringify 的结果再编码一次（外层多一对引号）。
        assertEquals(found, SecondClassWebSession.parseLocalStorage(JSONObject.quote(evalResult)))
    }

    @Test
    fun legacyWebStorage_emptyOrMissingIsHarmless() {
        assertEquals(SecondClassWebSession.Found(), SecondClassWebSession.parseLocalStorage(null))
        assertEquals(SecondClassWebSession.Found(), SecondClassWebSession.parseLocalStorage("null"))
        assertEquals(
            SecondClassWebSession.Found(),
            SecondClassWebSession.parseLocalStorage("""{"wxUser":null,"lgInfo":null,"tokenConfig":null}"""),
        )
        assertEquals(
            SecondClassWebSession.Found(),
            SecondClassWebSession.parseLocalStorage("""{"wxUser":"not-json","lgInfo":"{\"token\":\"short\"}"}"""),
        )
    }

    @Test
    fun legacyWebStorage_onlyLgInfoOpenIdStillUsable() {
        val openId = "o" + "Zy9X8w7V6u5T4s3R2q1P0o"
        val tokenConfig = JSONObject().put("code123", JSONObject().put("openId", "oWrongOpenIdFromMap")).toString()
        val evalResult = JSONObject()
            .put("wxUser", JSONObject.NULL)
            .put("lgInfo", JSONObject().put("openId", openId).toString())
            .put("tokenConfig", tokenConfig)
            .toString()
        val found = SecondClassWebSession.parseLocalStorage(evalResult)
        assertEquals(openId, found.openId)
        assertTrue(found.token.isBlank())
    }

    @Test
    fun recoverByOpenId_callsOfficialEndpointAndParsesNestedUser() {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"code":200,"message":"success","data":{"userLoginResp":{
                  "token":"834fe7e61ea3421f9a37113fb4e049c3",
                  "user":{"id":"0123456789abcdef0123456789abcdef","category":2,
                    "schoolId":"2c59acbb385d11eb9ded00163e0e0cc2",
                    "studentFile":{"name":"张三","no":"202613205321",
                      "schoolId":"2c59acbb385d11eb9ded00163e0e0cc2"}}}}}
                """.trimIndent(),
            ),
        )
        server.start()
        try {
            val openId = "o" + "A1b2C3d4E5f6G7h8I9j0K1z"
            val base = server.url("/").toString().trimEnd('/')
            val outcome = SecondClassLoginClient(base = base).recoverByOpenId(openId)
            assertTrue(outcome.message, outcome.ok)
            val account = outcome.account
            assertNotNull(account)
            account!!
            assertEquals("834fe7e61ea3421f9a37113fb4e049c3", account.token)
            assertEquals("0123456789abcdef0123456789abcdef", account.userId)
            assertEquals("张三", account.name)
            assertEquals("202613205321", account.studentNo)
            assertEquals("2c59acbb385d11eb9ded00163e0e0cc2", account.schoolId)

            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals(
                "/basic/user/wechat?openId=$openId&sysNo=2nd_classroom",
                request.path,
            )
            val parts = SecondClassAuth.parse(request.getHeader("Authorization").orEmpty())
            assertNotNull(parts)
            assertEquals("", parts!!.salt)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun recoverByOpenId_rejectsMalformedIdentifierWithoutNetwork() {
        val outcome = SecondClassLoginClient(base = "http://127.0.0.1:1").recoverByOpenId("x-bad")
        assertNull(outcome.account)
        assertTrue(outcome.message.contains("格式"))
    }

    // ---------------- 1.9.2 微信网页授权 ----------------

    @Test
    fun authEntryUrl_isOfficialH5Entry() {
        // 1.9.2 首版经 s.docx 中转，该域名 2026-12-22 已 NXDOMAIN（ERR_CONNECTION_CLOSED），
        // 现在直接进官方 H5，由它自己拼授权地址。
        //
        // 1.9.4 修正：入口 hash 必须是能匹配官方路由表 `/:no/stdnt` 的 **路径**，
        // 不能把学校号裸挂在 `#` 后面。`#ptu` 会落到 `path:"*"` 的 error_404，
        // 全局守卫 `beforeEach` 于是把 `undefined` 写进 `localStorage.schoolNo`，
        // H5 再用它请求 `/basic/sys_info/school/wechat` 就会拿到
        // HTTP 500「未找到对应编号的学校信息！」（2026-12-23 带签名头实测复现）。
        assertEquals(
            "https://wx.cezone.cn/wechat/#/ptu/stdnt?schoolNo=ptu",
            SecondClassWechatOauth.authEntryUrl(),
        )
        assertEquals(
            "https://wx.cezone.cn/wechat/#/ptu/stdnt?schoolNo=ptu",
            SecondClassWechatOauth.authEntryUrl("ptu"),
        )
        // 学校号同时出现在路径段与 query 里，两者必须一致。
        val url = SecondClassWechatOauth.authEntryUrl("2nd_classroom")
        assertTrue(url, url.contains("#/2nd_classroom/stdnt"))
        assertTrue(url, url.contains("schoolNo=2nd_classroom"))
        assertEquals("https://wx.cezone.cn/wechat/", SecondClassWechatOauth.REDIRECT_URI)
    }

    @Test
    fun authEntryUrl_matchesRouteTableInsteadOfBareHash() {
        // 回归护栏：`#ptu` 这种裸 hash 一定匹配不上 `/:no/…`，会 404 并把 schoolNo 写成 undefined。
        val url = SecondClassWechatOauth.authEntryUrl()
        assertFalse(url, url.contains("/wechat/#ptu"))
        assertTrue(url, url.contains("/wechat/#/ptu/"))
        // hash 必须是 `/` 开头的路径段，否则 Vue Router 的 `/:no` 取不到 `params.no`。
        val hash = url.substringAfter("#", "")
        assertTrue(hash, hash.startsWith("/ptu/"))
    }

    @Test
    fun authEntryUrl_rejectsUnsafeSchoolNo() {
        // 学校号只允许字母/数字/下划线：拒绝路径穿越、查询串注入与空值。
        for (bad in listOf("", " ", "../admin", "ptu?x=1", "ptu#y", "ptu/stdnt", "ptu&z", "学校", "a b")) {
            assertFalse(bad, SecondClassWechatOauth.isSafeSchoolNo(bad))
            val url = SecondClassWechatOauth.authEntryUrl(bad)
            assertEquals(
                "https://wx.cezone.cn/wechat/#/ptu/stdnt?schoolNo=ptu",
                url,
            )
        }
        assertTrue(SecondClassWechatOauth.isSafeSchoolNo("ptu"))
        assertTrue(SecondClassWechatOauth.isSafeSchoolNo("2nd_classroom"))
    }

    @Test
    fun callbackUrl_sharesEntryWithAuthEntry() {
        // 官方 H5 把 `window.location.href` 当 redirect_uri，App 构造同一份地址才不会回到 404。
        assertEquals(SecondClassWechatOauth.authEntryUrl(), SecondClassWechatOauth.callbackUrl())
        assertEquals(
            SecondClassWechatOauth.authEntryUrl("2nd_classroom"),
            SecondClassWechatOauth.callbackUrl("2nd_classroom"),
        )
    }

    @Test
    fun authorizeUrl_matchesOfficialTemplate() {
        val url = SecondClassWechatOauth.authorizeUrl()
        assertTrue(url, url.startsWith("https://open.weixin.qq.com/connect/oauth2/authorize?appid=wxaf284e19fd510986"))
        assertTrue(url, url.contains("&response_type=code&scope=snsapi_userinfo&state=dskt#wechat_redirect"))
        // redirect_uri 必须与公众号「网页授权域名」同域，且和官方 H5 一致。
        // 官方 H5 用的是当前页 href（含 hash 路由），不是裸的 `/wechat/`。
        assertTrue(url, url.contains("redirect_uri=https%3A%2F%2Fwx.cezone.cn%2Fwechat%2F%23%2Fptu%2Fstdnt%3FschoolNo%3Dptu"))
    }

    @Test
    fun authorizeUrl_acceptsExplicitRedirect() {
        val url = SecondClassWechatOauth.authorizeUrl("wx123", "https://example.com/cb")
        assertTrue(url, url.contains("appid=wx123"))
        assertTrue(url, url.contains("redirect_uri=https%3A%2F%2Fexample.com%2Fcb"))
    }

    @Test
    fun probeScript_isPlainJsExpression() {
        val js = SecondClassWechatOauth.PROBE_CODE_JS
        assertTrue(js, js.startsWith("(function()"))
        assertTrue(js, js.endsWith("})()"))
        assertTrue(js, !js.contains("\n"))
        assertTrue(js, js.contains("location.href"))
        assertTrue(js, js.contains("document.referrer"))
    }

    @Test
fun findAuthorizeUrl_minesRelayPage() {
        // 微信容器里中转页返回一份带 JS 跳转的壳页面；WebView 对脚本跳转不一定回调
        // shouldOverrideUrlLoading（1.9.2 首版白屏的原因之一），所以要自己把地址抠出来。
        val refresh =
            """<html><head><meta http-equiv="refresh" content="0;url=https://open.weixin.qq.com/connect/oauth2/authorize?appid=wxaf&amp;redirect_uri=https%3A%2F%2Fwx.cezone.cn%2Fwechat%2F&amp;state=dskt#wechat_redirect"></head></html>"""
        assertEquals(
            "https://open.weixin.qq.com/connect/oauth2/authorize?appid=wxaf&redirect_uri=https%3A%2F%2Fwx.cezone.cn%2Fwechat%2F&state=dskt#wechat_redirect",
            SecondClassWechatOauth.findAuthorizeUrl(refresh),
        )
        val script = """<script>location.replace("https://open.weixin.qq.com/connect/oauth2/authorize?appid=wx1&state=dskt#wechat_redirect")</script>"""
        assertEquals(
            "https://open.weixin.qq.com/connect/oauth2/authorize?appid=wx1&state=dskt#wechat_redirect",
            SecondClassWechatOauth.findAuthorizeUrl(script),
        )
        val nested = """<a href="https://s.docx/x?url=https%3A%2F%2Fopen.weixin.qq.com%2Fconnect%2Foauth2%2Fauthorize%3Fappid%3Dwx2">go</a>"""
        assertTrue(SecondClassWechatOauth.findAuthorizeUrl(nested).contains("open.weixin.qq.com"))
        assertEquals("", SecondClassWechatOauth.findAuthorizeUrl("<html></html>"))
        assertEquals("", SecondClassWechatOauth.findAuthorizeUrl(null))
    }

    @Test
    fun parseCallback_extractsCode() {
        val plain = SecondClassWechatOauth.parseCallback(
            "https://wx.cezone.cn/wechat/?code=0a1B2c3D4e5F6g7H&state=dskt",
        )
        assertTrue(plain.isSuccess)
        assertEquals("0a1B2c3D4e5F6g7H", plain.code)

        // 官方 H5 跳回后会再叠一层 hash 路由。
        val hash = SecondClassWechatOauth.parseCallback(
            "https://wx.cezone.cn/wechat/?code=ZZ99&state=dskt#/ptu/stdnt",
        )
        assertEquals("ZZ99", hash.code)

        // 微信拒绝授权。
        val denied = SecondClassWechatOauth.parseCallback(
            "https://wx.cezone.cn/wechat/?errcode=40029&errmsg=invalid%20code",
        )
        assertTrue(denied.errorCode == "40029")
        assertEquals("invalid code", denied.errorMessage)

        assertTrue(SecondClassWechatOauth.parseCallback(null).code.isEmpty())
        assertTrue(SecondClassWechatOauth.parseCallback("https://wx.cezone.cn/wechat/").code.isEmpty())
    }

    @Test
    fun parseWechatUser_readsOpenIdAndHeadImg() {
        val json = JSONObject(
            """
            {"access_token":{"openId":"o6Zxq9LmNpQrStUvWxYz01201234","accessToken":"ACCESS"},
             "user":{"nickname":"张三","headImgUrl":"http://thirdwx.qlogo.cn/mmopen/abc/132"}}
            """.trimIndent(),
        )
        val wx = SecondClassWechatOauth.parseWechatUser(json)
        assertTrue(wx.isUsable)
        assertEquals("ACCESS", wx.accessToken)
        assertEquals("张三", wx.nickname)
        assertEquals("http://thirdwx.qlogo.cn/mmopen/abc/132", wx.headImgUrl)

        // 再包一层 data、字段写成 openid 的变体。
        val nested = JSONObject(
            """
            {"data":{"access_token":{"openid":"o6Zxq9LmNpQrStUvWxYz34501234"},"user":{"headimgurl":"http://h/1"}}}
            """.trimIndent(),
        )
        val wx2 = SecondClassWechatOauth.parseWechatUser(nested)
        assertTrue(wx2.isUsable)
        assertEquals("http://h/1", wx2.headImgUrl)

        assertTrue(!SecondClassWechatOauth.parseWechatUser(JSONObject("""{"message":"boom"}""")).isUsable)
    }

    @Test
    fun exchangeWechatCode_postsAppidAndCode() {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"access_token":{"openId":"o6Zxq9LmNpQrStUvWxYz012","accessToken":"ACCESS"},
                 "user":{"nickname":"张三","headImgUrl":"http://thirdwx.qlogo.cn/mmopen/abc/132"}}
                """.trimIndent(),
            ),
        )
        server.start()
        try {
            val base = server.url("/").toString().trimEnd('/')
            val outcome = SecondClassLoginClient(base = base).exchangeWechatCode("CODE123")
            assertTrue(outcome.message, outcome.ok)
            val wx = outcome.wechat
            assertNotNull(wx)
            assertEquals("o6Zxq9LmNpQrStUvWxYz012", wx!!.openId)

            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/basic/wechat/wxaf284e19fd510986/greet", request.path)
            val body = request.body.readUtf8()
            assertTrue(body, body.contains("appid=wxaf284e19fd510986"))
            assertTrue(body, body.contains("code=CODE123"))
            val parts = SecondClassAuth.parse(request.getHeader("Authorization").orEmpty())
            assertNotNull(parts)
            assertEquals("", parts!!.salt)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun exchangeWechatCode_rejectsEmptyCodeWithoutNetwork() {
        val outcome = SecondClassLoginClient(base = "http://127.0.0.1:1").exchangeWechatCode("  ")
        assertTrue(!outcome.ok)
        assertTrue(outcome.message.contains("授权码"))
    }

    @Test
    fun bindWithWechat_sendsRealOpenIdAndHeadImg() {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"token":"834fe7e61ea3421f9a37113fb4e049c3",
                 "id":"0123456789abcdef0123456789abcdef",
                 "schoolId":"2c59acbb385d11eb9ded00163e0e0cc2",
                 "studentFile":{"name":"张三","no":"202613205321"}}
                """.trimIndent(),
            ),
        )
        server.start()
        try {
            val base = server.url("/").toString().trimEnd('/')
            val wx = SecondClassWechatOauth.WechatUser(
                openId = "o6Zxq9LmNpQrStUvWxYz012",
                headImgUrl = "http://thirdwx.qlogo.cn/mmopen/abc/132",
            )
            val outcome = SecondClassLoginClient(base = base).bindWithWechat("202613205321", "000000", wx)
            assertTrue(outcome.message, outcome.ok)

            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/basic/user/student/bind", request.path)
            val body = request.body.readUtf8()
            assertTrue(body, body.contains("openId=o6Zxq9LmNpQrStUvWxYz012"))
            // 1.9.1 的 bug：这里原本是固定占位头像；现在必须是微信返回的真实头像。
            assertTrue(body, body.contains("headImg=http%3A%2F%2Fthirdwx.qlogo.cn%2Fmmopen%2Fabc%2F132"))
            assertTrue(body, body.contains("no=202613205321"))
            assertTrue(body, body.contains("idNo=000000"))
            assertTrue(body, body.contains("sysNo=2nd_classroom"))
            assertTrue(body, body.contains("schoolNo=ptu"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun bindWithWechat_rejectsUnusableOpenIdWithoutNetwork() {
        val outcome = SecondClassLoginClient(base = "http://127.0.0.1:1")
            .bindWithWechat("202613205321", "000000", SecondClassWechatOauth.WechatUser())
        assertTrue(!outcome.ok)
        assertTrue(outcome.message.contains("重新"))
    }

    private fun md5Hex(text: String): String {
        val digest = java.security.MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
