//
//  LibraryShared.swift
//  PTUCampus
//
//  shared Kotlin（com.ptu.campus.shared.library）在 Swift 侧的桥。
//
//  为什么要有这一层：
//   1. Kotlin 的隐式参数名在 Swift 里会丢（`proto.queryEncode(value:)`），
//      这里统一用 `KotlinXxx.shared.方法名(参数名: 值)` 的显式写法，编译期就能发现拼写错误；
//   2. Kotlin `Int` 在 Swift 里是 `Int32`，`List<T>` 是 Swift 数组，`object` 要 `.shared`；
//      把这类转换集中在一个文件，UI/网络层就只面对 Swift 类型；
//   3. HTML/JSON 解析全部放在 Kotlin 并配了单测（`:shared:testDebugUnitTest`），
//      Swift 只负责网络、Keychain、加密与界面。
//
//  依赖：shared 模块 commonMain 里的
//    LibraryModels.kt / LibraryParse.kt / LibraryContract.kt / LibraryClient.kt
//    LibraryAuth.kt / LibraryRecords.kt / LibraryCatalog.kt
//

import Foundation
import Shared

// MARK: - Kotlin object 入口

enum LibraryShared {

    /// `object LibraryClient`：把路径/请求体组装成请求计划。
    static let client: LibraryClient = LibraryClient.shared
    /// `object LibraryContract`：站点、分馆代码、UA、请求体模板。
    static let contract: LibraryContract = LibraryContract.shared
    /// `object LibraryParse`：文本/数字/日期工具。
    static let parse: LibraryParse = LibraryParse.shared
    /// `object LibraryAuth`：登录、会话判定、读者信息。
    static let auth: LibraryAuth = LibraryAuth.shared
    /// `object LibraryRecords`：借阅/历史/欠费/续借解析。
    static let records: LibraryRecords = LibraryRecords.shared
    /// `object LibraryCatalog`：检索结果、馆藏数量、提醒。
    static let catalog: LibraryCatalog = LibraryCatalog.shared

    // MARK: - 常量

    static var baseUrl: String { contract.baseUrl }
    static var groupCode: String { contract.groupCode }
    static var userAgent: String { contract.userAgent }
    static var pageSize: Int { Int(contract.pageSize) }
    static var searchPageSize: Int { Int(contract.searchPageSize) }
    static var enrichBatchSize: Int { Int(contract.enrichBatchSize) }

    /// 网页版入口（"去图书馆网站"按钮）。
    static func webUrl(_ path: String) -> String {
        if path.isEmpty { return contract.baseUrl + "/Home" }
        return contract.webUrl(path: path)
    }

    /// 契约只是常量对象，这里给 UI 一个不会为空的站点地址。
    static var siteUrl: String {
        let base: String = contract.baseUrl
        return base.isEmpty ? "https://mfindptu.libsp.cn" : base
    }
}

// MARK: - UI 用 URL 常量

/// SwiftUI 的 `Link(destination:)` 要求非可选 URL，这里集中做一次兜底。
enum LibrarySiteUrl {
    /// 站点首页（网页版）。
    static var web: URL {
        let text: String = LibraryShared.webUrl("")
        if let url: URL = URL(string: text) { return url }
        return URL(string: "https://mfindptu.libsp.cn")!
    }
}

// MARK: - 请求计划

extension LibraryShared {

    /// Kotlin `LibraryClient.RequestPlan` 的 Swift 形态。
    ///
    /// 全部字段显式声明 Kotlin 类型，避免担心 Swift 侧把 `Int`/`Int32` 弄混；
    /// 用到的记法（嵌套类 → Swift 父对象下的类型名）与 CpdailyShared 里的
    /// `CpdailyShared.proto.xxx` 一致。
    struct Plan {
        let method: String
        let url: String
        let headers: [String]
        let body: String
    }

    /// 把 Kotlin 返回的请求计划转成 Swift 结构体。
    static func plan(_ raw: LibraryClientRequestPlan) -> Plan {
        Plan(method: raw.method, url: raw.url, headers: raw.headers, body: raw.body)
    }

    /// 验证码接口（`GET /oga/verifycode/img`）。目前流程不走图形验证码，
    /// 保留给"服务器强制要验证码"的情况。
    static func captchaPlan() -> Plan {
        plan(client.captcha())
    }

    static func loansPlan(page: Int32) -> Plan {
        plan(client.loans(page: page))
    }

    static func issueLoansPlan(page: Int32) -> Plan {
        plan(client.issueLoans(page: page))
    }

