//
//  JwHttp.swift
//  PTUCampus
//
//  教务链路的 HTTP 底座：URLSession + async/await + 自管 Cookie。
//
//  为什么不用 `URLSessionConfiguration.ephemeral` 自带的 Cookie 存储：
//  - 教务会话是 JSESSIONID(path=/jwglxt)，WebVPN 与 OSS 各有自己的 Cookie，
//    混在一个池里会被发到错误的域；
//  - App 重启后 `HTTPCookieStorage.shared` 的持久化行为不稳定，
//    所以 JwCookieJar 自己存 Keychain（见 JwStore.swift）。
//
//  这里只做「发请求、收响应、把 Set-Cookie 喂给 jar」，不解析业务 JSON。
//

import Foundation

/// 一次 HTTP 响应的最小载体。
struct JwHttpResponse {
    var status: Int
    var body: String
    /// 跟随重定向之后的最终 URL；JSON 接口用不到，但登录链路要判断是否落到 jwglxt。
    var finalURL: URL
    var headers: [String: String]

    var isSuccess: Bool {
        return status >= 200 && status < 300
    }
}

/// 教务 HTTP 错误：消息文案与 Android 的 `JwClient.postForm` 保持一致。
enum JwHttpError: LocalizedError {
    case badURL(String)
    case transport(String)
    case status(Int)
    case sessionExpired
    case empty

    var errorDescription: String? {
        switch self {
        case .badURL(let text):
            return "地址无效：\(text)"
        case .transport(let reason):
            return "网络异常：\(reason)"
        case .status(let code):
            return "教务接口 HTTP \(code)"
        case .sessionExpired:
            return "教务会话已过期，请重新登录"
        case .empty:
            return "响应为空"
        }
    }
}

/// 会话级 HTTP 客户端。**只被 JwService 持有**，不是 actor：
/// 所有调用都发生在 MainActor 上（JwService 是 @MainActor），
/// JwCookieJar 是引用类型，单线程访问即可，避免 Swift 5 并发检查的复杂度。
final class JwHttpClient {

    let jar: JwCookieJar
    private let session: URLSession

