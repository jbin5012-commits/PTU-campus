//
//  ChaoxingHttp.swift
//  PTUCampus
//
//  学习通（超星）链路的 HTTP 底座：URLSession + async/await + 自管 Cookie。
//
//  为什么不用 URLSession 自带的 Cookie 存储：超星的会话分布在 passport2 / mooc1-api /
//  mooc2-ans 三个域，系统 Cookie 池会把它们混在一起，而 Android 端是「按域 + 路径」
//  精确匹配的。这里照 Android `ChaoxingClient.CookieStore` 的做法自己存：
//  UserDefaults 里一段 JSON，进程重启后仍可复用。
//
//  注意：Cookie（含 JSESSIONID）不是密码，Android 同样明文存在 SharedPreferences，
//  所以 iOS 也放 UserDefaults；账号密码另存 Keychain（见 ChaoxingKeychain）。
//

import Foundation
import Shared

/// 一条 Cookie。`expiresAt` 是毫秒时间戳，0 表示会话 Cookie。
struct ChaoxingCookie: Codable, Hashable {
    var name: String
    var value: String
    var domain: String
    var path: String
    var expiresAt: Double = 0

    var isExpired: Bool {
        guard expiresAt > 0 else { return false }
        return expiresAt < Date().timeIntervalSince1970 * 1000
    }
}

/// 只给学习通用的 Cookie 罐子。所有访问都在 MainActor 上（ChaoxingService 是 @MainActor）。
final class ChaoxingCookieJar {

    private let defaults: UserDefaults
    private let storageKey = "ptu.cx.cookies.v1"
    private var items: [ChaoxingCookie]

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        if let data = defaults.data(forKey: storageKey),
           let decoded = try? JSONDecoder().decode([ChaoxingCookie].self, from: data) {
            self.items = decoded.filter { !$0.isExpired }
        } else {
            self.items = []
        }
    }

    var hasCookies: Bool { !items.isEmpty }

    func clear() {
        items = []
        defaults.removeObject(forKey: storageKey)
    }

    /// 按 `domain|path|name` 合并，后到的覆盖先到的（与 Android 一致）。
    func merge(_ incoming: [ChaoxingCookie]) {
        guard !incoming.isEmpty else { return }
        var byKey: [String: ChaoxingCookie] = [:]
        for item in items { byKey["\(item.domain)|\(item.path)|\(item.name)"] = item }
        for item in incoming { byKey["\(item.domain)|\(item.path)|\(item.name)"] = item }
        items = Array(byKey.values).filter { !$0.isExpired }
        persist()
    }

    /// `Cookie` 头。域名按后缀匹配（`.chaoxing.com` 命中 i.chaoxing.com），路径按前缀匹配。
    func cookieHeader(for url: URL) -> String {
        let host = url.host ?? ""
        let path = url.path.isEmpty ? "/" : url.path
        let matched = items.filter { cookie in
            guard !cookie.isExpired else { return false }
            return domainMatches(host: host, domain: cookie.domain) && pathMatches(request: path, cookiePath: cookie.path)
        }
        return matched.map { "\($0.name)=\($0.value)" }.joined(separator: "; ")
    }

    /// 把一次响应里的 `Set-Cookie` 收进罐子。
    func store(response: HTTPURLResponse, requestURL: URL) {
        guard let raw = response.value(forHTTPHeaderField: "Set-Cookie"), !raw.isEmpty else { return }
        let parsed = ChaoxingCookieJar.parseSetCookie(raw, requestURL: requestURL)
        merge(parsed)
    }

    // MARK: - 匹配规则

    private func domainMatches(host: String, domain: String) -> Bool {
        let d = domain.hasPrefix(".") ? String(domain.dropFirst()) : domain
        if d.isEmpty { return false }
        return host == d || host.hasSuffix("." + d)
    }

    private func pathMatches(request: String, cookiePath: String) -> Bool {
        let p = cookiePath.isEmpty ? "/" : cookiePath
        return request.hasPrefix(p)
    }

    private func persist() {
        guard !items.isEmpty else {
            defaults.removeObject(forKey: storageKey)
            return
        }
        if let data = try? JSONEncoder().encode(items) {
            defaults.set(data, forKey: storageKey)
        }
    }

    // MARK: - Set-Cookie 解析

    /// 多个 `Set-Cookie` 会被 URLSession 用 `, ` 拼成一条；Expires 里的逗号不是分隔符，
    /// 所以只在「逗号后面紧跟 name=」的位置切开。
    static func parseSetCookie(_ header: String, requestURL: URL) -> [ChaoxingCookie] {
        let parts = splitSetCookie(header)
        var out: [ChaoxingCookie] = []
        for part in parts {
            let trimmed = part.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty else { continue }
            let segments = trimmed.split(separator: ";").map { $0.trimmingCharacters(in: .whitespaces) }
            guard let first = segments.first, let eq = first.firstIndex(of: "=") else { continue }
            let name = String(first[first.startIndex..<eq]).trimmingCharacters(in: .whitespaces)
            let value = String(first[first.index(after: eq)...])
            guard !name.isEmpty else { continue }
            var domain = requestURL.host ?? ""
            var path = defaultPath(for: requestURL)
            var expiresAt: Double = 0
            for attribute in segments.dropFirst() {
                let lower = attribute.lowercased()
                if lower.hasPrefix("domain=") {
                    domain = String(attribute.dropFirst("domain=".count)).trimmingCharacters(in: .whitespaces)
                } else if lower.hasPrefix("path=") {
                    path = String(attribute.dropFirst("path=".count)).trimmingCharacters(in: .whitespaces)
                } else if lower.hasPrefix("max-age=") {
                    if let seconds = Double(attribute.dropFirst("max-age=".count).trimmingCharacters(in: .whitespaces)) {
                        expiresAt = (Date().timeIntervalSince1970 + seconds) * 1000
                    }
                } else if lower.hasPrefix("expires=") {
                    let text = String(attribute.dropFirst("expires=".count)).trimmingCharacters(in: .whitespaces)
                    if let date = httpDate(text) {
                        expiresAt = date.timeIntervalSince1970 * 1000
                    }
                }
            }
            out.append(ChaoxingCookie(name: name, value: value, domain: domain, path: path.isEmpty ? "/" : path, expiresAt: expiresAt))
        }
        return out
    }

    private static func defaultPath(for url: URL) -> String {
        let path = url.path
        guard let slash = path.lastIndex(of: "/"), slash != path.startIndex else { return "/" }
        return String(path[path.startIndex...slash])
    }

    private static func splitSetCookie(_ header: String) -> [String] {
        // 逗号后紧跟「token=」才算一条新 Cookie；Expires=Wed, 09 Jun 2027 ... 不会被切开。
        let pattern = ",(?=\\s*[^;,=\\s]+=)"
        guard let regex = try? NSRegularExpression(pattern: pattern) else { return [header] }
        let ns = header as NSString
        var out: [String] = []
        var cursor = 0
        regex.enumerateMatches(in: header, range: NSRange(location: 0, length: ns.length)) { match, _, _ in
            guard let match else { return }
            out.append(ns.substring(with: NSRange(location: cursor, length: match.range.location - cursor)))
            cursor = match.range.location
        }
        out.append(ns.substring(from: cursor))
        return out
    }

    private static func httpDate(_ text: String) -> Date? {
        let formats = [
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEE, dd-MMM-yyyy HH:mm:ss zzz",
            "dd MMM yyyy HH:mm:ss zzz",
        ]
        for format in formats {
            let formatter = DateFormatter()
            formatter.locale = Locale(identifier: "en_US_POSIX")
            formatter.timeZone = TimeZone(identifier: "GMT")
            formatter.dateFormat = format
            if let date = formatter.date(from: text) { return date }
        }
        return nil
    }
}

