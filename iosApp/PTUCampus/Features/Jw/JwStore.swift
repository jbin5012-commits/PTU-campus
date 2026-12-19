//
//  JwStore.swift
//  PTUCampus
//
//  教务系统（正方 / 智慧莆院统一认证）的本地存储。
//
//  分成三块，边界刻意画得很清楚：
//   1. `JwKeychain`：学号与密码（密码绝不落 UserDefaults）。
//   2. `JwCookieJar`：教务域下的 Cookie（等价于已登录会话），同样放 Keychain；
//      因为 JSESSIONID 等价于账号会话，落在 UserDefaults 里会被备份带走。
//   3. `JwPrefs`：非敏感偏好（上次同步时间、上次查询的学期、缓存的成绩/考试 JSON）。
//
//  纯 Swift + Foundation + Security，iOS 16.0，无第三方依赖。
//

import Foundation
import Security

// MARK: - Keychain 基础封装

/// 极小的 Keychain 封装：只用 `kSecClassGenericPassword`，不依赖任何共享工具。
///
/// 其它模块里也有各自的 Keychain 实现（LibraryKeychain / CpdailyKeychain / WanxiaoKeychain），
/// 这里刻意再写一份而不是复用它人的：各模块 service 名不同，互不影响，
/// 也避免跨模块的类型依赖（本文件只属于 Features/Jw）。
enum JwKeychainCore {

    static func saveString(service: String, account: String, value: String) {
        let base: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
        SecItemDelete(base as CFDictionary)
        if value.isEmpty { return }
        var insert: [String: Any] = base
        insert[kSecValueData as String] = Data(value.utf8)
        insert[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(insert as CFDictionary, nil)
    }

    static func loadString(service: String, account: String) -> String {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var result: AnyObject?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        guard status == errSecSuccess else { return "" }
        guard let data = result as? Data else { return "" }
        return String(data: data, encoding: .utf8) ?? ""
    }

    static func delete(service: String, account: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
        SecItemDelete(query as CFDictionary)
    }
}

// MARK: - 账号

/// 教务账号：学号 + 密码 + 「记住密码」开关。
///
/// 密码只进 Keychain（`com.ptu.campus.jw` / `password`），UserDefaults 里只留学号与开关。
/// 未勾选「记住密码」时，连 Keychain 里的密码也会被删掉，下次必须重新输入。
struct JwAccount: Equatable {
    var user: String
    var password: String
    var remember: Bool

    static let empty = JwAccount(user: "", password: "", remember: true)

    var isUsable: Bool {
        !user.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !password.isEmpty
    }
}

enum JwKeychain {

    private static let service = "com.ptu.campus.jw"

    private enum Key: String {
        case user = "user"
        case password = "password"
        case studentName = "student_name"
        case classInfo = "class_info"
    }

    static func loadAccount() -> JwAccount {
        let user = JwKeychainCore.loadString(service: service, account: Key.user.rawValue)
        let password = JwKeychainCore.loadString(service: service, account: Key.password.rawValue)
        return JwAccount(user: user, password: password, remember: !password.isEmpty)
    }

    /// 写入账号。`remember == false` 时只保留学号，不保留密码。
    static func saveAccount(user: String, password: String, remember: Bool) {
        JwKeychainCore.saveString(service: service, account: Key.user.rawValue, value: user)
        if remember {
            JwKeychainCore.saveString(service: service, account: Key.password.rawValue, value: password)
        } else {
            JwKeychainCore.delete(service: service, account: Key.password.rawValue)
        }
    }

    static func clearPassword() {
        JwKeychainCore.delete(service: service, account: Key.password.rawValue)
    }

    static func loadStudentName() -> String {
        return JwKeychainCore.loadString(service: service, account: Key.studentName.rawValue)
    }

    static func saveStudentName(_ value: String) {
        JwKeychainCore.saveString(service: service, account: Key.studentName.rawValue, value: value)
    }

    static func loadClassInfo() -> String {
        return JwKeychainCore.loadString(service: service, account: Key.classInfo.rawValue)
    }

    static func saveClassInfo(_ value: String) {
        JwKeychainCore.saveString(service: service, account: Key.classInfo.rawValue, value: value)
    }
}

// MARK: - Cookie

/// 一条 Cookie。`path` 参与「是否需要带上」的判断：教务只用 `/jwglxt` 下的 JSESSIONID。
struct JwCookie: Codable, Equatable {
    var name: String
    var value: String
    var domain: String
    var path: String
    var expiresAt: Double

    /// `expiresAt <= 0` 表示会话 Cookie（浏览器关闭即失，这里就一直留到主动登出）。
    var isExpired: Bool {
        expiresAt > 0 && expiresAt < Date().timeIntervalSince1970
    }
}

/// 教务 Cookie 仓库：内存态 + Keychain 持久化。
///
/// URLSession 自己的 `HTTPCookieStorage` 在 App 重启后不可靠（且 `httpCookieStorage`
/// 与特定 URL 的域绑定，WebVPN 的连字符域名解析容易踩坑），所以这里自己管：
/// 每次请求前手工拼 `Cookie` 头，响应后自己解析 `Set-Cookie`。
final class JwCookieJar {

