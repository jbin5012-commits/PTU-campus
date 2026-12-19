//
//  LibraryService.swift
//  PTUCampus
//
//  图书馆功能的状态机：登录 → 我的借阅 / 馆藏检索。
//
//  设计要点（与项目里其它 Feature 的惯例保持一致）：
//  - `@MainActor final class` + ObservableObject，界面用 `@StateObject` 持有；
//  - 所有 `@Published` 只在主线程改写，异步工作用 `Task`；
//  - 只做"取数 + 映射 + 状态"，HTML/JSON 解析全在 shared Kotlin 里（便于单测）；
//  - 一个页面失败不阻断整屏：借阅页、历史、检索各自有独立的错误状态。
//
//  与服务器约定（汇文 Libstar OPAC，mfindptu.libsp.cn）：
//  - 登录：`POST /oga/login`，成功返回 `{data: {jwtHeader, jwt}}`；
//  - 之后每个读者接口带上 `<jwtHeader>: <jwt>`；
//  - 会话失效表现为 401/403，或业务码 401/403。
//

import Foundation
import SwiftUI

@MainActor
final class LibraryService: ObservableObject {

    // MARK: - 页签

    enum Tab: Int {
        case loans = 0
        case search = 1
    }

    /// 会导致整屏错误（而不是局部提示）的阶段。
    enum Phase: Equatable {
        case login
        case home
    }

    // MARK: - 登录表单

    @Published var username: String = ""
    @Published var password: String = ""
    @Published var verifyCode: String = ""
    @Published var rememberPassword: Bool = false
    /// 密码按 DES 加密后提交；默认关闭（明文最稳），被拒时自动回退。
    @Published var encryptPassword: Bool = false

    @Published private(set) var captchaImage: UIImage? = nil
    @Published private(set) var captchaKey: String = ""

    // MARK: - 会话

    @Published private(set) var isSignedIn: Bool = false
    @Published private(set) var reader: LibraryReader? = nil
    @Published private(set) var signedInAccount: String = ""

    // MARK: - 页面数据

    @Published private(set) var tab: Tab = .loans

    @Published private(set) var loans: [LibraryLoan] = []
    @Published private(set) var issuedLoans: [LibraryLoan] = []
    @Published private(set) var loanTotal: Int = 0
    @Published private(set) var loanPage: Int = 1
    @Published private(set) var hasMoreLoans: Bool = false

    @Published var historyStartDay: String = ""
    @Published var historyEndDay: String = ""
    @Published private(set) var history: [LibraryLoanHistory] = []
    @Published private(set) var historyTotal: Int = 0
    @Published private(set) var historyPage: Int = 1
    @Published private(set) var hasMoreHistory: Bool = false

    @Published private(set) var debts: [LibraryDebt] = []
    @Published private(set) var debtTotal: String = "0"
    @Published private(set) var debtHistory: [LibraryDebt] = []

    /// 欠费/到期等提醒（shared 里按借阅与欠费算出）。
    @Published private(set) var alerts: [LibraryAlert] = []
    /// 读者信息接口失败时的降级说明（不影响借阅列表）。
    @Published private(set) var branchNotice: String = ""

    // MARK: - 检索

    @Published var keyword: String = ""
    @Published private(set) var searchResults: [LibrarySearchBook] = []
    @Published private(set) var searchTotal: Int = 0
    @Published private(set) var searchPage: Int = 1
    @Published private(set) var hasMoreSearch: Bool = false
    @Published private(set) var searchHasRun: Bool = false
    @Published private(set) var enrichingTarget: String = ""

    // MARK: - 提示

    @Published private(set) var isWorking: Bool = false
    @Published private(set) var workingHint: String = ""
    @Published private(set) var notice: String = ""
    @Published private(set) var errorText: String = ""
    @Published private(set) var phase: Phase = .login
    /// 续借进行中的条码集合（按钮转圈）。
    @Published private(set) var renewingIds: Set<String> = []
    /// 首屏数据是否已经成功拉过一次（决定是否显示全屏 loading）。
    @Published private(set) var hasLoadedHome: Bool = false

