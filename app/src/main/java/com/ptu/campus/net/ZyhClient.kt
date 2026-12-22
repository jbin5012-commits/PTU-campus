package com.ptu.campus.net

import com.ptu.campus.data.ZyhData
import com.ptu.campus.data.ZyhHoursRow
import com.ptu.campus.data.ZyhLoginOutcome
import com.ptu.campus.data.ZyhNavItem
import com.ptu.campus.data.ZyhProfile
import com.ptu.campus.data.ZyhSummary
import com.ptu.campus.util.HttpClients
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * 志愿汇（`api.zyh365.com`，包名 `com.zzw.october`）只读客户端。
 *
 * 协议全部来自 2026-12-22 真机抓包 `api.zyh365.com_2026_12_22_21_13_24.har`，
 * 并已用 Python 侧 `zyh_client` 跑通活体（登录 → 汇总 → 明细，全部 errCode=0000）。
 *
 * | 用途 | 方法 | 路径 |
 * |---|---|---|
 * | 账号密码登录 | POST | `/api/volunteer/login_app.do` |
 * | 会话探针 | POST | `/api/volunteer/securityStatus.do` |
 * | 汇总时长 | POST | `/api/volunteerinfo/getvolunteerbyId.do` |
 * | 荣誉时数明细 | POST | `/api/volunteer/historyHours.do` |
 * | 按年活动时数 | POST | `/api/activity/hoursList.do` |
 *
 * 三个反直觉、但抓包实证的点，改动前务必看完：
 *
 * 1. **网关签名只校验"有没有"，不校验"对不对"**。每个表单都要带
 *    `AccessKeyId / SignatureMethod / SignatureNonce / SignatureVersion / Signature / Timestamp / Format`，
 *    而 `Signature` 填任何非空串都返回 `0000`（原 `sign_probe.json` 的 `F_fake_signature` 也是 `0000`）。
 *    真正的 HMAC-SHA1 密钥在客户端 native 层，服务端并未按它校验。
 *
 * 2. **鉴权靠请求头，不靠 query**。`token`（业务 UUID）、`Authorization`（= 登录返回的 `at` JWT）、
 *    `User-Id`（= `zyzid`）三个缺一即 `401 E5000`；`Platform-Id` 必须是 `1`，填 `2` 也 401。
 *
 * 3. **单点登录**。每次 `login_app.do` 成功都会把旧 token 顶掉，旧会话后续请求返回
 *    `0602 你的账号于 xx 在其他设备上登录`。所以这里**不在后台自动重登**，
 *    只把 0602 翻译成"请重新登录"，避免把用户正在用的手机端挤下线。
 *
 * **只读**：本类没有任何写操作。报名、签到、时长申报都回官方 App。
 */
