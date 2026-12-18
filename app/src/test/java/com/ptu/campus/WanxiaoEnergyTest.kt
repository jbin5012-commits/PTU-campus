package com.ptu.campus

import com.ptu.campus.data.AppData
import com.ptu.campus.data.Codec
import com.ptu.campus.data.WanxiaoEnergy
import com.ptu.campus.data.WxMeter
import com.ptu.campus.net.WanxiaoEnergyParser
import com.ptu.campus.net.WanxiaoSwae
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime

/**
 * 智能水电（完美校园内嵌 H5 SWAEEncryptServlet）协议回归测试。
 * 样本为 2026-12-17 真实账号返回：tools/reverse/out/wx_swae_*.json（外层信封 body 为字符串）。
 */
class WanxiaoEnergyTest {

    private fun sample(name: String): JSONObject {
        // 优先读打包进测试资源的样本（app/src/test/resources/wanxiao），找不到再回退到 tools/reverse/out。
        javaClass.getResourceAsStream("/wanxiao/$name")?.use { return JSONObject(String(it.readBytes(), Charsets.UTF_8)) }
        val f = listOf(File("tools/reverse/out/$name"), File("../tools/reverse/out/$name")).firstOrNull { it.exists() }
            ?: error("样本不存在：$name")
        return JSONObject(f.readText(Charsets.UTF_8))
    }

    /**
     * 服务端 getusedetail 的 dayuselist 元素里有重复键 "status"（先数字 1、再字符串 "1"），标准 JSONObject 会抛
     * Duplicate key。生产代码 WanxiaoEnergyParser.dedupeStatus 在解析前去掉重复键，这里直接走它。
     */
    private fun lenient(env: JSONObject): JSONObject {
        val body = env.optString("body")
        return JSONObject(env.toString()).apply { put("body", WanxiaoEnergyParser.dedupeStatus(body)) }
    }

    @Test
    fun dedupe_status_keeps_first_value_and_valid_json() {
        val raw = """{"result":"0","dayuselist":[{"date":"2026-12-16","status":1,"use":10,"status":"1"},{"date":"2026-12-15","status":1,"use":7,"status":"1"}]}"""
        val fixed = JSONObject(WanxiaoEnergyParser.dedupeStatus(raw))
        val arr = fixed.getJSONArray("dayuselist")
        assertEquals(2, arr.length())
        assertEquals(1, arr.getJSONObject(0).getInt("status"))
        assertEquals(10.0, arr.getJSONObject(0).getDouble("use"), 1e-9)
        assertEquals("2026-12-15", arr.getJSONObject(1).getString("date"))
    }

    @Test
    fun swae_key_derivation_matches_python() {
        // 时间戳以 9 结尾：n=(10n+9)%8=1 奇数 → 取前 6 位；末位为偶数时取后 6 位。
        assertEquals("179699ABCDEFGHIJ", WanxiaoSwae.keyFor("1796999999999", "ABCDEFGHIJ"))
        assertEquals("999998ABCDEFGHIJ", WanxiaoSwae.keyFor("1796999999998", "ABCDEFGHIJ"))
    }

    @Test
    fun swae_encrypt_matches_python_vector() {
        assertEquals("avG6zXf1reHnPbuQWkCjczXD6K5IjdhLEhUpODNbyb8=", WanxiaoSwae.encrypt("{\"cmd\":\"getbindroom\"}", "179699ABCDEFGHIJ"))
    }

    @Test
    fun swae_build_request_fields_and_roundtrip() {
        val fields = WanxiaoSwae.buildRequest("h5_getstuindexpage", "202600000000", "1796999999999", "ABCDEFGHIJ", listOf("roomverify" to "000-00--000-101"))
        assertEquals(listOf("jmData", "randomStr", "timestamp", "method"), fields.keys.toList())
        assertEquals("h5_getstuindexpage", fields["method"])
        val inner = WanxiaoSwae.decrypt(fields["jmData"]!!, "179699ABCDEFGHIJ")
        val o = JSONObject(inner)
        assertEquals(setOf("param", "customercode", "method"), o.keys().asSequence().toSet())
        assertEquals("h5_getstuindexpage", o.getString("method"))
        assertFalse(o.has("command"))
        assertEquals("1355", o.getString("customercode"))
        val param = JSONObject(o.getString("param"))
        assertEquals(setOf("cmd", "roomverify", "account", "timestamp"), param.keys().asSequence().toSet())
        assertEquals("h5_getstuindexpage", param.getString("cmd"))
        assertEquals("202600000000", param.getString("account"))
        assertEquals("1796999999999", param.getString("timestamp"))
        assertEquals("000-00--000-101", param.getString("roomverify"))
    }

