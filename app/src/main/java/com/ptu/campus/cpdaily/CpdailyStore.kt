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

    fun state(): CpdailyState = synchronized(lock) {
        val raw = prefs.getString(KEY_STATE, null)
        if (raw == null) CpdailyState()
        else runCatching { CpdailyState.fromJson(JSONObject(raw)) }.getOrElse { CpdailyState() }
    }

    fun saveState(st: CpdailyState): CpdailyState = synchronized(lock) {
        prefs.edit().putString(KEY_STATE, st.toJson().toString()).apply()
        st
    }

    fun updateState(transform: (CpdailyState) -> CpdailyState): CpdailyState = synchronized(lock) {
        val next = transform(state())
        prefs.edit().putString(KEY_STATE, next.toJson().toString()).apply()
        next
    }

    companion object {
        private const val KEY_CONFIG = "config"
        private const val KEY_STATE = "state"
    }
}
