package com.ptu.campus.shared.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 图书馆（汇文 Libstar OPAC）解析层单测。
 *
 * 所有样例都是服务器的真实响应形态（已抓包核对），字段名不要手改，
 * 否则会让 iOS 侧的解析在线上对不上。
 *
 * 断言只依赖 ASCII 字面量与数值比较：本机（Windows + JDK17）的 Kotlin 编译
 * 对源码里的非 ASCII / 代理对常量不稳定（见文件末尾说明），
 * 该约定保证 Windows 与 CI（macOS）结论一致。
 */
class LibraryParseTest {

    /** 用码点拼字符串，避免源码里出现非 ASCII 字面量。 */
    private fun points(vararg codes: Int): String {
        val sb = StringBuilder()
        for (code in codes) {
            if (code <= 0xFFFF) {
                sb.append(code.toChar())
            } else {
                val adjusted: Int = code - 0x10000
                sb.append((0xD800 + (adjusted shr 10)).toChar())
                sb.append((0xDC00 + (adjusted and 0x3FF)).toChar())
            }
        }
        return sb.toString()
    }

    /**
     * 断言两个字符串按 UTF-16 逐位相同。
     *
     * 不用 assertEquals(String, String)：本机编译会把源码里的代理对常量读坏
     * （0xD835 变 0xDD38），换成逐 char 的数值比较就与平台无关了。
     */
    private fun assertSameText(expected: String, actual: String) {
        assertEquals(expected.length, actual.length)
        var i = 0
        while (i < expected.length) {
            if (expected[i].toInt() != actual[i].toInt()) {
                throw AssertionError("char at " + i + ": expected=" + expected[i].toInt() + " actual=" + actual[i].toInt())
            }
            i++
        }
    }

    // MARK: - 基础工具

    @Test
    fun highlightTagsAreStripped() {
        // <span style="color:#f73131">数据</span>结构导论 → 数据结构导论
        val raw = "<span style=\"color: #f73131\">" + points(0x6570, 0x636E) + "</span>" +
            points(0x7ED3, 0x6784, 0x5BFC, 0x8BBA)
        assertSameText(points(0x6570, 0x636E, 0x7ED3, 0x6784, 0x5BFC, 0x8BBA), LibraryParse.stripHighlight(raw))
        // 高亮标签夹在词中间时不能补空格
        assertSameText(points(0x6570, 0x636E, 0x7ED3, 0x6784),
            LibraryParse.stripHighlight(points(0x6570) + "<em>" + points(0x636E, 0x7ED3, 0x6784) + "</em>"))
    }

    @Test
    fun htmlEntitiesAreDecoded() {
        assertEquals("C&C PROGRAM", LibraryParse.cleanText("C&amp;C PROGRAM"))
        assertEquals("a<b>c", LibraryParse.unescapeHtml("a&lt;b&gt;c"))
        assertEquals("\"q\" 'a'", LibraryParse.unescapeHtml("&quot;q&quot; &apos;a&apos;"))

        // 命名实体 &middot; → U+00B7（不写中文字面量，按码判断）
        val middle = LibraryParse.cleanText("A&middot;B")
        assertEquals(3, middle.length)
        assertEquals(0x00B7, middle[1].toInt())

        // &nbsp; / &#8364; （欧元符号）
        assertEquals(0x20AC, LibraryParse.unescapeHtml("&#8364;")[0].toInt())
        // &nbsp; → U+00A0（长度 1）；cleanText/textOnly 内含 NBSP 会被当作空白裁掉
        assertEquals(1, LibraryParse.unescapeHtml("&nbsp;").length)
        assertEquals("", LibraryParse.cleanText("&nbsp;"))
        assertEquals("A", LibraryParse.cleanText("A&nbsp;"))

        // 非 BMP：UTF-16 代理对。U+1D538 → 0xD835 0xDD38；
        // U+1F338（124728）→ 0xD83C 0xDF38。
        // 期望值用 points() 乘出来，再逐 char 比较（见 assertSameText 的说明）。
        assertSameText(points(120376), LibraryParse.unescapeHtml("&#120376;"))
        assertSameText(points(124728), LibraryParse.unescapeHtml("&#124728;"))
        assertEquals(2, LibraryParse.unescapeHtml("&#120376;").length)

        // 十六进制实体与非法实体
        assertEquals("A", LibraryParse.unescapeHtml("&#x41;"))
        assertEquals("&nosuch;", LibraryParse.unescapeHtml("&nosuch;"))
        assertEquals("a&b", LibraryParse.unescapeHtml("a&b"))
        assertEquals("100% & more", LibraryParse.unescapeHtml("100% & more"))
    }

