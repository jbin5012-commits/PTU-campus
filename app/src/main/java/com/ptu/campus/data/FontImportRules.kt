package com.ptu.campus.data

/**
 * 字体导入的纯规则：文件名清洗、格式嗅探、静态 id、字形覆盖判断。
 *
 * 全部不依赖 Android，便于 JVM 单测直接覆盖；真正读写文件的部分在 `FontImporter`。
 */
object FontImportRules {
    /** 单个字体文件上限 24 MB，超过直接拒绝，避免备份/私有目录被撑爆。 */
    const val MAX_BYTES: Long = 24L * 1024L * 1024L

    /** 最多同时保存 12 款用户字体。 */
    const val MAX_FONTS: Int = 12

    /** 展示名最大长度（按 Unicode 码点计）。 */
    const val MAX_LABEL: Int = 24

    /** 支持的文件后缀。 */
    val SUPPORTED: List<String> = listOf("ttf", "otf")

    /** 常见但本版不支持的字体格式 → 给用户看的原因（不假装导入成功）。 */
    val UNSUPPORTED: Map<String, String> = linkedMapOf(
        "ttc" to "字体集合（.ttc/.otc）暂不支持，请先在电脑上拆成单个 .ttf 或 .otf 再导入",
        "otc" to "字体集合（.ttc/.otc）暂不支持，请先在电脑上拆成单个 .ttf 或 .otf 再导入",
        "woff" to "网页字体（.woff/.woff2）暂不支持，请使用 .ttf 或 .otf",
        "woff2" to "网页字体（.woff/.woff2）暂不支持，请使用 .ttf 或 .otf",
        "ttc.zip" to "压缩包请解压后再导入 .ttf 或 .otf 文件",
        "zip" to "压缩包请解压后再导入 .ttf 或 .otf 文件",
    )

    /** 用于「是否缺少常用中文字符」判断的样本字（24 个高频字）。 */
    const val CJK_SAMPLE: String = "永和字体测试中文显示效果您好一二三四五六七八九十国"

    /** 样本字覆盖率低于该比例就认为这款字体不适合中文界面。 */
    const val MIN_CJK_COVERAGE: Double = 0.8

    private val SAFE_ID = Regex("^[a-z0-9]{6,32}$")
    private val SAFE_FILE = Regex("^[a-z0-9]{6,32}\\.(ttf|otf)$")
    private val UNSAFE_LABEL_CHARS = Regex("[\\u0000-\\u001F\\u007F/\\\\:*?\"<>|]")
    private val SPACES = Regex("\\s+")

    /** 小写后缀，没有后缀返回空串。 */
    fun extensionOf(fileName: String?): String {
        val n = fileName?.trim().orEmpty()
        val dot = n.lastIndexOf('.')
        if (dot <= 0 || dot == n.length - 1) return ""
        return n.substring(dot + 1).lowercase()
    }

    /** 已知但不支持的格式返回提示语；支持/未知格式返回 null（未知格式继续走文件头嗅探）。 */
    fun unsupportedMessage(ext: String): String? = UNSUPPORTED[ext.trim().lowercase()]

    /** id 只允许小写字母数字，杜绝任何路径分隔符与 `..`。 */
    fun isSafeId(id: String?): Boolean = id != null && SAFE_ID.matches(id)

    /** 私有目录文件名只允许 `<id>.<ext>`，同样是白名单校验。 */
    fun isSafeFileName(name: String?): Boolean = name != null && SAFE_FILE.matches(name)

    /**
     * 由时间戳 + 盐生成稳定且安全的 id（base36，只有 [0-9a-z]）。
     * 调用方应再检查一次是否与已存在字体冲突。
     */
    fun newId(seed: Long, salt: Int = 0): String {
        val mixed = seed * 1_000_003L + salt.toLong() * 7919L
        return "f" + java.lang.Long.toUnsignedString(mixed, 36)
    }

    fun fileNameFor(id: String, format: String): String {
        val f = format.trim().lowercase()
        require(isSafeId(id)) { "unsafe font id" }
        require(f in SUPPORTED) { "unsupported font format" }
        return "$id.$f"
    }

    /**
     * 文件头嗅探：返回 ttf / otf / ttc / woff / woff2，无法识别返回 null。
     * 只读前 8 字节，调用方负责真正解析。
     */
    fun sniffFormat(header: ByteArray, length: Int = header.size): String? {
        if (length < 4) return null
        fun b(i: Int) = header[i].toInt() and 0xFF
        return when {
            b(0) == 0x74 && b(1) == 0x74 && b(2) == 0x63 && b(3) == 0x66 -> "ttc"   // ttcf
            b(0) == 0x77 && b(1) == 0x4F && b(2) == 0x46 && b(3) == 0x46 -> "woff"  // wOFF
            b(0) == 0x77 && b(1) == 0x4F && b(2) == 0x46 && b(3) == 0x32 -> "woff2" // wOF2
            b(0) == 0x4F && b(1) == 0x54 && b(2) == 0x54 && b(3) == 0x4F -> "otf"   // OTTO
            b(0) == 0x00 && b(1) == 0x01 && b(2) == 0x00 && b(3) == 0x00 -> "ttf"
            b(0) == 0x74 && b(1) == 0x72 && b(2) == 0x75 && b(3) == 0x65 -> "ttf"   // true
            b(0) == 0x74 && b(1) == 0x79 && b(2) == 0x70 && b(3) == 0x31 -> "ttf"   // typ1
            else -> null
        }
    }

    /** 把任意文件名/展示名清洗成安全的短标签。 */
    fun sanitizeLabel(raw: String?, fileName: String?, fallback: String): String {
        var s = (raw ?: "").trim()
        if (s.isEmpty() && !fileName.isNullOrBlank()) s = fileName.trim()
        val dot = s.lastIndexOf('.')
        if (dot > 0 && dot > s.length - 6) s = s.substring(0, dot)
        s = UNSAFE_LABEL_CHARS.replace(s, " ")
        s = s.replace('_', ' ')
        s = SPACES.replace(s, " ").trim()
        if (s.isEmpty()) s = fallback
        return truncateCodePoints(s, MAX_LABEL)
    }

    /** 按码点截断，不切坏 emoji / 生僻字的代理对。 */
    fun truncateCodePoints(s: String, limit: Int): String {
        if (limit <= 0) return ""
        var count = 0
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            if (count == limit) return s.substring(0, i)
            count++
            i += Character.charCount(cp)
        }
        return s
    }

    /** 常用中文字符覆盖率，[hasGlyph] 由平台注入（Android 用 Paint.hasGlyph）。 */
    fun cjkCoverage(hasGlyph: (Char) -> Boolean): Double {
        if (CJK_SAMPLE.isEmpty()) return 1.0
        var hit = 0
        CJK_SAMPLE.forEach { if (hasGlyph(it)) hit++ }
        return hit.toDouble() / CJK_SAMPLE.length
    }

    /** 覆盖率不足时给用户看的原因。 */
    fun cjkShortageMessage(coverage: Double): String? {
        if (coverage >= MIN_CJK_COVERAGE) return null
        val pct = (coverage * 100).toInt()
        return "这款字体缺少常用中文字符（仅覆盖约 $pct%），已回退默认字体"
    }
}
