package com.ptu.campus.cpdaily

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

/**
 * 今日校园模块纯 JVM 回归：加密向量用 Python pycryptodome/pyDes 独立生成，
 * 调度/分类/解析按 cpl_sign + cpl_service 的判定逐条对齐。
 */
class CpdailyModuleTest {
    private val shanghai = ZoneId.of("Asia/Shanghai")

    private fun at(text: String): Long =
        ZonedDateTime.parse(text).withZoneSameInstant(shanghai).toInstant().toEpochMilli()

    // ------------------------------------------------------------ 密码学向量
    @Test fun aesBodyVectorMatchesPython() {
        val form = """{"longitude":119.053414,"latitude":25.512666,"isMalposition":0,"abnormalReason":"","signPhotoUrl":"","position":"莆田学院","ticket":"","uaIsCpadaily":true,"signInstanceWid":"80064"}"""
        assertEquals(
            "I+AM6/tRdSpu4tL+y32LW+oofPD83wPDEt7Ak1YpyVM66MwReXP2k6J0Q7FUNWKHxygt3JyhJaHS2l6e3j5q3Mg3glKoq5en09fLy0WHa3OQFUZ8GYOOXPdMwNo8w9CnFCiBPV+9UrZpXR6T7eL53ZH9mJAyzE8ONd23UsNHjMa1KVw6quCi1+za/W1XnJIUBhf/mMNI/qUT2tsJuv1/fZoUk+xAnOsRZ/sKZtEqTsfwi7io6Ka33ELgpAkiipha",
            CpdailyCrypto.encryptBodyString(form),
        )
    }

    @Test fun desDeviceAndInfoVectorsMatchPython() {
        val dev = """{"systemName":"android","systemVersion":"13","model":"PHK110","deviceId":"11111111-2222-3333-4444-555555555555","appVersion":"9.9.28","lon":119.053414,"lat":25.512666,"userId":"202600000001"}"""
        assertEquals(
            "6XkC1UAk07fK0uTaGPUu77i/+r7j/o1JQ/XygRxee2LMiX5H+w/BOpGJdyqFdPJxSSOuxFx0YOo06PhPRuA8/o+Rl6tIkpdZm6SAyfUctcLuARvXBvvGvMSXkSQB6KyAlGFxiA99/IUrwv00oH94KXNu+TE8HkOe/HgymnGjPcNhNSLB2hL+bTBiOH0hF9ooe6lDhtGOUGQ9EWuDRA/0XND2iJ2Vwf9Azo7OMKd6hR2esxe5ZMyTOhraYfle6qVx",
            CpdailyCrypto.encryptDeviceInfo(dev),
        )
        assertEquals(
            "XvWN4SWqyX648L13hW5koOHt5AfBN6jFTi4zR23WludYuPZfzB8fDTov6o/wnNRMYIAQtHliCEu73pm9uIe7pByfHoVEUku+Rn12Ee1n0nx+27uSHTnaZBT3Ni0AbFOYGxAugOwUOieIm+QPElsLU41+arjVxTPkGzVKrARIFYglSwfPLN4Kw+LbcPdk6GuWm4Q0bfFK6hKpTKeAymkfKxzSlxSo366pJY3egKu7zrNkDqeV/7xQoy0g5lrBERT7",
            CpdailyCrypto.encryptCpdailyInfo(dev),
        )
    }

    @Test fun smsFirstV4VectorsMatchOfficialAppCapture() {
        // 官方 App 9.9.28 抓包 #290：a 解密后是纯手机号，不是 JSON。
        assertEquals("TwCelxt0UeYSc7vBFfO9dw==", CpdailyCrypto.encryptSmsData("13458121547"))
        // #289：a 解密后是 {c,d,e,f}，密文按 60 列折行；登录接口成功响应的 data 再用同一 key 解密。
        val form = """{"c":"13458121547","d":"785249","e":"CPDAILY","f":"86"}"""
        assertEquals(
            "7Oks7An4CVie3HhBokwy629DeK/cb/ZOCPr98witFm7JgYCOmUzQF1L0hDKg WVKl5IMcKGbIZaJMJTU1fV1B8w==",
            CpdailyCrypto.encryptSmsData(form),
        )
        assertEquals(form, CpdailyCrypto.decryptSmsData(CpdailyCrypto.encryptSmsData(form).replace(" ", "\n")))
    }

