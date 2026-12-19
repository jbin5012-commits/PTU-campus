//
//  PortalFormParser.swift
//  PTUCampus
//
//  认证页 HTML 解析（纯字符串 → 表单/判定），对应 Android `CampusNetClient.PortalForm`。
//  只做「正则 + 属性提取」，不引入任何 HTML 解析库；解析不到表单时上层会提示手动认证。
//

import Foundation

enum PortalFormParser {

    struct Field: Equatable {
        var name: String
        var value: String
        /// 小写：text / password / hidden / …
        var type: String
    }

    struct Form: Equatable {
        var action: String
        var fields: [Field]

        /// 按 Android 的规则填写：password 填密码、hidden 填原值、
        /// 第一个像账号的文本框（或第一个 text）填账号，其余带原值的保留。
        func fill(account: String, password: String) -> [(String, String)] {
            var out: [(String, String)] = []
            var filledUser: Bool = false
            for field in fields {
                let name: String = field.name
                let lower: String = name.lowercased()
                if field.type == "password" {
                    out.append((name, password))
                } else if field.type == "hidden" {
                    out.append((name, field.value))
                } else if !filledUser &&
                            (lower.contains("user") || lower.contains("name") || lower.contains("acc") ||
                             lower.contains("ddddd") || lower.contains("uid") || lower.contains("login") ||
                             lower.contains("zhanghao")) {
                    out.append((name, account))
                    filledUser = true
                } else if !filledUser && field.type == "text" {
                    out.append((name, account))
                    filledUser = true
                } else if !field.value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    out.append((name, field.value))
                }
            }
            return out
        }
    }

    // MARK: - 解析

    /// 找第一个含 password 输入框的 <form>，解析 action 与字段。
    static func parse(html: String, baseUrl: String) -> Form? {
        let forms: [String] = wholeMatches(pattern: "<form[^>]*>[\\s\\S]*?</form>",
                                      text: html,
                                      caseInsensitive: true)
        guard !forms.isEmpty else { return nil }
        var chosen: String = ""
        for form in forms {
            let tags: [String] = matches(pattern: "<input[^>]*>", text: form, caseInsensitive: true)
            for tag in tags where isPasswordInput(tag) {
                chosen = form
                break
            }
            if !chosen.isEmpty { break }
        }
        if chosen.isEmpty { return nil }

        let head: String = String(chosen.prefix(while: { $0 != ">" }))
        var rawAction: String = ""
        let actionMatches: [String] = matches(pattern: "action\\s*=\\s*[\"']([^\"']*)[\"']",
                                              text: head,
                                              caseInsensitive: true)
        if let first: String = actionMatches.first {
            rawAction = first.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if rawAction.isEmpty {
            rawAction = baseUrl
        }
        let action: String = resolveUrl(base: baseUrl, reference: rawAction)

        var fields: [Field] = []
        let inputTags: [String] = matches(pattern: "<input[^>]*>", text: chosen, caseInsensitive: true)
        for tag in inputTags {
            let attrs: [String: String] = attributes(tag)
            guard let name: String = attrs["name"] else { continue }
            let trimmedName: String = name.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmedName.isEmpty { continue }
            let type: String = (attrs["type"] ?? "text").lowercased()
            if type == "submit" || type == "button" || type == "image" || type == "checkbox" || type == "radio" {
                continue
            }
            fields.append(Field(name: trimmedName, value: attrs["value"] ?? "", type: type))
        }
        return Form(action: action, fields: fields)
    }

    private static func isPasswordInput(_ tag: String) -> Bool {
        let sensitive: Bool = true
        return containsPattern("type\\s*=\\s*[\"']?password", text: tag, caseInsensitive: sensitive)
    }

    // MARK: - 判定

    /// 认证成功判定（与 Android isSuccess 一致）。
    static func isSuccess(_ text: String) -> Bool {
        if text.isEmpty { return false }
        let lowered: String = text.lowercased()
        let keywords: [String] = ["认证成功", "登录成功", "上线成功", "success", "logonok", "welcome"]
        for keyword in keywords where lowered.contains(keyword) {
            return true
        }
        return false
    }

    static func isLogoutSuccess(_ text: String) -> Bool {
        if text.isEmpty { return false }
        let lowered: String = text.lowercased()
        let keywords: [String] = ["注销成功", "已注销", "logout success", "logoff", "下线成功"]
        for keyword in keywords where lowered.contains(keyword) {
            return true
        }
        return false
    }

    /// 从页面里抽取失败原因：先看 id/class 含 msg 的节点文本，再退回关键字。
    static func extractMessage(_ html: String) -> String {
        let pattern: String = "(?:id=[\"']?msg|class=[\"'][^\"']*msg[^\"']*[\"'])[^>]*>([^<]{2,80})<"
        if let match: String = matches(pattern: pattern, text: html, caseInsensitive: true).first {
            let text: String = match.trimmingCharacters(in: .whitespacesAndNewlines)
            if !text.isEmpty { return text }
        }
        let keywordPattern: String = "密码错误|账号错误|账号不存在|已欠费|未认证|认证失败|用户名[^<]{0,20}|密码不正确|账号已停机"
        if let match: String = matches(pattern: keywordPattern, text: html, caseInsensitive: false).first {
            return match.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        return ""
    }

    /// 页面看起来像认证页（有表单 / 跳转脚本 / 中文“认证”字样）。
    static func looksLikePortal(_ body: String) -> Bool {
        if body.isEmpty { return false }
        let lowered: String = body.lowercased()
        return lowered.contains("<form") || lowered.contains("location") ||
            lowered.contains("redirect") || body.contains("认证") || body.contains("上网")
    }

    /// 找注销链接：href 里含 logOut / logout / 注销 / 下线 的第一个 <a>。
    static func findLogoutLink(html: String, baseUrl: String) -> String? {
        let pattern: String = "<a[^>]+href\\s*=\\s*[\"']([^\"']*(?:logout|logOut|注销|下线|logoff)[^\"']*)[\"']"
        let found: [String] = matches(pattern: pattern, text: html, caseInsensitive: true)
        guard let first: String = found.first, !first.isEmpty else { return nil }
        return resolveUrl(base: baseUrl, reference: first)
    }

    // MARK: - 工具

    /// 属性表：name="value" / name='value' / name=value，键统一小写。
    static func attributes(_ tag: String) -> [String: String] {
        var map: [String: String] = [:]
        let pattern: String = "([A-Za-z_][A-Za-z0-9_\\-]*)\\s*=\\s*[\"']([^\"']*)[\"']"
        let nsPattern: NSRegularExpression
        do {
            nsPattern = try NSRegularExpression(pattern: pattern, options: [])
        } catch {
            return map
        }
        let ns: NSString = tag as NSString
        let results: [NSTextCheckingResult] = nsPattern.matches(in: tag, options: [], range: NSRange(location: 0, length: ns.length))
        for result in results {
            if result.numberOfRanges < 3 { continue }
            let keyRange: NSRange = result.range(at: 1)
            let valueRange: NSRange = result.range(at: 2)
            if keyRange.location == NSNotFound || valueRange.location == NSNotFound { continue }
            let key: String = ns.substring(with: keyRange).lowercased()
            let value: String = ns.substring(with: valueRange)
            map[key] = value
        }
        return map
    }

    /// 返回所有匹配的捕获组 1（无捕获组时返回整段匹配）。
    static func matches(pattern: String, text: String, caseInsensitive: Bool) -> [String] {
        if text.isEmpty { return [] }
        let options: NSRegularExpression.Options = caseInsensitive ? [.caseInsensitive] : []
        let regex: NSRegularExpression
        do {
            regex = try NSRegularExpression(pattern: pattern, options: options)
        } catch {
            return []
        }
        let ns: NSString = text as NSString
        let results: [NSTextCheckingResult] = regex.matches(in: text, options: [], range: NSRange(location: 0, length: ns.length))
        var out: [String] = []
        for result in results {
            if result.numberOfRanges > 1 {
                let range: NSRange = result.range(at: 1)
                if range.location != NSNotFound {
                    out.append(ns.substring(with: range))
                    continue
                }
            }
            out.append(ns.substring(with: result.range))
        }
        return out
    }

    /// 返回整段匹配（不取捕获组），用于 <form>…</form> 这类需要保留原样的场景。
    static func wholeMatches(pattern: String, text: String, caseInsensitive: Bool) -> [String] {
        if text.isEmpty { return [] }
        let options: NSRegularExpression.Options = caseInsensitive ? [.caseInsensitive] : []
        let regex: NSRegularExpression
        do {
            regex = try NSRegularExpression(pattern: pattern, options: options)
        } catch {
            return []
        }
        let ns: NSString = text as NSString
        let results: [NSTextCheckingResult] = regex.matches(in: text, options: [], range: NSRange(location: 0, length: ns.length))
        var out: [String] = []
        for result in results {
            out.append(ns.substring(with: result.range))
        }
        return out
    }

    static func containsPattern(_ pattern: String, text: String, caseInsensitive: Bool) -> Bool {
        return !matches(pattern: pattern, text: text, caseInsensitive: caseInsensitive).isEmpty
    }

    /// 相对地址补全：http(s)://、//host/path、/path、?query、相对路径。
    static func resolveUrl(base: String, reference: String) -> String {
        let ref: String = reference.trimmingCharacters(in: .whitespacesAndNewlines)
        if ref.isEmpty { return base }
        let lowered: String = ref.lowercased()
        if lowered.hasPrefix("http://") || lowered.hasPrefix("https://") { return ref }
        if let baseUrl: URL = URL(string: base) {
            if let resolved: URL = URL(string: ref, relativeTo: baseUrl) {
                return resolved.absoluteString
            }
        }
        return ref
    }
}
