import SwiftUI
import Shared

/// 今日校园入口界面：登录 → 待办列表 → 执行提交 → 结果/历史。
///
/// 依赖注入：`@StateObject private var service: CpdailyService`。
/// 默认参数负责创建，外部可以塞一个已初始化好的实例（例如 App 级单例或测试替身），
/// 所以这里不写 `@EnvironmentObject`，避免 lead 集成时还要改 RootView 注入链路。
struct CpdailyView: View {

    @StateObject private var service: CpdailyService
    @State private var showSettings: Bool = false
    @State private var showHistory: Bool = false
    @State private var cookieDraft: String = ""

    init(service: CpdailyService? = nil) {
        let instance: CpdailyService = service ?? CpdailyService()
        _service = StateObject(wrappedValue: instance)
    }

    var body: some View {
        NavigationView {
            List {
                headerSection
                messageSections
                if service.isSignedIn {
                    taskSection
                    historySection
                } else {
                    loginSection
                }
                aboutSection
            }
            .listStyle(.insetGrouped)
            .navigationTitle("今日校园")
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    refreshButton
                }
            }
            .refreshable {
                await service.refresh()
            }
            .sheet(isPresented: $showSettings) {
                CpdailySettingsView(config: service.config,
                                    onSave: { saved in
                                        service.saveConfig(saved)
                                        showSettings = false
                                    },
                                    onCancel: { showSettings = false })
            }
            .overlay(busyOverlay)
        }
    }

    // MARK: - 头部

    @ViewBuilder
    private var messageSections: some View {
        if service.lastError.isEmpty == false {
            errorSection
        }
        if service.lastNotice.isEmpty == false {
            noticeSection
        }
    }

    private var headerSection: some View {
        Section {
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 8) {
                    Image(systemName: service.isSignedIn ? "checkmark.shield.fill" : "person.crop.circle.badge.questionmark")
                        .foregroundColor(service.isSignedIn ? Color.ptuGreen : Color.ptuOrange)
                    Text(service.authText)
                        .font(.subheadline.weight(.semibold))
                    Spacer()
                    Pill(text: service.isSignedIn ? "已登录" : "未登录",
                         color: service.isSignedIn ? Color.ptuGreen : Color.ptuOrange)
                }
                Text(service.windowText + " · " + service.nextWindowText)
                    .font(.caption)
                    .foregroundColor(.secondary)
                if service.isSignedIn {
                    HStack(spacing: 8) {
                        StatCard(value: String(service.tasks.count),
                                 label: "今日任务",
                                 icon: "list.bullet",
                                 color: Color.ptuBlue)
                        StatCard(value: String(service.pendingCount),
                                 label: "待签到",
                                 icon: "clock.badge.exclamationmark",
                                 color: Color.ptuOrange)
                    }
                }
            }
            .padding(.vertical, 4)
        }
    }

    private var errorSection: some View {
        Section {
            HStack(alignment: .top, spacing: 10) {
                Image(systemName: "exclamationmark.triangle.fill")
                    .foregroundColor(Color.ptuRed)
                Text(service.lastError)
                    .font(.footnote)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Button {
                    service.lastError = ""
                } label: {
                    Image(systemName: "xmark.circle.fill").foregroundColor(Color.secondary)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("关闭错误提示")
            }
        }
    }

    private var noticeSection: some View {
        Section {
            NoticeBanner(text: service.lastNotice, onDismiss: { service.lastNotice = "" })
                .listRowInsets(EdgeInsets())
                .listRowBackground(Color.clear)
        }
    }

    // MARK: - 登录

    private var loginSection: some View {
        Section {
            Picker("方式", selection: $service.loginMode) {
                Text("短信验证码").tag(String("sms"))
                Text("账号密码").tag(String("password"))
            }
            .pickerStyle(.segmented)

            if service.loginMode == "sms" {
                TextField("手机号", text: $service.smsPhone)
                    .keyboardType(.numberPad)
                HStack {
                    TextField("验证码", text: $service.smsCode)
                        .keyboardType(.numberPad)
                    Button(service.smsCountdown > 0 ? (String(service.smsCountdown) + "s") : "获取验证码") {
                        Task { await service.sendSmsCode() }
                    }
                    .disabled(service.busy || service.smsCountdown > 0)
                    .buttonStyle(.bordered)
                }
                Button(action: { Task { await service.loginWithSms() } }) {
                    loginLabel("短信登录")
                }
                .disabled(service.busy)
            } else {
                TextField("学号 / 工号", text: $service.username)
                    .autocapitalization(.none)
                    .disableAutocorrection(true)
                SecureField("统一身份认证密码", text: $service.password)
                Toggle("记住密码（Keychain）", isOn: $service.rememberPassword)
                Button(action: { Task { await service.loginWithPassword() } }) {
                    loginLabel("账号密码登录")
                }
                .disabled(service.busy)
            }

            DisclosureGroup("手动粘贴 Cookie") {
                VStack(alignment: .leading, spacing: 8) {
                    TextEditor(text: $cookieDraft)
                        .frame(minHeight: 90)
                        .font(.footnote)
                        .overlay(RoundedRectangle(cornerRadius: 8).stroke(Color.secondary.opacity(0.3)))
                    Button("保存 Cookie") {
                        service.applyManualCookie(cookieDraft)
                        cookieDraft = ""
                    }
                    .buttonStyle(.bordered)
                }
            }
        } header: {
            Text("登录")
        }
    }

    private func loginLabel(_ title: String) -> some View {
        HStack {
            Spacer()
            if service.busy {
                ProgressView().padding(.trailing, 6)
            }
            Text(title).font(.subheadline.weight(.semibold))
            Spacer()
        }
        .padding(.vertical, 6)
    }

    // MARK: - 任务

    private var taskSection: some View {
        Section {
            if service.tasks.isEmpty {
                EmptyStateView(icon: "checkmark.seal",
                               title: service.busy ? "正在加载" : "暂无任务",
                               message: service.busy ? "正在向今日校园拉取今天的待办"
                                                     : "下拉刷新，或到时段内再来看看")
            } else {
                ForEach(service.tasks) { item in
                    taskRow(item)
                }
            }
        } header: {
            HStack {
                Text("今日待办")
                Spacer()
                Text(service.taskSummary).font(.caption).foregroundColor(Color.secondary)
            }
        }
    }

    private func taskRow(_ item: CpdailyTaskItem) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(item.name)
                        .font(.subheadline.weight(.semibold))
                    if item.timeRangeText.isEmpty == false {
                        Text(item.timeRangeText)
                            .font(.caption)
                            .foregroundColor(Color.secondary)
                    }
                    if item.placeText.isEmpty == false {
                        Text(item.placeText)
                            .font(.caption)
                            .foregroundColor(Color.secondary)
                    }
                }
                Spacer()
                statusPill(item)
            }

            HStack(spacing: 8) {
                if item.photoText.isEmpty == false {
                    Pill(text: item.photoText, color: Color.ptuOrange)
                }
                if item.windowText.isEmpty == false {
                    Text(item.windowText)
                        .font(.caption2)
                        .foregroundColor(Color.secondary)
                }
                Spacer()
                Button {
                    Task { await service.submit(item: item) }
                } label: {
                    Text(item.signed ? "已签到" : "签到")
                        .font(.caption.weight(.semibold))
                }
                .buttonStyle(.borderedProminent)
                .disabled(service.busy || item.signed)
            }

            if let state: String = service.taskStates[item.id], state.isEmpty == false {
                Text(state)
                    .font(.caption2)
                    .foregroundColor(item.signed ? Color.ptuGreen : Color.secondary)
                    .lineLimit(3)
            }
        }
        .padding(.vertical, 4)
    }

    private func statusPill(_ item: CpdailyTaskItem) -> some View {
        let color: Color = CpdailyView.color(for: item.statusColor)
        return Pill(text: item.statusText, color: color)
    }

    static func color(for status: CpdailyStatusColor) -> Color {
        switch status {
        case .green:
            return Color.ptuGreen
        case .orange:
            return Color.ptuOrange
        case .red:
            return Color.ptuRed
        case .gray:
            return Color.secondary
        }
    }

    // MARK: - 历史

    private var historySection: some View {
        Section {
            DisclosureGroup(isExpanded: $showHistory) {
                if service.history.isEmpty {
                    Text("还没有执行记录").font(.caption).foregroundColor(Color.secondary)
                } else {
                    ForEach(service.history) { entry in
                        HStack(alignment: .top, spacing: 8) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(entry.taskName.isEmpty ? "签到" : entry.taskName)
                                    .font(.caption.weight(.semibold))
                                Text(entry.message)
                                    .font(.caption2)
                                    .foregroundColor(Color.secondary)
                                    .lineLimit(2)
                            }
                            Spacer()
                            VStack(alignment: .trailing, spacing: 2) {
                                Text(entry.label).font(.caption2)
                                Text(entry.timeText).font(.caption2).foregroundColor(Color.secondary)
                            }
                        }
                    }
                    Button("清空历史") { service.clearHistory() }
                        .buttonStyle(.plain)
                        .foregroundColor(Color.ptuRed)
                }
            } label: {
                Label("执行记录（" + String(service.history.count) + "）", systemImage: "clock.arrow.circlepath")
            }
        }
    }

    // MARK: - 关于

    private var aboutSection: some View {
        Section {
            if service.isSignedIn {
                Button(role: .destructive) {
                    service.logout()
                } label: {
                    Text("退出登录")
                }
            }
            Button {
                showSettings = true
            } label: {
                Label("签到设置", systemImage: "gearshape")
            }
            DisclosureGroup("协议与加密") {
                ForEach(service.cryptoReport, id: \.self) { line in
                    Text(line)
                        .font(.caption2)
                        .foregroundColor(Color.secondary)
                }
                Button("运行加密自检") {
                    service.runCryptoSelfTest()
                }
                .buttonStyle(.bordered)
            }
            if service.baseUrlInUse.isEmpty == false {
                Text("当前节点：" + service.baseUrlInUse)
                    .font(.caption2)
                    .foregroundColor(Color.secondary)
            }
            Text("iOS 版不提供后台定时巡检/自动签到（系统不允许常驻后台任务）。所有请求都在你主动操作时发出；到点只会发一条本地通知提醒。")
                .font(.caption2)
                .foregroundColor(Color.secondary)
        } header: {
            Text("更多")
        }
    }

    // MARK: - 工具

    private var refreshButton: some View {
        Button {
            Task { await service.refresh() }
        } label: {
            if service.busy {
                ProgressView()
            } else {
                Image(systemName: "arrow.clockwise")
            }
        }
        .disabled(service.busy || !service.isSignedIn)
        .accessibilityLabel("刷新任务")
    }

    @ViewBuilder
    private var busyOverlay: some View {
        if service.busy && service.busyText.isEmpty == false {
            VStack(spacing: 8) {
                ProgressView()
                Text(service.busyText).font(.caption)
            }
            .padding(14)
            .background(AppTheme.card)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            .shadow(radius: 6)
        }
    }
}

