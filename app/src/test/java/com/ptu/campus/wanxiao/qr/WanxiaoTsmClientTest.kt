package com.ptu.campus.wanxiao.qr

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WanxiaoTsmClientTest {
    private val profile = WanxiaoTsmProfile(
        sessionId = "synthetic-session",
        asn = "123456789",
        customerId = "600001",
        imei = "synthetic-imei",
        msisdn = "13800000000",
    )
    private val dFake = "00112233445566778899aabbccddeeff"
    private val eFake = "102132435465768798a9bacbdcedfe0f"
    private val snrFake = byteArrayOf(0x81.toByte(), 0x7f, 0, 0xff.toByte())

    @Test fun `requests keep native shape and byte encoding`() {
        val fp = WanxiaoTsmProtocol.fingerprintRequest(profile)
        assertEquals("TSM01008", fp.getString("command"))
        assertEquals("GetFingerInfo", fp.getString("service"))
        assertEquals("123456789", fp.getString("asn"))
        assertEquals("synthetic-session", fp.getString("sessionId"))
        assertEquals(12, fp.length())
        val inner = JSONObject(fp.getString("data"))
        assertEquals("00000000075BCD15", inner.getString("asn"))
        assertEquals(
            "02" + profile.customerCode + profile.customerId + profile.imei,
            inner.getString("deviceid"),
        )
        val keyReq = WanxiaoTsmProtocol.keyRequest(profile, snrFake)
        assertEquals("getNewCapecKey", keyReq.getString("command"))
        assertEquals("817F00FF", keyReq.getString("cardsnr"))
        assertFalse(keyReq.has("service"))
        assertThrows(IllegalArgumentException::class.java) {
            WanxiaoTsmProtocol.keyRequest(profile, byteArrayOf(1, 2, 3))
        }
    }

    @Test fun `fingerprint accepts both observed data containers`() {
        val body = """{"RESULT":"100","BODY":{"SCARDSNR":"817F00FF"}}"""
        for (wrapped in listOf(body, JSONObject.quote(body))) {
            val response = """{"resultCode":0,"data":$wrapped}"""
            assertArrayEquals(snrFake, WanxiaoTsmProtocol.parseFingerprint(response))
        }
    }

    @Test fun `key response parses material but never renders secrets`() {
        val raw = """{"resultCode":0,"d":"$dFake","e":"$eFake","t3":18,"t2":2,"time":"2026121823123456","version":"0011"}"""
        val m = WanxiaoTsmProtocol.parseKey(raw)
        assertEquals(16, m.dKey.size)
        assertEquals(16, m.eKey.size)
        assertEquals(0x10, m.eKey[0].toInt())
        assertEquals(0xfe.toInt(), m.eKey[14].toInt() and 0xff)
        assertEquals(0x0f, m.eKey[15].toInt())
        assertEquals(18.0, m.t3Minutes, 0.0)
        assertEquals(2, m.t2)
        assertEquals("0011", m.version)
        assertEquals(1797606754560L, WanxiaoTsmProtocol.parseServerTimeMs(m.serverTime))
        assertFalse(m.toString().contains(dFake))
        assertFalse(m.toString().contains(eFake))
        assertFalse(WanxiaoTsmProvision(m, snrFake).toString().contains("817f"))
    }

    @Test fun `clock offset uses response centiseconds and measured round trip`() {
        val m = WanxiaoTsmProtocol.parseKey(
            """{"resultCode":0,"d":"$dFake","e":"$eFake","t3":6,"t2":2,"time":"2026121823123456","version":"0011"}""",
        )
        assertEquals(1797606754560L + 250L - 1797606754100L, WanxiaoTsmProtocol.estimateClockOffsetMs(m, 1797606754100L, 500))
    }

    @Test fun `remote rejection and malformed fields never yield usable material`() {
        val remote = assertThrows(WanxiaoTsmRemoteException::class.java) {
            WanxiaoTsmProtocol.parseKey("""{"resultCode":500,"resultMessage":"expired"}""")
        }
        assertEquals("500", remote.code)
        for (bad in listOf(
            """{"resultCode":0,"d":"$dFake","e":"$eFake","t3":18,"t2":true,"time":"2026121823123456","version":"0011"}""",
            """{"resultCode":0,"d":"$dFake","e":"$eFake","t3":0,"t2":2,"time":"2026121823123456","version":"0011"}""",
            """{"resultCode":0,"d":"${dFake}00","e":"$eFake","t3":18,"t2":2,"time":"2026121823123456","version":"0011"}""",
            """{"resultCode":0,"d":"$dFake","e":"$eFake","t3":18,"t2":2,"time":"2026131823123456","version":"0011"}""",
        )) {
            assertThrows(Exception::class.java) { WanxiaoTsmProtocol.parseKey(bad) }
        }
        assertThrows(WanxiaoTsmRemoteException::class.java) {
            WanxiaoTsmProtocol.parseFingerprint("""{"resultCode":0,"data":{"RESULT":"99","MSG":"no"}}""")
        }
        assertThrows(Exception::class.java) {
            WanxiaoTsmProtocol.parseFingerprint("""{"resultCode":0,"data":{"RESULT":"100","BODY":{"SCARDSNR":"xyz"}}}""")
        }
        assertThrows(IllegalArgumentException::class.java) { WanxiaoTsmProtocol.parseKey(" ".repeat(65537)) }
    }

    @Test fun `client chains fingerprint then key with injectable transport`() {
        val sent = mutableListOf<Pair<String, JSONObject>>()
        val transport = WanxiaoTsmTransport { url, body, headers ->
            assertEquals(WanxiaoTsmProtocol.URL, url)
            assertEquals("application/json; charset=utf-8", headers["Content-Type"])
            val obj = JSONObject(body)
            sent += url to obj
            if (obj.getString("command") == "TSM01008") {
                """{"resultCode":0,"data":{"RESULT":"100","BODY":{"SCARDSNR":"817F00FF"}}}"""
            } else {
                """{"resultCode":0,"d":"$dFake","e":"$eFake","t3":18,"t2":2,"time":"2026121823123456","version":"0011"}"""
            }
        }
        val out = WanxiaoTsmClient(profile, transport).provision()
        assertEquals(listOf("TSM01008", "getNewCapecKey"), sent.map { it.second.getString("command") })
        assertEquals("817F00FF", sent[1].second.getString("cardsnr"))
        assertArrayEquals(snrFake, out.snr)
        assertEquals(18.0, out.material.t3Minutes, 0.0)
        assertTrue(out.material.dKey.contentEquals(ByteArray(16) { (it * 0x11).toByte() }))
    }

    @Test fun `network errors are sanitized and never treated as a partial key`() {
        val transport = WanxiaoTsmTransport { _, _, _ -> throw IllegalStateException("synthetic-secret sessionId") }
        val error = assertThrows(IllegalStateException::class.java) { WanxiaoTsmClient(profile, transport).provision() }
        assertEquals("TSM 指纹请求失败: IllegalStateException", error.message)
        assertFalse(error.toString().contains("synthetic-secret"))
    }
}
