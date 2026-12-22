package com.ptu.campus.net

import android.content.Context
import android.content.SharedPreferences

/**
 * 第二课堂会话（Authorization 四段 + Cookie 串）的落盘。
 *
 * 单独用一份 SharedPreferences 而不是塞进 [com.ptu.campus.data.AppData]：
 *  - 这两段是**凭据**，不该出现在「设置 → 导出备份」里，
 *    也不该被桌面小组件、诊断报告随手读到；
 *  - 会话失效时整份删掉即可，不用改 AppData 的 schema。
 *
 * 与图书馆 [LibtopClient] 同一个思路（它把 authorization 存在 `ptu_library` 里）。
 */
class SecondClassSessionStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 当前 Authorization 四段；没有或损坏返回 null。 */
    fun auth(): SecondClassAuth.Parts? =
        prefs.getString(KEY_AUTH, null)?.let { SecondClassAuth.deserialize(it) }

    fun saveAuth(parts: SecondClassAuth.Parts) {
        prefs.edit().putString(KEY_AUTH, SecondClassAuth.serialize(parts)).apply()
    }

    fun saveAuth(raw: String) {
        SecondClassAuth.parse(raw)?.let { saveAuth(it) }
    }

    /** 直接拿可发送的 Authorization 值。 */
    fun authHeader(): String = auth()?.encode().orEmpty()

    /**
     * 登录后服务端发的 token（Authorization 四段里的第 4 段）。
     * 它是唯一不能本地生成的部分；请求头的时间戳、随机串、md5 签名每次现算。
     */
    fun token(): String = auth()?.salt.orEmpty()

    /** 原生登录成功后保存 token。前三段只是占位（真实请求头由 [SecondClassAuth.signUrl] 生成）。 */
    fun saveToken(token: String) {
        val t = token.trim()
        if (t.isEmpty()) return
        saveAuth(SecondClassAuth.Parts(SecondClassAuth.nowStamp(), "native", "native", t))
    }

    fun hasAuth(): Boolean = auth() != null

    /** 官方页面 Cookie（`k=v; k2=v2`），用于与 Authorization 并行走 Cookie 鉴权。 */
    fun cookieHeader(): String = prefs.getString(KEY_COOKIE, null).orEmpty()

    /**
     * 合并新 Cookie：按名字覆盖，保留已有但本次没出现的条目。
     * WebView 那边给的是整串，逐条合并可以避免某个请求只带了部分 Cookie 时把其它冲掉。
     */
    fun mergeCookie(header: String) {
        val incoming = parseCookieHeader(header)
        if (incoming.isEmpty()) return
        val merged = LinkedHashMap<String, String>()
        parseCookieHeader(cookieHeader()).forEach { (k, v) -> merged[k] = v }
        incoming.forEach { (k, v) -> merged[k] = v }
        prefs.edit().putString(KEY_COOKIE, merged.entries.joinToString("; ") { "${it.key}=${it.value}" }).apply()
    }

    fun saveCookie(header: String) {
        val s = header.trim()
        if (s.isNotEmpty()) prefs.edit().putString(KEY_COOKIE, s).apply()
    }

    /** 是否还存着学生 id / 学校 id（同步时要用）。 */
    fun studentUserId(): String = prefs.getString(KEY_UID, null).orEmpty()
    fun schoolId(): String = prefs.getString(KEY_SCHOOL, null).orEmpty()

    /**
     * 微信网页授权拿到的真实 openId（1.9.2 起）。
     *
     * 它只在登录那一刻有用（bind 时服务端要核对），但会让重复登录免于再走一次微信：
     * 已经绑过微信的学号可以先用它换 token（见 [SecondClassLoginClient.recoverByOpenId]）。
     */
    fun openId(): String = prefs.getString(KEY_OPEN_ID, null).orEmpty()

    fun saveOpenId(openId: String) {
        val v = openId.trim()
        prefs.edit().apply { if (v.isBlank()) remove(KEY_OPEN_ID) else putString(KEY_OPEN_ID, v) }.apply()
    }

    fun saveIdentity(studentUserId: String, schoolId: String) {
        prefs.edit()
            .putString(KEY_UID, studentUserId.trim())
            .putString(KEY_SCHOOL, schoolId.trim())
            .apply()
    }

    /** 最近一次成功同步的时间，用于界面显示「几分钟前」。 */
    fun lastSyncAt(): Long = prefs.getLong(KEY_LAST_SYNC, 0L)
    fun markSynced(at: Long = System.currentTimeMillis()) = prefs.edit().putLong(KEY_LAST_SYNC, at).apply()

    fun hasSession(): Boolean = hasAuth() || hasIdentityPair()

    private fun hasIdentityPair(): Boolean = studentUserId().isNotBlank()

    /** 退出登录：凭据与本机记录一起清掉。 */
    fun clear() = prefs.edit().clear().apply()

    /** 只清凭据、保留学生 id（重新登录后不用再认一次人）。 */
    fun clearAuth() = prefs.edit().remove(KEY_AUTH).remove(KEY_COOKIE).apply()

    companion object {
        private const val PREFS = "ptu_second_classroom"
        private const val KEY_AUTH = "authorization"
        private const val KEY_COOKIE = "cookie"
        private const val KEY_UID = "student_user_id"
        private const val KEY_SCHOOL = "school_id"
        private const val KEY_OPEN_ID = "wechat_open_id"
        private const val KEY_LAST_SYNC = "last_sync_at"

        /** 解析 `a=1; b=2` 形式的 Cookie 串；值里带 `=` 也保留。 */
        fun parseCookieHeader(header: String): Map<String, String> {
            if (header.isBlank()) return emptyMap()
            val out = LinkedHashMap<String, String>()
            header.split(';').forEach { part ->
                val i = part.indexOf('=')
                if (i <= 0) return@forEach
                val k = part.substring(0, i).trim()
                val v = part.substring(i + 1).trim()
                if (k.isEmpty()) return@forEach
                out[k] = v
            }
            return out
        }
    }
}