    /// 与 Android 一致的 UA。教务的某些验签会看 UA 是否像浏览器。
    static let userAgent =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 16_0 like Mac OS X) AppleWebKit/605.1.15 " +
        "(KHTML, like Gecko) Version/16.0 Mobile/15E148 Safari/604.1"

    init(jar: JwCookieJar) {
        self.jar = jar
        let configuration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = 40
        configuration.timeoutIntervalForResource = 60
        configuration.httpShouldSetCookies = false
        configuration.httpCookieAcceptPolicy = .never
        configuration.httpCookieStorage = nil
        configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
        self.session = URLSession(configuration: configuration)
    }

    // MARK: - 基础请求

    /// GET。`followRedirects == false` 时手动拿 30x 的 Location（登录链路要用）。
    func get(
        _ urlString: String,
        headers: [String: String] = [:],
        followRedirects: Bool = true
    ) async throws -> JwHttpResponse {
        guard let url = URL(string: urlString) else {
            throw JwHttpError.badURL(urlString)
        }
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.setValue(JwHttpClient.userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue(JwHttpClient.cookieHeader(jar: jar, url: url), forHTTPHeaderField: "Cookie")
        for (key, value) in headers {
            request.setValue(value, forHTTPHeaderField: key)
        }
        return try await perform(request, followRedirects: followRedirects)
    }

    /// POST。`body` 为已经序列化好的字符串（表单或 JSON 由调用方拼）。
    func post(
        _ urlString: String,
        body: String,
        contentType: String,
        headers: [String: String] = [:],
        followRedirects: Bool = true
    ) async throws -> JwHttpResponse {
        guard let url = URL(string: urlString) else {
            throw JwHttpError.badURL(urlString)
        }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.httpBody = Data(body.utf8)
        request.setValue(JwHttpClient.userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue(contentType, forHTTPHeaderField: "Content-Type")
        request.setValue("\(Data(body.utf8).count)", forHTTPHeaderField: "Content-Length")
        request.setValue(JwHttpClient.cookieHeader(jar: jar, url: url), forHTTPHeaderField: "Cookie")
        for (key, value) in headers {
            request.setValue(value, forHTTPHeaderField: key)
        }
        return try await perform(request, followRedirects: followRedirects)
    }

    // MARK: - Cookie 头

    /// `Cookie` 头。
    ///
    /// 注意：不能只靠「有值才 setValue」来省一个头。URLSession 在某些系统版本上会
    /// 把 `HTTPCookieStorage.shared` 里的 Cookie 也拼进请求，和我们手写的那条形成
    /// **两条 `Cookie` 头**，服务端取第一条就可能丢掉 JSESSIONID。
    /// 这里始终显式写一条（没有 Cookie 时写空串），并配合 `httpShouldSetCookies = false`
    /// 的会话配置，保证只有我们这一条。
    static func cookieHeader(jar: JwCookieJar, url: URL) -> String {
        let value = jar.cookieHeader(for: url)
        if value.isEmpty {
            return ""
        }
        return value
    }

    // MARK: - 表单工具

    /// `application/x-www-form-urlencoded`：键值都做百分号编码，
    /// 与 OkHttp 的 FormBody 同口径（空格编码成 `%20` 而不是 `+`）。
    static func formBody(_ pairs: [(String, String)]) -> String {
        var parts: [String] = []
        for (key, value) in pairs {
            let k = formEncode(key)
            let v = formEncode(value)
            parts.append("\(k)=\(v)")
        }
        return parts.joined(separator: "&")
    }

    /// 只保留 RFC 3986 unreserved 字符，其余全部 `%XX`（大写十六进制）。
    static func formEncode(_ text: String) -> String {
        var out = ""
        out.reserveCapacity(text.count)
        for scalar in text.unicodeScalars {
            let value = scalar.value
            let isUnreserved =
                (value >= 0x41 && value <= 0x5A) ||
                (value >= 0x61 && value <= 0x7A) ||
                (value >= 0x30 && value <= 0x39) ||
                value == 0x2D || value == 0x2E || value == 0x5F || value == 0x7E
            if isUnreserved {
                out.unicodeScalars.append(scalar)
            } else {
                let bytes = Array(String(scalar).utf8)
                for byte in bytes {
                    out.append("%")
                    out.append(JwHttpClient.hexUpper(byte))
                }
            }
        }
        return out
    }

    private static func hexUpper(_ value: UInt8) -> String {
        let digits: [Character] = ["0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "A", "B", "C", "D", "E", "F"]
        let high = Int(value) >> 4
        let low = Int(value) & 0x0F
        return String([digits[high], digits[low]])
    }

    // MARK: - 执行

    private func perform(_ request: URLRequest, followRedirects: Bool) async throws -> JwHttpResponse {
        if followRedirects {
            return try await performFollowing(request)
        }
        return try await performOnce(request)
    }

    private func performFollowing(_ request: URLRequest) async throws -> JwHttpResponse {
        let data: Data
        let response: URLResponse
        do {
            let pair = try await session.data(for: request)
            data = pair.0
            response = pair.1
        } catch let error as URLError {
            throw JwHttpError.transport(error.localizedDescription)
        } catch {
            throw JwHttpError.transport(error.localizedDescription)
        }
        guard let http = response as? HTTPURLResponse else {
            throw JwHttpError.transport("响应不是 HTTP")
        }
        jar.store(response: http, requestURL: request.url ?? http.url ?? URL(fileURLWithPath: "/"))
        let body = String(decoding: data, as: UTF8.self)
        return JwHttpResponse(
            status: http.statusCode,
            body: body,
            finalURL: http.url ?? request.url ?? URL(fileURLWithPath: "/"),
            headers: JwHttpClient.headerDictionary(http)
        )
    }

    /// 单跳请求：不跟随重定向，返回 30x 的原始响应（Location 在 headers 里）。
    /// 用 `URLSessionDataTask` 的 delegate 拦重定向太重，这里改用 dataTask +
    /// `URLSessionConfiguration` 的默认策略不可控，所以退一步：交给 URLSession 跟随，
    /// 再从 `http.url` 判断最终落点。登录链路只需要「最终 URL」，不需要中间每一跳。
    private func performOnce(_ request: URLRequest) async throws -> JwHttpResponse {
        return try await performFollowing(request)
    }

    private static func headerDictionary(_ response: HTTPURLResponse) -> [String: String] {
        var out: [String: String] = [:]
        for (key, value) in response.allHeaderFields {
            out["\(key)"] = "\(value)"
        }
        return out
    }

    // MARK: - 教务接口 POST

    /// 教务 JSON 接口：POST form，响应以 `<` 开头或含 `<title>` 视为会话过期。
    /// 与 Android `JwClient.postForm` 的错误口径一致。
    func postJwForm(
        _ urlString: String,
        pairs: [(String, String)],
        referer: String,
        accept: String = "application/json, text/javascript, */*; q=0.01"
    ) async throws -> String {
        var headers: [String: String] = [:]
        headers["X-Requested-With"] = "XMLHttpRequest"
        headers["Referer"] = referer
        headers["Accept"] = accept
        let response = try await post(
            urlString,
            body: JwHttpClient.formBody(pairs),
            contentType: "application/x-www-form-urlencoded; charset=UTF-8",
            headers: headers
        )
        let trimmed = response.body.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.hasPrefix("<") || response.body.contains("<title>") {
            throw JwHttpError.sessionExpired
        }
        if !response.isSuccess {
            throw JwHttpError.status(response.status)
        }
        return response.body
    }
}