    @Test
    fun swae_v2_timestamp_matches_h5_format_seconds_then_unpadded_millis() {
        assertEquals("2026121819480527", WanxiaoSwae.requestTimestamp(LocalDateTime.of(2026, 12, 18, 19, 48, 5, 27_000_000)))
        assertEquals("202612181948057", WanxiaoSwae.requestTimestamp(LocalDateTime.of(2026, 12, 18, 19, 48, 5, 7_000_000)))
        assertEquals("202612ABCDEFGHIJ", WanxiaoSwae.keyFor("20261218194805", "ABCDEFGHIJ"))
    }

    @Test
    fun swae_v2_envelope_prefers_response_jmdata_and_keeps_legacy_fallback() {
        val ts = "202612181948057"
        val rnd = "ABCDEFGHIJ"
        val key = WanxiaoSwae.keyFor(ts, rnd)
        val outer = """{"code_":0,"result_":"true","body":"{\"result\":\"0\",\"message\":\"ok\"}"}"""
        val cipher = WanxiaoSwae.encrypt(outer, key)
        // v2 正常响应只带 jmData；即使存在旧的 encryptData 干扰字段也必须优先 jmData。
        val env = JSONObject().put("timestamp", ts).put("randomStr", rnd)
            .put("encryptData", "not-a-valid-ciphertext").put("jmData", cipher)
        val decoded = WanxiaoSwae.decryptEnvelope(env.toString())
        assertEquals("true", decoded.getString("result_"))
        assertEquals("ok", WanxiaoEnergyParser.unwrapBody(decoded).getString("message"))
        // 仅旧字段的离线样本仍可解密。
        env.remove("jmData")
        env.put("encryptData", cipher)
        assertEquals("ok", WanxiaoEnergyParser.unwrapBody(WanxiaoSwae.decryptEnvelope(env.toString())).getString("message"))
    }

    @Test
    fun bind_room_sample_parses_usage_by_kind() {
        val env = sample("wx_swae_0_getbindroom.json")
        assertTrue(env.optBoolean("result_"))
        val bind = WanxiaoEnergyParser.parseBindRoom(WanxiaoEnergyParser.unwrapBody(env))
        assertTrue(bind.exists)
        assertEquals("000-00--000-101", bind.roomVerify)
        assertEquals("示例校区_示例宿舍楼_1层_101房间", bind.roomFullName)
        assertEquals(1085.6, bind.totalUse[0]!!, 1e-9)
        assertEquals(36.3, bind.totalUse[1]!!, 1e-9)
    }

    @Test
    fun index_sample_parses_electricity_and_water_meters() {
        val bind = WanxiaoEnergyParser.parseBindRoom(WanxiaoEnergyParser.unwrapBody(sample("wx_swae_0_getbindroom.json")))
        val index = WanxiaoEnergyParser.unwrapBody(sample("wx_swae_1_h5_getstuindexpage.json"))
        val meters = WanxiaoEnergyParser.parseIndex(index, bind)
        assertEquals(2, meters.size)
        val e = meters[0]
        assertEquals(0, e.kind); assertEquals("电", e.name)
        assertEquals(77.5, e.odd, 1e-9); assertEquals(0.533, e.price, 1e-9)
        assertEquals(8.0, e.todayUse, 1e-9); assertEquals(77.5, e.sumBuy, 1e-9); assertEquals(0.0, e.sumSub, 1e-9)
        assertEquals(1085.6, e.totalUse, 1e-9)
        assertEquals("1820357", e.mac)
        assertEquals(6, e.week.size); assertEquals("12-11", e.week[0].date); assertEquals(10.0, e.week[0].use, 1e-9)
        assertEquals(6, e.months.size); assertEquals("2021.11", e.months[0].month)
        assertTrue(e.status.contains("一般送电"))
        val w = meters[1]
        assertEquals(1, w.kind); assertEquals("水", w.name)
        assertEquals(7.5, w.odd, 1e-9); assertEquals(2.9, w.price, 1e-9)
        assertEquals(4.3, w.sumBuy, 1e-9); assertEquals(3.2, w.sumSub, 1e-9)
        assertEquals(36.3, w.totalUse, 1e-9)
        assertTrue(w.status.contains("供水"))
    }

