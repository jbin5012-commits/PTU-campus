package com.ptu.campus.shared.wanxiao

/**
 * 完美校园主站（app.17wanxiao.com）请求体构造 + 响应解析，全部是纯函数，
 * 单测可以直接喂固定输入；iOS(Swift) 侧有一份逐行对应的实现。
 *
 * 协议（与 Android WanxiaoClient 一致，实测 2026-12）：
 *  1. 本机生成 1024-bit RSA 密钥对，把 DER(SubjectPublicKeyInfo) 的 Base64 放进 `{"key": "..."}` 提交给
 *     `cam_iface46/exchangeSecretkey.action`；
 *  2. 响应体是 `base64(RSA/ECB/PKCS1Padding(JSON{"session": uuid, "key": 32hex}))`（个别网关会再包一层引号）；
 *  3. 取 key 前 24 个字符作 3DES(EDE)/CBC/PKCS5 密钥、IV 固定 "66666666"；
 *  4. 之后每次请求：`{"session": uuid, "data": base64(3DES(紧凑 JSON))}`，
 *     请求头 `campusSign` = 实际发送字节的 SHA-256 小写 hex；
 *  5. 登录成功后 token 就是本次 exchange 的 session uuid（不是 user.token）。
 */
object WanxiaoProtocol {
    /** exchangeSecretkey 的请求体。 */
    fun exchangeBody(publicKeyDerBase64: String): String =
        "{\"key\":${JsonValueLite.quote(publicKeyDerBase64)}}"

    /** 从 RSA 解密后的明文里取会话；兼容被引号包住、以及带空白的情况。 */
    fun parseExchange(plain: String): ExchangeResult {
        val text = unwrapQuoted(plain.trim())
        val root = JsonValueLite.parseOrNull(text)
            ?: throw WanxiaoError.protocol("交换密钥响应不是 JSON：${text.take(80)}")
        val obj = root as? JsonValue.Obj
            ?: throw WanxiaoError.protocol("交换密钥响应不是对象")
        val session = obj.str("session").trim()
        val key = obj.str("key").trim()
        if (session.isEmpty() || key.length < WanxiaoSpec.DES_KEY_LENGTH) {
            throw WanxiaoError.protocol("交换密钥响应缺少 session/key")
        }
        return ExchangeResult(session = session, appKey = key.substring(0, WanxiaoSpec.DES_KEY_LENGTH))
    }

    private fun unwrapQuoted(text: String): String {
        if (text.length >= 2 && text.first() == '"' && text.last() == '"') {
            val inner = JsonValueLite.parseOrNull(text)
            if (inner is JsonValue.Str) return inner.value
        }
        return text
    }

    data class ExchangeResult(val session: String, val appKey: String)

    /** 账号/短信登录共用的基础字段（顺序与 Android 一致，服务端不校验顺序）。 */
    fun baseLoginFields(deviceId: String, requestMethod: String): MutableList<Pair<String, String>> {
        val fields = ArrayList<Pair<String, String>>()
        fields.add("appCode" to WanxiaoSpec.APP_CODE)
        fields.add("deviceId" to deviceId)
        fields.add("netWork" to "wifi")
        fields.add("qudao" to "guanwang")
        fields.add("requestMethod" to requestMethod)
        fields.add("shebeixinghao" to "raphael")
        fields.add("systemType" to WanxiaoSpec.SYSTEM_TYPE)
        fields.add("telephoneInfo" to "11")
        fields.add("telephoneModel" to WanxiaoSpec.DEVICE_MODEL)
        fields.add("wanxiaoVersion" to WanxiaoSpec.WANXIAO_VERSION)
        return fields
    }

    fun loginFields(deviceId: String, userName: String, passwordCipher: String): String {
        val fields = baseLoginFields(deviceId, WanxiaoSpec.LOGIN_PWD)
        fields.add("password" to "[${JsonValueLite.quote(passwordCipher)}]")
        fields.add("type" to "1")
        fields.add("userName" to userName)
        return jsonObject(fields)
    }

    fun smsSendFields(deviceId: String, mobile: String): String {
        val fields = ArrayList<Pair<String, String>>()
        fields.add("action" to "registAndLogin")
        fields.add("deviceId" to deviceId)
        fields.add("mobile" to mobile)
        fields.add("requestMethod" to WanxiaoSpec.SMS_SEND)
        fields.add("type" to "sms")
        return jsonObject(fields)
    }

    fun smsLoginFields(deviceId: String, mobile: String, smsCode: String): String {
        val fields = baseLoginFields(deviceId, WanxiaoSpec.SMS_LOGIN)
        fields.add("sms" to smsCode)
        fields.add("mobile" to mobile)
        fields.add("type" to "2")
        return jsonObject(fields)
    }

    /** 组装 `{"session": ..., "data": ...}`。 */
    fun signedBody(session: String, dataBase64: String): String =
        "{\"session\":${JsonValueLite.quote(session)},\"data\":${JsonValueLite.quote(dataBase64)}}"

    /** 按给定顺序拼紧凑 JSON 对象（值一律是字符串）。 */
    fun jsonObject(fields: List<Pair<String, String>>): String {
        val sb = StringBuilder()
        sb.append('{')
        fields.forEachIndexed { index, pair ->
            if (index > 0) sb.append(',')
            sb.append(JsonValueLite.quote(pair.first)).append(':').append(JsonValueLite.quote(pair.second))
        }
        sb.append('}')
        return sb.toString()
    }

    data class LoginOutcome(
        val token: String,
        val message: String,
        val code: String,
        /** 解密 data 得到的 user 对象（可能为空，字段：ecardOutid / authStuNo / outid / outId / stuNo / userSn / account / name / customName_）。 */
        val user: JsonValue.Obj?,
    )