    static func historyPlan(page: Int32, startDate: String, endDate: String) -> Plan {
        plan(client.history(page: page, startDate: startDate, endDate: endDate))
    }

    static func issueHistoryPlan(page: Int32, startDate: String, endDate: String) -> Plan {
        plan(client.issueHistory(page: page, startDate: startDate, endDate: endDate))
    }

    static func debtsPlan() -> Plan {
        plan(client.debts())
    }

    static func debtHistoryPlan(page: Int32) -> Plan {
        plan(client.debtHistory(page: page))
    }

    static func renewPlan(loanIds: [String]) -> Plan {
        plan(client.renew(loanIds: loanIds))
    }

    static func searchPlan(keyword: String, page: Int32) -> Plan {
        plan(client.search(keyword: keyword, page: page))
    }

    static func stockPlan(books: [LibrarySearchBook]) -> Plan {
        plan(client.stock(books: books))
    }

    static func loginPlan(username: String,
                          encryptedPasswordHex: String,
                          verifyCode: String,
                          codeKey: String,
                          mappingPath: String) -> Plan {
        plan(client.login(username: username,
                          encryptedPasswordHex: encryptedPasswordHex,
                          verifyCode: verifyCode,
                          codeKey: codeKey,
                          mappingPath: mappingPath))
    }

    static func logoutPlan() -> Plan {
        plan(client.logout())
    }

    static func userInfoPlan() -> Plan {
        plan(client.userInfo())
    }

    /// 分馆代码接口（一般用常量 201421 即可，留作调试/换馆）。
    static func groupCodePlan() -> Plan {
        plan(client.groupCode())
    }

    /// 把登录票据塞进头里（Kotlin 按头名大小写不敏感去重）。
    ///
    /// `LibraryClientRequestPlan` 是 Kotlin data class 生成的 Swift 类，Swift 不会自动
    /// 把结构体 `Plan` 转成它，所以这里显式构造一次；构造器的参数名与 Kotlin 属性同名。
    static func withToken(_ source: Plan, headerName: String, headerValue: String) -> Plan {
        let staged: LibraryClientRequestPlan = LibraryClientRequestPlan(method: source.method,
                                                                        url: source.url,
                                                                        headers: source.headers,
                                                                        body: source.body)
        let authed: LibraryClientRequestPlan = client.withToken(plan: staged,
                                                                headerName: headerName,
                                                                headerValue: headerValue)
        return plan(authed)
    }

    /// `"组名: 值"` 列表 → Swift 字典（交给 URLSession 的 setValue）。
    /// 头名里出现多个冒号时只按第一个冒号切分。
    static func headerMap(_ lines: [String]) -> [String: String] {
        var map: [String: String] = [:]
        for line in lines {
            guard let range: Range<String.Index> = line.range(of: ":") else { continue }
            let name: String = String(line[line.startIndex..<range.lowerBound])
                .trimmingCharacters(in: .whitespaces)
            let value: String = String(line[range.upperBound...])
                .trimmingCharacters(in: .whitespaces)
            if name.isEmpty { continue }
            map[name] = value
        }
        return map
    }

    /// 头部字段的取值（大小写不敏感），取不到返回空串。
    static func headerValue(_ plan: Plan, name: String) -> String {
        let wanted: String = name.lowercased()
        for line in plan.headers {
            guard let range: Range<String.Index> = line.range(of: ":") else { continue }
            let key: String = String(line[line.startIndex..<range.lowerBound])
                .trimmingCharacters(in: .whitespaces)
            if key.lowercased() != wanted { continue }
            return String(line[range.upperBound...]).trimmingCharacters(in: .whitespaces)
        }
        return ""
    }

    /// 统一错误文案。
    ///
    /// Kotlin 的 `LibraryLoad.message` 在多数失败分支里已经有中文提示，直接沿用；
    /// 解析器拿不到 HTTP 状态（只有 Swift 知道），所以这里按状态码兜底补一句。
    static func safeMessage(_ message: String, status: Int) -> String {
        let text: String = message.trimmingCharacters(in: .whitespacesAndNewlines)
        if !text.isEmpty { return text }
        if status == 401 || status == 403 { return "登录已过期，请重新登录" }
        if status <= 0 { return "网络异常，请检查网络后重试" }
        if status >= 500 { return "图书馆服务器繁忙（" + String(status) + "），请稍后重试" }
        return "请求失败（" + String(status) + "）"
    }

}

// MARK: - 解析入口

extension LibraryShared {

    /// `/oga/login` 响应 → 票据（含 jwtHeader/jwt/读者信息）。
    static func parseLogin(_ body: String) -> LibraryLoadLibraryToken {
        auth.parseLogin(body: body)
    }

