import SwiftUI
import PhotosUI

// MARK: - 头像

final class V2ProfileStore: ObservableObject {
    static let shared = V2ProfileStore()

    @Published var avatar: UIImage?

    private let url: URL

    private init() {
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        url = support.appendingPathComponent("profile-avatar.jpg")
        avatar = UIImage(contentsOfFile: url.path)
    }

    func save(_ image: UIImage) {
        guard let data = image.jpegData(compressionQuality: 0.86) else { return }
        try? data.write(to: url, options: .atomic)
        avatar = image
    }

    func reset() {
        try? FileManager.default.removeItem(at: url)
        avatar = nil
    }
}

// MARK: - 我的

struct ProfilePage: View {
    @EnvironmentObject var store: AppStore
    @EnvironmentObject var router: V2Router
    @ObservedObject private var profile = V2ProfileStore.shared
    @StateObject private var jw = JwService()
    @StateObject private var chaoxing = ChaoxingService()
    @StateObject private var wanxiao = WanxiaoService()

    @AppStorage("v2.appearance") private var appearance = "auto"

    @State private var showEditProfile = false
    @State private var showSync = false
    @State private var showSyncSettings = false
    @State private var showPersonalization = false
    @State private var showReminders = false
    @State private var accountToken = 0
    @State private var detailService: ServiceDestination?

    private var anySignedIn: Bool {
        jw.isSignedIn || chaoxing.isSignedIn || wanxiao.isLoggedIn
    }

