//
//  LibraryHTTP.swift
//  PTUCampus
//
//  图书馆（汇文 Libstar OPAC，https://mfindptu.libsp.cn）的网络层。
//
//  - 只做"发请求 / 收响应"，不做业务判断；
//  - 请求头由 shared 的 LibraryClient 生成（groupCode / mappingPath / UA），
//    登录票据按服务器返回的 jwtHeader 动态塞进去；
//  - 响应体统一按 UTF-8 解码（服务器可能不给 charset），失败时退回 Latin-1；
//  - 服务器限流时会回 `{"success":false,"errCode":9999}`，这里把状态码与文本原样抛给上层。
//

import Foundation

/// 一次 HTTP 往返的结果。
struct LibraryHTTPResult {
    let status: Int
    let body: String
    /// 服务器下发的 Set-Cookie（目前 OPAC 不用 Cookie 会话，保留给调试）。
    let cookies: [String]
}

enum LibraryHTTPError: Error {
    /// 请求计划里的地址不合法（理论上不会发生，防御性分支）。
    case badUrl(String)
    /// URLSession 层面的失败（断网、超时、TLS）。
    case transport(String)

    var text: String {
        switch self {
        case .badUrl(let url):
            return "地址无效：" + url
        case .transport(let message):
            return message
        }
    }
}

/// LibraryHTTP 是纯网络工具，没有可观察状态，线程安全（URLSession 本身是）。
final class LibraryHTTP {

    private let session: URLSession
    /// 单次请求超时：图书馆接口正常 300ms 内返回，10 秒足够。
    private let timeout: TimeInterval = 10

    init() {
        let configuration: URLSessionConfiguration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = 10
        configuration.timeoutIntervalForResource = 20
        configuration.httpCookieStorage = nil
        configuration.httpShouldSetCookies = false
        configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
        configuration.urlCache = nil
        let queue: OperationQueue = OperationQueue()
        queue.maxConcurrentOperationCount = 4
        self.session = URLSession(configuration: configuration,
                                  delegate: nil,
                                  delegateQueue: queue)
    }

    deinit {
        session.invalidateAndCancel()
    }

    /// 发一个请求计划。失败抛 [LibraryHTTPError]，不吞异常（由 service 统一转成提示文案）。
    func send(_ plan: LibraryShared.Plan) async throws -> LibraryHTTPResult {
        guard let url: URL = URL(string: plan.url) else {
            throw LibraryHTTPError.badUrl(plan.url)
        }
        var request: URLRequest = URLRequest(url: url)
        request.httpMethod = plan.method
        request.timeoutInterval = timeout
        for (name, value) in LibraryShared.headerMap(plan.headers) {
            request.setValue(value, forHTTPHeaderField: name)
        }
        if !plan.body.isEmpty && plan.method.uppercased() != "GET" {
            let payload: Data = Data(plan.body.utf8)
            request.httpBody = payload
            if request.value(forHTTPHeaderField: "Content-Type") == nil {
                request.setValue("application/json;charset=UTF-8", forHTTPHeaderField: "Content-Type")
            }
        }

        let data: Data
        let response: URLResponse
        do {
            let pair: (Data, URLResponse) = try await session.data(for: request)
            data = pair.0
            response = pair.1
        } catch {
            let nsError: NSError = error as NSError
            if nsError.domain == NSURLErrorDomain && nsError.code == NSURLErrorCancelled {
                throw LibraryHTTPError.transport("请求已取消")
            }
            throw LibraryHTTPError.transport("网络请求失败：" + error.localizedDescription)
        }

        let status: Int = (response as? HTTPURLResponse)?.statusCode ?? 0
        let cookies: [String] = LibraryHTTP.setCookieLines(response)
        return LibraryHTTPResult(status: status,
                                 body: LibraryHTTP.decode(data),
                                 cookies: cookies)
    }

    // MARK: - 解码

    /// 服务器不一定声明 charset：先按 UTF-8，失败退回 GB18030/Latin-1。
    static func decode(_ data: Data) -> String {
        if data.isEmpty { return "" }
        if let text: String = String(data: data, encoding: .utf8) { return text }
        let gb18030: String.Encoding = String.Encoding(rawValue:
            CFStringConvertEncodingToNSStringEncoding(CFStringEncoding(CFStringEncodings.GB_18030_2000.rawValue)))
        if let text: String = String(data: data, encoding: gb18030) { return text }
        return String(data: data, encoding: .isoLatin1) ?? ""
    }

    private static func setCookieLines(_ response: URLResponse) -> [String] {
        guard let http: HTTPURLResponse = response as? HTTPURLResponse else { return [] }
        var lines: [String] = []
        for (name, value) in http.allHeaderFields {
            let key: String = String(describing: name)
            if key.lowercased() != "set-cookie" { continue }
            lines.append(String(describing: value))
        }
        return lines
    }
}
