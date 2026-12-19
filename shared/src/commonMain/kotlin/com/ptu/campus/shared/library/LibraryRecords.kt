package com.ptu.campus.shared.library

/**
 * 借阅相关数据的解析：当前借阅、借阅历史、欠费、续借结果。
 *
 * 数据来源（汇文 Libstar 读者端接口，按真实响应字段编写）：
 * - 当前借阅 `POST /find/loanInfo/loanList`
 * - 借阅历史 `POST /find/loanInfo/loanHistoryList`
 * - 现刊借阅 `POST /find/loanInfo/getIssueLoanInfoList` /
 *   `POST /find/loanInfo/getIssueLoanHistory`
 * - 欠费 `POST /find/readerWorkerAtt/userCurrentCharge`
 */
object LibraryRecords {

    /**
     * 解析"当前借阅"条目。
     *
     * 字段对应：recordId/title/author/loanDate/normReturnDate(应还)/yearVol/
     * locationName/callNo/barcode/propNo/renewTimes/isRequested/
     * isOnlineReturn/loanId/docCode。服务器对"无值"常给 null。
     */
    fun parseLoan(node: Any?, isIssue: Boolean): LibraryLoan {
        val map = LibraryParse.asMap(node) ?: return EMPTY_LOAN
        return LibraryLoan(
            loanId = LibraryParse.textField(map["loanId"]),
            recordId = LibraryParse.textField(map["recordId"]),
            title = cleanTitle(map["title"]),
            author = cleanTitle(map["author"]),
            loanDate = LibraryParse.normalizeDate(LibraryParse.textField(map["loanDate"])),
            dueDate = LibraryParse.normalizeDate(
                firstText(map, listOf("normReturnDate", "returnDate", "dueDate"))
            ),
            yearVol = LibraryParse.textField(map["yearVol"]),
            locationName = LibraryParse.textField(map["locationName"]),
            callNo = LibraryParse.textField(map["callNo"]),
            barcode = LibraryParse.textField(map["barcode"]),
            propNo = LibraryParse.textField(map["propNo"]),
            renewTimes = LibraryParse.textField(map["renewTimes"]),
            isRequested = LibraryParse.textField(map["isRequested"]),
            onlineReturn = LibraryParse.textField(map["isOnlineReturn"]),
            docCode = LibraryParse.textField(map["docCode"]),
            isIssue = isIssue,
            rawJson = "",
        )
    }

    /**
     * 解析当前借阅响应体。`isIssue=true` 对应现刊借阅接口。
     * 同一 recordId 只保留第一条（与汇文前端去重规则一致）。
     */
    fun parseLoans(body: String, page: Int, isIssue: Boolean): LibraryLoad<LibraryLoanPage> {
        val check = LibraryAuth.classify(200, body)
        if (!check.ok) {
            return LibraryAuth.loadOf(false, check.unauthorized, check.message, null)
        }
        val root = LibraryAuth.safeParse(body)
        val list = LibraryParse.listOf(root)
        val loans = ArrayList<LibraryLoan>()
        val seen = LinkedHashSet<String>()
        for (node in list) {
            val loan = parseLoan(node, isIssue)
            val key = if (loan.recordId.isNotEmpty()) loan.recordId else loan.barcode + "|" + loan.title
            if (key.isEmpty()) continue
            if (seen.add(key)) loans.add(loan)
        }
        val total = LibraryParse.totalOf(root, loans.size)
        val result = LibraryLoanPage(loans, total, safePage(page))
        return LibraryAuth.loadOf(true, false, "", result)
    }

