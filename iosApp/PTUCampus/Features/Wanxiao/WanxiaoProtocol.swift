//
//  WanxiaoProtocol.swift
//  PTUCampus
//
//  完美校园主站（app.17wanxiao.com/campus）协议：常量 + 报文构造 + 响应解析。
//
//  与 Android `net/WanxiaoClient.kt` 一一对应：
//   1. POST cam_iface46/exchangeSecretkey.action            → 拿 session（= token）与 key
//   2. POST cam_iface46/loginnew.action                      → 密码登录（password 是 3DES 后的 JSON 数组）
//   3. POST cam_iface46/gainMatrixCaptcha.action             → 发短信验证码
//   4. POST cam_iface46/registerUsersByTelAndLoginNew.action → 手机号 + 验证码登录
//   5. POST reportedh5.17wanxiao.com/api/clock/school/getUserInfo → 登录后的用户信息
//
//  所有请求体都是 3DES(JSON, key[:24])，HTTP 层强制 charset=UTF-8；
//  这里只放「纯字符串 → 纯字符串」的解析，网络代码在 WanxiaoClient / WanxiaoEnergyClient / WanxiaoYktClient。
//

import Foundation

enum WanxiaoProtocol {

    // MARK: - 常量

    static let base = "https://app.17wanxiao.com/campus/"
    static let exchangePath = "cam_iface46/exchangeSecretkey.action"
    static let loginPasswordPath = "cam_iface46/loginnew.action"
    static let smsSendPath = "cam_iface46/gainMatrixCaptcha.action"
    static let smsLoginPath = "cam_iface46/registerUsersByTelAndLoginNew.action"
    static let userInfoURL = "https://reportedh5.17wanxiao.com/api/clock/school/getUserInfo"

    static let appCode = "M002"
    static let wanxiaoVersion = "10558101"
    static let systemType = "android"
    static let deviceModel = "Redmi K20 Pro Premium Edition"
    static let userAgent = "Dalvik/2.1.0 (Linux; U; Android 11; Redmi K20 Pro Premium Edition Build/RKQ1.200826.002)"

    /// 一卡通（YKT）接口。
    static let yktHost = "https://server.59wanmei.com"
    static let yktPath = "/YKT_Interface/xyk"
    static let yktMethodBaseInfo = "XYK_BASE_INFO"
    static let yktMethodTradeDetail = "XYK_TRADE_DETAIL"
    static let yktUserAgent = "Mozilla/5.0 (Linux; Android 15; PKG110 Build/AP3A.240905.015.A2; wv) " +
        "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/144.0.7559.132 Mobile Safari/537.36 " +
        "Wanxiao/5.8.9 Wmxy/5.8.36"

    /// 智能水电 H5（SWAEEncryptServlet）。
    static let swaeOrigin = "https://xqh5.17wanxiao.com"
    static let swaeLoginURL = "https://xqh5.17wanxiao.com/smartWaterAndElectricityService/login"
    static let swaeServletURL = "https://xqh5.17wanxiao.com/smartWaterAndElectricityService/SWAEEncryptServlet"
    static let swaeIndexURL = "https://xqh5.17wanxiao.com/userwaterelec/index.html"
    static let swaeCustomerCode = "1355"
    static let swaeTokenName = "smartWaterAndElectricityToken"
    static let swaeUserAgent = "Mozilla/5.0 (Linux; Android 15; PKG110 Build/AP3A.240905.015.A2; wv) " +
        "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/144.0.7559.132 Mobile Safari/537.36 " +
        "Wanxiao/5.8.36 Wmxy/5.8.36"

    // MARK: - 报文

    struct Exchange: Equatable {
        var session: String
        var key: String
        /// 3DES 实际使用的 24 字符密钥。
        var appKey: String { return String(key.prefix(24)) }
    }


    struct UserProfile: Equatable {
        var username: String
        var customerName: String
        var studentNo: String
        var customerId: String
    }

