import Foundation
import Security

/// Keychain 存的两类敏感数据：会话 cookie 与登录密码。
///
/// 为什么不用 UserDefaults：cookie 等价于账号会话，密码更不能明文落盘。
/// 这里用 `kSecClassGenericPassword` + `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`
/// （设备解锁过一次后可读、不会随 iCloud 备份迁移到别的设备）。
enum CpdailyKeychain {

    private static let service: String = "com.ptu.campus.cpdaily"

    private enum Key: String {
        case cookie = "session_cookie"
        case deviceId = "device_id"
        case account = "account"
        case password = "password"
        case errorNotice = "error_notice"
    }

    // MARK: - 读写封装

    static func save(data: Data, key: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key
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
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var result: CFTypeRef?
        let status: OSStatus = SecItemCopyMatching(query as CFDictionary, &result)
        guard status == errSecSuccess else { return nil }
        return result as? Data
    }

    static func delete(key: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key
        ]
        SecItemDelete(query as CFDictionary)
    }

    static func saveString(_ value: String, key: String) {
        save(data: Data(value.utf8), key: key)
    }

    static func loadString(key: String) -> String? {
        guard let data: Data = loadData(key: key) else { return nil }
        return String(data: data, encoding: .utf8)
    }

    // MARK: - 具体字段

    static var cookie: String {
        get { loadString(key: Key.cookie.rawValue) ?? "" }
        set {
            if newValue.isEmpty {
                delete(key: Key.cookie.rawValue)
            } else {
                saveString(newValue, key: Key.cookie.rawValue)
            }
        }
    }

    /// 设备指纹：首启生成一次并固定，模拟 Android 的 UUID 持久化。
    static var deviceId: String {
        let existing: String = loadString(key: Key.deviceId.rawValue) ?? ""
        if !existing.isEmpty { return existing }
        let fresh: String = UUID().uuidString
        saveString(fresh, key: Key.deviceId.rawValue)
        return fresh
    }

    /// 记住的账号（学号 / 手机号）。便于下次登录免输入，本身不是密钥。
    static var account: String {
        get { loadString(key: Key.account.rawValue) ?? "" }
        set { saveString(newValue, key: Key.account.rawValue) }
    }

    /// 记住的密码；用户不勾选"记住密码"时立刻删掉。
    static var password: String {
        get { loadString(key: Key.password.rawValue) ?? "" }
        set {
            if newValue.isEmpty {
                delete(key: Key.password.rawValue)
            } else {
                saveString(newValue, key: Key.password.rawValue)
            }
        }
    }

    /// 上次的失败提醒（只存"是否已提醒过"，避免重复轰通知）。
    static var notifiedErrorKey: String {
        get { loadString(key: Key.errorNotice.rawValue) ?? "" }
        set { saveString(newValue, key: Key.errorNotice.rawValue) }
    }

    /// 退出登录时清掉会话相关的一切（保留 deviceId，服务端设备指纹应保持稳定）。
    static func clearSession() {
        cookie = ""
        password = ""
        notifiedErrorKey = ""
    }
}
