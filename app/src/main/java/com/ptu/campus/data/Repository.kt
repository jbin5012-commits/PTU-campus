package com.ptu.campus.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Single source of truth on disk. Everything (courses / exams / assignments / parcels / settings)
 * lives in one JSON blob in SharedPreferences so widgets and UI read the same snapshot.
 */
class Repository(context: Context) {
    private val appCtx = context.applicationContext
    private val prefs = appCtx.getSharedPreferences("ptu_campus_store", Context.MODE_PRIVATE)
    // 进程级锁：多个 Repository 实例（UI / 前台实时服务 / JobService）并发 update 时串行化读改写，避免互相覆盖。
    private val lock: Any get() = GLOBAL_LOCK

    fun load(): AppData {
        synchronized(lock) {
            val raw = prefs.getString(KEY_DATA, null)
            if (raw != null) {
                // 同一份磁盘快照不重复解析：启动时小组件、提醒、页面会先后读取它。
                // 所有写入都经过本类的 save() 并在同一把锁内更新缓存；本应用是单进程，
                // AppData 的字段与集合都是只读的，因此可以安全复用同一实例。
                if (raw == cachedRaw) cachedData?.let { return it }
                runCatching { org.json.JSONObject(raw).optInt("schema", 1) }.getOrNull()?.let { version ->
                    if (version < 2) {
                        // 升级清掉旧版演示数据
                        val fresh = Seed.build()
                        save(fresh)
                        return fresh
                    }
                }
                runCatching { Codec.fromJson(raw) }.getOrNull()?.let { parsed ->
                    cachedRaw = raw
                    cachedData = parsed
                    return parsed
                }
            }
            return Seed.build()
        }
    }

    fun save(data: AppData) {
        synchronized(lock) {
            val raw = Codec.toJson(data)
            prefs.edit().putString(KEY_DATA, raw).apply()
            // apply() 已同步更新进程内的 SharedPreferences 映射；让随后的 load() 直接命中缓存。
            cachedRaw = raw
            cachedData = data
        }
    }

    fun update(transform: (AppData) -> AppData): AppData {
        synchronized(lock) {
            val next = transform(load())
            save(next)
            return next
        }
    }

    fun reset() {
        synchronized(lock) { save(AppData()) }
    }

    /** 供同步引擎访问应用级 SharedPreferences（如快递100 会话）。 */
    fun appContext(): Context = appCtx

    companion object {
        private val GLOBAL_LOCK = Any()
        private const val KEY_DATA = "app_data_v1"
        private const val KEY_ALIAS = "ptu_campus_net_key"
        private var cachedRaw: String? = null
        private var cachedData: AppData? = null
    }
}

/**
 * AES-256-GCM via AndroidKeyStore, for the campus-net password kept on this device.
 */
object Crypto {
    private const val KEY_ALIAS = "ptu_campus_net_key"

    @Volatile
    private var cachedKey: SecretKey? = null

    /** 只在需要加密新数据时创建密钥；解密缺失密钥时不能生成新密钥覆盖旧别名。 */
    @Synchronized
    private fun key(createIfMissing: Boolean): SecretKey? {
        cachedKey?.let { return it }
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            cachedKey = it.secretKey
            return it.secretKey
        }
        if (!createIfMissing) return null
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey().also { cachedKey = it }
    }

    /**
     * 加密并保留失败语义：空输入、Keystore 临时不可用或生成失败都返回 null。
     * 密文格式与旧版完全一致（Base64(iv + ciphertext)，AES-256-GCM，NO_WRAP）。
     */
    fun encryptOrNull(plain: String): String? {
        if (plain.isEmpty()) return null
        return try {
            seal(plain)
        } catch (_: Exception) {
            // 失效的进程内缓存可能持有已作废密钥，下一次重新读取 Keystore 后再试一次。
            cachedKey = null
            try {
                seal(plain)
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun seal(plain: String): String {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, checkNotNull(key(createIfMissing = true)))
            val iv = cipher.iv
            val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            return Base64.encodeToString(iv + ct, Base64.NO_WRAP)
    }

    /** 兼容旧调用；失败时仍返回空串，新代码应优先使用 [encryptOrNull]。 */
    fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        return encryptOrNull(plain).orEmpty()
    }

    /** 解密失败返回 null，不创建新密钥、不清除调用方已有密文。 */
    fun decryptOrNull(enc: String): String? {
        if (enc.isEmpty()) return null
        return try {
            unseal(enc)
        } catch (_: Exception) {
            cachedKey = null
            try {
                unseal(enc)
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun unseal(enc: String): String? {
        val all = Base64.decode(enc, Base64.NO_WRAP)
        // GCM：12 字节 IV + 至少 16 字节认证标签；不完整或异常输入直接按解密失败处理。
        if (all.size <= 12) return null
        val iv = all.copyOfRange(0, 12)
        val ct = all.copyOfRange(12, all.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(createIfMissing = false) ?: return null, GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }

    /** 兼容旧调用；解密失败时返回空串。 */
    fun decrypt(enc: String): String {
        if (enc.isEmpty()) return ""
        return decryptOrNull(enc).orEmpty()
    }
}