    /// `exchangeSecretkey` 的明文响应：{"session":"…","key":"…"}（个别版本外面包了一层引号）。
    /// 返回 nil 表示报文不可用，由调用方转成 WanxiaoError.protocolBroken。
    static func exchange(from text: String) -> Exchange? {
        var trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.hasPrefix("\"") && trimmed.hasSuffix("\"") && trimmed.count >= 2 {
            trimmed = String(trimmed.dropFirst().dropLast())
            trimmed = trimmed.replacingOccurrences(of: "\\\"", with: "\"")
        }
        guard let object = WanxiaoJSON.parseObject(trimmed) else { return nil }
        let session = WanxiaoJSON.text(object["session"]) ?? ""
        let key = WanxiaoJSON.text(object["key"]) ?? ""
        if session.isEmpty || key.count < 24 { return nil }
        return Exchange(session: session, key: key)
    }

    /// 密码登录表单；`password` 是「3DES(jsonArray([密文]))」再 base64。
    static func loginPasswordBody(deviceId: String, account: String, passwordCipher: String) -> String {
        let wrapped = WanxiaoJSON.arrayText([passwordCipher])
        let fields: [(String, String)] = [
            ("appCode", appCode),
            ("deviceId", deviceId),
            ("deviceModel", deviceModel),
            ("deviceSysVersion", "11"),
            ("loginType", "1"),
            ("password", wrapped),
            ("requestMethod", loginPasswordPath),
            ("systemType", systemType),
            ("type", "1"),
            ("userName", account),
            ("wanxiaoVersion", wanxiaoVersion),
        ]
        return WanxiaoJSON.objectText(fields)
    }

    /// 手机号 + 验证码登录表单。
    static func smsLoginBody(deviceId: String, mobile: String, smsCode: String) -> String {
        let fields: [(String, String)] = [
            ("appCode", appCode),
            ("deviceId", deviceId),
            ("deviceModel", deviceModel),
            ("deviceSysVersion", "11"),
            ("loginType", "2"),
            ("mobile", mobile),
            ("sms", smsCode),
            ("requestMethod", smsLoginPath),
            ("systemType", systemType),
            ("type", "2"),
            ("userName", mobile),
            ("wanxiaoVersion", wanxiaoVersion),
        ]
        return WanxiaoJSON.objectText(fields)
    }

    /// 发送短信验证码表单。
    static func smsSendBody(deviceId: String, mobile: String) -> String {
        let fields: [(String, String)] = [
            ("action", "registAndLogin"),
            ("appCode", appCode),
            ("deviceId", deviceId),
            ("deviceModel", deviceModel),
            ("deviceSysVersion", "11"),
            ("mobile", mobile),
            ("requestMethod", smsSendPath),
            ("systemType", systemType),
            ("type", "sms"),
            ("wanxiaoVersion", wanxiaoVersion),
        ]
        return WanxiaoJSON.objectText(fields)
    }

    /// 业务请求信封：{"session":…,"data":…}。
    static func signedBody(session: String, data: String) -> String {
        return WanxiaoJSON.objectText([("session", session), ("data", data)])
    }

    // MARK: - 响应

    /// 发码响应：result_ 为 true 时返回服务端提示。
    static func smsSendMessage(from text: String) -> WanxiaoResult<String> {
        guard let root: [String: Any] = WanxiaoJSON.parseObject(text) else {
            return .failure(.protocolBroken("验证码响应不是 JSON"))
        }
        let success: Bool = WanxiaoJSON.bool(root["result_"]) ?? WanxiaoJSON.bool(root["success"]) ?? false
        let message: String = WanxiaoJSON.text(root["message_"]) ?? WanxiaoJSON.text(root["message"]) ?? ""
        if !success {
            return .failure(.business(message.isEmpty ? "验证码发送失败" : message,
                                      code: WanxiaoJSON.text(root["code_"]) ?? ""))
        }
        return .success(message.isEmpty ? "验证码已发送" : message)
    }