    private(set) var cookies: [JwCookie] = []

    private let service = "com.ptu.campus.jw"
    private let account = "cookies_v1"
    private var dirty = false

    /// 持久化节流：滑块登录一次要发十几条请求，每条都写 Keychain 太慢。
    private var lastFlush: TimeInterval = 0
    private let flushInterval: TimeInterval = 2.0

    init() {
        load()
    }

    // MARK: 读

    /// 是否持有教务会话：与 Android 的 `JwClient.hasSession()` 同口径
    /// （存在 `JSESSIONID` 且 path 为 `/jwglxt`）。
    var hasSession: Bool {
        for cookie in cookies where !cookie.isExpired {
            if cookie.name == "JSESSIONID" && cookie.path == "/jwglxt" {
                return true
            }
        }
        return false
    }

    func cookieHeader(for url: URL) -> String {
        let parts = cookiesFor(url: url).map { "\($0.name)=\($0.value)" }
        return parts.joined(separator: "; ")
    }

    private func cookiesFor(url: URL) -> [JwCookie] {
        let host = (url.host ?? "").lowercased()
        let path = url.path.isEmpty ? "/" : url.path
        var out: [JwCookie] = []
        for cookie in cookies where !cookie.isExpired {
            if cookieDomainMatches(cookie.domain, host: host) && pathPrefixMatches(cookie.path, requestPath: path) {
                out.append(cookie)
            }
        }
        return out
    }

    private func cookieDomainMatches(_ domain: String, host: String) -> Bool {
        if domain.isEmpty { return true }
        let d = domain.hasPrefix(".") ? String(domain.dropFirst()) : domain
        return host == d || host.hasSuffix("." + d)
    }

    private func pathPrefixMatches(_ cookiePath: String, requestPath: String) -> Bool {
        if cookiePath.isEmpty { return true }
        if requestPath == cookiePath { return true }
        if !requestPath.hasPrefix(cookiePath) { return false }
        if cookiePath.hasSuffix("/") { return true }
        let index = requestPath.index(requestPath.startIndex, offsetBy: cookiePath.count)
        return requestPath[index] == "/"
    }

    // MARK: 写

    private func key(name: String, domain: String, path: String) -> String {
        return "\(name)|\(domain.lowercased())|\(path)"
    }

    func store(response: HTTPURLResponse, requestURL: URL) {
        let fields = response.allHeaderFields
        var added = false
        for (rawKey, rawValue) in fields {
            let header = "\(rawKey)"
            if header.lowercased() != "set-cookie" { continue }
            guard let rawCookie = rawValue as? String else { continue }
            if mergeSetCookie(rawCookie, requestURL: requestURL) {
                added = true
            }
        }
        if added {
            markDirty()
        }
    }

    /// 解析一条 `Set-Cookie`；返回是否产生了变化。
    @discardableResult
    func mergeSetCookie(_ raw: String, requestURL: URL) -> Bool {
        let segments = raw.components(separatedBy: ";")
        guard let first = segments.first else { return false }
        let pair = first.components(separatedBy: "=")
        guard pair.count >= 2 else { return false }
        let name = pair[0].trimmingCharacters(in: .whitespacesAndNewlines)
        if name.isEmpty { return false }
        let value = pair.dropFirst().joined(separator: "=").trimmingCharacters(in: .whitespacesAndNewlines)

        let defaultDomain = (requestURL.host ?? "").lowercased()
        var defaultPath = requestURL.path
        if defaultPath.isEmpty { defaultPath = "/" }
        if let slash = defaultPath.lastIndex(of: "/") {
            defaultPath = String(defaultPath[defaultPath.startIndex...slash])
        }

        var domain = defaultDomain
        var path = defaultPath
        var expiresAt: Double = 0

        for index in 1..<segments.count {
            let attribute = segments[index]
            let pieces = attribute.components(separatedBy: "=")
            let key = pieces[0].trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let attrValue = pieces.count > 1
                ? pieces.dropFirst().joined(separator: "=").trimmingCharacters(in: .whitespacesAndNewlines)
                : ""
            if key == "domain" && !attrValue.isEmpty {
                domain = attrValue.lowercased()
            } else if key == "path" && !attrValue.isEmpty {
                path = attrValue
            } else if key == "expires" && !attrValue.isEmpty {
                expiresAt = JwCookieJar.parseExpires(attrValue)
            } else if key == "max-age" && !attrValue.isEmpty {
                if let seconds = Int(attrValue) {
                    expiresAt = Date().timeIntervalSince1970 + Double(seconds)
                }
            }
        }

        let id = key(name: name, domain: domain, path: path)
        var replaced = false
        for index in 0..<cookies.count {
            let existing = cookies[index]
            if key(name: existing.name, domain: existing.domain, path: existing.path) == id {
                replaced = true
                if expiresAt > 0 && expiresAt < Date().timeIntervalSince1970 {
                    cookies.remove(at: index)
                } else {
                    cookies[index] = JwCookie(
                        name: name,
                        value: value,
                        domain: domain,
                        path: path,
                        expiresAt: expiresAt
                    )
                }
                break
            }
        }
        if !replaced {
            let cookie = JwCookie(name: name, value: value, domain: domain, path: path, expiresAt: expiresAt)
            cookies.append(cookie)
        }
        markDirty()
        return true
    }

