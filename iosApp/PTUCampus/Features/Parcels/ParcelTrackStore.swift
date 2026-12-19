import Foundation

// MARK: - Local storage for the parcel tracking screen
//
// Everything lives in UserDefaults: the 快递100 key/customer the user pastes in,
// the last used number, and the "recent queries" list. No Keychain, no
// dependency on AppStore / AppData, because those files belong to other owners.

// MARK: - Key storage

enum ParcelKeyStore {
    static let keyDefault: String = "ptu.parcel.kd100.key"
    static let customerDefault: String = "ptu.parcel.kd100.customer"

    static var apiKey: String {
        get { return UserDefaults.standard.string(forKey: keyDefault) ?? "" }
        set { UserDefaults.standard.set(newValue, forKey: keyDefault) }
    }

    static var customer: String {
        get { return UserDefaults.standard.string(forKey: customerDefault) ?? "" }
        set { UserDefaults.standard.set(newValue, forKey: customerDefault) }
    }

    static var isConfigured: Bool {
        return ParcelShared.isKeyReady(key: apiKey, customer: customer)
    }

    /// 当前配置的状态文案（供查询页顶部提醒使用）。
    static var stateLabel: String {
        let key: String = ParcelKeyStore.apiKey
        let code: String = ParcelKeyStore.customer
        return ParcelShared.keyStateLabel(key: key, customer: code)
    }

    static var hint: String {
        let key: String = ParcelKeyStore.apiKey
        let code: String = ParcelKeyStore.customer
        return ParcelShared.keyHint(key: key, customer: code)
    }

    // MARK: - Key strings

    static func stateLabel(key: String, customer: String) -> String {
        return ParcelShared.keyStateLabel(key: key, customer: customer)
    }

    static func hint(key: String, customer: String) -> String {
        return ParcelShared.keyHint(key: key, customer: customer)
    }

    static func maskedKey(key: String) -> String {
        return ParcelShared.maskKey(key)
    }

    static func save(key: String, customer: String) {
        let keyText: String = key.trimmingCharacters(in: .whitespacesAndNewlines)
        let customerText: String = customer.trimmingCharacters(in: .whitespacesAndNewlines)
        ParcelKeyStore.apiKey = keyText
        ParcelKeyStore.customer = customerText
    }

    static func clear() {
        UserDefaults.standard.removeObject(forKey: keyDefault)
        UserDefaults.standard.removeObject(forKey: customerDefault)
    }
}

// MARK: - Recent queries

enum ParcelHistoryStore {
    static let listDefault: String = "ptu.parcel.track.history.v1"
    static let lastNumberDefault: String = "ptu.parcel.track.lastnumber"
    static let limit: Int = ParcelTrackInfo.historyLimit

    static func load() -> [ParcelTrackHistoryItem] {
        guard let raw: Data = UserDefaults.standard.data(forKey: listDefault) else {
            return []
        }
        let decoder: JSONDecoder = JSONDecoder()
        if let decoded: [ParcelTrackHistoryItem] = try? decoder.decode([ParcelTrackHistoryItem].self, from: raw) {
            return normalize(decoded)
        }
        return []
    }

    static func save(_ items: [ParcelTrackHistoryItem]) {
        let trimmed: [ParcelTrackHistoryItem] = normalize(items)
        let encoder: JSONEncoder = JSONEncoder()
        if let data: Data = try? encoder.encode(trimmed) {
            UserDefaults.standard.set(data, forKey: listDefault)
        }
    }

    static func clear() {
        UserDefaults.standard.removeObject(forKey: listDefault)
        UserDefaults.standard.removeObject(forKey: lastNumberDefault)
    }

    static var lastNumber: String {
        get { return UserDefaults.standard.string(forKey: lastNumberDefault) ?? "" }
        set { UserDefaults.standard.set(newValue, forKey: lastNumberDefault) }
    }

    /// 去重（忽略大小写）+ 按更新时间倒序 + 截断到上限。
    static func normalize(_ items: [ParcelTrackHistoryItem]) -> [ParcelTrackHistoryItem] {
        var seen: Set<String> = Set<String>()
        var out: [ParcelTrackHistoryItem] = []
        let sorted: [ParcelTrackHistoryItem] = items.sorted { $0.updatedAt > $1.updatedAt }
        for item in sorted {
            let key: String = item.number.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            if key.isEmpty || seen.contains(key) {
                continue
            }
            seen.insert(key)
            out.append(item)
            if out.count >= limit {
                break
            }
        }
        return out
    }

    /// 一次查询成功后并入历史：同单号覆盖（忽略大小写），新单号置顶。
    static func merged(_ current: [ParcelTrackHistoryItem], result: ParcelTrackResult) -> [ParcelTrackHistoryItem] {
        if !result.ok || result.events.isEmpty {
            return current
        }
        let contexts: [String] = result.events.map { $0.context }
        let station: String = ParcelShared.guessStation(contexts)
        let nowMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
        let item: ParcelTrackHistoryItem = ParcelTrackHistoryItem(
            number: result.number,
            comCode: result.comCode,
            comName: result.carrierName,
            status: result.status,
            summary: result.latestContext,
            station: station,
            updatedAt: nowMs,
            events: result.events
        )
        var rest: [ParcelTrackHistoryItem] = []
        let target: String = item.number.uppercased()
        for existing in current where existing.number.uppercased() != target {
            rest.append(existing)
        }
        rest.insert(item, at: 0)
        return normalize(rest)
    }

    static func remove(_ current: [ParcelTrackHistoryItem], number: String) -> [ParcelTrackHistoryItem] {
        let target: String = number.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        var out: [ParcelTrackHistoryItem] = []
        for item in current where item.number.uppercased() != target {
            out.append(item)
        }
        return out
    }

    /// 把历史行还原成一个结果，用于「点历史直接看上次的轨迹」。
    static func result(from item: ParcelTrackHistoryItem, via: String) -> ParcelTrackResult {
        let hasEvents: Bool = !item.events.isEmpty
        return ParcelTrackResult(
            ok: hasEvents,
            number: item.number,
            comCode: item.comCode,
            comName: item.comName,
            state: -1,
            status: item.status,
            isCheck: item.status == "SIGNED",
            events: item.events,
            message: hasEvents ? "本地缓存的轨迹（点「重新查询」刷新）" : "这条历史没有缓存轨迹，请重新查询",
            via: via
        )
    }
}
