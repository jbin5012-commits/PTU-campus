//
//  WanxiaoService.swift
//  PTUCampus
//
//  完美校园的服务层：@MainActor ObservableObject，界面直接 @ObservedObject/@StateObject 用。
//
//  职责：
//  - 登录/登出（账号密码、手机号验证码）与会话持久化（Keychain）；
//  - 三块数据：一卡通余额+流水、智能水电（电量/水费）、网费；
//  - 统一的加载/错误状态，供 WanxiaoView 直接展示。
//
//  不依赖 AppState / AppStore（本项目 iOS 没有这些注入），提供无参 init 与可选注入 init，
//  这样 ServicesHubView 里直接 `WanxiaoView()`，需要长期存活时可以自己持有 service 传进来。
//

import Foundation

@MainActor
final class WanxiaoService: ObservableObject {

    // MARK: - 输出状态

    /// 当前会话（未登录时 token 为空）。
    @Published private(set) var session: WanxiaoSession
    @Published private(set) var card: WanxiaoCardData = WanxiaoCardData.empty()
    @Published private(set) var energy: WanxiaoEnergy = WanxiaoEnergy.empty()
    @Published private(set) var netFee: WanxiaoNetFee = WanxiaoNetFee.idle()

    /// 忙碌状态（分开，避免刷电表时把登录按钮也转起来）。
    @Published private(set) var isLoggingIn: Bool = false
    @Published private(set) var isRefreshingCard: Bool = false
    @Published private(set) var isRefreshingEnergy: Bool = false
    @Published private(set) var isRefreshingNetFee: Bool = false
    @Published private(set) var isSendingSms: Bool = false

    /// 最近一次失败提示（界面顶部横幅）。
    @Published var errorMessage: String = ""
    /// 一次性提示（成功/中性）。
    @Published var noticeMessage: String = ""

    /// 登录表单的初始值（记住的账号、上次用的登录方式）。
    @Published var savedAccount: String = WanxiaoKeychain.savedAccount
    @Published var rememberPassword: Bool = false

    // MARK: - 内部

    private var energySession: WanxiaoEnergyClient.Session?
    private var didAutoLoad: Bool = false
    /// 记住的密码（只在 init 时从 Keychain 读一次；勾选「记住密码」后写入）。
    private var rememberedPassword: String = ""

    var isLoggedIn: Bool { return session.isLoggedIn }

    var displayTitle: String { return session.title }

    var hasAnyData: Bool {
        return card.isLoaded || energy.isLoaded || netFee.state == .ok
    }

    /// 记住的密码（用于登录表单自动填充；没有记住时为空）。
    var savedPassword: String {
        return rememberPassword ? rememberedPassword : ""
    }

    // MARK: - 初始化

    init() {
        let stored: WanxiaoSession = WanxiaoKeychain.loadSession()
        let storedPassword: String = WanxiaoKeychain.savedPassword
        self.session = stored
        self.rememberedPassword = storedPassword
        self.rememberPassword = !storedPassword.isEmpty
    }


    // MARK: - 登录

    /// 账号密码登录。成功后会清空缓存并自动拉三块数据。
    @discardableResult
    func login(account: String, password: String) async -> Bool {
        if isLoggingIn { return false }
        let accountText: String = account.trimmingCharacters(in: .whitespacesAndNewlines)
        if accountText.isEmpty {
            errorMessage = "请输入学号/工号"
            return false
        }
        if password.isEmpty {
            errorMessage = "请输入密码"
            return false
        }
        isLoggingIn = true
        errorMessage = ""
        noticeMessage = ""
        let result: WanxiaoResult<WanxiaoClient.LoginOutcome> =
            await WanxiaoClient.loginPassword(account: accountText, password: password)
        var succeeded: Bool = false
        switch result {
        case .failure(let error):
            errorMessage = error.message
        case .success(let outcome):
            await applyLogin(outcome: outcome,
                             account: accountText,
                             password: password,
                             mode: .password)
            succeeded = true
        }
        isLoggingIn = false
        return succeeded
    }

