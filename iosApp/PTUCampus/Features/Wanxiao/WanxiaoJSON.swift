//
//  WanxiaoJSON.swift
//  PTUCampus
//
//  宽松 JSON 解析 + 构造。完美校园的响应有好几种「不太标准」的写法：
//   - 有的字段是 JSON 字符串再套一层对象（如 ykt 的 body）；
//   - 有的布尔是 "true"/"false" 字符串；
//   - 有的是 1/0；
//   - 有的金额是字符串。
//  因此这里不用 Codable，而是一个容忍类型差异的小型解析器（对应 Android 的 WanxiaoJson.kt）。
//
//  只用 Foundation 的 Scanner / JSONSerialization，语法保守。
//

import Foundation

enum WanxiaoJSON {

    // MARK: - 解析

    /// 允许对象或数组作为根；解析失败或根不是两者之一都返回 nil。
    static func parseObject(_ text: String) -> [String: Any]? {
        let cleaned: String = strip(text)
        if cleaned.isEmpty { return nil }
        if let object: [String: Any] = parseStrict(cleaned) as? [String: Any] {
            return object
        }
        // 部分接口返回的 data 字段是「JSON 字符串」本身，再解一层。
        if let inner: String = parseStrict(cleaned) as? String {
            return parseObject(inner)
        }
        return nil
    }

    static func parseArray(_ text: String) -> [Any]? {
        let cleaned: String = strip(text)
        if cleaned.isEmpty { return nil }
        if let array: [Any] = parseStrict(cleaned) as? [Any] {
            return array
        }
        if let inner: String = parseStrict(cleaned) as? String {
            return parseArray(inner)
        }
        return nil
    }

    /// 解析任意 JSON 文本。先剥掉可能存在的 BOM / 首尾空白 / 外层引号。
    static func parse(_ text: String) -> Any? {
        let cleaned: String = strip(text)
        if cleaned.isEmpty { return nil }
        if let value: Any = parseStrict(cleaned) { return value }
        // 部分接口返回的 data 字段是「JSON 字符串」本身，再解一层。
        if let inner: String = parseStrict(cleaned) as? String {
            return parse(inner)
        }
        return nil
    }

