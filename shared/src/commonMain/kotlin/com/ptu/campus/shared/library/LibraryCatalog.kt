package com.ptu.campus.shared.library

/**
 * 馆藏检索结果的解析与"该不该借/还能不能借"的判定。
 *
 * 数据来源（汇文 Libstar 检索接口，匿名可调用）：
 * - `POST /find/unify/search` 返回 `data.numFound` 与 `data.searchResult`；
 * - `POST /find/unify/getPItemAndOnShelfCountAndDuxiuImageUrl`
 *   返回 `data."<recordId>".{onShelfCount, physicalCount, eCount, duxiuImageUrl, …}`。
 *
 * 检索结果里的书名/作者常带高亮标签 `<span style="color:#f73131">词</span>`，
 * 这里统一剥掉，界面只拿纯文本。
 */
object LibraryCatalog {

    /**
     * 解析一条检索结果。
     *
     * 字段：recordId/title/author/publisher/publishYear/isbn/callNo/docCode/
     * physicalCount/eCount/adstract(摘要)/docName(文献类型)。
     */
    fun parseBook(node: Any?): LibrarySearchBook {
        val map = LibraryParse.asMap(node) ?: return EMPTY_BOOK
        val year = firstText(map, listOf("publishYear", "pubYear", "year"))
        val summary = firstText(map, listOf("adstract", "ddAbstract", "summary", "abstract", "intro"))
        val docName = LibraryParse.textField(map["docName"])
        val docType = firstText(map, listOf("docTypeName", "docType", "classifyName", "typeName"))
        return LibrarySearchBook(
            recordId = LibraryParse.textField(map["recordId"]),
            title = LibraryParse.stripHighlight(LibraryParse.scalarText(map["title"])),
            author = LibraryParse.stripHighlight(LibraryParse.scalarText(map["author"])),
            publisher = LibraryParse.textOnly(LibraryParse.scalarText(map["publisher"])),
            publishYear = LibraryParse.cleanText(year),
            isbn = LibraryParse.textField(map["isbn"]),
            callNo = LibraryParse.textOnly(LibraryParse.scalarText(map["callNo"])),
            docName = docName,
            docType = if (docType.isNotEmpty()) docType else docName,
            docCode = LibraryParse.textField(map["docCode"]),
            physicalCount = LibraryParse.intField(map["physicalCount"]),
            eCount = LibraryParse.intField(map["eCount"]),
            summary = LibraryParse.cleanText(summary),
            onShelfCount = -1,
            shelfState = "",
            coverUrl = LibraryParse.textField(map["duxiuImageUrl"]),
        )
    }

    /** 解析检索响应：`data.searchResult` + `data.numFound`。 */
    fun parseSearch(body: String, page: Int): LibraryLoad<LibrarySearchPage> {
        val check = LibraryAuth.classify(200, body)
        if (!check.ok) {
            return LibraryAuth.loadOf(false, check.unauthorized, check.message, null)
        }
        val root = LibraryAuth.safeParse(body)
        val list = LibraryParse.listOf(root)
        val books = ArrayList<LibrarySearchBook>()
        val seen = LinkedHashSet<String>()
        for (node in list) {
            val book = parseBook(node)
            val key = if (book.recordId.isNotEmpty()) book.recordId else book.title + "@" + book.publisher
            if (key.isEmpty()) continue
            if (seen.add(key)) books.add(book)
        }
        val total = LibraryParse.totalOf(root, books.size)
        val result = LibrarySearchPage(books, total, if (page < 1) 1 else page)
        return LibraryAuth.loadOf(true, false, "", result)
    }

    /**
     * 馆藏数量接口的返回是一张"recordId → 数量"的表，
     * 这里解析成 Map<String, Int>（recordId → 在架可借数）。查不到的数量为 -1。
     */
    fun parseStockCounts(body: String): Map<String, Int> {
        val result = HashMap<String, Int>()
        val root = LibraryAuth.safeParse(body)
        val data = LibraryParse.dataOf(root)
        val map = LibraryParse.asMap(data)
        if (map == null) return result
        for (key in map.keys) {
            val node = LibraryParse.asMap(map[key])
            if (node == null) continue
            var count = -1
            if (node.containsKey("onShelfCount")) {
                count = LibraryParse.intField(node["onShelfCount"])
            } else if (node.containsKey("availableCount")) {
                count = LibraryParse.intField(node["availableCount"])
            }
            result[key] = count
        }
        return result
    }