    private func accountRows() -> [V2AccountRow] {
        [
            V2AccountRow(destination: .jw, signedIn: jw.isSignedIn),
            V2AccountRow(destination: .chaoxing, signedIn: chaoxing.isSignedIn),
            V2AccountRow(destination: .wanxiao, signedIn: wanxiao.isLoggedIn),
            V2AccountRow(destination: .parcelTrack, signedIn: ParcelKeyStore.isConfigured),
        ]
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    header
                    profileCard
                    appearanceSection
                    accountsSection
                    syncSection
                    extraSection
                }
                .padding(.horizontal, V2Metric.hMargin)
                .padding(.top, 4)
                .padding(.bottom, V2Metric.tabBarClearance)
            }
            .scrollIndicators(.hidden)
            .background(V2Color.page.ignoresSafeArea())
            .toolbar(.hidden, for: .navigationBar)
            .onAppear { accountToken += 1 }
            .sheet(isPresented: $showEditProfile) {
                V2EditProfileSheet().environmentObject(store)
            }
            .sheet(isPresented: $showSync) {
                V2SyncSheet().environmentObject(store)
            }
            .sheet(isPresented: $showSyncSettings) {
                V2SyncSettingsSheet().environmentObject(store)
            }
            .sheet(isPresented: $showPersonalization) {
                V2PersonalizationSheet().environmentObject(store)
            }
            .sheet(isPresented: $showReminders) {
                V2ReminderSheet().environmentObject(store)
            }
            .sheet(item: $detailService) { destination in
                V2AccountDetailSheet(
                    destination: destination,
                    signedIn: accountRows().first { $0.destination == destination }?.signedIn ?? false,
                    onLogout: { logout(destination) }
                )
                .environmentObject(router)
            }
        }
    }

    private func logout(_ destination: ServiceDestination) {
        switch destination {
        case .jw: jw.logout()
        case .chaoxing: chaoxing.logout()
        case .wanxiao: wanxiao.logout()
        default: break
        }
        accountToken += 1
    }

    private var header: some View {
        HStack(alignment: .center, spacing: 8) {
            Text("我的")
                .font(V2Font.largeTitle)
                .foregroundStyle(V2Color.text)
            Spacer(minLength: 4)
            V2HeaderButton(systemName: "bell", badge: !store.todoItems.isEmpty) {
                showReminders = true
            }
            .accessibilityLabel("通知")
            V2HeaderButton(systemName: "qrcode") {
                detailService = .wanxiao
            }
            .accessibilityLabel("二维码")
        }
        .padding(.top, 6)
    }

    // MARK: 资料卡

    private var profileCard: some View {
        VStack(spacing: 0) {
            HStack(spacing: 14) {
                avatarView
                VStack(alignment: .leading, spacing: 4) {
                    Text(store.data.nickname.isEmpty ? "PTUer" : store.data.nickname)
                        .font(.system(size: 19, weight: .semibold))
                        .foregroundStyle(V2Color.text)
                        .lineLimit(1)
                    Text(store.data.semesterName)
                        .font(V2Font.rowSub)
                        .foregroundStyle(V2Color.secondary)
                        .lineLimit(1)
                    HStack(spacing: 6) {
                        Circle()
                            .fill(anySignedIn ? V2Color.ok : V2Color.tertiary)
                            .frame(width: 6, height: 6)
                        Text(anySignedIn ? "已认证" : "未认证")
                            .font(V2Font.caption)
                            .foregroundStyle(V2Color.secondary)
                    }
                }
                Spacer(minLength: 0)
                Button {
                    showEditProfile = true
                } label: {
                    Text("编辑")
                        .font(.system(size: 13, weight: .medium))
                        .foregroundStyle(V2Color.accent)
                        .padding(.horizontal, 12)
                        .frame(height: 30)
                        .background(V2Color.accent.opacity(0.10))
                        .clipShape(Capsule())
                        .frame(minHeight: V2Metric.touchTarget)
                }
                .buttonStyle(.plain)
            }
            .padding(16)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(V2Color.card)
        .clipShape(RoundedRectangle(cornerRadius: V2Metric.cardRadius, style: .continuous))
    }

    private var avatarView: some View {
        Group {
            if let image = profile.avatar {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFill()
            } else {
                ZStack {
                    Circle().fill(V2Color.accent.opacity(0.16))
                    Text(String((store.data.nickname.isEmpty ? "P" : store.data.nickname).prefix(1)))
                        .font(.system(size: 22, weight: .semibold))
                        .foregroundStyle(V2Color.accent)
                }
            }
        }
        .frame(width: 54, height: 54)
        .clipShape(Circle())
        .overlay { Circle().strokeBorder(V2Color.hairline, lineWidth: 0.5) }
    }

    // MARK: 外观

    private var appearanceSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            V2SectionHeader(title: "外观")
            V2Segmented(
                options: [("light", "浅色"), ("dark", "深色"), ("auto", "自动")],
                selection: Binding(
                    get: { appearance },
                    set: { appearance = $0; router.colorSchemeOverride = $0 }
                )
            )
            .padding(.horizontal, 2)
        }
    }

    // MARK: 关联账号

    private var accountsSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            V2SectionHeader(title: "关联账号", trailing: "立即同步") {
                showSync = true
            }
            V2LinkedAccountsView(rows: accountRows()) { destination in
                detailService = destination
            }
        }
    }

    // MARK: 同步

    private var syncSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            V2SectionHeader(title: "数据与同步")
            VStack(spacing: 0) {
                V2Row(action: { showSync = true }) {
                    rowLabel(icon: "arrow.triangle.2.circlepath", tint: V2Color.accent,
                             title: "立即同步", detail: "按账号状态拉取一次数据")
                }
                V2Hairline(inset: 44)
                V2Row(action: { showSyncSettings = true }) {
                    rowLabel(icon: "slider.horizontal.3", tint: V2Color.violet,
                             title: "同步设置", detail: "提醒提前量与同步范围")
                }
            }
            .padding(.vertical, 4)
            .background(V2Color.card)
            .clipShape(RoundedRectangle(cornerRadius: V2Metric.cardRadius, style: .continuous))
        }
    }

    // MARK: 其他

    private var extraSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            V2SectionHeader(title: "其他")
            VStack(spacing: 0) {
                V2Row(action: { router.openService(.jw) }) {
                    rowLabel(icon: "chart.bar.doc.horizontal", tint: V2Color.ok,
                             title: "成绩查询", detail: "进入教务系统查看成绩")
                }
                V2Hairline(inset: 44)
                V2Row(action: { showPersonalization = true }) {
                    rowLabel(icon: "wand.and.stars", tint: V2Color.amber,
                             title: "个性化设置", detail: "界面版本、提醒与数据管理")
                }
            }
            .padding(.vertical, 4)
            .background(V2Color.card)
            .clipShape(RoundedRectangle(cornerRadius: V2Metric.cardRadius, style: .continuous))
        }
    }

    private func rowLabel(icon: String, tint: Color, title: String, detail: String) -> some View {
        HStack(spacing: 12) {
            V2IconBadge(systemName: icon, tint: tint, size: 32)
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(V2Font.rowTitle)
                    .foregroundStyle(V2Color.text)
                Text(detail)
                    .font(V2Font.rowSub)
                    .foregroundStyle(V2Color.secondary)
            }
        }
    }
}

