import Foundation
import SwiftUI
import Shared

// MARK: - Parcel tracking models
//
// Everything time / merge / status related is computed by the shared Kotlin
// module (com.ptu.campus.shared.parcels). This file only holds the iOS-side
// value types and their persisted (Codable) form.

/// Short summary of 快递100 that the tracking screen shows before any query.
enum ParcelTrackInfo {
    static let apiHost: String = "poll.kuaidi100.com"
    static let publicHost: String = "www.kuaidi100.com"
    static let historyLimit: Int = 12
    static let serviceName: String = "快递100"

    /// 需要在 https://api.kuaidi100.com/ 自行申请的授权码 + key。
    static let applyUrlText: String = "open:https://api.kuaidi100.com/register/personal"

    static func viaLabel(_ via: String) -> String {
        if via == "official" {
            return "官方实时查询接口"
        }
        return "公开查询接口"
    }
}

/// 快递100 返回的一条轨迹节点。
struct ParcelTrackEvent: Codable, Identifiable, Hashable {
    /// yyyy-MM-dd HH:mm:ss，服务端原样返回的字符串。
    var time: String
    var status: String
    var context: String
    var location: String

    var id: String { time + "|" + context }

    init(time: String = "", status: String = "", context: String = "", location: String = "") {
        self.time = time
        self.status = status
        self.context = context
        self.location = location
    }

    /// "12-19 18:00" — 时间线左侧的短时间。
    var shortTime: String {
        let parts: [String.SubSequence] = time.split(separator: " ")
        if parts.count < 2 {
            return time
        }
        let day: String = String(parts[0])
        let clock: String = String(parts[1])
        let dayShort: String = day.count == 10 ? String(day.suffix(5)) : day
        let clockShort: String = clock.count >= 5 ? String(clock.prefix(5)) : clock
        return dayShort + " " + clockShort
    }
}

extension ParcelTrackEvent {
    init(kotlin: KdTrackEvent) {
        self.init(
            time: kotlin.time,
            status: kotlin.status,
            context: kotlin.context,
            location: kotlin.location
        )
    }
}

/// 一次查询的结果（成功或失败都返回同一个类型，失败时 ok == false）。
struct ParcelTrackResult: Identifiable, Hashable {
    var id: String { number.uppercased() + "|" + status + "|" + message }

    var ok: Bool
    var number: String
    var comCode: String
    var comName: String
    /// 快递100 state：0 运输中 1 已揽收 2 疑难 3 已签收 4 退签 5 派件中 6 退回 …
    var state: Int
    /// PICKUP / SIGNED / TRANSIT / DELIVERING / PROBLEM / RETURN / NO_DATA
    var status: String
    var isCheck: Bool
    var events: [ParcelTrackEvent]
    var message: String
    /// "official" | "public"
    var via: String

    var statusLabel: String {
        if status.isEmpty {
            return "未知"
        }
        return ParcelShared.statusLabel(status)
    }

    var stateLabel: String {
        return ParcelShared.stateLabel(state)
    }

    var carrierName: String {
        if comName.isEmpty {
            return "未知快递公司"
        }
        return comName
    }

    var latestContext: String {
        let first: ParcelTrackEvent? = events.first
        return first?.context ?? ""
    }

    var sortedEvents: [ParcelTrackEvent] {
        // "yyyy-MM-dd HH:mm:ss" 直接按字符串比较即可得到正确顺序。
        return events.sorted { $0.time > $1.time }
    }
}

extension ParcelTrackResult {
    init(kotlin: KdTrackResult, via: String) {
        var converted: [ParcelTrackEvent] = []
        let list: [KdTrackEvent] = kotlin.events
        for item in list {
            converted.append(ParcelTrackEvent(kotlin: item))
        }
        self.init(
            ok: kotlin.ok,
            number: kotlin.number,
            comCode: kotlin.comCode,
            comName: kotlin.comName,
            state: Int(kotlin.state),
            status: kotlin.status,
            isCheck: kotlin.isCheck,
            events: converted,
            message: kotlin.message,
            via: via
        )
    }

    static func failure(number: String, comCode: String, message: String, via: String) -> ParcelTrackResult {
        var name: String = ""
        if !comCode.isEmpty {
            name = ParcelShared.carrierName(comCode)
        }
        return ParcelTrackResult(
            ok: false,
            number: number,
            comCode: comCode,
            comName: name,
            state: -1,
            status: "",
            isCheck: false,
            events: [],
            message: message,
            via: via
        )
    }
}

/// 单号自动识别出的快递公司候选。
struct ParcelCarrierOption: Codable, Identifiable, Hashable {
    var code: String
    var name: String

    var id: String { code }

    init(code: String, name: String) {
        self.code = code
        self.name = name
    }
}

