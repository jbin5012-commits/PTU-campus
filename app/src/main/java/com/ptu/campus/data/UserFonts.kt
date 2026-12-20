package com.ptu.campus.data

import android.content.Context
import java.io.File

/**
 * 用户导入字体的私有目录管理。
 *
 * 目录：`filesDir/fonts/`，文件名一律是 `<id>.ttf|.otf`（见 [FontImportRules.fileNameFor]），
 * 用户原始文件名只作为展示名保存在 [UserFont.label] 里，永不参与路径拼接。
 */
object UserFonts {
    const val DIR_NAME = "fonts"
    private const val TMP_PREFIX = "import_tmp_"
    private const val TMP_SUFFIX = ".part"

    fun dir(ctx: Context): File {
        val d = File(ctx.filesDir, DIR_NAME)
        if (!d.isDirectory) runCatching { d.mkdirs() }
        return d
    }

    /** 安全解析字体文件；文件名不合法（历史脏数据 / 手工改过备份）时返回 null。 */
    fun fileFor(ctx: Context, font: UserFont): File? {
        if (!FontImportRules.isSafeFileName(font.fileName)) return null
        return File(dir(ctx), font.fileName)
    }

    fun exists(ctx: Context, font: UserFont): Boolean =
        runCatching { fileFor(ctx, font)?.isFile == true }.getOrDefault(false)

    fun delete(ctx: Context, font: UserFont): Boolean {
        val f = fileFor(ctx, font) ?: return false
        return runCatching { !f.exists() || f.delete() }.getOrDefault(false)
    }

    fun totalBytes(ctx: Context, fonts: List<UserFont>): Long =
        fonts.sumOf { f -> runCatching { fileFor(ctx, f)?.length() ?: 0L }.getOrDefault(0L) }

    /** 清掉导入中断留下的半成品临时文件。 */
    fun cleanupTemps(ctx: Context): Int {
        val d = dir(ctx)
        val stale = d.listFiles()?.filter { it.isFile && it.name.startsWith(TMP_PREFIX) } ?: return 0
        var n = 0
        stale.forEach { if (runCatching { it.delete() }.getOrDefault(false)) n++ }
        return n
    }

    /** 删除元数据里已不存在的孤儿文件，避免私有目录越积越大。 */
    fun pruneOrphans(ctx: Context, fonts: List<UserFont>): Int {
        val keep = fonts.map { it.fileName }.toSet()
        val files = dir(ctx).listFiles()?.filter { it.isFile } ?: return 0
        var n = 0
        files.forEach { f ->
            if (f.name.startsWith(TMP_PREFIX)) return@forEach
            if (f.name !in keep && runCatching { f.delete() }.getOrDefault(false)) n++
        }
        return n
    }

    /** 导入过程中使用的临时文件（同一目录保证 rename 是原子的）。 */
    fun newTempFile(ctx: Context): File =
        File(dir(ctx), "$TMP_PREFIX${System.nanoTime()}$TMP_SUFFIX")

    /** 把 [fonts] 里文件已丢失的记录剔除，返回 (保留, 被剔除)。 */
    fun splitMissing(ctx: Context, fonts: List<UserFont>): Pair<List<UserFont>, List<UserFont>> {
        val ok = ArrayList<UserFont>(fonts.size)
        val missing = ArrayList<UserFont>()
        fonts.forEach { if (exists(ctx, it)) ok += it else missing += it }
        return ok to missing
    }
}
