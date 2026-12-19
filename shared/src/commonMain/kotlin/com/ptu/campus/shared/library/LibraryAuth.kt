package com.ptu.campus.shared.library

import com.ptu.campus.shared.MiniJson

/**
 * 登录/登出入口、读者信息、借阅/欠费/检索响应的判定与解析。
 *
 * 所有方法都接受"服务器原始响应文本"，返回强类型模型包装在
 * [LibraryLoad] 里；解析失败不抛异常（线上服务器偶尔会回 XML/HTML
 * 错误页），App 不能因此崩。
 */
object LibraryAuth {

    /** 日志/异常里出现这些片段就说明会话已失效。 */
    private val SESSION_MARKERS = listOf("401", "登录信息过期", "未登录", "请先登录")

    /**
     * 解析 `/oga/login` 响应。
     *
     * 成功：`{"success":true,"errCode":200,"data":{"jwtHeader":"…","jwt":"…",…}}`
     * 失败：`{"success":false,"message":"请输入正确验证码","errCode":200,"data":null}`
     * 或 `{"success":false,"message":"参数异常{0}","data":["请输入验证码"]}`
     */
    fun parseLogin(body: String): LibraryLoad<LibraryToken> {
        val root: Any? = safeParse(body)
        if (root == null) {
            return loadOf(false, false, "登录响应无法解析", null)
        }
        val code = LibraryParse.errCode(root)
        if (!LibraryParse.isSuccess(root)) {
            return loadOf(false, isSessionCode(code), loginError(root, code), null)
        }
        val data = LibraryParse.dataOf(root)
        val map: Map<String, Any?> = LibraryParse.asMap(data)
            ?: return loadOf(false, false, "登录响应缺少 data", null)
        val headerName = LibraryParse.textField(map["jwtHeader"])
        val headerValue = LibraryParse.textField(map["jwt"])
        if (headerName.isEmpty() || headerValue.isEmpty()) {
            return loadOf(false, false, "登录成功但未返回鉴权票据", null)
        }
        val auth: LibraryToken = LibraryToken(
            headerName = headerName,
            headerValue = headerValue,
            reader = parseReaderNode(data),
            message = "登录成功",
        )
        return loadOf(true, false, "", auth)
    }

    /** 构造解析结果的工厂。 */
    fun <T> loadOf(ok: Boolean, unauthorized: Boolean, message: String, data: T?): LibraryLoad<T> {
        return LibraryLoad(ok, unauthorized, message, data)
    }

    /** 登录失败的文案：message 优先，其次 data 数组里的提示。 */
    private fun loginError(root: Any?, code: Int): String {
        val message = LibraryParse.message(root)
        if (message.isNotEmpty()) return message
        val detail = LibraryParse.dataMessages(root)
        if (detail.isNotEmpty()) return detail
        if (code != 0) return "登录失败（" + code + "）"
        return "登录失败，请检查账号密码"
    }

    /** 判断一个错误码是否代表"该重新登录"。 */
    fun isSessionCode(code: Int): Boolean = code == 401 || code == 403

    /** 文本里是否出现会话失效的痕迹（日志型接口没有 JSON 时用）。 */
    fun looksExpired(text: String): Boolean {
        for (marker in SESSION_MARKERS) {
            if (text.contains(marker)) return true
        }
        return false
    }

    /**
     * `/oga/userinfo` 的 data 节点。汇文的 reader 信息有两种层级：
     * `data.userInfo` 或直接摊在 `data` 上，这里都兼容。
     */
    fun parseReaderNode(value: Any?): LibraryReader {
        val top = LibraryParse.asMap(value)
            ?: return LibraryReader("", "", "", "", "")
        val nested = LibraryParse.asMap(top["userInfo"])
            ?: LibraryParse.asMap(top["user"])
            ?: LibraryParse.asMap(top["readerInfo"])
        val node = nested ?: top
        return LibraryReader(
            name = firstText(node, NAME_KEYS),
            cardNo = firstText(node, CARD_KEYS),
            department = firstText(node, DEPT_KEYS),
            readerType = firstText(node, TYPE_KEYS),
            expireDate = LibraryParse.normalizeDate(firstText(node, EXPIRE_KEYS)),
        )
    }

