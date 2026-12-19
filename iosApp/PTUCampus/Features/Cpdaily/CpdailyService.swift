import Foundation
import Shared

/// 今日校园的会话与操作入口。UI 只读这里的 @Published，不直接碰网络层。
///
/// 与 Android 的关键差异（iOS 平台限制，见报告"未实现"一节）：
/// - 没有后台服务，不存在"到点自动签到"；所有网络动作都由用户点击触发。
/// - 提醒只做本地通知（进入时段时提醒一次），不做常驻通知栏。
/// - 请求串行化：同一时刻只允许一个任务在跑，避免并发打点被风控。
@MainActor
final class CpdailyService: ObservableObject {

    // MARK: - 持久化

    private let store: CpdailyStore
    private let http: CpdailyHttp
    private let login: CpdailyLogin
    private var client: CpdailyClient

    // MARK: - 对外状态

    @Published var config: CpdailyConfig
    @Published var session: CpdailySession
    @Published var tasks: [CpdailyTaskItem] = []
    @Published var history: [CpdailyHistoryItem] = []
    @Published var busy: Bool = false
    @Published var busyText: String = ""
    @Published var lastError: String = ""
    @Published var lastNotice: String = ""
    @Published var taskStates: [String: String] = [:]
    @Published var aliveState: Int = -1
    @Published var baseUrlInUse: String = ""
    @Published var cryptoReport: [String] = []

    // MARK: - 表单输入（登录）

    @Published var username: String = ""
    @Published var password: String = ""
    @Published var rememberPassword: Bool = false
    @Published var smsPhone: String = ""
    @Published var smsCode: String = ""
    @Published var smsCountdown: Int = 0
    @Published var loginMode: String = "sms"

    private var countdownTask: Task<Void, Never>? = nil

    // MARK: - 初始化

    init(store: CpdailyStore? = nil) {
        let localStorage: CpdailyStore = store ?? CpdailyStore()
        self.store = localStorage
        let httpLayer: CpdailyHttp = CpdailyHttp()
        self.http = httpLayer
        self.login = CpdailyLogin(http: httpLayer)

        let loadedConfig: CpdailyConfig = localStorage.loadConfig()
        let loadedSession: CpdailySession = localStorage.loadSession()
        self.config = loadedConfig
        self.session = loadedSession
        self.client = CpdailyClient(http: httpLayer, configuredBase: loadedConfig.baseUrl)

        let cookie: String = CpdailyKeychain.cookie
        if !cookie.isEmpty {
            httpLayer.loadCookieHeader(CpdailyShared.proto.cleanCookie(raw: cookie))
        }
        var restored: CpdailySession = loadedSession
        restored.hasCookie = !cookie.isEmpty
        let storedAccount: String = CpdailyKeychain.account
        let storedPassword: String = CpdailyKeychain.password
        self.username = storedAccount
        self.password = storedPassword
        self.rememberPassword = !storedPassword.isEmpty
        self.session = restored
        self.history = CpdailyStore.trimmed(localStorage.loadHistory())
        self.baseUrlInUse = client.currentBase
        self.cryptoReport = CpdailyMode.describeKeys()
    }

    // MARK: - 派生展示

    var isSignedIn: Bool {
        return session.hasCookie && !CpdailyKeychain.cookie.isEmpty
    }

    var authText: String {
        let alive: Int32 = Int32(aliveState)
        return CpdailyShared.flow.authLabel(alive: alive, hasCookie: isSignedIn)
    }

    var pendingCount: Int {
        return tasks.filter { !$0.signed }.count
    }

    var taskSummary: String {
        let total: Int32 = Int32(tasks.count)
        let pending: Int32 = Int32(pendingCount)
        return CpdailyShared.flow.summary(total: total, pending: pending)
    }

    var windowText: String {
        let windows: [CpdailyWindow] = CpdailyShared.effectiveWindows(config.timeWindow)
        let list: [String] = windows.map { $0.text }
        if list.isEmpty { return CpdailyShared.defaultWindowText }
        return list.joined(separator: ", ")
    }

