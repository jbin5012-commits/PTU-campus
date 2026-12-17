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
                runCatching { org.json.JSONObject(raw).optInt("schema", 1) }.getOrNull()?.let { version ->
                    if (version < 2) {
                        // 升级清掉旧版演示数据
                        val fresh = Seed.build()
                        save(fresh)
                        return fresh
                    }
                }
                runCatching { Codec.fromJson(raw) }.getOrNull()?.let { return it }
            }
            return Seed.build()
        }
    }

    fun save(data: AppData) {
        synchronized(lock) {
            prefs.edit().putString(KEY_DATA, Codec.toJson(data)).apply()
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
    }
}

/**
 * AES-256-GCM via AndroidKeyStore, for the campus-net password kept on this device.
 */
object Crypto {
    private const val KEY_ALIAS = "ptu_campus_net_key"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val iv = cipher.iv
            val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            Base64.encodeToString(iv + ct, Base64.NO_WRAP)
        } catch (_: Throwable) {
            ""
        }
    }

    fun decrypt(enc: String): String {
        if (enc.isEmpty()) return ""
        return try {
            val all = Base64.decode(enc, Base64.NO_WRAP)
            val iv = all.copyOfRange(0, 12)
            val ct = all.copyOfRange(12, all.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (_: Throwable) {
            ""
        }
    }
}
