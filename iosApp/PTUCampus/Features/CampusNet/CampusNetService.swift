//
//  CampusNetService.swift
//  PTUCampus
//
//  校园网的服务层：@MainActor ObservableObject。
//
//  Android 的 CampusNetService 是前台 Service + NetworkCallback 常驻守护；
//  iOS 不允许这种常驻后台执行，这里改成「前台生命周期内」的等价能力：
//   - 监听 App 回到前台（UIApplication.didBecomeActiveNotification）；
//   - 用 NWPathMonitor 监听网络路径变化，Wi-Fi 变化后自动探测；
//   - 用户可在页面上手动「检测 / 一键登录 / 注销」；
//   - 配置（认证页、账号、SSID 关键字）存 UserDefaults，密码存 Keychain。
//

import Foundation
import Network
import Security
import UIKit

@MainActor
final class CampusNetService: ObservableObject {

    // MARK: - 配置

    @Published var config: CampusNetConfig
    @Published var password: String
    @Published var ssidKeyword: String

    // MARK: - 状态

    @Published private(set) var peek: CampusNetProbe = CampusNetProbe.idle()
    @Published private(set) var phase: CampusNetPhase = .idle
    @Published private(set) var portalDetected: String = ""
    @Published private(set) var portalVia: String = ""
    @Published private(set) var isBusy: Bool = false
    @Published private(set) var lastCheckAt: Date?
    @Published private(set) var wifiName: String = "检测中…"
    @Published private(set) var isMonitoring: Bool = false
    /// Wi-Fi 是否处于可用状态（NWPathMonitor 的回调写入）。
    @Published private(set) var isWifiActive: Bool = false

    /// 最近一次失败原因（界面红字）。
    @Published var errorMessage: String = ""
    /// 中性提示（成功）。
    @Published var noticeMessage: String = ""

    // MARK: - 内部

    private var pathMonitor: NWPathMonitor?
    private var foregroundObserver: NSObjectProtocol?

    private static let configKey: String = "com.ptu.campus.campusnet.config"
    private static let passwordKey: String = "campusnet_password"
    private static let keychainService: String = "com.ptu.campus.campusnet"

    // MARK: - 初始化

    init() {
        let stored: CampusNetConfig = CampusNetService.loadConfig() ?? CampusNetConfig.default
        self.config = stored
        self.ssidKeyword = stored.ssidKeyword
        self.password = CampusNetService.loadPassword()
    }


    // MARK: - 生命周期

    /// 页面出现时调用：刷新 Wi-Fi 名称、必要时自动探测。
    func onAppear() {
        refreshWifi()
        if config.autoProbeOnAppear && phase == .idle {
            Task { await detect() }
        }
    }

    /// 开始监听前台激活与网络变化（幂等）。
    func startMonitoring() {
        if isMonitoring { return }
        isMonitoring = true
        let monitor: NWPathMonitor = NWPathMonitor(requiredInterfaceType: .wifi)
        monitor.pathUpdateHandler = { [weak self] path in
            let satisfied: Bool = path.status == .satisfied
            let wifi: Bool = path.usesInterfaceType(.wifi)
            Task {
                await MainActor.run {
                    guard let service: CampusNetService = self else { return }
                    service.isWifiActive = satisfied && wifi
                    service.refreshWifi()
                    if !(satisfied && wifi) {
                        service.phase = .offline
                        service.peek = CampusNetProbe(ok: false,
                                                      title: "已断开 Wi-Fi",
                                                      detail: "连接校园网 Wi-Fi 后会自动检测",
                                                      phase: .offline)
                    }
                }
                if satisfied && wifi {
                    await self?.detect()
                }
            }
        }
        monitor.start(queue: DispatchQueue.global(qos: .utility))
        pathMonitor = monitor

        foregroundObserver = NotificationCenter.default.addObserver(
            forName: UIApplication.didBecomeActiveNotification,
            object: nil,
            queue: OperationQueue.main
        ) { [weak self] _ in
            Task {
                await MainActor.run {
                    self?.refreshWifi()
                }
                await self?.detect()
            }
        }
    }

    func stopMonitoring() {
        pathMonitor?.cancel()
        pathMonitor = nil
        if let observer: NSObjectProtocol = foregroundObserver {
            NotificationCenter.default.removeObserver(observer)
            foregroundObserver = nil
        }
        isMonitoring = false
    }



    // MARK: - 操作

    /// 探测当前认证状态：先看强制门户（能直接上网还是被拦到认证页），再退回认证页可达性。
    func detect() async {
        if isBusy { return }
        isBusy = true
        phase = .working
        peek = CampusNetProbe(ok: false, title: "正在检测…", detail: "访问联网校验地址", phase: .working)
        refreshWifi()
        let configValue: CampusNetConfig = currentConfig()
        let captive: CampusNetCaptiveResult = await CampusNetClient.detectCaptivePortal(config: configValue)
        portalDetected = captive.portalUrl
        portalVia = captive.via
        if captive.captive && !captive.portalUrl.isEmpty {
            phase = .portal
            peek = CampusNetProbe(ok: true,
                                  title: "检测到强制认证页",
                                  detail: captive.via,
                                  phase: .portal)
            errorMessage = ""
            lastCheckAt = Date()
            isBusy = false
            return
        }
        // 没有被劫持：再用认证页 / 联网校验判断。
        let responsive: Bool = !captive.via.contains("不可达")
        if !captive.captive && responsive {
            phase = .online
            peek = CampusNetProbe(ok: true, title: "网络正常（未被认证页拦截）", detail: captive.via, phase: .online)
            errorMessage = ""
        } else {
            let reachable: CampusNetProbe = await CampusNetClient.probe(config: configValue)
            peek = reachable
            phase = reachable.phase
            if !reachable.ok {
                errorMessage = reachable.title
            } else {
                errorMessage = ""
            }
        }
        lastCheckAt = Date()
        isBusy = false
    }