    @Test
    fun recharge_sample_parses_months_and_items() {
        val list = WanxiaoEnergyParser.parseRecharge(WanxiaoEnergyParser.unwrapBody(sample("wx_swae_2_h5_getrechargelist.json")))
        assertTrue(list.size > 1)
        val first = list[0]
        assertEquals("2026-12", first.month)
        assertEquals(115.4, first.totalFare, 1e-9)
        val names = first.items.map { it.name }
        assertTrue(names.any { it.contains("补电") })
        assertTrue(names.any { it.contains("冷水") })
        assertTrue(first.items.any { it.name == "一卡通购电" && it.chargeType == 1 && it.fare > 0 })
    }

    @Test
    fun usedetail_samples_parse_electricity_and_water_days() {
        val e = WanxiaoEnergyParser.parseUseDetail(WanxiaoEnergyParser.unwrapBody(lenient(sample("wx_swae_3_getusedetail.json"))), 0)
        assertEquals("2026-12", e.month); assertEquals(162.2, e.monthUse, 1e-9)
        assertTrue(e.days.isNotEmpty()); assertEquals("2026-12-16", e.days.first().date)
        val w = WanxiaoEnergyParser.parseUseDetail(WanxiaoEnergyParser.unwrapBody(lenient(sample("wx_swae_4_getusedetail.json"))), 1)
        assertEquals(5.0, w.monthUse, 1e-9)
        val range = WanxiaoEnergyParser.parseUseDetail(WanxiaoEnergyParser.unwrapBody(sample("wx_swae_5_gettimeusedetail.json")), 0)
        assertEquals(51.0, range.days.sumOf { it.use }, 1e-6)
    }

    @Test
    fun business_error_result_is_rejected() {
        val env = JSONObject("""{"code_":0,"result_":"true","body":"{\"result\":\"-1\",\"message\":\"参数异常\"}"}""")
        val err = runCatching { WanxiaoEnergyParser.unwrapBody(env) }.exceptionOrNull()
        assertTrue(err is IllegalStateException)
        assertTrue(err!!.message!!.contains("参数异常"))
        val authFail = JSONObject("""{"code_":4001,"result_":false,"message_":"token验证失败"}""")
        assertFalse(authFail.optBoolean("result_", false))
    }

    @Test
    fun codec_roundtrips_energy_cache_and_keeps_old_data() {
        val energy = WanxiaoEnergy(
            updatedAt = "2026-12-17 18:30", roomFullName = "示例宿舍楼-101房间", roomVerify = "000-00--000-101", accountNum = "00000000000",
            meters = listOf(WxMeter(kind = 0, name = "电", odd = 77.5, price = 0.533, todayUse = 8.0, sumBuy = 77.5, totalUse = 1085.6)),
            recharge = WanxiaoEnergyParser.parseRecharge(WanxiaoEnergyParser.unwrapBody(sample("wx_swae_2_h5_getrechargelist.json"))),
            useMonths = listOf(WanxiaoEnergyParser.parseUseDetail(WanxiaoEnergyParser.unwrapBody(lenient(sample("wx_swae_3_getusedetail.json"))), 0)),
        )
        val decoded = Codec.fromJson(Codec.toJson(AppData(wanxiaoEnergy = energy)))
        val e = decoded.wanxiaoEnergy
        assertEquals("2026-12-17 18:30", e.updatedAt)
        assertEquals("000-00--000-101", e.roomVerify)
        assertEquals(1, e.meters.size); assertEquals(77.5, e.meter(0)!!.odd, 1e-9)
        assertEquals(energy.recharge.size, e.recharge.size)
        assertEquals(energy.recharge[0].items.size, e.recharge[0].items.size)
        assertEquals(energy.useMonths[0].days.size, e.useMonths[0].days.size)
        // 旧备份（schema 4，无 wanxiaoEnergy）仍能解析，水电缓存为空。
        val old = JSONObject(Codec.toJson(AppData())).apply { remove("wanxiaoEnergy"); put("schema", 4) }
        assertTrue(Codec.fromJson(old.toString()).wanxiaoEnergy.isEmpty)
    }
}
