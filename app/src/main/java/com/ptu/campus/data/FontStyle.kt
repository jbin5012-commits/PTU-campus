package com.ptu.campus.data

/**
 * 字体标识与旧版随包字体迁移规则。
 *
 * 纯 Kotlin（不依赖 Android / Compose），JVM 单测可直接覆盖，供 [Codec] 与 ui 层共用。
 *
 * v1.6.x 及更早版本随 APK 内置 6 款开源中文字体（约 27.8 MB）。v1.7.0 起只保留系统字体、
 * 由用户自行导入字体，因此这 6 个 id 必须安全回退到 [DEFAULT]，不能崩溃、不能白屏、
 * 也不能清掉用户的其他设置。
 */
object FontStyle {
    const val DEFAULT = "default"

    /** 用户导入字体的 id 前缀，`user:` 之后的片段对应 [UserFont.id]。 */
    const val USER_PREFIX = "user:"

    /** 保留的系统字体族（不占包体）。 */
    val SYSTEM: Set<String> = linkedSetOf(DEFAULT, "sans", "serif", "mono")

    /** v1.6.4 及以前随包内置、v1.7.0 起已移除的字体 id。 */
    val LEGACY_BUNDLED: Set<String> =
        linkedSetOf("xiaowei", "kuaile", "mashan", "longcang", "maocao", "zhimang")

    /** 旧 id → 现在的默认字体，用于 CHANGELOG / 引导文案里的说明。 */
    val LEGACY_LABELS: Map<String, String> = linkedMapOf(
        "xiaowei" to "小薇宋体",
        "kuaile" to "快乐体",
        "mashan" to "马善政楷书",
        "longcang" to "龙藏体",
        "maocao" to "刘建毛草",
        "zhimang" to "志莽行书",
    )

    fun isUser(id: String?): Boolean = id.orEmpty().startsWith(USER_PREFIX)

    /** `user:abc` → `abc`；不是用户字体时返回空串。 */
    fun userRawId(id: String?): String =
        if (isUser(id)) id!!.removePrefix(USER_PREFIX).trim() else ""

    fun userFontId(rawId: String): String = USER_PREFIX + rawId.trim()

    /**
     * 只做不依赖运行环境的归一化：空值 / 旧内置字体 / 未知系统字体 → [DEFAULT]。
     *
     * 带 `user:` 前缀的 id 原样保留（文件是否还在由 [normalize] 的 fonts 重载与 ui 层检查）。
     */
    fun normalize(id: String?): String {
        // 系统族与用户字体 id 都是小写，历史数据里的大小写差异统一收敛，避免误判成未知 id。
        val v = id?.trim()?.lowercase().orEmpty()
        return when {
            v.isEmpty() -> DEFAULT
            v in SYSTEM -> v
            isUser(v) && userRawId(v).isNotBlank() -> userFontId(userRawId(v))
            else -> DEFAULT
        }
    }

    /**
     * 结合当前已导入字体列表的归一化：用户字体已被删除（或备份恢复后文件不存在记录）时回退默认。
     */
    fun normalize(id: String?, fonts: List<UserFont>): String {
        val v = normalize(id)
        if (!isUser(v)) return v
        val raw = userRawId(v)
        return if (fonts.any { it.id == raw }) v else DEFAULT
    }
}
