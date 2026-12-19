package com.ptu.campus

import com.ptu.campus.pangguai.PangguaiFavorite
import com.ptu.campus.pangguai.PangguaiFavoriteCodec
import com.ptu.campus.pangguai.PangguaiFavoriteRules
import com.ptu.campus.pangguai.PangguaiQr
import com.ptu.campus.pangguai.PangguaiTarget
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** 胖乖收藏的纯规则与 JSON 编解码（PangguaiFavoritesStore 依赖 Android Context，不在此测试）。 */
class PangguaiFavoritesTest {
    private fun favorite(
        value: String,
        name: String = "",
        key: String = "NQT",
        createdAt: Long = 1L,
        id: String = PangguaiFavoriteRules.newId(PangguaiTarget(key, value)),
    ): PangguaiFavorite = PangguaiFavorite(id = id, name = name, key = key, value = value, createdAt = createdAt)

    // ------------------------------------------------------------------ add

    @Test
    fun add_validTarget_appendsFavoriteWithTrimmedValueSanitizedNameAndStableId() {
        val result = PangguaiFavoriteRules.add(
            items = emptyList(),
            target = PangguaiTarget("NQT", "  nqt-001  "),
            customName = "  我的\t饮水机  ",
            nowMs = 1_700_000_000_000L,
        )
        assertNotNull(result)
        val added = result!!.single()
        // 只保存官方字段的显式 key + 已 trim 的 value。
        assertEquals("NQT", added.key)
        assertEquals("nqt-001", added.value)
        assertEquals("我的饮水机", added.name)
        assertEquals("我的饮水机", added.displayName)
        assertEquals(1_700_000_000_000L, added.createdAt)
        assertEquals(PangguaiFavoriteRules.newId(PangguaiTarget("NQT", "nqt-001")), added.id)
        assertTrue(added.id.matches(Regex("[0-9a-f]{24}")))
    }

    @Test
    fun add_truncatesCustomNameTo24Chars_andBlankNameFallsBackToMaskedDefault() {
        val longName = "设备".repeat(20) // 40 个 UTF-16 单元
        val added = PangguaiFavoriteRules.add(
            emptyList(), PangguaiTarget("IMEI", "860000000000001"), longName, 1L,
        )!!.single()
        assertEquals(PangguaiFavoriteRules.MAX_NAME_LENGTH, added.name.length)
        assertEquals(24, added.name.length)
        assertEquals(longName.take(24), added.name)

        val unnamed = PangguaiFavoriteRules.add(
            emptyList(), PangguaiTarget("SN", "SN-ABCDEFG"), " \t\n ", 2L,
        )!!.single()
        assertEquals("", unnamed.name)
        // name 为空时展示默认脱敏名：只露 key、前 2 位和后 4 位。
        assertEquals("SN · SN••••DEFG", unnamed.displayName)
        assertFalse(unnamed.displayName.contains("ABCDEFG"))
    }

    @Test
    fun sanitizeName_stripsControlCharsTrimsAndCapsAt24() {
        assertEquals("ab", PangguaiFavoriteRules.sanitizeName(" \u0000a\tb\n "))
        assertEquals("", PangguaiFavoriteRules.sanitizeName(" \u0001\u0002\t "))
        assertEquals("x".repeat(24), PangguaiFavoriteRules.sanitizeName("x".repeat(50)))
    }

    @Test
    fun add_duplicateByKeyAndValueReturnsNull_evenWithDifferentNameOrWhitespace() {
        val existing = listOf(favorite("nqt-001", name = "旧名字"))
        assertNull(PangguaiFavoriteRules.add(existing, PangguaiTarget("NQT", "nqt-001"), "新名字", 2L))
        assertNull(PangguaiFavoriteRules.add(existing, PangguaiTarget("NQT", "  nqt-001  "), "", 2L))
        // 同 value 不同 key 或同 key 不同 value 不算重复。
        assertNotNull(PangguaiFavoriteRules.add(existing, PangguaiTarget("IMEI", "nqt-001"), "", 2L))
        assertNotNull(PangguaiFavoriteRules.add(existing, PangguaiTarget("NQT", "nqt-002"), "", 2L))
    }

    @Test
    fun add_rejectsBlankOversizedOrControlValueAndUnknownKey() {
        val invalidTargets = listOf(
            PangguaiTarget("NQT", ""),
            PangguaiTarget("NQT", "   "),
            PangguaiTarget("NQT", "a\nb"),
            PangguaiTarget("NQT", "a".repeat(513)),
            PangguaiTarget("foo", "abc"),
            PangguaiTarget("nqt", "abc"),
            PangguaiTarget("NQT", "a\u0000b"),
        )
        for (target in invalidTargets) {
            assertNull("target=$target", PangguaiFavoriteRules.add(emptyList(), target, "x", 1L))
        }
        // 恰好 512 个字符是允许的上界。
        val boundary = PangguaiFavoriteRules.add(
            emptyList(), PangguaiTarget("NQT", "a".repeat(512)), "", 1L,
        )
        assertNotNull(boundary)
        assertEquals(512, boundary!!.single().value.length)
    }

