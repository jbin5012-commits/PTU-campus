//
//  JwService.swift
//  PTUCampus
//
//  教务系统服务的门面：登录态、成绩、考试、课表抓取与导入。
//
//  对外只有这一个类型：`JwService`。
//   - `@MainActor`：所有状态都在主线程改，视图直接读；
//   - `@Published`：isLoading / error / grades / exams / …，SwiftUI 订阅后自动刷新；
//   - async 方法：login / loadGrades / loadExams / loadTimetable / logout / syncAll。
//
//  解析全部交给 KMP（JwBridge → JwParse），本文件只负责「发请求 + 存结果 + 控状态」。
//

import Foundation
import Combine

@MainActor
final class JwService: ObservableObject {

    // MARK: - 依赖注入点

    /// 课表导入落地钩子。
    ///
    /// 为什么用闭包而不是直接依赖 `AppStore`：AppStore 属于别人的文件，
    /// 本模块不应该在编译期强绑它的具体类型；lead 集成时只需要在 `JwView` 里传入
    /// `store.importTimetable`，就能把课程写进本地课程表。
    /// 参数是已经序列化好的 JSON 文本（`TimetableImport` 吃的格式），
    /// 返回 `(added, errors)`。
    typealias TimetableSink = (String) -> (added: Int, errors: [String])

    private let timetableSink: TimetableSink?

    // MARK: - 已发布状态

    /// 是否已登录（持有 /jwglxt 的 JSESSIONID）。
    @Published private(set) var isSignedIn: Bool = false

    /// 全局忙碌标志：登录 / 同步 / 刷新任一进行中都为 true。
    @Published private(set) var isLoading: Bool = false

    /// 当前正在做的事（"正在查询成绩…" 之类），界面直接显示。
    @Published private(set) var stage: String = ""

    /// 最近一次错误文案；成功操作会清空。
    @Published private(set) var error: String = ""

    /// 最近一次成功操作的提示（成功 3 秒后由界面清掉）。
    @Published var notice: String = ""

    /// 成绩（按学期分组的当前学期结果）。
    @Published private(set) var grades: [JwGrade] = []
    @Published private(set) var gradeSummary: JwGradeSummary = JwGradeSummary.empty
    @Published private(set) var gradesUpdatedAt: Date? = nil

    /// 考试（教务返回的原始顺序；展示前用 `upcomingExams` / `pastExams`）。
    @Published private(set) var exams: [JwExam] = []
    @Published private(set) var examsUpdatedAt: Date? = nil

    /// 课表快照。
    @Published private(set) var timetable: JwTimetableSnapshot = JwTimetableSnapshot()

    /// 学生信息（姓名 + 班级/专业/学期串）。
    @Published private(set) var student: JwStudentIdentity = JwStudentIdentity.empty

    /// 学号（从 Keychain 读；登录成功后回填）。
    @Published var account: String = ""

    /// 密码（只在内存里，用于「记住密码」开关；不会写 UserDefaults）。
    @Published var password: String = ""

    /// 记住密码（决定密码是否留在 Keychain）。
    @Published var rememberPassword: Bool = true

    /// 当前选择的学期。
    @Published var semester: JwSemester = JwSemester.current()

    /// 可选学期列表。
    @Published private(set) var semesters: [JwSemester] = []

    /// 上次同步时间。
    @Published private(set) var lastSyncAt: Date? = nil

    /// 课表导入的最近一次结果（给界面显示「已导入 N 门」）。
    @Published private(set) var lastImportMessage: String = ""

    /// 实践课/网络课门数（同步后写入，用于登录卡片摘要）。
    @Published private(set) var practiceCount: Int = 0

    /// 账号密码登录当前是否可用（取决于 SM2 实现）。界面据此决定默认提示。
    var canLoginWithPassword: Bool {
        return JwCrypto.canEncryptCredentials
    }

    // MARK: - 内部依赖

    private let jar: JwCookieJar
    private let http: JwHttpClient
    private let login: JwLoginClient

    // MARK: - 初始化

