//
//  CampusNetWifiBridge.swift
//  PTUCampus
//
//  读取当前 Wi-Fi 的 SSID / BSSID。
//
//  iOS 的限制：CNCopyCurrentNetworkInfo 需要
//    (a) 已获取定位权限（iOS 13+），或者 App 正提供 Network Extension；
//    (b) 工程里链接 SystemConfiguration 框架。
//
//  SystemConfiguration 被 UIKit / Foundation 间接链接，`import SystemConfiguration` 在
//  SwiftPM / XcodeGen 工程里都不需要额外配置，因此这里直接用官方 API（不用 @_silgen_name
//  这种下划线 SPI：设备上符号可能被隐藏，而且对编译器版本更敏感）。
//
//  拿不到权限时 CNCopyCurrentNetworkInfo 返回 nil，调用方退化为「已连接 Wi-Fi」，
//  认证功能本身不依赖 SSID。Info.plist 里的 NSLocationWhenInUseUsageDescription
//  由主工程负责（本模块不改 Info.plist）。
//

import Foundation
import SystemConfiguration.CaptiveNetwork

enum CampusNetWifiBridge {

    /// 当前 Wi-Fi 的 {"SSID": ..., "BSSID": ...}；未连接 / 无权限时返回 nil。
    static func currentNetworkInfo() -> [String: Any]? {
        let interfaces: [String]? = CNCopySupportedInterfaces() as? [String]
        guard let list: [String] = interfaces else { return nil }
        for name in list {
            let raw: CFDictionary? = CNCopyCurrentNetworkInfo(name as CFString)
            guard let dictionary: CFDictionary = raw else { continue }
            let anyObject: AnyObject = dictionary as AnyObject
            guard let info: NSDictionary = anyObject as? NSDictionary else { continue }
            var out: [String: Any] = [:]
            for (key, value) in info {
                if let keyText: String = key as? String {
                    out[keyText] = value
                }
            }
            if !out.isEmpty { return out }
        }
        return nil
    }

    /// 只取 SSID；拿不到时返回空串。
    static func currentSsid() -> String {
        guard let info: [String: Any] = currentNetworkInfo() else { return "" }
        let ssid: String = (info[kCNNetworkInfoKeySSID as String] as? String) ?? ""
        return ssid
    }
}
