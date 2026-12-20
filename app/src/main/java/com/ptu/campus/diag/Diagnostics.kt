package com.ptu.campus.diag

import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.ptu.campus.BuildConfig
import com.ptu.campus.data.AppData
import com.ptu.campus.data.FontStyle
import com.ptu.campus.data.Repository
import com.ptu.campus.ui.FontCatalog
import com.ptu.campus.sync.RealtimeSync
import com.ptu.campus.sync.SyncHealth
import com.ptu.campus.sync.SyncHealthEntry
import com.ptu.campus.sync.SyncScheduler
import com.ptu.campus.ui.SyncHealthLookup
import com.ptu.campus.util.CrashLog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 一键反馈诊断：生成可复制的**脱敏**诊断文本。
 *
 * 只输出「能帮助定位问题、但不指向具体个人」的字段：
 * 版本 / 系统 / 机型 / 各模块登录与同步状态 / 最近异常类型与时间 / 通知权限 /
 * 后台同步开关 / 字体来源。绝不包含账号、密码、验证码、Cookie、Token、手机号、
 * 学号、宿舍、设备编码、取件码、定位或完整接口响应；字体只报来源与数量，不报路径。
 *
 * 全部内容在本机生成，不自动上传、不自动发送。
 */
object Diagnostics {

    /** 单个模块在诊断文本里的一行。 */
    data class ModuleLine(
        val title: String,
        val login: String,
        val status: String,
        val lastSuccess: String,
        val lastAttempt: String,
        val error: String = "",
    )

    data class Input(
        val versionName: String = "",
        val versionCode: Int = 0,
        val androidRelease: String = "",
        val sdk: Int = 0,
        val manufacturer: String = "",
        val model: String = "",
        val modules: List<ModuleLine> = emptyList(),
        val notifications: String = "未知",
        val autoSync: String = "未知",
        val realtimeSync: String = "未知",
        val fontSource: String = "未知",
        /** 本地数据自愈结果；只写状态，不写文件路径或内容。 */
        val storage: String = "未知",
        val crash: String = "",
        val at: Long = System.currentTimeMillis(),
    )

    private const val DISCLAIMER =
        "本诊断由 App 在本机生成，仅包含上面这些字段：不含账号、密码、验证码、Cookie、Token、" +
            "手机号、学号、宿舍、设备编码、取件码、定位或接口响应全文。"

    // ---- 脱敏 ----
    private val PHONE = Regex("1[3-9]\\d{9}")
    private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val BEARER = Regex("(?i)bearer\\s+[A-Za-z0-9._\\-+/=]+")
    private val SECRET_KV = Regex(
        "(?i)(token|cookie|session|sessionid|ticket|sid|sign|authorization|password|pwd|passwd|secret|key|code|jwt)" +
            "\\s*[=:]\\s*[^\\s,;&\\]\\[]+",
    )
    private val BLOB = Regex("[A-Za-z0-9+/=_-]{28,}")

    /**
     * 兜底脱敏：即使上层某天不小心带了敏感串进来，也不会被复制出去。
     * 对多行文本逐行处理（不只看首行）。
     */
    fun scrub(text: String): String {
        if (text.isEmpty()) return ""
        return text.lineSequence().joinToString("\n") { raw ->
            var s = raw
            s = BEARER.replace(s, "Bearer ***")
            s = PHONE.replace(s, "1**********")
            s = EMAIL.replace(s, "***")
            s = SECRET_KV.replace(s) { m ->
                val key = m.value.substringBefore('=').substringBefore(':').trim()
                "$key=***"
            }
            s = BLOB.replace(s, "***")
            s
        }
    }