    @Test fun iapPasswordVectorMatchesPython() {
        assertEquals(
            "qUQyNqkd0D4pBF6ofJYkl+CbTmvMxgtHu05xFBj25fA=",
            CpdailyCrypto.encryptIapPassword("AbCdEf123456", "password", "AbCdEf1234567890"),
        )
        val prefix = CpdailyCrypto.randomIapPrefix()
        assertEquals(64, prefix.length)
        assertTrue(prefix.all { it in "ABCDEFGHJKMNPQRSTWXYZabcdefhijkmnprstwxyz2345678" })
    }

    // ------------------------------------------------------------ first_v4 请求体
    @Test fun submitEnvelopeCarriesEncryptedFormAndDeviceHeaders() {
        val cfg = CpdailyConfig(
            deviceId = "11111111-2222-3333-4444-555555555555",
            userId = "202600000001",
        )
        val client = CpdailyClient(cfg)
        val datas = JSONObject().put("signInstanceWid", "80064").put("isPhoto", 1)
        val loc = CpdailyLocation("119.053414", "25.512666", "莆田学院", 0.0, "test")
        val env = client.buildSubmitPayload(datas, cfg, loc, "https://example.invalid/a.jpg")

        assertEquals("first_v4", env.payload.getString("version"))
        assertEquals("firstv", env.payload.getString("calVersion"))
        assertEquals("android", env.payload.getString("systemName"))
        assertEquals("PHK110", env.payload.getString("model"))
        assertEquals("202600000001", env.payload.getString("userId"))
        assertEquals(119.053414, env.payload.getDouble("lon"), 1e-9)

        val formJson = decryptAes(env.payload.getString("bodyString"))
        val form = JSONObject(formJson)
        assertEquals("80064", form.getString("signInstanceWid"))
        assertEquals("莆田学院", form.getString("position"))
        assertEquals("https://example.invalid/a.jpg", form.getString("signPhotoUrl"))
        assertEquals(0, form.getInt("isMalposition"))
        assertTrue(form.getBoolean("uaIsCpadaily"))
        assertEquals("", form.getString("ticket"))

        val ext = JSONObject(decryptDes(env.extensionHeader, CpdailyCrypto.ATT_DES_KEY))
        val info = JSONObject(decryptDes(env.infoHeader, CpdailyCrypto.CPD_INFO_DES_KEY))
        for (h in listOf(ext, info)) {
            assertEquals("android", h.getString("systemName"))
            assertEquals(cfg.deviceId, h.getString("deviceId"))
            assertEquals(cfg.userId, h.getString("userId"))
            assertEquals("9.9.28", h.getString("appVersion"))
        }
    }