    /// 一键登录。
    func login() async {
        if isBusy { return }
        let cfg: CampusNetConfig = currentConfig()
        if cfg.account.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            errorMessage = "请先填写校园网账号"
            return
        }
        if password.isEmpty {
            errorMessage = "请先填写校园网密码"
            return
        }
        // 配置已按最新输入走过一次 currentConfig 校验；这里先存一次再标记忙碌，
        // 避免 `saveConfig()`（@MainActor 同步方法）落在 `await` 之后被并发检查挑刺。
        saveConfig()
        isBusy = true
        phase = .working
        peek = CampusNetProbe(ok: false, title: "正在提交认证…", detail: cfg.portalUrl, phase: .working)
        errorMessage = ""
        noticeMessage = ""
        let passwordValue: String = password
        let result: CampusNetProbe = await CampusNetClient.login(config: cfg, password: passwordValue)
        peek = result
        phase = result.phase
        lastCheckAt = Date()
        if result.ok {
            noticeMessage = result.title
            portalDetected = ""
            errorMessage = ""
        } else {
            errorMessage = result.title + (result.detail.isEmpty ? "" : ("：" + result.detail))
        }
        isBusy = false
    }

    /// 注销（认证页有注销链接才真正提交）。
    func logout() async {
        if isBusy { return }
        isBusy = true
        phase = .working
        errorMessage = ""
        noticeMessage = ""
        let result: CampusNetProbe = await CampusNetClient.logout(config: currentConfig())
        peek = result
        phase = result.phase
        lastCheckAt = Date()
        if result.ok {
            noticeMessage = result.title
            portalDetected = ""
        } else {
            errorMessage = result.title + (result.detail.isEmpty ? "" : ("：" + result.detail))
        }
        isBusy = false
    }

    // MARK: - 配置持久化

    private func currentConfig() -> CampusNetConfig {
        var value: CampusNetConfig = config
        value.portalUrl = config.portalUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        value.account = config.account.trimmingCharacters(in: .whitespacesAndNewlines)
        value.ssidKeyword = ssidKeyword.trimmingCharacters(in: .whitespacesAndNewlines)
        return value
    }

    /// 保存配置（页面里的输入框改动后调用）。
    func saveConfig() {
        config = currentConfig()
        CampusNetService.storeConfig(config)
        CampusNetService.storePassword(password)
    }

    private static func loadConfig() -> CampusNetConfig? {
        guard let data: Data = UserDefaults.standard.data(forKey: configKey) else { return nil }
        do {
            return try JSONDecoder().decode(CampusNetConfig.self, from: data)
        } catch {
            return nil
        }
    }

    private static func storeConfig(_ config: CampusNetConfig) {
        do {
            let data: Data = try JSONEncoder().encode(config)
            UserDefaults.standard.set(data, forKey: configKey)
        } catch {
            // 编码失败极罕见；失败时至少保住认证页地址。
            UserDefaults.standard.set(config.portalUrl, forKey: configKey + ".portalUrl")
        }
    }

    // MARK: - 钥匙串（密码）

    private static func loadPassword() -> String {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: keychainService,
            kSecAttrAccount as String: passwordKey,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var result: CFTypeRef?
        let status: OSStatus = SecItemCopyMatching(query as CFDictionary, &result)
        if status != errSecSuccess { return "" }
        if let data: Data = result as? Data {
            return String(data: data, encoding: .utf8) ?? ""
        }
        return ""
    }

    private static func storePassword(_ value: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: keychainService,
            kSecAttrAccount as String: passwordKey,
        ]
        SecItemDelete(query as CFDictionary)
        if value.isEmpty { return }
        var insert: [String: Any] = query
        insert[kSecValueData as String] = Data(value.utf8)
        insert[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(insert as CFDictionary, nil)
    }

    // MARK: - Wi-Fi 名称

    /// 取当前 Wi-Fi 名。iOS 14+ 需要定位权限才能拿到真实 SSID，
    /// 拿不到时回退为「已连接 Wi-Fi」；校园网判定仍可用强制门户探测兜底。
    func refreshWifi() {
        let info: [String: Any]? = currentWifiInfo()
        let ssid: String = (info?["SSID"] as? String) ?? ""
        if ssid == "<unknown ssid>" || ssid.isEmpty {
            if isWifiActive {
                wifiName = "已连接 Wi-Fi（名称需定位权限）"
            } else {
                wifiName = "未连接 Wi-Fi"
            }
        } else {
            wifiName = ssid
        }
    }

    private func currentWifiInfo() -> [String: Any]? {
        // 用 CNCopyCurrentNetworkInfo 取 SSID（需定位权限与 Access WiFi Information 能力）。
        // 这里用条件判断导入，避免在未链接 SystemConfiguration.CaptiveNetwork 时编译失败。
        return CampusNetWifiBridge.currentNetworkInfo()
    }

    // MARK: - 展示

    var isCampusWifi: Bool {
        return CampusNetClient.matchesSsid(wifiName, keyword: ssidKeyword)
    }

    var lastCheckText: String {
        guard let at: Date = lastCheckAt else { return "尚未检测" }
        let formatter: DateFormatter = DateFormatter()
        formatter.dateFormat = "HH:mm:ss"
        return formatter.string(from: at)
    }
}