    /** 判定一次 HTTP 调用是成功/未登录/业务错误。 */
    fun classify(httpStatus: Int, body: String): LibraryLoad<Unit> {
        if (httpStatus == 401 || httpStatus == 403) {
            return loadOf(false, true, "登录已过期，请重新登录", null)
        }
        if (httpStatus >= 500) {
            return loadOf(false, false, "服务器开小差了（" + httpStatus + "）", null)
        }
        val root: Any? = safeParse(body)
        if (root == null) {
            if (body.trim().isEmpty()) {
                return loadOf(false, false, "服务器返回空内容", null)
            }
            if (looksExpired(body)) {
                return loadOf(false, true, "登录已过期，请重新登录", null)
            }
            return loadOf(false, false, "响应无法解析", null)
        }
        val code = LibraryParse.errCode(root)
        // Spring Security 的 401 体是 {"status":401,...}，没有 success/errCode 字段，
        // 所以额外看一层 status，避免把会话过期误报成"请求失败"。
        val status = LibraryParse.intField(LibraryParse.asMap(root)?.get("status"))
        if (isSessionCode(code) || isSessionCode(status)) {
            val message = LibraryParse.message(root)
            val sessionText = if (message.isEmpty() || message == "No message available") {
                "登录已过期，请重新登录"
            } else {
                message
            }
            return loadOf(false, true, sessionText, null)
        }
        if (!LibraryParse.isSuccess(root)) {
            val message = LibraryParse.message(root)
            val detail = LibraryParse.dataMessages(root)
            val text = if (message.isNotEmpty()) message else detail
            return loadOf(false, false, if (text.isEmpty()) "请求失败" else text, null)
        }
        val okUnit: LibraryLoad<Unit> = LibraryLoad(true, false, "", Unit)
        return okUnit
    }

    /**
     * 统一 JSON 解析入口。服务器偶尔在错误时回 HTML，这时返回 null。
     */
    fun safeParse(body: String): Any? {
        val text = body.trim()
        if (text.isEmpty()) return null
        if (text.startsWith("<")) return null
        return try {
            MiniJson.parse(text)
        } catch (e: Exception) {
            null
        }
    }

    /** 从响应体里取 data 节点（不做成功判定，调用方自行 [classify]）。 */
    fun dataOf(body: String): Any? {
        val root: Any? = safeParse(body)
        if (root == null) return null
        return LibraryParse.dataOf(root)
    }

    /** 从响应体里取一个 data 下的字符串字段（例如 `data.groupCode`）。 */
    fun textAt(body: String, key: String): String {
        val map = LibraryParse.asMap(dataOf(body))
        if (map == null) return ""
        return LibraryParse.textField(map[key])
    }

    /** 取 data 下的 map。 */
    fun mapAt(body: String): Map<String, Any?>? {
        return LibraryParse.asMap(dataOf(body))
    }

    /** 取 data 下的 list（data 本身是数组时也兼容）。 */
    fun listAt(body: String): List<Any?> {
        val value = LibraryParse.asList(dataOf(body))
        if (value == null) return emptyList()
        return value
    }

    private fun firstText(map: Map<String, Any?>, keys: List<String>): String {
        for (key in keys) {
            val value = LibraryParse.textField(map[key])
            if (value.isNotEmpty()) return value
        }
        return ""
    }

    private val NAME_KEYS = listOf("name", "userName", "realName", "readerName")
    private val CARD_KEYS = listOf("primaryId", "cardNo", "cardNum", "readerCode", "userCode", "username", "account")
    private val DEPT_KEYS = listOf("deptName", "department", "unitName", "college", "orgName")
    private val TYPE_KEYS = listOf("readerTypeName", "readerType", "typeName", "userType")
    private val EXPIRE_KEYS = listOf("expireDate", "validDate", "endDate", "certExpireDate")
}