    /// 用户信息响应：{"result_":true,"userInfo":{…}}。
    static func profile(from text: String) -> WanxiaoResult<UserProfile> {
        guard let root: [String: Any] = WanxiaoJSON.parseObject(text) else {
            return .failure(.protocolBroken("用户信息不是 JSON"))
        }
        let success: Bool = WanxiaoJSON.bool(root["result_"]) ?? WanxiaoJSON.bool(root["success"]) ?? false
        if !success {
            let message: String = WanxiaoJSON.text(root["message_"]) ?? WanxiaoJSON.text(root["message"]) ?? "用户信息获取失败"
            return .failure(.auth(message))
        }
        guard let info: [String: Any] = WanxiaoJSON.asObject(root["userInfo"]) ?? WanxiaoJSON.asObject(root["data"]) else {
            return .failure(.protocolBroken("用户信息缺少 userInfo"))
        }
        return .success(UserProfile(
            username: WanxiaoJSON.text(info["username"]) ?? "",
            customerName: WanxiaoJSON.text(info["customerName"]) ?? "",
            studentNo: WanxiaoJSON.text(info["stuNo"]) ?? "",
            customerId: WanxiaoJSON.text(info["customerId"]) ?? ""
        ))
    }

    // MARK: - 字段挑选

    static let outIdKeys = ["ecardOutid", "authStuNo", "outid", "outId", "stuNo", "userSn", "account"]

    /// 学号/工号（水电、一卡通的 outid）：按 outIdKeys 顺序取第一个非空。
    static func pickOutId(_ user: [String: Any]?) -> String? {
        guard let user: [String: Any] = user else { return nil }
        for key in outIdKeys {
            if let value: String = WanxiaoJSON.text(user[key]), !value.isEmpty {
                return value
            }
        }
        for (key, value) in user {
            if key.lowercased() == "outid" || key.lowercased() == "out_id" {
                if let text: String = WanxiaoJSON.text(value), !text.isEmpty { return text }
            }
        }
        return nil
    }

    /// 展示名：姓名 > 昵称 > 手机号。
    static func pickDisplayName(_ user: [String: Any]?) -> String? {
        guard let user: [String: Any] = user else { return nil }
        let keys: [String] = ["name", "realName", "userName", "nickName", "nickname", "mobile", "phone"]
        for key in keys {
            if let value: String = WanxiaoJSON.text(user[key]), !value.isEmpty { return value }
        }
        return nil
    }

    static func pickSchool(_ user: [String: Any]?) -> String? {
        guard let user: [String: Any] = user else { return nil }
        let keys: [String] = ["schoolName", "customerName", "school", "dpName"]
        for key in keys {
            if let value: String = WanxiaoJSON.text(user[key]), !value.isEmpty { return value }
        }
        return nil
    }

    // MARK: - 金额

    /// 一卡通金额：12.34 / "12.34" / 1234 都按元；14 位以上按分（服务端老接口返回分值）。
    static func parseFare(_ text: String) -> Double {
        let cleaned = text.replacingOccurrences(of: ",", with: "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        if cleaned.isEmpty { return 0 }
        guard let value = Double(cleaned) else { return 0 }
        let digits = cleaned.filter { $0.isNumber }
        if !cleaned.contains(".") && digits.count >= 14 {
            return value / 100
        }
        return value
    }

    /// 水电单价：服务端 price 单位是「分/kWh」（0.533 元 → 53.3）。
    static func priceToYuan(_ value: Double) -> Double {
        return value / 100
    }

    /// 是否为「12.34」这样的纯小数（含负号）。
    static func isPlainDecimal(_ text: String) -> Bool {
        if text.isEmpty { return false }
        var seenDot = false
        var digits = 0
        for (index, ch) in text.enumerated() {
            if ch == "-" && index == 0 { continue }
            if ch == "." {
                if seenDot { return false }
                seenDot = true
                continue
            }
            if ch.isNumber {
                digits += 1
                continue
            }
            return false
        }
        return digits > 0
    }
}
