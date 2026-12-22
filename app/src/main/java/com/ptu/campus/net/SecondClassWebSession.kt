package com.ptu.campus.net

import org.json.JSONObject
import org.json.JSONTokener

/**
 * 旧版第二课堂 WebView 容器里残留的官方微信授权。
 *
 * 1.8.9–1.9.0 用 WebView 打开官方 H5，页面登录成功后会把
 * `wxUser`（微信 OAuth 结果，含真实 openId）和 `lgInfo`（学校会话，含 token / 学生 id）
 * 写进 `wx.cezone.cn` 的 localStorage。升级 App 不会清掉这份数据，所以原生登录被
 * 「学号已被其他微信用户绑定」挡住时，可以从旧容器里把 openId 找回来，
 * 再走官方 `/basic/user/wechat?openId=…` 换一份新 token。
 *
 * 这里只做纯 JVM 解析，方便单测；WebView 的取值脚本与网络调用在别处。
 */
object SecondClassWebSession {
    data class Found(
        val openId: String = "",
        val token: String = "",
        val userId: String = "",
        val schoolId: String = "",
    ) {
        val hasAny: Boolean get() = openId.isNotBlank() || token.isNotBlank()
    }

    /**
     * 解析 `evaluateJavascript` 的返回值。
     *
     * 脚本返回对象时 WebView 直接给 JSON 文本；脚本返回 `JSON.stringify(...)` 时
     * WebView 还会再 JSON 编码一次（外层带引号）。两种都吃。
     */
    fun parseLocalStorage(raw: String?): Found {
        val root = parseEnvelope(raw) ?: return Found()
        val wx = embedded(root, "wxUser")
        val lg = embedded(root, "lgInfo")

        val openId = firstNonBlank(
            wx?.optString("openId").orEmpty(),
            lg?.optString("openId").orEmpty(),
            lg?.optJSONObject("user")?.optString("openId").orEmpty(),
        ).takeIf { looksLikeOpenId(it) }.orEmpty()

        val token = firstNonBlank(
            lg?.optString("token").orEmpty(),
            lg?.optString("accessToken").orEmpty(),
            lg?.optJSONObject("userLoginResp")?.optString("token").orEmpty(),
        ).takeIf { looksLikeToken(it) }.orEmpty()

        val user = lg?.optJSONObject("user")
        val sf = lg?.optJSONObject("studentFile") ?: user?.optJSONObject("studentFile")
        val userId = firstNonBlank(
            lg?.optString("id").orEmpty(),
            lg?.optString("userId").orEmpty(),
            lg?.optString("studentUserId").orEmpty(),
            user?.optString("id").orEmpty(),
            user?.optString("userId").orEmpty(),
            sf?.optString("userId").orEmpty(),
            sf?.optString("studentUserId").orEmpty(),
            sf?.optString("id").orEmpty(),
        )
        val schoolId = firstNonBlank(
            lg?.optString("schoolId").orEmpty(),
            wx?.optString("schoolId").orEmpty(),
            sf?.optString("schoolId").orEmpty(),
        )
        return Found(openId, token, userId, schoolId)
    }

    /** 微信网页授权的 openId：`o` 开头，后跟 20–40 位字母数字 / `-` / `_`。 */
    fun looksLikeOpenId(value: String): Boolean {
        val v = value.trim()
        if (v.length !in 21..41 || !v.startsWith("o")) return false
        return v.drop(1).all { it.isLetterOrDigit() || it == '-' || it == '_' }
    }

    /** 学校下发的会话 token（抓包里是 32 位 hex；放宽到 16–64 位字母数字）。 */
    fun looksLikeToken(value: String): Boolean {
        val v = value.trim()
        return v.length in 16..64 && v.all { it.isLetterOrDigit() || it == '-' || it == '_' }
    }

    private fun parseEnvelope(raw: String?): JSONObject? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text == "null") return null
        return runCatching {
            when (val first = JSONTokener(text).nextValue()) {
                is JSONObject -> first
                is String -> JSONObject(first)
                else -> null
            }
        }.getOrNull()
    }

    /** localStorage 的值本身是字符串；有些版本会是已经解析好的对象，两种都认。 */
    private fun embedded(root: JSONObject, key: String): JSONObject? {
        val v = root.opt(key) ?: return null
        return when (v) {
            is JSONObject -> v
            is String -> {
                val s = v.trim()
                if (s.isEmpty() || s == "null") null else runCatching { JSONObject(s) }.getOrNull()
            }
            else -> null
        }
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() && it != "null" }?.trim().orEmpty()
}
