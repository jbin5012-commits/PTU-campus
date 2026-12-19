//
//  WanxiaoKeychain.swift
//  PTUCampus
//
//  完美校园的本地凭证：会话（token）与「记住的账号/密码」，全部放 Keychain。
//
//  为什么不用 UserDefaults：token 等价于账号会话，密码更不能明文落盘。
//  用 `kSecClassGenericPassword` + `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`：
//  设备解锁过一次后可读、不随 iCloud 钥匙串迁移到别的设备。
//

import Foundation
import Security

enum WanxiaoKeychain {

    private static let service: String = "com.ptu.campus.wanxiao"

    /// 存的是 WanxiaoSession 的 JSON。
    private static let sessionKey: String = "wanxiao_session"
    private static let accountKey: String = "wanxiao_account"
    private static let passwordKey: String = "wanxiao_password"

    // MARK: - 基础读写

    static func save(data: Data, key: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key,
        ]
        SecItemDelete(query as CFDictionary)
        var insert: [String: Any] = query
        insert[kSecValueData as String] = data
        insert[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(insert as CFDictionary, nil)
    }

    static func loadData(key: String) -> Data? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var result: CFTypeRef?
        let status: OSStatus = SecItemCopyMatching(query as CFDictionary, &result)
        if status != errSecSuccess { return nil }
        return result as? Data
    }

    static func delete(key: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key,
        ]
        SecItemDelete(query as CFDictionary)
    }

    static func saveString(_ value: String, key: String) {
        if value.isEmpty {
            delete(key: key)
            return
        }
        save(data: Data(value.utf8), key: key)
    }

    static func loadString(key: String) -> String {
        guard let data: Data = loadData(key: key) else { return "" }
        return String(data: data, encoding: .utf8) ?? ""
    }

    // MARK: - 会话

    static func loadSession() -> WanxiaoSession {
        guard let data: Data = loadData(key: sessionKey) else {
            return WanxiaoSession.empty()
        }
        do {
            return try JSONDecoder().decode(WanxiaoSession.self, from: data)
        } catch {
            return WanxiaoSession.empty()
        }
    }

    static func saveSession(_ session: WanxiaoSession) {
        if !session.isLoggedIn {
            delete(key: sessionKey)
            return
        }
        do {
            let data: Data = try JSONEncoder().encode(session)
            save(data: data, key: sessionKey)
        } catch {
            // 编码失败不应该发生（全是 String/Date）；失败时至少保证旧 token 不被误留。
            delete(key: sessionKey)
        }
    }

    static func clearSession() {
        delete(key: sessionKey)
    }

    // MARK: - 记住的账号/密码

    static var savedAccount: String {
        get { return loadString(key: accountKey) }
        set { saveString(newValue, key: accountKey) }
    }

    static var savedPassword: String {
        get { return loadString(key: passwordKey) }
        set { saveString(newValue, key: passwordKey) }
    }

    /// 退出登录：清会话与密码；账号保留方便下次登录。
    static func clearLogin() {
        clearSession()
        saveString("", key: passwordKey)
    }
}