    var nextWindowText: String {
        let windows: [CpdailyWindow] = CpdailyShared.effectiveWindows(config.timeWindow)
        let now: Date = Date()
        if CpdailySchedule.isInWindow(windows: windows, now: now) {
            if let end: Date = CpdailySchedule.currentWindowEnd(windows: windows, now: now) {
                return "正在时段内，" + CpdailySchedule.remainingText(until: end, now: now)
            }
            return "正在时段内"
        }
        if let next: Date = CpdailySchedule.nextWindowStart(windows: windows, now: now) {
            let minutes: Int = max(1, Int(next.timeIntervalSince(now) / 60))
            let hours: Int = minutes / 60
            let rest: Int = minutes % 60
            if hours > 0 {
                return String(hours) + " 小时 " + String(rest) + " 分钟后进入签到时段"
            }
            return String(minutes) + " 分钟后进入签到时段"
        }
        return "未设置时段"
    }

    var accountText: String {
        if !session.account.isEmpty {
            return session.account
        }
        return username.isEmpty ? "未登录" : CpdailyShared.safeAccount(username)
    }

    // MARK: - 提示

    private func fail(_ text: String) {
        lastError = text
        lastNotice = ""
    }

    private func notice(_ text: String) {
        lastNotice = text
        lastError = ""
    }

    private func beginBusy(_ text: String) {
        busy = true
        busyText = text
    }

    private func endBusy() {
        busy = false
        busyText = ""
    }

    // MARK: - 登录

    func sendSmsCode() async {
        if busy { return }
        let phone: String = smsPhone.trimmingCharacters(in: .whitespacesAndNewlines)
        beginBusy("正在发送验证码")
        defer { endBusy() }
        do {
            let text: String = try await login.requestSmsCode(phone: phone)
            notice(text)
            startCountdown(seconds: 60)
        } catch {
            fail(error.localizedDescription)
        }
    }

    private func startCountdown(seconds: Int) {
        countdownTask?.cancel()
        smsCountdown = seconds
        // 注意：这里用 @MainActor 的弱引用任务逐秒刷新，不能改在后台线程改 @Published。
        countdownTask = Task { @MainActor [weak self] in
            var left: Int = seconds
            while left > 0 {
                if Task.isCancelled { break }
                try? await Task.sleep(nanoseconds: 1_000_000_000)
                left -= 1
                if let service = self {
                    service.smsCountdown = left
                }
            }
        }
    }

    func loginWithSms() async {
        if busy { return }
        let phone: String = smsPhone.trimmingCharacters(in: .whitespacesAndNewlines)
        let code: String = smsCode.trimmingCharacters(in: .whitespacesAndNewlines)
        beginBusy("正在用短信登录")
        defer { endBusy() }
        do {
            let outcome: CpdailyLogin.Outcome = try await login.loginWithSms(phone: phone, code: code)
            adopt(outcome: outcome, fallbackAccount: phone)
            notice("登录成功，正在拉取今天的任务")
            await refresh()
        } catch {
            fail(error.localizedDescription)
        }
    }

    func loginWithPassword() async {
        if busy { return }
        beginBusy("正在用账号密码登录")
        defer { endBusy() }
        do {
            let outcome: CpdailyLogin.Outcome = try await login.loginWithPassword(username: username,
                                                                                 password: password,
                                                                                 captcha: "")
            adopt(outcome: outcome, fallbackAccount: username)
            persistPassword()
            notice("登录成功，正在拉取今天的任务")
            await refresh()
        } catch {
            fail(error.localizedDescription)
        }
    }

    private func persistPassword() {
        if rememberPassword {
            CpdailyKeychain.password = password
            CpdailyKeychain.account = username
        } else {
            CpdailyKeychain.password = ""
            CpdailyKeychain.account = username
        }
    }

    private func adopt(outcome: CpdailyLogin.Outcome, fallbackAccount: String) {
        CpdailyKeychain.cookie = outcome.cookie
        http.loadCookieHeader(CpdailyShared.proto.cleanCookie(raw: outcome.cookie))

        var next: CpdailySession = CpdailySession()
        next.hasCookie = !outcome.cookie.isEmpty
        next.account = outcome.account.isEmpty ? fallbackAccount : outcome.account
        next.userId = outcome.userId
        next.userName = outcome.name
        next.tenantId = outcome.tenantId
        next.tenantName = outcome.tenantName
        next.campusHost = outcome.campusHost
        next.deviceId = CpdailyKeychain.deviceId
        next.lastLoginAtEpoch = Date().timeIntervalSince1970
        next.lastAliveAtEpoch = Date().timeIntervalSince1970
        session = next
        store.saveSession(next)
        aliveState = 1
    }

