package com.ptu.campus.data

import android.content.Context
import android.util.Log

/**
 * 启动自检：保证「已选字体一定可用」。
 *
 * 覆盖的异常场景：
 *  - 升级后 `fontStyle` 仍是已删除的随包字体 id（由 [FontStyle.normalize] 兜底，这里再落盘一次）；
 *  - 用户字体文件被清理工具/系统迁移删掉；
 *  - 用户字体文件被截断、只剩 0 字节或文件头已损坏；
 *  - 私有目录里残留导入中断的半成品与没有元数据的孤儿文件。
 *
 * 只做「文件存在 + 头部可识别」级别的廉价检查（不解析字体，避免拖慢启动）；
 * 真正选中的字体在渲染时由 Compose 异步加载，失败会回退系统字体。
 * 任何异常都被吞掉并保留原有数据，绝不因字体问题清库。
 */
object FontRepair {
    private const val TAG = "PTU_FONT_REPAIR"

    /** @return 是否有数据被修正。 */
    fun run(ctx: Context, repo: Repository): Boolean {
        return try {
            var changed = false
            UserFonts.cleanupTemps(ctx)
            val data = repo.load()
            val (alive, missing) = UserFonts.splitMissing(ctx, data.userFonts)
            var fonts = alive
            if (missing.isNotEmpty()) {
                changed = true
                Log.i(TAG, "drop ${missing.size} user font(s) whose file is gone")
            }
            val healthy = fonts.filter { looksHealthy(ctx, it) }
            if (healthy.size != fonts.size) {
                changed = true
                Log.i(TAG, "drop ${fonts.size - healthy.size} corrupted user font(s)")
                fonts = healthy
            }
            val style = FontStyle.normalize(data.fontStyle, fonts)
            if (fonts != data.userFonts || style != data.fontStyle) {
                changed = true
                repo.update { it.copy(userFonts = fonts, fontStyle = style) }
            }
            UserFonts.pruneOrphans(ctx, fonts)
            changed
        } catch (t: Throwable) {
            Log.w(TAG, "font repair skipped: ${t.javaClass.simpleName}")
            false
        }
    }

    /** 廉价健康检查：文件存在、非空、文件头是可识别的 sfnt 包装。 */
    fun looksHealthy(ctx: Context, font: UserFont): Boolean {
        return try {
            val f = UserFonts.fileFor(ctx, font) ?: return false
            if (!f.isFile || f.length() <= 64L) return false
            val header = ByteArray(8)
            val n = f.inputStream().use { it.read(header) }
            val sniffed = FontImportRules.sniffFormat(header, n)
            sniffed == "ttf" || sniffed == "otf"
        } catch (t: Throwable) {
            false
        }
    }
}
