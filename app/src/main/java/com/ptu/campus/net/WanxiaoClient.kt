package com.ptu.campus.net

import com.ptu.campus.util.HttpClients

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import java.security.cert.X509Certificate

/**
 * 完美校园（17wanxiao / 新开普）真实协议客户端。
 *
 * 协议（实测 2026-12，来自官方 App 与 ReaJason/17wanxiaoCheckin 验证）：
 *  1. 生成 1024-bit RSA 密钥对，POST /campus/cam_iface46/exchangeSecretkey.action
 *     body {"key": base64(DER SubjectPublicKeyInfo)}
 *  2. 响应 body 为 base64(RSA/ECB/PKCS1Padding(JSON{"session":"uuid","key":"32hex"}))
 *  3. 取 key 前 24 字符作为 3DES(EDE/CBC/PKCS5Padding) 密钥，IV 固定 "66666666"
 *  4. 请求体 {"session": uuid, "data": base64(DES3(JSON))}，紧凑 JSON UTF-8，
 *     请求头 campusSign = SHA-256(请求体字节) 小写 hex
 *  5. 密码登录动作 cam_iface46/loginnew.action；短信登录动作两步见下方
 *  6. 登录成功后拿到的 session uuid 即后续 H5/YKT 接口的 token
 */
object WanxiaoClient {
    private const val BASE = "https://app.17wanxiao.com/campus/"
    private const val EXCHANGE = "cam_iface46/exchangeSecretkey.action"
    private const val LOGIN_PWD = "cam_iface46/loginnew.action"
    private const val SMS_SEND = "cam_iface46/gainMatrixCaptcha.action"
    private const val SMS_LOGIN = "cam_iface46/registerUsersByTelAndLoginNew.action"
    private const val IV = "66666666"
    private const val DEVICE_PREFS = "ptu_wanxiao_device"
    private const val DEVICE_KEY = "deviceId"
    private const val OFFICIAL_DEVICE_KEY = "officialDeviceId"

    /**
     * 当前设备用于完美校园协议登录的 deviceId。
     *
     * 服务端按 deviceId 识别"设备"：用本机随机 UUID 登录时，服务器把 PTU 当成一台新设备，
     * 同账号在官方 App 上的会话会被顶掉（官方 App 提示下线/登录失效）。
     * 因此优先使用官方 App 自己的 deviceId（[saveDeviceId] 写入 [OFFICIAL_DEVICE_KEY]），
     * 服务器视为同一台设备，不再挤掉官方 App 的登录；未填时回退到本机自动生成的随机 UUID。
     */
    @Synchronized
    fun deviceId(ctx: android.content.Context): String {
        val prefs = ctx.applicationContext.getSharedPreferences(DEVICE_PREFS, android.content.Context.MODE_PRIVATE)
        val official = prefs.getString(OFFICIAL_DEVICE_KEY, null)
        if (!official.isNullOrBlank()) return official.trim()
        return autoDeviceId(prefs)
    }

    /** 本机自动生成的 deviceId：首次随机 UUID，之后固定复用。 */
    @Synchronized
    private fun autoDeviceId(prefs: android.content.SharedPreferences): String {
        val saved = prefs.getString(DEVICE_KEY, null)
        if (!saved.isNullOrBlank()) return saved
        val fresh = java.util.UUID.randomUUID().toString()
        prefs.edit().putString(DEVICE_KEY, fresh).apply()
        return fresh
    }

    /**
     * 保存登录使用的 deviceId。
     *  - 传入官方 App 的 deviceId：写入覆盖值，之后所有登录/发码都用它；
     *  - 传入空串，或与本机自动生成的 UUID 相同：清除覆盖值，回退到自动 UUID。
     */
    @Synchronized
    fun saveDeviceId(ctx: android.content.Context, id: String) {
        val prefs = ctx.applicationContext.getSharedPreferences(DEVICE_PREFS, android.content.Context.MODE_PRIVATE)
        val v = id.trim()
        if (v.isBlank() || v == autoDeviceId(prefs)) {
            prefs.edit().remove(OFFICIAL_DEVICE_KEY).apply()
        } else {
            prefs.edit().putString(OFFICIAL_DEVICE_KEY, v).apply()
        }
    }

