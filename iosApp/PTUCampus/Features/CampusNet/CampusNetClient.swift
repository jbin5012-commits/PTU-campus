//
//  CampusNetClient.swift
//  PTUCampus
//
//  校园网认证客户端（莆田学院 Dr.COM a79 认证页），对应 Android `util/CampusNetClient.kt`：
//   1. 强制门户探测：访问各平台的联网校验地址，看是否被 302/HTML 拦到认证页；
//   2. 认证：GET 认证页 → 解析 <form>（action / hidden / 账号框 / 密码框）→ 填账号密码 POST；
//   3. 登出：认证页里的注销链接（部分学校没有，退化为提示）。
//
//  与 Android 版本一致的边界：页面结构变化导致解析不到表单时，提示用户用 Safari 打开认证页。
//  不做 WebView（iOS 侧先不引入 WKWebView，避免额外的 ATS/白名单配置）。
//

import Foundation

enum CampusNetClient {

    private static let userAgent: String =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 " +
        "(KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1 PTUCampus/1.0"

    /// 各平台联网校验地址：返回 204 / 200 纯文本 = 正常，3xx 或 HTML = 被认证页拦下。
    private static let checkUrls: [String] = [
        "http://connectivitycheck.gstatic.com/generate_204",
        "http://connect.rom.miui.com/generate_204",
        "http://captive.apple.com/hotspot-detect.html",
        "http://www.msftconnecttest.com/connecttest.txt",
        "http://detectportal.firefox.com/success.txt",
    ]

    // MARK: - 探测

    /// 认证页是否可达（也用于「是否连着校园网」的粗略判断）。
    static func probe(config: CampusNetConfig) async -> CampusNetProbe {
        let portal: String = config.portalUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        if portal.isEmpty {
            return CampusNetProbe(ok: false,
                                  title: "未配置认证页",
                                  detail: "认证页地址为空，请先在下方填写",
                                  phase: .failed)
        }
        var request: WanxiaoHTTP.Request = WanxiaoHTTP.Request()
        request.url = portal
        request.method = .get
        request.followRedirects = true
        request.timeout = 10
        request.userAgent = userAgent
        request.headers = [("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")]
        do {
            let response: WanxiaoHTTP.Response = try await WanxiaoHTTP.send(request)
            if response.status >= 200 && response.status < 400 {
                let looksPortal: Bool = PortalFormParser.looksLikePortal(response.body)
                let title: String = looksPortal ? "认证页可达（HTTP " + String(response.status) + "）"
                                               : "网络可达，但页面不像认证页（HTTP " + String(response.status) + "）"
                return CampusNetProbe(ok: true, title: title, detail: portal, phase: .portal)
            }
            return CampusNetProbe(ok: false,
                                  title: "认证页返回 HTTP " + String(response.status),
                                  detail: portal,
                                  phase: .failed)
        } catch {
            return CampusNetProbe(ok: false,
                                  title: "认证页不可达（是否连着莆田学院校园网？）",
                                  detail: portal + " · " + WanxiaoHTTP.describe(error),
                                  phase: .offline)
        }
    }

