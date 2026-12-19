//
//  CampusNetView.swift
//  PTUCampus
//
//  校园网 Portal 认证界面：
//   - 顶部状态卡：当前 Wi-Fi、认证状态、最近检测时间、检测到/正在使用的认证页
//   - 一键登录 / 注销 / 重新检测
//   - 失败原因（红字）与成功提示（绿字）
//   - 可折叠的设置区：认证页地址、账号、密码、SSID 关键字、进页面自动探测
//
//  入口约定（与 ServicesHubView 一致）：
//    CampusNetView()                  ← NavigationLink 里直接用，自己持有 service
//    CampusNetView(service: shared)   ← 复用外部 service
//  只用 iOS 16 支持的 API，不依赖 AppState。
//

import SwiftUI

struct CampusNetView: View {

    @StateObject private var service: CampusNetService

    /// 设置区是否展开（默认收起，只显示状态与按钮）。
    @State private var showSettings: Bool = false
    /// 是否已经跑过 onAppear 的自动探测（避免每次回退都重复提交）。
    @State private var didLaunch: Bool = false

    init() {
        _service = StateObject(wrappedValue: CampusNetService())
    }

    init(service: CampusNetService) {
        _service = StateObject(wrappedValue: service)
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                if !service.errorMessage.isEmpty {
                    banner(text: service.errorMessage,
                           icon: "exclamationmark.triangle.fill",
                           tint: .ptuRed) {
                        service.errorMessage = ""
                    }
                }
                if !service.noticeMessage.isEmpty {
                    banner(text: service.noticeMessage,
                           icon: "checkmark.circle.fill",
                           tint: .ptuGreen) {
                        service.noticeMessage = ""
                    }
                }

                statusCard
                actionButtons
                detailCard
                settingsCard
                helpCard
            }
            .padding(16)
        }
        .background(AppTheme.pageBackground.ignoresSafeArea())
        .navigationTitle("校园网")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            service.startMonitoring()
            if !didLaunch {
                didLaunch = true
                service.onAppear()
            }
        }
        .onDisappear {
            // 页面离开后停止网络监听，避免常驻耗电；service 本身仍然保留状态。
            service.stopMonitoring()
        }
    }

    // MARK: - 状态卡

    private var statusCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                ZStack {
                    Circle()
                        .fill(phaseColor.opacity(0.16))
                        .frame(width: 44, height: 44)
                    Image(systemName: phaseIcon)
                        .font(.system(size: 19, weight: .semibold))
                        .foregroundColor(phaseColor)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(service.phase.title)
                        .font(.title3.weight(.semibold))
                    Text(service.peek.title)
                        .font(.caption)
                        .foregroundColor(.secondary)
                        .lineLimit(2)
                }
                Spacer(minLength: 6)
                if service.isBusy {
                    ProgressView()
                }
            }

            if !service.peek.detail.isEmpty {
                Text(service.peek.detail)
                    .font(.caption)
                    .foregroundColor(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }

            Divider()

            HStack(spacing: 8) {
                Image(systemName: service.isWifiActive ? "wifi" : "wifi.slash")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundColor(service.isWifiActive ? .ptuSky : .secondary)
                Text(service.wifiName)
                    .font(.caption)
                    .lineLimit(1)
                Spacer(minLength: 6)
                Text("上次检测 " + service.lastCheckText)
                    .font(.caption2)
                    .foregroundColor(.secondary)
            }

            if !service.config.account.isEmpty {
                HStack(spacing: 6) {
                    Image(systemName: "person.fill")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundColor(.secondary)
                    Text(service.config.account)
                        .font(.caption)
                        .foregroundColor(.secondary)
                        .lineLimit(1)
                    Spacer(minLength: 4)
                    if service.isCampusWifi {
                        Text("校园网")
                            .font(.caption2.weight(.semibold))
                            .foregroundColor(.ptuSky)
                            .padding(.horizontal, 7)
                            .padding(.vertical, 2)
                            .background(Color.ptuSky.opacity(0.14))
                            .clipShape(Capsule())
                    }
                }
            }
        }
        .card()
    }

    // MARK: - 按钮

    private var actionButtons: some View {
        VStack(spacing: 10) {
            Button {
                Task { await service.login() }
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "lock.open.fill")
                        .font(.system(size: 13, weight: .semibold))
                    Text(service.isBusy ? "处理中…" : "一键登录")
                        .font(.subheadline.weight(.semibold))
                }
                .foregroundColor(.white)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 13)
                .background(canLogin ? Color.ptuSky : Color.gray.opacity(0.45))
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            }
            .buttonStyle(.plain)
            .disabled(!canLogin)

            HStack(spacing: 10) {
                secondaryButton(title: "重新检测",
                                icon: "arrow.clockwise",
                                tint: .ptuBlue,
                                enabled: !service.isBusy) {
                    Task { await service.detect() }
                }
                secondaryButton(title: "注销认证",
                                icon: "lock.fill",
                                tint: .ptuRed,
                                enabled: !service.isBusy) {
                    Task { await service.logout() }
                }
            }
        }
    }

    private var canLogin: Bool {
        if service.isBusy { return false }
        let account: String = service.config.account.trimmingCharacters(in: .whitespacesAndNewlines)
        return !account.isEmpty && !service.password.isEmpty
    }

    private func secondaryButton(title: String,
                                 icon: String,
                                 tint: Color,
                                 enabled: Bool,
                                 action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 5) {
                Image(systemName: icon)
                    .font(.system(size: 12, weight: .semibold))
                Text(title)
                    .font(.subheadline.weight(.semibold))
            }
            .foregroundColor(enabled ? tint : Color.gray)
            .frame(maxWidth: .infinity)
            .padding(.vertical, 11)
            .background((enabled ? tint : Color.gray).opacity(0.12))
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
    }

    // MARK: - 详情

    private var detailCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("认证详情")
                .font(.subheadline.weight(.semibold))
            ServiceInfoRow(label: "认证页", value: service.config.portalUrl)
            if !service.portalDetected.isEmpty {
                ServiceInfoRow(label: "门户跳转", value: service.portalDetected)
            }
            if !service.portalVia.isEmpty {
                ServiceInfoRow(label: "探测方式", value: service.portalVia)
            }
            ServiceInfoRow(label: "SSID 判定",
                           value: service.isCampusWifi ? "是校园网" : "非校园网关键字")
        }
        .card()
    }

    // MARK: - 设置

    private var settingsCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Button {
                withAnimation(.easeInOut(duration: 0.18)) {
                    showSettings.toggle()
                }
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "gearshape.fill")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundColor(.secondary)
                    Text("认证设置")
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(.primary)
                    Spacer(minLength: 4)
                    Text(showSettings ? "收起" : "展开")
                        .font(.caption)
                        .foregroundColor(.secondary)
                    Image(systemName: showSettings ? "chevron.up" : "chevron.down")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundColor(.secondary)
                }
            }
            .buttonStyle(.plain)

            if showSettings {
                Divider()
                settingField(title: "认证页地址",
                             text: Binding(get: { service.config.portalUrl },
                                           set: { service.config.portalUrl = $0 }),
                             placeholder: "http://192.168.x.x/a79.htm",
                             keyboard: .URL,
                             secure: false)
                settingField(title: "校园网账号",
                             text: Binding(get: { service.config.account },
                                           set: { service.config.account = $0 }),
                             placeholder: "学号 / 手机号",
                             keyboard: .asciiCapable,
                             secure: false)
                settingField(title: "密码",
                             text: Binding(get: { service.password },
                                           set: { service.password = $0 }),
                             placeholder: "校园网密码（存钥匙串）",
                             keyboard: .asciiCapable,
                             secure: true)
                settingField(title: "SSID 关键字",
                             text: Binding(get: { service.ssidKeyword },
                                           set: { service.ssidKeyword = $0 }),
                             placeholder: "多个用 | 分隔",
                             keyboard: .asciiCapable,
                             secure: false)
                Toggle(isOn: Binding(get: { service.config.autoProbeOnAppear },
                                     set: { service.config.autoProbeOnAppear = $0 })) {
                    Text("进入页面自动检测")
                        .font(.caption)
                }
                .toggleStyle(SwitchToggleStyle(tint: .ptuSky))

                HStack(spacing: 10) {
                    Button {
                        service.saveConfig()
                        service.noticeMessage = "设置已保存"
                    } label: {
                        Text("保存设置")
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor(.white)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 11)
                            .background(Color.ptuSky)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    .buttonStyle(.plain)

                    Button {
                        service.config = CampusNetConfig.default
                        service.ssidKeyword = CampusNetConfig.default.ssidKeyword
                        service.saveConfig()
                        service.noticeMessage = "已恢复默认认证页"
                    } label: {
                        Text("恢复默认")
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor(.ptuSky)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 11)
                            .background(Color.ptuSky.opacity(0.12))
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .card()
    }

    private func settingField(title: String,
                              text: Binding<String>,
                              placeholder: String,
                              keyboard: UIKeyboardType,
                              secure: Bool) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title)
                .font(.caption)
                .foregroundColor(.secondary)
            Group {
                if secure {
                    SecureField(placeholder, text: text)
                } else {
                    TextField(placeholder, text: text)
                        .keyboardType(keyboard)
                        .autocapitalization(.none)
                        .disableAutocorrection(true)
                }
            }
            .textFieldStyle(.plain)
            .padding(.horizontal, 10)
            .padding(.vertical, 9)
            .background(AppTheme.subtle)
            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
    }

    // MARK: - 说明

    private var helpCard: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("说明")
                .font(.subheadline.weight(.semibold))
            line("1", "连上学校 Wi-Fi 后打开本页；如果被 Portal 拦住，会自动识别并给出认证页。")
            line("2", "点「一键登录」会用账号密码自动提交认证页表单；失败时上方红字给出原因（表单没找到、账号密码错误、认证页不可达等）。")
            line("3", "认证页地址变化时可在「认证设置」里改；密码只保存在本机钥匙串。")
            line("4", "iOS 不允许 App 在后台长期在线守护，所以状态是在打开 App / 切换 Wi-Fi / 回到前台时刷新。")
        }
        .card()
    }

    private func line(_ index: String, _ text: String) -> some View {
        HStack(alignment: .top, spacing: 6) {
            Text(index + ".")
                .font(.caption2.weight(.semibold))
                .foregroundColor(.secondary)
                .padding(.top, 2)
            Text(text)
                .font(.caption)
                .foregroundColor(.secondary)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
        }
    }

    private func banner(text: String,
                        icon: String,
                        tint: Color,
                        onClose: @escaping () -> Void) -> some View {
        HStack(alignment: .top, spacing: 8) {
            Image(systemName: icon)
                .font(.system(size: 13, weight: .semibold))
                .foregroundColor(tint)
            Text(text)
                .font(.caption)
                .foregroundColor(.primary)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 4)
            Button(action: onClose) {
                Image(systemName: "xmark")
                    .font(.system(size: 10, weight: .bold))
                    .foregroundColor(.secondary)
            }
            .buttonStyle(.plain)
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(tint.opacity(0.10))
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private var phaseColor: Color {
        switch service.phase {
        case .online: return .ptuGreen
        case .portal: return .ptuOrange
        case .failed: return .ptuRed
        case .offline: return .gray
        case .working: return .ptuBlue
        case .idle: return .secondary
        }
    }

    private var phaseIcon: String {
        switch service.phase {
        case .online: return "checkmark.shield.fill"
        case .portal: return "exclamationmark.shield.fill"
        case .failed: return "xmark.shield.fill"
        case .offline: return "wifi.slash"
        case .working: return "hourglass"
        case .idle: return "questionmark.circle"
        }
    }
}