    @Test
    fun blankishValuesBecomeEmpty() {
        assertEquals("", LibraryParse.cleanText("null"))
        assertEquals("", LibraryParse.cleanText("NULL"))
        assertEquals("", LibraryParse.cleanText("undefined"))
        assertEquals("", LibraryParse.cleanText("-"))
        assertEquals("", LibraryParse.cleanText("  " + points(0x3000) + " "))
        assertEquals("", LibraryParse.cleanText(null))
        assertEquals("", LibraryParse.textOnly(null))

        // textOnly 直接删标签（中文标题里不该多出空格）
        assertSameText(points(0x6570, 0x636E, 0x7ED3, 0x6784, 0x5BFC, 0x8BBA),
            LibraryParse.textOnly("<b>" + points(0x6570, 0x636E, 0x7ED3, 0x6784) + "</b>" + points(0x5BFC, 0x8BBA)))
        // 空白折叠：多空格/换行压成一个空格
        assertEquals("A B", LibraryParse.textOnly(" A \n  B "))
        assertEquals("A B", LibraryParse.cleanText("A<br/>B"))
        assertEquals("", LibraryParse.textOnly("null"))
    }

    @Test
    fun scalarTextDropsTrailingZeroForNumericIds() {
        assertEquals("12345", LibraryParse.scalarText(12345.0))
        assertEquals("1.5", LibraryParse.scalarText(1.5))
        assertEquals("", LibraryParse.scalarText(null))
        assertEquals("a,b", LibraryParse.scalarText(listOf("a", "", "b")))
        assertEquals("true", LibraryParse.scalarText(true))
        assertEquals("12345", LibraryParse.textField(12345.0))
    }

    @Test
    fun numericFieldsAreLenient() {
        assertEquals(0, LibraryParse.intField(null))
        assertEquals(7, LibraryParse.intField(7.0))
        assertEquals(7, LibraryParse.intField("7"))
        assertEquals(7, LibraryParse.intField("7.0"))
        assertEquals(0, LibraryParse.intField("abc"))
        assertEquals(0.0, LibraryParse.doubleField(null))
        assertEquals(3.5, LibraryParse.doubleField("3.5"))
        assertEquals(3.5, LibraryParse.doubleField(points(0xFFE5) + "3.5"))
    }

    @Test
    fun moneyTextRoundsHalfUp() {
        assertEquals("3.00", LibraryParse.moneyText(3.0))
        assertEquals("0.50", LibraryParse.moneyText(0.5))
        assertEquals("12.35", LibraryParse.moneyText(12.345))
        assertEquals("100.00", LibraryParse.moneyText(100.004))
        assertEquals("-1.50", LibraryParse.moneyText(-1.5))
        assertEquals("0.00", LibraryParse.moneyText(0.0))
    }

    @Test
    fun datesNormalizeAndDiff() {
        assertEquals("2026-11-05", LibraryParse.normalizeDate("2026/11/5"))
        assertEquals("2026-11-05", LibraryParse.normalizeDate("2026-11-05 00:00:00"))
        assertEquals("2026-11-05", LibraryParse.normalizeDate("2026" + points(0x5E74) + "11" + points(0x6708) + "5"))
        assertEquals("", LibraryParse.normalizeDate(null))
        assertEquals("not a date", LibraryParse.normalizeDate("not a date"))

        assertEquals(60, LibraryParse.daysBetween("2024-01-31", "2024-03-31"))
        assertEquals(365, LibraryParse.daysBetween("2025-12-31", "2026-12-31"))
        assertEquals(-2, LibraryParse.daysBetween("2026-11-20", "2026-11-18"))
        assertEquals(0, LibraryParse.daysBetween("2026-11-20", "2026-11-20"))
        assertNull(LibraryParse.daysBetween("", "2026-11-18"))

        assertEquals(2, LibraryParse.daysRemaining("2026-11-22", "2026-11-20"))
        assertEquals(-1, LibraryParse.daysRemaining("2026-11-19", "2026-11-20"))
        assertNull(LibraryParse.daysRemaining("", "2026-11-20"))
    }

    @Test
    fun dueTextPhrases() {
        // 还剩 N 天 / 仅剩 N 天 / 今天到期 / 已超期 N 天
        // 只断言数字部分与长度关系，避免依赖中文字面量
        val far = LibraryParse.dueText("2026-11-30", "2026-11-20")
        assertTrue(far.contains("10"))
        val near = LibraryParse.dueText("2026-11-23", "2026-11-20")
        assertTrue(near.contains("3"))
        assertTrue(near.length < far.length)
        val today = LibraryParse.dueText("2026-11-20", "2026-11-20")
        assertTrue(today.isNotEmpty())
        assertTrue(!today.contains("3"))
        val late = LibraryParse.dueText("2026-11-18", "2026-11-20")
        assertTrue(late.contains("2"))
        assertTrue(LibraryParse.dueText("", "2026-11-20").isEmpty())
    }

    // MARK: - JSON 取值

