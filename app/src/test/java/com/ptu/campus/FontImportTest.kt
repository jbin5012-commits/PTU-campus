package com.ptu.campus

import com.ptu.campus.data.AppData
import com.ptu.campus.data.Codec
import com.ptu.campus.data.Course
import com.ptu.campus.data.FontImportRules
import com.ptu.campus.data.FontStyle
import com.ptu.campus.data.UserFont
import com.ptu.campus.data.UserFontCodec
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 字体瘦身 + 用户导入相关的纯逻辑单测：格式嗅探、文件名净化、旧 id 回退、坏数据隔离。
 * 不涉及真实文件 IO（那部分在设备上验证）。
 */
class FontImportTest {

    private fun font(
        id: String = "fabc123",
        label: String = "思源黑体",
        file: String = "fabc123.ttf",
        format: String = "ttf",
        size: Long = 4_000_000L,
        addedAt: Long = 1_700_000_000_000L,
    ) = UserFont(id = id, label = label, fileName = file, format = format, sizeBytes = size, addedAt = addedAt)

    // ---------- 格式嗅探 ----------

    @Test
    fun sniffFormatRecognizesSfntWrappersAndRejectsCollections() {
        fun head(vararg b: Int) = ByteArray(8) { i -> (if (i < b.size) b[i] else 0).toByte() }
        assertEquals("ttf", FontImportRules.sniffFormat(head(0x00, 0x01, 0x00, 0x00)))
        assertEquals("ttf", FontImportRules.sniffFormat(head(0x74, 0x72, 0x75, 0x65)))
        assertEquals("otf", FontImportRules.sniffFormat(head(0x4F, 0x54, 0x54, 0x4F)))
        assertEquals("ttc", FontImportRules.sniffFormat(head(0x74, 0x74, 0x63, 0x66)))
        assertEquals("woff", FontImportRules.sniffFormat(head(0x77, 0x4F, 0x46, 0x46)))
        assertEquals("woff2", FontImportRules.sniffFormat(head(0x77, 0x4F, 0x46, 0x32)))
        assertNull(FontImportRules.sniffFormat(head(0x50, 0x4B, 0x03, 0x04))) // zip
        assertNull(FontImportRules.sniffFormat(ByteArray(2), 2))            // 太短
    }

    @Test
    fun unsupportedFormatsHaveExplicitMessages() {
        listOf("ttc", "otc", "woff", "woff2", "zip").forEach { ext ->
            assertNotNull("$ext 应当有明确的不支持提示", FontImportRules.unsupportedMessage(ext))
        }
        assertNull(FontImportRules.unsupportedMessage("ttf"))
        assertNull(FontImportRules.unsupportedMessage("otf"))
        assertNull(FontImportRules.unsupportedMessage(""))
    }

    @Test
    fun extensionIsLowercasedAndHandlesWeirdNames() {
        assertEquals("ttf", FontImportRules.extensionOf("思源黑体.TTF"))
        assertEquals("otf", FontImportRules.extensionOf("a.b.otf"))
        assertEquals("", FontImportRules.extensionOf("noext"))
        assertEquals("", FontImportRules.extensionOf("trailing."))
        assertEquals("", FontImportRules.extensionOf(null))
        assertEquals("", FontImportRules.extensionOf(".hidden"))
    }

    // ---------- 文件名 / id 安全 ----------

    @Test
    fun onlyWhitelistedIdsAndFileNamesAreAccepted() {
        assertTrue(FontImportRules.isSafeId("fabc123"))
        assertFalse(FontImportRules.isSafeId("../etc/passwd"))
        assertFalse(FontImportRules.isSafeId("fabc"))
        assertFalse(FontImportRules.isSafeId("ABC123"))
        assertFalse(FontImportRules.isSafeId(null))
        assertTrue(FontImportRules.isSafeFileName("fabc123.ttf"))
        assertTrue(FontImportRules.isSafeFileName("fabc123.otf"))
        assertFalse(FontImportRules.isSafeFileName("../fabc123.ttf"))
        assertFalse(FontImportRules.isSafeFileName("fabc123.ttc"))
        assertFalse(FontImportRules.isSafeFileName("fabc123"))
    }

