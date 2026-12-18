package com.ptu.campus

import com.ptu.campus.data.Parcel
import com.ptu.campus.net.ParcelTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 快递物流：状态映射 / 合并 / 驿站名提取 / 状态文案（纯逻辑，不联网）。 */
class ParcelTrackerTest {

    @Test
    fun arrivedAtStationIsPickupEvenWhenStateIsThree() {
        // 快递100 对未签收件也返回 state=3 ischeck=1；最新轨迹「已到达驿站」必须判待取件
        val s = ParcelTracker.mapStatus(3, true, "快件已到达【紫霄校区菜鸟驿站】，请凭取件码领取")
        assertEquals("PICKUP", s)
    }

    @Test
    fun cabinetDeliveryIsPickup() {
        assertEquals("PICKUP", ParcelTracker.mapStatus(3, true, "您的快件已存放至丰巢快递柜，取件码 8842"))
        assertEquals("PICKUP", ParcelTracker.mapStatus(1, false, "快件已由【东区代收点】代收，请及时取件"))
    }

    @Test
    fun signedOnlyWhenLatestSaysSigned() {
        assertEquals("SIGNED", ParcelTracker.mapStatus(3, true, "您的快件已签收，签收人：本人，感谢使用"))
        assertEquals("SIGNED", ParcelTracker.mapStatus(3, true, "快件已由前台代签"))
        assertEquals("TRANSIT", ParcelTracker.mapStatus(3, true, "快件已到达莆田转运中心"))
        assertEquals("TRANSIT", ParcelTracker.mapStatus(0, false, "快件已从杭州发出"))
    }

    @Test
    fun returnAndProblemAndDelivering() {
        assertEquals("RETURN", ParcelTracker.mapStatus(6, false, "快件已退回寄件人"))
        assertEquals("PROBLEM", ParcelTracker.mapStatus(2, false, "快件派送异常，请联系快递员"))
        assertEquals("DELIVERING", ParcelTracker.mapStatus(5, false, "快递员小陈正在派件，电话 138****0000"))
    }

    @Test
    fun mergeUpdatesExistingByTrackingAndKeepsStation() {
        val old = Parcel(
            id = "p1", platform = "淘宝", carrier = "ZTO", tracking = "773000000000001",
            status = "TRANSIT", station = "紫霄校区菜鸟驿站（东区食堂旁）", pickupCode = "1-1-1001",
            summary = "运输中", timeText = "12-15 10:00",
        )
        val r = ParcelTracker.TrackResult(
            ok = true, carrierCode = "shentong", carrierName = "申通快递", number = "773000000000001",
            state = 3, status = "PICKUP", isCheck = true,
            events = listOf(
                ParcelTracker.TrackEvent("2026-12-17 10:00", "快件已到达【紫霄校区菜鸟驿站】，请凭取件码领取"),
                ParcelTracker.TrackEvent("2026-12-16 20:00", "快件已离开莆田转运中心"),
            ),
            message = "ok",
        )
        val merged = ParcelTracker.merge(listOf(old), r, "淘宝")
        assertEquals(1, merged.size)
        val m = merged[0]
        assertEquals("PICKUP", m.status)
        assertEquals("申通快递", m.carrier)
        assertEquals("1-1-1001", m.pickupCode)
        assertTrue(m.station.contains("菜鸟驿站"))
        assertTrue(m.summary.contains("菜鸟驿站"))
        assertEquals("p1", m.id)
    }

    @Test
    fun mergeInsertsNewParcelForUnknownTracking() {
        val r = ParcelTracker.TrackResult(
            ok = true, carrierCode = "shunfeng", carrierName = "顺丰速运", number = "SF1234567890123",
            state = 0, status = "TRANSIT", isCheck = false,
            events = listOf(ParcelTracker.TrackEvent("2026-12-16 13:24:01", "快件已由【鼓楼营业点】揽收")),
            message = "ok",
        )
        val merged = ParcelTracker.merge(emptyList(), r)
        assertEquals(1, merged.size)
        val p = merged[0]
        assertEquals("trk-SF1234567890123", p.id)
        assertEquals("TRANSIT", p.status)
        assertEquals("顺丰速运", p.carrier)
        assertEquals("单号查询", p.platform)
        assertEquals("SF1234567890123", p.tracking)
    }

    @Test
    fun failedResultDoesNotTouchList() {
        val old = listOf(Parcel("p1", "淘宝", "ZTO", "773000000000001", "TRANSIT", "驿站"))
        val r = ParcelTracker.TrackResult(false, number = "773000000000001", message = "暂无物流轨迹")
        assertEquals(old, ParcelTracker.merge(old, r))
    }

    @Test
    fun stationNameGuessedFromContext() {
        val r = ParcelTracker.TrackResult(
            ok = true, carrierName = "顺丰速运", number = "SF1234567890123", state = 3, status = "PICKUP",
            events = listOf(ParcelTracker.TrackEvent("2026-12-17 09:00", "快件已派送至紫霄校区菜鸟驿站，请及时领取")),
        )
        val p = ParcelTracker.merge(emptyList(), r)[0]
        assertTrue(p.station, p.station.contains("菜鸟驿站"))
    }

    @Test
    fun stateLabelsAndCarrierNames() {
        assertEquals("运输中", ParcelTracker.stateLabel(0))
        assertEquals("已签收", ParcelTracker.stateLabel(3))
        assertEquals("派件中", ParcelTracker.stateLabel(5))
        assertEquals("申通快递", ParcelTracker.nameOf("shentong"))
        assertEquals("极兔速递", ParcelTracker.nameOf("jtexpress"))
        assertEquals("unknown-x", ParcelTracker.nameOf("unknown-x"))
        assertFalse(ParcelTracker.CARRIERS.isEmpty())
    }

    @Test
    fun shortNumberRejectedWithoutNetwork() {
        val r = ParcelTracker.query("1234567")
        assertFalse(r.ok)
        assertTrue(r.message.contains("长度"))
        assertFalse(ParcelTracker.detect("123").isNotEmpty())
    }
}
