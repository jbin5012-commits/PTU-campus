package com.ptu.campus.net

import android.content.Context
import android.content.SharedPreferences

/**
 * 志愿汇（zyh365）会话落盘。
 *
 * 一次登录会拿到三样东西，缺一样都过不了网关：
 *  - `token`        业务会话 UUID（36 位），请求头 `token`；
 *  - `at`           access token（JWT，7 天），请求头 `Authorization`；
 *  - `zyzid`        志愿者标识，请求头 `User-Id`，同时是业务参数 `zyzid` / `app_zyzid`。
 *
 * 和 [SecondClassSessionStore] 一样单独一份 SharedPreferences：
 * 这是凭据，不该进「导出备份」，也不该被小组件与诊断报告读到；
 * 会话失效时整份删掉即可，不动 AppData 的 schema。
 */
class ZyhSessionStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun token(): String = prefs.getString(KEY_TOKEN, null).orEmpty()
    fun at(): String = prefs.getString(KEY_AT, null).orEmpty()
    fun rt(): String = prefs.getString(KEY_RT, null).orEmpty()
    fun zyzid(): String = prefs.getString(KEY_ZYZID, null).orEmpty()
    fun shareToken(): String = prefs.getString(KEY_SHARE, null).orEmpty()

    /** 昵称 / 手机号只用于界面展示，不是凭据。 */
    fun nickname(): String = prefs.getString(KEY_NICK, null).orEmpty()
    fun mobile(): String = prefs.getString(KEY_MOBILE, null).orEmpty()

    fun save(
        token: String,
        at: String,
        rt: String,
        zyzid: String,
        shareToken: String = "",
        nickname: String = "",
        mobile: String = "",
        loginAt: Long = System.currentTimeMillis(),
    ) {
        prefs.edit()
            .putString(KEY_TOKEN, token.trim())
            .putString(KEY_AT, at.trim())
            .putString(KEY_RT, rt.trim())
            .putString(KEY_ZYZID, zyzid.trim())
            .putString(KEY_SHARE, shareToken.trim())
            .putString(KEY_NICK, nickname.trim())
            .putString(KEY_MOBILE, mobile.trim())
            .putLong(KEY_LOGIN_AT, loginAt)
            .apply()
    }

    /** 登录返回的是同一个志愿者时，只刷新 token 三件套。 */
    fun updateTokens(token: String, at: String, rt: String) {
        prefs.edit()
            .putString(KEY_TOKEN, token.trim())
            .putString(KEY_AT, at.trim())
            .putString(KEY_RT, rt.trim())
            .apply()
    }

    /** 三个鉴权头都齐才算有会话（缺任何一个服务端都回 401 E5000）。 */
    fun hasSession(): Boolean = token().isNotBlank() && at().isNotBlank() && zyzid().isNotBlank()

    /** 登录时间（毫秒）；`at` 的 JWT 有效期 7 天，界面据此提示重新登录。 */
    fun loginAt(): Long = prefs.getLong(KEY_LOGIN_AT, 0L)

    /** `at` 是否可能已过期：7 天减去半天的余量。 */
    fun accessTokenLikelyExpired(now: Long = System.currentTimeMillis()): Boolean {
        val at = loginAt()
        if (at <= 0L) return false
        return now - at > ACCESS_TOKEN_TTL_MS - 12 * 60 * 60 * 1000L
    }

    /** 最近一次成功同步的时间，界面显示「几分钟前」。 */
    fun lastSyncAt(): Long = prefs.getLong(KEY_LAST_SYNC, 0L)
    fun markSynced(at: Long = System.currentTimeMillis()) = prefs.edit().putLong(KEY_LAST_SYNC, at).apply()

    /** 退出登录：凭据与展示信息一起清掉。 */
    fun clear() = prefs.edit().clear().apply()

    /** 只清凭据、保留上次同步时间（用于「同步健康」里显示历史）。 */
    fun clearAuth() = prefs.edit()
        .remove(KEY_TOKEN).remove(KEY_AT).remove(KEY_RT)
        .remove(KEY_ZYZID).remove(KEY_SHARE)
        .apply()

    companion object {
        /** `at` 的 JWT `exp - iat` 实测为 7 天。 */
        const val ACCESS_TOKEN_TTL_MS = 7L * 24 * 60 * 60 * 1000

        private const val PREFS = "ptu_zyh_session"
        private const val KEY_TOKEN = "token"
        private const val KEY_AT = "at"
        private const val KEY_RT = "rt"
        private const val KEY_ZYZID = "zyzid"
        private const val KEY_SHARE = "share_token"
        private const val KEY_NICK = "nickname"
        private const val KEY_MOBILE = "mobile"
        private const val KEY_LOGIN_AT = "login_at"
        private const val KEY_LAST_SYNC = "last_sync_at"
    }
}
