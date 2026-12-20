//
//  ChaoxingClient.swift
//  PTUCampus
//
//  学习通（超星）客户端：登录 / 会话校验 / 课程 / 作业 / 考试同步。
//
//  对照 Android `app/.../net/ChaoxingClient.kt`：
//   - 登录：先 GET 登录页拿 JSESSIONID，再 POST fanyalogin（账号密码 AES-128-CBC 加密），
//     然后 GET passport2 的 api/cookies 把会话同步到业务域，最后用受保护页确认会话有效。
//   - 同步：课程列表 → 每门课并发拉 workList / examList → 未提交作业的详情页补真实截止时间
//     （每门课最多 16 个，本地缓存 400 条）。
//  解析全部交给共享层 `ChaoxingParser`（与 Android 同一份正则与时间逻辑），
//  本文件只负责「发请求 + 并发调度 + 兜底重登」。
//

import Foundation
import Shared

final class ChaoxingClient {

    private let http: ChaoxingHTTP
    private let deadlineCache: ChaoxingDeadlineCache

    /// 单门课最多补取多少个详情页（与 Android 的 MAX_DETAIL_FETCH 一致）。
    private let maxDetailPerCourse = 16
    /// 并发上限：Android 用 6 线程池，这里同样 6。
    private let concurrency = 6

    private(set) var lastElapsedMs: Int = 0
    private(set) var lastDetailFetched: Int = 0
    private(set) var lastDetailCached: Int = 0

    init(jar: ChaoxingCookieJar = ChaoxingCookieJar(), deadlineCache: ChaoxingDeadlineCache = ChaoxingDeadlineCache()) {
        self.http = ChaoxingHTTP(jar: jar)
        self.deadlineCache = deadlineCache
    }

    var hasCookies: Bool { http.jar.hasCookies }

    func logout() {
        http.jar.clear()
        deadlineCache.clear()
    }

    // MARK: - 会话

    /// 网页模式兜底：WebView 登录成功后把 `document.cookie` 串导进来。
    func importCookieHeader(_ header: String) {
        guard !header.isEmpty else { return }
        var cookies: [ChaoxingCookie] = []
        for part in header.split(separator: ";") {
            let text = part.trimmingCharacters(in: .whitespaces)
            guard let eq = text.firstIndex(of: "=") else { continue }
            let name = String(text[text.startIndex..<eq]).trimmingCharacters(in: .whitespaces)
            let value = String(text[text.index(after: eq)...]).trimmingCharacters(in: .whitespaces)
            guard !name.isEmpty else { continue }
            cookies.append(ChaoxingCookie(name: name, value: value, domain: ".chaoxing.com", path: "/", expiresAt: 0))
        }
        http.jar.merge(cookies)
    }

    /// 用 mooc1-api 的受保护页面判断会话是否仍然有效。
    /// 未登录会 302 到 passport2；登录后跳到个人空间 / 课程页。
    func sessionValid() async -> Bool {
        guard let response = try? await http.get(ChaoxingEndpoints.shared.sessionProbe()) else {
            return false
        }
        if response.isSuccess {
            // 跟随重定向后的落点：仍在 passport2 说明没登录。
            return response.finalURL.host != "passport2.chaoxing.com"
        }
        return false
    }

    // MARK: - 登录

