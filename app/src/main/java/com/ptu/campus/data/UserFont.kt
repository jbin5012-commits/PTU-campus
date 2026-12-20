package com.ptu.campus.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 用户自行导入的字体（只保存在本机，不上传服务器，默认也不进系统备份与导出备份）。
 *
 * [fileName] 是 App 私有目录 `files/fonts/` 下由本应用生成的文件名（`<id>.ttf|.otf`），
 * **不保存也不信任用户原始文件名**，从根上避免目录穿越与超长文件名问题。
 */
data class UserFont(
    /** 小写字母数字组成的稳定 id，全局唯一（同一 id 不会对应两个文件）。 */
    val id: String,
    /** 展示名，导入时由原始文件名清洗得到，用户在列表里看到的就是它。 */
    val label: String,
    /** 私有目录下的文件名，只允许 `<id>.<ext>` 形态。 */
    val fileName: String,
    /** ttf / otf。 */
    val format: String,
    val sizeBytes: Long,
    val addedAt: Long,
) {
    /** 保存到 AppData.fontStyle 的值。 */
    val styleId: String get() = FontStyle.userFontId(id)

    /** 例如 `748 KB`。 */
    fun sizeLabel(): String = when {
        sizeBytes >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", sizeBytes / 1048576.0)
        sizeBytes >= 1024L -> String.format(java.util.Locale.US, "%d KB", sizeBytes / 1024L)
        else -> "$sizeBytes B"
    }
}

/** [UserFont] 的 JSON 读写（与 [Codec] 同处 data 层，便于备份体积控制与损坏数据过滤）。 */
object UserFontCodec {
    private const val KEY_ID = "id"
    private const val KEY_LABEL = "label"
    private const val KEY_FILE = "file"
    private const val KEY_FORMAT = "format"
    private const val KEY_SIZE = "size"
    private const val KEY_ADDED = "addedAt"

    fun toJson(font: UserFont): JSONObject = JSONObject().apply {
        put(KEY_ID, font.id)
        put(KEY_LABEL, font.label)
        put(KEY_FILE, font.fileName)
        put(KEY_FORMAT, font.format)
        put(KEY_SIZE, font.sizeBytes)
        put(KEY_ADDED, font.addedAt)
    }

    fun toArray(fonts: List<UserFont>): JSONArray = JSONArray().apply { fonts.forEach { put(toJson(it)) } }

    /** 单条解析，任何字段不合法都返回 null（调用方直接丢弃，不影响其他数据）。 */
    fun fromJson(o: JSONObject): UserFont? {
        val id = o.optString(KEY_ID).trim()
        val file = o.optString(KEY_FILE).trim()
        if (!FontImportRules.isSafeId(id)) return null
        if (!FontImportRules.isSafeFileName(file)) return null
        val format = o.optString(KEY_FORMAT).trim().lowercase()
            .ifBlank { FontImportRules.extensionOf(file) }
        if (format !in FontImportRules.SUPPORTED) return null
        return UserFont(
            id = id,
            label = FontImportRules.sanitizeLabel(o.optString(KEY_LABEL), file, id),
            fileName = file,
            format = format,
            sizeBytes = o.optLong(KEY_SIZE, 0L).coerceAtLeast(0L),
            addedAt = o.optLong(KEY_ADDED, 0L),
        )
    }

    /**
     * 批量解析：过滤掉非法 / 重复条目并截断到 [FontImportRules.MAX_FONTS]，
     * 坏数据只丢自己，不牵连整份设置。
     */
    fun fromArray(a: JSONArray?): List<UserFont> {
        if (a == null || a.length() == 0) return emptyList()
        val out = LinkedHashMap<String, UserFont>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val f = runCatching { fromJson(o) }.getOrNull() ?: continue
            if (!out.containsKey(f.id)) out[f.id] = f
            if (out.size >= FontImportRules.MAX_FONTS) break
        }
        return out.values.toList()
    }
}