// MARK: - 关联账号

struct V2AccountRow: Identifiable {
    let destination: ServiceDestination
    let signedIn: Bool

    var id: String { destination.id }

    var label: String {
        switch destination {
        case .parcelTrack: return signedIn ? "已配置" : "未配置"
        default: return signedIn ? "已登录" : "未登录"
        }
    }
}

struct V2LinkedAccountsView: View {
    let rows: [V2AccountRow]
    let onSelect: (ServiceDestination) -> Void

    var body: some View {
        VStack(spacing: 0) {
            ForEach(Array(rows.enumerated()), id: \.element.id) { index, row in
                Button {
                    onSelect(row.destination)
                } label: {
                    HStack(spacing: 12) {
                        V2IconBadge(systemName: row.destination.icon, tint: row.destination.color, size: 32)
                        Text(row.destination.title)
                            .font(V2Font.rowTitle)
                            .foregroundStyle(V2Color.text)
                        Spacer(minLength: 8)
                        Circle()
                            .fill(row.signedIn ? V2Color.ok : V2Color.tertiary.opacity(0.5))
                            .frame(width: 7, height: 7)
                        Text(row.label)
                            .font(V2Font.rowSub)
                            .foregroundStyle(row.signedIn ? V2Color.ok : V2Color.secondary)
                        Image(systemName: "chevron.right")
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(V2Color.tertiary)
                    }
                    .padding(.horizontal, 16)
                    .frame(minHeight: 52)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                if index < rows.count - 1 { V2Hairline(inset: 44) }
            }
        }
        .padding(.vertical, 4)
        .background(V2Color.card)
        .clipShape(RoundedRectangle(cornerRadius: V2Metric.cardRadius, style: .continuous))
    }
}

// MARK: - 编辑资料

struct V2EditProfileSheet: View {
    @EnvironmentObject var store: AppStore
    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var profile = V2ProfileStore.shared

    @State private var nickname = ""
    @State private var photoItem: PhotosPickerItem?

    var body: some View {
        NavigationStack {
            Form {
                Section("昵称") {
                    TextField("昵称", text: $nickname)
                }
                Section("头像") {
                    HStack(spacing: 14) {
                        if let image = profile.avatar {
                            Image(uiImage: image)
                                .resizable()
                                .scaledToFill()
                                .frame(width: 56, height: 56)
                                .clipShape(Circle())
                        } else {
                            V2Avatar(name: nickname.isEmpty ? store.data.nickname : nickname, size: 56)
                        }
                        PhotosPicker(selection: $photoItem, matching: .images) {
                            Text("从相册选择")
                        }
                        Spacer()
                        if profile.avatar != nil {
                            Button("恢复默认") { profile.reset() }
                                .foregroundStyle(V2Color.warn)
                        }
                    }
                }
                Section {
                    Text("头像与昵称只保存在本机，不上传。")
                        .font(V2Font.caption)
                        .foregroundStyle(V2Color.secondary)
                }
            }
            .navigationTitle("编辑资料")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        let trimmed = nickname.trimmingCharacters(in: .whitespacesAndNewlines)
                        if !trimmed.isEmpty { store.data.nickname = trimmed }
                        dismiss()
                    }
                }
            }
            .onAppear { nickname = store.data.nickname }
            .onChange(of: photoItem) { item in
                guard let item else { return }
                Task {
                    if let data = try? await item.loadTransferable(type: Data.self),
                       let image = UIImage(data: data) {
                        profile.save(image)
                    }
                    photoItem = nil
                }
            }
        }
        .presentationDetents([.medium])
    }
}