    /// - Parameter timetableSink: 课表导入钩子；不需要写本地课程表时传 nil。
    init(timetableSink: TimetableSink? = nil) {
        self.timetableSink = timetableSink
        let jar = JwCookieJar()
        self.jar = jar
        self.http = JwHttpClient(jar: jar)
        self.login = JwLoginClient(http: http)

        let saved = JwKeychain.loadAccount()
        self.account = saved.user
        self.password = saved.password
        self.rememberPassword = saved.remember
        self.isSignedIn = jar.hasSession
        self.student = JwStudentIdentity(
            name: JwKeychain.loadStudentName(),
            classInfo: JwKeychain.loadClassInfo()
        )
        self.semesters = JwBridge.semesters()

        let savedXnm = JwPrefs.lastXnm
        let savedXqm = JwPrefs.lastXqm
        if !savedXnm.isEmpty && !savedXqm.isEmpty {
            let label = JwSemester(xnm: savedXnm, xqm: savedXqm, label: "").label
            self.semester = JwSemester(xnm: savedXnm, xqm: savedXqm, label: label)
        }
        let lastSync = JwPrefs.lastSync
        if lastSync > 0 {
            self.lastSyncAt = Date(timeIntervalSince1970: lastSync)
        }
        self.practiceCount = JwPrefs.practiceCount

        restoreCachedGrades()
        restoreCachedExams()
    }

    private func restoreCachedGrades() {
        let json = JwPrefs.lastGradesJSON
        if json.isEmpty { return }
        let parsed = JwBridge.grades(from: json)
        if parsed.rows.isEmpty { return }
        self.grades = JwBridge.sortGradesDescending(parsed.rows)
        self.gradeSummary = JwGradeSummary.summarize(parsed.rows)
        let stamp = JwPrefs.double("gradesUpdatedAt")
        if stamp > 0 {
            self.gradesUpdatedAt = Date(timeIntervalSince1970: stamp)
        }
    }

    private func restoreCachedExams() {
        let json = JwPrefs.lastExamsJSON
        if json.isEmpty { return }
        let rows = JwBridge.exams(from: json)
        if rows.isEmpty { return }
        self.exams = JwBridge.sortExams(rows)
        let stamp = JwPrefs.double("examsUpdatedAt")
        if stamp > 0 {
            self.examsUpdatedAt = Date(timeIntervalSince1970: stamp)
        }
    }

    // MARK: - 派生状态

    /// 未开考的考试（按时间升序）。
    var upcomingExams: [JwExam] {
        let split = JwBridge.splitExams(self.exams, now: Date())
        return split.upcoming
    }

    /// 已结束的考试（按时间升序）。
    var pastExams: [JwExam] {
        let split = JwBridge.splitExams(self.exams, now: Date())
        return split.past
    }

    /// 课表整理后的导入计划（视图里预览「将导入 N 条」）。
    var importPlan: JwImportPlan {
        return JwBridge.importPlan(from: timetable)
    }

    /// 按星期分组的课程（课表 Tab 用）。
    func courses(onWeekday weekday: Int) -> [JwCourseRowKt] {
        return timetable.courses.filter { $0.weekday == weekday }
    }

    // MARK: - 登出

    /// 退出教务登录并清掉会话（保留已同步的成绩/考试缓存，界面可自行决定是否清空）。
    func logout() {
        jar.clear()
        isSignedIn = false
        error = ""
        stage = ""
        notice = "已退出教务登录"
    }

    /// 连缓存一起清（界面上的「移除已同步数据」）。
    func clearCachedData() {
        grades = []
        gradeSummary = JwGradeSummary.empty
        gradesUpdatedAt = nil
        exams = []
        examsUpdatedAt = nil
        timetable = JwTimetableSnapshot()
        practiceCount = 0
        JwPrefs.lastGradesJSON = ""
        JwPrefs.lastExamsJSON = ""
        JwPrefs.practiceCount = 0
    }

    // MARK: - 登录

