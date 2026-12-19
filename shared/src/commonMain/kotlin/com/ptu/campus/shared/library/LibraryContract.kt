package com.ptu.campus.shared.library

/**
 * OPAC 服务端接口契约（已用真实站点 `https://mfindptu.libsp.cn` 的 HTML/JS 与
 * 匿名请求核对过）。
 *
 * 之所以把路径、头、请求体都放在 shared：它们是最容易在 Android/iOS 之间
 * 走偏的东西，放这里就能被单测钉住。
 *
 * 鉴权方式（关键）：OPAC 不用 Cookie 会话。`POST /oga/login` 成功后返回
 * `data.jwtHeader` + `data.jwt`，之后每个请求都要带
 * `头名 = jwtHeader, 头值 = jwt`，另外还要带 `groupCode`（馆代码）与
 * `mappingPath`（当前页面路径去掉斜杠，接口调用时为空串）。
 */
object LibraryContract {

    /** 站点根地址（不带结尾斜杠）。 */
    const val baseUrl: String = "https://mfindptu.libsp.cn"

    /** 莆田学院在汇文云端的分馆代码；也可以从 getGroupCode 动态取。 */
    const val groupCode: String = "201421"

    /** 移动端 UA；汇文日志里靠它区分 App 与浏览器。 */
    const val userAgent: String = "PTU-Campus/1.0"

    /** `/oga/login` 里 loginSystem=2 表示读者证号/密码直登（非第三方登录）。 */
    const val loginSystem: Int = 2

    /** 登录后跳转的首页路径，服务器会校验。 */
    const val homePath: String = "/Home"

    /** 单个页面/一页请求的默认条数（与汇文前端一致）。 */
    const val pageSize: Int = 20

    /** 检索每页条数：移动端一次 10 条足够了。 */
    const val searchPageSize: Int = 10

    /** 补充馆藏数量时每批最多 10 本（服务器限制）。 */
    const val enrichBatchSize: Int = 10

    // MARK: - 路径

    const val PATH_CAPTCHA: String = "/oga/verifycode/img"
    const val PATH_LOGIN: String = "/oga/login"
    const val PATH_LOGOUT: String = "/oga/logout"
    const val PATH_USER_INFO: String = "/oga/userinfo"
    const val PATH_GROUP_CODE: String = "/find/homePage/getGroupCode"
    const val PATH_LOAN_LIST: String = "/find/loanInfo/loanList"
    const val PATH_LOAN_HISTORY: String = "/find/loanInfo/loanHistoryList"
    const val PATH_ISSUE_LOAN: String = "/find/loanInfo/getIssueLoanInfoList"
    const val PATH_ISSUE_HISTORY: String = "/find/loanInfo/getIssueLoanHistory"
    const val PATH_CURRENT_CHARGE: String = "/find/readerWorkerAtt/userCurrentCharge"
    const val PATH_HISTORY_CHARGE: String = "/find/readerWorkerAtt/userHistoryChargeDetl"
    const val PATH_RENEW: String = "/find/lendbook/reNew"
    const val PATH_SEARCH: String = "/find/unify/search"
    const val PATH_ITEM_STOCK: String = "/find/unify/getPItemAndOnShelfCountAndDuxiuImageUrl"

    /** 供界面上"去网页版"用。 */
    fun webUrl(path: String): String = baseUrl + path

    // MARK: - 头

    /**
     * 公共头。`jwtHeader`/`jwt` 只是键名占位，真正的头名由服务器在登录时决定，
     * 所以由调用方把 `jwtHeader` 的值当作头名再塞一次。
     */
    fun baseHeaders(mappingPath: String): List<String> {
        return listOf(
            "User-Agent: " + userAgent,
            "Accept: application/json, text/plain, */*",
            "Origin: " + baseUrl,
            "Referer: " + baseUrl + "/",
            "groupCode: " + groupCode,
            "mappingPath: " + mappingPath,
        )
    }

    /** 登录/会话类接口的头（不带 groupCode 也行，带上更稳）。 */
    fun authHeaders(): List<String> {
        return baseHeaders("")
    }

    // MARK: - 请求体

