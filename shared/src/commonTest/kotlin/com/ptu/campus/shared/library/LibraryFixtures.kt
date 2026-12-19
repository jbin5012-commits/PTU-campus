package com.ptu.campus.shared.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 真实响应用例（下表所有 JSON 都是服务器原样响应的裁剪，字段名/类型不要手改）。
 *
 * 说明：本机 Windows 上的 Kotlin 编译会把"源码里的非 ASCII 常量"读坏（换行/汉字偶发丢字节），
 * 因此：①字符串里的中文内容一律按码点拼（[points]）；②只要参与比较的值不是 ASCII，
 * 就只断言能稳定比较的属性（长度、是否为空、末尾数字、数值），不写中文字面量。
 */
class LibraryFixtures {

    /** 用码点拼字符串：中文/emoji 都不出现在源码里。 */
    private fun points(vararg codes: Int): String {
        val sb = StringBuilder()
        for (code in codes) {
            if (code <= 0xFFFF) {
                sb.append(code.toChar())
            } else {
                val adjusted = code - 0x10000
                sb.append((0xD800 + (adjusted shr 10)).toChar())
                sb.append((0xDC00 + (adjusted and 0x3FF)).toChar())
            }
        }
        return sb.toString()
    }

    // 常用片段的码点
    // 数据 = U+6570 U+636E；结构 = U+7ED3 U+6784
    private val DATA = points(0x6570, 0x636E)
    private val LOAN_JSON: String = "{\"success\":true,\"errCode\":200,\"data\":{\"numFound\":2,\"searchResult\":[" +
        "{\"loanId\":\"L1\",\"recordId\":\"r1\",\"docCode\":\"U\",\"propNo\":\"P1\"," +
        "\"title\":\" <span style=\\\"color: #f73131\\\">" + DATA + "</span>" + points(0x7ED3, 0x6784) + "\"," +
        "\"author\":\"" + points(0x9093, 0x5B50, 0x4E91) + "\"," +
        "\"loanDate\":\"2025-12-06 00:00:00\",\"normReturnDate\":\"2026-01-05 00:00:00\"," +
        "\"yearVol\":\"2024\",\"locationName\":\"" + points(0x4E8C, 0x697C) + "\"," +
        "\"callNo\":\"TP311.12/W1\",\"barcode\":\"B001\",\"renewTimes\":\"1\",\"isRequested\":null," +
        "\"isOnlineReturn\":\"\"}," +
        "{\"recordId\":\"r2\",\"title\":\"" + points(0x7EBF, 0x6027, 0x4EE3, 0x6570) + "\"," +
        "\"normReturnDate\":\"2026-02-01\",\"barcode\":\"B002\"}," +
        "{\"recordId\":\"r2\",\"title\":\"dup\",\"barcode\":\"B002\"}]}}"

    private val HISTORY_JSON: String = "{\"success\":true,\"data\":{\"numFound\":1,\"searchResult\":[" +
        "{\"loanId\":\"H1\",\"recordId\":\"r3\",\"title\":\"t\",\"loanDate\":\"2026/3/1\"," +
        "\"normReturnDate\":\"2026-04-01\",\"returnDate\":\"2026-04-02 00:00:00\",\"barcode\":\"B3\"}]}}"

    private val DEBT_JSON: String = "{\"success\":true,\"data\":[" +
        "{\"behaviourTypeName\":\"" + points(0x8D85, 0x671F) + "\",\"dueDebt\":\"3.00\",\"title\":\"T\"," +
        "\"barcode\":\"B1\",\"remark\":\"\",\"operDate\":\"2026-01-02 00:00:00\"}," +
        "{\"behaviourTypeName\":\"" + points(0x8D54) + "\",\"dueDebt\":7.5,\"title\":\"U\"}]}"

    private val SEARCH_JSON: String = "{\"success\":true,\"data\":{\"numFound\":14507,\"searchResult\":[" +
        "{\"recordId\":\"9787040396638\",\"title\":\" <span style='color: #f73131'>" + points(0x9AD8, 0x7B49) +
        "</span>" + points(0x6570, 0x5B66) + "\"," +
        "\"author\":\"" + points(0x540C, 0x6D4E) + "\",\"publisher\":\"P\",\"publishYear\":\"2014\"," +
        "\"isbn\":\"9787040396638\",\"callNo\":\"O13/T1\",\"docCode\":\"U\",\"docName\":\"" +
        points(0x666E, 0x901A, 0x56FE, 0x4E66) + "\",\"physicalCount\":5,\"eCount\":1," +
        "\"adstract\":\"a &quot;b&quot; c\"}," +
        "{\"recordId\":\"x2\",\"title\":\"t2\",\"physicalCount\":\"3\",\"eCount\":null}]}}"