/// 一次响应的最小载体。
struct ChaoxingResponse {
    var status: Int
    var body: String
    var finalURL: URL
    var headers: [String: String]

    var isSuccess: Bool { status >= 200 && status < 300 }
    var isRedirect: Bool { (300...399).contains(status) }
}

enum ChaoxingHttpError: LocalizedError {
    case badURL(String)
    case transport(String)
    case status(Int)

    var errorDescription: String? {
        switch self {
        case .badURL(let text): return "地址无效：\(text)"
        case .transport(let reason): return "网络错误：\(reason)"
        case .status(let code): return "学习通接口 HTTP \(code)"
        }
    }
}

final class ChaoxingHTTP {

    let jar: ChaoxingCookieJar
    private let session: URLSession

    init(jar: ChaoxingCookieJar) {
        self.jar = jar
        let configuration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = 30
        configuration.timeoutIntervalForResource = 45
        configuration.httpShouldSetCookies = false
        configuration.httpCookieAcceptPolicy = .never
        configuration.httpCookieStorage = nil
        configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
        self.session = URLSession(configuration: configuration)
    }

    func get(_ urlString: String, headers: [String: String] = [:]) async throws -> ChaoxingResponse {
        guard let url = URL(string: urlString) else { throw ChaoxingHttpError.badURL(urlString) }
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        applyCommonHeaders(&request, url: url, extra: headers)
        return try await perform(request)
    }

    func postForm(
        _ urlString: String,
        pairs: [(String, String)],
        headers: [String: String] = [:]
    ) async throws -> ChaoxingResponse {
        guard let url = URL(string: urlString) else { throw ChaoxingHttpError.badURL(urlString) }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        let body = JwHttpClient.formBody(pairs)
        request.httpBody = Data(body.utf8)
        request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        applyCommonHeaders(&request, url: url, extra: headers)
        return try await perform(request)
    }

    private func applyCommonHeaders(_ request: inout URLRequest, url: URL, extra: [String: String]) {
        request.setValue(ChaoxingEndpoints.shared.UA, forHTTPHeaderField: "User-Agent")
        let cookie = jar.cookieHeader(for: url)
        if !cookie.isEmpty {
            request.setValue(cookie, forHTTPHeaderField: "Cookie")
        }
        for (key, value) in extra {
            request.setValue(value, forHTTPHeaderField: key)
        }
    }

    private func perform(_ request: URLRequest) async throws -> ChaoxingResponse {
        let data: Data
        let response: URLResponse
        do {
            let pair = try await session.data(for: request)
            data = pair.0
            response = pair.1
        } catch {
            throw ChaoxingHttpError.transport(error.localizedDescription)
        }
        guard let http = response as? HTTPURLResponse else {
            throw ChaoxingHttpError.transport("响应不是 HTTP")
        }
        jar.store(response: http, requestURL: request.url ?? http.url ?? URL(fileURLWithPath: "/"))
        var headers: [String: String] = [:]
        for (key, value) in http.allHeaderFields { headers["\(key)"] = "\(value)" }
        return ChaoxingResponse(
            status: http.statusCode,
            body: String(decoding: data, as: UTF8.self),
            finalURL: http.url ?? request.url ?? URL(fileURLWithPath: "/"),
            headers: headers
        )
    }
}