    /// 用账号密码登录（当前需要 SM2，见 JwCrypto）。
    ///
    /// 成功后立刻同步课表与考试，与 Android「登录并同步课表与考试」一致。
    func loginWithPassword() async {
        if isLoading { return }
        let user = account.trimmingCharacters(in: .whitespacesAndNewlines)
        if user.isEmpty || password.isEmpty {
            error = "学号和密码都要填"
            return
        }
        isLoading = true
        error = ""
        notice = ""
        stage = JwLoginStage.sso.text
        defer {
            isLoading = false
            stage = ""
        }
        // 阶段回调来自 JwLoginClient（同步闭包）。login() 的 async 方法体在 MainActor 上执行，
        // 但闭包本身没有标注隔离，所以这里显式用 `Task { @MainActor in }` 转一次，
        // 宁可多一次派发，也不依赖 Swift 5 的闭包继承推断。
        let result = await login.login(user: user, password: password) { [weak self] next in
            guard let self = self else { return }
            let text = next.text
            Task { @MainActor in
                self.stage = text
            }
        }
        if !result.ok {
            error = result.message
            return
        }
        finishLogin(user: user)
        await syncAll()
    }

    /// 用网页登录（WKWebView）拿到的 Cookie 建立会话。
    func loginWithCookies(_ cookies: [(name: String, value: String, domain: String, path: String)]) async {
        if isLoading { return }
        isLoading = true
        error = ""
        notice = ""
        stage = "接入网页登录的会话…"
        defer {
            isLoading = false
            stage = ""
        }
        let result = login.adopt(cookies: cookies)
        if !result.ok {
            error = result.message
            return
        }
        finishLogin(user: account.trimmingCharacters(in: .whitespacesAndNewlines))
        await syncAll()
    }

    private func finishLogin(user: String) {
        isSignedIn = jar.hasSession
        let trimmed = user.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty {
            account = trimmed
            JwKeychain.saveAccount(user: trimmed, password: password, remember: rememberPassword)
        }
        JwPrefs.lastXnm = semester.xnm
        JwPrefs.lastXqm = semester.xqm
        notice = "已登录教务系统"
    }

    /// 更新「记住密码」：关掉时立刻从 Keychain 删掉密码。
    func setRememberPassword(_ value: Bool) {
        rememberPassword = value
        JwKeychain.saveAccount(user: account, password: value ? password : "", remember: value)
    }

    // MARK: - 同步

    /// 依次同步课表 + 考试 + 成绩。任一步失败只记录错误，不中断后续步骤。
    func syncAll() async {
        if !isSignedIn {
            error = "还没有登录教务系统"
            return
        }
        if isLoading {
            return
        }
        isLoading = true
        error = ""
        defer {
            isLoading = false
            stage = ""
        }
        var failures: [String] = []

        stage = "正在同步课表…"
        if !(await fetchAndImportTimetable(quiet: true)) {
            failures.append("课表")
        }
        stage = "正在同步考试…"
        if !(await fetchExams(quiet: true)) {
            failures.append("考试")
        }
        stage = "正在同步成绩…"
        if !(await fetchGrades(quiet: true)) {
            failures.append("成绩")
        }

        if failures.isEmpty {
            lastSyncAt = Date()
            JwPrefs.lastSync = Date().timeIntervalSince1970
            JwPrefs.practiceCount = practiceCount
            notice = "同步完成"
        } else {
            error = "同步「\(failures.joined(separator: "、"))」失败"
        }
    }

    // MARK: - 成绩

    /// 查询当前学期成绩。
    @discardableResult
    func loadGrades() async -> Bool {
        if beforeFetch(message: "正在查询成绩…") == false {
            return false
        }
        defer { endFetch() }
        return await fetchGrades(quiet: false)
    }