    func logout() {
        countdownTask?.cancel()
        smsCountdown = 0
        http.clearCookies()
        CpdailyKeychain.clearSession()
        var next: CpdailySession = session
        next.hasCookie = false
        next.userId = ""
        next.lastError = ""
        sessionsStore(next)
        tasks = []
        taskStates = [:]
        aliveState = -1
        CpdailySchedule.cancelReminders()
        notice("已退出登录")
    }

    private func sessionsStore(_ value: CpdailySession) {
        session = value
        store.saveSession(value)
    }

    var hasRememberedCookie: Bool {
        return !CpdailyKeychain.cookie.isEmpty
    }

    /// 手动粘贴 Cookie 的入口（与 Android 保持同一能力，便于其它端共享会话）。
    func applyManualCookie(_ text: String) {
        let cleaned: String = CpdailyShared.proto.cleanCookie(raw: text)
        if cleaned.isEmpty {
            fail("Cookie 为空")
            return
        }
        CpdailyKeychain.cookie = cleaned
        http.loadCookieHeader(cleaned)
        var next: CpdailySession = session
        next.hasCookie = true
        next.deviceId = CpdailyKeychain.deviceId
        next.lastLoginAtEpoch = Date().timeIntervalSince1970
        let wid: String = CpdailyShared.proto.callerWid(cookie: cleaned)
        if !wid.isEmpty { next.userId = wid }
        sessionsStore(next)
        notice("Cookie 已更新，点刷新验证")
    }

    // MARK: - 拉取

    func refresh() async {
        if busy { return }
        guard isSignedIn else {
            fail("尚未登录")
            return
        }
        beginBusy("正在获取今天的任务")
        defer { endBusy() }
        let userId: String = resolvedUserId()
        let status: (alive: Int, message: String) = await client.checkAlive(userId: userId)
        aliveState = status.alive
        if status.alive == 0 {
            var next: CpdailySession = session
            next.lastError = "登录态已失效"
            sessionsStore(next)
            fail("登录态已失效，请重新登录")
            return
        }
        do {
            var items: [CpdailyTaskItem] = try await client.fetchTasks()
            for index in items.indices {
                let wid: String = items[index].wid
                if let detail: CpdailyTaskDetail = try? await client.fetchDetail(wid: wid) {
                    items[index].detail = detail
                }
            }
            tasks = items
            taskStates = [:]
            baseUrlInUse = client.currentBase
            var next: CpdailySession = session
            next.lastAliveAtEpoch = Date().timeIntervalSince1970
            next.lastError = ""
            next.hasCookie = isSignedIn
            sessionsStore(next)
            notice(taskSummary)
            await scheduleReminderIfNeeded()
        } catch {
            fail(error.localizedDescription)
        }
    }

    private func resolvedUserId() -> String {
        if !session.userId.isEmpty { return session.userId }
        let cookie: String = CpdailyKeychain.cookie
        let wid: String = CpdailyShared.proto.callerWid(cookie: cookie)
        return wid
    }

    private func scheduleReminderIfNeeded() async {
        guard config.notifyEnabled else { return }
        let windows: [CpdailyWindow] = CpdailyShared.effectiveWindows(config.timeWindow)
        let next: Date? = CpdailySchedule.nextWindowStart(windows: windows, now: Date())
        await CpdailySchedule.scheduleWindowReminder(nextStart: next)
    }

    // MARK: - 提交

    func submit(item: CpdailyTaskItem) async {
        if busy { return }
        guard isSignedIn else {
            fail("尚未登录")
            return
        }
        var detail: CpdailyTaskDetail? = item.detail
        beginBusy("正在提交：" + item.name)
        defer { endBusy() }
        if detail == nil {
            do {
                detail = try await client.fetchDetail(wid: item.wid)
            } catch {
                record(item: item, kind: "network", message: error.localizedDescription)
                fail(error.localizedDescription)
                return
            }
        }
        guard let realDetail: CpdailyTaskDetail = detail else {
            fail("拿不到任务详情，无法提交")
            return
        }
        if realDetail.signed {
            record(item: item, kind: "already", message: "今天已经签过了")
            taskStates[item.id] = "已签到"
            notice("这任务今天已经签过了")
            return
        }
        do {
            let verdict: CpdailySubmitVerdict = try await client.submitSign(detail: realDetail,
                                                                           userId: resolvedUserId())
            if verdict.ok {
                record(item: item, kind: "ok", message: verdict.message)
                taskStates[item.id] = verdict.message
                markSigned(taskId: item.id)
                notice(item.name + "：" + verdict.message)
            } else {
                let kind: String = CpdailyShared.proto.classify(message: verdict.message)
                record(item: item, kind: kind, message: verdict.message)
                taskStates[item.id] = verdict.message
                fail(item.name + "：" + verdict.message)
            }
        } catch {
            let kind: String = CpdailyShared.proto.classify(message: error.localizedDescription)
            record(item: item, kind: kind, message: error.localizedDescription)
            fail(error.localizedDescription)
        }
    }

