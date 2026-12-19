import CommonCrypto
import Foundation
import Shared

/// 今日校园 first_v4 协议用到的密码学原语（CommonCrypto 实现）。
///
/// 与 Android `cpdaily/CpdailyCrypto.kt` 逐项对照：
///
/// | 用途                        | Android                                   | iOS（本文件）                                    |
/// |-----------------------------|-------------------------------------------|--------------------------------------------------|
/// | 签到 bodyString             | AES/CBC/PKCS5Padding，key=hru89rwr87Nthifa | AES-128-CBC + kCCOptionPKCS7Padding              |
/// | 短信 a 字段 / 登录 data     | AES/CBC/PKCS5Padding，key=fafUY9659kyengTR | AES-128-CBC + kCCOptionPKCS7Padding              |
/// | Cpdaily-Extension 头        | DES/CBC/PKCS5Padding，key=b3L26XNL         | DES-CBC + kCCOptionPKCS7Padding（PKCS5 == PKCS7）|
/// | CpdailyInfo 头              | DES/CBC/PKCS5Padding，key=ST83=@XV         | DES-CBC + kCCOptionPKCS7Padding                  |
/// | sessiontoken 头             | DES/CBC/PKCS5Padding，key=XCE927==         | DES-CBC + kCCOptionPKCS7Padding                  |
/// | IAP 密码                    | AES/CBC/PKCS5Padding，key=salt[:16]        | AES-128-CBC，salt 用 0 补齐/截断到 16 字节        |
///
/// 编码约定（两端必须一致，否则服务端解不开）：
/// - key / IV 都是 **原始字节**：key 取 UTF-8 文本的字节（AES 16 字节 / DES 8 字节），
///   不是十六进制字符串；两个 AES 流程共用 IV = 01 02 03 04 05 06 07 08 09 01 02 03 04 05 06 07。
/// - 密文输出 **标准 Base64（带 '=' 补齐、无换行）**，等同 Java `Base64.getEncoder()`；
///   iOS 的 `base64EncodedString()` 默认就是这一种。
/// - 短信信封的 a 字段按每 60 列插一个空格折行（官方客户端行为，解码方忽略空白）。
enum CpdailyCryptoTool {

    // MARK: - 密钥与 IV（与 shared 的 CpdailyProto 常量一一对应）

    static let attAesKey: [UInt8] = Array("hru89rwr87Nthifa".utf8)
    static let smsAesKey: [UInt8] = Array("fafUY9659kyengTR".utf8)
    static let attDesKey: [UInt8] = Array("b3L26XNL".utf8)
    static let infoDesKey: [UInt8] = Array("ST83=@XV".utf8)
    static let smsDesKey: [UInt8] = Array("XCE927==".utf8)

    /// 01 02 03 04 05 06 07 08 09 01 02 03 04 05 06 07
    static let attAesIV: [UInt8] = [1, 2, 3, 4, 5, 6, 7, 8, 9, 1, 2, 3, 4, 5, 6, 7]

    /// 01 02 03 04 05 06 07 08
    static let desIV: [UInt8] = [1, 2, 3, 4, 5, 6, 7, 8]

    // MARK: - 对上层暴露的五个流程

    /// 签到 bodyString：AES-128-CBC / PKCS7。
    static func encryptBodyString(_ plain: String) -> String? {
        aesEncryptBase64(plain, key: attAesKey, iv: attAesIV)
    }

    /// 短信登录 a 字段：AES-128-CBC / PKCS7 + 60 列折行。
    static func encryptSmsData(_ plain: String) -> String? {
        guard let base64 = aesEncryptBase64(plain, key: smsAesKey, iv: attAesIV) else { return nil }
        return CpdailyShared.mimeWrap(base64, width: 60)
    }

    /// 解密 App 返回的登录 data：先去掉折行空白，再 AES-128-CBC / PKCS7。
    static func decryptSmsData(_ text: String) -> String? {
        let compact = text.filter { !$0.isWhitespace }
        guard let data = Data(base64Encoded: compact) else { return nil }
        guard let plain = aesDecrypt(data, key: smsAesKey, iv: attAesIV) else { return nil }
        return String(data: plain, encoding: .utf8)
    }