    /// `/oga/userinfo` 响应里的读者节点（取不到字段时返回各字段为空串的对象）。
    static func parseReader(body: String) -> LibraryReader {
        let data: Any? = auth.dataOf(body: body)
        let reader: LibraryReader = auth.parseReaderNode(value: data)
        return reader
    }

    /// 当前借阅。
    static func parseLoans(_ body: String, page: Int32, isIssue: Bool) -> LibraryLoadLibraryLoanPage {
        records.parseLoans(body: body, page: page, isIssue: isIssue)
    }

    /// 借阅历史。
    static func parseHistories(_ body: String, page: Int32, isIssue: Bool) -> LibraryLoadLibraryHistoryPage {
        records.parseHistories(body: body, page: page, isIssue: isIssue)
    }

    /// 欠费汇总。
    static func parseDebts(_ body: String) -> LibraryLoadLibraryDebtSummary {
        records.parseDebts(body: body)
    }

    /// 续借结果。
    static func parseRenew(_ body: String) -> LibraryRenewResult {
        records.parseRenew(body: body)
    }

    /// 检索结果。
    static func parseSearch(_ body: String, page: Int32) -> LibraryLoadLibrarySearchPage {
        catalog.parseSearch(body: body, page: page)
    }

    /// 馆藏数量表：recordId → 在架可借数（-1 表示查不到）。
    static func parseStockCounts(_ body: String) -> [String: Int] {
        // Kotlin 的 Map<String, Int> 到 Swift 后是 NSDictionary（值是装箱的数字）；
        // 不依赖 KotlinInt 之类内部类型名，统一按 NSNumber 取值，取不到就当"查不到"(-1)。
        let raw: NSDictionary = catalog.parseStockCounts(body: body)
        var result: [String: Int] = [:]
        for (key, value) in raw {
            guard let keyText: String = key as? String else { continue }
            if let number: NSNumber = value as? NSNumber {
                result[keyText] = number.intValue
            }
        }
        return result
    }

    /// 给检索结果补上在架数量与状态文案。
    static func enrichBook(_ book: LibrarySearchBook, onShelf: Int32) -> LibrarySearchBook {
        catalog.enrichBook(book: book, onShelf: onShelf)
    }

    /// 馆藏状态文案（"可借 N 本" / "已借完" / "馆藏 N 本"）。
    static func shelfState(onShelf: Int, physicalCount: Int, eCount: Int) -> String {
        catalog.shelfState(onShelf: Int32(onShelf),
                           physicalCount: Int32(physicalCount),
                           eCount: Int32(eCount))
    }

    /// 借阅提醒（超期/临期/欠费）。
    static func buildAlerts(_ loans: [LibraryLoan], today: String, debtTotal: Double) -> [LibraryAlert] {
        catalog.buildAlerts(loans: loans, today: today, debtTotal: debtTotal)
    }

    /// 当前 HTTP 调用的成败判定（HTTP 状态 + 响应体）。
    static func classify(status: Int, body: String) -> LibraryLoadLibraryUnit {
        auth.classify(httpStatus: Int32(status), body: body)
    }

    /// "还剩 N 天 / 今天到期 / 已超期 N 天"（口径与汇文前端一致）。
    /// `nonisolated`：Kotlin object 是线程安全的纯计算，这里的调用点可能在视图上下文。
    nonisolated static func dueText(_ dueDate: String, today: String) -> String {
        parse.dueText(dueDate: dueDate, today: today)
    }

    /// 剩余天数：>0 未到期，0 今天到期，<0 超期；日期无效返回 nil。
    ///
    /// Kotlin 的 `Int?` 在 Swift 里是 `KotlinInt?`，这里转成普通 `Int?` 再交给界面。
    nonisolated static func daysRemaining(_ dueDate: String, today: String) -> Int? {
        let value: KotlinInt? = parse.daysRemaining(dueDate: dueDate, today: today)
        guard let number: KotlinInt = value else { return nil }
        return Int(number.int32Value)
    }
}

// MARK: - Swift 侧的便利扩展

extension LibraryLoanPage {
    var rowCount: Int { Int(rowsCount) }
}

extension LibraryHistoryPage {
    var rowCount: Int { Int(recordsCount) }
}

extension LibraryReader {
    /// 姓名为空时退回证号，界面上永远有东西可显示。
    var displayName: String {
        if !name.isEmpty { return name }
        if !cardNo.isEmpty { return cardNo }
        return "读者"
    }
}
