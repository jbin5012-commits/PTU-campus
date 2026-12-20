//
//  ChaoxingService.swift
//  PTUCampus
//
//  学习通模块的门面：登录态、同步结果、导入学习页。
//
//  与 JwService 同一套结构：@MainActor + @Published，视图直接读；
//  解析在共享层（ChaoxingParser），本类只负责调度和状态。
//
//  导入钩子 `studySink`：同步成功后把结果交给 AppStore 合并进「学习」页，
//  返回一句摘要。这样本模块不需要在编译期依赖 AppStore 的具体类型。
//

import Foundation
import Combine

@MainActor
final class ChaoxingService: ObservableObject {

    /// 同步结果落地钩子，返回给用户看的摘要。
    typealias StudySink = (ChaoxingSyncOutcome) -> String
    /// 退出登录时清掉「学习」页里同步进来的条目。
    typealias ClearSink = () -> Void

    // MARK: - 已发布状态

    @Published private(set) var isSignedIn: Bool = false
    @Published private(set) var isLoading: Bool = false
    @Published private(set) var stage: String = ""
    @Published private(set) var error: String = ""
    @Published var notice: String = ""

    /// 登录表单。
    @Published var fid: String = ""
    @Published var account: String = ""
    @Published var password: String = ""

    /// 最近一次同步的明细。
    @Published private(set) var courses: [CxCourseItem] = []
    @Published private(set) var assignments: [CxAssignmentItem] = []
    @Published private(set) var exams: [CxExamItem] = []
    @Published private(set) var lastSyncAt: Date? = nil
    @Published private(set) var lastErrors: [String] = []
    @Published private(set) var lastSummary: String = ""

    // MARK: - 内部

    private let client: ChaoxingClient
    private let studySink: StudySink?
    private let clearSink: ClearSink?

    private let defaults: UserDefaults
    private let lastSyncKey = "cx.lastSync"
    private let courseCountKey = "cx.courseCount"

    init(
        studySink: StudySink? = nil,
        clearSink: ClearSink? = nil,
        defaults: UserDefaults = .standard
    ) {
        self.studySink = studySink
        self.clearSink = clearSink
        self.defaults = defaults
        self.client = ChaoxingClient()
        self.fid = ChaoxingKeychain.fid
        self.account = ChaoxingKeychain.account
        self.password = ""
        self.isSignedIn = client.hasCookies
        let savedSync = defaults.double(forKey: lastSyncKey)
        if savedSync > 0 {
            self.lastSyncAt = Date(timeIntervalSince1970: savedSync)
        }
    }

    var savedPassword: String { ChaoxingKeychain.password }

    /// 有会话或存了密码，就可以在页面里点「同步」。
    var canSync: Bool { isSignedIn || !savedPassword.isEmpty }

    // MARK: - 登录

    func login() async {
        let schoolId = fid.trimmingCharacters(in: .whitespaces)
        let name = account.trimmingCharacters(in: .whitespaces)
        let secret = password
        guard !schoolId.isEmpty, !name.isEmpty, !secret.isEmpty else {
            error = "学校 ID、账号、密码都要填"
            return
        }
        isLoading = true
        stage = "正在登录学习通…"
        error = ""
        notice = ""
        let result = await client.login(fid: schoolId, user: name, password: secret)
        if !result.ok {
            isLoading = false
            stage = ""
            error = result.message
            return
        }
        ChaoxingKeychain.fid = schoolId
        ChaoxingKeychain.account = name
        ChaoxingKeychain.password = secret
        password = ""
        isSignedIn = true
        stage = "登录成功，正在同步课程与作业…"
        await sync(allowRelogin: false)
    }

    // MARK: - 同步

    func sync(allowRelogin: Bool = true) async {
        guard canSync else {
            error = "还没有登录学习通"
            return
        }
        isLoading = true
        stage = "正在同步学习通作业与考试…"
        error = ""
        var outcome = await client.sync()

        // 会话过期兜底：本机存了密码就自动重登一次再同步（网页模式导入的会话没有密码，跳过）。
        if !outcome.ok, allowRelogin {
            let savedFid = ChaoxingKeychain.fid
            let savedUser = ChaoxingKeychain.account
            let savedPwd = ChaoxingKeychain.password
            if !savedFid.isEmpty, !savedUser.isEmpty, !savedPwd.isEmpty {
                stage = "会话已过期，正在重新登录…"
                let relogin = await client.login(fid: savedFid, user: savedUser, password: savedPwd)
                if relogin.ok {
                    outcome = await client.sync()
                } else {
                    outcome.errors = [relogin.message]
                }
            }
        }

        if !outcome.ok {
            isLoading = false
            stage = ""
            // 网络抖动不该把用户踢下线：只有「会话失效」才翻转登录态。
            if outcome.errors.contains(where: { $0.contains("会话") }) {
                isSignedIn = false
            }
            error = outcome.errors.first ?? "同步失败"
            return
        }

        isSignedIn = true
        courses = outcome.courses
        assignments = outcome.assignments
        exams = outcome.exams
        lastSyncAt = outcome.syncedAt
        lastErrors = outcome.errors
        isLoading = false
        stage = ""
        defaults.set(outcome.syncedAt.timeIntervalSince1970, forKey: lastSyncKey)
        defaults.set(outcome.courses.count, forKey: courseCountKey)

        let pending = outcome.pendingCount
        let merged = studySink?(outcome) ?? ""
        lastSummary = merged.isEmpty
            ? "\(outcome.courses.count) 门课程 · 待做 \(pending) 项"
            : merged
        var message = "学习通同步完成：\(outcome.courses.count) 门课程，待做 \(pending) 项 / 已交 \(outcome.assignments.count - pending) 项"
        if !outcome.errors.isEmpty {
            message += "（部分课程读取失败）"
        }
        notice = message
    }

    /// 只刷新课程列表，失败不影响已登录状态。
    func loadCourses() async {
        guard isSignedIn else { return }
        let list = await client.courses()
        if !list.isEmpty {
            courses = list
            defaults.set(list.count, forKey: courseCountKey)
        }
    }

    // MARK: - 网页模式 / 退出

    /// WebView 登录成功后把 cookie 串交给手机接口客户端。
    func importWebSession(cookieHeader: String) {
        guard !cookieHeader.isEmpty else { return }
        client.importCookieHeader(cookieHeader)
        isSignedIn = true
        notice = "已接管网页登录会话，可以点「同步作业 / 考试」"
    }

    func logout() {
        client.logout()
        ChaoxingKeychain.clearPassword()
        clearSink?()
        isSignedIn = false
        courses = []
        assignments = []
        exams = []
        lastErrors = []
        lastSummary = ""
        lastSyncAt = nil
        defaults.removeObject(forKey: lastSyncKey)
        defaults.removeObject(forKey: courseCountKey)
        notice = "已退出学习通，已同步的作业/考试会从「学习」页移除"
    }

    /// 方便界面展示：距上次同步多久。
    var lastSyncText: String {
        guard let date = lastSyncAt else { return "还没同步过" }
        return "上次同步 " + Fmt.dateTime.string(from: date)
    }

    var pendingAssignments: [CxAssignmentItem] {
        assignments
            .filter { !$0.submitted }
            .sorted { lhs, rhs in
                let l = lhs.dueAt == 0 ? Int64.max : lhs.dueAt
                let r = rhs.dueAt == 0 ? Int64.max : rhs.dueAt
                return l < r
            }
    }

    var submittedCount: Int { assignments.filter { $0.submitted }.count }
}