    /**
     * 读者端列表类接口统一的分页体（loanList / loanHistoryList 用平铺字段，
     * 不是包一层 searchParam；包了会被判定"页码不能为空"）。
     *
     * @param page 从 1 开始
     * @param rows 每页条数
     * @param searchType 1=题名 2=责任者 3=条码号
     * @param searchContent 检索词，空串表示不过滤
     * @param startDate/endDate "yyyy-MM-dd" 或空串表示不限
     */
    fun listBody(
        page: Int,
        rows: Int,
        searchType: Int,
        searchContent: String,
        startDate: String,
        endDate: String,
    ): String {
        val sb = StringBuilder()
        sb.append("{\"page\":").append(if (page < 1) 1 else page)
        sb.append(",\"rows\":").append(if (rows < 1) pageSize else rows)
        sb.append(",\"searchType\":").append(if (searchType < 0) 1 else searchType)
        sb.append(",\"searchContent\":").append(jsonString(searchContent))
        sb.append(",\"sortType\":0")
        sb.append(",\"startDate\":").append(if (startDate.isEmpty()) "null" else jsonString(startDate))
        sb.append(",\"endDate\":").append(if (endDate.isEmpty()) "null" else jsonString(endDate))
        sb.append("}")
        return sb.toString()
    }

    /**
     * 检索请求体。字段名照抄汇文前端 `searchParam`：
     * searchField=keyWord / matchMode=2（包含）/ sortField=relevance。
     */
    fun searchBody(keyword: String, page: Int, rows: Int): String {
        val safePage = if (page < 1) 1 else page
        val safeRows = if (rows < 1) searchPageSize else rows
        val sb = StringBuilder()
        sb.append("{\"docCode\":[null]")
        sb.append(",\"searchFieldContent\":").append(jsonString(keyword))
        sb.append(",\"searchField\":\"keyWord\"")
        sb.append(",\"matchMode\":\"2\"")
        sb.append(",\"sortField\":\"relevance\"")
        sb.append(",\"sortClause\":\"desc\"")
        sb.append(",\"page\":").append(safePage)
        sb.append(",\"rows\":").append(safeRows)
        sb.append(",\"indexSearch\":1}")
        return sb.toString()
    }

    /**
     * 批量查馆藏数量：`{"items":[{"title":…,"recordId":…,"docCode":…,"isbn":…}]}`。
     * 每批最多 [enrichBatchSize] 条，超过服务器会拒。
     */
    fun stockBody(ids: List<String>, titles: List<String>, docCodes: List<String>, isbns: List<String>): String {
        val sb = StringBuilder()
        sb.append("{\"items\":[")
        for (i in ids.indices) {
            if (i > 0) sb.append(',')
            if (i >= enrichBatchSize) break
            sb.append("{\"title\":").append(jsonString(titles.getOrElse(i) { "" }))
            sb.append(",\"recordId\":").append(jsonString(ids[i]))
            sb.append(",\"docCode\":").append(jsonString(docCodes.getOrElse(i) { "" }))
            sb.append(",\"isbn\":").append(jsonString(isbns.getOrElse(i) { "" }))
            sb.append('}')
        }
        sb.append("]}")
        return sb.toString()
    }

    /**
     * 续借请求体：服务器既接受字符串数组也接受 "all"（全部续借）。
     */
    fun renewBody(loanIds: List<String>): String {
        if (loanIds.isEmpty()) return "\"all\""
        val sb = StringBuilder()
        sb.append('[')
        for (i in loanIds.indices) {
            if (i > 0) sb.append(',')
            sb.append(jsonString(loanIds[i]))
        }
        sb.append(']')
        return sb.toString()
    }

    /**
     * 登录请求体。密码必须先用 [LibraryAuth.parseLoginPassword] 的思路
     * DES-ECB/PKCS7 加密后转小写十六进制（Swift 侧用 CommonCrypto 做）；
     * codeKey 是验证码接口返回的票据。
     */
    fun loginBody(
        username: String,
        encryptedPasswordHex: String,
        verifyCode: String,
        codeKey: String,
        mappingPath: String,
    ): String {
        val sb = StringBuilder()
        sb.append("{\"username\":").append(jsonString(username))
        sb.append(",\"password\":").append(jsonString(encryptedPasswordHex))
        sb.append(",\"verifyCode\":").append(jsonString(verifyCode))
        sb.append(",\"codeKey\":").append(jsonString(codeKey))
        sb.append(",\"mappingPath\":").append(jsonString(mappingPath))
        sb.append(",\"nextpath\":").append(jsonString(homePath))
        sb.append(",\"loginSystem\":").append(loginSystem)
        sb.append('}')
        return sb.toString()
    }

    /**
     * 登录失败时服务器的 `data` 常是 `["请输入验证码"]` 这种提示数组，
     * 这种是"能重试"的业务提示，不是会话失效。
     */
    fun isRetryableError(code: Int): Boolean {
        return code == 0 || code == 200 || code == 1042
    }

    /** 最简 JSON 字符串转义（只处理必须转义的那些字符）。 */
    fun jsonString(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (c in value) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> {
                    if (c < ' ') {
                        sb.append("\\u")
                        val hex = c.code.toString(16)
                        sb.append("0".repeat(4 - hex.length)).append(hex)
                    } else {
                        sb.append(c)
                    }
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }
}