    /// 手机号 + 短信验证码登录。
    @discardableResult
    func loginSms(mobile: String, code: String) async -> Bool {
        if isLoggingIn { return false }
        let phone: String = mobile.trimmingCharacters(in: .whitespacesAndNewlines)
        if phone.isEmpty {
            errorMessage = "请输入手机号"
            return false
        }
        if code.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            errorMessage = "请输入短信验证码"
            return false
        }
        isLoggingIn = true
        errorMessage = ""
        noticeMessage = ""
        let result: WanxiaoResult<WanxiaoClient.LoginOutcome> = await WanxiaoClient.loginSms(mobile: phone, code: code)
        var succeeded: Bool = false
        switch result {
        case .failure(let error):
            errorMessage = error.message
        case .success(let outcome):
            await applyLogin(outcome: outcome, account: phone, password: "", mode: .sms)
            succeeded = true
        }
        isLoggingIn = false
        return succeeded
    }

    /// 发送短信验证码，返回是否成功（界面据此启动倒计时）。
    func sendSmsCode(mobile: String) async -> Bool {
        if isSendingSms { return false }
        let phone: String = mobile.trimmingCharacters(in: .whitespacesAndNewlines)
        if phone.isEmpty {
            errorMessage = "请输入手机号"
            return false
        }
        isSendingSms = true
        errorMessage = ""
        let result: WanxiaoResult<String> = await WanxiaoClient.sendSmsCode(mobile: phone)
        isSendingSms = false
        switch result {
        case .failure(let error):
            errorMessage = error.message
            return false
        case .success(let message):
            noticeMessage = message
            return true
        }
    }

    /// 登出：清会话、密码与所有缓存。
    func logout() {
        WanxiaoKeychain.clearLogin()
        rememberedPassword = ""
        rememberPassword = false
        session = WanxiaoSession.empty()
        card = WanxiaoCardData.empty()
        energy = WanxiaoEnergy.empty()
        netFee = WanxiaoNetFee.idle()
        energySession = nil
        errorMessage = ""
        noticeMessage = "已退出登录"
        didAutoLoad = false
    }

    /// 登录成功后的收尾：补全用户信息 → 存 Keychain → 拉数据。
    private func applyLogin(outcome: WanxiaoClient.LoginOutcome,
                            account: String,
                            password: String,
                            mode: WanxiaoLoginMode) async {
        var displayName: String = outcome.displayName
        var outId: String = outcome.outId
        var school: String = outcome.school
        // 先取出需要的值：跨 await 之后不直接引用 outcome（它是值类型，但显式拷贝更稳）。
        let token: String = outcome.token
        let message: String = outcome.message
        let profile: WanxiaoResult<WanxiaoClient.Profile> = await WanxiaoClient.userProfile(token: token)
        if case .success(let info) = profile {
            if displayName.isEmpty { displayName = info.username }
            if outId.isEmpty { outId = info.customerId }
            if outId.isEmpty { outId = info.studentNo }
            if school.isEmpty { school = info.customerName.isEmpty ? info.studentNo : info.customerName }
        }
        if displayName.isEmpty { displayName = account }
        let next: WanxiaoSession = WanxiaoSession(token: token,
                                                  account: account,
                                                  outId: outId,
                                                  displayName: displayName,
                                                  school: school,
                                                  updatedAt: Date())
        session = next
        WanxiaoKeychain.saveSession(next)
        WanxiaoKeychain.savedAccount = account
        self.savedAccount = account
        if mode == .password && rememberPassword {
            WanxiaoKeychain.savedPassword = password
            self.rememberedPassword = password
        } else if mode == .password {
            WanxiaoKeychain.savedPassword = ""
            self.rememberedPassword = ""
        }
        energySession = nil
        noticeMessage = message.isEmpty ? "登录成功" : message
        await refreshAll()
    }

    // MARK: - 刷新

    /// 首次进入页面时调用：已登录且还没加载过就自动拉一次。
    func loadIfNeeded() async {
        if didAutoLoad { return }
        if !isLoggedIn { return }
        didAutoLoad = true
        await refreshAll()
    }

    /// 三块数据一起刷新（互不影响，各自记录错误）。
    func refreshAll() async {
        if !isLoggedIn { return }
        // 顺序拉：独立 @MainActor 方法内部并发消费会让“方法内 self 逃逸”的检查变复杂，
        // 这里用最直白的顺序 await，代价只是多一次往返。
        await refreshCard()
        await refreshEnergy()
        await refreshNetFee()
    }

    /// 一卡通余额 + 流水。
    func refreshCard() async {
        if isRefreshingCard || !isLoggedIn { return }
        isRefreshingCard = true
        defer { isRefreshingCard = false }
        let token: String = session.token
        let account: String = session.outIdOrAccount
        let result: WanxiaoResult<WanxiaoCardData> = await WanxiaoYktClient.load(token: token, account: account)
        switch result {
        case .failure(let error):
            if error.kind == .auth {
                handleAuthFailure(error)
            } else {
                errorMessage = "一卡通：" + error.message
            }
        case .success(let data):
            card = data
            if !data.tradesMessage.isEmpty {
                errorMessage = data.tradesMessage
            }
        }
    }

    /// 智能水电（电表 + 水表 + 充值 + 用量）。
    func refreshEnergy() async {
        if isRefreshingEnergy || !isLoggedIn { return }
        isRefreshingEnergy = true
        defer { isRefreshingEnergy = false }
        var active: WanxiaoEnergyClient.Session? = energySession
        if active == nil {
            let outId: String = session.outIdOrAccount
            let login: WanxiaoResult<WanxiaoEnergyClient.Session> = await WanxiaoEnergyClient.login(outId: outId)
            switch login {
            case .failure(let error):
                errorMessage = "水电：" + error.message
                return
            case .success(let value):
                active = value
                energySession = value
            }
        }
        guard let energySessionValue: WanxiaoEnergyClient.Session = active else { return }
        let result: WanxiaoResult<WanxiaoEnergy> = await WanxiaoEnergyClient.sync(session: energySessionValue)
        switch result {
        case .failure(let error):
            // 水电 token 有生命周期（约半小时），失败后清掉缓存，下次刷新会重新登录。
            energySession = nil
            errorMessage = "水电：" + error.message
        case .success(let value):
            energy = value
            if !value.message.isEmpty {
                noticeMessage = value.message
            }
        }
    }

    /// 网费（宿舍宽带）。学校未开放接口时状态置 unsupported，界面给出去向提示而不是报错。
    func refreshNetFee() async {
        if isRefreshingNetFee || !isLoggedIn { return }
        isRefreshingNetFee = true
        defer { isRefreshingNetFee = false }
        // Android 侧目前也没有独立的网费查询接口（一卡通只覆盖余额/流水，网费走学校自助平台），
        // 这里不做无依据的请求，直接给出「学校未开通」状态，说明可以去哪里查。
        netFee = WanxiaoNetFee.unsupported("莆田学院未向完美校园开放宿舍网费查询接口。可前往校园网自助服务或「校园网」页认证后查看流量与套餐。")
    }

    // MARK: - 登录态失效

    private func handleAuthFailure(_ error: WanxiaoError) {
        errorMessage = error.message
        if error.shouldDropSession {
            WanxiaoKeychain.clearSession()
            session = WanxiaoSession.empty()
            energySession = nil
            card = WanxiaoCardData.empty()
            energy = WanxiaoEnergy.empty()
            noticeMessage = "登录已失效，请重新登录"
        }
    }

    func clearMessages() {
        errorMessage = ""
        noticeMessage = ""
    }
}