// MARK: - 账号详情

struct V2AccountDetailSheet: View {
    @EnvironmentObject var router: V2Router
    @Environment(\.dismiss) private var dismiss

    let destination: ServiceDestination
    let signedIn: Bool
    let onLogout: () -> Void

    @State private var confirmLogout = false

    init(destination: ServiceDestination, signedIn: Bool, onLogout: @escaping () -> Void) {
        self.destination = destination
        self.signedIn = signedIn
        self.onLogout = onLogout
    }

    var body: some View {
        NavigationStack {
            List {
                Section("状态") {
                    HStack(spacing: 10) {
                        Circle()
                            .fill(signedIn ? V2Color.ok : V2Color.tertiary.opacity(0.5))
                            .frame(width: 8, height: 8)
                        Text(signedIn ? "已登录" : "未登录")
                        Spacer()
                        Text(destination.title)
                            .foregroundStyle(V2Color.secondary)
                    }
                    Text(destination.subtitle)
                        .font(V2Font.caption)
                        .foregroundStyle(V2Color.secondary)
                }

                Section {
                    Button {
                        dismiss()
                        router.openService(destination)
                    } label: {
                        Label(signedIn ? "进入服务" : "去登录", systemImage: "arrow.up.right.square")
                    }
                    if signedIn {
                        Button {
                            dismiss()
                            router.openService(destination)
                        } label: {
                            Label("重新授权", systemImage: "arrow.clockwise")
                        }
                    }
                }

                if signedIn && destination != .parcelTrack {
                    Section {
                        Button(role: .destructive) {
                            confirmLogout = true
                        } label: {
                            Label("退出登录", systemImage: "rectangle.portrait.and.arrow.right")
                        }
                    } footer: {
                        Text("退出会清除本机保存的会话与 Cookie，需要重新登录才能同步。")
                    }
                }
            }
            .navigationTitle(destination.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
            .alert("退出登录？", isPresented: $confirmLogout) {
                Button("退出", role: .destructive) {
                    onLogout()
                    dismiss()
                }
                Button("取消", role: .cancel) {}
            } message: {
                Text("「\(destination.title)」的会话会被清除。")
            }
        }
        .presentationDetents([.medium])
    }
}

// MARK: - 立即同步

struct V2SyncSheet: View {
    @EnvironmentObject var store: AppStore
    @Environment(\.dismiss) private var dismiss

    @State private var running = false
    @State private var lines: [(String, Bool)] = []

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(Array(lines.enumerated()), id: \.offset) { _, line in
                        HStack(spacing: 8) {
                            Image(systemName: line.1 ? "checkmark.circle.fill" : "exclamationmark.circle.fill")
                                .foregroundStyle(line.1 ? V2Color.ok : V2Color.amber)
                            Text(line.0)
                                .font(V2Font.rowSub)
                        }
                    }
                    if lines.isEmpty && !running {
                        Text("还没有同步过。点下方按钮按已登录的账号各拉取一次。")
                            .font(V2Font.rowSub)
                            .foregroundStyle(V2Color.secondary)
                    }
                } header: {
                    Text("同步结果")
                } footer: {
                    Text("只对已登录的服务发起请求；未登录的服务会直接跳过，不会伪造数据。")
                }

