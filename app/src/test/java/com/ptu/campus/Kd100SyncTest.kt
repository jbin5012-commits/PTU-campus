package com.ptu.campus

import com.ptu.campus.data.Parcel
import com.ptu.campus.net.Kd100Client
import com.ptu.campus.net.ParcelTracker
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 快递100 账号同步：列表解析 / 合并 / 公司名映射（纯逻辑，不联网）。 */
class Kd100SyncTest {

    private fun sample(): JSONObject = JSONObject(
        """
        {"total":3,"message":"请求成功","result":true,"status":"200","items":[
          {"kuaidiNum":"SF1234567890123","kuaidiCom":"shunfeng","comName":"顺丰速运","lastModify":"2026-12-17 10:00:00"},
          {"kuaidiNum":"YT9876543210123","kuaidiCom":"yuantong","comName":"圆通速递","lastModify":"2026-12-16 09:00:00"},
          {"kuaidiNum":"sf1234567890123","kuaidiCom":"shunfeng","comName":"顺丰速运"},
          {"kuaidiNum":"  ","kuaidiCom":"jd","comName":"京东物流"},
          {"kuaidiNum":"JD0001112223334","kuaidiCom":"jd","comName":"京东物流"}
        ]}
        """.trimIndent()
    )

    @Test
    fun parsesItemsDedupesAndSkipsBlank() {
        val items = Kd100Client.parseItems(sample())
        assertEquals(3, items.size)
        assertEquals("SF1234567890123", items[0].number)
        assertEquals("顺丰速运", items[0].comName)
        assertEquals("shunfeng", items[0].com)
        assertEquals("京东物流", items[2].comName)
    }

    @Test
    fun parsesEmptyOrMissingItems() {
        assertTrue(Kd100Client.parseItems(JSONObject("""{"status":"200","items":[]}""")).isEmpty())
        assertTrue(Kd100Client.parseItems(JSONObject("""{"status":"200"}""")).isEmpty())
    }

    @Test
    fun mergeAddsNewAndUpdatesExistingCarrierOnly() {
        val existing = listOf(
            Parcel(id = "trk-SF1234567890123", platform = "淘宝", carrier = "顺丰", tracking = "SF1234567890123", status = "PICKUP", station = "紫霄校区菜鸟驿站", pickupCode = "8-2-1103", summary = "已到达驿站"),
            Parcel(id = "p2", platform = "拼多多", carrier = "中通", tracking = "ZT5555555555555", status = "TRANSIT", station = "未知驿站 / 待确认"),
        )
        val (merged, added) = Kd100Client.mergeAccount(existing, Kd100Client.parseItems(sample()))
        assertEquals(2, added)
        assertEquals(4, merged.size)
        val sf = merged.first { it.tracking == "SF1234567890123" }
        assertEquals("顺丰速运", sf.carrier)
        assertEquals("淘宝", sf.platform)
        assertEquals("PICKUP", sf.status)
        assertEquals("紫霄校区菜鸟驿站", sf.station)
        assertEquals("8-2-1103", sf.pickupCode)
        val yt = merged.first { it.tracking == "YT9876543210123" }
        assertEquals("kd-YT9876543210123", yt.id)
        assertEquals("圆通速递", yt.platform)
        assertEquals("TRANSIT", yt.status)
        assertEquals("待轨迹确认", yt.station)
        // 本地已有但不在账号列表里的包裹保留
        assertTrue(merged.any { it.id == "p2" })
    }

    @Test
    fun mergeWithEmptyItemsIsNoop() {
        val existing = listOf(Parcel(id = "a", platform = "淘宝", carrier = "中通", tracking = "ZT123456789", status = "TRANSIT", station = "x"))
        val (merged, added) = Kd100Client.mergeAccount(existing, emptyList())
        assertEquals(0, added)
        assertEquals(existing, merged)
    }

    @Test
    fun carrierNameMapsToCode() {
        assertEquals("shunfeng", ParcelTracker.codeOf("顺丰速运"))
        assertEquals("zhongtong", ParcelTracker.codeOf("中通快递"))
        assertEquals("yuantong", ParcelTracker.codeOf("圆通速递"))
        assertEquals("yunda", ParcelTracker.codeOf("韵达快递"))
        assertEquals("shentong", ParcelTracker.codeOf("申通快递"))
        assertEquals("jd", ParcelTracker.codeOf("京东物流"))
        assertEquals("jtexpress", ParcelTracker.codeOf("极兔速递"))
        assertEquals("debangkuaidi", ParcelTracker.codeOf("德邦快递"))
        assertEquals("shunfeng", ParcelTracker.codeOf("shunfeng"))
        assertFalse(ParcelTracker.codeOf("不存在的公司").isBlank())
    }
}