    private fun decryptAes(b64: String): String {
        val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(CpdailyCrypto.ATT_AES_KEY, "AES"), IvParameterSpec(CpdailyCrypto.ATT_AES_IV))
        return String(c.doFinal(Base64.getDecoder().decode(b64)), Charsets.UTF_8)
    }

    private fun decryptDes(b64: String, key: String): String {
        val c = Cipher.getInstance("DES/CBC/PKCS5Padding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key.toByteArray(), "DES"), IvParameterSpec(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)))
        return String(c.doFinal(Base64.getDecoder().decode(b64)), Charsets.UTF_8)
    }

    // ------------------------------------------------------------ 调度
    @Test fun scheduleValidationAndNormalize() {
        assertNull(CpdailySchedule.validate("21:50-23:10"))
        assertNull(CpdailySchedule.validate("8:00~8:30，21:50 至 23:10"))
        assertNotNull(CpdailySchedule.validate(""))
        assertNotNull(CpdailySchedule.validate("25:00-26:00"))
        assertNotNull(CpdailySchedule.validate("21:50-23:10,bad"))
        assertEquals("08:00-08:30, 21:50-23:10", CpdailySchedule.normalize("8:00~8:30，21:50 至 23:10"))
        assertEquals(CpdailySchedule.defaultWindows, CpdailySchedule.effective("garbage"))
        assertEquals(listOf(CpdailyWindow(21 * 60 + 50, 23 * 60 + 10)), CpdailySchedule.effective(""))
    }

    @Test fun scheduleInWindowBoundaries() {
        val wins = CpdailySchedule.effective("21:50-23:10")
        assertFalse(CpdailySchedule.inWindow(wins, at("2026-12-18T21:49:59+08:00"), shanghai))
        assertTrue(CpdailySchedule.inWindow(wins, at("2026-12-18T21:50:00+08:00"), shanghai))
        assertTrue(CpdailySchedule.inWindow(wins, at("2026-12-18T23:10:59+08:00"), shanghai))
        assertFalse(CpdailySchedule.inWindow(wins, at("2026-12-18T23:11:00+08:00"), shanghai))
    }

    @Test fun overnightWindowAndNextStart() {
        val wins = CpdailySchedule.effective("22:00-01:00")
        assertTrue(CpdailySchedule.inWindow(wins, at("2026-12-18T23:30:00+08:00"), shanghai))
        assertTrue(CpdailySchedule.inWindow(wins, at("2026-12-19T00:30:00+08:00"), shanghai))
        assertTrue(CpdailySchedule.inWindow(wins, at("2026-12-19T01:00:59+08:00"), shanghai))
        assertFalse(CpdailySchedule.inWindow(wins, at("2026-12-19T01:01:00+08:00"), shanghai))
        assertFalse(CpdailySchedule.inWindow(wins, at("2026-12-18T21:59:59+08:00"), shanghai))
        assertEquals(
            at("2026-12-18T22:00:00+08:00"),
            CpdailySchedule.nextWindowStart(wins, at("2026-12-18T21:00:00+08:00"), shanghai),
        )
        assertEquals(
            at("2026-12-19T22:00:00+08:00"),
            CpdailySchedule.nextWindowStart(wins, at("2026-12-18T23:00:00+08:00"), shanghai),
        )
        // 凌晨 00:30 仍在跨午夜窗口内，下一个「开始」是当天 22:00。
        assertEquals(
            at("2026-12-19T22:00:00+08:00"),
            CpdailySchedule.nextWindowStart(wins, at("2026-12-19T00:30:00+08:00"), shanghai),
        )
    }

    @Test fun nextWindowAndCurrentEndAcrossMultipleWindows() {
        val wins = CpdailySchedule.effective("08:00-08:30, 21:50-23:10")
        assertEquals(
            at("2026-12-19T08:00:00+08:00"),
            CpdailySchedule.nextWindowStart(wins, at("2026-12-18T23:11:00+08:00"), shanghai),
        )
        assertEquals(
            at("2026-12-18T08:30:00+08:00"),
            CpdailySchedule.currentWindowEnd(wins, at("2026-12-18T08:10:00+08:00"), shanghai),
        )
        assertNull(CpdailySchedule.currentWindowEnd(wins, at("2026-12-18T12:00:00+08:00"), shanghai))
    }

    // ------------------------------------------------------------ 协议解析 / 判定
    @Test fun parseTasksFromBucketsAndDedup() {
        val js = JSONObject(
            """{"code":"0","datas":{"unSignedTasks":[{"signInstanceWid":"80001","signWid":"90001","taskName":"晚间查寝"},{"signInstanceWid":"80001","signWid":"90001","taskName":"重复"}],"codeRcvdTasks":[{"signInstanceWid":"80002","signWid":"90002","taskName":"已签"}]}}""",
        )
        val tasks = CpdailyProtocol.parseTasks(js)
        assertEquals(listOf("80001", "80002"), tasks.map { it.wid })
        assertEquals("90001", tasks[0].signWid)
        assertEquals("晚间查寝", tasks[0].taskName)
        assertEquals("codeRcvdTasks", tasks[1].bucket)
    }

    @Test fun parseTasksEmptyBucketsDoNotFallBackToNestedGarbage() {
        val js = JSONObject("""{"datas":{"unSignedTasks":[],"records":[],"other":{"signInstanceWid":"777"}}}""")
        assertTrue(CpdailyProtocol.parseTasks(js).isEmpty())
        val alt = JSONObject("""{"result":{"items":[{"instanceWid":"60001","signWids":"W1","name":"周检"}]}}""")
        val got = CpdailyProtocol.parseTasks(alt)
        assertEquals(1, got.size)
        assertEquals("60001", got[0].wid)
        assertEquals("W1", got[0].signWid)
    }

    @Test fun signedDetectionAndPhotoFlag() {
        assertFalse(CpdailyProtocol.isDetailSigned(JSONObject().put("signStatus", "0")))
        assertTrue(CpdailyProtocol.isDetailSigned(JSONObject().put("signStatus", "1")))
        assertTrue(CpdailyProtocol.isDetailSigned(JSONObject().put("signStatus", "已签到")))
        assertTrue(CpdailyProtocol.isDetailSigned(JSONObject().put("signTime", "2026-12-18 22:03")))
        assertFalse(CpdailyProtocol.isDetailSigned(null))
        assertTrue(CpdailyProtocol.isPhotoRequired(JSONObject().put("isPhoto", true)))
        assertTrue(CpdailyProtocol.isPhotoRequired(JSONObject().put("isPhoto", 1)))
        assertTrue(CpdailyProtocol.isPhotoRequired(JSONObject().put("isPhoto", "1")))
        assertFalse(CpdailyProtocol.isPhotoRequired(JSONObject().put("isPhoto", 0)))
        assertFalse(CpdailyProtocol.isPhotoRequired(JSONObject()))
    }

    @Test fun taskTimeWindowWithOneMinuteGrace() {
        val datas = JSONObject().put("taskBeginTime", "2026-12-18 22:00:00").put("taskEndTime", "2026-12-18 22:30:00")
        assertFalse(CpdailyProtocol.inTimeWindow(datas, at("2026-12-18T21:58:59+08:00"), shanghai).first)
        assertTrue(CpdailyProtocol.inTimeWindow(datas, at("2026-12-18T21:59:00+08:00"), shanghai).first)
        assertTrue(CpdailyProtocol.inTimeWindow(datas, at("2026-12-18T22:15:00+08:00"), shanghai).first)
        assertTrue(CpdailyProtocol.inTimeWindow(datas, at("2026-12-18T22:31:00+08:00"), shanghai).first)
        assertFalse(CpdailyProtocol.inTimeWindow(datas, at("2026-12-18T22:31:01+08:00"), shanghai).first)
        assertTrue(CpdailyProtocol.inTimeWindow(JSONObject(), System.currentTimeMillis(), shanghai).first)
    }

    @Test fun jitterStaysInsideConfiguredBallAndRespectsRadiusCap() {
        val (lon, lat) = CpdailyProtocol.jitter("119.053414", "25.512666", 1000.0, 50.0, Random(42))
        val dLon = Math.toRadians(kotlin.math.abs(lon.toDouble() - 119.053414))
        val dx = dLon * 6371000.0 * kotlin.math.cos(Math.toRadians(25.512666))
        val dy = Math.toRadians(kotlin.math.abs(lat.toDouble() - 25.512666)) * 6371000.0
        val dist = kotlin.math.sqrt(dx * dx + dy * dy)
        assertTrue("dist=$dist", dist <= 30.5)
        assertNotEquals("119.053414", lon)
        val same = CpdailyProtocol.jitter("119.053414", "25.512666", 0.0, 50.0, Random(1))
        assertEquals("119.053414" to "25.512666", same)
    }

    @Test fun locationPrefersSelectedPlaceThenDefault() {
        val cfg = CpdailyConfig(jitterMeters = 0.0)
        val withPlace = JSONObject(
            """{"signPlaceSelected":[{"longitude":"119.100000","latitude":"25.200000","address":"紫霄公寓 3 号楼","radius":"80"}]}""",
        )
        val loc = CpdailyProtocol.pickLocation(cfg, withPlace)
        assertNotNull(loc)
        assertEquals("119.100000", loc!!.longitude)
        assertEquals("25.200000", loc.latitude)
        assertEquals("紫霄公寓 3 号楼", loc.address)
        assertEquals("signPlaceSelected", loc.source)

        val fallback = CpdailyProtocol.pickLocation(cfg, JSONObject())
        assertNotNull(fallback)
        assertEquals("default_location", fallback!!.source)
        assertEquals(cfg.defaultLng, fallback.longitude.toDouble(), 1e-9)
        assertNull(CpdailyProtocol.pickLocation(cfg.copy(defaultLng = 0.0), JSONObject()))
    }

    @Test fun classifyAndBackoffMatchServiceTable() {
        assertEquals("risk", CpdailyProtocol.classify("环境异常，请稍后再试"))
        assertEquals("device", CpdailyProtocol.classify("设备授权失效"))
        assertEquals("ticket", CpdailyProtocol.classify("需要完成验证"))
        assertEquals("network", CpdailyProtocol.classify("网络异常"))
        assertEquals("not_in_window", CpdailyProtocol.classify("未开始"))
        assertEquals("unknown", CpdailyProtocol.classify("未知返回"))
        assertEquals(5, CpdailyProtocol.backoffMinutes("network"))
        assertEquals(15, CpdailyProtocol.backoffMinutes("not_in_window"))
        assertEquals(60, CpdailyProtocol.backoffMinutes("task_gone"))
        assertEquals(120, CpdailyProtocol.backoffMinutes("risk"))
        assertEquals(240, CpdailyProtocol.backoffMinutes("ticket"))
        assertEquals(40, CpdailyProtocol.backoffMinutes("nonsense"))
    }

    @Test fun helpersAndUrlExtraction() {
        assertEquals("202600000001", CpdailyProtocol.callerWid("MOD_AUTH_CAS=ST-iap:202600000001:ST:abc:1700; JSESSIONID=x"))
        assertEquals("", CpdailyProtocol.callerWid("JSESSIONID=x"))
        assertEquals("MOD_AUTH_CAS=abc", CpdailyProtocol.cleanCookie("  cookie: MOD_AUTH_CAS=abc  "))
        assertEquals("202600000001", CpdailyProtocol.safeAccount("2026-0000/0001?"))
        assertEquals("2 小时 5 分", CpdailyProtocol.humanDuration((2 * 3600 + 5 * 60 + 3) * 1000L))
        val url = CpdailyProtocol.extractUrl(JSONObject().put("datas", JSONObject().put("result", JSONObject().put("previewUrl", "https://cdn.example/p.png"))))
        assertEquals("https://cdn.example/p.png", url)
        assertEquals("", CpdailyProtocol.extractUrl(null))
    }

    // ------------------------------------------------------------ 持久化模型
    @Test fun configAndStateJsonRoundTrip() {
        val cfg = CpdailyConfig(
            username = "202600000001", passwordEnc = "ENC", cookie = "MOD_AUTH_CAS=ST-iap:1",
            autoEnabled = true, windowsText = "08:00-08:30, 21:50-23:10", pollInsideSec = 45,
            warmMinutes = 10, jitterMeters = 35.0, delayMinSec = 30, delayMaxSec = 90, stopAfterDone = false,
        )
        val cfg2 = CpdailyConfig.fromJson(cfg.toJson())
        assertEquals(cfg, cfg2)
        val st = CpdailyState(
            signed = mapOf("80001" to CpdailySignedRecord(123L, "ok", "晚间查寝")),
            attempts = mapOf("80002" to CpdailyAttempt(100L, "network", "超时", 400L)),
            photoUsage = mapOf("a.jpg" to 999L),
            history = listOf(CpdailyHistoryEntry(123L, "晚间查寝", "80001", true, "已签到", "sign")),
        )
        val st2 = CpdailyState.fromJson(st.toJson())
        assertEquals(st, st2)
        assertEquals(CpdailyState(), CpdailyState.fromJson(JSONObject("{}")))
    }
}
