package com.ptu.campus.shared.library

/**
 * 把 `LibraryContract` 的路径/请求体组装成 Swift 侧可以直接用的"请求计划"。
 *
 * 为什么要这一层：iOS 没有编译期检查，路径拼错只会在运行时 404。放这里以后
 * 每个请求都能被 JVM 单测覆盖；Swift 只负责 `transform(plan)` 发出去。
 *
 * 约定：`mappingPath` 是当前页面路径去掉前导斜杠（汇文用它做前端校验），
 * 接口调用时传空串。
 */
object LibraryClient {

    /** 一个待发的 HTTP 请求。 */
    data class RequestPlan(
        val method: String,
        val url: String,
        /** "头名: 值"，顺序无关，交给 URLSession 逐条 setValue。 */
        val headers: List<String>,
        /** JSON 文本；GET 为空串。 */
        val body: String,
    )

    /** 验证码：`GET /oga/verifycode/img`，返回 codeKey 与 base64 图片。 */
    fun captcha(): RequestPlan {
        return RequestPlan("GET", LibraryContract.webUrl(LibraryContract.PATH_CAPTCHA), headers(""), "")
    }

    /**
     * 登录。`encryptedPasswordHex` 必须是 DES-ECB/PKCS7 后的小写十六进制
     * （Swift 侧用 CommonCrypto 的 kCCAlgorithmDES 实现，密钥见报告）。
     */
    fun login(username: String, encryptedPasswordHex: String, verifyCode: String, codeKey: String, mappingPath: String): RequestPlan {
        val path = if (mappingPath.isEmpty()) "login" else mappingPath
        return RequestPlan(
            "POST",
            LibraryContract.webUrl(LibraryContract.PATH_LOGIN),
            authHeaders("login"),
            LibraryContract.loginBody(username, encryptedPasswordHex, verifyCode, codeKey, path),
        )
    }

    /** 登出（尽力而为，失败也当作已登出）。 */
    fun logout(): RequestPlan {
        return RequestPlan("POST", LibraryContract.webUrl(LibraryContract.PATH_LOGOUT), authHeaders("logout"), "{}")
    }

    /** 读者信息：`GET /oga/userinfo`。 */
    fun userInfo(): RequestPlan {
        return RequestPlan("GET", LibraryContract.webUrl(LibraryContract.PATH_USER_INFO), authHeaders("userInfo"), "")
    }

    /** 分馆代码（也可硬编码 201421）。 */
    fun groupCode(): RequestPlan {
        return RequestPlan(
            "POST",
            LibraryContract.webUrl(LibraryContract.PATH_GROUP_CODE),
            authHeaders(""),
            "{\"mappingPath\":\"\"}",
        )
    }

    /** 当前借阅。 */
    fun loans(page: Int): RequestPlan {
        val body = LibraryContract.listBody(page, LibraryContract.pageSize, 1, "", "", "")
        return RequestPlan("POST", LibraryContract.webUrl(LibraryContract.PATH_LOAN_LIST), authHeaders("loanList"), body)
    }

    /** 现刊借阅（期刊与图书是两套接口）。 */
    fun issueLoans(page: Int): RequestPlan {
        val body = LibraryContract.listBody(page, LibraryContract.pageSize, 1, "", "", "")
        return RequestPlan(
            "POST",
            LibraryContract.webUrl(LibraryContract.PATH_ISSUE_LOAN),
            authHeaders(""),
            body,
        )
    }

    /** 借阅历史；日期用 "yyyy-MM-dd"。 */
    fun history(page: Int, startDate: String, endDate: String): RequestPlan {
        val body = LibraryContract.listBody(page, LibraryContract.pageSize, 1, "", startDate, endDate)
        return RequestPlan("POST", LibraryContract.webUrl(LibraryContract.PATH_LOAN_HISTORY), authHeaders("loanHistoryList"), body)
    }

    /** 现刊借阅历史。 */
    fun issueHistory(page: Int, startDate: String, endDate: String): RequestPlan {
        val body = LibraryContract.listBody(page, LibraryContract.pageSize, 1, "", startDate, endDate)
        return RequestPlan(
            "POST",
            LibraryContract.webUrl(LibraryContract.PATH_ISSUE_HISTORY),
            authHeaders(""),
            body,
        )
    }

    /** 当前欠费。 */
    fun debts(): RequestPlan {
        val body = LibraryContract.listBody(1, LibraryContract.pageSize, 1, "", "", "")
        return RequestPlan(
            "POST",
            LibraryContract.webUrl(LibraryContract.PATH_CURRENT_CHARGE),
            authHeaders("userCurrentCharge"),
            body,
        )
    }

    /** 历史缴费记录。 */
    fun debtHistory(page: Int): RequestPlan {
        val sb = StringBuilder()
        sb.append("{\"pageNum\":").append(if (page < 1) 1 else page)
        sb.append(",\"pageSize\":").append(LibraryContract.pageSize)
        sb.append(",\"searchType\":1")
        sb.append(",\"searchContent\":\"\"}")
        return RequestPlan(
            "POST",
            LibraryContract.webUrl(LibraryContract.PATH_HISTORY_CHARGE),
            authHeaders("userHistoryChargeDetl"),
            sb.toString(),
        )
    }

    /** 续借：传空列表表示全部续借。 */
    fun renew(loanIds: List<String>): RequestPlan {
        return RequestPlan(
            "POST",
            LibraryContract.webUrl(LibraryContract.PATH_RENEW),
            authHeaders("reNew"),
            LibraryContract.renewBody(loanIds),
        )
    }

    /** 检索。 */
    fun search(keyword: String, page: Int): RequestPlan {
        val body = LibraryContract.searchBody(keyword, page, LibraryContract.searchPageSize)
        return RequestPlan("POST", LibraryContract.webUrl(LibraryContract.PATH_SEARCH), authHeaders(""), body)
    }

    /** 批量补馆藏数量（一次最多 10 本）。 */
    fun stock(books: List<LibrarySearchBook>): RequestPlan {
        val ids = ArrayList<String>()
        val titles = ArrayList<String>()
        val docCodes = ArrayList<String>()
        val isbns = ArrayList<String>()
        for (book in books) {
            ids.add(book.recordId)
            titles.add(book.title)
            docCodes.add(book.docCode)
            isbns.add(book.isbn)
        }
        val body = LibraryContract.stockBody(ids, titles, docCodes, isbns)
        return RequestPlan(
            "POST",
            LibraryContract.webUrl(LibraryContract.PATH_ITEM_STOCK),
            authHeaders(""),
            body,
        )
    }

    /**
     * 把登录票据塞进头里：汇文不固定头名，`jwtHeader` 才是头名。
     * 已有同名头时覆盖。
     */
    fun withToken(plan: RequestPlan, headerName: String, headerValue: String): RequestPlan {
        if (headerName.isEmpty() || headerValue.isEmpty()) return plan
        val lower = headerName.lowercase()
        val kept = ArrayList<String>()
        for (line in plan.headers) {
            val idx = line.indexOf(':')
            val name = if (idx > 0) line.substring(0, idx).trim().lowercase() else ""
            if (name != lower) kept.add(line)
        }
        kept.add(headerName + ": " + headerValue)
        return RequestPlan(plan.method, plan.url, kept, plan.body)
    }

    /** 未登录也能用的公共头。 */
    fun headers(mappingPath: String): List<String> {
        return LibraryContract.baseHeaders(mappingPath)
    }

    private fun authHeaders(mappingPath: String): List<String> {
        return LibraryContract.baseHeaders(mappingPath)
    }
}