    private func fetchGrades(quiet: Bool) async -> Bool {
        do {
            let text = try await http.postJwForm(
                JwEndpoints.jwBase + "/cjcx/cjcx_cxXsgrcj.html?doType=query&gnmkdm=N305005",
                pairs: JwServiceImpl.gradePairs(xnm: semester.xnm, xqm: semester.xqm),
                referer: JwEndpoints.jwBase + "/cjcx/cjcx_cxDgXscj.html?gnmkdm=N305005"
            )
            let parsed = JwBridge.grades(from: text)
            grades = JwBridge.sortGradesDescending(parsed.rows)
            gradeSummary = JwGradeSummary.summarize(parsed.rows)
            if parsed.rows.isEmpty {
                gradesUpdatedAt = Date()
                if !quiet {
                    notice = "该学期暂无成绩，或成绩尚未公布"
                }
            } else {
                gradesUpdatedAt = Date()
                JwPrefs.lastGradesJSON = text
                JwPrefs.lastGradesTerm = semester.label
                if let stamp = gradesUpdatedAt {
                    JwPrefs.setDouble("gradesUpdatedAt", stamp.timeIntervalSince1970)
                }
                if !quiet {
                    notice = "已更新 \(parsed.rows.count) 门成绩"
                }
            }
            return true
        } catch {
            if !quiet {
                self.error = JwServiceImpl.describe(error)
            }
            return false
        }
    }

    // MARK: - 考试

    @discardableResult
    func loadExams() async -> Bool {
        if beforeFetch(message: "正在查询考试…") == false {
            return false
        }
        defer { endFetch() }
        return await fetchExams(quiet: false)
    }

    private func fetchExams(quiet: Bool) async -> Bool {
        do {
            let text = try await http.postJwForm(
                JwEndpoints.jwBase + "/kwgl/kscx_cxXsksxxIndex.html?doType=query",
                pairs: JwServiceImpl.examPairs(xnm: semester.xnm, xqm: semester.xqm),
                referer: JwEndpoints.jwBase + "/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105"
            )
            let rows = JwBridge.exams(from: text)
            exams = JwBridge.sortExams(rows)
            examsUpdatedAt = Date()
            JwPrefs.lastExamsJSON = text
            if let stamp = examsUpdatedAt {
                JwPrefs.setDouble("examsUpdatedAt", stamp.timeIntervalSince1970)
            }
            if !quiet {
                notice = rows.isEmpty ? "该学期暂无考试安排" : "已更新 \(rows.count) 场考试"
            }
            return true
        } catch {
            if !quiet {
                self.error = JwServiceImpl.describe(error)
            }
            return false
        }
    }

    // MARK: - 课表

    /// 抓课表 + 导入本地课程表。
    @discardableResult
    func loadTimetable(importAfterFetch: Bool = true) async -> Bool {
        if beforeFetch(message: "正在抓取课表…") == false {
            return false
        }
        defer { endFetch() }
        let ok = await fetchAndImportTimetable(quiet: false, forceImport: importAfterFetch)
        return ok
    }

    /// 只抓取不导入（预览用）。
    func fetchTimetablePreview() async {
        if beforeFetch(message: "正在抓取课表…") == false {
            return
        }
        defer { endFetch() }
        do {
            let text = try await http.postJwForm(
                JwEndpoints.jwBase + "/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151",
                pairs: JwServiceImpl.timetablePairs(xnm: semester.xnm, xqm: semester.xqm),
                referer: JwEndpoints.jwBase + "/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151"
            )
            var snapshot = JwBridge.timetable(from: text)
            if !snapshot.hasKbList && snapshot.courses.isEmpty {
                // 响应里根本没有 kbList：多半是会话失效后返回了登录页（已在 postJwForm 拦过），
                // 或者学期参数不对。与 Android 一样按「本学期没课」处理，但给个提示。
                notice = "教务没有返回课表数据（可能是学期不对或本学期无课）"
            }
            if let identity = JwBridge.studentInfo(from: text) {
                if !identity.name.isEmpty || !identity.classInfo.isEmpty {
                    student = identity
                    JwKeychain.saveStudentName(identity.name)
                    JwKeychain.saveClassInfo(identity.classInfo)
                }
            }
            practiceCount = snapshot.practice.count
            JwPrefs.practiceCount = practiceCount
            snapshot = JwServiceImpl.clamp(snapshot)
            timetable = snapshot
            lastImportMessage = "抓取到 \(snapshot.courses.count) 个课表条目"
        } catch {
            self.error = JwServiceImpl.describe(error)
        }
    }