    @Test
    fun add_enforcesMaxFavorites_andAcceptsExactlyAtLimit() {
        val full = (1..PangguaiFavoriteRules.MAX_FAVORITES).map { favorite("value-$it") }
        assertEquals(50, full.size)
        assertNull(PangguaiFavoriteRules.add(full, PangguaiTarget("NQT", "value-51"), "", 1L))
        assertEquals(50, full.size)

        val almost = (1..49).map { favorite("value-$it") }
        val atLimit = PangguaiFavoriteRules.add(almost, PangguaiTarget("NQT", "value-50"), "", 1L)
        assertNotNull(atLimit)
        assertEquals(50, atLimit!!.size)
        assertEquals("value-50", atLimit.last().value)
        assertNull(PangguaiFavoriteRules.add(emptyList(), PangguaiTarget("NQT", "v"), "", 1L, max = 0))
    }

    // ------------------------------------------------------------------ rename / remove / mask / newId

    @Test
    fun rename_changesOnlyMatchingId_sanitizesName_andUnknownIdLeavesListUnchanged() {
        val a = favorite("value-a", name = "A", createdAt = 1L)
        val b = favorite("value-b", name = "B", createdAt = 2L)
        val items = listOf(a, b)

        val renamed = PangguaiFavoriteRules.rename(items, a.id, "  新\t名字  ")
        assertEquals(a.copy(name = "新名字"), renamed[0])
        assertEquals(b, renamed[1])
        assertEquals(listOf(a, b), items) // 原列表不可变

        // 超长名称同样截到 24 字。
        val capped = PangguaiFavoriteRules.rename(items, a.id, "名".repeat(30))
        assertEquals(24, capped[0].name.length)
        assertEquals("名".repeat(24), capped[0].name)

        // 未知 id 原样返回（内容相同）。
        assertEquals(items, PangguaiFavoriteRules.rename(items, "missing-id", "x"))
    }

    @Test
    fun rename_blankNameRestoresMaskedDefaultDisplayName() {
        val item = favorite("NQT-1234567", name = "自定义", createdAt = 1L)
        val cleared = PangguaiFavoriteRules.rename(listOf(item), item.id, " \t \n ").single()
        assertEquals("", cleared.name)
        assertEquals("NQT · NQ••••4567", cleared.displayName)
    }

    @Test
    fun remove_removesOnlyMatchingId_andUnknownIdKeepsList() {
        val items = listOf(favorite("a"), favorite("b"), favorite("c"))
        val removed = PangguaiFavoriteRules.remove(items, items[1].id)
        assertEquals(listOf(items[0], items[2]), removed)
        assertEquals(3, items.size)
        assertEquals(items, PangguaiFavoriteRules.remove(items, "no-such-id"))
    }

    @Test
    fun maskValue_masksLongValuesAndHidesShortOrBlankValues() {
        assertEquals("13••••8000", PangguaiFavoriteRules.maskValue("13800138000"))
        assertEquals("AB••••DEFG", PangguaiFavoriteRules.maskValue("ABCDEFG"))
        assertFalse(PangguaiFavoriteRules.maskValue("13800138000").contains("0013"))
        // 6 位及以下（非空白）统一六个圆点；空串/纯空白返回空串。
        assertEquals("••••••", PangguaiFavoriteRules.maskValue("123456"))
        assertEquals("••••••", PangguaiFavoriteRules.maskValue("a"))
        assertEquals("", PangguaiFavoriteRules.maskValue(""))
        assertEquals("", PangguaiFavoriteRules.maskValue("   "))
        // 7 位刚好进入“前 2 后 4”分支。
        assertEquals("12••••4567", PangguaiFavoriteRules.maskValue("1234567"))
    }

    @Test
    fun newId_isStableHexAndDistinctForDifferentKeyOrValue() {
        val target = PangguaiTarget("NQT", "abc")
        val id = PangguaiFavoriteRules.newId(target)
        assertEquals(id, PangguaiFavoriteRules.newId(PangguaiTarget("NQT", "abc")))
        assertEquals(24, id.length)
        assertTrue(id.matches(Regex("[0-9a-f]{24}")))
        assertNotEquals(id, PangguaiFavoriteRules.newId(PangguaiTarget("NQT", "abd")))
        assertNotEquals(id, PangguaiFavoriteRules.newId(PangguaiTarget("SN", "abc")))
        assertFalse(id.contains("abc"))
    }

    // ------------------------------------------------------------------ accountKey

