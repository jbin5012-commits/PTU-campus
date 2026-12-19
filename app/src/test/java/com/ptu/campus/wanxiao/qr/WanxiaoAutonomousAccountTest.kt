package com.ptu.campus.wanxiao.qr

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WanxiaoAutonomousAccountTest {
    private fun user(bindParam: JSONObject?, vararg extra: Pair<String, Any>): JSONObject = JSONObject().apply {
        put("token", "user-token-not-the-session")
        put("customId", "1355")
        put("wanxiaoVersion", "1050836101")
        put("telephoneModel", "PHK110")
        put("systemType", "android 15")
        if (bindParam != null) {
            put("bindEcardInfo", org.json.JSONArray().put(JSONObject().put("param", bindParam)))
        }
        extra.forEach { (k, v) -> put(k, v) }
    }

    private fun param(outId: String): JSONObject = JSONObject().apply {
        put("asn", "123456789")
        put("customerid", "987654321")
        put("outid", outId)
    }

    @Test fun loginProfileKeepsSessionAndBoundCardOutId() {
        val acc = WanxiaoAutonomousAccount.fromLogin(
            "13800138000", "device", WanxiaoLoginResult("session-uuid", "user-token", user(param("20260000001")), "ok"),
        )
        assertNotNull(acc)
        assertEquals("session-uuid", acc!!.session)
        assertEquals("20260000001", acc.outId)
        assertEquals("session-uuid", acc.toProfile().sessionId)
        // 用户令牌不是 H5/TSM/YKT 的会话，不能误存为 session。
        assert(acc.session != "user-token")
    }

    @Test fun topLevelEcardOutidIsFallbackWhenBindParamOmitsIt() {
        val acc = WanxiaoAutonomousAccount.fromLogin(
            "13800138000", "device",
            WanxiaoLoginResult("s", "t", user(param("").apply { remove("outid") }, "ecardOutid" to "202600000001"), "ok"),
        )
        assertEquals("202600000001", acc?.outId)
    }

    @Test fun authStuNoIsLastResortAndNonDigitsAreRejected() {
        val viaStuNo = WanxiaoAutonomousAccount.fromLogin(
            "13800138000", "device",
            // 学号回退只针对绑卡资料完整、但 outid / ecardOutid 都缺失的旧账号
            WanxiaoLoginResult("s", "t", user(param("").apply { remove("outid") }, "authStuNo" to "181234567"), "ok"),
        )
        assertEquals("181234567", viaStuNo?.outId)

        val bad = WanxiaoAutonomousAccount.fromLogin(
            "13800138000", "device",
            WanxiaoLoginResult("s", "t", user(param("12-34"), "ecardOutid" to "<script>"), "ok"),
        )
        assertEquals("", bad?.outId)
    }

    @Test fun missingBoundCardStillRejectsLoginProfile() {
        assertNull(WanxiaoAutonomousAccount.fromLogin("13800138000", "d", WanxiaoLoginResult("s", "t", user(null), "ok")))
    }
}
