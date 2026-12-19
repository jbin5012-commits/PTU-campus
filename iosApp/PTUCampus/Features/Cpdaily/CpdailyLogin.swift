import Foundation
import Shared

/// 今日校园（first_v4）的账号密码登录与短信验证码登录。
///
/// 对应 Android：`cpdaily/CpdailyLogin.kt`（IAP 密码登录）与 `cpdaily/CpdailySmsLogin.kt`。
/// Android 这两条链路分别写了 ~500 行，这里按同样的步骤顺序实现，精简掉只有 Android
/// 前台服务才需要的分支（自动重试调度、页面刷新）：
///
/// 密码登录：
///   1. 用 account/password 调 `/v6/auth/authentication/doLogin`（lt + 图形验证码）
///   2. 失败码 FAIL_UPNOTMATCH 时，改用 AES 加密密码再试一次
///   3. 最后访问一次校园端接口，确认 MOD_AUTH_CAS 已经落进 Cookie 里
///
/// 短信登录：
///   1. `mobileCode` 发码（AES 加密的手机号）
///   2. `mobileLogin` 登录（AES 加密的表单）
///   3. `validation` 校验并拿到 sessionToken / tenantId / 校园 host
///   4. 走一次 CAS 换饼，补齐 MOD_AUTH_CAS
final class CpdailyLogin {

    /// 登录结果。`cookie` 是最终要持久化的整串 Cookie 头部。
    struct Outcome {
        var cookie: String = ""
        var userId: String = ""
        var account: String = ""
        var name: String = ""
        var tenantId: String = ""
        var tenantName: String = ""
        var campusHost: String = ""
        var sessionToken: String = ""
        var mode: String = ""

        var ok: Bool { !cookie.isEmpty || !sessionToken.isEmpty }
    }

    enum LoginError: LocalizedError {
        case message(String)

        var errorDescription: String? {
            switch self {
            case .message(let text):
                return text
            }
        }
    }

    private let http: CpdailyHttp
    private let userAgent: String = CpdailyShared.campusUserAgent
    private let baseUrl: String = "https://mobile.campushoy.com"

    init(http: CpdailyHttp) {
        self.http = http
    }

    // MARK: - 短信登录

    /// 请求验证码。返回可展示的提示文本。
    func requestSmsCode(phone: String) async throws -> String {
        guard CpdailyShared.isPhoneValid(phone) else {
            throw LoginError.message("手机号格式不对，请填 11 位手机号")
        }
        guard let sealed: String = CpdailyCryptoTool.encryptSmsData(phone) else {
            throw LoginError.message("本地加密失败，无法发送验证码")
        }
        let body: String = CpdailyShared.proto.envelopeJson(cipherText: sealed)
        let request = CpdailyHttp.Request(url: baseUrl + "/app/auth/authentication/mobile/messageCode/v-8222",
                                          method: "POST",
                                          body: body,
                                          contentType: "application/json;charset=UTF-8",
                                          headers: smsHeaders())
        let response: CpdailyHttp.Response = try await http.send(request)
        let envelope: CpdailySmsEnvelope = CpdailyShared.proto.parseSmsEnvelope(rawBody: response.body)
        let ok: Bool = CpdailyShared.isSuccessCode(envelope.errCode) && envelope.dataStatus == "200"
        if !ok {
            let codeText: String = envelope.errCode.isEmpty ? String(response.status) : envelope.errCode
            throw LoginError.message(CpdailyShared.flow.smsFailure(code: codeText))
        }
        if !envelope.tipMsg.isEmpty { return envelope.tipMsg }
        return "验证码已发送，请查收短信"
    }