    /** 当前是否在用官方 App 的 deviceId（而不是本机随机 UUID）。 */
    @Synchronized
    fun isUsingOfficialDeviceId(ctx: android.content.Context): Boolean {
        val prefs = ctx.applicationContext.getSharedPreferences(DEVICE_PREFS, android.content.Context.MODE_PRIVATE)
        return !prefs.getString(OFFICIAL_DEVICE_KEY, null).isNullOrBlank()
    }
    private const val UA = "Dalvik/2.1.0 (Linux; U; Android 11; Redmi K20 Pro Premium Edition Build/RKQ1.200826.002)"
    private const val WANXIAO_VERSION = "10558101"

    private val JSON = "application/json; charset=utf-8".toMediaType()
    private val FORM = "application/x-www-form-urlencoded".toMediaType()

    // 官方站点证书链在部分 Android 设备上不完整，沿用 App 同样的「本次请求不校验证书」策略。
    private val trustAll: Array<TrustManager> = arrayOf(object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    })

    private val http: OkHttpClient by lazy {
        val ssl = SSLContext.getInstance("TLS").apply { init(null, trustAll, java.security.SecureRandom()) }
        HttpClients.builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .sslSocketFactory(ssl.socketFactory, trustAll[0] as X509TrustManager)
            .hostnameVerifier { _, _ -> true }
            .build()
    }

    data class WanxiaoSession(val session: String, val appKey: String)

    data class Result<T>(val ok: Boolean, val value: T? = null, val message: String = "", val code: String = "")

    data class LoginResult(val token: String, val session: WanxiaoSession, val message: String, val user: JSONObject = JSONObject())

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun unb64(text: String): ByteArray = Base64.decode(text.replace("\n", "").replace("\r", "").trim(), Base64.NO_WRAP)

    private fun des3Encrypt(plain: ByteArray, appKey: String): String {
        val cipher = Cipher.getInstance("DESede/CBC/PKCS5Padding")
        val key = SecretKeySpec(appKey.toByteArray(Charsets.UTF_8), "DESede")
        cipher.init(Cipher.ENCRYPT_MODE, key, IvParameterSpec(IV.toByteArray(Charsets.UTF_8)))
        return b64(cipher.doFinal(plain))
    }

    private fun des3Decrypt(b64Text: String, appKey: String): ByteArray {
        val cipher = Cipher.getInstance("DESede/CBC/PKCS5Padding")
        val key = SecretKeySpec(appKey.toByteArray(Charsets.UTF_8), "DESede")
        cipher.init(Cipher.DECRYPT_MODE, key, IvParameterSpec(IV.toByteArray(Charsets.UTF_8)))
        return cipher.doFinal(unb64(b64Text))
    }

    private fun rsaDecryptPKCS1(b64Text: String, privateKey: java.security.PrivateKey): String {
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.DECRYPT_MODE, privateKey)
        return String(cipher.doFinal(unb64(b64Text)), Charsets.UTF_8)
    }

    private fun postJson(url: String, body: String, headers: Map<String, String> = emptyMap()): Pair<Int, String> {
        val req = Request.Builder().url(url).post(body.toRequestBody(JSON)).header("User-Agent", UA)
        headers.forEach { (k, v) -> req.header(k, v) }
        http.newCall(req.build()).execute().use { resp ->
            return resp.code to resp.body?.string().orEmpty()
        }
    }

    /** 换取本次登录会话的 3DES 密钥；失败抛 IllegalStateException，调用方捕获后转用户可见文案。 */
    fun exchangeSecret(): WanxiaoSession {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(1024)
        val kp = kpg.generateKeyPair()
        val pub = b64(kp.public.encoded)
        val (code, text) = postJson(BASE + EXCHANGE, JSONObject().put("key", pub).toString())
        if (code != 200) throw IllegalStateException("交换密钥 HTTP $code")
        val decrypted = rsaDecryptPKCS1(text.trim(), kp.private)
        // 响应可能是 JSON 文本，也可能在个别网关上带引号；这里只接受能解析出 session/key 的对象。
        val obj = JSONObject(decrypted)
        val uuid = obj.optString("session")
        val key32 = obj.optString("key")
        if (uuid.isBlank() || key32.length < 24) throw IllegalStateException("交换密钥响应缺少 session/key")
        return WanxiaoSession(uuid, key32.substring(0, 24))
    }

    private fun postSigned(action: String, session: WanxiaoSession, dataObj: JSONObject): Pair<Int, String> {
        val body = JSONObject().apply {
            put("session", session.session)
            put("data", des3Encrypt(dataObj.toString().toByteArray(Charsets.UTF_8), session.appKey))
        }
        // 服务端按实际发送的 UTF-8 字节做 SHA-256，签名必须与 bodyText 完全一致。
        val bodyText = body.toString()
        val sign = sha256Hex(bodyText.toByteArray(Charsets.UTF_8))
        return postJson(BASE + action, bodyText, mapOf("campusSign" to sign))
    }

    private fun baseLoginFields(deviceId: String, requestMethod: String): JSONObject = JSONObject().apply {
        put("appCode", "M002")
        put("deviceId", deviceId)
        put("netWork", "wifi")
        put("qudao", "guanwang")
        put("requestMethod", requestMethod)
        put("shebeixinghao", "raphael")
        put("systemType", "android")
        put("telephoneInfo", "11")
        put("telephoneModel", "Redmi K20 Pro Premium Edition")
        put("wanxiaoVersion", WANXIAO_VERSION)
    }

    /**
     * 账密登录（账号为手机号，deviceId 须是已通过设备校验的 16 位设备号）。
     * 成功返回的 token 是本次 exchange 的 session uuid，与 ReaJason SDK 一致。
     */
    fun loginWithPassword(phone: String, password: String, deviceId: String): Result<LoginResult> {
        val account = phone.trim()
        val dev = deviceId.trim()
        if (account.isBlank() || password.isBlank() || dev.isBlank()) {
            return Result(false, message = "手机号、密码、deviceId 不能为空")
        }
        return try {
            val session = exchangeSecret()
            val encPwd = des3Encrypt(password.toByteArray(Charsets.UTF_8), session.appKey)
            val data = baseLoginFields(dev, LOGIN_PWD).apply {
                put("password", JSONArray().put(encPwd))
                put("type", "1")
                put("userName", account)
            }
            val (httpCode, text) = postSigned(LOGIN_PWD, session, data)
            if (httpCode != 200) return Result(false, message = "登录 HTTP $httpCode")
            val obj = JSONObject(text)
            val ok = obj.optBoolean("result_", false)
            val message = obj.optString("message_")
            val code = obj.optString("code_")
            if (ok) {
                Result(true, LoginResult(session.session, session, message.ifBlank { "登录成功" }, extractUser(obj, session)), message, code)
            } else {
                Result(false, message = message.ifBlank { "登录失败" }, code = code)
            }
        } catch (e: Exception) {
            Result(false, message = e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * 实测：登录成功后解密 data 得到 {"user":{...}}，其中 user.token 形如 "<uuid>-_AUTO3"，
     * 该值只能给 App 原生接口用；H5 智能水电 / YKT 的 authorize、xyk 接口要的是本次
     * exchangeSecretkey 换来的 session uuid（即 session.session）。所以对外 token 一律取 session.session。
     */
    private fun extractToken(obj: JSONObject, session: WanxiaoSession): String = session.session

    /** 解密登录 data，返回 user 对象（失败返回空）。 */
    private fun extractUser(obj: JSONObject, session: WanxiaoSession): JSONObject {
        val raw = obj.opt("data") as? String ?: return JSONObject()
        return try {
            val j = JSONObject(String(des3Decrypt(raw, session.appKey), Charsets.UTF_8))
            j.optJSONObject("user") ?: j
        } catch (_: Exception) {
            JSONObject()
        }
    }

    /** 发送或重新发送短信验证码（聚合验证码）。 */
    fun sendSmsCode(phone: String, deviceId: String): Result<String> {
        val account = phone.trim(); val dev = deviceId.trim()
        if (account.isBlank() || dev.isBlank()) return Result(false, message = "手机号和 deviceId 不能为空")
        return try {
            val session = exchangeSecret()
            val data = JSONObject().apply {
                put("action", "registAndLogin")
                put("deviceId", dev)
                put("mobile", account)
                put("requestMethod", SMS_SEND)
                put("type", "sms")
            }
            val (httpCode, text) = postSigned(SMS_SEND, session, data)
            if (httpCode != 200) return Result(false, message = "发送验证码 HTTP $httpCode")
            val obj = JSONObject(text)
            val ok = obj.optBoolean("result_", false)
            Result(ok, obj.optString("message_").ifBlank { if (ok) "验证码已发送" else "验证码发送失败" }, obj.optString("message_"), obj.optString("code_"))
        } catch (e: Exception) {
            Result(false, message = e.message ?: e.javaClass.simpleName)
        }
    }

    /** 短信验证码登录（未注册手机号会自动注册）；成功 token 同样取 session uuid。 */
    fun loginWithSms(phone: String, smsCode: String, deviceId: String): Result<LoginResult> {
        val account = phone.trim(); val dev = deviceId.trim()
        if (account.isBlank() || smsCode.isBlank() || dev.isBlank()) return Result(false, message = "手机号、验证码、deviceId 不能为空")
        return try {
            val session = exchangeSecret()
            val data = baseLoginFields(dev, SMS_LOGIN).apply {
                put("sms", smsCode.trim())
                put("mobile", account)
                put("type", "2")
            }
            val (httpCode, text) = postSigned(SMS_LOGIN, session, data)
            if (httpCode != 200) return Result(false, message = "登录 HTTP $httpCode")
            val obj = JSONObject(text)
            val ok = obj.optBoolean("result_", false)
            val message = obj.optString("message_")
            val code = obj.optString("code_")
            if (ok) Result(true, LoginResult(extractToken(obj, session), session, message.ifBlank { "登录成功" }, extractUser(obj, session)), message, code)
            else Result(false, message = message.ifBlank { "登录失败" }, code = code)
        } catch (e: Exception) {
            Result(false, message = e.message ?: e.javaClass.simpleName)
        }
    }

    data class UserProfile(
        val username: String = "", val customerName: String = "", val studentNo: String = "",
        val customerId: String = "", val raw: JSONObject = JSONObject(),
    )

    /** H5 打卡系统个人信息：token 即登录返回的 session uuid。 */
    fun getUserInfo(token: String): Result<JSONObject> {
        if (token.isBlank()) return Result(false, message = "token 为空")
        return postForm("https://reportedh5.17wanxiao.com/api/clock/school/getUserInfo",
            mapOf("appClassify" to "DK", "token" to token)).mapJson { root ->
            root.optJSONObject("userInfo") ?: throw IllegalStateException("响应缺少 userInfo")
        }
    }

    fun getUserProfile(token: String): Result<UserProfile> = getUserInfo(token).let { r ->
        if (!r.ok) Result(false, message = r.message, code = r.code)
        else {
            val u = r.value ?: JSONObject()
            Result(
                true,
                UserProfile(
                    username = u.optString("username"),
                    customerName = u.optString("customerName"),
                    studentNo = u.optString("stuNo"),
                    customerId = u.optString("customerId"),
                    raw = u,
                ),
                r.message,
                r.code,
            )
        }
    }

    /** YKT 统一接口基础信息（学校名）；旧版基础上仍可用于查询学校名。 */
    fun getYktBaseInfo(token: String): Result<JSONObject> {
        if (token.isBlank()) return Result(false, message = "token 为空")
        return postForm("https://server.17wanxiao.com/YKT_Interface/xyk", mapOf(
            "token" to token, "method" to "WX_BASE_INFO", "param" to "%7B%7D"
        )).mapJson { root ->
            if (!root.optBoolean("result_", false)) throw IllegalStateException(root.optString("message_", "YKT 查询失败"))
            root.optJSONObject("data") ?: throw IllegalStateException("YKT 响应缺少 data")
        }
    }

    /** 校园卡余额与账户摘要（旧版 YKT xyk 接口）；若服务端已升级，会返回业务错误由 UI 展示。 */
    fun getYktBalance(token: String): Result<String> {
        if (token.isBlank()) return Result(false, message = "token 为空")
        return postForm("https://server.17wanxiao.com/YKT_Interface/xyk", mapOf(
            "token" to token, "method" to "WX_BASE_INFO", "param" to "%7B%7D"
        )).mapJson { root ->
            if (!root.optBoolean("result_", false)) throw IllegalStateException(root.optString("message_", "余额查询失败"))
            root.optJSONObject("data")?.toString() ?: throw IllegalStateException("余额响应缺少 data")
        }
    }

    /** 校内打卡规则列表（需 token + 校内 customerAppTypeId 或先查 childApps）。 */
    fun getChildApps(token: String): Result<JSONArray> {
        if (token.isBlank()) return Result(false, message = "token 为空")
        return postForm("https://reportedh5.17wanxiao.com/api/clock/school/childApps",
            mapOf("appClassify" to "DK", "token" to token)).mapJson { root ->
            root.optJSONArray("appList") ?: JSONArray()
        }
    }

    /** 校内打卡时间段：按 customerAppTypeId 查询 ruleList。 */
    fun getCampusRules(token: String, customerAppTypeId: String): Result<JSONArray> {
        if (token.isBlank() || customerAppTypeId.isBlank()) return Result(false, message = "token 与模板 ID 不能为空")
        return postForm("https://reportedh5.17wanxiao.com/api/clock/school/rules", mapOf(
            "customerAppTypeId" to customerAppTypeId, "longitude" to "", "latitude" to "", "token" to token
        )).mapJson { root ->
            root.optJSONObject("customerAppTypeDto")?.optJSONArray("ruleList") ?: JSONArray()
        }
    }

    /** 校内打卡/健康打卡公共提交入口（sass/api/epmpics），返回服务端 code/msg。 */
    fun postEpmpics(method: String, jsonData: JSONObject, token: String = ""): Result<JSONObject> {
        val body = JSONObject().apply {
            put("businessType", "epmpics")
            put("method", method)
            put("jsonData", jsonData)
            if (token.isNotBlank()) put("token", token)
        }
        return postJson("https://reportedh5.17wanxiao.com/sass/api/epmpics", body.toString()).let { (httpCode, text) ->
            if (httpCode != 200) return Result(false, message = "HTTP $httpCode")
            try {
                val obj = JSONObject(text)
                val code = obj.optString("code")
                if (code == "10000") Result(true, obj, obj.optString("msg"), code)
                else Result(false, obj, obj.optString("msg").ifBlank { obj.optString("data") }, code)
            } catch (e: Exception) {
                Result(false, message = e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** 获取校内打卡表单模板数据（userComeAppSchool）。 */
    fun getCampusCheckForm(token: String, templateId: String, customerAppTypeRuleId: String, stuNo: String): Result<JSONObject> {
        val jsonData = JSONObject().apply {
            put("templateid", templateId)
            put("customerAppTypeRuleId", customerAppTypeRuleId)
            put("stuNo", stuNo)
            put("token", token)
        }
        return postEpmpics("userComeAppSchool", jsonData, token).let { r ->
            if (!r.ok) r
            else {
                val dataText = r.value?.optString("data").orEmpty()
                try { Result(true, JSONObject(dataText), r.message, r.code) }
                catch (e: Exception) { Result(false, message = "表单数据解析失败：${e.message}") }
            }
        }
    }

    /** 获取第一类健康打卡表单数据（userComeApp）。 */
    fun getHealthyForm(token: String, templateId: String = "pneumonia"): Result<JSONObject> {
        val jsonData = JSONObject().apply { put("templateid", templateId); put("token", token) }
        return postEpmpics("userComeApp", jsonData).let { r ->
            if (!r.ok) r
            else {
                val dataText = r.value?.optString("data").orEmpty()
                try { Result(true, JSONObject(dataText), r.message, r.code) }
                catch (e: Exception) { Result(false, message = "表单数据解析失败：${e.message}") }
            }
        }
    }

    /** 第二类健康打卡上次填报数据（recall）。 */
    fun getHealthyRecall(token: String): Result<JSONObject> {
        return postForm("https://reportedh5.17wanxiao.com/api/reported/recall", mapOf("token" to token))
            .let { r ->
                if (!r.ok) r
                else {
                    val data = r.value?.optJSONObject("data") ?: JSONObject()
                    Result(true, data, r.message, r.code)
                }
            }
    }

    /** YKT 粮票任务列表。 */
    fun getScoreTaskList(token: String): Result<JSONArray> {
        return postForm("https://server.17wanxiao.com/YKT_Interface/score", mapOf(
            "token" to token, "method" to "makeScoreTask",
            "param" to JSONObject().put("token", token).put("qudao", "0").put("device", "1").toString(),
        )).mapJson { root ->
            if (!root.optBoolean("result_", false)) throw IllegalStateException(root.optString("message_", "任务列表查询失败"))
            root.optJSONObject("data")?.optJSONArray("taskList") ?: JSONArray()
        }
    }

    /** 校园头条文章列表（粮票任务）。 */
    fun getCampusNews(token: String, pageNo: Int = 1, pageSize: Int = 10): Result<JSONArray> {
        return try {
            val body = JSONObject().apply {
                put("typeCode", "campusNews"); put("pageSize", pageSize); put("pageNo", pageNo); put("token", token)
            }.toString()
            val (httpCode, text) = postJson("https://information.17wanxiao.com/cms/api/info/list", body)
            if (httpCode != 200) return Result(false, message = "HTTP $httpCode")
            val root = JSONObject(text)
            if (root.has("result_") && !root.optBoolean("result_", false)) {
                return Result(false, message = root.optString("message_", "新闻列表查询失败"), code = root.optString("code_"))
            }
            val rows = root.optJSONObject("data")?.optJSONArray("rows") ?: JSONArray()
            Result(true, rows)
        } catch (e: Exception) {
            Result(false, message = e.message ?: e.javaClass.simpleName)
        }
    }

    /** 提交校内打卡：submitUpInfoSchool，area/dept/updatainfo 来自表单或用户确认后的值。 */
    fun submitCampusCheck(token: String, phone: String, form: JSONObject, customRuleId: String): Result<JSONObject> {
        val jsonData = JSONObject().apply {
            put("deptStr", form.optJSONObject("deptStr") ?: JSONObject())
            put("areaStr", form.opt("areaStr") ?: "")
            put("reportdate", System.currentTimeMillis())
            put("customerid", form.opt("customerid") ?: "")
            put("deptid", form.opt("deptid") ?: "")
            put("source", "app")
            put("templateid", form.optString("templateid"))
            put("stuNo", form.optString("stuNo"))
            put("username", form.optString("username"))
            put("phonenum", phone)
            put("userid", form.opt("userid") ?: "")
            put("updatainfo", form.optJSONArray("updatainfo") ?: JSONArray())
            put("customerAppTypeRuleId", customRuleId)
            put("clockState", 0)
            put("token", token)
        }
        return postEpmpics("submitUpInfoSchool", jsonData, token)
    }

    /** 提交第一类健康打卡：submitUpInfo。 */
    fun submitHealthy1Check(token: String, phone: String, form: JSONObject): Result<JSONObject> {
        val jsonData = JSONObject().apply {
            put("deptStr", form.optJSONObject("deptStr") ?: JSONObject())
            put("areaStr", form.opt("areaStr") ?: "")
            put("reportdate", System.currentTimeMillis())
            put("customerid", form.opt("customerid") ?: "")
            put("deptid", form.opt("deptid") ?: "")
            put("source", "app")
            put("templateid", form.optString("templateid"))
            put("stuNo", form.optString("stuNo"))
            put("username", form.optString("username"))
            put("phonenum", phone)
            put("userid", form.opt("userid") ?: "")
            put("updatainfo", form.optJSONArray("updatainfo") ?: JSONArray())
            put("gpsType", 1)
            put("ver", form.opt("ver") ?: "")
            put("token", token)
        }
        return postEpmpics("submitUpInfo", jsonData)
    }

    /** 退出/清理：仅用于一次性落地查询后的本地状态回收。 */
    fun logout(): Result<Boolean> = Result(true, true, "本地会话已清除")

    private fun <T> Result<JSONObject>.mapJson(transform: (JSONObject) -> T): Result<T> {
        if (!ok) return Result(false, message = message, code = code)
        return try {
            Result(true, transform(value ?: JSONObject()), message, code)
        } catch (e: Exception) {
            Result(false, message = e.message ?: e.javaClass.simpleName, code = code)
        }
    }

    private fun postForm(url: String, form: Map<String, String>): Result<JSONObject> {
        return try {
            val encoded = form.entries.joinToString("&") { (k, v) -> "${java.net.URLEncoder.encode(k, "UTF-8")}=${java.net.URLEncoder.encode(v, "UTF-8")}" }
            val req = Request.Builder().url(url).post(encoded.toRequestBody(FORM)).header("User-Agent", UA).build()
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (resp.code != 200) return Result(false, message = "HTTP ${resp.code}")
                val obj = JSONObject(text)
                if (obj.has("result_") && !obj.optBoolean("result_", false)) {
                    return Result(false, message = obj.optString("message_", "请求失败"), code = obj.optString("code_"))
                }
                if (obj.has("result") && !obj.optBoolean("result", false)) {
                    return Result(false, message = obj.optString("msg", "请求失败"), code = obj.optString("code"))
                }
                if (obj.has("code") && obj.optString("code") != "0" && !obj.has("data")) {
                    return Result(false, message = obj.optString("msg", "请求失败"), code = obj.optString("code"))
                }
                Result(true, obj)
            }
        } catch (e: Exception) {
            Result(false, message = e.message ?: e.javaClass.simpleName)
        }
    }
}