                Section {
                    Button {
                        Task { await run() }
                    } label: {
                        HStack {
                            Spacer()
                            if running {
                                ProgressView().padding(.trailing, 6)
                                Text("正在同步…")
                            } else {
                                Text("开始同步")
                            }
                            Spacer()
                        }
                    }
                    .disabled(running)
                }
            }
            .navigationTitle("立即同步")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }

    @MainActor
    private func run() async {
        running = true
        lines = []

        store.rescheduleAll()
        lines.append(("本地提醒已重建", true))

        let jwService = JwService()
        if jwService.isSignedIn {
            let service = jwService
            await service.syncAll()
            let ok = service.error.isEmpty
            lines.append((ok ? "教务：同步完成" : "教务：\(service.error)", ok))
        } else {
            lines.append(("教务：未登录，已跳过", false))
        }

        let chaoxingService = ChaoxingService()
        if chaoxingService.isSignedIn {
            let service = chaoxingService
            await service.sync()
            let ok = service.error.isEmpty
            lines.append((ok ? "学习通：同步完成（\(service.lastSummary)）" : "学习通：\(service.error)", ok))
        } else {
            lines.append(("学习通：未登录，已跳过", false))
        }

        let wanxiaoService = WanxiaoService()
        if wanxiaoService.isLoggedIn {
            let service = wanxiaoService
            await service.refreshAll()
            let ok = service.errorMessage.isEmpty
            lines.append((ok ? "完美校园：同步完成" : "完美校园：\(service.errorMessage)", ok))
        } else {
            lines.append(("完美校园：未登录，已跳过", false))
        }

        if ParcelKeyStore.isConfigured {
            lines.append(("快递100：已配置，可在快递页刷新轨迹", true))
        } else {
            lines.append(("快递100：未配置，已跳过", false))
        }

        running = false
    }
}

// MARK: - 同步设置

struct V2SyncSettingsSheet: View {
    @EnvironmentObject var store: AppStore
    @Environment(\.dismiss) private var dismiss

    private let leadOptions = [0, 15, 30, 60, 120, 180]

    var body: some View {
        NavigationStack {
            Form {
                Section("提醒提前量") {
                    Picker("作业提醒", selection: Binding(
                        get: { store.data.assignmentLeadMinutes },
                        set: { store.data.assignmentLeadMinutes = $0; store.rescheduleAll() }
                    )) {
                        ForEach(leadOptions, id: \.self) { Text($0 == 0 ? "关闭" : "\($0) 分钟前").tag($0) }
                    }
                    Picker("考试提醒", selection: Binding(
                        get: { store.data.examLeadMinutes },
                        set: { store.data.examLeadMinutes = $0; store.rescheduleAll() }
                    )) {
                        ForEach(leadOptions, id: \.self) { Text($0 == 0 ? "关闭" : "\($0) 分钟前").tag($0) }
                    }
                }
                Section("说明") {
                    Text("同步只在你点「立即同步」或进入对应服务页时发生；iOS 不允许后台定时拉取，所以没有后台自动同步。")
                        .font(V2Font.caption)
                        .foregroundStyle(V2Color.secondary)
                }
            }
            .navigationTitle("同步设置")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
        }
        .presentationDetents([.medium])
    }
}

// MARK: - 个性化设置

struct V2PersonalizationSheet: View {
    @EnvironmentObject var store: AppStore
    @Environment(\.dismiss) private var dismiss

    @AppStorage("ptu.ui.revision") private var revision = V2UiRevision.v2.rawValue
    @State private var showClearConfirm = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Picker("界面版本", selection: $revision) {
                        ForEach(V2UiRevision.allCases) { item in
                            Text(item.title).tag(item.rawValue)
                        }
                    }
                    .pickerStyle(.inline)
                } header: {
                    Text("界面")
                } footer: {
                    Text("V2 是这次重做的界面；切回「经典（V1）」可以随时回到旧界面，数据完全共用。")
                }

                Section("数据管理") {
                    Button {
                        showClearConfirm = true
                    } label: {
                        Label("清空本地数据", systemImage: "trash")
                            .foregroundStyle(V2Color.warn)
                    }
                }

                Section("关于") {
                    LabeledContent("版本", value: Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "—")
                    LabeledContent("课程", value: "\(store.data.courses.count) 门")
                    LabeledContent("作业", value: "\(store.data.assignments.count) 项")
                    LabeledContent("考试", value: "\(store.data.exams.count) 场")
                }
            }
            .navigationTitle("个性化设置")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
            .alert("清空本地数据？", isPresented: $showClearConfirm) {
                Button("清空", role: .destructive) { store.clearAll() }
                Button("取消", role: .cancel) {}
            } message: {
                Text("课表、作业、考试与快递记录都会被删除，账号登录状态不受影响。")
            }
        }
        .presentationDetents([.medium, .large])
    }
}
