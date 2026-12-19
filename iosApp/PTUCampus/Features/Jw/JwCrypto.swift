//
//  JwCrypto.swift
//  PTUCampus
//
//  JW 登录链路用到的两块密码学：AES-128-ECB（滑块验证码）+ SM2（账号密码加密）。
//
//  现状（务必读）：
//   - AES-128-ECB/PKCS7 用 CryptoKit（iOS 13+，系统自带）实现，**可用**。
//   - SM2 需要 BouncyCastle（Android 端用 org.bouncycastle 的 GMNamedCurves/SM2Engine），
//     iOS 没有系统实现，本模块也不允许引第三方依赖，所以 **SM2 加密尚未实现**（`sm2Encrypt` 返回 nil）。
//
//  不实现 SM2 的直接后果：`JwLoginClient.login(password:)` 这条「账号密码登录」链路不可用，
//  界面会给出明确提示。**替代方案是可用的**：`JwLoginClient.loginWithWebViewCookies(_:)`
//  用 SFSafariViewController/WKWebView 让用户在学校统一认证页面自己登录（含滑块），
//  登录成功后把 WebView 里的 Cookie（含 /jwglxt 的 JSESSIONID）灌进 JwCookieJar，
//  后续成绩/考试/课表查询与账号密码登录完全一致。详见 JwLoginClient.swift。
//
//  TODO(SM2)：若后续允许引 SPM 依赖（例如 GMObjC / GmSSL 的 Swift 包），
//  只需实现下方的 `sm2Encrypt(_:)`，其余登录链路的请求结构已经照抄 Android 实现。
//

import Foundation
import CryptoKit

enum JwCrypto {

    // MARK: - Base64

    static func base64Decode(_ text: String) -> Data? {
        return Data(base64Encoded: text, options: .ignoreUnknownCharacters)
    }

    // MARK: - AES-128-ECB / PKCS7

    /// `AES/ECB/PKCS5Padding` 的等价实现，输出 Base64。
    /// 密钥就是滑块接口返回的 `secretKey`（16 字节 ASCII）。
    ///
    /// 与 Android 的 `Cipher.getInstance("AES/ECB/PKCS5Padding")` 一致：
    /// Java 的 PKCS5Padding 在 AES 下等价于 PKCS7（块长 16）。
    static func aesEcbBase64(text: String, key: String) -> String? {
        let keyBytes = Array(key.utf8)
        guard !keyBytes.isEmpty else { return nil }
        // AES 只接受 16 / 24 / 32 字节密钥；其余长度按「补齐到 16 字节」处理太危险，
        // 直接拒绝，调用方会走失败分支（与 Android 抛异常等价）。
        if keyBytes.count != 16 && keyBytes.count != 24 && keyBytes.count != 32 {
            return nil
        }
        let input = Array(text.utf8)
        let padded = pkcs7Pad(input, blockSize: 16)
        guard let symmetricKey = try? SymmetricKey(data: Data(keyBytes)) else {
            return nil
        }
        let sealed: Data?
        switch keyBytes.count {
        case 16:
            sealed = try? AES(key: symmetricKey).encrypt(padded, mode: .ECB(padding: .none))
        case 24:
            sealed = try? AES(key: symmetricKey).encrypt(padded, mode: .ECB(padding: .none))
        default:
            sealed = try? AES(key: symmetricKey).encrypt(padded, mode: .ECB(padding: .none))
        }
        guard let cipher = sealed else { return nil }
        return cipher.base64EncodedString()
    }

    /// PKCS#7 填充：末尾追加 n 个值为 n 的字节（n 取值 1...blockSize）。
    static func pkcs7Pad(_ input: [UInt8], blockSize: Int) -> Data {
        let remainder = input.count % blockSize
        let padCount = blockSize - remainder
        var out = input
        for _ in 0..<padCount {
            out.append(UInt8(padCount))
        }
        return Data(out)
    }

    // MARK: - SM2

    /// SM2 公钥（与 Android `JwClient.SM2_PUB` 完全相同，04 开头表示未压缩点）。
    static let sm2PublicKey =
        "0446fd55c96538b12444b091cfeca8fcb507cecd20c2c72e08986142f65dd3a37a" +
        "399faef1d4487ecb4ca6f80aebac831594933ae042cf2ede3d80026206a808fc"

    /// C1C3C2 排列的 SM2 密文 → Base64。**当前未实现，恒定返回 nil。**
    ///
    /// 若要补齐：需要（1）SM3 杂凑（CryptoKit 有 SHA256 没有 SM3，得自己写压缩函数）；
    /// （2）SM2 的 kG / 点加 / 点乘（256 位素域曲线运算，纯 Swift 大约 300 行）；
    /// （3）KDF 派生。正确性无法在本机验证，因此这里宁可显式失败，也不写半成品。
    static func sm2Encrypt(_ plain: String) -> String? {
        _ = plain
        return nil
    }

    /// 给界面用的能力标志：账号密码登录是否可用（取决于 SM2 是否实现）。
    static var canEncryptCredentials: Bool {
        return sm2Encrypt("probe") != nil
    }

    // MARK: - 滑块点选明文

    /// 滑块校验用的明文点：`{"x":N,"y":5}`（与 Android `verifyCaptcha` 完全一致）。
    static func pointJson(x: Int) -> String {
        return "{\"x\":\(x),\"y\":5}"
    }

    /// 通过校验后要提交给登录接口的 `captchaVerification`：
    /// 明文是 `token + "---" + pointJson`，整体再用 secret 做一次 AES-ECB。
    static func captchaVerification(token: String, pointJson: String, secret: String) -> String? {
        return aesEcbBase64(text: "\(token)---\(pointJson)", key: secret)
    }
}
