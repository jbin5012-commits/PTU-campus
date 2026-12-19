package com.ptu.campus.pangguai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * 用户主动收藏的只读设备。只保存重新查询所需的设备字段与用户起的名字，
 * 不保存完整二维码链接、手机号、token 或接口返回的其它数据。
 */
data class PangguaiFavorite(
    val id: String,
    val name: String,
    val key: String,
    val value: String,
    val createdAt: Long,
) {
    /** 默认名称只展示脱敏后的设备标识；用户主动命名时优先展示自定义名称。 */
    val displayName: String
        get() = name.ifBlank { "$key · ${PangguaiFavoriteRules.maskValue(value)}" }
}

internal object PangguaiFavoriteRules {
    const val MAX_FAVORITES = 50
    const val MAX_NAME_LENGTH = 24

    fun accountKey(phone: String): String {
        val normalized = normalizePhoneForFavorites(phone)
        require(normalized.isNotBlank()) { "收藏必须归属于已登录账号" }
        return sha256Hex("ptu-pangguai-favorites-v1\n$normalized").take(32)
    }

    /** 只做简单规范化，避免两个模块对手机号规则产生不同理解。 */
    private fun normalizePhoneForFavorites(raw: String): String {
        var value = raw.filter { it.isDigit() || it == '+' }
        if (value.startsWith("+86")) value = value.removePrefix("+86")
        if (value.length == 13 && value.startsWith("86")) value = value.removePrefix("86")
        return value.filter { it.isDigit() }
    }

    fun sanitizeName(raw: String): String = raw
        .filterNot { it.isISOControl() }
        .trim()
        .take(MAX_NAME_LENGTH)

    fun newId(target: PangguaiTarget): String =
        sha256Hex("ptu-pangguai-device-v1\n${target.key}\n${target.value}").take(24)

    fun maskValue(value: String): String = when {
        value.length > 6 -> "${value.take(2)}••••${value.takeLast(4)}"
        value.isNotBlank() -> "••••••"
        else -> ""
    }

    fun add(
        items: List<PangguaiFavorite>,
        target: PangguaiTarget,
        customName: String,
        nowMs: Long,
        max: Int = MAX_FAVORITES,
    ): List<PangguaiFavorite>? {
        val checked = PangguaiQr.explicit(target.key, target.value) ?: return null
        if (items.any { it.key == checked.key && it.value == checked.value }) return null
        if (items.size >= max) return null
        val favorite = PangguaiFavorite(
            id = newId(checked),
            name = sanitizeName(customName),
            key = checked.key,
            value = checked.value,
            createdAt = nowMs,
        )
        return items + favorite
    }

    /** 空名称会恢复为脱敏的默认显示名；找不到 id 时返回原列表。 */
    fun rename(items: List<PangguaiFavorite>, id: String, customName: String): List<PangguaiFavorite> {
        val cleaned = sanitizeName(customName)
        return items.map { if (it.id == id) it.copy(name = cleaned) else it }
    }

    fun remove(items: List<PangguaiFavorite>, id: String): List<PangguaiFavorite> =
        items.filterNot { it.id == id }

    private fun sha256Hex(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }
}

/** 收藏列表的纯 JSON 编解码；异常/旧数据不能让页面崩溃。 */
internal object PangguaiFavoriteCodec {
    fun encode(items: List<PangguaiFavorite>): String {
        val array = JSONArray()
        items.forEach { item ->
            val checked = PangguaiQr.explicit(item.key, item.value) ?: return@forEach
            array.put(
                JSONObject()
                    .put("id", PangguaiFavoriteRules.newId(checked))
                    .put("name", PangguaiFavoriteRules.sanitizeName(item.name))
                    .put("key", checked.key)
                    .put("value", checked.value)
                    .put("createdAt", item.createdAt.coerceAtLeast(0L)),
            )
        }
        return array.toString()
    }

    fun decode(raw: String?): List<PangguaiFavorite> {
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val result = ArrayList<PangguaiFavorite>()
        val seen = HashSet<String>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val key = obj.optString("key", "").takeIf { it in PangguaiClient.SCAN_KEYS } ?: continue
            val checked = PangguaiQr.explicit(key, obj.optString("value", "")) ?: continue
            val favorite = PangguaiFavorite(
                id = PangguaiFavoriteRules.newId(checked),
                name = PangguaiFavoriteRules.sanitizeName(obj.optString("name", "")),
                key = checked.key,
                value = checked.value,
                createdAt = obj.optLong("createdAt", 0L).coerceAtLeast(0L),
            )
            if (seen.add(favorite.id) && result.size < PangguaiFavoriteRules.MAX_FAVORITES) {
                result.add(favorite)
            }
        }
        return result
    }
}

/**
 * 收藏仅保存在本机应用私有目录，按手机号的不可逆摘要隔离；不读写 AppData，也不参与云同步/导出。
 * 所有方法都会访问磁盘，调用方必须在 IO 线程执行。
 */
class PangguaiFavoritesStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(phone: String): List<PangguaiFavorite> {
        if (phone.isBlank()) return emptyList()
        val key = runCatching { PangguaiFavoriteRules.accountKey(phone) }.getOrNull() ?: return emptyList()
        val raw = runCatching { prefs.getString(key, null) }.getOrNull()
        return PangguaiFavoriteCodec.decode(raw)
    }

    fun save(phone: String, items: List<PangguaiFavorite>): Boolean {
        if (phone.isBlank()) return false
        return runCatching {
            val key = PangguaiFavoriteRules.accountKey(phone)
            if (items.isEmpty()) prefs.edit().remove(key).commit()
            else prefs.edit().putString(key, PangguaiFavoriteCodec.encode(items)).commit()
        }.getOrDefault(false)
    }

    fun clear(phone: String): Boolean {
        if (phone.isBlank()) return true
        return runCatching {
            val key = PangguaiFavoriteRules.accountKey(phone)
            prefs.edit().remove(key).commit()
        }.getOrDefault(false)
    }

    private companion object {
        const val PREFS_NAME = "ptu_pangguai_favorites"
    }
}