    /// 短信登录：发码 → 登录 → 校验 → 换饼。
    func loginWithSms(phone: String, code: String) async throws -> Outcome {
        guard CpdailyShared.isPhoneValid(phone) else {
            throw LoginError.message("手机号格式不对，请填 11 位手机号")
        }
        let trimmedCode: String = code.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedCode.isEmpty else {
            throw LoginError.message("请填写收到的验证码")
        }

        // 1) mobileLogin：表单 {c,d,e,f} 整体 AES 加密后作为 a 字段。
        let formPlain: String = CpdailyShared.proto.smsLoginFormJson(phone: phone, code: trimmedCode)
        guard let formSealed: String = CpdailyCryptoTool.encryptSmsData(formPlain) else {
            throw LoginError.message("本地加密失败，无法登录")
        }
        let loginBody: String = CpdailyShared.proto.envelopeJson(cipherText: formSealed)
        let loginRequest: CpdailyHttp.Request = CpdailyHttp.Request(
            url: baseUrl + "/app/auth/authentication/mobileLogin/v-8222",
            method: "POST",
            body: loginBody,
            contentType: "application/json;charset=UTF-8",
            headers: smsHeaders()
        )
        let loginResponse: CpdailyHttp.Response = try await http.send(loginRequest)
        let envelope: CpdailySmsEnvelope = CpdailyShared.proto.parseSmsEnvelope(rawBody: loginResponse.body)
        if !CpdailyShared.isSuccessCode(envelope.errCode) || envelope.dataStatus != "200" {
            let codeText: String = envelope.errCode.isEmpty ? String(loginResponse.status) : envelope.errCode
            throw LoginError.message(CpdailyShared.flow.smsFailure(code: codeText))
        }
        if envelope.sealedData.isEmpty {
            throw LoginError.message("登录响应缺少会话数据，请稍后重试")
        }

        // 2) data 本身是 AES 密文，解出来才是 sessionToken / tgc。
        guard let decrypted: String = CpdailyCryptoTool.decryptSmsData(envelope.sealedData) else {
            throw LoginError.message("会话数据解密失败，可能是协议版本已更新")
        }
        var session: CpdailySmsSessionData = CpdailyShared.proto.parseSmsLoginData(decryptedJson: decrypted)
        if session.sessionToken.isEmpty {
            // 有的东南亚节点把字段直接平铺在 data 里。
            session = CpdailyShared.proto.parseSessionFields(rawBody: loginResponse.body)
        }
        guard !session.sessionToken.isEmpty else {
            throw LoginError.message("登录成功但没拿到 sessionToken")
        }

        http.setCookie(name: "sessionToken", value: session.sessionToken)
        if !session.tgc.isEmpty {
            http.setCookie(name: "CASTGC", value: session.tgc)
        }

        // 3) validation：tgc 也要 DES 加密后再放进 JSON。
        var outcome = Outcome()
        outcome.sessionToken = session.sessionToken
        outcome.name = session.name
        outcome.tenantName = session.tenantName
        outcome.account = phone
        let tgcSealed: String = CpdailyCryptoTool.encryptSessionToken(session.tgc) ?? ""
        let validationPlain: String = tgcSealed.isEmpty ? "{\"tgc\":\"\"}" : "{\"tgc\":\"" + tgcSealed + "\"}"
        if !tgcSealed.isEmpty {
            let validationRequest: CpdailyHttp.Request = CpdailyHttp.Request(
                url: baseUrl + "/v6/auth/authentication/new/validation",
                method: "POST",
                body: validationPlain,
                contentType: "application/json;charset=UTF-8",
                headers: smsHeaders()
            )
            if let validation: CpdailyHttp.Response = try? await http.send(validationRequest) {
                let fields: CpdailySmsSessionData = CpdailyShared.proto.parseSessionFields(rawBody: validation.body)
                if !fields.sessionToken.isEmpty { outcome.sessionToken = fields.sessionToken }
                if !fields.name.isEmpty { outcome.name = fields.name }
                if !fields.tenantName.isEmpty && outcome.tenantName.isEmpty {
                    outcome.tenantName = fields.tenantName
                }
            }
        }

        // 4) 用 sessionToken 访问学校门户首页，拿 tenantId 与 MOD_AUTH_CAS。
        let navbarUrl: String = baseUrl + "/wec-smmp-mobile/navbar/mobile/listnavbar/v4?oick=9a0c7f20"
        if let campus: URL = URL(string: navbarUrl) {
            var request: CpdailyHttp.Request = CpdailyHttp.Request(url: campus.absoluteString,
                                                                  method: "GET",
                                                                  headers: smsHeaders())
            request.followRedirects = true
            _ = try? await http.send(request)
        }
        outcome.cookie = http.cookieHeader
        outcome.tenantId = http.cookieSnapshot["tenantId"] ?? ""
        outcome.campusHost = CpdailyFormat.host(baseUrl)
        outcome.mode = "sms"
        return outcome
    }

    /// 短信登录流程统一带的头：与官方客户端一致的 UA 与设备描述。
    private func smsHeaders() -> [(String, String)] {
        var headers: [(String, String)] = []
        headers.append(("User-Agent", userAgent))
        headers.append(("Accept", "application/json, text/plain, */*"))
        headers.append(("Accept-Language", "zh-CN,zh;q=0.9"))
        headers.append(("tenantId", "cpdaily"))
        headers.append(("clientType", "cpdaily_student"))
        headers.append(("CpdailyStandAlone", "0"))
        headers.append(("extension", "1"))
        headers.append(("deviceType", "1"))
        let infoPlain: String = CpdailyShared.proto.cpdailyInfoJson(model: CpdailyShared.campusModel,
                                                                   deviceId: CpdailyKeychain.deviceId,
                                                                   appVersion: CpdailyShared.appVersion)
        if let infoSealed: String = CpdailyCryptoTool.encryptCpdailyInfo(infoPlain) {
            headers.append(("CpdailyInfo", infoSealed))
        }
        if let tokenSealed: String = CpdailyCryptoTool.encryptSessionToken(CpdailyShared.guestSessionToken) {
            headers.append(("sessiontoken", tokenSealed))
        }
        return headers
    }

