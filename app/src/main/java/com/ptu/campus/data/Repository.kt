package com.ptu.campus.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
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
                when (val r = Recovery.decode(raw)) {
                    is Recovery.Load.Ok -> {
                        val good = if (r.repaired) Codec.toJson(r.data) else raw
                        if (r.repaired) {
                            // 只是被截断 / 多了尾巴：修好后写回，保留原文供排查，免得每次启动都修一遍。
                            quarantine(raw, "文本截断，已修复")
                            writeMain(good)
                            note("已从损坏的本地快照中恢复")
                        }
                        cachedRaw = good
                        cachedData = r.data
                        return r.data
                    }
                    is Recovery.Load.Corrupt -> {
                        quarantine(raw, r.reason)
                        // 主快照读不出来：回退到上一次成功写入前的副本，用户数据不会凭空消失。
                        val prev = Recovery.reusable(prefs.getString(KEY_PREV, null))
                        return if (prev != null) {
                            val text = Codec.toJson(prev)
                            writeMain(text)
                            cachedRaw = text
                            cachedData = prev
                            note("本地快照损坏，已回退到上一份可用副本")
                            prev
                        } else {
                            note("本地快照损坏且无可用副本")
                            Seed.build()
                        }
                    }
                }
            }
            return Seed.build()
        }
    }

    fun save(data: AppData) {
        synchronized(lock) {
            val raw = Codec.toJson(data)
            val editor = prefs.edit().putString(KEY_DATA, raw)
            // 同一把锁内顺手留一份「上一版」：只多一个键、一次文件写入，换来读不出来时的兜底。
            cachedRaw?.takeIf { it != raw }?.let { editor.putString(KEY_PREV, it) }
            editor.apply()
            // apply() 已同步更新进程内的 SharedPreferences 映射；让随后的 load() 直接命中缓存。
            cachedRaw = raw
            cachedData = data
            revision++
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

    /** 本进程内的写入序号，供调用方判断「我读到的快照是否已经过时」。 */
    fun revision(): Long = synchronized(lock) { revision }

    /** 供同步引擎访问应用级 SharedPreferences（如快递100 会话）。 */
    fun appContext(): Context = appCtx

    /** 最近一次自愈的结果（已脱敏，可直接出现在诊断文本里）。 */
    fun lastRecovery(): String? = synchronized(lock) { recoveryNote }

    private fun writeMain(raw: String) {
        prefs.edit().putString(KEY_DATA, raw).apply()
    }

    private fun note(text: String) {
        recoveryNote = text
        LAST_RECOVERY = text
    }

    /** 把读不出来的快照另存一份，绝不静默丢弃；最多留 5 份，避免占满空间。 */
    private fun quarantine(raw: String, reason: String) {
        runCatching {
            val dir = File(appCtx.filesDir, "recovery").apply { mkdirs() }
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(4)?.forEach { it.delete() }
            File(dir, "corrupt-${System.currentTimeMillis()}.json").writeText(raw)
            File(dir, "corrupt-latest-reason.txt").writeText(reason)
        }
    }

    companion object {
        private val GLOBAL_LOCK = Any()
        private const val KEY_DATA = "app_data_v1"
        private const val KEY_PREV = "app_data_v1_prev"
        private var cachedRaw: String? = null
        private var cachedData: AppData? = null
        private var revision = 0L
        private var recoveryNote: String? = null

        /** 静态镜像：没有 Repository 实例的调用方（诊断、日志）也能读到自愈结果。 */
        @Volatile
        var LAST_RECOVERY: String? = null
            private set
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
