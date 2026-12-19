import Foundation
import Shared

/// shared 里 Kotlin 侧的纯逻辑入口（`com.ptu.campus.shared.cpdaily`）。
///
/// 这一层存在的意义：Windows 上没有 Xcode，Swift 写出来不能编译，
/// 所以"能纯函数化的判断"全放到 shared Kotlin 并配单测（`:shared:testDebugUnitTest`）；
/// Swift 只保留网络、Cookie、Keychain、UI 这些必须原生的部分。
/// 访问 Kotlin `object` 一律用 `.shared`。
enum CpdailyShared {

    static let proto = CpdailyProto.shared
    static let windows = CpdailyWindows.shared
    static let flow = CpdailyFlow.shared

    // MARK: - 常量

    static var appVersion: String { proto.appVersion }
    static var systemName: String { proto.systemName }
    static var systemVersion: String { proto.systemVersion }
    static var campusModel: String { proto.campusModel }
    static var campusUserAgent: String { proto.campusUserAgent }
    static var guestSessionToken: String { proto.guestSessionToken }
    static var defaultWindowText: String { windows.defaultText }
    static var cookieBadCodes: [String] { proto.cookieBadCodes }
    static var riskMarkers: [String] { proto.riskMarkers }

    // MARK: - 文本小工具

    static func formEncode(_ value: String) -> String {
        proto.formEncode(value: value)
    }

    static func queryEncode(_ value: String) -> String {
        proto.queryEncode(value: value)
    }

    static func mimeWrap(_ base64: String, width: Int32) -> String {
        proto.mimeWrap(base64: base64, width: width)
    }

    static func isPhoneValid(_ phone: String) -> Bool {
        proto.isPhoneValid(phone: phone)
    }

    static func maskPhone(_ phone: String) -> String {
        proto.maskPhone(phone: phone)
    }

    static func isSuccessCode(_ code: String) -> Bool {
        proto.isSuccessCode(code: code)
    }

    static func safeAccount(_ username: String) -> String {
        proto.safeAccount(username: username)
    }

    // MARK: - 时段

    /// Kotlin 返回 `List<CpdailyWindow>`；Swift 侧按 NSObject 走 value(forKey:) 读取，
    /// 避免依赖 Kotlin 生成的具体容器类名。
    static func parseWindows(_ text: String) -> [CpdailyWindow] {
        let list: [AnyObject] = windows.parse(text: text)
        return list.compactMap { $0 as? CpdailyWindow }
    }

    static func effectiveWindows(_ text: String) -> [CpdailyWindow] {
        let list: [AnyObject] = windows.effective(text: text)
        return list.compactMap { $0 as? CpdailyWindow }
    }

    static func inWindow(_ windows: [CpdailyWindow], minuteOfDay: Int32) -> Bool {
        self.windows.inWindow(windows: windows, minuteOfDay: minuteOfDay)
    }

    static func windowState(begin: String, end: String, minuteOfDay: Int32) -> String {
        flow.windowState(begin: begin, end: end, minuteOfDay: minuteOfDay)
    }

    static func windowLabel(begin: String, end: String, minuteOfDay: Int32) -> String {
        flow.windowLabel(begin: begin, end: end, minuteOfDay: minuteOfDay)
    }
}

extension CpdailyWindow {
    var startMinInt: Int { Int(startMin) }
    var endMinInt: Int { Int(endMin) }
}

extension CpdailyTaskNode {
    var bucketName: String { bucket }
}

extension CpdailyTaskDetail {
    /// 围栏半径（米），Kotlin Double → Swift Double。
    var radiusMeters: Double { placeRadius }
}