    // MARK: - 内部

    private let http: LibraryHTTP
    private var session: LibrarySession = LibrarySession.empty
    private var didLoad = false

    // MARK: - 初始化 / 生命周期

    init(http: LibraryHTTP = LibraryHTTP()) {
        self.http = http
        let saved: LibrarySession = LibraryKeychain.session
        self.username = saved.account
        self.historyEndDay = LibraryService.todayDay()
        let savedPassword: String = LibraryKeychain.password
        if !savedPassword.isEmpty {
            self.password = savedPassword
            self.rememberPassword = true
        }
    }

    /// 单例：`LibraryView()` 与首页入口共用同一个实例。
    static let shared: LibraryService = LibraryService()

    /// 进入界面时调用：首次自动用 Keychain 里的票据恢复会话。
    func onAppear() {
        guard !didLoad else { return }
        didLoad = true
        let saved: LibrarySession = LibraryKeychain.session
        guard saved.isSignedIn else { return }
        session = saved
        signedInAccount = saved.account
        username = saved.account
        isSignedIn = true
        phase = .home
        Task { await refreshHome(silent: true) }
    }

    func toggleTab(_ value: Tab) {
        tab = value
    }

    var canSubmitLogin: Bool {
        return !isWorking
            && !username.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            && !password.isEmpty
    }

    // MARK: - 验证码

    /// 拉验证码：服务器返回图片才需要用户填校验码（目前流程默认不走）。
    func loadCaptcha() async {
        do {
            let result: LibraryHTTPResult = try await http.send(LibraryShared.captchaPlan())
            guard (200..<300).contains(result.status) else {
                captchaImage = nil
                return
            }
            let trimmed: String = result.body.trimmingCharacters(in: .whitespacesAndNewlines)
            var data: Data = Data(trimmed.utf8)
            if let decoded: Data = Data(base64Encoded: trimmed) {
                data = decoded
            }
            captchaImage = UIImage(data: data)
        } catch {
            captchaImage = nil
        }
    }

    func clearCaptcha() {
        captchaImage = nil
        verifyCode = ""
        captchaKey = ""
    }

    // MARK: - 登录 / 登出

    /// 登录。被 `LibraryLoginView` 的按钮直接调用。
    func signIn() async {
        let account: String = username.trimmingCharacters(in: .whitespacesAndNewlines)
        let secret: String = password.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !account.isEmpty, !secret.isEmpty else {
            errorText = "请填写学号与密码"
            return
        }
        beginWork("正在登录…")
        notice = ""
        errorText = ""

        var attempts: [String] = []
        if encryptPassword, let hex: String = LibraryDES.encryptWithCandidates(secret) {
            attempts.append(hex)
        }
        attempts.append(secret)   // 明文兜底，且始终作为最后手段

        var lastMessage: String = ""
        for payload in attempts {
            do {
                let plan: LibraryShared.Plan = LibraryShared.loginPlan(username: account,
                                                                       encryptedPasswordHex: payload,
                                                                       verifyCode: verifyCode,
                                                                       codeKey: captchaKey,
                                                                       mappingPath: "")
                let attempt: LibraryHTTPResult = try await http.send(plan)
                let load: LibraryLoadLibraryToken = LibraryShared.parseLogin(attempt.body)
                if load.ok, let token: LibraryToken = load.data {
                    applyLogin(token: token, account: account, typedPassword: secret)
                    endWork()
                    await refreshHome(silent: false)
                    return
                }
                lastMessage = LibraryShared.safeMessage(load.message, status: attempt.status)
            } catch let failure as LibraryHTTPError {
                lastMessage = failure.text
            } catch {
                lastMessage = error.localizedDescription
            }
        }

        endWork()
        errorText = lastMessage.isEmpty ? "登录失败，请检查学号与密码" : lastMessage
        await loadCaptcha()
    }

