package com.ptu.campus.shared.library

/**
 * 图书馆（汇文 Libstar OPAC，mfindptu.libsp.cn）的纯数据模型。
 *
 * 这些类只描述"服务器页面/接口里出现的字段"，不含任何 UI 或网络细节：
 * 网络在 Swift（URLSession），HTML/JSON 解析在这里，单元测试跑在 JVM 上。
 */

/** 一条"当前借阅"记录（/find/loanInfo/loanList 的 searchResult 项）。 */
data class LibraryLoan(
    val loanId: String,
    val recordId: String,
    val title: String,
    val author: String,
    val loanDate: String,
    /** 应还日期（normReturnDate）。 */
    val dueDate: String,
    val yearVol: String,
    val locationName: String,
    val callNo: String,
    val barcode: String,
    val propNo: String,
    val renewTimes: String,
    val isRequested: String,
    /** 服务器上"还书中"/在途标记，非空即表示本条正在办理归还。 */
    val onlineReturn: String,
    val docCode: String,
    /** 是否为现刊（期刊借阅走 getIssueLoanInfoList）。 */
    val isIssue: Boolean,
    val rawJson: String,
)

/** 一条"借阅历史"记录（/find/loanInfo/loanHistoryList 的 searchResult 项）。 */
data class LibraryLoanHistory(
    val loanId: String,
    val recordId: String,
    val title: String,
    val author: String,
    val loanDate: String,
    val dueDate: String,
    /** 实还日期，未还会是空串。 */
    val returnDate: String,
    val locationName: String,
    val callNo: String,
    val barcode: String,
    val propNo: String,
    val isIssue: Boolean,
    val rawJson: String,
)

/** 一条欠费/罚款（/find/readerWorkerAtt/userCurrentCharge 的 data 数组成员）。 */
data class LibraryDebt(
    val name: String,
    /** 金额字符串，保留服务器原样（"3.00"）。 */
    val amount: String,
    /** 金额数值，用于合计与排序；解析失败为 0。 */
    val amountValue: Double,
    val title: String,
    val barcode: String,
    val remark: String,
    /** 处理状态/来源描述（behaviourTypeName / fundType 之类）。 */
    val state: String,
    /** 应缴日期之类的时间文本。 */
    val date: String,
)

/** 一条检索结果（/find/unify/search 的 searchResult 项，已去掉高亮标记）。 */
data class LibrarySearchBook(
    val recordId: String,
    val title: String,
    val author: String,
    val publisher: String,
    val publishYear: String,
    val isbn: String,
    val callNo: String,
    val docName: String,
    /** 文献类型（普通图书/期刊…），检索结果里的 docType 或 docName。 */
    val docType: String,
    val docCode: String,
    /** /find/unify/search 返回的物理馆藏数量（physicalCount）。 */
    val physicalCount: Int,
    /** 电子资源数量。 */
    val eCount: Int,
    /** 摘要（adstract / ddAbstract）。 */
    val summary: String,
    /** 补充接口返回的在架可借数量，-1 表示还没查过。 */
    val onShelfCount: Int,
    /** 馆藏状态文案，由 [LibraryCatalog.shelfState] 生成。 */
    val shelfState: String,
    val coverUrl: String,
)

/** 检索结果一页。 */
data class LibrarySearchPage(
    val books: List<LibrarySearchBook>,
    val total: Int,
    val page: Int,
)

/** 读者基本信息（/oga/userinfo 的 data，或登录返回的 user 节点）。 */
data class LibraryReader(
    /** 姓名;服务器常见字段名为 name / userName / realName。 */
    val name: String,
    /** 读者证号 / 学工号（primaryId / cardNo / username）。 */
    val cardNo: String,
    /** 院系 / 单位。 */
    val department: String,
    /** 读者类型（本科生/研究生…）。 */
    val readerType: String,
    /** 证件有效期。 */
    val expireDate: String,
)

/** 一次鉴权结果：成功时带 jwt 头名与值，失败时 unauthorized/失败原因。 */
data class LibraryToken(
    /** 服务器要求的头名（jwtHeader），例如 "X-Access-Token"。 */
    val headerName: String,
    /** 头值（jwt）。 */
    val headerValue: String,
    /** 登录成功的读者信息，可能为空。 */
    val reader: LibraryReader,
    /** 汇总出来的提示文案。 */
    val message: String,
)

/** 一次读者端接口调用的结果封装。 */
data class LibraryLoad<T>(
    /** 是否成功。 */
    val ok: Boolean,
    /** 会话过期（HTTP 401 或 errCode 401），调用方应清凭证回到登录页。 */
    val unauthorized: Boolean,
    /** 失败原因（成功时为空）。 */
    val message: String,
    /** 数据；失败时为 null。 */
    val data: T?,
)

/** 当前借阅列表 + 服务器给出的总条数。 */
data class LibraryLoanPage(
    val loans: List<LibraryLoan>,
    val total: Int,
    val page: Int,
)

/** 借阅历史列表 + 总条数。 */
data class LibraryHistoryPage(
    val records: List<LibraryLoanHistory>,
    val total: Int,
    val page: Int,
)

/** 欠费汇总。 */
data class LibraryDebtSummary(
    val items: List<LibraryDebt>,
    /** 合计金额（两位小数）。 */
    val total: Double,
    val count: Int,
) {
    val isEmpty: Boolean get() = items.isEmpty()
}

/**
 * 借阅提醒：把"应还/超期/欠费"压成给界面看的几行字。
 *
 * `level` 0=正常，1=注意（3 天内到期或有欠费），2=紧急（已超期）。
 */
data class LibraryAlert(
    val level: Int,
    val title: String,
    val detail: String,
)

/** 续借结果。 */
data class LibraryRenewResult(
    val ok: Boolean,
    val successCount: Int,
    val failCount: Int,
    /** 失败明细：书名为 key，原因为 value。 */
    val failures: List<String>,
    val message: String,
)