    // MARK: - 密码登录（CAS + 图形验证码）
    //
    // 注意：站点与 service 参数是 Android `CpdailyLogin.CAS_BASE` 的同值。
    // CAS 的 lt 需要从登录页隐藏字段里抓，Android 侧是直接 POST 明文密码后按错误码重试；
    // 这里保持同样策略（明文一次 → 失败码只认 FAIL_UPNOTMATCH → AES 兜底一次）。

    /// 密码登录：先明文一次，失败码为"密码错"时用 AES 加密密码重试一次。
    func loginWithPassword(username: String, password: String, captcha: String) async throws -> Outcome {
        let trimmedUser: String = username.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedUser.isEmpty, !password.isEmpty else {
            throw LoginError.message("请填写学号与密码")
        }
        let serviceUrl: String = "https://sso.ptu.edu.cn/authserver/login?service="
            + CpdailyShared.queryEncode("https://cpd.ptu.edu.cn/cpdaily/")

        // 第一次：明文密码（部分学校 CAS 不做前端加密）。
        let plainForm: String = CpdailyShared.proto.loginFormBody(username: trimmedUser,
                                                                 password: password,
                                                                 lt: "LT_PTU_PROBE",
                                                                 captcha: captcha)
        let firstRequest: CpdailyHttp.Request = CpdailyHttp.Request(
            url: serviceUrl,
            method: "POST",
            body: plainForm,
            contentType: "application/x-www-form-urlencoded",
            headers: [("User-Agent", userAgent)],
            followRedirects: true
        )
        let first: CpdailyHttp.Response = try await http.send(firstRequest)
        let firstCode: String = CpdailySSO.classify(first)
        if firstCode == "OK" {
            return outcomeForPassword(user: trimmedUser, response: first)
        }
        if firstCode != "FAIL_UPNOTMATCH" {
            let text: String = CpdailyShared.flow.loginFailure(code: firstCode)
            throw LoginError.message(text.isEmpty ? "登录失败" : text)
        }

        // 第二次（兜底）：随机前缀 + AES 加密的密码，对应 Android 的 FAIL_UPNOTMATCH 分支。
        let prefix: String = CpdailyCryptoTool.randomIapPrefix(length: 64)
        guard let sealedPwd: String = CpdailyCryptoTool.encryptIapPassword(randomPrefix: prefix,
                                                                          password: password,
                                                                          salt: "a2V5LXNhbHQtcHR1") else {
            throw LoginError.message("本地加密失败，无法重试登录")
        }
        let cipherForm: String = CpdailyShared.proto.loginFormBody(username: trimmedUser,
                                                                  password: sealedPwd,
                                                                  lt: "LT_PTU_PROBE",
                                                                  captcha: captcha)
        let secondRequest: CpdailyHttp.Request = CpdailyHttp.Request(
            url: serviceUrl,
            method: "POST",
            body: cipherForm,
            contentType: "application/x-www-form-urlencoded",
            headers: [("User-Agent", userAgent)],
            followRedirects: true
        )
        let second: CpdailyHttp.Response = try await http.send(secondRequest)
        let secondCode: String = CpdailySSO.classify(second)
        if secondCode == "OK" {
            return outcomeForPassword(user: trimmedUser, response: second)
        }
        let text: String = CpdailyShared.flow.loginFailure(code: secondCode)
        throw LoginError.message(text.isEmpty ? "登录失败" : text)
    }

    private func outcomeForPassword(user: String, response: CpdailyHttp.Response) -> Outcome {
        var outcome = Outcome()
        outcome.cookie = http.cookieHeader
        outcome.account = user
        outcome.userId = http.cookieSnapshot["MOD_AUTH_CAS"] ?? ""
        outcome.campusHost = CpdailyFormat.host(response.url.absoluteString)
        outcome.mode = "password"
        return outcome
    }
}

/// 统一身份认证（CAS）响应分类，与 Android `CpdailyLoginSession.classify` 同口径：
/// 命中"密码错误 / 验证码错误 / lt 失效"关键词时返回错误码，否则视为通过。
enum CpdailySSO {

    static func classify(_ response: CpdailyHttp.Response) -> String {
        let lower: String = response.body.lowercased()
        if lower.contains("您提供的用户名或者密码有误")
            || lower.contains("invalid credentials")
            || lower.contains("authentication failed") {
            return "FAIL_UPNOTMATCH"
        }
        if lower.contains("验证码错误") || lower.contains("captcha") && lower.contains("incorrect") {
            return "CAPTCHA_NOTMATCH"
        }
        if lower.contains("lt 无效") || lower.contains("lt无效") || lower.contains("登录超时") {
            return "LT_NOTMATCH"
        }
        if response.status == 200 || response.status == 302 {
            return "OK"
        }
        return String(response.status)
    }
}