    @Test
    fun generatedIdsAreStableSafeAndCollisionResistant() {
        val a = FontImportRules.newId(1_700_000_000_000L, 0)
        val b = FontImportRules.newId(1_700_000_000_000L, 0)
        val c = FontImportRules.newId(1_700_000_000_000L, 1)
        assertEquals(a, b)
        assertNotEquals(a, c)
        assertTrue(FontImportRules.isSafeId(a))
        assertEquals("${a}.ttf", FontImportRules.fileNameFor(a, "ttf"))
        // 不安全 id 不能拼出文件名
        runCatching { FontImportRules.fileNameFor("../evil", "ttf") }.let { assertTrue(it.isFailure) }
    }

    @Test
    fun labelsAreSanitizedAgainstTraversalAndOverflow() {
        // 目录穿越与路径分隔符被清洗
        val evil = FontImportRules.sanitizeLabel("../../etc/passwd.ttf", null, "fallback")
        assertFalse(evil.contains("/"))
        assertFalse(evil.contains("\\"))
        assertTrue(evil.isNotBlank())
        // 控制字符 / 非法文件名符号被替换
        val weird = FontImportRules.sanitizeLabel("a\u0000b|c*d?.ttf", null, "fallback")
        assertFalse(weird.contains("\u0000"))
        assertFalse(weird.contains("|"))
        // 超长名字按码点截断
        val long = FontImportRules.sanitizeLabel("字".repeat(200) + ".ttf", null, "fallback")
        assertEquals(FontImportRules.MAX_LABEL, long.codePointCount(0, long.length))
        // emoji 不能被切成半个代理对
        val emoji = FontImportRules.sanitizeLabel("😀".repeat(40), null, "fallback")
        assertEquals(FontImportRules.MAX_LABEL, emoji.codePointCount(0, emoji.length))
        assertFalse(emoji.last().isHighSurrogate())
        // 空名字有兜底
        assertEquals("fallback", FontImportRules.sanitizeLabel("   ", null, "fallback"))
    }

    // ---------- 中文覆盖 ----------

    @Test
    fun cjkCoverageDecidesWhetherFontIsUsable() {
        assertEquals(1.0, FontImportRules.cjkCoverage { true }, 0.0001)
        assertEquals(0.0, FontImportRules.cjkCoverage { false }, 0.0001)
        val half = FontImportRules.cjkCoverage { it.code % 2 == 0 }
        assertTrue(half in 0.0..1.0)
        assertNull(FontImportRules.cjkShortageMessage(1.0))
        assertNull(FontImportRules.cjkShortageMessage(FontImportRules.MIN_CJK_COVERAGE))
        assertNotNull(FontImportRules.cjkShortageMessage(0.0))
        assertNotNull(FontImportRules.cjkShortageMessage(0.5))
    }

    // ---------- 旧 id 迁移 ----------

    @Test
    fun everyLegacyBundledFontIdFallsBackToDefault() {
        assertEquals(6, FontStyle.LEGACY_BUNDLED.size)
        FontStyle.LEGACY_BUNDLED.forEach { legacy ->
            assertEquals(FontStyle.DEFAULT, FontStyle.normalize(legacy))
            assertEquals(FontStyle.DEFAULT, FontStyle.normalize(legacy, emptyList()))
        }
        assertEquals(FontStyle.DEFAULT, FontStyle.normalize(null))
        assertEquals(FontStyle.DEFAULT, FontStyle.normalize("  "))
        assertEquals("serif", FontStyle.normalize(" SERIF "))
        assertEquals(FontStyle.userFontId("fabc123"), FontStyle.normalize("user:fabc123"))
    }

    @Test
    fun userFontIdIsDroppedWhenFontRecordIsGone() {
        val f = font()
        assertEquals("user:fabc123", FontStyle.normalize("user:fabc123", listOf(f)))
        // 字体记录已删除 / 备份恢复到另一台机器 → 回退默认
        assertEquals(FontStyle.DEFAULT, FontStyle.normalize("user:fabc123", emptyList()))
        assertEquals(FontStyle.DEFAULT, FontStyle.normalize("user:missing", listOf(f)))
    }