    /// `Expires=Wed, 21 Oct 2026 07:28:00 GMT`。用 en_US_POSIX 的固定格式解析，
    /// 不用 ISO8601（Cookie 日期不带 `T`、时区全是 `GMT`）。
    private static func parseExpires(_ value: String) -> Double {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(identifier: "GMT")
        formatter.dateFormat = "EEE, dd MMM yyyy HH:mm:ss 'GMT'"
        if let date = formatter.date(from: value) {
            return date.timeIntervalSince1970
        }
        formatter.dateFormat = "EEE, dd-MMM-yyyy HH:mm:ss 'GMT'"
        if let date = formatter.date(from: value) {
            return date.timeIntervalSince1970
        }
        return 0
    }

    // MARK: 持久化

    private func load() {
        let raw = JwKeychainCore.loadString(service: service, account: account)
        if raw.isEmpty {
            cookies = []
            return
        }
        guard let data = raw.data(using: .utf8) else {
            cookies = []
            return
        }
        do {
            let decoded = try JSONDecoder().decode([JwCookie].self, from: data)
            cookies = decoded.filter { !$0.isExpired }
        } catch {
            cookies = []
        }
    }

    private func markDirty() {
        dirty = true
        let now = Date().timeIntervalSince1970
        if now - lastFlush >= flushInterval {
            flush()
        }
    }

    /// 立即落盘（退出页面、登出、App 进后台时调用）。
    func flush() {
        if !dirty { return }
        dirty = false
        lastFlush = Date().timeIntervalSince1970
        let live = cookies.filter { !$0.isExpired }
        cookies = live
        do {
            let data = try JSONEncoder().encode(live)
            JwKeychainCore.saveString(service: service, account: account, value: String(decoding: data, as: UTF8.self))
        } catch {
            // 编码失败说明数据结构异常；直接清空比留下坏数据更安全（下次登录会重建）。
            JwKeychainCore.delete(service: service, account: account)
        }
    }

    func clear() {
        cookies = []
        JwKeychainCore.delete(service: service, account: account)
        dirty = false
    }

    /// 便于调试与「已保存会话」提示：只暴露 Cookie 名字，不暴露值。
    var cookieNames: [String] {
        return cookies.filter { !$0.isExpired }.map { $0.name }
    }
}

// MARK: - 非敏感偏好

/// 非敏感偏好：UserDefaults。敏感数据一律不进这里。
struct JwPrefs {

    private static let prefix = "jw."

    static func string(_ key: String) -> String {
        return UserDefaults.standard.string(forKey: prefix + key) ?? ""
    }

    static func setString(_ key: String, _ value: String) {
        UserDefaults.standard.set(value, forKey: prefix + key)
    }

    static func double(_ key: String) -> Double {
        if UserDefaults.standard.object(forKey: prefix + key) == nil { return 0 }
        return UserDefaults.standard.double(forKey: prefix + key)
    }

    static func setDouble(_ key: String, _ value: Double) {
        UserDefaults.standard.set(value, forKey: prefix + key)
    }

    static func int(_ key: String) -> Int {
        if UserDefaults.standard.object(forKey: prefix + key) == nil { return 0 }
        return UserDefaults.standard.integer(forKey: prefix + key)
    }

    static func setInt(_ key: String, _ value: Int) {
        UserDefaults.standard.set(value, forKey: prefix + key)
    }

    static var lastSync: Double {
        get { return double("lastSync") }
        set { setDouble("lastSync", newValue) }
    }

    static var lastGradesJSON: String {
        get { return string("gradesJSON") }
        set { setString("gradesJSON", newValue) }
    }

    static var lastGradesTerm: String {
        get { return string("gradesTerm") }
        set { setString("gradesTerm", newValue) }
    }

    static var lastExamsJSON: String {
        get { return string("examsJSON") }
        set { setString("examsJSON", newValue) }
    }

    static var lastXnm: String {
        get { return string("xnm") }
        set { setString("xnm", newValue) }
    }

    static var lastXqm: String {
        get { return string("xqm") }
        set { setString("xqm", newValue) }
    }

    static var practiceCount: Int {
        get { return int("practiceCount") }
        set { setInt("practiceCount", newValue) }
    }
}