class ZyhClient(
    private val token: String = "",
    private val at: String = "",
    private val zyzid: String = "",
    private val base: String = BASE,
    private val http: OkHttpClient = defaultHttp(),
) {

    /** 统一返回：`ok` 为真时 `value` 可用；失败带可直接展示的中文原因。 */
    data class Result<T>(
        val ok: Boolean,
        val value: T? = null,
        val message: String = "",
        /** 明确被服务端拒绝（E5000 / 0602），需要重新登录。 */
        val unauthorized: Boolean = false,
    )

    // ================================================================ 登录

    /**
     * 账号密码登录。
     *
     * @param account 手机号 / 身份证号 / 登录名，服务端统一按 `username` 收。
     * @param password 明文即可：抓包里 `password=1234567a` 直接登成功。
     *   `passwordRSA=1` 那条走的是客户端 RSA 密文，本应用不需要（也拿不到公钥），所以恒定走明文。
     */
    fun login(account: String, password: String): ZyhLoginOutcome {
        val acct = account.trim()
        val pwd = password
        if (acct.isEmpty()) return ZyhLoginOutcome(false, message = "请输入手机号 / 身份证号")
        if (pwd.isEmpty()) return ZyhLoginOutcome(false, message = "请输入密码")

        val form = gatewayForm()
            .add("username", acct)
            .add("password", pwd)
            .add("app_zyzid", "")
            .build()
        val request = Request.Builder()
            .url(base + "volunteer/login_app.do")
            .headers(loginHeaders())
            .post(form)
            .build()
        return try {
            http.newCall(request).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(text) }.getOrNull()
                    ?: return ZyhLoginOutcome(false, message = "登录响应无法解析：${text.take(80)}")
                val code = json.optString("errCode", "")
                if (code != OK) {
                    return ZyhLoginOutcome(false, message = loginErrorText(code, json.optString("message"), acct))
                }
                val t = json.optString("token")
                val a = json.optString("at")
                val z = json.optString("zyzid")
                if (t.isBlank() || a.isBlank() || z.isBlank()) {
                    return ZyhLoginOutcome(false, message = "登录成功但服务器没有返回完整会话，请稍后重试")
                }
                ZyhLoginOutcome(
                    ok = true,
                    token = t,
                    at = a,
                    rt = json.optString("rt"),
                    zyzid = z,
                    shareToken = json.optString("shareToken"),
                    nickname = json.optString("nickname"),
                    mobile = json.optString("mobile"),
                    message = "登录成功",
                )
            }
        } catch (e: Exception) {
            ZyhLoginOutcome(false, message = "网络请求失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    /**
     * 会话探针。返回 `true` 表示三件套仍然有效。
     *
     * 必须带 `volunteerId` 与 `deviceInfo`：漏了 `deviceInfo` 服务端回
     * `E0002 Required String parameter 'deviceInfo' is not present`（实测）。
     */
    fun probe(): Result<Boolean> {
        if (!hasSession()) return Result(false, message = "还没有登录志愿汇", unauthorized = true)
        val form = gatewayForm()
            .add("volunteerId", zyzid)
            .add("deviceInfo", DEVICE_INFO)
            .build()
        return post("volunteer/securityStatus.do", form).let { r ->
            when {
                r.ok -> Result(true, true)
                r.unauthorized -> Result(false, message = r.message, unauthorized = true)
                else -> Result(false, message = r.message)
            }
        }
    }

    // ================================================================ 汇总

    /** 汇总：三项时长 + 益币 + 排名 + 资料。 */
    fun summary(): Result<ZyhData> {
        if (!hasSession()) return Result(false, message = "还没有登录志愿汇", unauthorized = true)
        val form = gatewayForm()
            .add("app_zyzid", zyzid)
            .add("type", "login")
            .build()
        val r = post("volunteerinfo/getvolunteerbyId.do", form)
        if (!r.ok) return Result(false, message = r.message, unauthorized = r.unauthorized)
        val json = r.json ?: return Result(false, message = "响应为空")

        val info = json.optJSONObject("info")
        val profile = ZyhProfile(
            zyzid = info.str("zyzid").ifBlank { zyzid },
            realName = info.str("real_name"),
            username = info.str("username"),
            nickname = info.str("nickname"),
            mobile = info.str("mobile"),
            sex = info.str("sex"),
            birthday = info.str("birthday"),
            provinceName = info.str("province_name"),
            cityName = info.str("city_name"),
            countyName = info.str("county_name"),
            vcode = info.str("vcode"),
            createTime = info.num("createtime").toLong(),
            avatar = info.str("avatar"),
            description = info.str("description"),
            starLevel = info?.optInt("star_level", 0) ?: 0,
        )
        val summary = ZyhSummary(
            total = json.num("hours_totalduration").toDouble(),
            system = json.num("hours_system").toDouble(),
            history = json.num("hours_history").toDouble(),
            train = json.num("trainTime").toDouble(),
            points = json.num("points").toDouble(),
            ranking = json.optString("ranking", ""),
        )
        val nav = mutableListOf<ZyhNavItem>()
        json.optJSONArray("nav")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                nav += ZyhNavItem(
                    name = o.optString("name", ""),
                    value = o.opt("value")?.toString() ?: "",
                    url = o.optString("url", ""),
                )
            }
        }
        return Result(
            true,
            ZyhData(
                synced = true,
                updatedAt = System.currentTimeMillis(),
                sessionValid = true,
                profile = profile,
                summary = summary,
                nav = nav,
            ),
        )
    }

    // ================================================================ 明细

    /** 荣誉时数明细（分页）。 */
    fun history(page: Int = 1, rows: Int = ROWS): Result<Pair<List<ZyhHoursRow>, Int>> {
        if (!hasSession()) return Result(false, message = "还没有登录志愿汇", unauthorized = true)
        val form = gatewayForm()
            .add("zyzid", zyzid)
            .add("page", page.toString())
            .add("rows", rows.toString())
            .add("isUnNeedTotal", "true")
            .build()
        return parseRows(post("volunteer/historyHours.do", form))
    }

    /** 按年份查活动（信用）时数。 */
    fun activity(year: Int, page: Int = 1, rows: Int = ROWS): Result<Pair<List<ZyhHoursRow>, Int>> {
        if (!hasSession()) return Result(false, message = "还没有登录志愿汇", unauthorized = true)
        val form = gatewayForm()
            .add("zyzid", zyzid)
            .add("page", page.toString())
            .add("rows", rows.toString())
            .add("year", year.toString())
            .add("isUnNeedTotal", "true")
            .build()
        return parseRows(post("activity/hoursList.do", form))
    }

    // ================================================================ 内部

    private class PostState(
        val ok: Boolean,
        val json: JSONObject? = null,
        val message: String = "",
        val unauthorized: Boolean = false,
    )

    private fun post(path: String, form: FormBody): PostState {
        val request = Request.Builder()
            .url(base + path)
            .headers(sessionHeaders())
            .post(form)
            .build()
        return try {
            http.newCall(request).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(text) }.getOrNull()
                if (json == null) {
                    return PostState(
                        false,
                        message = if (resp.isSuccessful) "响应无法解析：${text.take(60)}"
                        else "请求失败（HTTP ${resp.code}）",
                        unauthorized = resp.code == 401 || resp.code == 403,
                    )
                }
                val code = json.optString("errCode", "")
                when {
                    code == OK -> PostState(true, json)
                    code == E5000 -> PostState(false, json, "登录已失效：请重新登录志愿汇", true)
                    code == SSO_KICKED -> PostState(false, json, "账号已在其他设备登录，请重新登录", true)
                    code.isBlank() -> PostState(true, json)
                    else -> PostState(false, json, json.optString("message").ifBlank { "请求失败（$code）" })
                }
            }
        } catch (e: Exception) {
            PostState(false, message = "网络请求失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun parseRows(r: PostState): Result<Pair<List<ZyhHoursRow>, Int>> {
        if (!r.ok) return Result(false, message = r.message, unauthorized = r.unauthorized)
        val json = r.json ?: return Result(false, message = "响应为空")
        val rows = mutableListOf<ZyhHoursRow>()
        json.optJSONArray("data")?.let { arr -> fillRows(arr, rows) }
        // 总条数：`totoalcount` 是服务端自己的拼写错误，只读不改。
        val total = json.optInt("totoalcount", json.optInt("totalcount", rows.size))
        return Result(true, rows to total)
    }

    private fun fillRows(arr: JSONArray, out: MutableList<ZyhHoursRow>) {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out += ZyhHoursRow(
                id = o.str("_id").ifBlank { o.str("id") },
                title = o.str("title").ifBlank { o.str("name") },
                deptName = o.str("deptName"),
                deptId = o.str("deptId"),
                hours = o.num("hours").toDouble(),
                createTime = o.num("create_time").toLong(),
                createUser = o.str("createUser"),
                type = o.optInt("type", 0),
                volunteerName = o.str("volunteername"),
            )
        }
    }

    /** 公共业务参数 + 网关签名五件套。签名只求存在，值固定即可。 */
    private fun gatewayForm(): FormBody.Builder = FormBody.Builder()
        .add("app_city", APP_CITY)
        .add("AccessKeyId", ACCESS_KEY_ID)
        .add("SignatureMethod", SIGNATURE_METHOD)
        .add("SignatureNonce", SIGNATURE_NONCE)
        .add("SignatureVersion", SIGNATURE_VERSION)
        .add("Signature", SIGNATURE_PLACEHOLDER)
        .add("app_id", APP_ID)
        .add("sourceid", SOURCE_ID)
        .add("Timestamp", utcStamp())
        .add("Format", "json")
        .add("CurrentVersion", APP_VERSION)

    /** 登录页：App 用 WebView UA，且会话头留空（服务端接受）。 */
    private fun loginHeaders(): okhttp3.Headers = okhttp3.Headers.Builder()
        .add("Accept-Language", "zh-CN,zh;q=0.8")
        .add("User-Agent", UA_LOGIN)
        .add("token", "")
        .add("appid", APP_ID)
        .add("version", APP_VERSION)
        .add("App-Version", APP_VERSION)
        .add("Authorization", "")
        .add("User-Id", "")
        .add("Platform-Id", PLATFORM_ID)
        .add("Os-Type", OS_TYPE)
        .add("Device-Type", DEVICE_TYPE)
        .add("Device-Id", DEVICE_ID)
        .add("Location-Info", LOCATION_INFO)
        .build()

    /** 已登录请求：鉴权三件套（token / Authorization / User-Id）+ 设备头。 */
    private fun sessionHeaders(): okhttp3.Headers = okhttp3.Headers.Builder()
        .add("User-Agent", UA_API)
        .add("token", token)
        .add("appid", APP_ID)
        .add("version", APP_VERSION)
        .add("App-Version", APP_VERSION)
        .add("Authorization", at)
        .add("User-Id", zyzid)
        .add("Platform-Id", PLATFORM_ID)
        .add("Os-Type", OS_TYPE)
        .add("Device-Type", DEVICE_TYPE)
        .add("Device-Id", DEVICE_ID)
        .add("Location-Info", LOCATION_INFO)
        .build()

    fun hasSession(): Boolean = token.isNotBlank() && at.isNotBlank() && zyzid.isNotBlank()

    private fun loginErrorText(code: String, message: String?, account: String): String = when (code) {
        BAD_CREDENTIAL -> "账号或密码不正确。志愿汇支持手机号 / 身份证号登录，也可以稍后在官方 App 里改密码后重试"
        SSO_KICKED -> "账号已在其他设备登录，请重新登录"
        E5000 -> "登录凭据校验失败，请稍后重试"
        MISSING_PARAM, BAD_PARAM -> message?.takeIf { it.isNotBlank() } ?: "请求参数有误"
        else -> message?.takeIf { it.isNotBlank() } ?: "登录失败（$code）"
    }.let { if (account.isBlank()) "请先输入账号" else it }

    private fun JSONObject?.str(key: String): String {
        val v = this?.opt(key) ?: return ""
        if (v == JSONObject.NULL) return ""
        return v.toString().takeIf { it != "null" } ?: ""
    }

    private fun JSONObject?.num(key: String): Double {
        val v = this?.opt(key) ?: return 0.0
        return when (v) {
            is Number -> v.toDouble()
            is String -> v.toDoubleOrNull() ?: 0.0
            else -> 0.0
        }
    }

    private fun utcStamp(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date())

    companion object {
        /** 与抓包一致；末尾斜杠不能少。 */
        const val BASE = "https://api.zyh365.com/api/"

        const val APP_VERSION = "5.9.5"
        const val APP_ID = "android"
        const val SOURCE_ID = "android"

        /** 莆田市的城市标识；只影响部分接口的默认地区，不参与鉴权。 */
        const val APP_CITY = "1476084112357230b88eba11e682992c56dcba85b9"

        const val ACCESS_KEY_ID = "16437d7b750546789da84ee4d50e92f2"
        const val SIGNATURE_METHOD = "HMAC-SHA1"
        const val SIGNATURE_VERSION = "1.0"
        const val SIGNATURE_NONCE = "1234567890"

        /** 任意非空串均可通过（服务端只校验存在性）。 */
        const val SIGNATURE_PLACEHOLDER = "3cRDAqIsaLOsWMfzImAB0nfEMfI="

        /** 必须是 "1"；"2" 实测 401。 */
        const val PLATFORM_ID = "1"
        const val OS_TYPE = "2"
        const val DEVICE_TYPE = "OnePlus PKG110"
        const val LOCATION_INFO = "0.0;0.0"

        /** 抓包里就是 64 个 0。 */
        const val DEVICE_ID = "0000000000000000000000000000000000000000000000000000000000000000"

        /** securityStatus 必填，否则 E0002。 */
        const val DEVICE_INFO = "{\"deviceId\":\"\",\"deviceName\":\"OP5D2BL1\"}"

        const val UA_LOGIN =
            "Mozilla/5.0 (Linux; U; Android 17; zh-cn; PKG110 Build/UKQ1.231108.001) " +
                "AppleWebKit/533.1 (KHTML, like Gecko) Version/5.0 Mobile Safari/533.1"
        const val UA_API = "okhttp/4.12.0"

        const val ROWS = 10

        const val OK = "0000"
        const val MISSING_PARAM = "0001"
        const val BAD_PARAM = "0002"
        const val BAD_CREDENTIAL = "0015"
        /** 单点登录被顶下线。 */
        const val SSO_KICKED = "0602"
        const val E5000 = "E5000"

        fun defaultHttp(): OkHttpClient = HttpClients.builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
