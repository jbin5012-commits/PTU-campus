//
//  LibraryKeychain.swift
//  PTUCampus
//
//  图书馆凭证与会话的本地存储。
//
//  与 CpdailyKeychain 一样用 `kSecClassGenericPassword` +
//  `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`：设备解锁过一次后可读，
//  不随 iCloud 备份迁移到别的设备。
//
//  OPAC 不用 Cookie 会话，登录后拿到的是 `jwtHeader`（头名）+ `jwt`（头值），
//  这两串等价于账号会话，必须进 Keychain，不能落 UserDefaults。
//

import Foundation
import Security

struct LibrarySession: Equatable {
    /// 服务器要求的头名，例如 "X-Access-Token"。
    var headerName: String
    /// 头值（jwt）。
    var headerValue: String
    /// 记住的学号（下次登录免输入）。
    var account: String

    static let empty = LibrarySession(headerName: "", headerValue: "", account: "")

    var isSignedIn: Bool {
        !headerName.isEmpty && !headerValue.isEmpty
    }
}

enum LibraryKeychain {

    private static let service: String = "com.ptu.campus.library"

    private enum Key: String {
        case tokenName = "jwt_header"
        case tokenValue = "jwt_value"
        case account = "account"
        case password = "password"
    }

    // MARK: - 读写封装

    private static func saveString(_ value: String, key: String) {
        let base: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key
        ]
        SecItemDelete(base as CFDictionary)
        if value.isEmpty { return }
        var insert: [String: Any] = base
        insert[kSecValueData as String] = Data(value.utf8)
        insert[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(insert as CFDictionary, nil)
    }

    private static func loadString(key: String) -> String {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var result: CFTypeRef?
        let status: OSStatus = SecItemCopyMatching(query as CFDictionary, &result)
        guard status == errSecSuccess else { return "" }
        guard let data: Data = result as? Data else { return "" }
        return String(data: data, encoding: .utf8) ?? ""
    }

    // MARK: - 会话

    static var session: LibrarySession {
        LibrarySession(headerName: loadString(key: Key.tokenName.rawValue),
                       headerValue: loadString(key: Key.tokenValue.rawValue),
                       account: loadString(key: Key.account.rawValue))
    }

    static func saveSession(_ session: LibrarySession) {
        saveString(session.headerName, key: Key.tokenName.rawValue)
        saveString(session.headerValue, key: Key.tokenValue.rawValue)
        saveString(session.account, key: Key.account.rawValue)
    }

    /// 退出登录：清票据与记住的密码，保留学号方便下次登录。
    static func clearSession() {
        saveString("", key: Key.tokenName.rawValue)
        saveString("", key: Key.tokenValue.rawValue)
        saveString("", key: Key.password.rawValue)
    }

    // MARK: - 记住密码

    static var password: String {
        loadString(key: Key.password.rawValue)
    }

    static func savePassword(_ value: String) {
        saveString(value, key: Key.password.rawValue)
    }

    static func clearPassword() {
        saveString("", key: Key.password.rawValue)
    }
}
