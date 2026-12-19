//
//  WanxiaoClient.swift
//  PTUCampus
//
//  完美校园主站客户端（对应 Android `net/WanxiaoClient.kt`）。
//
//  协议要点：
//  1. `exchangeSecretkey.action` 明文 POST，拿 {session, key}；session 即长期 token，
//     key 是 24 字符 3DES 密钥（k1==k3，见 WanxiaoCrypto 文件头）；
//  2. 之后所有请求体都是 3DES-CBC(JSON, key)；登录响应的 data 字段也常是 3DES 密文；
//  3. 登录成功后调 `reportedh5.17wanxiao.com/api/clock/school/getUserInfo` 拿姓名/学号/学校。
//
//  网络层用 WanxiaoHTTP（URLSession + async/await），加密用 WanxiaoCrypto。
//  所有方法都是 static 并返回 WanxiaoResult，不抛错、不碰 UI 状态，便于服务层编排。
//

import Foundation

struct WanxiaoClient {

    // MARK: - 结果

    /// 登录成功后的原始信息（session 由服务层保存）。
    struct LoginOutcome: Equatable {
        var token: String
        var account: String
        var outId: String
        var displayName: String
        var school: String
        var message: String
    }

    /// 用户信息接口的精简结果。
    struct Profile: Equatable {
        var username: String
        var customerName: String
        var studentNo: String
        var customerId: String

        var isEmpty: Bool {
            return username.isEmpty && customerName.isEmpty && studentNo.isEmpty && customerId.isEmpty
        }
    }

    // MARK: - 握手

    /// 换密钥：明文响应 {"session":"…","key":"…"}。
    static func exchange() async -> WanxiaoResult<WanxiaoProtocol.Exchange> {
        do {
            return .success(try await fetchExchange())
        } catch let error as WanxiaoError {
            return .failure(error)
        } catch {
            return .failure(.network(WanxiaoHTTP.describe(error)))
        }
    }

    private static func fetchExchange() async throws -> WanxiaoProtocol.Exchange {
        var request: WanxiaoHTTP.Request = WanxiaoHTTP.Request()
        request.url = WanxiaoProtocol.base + WanxiaoProtocol.exchangePath
        request.method = .post
        request.headers = [("Accept", "application/json, text/plain, */*")]
        request.userAgent = WanxiaoProtocol.userAgent
        let response: WanxiaoHTTP.Response = try await WanxiaoHTTP.send(request)
        guard response.ok else {
            throw WanxiaoError.network("获取登录密钥失败，" + response.failureText)
        }
        guard let parsed: WanxiaoProtocol.Exchange = WanxiaoProtocol.exchange(from: response.body) else {
            throw WanxiaoError.protocolBroken("登录密钥响应无法解析：" + snippet(response.body))
        }
        return parsed
    }

    // MARK: - 登录

    /// 账号密码登录（学号/工号体系）。
    static func loginPassword(account: String, password: String) async -> WanxiaoResult<LoginOutcome> {
        let accountText: String = account.trimmingCharacters(in: .whitespacesAndNewlines)
        if accountText.isEmpty { return .failure(.input("请输入学号/工号")) }
        if password.isEmpty { return .failure(.input("请输入密码")) }
        do {
            let handshake: WanxiaoProtocol.Exchange = try await fetchExchange()
            let cipher: String = WanxiaoCrypto.tripleDESEncrypt(password, key: handshake.appKey)
            if cipher.isEmpty {
                return .failure(.protocolBroken("密码加密失败"))
            }
            let body: String = WanxiaoProtocol.loginPasswordBody(deviceId: WanxiaoJSON.deviceId(),
                                                                account: accountText,
                                                                passwordCipher: cipher)
            let text: String = try await postEncrypted(path: WanxiaoProtocol.loginPasswordPath,
                                                      body: body,
                                                      exchange: handshake)
            return loginOutcome(from: text, exchange: handshake, account: accountText)
        } catch let error as WanxiaoError {
            return .failure(error)
        } catch {
            return .failure(.network(WanxiaoHTTP.describe(error)))
        }
    }

    /// 手机号 + 短信验证码登录。
    static func loginSms(mobile: String, code: String) async -> WanxiaoResult<LoginOutcome> {
        let phone: String = mobile.trimmingCharacters(in: .whitespacesAndNewlines)
        let sms: String = code.trimmingCharacters(in: .whitespacesAndNewlines)
        if phone.isEmpty { return .failure(.input("请输入手机号")) }
        if sms.isEmpty { return .failure(.input("请输入短信验证码")) }
        do {
            let handshake: WanxiaoProtocol.Exchange = try await fetchExchange()
            let body: String = WanxiaoProtocol.smsLoginBody(deviceId: WanxiaoJSON.deviceId(),
                                                           mobile: phone,
                                                           smsCode: sms)
            let text: String = try await postEncrypted(path: WanxiaoProtocol.smsLoginPath,
                                                      body: body,
                                                      exchange: handshake)
            return loginOutcome(from: text, exchange: handshake, account: phone)
        } catch let error as WanxiaoError {
            return .failure(error)
        } catch {
            return .failure(.network(WanxiaoHTTP.describe(error)))
        }
    }

