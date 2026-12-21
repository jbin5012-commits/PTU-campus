package com.ptu.campus.cpdaily

import android.content.Context
import org.json.JSONObject

/**
 * 今日校园模块独立存储：不混进主 AppData，升级 / 备份互不影响。
 * SharedPreferences 存配置与轻量状态；密码密文由 Keystore AES-GCM 生成。
 */
class CpdailyStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("ptu_cpdaily_store_v1", Context.MODE_PRIVATE)
    private val lock = Any()

    fun config(): CpdailyConfig = synchronized(lock) {
        val raw = prefs.getString(KEY_CONFIG, null)
        if (raw == null) CpdailyConfig()
        else runCatching { CpdailyConfig.fromJson(JSONObject(raw)) }.getOrElse { CpdailyConfig() }
    }

    fun saveConfig(cfg: CpdailyConfig): CpdailyConfig = synchronized(lock) {
        prefs.edit().putString(KEY_CONFIG, cfg.toJson().toString()).apply()
        cfg
    }

    fun updateConfig(transform: (CpdailyConfig) -> CpdailyConfig): CpdailyConfig = synchronized(lock) {
        val next = transform(config())
        prefs.edit().putString(KEY_CONFIG, next.toJson().toString()).apply()
        next
    }

    /**
     * 登录成功后的凭据必须确认已经写入磁盘，不能只留在 apply() 的内存缓存里。
     * 仅在网络登录完成后的 IO 线程调用；失败时抛错，不假装已经保存。
     */
    fun updateConfigDurably(transform: (CpdailyConfig) -> CpdailyConfig): CpdailyConfig = synchronized(lock) {
        val next = transform(config())
        if (!prefs.edit().putString(KEY_CONFIG, next.toJson().toString()).commit()) {
            throw IllegalStateException("保存登录 Cookie 失败，请检查存储空间后重试")
        }
        next
    }

    // 签到记录很小但写得很频繁：主线程每次读到都会重新解析 JSON，
    // 这里缓存「已解析 + 原始串」，只有串变了才重解析，避免面板卡顿。
    private var cachedRaw: String? = null
    private var cachedState: CpdailyState? = null

    fun state(): CpdailyState = synchronized(lock) {
        val raw = prefs.getString(KEY_STATE, null)
        if (raw == null) {
            cachedRaw = null
            cachedState = CpdailyState()
        } else if (raw !== cachedRaw) {
            cachedState = runCatching { CpdailyState.fromJson(JSONObject(raw)) }.getOrElse { CpdailyState() }
            cachedRaw = raw
        }
        cachedState ?: CpdailyState()
    }

    fun saveState(st: CpdailyState): CpdailyState = synchronized(lock) {
        val raw = st.toJson().toString()
        prefs.edit().putString(KEY_STATE, raw).apply()
        cachedRaw = raw
        cachedState = st
        st
    }

    fun updateState(transform: (CpdailyState) -> CpdailyState): CpdailyState = synchronized(lock) {
        val next = transform(state())
        val raw = next.toJson().toString()
        prefs.edit().putString(KEY_STATE, raw).apply()
        cachedRaw = raw
        cachedState = next
        next
    }

    companion object {
        private const val KEY_CONFIG = "config"
        private const val KEY_STATE = "state"
    }
}