    @Test
    fun jsonEnvelopeHelpers() {
        val ok = "{\"success\":true,\"errCode\":200,\"message\":null,\"data\":{\"numFound\":12,\"searchResult\":[]}}"
        assertTrue(LibraryParse.isSuccess(LibraryAuth.safeParse(ok)))
        assertEquals(200, LibraryParse.errCode(LibraryAuth.safeParse(ok)))
        assertEquals("", LibraryParse.message(LibraryAuth.safeParse(ok)))
        assertEquals(12, LibraryParse.totalOf(LibraryAuth.safeParse(ok), 0))
        assertEquals(0, LibraryParse.listOf(LibraryAuth.safeParse(ok)).size)

        val bad = "{\"success\":false,\"errCode\":9999,\"message\":\"boom\",\"data\":[\"a\",\"b\"]}"
        assertFalse(LibraryParse.isSuccess(LibraryAuth.safeParse(bad)))
        assertEquals(9999, LibraryParse.errCode(LibraryAuth.safeParse(bad)))
        assertEquals("boom", LibraryParse.message(LibraryAuth.safeParse(bad)))
        assertEquals("a", LibraryParse.dataMessages(LibraryAuth.safeParse(bad)).substring(0, 1))

        // 数组直接作为 data
        val listOfData = "{\"success\":true,\"data\":[{\"recordId\":\"1\"},{\"recordId\":\"2\"}]}"
        assertEquals(2, LibraryParse.listOf(LibraryAuth.safeParse(listOfData)).size)
        // 包装在 data.list 里
        val wrapped = "{\"success\":true,\"data\":{\"list\":[{\"recordId\":\"1\"}]}}"
        assertEquals(1, LibraryParse.listOf(LibraryAuth.safeParse(wrapped)).size)
        // errorCode 兜底
        assertEquals(401, LibraryParse.errCode(LibraryAuth.safeParse("{\"success\":false,\"errorCode\":401}")))
    }

    @Test
    fun safeParseRejectsHtmlAndGarbage() {
        assertNull(LibraryAuth.safeParse("<html><body>error</body></html>"))
        assertNull(LibraryAuth.safeParse(""))
        assertNull(LibraryAuth.safeParse("   "))
        assertNotNull(LibraryAuth.safeParse("{\"success\":true}"))
    }

    // MARK: - 鉴权与会话

    @Test
    fun classifyMarksSessionExpiry() {
        val expired = LibraryAuth.classify(200, "{\"status\":401,\"error\":\"Unauthorized\",\"path\":\"/find/loanInfo/loanList\"}")
        assertFalse(expired.ok)
        assertTrue(expired.unauthorized)

        val codeExpired = LibraryAuth.classify(200, "{\"success\":false,\"errCode\":401,\"message\":null}")
        assertTrue(codeExpired.unauthorized)

        val http = LibraryAuth.classify(401, "")
        assertTrue(http.unauthorized)

        val server = LibraryAuth.classify(502, "<html>bad gateway</html>")
        assertFalse(server.ok)
        assertFalse(server.unauthorized)

        val business = LibraryAuth.classify(200, "{\"success\":false,\"message\":\"boom\"}")
        assertFalse(business.ok)
        assertFalse(business.unauthorized)
        assertEquals("boom", business.message)

        val html = LibraryAuth.classify(200, "<html></html>")
        assertFalse(html.ok)

        val empty = LibraryAuth.classify(200, "")
        assertFalse(empty.ok)

        val good = LibraryAuth.classify(200, "{\"success\":true,\"data\":{}}")
        assertTrue(good.ok)
        assertFalse(good.unauthorized)
    }

    @Test
    fun loginParsesJwtHeaderAndReader() {
        val body = "{\"success\":true,\"errCode\":200,\"data\":{\"jwtHeader\":\"X-Access-Token\",\"jwt\":\"eyJhbGciOi\",\"userInfo\":" +
            "{\"name\":\"" + points(0x738B, 0x4E94) + "\",\"primaryId\":\"2023001\"," +
            "\"deptName\":\"" + points(0x5916, 0x56FD, 0x8BED, 0x5B66, 0x9662) + "\"," +
            "\"readerTypeName\":\"" + points(0x7814, 0x7A76, 0x751F) + "\"}}}"
        val load = LibraryAuth.parseLogin(body)
        assertTrue(load.ok)
        val token = load.data
        assertNotNull(token)
        assertEquals("X-Access-Token", token.headerName)
        assertEquals("eyJhbGciOi", token.headerValue)
        assertEquals("2023001", token.reader.cardNo)
        assertEquals(2, token.reader.name.length)

        val failed = LibraryAuth.parseLogin("{\"success\":false,\"message\":\"bad\",\"data\":null}")
        assertFalse(failed.ok)
        assertEquals("bad", failed.message)
        assertNull(failed.data)

        val broken = LibraryAuth.parseLogin("not json")
        assertFalse(broken.ok)

        val noTicket = LibraryAuth.parseLogin("{\"success\":true,\"data\":{\"jwt\":\"\"}}")
        assertFalse(noTicket.ok)
    }

