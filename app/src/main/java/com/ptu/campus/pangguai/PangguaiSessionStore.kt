package com.ptu.campus.pangguai

import android.content.Context
import com.ptu.campus.data.Crypto

data class PangguaiSession(val token: String, val phone: String)

/** 读取本地会话的结果；临时解密失败不能当作“没有登录”而覆盖旧密文。 */
sealed class PangguaiSessionLoad {
    data object Empty : PangguaiSessionLoad()
    data class Ready(val session: PangguaiSession) : PangguaiSessionLoad()
    data object Unreadable : PangguaiSessionLoad()
}

/** 生成两个密文后才允许提交，任何一半失败或得到空串都拒绝写入。 */
internal data class EncodedPangguaiSession(val token: String, val phone: String)

internal object PangguaiSessionCodec {
    fun encode(session: PangguaiSession, encrypt: (String) -> String?): EncodedPangguaiSession? {
        if (session.token.isBlank() || session.phone.isBlank()) return null
        val token = runCatching { encrypt(session.token) }.getOrNull()
        if (token.isNullOrBlank()) return null
        val phone = runCatching { encrypt(session.phone) }.getOrNull()
        if (phone.isNullOrBlank()) return null
        return EncodedPangguaiSession(token = token, phone = phone)
    }

    fun decode(tokenCipher: String?, phoneCipher: String?, decrypt: (String) -> String?): PangguaiSession? {
        if (tokenCipher.isNullOrBlank()) return null
        val token = runCatching { decrypt(tokenCipher) }.getOrNull()
        if (token.isNullOrBlank()) return null
        val phone = phoneCipher?.takeIf { it.isNotBlank() }
            ?.let { runCatching { decrypt(it) }.getOrNull() }
            ?.trim()
            .orEmpty()
        return PangguaiSession(token = token, phone = phone)
    }
}

/**
 * 登录凭证独立存放：token 与手机号都用 AndroidKeyStore 的 AES-GCM 加密，
 * 不进入 AppData、不参与导出，也不写日志。旧密文格式与 SharedPreferences 文件名保持不变。
 */
class PangguaiSessionStore(
    context: Context,
    private val encrypt: (String) -> String? = { Crypto.encryptOrNull(it) },
    private val decrypt: (String) -> String? = { Crypto.decryptOrNull(it) },
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): PangguaiSession? = when (val result = loadState()) {
        is PangguaiSessionLoad.Ready -> result.session
        else -> null
    }

    /** 只读取与解密，不写回、不清除；异常时返回 Unreadable 供界面提示稍后重试。 */
    fun loadState(): PangguaiSessionLoad {
        val tokenCipher = runCatching { prefs.getString(KEY_TOKEN, null) }.getOrNull()
        if (tokenCipher.isNullOrBlank()) return PangguaiSessionLoad.Empty
        val phoneCipher = runCatching { prefs.getString(KEY_PHONE, null) }.getOrNull()
        val session = PangguaiSessionCodec.decode(tokenCipher, phoneCipher, decrypt)
            ?: return PangguaiSessionLoad.Unreadable
        return PangguaiSessionLoad.Ready(session)
    }

    /**
     * 同步提交（调用方负责放在 IO 线程）。返回 false 时没有写入新凭证；
     * 不会通过清空 prefs 来“修复”失败，因此不会破坏机器上原有的有效凭证。
     */
    fun save(session: PangguaiSession): Boolean {
        val encoded = PangguaiSessionCodec.encode(session, encrypt) ?: return false
        return runCatching {
            prefs.edit()
                .putString(KEY_TOKEN, encoded.token)
                .putString(KEY_PHONE, encoded.phone)
                .commit()
        }.getOrDefault(false)
    }

    /** 退出登录 / 过期时清除本模块保存的全部凭证，返回是否提交成功。 */
    fun clear(): Boolean = runCatching {
        prefs.edit().remove(KEY_TOKEN).remove(KEY_PHONE).commit()
    }.getOrDefault(false)

    private companion object {
        const val PREFS_NAME = "ptu_pangguai"
        const val KEY_TOKEN = "authorization"
        const val KEY_PHONE = "phone"
    }
}