    func login(fid: String, user: String, password: String) async -> ChaoxingLoginResult {
        let schoolId = fid.trimmingCharacters(in: .whitespaces)
        let account = user.trimmingCharacters(in: .whitespaces)
        guard !schoolId.isEmpty, !account.isEmpty, !password.isEmpty else {
            return ChaoxingLoginResult(ok: false, message: "学校 ID、账号、密码都要填")
        }
        let loginPage = ChaoxingEndpoints.shared.loginPage(fid: schoolId)
        // ① 先取登录页，拿 JSESSIONID / route，服务端按会话校验表单来源。
        _ = try? await http.get(loginPage)

        guard let unameEnc = ChaoxingCrypto.shared.encryptLoginField(plain: account),
              let pwdEnc = ChaoxingCrypto.shared.encryptLoginField(plain: password) else {
            return ChaoxingLoginResult(ok: false, message: "登录参数加密失败")
        }
        let pairs: [(String, String)] = [
            ("fid", schoolId),
            ("uname", unameEnc),
            ("password", pwdEnc),
            ("refer", "https%3A%2F%2Fi.chaoxing.com"),
            ("t", "true"),
            ("forbidotherlogin", "0"),
            ("validate", ""),
            ("doubleFactorLogin", "0"),
            ("independentId", "0"),
            ("independentNameId", "0"),
        ]
        var headers: [String: String] = [:]
        headers["Referer"] = loginPage
        headers["Origin"] = "https://passport2.chaoxing.com"
        headers["X-Requested-With"] = "XMLHttpRequest"

        let response: ChaoxingResponse
        do {
            response = try await http.postForm(ChaoxingEndpoints.shared.fanyalogin(), pairs: pairs, headers: headers)
        } catch {
            return ChaoxingLoginResult(ok: false, message: error.localizedDescription)
        }
        guard let object = try? JSONSerialization.jsonObject(with: Data(response.body.utf8)) as? [String: Any] else {
            let preview = String(response.body.prefix(80))
            return ChaoxingLoginResult(ok: false, message: "登录接口返回异常：\(preview)")
        }
        let ok = ChaoxingClient.isTruthy(object["status"])
        guard ok else {
            var message = (object["msg2"] as? String) ?? ""
            if message.isEmpty { message = (object["msg"] as? String) ?? "" }
            if message.isEmpty { message = "账号或密码错误" }
            return ChaoxingLoginResult(ok: false, message: message)
        }
        // ③ 把 passport2 的会话同步到各业务域（部分账号返回「无访问权限」，不阻断登录）。
        _ = try? await http.get(ChaoxingEndpoints.shared.cookies(fid: schoolId))
        // ④ 确认会话真的可用：拿不到有效会话就明确报错，而不是假装登录成功。
        if !(await sessionValid()) {
            return ChaoxingLoginResult(
                ok: false,
                message: "登录响应成功，但会话未生效（学校可能要求验证码或单点登录，请用网页模式）"
            )
        }
        return ChaoxingLoginResult(ok: true, message: "登录成功")
    }

    /// 学习通的 status 可能是 true / "true" / 1。
    static func isTruthy(_ value: Any?) -> Bool {
        if let bool = value as? Bool { return bool }
        if let number = value as? NSNumber { return number.intValue != 0 }
        if let text = value as? String {
            let lower = text.lowercased()
            return lower == "true" || lower == "1"
        }
        return false
    }

    // MARK: - 课程

    func courses() async -> [CxCourseItem] {
        let primary = (try? await http.get(ChaoxingEndpoints.shared.courseList()))?.body ?? ""
        let parsed = ChaoxingParser.shared.parseCourses(html: primary).map(ChaoxingClient.mapCourse)
        if !parsed.isEmpty { return parsed }
        let fallback = (try? await http.get(ChaoxingEndpoints.shared.courseListFallback()))?.body ?? ""
        return ChaoxingParser.shared.parseCourses(html: fallback).map(ChaoxingClient.mapCourse)
    }

    // MARK: - 同步