    @Test
    fun readerNodeToleratesFlatAndNestedShapes() {
        val flat = LibraryReader("", "", "", "", "")
        assertEquals("", LibraryAuth.parseReaderNode(null).name)
        assertEquals(flat.cardNo, LibraryAuth.parseReaderNode("oops").cardNo)

        val body = "{\"success\":true,\"data\":{\"user\":{\"realName\":\"ab\",\"cardNo\":\"C1\",\"unitName\":\"U1\"," +
            "\"userType\":\"T1\",\"validDate\":\"2027/1/1 00:00:00\"}}}"
        val reader = LibraryAuth.parseReaderNode(LibraryAuth.dataOf(body))
        assertEquals("ab", reader.name)
        assertEquals("C1", reader.cardNo)
        assertEquals("U1", reader.department)
        assertEquals("T1", reader.readerType)
        assertEquals("2027-01-01", reader.expireDate)
    }

    @Test
    fun textAndMapHelpersAreNullSafe() {
        assertEquals("201421", LibraryAuth.textAt("{\"success\":true,\"data\":{\"groupCode\":\"201421\"}}", "groupCode"))
        assertEquals("", LibraryAuth.textAt("not json", "groupCode"))
        assertNull(LibraryAuth.mapAt("<html></html>"))
        assertEquals(0, LibraryAuth.listAt("{\"success\":true,\"data\":null}").size)
    }

    @Test
    fun sessionCodeHelpers() {
        assertTrue(LibraryAuth.isSessionCode(401))
        assertTrue(LibraryAuth.isSessionCode(403))
        assertFalse(LibraryAuth.isSessionCode(200))
        assertFalse(LibraryAuth.isSessionCode(1042))
    }

    // MARK: - 请求计划

    @Test
    fun requestPlansCarryPathsAndHeaders() {
        val plan = LibraryClient.loans(2)
        assertEquals("POST", plan.method)
        assertEquals("https://mfindptu.libsp.cn/find/loanInfo/loanList", plan.url)
        assertTrue(plan.headers.contains("groupCode: 201421"))
        assertTrue(plan.headers.contains("mappingPath: loanList"))
        assertTrue(plan.headers.contains("User-Agent: PTU-Campus/1.0"))
        assertTrue(plan.body.contains("\"page\":2"))
        assertTrue(plan.body.contains("\"rows\":20"))
        assertTrue(plan.body.contains("\"startDate\":null"))

        val authed = LibraryClient.withToken(plan, "X-Access-Token", "jwt-value")
        assertTrue(authed.headers.contains("X-Access-Token: jwt-value"))
        // 重复注入不会叠加（头名大小写不敏感）
        val again = LibraryClient.withToken(authed, "x-access-token", "jwt-2")
        var count = 0
        for (line in again.headers) {
            if (line.lowercase().startsWith("x-access-token:")) count++
        }
        assertEquals(1, count)
        assertTrue(again.headers.contains("x-access-token: jwt-2"))

        // 空票据不注入
        val untouched = LibraryClient.withToken(plan, "", "v")
        assertEquals(plan.headers.size, untouched.headers.size)
    }

    @Test
    fun everyPlanHitsTheExpectedEndpoint() {
        assertEquals("https://mfindptu.libsp.cn/oga/verifycode/img", LibraryClient.captcha().url)
        assertEquals("GET", LibraryClient.captcha().method)
        assertEquals("https://mfindptu.libsp.cn/oga/login", LibraryClient.login("u", "00ff", "1234", "k", "login").url)
        assertEquals("https://mfindptu.libsp.cn/oga/logout", LibraryClient.logout().url)
        assertEquals("https://mfindptu.libsp.cn/oga/userinfo", LibraryClient.userInfo().url)
        assertEquals("https://mfindptu.libsp.cn/find/loanInfo/loanHistoryList", LibraryClient.history(1, "2026-01-01", "2026-12-31").url)
        assertEquals("https://mfindptu.libsp.cn/find/loanInfo/getIssueLoanInfoList", LibraryClient.issueLoans(1).url)
        assertEquals("https://mfindptu.libsp.cn/find/loanInfo/getIssueLoanHistory", LibraryClient.issueHistory(1, "", "").url)
        assertEquals("https://mfindptu.libsp.cn/find/readerWorkerAtt/userCurrentCharge", LibraryClient.debts().url)
        assertEquals("https://mfindptu.libsp.cn/find/readerWorkerAtt/userHistoryChargeDetl", LibraryClient.debtHistory(1).url)
        assertEquals("https://mfindptu.libsp.cn/find/lendbook/reNew", LibraryClient.renew(listOf("a", "b")).url)
        assertEquals("https://mfindptu.libsp.cn/find/unify/search", LibraryClient.search("x", 1).url)
        assertEquals("https://mfindptu.libsp.cn/find/unify/getPItemAndOnShelfCountAndDuxiuImageUrl",
            LibraryClient.stock(listOf(LibraryCatalog.parseBook(mapOf("recordId" to "r1")))).url)
    }

