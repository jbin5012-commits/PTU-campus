import Foundation

/// 沙盒里保存的配置、状态、历史；cookie / 密码不在这个文件里（它们在 Keychain）。
///
/// 对应 Android 的 `CpdailyStore.kt`：那边是 SharedPreferences 的
/// `ptu_cpdaily_store_v1`（config / state / history 三段 JSON），这里拆成同样三段、
/// 落在 Application Support 下的 `cpdaily/` 目录。
final class CpdailyStore {

    private static let schemaVersion: Int = 1

    private let directory: URL
    private let queue: DispatchQueue = DispatchQueue(label: "com.ptu.campus.cpdaily.store")

    init(directoryName: String = "cpdaily") {
        let base: URL = FileManager.default.urls(for: .applicationSupportDirectory,
                                                 in: .userDomainMask).first
            ?? URL(fileURLWithPath: NSTemporaryDirectory())
        let folder: URL = base.appendingPathComponent(directoryName, isDirectory: true)
        self.directory = folder
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
    }

    // MARK: - 路径

    private var configURL: URL { directory.appendingPathComponent("config.json") }
    private var stateURL: URL { directory.appendingPathComponent("state.json") }
    private var historyURL: URL { directory.appendingPathComponent("history.json") }

    // MARK: - 配置

    func loadConfig() -> CpdailyConfig {
        guard let data: Data = try? Data(contentsOf: configURL) else { return CpdailyConfig.default }
        guard let decoded: CpdailyConfig = try? JSONDecoder().decode(CpdailyConfig.self, from: data) else {
            return CpdailyConfig.default
        }
        return decoded
    }

    func saveConfig(_ config: CpdailyConfig) {
        guard let data: Data = try? JSONEncoder().encode(config) else { return }
        let target: URL = configURL
        queue.async {
            try? data.write(to: target, options: .atomic)
        }
    }

    // MARK: - 会话状态

    func loadSession() -> CpdailySession {
        guard let data: Data = try? Data(contentsOf: stateURL) else { return CpdailySession() }
        guard let decoded: CpdailySession = try? JSONDecoder().decode(CpdailySession.self, from: data) else {
            return CpdailySession()
        }
        return decoded
    }

    func saveSession(_ session: CpdailySession) {
        guard let data: Data = try? JSONEncoder().encode(session) else { return }
        let target: URL = stateURL
        queue.async {
            try? data.write(to: target, options: .atomic)
        }
    }

    // MARK: - 历史

    func loadHistory() -> [CpdailyHistoryItem] {
        guard let data: Data = try? Data(contentsOf: historyURL) else { return [] }
        guard let decoded: [CpdailyHistoryItem] = try? JSONDecoder().decode([CpdailyHistoryItem].self,
                                                                           from: data) else {
            return []
        }
        return decoded
    }

    func saveHistory(_ items: [CpdailyHistoryItem]) {
        guard let data: Data = try? JSONEncoder().encode(items) else { return }
        let target: URL = historyURL
        queue.async {
            try? data.write(to: target, options: .atomic)
        }
    }

    /// 只保留最近 `limit` 条。
    static func trimmed(_ items: [CpdailyHistoryItem], limit: Int = 60) -> [CpdailyHistoryItem] {
        if items.count <= limit { return items }
        return Array(items.prefix(limit))
    }

    var schemaVersion: Int { CpdailyStore.schemaVersion }
}
