package com.ptu.campus

import com.ptu.campus.data.AppData
import com.ptu.campus.data.Assignment
import com.ptu.campus.data.Backup
import com.ptu.campus.data.Codec
import com.ptu.campus.data.Course
import com.ptu.campus.data.Exam
import com.ptu.campus.data.HotWaterInfo
import com.ptu.campus.data.IdentityInfo
import com.ptu.campus.data.NetConfig
import com.ptu.campus.data.Parcel
import com.ptu.campus.data.UserFont
import com.ptu.campus.data.WanxiaoAuth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 备份脱敏与导入校验。
 * 关键约束：备份文件里不能出现凭据与个人/设备数据；坏文件必须被拒绝且不破坏现有数据。
 */
class BackupTest {

    private fun fullData() = AppData(
        chaoxingLoggedIn = true,
        cxUser = "13800000000",
        cxPasswordEnc = "cipher-cx",
        jwLoggedIn = true,
        jwUser = "2021000001",
        jwPasswordEnc = "cipher-jw",
        jwPortalUrl = "http://10.0.0.1/a79.htm?wlanuserip=10.31.219.65",
        jwStudentName = "张三",
        jwClassInfo = "计算机 211",
        wanxiaoLoggedIn = true,
        wanxiaoAccount = "15900000000",
        wanxiaoAuth = WanxiaoAuth(token = "token-abc", deviceId = "did-1", phone = "15900000000"),
        net = NetConfig(account = "netuser", passwordEnc = "cipher-net", gateway = "10.0.0.254"),
        identity = IdentityInfo(name = "张三", studentNo = "2021000001", paymentCode = "123456"),
        hotWater = HotWaterInfo(room = "3#401"),
        avatarUri = "content://media/1",
        wallpaperUri = "content://media/2",
        courses = listOf(Course(id = "c1", name = "高等数学", teacher = "李四", room = "A101", weekday = 1, startPeriod = 1, endPeriod = 2)),
        exams = listOf(Exam(id = "e1", name = "高等数学", date = "2026-01-05", start = "09:00", end = "11:00", room = "A101")),
        assignments = listOf(Assignment(id = "a1", subject = "高等数学", title = "习题一", dueAt = 1_800_000_000_000L)),
        parcels = listOf(
            Parcel(
                id = "p1", platform = "淘宝", carrier = "ZTO", tracking = "780000000000",
                status = "PICKUP", station = "菜鸟驿站", pickupCode = "8-2-3301",
            )
        ),
        themeMode = "dark",
        uiStyle = "campus",
        fontStyle = "default",
        userFonts = listOf(UserFont(id = "u1", label = "我的字体", fileName = "u1.ttf", format = "ttf", sizeBytes = 1024, addedAt = 1L)),
        nickname = "阿彬",
        assignmentLeadMinutes = 30,
    )

    @Test
    fun `sanitize drops every credential and login flag`() {
        val clean = Backup.sanitize(fullData())
        assertFalse(clean.chaoxingLoggedIn)
        assertFalse(clean.jwLoggedIn)
        assertFalse(clean.wanxiaoLoggedIn)
        assertEquals("", clean.cxUser)
        assertEquals("", clean.cxPasswordEnc)
        assertEquals("", clean.jwUser)
        assertEquals("", clean.jwPasswordEnc)
        assertEquals("", clean.jwPortalUrl)
        assertEquals("", clean.jwStudentName)
        assertEquals("", clean.jwClassInfo)
        assertEquals("", clean.wanxiaoAccount)
        assertEquals("", clean.wanxiaoAuth.token)
        assertEquals("", clean.wanxiaoAuth.deviceId)
        assertEquals("", clean.wanxiaoAuth.phone)
        assertEquals("", clean.net.account)
        assertEquals("", clean.net.passwordEnc)
        assertEquals("", clean.net.gateway)
    }