    private static func parseStrict(_ text: String) -> Any? {
        guard let data = text.data(using: .utf8) else { return nil }
        guard let value = try? JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed]) else {
            return nil
        }
        if let fragment = value as? NSNull { return nil }
        return value
    }

    private static func strip(_ text: String) -> String {
        var cleaned = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if cleaned.hasPrefix("\u{FEFF}") {
            cleaned = String(cleaned.dropFirst())
        }
        if cleaned.count >= 2 && cleaned.hasPrefix("\"") && cleaned.hasSuffix("\"") {
            // 只剥一层外层引号（调用方通常拿到的就是 JSON 字符串本身，引号罕见）。
            let inner = String(cleaned.dropFirst().dropLast())
            let trimmed = inner.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmed.hasPrefix("{") || trimmed.hasPrefix("[") {
                return trimmed
            }
        }
        return cleaned
    }

    // MARK: - 取值

    /// 字符串或数字都转成 String；空串返回 nil。
    static func text(_ value: Any?) -> String? {
        guard let value = value else { return nil }
        if value is NSNull { return nil }
        if let text = value as? String {
            let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
            return trimmed.isEmpty ? nil : trimmed
        }
        if let number = value as? NSNumber {
            let double = number.doubleValue
            if number.objCType.pointee == 99 /* 'c' */ || number.objCType.pointee == 66 /* 'B' */ {
                return double != 0 ? "true" : "false"
            }
            if double == double.rounded() && abs(double) < 1e15 {
                return String(Int64(double))
            }
            return String(double)
        }
        if let array = value as? [Any], array.isEmpty {
            return nil
        }
        if let dictionary = value as? [String: Any], dictionary.isEmpty {
            return nil
        }
        return nil
    }

    static func text(_ value: Any?, default fallback: String) -> String {
        return text(value) ?? fallback
    }

    /// 布尔：true/"true"/"1"/1 都算真。
    static func bool(_ value: Any?) -> Bool? {
        guard let value = value else { return nil }
        if value is NSNull { return nil }
        if let number = value as? NSNumber {
            return number.doubleValue != 0
        }
        if let text = value as? String {
            let lowered = text.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            if lowered == "true" || lowered == "1" || lowered == "yes" { return true }
            if lowered == "false" || lowered == "0" || lowered == "no" || lowered.isEmpty { return false }
            return nil
        }
        return nil
    }

    static func number(_ value: Any?) -> Double? {
        guard let value = value else { return nil }
        if value is NSNull { return nil }
        if let number = value as? NSNumber { return number.doubleValue }
        if let text = value as? String {
            let cleaned = text.replacingOccurrences(of: ",", with: "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            if cleaned.isEmpty { return nil }
            if let parsed = Double(cleaned) { return parsed }
        }
        return nil
    }

    /// 强制把值当成对象：字典直接返回，字符串则尝试再解析一层。
    static func asObject(_ value: Any?) -> [String: Any]? {
        guard let value = value else { return nil }
        if let dictionary = value as? [String: Any] { return dictionary }
        if let text = value as? String { return parseObject(text) }
        return nil
    }

    static func asArray(_ value: Any?) -> [Any]? {
        guard let value = value else { return nil }
        if let array = value as? [Any] { return array }
        if let text = value as? String { return parseArray(text) }
        if let dictionary = value as? [String: Any] { return [dictionary] }
        return nil
    }

    /// 对象数组：跳过非对象元素。
    static func objects(_ value: Any?) -> [[String: Any]] {
        guard let array: [Any] = asArray(value) else { return [] }
        var out: [[String: Any]] = []
        for element in array {
            if let dictionary: [String: Any] = element as? [String: Any] {
                out.append(dictionary)
            } else if let text: String = element as? String,
                      let nested: [String: Any] = parseObject(text) {
                out.append(nested)
            }
        }
        return out
    }

    static func has(_ object: [String: Any], _ key: String) -> Bool {
        return object[key] != nil
    }

    // MARK: - 构造

    /// JSON 字符串字面量。
    static func quote(_ text: String) -> String {
        var out = "\""
        for scalar in text.unicodeScalars {
            switch scalar {
            case "\"":
                out += "\\\""
            case "\\":
                out += "\\\\"
            case "\n":
                out += "\\n"
            case "\r":
                out += "\\r"
            case "\t":
                out += "\\t"
            default:
                if scalar.value < 0x20 {
                    out += String(format: "\\u%04x", scalar.value)
                } else {
                    out.unicodeScalars.append(scalar)
                }
            }
        }
        out += "\""
        return out
    }

    /// {"a":"b","c":"d"}，保持传入顺序。
    static func objectText(_ pairs: [(String, String)]) -> String {
        var parts = [String]()
        for pair in pairs {
            parts.append(quote(pair.0) + ":" + quote(pair.1))
        }
        return "{" + parts.joined(separator: ",") + "}"
    }

    /// ["a","b"]。
    static func arrayText(_ values: [String]) -> String {
        var parts = [String]()
        for value in values {
            parts.append(quote(value))
        }
        return "[" + parts.joined(separator: ",") + "]"
    }

    // MARK: - 设备号

    private static let deviceIdKey = "com.ptu.campus.wanxiao.deviceId"

    /// 稳定设备号（UUID 字符串）：首次生成后写入 UserDefaults 复用，服务端用它做设备绑定。
    static func deviceId() -> String {
        if let stored = UserDefaults.standard.string(forKey: deviceIdKey), !stored.isEmpty {
            return stored
        }
        let generated = UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased()
        UserDefaults.standard.set(generated, forKey: deviceIdKey)
        return generated
    }
}