    @Test
    fun accountKey_normalizesPhoneFormatting_andDiffersByPhone() {
        val canonical = PangguaiFavoriteRules.accountKey("13800138000")
        assertEquals(canonical, PangguaiFavoriteRules.accountKey("+86 138-0013-8000"))
        assertEquals(canonical, PangguaiFavoriteRules.accountKey("8613800138000"))
        assertEquals(canonical, PangguaiFavoriteRules.accountKey(" +86 (138) 0013-8000 "))
        assertEquals(canonical, PangguaiFavoriteRules.accountKey("138 0013 8000"))
        assertEquals(32, canonical.length)
        assertTrue(canonical.matches(Regex("[0-9a-f]{32}")))
        assertNotEquals(canonical, PangguaiFavoriteRules.accountKey("13800138001"))
        assertNotEquals(canonical, PangguaiFavoriteRules.accountKey("13900139000"))
        // key 是摘要，不含明文手机号。
        assertFalse(canonical.contains("13800138000"))
    }

    @Test
    fun accountKey_rejectsBlankOrNonNumericPhone() {
        for (phone in listOf("", "   ", "+86", "+86 -", "abc")) {
            assertThrows(IllegalArgumentException::class.java) {
                PangguaiFavoriteRules.accountKey(phone)
            }
        }
    }

    @Test
    fun scannedUrlWithTokenAndExtraParams_encodesOnlyExplicitKeyAndValue_noPhoneOrUrlSecrets() {
        val phone = "13800138000"
        val url = "https://example.test/scan?NQT=abc123&token=secret-token&phone=$phone&foo=bar"
        val target = PangguaiQr.parse(url) ?: error("URL should yield an explicit target")
        val added = PangguaiFavoriteRules.add(emptyList(), target, "我的设备", 42L)!!
        val json = PangguaiFavoriteCodec.encode(added)
        val decoded = PangguaiFavoriteCodec.decode(json)
        assertEquals(added, decoded)
        assertEquals("abc123", decoded.single().value)
        assertEquals("NQT", decoded.single().key)
        val obj = JSONArray(json).getJSONObject(0)
        assertEquals("abc123", obj.getString("value"))
        assertEquals("NQT", obj.getString("key"))
        assertEquals("我的设备", obj.getString("name"))
        assertEquals(42L, obj.getLong("createdAt"))
        assertEquals(setOf("id", "name", "key", "value", "createdAt"), obj.keys().asSequence().toSet())
        for (secret in listOf(phone, "secret-token", "token=", "foo=bar", "example.test", "https://")) {
            assertFalse("编码结果不应包含 $secret: $json", json.contains(secret))
        }
        assertFalse(PangguaiFavoriteRules.accountKey(phone).contains(phone))
    }

    // ------------------------------------------------------------------ codec

    @Test
    fun codec_roundTrip_preservesAllValidFavorites() {
        val items = listOf(
            favorite("nqt-001", name = "饮水机", createdAt = 100L),
            favorite("860000000000001", name = "", key = "IMEI", createdAt = 200L),
            favorite("SN-ABCDEFG", name = "洗衣机 · 二楼", key = "SN", createdAt = 0L),
            favorite("g-1", name = "goods", key = "goodsId", createdAt = 9L),
        )
        val json = PangguaiFavoriteCodec.encode(items)
        assertTrue(json.startsWith("["))
        assertEquals(items, PangguaiFavoriteCodec.decode(json))
    }

    @Test
    fun codec_encode_dropsInvalidEntries_sanitizesNameAndRecomputesIdAndTimestamp() {
        val rawName = "  名字\n超长" + "x".repeat(30)
        val valid = favorite("ok-1", name = rawName, createdAt = -5L, id = "stale-id")
        val invalidItems = listOf(
            favorite("v", key = "URL"), // 非官方 key
            favorite("   "), // 空白 value
            favorite("bad\nvalue"), // 控制字符 value
            favorite("a".repeat(513)), // 超长 value
        )
        val json = PangguaiFavoriteCodec.encode(invalidItems + valid)
        val array = JSONArray(json)
        assertEquals(1, array.length())
        val obj = array.getJSONObject(0)
        assertEquals("ok-1", obj.getString("value"))
        assertEquals("NQT", obj.getString("key"))
        assertEquals(PangguaiFavoriteRules.newId(PangguaiTarget("NQT", "ok-1")), obj.getString("id"))
        assertEquals(PangguaiFavoriteRules.sanitizeName(rawName), obj.getString("name"))
        assertEquals(24, obj.getString("name").length)
        assertEquals(0L, obj.getLong("createdAt"))
        assertEquals(setOf("id", "name", "key", "value", "createdAt"), obj.keys().asSequence().toSet())
        // 只输出规范化的这一条，非法输入的内容不进入 JSON。
        assertEquals(listOf("${obj.getString("id")}"), PangguaiFavoriteCodec.decode(json).map { it.id })
        assertFalse(json.contains("bad\\nvalue"))
        assertFalse(json.contains("stale-id"))
    }