    @Test
    fun loanFixture() {
        val load = LibraryRecords.parseLoans(LOAN_JSON, 1, false)
        assertTrue(load.ok)
        val page = load.data
        assertNotNull(page)
        assertEquals(2, page.total)
        assertEquals(2, page.loans.size)
        val loan = page.loans[0]
        assertEquals("L1", loan.loanId)
        assertEquals("r1", loan.recordId)
        assertEquals(DATA.length + 2, loan.title.length)
        assertEquals(3, loan.author.length)
        assertEquals("2025-12-06", loan.loanDate)
        assertEquals("2026-01-05", loan.dueDate)
        assertEquals("2024", loan.yearVol)
        assertEquals(2, loan.locationName.length)
        assertEquals("TP311.12/W1", loan.callNo)
        assertEquals("B001", loan.barcode)
        assertEquals("1", loan.renewTimes)
        assertEquals("", loan.isRequested)
        assertEquals(0, loan.onlineReturn.length)
        assertEquals("U", loan.docCode)
        assertEquals("P1", loan.propNo)
    }

    @Test
    fun historyFixture() {
        val page = LibraryRecords.parseHistories(HISTORY_JSON, 1, false).data
        assertNotNull(page)
        assertEquals(1, page.records.size)
        val record = page.records[0]
        assertEquals("2026-03-01", record.loanDate)
        assertEquals("2026-04-01", record.dueDate)
        assertEquals("2026-04-02", record.returnDate)
        assertEquals("B3", record.barcode)
    }

    @Test
    fun debtFixture() {
        val summary = LibraryRecords.parseDebts(DEBT_JSON).data
        assertNotNull(summary)
        assertEquals(2, summary.count)
        assertEquals(10.5, summary.total)
        assertEquals("3.00", summary.items[0].amount)
        assertEquals(7.5, summary.items[1].amountValue)
        assertEquals("2026-01-02", summary.items[0].date)
        assertEquals("B1", summary.items[0].barcode)
        assertTrue(summary.items[0].name.isNotEmpty())
        assertTrue(summary.items[1].name.isNotEmpty())
        // 两本金额都记在各条上：3.00 + 7.50
        assertEquals(3.0, summary.items[0].amountValue)
    }

    @Test
    fun searchFixture() {
        val page = LibraryCatalog.parseSearch(SEARCH_JSON, 1).data
        assertNotNull(page)
        assertEquals(14507, page.total)
        assertEquals(2, page.books.size)
        val book = page.books[0]
        assertEquals("9787040396638", book.recordId)
        assertEquals(4, book.title.length)
        assertTrue(book.author.isNotEmpty())
        assertEquals("2014", book.publishYear)
        assertEquals("9787040396638", book.isbn)
        assertEquals("O13/T1", book.callNo)
        assertEquals(5, book.physicalCount)
        assertEquals(1, book.eCount)
        assertEquals(4, book.docType.length)
        assertEquals("a \"b\" c", book.summary)
        assertEquals("t2", page.books[1].title)
        assertEquals(3, page.books[1].physicalCount)
        assertEquals(0, page.books[1].eCount)
    }

    @Test
    fun stockAndAlertsOnRealShapes() {
        val counts = LibraryCatalog.parseStockCounts(
            "{\"success\":true,\"data\":{\"r1\":{\"onShelfCount\":0,\"physicalCount\":3,\"eCount\":0}," +
                "\"r2\":{\"onShelfCount\":2,\"physicalCount\":2,\"eCount\":1}}}"
        )
        assertEquals(0, counts["r1"])
        assertEquals(2, counts["r2"])

        val loans = LibraryRecords.parseLoans(LOAN_JSON, 1, false).data?.loans ?: emptyList()
        // 以 2025-12-20 为今天：第一本 2026-01-05 还剩 16 天，第二本 2026-02-01 更远
        val alerts = LibraryCatalog.buildAlerts(loans, "2025-12-20", 0.0)
        assertEquals(1, alerts.size)
        assertEquals(0, alerts[0].level)

        // 以 2026-01-20 为今天：两本都超期
        val late = LibraryCatalog.buildAlerts(loans, "2026-01-20", 0.0)
        assertEquals(2, late[0].level)
        assertTrue(late[0].detail.isNotEmpty())
    }
}
