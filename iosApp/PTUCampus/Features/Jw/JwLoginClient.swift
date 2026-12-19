//
//  JwLoginClient.swift
//  PTUCampus
//
//  教务登录。链路的权威实现是 Android `app/.../net/JwClient.kt`：
//
//   1. 智慧莆院统一认证 oss.ptu.edu.cn（滑块拼图 → AES 加密点选 → SM2 加密账号密码），
//      以 cas-rest 模式换票据：service = WebVPN 回调 / 教务 ddlogin。
//   2. 经 WebVPN 反代 https://172-16-9-206.webvpn.ptu.edu.cn 建会话。
//   3. POST /sso/ddlogin?ticket=... 进内网正方，落到 /jwglxt/...。
//
//  iOS 侧的现状：
//  - 第 1 步的「SM2 加密账号密码」没有系统实现，且本模块不允许引 SPM 依赖，
//    所以 **账号密码登录（JwCrypto.sm2Encrypt）尚未实现**，这条链路会在第一步就
//    给出明确错误，不会静默失败。
//  - **可用的替代链路**：`loginWithWebViewCookies(_:)`——用 WKWebView 打开统一认证页面，
//    用户在里面自己登录（滑块由系统的网页交互完成），登录成功后把 WebView 的 Cookie
//    （含 /jwglxt 的 JSESSIONID）灌进 JwCookieJar。之后成绩/考试/课表接口的请求形式
//    与 Android 完全一致（见 JwServiceImpl.endpoints），所以功能上是完整可用的。
//
//  保留账号密码链路的完整请求结构（虽然后半段用不到），是为了将来补上 SM2 时
//  不需要重新对照 Android 代码。
//

import Foundation
// Kotlin `IntArray` 在 Swift 侧是 `KotlinIntArray`，`Int?` 是 `KotlinInt?`。
// 这两个类型来自 KMP 框架，必须 `import Shared` 才能解析。
import Shared

/// 登录结果。
struct JwLoginResult {
    var ok: Bool
    var message: String
    /// 登录失败时的细分原因，界面用它决定「去网页登录」按钮是否突出显示。
    var needsWebLogin: Bool

    static func success(_ message: String) -> JwLoginResult {
        return JwLoginResult(ok: true, message: message, needsWebLogin: false)
    }

    static func failure(_ message: String, needsWebLogin: Bool = false) -> JwLoginResult {
        return JwLoginResult(ok: false, message: message, needsWebLogin: needsWebLogin)
    }
}

/// 教务链路常量（与 Android `JwClient.companion` 逐字一致）。
enum JwEndpoints {
    static let oss = "https://oss.ptu.edu.cn"
    static let webvpn = "https://webvpn.ptu.edu.cn"
    /// WebVPN 反代到内网正方 172.16.9.206 的入口。
    static let jwproxy = "https://172-16-9-206.webvpn.ptu.edu.cn"
    /// 教务接口统一前缀。
    static let jwBase = jwproxy + "/jwglxt"

    static let webvpnCasService = webvpn + "/users/auth/cas/callback"
    static let jwCasService = "http://172.16.9.206/sso/ddlogin"

    static let captchaGet = oss + "/api/auth/captcha/get"
    static let captchaCheck = oss + "/api/auth/captcha/check"
    static let loginSlide = oss + "/api/auth/login/slide/v1"
}

final class JwLoginClient {

    private let http: JwHttpClient

    init(http: JwHttpClient) {
        self.http = http
    }

    // MARK: - 账号密码登录（当前不可用：SM2 缺失）