    /** 给单本书补上"在架 N 本"与馆藏状态文案。 */
    fun enrichBook(book: LibrarySearchBook, onShelf: Int): LibrarySearchBook {
        val state = if (onShelf == book.onShelfCount) {
            book.shelfState
        } else {
            shelfState(onShelf, book.physicalCount, book.eCount)
        }
        return LibrarySearchBook(
            recordId = book.recordId,
            title = book.title,
            author = book.author,
            publisher = book.publisher,
            publishYear = book.publishYear,
            isbn = book.isbn,
            callNo = book.callNo,
            docName = book.docName,
            docType = book.docType,
            docCode = book.docCode,
            physicalCount = book.physicalCount,
            eCount = book.eCount,
            summary = book.summary,
            onShelfCount = onShelf,
            shelfState = state,
            coverUrl = book.coverUrl,
        )
    }

    /**
     * 馆藏状态文案（与汇文前端"可借 N 本 / 全部借出"的口径一致）：
     * - onShelf > 0            → "可借 N 本"
     * - onShelf == 0 且馆藏>0   → "已借完"
     * - onShelf < 0（没查过）   → 馆藏数 > 0 时 "馆藏 N 本"，否则空
     * - 有电子书时追加 "·电子书"
     */
    fun shelfState(onShelf: Int, physicalCount: Int, eCount: Int): String {
        val sb = StringBuilder()
        if (onShelf > 0) {
            sb.append("可借 ").append(onShelf).append(" 本")
        } else if (onShelf == 0) {
            sb.append(if (physicalCount > 0) "已借完" else "无馆藏")
        } else if (physicalCount > 0) {
            sb.append("馆藏 ").append(physicalCount).append(" 本")
        }
        if (eCount > 0) {
            if (sb.isNotEmpty()) sb.append(" · ")
            sb.append("电子书")
        }
        return sb.toString()
    }

    /**
     * 借阅提醒：把一堆在当前借阅里的书压成给界面看的一句话。
     *
     * 规则（与汇文前端提示口径一致）：
     * - 有超期（剩余天数 < 0）→ level 2，列出最多 3 本；
     * - 3 天内到期 → level 1；
     * - 有欠费 → 至少 level 1；
     * - 都没有 → level 0，"全部按时归还"。
     *
     * @param today "yyyy-MM-dd"
     * @param debtTotal 欠费合计
     */
    fun buildAlerts(loans: List<LibraryLoan>, today: String, debtTotal: Double): List<LibraryAlert> {
        val alerts = ArrayList<LibraryAlert>()
        val overdue = ArrayList<String>()
        val soon = ArrayList<String>()
        for (loan in loans) {
            val remain = LibraryParse.daysRemaining(loan.dueDate, today)
            if (remain == null) continue
            if (remain < 0) {
                overdue.add(titleOf(loan.title) + "（超期 " + (-remain) + " 天）")
            } else if (remain <= 3) {
                soon.add(titleOf(loan.title) + "（" + (if (remain == 0) "今天到期" else "还剩 " + remain + " 天") + "）")
            }
        }
        if (overdue.isNotEmpty()) {
            alerts.add(
                LibraryAlert(
                    level = 2,
                    title = "有 " + overdue.size + " 本已超期",
                    detail = joinTop(overdue),
                )
            )
        }
        if (soon.isNotEmpty()) {
            alerts.add(
                LibraryAlert(
                    level = 1,
                    title = "有 " + soon.size + " 本即将到期",
                    detail = joinTop(soon),
                )
            )
        }
        if (debtTotal > 0.0) {
            alerts.add(
                LibraryAlert(
                    level = 1,
                    title = "有未缴欠费 " + LibraryParse.moneyText(debtTotal) + " 元",
                    detail = "请到图书馆服务台或读者门户缴纳，欠费会影响借阅与续借。",
                )
            )
        }
        if (alerts.isEmpty()) {
            val detail = if (loans.isEmpty()) {
                "当前没有在借图书。"
            } else {
                "当前借阅 " + loans.size + " 本，均未进入 3 天到期提醒。"
            }
            alerts.add(LibraryAlert(0, "借阅状态正常", detail))
        }
        return alerts
    }

    private fun joinTop(items: List<String>): String {
        val top = ArrayList<String>()
        var i = 0
        while (i < items.size && i < 3) {
            top.add(items[i])
            i++
        }
        var text = top.joinToString("；")
        if (items.size > 3) text = text + " 等"
        return text
    }

    private fun titleOf(title: String): String = if (title.isEmpty()) "未命名图书" else title

    private fun firstText(map: Map<String, Any?>, keys: List<String>): String {
        for (key in keys) {
            val text = LibraryParse.textField(map[key])
            if (text.isNotEmpty()) return text
        }
        return ""
    }

    private val EMPTY_BOOK = LibrarySearchBook(
        recordId = "",
        title = "",
        author = "",
        publisher = "",
        publishYear = "",
        isbn = "",
        callNo = "",
        docName = "",
        docType = "",
        docCode = "",
        physicalCount = 0,
        eCount = 0,
        summary = "",
        onShelfCount = -1,
        shelfState = "",
        coverUrl = "",
    )
}
