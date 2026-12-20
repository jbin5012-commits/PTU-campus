//
//  ChaoxingKeychain.swift
//  PTUCampus
//
//  学习通的本地凭证：学校 ID（fid）、账号、密码。
//
//  Cookie（会话）存在 UserDefaults（见 ChaoxingHttp.swift，与 Android 的
//  SharedPreferences 同口径）；密码属于真正敏感的数据，只进 Keychain，
//  用 `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`：设备解锁一次后可读、
//  不随 iCloud 迁移到别的设备。
//

import Foundation
import Security

enum ChaoxingKeychain {

    private static let service = "com.ptu.campus.chaoxing"
    private static let fidKey = "cx_fid"
    private static let userKey = "cx_user"
    private static let passwordKey = "cx_password"

    private static func save(_ value: String, key: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key,
        ]
        SecItemDelete(query as CFDictionary)
        guard !value.isEmpty, let data = value.data(using: .utf8) else { return }
        var insert: [String: Any] = query
        insert[kSecValueData as String] = data
        insert[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(insert as CFDictionary, nil)
    }

    private static func load(_ key: String) -> String {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var result: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess,
              let data = result as? Data else { return "" }
        return String(data: data, encoding: .utf8) ?? ""
    }

    static var fid: String {
        get { load(fidKey) }
        set { save(newValue, key: fidKey) }
    }

    static var account: String {
        get { load(userKey) }
        set { save(newValue, key: userKey) }
    }

    static var password: String {
        get { load(passwordKey) }
        set { save(newValue, key: passwordKey) }
    }

    /// 退出登录：清密码，保留 fid/账号方便下次登录。
    static func clearPassword() {
        save("", key: passwordKey)
    }
}