    func sync(maxCourses: Int = 24) async -> ChaoxingSyncOutcome {
        let started = Date()
        lastDetailFetched = 0
        lastDetailCached = 0
        if !(await sessionValid()) {
            return ChaoxingSyncOutcome(ok: false, errors: ["会话未登录或已过期"], syncedAt: Date())
        }
        var errors: [String] = []
        let courses = await self.courses()
        let targets = Array(courses.prefix(maxCourses))
        if targets.isEmpty {
            var outcome = ChaoxingSyncOutcome(ok: true, syncedAt: Date())
            outcome.errors = errors.isEmpty ? ["没有读到课程"] : errors
            outcome.elapsedMs = Int(Date().timeIntervalSince(started) * 1000)
            return outcome
        }

        // ① 所有课程的作业 / 考试列表并发抓取（单课程失败只记错误，不影响其它课程）。
        let workResults = await mapConcurrently(targets, limit: concurrency) { course -> (CxCourseItem, String) in
            let response = try? await self.http.get(
                ChaoxingEndpoints.shared.workList(courseId: course.courseId, classId: course.classId)
            )
            return (course, response?.body ?? "")
        }
        let examResults = await mapConcurrently(targets, limit: concurrency) { course -> (CxCourseItem, String) in
            let response = try? await self.http.get(
                ChaoxingEndpoints.shared.examList(courseId: course.courseId, classId: course.classId)
            )
            return (course, response?.body ?? "")
        }

        var assignments: [CxAssignmentItem] = []
        var pendingDetails: [(index: Int, courseId: String, path: String)] = []
        var perCourseCount: [String: Int] = [:]

        for (course, text) in workResults {
            if text.isEmpty {
                errors.append("\(course.displayName)：作业读取失败")
                continue
            }
            let parsed = ChaoxingParser.shared.parseAssignments(text: text, subject: course.displayName)
                .map(ChaoxingClient.mapAssignment)
            for item in parsed {
                guard !item.submitted, !item.detailPath.isEmpty else {
                    assignments.append(item)
                    continue
                }
                let key = ChaoxingClient.cacheKey(courseId: course.courseId, path: item.detailPath)
                if let hit = deadlineCache.get(key), hit > 0 {
                    var withDue = item
                    withDue.dueAt = hit
                    assignments.append(withDue)
                    lastDetailCached += 1
                    continue
                }
                let used = perCourseCount[course.courseId, default: 0]
                guard used < maxDetailPerCourse else {
                    assignments.append(item)
                    continue
                }
                perCourseCount[course.courseId] = used + 1
                assignments.append(item)
                pendingDetails.append((assignments.count - 1, course.courseId, item.detailPath))
            }
        }

        // ② 未提交作业：并发进详情页取真实截止时间（命中缓存的不发请求）。
        if !pendingDetails.isEmpty {
            let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
            let jobs = pendingDetails
            let results = await mapConcurrently(pendingDetails, limit: concurrency) { job -> (Int, Int64) in
                let url = ChaoxingEndpoints.shared.detailUrl(detailPath: job.path)
                let response = try? await self.http.get(url)
                guard let html = response?.body else { return (job.index, 0) }
                let due = ChaoxingParser.shared.parseWorkDeadline(html: html, nowMillis: nowMs)
                return (job.index, due)
            }
            for (index, due) in results where due > 0 {
                assignments[index].dueAt = due
                lastDetailFetched += 1
                if let job = jobs.first(where: { $0.index == index }) {
                    deadlineCache.put(ChaoxingClient.cacheKey(courseId: job.courseId, path: job.path), dueAt: due)
                }
            }
        }

        var exams: [CxExamItem] = []
        for (course, text) in examResults {
            if text.isEmpty {
                errors.append("\(course.displayName)：考试读取失败")
                continue
            }
            exams += ChaoxingParser.shared.parseExams(text: text, subject: course.displayName)
                .map(ChaoxingClient.mapExam)
        }

        lastElapsedMs = Int(Date().timeIntervalSince(started) * 1000)
        let dedupAssignments = uniqueBy(assignments.filter { !$0.title.isEmpty }) { "\($0.subject)|\($0.title)" }
        let dedupExams = uniqueBy(exams.filter { !$0.name.isEmpty }) { "\($0.subject)|\($0.name)|\($0.startAt)" }
        return ChaoxingSyncOutcome(
            ok: true,
            assignments: dedupAssignments,
            exams: dedupExams,
            courses: courses,
            errors: Array(errors.uniqued().prefix(6)),
            syncedAt: Date(),
            elapsedMs: lastElapsedMs,
            detailFetched: lastDetailFetched,
            detailCached: lastDetailCached
        )
    }

