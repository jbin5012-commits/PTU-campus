package com.ptu.campus.youxi

import android.content.Context
import com.ptu.campus.data.Crypto
import org.json.JSONObject
import java.util.Base64

/** 悠洗会话：只有 Bearer 令牌；账号昵称与手机号一律从 `/auth/user/info` 现取，不落盘。 */
data class YouxiSession(val token: String)

/**
 * 读取本地会话的结果。
 * 解密失败必须是「暂时读不出来」而不是「没有登录」——否则一次密钥库抖动就会覆盖掉有效凭证。
 *
 * [Expired] 与 [Empty] 的区别：密文完好、令牌格式也对，只是 JWT 的 `exp` 已经过了。
 * 这种情况仍要保留密文（不删、不清空），界面据此显示「登录已过期」并允许重试，
 * 而不是莫名其妙地回到登录页。
 */
sealed class YouxiSessionLoad {
    data object Empty : YouxiSessionLoad()
    data class Ready(val session: YouxiSession) : YouxiSessionLoad()
    data class Expired(val session: YouxiSession) : YouxiSessionLoad()
    data object Unreadable : YouxiSessionLoad()
}

/**
 * 从 JWT 载荷里读 `exp`（秒）。读不出来返回 null —— 只有「确认已过期」才当作过期，
 * 解析不了的一律按可用处理，绝不因为本地解析失败就把用户踢下线。
 * 悠洗的令牌是 HS384、有效期 180 天，`exp` 一定存在。
 */
internal object YouxiTokenExpiry {
    /** 允许的时钟偏差：本机时间快几分钟也不能把有效令牌判死。 */
    private const val CLOCK_SKEW_SEC = 5 * 60L

    fun expiresAtMillis(token: String): Long? {
        val payload = token.split('.').getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
        val json = runCatching {
            val bytes = Base64.getUrlDecoder().decode(payload)
            JSONObject(String(bytes, Charsets.UTF_8))
        }.getOrNull() ?: return null
        val exp = json.optLong("exp", 0L)
        return if (exp > 0L) exp * 1000L else null
    }

    /** nowMs 晚于 exp（允许时钟偏差）才算过期；没有 exp 或解析失败不算。 */
    fun isExpired(token: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val exp = expiresAtMillis(token) ?: return false
        return nowMs - CLOCK_SKEW_SEC * 1000L >= exp
    }
}

/** 先把密文完整算出来再提交，任何一半为空都拒绝写入，避免半截凭证。 */
internal object YouxiSessionCodec {
    fun encode(token: String, encrypt: (String) -> String?): String? {
        if (token.isBlank()) return null
        val cipher = runCatching { encrypt(token) }.getOrNull()
        return cipher?.takeIf { it.isNotBlank() }
    }

    fun decode(cipher: String?, decrypt: (String) -> String?): YouxiSession? {
        if (cipher.isNullOrBlank()) return null
        val token = runCatching { decrypt(cipher) }.getOrNull()?.trim()
        if (token.isNullOrBlank() || !YouxiClient.looksLikeToken(token)) return null
        return YouxiSession(token)
    }
}

/**
 * 会话独立存放：令牌用 AndroidKeyStore 的 AES-GCM 加密，
 * 不进入 AppData、不参与导出、不写日志，退出登录时连同密文一起清除。
 */
class YouxiSessionStore(
    context: Context,
    private val encrypt: (String) -> String? = { Crypto.encryptOrNull(it) },
    private val decrypt: (String) -> String? = { Crypto.decryptOrNull(it) },
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): YouxiSession? = when (val state = loadState()) {
        is YouxiSessionLoad.Ready -> state.session
        else -> null
    }

    /** 只读取与解密，不写回、不清除；异常时返回 Unreadable 供界面提示重试。 */
    fun loadState(): YouxiSessionLoad {
        val cipher = runCatching { prefs.getString(KEY_TOKEN, null) }.getOrNull()
        if (cipher.isNullOrBlank()) return YouxiSessionLoad.Empty
        val session = YouxiSessionCodec.decode(cipher, decrypt) ?: return YouxiSessionLoad.Unreadable
        if (YouxiTokenExpiry.isExpired(session.token)) return YouxiSessionLoad.Expired(session)
        return YouxiSessionLoad.Ready(session)
    }

    /** 同步提交（调用方负责放在 IO 线程）；失败时不会清空旧密文。 */
    fun save(session: YouxiSession): Boolean {
        val cipher = YouxiSessionCodec.encode(session.token, encrypt) ?: return false
        return runCatching {
            prefs.edit().putString(KEY_TOKEN, cipher).commit()
        }.getOrDefault(false)
    }

    fun clear(): Boolean = runCatching {
        prefs.edit().remove(KEY_TOKEN).commit()
    }.getOrDefault(false)

    private companion object {
        const val PREFS_NAME = "ptu_youxi"
        const val KEY_TOKEN = "authorization"
    }
}
