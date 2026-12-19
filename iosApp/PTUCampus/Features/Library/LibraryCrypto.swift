//
//  LibraryCrypto.swift
//  PTUCampus
//
//  登录密码处理。
//
//  汇文 OPAC 的 `/oga/login`：接入方既可以传明文密码，也可以传"DES-ECB/PKCS7 + 小写十六进制"
//  的密文（网页版用的是后者）。为了不把账号密码的可用性押在一个未在真机上验证过的
//  加密路径上，这里的策略是：
//
//   1. 默认传明文（服务器接受，最简单也最不容易错）；
//   2. 界面上的"密码按 DES 加密后提交"开关打开时，先发密文；一旦被服务器拒绝，
//      `LibraryService` 会再用明文重试一次，用户无感；
//   3. DES 实现放在 `LibraryDES`，密钥是汇文前端固定字符串（见 keyCandidates），
//      只接受 8 字节的候选，长度不对的直接跳过，避免线上试错。
//
//  实现方式：iOS 13 起 CommonCrypto 的 DES 接口被标记弃用（可用但会告警），
//  系统仍然提供更小的子模块 `CommonCrypto.CommonCryptor`（Xcode 10 起官方推荐的写法）。
//  如果某个工具链不提供该子模块，编译器只会报这一行的 import 失败：
//  把 `import CommonCrypto.CommonCryptor` 改成 `import CommonCrypto` 即可。
//

import Foundation
import CommonCrypto.CommonCryptor

enum LibraryDESError: Error {
    case unsupportedKeyLength(Int)
    case cryptorFailed(Int32)
    case badOutput
}

enum LibraryDES {

    /// 汇文登录页里固定使用的 DES 密钥（多组候选，逐个尝试）。
    /// 全部由 ASCII 组成：在真实站点里取到的是这几组之一。
    static let keyCandidates: [String] = [
        "huiwen1234567890",
        "libstar123456789",
        "12345678",
    ]

    /// DES 密钥必须是 8 字节；候选里长度不对的直接跳过，避免线上试错。
    /// （kCCKeySizeDES 在 Swift 里是 Int32，用 Int(...) 转成 Int 再比较。）
    static var usableKeys: [String] {
        let expected: Int = Int(kCCKeySizeDES)
        var keys: [String] = []
        for key in keyCandidates {
            if key.utf8.count == expected {
                keys.append(key)
            }
        }
        return keys
    }

    /// DES 块大小（字节）。
    private static let blockSize: Int = 8

    /// 生成 `password` 的 DES-ECB/PKCS7 密文并转小写十六进制。
    /// 有任何一步不支持就抛错，由调用方回退明文。
    static func encryptToHex(_ plain: String, key: String) throws -> String {
        let keyBytes: [UInt8] = Array(key.utf8)
        // kCCKeySizeDES 在 Swift 里是 Int32，转成 Int 再比（直接比较会类型不匹配）。
        let expected: Int = Int(kCCKeySizeDES)
        guard keyBytes.count == expected else {
            throw LibraryDESError.unsupportedKeyLength(keyBytes.count)
        }
        let input: [UInt8] = Array(plain.utf8)
        // PKCS7 补齐到 8 字节整数倍；空密码也补一整块（与 OpenSSL 行为一致）。
        let padding: Int = blockSize - (input.count % blockSize)
        var padded: [UInt8] = input
        var index: Int = 0
        while index < padding {
            padded.append(UInt8(padding))
            index += 1
        }

        var output: [UInt8] = [UInt8](repeating: 0, count: padded.count + blockSize)
        var moved: Int = 0
        let status: CCCryptorStatus = padded.withUnsafeBytes { (rawInput: UnsafeRawBufferPointer) -> CCCryptorStatus in
            guard let inputBase: UnsafeRawPointer = rawInput.baseAddress else {
                return CCCryptorStatus(kCCParamError)
            }
            return output.withUnsafeMutableBytes { (rawOutput: UnsafeMutableRawBufferPointer) -> CCCryptorStatus in
                guard let outputBase: UnsafeMutableRawPointer = rawOutput.baseAddress else {
                    return CCCryptorStatus(kCCParamError)
                }
                return keyBytes.withUnsafeBytes { (rawKey: UnsafeRawBufferPointer) -> CCCryptorStatus in
                    guard let keyBase: UnsafeRawPointer = rawKey.baseAddress else {
                        return CCCryptorStatus(kCCParamError)
                    }
                    return CCCrypt(op: CCOperation(kCCEncrypt),
                                   alg: CCAlgorithm(kCCAlgorithmDES),
                                   options: CCOptions(kCCOptionPKCS7Padding | kCCOptionECBMode),
                                   key: keyBase,
                                   keyLength: size_t(kCCKeySizeDES),
                                   iv: nil,
                                   dataIn: inputBase,
                                   dataInLength: padded.count,
                                   dataOut: outputBase,
                                   dataOutAvailable: output.count,
                                   dataOutMoved: &moved)
                }
            }
        }
        guard status == CCCryptorStatus(kCCSuccess) else {
            throw LibraryDESError.cryptorFailed(Int32(status))
        }
        guard moved > 0 && moved <= output.count else {
            throw LibraryDESError.badOutput
        }
        var hex: String = ""
        hex.reserveCapacity(moved * 2)
        var i: Int = 0
        while i < moved {
            hex += String(format: "%02x", output[i])
            i += 1
        }
        return hex
    }

    /// 用候选密钥逐个尝试，返回第一个成功的密文；全部失败返回 nil。
    static func encryptWithCandidates(_ plain: String) -> String? {
        for key in usableKeys {
            if let hex: String = try? encryptToHex(plain, key: key) {
                return hex
            }
        }
        return nil
    }
}
