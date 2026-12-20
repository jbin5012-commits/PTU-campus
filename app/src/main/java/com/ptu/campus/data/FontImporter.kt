package com.ptu.campus.data

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import java.io.File
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** 导入结果。失败时 [Failure.reason] 是可以直接展示给用户的中文原因。 */
sealed class FontImportResult {
    data class Success(
        val font: UserFont,
        val typeface: Typeface,
        val coverage: Double,
    ) : FontImportResult()

    data class Failure(val reason: String) : FontImportResult()
}

/**
 * 用户字体导入：SAF Uri → 私有目录副本 → 真实解析 → 中文覆盖检查 → 原子改名。
 *
 * 设计要点：
 *  - 只读取一次输入流，边读边限长（[FontImportRules.MAX_BYTES]），超限立刻中断并清理；
 *  - 解析在独立线程执行并带超时，畸形字体不会把界面/启动流程拖死；
 *  - 目标文件名由本应用生成（`<id>.<ext>`），不拼接用户原始文件名；
 *  - 任何失败都会删除半成品临时文件，私有目录不留垃圾。
 */
object FontImporter {
    private const val TAG = "PTU_FONT_IMPORT"
    private const val PARSE_TIMEOUT_MS = 8_000L
    private const val HEADER_BYTES = 64
    private const val COPY_BUFFER = 64 * 1024
    private const val PROGRESS_STEP = 512 * 1024

    /** 供内部中断流程使用的受检失败。 */
    private class Reject(message: String) : Exception(message)

    /**
     * @param existing 当前已保存的用户字体（用于数量上限与 id 去重）
     * @param onProgress 已复制的字节数（在调用线程回调，调用方自行切线程更新 UI）
     */
    fun import(
        ctx: Context,
        uri: Uri,
        existing: List<UserFont>,
        now: Long = System.currentTimeMillis(),
        onProgress: ((Long) -> Unit)? = null,
    ): FontImportResult {
        if (existing.size >= FontImportRules.MAX_FONTS) {
            return FontImportResult.Failure("最多保存 ${FontImportRules.MAX_FONTS} 款导入字体，请先删除一款再导入")
        }
        val (rawName, declaredSize) = queryNameAndSize(ctx, uri)
        val ext = FontImportRules.extensionOf(rawName)
        FontImportRules.unsupportedMessage(ext)?.let { return FontImportResult.Failure(it) }
        if (declaredSize > FontImportRules.MAX_BYTES) {
            return FontImportResult.Failure("字体文件超过 ${FontImportRules.MAX_BYTES / 1048576} MB 上限，请换一款更小的字体")
        }

        UserFonts.cleanupTemps(ctx)
        val tmp = UserFonts.newTempFile(ctx)
        var target: File? = null
        try {
            val copied = copyCapped(ctx, uri, tmp, onProgress)
            val format = resolveFormat(tmp, ext, copied)
            val typeface = parseWithTimeout(tmp)
            val coverage = cjkCoverage(typeface)
            FontImportRules.cjkShortageMessage(coverage)?.let { throw Reject(it) }

            var id = FontImportRules.newId(now, existing.size)
            var salt = existing.size
            while (existing.any { it.id == id }) {
                salt++
                id = FontImportRules.newId(now, salt)
            }
            val fileName = FontImportRules.fileNameFor(id, format)
            target = File(UserFonts.dir(ctx), fileName)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            val font = UserFont(
                id = id,
                label = FontImportRules.sanitizeLabel(rawName, rawName, "导入字体"),
                fileName = fileName,
                format = format,
                sizeBytes = target.length(),
                addedAt = now,
            )
            UserFonts.pruneOrphans(ctx, existing + font)
            return FontImportResult.Success(font, typeface, coverage)
        } catch (r: Reject) {
            runCatching { target?.delete() }
            return FontImportResult.Failure(r.message ?: "导入失败")
        } catch (t: Throwable) {
            Log.w(TAG, "import failed: ${t.javaClass.simpleName}")
            runCatching { target?.delete() }
            return FontImportResult.Failure("导入失败：${t.javaClass.simpleName}")
        } finally {
            runCatching { if (tmp.exists()) tmp.delete() }
        }
    }