/// 设置页：站点、默认坐标、抖动、提醒时段、本地通知开关。
struct CpdailySettingsView: View {

    @State private var config: CpdailyConfig
    @State private var notifyEnabled: Bool
    let onSave: (CpdailyConfig) -> Void
    let onCancel: () -> Void

    @State private var baseUrlText: String = ""
    @State private var lngText: String = ""
    @State private var latText: String = ""
    @State private var radiusText: String = ""
    @State private var jitterText: String = ""
    @State private var windowText: String = ""
    @State private var addressText: String = ""

    init(config: CpdailyConfig,
         onSave: @escaping (CpdailyConfig) -> Void,
         onCancel: @escaping () -> Void) {
        _config = State(initialValue: config)
        _notifyEnabled = State(initialValue: config.notifyEnabled)
        self.onSave = onSave
        self.onCancel = onCancel
    }

    var body: some View {
        NavigationView {
            Form {
                Section {
                    TextField("https://xxx.campusphere.net（留空自动探测）", text: $baseUrlText)
                        .keyboardType(.URL)
                        .autocapitalization(.none)
                        .disableAutocorrection(true)
                } header: {
                    Text("站点")
                }
                Section {
                    TextField("经度", text: $lngText)
                        .keyboardType(.numbersAndPunctuation)
                    TextField("纬度", text: $latText)
                        .keyboardType(.numbersAndPunctuation)
                    TextField("地址描述", text: $addressText)
                    TextField("围栏半径（米）", text: $radiusText)
                        .keyboardType(.decimalPad)
                    TextField("抖动半径（米）", text: $jitterText)
                        .keyboardType(.decimalPad)
                } header: {
                    Text("默认打卡位置（任务无围栏时使用）")
                }
                Section {
                    TextField("21:50-23:10", text: $windowText)
                        .autocapitalization(.none)
                } header: {
                    Text("提醒时段")
                } footer: {
                    Text("格式 HH:mm-HH:mm，多个时段用逗号分隔；跨午夜可写 23:00-01:00。")
                }
                Section {
                    Toggle("进入时段时提醒", isOn: $notifyEnabled)
                } header: {
                    Text("本地通知")
                }
                if let error: String = CpdailyWindows.shared.validate(text: windowText) {
                    Section {
                        Text(error).font(.caption).foregroundColor(Color.ptuRed)
                    }
                }
            }
            .navigationTitle("签到设置")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { onCancel() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") { save() }
                        .disabled(CpdailyWindows.shared.validate(text: windowText) != nil)
                }
            }
            .onAppear(perform: fill)
        }
    }

    private func fill() {
        baseUrlText = config.baseUrl
        lngText = CpdailyEditing.doubleText(config.placeLng)
        latText = CpdailyEditing.doubleText(config.placeLat)
        radiusText = CpdailyEditing.doubleText(config.placeRadius)
        jitterText = CpdailyEditing.doubleText(config.jitterMeters)
        windowText = config.timeWindow
        addressText = config.placeAddress
        notifyEnabled = config.notifyEnabled
    }

    private func save() {
        var saved: CpdailyConfig = config
        saved.notifyEnabled = notifyEnabled
        saved.baseUrl = CpdailyClient.normalizeBase(baseUrlText)
        saved.placeLng = CpdailyEditing.parseDouble(lngText, fallback: config.placeLng)
        saved.placeLat = CpdailyEditing.parseDouble(latText, fallback: config.placeLat)
        saved.placeRadius = CpdailyEditing.parseDouble(radiusText, fallback: config.placeRadius)
        saved.jitterMeters = CpdailyEditing.parseDouble(jitterText, fallback: config.jitterMeters)
        saved.placeAddress = addressText
        saved.timeWindow = CpdailyWindows.shared.normalize(text: windowText)
        onSave(saved)
    }
}

enum CpdailyEditing {
    static func doubleText(_ value: Double) -> String {
        if value == value.rounded() {
            return String(Int(value))
        }
        return String(value)
    }

    static func parseDouble(_ text: String, fallback: Double) -> Double {
        let trimmed: String = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return fallback }
        guard let parsed: Double = Double(trimmed) else { return fallback }
        return parsed
    }
}
