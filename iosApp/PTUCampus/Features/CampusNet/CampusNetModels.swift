//
//  CampusNetModels.swift
//  PTUCampus
//
//  校园网 Portal 认证（莆田学院 Dr.COM a79 认证页）用到的模型与配置。
//  对应 Android `util/CampusNetClient.kt` 的 Probe / Captive 与 `data.NetConfig` 里的网络字段。
//

import Foundation

/// 认证相关的配置（存在 UserDefaults；密码单独放 Keychain）。
struct CampusNetConfig: Codable, Equatable {
    /// 认证页地址（学校网络中心提供；默认预置莆田学院 a79 页面）。
    var portalUrl: String
    /// 校园网账号（通常等于学号，也可以带 @ 后缀）。
    var account: String
    /// 只有 SSID 命中关键字时才自动提交认证，支持逗号/竖线/空格/斜杠分隔多个。
    var ssidKeyword: String
    /// 进入页面前往时自动探测一次。
    var autoProbeOnAppear: Bool

    static let defaultPortalUrl: String =
        "http://192.168.115.8/a79.htm?wlanacname=PTXY-Core&wlanuserip=10.31.219.65"

    static let `default` = CampusNetConfig(portalUrl: CampusNetConfig.defaultPortalUrl,
                                           account: "",
                                           ssidKeyword: "PTU|PTXY|莆田学院|PTU-Campus|PTXY-WLAN",
                                           autoProbeOnAppear: true)
}

/// 认证状态：界面的主色/文案都从它派生。
enum CampusNetPhase: String {
    /// 还没探测过。
    case idle
    /// 正在探测 / 提交认证。
    case working
    /// 已认证（能正常上网）。
    case online
    /// 连了校园网但被认证页拦下。
    case portal
    /// 未连 Wi-Fi 或网络异常。
    case offline
    /// 明确失败（账号密码错、页面解析失败等）。
    case failed

    var title: String {
        switch self {
        case .idle: return "未检测"
        case .working: return "检测中"
        case .online: return "已认证"
        case .portal: return "需要认证"
        case .offline: return "未连接"
        case .failed: return "认证失败"
        }
    }

    var isOnline: Bool { return self == .online }
}

/// 一次探测/认证的结果（标题 + 细节，直接给界面显示）。
struct CampusNetProbe: Equatable {
    var ok: Bool
    var title: String
    var detail: String
    var phase: CampusNetPhase

    static func idle() -> CampusNetProbe {
        return CampusNetProbe(ok: false, title: "尚未探测", detail: "点击「检测当前状态」查看校园网认证情况", phase: .idle)
    }
}

/// 强制门户探测结果：captive = true 且 portalUrl 非空表示联网后被劫持到了认证页。
struct CampusNetCaptiveResult: Equatable {
    var captive: Bool
    var portalUrl: String
    /// 探测方式说明（调试/展示用）。
    var via: String
}