    @Test
    fun codec_decode_returnsEmptyForMalformedOrMissingRequiredFields() {
        val malformed = listOf(
            null,
            "",
            "   ",
            "not json",
            "{}",
            "{\"key\":\"NQT\",\"value\":\"v\"}",
            "[",
            "[1,2,\"x\",null,[]]",
            "[{\"key\":\"NQT\"}]", // 缺 value
            "[{\"value\":\"v\"}]", // 缺 key
            "[{\"key\":\"NQT\",\"value\":\"   \"}]",
        )
        for (raw in malformed) {
            assertEquals("raw=$raw", emptyList<PangguaiFavorite>(), PangguaiFavoriteCodec.decode(raw))
        }
    }

    @Test
    fun codec_decode_dropsInvalidKeysControlValuesDuplicatesAndExtraFields() {
        val array = JSONArray()
            .put(JSONObject().put("key", "NQT").put("value", "v1").put("name", "第一个").put("createdAt", 10))
            .put(JSONObject().put("key", "NQT").put("value", "v1").put("name", "重复").put("createdAt", 99))
            .put(JSONObject().put("key", "URL").put("value", "https://evil.test/x?token=secret"))
            .put(JSONObject().put("key", "NQT").put("value", "bad\nvalue"))
            .put(JSONObject().put("key", "NQT"))
            .put(
                JSONObject().put("key", "SN").put("value", "sn-001").put("name", "  洗衣\t机  ")
                    .put("createdAt", -7).put("url", "https://x.test/?token=secret").put("token", "secret")
                    .put("phone", "13800138000"),
            )
            .put(JSONObject().put("key", "NQT").put("value", "  trimmed  "))
            .put(JSONObject().put("key", "nqt").put("value", "lower"))
            .put("not-an-object")
            .put(JSONObject.NULL)

        val decoded = PangguaiFavoriteCodec.decode(array.toString())
        assertEquals(3, decoded.size)
        assertEquals("v1", decoded[0].value)
        assertEquals("第一个", decoded[0].name)
        assertEquals(10L, decoded[0].createdAt)
        assertEquals(PangguaiFavoriteRules.newId(PangguaiTarget("NQT", "v1")), decoded[0].id)
        assertEquals("sn-001", decoded[1].value)
        assertEquals("洗衣机", decoded[1].name)
        assertEquals(0L, decoded[1].createdAt) // 负时间戳钳到 0
        assertEquals("trimmed", decoded[2].value) // value 会 trim
        assertEquals("", decoded[2].name)
        assertEquals(0L, decoded[2].createdAt) // 缺 createdAt -> 0
        assertEquals(listOf("NQT", "SN", "NQT"), decoded.map { it.key })

        // 旧记录里的 url/token/phone 等额外字段不会在重新编码时被带出。
        val reencoded = PangguaiFavoriteCodec.encode(decoded)
        for (leak in listOf("secret", "https://", "evil.test", "13800138000", "重复", "lower", "bad\\nvalue")) {
            assertFalse("重新编码泄露 $leak: $reencoded", reencoded.contains(leak))
        }
        val reencodedArray = JSONArray(reencoded)
        assertEquals(3, reencodedArray.length())
        for (i in 0 until reencodedArray.length()) {
            assertEquals(
                setOf("id", "name", "key", "value", "createdAt"),
                reencodedArray.getJSONObject(i).keys().asSequence().toSet(),
            )
        }
    }

    @Test
    fun codec_decode_capsAt50UniqueFavorites_andDuplicatesDoNotConsumeQuota() {
        fun record(value: String) = JSONObject().put("key", "NQT").put("value", value).put("name", "name-$value")
        val unique = JSONArray()
        for (i in 1..60) unique.put(record("value-$i"))
        val decoded = PangguaiFavoriteCodec.decode(unique.toString())
        assertEquals(PangguaiFavoriteRules.MAX_FAVORITES, decoded.size)
        assertEquals((1..50).map { "value-$it" }, decoded.map { it.value })
        assertEquals((1..50).map { "name-value-$it" }, decoded.map { it.name })

        // 前 30 个各出现两次，再接 30 个新的：去重后仍应取到第 50 个唯一项。
        val withDuplicates = JSONArray()
        for (i in 1..30) {
            withDuplicates.put(record("value-$i"))
            withDuplicates.put(record("value-$i"))
        }
        for (i in 31..60) withDuplicates.put(record("value-$i"))
        val deduped = PangguaiFavoriteCodec.decode(withDuplicates.toString())
        assertEquals(50, deduped.size)
        assertEquals((1..50).map { "value-$it" }, deduped.map { it.value })
    }
}