    private func applyLogin(token: LibraryToken, account: String, typedPassword: String) {
        session = LibrarySession(headerName: token.headerName,
                                 headerValue: token.headerValue,
                                 account: account)
        LibraryKeychain.saveSession(session)
        signedInAccount = account
        username = account
        isSignedIn = true
        phase = .home
        tab = .loans
        reader = token.reader
        if rememberPassword {
            LibraryKeychain.savePassword(typedPassword)
            password = typedPassword
        } else {
            LibraryKeychain.clearPassword()
            password = ""
        }
        verifyCode = ""
        clearCaptcha()
    }

    func signOut() {
        let plan: LibraryShared.Plan = LibraryShared.logoutPlan()
        if session.isSignedIn {
            let authorized: LibraryShared.Plan = LibraryShared.withToken(plan,
                                                                         headerName: session.headerName,
                                                                         headerValue: session.headerValue)
            Task { _ = try? await self.http.send(authorized) }
        }
        resetAll()
        LibraryKeychain.clearSession()
        password = ""
        phase = .login
        errorText = ""
        notice = "已退出图书馆"
    }

    /// 会话过期：清状态回登录页（保留学号，提示重新登录）。
    func handleExpired(_ message: String) {
        let account: String = session.account
        resetAll()
        LibraryKeychain.clearSession()
        password = ""
        phase = .login
        isSignedIn = false
        username = account
        errorText = message.isEmpty ? "登录已过期，请重新登录" : message
    }

    private func resetAll() {
        isSignedIn = false
        reader = nil
        signedInAccount = ""
        loans = []
        issuedLoans = []
        loanTotal = 0
        loanPage = 1
        hasMoreLoans = false
        history = []
        historyTotal = 0
        historyPage = 1
        hasMoreHistory = false
        debts = []
        debtTotal = "0"
        debtHistory = []
        alerts = []
        branchNotice = ""
        searchResults = []
        searchTotal = 0
        searchPage = 1
        hasMoreSearch = false
        searchHasRun = false
        enrichingTarget = ""
        renewingIds = []
        notice = ""
        errorText = ""
        hasLoadedHome = false
        endWork()
    }

    // MARK: - 首页（借阅 + 欠费 + 读者信息）

