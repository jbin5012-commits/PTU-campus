package com.ptu.campus

import com.ptu.campus.youxi.YouxiDevice
import com.ptu.campus.youxi.YouxiDeviceSnapshot
import com.ptu.campus.youxi.YouxiDeviceStatus
import com.ptu.campus.youxi.YouxiDeviceType
import com.ptu.campus.youxi.YouxiLoadStatus
import com.ptu.campus.youxi.YouxiStateDict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 状态码表：抓包得到的 24 个 WASHER_STATE 码位必须能落到正确的语义分类上。
 * 分类错了界面就会把「维修中」显示成绿色可用，这是本模块最严重的视觉缺陷。
 */
class YouxiStateDictTest {

    private fun device(state: Int, workStateName: String = ""): YouxiDevice =
        YouxiDevice(
            id = 1L,
            deviceName = "设备",
            deviceCode = "",
            deviceType = YouxiDeviceType.WASHER,
            model = "",
            state = state,
            workStateName = workStateName,
            errorState = "",
            location = "",
            building = "",
            office = "",
            branchOffice = "",
            floor = 0,
            roomNum = "",
            surplusTime = 0,
            orderCount = 0,
            isForbidden = false,
            forbiddenMessage = "",
            orderReminder = "",
            notice = "",
            estimatedFinishTime = "",
        )

    @Test
    fun `built-in table covers every captured code`() {
        val codes = listOf(0, 1, 10, 11, 12, 13, 14, 15, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35)
        codes.forEach { code ->
            assertTrue("码位 $code 缺少内置标签", YouxiStateDict.defaults.containsKey(code))
            assertTrue("码位 $code 标签为空", YouxiStateDict.defaults.getValue(code).isNotBlank())
        }
        assertEquals(24, YouxiStateDict.defaults.size)
    }

    @Test
    fun `available only for code 0`() {
        assertEquals(YouxiDeviceStatus.AVAILABLE, YouxiStateDict.status(0))
        (1..40).filter { it != 0 }.forEach { code ->
            assertFalse("码位 $code 不应被判为可用", YouxiStateDict.status(code) == YouxiDeviceStatus.AVAILABLE)
        }
    }

    @Test
    fun `in-use codes`() {
        listOf(11, 12, 13, 15, 26).forEach { code ->
            assertEquals("码位 $code", YouxiDeviceStatus.IN_USE, YouxiStateDict.status(code))
        }
    }

    @Test
    fun `pending payment and cleaning are separated from in-use`() {
        assertEquals(YouxiDeviceStatus.PENDING_PAY, YouxiStateDict.status(14))
        assertEquals(YouxiDeviceStatus.CLEANING, YouxiStateDict.status(10))
        assertEquals(YouxiDeviceStatus.CLEANING, YouxiStateDict.status(35))
    }

    @Test
    fun `alarm codes are faults`() {
        listOf(20, 21, 22, 23, 24, 25, 27, 28, 29, 31, 32, 34).forEach { code ->
            assertEquals("码位 $code", YouxiDeviceStatus.FAULT, YouxiStateDict.status(code))
        }
        assertEquals(YouxiDeviceStatus.DISABLED, YouxiStateDict.status(1))
    }

    @Test
    fun `unknown code never becomes available`() {
        assertEquals(YouxiDeviceStatus.UNKNOWN, YouxiStateDict.status(9999))
        assertEquals("未知状态（9999）", YouxiStateDict.label(9999))
    }

    @Test
    fun `server dictionary can promote an unseen code to available`() {
        // 服务端新增码位时以它自己的字典为准，避免把新码一律显示成「未知」。
        val dict = mapOf(9001 to "可用")
        assertEquals(YouxiDeviceStatus.AVAILABLE, YouxiStateDict.status(9001, dict))
        assertEquals("未知状态（9002）", YouxiStateDict.label(9002, dict))
    }

    @Test
    fun `detail text explains the state except for plain available`() {
        assertEquals("", YouxiStateDict.detail(0))
        assertEquals("", YouxiStateDict.detail(11))
        assertTrue(YouxiStateDict.detail(14).contains("未支付"))
        assertTrue(YouxiStateDict.detail(21).contains("报警"))
        assertTrue(YouxiStateDict.detail(20).contains("异常"))
        assertTrue(YouxiStateDict.detail(24).contains("门"))
        assertTrue(YouxiStateDict.detail(30).contains("离线"))
        assertTrue(YouxiStateDict.detail(35).contains("维修"))
    }

    @Test
    fun `server dictionary overrides built-in labels`() {
        val dict = mapOf(0 to "空闲中", 11 to "正在洗")
        assertEquals("空闲中", YouxiStateDict.label(0, dict))
        assertEquals("正在洗", YouxiStateDict.label(11, dict))
        // 码表缺项时回落到内置表，而不是显示未知状态。
        assertEquals("维修中", YouxiStateDict.label(35, dict))
        assertEquals(YouxiDeviceStatus.AVAILABLE, YouxiStateDict.status(0, dict))
    }

    @Test
    fun `backend workStateName wins over dictionary`() {
        val d = device(state = 0, workStateName = "设备在线")
        assertEquals("设备在线", d.stateLabel(YouxiStateDict.defaults))
        assertEquals(YouxiDeviceStatus.AVAILABLE, d.status(YouxiStateDict.defaults))
    }

    @Test
    fun `dictionary parsing tolerates junk rows`() {
        val rows = listOf(
            "可用" to "0",
            " 工作中 " to " 11 ",
            "" to "12",
            "坏行" to "不是数字",
            "重复" to "0",
        )
        val parsed = YouxiStateDict.parseDictionary(rows)
        assertEquals("可用", parsed[0])
        assertEquals("工作中", parsed[11])
        // 空名与非法码跳过；同码位保留第一次出现的文案。
        assertFalse(parsed.containsKey(12))
        assertEquals(2, parsed.size)
        // 空表原样返回，由上层决定是否回退内置表。
        assertTrue(YouxiStateDict.parseDictionary(emptyList()).isEmpty())
    }

    @Test
    fun `parseCode is lenient about numeric strings`() {
        assertEquals(11, YouxiStateDict.parseCode("11"))
        assertEquals(11, YouxiStateDict.parseCode(" 11 "))
        assertEquals(null, YouxiStateDict.parseCode(""))
        assertEquals(null, YouxiStateDict.parseCode("可用"))
    }

    @Test
    fun `snapshot counts devices by status`() {
        val dict = YouxiStateDict.defaults
        val snapshot = YouxiDeviceSnapshot(
            deviceType = YouxiDeviceType.WASHER,
            devicesStatus = YouxiLoadStatus.LOADED,
            devices = listOf(device(0), device(0), device(11), device(20), device(35)),
            states = dict,
        )
        assertEquals(2, snapshot.countOf(YouxiDeviceStatus.AVAILABLE))
        assertEquals(1, snapshot.countOf(YouxiDeviceStatus.IN_USE))
        assertEquals(1, snapshot.countOf(YouxiDeviceStatus.FAULT))
        assertEquals(1, snapshot.countOf(YouxiDeviceStatus.CLEANING))
        assertFalse(snapshot.isBusy)
    }

    @Test
    fun `device type labels`() {
        assertEquals("洗衣机", YouxiDeviceType.label(1))
        assertEquals("烘干机", YouxiDeviceType.label(2))
        assertTrue(YouxiDeviceType.label(9).contains("9"))
    }
}