    /// 发送短信验证码。
    static func sendSmsCode(mobile: String) async -> WanxiaoResult<String> {
        let phone: String = mobile.trimmingCharacters(in: .whitespacesAndNewlines)
        if phone.isEmpty { return .failure(.input("请输入手机号")) }
        if phone.count < 11 { return .failure(.input("手机号长度不正确")) }
        do {
            let handshake: WanxiaoProtocol.Exchange = try await fetchExchange()
            let body: String = WanxiaoProtocol.smsSendBody(deviceId: WanxiaoJSON.deviceId(), mobile: phone)
            let text: String = try await postEncrypted(path: WanxiaoProtocol.smsSendPath,
                                                      body: body,
                                                      exchange: handshake)
            return WanxiaoProtocol.smsSendMessage(from: text)
        } catch let error as WanxiaoError {
            return .failure(error)
        } catch {
            return .failure(.network(WanxiaoHTTP.describe(error)))
        }
    }

    /// 登录后的用户信息（姓名、学号、学校）。
    static func userProfile(token: String) async -> WanxiaoResult<Profile> {
        if token.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return .failure(.input("缺少登录凭证"))
        }
        var request: WanxiaoHTTP.Request = WanxiaoHTTP.Request()
        request.url = WanxiaoProtocol.userInfoURL
        request.method = .post
        request.body = WanxiaoProtocol.signedBody(session: token, data: "{}")
        request.headers = [
            ("Accept", "application/json, text/plain, */*"),
            ("Referer", WanxiaoProtocol.base + "index.html"),
        ]
        request.userAgent = WanxiaoProtocol.userAgent
        do {
            let response: WanxiaoHTTP.Response = try await WanxiaoHTTP.send(request)
            if !response.ok {
                return .failure(.network("用户信息获取失败，" + response.failureText))
            }
            let parsed: WanxiaoResult<WanxiaoProtocol.UserProfile> = WanxiaoProtocol.profile(from: response.body)
            switch parsed {
            case .failure(let error):
                return .failure(error)
            case .success(let profile):
                return .success(Profile(username: profile.username,
                                        customerName: profile.customerName,
                                        studentNo: profile.studentNo,
                                        customerId: profile.customerId))
            }
        } catch let error as WanxiaoError {
            return .failure(error)
        } catch {
            return .failure(.network(WanxiaoHTTP.describe(error)))
        }
    }

    // MARK: - 内部

    /// 3DES 加密请求体后 POST；返回原始响应文本。
    private static func postEncrypted(path: String,
                                      body: String,
                                      exchange: WanxiaoProtocol.Exchange) async throws -> String {
        let encrypted: String = WanxiaoCrypto.tripleDESEncrypt(body, key: exchange.appKey)
        if encrypted.isEmpty {
            throw WanxiaoError.protocolBroken("请求加密失败（密钥长度异常：" + String(exchange.appKey.count) + "）")
        }
        var request: WanxiaoHTTP.Request = WanxiaoHTTP.Request()
        request.url = WanxiaoProtocol.base + path
        request.method = .post
        request.body = encrypted
        request.headers = [
            ("Accept", "application/json, text/plain, */*"),
            ("Referer", WanxiaoProtocol.base + "index.html"),
            ("session", exchange.session),
        ]
        request.userAgent = WanxiaoProtocol.userAgent
        let response: WanxiaoHTTP.Response = try await WanxiaoHTTP.send(request)
        if !response.ok {
            throw WanxiaoError.network("服务器返回异常，" + response.failureText)
        }
        return response.body
    }

    /// 登录响应 → LoginOutcome。data 可能是明文字符串/对象，也可能是 3DES 密文。
    static func loginOutcome(from text: String,
                             exchange: WanxiaoProtocol.Exchange,
                             account: String) -> WanxiaoResult<LoginOutcome> {
        guard let root: [String: Any] = WanxiaoJSON.parseObject(text) else {
            return .failure(.protocolBroken("登录响应无法解析"))
        }
        let success: Bool = WanxiaoJSON.bool(root["result_"]) ?? WanxiaoJSON.bool(root["success"]) ?? false
        let message: String = WanxiaoJSON.text(root["message_"]) ?? WanxiaoJSON.text(root["message"]) ?? ""
        if !success {
            let lowered: String = message
            let isAuth: Bool = lowered.contains("密码") || lowered.contains("账号") || lowered.contains("账户")
            return .failure(WanxiaoError(kind: isAuth ? .auth : .business,
                                         message: message.isEmpty ? "登录失败" : message,
                                         code: WanxiaoJSON.text(root["code_"]) ?? ""))
        }
        var user: [String: Any]? = nil
        if let raw: Any = root["data"] {
            if let encryptedText: String = WanxiaoJSON.text(raw),
               let plain: String = WanxiaoCrypto.tripleDESDecrypt(encryptedText, key: exchange.appKey) {
                user = WanxiaoJSON.parseObject(plain)
            }
            if user == nil {
                user = WanxiaoJSON.asObject(raw)
            }
        }
        // 有的版本把 user 放在顶层的 userInfo / user 里。
        if user == nil {
            user = WanxiaoJSON.asObject(root["userInfo"])
        }
        if user == nil {
            user = WanxiaoJSON.asObject(root["user"])
        }
        let displayName: String = WanxiaoProtocol.pickDisplayName(user) ?? ""
        let outId: String = WanxiaoProtocol.pickOutId(user) ?? ""
        let school: String = WanxiaoProtocol.pickSchool(user) ?? ""
        return .success(LoginOutcome(token: exchange.session,
                                     account: account,
                                     outId: outId,
                                     displayName: displayName,
                                     school: school,
                                     message: message.isEmpty ? "登录成功" : message))
    }

    static func snippet(_ text: String) -> String {
        let cleaned: String = text.replacingOccurrences(of: "\n", with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        if cleaned.count <= 80 { return cleaned }
        return String(cleaned.prefix(80)) + "…"
    }
}