    /// 请求头 Cpdaily-Extension：DES-CBC / PKCS5。
    static func encryptDeviceInfo(_ plain: String) -> String? {
        desEncryptBase64(plain, key: attDesKey)
    }

    /// 请求头 CpdailyInfo：DES-CBC / PKCS5。
    static func encryptCpdailyInfo(_ plain: String) -> String? {
        desEncryptBase64(plain, key: infoDesKey)
    }

    /// 短信登录 sessiontoken 请求头：DES-CBC / PKCS5。
    static func encryptSessionToken(_ token: String) -> String? {
        desEncryptBase64(token, key: smsDesKey)
    }

    /// 统一身份认证 AES 密码：AES-128-CBC / PKCS7，key = salt 的 UTF-8 字节补齐/截断到 16。
    static func encryptIapPassword(randomPrefix: String, password: String, salt: String) -> String? {
        var key = Array(salt.utf8)
        if key.count >= 16 {
            key = Array(key.prefix(16))
        } else {
            key.append(contentsOf: [UInt8](repeating: 0, count: 16 - key.count))
        }
        return aesEncryptBase64(randomPrefix + password, key: key, iv: attAesIV)
    }

    /// IAP 密码前缀：与 Android `randomIapPrefix` 同一字符表。
    static func randomIapPrefix(length: Int) -> String {
        let alphabet = Array("ABCDEFGHJKMNPQRSTWXYZabcdefhijkmnprstwxyz2345678")
        if length <= 0 { return "" }
        var out = ""
        out.reserveCapacity(length)
        for _ in 0..<length {
            let index = Int.random(in: 0..<alphabet.count)
            out.append(alphabet[index])
        }
        return out
    }

    // MARK: - 基础原语

    static func aesEncryptBase64(_ plain: String, key: [UInt8], iv: [UInt8]) -> String? {
        guard let data = plain.data(using: .utf8) else { return nil }
        guard let encrypted = crypt(operation: CCOperation(kCCEncrypt),
                                    algorithm: CCAlgorithm(kCCAlgorithmAES),
                                    key: key,
                                    iv: iv,
                                    data: data) else { return nil }
        return encrypted.base64EncodedString()
    }

    static func aesDecrypt(_ data: Data, key: [UInt8], iv: [UInt8]) -> Data? {
        crypt(operation: CCOperation(kCCDecrypt),
              algorithm: CCAlgorithm(kCCAlgorithmAES),
              key: key,
              iv: iv,
              data: data)
    }

    static func desEncryptBase64(_ plain: String, key: [UInt8]) -> String? {
        guard key.count == kCCKeySizeDES else { return nil }
        guard let data = plain.data(using: .utf8) else { return nil }
        guard let encrypted = crypt(operation: CCOperation(kCCEncrypt),
                                    algorithm: CCAlgorithm(kCCAlgorithmDES),
                                    key: key,
                                    iv: desIV,
                                    data: data) else { return nil }
        return encrypted.base64EncodedString()
    }

    /// Android 的 `AES/CBC/PKCS5Padding` 与 `DES/CBC/PKCS5Padding` 的填充字节都等同于
    /// PKCS7（AES 16 字节块 / DES 8 字节块），所以两端都只需打开 kCCOptionPKCS7Padding。
    private static func crypt(
        operation: CCOperation,
        algorithm: CCAlgorithm,
        key: [UInt8],
        iv: [UInt8],
        data: Data
    ) -> Data? {
        let options = CCOptions(kCCOptionPKCS7Padding)
        let capacity = data.count + kCCBlockSizeAES128 + 16
        var output = Data(count: capacity)
        var moved = 0
        let status: CCCryptorStatus = output.withUnsafeMutableBytes { outputBuffer -> CCCryptorStatus in
            let outputBase = outputBuffer.bindMemory(to: UInt8.self).baseAddress
            return data.withUnsafeBytes { inputBuffer -> CCCryptorStatus in
                let inputBase = inputBuffer.bindMemory(to: UInt8.self).baseAddress
                return CCCrypt(operation,
                               algorithm,
                               options,
                               key,
                               key.count,
                               iv,
                               inputBase,
                               data.count,
                               outputBase,
                               capacity,
                               &moved)
            }
        }
        guard status == CCCryptorStatus(kCCSuccess), moved > 0 else { return nil }
        return output.prefix(moved)
    }