    /// 拉借阅页所有卡片。`silent` 为 true 时不显示全屏"正在加载"（下拉刷新）。
    func refreshHome(silent: Bool = false) async {
        guard isSignedIn else { return }
        if !silent { beginWork("正在加载借阅信息…") }
        errorText = ""

        let loansPlan: LibraryShared.Plan = LibraryShared.loansPlan(page: 1)
        let issuePlan: LibraryShared.Plan = LibraryShared.issueLoansPlan(page: 1)
        let debtsPlan: LibraryShared.Plan = LibraryShared.debtsPlan()
        let infoPlan: LibraryShared.Plan = LibraryShared.userInfoPlan()

        async let loansResult: LibraryHTTPResult? = fetchWithToken(loansPlan)
        async let issueResult: LibraryHTTPResult? = fetchWithToken(issuePlan)
        async let debtsResult: LibraryHTTPResult? = fetchWithToken(debtsPlan)
        async let infoResult: LibraryHTTPResult? = fetchWithToken(infoPlan)

        var expiredMessage: String = ""
        var failedMessage: String = ""

        if let result: LibraryHTTPResult = await loansResult {
            let load: LibraryLoadLibraryLoanPage = LibraryShared.parseLoans(result.body, page: 1, isIssue: false)
            if load.unauthorized {
                expiredMessage = LibraryShared.safeMessage(load.message, status: result.status)
            } else if load.ok, let page: LibraryLoanPage = load.data {
                loans = page.loans
                loanTotal = page.rowCount
                loanPage = 1
                hasMoreLoans = page.rowCount > page.loans.count
            } else {
                failedMessage = LibraryShared.safeMessage(load.message, status: result.status)
            }
        } else {
            failedMessage = "借阅信息加载失败，请检查网络"
        }

        if let result: LibraryHTTPResult = await issueResult {
            let load: LibraryLoadLibraryLoanPage = LibraryShared.parseLoans(result.body, page: 1, isIssue: true)
            if load.unauthorized {
                if expiredMessage.isEmpty {
                    expiredMessage = LibraryShared.safeMessage(load.message, status: result.status)
                }
            } else if load.ok, let page: LibraryLoanPage = load.data {
                issuedLoans = page.loans
            }
        }

        if let result: LibraryHTTPResult = await debtsResult {
            let load: LibraryLoadLibraryDebtSummary = LibraryShared.parseDebts(result.body)
            if load.unauthorized {
                if expiredMessage.isEmpty {
                    expiredMessage = LibraryShared.safeMessage(load.message, status: result.status)
                }
            } else if load.ok, let summary: LibraryDebtSummary = load.data {
                debts = summary.items
                debtTotal = LibraryService.formatMoney(summary.total)
            }
        }

        if let result: LibraryHTTPResult = await infoResult {
            let parsed: LibraryReader = LibraryShared.parseReader(result.body)
            if (!parsed.name.isEmpty || !parsed.cardNo.isEmpty) && result.status < 400 {
                reader = parsed
            } else if result.status >= 400 {
                branchNotice = "读者信息接口返回 " + String(result.status) + "，部分卡片可能为空"
            }
        }

        alerts = LibraryShared.buildAlerts(loans, today: LibraryService.todayDay(), debtTotal: summaryDouble())

        if !expiredMessage.isEmpty {
            endWork()
            handleExpired(expiredMessage)
            return
        }
        endWork()
        if !failedMessage.isEmpty {
            errorText = failedMessage
        } else {
            hasLoadedHome = true
        }
    }

    private func summaryDouble() -> Double {
        let value: Double? = Double(debtTotal)
        if let parsed: Double = value { return parsed }
        return 0.0
    }

    /// 只刷新线上接口（借阅/现刊/欠费/读者信息），供"刷新"按钮使用。
    func refreshDecor() async {
        await refreshHome(silent: false)
    }

    /// 借阅列表"加载更多"。
    func loadMoreLoans() async {
        guard hasMoreLoans, isSignedIn, !isWorking else { return }
        beginWork("正在加载更多借阅…")
        let next: Int32 = Int32(loanPage + 1)
        guard let result: LibraryHTTPResult = await fetchWithToken(LibraryShared.loansPlan(page: next)) else {
            endWork()
            errorText = "加载更多失败，请稍后重试"
            return
        }
        let load: LibraryLoadLibraryLoanPage = LibraryShared.parseLoans(result.body, page: next, isIssue: false)
        endWork()
        if load.unauthorized {
            handleExpired(LibraryShared.safeMessage(load.message, status: result.status))
            return
        }
        guard load.ok, let page: LibraryLoanPage = load.data else {
            errorText = LibraryShared.safeMessage(load.message, status: result.status)
            return
        }
        loanPage = page.page
        loans = loans + page.loans
        loanTotal = page.rowCount
        hasMoreLoans = page.rowCount > loans.count
    }

    // MARK: - 续借

    func renew(_ loan: LibraryLoan) async {
        let key: String = renewKey(loan)
        if renewingIds.contains(key) { return }
        beginWork("正在办理续借…")
        var working: Set<String> = renewingIds
        working.insert(key)
        renewingIds = working
        // 汇文续借体接受册条码数组（空数组 = 全部续借）。
        var payload: [String] = []
        if !loan.barcode.isEmpty {
            payload.append(loan.barcode)
        }

        let result: LibraryHTTPResult? = await fetchWithToken(LibraryShared.renewPlan(loanIds: payload))
        var cleared: Set<String> = renewingIds
        cleared.remove(key)
        renewingIds = cleared
        endWork()
        guard let renewResult: LibraryHTTPResult = result else {
            notice = "续借失败：网络异常"
            return
        }
        let parsed: LibraryRenewResult = LibraryShared.parseRenew(renewResult.body)
        if parsed.ok {
            notice = parsed.message.isEmpty ? "续借完成" : parsed.message
            await refreshHome(silent: true)
        } else {
            notice = LibraryShared.safeMessage(parsed.message, status: renewResult.status)
        }
    }