    /**
     * 解析登录响应。成功条件：外层 `result_` 为 true。
     * 密码登录与短信登录的响应结构一致。
     */
    fun parseLogin(responseText: String, session: ExchangeResult): LoginOutcome {
        val root = JsonValueLite.parseOrNull(responseText)
            ?: throw WanxiaoError.protocol("登录响应不是 JSON：${responseText.take(80)}")
        val obj = root as? JsonValue.Obj ?: throw WanxiaoError.protocol("登录响应不是对象")
        val ok = obj.bool("result_")
        val message = obj.str("message_")
        val code = obj.str("code_")
        if (!ok) throw WanxiaoError.business(message.ifBlank { "登录失败" }, code)
        return LoginOutcome(
            token = session.session,
            message = message.ifBlank { "登录成功" },
            code = code,
            user = extractUser(obj, session.appKey),
        )
    }

    /** 解密登录响应的 data（3DES 包裹），失败返回 null。 */
    fun extractUser(obj: JsonValue.Obj, appKey: String): JsonValue.Obj? {
        val raw = obj.str("data")
        if (raw.isBlank()) return null
        return try {
            val plain = WanxiaoCrypto.desEdeDecrypt(raw, appKey, WanxiaoSpec.DES_IV)
            val decoded = JsonValueLite.parseOrNull(plain) as? JsonValue.Obj ?: return null
            decoded.obj("user") ?: decoded
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** 解析发码响应，成功返回服务端文案。 */
    fun parseSmsSend(responseText: String): String {
        val root = JsonValueLite.parseOrNull(responseText)
            ?: throw WanxiaoError.protocol("验证码响应不是 JSON：${responseText.take(80)}")
        val obj = root as? JsonValue.Obj ?: throw WanxiaoError.protocol("验证码响应不是对象")
        val ok = obj.bool("result_")
        val message = obj.str("message_")
        if (!ok) throw WanxiaoError.business(message.ifBlank { "验证码发送失败" }, obj.str("code_"))
        return message.ifBlank { "验证码已发送" }
    }

    private val OUT_ID_KEYS = listOf("ecardOutid", "authStuNo", "outid", "outId", "stuNo", "userSn", "account")

    /** 解析一个必须是对象的响应；失败抛 [WanxiaoError.Kind.PROTOCOL]。 */
    fun parseObjectOrThrow(text: String, label: String): JsonValue.Obj {
        val root = JsonValueLite.parseOrNull(text)
            ?: throw WanxiaoError.protocol("$label 响应不是 JSON：${text.take(80)}")
        return root as? JsonValue.Obj ?: throw WanxiaoError.protocol("$label 响应不是对象")
    }

    /** 从登录用户对象里挑出校园卡账户号（智能水电 H5 的 outid），顺序与 Android WebLoginScreen 一致。 */
    fun pickOutId(user: JsonValue.Obj?): String {
        if (user == null) return ""
        for (key in OUT_ID_KEYS) {
            val v = user.str(key).trim()
            if (v.isNotEmpty()) return v
        }
        return ""
    }

    /** 显示名：user.name → user.customName_。 */
    fun pickDisplayName(user: JsonValue.Obj?): String {
        if (user == null) return ""
        return user.str("name").trim().ifBlank { user.str("customName_").trim() }
    }

    /** 学校名：user.school（部分账号没有）。 */
    fun pickSchool(user: JsonValue.Obj?): String {
        if (user == null) return ""
        return user.str("school").trim().ifBlank { user.str("schoolName").trim() }
    }

    data class Profile(
        val username: String,
        val customerName: String,
        val studentNo: String,
        val customerId: String,
    )

    /** reportedh5 `getUserInfo` 响应里的 userInfo。 */
    fun parseUserInfo(responseText: String): Profile {
        val root = JsonValueLite.parseOrNull(responseText)
            ?: throw WanxiaoError.protocol("个人信息响应不是 JSON：${responseText.take(80)}")
        val obj = root as? JsonValue.Obj ?: throw WanxiaoError.protocol("个人信息响应不是对象")
        checkCommonError(obj)
        val info = obj.obj("userInfo") ?: throw WanxiaoError.protocol("个人信息响应缺少 userInfo")
        return Profile(
            username = info.str("username"),
            customerName = info.str("customerName"),
            studentNo = info.str("stuNo"),
            customerId = info.str("customerId"),
        )
    }

    /**
     * 兼容 Android `postForm` 的三条通用错误判据：
     * `result_` 为 false / `result` 为 false / 有 code 且不等于 "0" 且没有 data。
     */
    fun checkCommonError(obj: JsonValue.Obj) {
        if (obj.has("result_") && !obj.bool("result_")) {
            throw WanxiaoError.business(obj.str("message_").ifBlank { "请求失败" }, obj.str("code_"))
        }
        if (obj.has("result") && !obj.bool("result")) {
            throw WanxiaoError.business(obj.str("msg").ifBlank { "请求失败" }, obj.str("code"))
        }
        if (obj.has("code") && obj.str("code") != "0" && !obj.has("data")) {
            throw WanxiaoError.business(obj.str("msg").ifBlank { "请求失败" }, obj.str("code"))
        }
    }

    /** 一卡通余额额度解析：13 位以上纯数字视为「分」，否则按元。 */
    fun fareToYuan(raw: String): Double {
        val text = raw.trim().replace(",", "")
        if (text.isEmpty()) return 0.0
        val value = text.toDoubleOrNull() ?: return 0.0
        val digits = text.count { it in '0'..'9' }
        val hasPoint = text.contains('.')
        return if (!hasPoint && digits >= 13) value / 100.0 else value
    }
}
