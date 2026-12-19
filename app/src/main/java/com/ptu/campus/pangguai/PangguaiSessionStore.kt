package com.ptu.campus.pangguai

import android.content.Context
import com.ptu.campus.data.Crypto

data class PangguaiSession(val token: String, val phone: String)

/**
 * 登录凭证独立存放：token 与手机号都用 AndroidKeyStore 的 AES-GCM 加密，
 * 不进入 AppData、不参与导出，也不写日志。
 */
class PangguaiSessionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): PangguaiSession? {
        val token = runCatching { Crypto.decrypt(prefs.getString(KEY_TOKEN, "").orEmpty()) }.getOrDefault("")
        if (token.isBlank()) return null
        val phone = runCatching { Crypto.decrypt(prefs.getString(KEY_PHONE, "").orEmpty()) }.getOrDefault("")
        return PangguaiSession(token = token, phone = phone)
    }

    fun save(session: PangguaiSession) {
        prefs.edit()
            .putString(KEY_TOKEN, Crypto.encrypt(session.token))
            .putString(KEY_PHONE, Crypto.encrypt(session.phone))
            .apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val PREFS_NAME = "ptu_pangguai"
        const val KEY_TOKEN = "authorization"
        const val KEY_PHONE = "phone"
    }
}