    /** 渲染诊断文本；纯函数，单测直接调用。 */
    fun render(input: Input, zone: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")): String {
        val sb = StringBuilder()
        sb.appendLine("PTU Campus 反馈诊断")
        sb.appendLine("生成时间：${time(input.at, "yyyy-MM-dd HH:mm", zone)}（${zone.id}）")
        sb.appendLine()
        sb.appendLine("【应用】")
        sb.appendLine("版本：${input.versionName} (${input.versionCode})")
        sb.appendLine("系统：Android ${input.androidRelease} (SDK ${input.sdk})")
        sb.appendLine("机型：${input.manufacturer} ${input.model}".trim())
        sb.appendLine()
        sb.appendLine("【同步状态】")
        if (input.modules.isEmpty()) {
            sb.appendLine("（暂无记录）")
        } else {
            input.modules.forEach { m ->
                val tail = buildString {
                    append("登录=").append(m.login)
                    append(" · 状态=").append(m.status)
                    append(" · 最后成功=").append(m.lastSuccess)
                    append(" · 最后尝试=").append(m.lastAttempt)
                    if (m.error.isNotBlank()) append(" · 原因=").append(m.error)
                }
                sb.appendLine("${m.title}：$tail")
            }
        }
        sb.appendLine()
        sb.appendLine("【设置】")
        sb.appendLine("通知权限：${input.notifications}")
        sb.appendLine("自动同步：${input.autoSync}")
        sb.appendLine("实时同步：${input.realtimeSync}")
        sb.appendLine("当前字体：${input.fontSource}")
        sb.appendLine("本地数据：${input.storage}")
        sb.appendLine()
        sb.appendLine("【最近异常】")
        sb.appendLine(if (input.crash.isBlank()) "最近崩溃：无" else "最近崩溃：${input.crash}")
        sb.appendLine()
        sb.appendLine(DISCLAIMER)
        return scrub(sb.toString().trimEnd())
    }

    /** 读本机信息并组装 [Input]（IO：读 SharedPreferences / Cookie 由调用方先取好）。 */
    fun collect(
        ctx: Context,
        data: AppData,
        pangguaiLoggedIn: Boolean,
        zhsLogged: Boolean?,
        at: Long = System.currentTimeMillis(),
    ): Input {
        val entries = runCatching { SyncHealth.snapshot(ctx) }.getOrDefault(emptyMap())
        val lines = SyncHealth.modules.map { module ->
            val entry = entries[module.id]
            val logged = SyncHealthLookup.loginState(module.id, data, pangguaiLoggedIn, zhsLogged)
            // 登录态优先于历史记录：退出登录后不应再显示上次的「正常」
            val status = SyncHealthLookup.resolve(logged, entry)
            ModuleLine(
                title = module.title,
                login = SyncHealthLookup.loginLabel(logged),
                status = status.label,
                lastSuccess = label(entry?.lastSuccessAt ?: 0L),
                lastAttempt = label(entry?.lastAttemptAt ?: 0L),
                // 只在确实需要关注时给出原因，正常模块不刷屏
                error = if (status.needsAttention) entry?.lastError.orEmpty() else "",
            )
        }
        return Input(
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            sdk = Build.VERSION.SDK_INT,
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            modules = lines,
            notifications = notificationText(ctx),
            autoSync = if (runCatching { SyncScheduler.isEnabled(ctx) }.getOrDefault(false)) {
                "已开启（每 ${runCatching { SyncScheduler.intervalHours(ctx) }.getOrDefault(2)} 小时）"
            } else {
                "已关闭"
            },
            realtimeSync = if (runCatching { RealtimeSync.isEnabled(ctx) }.getOrDefault(false)) {
                "已开启（每 ${runCatching { RealtimeSync.intervalSec(ctx) }.getOrDefault(60)} 秒）"
            } else {
                "已关闭"
            },
            fontSource = fontSource(data),
            storage = Repository.LAST_RECOVERY ?: "正常（未发生自愈）",
            crash = crashSummary(ctx),
            at = at,
        )
    }

    /** 字体只报来源，不报文件名 / 路径。 */
    fun fontSource(data: AppData): String = when {
        FontStyle.isUser(data.fontStyle) -> "用户导入（本机共 ${data.userFonts.size} 款）"
        data.fontStyle == FontStyle.DEFAULT -> "系统字体（默认）"
        else -> "系统字体（${FontCatalog.displayName(data.fontStyle)})"
    }

    /** 最近一次崩溃只保留异常类型与时间，堆栈、路径、消息一律丢弃。 */
    fun crashSummary(ctx: Context): String = CrashLog.summarize(CrashLog.latestText(ctx))

    private fun notificationText(ctx: Context): String {
        val granted = if (Build.VERSION.SDK_INT >= 33) {
            ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val enabled = runCatching {
            ctx.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() ?: true
        }.getOrDefault(true)
        return when {
            !granted -> "未授予通知权限"
            !enabled -> "已关闭（系统设置中屏蔽）"
            else -> "已开启"
        }
    }

    private fun label(at: Long): String = if (at <= 0L) "—" else time(at, "MM-dd HH:mm")

    private fun time(at: Long, pattern: String, zone: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")): String =
        SimpleDateFormat(pattern, Locale.CHINA).apply { timeZone = zone }.format(Date(at))
}