    /** 解析"借阅历史"条目：比当前借阅多了 returnDate（实还日期）。 */
    fun parseHistory(node: Any?, isIssue: Boolean): LibraryLoanHistory {
        val map = LibraryParse.asMap(node) ?: return EMPTY_HISTORY
        return LibraryLoanHistory(
            loanId = LibraryParse.textField(map["loanId"]),
            recordId = LibraryParse.textField(map["recordId"]),
            title = cleanTitle(map["title"]),
            author = cleanTitle(map["author"]),
            loanDate = LibraryParse.normalizeDate(LibraryParse.textField(map["loanDate"])),
            dueDate = LibraryParse.normalizeDate(
                firstText(map, listOf("normReturnDate", "dueDate", "returnDate"))
            ),
            returnDate = LibraryParse.normalizeDate(LibraryParse.textField(map["returnDate"])),
            locationName = LibraryParse.textField(map["locationName"]),
            callNo = LibraryParse.textField(map["callNo"]),
            barcode = LibraryParse.textField(map["barcode"]),
            propNo = LibraryParse.textField(map["propNo"]),
            isIssue = isIssue,
            rawJson = "",
        )
    }

    /** 解析借阅历史响应体；同样按 recordId+借出日期+条码去重。 */
    fun parseHistories(body: String, page: Int, isIssue: Boolean): LibraryLoad<LibraryHistoryPage> {
        val check = LibraryAuth.classify(200, body)
        if (!check.ok) {
            return LibraryAuth.loadOf(false, check.unauthorized, check.message, null)
        }
        val root = LibraryAuth.safeParse(body)
        val list = LibraryParse.listOf(root)
        val records = ArrayList<LibraryLoanHistory>()
        val seen = LinkedHashSet<String>()
        for (node in list) {
            val record = parseHistory(node, isIssue)
            val key = record.recordId + "|" + record.loanDate + "|" + record.barcode
            if (key.replace("|", "").isEmpty()) continue
            if (seen.add(key)) records.add(record)
        }
        val total = LibraryParse.totalOf(root, records.size)
        val result = LibraryHistoryPage(records, total, safePage(page))
        return LibraryAuth.loadOf(true, false, "", result)
    }

    /**
     * 解析欠费条目。`userCurrentCharge` 每项形如
     * `{"behaviourDetlId":"…","behaviourTypeName":"超期罚款","dueDebt":"3.00",
     *   "title":"…","barcode":"…","remark":"…"}`；
     * 不同馆字段名会飘，所以金额/名称/说明都做多键兼容。
     */
    fun parseDebt(node: Any?): LibraryDebt {
        val map = LibraryParse.asMap(node) ?: return EMPTY_DEBT
        val amountText = firstText(
            map,
            listOf("dueDebt", "shouldPay", "fee", "money", "amount", "debt", "price"),
        )
        val amountValue = LibraryParse.doubleField(amountText)
        return LibraryDebt(
            name = firstText(map, listOf("behaviourTypeName", "fundType", "typeName", "feeName")),
            amount = if (amountText.isEmpty()) "" else LibraryParse.moneyText(amountValue),
            amountValue = amountValue,
            title = cleanTitle(map["title"]),
            barcode = LibraryParse.textField(map["barcode"]),
            remark = firstText(map, listOf("remark", "remarks", "memo", "note")),
            state = firstText(map, listOf("state", "status", "payState", "behaviourState")),
            date = LibraryParse.normalizeDate(
                firstText(map, listOf("date", "shouldPayDate", "dueDate", "createDate", "operDate"))
            ),
        )
    }

    /**
     * 解析欠费响应。data 可能是数组，也可能包一层 `{list:[…]}`。
     * 金额逐项累加后保留两位小数。
     */
    fun parseDebts(body: String): LibraryLoad<LibraryDebtSummary> {
        val check = LibraryAuth.classify(200, body)
        if (!check.ok) {
            return LibraryAuth.loadOf(false, check.unauthorized, check.message, null)
        }
        val root = LibraryAuth.safeParse(body)
        val list = LibraryParse.listOf(root)
        val items = ArrayList<LibraryDebt>()
        var total = 0.0
        for (node in list) {
            val debt = parseDebt(node)
            if (debt.name.isEmpty() && debt.amountValue <= 0.0 && debt.title.isEmpty()) continue
            items.add(debt)
            total += debt.amountValue
        }
        val rounded = LibraryParse.doubleField(LibraryParse.moneyText(total))
        val summary = LibraryDebtSummary(items, rounded, items.size)
        return LibraryAuth.loadOf(true, false, "", summary)
    }

