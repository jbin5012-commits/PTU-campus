package com.ptu.campus

import com.ptu.campus.util.InstallStatsId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 匿名安装统计的本地逻辑：ID 生成与格式校验。
 *
 * 只测不依赖 Android 框架的纯函数；持久化与上报闸门由 build 期代码保证，
 * JVM 单测里不碰 SharedPreferences（本工程没有 Robolectric 依赖）。
 */
class InstallStatsTest {

    private val serverPattern = Regex("^[A-Za-z0-9_-]{16,64}$")

    @Test
    fun `install id is 32 lowercase hex chars`() {
        val id = InstallStatsId.generate()
        assertEquals(32, id.length)
        assertTrue("应为 32 位十六进制：$id", id.matches(Regex("^[0-9a-f]{32}$")))
        assertTrue("必须满足服务端 ^[A-Za-z0-9_-]{16,64}$", serverPattern.matches(id))
    }

    @Test
    fun `install id is not repeated across draws`() {
        val ids = (1..128).map { InstallStatsId.generate() }.toSet()
        assertEquals("128 次随机取值不应撞车", 128, ids.size)
    }

    @Test
    fun `isValid accepts generated ids`() {
        repeat(32) { assertTrue(InstallStatsId.isValid(InstallStatsId.generate())) }
    }

    @Test
    fun `isValid rejects malformed values`() {
        assertTrue(InstallStatsId.isValid("0123456789abcdef0123456789abcdef"))
        assertTrue(InstallStatsId.isValid("A_b-0123456789abcdef"))
        assertNotEquals(true, InstallStatsId.isValid("abc"))            // 太短
        assertNotEquals(true, InstallStatsId.isValid("bad id with space"))
        assertNotEquals(true, InstallStatsId.isValid("中文安装标识啊啊啊啊啊啊啊"))
        assertNotEquals(true, InstallStatsId.isValid(""))
        assertNotEquals(true, InstallStatsId.isValid("a".repeat(65)))   // 太长
    }
}