    /** 校验一个已经在私有目录里的字体文件（启动自检 / 恢复备份后使用）。 */
    fun validate(file: File): Boolean = runCatching {
        val tf = parseWithTimeout(file)
        cjkCoverage(tf) >= FontImportRules.MIN_CJK_COVERAGE
    }.getOrDefault(false)

    /** 把文件读进临时文件，边读边限长；返回实际字节数。 */
    private fun copyCapped(
        ctx: Context,
        uri: Uri,
        tmp: File,
        onProgress: ((Long) -> Unit)?,
    ): Long {
        val input = runCatching { ctx.contentResolver.openInputStream(uri) }.getOrNull()
            ?: throw Reject("无法读取所选文件，请重新选择")
        var total = 0L
        var nextReport = PROGRESS_STEP.toLong()
        input.use { ins ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(COPY_BUFFER)
                while (true) {
                    val n = try {
                        ins.read(buf)
                    } catch (e: Throwable) {
                        throw Reject("读取所选文件时出错，请重新选择")
                    }
                    if (n <= 0) break
                    total += n
                    if (total > FontImportRules.MAX_BYTES) {
                        throw Reject("字体文件超过 ${FontImportRules.MAX_BYTES / 1048576} MB 上限")
                    }
                    out.write(buf, 0, n)
                    if (total >= nextReport) {
                        nextReport = total + PROGRESS_STEP
                        runCatching { onProgress?.invoke(total) }
                    }
                }
            }
        }
        if (total <= 0L) throw Reject("所选文件是空的")
        onProgress?.let { runCatching { it(total) } }
        return total
    }

    /** 以后缀和文件头综合判断格式；都判断不出来就拒绝。 */
    private fun resolveFormat(file: File, ext: String, copied: Long): String {
        val header = ByteArray(HEADER_BYTES)
        val n = runCatching { file.inputStream().use { it.read(header) } }.getOrDefault(0)
        val sniffed = FontImportRules.sniffFormat(header, n)
        FontImportRules.unsupportedMessage(sniffed.orEmpty())?.let { throw Reject(it) }
        return when {
            sniffed == "ttf" || sniffed == "otf" -> sniffed
            ext in FontImportRules.SUPPORTED -> ext
            else -> throw Reject("无法识别的字体文件（${copied / 1024} KB），请确认是 .ttf 或 .otf")
        }
    }

    /** 解析字体，带超时；失败抛 [Reject]。 */
    private fun parseWithTimeout(file: File): Typeface {
        val task = FutureTask { Typeface.createFromFile(file) }
        val thread = Thread(task, "ptu-font-parse").apply { isDaemon = true }
        return try {
            thread.start()
            task.get(PARSE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                ?: throw Reject("字体文件解析为空，已回退默认字体")
        } catch (e: TimeoutException) {
            task.cancel(true)
            throw Reject("字体解析超时（文件可能已损坏），已回退默认字体")
        } catch (e: ExecutionException) {
            throw Reject("字体文件无法解析（${e.cause?.javaClass?.simpleName ?: "格式不支持"}），已回退默认字体")
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw Reject("导入被中断，请重试")
        }
    }

    private fun cjkCoverage(tf: Typeface): Double {
        val paint = Paint()
        paint.typeface = tf
        paint.textSize = 32f
        return FontImportRules.cjkCoverage { c ->
            runCatching { paint.hasGlyph(c.toString()) }.getOrDefault(false)
        }
    }

    private fun queryNameAndSize(ctx: Context, uri: Uri): Pair<String?, Long> {
        return try {
            ctx.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null, null, null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    val name = if (ni >= 0) c.getString(ni) else null
                    val size = if (si >= 0 && !c.isNull(si)) c.getLong(si) else -1L
                    name to size
                } else null to -1L
            } ?: (null to -1L)
        } catch (t: Throwable) {
            null to -1L
        }
    }
}