    private func markSigned(taskId: String) {
        var items: [CpdailyTaskItem] = tasks
        for index in items.indices {
            if items[index].id != taskId { continue }
            if let detail: CpdailyTaskDetail = items[index].detail {
                items[index].detail = CpdailyTaskDetail(
                    code: detail.code,
                    message: detail.message,
                    taskName: detail.taskName,
                    signStatus: detail.signStatus,
                    begin: detail.begin,
                    end: detail.end,
                    isPhoto: detail.isPhoto,
                    place: detail.place,
                    signed: true,
                    instanceWid: detail.instanceWid,
                    placeLon: detail.placeLon,
                    placeLat: detail.placeLat,
                    placeRadius: detail.placeRadius
                )
            } else {
                items[index].detail = nil
            }
        }
        tasks = items
    }

    private func record(item: CpdailyTaskItem, kind: String, message: String) {
        let entry: CpdailyHistoryItem = CpdailyHistoryItem(
            id: UUID().uuidString,
            atEpoch: Date().timeIntervalSince1970,
            wid: item.wid,
            taskName: item.name,
            kind: kind,
            message: message
        )
        var list: [CpdailyHistoryItem] = history
        list.insert(entry, at: 0)
        history = CpdailyStore.trimmed(list)
        store.saveHistory(history)
    }

    func clearHistory() {
        history = []
        store.saveHistory([])
    }

    // MARK: - 配置

    func saveConfig(_ value: CpdailyConfig) {
        let error: String? = CpdailyWindows.shared.validate(text: value.timeWindow)
        if let text: String = error {
            fail(text)
            return
        }
        config = value
        store.saveConfig(value)
        client = CpdailyClient(http: http, configuredBase: value.baseUrl)
        baseUrlInUse = client.currentBase
        notice("设置已保存")
        Task { await scheduleReminderIfNeeded() }
    }

    func runCryptoSelfTest() {
        let result: CpdailyCryptoTool.SelfTestResult = CpdailyCryptoTool.selfTest()
        cryptoReport = result.lines
        if result.passed {
            notice("加密自检全部通过")
        } else {
            fail("加密自检失败，请把下面的结果发给开发者")
        }
    }

    // MARK: - 提醒开关

    func enableReminder(_ enabled: Bool) async {
        if !enabled {
            var value: CpdailyConfig = config
            value.notifyEnabled = false
            config = value
            store.saveConfig(value)
            CpdailySchedule.cancelReminders()
            notice("已关闭本地提醒")
            return
        }
        let granted: Bool = await CpdailySchedule.requestAuthorization()
        var value: CpdailyConfig = config
        value.notifyEnabled = granted
        config = value
        store.saveConfig(value)
        if granted {
            let windows: [CpdailyWindow] = CpdailyShared.effectiveWindows(value.timeWindow)
            let next: Date? = CpdailySchedule.nextWindowStart(windows: windows, now: Date())
            await CpdailySchedule.scheduleWindowReminder(nextStart: next)
            notice("已开启本地提醒")
        } else {
            fail("没有通知权限，请在系统设置里允许通知")
        }
    }
}

/// 静态说明文本（界面里"关于加密"的一段）。
enum CpdailyMode {
    static func describeKeys() -> [String] {
        let proto: CpdailyProto = CpdailyShared.proto
        return [
            "签到 bodyString：AES-128-CBC/PKCS7，key=" + proto.attAesKeyHex(),
            "短信 a 字段：AES-128-CBC/PKCS7，key=" + proto.smsAesKeyHex(),
            "Cpdaily-Extension：DES-CBC/PKCS5，key=" + proto.attDesKeyHex(),
            "CpdailyInfo：DES-CBC/PKCS5，key=" + proto.cpdInfoDesKeyHex(),
            "sessiontoken 头：DES-CBC/PKCS5，key=" + proto.smsDesKeyHex(),
            "IV：AES " + proto.attAesIvHex() + "，DES " + proto.desIvHex()
        ]
    }
}
