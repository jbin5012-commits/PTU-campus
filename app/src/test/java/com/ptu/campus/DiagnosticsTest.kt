package com.ptu.campus

import com.ptu.campus.data.AppData
import com.ptu.campus.diag.Diagnostics
import com.ptu.campus.util.CrashLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 反馈诊断：脱敏、渲染字段、崩溃摘要。 */
class DiagnosticsTest {

    private fun sample() = Diagnostics.Input(
        versionName = "1.7.0", versionCode = 127,
        androidRelease = "14", sdk = 34,
        manufacturer = "Xiaomi", model = "22081212C",
        modules = listOf(
            Diagnostics.ModuleLine("学习通", "已登录", "正常", "12-20 17:00", "12-20 17:00"),
            Diagnostics.ModuleLine("正方教务", "未登录", "未登录", "—", "12-20 16:00", "登录已过期，请重新登录"),
        ),
        notifications = "已开启",
        autoSync = "已开启（每 2 小时）",
        realtimeSync = "已关闭",
        fontSource = "系统字体（默认）",
        crash = "IllegalStateException（2026-12-20 17:55:00）",
        at = 1_766_000_000_000L,
    )

    @Test
    fun renderKeepsTheFieldsTheUserNeeds() {
        val text = Diagnostics.render(sample())
        assertTrue(text.contains("1.7.0 (127)"))
        assertTrue(text.contains("Android 14 (SDK 34)"))
        assertTrue(text.contains("学习通：登录=已登录"))
        assertTrue(text.contains("状态=正常"))
        // 只有需要关注的模块才带原因，正常模块不刷屏
        assertTrue(text.contains("原因=登录已过期"))
        assertTrue(text.contains("自动同步：已开启（每 2 小时）"))
        assertTrue(text.contains("当前字体：系统字体（默认）"))
        assertTrue(text.contains("最近崩溃：IllegalStateException"))
        assertTrue(text.contains("不含账号、密码"))
    }

    @Test
    fun scrubRemovesEverySensitivePattern() {
        val raw = """
            token=abc123def456
            Cookie: SESSION=deadbeefdeadbeef
            Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig
            手机 13812345678 邮箱 a.b@example.com
            长票据 abcdefghijklmnopqrstuvwxyz0123456789
            验证码 code=123456
        """.trimIndent()
        val out = Diagnostics.scrub(raw)
        assertTrue(out.contains("13812345678").not())
        assertTrue(out.contains("a.b@example.com").not())
        assertTrue(out.contains("deadbeefdeadbeef").not())
        assertTrue(out.contains("eyJhbGciOiJIUzI1NiJ9").not())
        assertTrue(out.contains("123456").not())
        assertTrue(out.contains("abcdefghijklmnopqrstuvwxyz0123456789").not())
        // 多行都要处理，不能只看首行
        assertTrue(out.contains("Cookie=***"))
    }

    @Test
    fun fullReportNeverLeaksCredentialsEvenIfPassedIn() {
        val dirty = sample().copy(
            modules = listOf(
                Diagnostics.ModuleLine(
                    "学习通", "已登录", "同步失败", "12-20 17:00", "12-20 18:00",
                    "POST 失败 token=abcd1234efgh 手机 13900001111",
                ),
            ),
        )
        val text = Diagnostics.render(dirty)
        assertTrue(text.contains("13900001111").not())
        assertTrue(text.contains("abcd1234efgh").not())
    }

    @Test
    fun fontSourceNeverExposesPaths() {
        assertEquals("系统字体（默认）", Diagnostics.fontSource(AppData()))
        // 用户字体只报数量，不含文件名 / 目录
        val user = Diagnostics.fontSource(AppData().copy(fontStyle = "user:fabc123"))
        assertTrue(user.startsWith("用户导入"))
        assertTrue(user.contains("/").not())
        assertTrue(user.contains(".ttf").not())
    }

    @Test
    fun crashSummaryKeepsOnlyTypeAndTime() {
        val text = """
            ==== PTU-Campus 崩溃报告 ====
            时间: 2026-12-20 17:55:00
            版本: 1.7.0
            设备: board model (Android 34)
            异常: java.lang.IllegalStateException: 用户 13812345678 的 token=abc
                at com.ptu.campus.SomeClass.run(SomeClass.kt:42)
        """.trimIndent()
        val summary = CrashLog.summarize(text)
        assertEquals("IllegalStateException（2026-12-20 17:55:00）", summary)
        assertTrue(summary.contains("13812345678").not())
        assertTrue(summary.contains("SomeClass").not())
        assertEquals("", CrashLog.summarize(null))
        assertEquals("", CrashLog.summarize("没有任何异常行"))
    }
}