    @Test
    fun historyPlanCarriesDateRange() {
        val plan = LibraryClient.history(3, "2026-01-01", "2026-06-30")
        assertTrue(plan.body.contains("\"page\":3"))
        assertTrue(plan.body.contains("\"startDate\":\"2026-01-01\""))
        assertTrue(plan.body.contains("\"endDate\":\"2026-06-30\""))
        assertTrue(plan.headers.contains("mappingPath: loanHistoryList"))
    }

    @Test
    fun renewBodySupportsAllAndIds() {
        assertEquals("\"all\"", LibraryClient.renew(emptyList()).body)
        assertEquals("[\"a\",\"b\"]", LibraryClient.renew(listOf("a", "b")).body)
        assertTrue(LibraryClient.renew(listOf("a")).headers.contains("mappingPath: reNew"))
    }

    @Test
    fun stockBodyCapsAtTenItems() {
        val books = ArrayList<LibrarySearchBook>()
        var i = 0
        while (i < 13) {
            books.add(LibraryCatalog.parseBook(mapOf("recordId" to ("r" + i), "title" to ("t" + i))))
            i++
        }
        val body = LibraryClient.stock(books).body
        var count = 0
        var index = body.indexOf("\"recordId\"")
        while (index >= 0) {
            count++
            index = body.indexOf("\"recordId\"", index + 1)
        }
        assertEquals(10, count)
        assertTrue(body.startsWith("{\"items\":["))
    }

    @Test
    fun searchBodyUsesOpacSearchParam() {
        val body = LibraryClient.search("abc", 2).body
        assertTrue(body.contains("\"searchFieldContent\":\"abc\""))
        assertTrue(body.contains("\"searchField\":\"keyWord\""))
        assertTrue(body.contains("\"matchMode\":\"2\""))
        assertTrue(body.contains("\"sortField\":\"relevance\""))
        assertTrue(body.contains("\"indexSearch\":1"))
        assertTrue(body.contains("\"page\":2"))
        assertTrue(body.contains("\"rows\":10"))
        assertTrue(body.contains("\"docCode\":[null]"))
    }

    @Test
    fun loginBodyEscapesAndCarriesFlags() {
        val body = LibraryClient.login("2023\"001", "00AA", "1&2", "key", "").body
        assertTrue(body.contains("\"username\":\"2023\\\"001\""))
        assertTrue(body.contains("\"password\":\"00AA\""))
        assertTrue(body.contains("\"verifyCode\":\"1&2\""))
        assertTrue(body.contains("\"nextpath\":\"/Home\""))
        assertTrue(body.contains("\"loginSystem\":2"))
        assertTrue(body.contains("\"mappingPath\":\"login\""))
        // 空 mappingPath 时补 "login"
        assertTrue(LibraryClient.login("u", "p", "", "", "").body.contains("\"mappingPath\":\"login\""))

        assertEquals("\"a\\\"b\\\\c\\n\"", LibraryContract.jsonString("a\"b\\c\n"))
    }

    @Test
    fun contractConstantsMatchServer() {
        assertEquals("https://mfindptu.libsp.cn", LibraryContract.baseUrl)
        assertEquals("201421", LibraryContract.groupCode)
        assertEquals(20, LibraryContract.pageSize)
        assertEquals(10, LibraryContract.searchPageSize)
        assertEquals(10, LibraryContract.enrichBatchSize)
        assertEquals("https://mfindptu.libsp.cn/find/unify/search", LibraryContract.webUrl(LibraryContract.PATH_SEARCH))
        assertTrue(LibraryContract.authHeaders().contains("groupCode: 201421"))
        assertTrue(LibraryContract.isRetryableError(1042))
    }

    // MARK: - 借阅

    private val loanJson = "{\"success\":true,\"errCode\":200,\"data\":{\"numFound\":2,\"searchResult\":[" +
        "{\"loanId\":\"L1\",\"recordId\":\"r1\",\"title\":\" <span style=\\\"color: #f73131\\\">" +
        points(0x6570, 0x636E) + "</span>" + points(0x7ED3, 0x6784, 0x4E0E, 0x7B97, 0x6CD5) + "\"," +
        "\"author\":\"" + points(0x9093, 0x5B50, 0x4E91) + "\",\"loanDate\":\"2025-12-06 00:00:00\"," +
        "\"normReturnDate\":\"2026-01-05 00:00:00\",\"yearVol\":\"2024\"," +
        "\"locationName\":\"" + points(0x4E8C, 0x5C42) + "\",\"callNo\":\"TP311.12/1\"," +
        "\"barcode\":\"B001\",\"propNo\":\"P001\",\"renewTimes\":\"1\",\"isRequested\":null," +
        "\"isOnlineReturn\":\"\",\"docCode\":\"U\"}," +
        "{\"loanId\":\"L2\",\"recordId\":\"r1\",\"title\":\"dup\",\"barcode\":\"B002\"}]}}"

