package com.ptu.campus.util

import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 崩溃日志收集：注册未捕获异常处理器，崩溃时把堆栈、设备信息写入本机文件；
 * 用户在「我的 → 崩溃日志」里可查看 / 复制 / 清空，方便向开发者反馈问题。
 * 纯格式化逻辑与 Android 初始化分离，便于 JVM 单测。
 */
object CrashLog {
    private const val DIRECTORY_NAME = "crashlogs"
    private const val MAX_FILES = 10
    private const val MAX_SIZE = 512L * 1024

    data class Meta(
        val version: String = "",
        val device: String = "",
        val model: String = "",
        val sdk: String = "",
        val manufacturer: String = "",
    )

    /** 生成一条崩溃文本，供测试与实际写盘共用。 */
    fun formatCrash(t: Throwable, meta: Meta = Meta()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).apply {
            timeZone = TimeZone.getTimeZone("Asia/Shanghai")
        }
        val sb = StringBuilder()
        sb.appendLine("==== PTU-Campus 崩溃报告 ====")
        sb.appendLine("时间: ${sdf.format(Date())}")
        sb.appendLine("版本: ${meta.version}")
        sb.appendLine("设备: ${meta.device} ${meta.model} (Android ${meta.sdk})")
        sb.appendLine("APP_VERSION: ${meta.version}")
        sb.appendLine("BOARD: ${meta.device}")
        sb.appendLine("DEVICE: ${meta.model}")
        sb.appendLine("API: ${meta.sdk}")
        sb.appendLine("MANUFACTURER: ${meta.manufacturer}")
        sb.appendLine("============================")
        sb.appendLine()
        sb.appendLine("异常: ${t.javaClass.name}: ${t.message}")
        for (e in t.stackTrace) {
            sb.appendLine("    at $e")
        }
        var cause = t.cause
        while (cause != null) {
            sb.appendLine()
            sb.appendLine("由异常引发: ${cause.javaClass.name}: ${cause.message}")
            for (e in cause.stackTrace) {
                sb.appendLine("    at $e")
            }
            cause = cause.cause
        }
        return sb.toString()
    }

    private var previous: Thread.UncaughtExceptionHandler? = null

    /** 在 Application 启动时调用：安装全局未捕获异常处理器（只安装一次）。 */
    @Synchronized
    fun install(context: android.content.Context, meta: Meta) {
        if (previous != null) return
        val dir = File(context.filesDir, DIRECTORY_NAME).apply { if (!exists()) mkdirs() }
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        previous = prev
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                write(dir, formatCrash(throwable, meta))
            } catch (_: Throwable) {
                // 记录失败时不能再抛异常，否则会二次崩溃
            }
            // 交还给原处理器：保持系统默认的崩溃对话框 / 进程退出行为
            prev?.uncaughtException(thread, throwable)
        }
    }

    /** 记录一条非致命异常（同步失败、解析异常等），避免用户只看到“加载失败”而无详情。 */
    @Synchronized
    fun record(context: android.content.Context, meta: Meta, t: Throwable, label: String = "") {
        try {
            val dir = File(context.filesDir, DIRECTORY_NAME).apply { if (!exists()) mkdirs() }
            val text = if (label.isBlank()) formatCrash(t, meta) else "==== $label ====\n\n" + formatCrash(t, meta)
            write(dir, text)
        } catch (_: Throwable) {
            // 日志写入失败不向上抛
        }
    }

    private fun write(dir: File, text: String) {
        val file = File(dir, "crash-${System.currentTimeMillis()}.txt")
        FileOutputStream(file).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        trimOld(dir)
    }

    private fun trimOld(dir: File) {
        val files = dir.listFiles { f -> f.isFile && f.name.startsWith("crash-") && f.name.endsWith(".txt") }
            ?.sortedByDescending { it.lastModified() } ?: return
        val total = files.sumOf { it.length() }
        if (files.size > MAX_FILES || total > MAX_SIZE) {
            for (f in files.drop(MAX_FILES - 1)) {
                runCatching { f.delete() }
            }
        }
    }

    /** 读取全部崩溃日志（新的在前），供界面复制。 */
    fun readAll(context: android.content.Context): String {
        val dir = File(context.filesDir, DIRECTORY_NAME)
        val files = dir.listFiles { f -> f.isFile && f.name.startsWith("crash-") && f.name.endsWith(".txt") }
            ?.sortedByDescending { it.lastModified() } ?: return ""
        return files.joinToString("\n\n") { f -> f.readText(Charsets.UTF_8) }
    }

    fun clear(context: android.content.Context): Int {
        val dir = File(context.filesDir, DIRECTORY_NAME)
        val files = dir.listFiles { f -> f.isFile && f.name.startsWith("crash-") && f.name.endsWith(".txt") } ?: return 0
        var n = 0
        files.forEach { if (it.delete()) n++ }
        return n
    }

    fun crashFileCount(context: android.content.Context): Int =
        File(context.filesDir, DIRECTORY_NAME)
            .listFiles { f -> f.isFile && f.name.startsWith("crash-") && f.name.endsWith(".txt") }
            ?.size ?: 0

    /** 最近一份崩溃文本（新的在前）；读不到返回 null。 */
    fun latestText(context: android.content.Context): String? {
        val newest = File(context.filesDir, DIRECTORY_NAME)
            .listFiles { f -> f.isFile && f.name.startsWith("crash-") && f.name.endsWith(".txt") }
            ?.maxByOrNull { it.lastModified() } ?: return null
        return runCatching { newest.readText(Charsets.UTF_8) }.getOrNull()
    }

    /**
     * 只抽取「异常类型 + 发生时间」，用于反馈诊断的脱敏摘要。
     *
     * 堆栈、包路径、异常消息一律丢弃——消息里可能带账号、URL 查询参数或接口返回片段。
     */
    fun summarize(text: String?): String {
        if (text.isNullOrBlank()) return ""
        var time = ""
        var kind = ""
        text.lineSequence().forEach { line ->
            val l = line.trim()
            if (time.isEmpty() && l.startsWith("时间:")) time = l.removePrefix("时间:").trim()
            if (kind.isEmpty() && l.startsWith("异常:")) {
                val raw = l.removePrefix("异常:").trim()
                val cls = raw.substringBefore(':').trim()
                kind = (if (cls.isBlank()) raw else cls).substringAfterLast('.').take(80)
            }
        }
        if (kind.isEmpty()) return ""
        return if (time.isBlank()) kind else "$kind（$time）"
    }
}