    /// 完整登录：统一认证 → WebVPN → 教务。
    ///
    /// `staticCaptchaX` 非 nil 时跳过自动识别，直接用给定的 x 提交（手动滑块）。
    /// 自动识别连续失败时会返回 `needsWebLogin = true`，界面引导用户走网页登录。
    func login(
        user rawUser: String,
        password: String,
        stage: ((JwLoginStage) -> Void)? = nil
    ) async -> JwLoginResult {
        let user = rawUser.trimmingCharacters(in: .whitespacesAndNewlines)
        if user.isEmpty || password.isEmpty {
            return JwLoginResult.failure("学号和密码都要填")
        }
        if !JwCrypto.canEncryptCredentials {
            return JwLoginResult.failure(
                "当前版本还不支持账号密码直接登录（缺少 SM2 加密实现），请点「打开教务网页登录」完成一次登录。",
                needsWebLogin: true
            )
        }
        stage?(.sso)
        guard let first = await portalCasRest(user: user, password: password, service: JwEndpoints.webvpnCasService) else {
            return JwLoginResult.failure("智慧莆院登录失败：\(lastError)", needsWebLogin: true)
        }
        stage?(.webvpn)
        do {
            let callback = try await http.get(first.redirectURL, headers: [:])
            if !callback.isSuccess {
                return JwLoginResult.failure("WebVPN 回调失败 HTTP \(callback.status)")
            }
        } catch {
            return JwLoginResult.failure("WebVPN 回调失败：\(describe(error))")
        }

        stage?(.ticket)
        guard let second = await portalCasRest(user: user, password: password, service: JwEndpoints.jwCasService) else {
            return JwLoginResult.failure("教务票据获取失败：\(lastError)", needsWebLogin: true)
        }
        guard let ticket = JwLoginClient.queryValue(in: second.redirectURL, name: "ticket") else {
            return JwLoginResult.failure("教务票据缺失：\(JwLoginClient.prefix(second.redirectURL, 60))")
        }

        stage?(.sso2)
        let ddURL = JwEndpoints.jwproxy + "/sso/ddlogin?ticket=" + ticket
        do {
            let response = try await http.get(ddURL, headers: [:])
            let finalURL = response.finalURL.absoluteString
            if !finalURL.contains("jwglxt") && !response.body.contains("教学管理信息服务平台") {
                return JwLoginResult.failure("教务单点登录未落地：\(JwLoginClient.prefix(finalURL, 90))")
            }
            http.jar.flush()
            stage?(.done)
            return JwLoginResult.success("已登录教务系统")
        } catch {
            return JwLoginResult.failure("登录异常：\(describe(error))")
        }
    }

    // MARK: - 网页登录（可用）

    /// 把 WKWebView 里登录完成后的 Cookie 灌进会话，并判断是否拿到了教务会话。
    ///
    /// 调用方（JwWebLoginView）负责收集 Cookie；这里的 `cookies` 是
    /// `(name, value, domain, path)` 四元组，来自 `WKHTTPCookieStore.getAllCookies`。
    func adopt(cookies: [(name: String, value: String, domain: String, path: String)]) -> JwLoginResult {
        if cookies.isEmpty {
            return JwLoginResult.failure("网页里还没有任何 Cookie，请先在网页中完成登录", needsWebLogin: true)
        }
        let fallbackURL = URL(string: JwEndpoints.jwBase) ?? URL(fileURLWithPath: "/")
        for cookie in cookies {
            let line = "\(cookie.name)=\(cookie.value); Domain=\(cookie.domain); Path=\(cookie.path.isEmpty ? "/" : cookie.path)"
            var host = cookie.domain
            if host.hasPrefix("https://") {
                host = String(host.dropFirst("https://".count))
            } else if host.hasPrefix("http://") {
                host = String(host.dropFirst("http://".count))
            }
            let target = URL(string: "https://\(host)/jwglxt/") ?? fallbackURL
            http.jar.mergeSetCookie(line, requestURL: target)
        }
        http.jar.flush()
        if !http.jar.hasSession {
            return JwLoginResult.failure(
                "没拿到教务会话（缺少 /jwglxt 的 JSESSIONID），请在网页里回到教务首页再试一次",
                needsWebLogin: true
            )
        }
        return JwLoginResult.success("已用网页登录的会话接入教务系统")
    }

    // MARK: - 统一认证（cas-rest）

    private struct CasRest {
        var redirectURL: String
        var accessToken: String
    }

    private var lastError: String = ""