    func isRenewing(_ loan: LibraryLoan) -> Bool {
        return renewingIds.contains(renewKey(loan))
    }

    private func renewKey(_ loan: LibraryLoan) -> String {
        if !loan.loanId.isEmpty { return loan.loanId }
        return loan.barcode + "|" + loan.title
    }

    // MARK: - 历史

    func loadHistory(reset: Bool = true) async {
        guard isSignedIn, !isWorking else { return }
        if !reset && !hasMoreHistory { return }
        beginWork(reset ? "正在加载借阅历史…" : "正在加载更多…")
        let target: Int32 = reset ? 1 : Int32(historyPage + 1)
        let plan: LibraryShared.Plan = LibraryShared.historyPlan(page: target,
                                                                 startDate: historyStartDay,
                                                                 endDate: historyEndDay)
        guard let historyResult: LibraryHTTPResult = await fetchWithToken(plan) else {
            endWork()
            errorText = "借阅历史加载失败，请稍后重试"
            return
        }
        let load: LibraryLoadLibraryHistoryPage = LibraryShared.parseHistories(historyResult.body, page: target, isIssue: false)
        endWork()
        if load.unauthorized {
            handleExpired(LibraryShared.safeMessage(load.message, status: historyResult.status))
            return
        }
        guard load.ok, let page: LibraryHistoryPage = load.data else {
            errorText = LibraryShared.safeMessage(load.message, status: historyResult.status)
            return
        }
        if reset {
            history = page.records
        } else {
            history = history + page.records
        }
        historyPage = page.page
        historyTotal = page.rowCount
        hasMoreHistory = page.rowCount > history.count
    }

    // MARK: - 欠费记录

    /// 欠费明细刷新：`/find/readerWorkerAtt/userHistoryChargeDetl`（历史缴费明细）
    /// 与 `/find/readerWorkerAtt/userCurrentCharge`（当前欠费）字段结构一致，
    /// 都用 `LibraryRecords.parseDebts` 解析；取不到明细时回退到当前欠费。
    func loadDebtHistory(reset: Bool = true) async {
        guard isSignedIn, !isWorking else { return }
        beginWork("正在加载欠费记录…")
        var result: LibraryHTTPResult? = await fetchWithToken(LibraryShared.debtHistoryPlan(page: 1))
        if let current: LibraryHTTPResult = result {
            if current.status >= 400 || current.body.isEmpty {
                result = await fetchWithToken(LibraryShared.debtsPlan())
            }
        } else {
            result = await fetchWithToken(LibraryShared.debtsPlan())
        }
        // 不写成 `guard let result = result`：Swift 不允许 guard 绑定与已有变量同名。
        guard let httpResult: LibraryHTTPResult = result else {
            endWork()
            errorText = "欠费记录加载失败，请稍后重试"
            return
        }
        let load: LibraryLoadLibraryDebtSummary = LibraryShared.parseDebts(httpResult.body)
        endWork()
        if load.unauthorized {
            handleExpired(LibraryShared.safeMessage(load.message, status: httpResult.status))
            return
        }
        guard load.ok, let summary: LibraryDebtSummary = load.data else {
            errorText = LibraryShared.safeMessage(load.message, status: httpResult.status)
            return
        }
        debts = summary.items
        debtTotal = LibraryService.formatMoney(summary.total)
        debtHistory = summary.items
    }

    // MARK: - 检索