    // MARK: - 并发小工具

    /// 固定并发的 map：`limit` 个任务同时跑，完成一个补一个，保持输入顺序。
    private func mapConcurrently<T, R>(_ items: [T], limit: Int, transform: @escaping (T) async -> R) async -> [R] {
        guard !items.isEmpty else { return [] }
        var results = [R?](repeating: nil, count: items.count)
        let width = max(1, min(limit, items.count))
        await withTaskGroup(of: (Int, R).self) { group in
            var started = 0
            for index in 0..<width {
                let item = items[index]
                group.addTask { (index, await transform(item)) }
                started += 1
            }
            while let (index, value) = await group.next() {
                results[index] = value
                if started < items.count {
                    let next = started
                    let item = items[next]
                    group.addTask { (next, await transform(item)) }
                    started += 1
                }
            }
        }
        return results.compactMap { $0 }
    }

    // MARK: - 映射 / 工具

    private static func mapCourse(_ course: CxCourse) -> CxCourseItem {
        CxCourseItem(
            courseId: course.courseId,
            classId: course.classId,
            name: course.name,
            teacher: course.teacher
        )
    }

    private static func mapAssignment(_ item: CxAssignment) -> CxAssignmentItem {
        CxAssignmentItem(
            id: item.id,
            subject: item.subject,
            title: item.title,
            dueAt: item.dueAt,
            submitted: item.submitted,
            taskRef: item.taskRef,
            detailPath: item.detailPath,
            score: item.score,
            listDate: item.listDate
        )
    }

    private static func mapExam(_ item: CxExam) -> CxExamItem {
        CxExamItem(
            id: item.id,
            name: item.name,
            subject: item.subject,
            startAt: item.startAt,
            endAt: item.endAt,
            room: item.room
        )
    }

    static func cacheKey(courseId: String, path: String) -> String { "\(courseId)|\(path)" }

    private func uniqueBy<T>(_ items: [T], key: (T) -> String) -> [T] {
        var seen = Set<String>()
        var out: [T] = []
        for item in items {
            let k = key(item)
            if seen.insert(k).inserted { out.append(item) }
        }
        return out
    }
}

/// 作业截止时间的本地缓存（UserDefaults 里的 `{ "courseId|detailPath": dueAt }`，上限 400 条）。
final class ChaoxingDeadlineCache {

    private let defaults: UserDefaults
    private let storageKey = "ptu.cx.deadlines.v1"

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    func get(_ key: String) -> Int64? {
        let map = load()
        guard let value = map[key] else { return nil }
        return value
    }

    func put(_ key: String, dueAt: Int64) {
        guard dueAt > 0 else { return }
        var map = load()
        map[key] = dueAt
        if map.count > 400 {
            let now = Int64(Date().timeIntervalSince1970 * 1000)
            // 先清已过期的，再按字典插入顺序裁掉最旧的（Swift 字典保持插入序）。
            let expired = map.filter { $0.value > 0 && $0.value < now }.map(\.key)
            for key in expired { map.removeValue(forKey: key) }
            while map.count > 400, let first = map.keys.first { map.removeValue(forKey: first) }
        }
        if let data = try? JSONEncoder().encode(map) {
            defaults.set(data, forKey: storageKey)
        }
    }

    func clear() {
        defaults.removeObject(forKey: storageKey)
    }

    private func load() -> [String: Int64] {
        guard let data = defaults.data(forKey: storageKey) else { return [:] }
        return (try? JSONDecoder().decode([String: Int64].self, from: data)) ?? [:]
    }
}

extension Array where Element == String {
    /// 去重并保留首次出现顺序。
    func uniqued() -> [String] {
        var seen = Set<String>()
        var out: [String] = []
        for item in self where seen.insert(item).inserted { out.append(item) }
        return out
    }
}
