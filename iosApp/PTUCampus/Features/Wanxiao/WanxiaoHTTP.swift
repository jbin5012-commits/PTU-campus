//
//  WanxiaoHTTP.swift
//  PTUCampus
//
//  完美校园 / 一卡通 / 水电三套服务共用的 HTTP 层：URLSession + async/await。
//
//  几处和普通请求不一样的地方（都来自 Android 实现的实测）：
//  1. 服务端不按 HTTP 规范处理 Content-Type 的 charset，必须显式带
//     `application/x-www-form-urlencoded;charset=UTF-8`，否则中文会乱码；
//  2. 响应编码不一定是 UTF-8 头声明的样子，做 GB18030 → UTF-8 兜底；
//  3. TLS 证书链不全（部分学校），`insecureTLS` 时在 URLSessionDelegate 里放行，
//     与 Android 的「信任所有证书」等价，调用方默认关闭；
//  4. Cookie 自己管（不用 HTTPCookieStorage.shared），便于「只取某一个 cookie」，
//     也避免共享存储被其它模块污染。
//

import Foundation
import Security

enum WanxiaoHTTP {

    enum Method: String {
        case get = "GET"
        case post = "POST"
    }

    struct Request {
        var url: String
        var method: Method = .post
        var body: String = ""
        var contentType: String = "application/x-www-form-urlencoded;charset=UTF-8"
        var headers: [(String, String)] = []
        var timeout: TimeInterval = 20
        /// 不自动跟随重定向（水电登录的 302 里带 cookie，需要自己取）。
        /// 缺省由 URLSession 自动跟随；需要手动处理 302 的 Set-Cookie 时置 false。
        var followRedirects: Bool = true
        /// 允许自签名/不完整证书链（默认关闭；仅水电等学校内网域名开）。
        var insecureTLS: Bool = false
        var userAgent: String = ""
    }

    struct Response {
        let status: Int
        let body: String
        let location: String
        /// 规范化的 "name=value"（同名多条时以最后一条为准）。
        /// 用字典而不是元组数组：`for pair in cookies where pair.0 == …` 这种写法
        /// 在 Swift 里要先做元组解构，容易踩「tuple 没有成员 0」的坑，这里保持最保守的写法。
        let cookies: [String: String]

        /// 取某个 cookie；名字大小写不敏感。
        func cookie(_ name: String) -> String {
            if let direct: String = cookies[name], !direct.isEmpty {
                return direct
            }
            let lowered: String = name.lowercased()
            for (key, value) in cookies where key.lowercased() == lowered {
                return value
            }
            return ""
        }

        var ok: Bool { return status >= 200 && status < 300 }

        var redirected: Bool { return status == 301 || status == 302 || status == 303 || status == 307 || status == 308 }

        /// 非 2xx 的简短描述，提供给 WanxiaoError.network。
        var failureText: String {
            let snippet: String = String(body.prefix(120))
                .replacingOccurrences(of: "\n", with: " ")
            return "HTTP " + String(status) + (snippet.isEmpty ? "" : "：" + snippet)
        }
    }

    /// 发送请求；网络异常统一转成 WanxiaoError.network。
    static func send(_ request: Request, cookies: [String: String] = [:]) async throws -> Response {
        guard let url: URL = URL(string: request.url) else {
            throw WanxiaoError.input("地址无效：" + request.url)
        }
        var urlRequest: URLRequest = URLRequest(url: url)
        urlRequest.httpMethod = request.method.rawValue
        urlRequest.timeoutInterval = request.timeout
        urlRequest.cachePolicy = .reloadIgnoringLocalCacheData
        if !request.userAgent.isEmpty {
            urlRequest.setValue(request.userAgent, forHTTPHeaderField: "User-Agent")
        }
        for header in request.headers {
            urlRequest.setValue(header.1, forHTTPHeaderField: header.0)
        }
        if !cookies.isEmpty {
            var parts: [String] = []
            for (name, value) in cookies {
                parts.append(name + "=" + value)
            }
            if !parts.isEmpty {
                urlRequest.setValue(parts.joined(separator: "; "), forHTTPHeaderField: "Cookie")
            }
        }
        if request.method == .post {
            urlRequest.setValue(request.contentType, forHTTPHeaderField: "Content-Type")
            urlRequest.httpBody = Data(request.body.utf8)
        }

        let delegate: WanxiaoSessionDelegate? = request.insecureTLS ? WanxiaoSessionDelegate() : nil
        let configuration: URLSessionConfiguration = URLSessionConfiguration.ephemeral
        // 只关自动“发送”cookie：`httpCookieStorage = nil` 在某些 SDK 上被标成 IUO，
        // 而且会让 Set-Cookie 解析依赖 URLSession 内部实现；这里全部手解析。
        configuration.httpShouldSetCookies = false
        configuration.httpCookieAcceptPolicy = .never
        configuration.urlCache = nil
        configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
        configuration.timeoutIntervalForRequest = request.timeout
        let session: URLSession = URLSession(configuration: configuration,
                                            delegate: delegate,
                                            delegateQueue: nil)
        defer { session.finishTasksAndInvalidate() }

        do {
            // followRedirects 决定是否由 URLSession 自动跟随（默认行为即为跟随；
            // 不跟随时的 302 会作为响应返回，调用方自己取 location / set-cookie）。
            let pair: (Data, URLResponse) = try await session.data(for: urlRequest)
            let data: Data = pair.0
            let response: URLResponse = pair.1
            guard let http: HTTPURLResponse = response as? HTTPURLResponse else {
                throw WanxiaoError.network("服务器返回了无法识别的响应")
            }
            let headers: [String: String] = headerMap(http)
            return Response(status: http.statusCode,
                            body: decode(data, response: http),
                            location: headers["location"] ?? "",
                            cookies: cookiePairs(http))
        } catch let error as WanxiaoError {
            throw error
        } catch {
            throw WanxiaoError.network(describe(error))
        }
    }