    func search(reset: Bool = true) async {
        let text: String = keyword.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else {
            errorText = "请输入书名、作者或关键词"
            return
        }
        guard isSignedIn, !isWorking else { return }
        if !reset && !hasMoreSearch { return }
        beginWork(reset ? "正在检索…" : "正在加载更多…")
        let target: Int32 = reset ? 1 : Int32(searchPage + 1)
        let plan: LibraryShared.Plan = LibraryShared.searchPlan(keyword: text, page: target)
        guard let searchResult: LibraryHTTPResult = await fetchWithToken(plan) else {
            endWork()
            errorText = "检索失败，请稍后重试"
            return
        }
        let load: LibraryLoadLibrarySearchPage = LibraryShared.parseSearch(searchResult.body, page: target)
        endWork()
        if load.unauthorized {
            handleExpired(LibraryShared.safeMessage(load.message, status: searchResult.status))
            return
        }
        guard load.ok, let page: LibrarySearchPage = load.data else {
            errorText = LibraryShared.safeMessage(load.message, status: searchResult.status)
            return
        }
        searchHasRun = true
        if reset {
            searchResults = page.books
        } else {
            searchResults = searchResults + page.books
        }
        searchPage = page.page
        searchTotal = page.total
        hasMoreSearch = page.total > searchResults.count
        if reset && searchResults.isEmpty {
            notice = "没有找到与「" + text + "」相关的馆藏"
        }
    }

    /// 点开一条检索结果：补查它在架可借册数。
    func selectBook(_ book: LibrarySearchBook) async {
        guard isSignedIn else { return }
        guard book.onShelfCount < 0 else { return }
        if enrichingTarget == book.recordId { return }
        enrichingTarget = book.recordId
        let single: [LibrarySearchBook] = [book]
        let plan: LibraryShared.Plan = LibraryShared.stockPlan(books: single)
        // 在架数量补查失败不弹错误：卡片上仍然显示"馆藏 N 册"，不至于打断浏览。
        guard let stockResult: LibraryHTTPResult = await fetchWithToken(plan) else {
            enrichingTarget = ""
            return
        }
        if stockResult.status >= 400 {
            enrichingTarget = ""
            return
        }
        let counts: [String: Int] = LibraryShared.parseStockCounts(stockResult.body)
        var updated: [LibrarySearchBook] = []
        for item in searchResults {
            if item.recordId == book.recordId {
                let value: Int = counts[item.recordId] ?? -1
                updated.append(LibraryShared.enrichBook(item, onShelf: Int32(value)))
            } else {
                updated.append(item)
            }
        }
        searchResults = updated
        enrichingTarget = ""
    }

    // MARK: - 网络小工具

    /// 带会话票据发请求；网络失败返回 nil（由调用方给文案）。
    private func fetchWithToken(_ plan: LibraryShared.Plan) async -> LibraryHTTPResult? {
        let authorized: LibraryShared.Plan = LibraryShared.withToken(plan,
                                                                     headerName: session.headerName,
                                                                     headerValue: session.headerValue)
        do {
            return try await http.send(authorized)
        } catch {
            return nil
        }
    }

    // MARK: - 状态小工具

    private func beginWork(_ hint: String) {
        isWorking = true
        workingHint = hint
    }

    private func endWork() {
        isWorking = false
        workingHint = ""
    }

    func dismissNotice() {
        notice = ""
        errorText = ""
    }

    // MARK: - 静态工具

    /// "3.0" → "3.00"（欠费合计展示）。
    nonisolated static func formatMoney(_ value: Double) -> String {
        if value <= 0.0 { return "0" }
        return String(format: "%.2f", value)
    }

    /// 今天（yyyy-MM-dd），与 shared 的日期口径一致（用设备本地时区）。
    /// 加了 `nonisolated`：`LibraryLoanRow` 的初始化参数、shared 的日期比较
    /// 都不在 MainActor 上下文里，标注 `@MainActor` 的类里需要显式放开。
    nonisolated static func todayDay() -> String {
        let formatter: DateFormatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone.current
        formatter.dateFormat = "yyyy-MM-dd"
        return formatter.string(from: Date())
    }
}