    /// 把当前已抓到的课表写进本地课程表。
    @discardableResult
    func importCurrentTimetable() -> Bool {
        guard let sink = timetableSink else {
            error = "课程表导入未接入（缺少 AppStore 注入）"
            return false
        }
        let plan = JwBridge.importPlan(from: timetable)
        if plan.lessons.isEmpty {
            error = "没有可导入的课表条目"
            return false
        }
        let text = JwBridge.timetableJSON(from: plan)
        let result = sink(text)
        if result.added > 0 {
            var message = "已导入 \(result.added) 门课程"
            if !result.errors.isEmpty {
                message += "，另有 \(result.errors.count) 条问题"
            }
            lastImportMessage = message
            notice = message
            return true
        }
        error = result.errors.first ?? "没有识别到课程"
        return false
    }

    private func fetchAndImportTimetable(quiet: Bool, forceImport: Bool = true) async -> Bool {
        do {
            let text = try await http.postJwForm(
                JwEndpoints.jwBase + "/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151",
                pairs: JwServiceImpl.timetablePairs(xnm: semester.xnm, xqm: semester.xqm),
                referer: JwEndpoints.jwBase + "/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151"
            )
            var snapshot = JwBridge.timetable(from: text)
            if let identity = JwBridge.studentInfo(from: text) {
                if !identity.name.isEmpty || !identity.classInfo.isEmpty {
                    student = identity
                    JwKeychain.saveStudentName(identity.name)
                    JwKeychain.saveClassInfo(identity.classInfo)
                }
            }
            snapshot = JwServiceImpl.clamp(snapshot)
            timetable = snapshot
            practiceCount = snapshot.practice.count
            JwPrefs.practiceCount = practiceCount

            if snapshot.isEmpty {
                if !quiet {
                    notice = "教务没有返回可导入的课表条目"
                }
                return true
            }
            if forceImport && timetableSink != nil {
                let imported = importCurrentTimetable()
                if !imported && !quiet {
                    return false
                }
            } else if !quiet {
                notice = "抓取到 \(snapshot.courses.count) 个课表条目（未导入）"
            }
            return true
        } catch {
            if !quiet {
                self.error = JwServiceImpl.describe(error)
            }
            return false
        }
    }

    // MARK: - 通用

    /// 进入一次异步抓取前的公共检查。
    private func beforeFetch(message: String) -> Bool {
        if isLoading {
            return false
        }
        if !isSignedIn && !jar.hasSession {
            error = "教务会话已失效，请重新登录"
            return false
        }
        isLoading = true
        error = ""
        stage = message
        return true
    }

    private func endFetch() {
        isLoading = false
        stage = ""
        jar.flush()
    }

    /// 切换学期（会清空当前结果，由调用方决定是否立即重新查询）。
    func selectSemester(_ value: JwSemester) {
        semester = value
        JwPrefs.lastXnm = value.xnm
        JwPrefs.lastXqm = value.xqm
        grades = []
        gradeSummary = JwGradeSummary.empty
    }

    /// 会话探测：与 Android `sessionAlive()` 同口径——拿一次考试查询，
    /// 返回体不是 HTML 说明还有效。网络异常按「暂时失败」处理，不判为过期。
    func probeSession() async {
        if !jar.hasSession {
            isSignedIn = false
            return
        }
        do {
            _ = try await http.postJwForm(
                JwEndpoints.jwBase + "/kwgl/kscx_cxXsksxxIndex.html?doType=query",
                pairs: JwServiceImpl.examPairs(xnm: semester.xnm, xqm: semester.xqm),
                referer: JwEndpoints.jwBase + "/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105"
            )
            isSignedIn = true
        } catch let httpError as JwHttpError {
            if case .sessionExpired = httpError {
                isSignedIn = false
                error = "教务会话已过期，请重新登录"
            }
        } catch {
            // 网络问题：保持登录态
        }
    }

    /// 清理错误与提示（界面 dismiss 时调用）。
    func clearMessages() {
        error = ""
        notice = ""
    }
}
