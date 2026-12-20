//
//  JwCrypto.swift
//  PTUCampus
//
//  JW 登录链路用到的两块密码学：
//   - AES-128-ECB（滑块验证码点选结果）—— CryptoKit 实现；
//   - SM2（账号密码加密）—— 共享模块 `Sm2` 实现（commonMain 里与 Android 同一份代码，
//     用 BouncyCastle 反向解密验证过），Swift 侧只负责调用与十六进制编码。
//
//  账号密码登录因此可用；网页登录（WKWebView 拿 Cookie）仍是滑块连续失败时的兜底，
//  两条通道最终都落到同一个 `JwCookieJar` 会话上，后续查询完全一致。
//

import Foundation
import CryptoKit
import Shared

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
        guard let sealed = try? AES(key: symmetricKey).encrypt(padded, mode: .ECB(padding: .none)) else {
            return nil
        }
        return sealed.base64EncodedString()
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

    /// 用教务公钥加密账号/密码，返回 `C1C3C2` 的小写十六进制（与 Android 一致）。
    ///
    /// 实现、曲线运算和 SM3/KDF 都在 `shared/.../sm/Sm2.kt`；`Sm2BcTest` 会用
    /// BouncyCastle 解密回原文，避免「自己加密自己解」的假验证。
    static func sm2Encrypt(_ plain: String) -> String? {
        return Sm2.shared.encrypt(plain: plain, publicKeyHex: sm2PublicKey)
    }

    /// 给界面用的能力标志：账号密码登录是否可用。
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
