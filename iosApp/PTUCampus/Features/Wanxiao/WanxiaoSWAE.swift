//
//  WanxiaoSWAE.swift
//  PTUCampus
//
//  智能水电（宿舍电表/水表）的 SWAE 加密协议，对应 Android `net/WanxiaoSwae.kt`。
//
//  报文形态（明文）：
//     {"param":{"cmd":"getbindroom","timestamp":"20260101120000123","account":"202613..."},
//      "customercode":"1355","method":"…"}
//  用 AES-128-ECB(key = keyFor(timestamp, randomStr)) 加密后 base64，放进 jmData 字段：
//     {"randomStr":"…","timestamp":"…","jmData":"<base64>"}
//
//  keyFor：把 timestamp 的数字折叠成 n = (10n + d) % 8，
//          奇数取前 6 位、偶数取后 6 位，再拼 10 位随机串 → 16 字符密钥。
//

import Foundation

enum WanxiaoSWAE {

    /// 请求参数（除 cmd/account 外的字段都会拼进 param；值统一转字符串）。
    struct Call {
        var cmd: String
        var account: String
        var extra: [(String, String)]

        init(cmd: String, account: String, extra: [(String, String)] = []) {
            self.cmd = cmd
            self.account = account
            self.extra = extra
        }
    }

    /// 明文报文。
    static func plainBody(_ call: Call, timestamp: String) -> String {
        var pairs: [(String, String)] = []
        pairs.append(("cmd", call.cmd))
        for item in call.extra where !item.0.isEmpty {
            pairs.append((item.0, item.1))
        }
        pairs.append(("account", call.account))
        pairs.append(("timestamp", timestamp))
        let param: String = WanxiaoJSON.objectText(pairs)
        let root: [(String, String)] = [
            ("param", ""),
            ("customercode", WanxiaoProtocol.swaeCustomerCode),
            ("method", call.cmd),
        ]
        // param 是对象而不是字符串，这里手工拼（objectText 只接受字符串值）。
        return "{\"param\":" + param +
            ",\"customercode\":" + WanxiaoJSON.quote(root[1].1) +
            ",\"method\":" + WanxiaoJSON.quote(root[2].1) + "}"
    }

    /// 请求时间戳：yyyyMMddHHmmss + 不补零的毫秒。
    static func requestTimestamp(_ date: Date) -> String {
        return WanxiaoCrypto.swaeRequestTimestamp(date)
    }

    /// 密钥派生。
    static func keyFor(timestamp: String, random: String) -> String {
        return WanxiaoCrypto.swaeKey(timestamp: timestamp, random: random)
    }

    /// 构造加密后的请求体（jmData 形态）。
    static func buildRequest(_ call: Call, date: Date, random: String) -> String {
        let timestamp: String = requestTimestamp(date)
        let plain: String = plainBody(call, timestamp: timestamp)
        let key: String = keyFor(timestamp: timestamp, random: random)
        let encrypted: String = WanxiaoCrypto.aesEncrypt(plain, key: key)
        let pairs: [(String, String)] = [
            ("randomStr", random),
            ("timestamp", timestamp),
            ("jmData", encrypted),
        ]
        return WanxiaoJSON.objectText(pairs)
    }

    /// 响应信封：{"timestamp":"…","randomStr":"…","jmData":"…"} → 解密后的明文。
    /// 没有 jmData 时视为明文信封（部分接口直接回明文）。
    static func decryptEnvelope(_ text: String) -> String? {
        guard let root: [String: Any] = WanxiaoJSON.parseObject(text) else {
            return nil
        }
        guard let cipherText: String = WanxiaoJSON.text(root["jmData"]) else {
            return text
        }
        let timestamp: String = WanxiaoJSON.text(root["timestamp"]) ?? ""
        let random: String = WanxiaoJSON.text(root["randomStr"]) ?? ""
        if timestamp.isEmpty || random.isEmpty {
            return nil
        }
        let key: String = keyFor(timestamp: timestamp, random: random)
        let plain: String = WanxiaoCrypto.aesDecrypt(cipherText, key: key)
        if plain.isEmpty { return nil }
        return plain
    }

    /// 表单编码（unreserved 之外一律 %XX，空格转 +）。
    static func formEncode(_ pairs: [(String, String)]) -> String {
        var parts: [String] = []
        for pair in pairs {
            parts.append(percentEncode(pair.0) + "=" + percentEncode(pair.1))
        }
        return parts.joined(separator: "&")
    }

    static func percentEncode(_ text: String) -> String {
        var out: String = ""
        for byte in text.utf8 {
            let isAlphaNum: Bool = (byte >= 48 && byte <= 57)
                || (byte >= 65 && byte <= 90)
                || (byte >= 97 && byte <= 122)
            if isAlphaNum || byte == 45 || byte == 95 || byte == 46 || byte == 126 {
                out.append(Character(UnicodeScalar(byte)))
            } else if byte == 32 {
                out.append("+")
            } else {
                out.append("%" + WanxiaoBytes.hex([byte]).uppercased())
            }
        }
        return out
    }
}