/// 本地保存的一条轨迹历史（「最近查询」列表的一行）。
struct ParcelTrackHistoryItem: Codable, Identifiable, Hashable {
    /// 单号大写，列表唯一键。
    var number: String
    var comCode: String
    var comName: String
    /// PICKUP / SIGNED / TRANSIT / …
    var status: String
    var summary: String
    var station: String
    /// Unix 毫秒，用于排序与「x 分钟前」。
    var updatedAt: Int64
    var events: [ParcelTrackEvent]

    var id: String { number }

    init(
        number: String,
        comCode: String,
        comName: String,
        status: String,
        summary: String,
        station: String,
        updatedAt: Int64,
        events: [ParcelTrackEvent]
    ) {
        self.number = number.uppercased()
        self.comCode = comCode
        self.comName = comName
        self.status = status
        self.summary = summary
        self.station = station
        self.updatedAt = updatedAt
        self.events = events
    }

    var statusLabel: String {
        if status.isEmpty {
            return "未知"
        }
        return ParcelShared.statusLabel(status)
    }

    var carrierName: String {
        if comName.isEmpty {
            return ParcelShared.carrierName(comCode)
        }
        return comName
    }

    /// 与 ParcelUi.statusTint 保持一致的颜色。
    var statusColor: Color {
        switch status {
        case "PICKUP": return .ptuGreen
        case "SIGNED": return .gray
        case "PROBLEM", "RETURN": return .ptuRed
        case "DELIVERING": return .ptuBlue
        default: return .ptuOrange
        }
    }

    /// "刚刚 / 12 分钟前 / 3 小时前 / 12-19 18:00"
    func relativeTimeText(now: Date = Date()) -> String {
        if updatedAt <= 0 {
            return "—"
        }
        let seconds: Double = now.timeIntervalSince1970 - Double(updatedAt) / 1000.0
        if seconds < 60 {
            return "刚刚"
        }
        if seconds < 3600 {
            return String(Int(seconds / 60)) + " 分钟前"
        }
        if seconds < 86400 {
            return String(Int(seconds / 3600)) + " 小时前"
        }
        let date: Date = Date(timeIntervalSince1970: Double(updatedAt) / 1000.0)
        let formatter: DateFormatter = DateFormatter()
        formatter.locale = Locale(identifier: "zh_CN")
        formatter.dateFormat = "MM-dd HH:mm"
        return formatter.string(from: date)
    }
}

// MARK: - Shared accessors

/// Thin wrappers so the views do not have to spell out the Kotlin object names.
enum ParcelShared {
    static var carriers: [ParcelCarrierOption] {
        var out: [ParcelCarrierOption] = []
        let list: [KdCarrier] = Kd100Carriers.shared.all
        for item in list {
            out.append(ParcelCarrierOption(code: item.code, name: item.name))
        }
        return out
    }

    static func carrierName(_ code: String) -> String {
        if code.isEmpty {
            return ""
        }
        return Kd100Carriers.shared.nameOf(code: code)
    }

    static func carrierCode(_ name: String) -> String {
        return Kd100Carriers.shared.codeOf(name: name)
    }

    static func isPlausibleNumber(_ number: String) -> Bool {
        return ParcelAggregator.shared.isPlausibleNumber(number: number)
    }

    static func statusLabel(_ status: String) -> String {
        return ParcelAggregator.shared.statusLabel(status: status)
    }

    static func stateLabel(_ state: Int) -> String {
        return ParcelAggregator.shared.stateLabel(state: Int32(state))
    }

    static func guessStation(_ contexts: [String]) -> String {
        return ParcelAggregator.shared.guessStation(contexts: contexts)
    }

    /// 快递100 公开接口的 `temp` 缓存穿透参数（每次查询换一个）。
    static func cacheBuster() -> String {
        return String(format: "%.6f", Double.random(in: 0.000001..<1.0))
    }

    // MARK: - Key rules (shared)

    /// 状态取自共享层（Kd100KeyState 是 Kotlin enum class，Swift 侧只会比较
    /// `.shared` 单例上的枚举值，不依赖生成的分支常量名）。
    static func keyState(key: String, customer: String) -> Kd100KeyState {
        return Kd100KeyRules.shared.stateOf(key: key, customer: customer)
    }

    static func keyStateLabel(key: String, customer: String) -> String {
        return Kd100KeyRules.shared.stateLabel(state: keyState(key: key, customer: customer))
    }

    static func keyHint(key: String, customer: String) -> String {
        return Kd100KeyRules.shared.hint(state: keyState(key: key, customer: customer))
    }

    static func isKeyReady(key: String, customer: String) -> Bool {
        return Kd100KeyRules.shared.stateOf(key: key, customer: customer) == Kd100KeyState.ready
    }

    static func maskKey(_ text: String) -> String {
        return Kd100KeyRules.shared.mask(text: text)
    }

    static func quote(_ text: String) -> String {
        return Kd100Urls.shared.quote(text: text)
    }

    static func encode(_ text: String) -> String {
        return Kd100Urls.shared.encode(text: text)
    }

    static func officialSign(param: String, key: String, customer: String) -> String {
        return Kd100Urls.shared.officialSign(param: param, key: key, customer: customer)
    }
}