    /// 一次 cas-rest 登录；成功返回跳转地址。自动识别滑块最多重试 6 次（Android `CAPTCHA_RETRY`）。
    private func portalCasRest(user: String, password: String, service: String) async -> CasRest? {
        let maxAttempts = 6
        var attempt = 0
        lastError = ""
        while attempt < maxAttempts {
            let index = attempt
            attempt += 1
            guard let challenge = await fetchCaptcha() else {
                lastError = "取验证码失败（网络异常）"
                continue
            }
            // 自动识别：把底图/拼图块像素交给 KMP 打分（与 Android 同一份算法）。
            guard let solved = solveSlide(challenge: challenge) else {
                lastError = "验证码识别失败"
                continue
            }
            guard let verification = await verifyCaptcha(challenge: challenge, x: solved, tag: "auto#\(index)") else {
                lastError = "验证码校验未通过"
                continue
            }
            guard let sm2User = JwCrypto.sm2Encrypt(user), let sm2Password = JwCrypto.sm2Encrypt(password) else {
                lastError = "SM2 加密不可用"
                return nil
            }
            var payload: [String: Any] = [:]
            payload["username"] = sm2User
            payload["password"] = sm2Password
            payload["captchaVO"] = ["captchaVerification": verification]
            payload["mode"] = "cas-rest"
            payload["service"] = service
            guard JSONSerialization.isValidJSONObject(payload),
                  let bodyData = try? JSONSerialization.data(withJSONObject: payload, options: []),
                  let body = String(data: bodyData, encoding: .utf8) else {
                lastError = "登录请求构造失败"
                return nil
            }

            let response: JwHttpResponse
            do {
                response = try await http.post(
                    JwEndpoints.loginSlide,
                    body: body,
                    contentType: "application/json;charset=UTF-8",
                    headers: ["Referer": JwEndpoints.oss + "/login", "Origin": JwEndpoints.oss]
                )
            } catch {
                lastError = "网络异常：\(describe(error))"
                return nil
            }

            guard let json = JwLoginClient.parseObject(response.body) else {
                lastError = "登录响应异常"
                continue
            }
            let code = JwLoginClient.intValue(json["code"], fallback: -1)
            if code == 0 {
                if let data = json["data"] as? [String: Any] {
                    let redirect = JwLoginClient.stringValue(data["redirect_url"])
                    if redirect.isEmpty {
                        continue
                    }
                    let token = JwLoginClient.stringValue(data["access_token"])
                    return CasRest(redirectURL: redirect, accessToken: token)
                }
                continue
            }
            let message = JwLoginClient.stringValue(json["msg"])
            if !message.contains("验证码") {
                lastError = message.isEmpty ? "登录失败" : message
                return nil
            }
            lastError = message
        }
        return nil
    }

    /// 取一张滑块验证码（底图 + 拼图块 + token/secret）。
    private func fetchCaptcha() async -> JwCaptchaChallenge? {
        let body = "{\"captchaType\":\"blockPuzzle\"}"
        guard let response = try? await http.post(
            JwEndpoints.captchaGet,
            body: body,
            contentType: "application/json;charset=UTF-8",
            headers: ["Referer": JwEndpoints.oss + "/login", "Origin": JwEndpoints.oss]
        ) else {
            return nil
        }
        guard let json = JwLoginClient.parseObject(response.body) else { return nil }
        guard let data = json["repData"] as? [String: Any] else { return nil }
        let token = JwLoginClient.stringValue(data["token"])
        let secret = JwLoginClient.stringValue(data["secretKey"])
        if token.isEmpty || secret.isEmpty {
            return nil
        }
        return JwCaptchaChallenge(
            token: token,
            secret: secret,
            backgroundBase64: JwLoginClient.stringValue(data["originalImageBase64"]),
            jigsawBase64: JwLoginClient.stringValue(data["jigsawImageBase64"])
        )
    }

