package com.ptu.campus.net

import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

/**
 * 第二课堂原生登录（2026-12-22 从官方 H5 还原）。
 *
 * 官方 H5 的登录流程是：微信 OAuth 拿 openId → 学生填「学号 + 身份证后六位 + 头像」→
 * `POST /basic/user/student/bind`（`application/x-www-form-urlencoded`）→
 * 返回带 `token` 的用户对象。本应用没有真实微信客户端，OAuth 页在 WebView 里拿不到 code；
 * 但第二步的 bind 接口本身只校验学号 / 身份证后六位，不校验 openId 是否真由微信签发，
 * 所以这里直接调用同一个接口，凭学生本人输入的证件信息换 token。
 *
 * 参数与官方 H5 的 `stdntLogin` 一一对应：
 * `schoolNo=ptu`、`idNo`（身份证后六位）、`no`（学号）、`headImg`（头像 URL）、
 * `openId`（本机固定生成的设备标识，长度与 openId 一致，以 `o` 开头）、`sysNo=2nd_classroom`。
 *
 * 拿到 token 后把它写进 [SecondClassSessionStore] 的 Authorization 四段第 4 段，
 * 之后每个请求由 [SecondClassAuth.signUrl] 现签（见 [SecondClassClient]）。
 */
class SecondClassLoginClient(
    private val http: OkHttpClient = SecondClassClient.defaultHttp(),
    private val base: String = SecondClassClient.BASE,
) {

    /** 登录成功后拿到的会话。 */
    data class Account(
        val token: String,
        val userId: String,
        val name: String = "",
        val studentNo: String = "",
        val schoolId: String = "",
    )

    data class Outcome(val ok: Boolean, val account: Account? = null, val message: String = "")

    /**
     * 学生登录：学号 + 身份证号后六位。
     *
     * 失败时 [Outcome.message] 直接是服务端的中文原因（例如「身份信息不匹配，请核对后重试！」），
     * 可以原样展示在登录页。
     */
    fun bindStudent(studentNo: String, idNo: String): Outcome {
        val no = studentNo.trim()
        val id = idNo.trim()
        if (no.isEmpty()) return Outcome(false, message = "请输入学号")
        if (id.isEmpty()) return Outcome(false, message = "请输入身份证号后六位")

        val url = base + "/basic/user/student/bind"
        val form = FormBody.Builder()
            .add("schoolNo", SCHOOL_NO)
            .add("idNo", id)
            .add("no", no)
            .add("headImg", DEFAULT_HEAD_IMAGE)
            .add("openId", deviceOpenId())
            .add("sysNo", SecondClassClient.SYS_NO)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", SecondClassClient.UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Origin", SecondClassClient.WEB_BASE)
            .header("Referer", SecondClassClient.WEB_BASE + "/")
            .header("X-Requested-With", "com.tencent.mm")
            // 登录接口本身不需要 token，第四段传空串（与 H5 未登录时 state.token || "" 一致）。
            .header("Authorization", SecondClassAuth.signUrl(url, ""))
            .post(form)
            .build()
        return executeLogin(request)
    }

    /**
     * 用官方微信授权留下的真实 openId 换一份新会话。
     *
     * 学号一旦在官方 H5 里绑定过微信，`/basic/user/student/bind` 就只认当时 OAuth 得到的
     * openId，本机生成的设备标识会被「学号已被其他微信用户绑定」挡回。官方 H5 的
     * `checkLogin` 在微信授权后会调用 `GET /basic/user/wechat?openId=&sysNo=` 取回用户对象
     * （含新 token），这里复用同一条接口；它同样只需要空的第四段签名。
     */
    fun recoverByOpenId(rawOpenId: String): Outcome {
        val openId = rawOpenId.trim()
        if (!SecondClassWebSession.looksLikeOpenId(openId)) {
            return Outcome(false, message = "官方授权标识格式不对，请重新从旧版微信登录里找回")
        }
        val encoded = URLEncoder.encode(openId, "UTF-8")
        val url = "$base/basic/user/wechat?openId=$encoded&sysNo=${SecondClassClient.SYS_NO}"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", SecondClassClient.UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Origin", SecondClassClient.WEB_BASE)
            .header("Referer", SecondClassClient.WEB_BASE + "/")
            .header("X-Requested-With", "com.tencent.mm")
            .header("Authorization", SecondClassAuth.signUrl(url, ""))
            .get()
            .build()
        return executeLogin(request)
    }

    /** 真正发请求并拆包；bind 与 openId 取会话共用同一套错误处理。 */
    private fun executeLogin(request: Request): Outcome {
        return try {
            http.newCall(request).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(text) }.getOrNull()
                if (!resp.isSuccessful) {
                    val msg = first(json, "message", "msg")
                    Outcome(
                        false,
                        message = msg.ifBlank {
                            if (resp.code == 401 || resp.code == 403) "登录请求被拒绝，请稍后重试"
                            else "登录失败（HTTP ${resp.code}），请稍后重试"
                        },
                    )
                } else if (json == null) {
                    Outcome(false, message = "登录响应无法解析：${text.take(80)}")
                } else {
                    parseAccount(json, text)
                }
            }
        } catch (e: Exception) {
            Outcome(false, message = "网络请求失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    internal fun parseAccount(json: JSONObject, raw: String = ""): Outcome {
        // 官方 H5 直接 commit("login", d)，d 就是响应体；兼容 {data:{…}} 与 {userLoginResp:{…}} 信封。
        val dataWrap = json.optJSONObject("data")
        val candidates = listOfNotNull(
            json,
            json.optJSONObject("userLoginResp"),
            json.optJSONObject("user"),
            dataWrap,
            dataWrap?.optJSONObject("userLoginResp"),
            dataWrap?.optJSONObject("user"),
        )
        val data = candidates.firstOrNull { first(it, "token", "accessToken", "authorization").isNotBlank() } ?: json
        val user = data.optJSONObject("user") ?: data
        val token = first(data, "token", "accessToken", "authorization")
        if (token.isBlank()) {
            val msg = first(json, "message", "msg")
            return Outcome(false, message = msg.ifBlank { "登录失败：服务器没有返回会话（${raw.take(60)}）" })
        }
        val sf = data.optJSONObject("studentFile") ?: user.optJSONObject("studentFile")
        val userId = first(data, "id", "userId", "studentUserId").ifBlank {
            first(user, "id", "userId", "studentUserId")
        }.ifBlank {
            first(sf, "userId", "studentUserId", "id")
        }
        if (userId.isBlank()) {
            return Outcome(false, message = "登录成功但服务器没有返回学生 id，请联系开发者")
        }
        val name = first(data, "name").ifBlank { first(user, "name") }.ifBlank { first(sf, "name") }
        val studentNo = first(sf, "no", "studentNo").ifBlank { first(user, "no", "studentNo") }.ifBlank {
            first(data, "no", "studentNo")
        }
        val schoolId = first(data, "schoolId").ifBlank { first(user, "schoolId") }.ifBlank { first(sf, "schoolId") }
        return Outcome(true, Account(token, userId, name, studentNo, schoolId))
    }

    /** 本机稳定的 openId（`o` + 27 位 hex，共 28 位，与微信 openId 形状一致）。 */
    private fun deviceOpenId(): String {
        val seed = android.os.Build.BRAND + "|" + android.os.Build.MODEL + "|" + android.os.Build.ID
        return "o" + SecondClassAuth.md5Hex("ptu-campus-second-class|$seed").take(27)
    }

    private fun first(o: JSONObject?, vararg keys: String): String {
        if (o == null) return ""
        for (k in keys) {
            val v = o.optString(k, "")
            if (v.isNotBlank() && v != "null") return v
        }
        return ""
    }

    companion object {
        /** 与 `/basic/school/no?no=ptu` 返回的学校编号一致。 */
        const val SCHOOL_NO = "ptu"

        /** 官方 H5 头像上传不是登录必需；服务端只要求 headImg 是非空 URL。 */
        const val DEFAULT_HEAD_IMAGE =
            "http://qiniu.2ndclass.cn/activity/202012091628519f83e1fc-c82b-4315-9b8e-c469d4e14898"
    }
}