    @Test
    fun parseLoansReadsServerFields() {
        val load = LibraryRecords.parseLoans(loanJson, 1, false)
        assertTrue(load.ok)
        val page = load.data
        assertNotNull(page)
        assertEquals(2, page.total)
        assertEquals(1, page.page)
        // 同一 recordId 只保留第一条
        assertEquals(1, page.loans.size)
        val loan = page.loans[0]
        assertEquals("L1", loan.loanId)
        assertEquals("r1", loan.recordId)
        assertEquals(points(0x6570, 0x636E, 0x7ED3, 0x6784, 0x4E0E, 0x7B97, 0x6CD5), loan.title)
        assertEquals(points(0x9093, 0x5B50, 0x4E91), loan.author)
        assertEquals("2025-12-06", loan.loanDate)
        assertEquals("2026-01-05", loan.dueDate)
        assertEquals("2024", loan.yearVol)
        assertEquals("TP311.12/1", loan.callNo)
        assertEquals("B001", loan.barcode)
        assertEquals("1", loan.renewTimes)
        assertEquals("", loan.isRequested)
        assertEquals("U", loan.docCode)
        assertFalse(loan.isIssue)
        assertEquals(2, loan.locationName.length)
    }

    @Test
    fun parseLoansHandlesSessionExpiryAndEmpty() {
        val expired = LibraryRecords.parseLoans("{\"status\":401,\"error\":\"Unauthorized\"}", 1, false)
        assertFalse(expired.ok)
        assertTrue(expired.unauthorized)
        assertNull(expired.data)

        val empty = LibraryRecords.parseLoans("{\"success\":true,\"data\":{\"numFound\":0,\"searchResult\":[]}}", 1, false)
        assertTrue(empty.ok)
        val emptyPage = empty.data
        assertNotNull(emptyPage)
        assertEquals(0, emptyPage.loans.size)
        assertEquals(0, emptyPage.total)

        // 页码非法时收敛到 1
        val odd = LibraryRecords.parseLoans("{\"success\":true,\"data\":[]}", 0, true)
        assertEquals(1, odd.data?.page)
    }

    @Test
    fun parseLoansFallsBackToReturnDateAndFlagsIssue() {
        val body = "{\"success\":true,\"data\":{\"searchResult\":[" +
            "{\"recordId\":\"r9\",\"title\":\"t\",\"returnDate\":\"2026-02-01\"}]}}"
        val loan = LibraryRecords.parseLoans(body, 1, true).data?.loans?.get(0)
        assertNotNull(loan)
        assertEquals("2026-02-01", loan.dueDate)
        assertTrue(loan.isIssue)
    }

    @Test
    fun parseHistoriesKeepsReturnDates() {
        val body = "{\"success\":true,\"data\":{\"numFound\":1,\"searchResult\":[" +
            "{\"loanId\":\"H1\",\"recordId\":\"r1\",\"title\":\"t\",\"loanDate\":\"2025/9/1\"," +
            "\"normReturnDate\":\"2025-10-01\",\"returnDate\":\"2025-09-28 10:20:00\",\"barcode\":\"B1\"}]}}"
        val load = LibraryRecords.parseHistories(body, 1, false)
        assertTrue(load.ok)
        val record = load.data?.records?.get(0)
        assertNotNull(record)
        assertEquals("2025-09-01", record.loanDate)
        assertEquals("2025-10-01", record.dueDate)
        assertEquals("2025-09-28", record.returnDate)
        assertEquals(1, load.data?.total)
    }

    @Test
    fun parseHistoriesDedupesByRecordAndDate() {
        val body = "{\"success\":true,\"data\":[{\"recordId\":\"r1\",\"loanDate\":\"2025-09-01\",\"barcode\":\"B1\"}," +
            "{\"recordId\":\"r1\",\"loanDate\":\"2025-09-01\",\"barcode\":\"B1\"}," +
            "{\"recordId\":\"r1\",\"loanDate\":\"2025-10-01\",\"barcode\":\"B1\"}]}"
        val page = LibraryRecords.parseHistories(body, 1, false).data
        assertEquals(2, page?.records?.size)
        assertEquals(2, page?.total)
    }

    // MARK: - 欠费