    static func hexString(_ bytes: [UInt8]) -> String {
        var out = ""
        for byte in bytes {
            out += String(format: "%02x", byte)
        }
        return out
    }

    // MARK: - 自检（无法在 Windows 上编译 Swift，所以把已知向量放进 App 里随时可验）

    struct SelfTestResult {
        let passed: Bool
        let lines: [String]
    }

    /// 向量由 Python pycryptodome + pyDes 独立算出（与 JCE 的 AES/CBC/PKCS5、DES/CBC/PKCS5 逐字节一致）。
    static func selfTest() -> SelfTestResult {
        var lines: [String] = []
        var passed = true

        func check(_ name: String, _ actual: String?, _ expected: String) {
            let value = actual ?? "<nil>"
            let ok = value == expected
            if !ok { passed = false }
            lines.append((ok ? "✅ " : "❌ ") + name + " = " + value + (ok ? "" : "（期望 " + expected + "）"))
        }

        check("AES-128-CBC/PKCS7(\"hello\")", aesEncryptBase64("hello", key: attAesKey, iv: attAesIV), "gUl3aLjrn/7tRxFzeHdVJw==")
        check("DES-CBC/PKCS5(\"hello\", b3L26XNL)", desEncryptBase64("hello", key: attDesKey), "pKHYjbhwMQk=")
        check("DES-CBC/PKCS5(\"hello\", XCE927==)", desEncryptBase64("hello", key: smsDesKey), "GLSw7YZiPE4=")
        check("AES 短信 a 字段(13800001111)", encryptSmsData("13800001111"), "+dSZov/oexjs0IMaRoqIHQ==")
        check("AES 解密回环", decryptSmsData("+dSZov/oexjs0IMaRoqIHQ=="), "13800001111")
        check("key hex", hexString(attAesKey), "687275383972777238374e7468696661")
        check("iv hex", hexString(attAesIV), "01020304050607080901020304050607")

        // 报文级向量：明文直接取自 shared 的 submitFormJson / deviceInfoJson 输出
        // （Python 端用同一组明文 hex 独立复算），顺带覆盖 mimeWrap 的 60 列折行。
        let fencePlain = "{\"longitude\":119.053414,\"latitude\":25.512666,\"isMalposition\":0,"
            + "\"abnormalReason\":\"\",\"signPhotoUrl\":\"\",\"position\":\"莆田学院(紫霄校区)\","
            + "\"ticket\":\"\",\"uaIsCpadaily\":true,\"signInstanceWid\":\"WID1\"}"
        let fenceCipher = CpdailyShared.mimeWrap(aesEncryptBase64(fencePlain, key: attAesKey, iv: attAesIV) ?? "", width: 60)
        check("签到报文长度", String(fencePlain.utf8.count), "198")
        check("签到报文首行", fenceCipher.components(separatedBy: "\n").first,
              "I+AM6/tRdSpu4tL+y32LW+oofPD83wPDEt7Ak1YpyVM66MwReXP2k6J0Q7FUNWKHxygt3JyhJaHS2l6e3j5q")
        check("签到报文行数", String(fenceCipher.components(separatedBy: "\n").count), "5")

        let devicePlain = "{\"systemName\":\"android\",\"systemVersion\":\"13\",\"model\":\"PHK110\","
            + "\"deviceId\":\"DEV-1\",\"appVersion\":\"9.9.28\",\"lon\":119.05,\"lat\":25.5,\"userId\":\"2021001\"}"
        check("加密设备描述长度", String(devicePlain.utf8.count), "146")
        // 只比前 32 个字符，避免把整段密文抄进源码。
        check("加密设备描述首行", String((desEncryptBase64(devicePlain, key: attDesKey) ?? "").prefix(32)),
              "6XkC1UAk07fK0uTaGPUu77i/+r7j/o1J")
        return SelfTestResult(passed: passed, lines: lines)
    }
}