    @Test
    fun `sanitize drops identity dorm and pickup codes`() {
        val clean = Backup.sanitize(fullData())
        assertEquals("", clean.identity.name)
        assertEquals("", clean.identity.studentNo)
        assertEquals("", clean.identity.paymentCode)
        assertEquals("", clean.hotWater.room)
        assertEquals("", clean.parcels.single().pickupCode)
        // 包裹本身保留，只是没有取件码
        assertEquals("780000000000", clean.parcels.single().tracking)
        assertEquals("", clean.avatarUri)
        assertEquals("", clean.wallpaperUri)
        assertEquals(null, clean.weather)
    }

    @Test
    fun `sanitize keeps ordinary data`() {
        val clean = Backup.sanitize(fullData())
        assertEquals(1, clean.courses.size)
        assertEquals(1, clean.exams.size)
        assertEquals(1, clean.assignments.size)
        assertEquals("dark", clean.themeMode)
        assertEquals("campus", clean.uiStyle)
        assertEquals("阿彬", clean.nickname)
        assertEquals(30, clean.assignmentLeadMinutes)
        // 字体元数据保留，用户字体文件本身不进备份
        assertEquals(1, clean.userFonts.size)
        assertEquals("default", clean.fontStyle)
    }

    @Test
    fun `exported json never contains secrets`() {
        val text = Backup.exportText(fullData())
        listOf(
            "cipher-cx", "cipher-jw", "cipher-net", "token-abc", "did-1",
            "13800000000", "2021000001", "123456", "3#401", "8-2-3301", "netuser",
        ).forEach { assertFalse("备份里不应出现 $it", text.contains(it)) }
    }

    @Test
    fun `export then import round trips ordinary data`() {
        val original = fullData()
        val result = Backup.parse(Backup.exportText(original))
        assertTrue(result is Backup.Import.Ok)
        val restored = (result as Backup.Import.Ok).data
        assertEquals(original.courses.map { it.id }, restored.courses.map { it.id })
        assertEquals(original.exams.map { it.id }, restored.exams.map { it.id })
        assertEquals(original.themeMode, restored.themeMode)
        assertFalse(restored.jwLoggedIn)
    }

    @Test
    fun `blank and malformed input is rejected`() {
        assertTrue(Backup.parse("") is Backup.Import.Failed)
        assertTrue(Backup.parse("   ") is Backup.Import.Failed)
        assertTrue(Backup.parse("not json") is Backup.Import.Failed)
        assertTrue(Backup.parse("[1,2,3]") is Backup.Import.Failed)
        assertTrue(Backup.parse("{\"schema\":") is Backup.Import.Failed)
    }

    @Test
    fun `future schema is rejected with a readable reason`() {
        val result = Backup.parse("""{"schema":${Backup.SCHEMA + 1},"courses":[]}""")
        assertTrue(result is Backup.Import.Failed)
        assertTrue((result as Backup.Import.Failed).reason.contains("更新版本"))
    }

    @Test
    fun `legacy schema is rejected`() {
        val result = Backup.parse("""{"schema":1,"courses":[]}""")
        assertTrue(result is Backup.Import.Failed)
        assertTrue((result as Backup.Import.Failed).reason.contains("过旧"))
    }

    @Test
    fun `backup without shipped collections is rejected`() {
        val result = Backup.parse("""{"schema":${Backup.SCHEMA},"nickname":"x"}""")
        assertTrue(result is Backup.Import.Failed)
    }

    @Test
    fun `absurd collection size is rejected`() {
        val huge = AppData(courses = (0 until 2001).map { Course(id = "c$it", name = "课$it", weekday = 1, startPeriod = 1, endPeriod = 2) })
        val text = Codec.toJson(huge)
        val result = Backup.parse(text)
        assertTrue(result is Backup.Import.Failed)
        assertTrue((result as Backup.Import.Failed).reason.contains("课表记录异常"))
    }
}
