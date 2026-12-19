import Foundation
import Shared

/// URLSession + async/await 的 HTTP 层：Cookie、重定向、手动跟随 302。
///
/// 用自己维护的 cookie 罐（而不是 `HTTPCookieStorage.shared`）的原因：
/// Android 侧也是自建 `CookieJar`，且这里要能导出头部字符串写进 Keychain。
final class CpdailyHttp {

    struct Response {
        let url: URL
        let status: Int
        let body: String
        let headers: [String: String]
        /// 本响应里出现过的 Set-Cookie（多行合并）。
        let setCookies: [String]
    }

    /// 请求描述：body 要么表单串要么 JSON 串，method 决定语义。
    struct Request {
        var url: String
        var method: String = "GET"
        var body: String = ""
        var contentType: String = ""
        var headers: [(String, String)] = []
        var followRedirects: Bool = false
        var timeout: TimeInterval = 20
    }

    enum HttpError: LocalizedError {
        case badURL(String)
        case transport(Int, String)
        case invalidResponse
        case tooManyRedirects

        var errorDescription: String? {
            switch self {
            case .badURL(let text):
                return "地址无效：" + text
            case .transport(let code, let message):
                return "网络请求失败（" + String(code) + "）：" + message
            case .invalidResponse:
                return "服务器返回无法解析的响应"
            case .tooManyRedirects:
                return "重定向次数过多"
            }
        }
    }

    private let session: URLSession
    private let lock: NSLock = NSLock()
    private var cookies: [String: String] = [:]

    init() {
        let configuration: URLSessionConfiguration = URLSessionConfiguration.ephemeral
        configuration.httpCookieAcceptPolicy = .never
        configuration.httpShouldSetCookies = false
        configuration.httpCookieStorage = nil
        configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
        configuration.urlCache = nil
        configuration.timeoutIntervalForRequest = 25
        configuration.timeoutIntervalForResource = 40
        // 服务器证书校验保持默认（不做任何 ATS 放宽）。
        self.session = URLSession(configuration: configuration)
    }

    // MARK: - Cookie 罐

    /// 从 Keychain/文件里恢复的整串 Cookie 头部。
    func loadCookieHeader(_ header: String) {
        lock.lock()
        defer { lock.unlock() }
        cookies.removeAll()
        for piece in header.split(separator: ";", omittingEmptySubsequences: true) {
            let text: String = String(piece).trimmingCharacters(in: .whitespaces)
            if text.isEmpty { continue }
            let splitter: [String.SubSequence] = text.split(separator: "=", maxSplits: 1,
                                                              omittingEmptySubsequences: false)
            if splitter.count != 2 { continue }
            let name: String = String(splitter[0]).trimmingCharacters(in: .whitespaces)
            let value: String = String(splitter[1]).trimmingCharacters(in: .whitespaces)
            if name.isEmpty { continue }
            cookies[name] = value
        }
    }

    var cookieHeader: String {
        lock.lock()
        defer { lock.unlock() }
        return joinedCookiesLocked()
    }

    private func joinedCookiesLocked() -> String {
        var parts: [String] = []
        for (name, value) in cookies {
            parts.append(name + "=" + value)
        }
        return parts.joined(separator: "; ")
    }

    func value(for name: String) -> String {
        lock.lock()
        defer { lock.unlock() }
        return cookies[name] ?? ""
    }

    /// 注入/覆盖一个 cookie（登录流程里会手动塞 sessionToken 等）。
    func setCookie(name: String, value: String) {
        lock.lock()
        defer { lock.unlock() }
        cookies[name] = value
    }

    func clearCookies() {
        lock.lock()
        defer { lock.unlock() }
        cookies.removeAll()
    }

    private func absorb(setCookies: [String]) {
        lock.lock()
        defer { lock.unlock() }
        for raw in setCookies {
            let first: String = raw.split(separator: ";", maxSplits: 1,
                                          omittingEmptySubsequences: false).first.map(String.init) ?? ""
            let pair: [String.SubSequence] = first.split(separator: "=", maxSplits: 1,
                                                         omittingEmptySubsequences: false)
            if pair.count != 2 { continue }
            let name: String = String(pair[0]).trimmingCharacters(in: .whitespaces)
            let value: String = String(pair[1]).trimmingCharacters(in: .whitespaces)
            if name.isEmpty { continue }
            cookies[name] = value
        }
    }

    var cookieSnapshot: [String: String] {
        lock.lock()
        defer { lock.unlock() }
        return cookies
    }

    // MARK: - 发送

    func send(_ request: Request) async throws -> Response {
        guard let url: URL = URL(string: request.url) else {
            throw HttpError.badURL(request.url)
        }
        var current: URL = url
        var method: String = request.method
        var body: String = request.body
        var redirects: Int = 0

        while true {
            var urlRequest: URLRequest = URLRequest(url: current)
            urlRequest.httpMethod = method
            urlRequest.timeoutInterval = request.timeout
            let cookieText: String = cookieHeader
            if !cookieText.isEmpty {
                urlRequest.setValue(cookieText, forHTTPHeaderField: "Cookie")
            }
            for (name, value) in request.headers {
                urlRequest.setValue(value, forHTTPHeaderField: name)
            }
            if !body.isEmpty {
                urlRequest.setValue(request.contentType.isEmpty ? "application/json;charset=UTF-8"
                                                                : request.contentType,
                                    forHTTPHeaderField: "Content-Type")
                urlRequest.httpBody = Data(body.utf8)
            }

            var responseData: Data = Data()
            var response: URLResponse?
            do {
                let pair: (Data, URLResponse) = try await session.data(for: urlRequest)
                responseData = pair.0
                response = pair.1
            } catch let error as URLError {
                throw HttpError.transport(error.errorCode, error.localizedDescription)
            }
            guard let http: HTTPURLResponse = response as? HTTPURLResponse else {
                throw HttpError.invalidResponse
            }
            let setCookies: [String] = Self.setCookieValues(from: http)
            absorb(setCookies: setCookies)
            let text: String = String(data: responseData, encoding: .utf8) ?? ""
            let headers: [String: String] = Self.headerMap(http)

            if request.followRedirects && (http.statusCode == 301 || http.statusCode == 302
                || http.statusCode == 303 || http.statusCode == 307 || http.statusCode == 308) {
                redirects += 1
                if redirects > 8 { throw HttpError.tooManyRedirects }
                let location: String = headers["location"] ?? ""
                guard let next: URL = URL(string: location, relativeTo: current) else {
                    throw HttpError.tooManyRedirects
                }
                current = next
                if http.statusCode == 303 {
                    method = "GET"
                    body = ""
                }
                continue
            }

            return Response(url: current,
                            status: http.statusCode,
                            body: text,
                            headers: headers,
                            setCookies: setCookies)
        }
    }

    private static func headerMap(_ response: HTTPURLResponse) -> [String: String] {
        var map: [String: String] = [:]
        for (key, value) in response.allHeaderFields {
            let name: String = String(describing: key).lowercased()
            map[name] = String(describing: value)
        }
        return map
    }

    private static func setCookieValues(from response: HTTPURLResponse) -> [String] {
        var out: [String] = []
        for (key, value) in response.allHeaderFields {
            let name: String = String(describing: key).lowercased()
            if name != "set-cookie" { continue }
            out.append(String(describing: value))
        }
        return out
    }
}