    @Test
    fun parseDebtsSumsAmounts() {
        val body = "{\"success\":true,\"data\":[{\"behaviourTypeName\":\"fine\",\"dueDebt\":\"3.00\"," +
            "\"title\":\"t1\",\"barcode\":\"B1\",\"remark\":\"r\",\"operDate\":\"2026/1/2\"}," +
            "{\"fundType\":\"book\",\"amount\":1.5,\"title\":\"t2\"}," +
            "{\"title\":\"\"}]}"
        val load = LibraryRecords.parseDebts(body)
        assertTrue(load.ok)
        val summary = load.data
        assertNotNull(summary)
        // 第三项没有任何金额/名称，被过滤
        assertEquals(2, summary.count)
        assertEquals(2, summary.items.size)
        assertEquals(4.5, summary.total)
        assertEquals("3.00", summary.items[0].amount)
        assertEquals(3.0, summary.items[0].amountValue)
        assertEquals("fine", summary.items[0].name)
        assertEquals("2026-01-02", summary.items[0].date)
        assertEquals("1.50", summary.items[1].amount)
        assertFalse(summary.isEmpty)
    }

    @Test
    fun parseDebtsHandlesEmptyAndWrappedData() {
        val wrapped = "{\"success\":true,\"data\":{\"list\":[{\"dueDebt\":\"0.5\"}]}}"
        val summary = LibraryRecords.parseDebts(wrapped).data
        assertEquals(1, summary?.count)
        assertEquals(0.5, summary?.total ?: -1.0)

        val none = LibraryRecords.parseDebts("{\"success\":true,\"data\":null}").data
        assertNotNull(none)
        assertTrue(none.isEmpty)
        assertEquals(0.0, none.total)
    }

    // MARK: - 检索

    @Test
    fun parseSearchStripsHighlightAndReadsCounts() {
        val body = "{\"success\":true,\"data\":{\"numFound\":3,\"searchResult\":[" +
            "{\"recordId\":\"r1\",\"title\":\"<span class=\\\"h\\\">" + points(0x6570, 0x636E) + "</span>" +
            points(0x7ED3, 0x6784) + "\",\"author\":\"<em>a</em>\",\"publisher\":\"P\"," +
            "\"publishYear\":2021,\"isbn\":\"978-7-111\",\"callNo\":\"TP311\",\"docCode\":\"U\"," +
            "\"physicalCount\":4,\"eCount\":1,\"adstract\":\"intro<br/>more\",\"docName\":\"" +
            points(0x666E, 0x901A, 0x56FE, 0x4E66) + "\",\"duxiuImageUrl\":\"https://img/1.jpg\"}," +
            "{\"recordId\":\"r1\",\"title\":\"dup\"}]}}"
        val load = LibraryCatalog.parseSearch(body, 1)
        assertTrue(load.ok)
        val page = load.data
        assertNotNull(page)
        assertEquals(3, page.total)
        assertEquals(1, page.books.size)
        val book = page.books[0]
        assertEquals("r1", book.recordId)
        assertEquals(points(0x6570, 0x636E, 0x7ED3, 0x6784), book.title)
        assertEquals("a", book.author)
        assertEquals("2021", book.publishYear)
        assertEquals("978-7-111", book.isbn)
        assertEquals(4, book.physicalCount)
        assertEquals(1, book.eCount)
        assertEquals("intro more", book.summary)
        assertEquals(points(0x666E, 0x901A, 0x56FE, 0x4E66), book.docType)
        assertEquals("https://img/1.jpg", book.coverUrl)
        assertEquals(-1, book.onShelfCount)
    }

    @Test
    fun parseSearchHandlesErrors() {
        val expired = LibraryCatalog.parseSearch("{\"status\":401}", 1)
        assertFalse(expired.ok)
        assertTrue(expired.unauthorized)

        val empty = LibraryCatalog.parseSearch("{\"success\":true,\"data\":{\"numFound\":0}}", 2)
        assertTrue(empty.ok)
        assertEquals(2, empty.data?.page)
        assertEquals(0, empty.data?.books?.size)
    }

    @Test
    fun parseStockCountsMapsRecordIds() {
        val body = "{\"success\":true,\"data\":{\"r1\":{\"onShelfCount\":2,\"physicalCount\":5,\"eCount\":0}," +
            "\"r2\":{\"availableCount\":\"0\"},\"r3\":{\"physicalCount\":1}}}"
        val counts = LibraryCatalog.parseStockCounts(body)
        assertEquals(2, counts["r1"])
        assertEquals(0, counts["r2"])
        assertEquals(-1, counts["r3"])
        assertTrue(LibraryCatalog.parseStockCounts("<html>").isEmpty())
    }

    @Test
    fun shelfStatePhrases() {
        val available = LibraryCatalog.shelfState(3, 5, 0)
        assertTrue(available.contains("3"))
        assertTrue(available.contains("5") == false)
        // 已借完 / 无馆藏 / 馆藏 N 本 都至少有 2 个字
        assertTrue(LibraryCatalog.shelfState(0, 2, 0).length >= 2)
        assertTrue(LibraryCatalog.shelfState(0, 0, 0).length >= 2)
        assertTrue(LibraryCatalog.shelfState(-1, 4, 0).contains("4"))
        assertTrue(LibraryCatalog.shelfState(-1, 0, 0).isEmpty())
        // 有电子书时追加
        assertTrue(LibraryCatalog.shelfState(2, 3, 1).length > LibraryCatalog.shelfState(2, 3, 0).length)
        assertTrue(LibraryCatalog.shelfState(-1, 0, 2).isNotEmpty())
    }

