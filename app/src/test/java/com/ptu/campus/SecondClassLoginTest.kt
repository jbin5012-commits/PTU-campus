package com.ptu.campus

import com.ptu.campus.net.SecondClassAuth
import com.ptu.campus.net.SecondClassLoginClient
import com.ptu.campus.net.SecondClassWebSession
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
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

    private fun md5Hex(text: String): String {
        val digest = java.security.MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