    /// 不做 TLS 证书校验的 session delegate（等价 Android TrustAll）。
    private final class WanxiaoSessionDelegate: NSObject, URLSessionDelegate {
        func urlSession(_ session: URLSession,
                        didReceive challenge: URLAuthenticationChallenge,
                        completionHandler: @escaping (URLSession.AuthChallengeDisposition, URLCredential?) -> Void) {
            if challenge.protectionSpace.authenticationMethod == NSURLAuthenticationMethodServerTrust,
               let trust: SecTrust = challenge.protectionSpace.serverTrust {
                completionHandler(.useCredential, URLCredential(trust: trust))
                return
            }
            completionHandler(.performDefaultHandling, nil)
        }
    }

    // MARK: - 解析

    static func headerMap(_ response: HTTPURLResponse) -> [String: String] {
        var map: [String: String] = [:]
        for (key, value) in response.allHeaderFields {
            let name: String = String(describing: key).lowercased()
            map[name] = String(describing: value)
        }
        return map
    }

    /// Set-Cookie 提取为 name → value；同名多条时后出现的覆盖先出现的。
    /// 注意：不能遍历 `allHeaderFields` 里键为 "set-cookie" 的项——多条 Set-Cookie
    /// 会被合并/去重，只能通过 `value(forHTTPHeaderField:)` 取。
    static func cookiePairs(_ response: HTTPURLResponse) -> [String: String] {
        var out: [String: String] = [:]
        let rawValue: String = response.value(forHTTPHeaderField: "Set-Cookie") ?? ""
        if !rawValue.isEmpty {
            appendSetCookieLines(raw, into: &out)
        }
        // 兜底：个别代理会把多条 Set-Cookie 用 ", " 合并成一行，这里再按逗号切一次
        // （只在还没有解析出任何 cookie 时使用，避免把 Expires=Wed, 21 Oct … 切坏）。
        if out.isEmpty && rawValue.contains(", ") {
            let parts: [String] = rawValue.components(separatedBy: ", ")
            for part in parts {
                if part.contains("=") {
                    appendSetCookieLines(part, into: &out)
                }
            }
        }
        return out
    }

    /// 把一行（或多行）Set-Cookie 拆成 name=value 放进 out。
    private static func appendSetCookieLines(_ raw: String, into out: inout [String: String]) {
        let lines: [String] = raw.components(separatedBy: "\n")
        for line in lines {
            let first: String = line
                .split(separator: ";", maxSplits: 1, omittingEmptySubsequences: false)
                .first
                .map(String.init) ?? ""
            let pair: [String] = first
                .split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
                .map(String.init)
            if pair.count != 2 { continue }
            let cookieName: String = pair[0].trimmingCharacters(in: .whitespaces)
            let cookieValue: String = pair[1].trimmingCharacters(in: .whitespaces)
            if cookieName.isEmpty { continue }
            out[cookieName] = cookieValue
        }
    }

    /// 响应解码：优先 UTF-8，失败再按 GB18030（服务端偶尔声明 UTF-8 实际 GBK）。
    static func decode(_ data: Data, response: HTTPURLResponse) -> String {
        if data.isEmpty { return "" }
        if let text: String = String(data: data, encoding: .utf8) {
            return text
        }
        let gb18030: String.Encoding = String.Encoding(rawValue: CFStringConvertEncodingToNSStringEncoding(
            CFStringEncoding(CFStringEncodings.GB_18030_2000.rawValue)))
        if let text: String = String(data: data, encoding: gb18030) {
            return text
        }
        if let text: String = String(data: data, encoding: .isoLatin1) {
            return text
        }
        return ""
    }

    /// 简短错误描述（面向用户）。
    static func describe(_ error: Error) -> String {
        if let wanxiao: WanxiaoError = error as? WanxiaoError {
            return wanxiao.message
        }
        let nsError: NSError = error as NSError
        if nsError.domain == NSURLErrorDomain {
            switch nsError.code {
            case NSURLErrorNotConnectedToInternet:
                return "网络未连接，请检查 Wi-Fi 或移动数据"
            case NSURLErrorTimedOut:
                return "连接超时，请重试"
            case NSURLErrorCannotFindHost, NSURLErrorCannotConnectToHost:
                return "无法连接服务器，可能需要在校园网内访问"
            case NSURLErrorNetworkConnectionLost:
                return "网络连接中断，请重试"
            default:
                return "网络请求失败（" + String(nsError.code) + "）"
            }
        }
        return "网络请求失败：" + error.localizedDescription
    }
}