    @Test
    fun legacyFontSettingSurvivesCodecRoundTripWithoutLosingOtherData() {
        val old = Codec.toJson(AppData())
        val root = JSONObject(old)
        root.put("fontStyle", "kuaile")       // 旧版本写下的内置字体 id
        root.put("themeMode", "dark")
        root.put("nickname", "小明")
        val back = Codec.fromJson(root.toString())
        assertEquals("default", back.fontStyle)
        // 其它设置必须原样保留，不能被字体回退牵连
        assertEquals("dark", back.themeMode)
        assertEquals("小明", back.nickname)
        assertTrue(back.userFonts.isEmpty())
    }

    // ---------- 用户字体持久化 ----------

    @Test
    fun userFontsRoundTripAndStayConsistent() {
        val f = font()
        val data = AppData(userFonts = listOf(f), fontStyle = f.styleId)
        val back = Codec.fromJson(Codec.toJson(data))
        assertEquals(1, back.userFonts.size)
        val restored = back.userFonts.single()
        assertEquals(f.id, restored.id)
        assertEquals(f.label, restored.label)
        assertEquals(f.fileName, restored.fileName)
        assertEquals(f.format, restored.format)
        assertEquals(f.sizeBytes, restored.sizeBytes)
        assertEquals(f.addedAt, restored.addedAt)
        assertEquals("user:${f.id}", back.fontStyle)
        assertEquals("user:${f.id}", restored.styleId)
    }

    @Test
    fun fontFileIsNotPartOfSettingsPayload() {
        // 备份只带元数据，不带字体二进制；体积不会因字体而膨胀
        val payload = Codec.toJson(AppData(userFonts = listOf(font()), fontStyle = "user:fabc123"))
        assertTrue(payload.contains("\"userFonts\""))
        assertFalse(payload.contains("BASE64"))
        assertTrue(payload.length < 20_000)
    }

    @Test
    fun corruptedUserFontEntriesAreDroppedWithoutBreakingSettings() {
        val arr = JSONArray()
        arr.put(UserFontCodec.toJson(font()))
        arr.put(JSONObject().apply { put("id", "../evil"); put("file", "../evil.ttf") }) // 路径穿越
        arr.put(JSONObject().apply { put("id", "fdup123"); put("file", "fdup123.zip") }) // 不支持的格式
        arr.put(JSONObject().apply { put("id", "fdup123"); put("file", "fdup123.ttf") })
        arr.put(JSONObject().apply { put("id", "fdup123"); put("file", "fdup123.otf") }) // 重复 id
        arr.put(JSONObject().apply { put("label", "缺 id") })
        val root = JSONObject().apply {
            put("schema", 7)
            put("fontStyle", "user:not-exist")
            put("userFonts", arr)
        }
        val back = Codec.fromJson(root.toString())
        assertEquals(2, back.userFonts.size)
        assertEquals(listOf("fabc123", "fdup123"), back.userFonts.map { it.id })
        // 指向不存在字体的设置回退默认，而不是让整份数据解析失败
        assertEquals("default", back.fontStyle)
    }

    @Test
    fun userFontsAreCappedAtTheLimit() {
        val arr = JSONArray()
        (0 until FontImportRules.MAX_FONTS + 5).forEach { i ->
            val id = "f" + i.toString().padStart(5, '0')
            arr.put(UserFontCodec.toJson(font(id = id, file = "$id.ttf")))
        }
        val list = UserFontCodec.fromArray(arr)
        assertEquals(FontImportRules.MAX_FONTS, list.size)
        assertEquals(list.size, list.map { it.id }.toSet().size)
    }

    @Test
    fun missingUserFontsArrayIsNotAnError() {
        val root = JSONObject().apply { put("schema", 7); put("fontStyle", "user:gone") }
        val back = Codec.fromJson(root.toString())
        assertTrue(back.userFonts.isEmpty())
        assertEquals("default", back.fontStyle)
    }

    @Test
    fun sizeLabelReadsNaturally() {
        assertEquals("1.5 MB", font(size = 1_572_864L).sizeLabel())
        assertEquals("512 KB", font(size = 524_288L).sizeLabel())
        assertEquals("900 B", font(size = 900L).sizeLabel())
    }
}