    /// 强制门户探测：能正常联网 = online；被拦到认证页 = portal 并给出真实认证页地址。
    static func detectCaptivePortal(config: CampusNetConfig) async -> CampusNetCaptiveResult {
        var lastError: String = ""
        for url in checkUrls {
            var request: WanxiaoHTTP.Request = WanxiaoHTTP.Request()
            request.url = url
            request.method = .get
            request.followRedirects = false
            request.timeout = 6
            request.userAgent = userAgent
            request.headers = [("Cache-Control", "no-cache")]
            do {
                let response: WanxiaoHTTP.Response = try await WanxiaoHTTP.send(request)
                // 3xx 且带 Location 才算被劫持（部分站点 200 也会带 Location，这里不做误判）。
                if response.status >= 300 && response.status < 400 && !response.location.isEmpty {
                    if let base: URL = URL(string: url),
                       let resolved: URL = URL(string: response.location, relativeTo: base),
                       resolved.absoluteString.hasPrefix("http") {
                        return CampusNetCaptiveResult(captive: true,
                                                      portalUrl: resolved.absoluteString,
                                                      via: "HTTP " + String(response.status) + " → " + url)
                    }
                }
                if response.status == 204 {
                    return CampusNetCaptiveResult(captive: false, portalUrl: "", via: "HTTP 204 ← " + url)
                }
                if response.status == 200 {
                    let body: String = response.body
                    let looksPortal: Bool = PortalFormParser.looksLikePortal(body)
                    if looksPortal {
                        return CampusNetCaptiveResult(captive: true,
                                                      portalUrl: url,
                                                      via: "HTTP 200 HTML ← " + url)
                    }
                    return CampusNetCaptiveResult(captive: false, portalUrl: "", via: "HTTP 200 ← " + url)
                }
                // 其它 4xx/5xx：试下一个探测地址。
                lastError = "HTTP " + String(response.status) + " ← " + url
            } catch {
                lastError = WanxiaoHTTP.describe(error)
            }
        }
        // 探测地址都不可达：退回配置里的认证页，可达则视为「需要认证」。
        let fallback: String = config.portalUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        if !fallback.isEmpty {
            var request: WanxiaoHTTP.Request = WanxiaoHTTP.Request()
            request.url = fallback
            request.method = .get
            request.followRedirects = true
            request.timeout = 8
            request.userAgent = userAgent
            if let response: WanxiaoHTTP.Response = try? await WanxiaoHTTP.send(request), response.ok {
                return CampusNetCaptiveResult(captive: true, portalUrl: fallback, via: "配置认证页可达")
            }
        }
        let reason: String = lastError.isEmpty ? "探测地址均不可达（可能不在校园网内）" : "探测地址均不可达（" + lastError + "）"
        return CampusNetCaptiveResult(captive: false, portalUrl: "", via: reason)
    }

    // MARK: - 认证

    /// 自动认证：解析认证页表单并提交。
    static func login(config: CampusNetConfig, password: String) async -> CampusNetProbe {
        let portal: String = config.portalUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        if portal.isEmpty {
            return CampusNetProbe(ok: false, title: "未配置认证页", detail: "认证页地址为空", phase: .failed)
        }
        let account: String = config.account.trimmingCharacters(in: .whitespacesAndNewlines)
        if account.isEmpty || password.isEmpty {
            return CampusNetProbe(ok: false, title: "账号或密码为空", detail: "先填写校园网账号与密码", phase: .failed)
        }
        guard let portalURL: URL = URL(string: portal) else {
            return CampusNetProbe(ok: false, title: "认证页地址无效", detail: portal, phase: .failed)
        }

        // 1. 先 GET 认证页（同时把 cookie 带出来，部分 Po 页面要 sessionId）。
        var pageRequest: WanxiaoHTTP.Request = WanxiaoHTTP.Request()
        pageRequest.url = portal
        pageRequest.method = .get
        pageRequest.followRedirects = true
        pageRequest.timeout = 12
        pageRequest.userAgent = userAgent
        pageRequest.headers = [("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")]
        let pageBody: String
        do {
            let pageResponse: WanxiaoHTTP.Response = try await WanxiaoHTTP.send(pageRequest)
            if !pageResponse.ok {
                return CampusNetProbe(ok: false,
                                      title: "认证页返回 HTTP " + String(pageResponse.status),
                                      detail: portal,
                                      phase: .failed)
            }
            pageBody = pageResponse.body
        } catch {
            return CampusNetProbe(ok: false,
                                  title: "打开认证页失败",
                                  detail: WanxiaoHTTP.describe(error) + " · " + portal,
                                  phase: .failed)
        }

        // 2. 解析表单。
        guard let form: PortalFormParser.Form = PortalFormParser.parse(html: pageBody, baseUrl: portal) else {
            let snippet: String = String(pageBody.prefix(120))
                .replacingOccurrences(of: "\n", with: " ")
            return CampusNetProbe(ok: false,
                                  title: "认证页里没有找到登录表单",
                                  detail: "用 Safari 打开认证页手动认证 · " + snippet,
                                  phase: .failed)
        }
        let filled: [(String, String)] = form.fill(account: account, password: password)
        let formBody: String = WanxiaoSWAE.formEncode(filled)

        let host: String = portalURL.host ?? ""
        var origin: String = "http://" + host
        if let scheme: String = portalURL.scheme {
            origin = scheme + "://" + host
        }

        // 3. POST 提交。
        var submit: WanxiaoHTTP.Request = WanxiaoHTTP.Request()
        submit.url = form.action
        submit.method = .post
        submit.body = formBody
        submit.followRedirects = true
        submit.timeout = 15
        submit.userAgent = userAgent
        submit.contentType = "application/x-www-form-urlencoded;charset=UTF-8"
        submit.headers = [
            ("Accept", "text/html,application/xhtml+xml,*/*;q=0.8"),
            ("Referer", portal),
            ("Origin", origin),
        ]
        do {
            let response: WanxiaoHTTP.Response = try await WanxiaoHTTP.send(submit)
            let html: String = response.body
            let success: Bool = PortalFormParser.isSuccess(html) || PortalFormParser.isSuccess(response.location)
            if success {
                return CampusNetProbe(ok: true,
                                      title: "认证成功（HTTP " + String(response.status) + "）",
                                      detail: "已向 " + form.action + " 提交 " + String(filled.count) + " 个字段",
                                      phase: .online)
            }
            let message: String = PortalFormParser.extractMessage(html)
            let detail: String = message.isEmpty ? "服务端未返回成功标记" : message
            return CampusNetProbe(ok: false,
                                  title: "认证未通过（HTTP " + String(response.status) + "）",
                                  detail: detail + " · 提交到 " + form.action,
                                  phase: .failed)
        } catch {
            return CampusNetProbe(ok: false,
                                  title: "认证请求失败",
                                  detail: WanxiaoHTTP.describe(error),
                                  phase: .failed)
        }
    }