    /// 自动识别滑块位移：解码两张图 → 交给 KMP `JwParse.solveSlideOffset`。
    /// 打分算法（目标色 113/123/143、阈值 45、取前 3 高分求均值）全在 Kotlin 侧，
    /// 保证 iOS 与 Android 对同一张图给出同一个 x。
    func solveSlide(challenge: JwCaptchaChallenge) -> Int? {
        guard let background = challenge.background, let jigsaw = challenge.jigsaw else {
            return nil
        }
        let solved = JwParse.shared.solveSlideOffset(
            background: KotlinIntArray(elements: background.argb),
            bgWidth: Int32(background.width),
            bgHeight: Int32(background.height),
            jigsaw: KotlinIntArray(elements: jigsaw.argb),
            jigWidth: Int32(jigsaw.width),
            jigHeight: Int32(jigsaw.height)
        )
        guard let value = solved else { return nil }
        let x = Int(value)
        if x < 0 || x > challenge.maxDx {
            return x < 0 ? 0 : challenge.maxDx
        }
        return x
    }

    /// 提交一次滑块位置校验；通过返回 captchaVerification。
    ///
    /// 注意（Android 注释原样保留）：`pointJson` 是密文，而 `captchaVerification`
    /// 的明文是 `token + "---" + 明文点 JSON`，整体再 AES 一次。
    func verifyCaptcha(challenge: JwCaptchaChallenge, x: Int, tag: String) async -> String? {
        let point = JwCrypto.pointJson(x: x)
        guard let encryptedPoint = JwCrypto.aesEcbBase64(text: point, key: challenge.secret) else {
            return nil
        }
        var payload: [String: Any] = [:]
        payload["captchaType"] = "blockPuzzle"
        payload["pointJson"] = encryptedPoint
        payload["token"] = challenge.token
        guard JSONSerialization.isValidJSONObject(payload),
              let bodyData = try? JSONSerialization.data(withJSONObject: payload, options: []),
              let body = String(data: bodyData, encoding: .utf8) else {
            return nil
        }
        let response: JwHttpResponse
        do {
            response = try await http.post(
                JwEndpoints.captchaCheck,
                body: body,
                contentType: "application/json;charset=UTF-8",
                headers: ["Referer": JwEndpoints.oss + "/login", "Origin": JwEndpoints.oss]
            )
        } catch {
            return nil
        }
        guard let json = JwLoginClient.parseObject(response.body) else {
            return nil
        }
        // 与 Android 一致：成功标志是 repCode == "0000"（字符串，不是数字）。
        let repCode = JwLoginClient.stringValue(json["repCode"])
        if repCode != "0000" {
            _ = tag
            return nil
        }
        return JwCrypto.captchaVerification(token: challenge.token, pointJson: point, secret: challenge.secret)
    }
}

// MARK: - JSON 小工具

extension JwLoginClient {

    static func parseObject(_ text: String) -> [String: Any]? {
        guard let data = text.data(using: .utf8) else { return nil }
        guard let value = try? JSONSerialization.jsonObject(with: data, options: []) else { return nil }
        return value as? [String: Any]
    }

    static func stringValue(_ value: Any?) -> String {
        if value == nil { return "" }
        if let text = value as? String { return text }
        if let number = value as? NSNumber { return number.stringValue }
        return ""
    }

    static func intValue(_ value: Any?, fallback: Int) -> Int {
        if let number = value as? NSNumber { return number.intValue }
        if let text = value as? String, let parsed = Int(text) { return parsed }
        return fallback
    }

    /// 取 URL 查询参数（不依赖 URLComponents，ticket 里可能有未编码字符）。
    static func queryValue(in url: String, name: String) -> String? {
        guard let mark = url.firstIndex(of: "?") else { return nil }
        let query = String(url[url.index(after: mark)...])
        for pair in query.split(separator: "&") {
            let parts = pair.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
            if parts.isEmpty { continue }
            if String(parts[0]) == name && parts.count > 1 {
                return String(parts[1])
            }
        }
        return nil
    }

    static func prefix(_ text: String, _ count: Int) -> String {
        if text.count <= count { return text }
        return String(text.prefix(count))
    }

    static func describe(_ error: Error) -> String {
        if let httpError = error as? JwHttpError {
            return httpError.errorDescription ?? "未知错误"
        }
        return error.localizedDescription
    }
}