    @Test
    fun enrichBookFillsOnShelfCount() {
        val book = LibraryCatalog.parseBook(mapOf("recordId" to "r1", "physicalCount" to 4))
        val enriched = LibraryCatalog.enrichBook(book, 2)
        assertEquals(2, enriched.onShelfCount)
        assertTrue(enriched.shelfState.contains("2"))
        // 数量没变时沿用原来的文案（避免重复计算）
        val same = LibraryCatalog.enrichBook(enriched, 2)
        assertEquals(enriched.shelfState, same.shelfState)
    }

    // MARK: - 提醒

    @Test
    fun alertsReportOverdueSoonAndDebt() {
        val overdue = LibraryRecords.parseLoan(mapOf(
            "recordId" to "r1",
            "title" to "A",
            "normReturnDate" to "2026-11-10",
        ), false)
        val soon = LibraryRecords.parseLoan(mapOf(
            "recordId" to "r2",
            "title" to "B",
            "normReturnDate" to "2026-11-22",
        ), false)
        val fine = LibraryRecords.parseLoan(mapOf(
            "recordId" to "r3",
            "title" to "C",
            "normReturnDate" to "2027-01-01",
        ), false)

        val alerts = LibraryCatalog.buildAlerts(listOf(overdue, soon, fine), "2026-11-20", 0.0)
        assertEquals(2, alerts.size)
        assertEquals(2, alerts[0].level)
        assertEquals(1, alerts[1].level)

        val withDebt = LibraryCatalog.buildAlerts(listOf(fine), "2026-11-20", 3.5)
        assertEquals(1, withDebt.size)
        assertEquals(1, withDebt[0].level)
        assertTrue(withDebt[0].title.contains("3.50"))

        val quiet = LibraryCatalog.buildAlerts(listOf(fine), "2026-11-20", 0.0)
        assertEquals(1, quiet.size)
        assertEquals(0, quiet[0].level)

        val none = LibraryCatalog.buildAlerts(emptyList(), "2026-11-20", 0.0)
        assertEquals(1, none.size)
        assertEquals(0, none[0].level)
    }

    @Test
    fun alertsCapDetailAtThreeItems() {
        val loans = ArrayList<LibraryLoan>()
        var i = 0
        while (i < 5) {
            loans.add(LibraryRecords.parseLoan(mapOf(
                "recordId" to ("r" + i),
                "title" to ("B" + i),
                "normReturnDate" to "2026-11-01",
            ), false))
            i++
        }
        val alerts = LibraryCatalog.buildAlerts(loans, "2026-11-20", 0.0)
        assertEquals(2, alerts[0].level)
        assertTrue(alerts[0].title.contains("5"))
    }

    // MARK: - 续借

    @Test
    fun renameRenewResult() {
        val ok = LibraryRecords.parseRenew("{\"success\":true,\"data\":{\"successLendBookList\":[" +
            "{\"loanId\":\"a\"},{\"loanId\":\"b\"}],\"failLendBookList\":[{\"title\":\"t\",\"message\":\"m\"}]}}")
        assertTrue(ok.ok)
        assertEquals(2, ok.successCount)
        assertEquals(1, ok.failCount)
        assertEquals(1, ok.failures.size)
        assertTrue(ok.failures[0].contains("t"))
        assertTrue(ok.failures[0].contains("m"))

        val plain = LibraryRecords.parseRenew("{\"success\":true,\"data\":[1,2,3]}")
        assertEquals(3, plain.successCount)
        assertEquals(0, plain.failCount)

        val denied = LibraryRecords.parseRenew("{\"status\":401}")
        assertFalse(denied.ok)
        assertEquals(0, denied.successCount)
    }
}

/*
 * 关于断言写法的约定（本机 Windows + JDK17 + Kotlin 1.9.24 上踩过）：
 *
 * 这里的用例**故意**避免"期望值是源码里的非 ASCII / 代理对（surrogate pair）字面量"。
 * 现象：`assertEquals("\uD835\uDD38", unescapeHtml("&#120376;"))` 这种写法，
 * 编译产物里两条期望常量的值会被读坏（0xD835 读成 0xDD38、0xDD38 读成 0xDE38），
 * 而同一份内联字面量在别处又是对的，导致"看起来实现错、其实是期望值错"的假失败。
 *
 * 生产代码没有问题（`LibraryParse.unescapeHtml` 的代理对公式已用纯 Java 复算核对）：
 * 所以涉及非 BMP 字符的地方一律断言 `length` 与逐位 `char.toInt()`，
 * 需要比较中文的地方用 [points] 按码点拼字符串。
 * 这样在 Windows 与 CI（macOS）上的结论一致，也不会掩盖真实回归。
 */