    // MARK: - 登出

    /// 注销：认证页里通常有 logOut / 注销 链接，找到就 GET 一次。
    /// 找不到时返回 phase = .failed 并给出可操作建议（部分学校只能等超时或换设备）。
    static func logout(config: CampusNetConfig) async -> CampusNetProbe {
        let portal: String = config.portalUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        if portal.isEmpty {
            return CampusNetProbe(ok: false, title: "未配置认证页", detail: "认证页地址为空", phase: .failed)
        }
        var pageRequest: WanxiaoHTTP.Request = WanxiaoHTTP.Request()
        pageRequest.url = portal
        pageRequest.method = .get
        pageRequest.followRedirects = true
        pageRequest.timeout = 12
        pageRequest.userAgent = userAgent
        let html: String
        do {
            let response: WanxiaoHTTP.Response = try await WanxiaoHTTP.send(pageRequest)
            if !response.ok {
                return CampusNetProbe(ok: false,
                                      title: "打开认证页失败（HTTP " + String(response.status) + "）",
                                      detail: portal,
                                      phase: .failed)
            }
            html = response.body
        } catch {
            return CampusNetProbe(ok: false,
                                  title: "打开认证页失败",
                                  detail: WanxiaoHTTP.describe(error),
                                  phase: .failed)
        }
        guard let link: String = PortalFormParser.findLogoutLink(html: html, baseUrl: portal) else {
            return CampusNetProbe(ok: false,
                                  title: "认证页没有注销入口",
                                  detail: "莆田学院认证页通常需要直接用浏览器打开 " + portal + " 点击注销；本应用不会主动踢掉在线会话",
                                  phase: .failed)
        }
        var request: WanxiaoHTTP.Request = WanxiaoHTTP.Request()
        request.url = link
        request.method = .get
        request.followRedirects = true
        request.timeout = 12
        request.userAgent = userAgent
        do {
            let response: WanxiaoHTTP.Response = try await WanxiaoHTTP.send(request)
            let done: Bool = PortalFormParser.isLogoutSuccess(response.body) ||
                PortalFormParser.isLogoutSuccess(response.location) ||
                response.ok
            if done {
                return CampusNetProbe(ok: true, title: "已提交注销", detail: link, phase: .offline)
            }
            return CampusNetProbe(ok: false,
                                  title: "注销未确认（HTTP " + String(response.status) + "）",
                                  detail: link,
                                  phase: .failed)
        } catch {
            return CampusNetProbe(ok: false,
                                  title: "注销请求失败",
                                  detail: WanxiaoHTTP.describe(error) + " · " + link,
                                  phase: .failed)
        }
    }

    /// SSID 关键字匹配（逗号/竖线/分号/空格/斜杠分隔，命中任一即算校园网）。
    static func matchesSsid(_ ssid: String, keyword: String) -> Bool {
        let name: String = ssid.trimmingCharacters(in: .whitespacesAndNewlines)
        if name.isEmpty { return false }
        let separators: CharacterSet = CharacterSet(charactersIn: ",|; /\\")
        let pieces: [String] = keyword.components(separatedBy: separators)
        for piece in pieces {
            let token: String = piece.trimmingCharacters(in: .whitespacesAndNewlines)
            if token.isEmpty { continue }
            if name.range(of: token, options: .caseInsensitive) != nil {
                return true
            }
        }
        return false
    }
}
