package com.ptu.campus

import com.ptu.campus.net.CloudPayClient
import com.ptu.campus.util.CrashLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 崩溃日志格式化与云缴费收银台深链的纯逻辑单测（不触网、不依赖 Android 运行时）。
 */
class CrashLogAndPayTest {

    @Test
    fun `format crash includes exception class message and stack trace`() {
        val t = IllegalStateException("数据库连接失败")
        t.stackTrace = arrayOf(
            java.lang.StackTraceElement("com.ptu.campus.net.SyncManager", "run", "SyncManager.kt", 120),
            java.lang.StackTraceElement("com.ptu.campus.net.SyncManager", "invoke", "SyncManager.kt", 140),
        )
        val meta = CrashLog.Meta(version = "1.2.0", device = "sargo", model = "Pixel", sdk = "35", manufacturer = "Google")
        val text = CrashLog.formatCrash(t, meta)
        assertTrue(text.contains("PTU-Campus 崩溃报告"))
        assertTrue(text.contains("1.2.0"))
        assertTrue(text.contains("sargo Pixel (Android 35)"))
        assertTrue(text.contains("java.lang.IllegalStateException: 数据库连接失败"))
        assertTrue(text.contains("at com.ptu.campus.net.SyncManager.run(SyncManager.kt:120)"))
        assertTrue(text.contains("at com.ptu.campus.net.SyncManager.invoke(SyncManager.kt:140)"))
    }

    @Test
    fun `format crash chains underlying cause with cause section`() {
        val cause = java.io.IOException("网络不可用")
        cause.stackTrace = arrayOf(java.lang.StackTraceElement("com.ptu.campus.net.WanxiaoClient", "get", "WanxiaoClient.kt", 88))
        val t = IllegalStateException("同步失败")
        t.initCause(cause)
        t.stackTrace = arrayOf(java.lang.StackTraceElement("com.ptu.campus.sync.AutoSync", "run", "AutoSync.kt", 300))
        val text = CrashLog.formatCrash(t)
        assertTrue(text.contains("由异常引发: java.io.IOException: 网络不可用"))
        assertTrue(text.contains("at com.ptu.campus.net.WanxiaoClient.get(WanxiaoClient.kt:88)"))
    }

    @Test
    fun `crash meta defaults are safe for null-ish fields`() {
        val meta = CrashLog.Meta()
        assertEquals("", meta.version)
        assertEquals("", meta.sdk)
    }

    @Test
    fun `cash desk deep link encodes cash desk data and is a valid wanxiao scheme`() {
        val data = "a=1&b=中#x"
        val link = CloudPayClient.cashDeskDeepLink(data)
        assertNotNull(link)
        assertTrue(link.startsWith("wanxiao://17wanxiao.com?page=payway"))
        assertTrue(link.contains("data="))
        // 深链参数需做百分号编码，不能保留裸 # 截断
        assertTrue(!link.contains("#"))
        assertTrue(link.contains(CloudPayClient.encodeURIComponent(data)))
    }

    @Test
    fun `encode uri component percent-encodes special characters`() {
        assertEquals("a%20b", CloudPayClient.encodeURIComponent("a b"))
        assertEquals("%E4%B8%AD%E6%96%87", CloudPayClient.encodeURIComponent("中文"))
        assertEquals("%23", CloudPayClient.encodeURIComponent("#"))
        assertEquals("%26", CloudPayClient.encodeURIComponent("&"))
    }
}
