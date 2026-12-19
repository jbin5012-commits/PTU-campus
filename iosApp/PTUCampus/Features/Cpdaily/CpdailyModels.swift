import Foundation
import Shared

// MARK: - 配置 / 状态 / 历史（本地可编码模型）

/// 用户在界面上能改的参数。持久化到沙盒 JSON，不含任何密钥。
struct CpdailyConfig: Codable, Equatable {
    /// 站点基址；空串 = 让客户端按候选列表探测。
    var baseUrl: String = ""
    /// 默认位置（任务详情里没有围栏坐标时才用）。
    var placeLng: Double = 119.053414
    var placeLat: Double = 25.512666
    var placeAddress: String = "莆田学院(紫霄校区)"
    var placeRadius: Double = 500
    /// 打点抖动半径（米）；0 = 完全按围栏中心。
    var jitterMeters: Double = 60
    /// 提醒时段文本，与 Android CpdailySchedule 同格式。
    var timeWindow: String = "21:50-23:10"
    /// 是否在进入时段时发本地通知。
    var notifyEnabled: Bool = true
    /// 巡检间隔（分钟）；iOS 无后台服务，只在 App 活跃时用。
    var pollIntervalMinutes: Int = 30

    static let `default` = CpdailyConfig()
}

/// 会话状态。cookie 与 deviceId 是敏感信息，单独走 Keychain。
struct CpdailySession: Codable, Equatable {
    var userId: String = ""
    var account: String = ""
    var userName: String = ""
    var tenantName: String = ""
    var tenantId: String = ""
    var campusHost: String = ""
    var deviceId: String = ""
    /// 上次确认登录态的时间（epoch 秒）。
    var lastAliveAtEpoch: Double = 0
    var lastLoginAtEpoch: Double = 0
    var lastError: String = ""

    var hasCookie: Bool = false

    var lastLoginText: String {
        CpdailyFormat.dateTime(epoch: lastLoginAtEpoch)
    }
}

struct CpdailyHistoryItem: Codable, Identifiable, Equatable {
    var id: String = UUID().uuidString
    var atEpoch: Double = 0
    var wid: String = ""
    var taskName: String = ""
    var kind: String = ""
    var message: String = ""

    var label: String {
        CpdailyShared.flow.kindLabel(kind: kind)
    }

    var timeText: String {
        CpdailyFormat.dateTime(epoch: atEpoch)
    }
}

/// 列表里展示的一条任务（detail 可能还没拉）。
struct CpdailyTaskItem: Identifiable, Equatable {
    var wid: String
    var signWid: String
    var name: String
    var bucket: String
    var detail: CpdailyTaskDetail?

    var id: String { wid + "|" + signWid }

    var signed: Bool {
        guard let detail: CpdailyTaskDetail = detail else { return false }
        return detail.signed
    }

    var statusText: String {
        guard let detail: CpdailyTaskDetail = detail else { return "点击查看" }
        if detail.signed { return "已签到" }
        return "待签到"
    }

    var statusColor: CpdailyStatusColor {
        guard let detail: CpdailyTaskDetail = detail else { return .gray }
        return detail.signed ? .green : .orange
    }

    var windowText: String {
        guard let detail: CpdailyTaskDetail = detail else { return "" }
        return CpdailyShared.flow.windowLabel(begin: detail.begin, end: detail.end, minuteOfDay: Int32(CpdailyFormat.minuteOfDayNow()))
    }

    var timeRangeText: String {
        guard let detail: CpdailyTaskDetail = detail else { return "" }
        let begin: String = CpdailyShared.flow.clockText(text: detail.begin)
        let end: String = CpdailyShared.flow.clockText(text: detail.end)
        if begin.isEmpty && end.isEmpty { return "" }
        return begin + " - " + end
    }

    var placeText: String {
        guard let detail: CpdailyTaskDetail = detail else { return "" }
        return detail.place
    }

    var photoText: String {
        guard let detail: CpdailyTaskDetail = detail else { return "" }
        return detail.isPhoto ? "需要照片" : ""
    }
}

enum CpdailyStatusColor {
    case gray
    case green
    case orange
    case red
}

// MARK: - 小工具

enum CpdailyFormat {
    static func minuteOfDay(date: Date) -> Int {
        let calendar = Calendar.current
        let comps: DateComponents = calendar.dateComponents([.hour, .minute], from: date)
        return (comps.hour ?? 0) * 60 + (comps.minute ?? 0)
    }

    static func minuteOfDayNow() -> Int {
        minuteOfDay(date: Date())
    }

    static func dateTime(epoch: Double) -> String {
        if epoch <= 0 { return "" }
        let date: Date = Date(timeIntervalSince1970: epoch)
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "zh_CN")
        formatter.dateFormat = "MM-dd HH:mm"
        return formatter.string(from: date)
    }

    static func host(_ urlText: String) -> String {
        let trimmed: String = urlText.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return "" }
        if let url = URL(string: trimmed), let host: String = url.host {
            return host
        }
        return ""
    }

    static func origin(_ urlText: String) -> String {
        let trimmed: String = urlText.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return "" }
        if let url = URL(string: trimmed), let scheme: String = url.scheme, let host: String = url.host {
            if let port: Int = url.port {
                return scheme + "://" + host + ":" + String(port)
            }
            return scheme + "://" + host
        }
        return ""
    }
}