    /**
     * 解析续借响应。汇文成功时形如
     * `{"success":true,"data":{"successLendBookList":[…],
     *   "failLendBookList":[{"title":…,"message":…}]}}`；
     * 部分版本 data 直接是数组或带 msg。失败明细统一成"书名：原因"。
     */
    fun parseRenew(body: String): LibraryRenewResult {
        val check = LibraryAuth.classify(200, body)
        if (!check.ok) {
            return LibraryRenewResult(false, 0, 0, emptyList(), check.message)
        }
        val root = LibraryAuth.safeParse(body)
        val data = LibraryParse.dataOf(root)
        val map = LibraryParse.asMap(data)
        var success = 0
        val failures = ArrayList<String>()
        if (map != null) {
            success = countOf(map, listOf("successLendBookList", "successList", "successCount"))
            val failList = firstList(map, listOf("failLendBookList", "failList", "fail"))
            for (node in failList) {
                failures.add(describeFailure(node))
            }
        } else {
            val direct = LibraryParse.asList(data)
            if (direct != null) success = direct.size
        }
        val fail = failures.size
        val message = if (fail == 0) {
            if (success > 0) "续借成功 " + success + " 本" else "续借完成"
        } else {
            "有 " + fail + " 本续借失败"
        }
        return LibraryRenewResult(true, success, fail, failures, message)
    }

    private fun describeFailure(node: Any?): String {
        val map = LibraryParse.asMap(node)
        if (map == null) return LibraryParse.textField(node)
        val title = cleanTitle(map["title"])
        val reason = firstText(map, listOf("message", "msg", "reason", "remark"))
        if (title.isEmpty()) return reason
        if (reason.isEmpty()) return title
        return title + "：" + reason
    }

    private fun countOf(map: Map<String, Any?>, keys: List<String>): Int {
        for (key in keys) {
            val value = map[key]
            if (value is Boolean) continue
            val list = LibraryParse.asList(value)
            if (list != null) return list.size
            if (value != null) {
                val n = LibraryParse.intField(value)
                if (n > 0) return n
            }
        }
        return 0
    }

    private fun firstList(map: Map<String, Any?>, keys: List<String>): List<Any?> {
        for (key in keys) {
            val list = LibraryParse.asList(map[key])
            if (list != null) return list
        }
        return emptyList()
    }

    private fun cleanTitle(value: Any?): String {
        return LibraryParse.textOnly(LibraryParse.scalarText(value))
    }

    private fun firstText(map: Map<String, Any?>, keys: List<String>): String {
        for (key in keys) {
            val text = LibraryParse.textField(map[key])
            if (text.isNotEmpty()) return text
        }
        return ""
    }

    private fun safePage(page: Int): Int = if (page < 1) 1 else page

    private val EMPTY_LOAN = LibraryLoan(
        loanId = "",
        recordId = "",
        title = "",
        author = "",
        loanDate = "",
        dueDate = "",
        yearVol = "",
        locationName = "",
        callNo = "",
        barcode = "",
        propNo = "",
        renewTimes = "",
        isRequested = "",
        onlineReturn = "",
        docCode = "",
        isIssue = false,
        rawJson = "",
    )

    private val EMPTY_HISTORY = LibraryLoanHistory(
        loanId = "",
        recordId = "",
        title = "",
        author = "",
        loanDate = "",
        dueDate = "",
        returnDate = "",
        locationName = "",
        callNo = "",
        barcode = "",
        propNo = "",
        isIssue = false,
        rawJson = "",
    )

    private val EMPTY_DEBT = LibraryDebt(
        name = "",
        amount = "",
        amountValue = 0.0,
        title = "",
        barcode = "",
        remark = "",
        state = "",
        date = "",
    )
}
