//
//  JwView.swift
//  PTUCampus
//
//  教务系统入口界面：登录态切换 + 「成绩 / 考试 / 课表」三个 Tab。
//
//  依赖注入：
//    JwView()                                   // 独立使用（不写本地课程表）
//    JwView(timetableSink: store.importTimetable)  // 集成到 AppStore（推荐）
//    JwView(service: myService)                 // 复用外部已建好的服务（多入口共享登录态）
//
//  UI 语言：只依赖 Support.swift 里已有的 FeatureSectionTitle / FeatureNoticeCard /
//  FeaturePrimaryButton / FeatureChip，以及 Theme.swift 的 AppTheme / 颜色。
//  不重复定义这些公共名字（会和 Featureish 里的定义冲突）。
//

import SwiftUI

struct JwView: View {

    @StateObject private var service: JwService
    @State private var tab: JwTab = .grades
    @State private var showWebLogin: Bool = false
    @State private var showLogoutConfirm: Bool = false

    init() {
        _service = StateObject(wrappedValue: JwService(timetableSink: nil))
    }

    init(timetableSink: JwService.TimetableSink?) {
        _service = StateObject(wrappedValue: JwService(timetableSink: timetableSink))
    }

    /// 复用外部服务实例（登录态在多个入口之间共享）。
    init(service: JwService) {
        _service = StateObject(wrappedValue: service)
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                if !service.error.isEmpty {
                    FeatureNoticeCard(
                        icon: "exclamationmark.triangle.fill",
                        title: "出错了",
                        message: service.error,
                        tint: .ptuRed
                    )
                }
                if !service.notice.isEmpty {
                    noticeBanner
                }

                if service.isSignedIn {
                    signedInHeader
                    semesterPicker
                    tabBar
                    tabContent
                    footerActions
                } else {
                    loginCard
                }
            }
            .padding(16)
        }
        .background(AppTheme.pageBackground.ignoresSafeArea())
        .navigationTitle("教务系统")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                if service.isSignedIn {
                    Button {
                        Task { await service.syncAll() }
                    } label: {
                        Image(systemName: "arrow.triangle.2.circlepath")
                    }
                    .disabled(service.isLoading)
                }
            }
        }
        .sheet(isPresented: $showWebLogin) {
            JwWebLoginView(service: service)
        }
        .task {
            if service.isSignedIn && service.grades.isEmpty && service.exams.isEmpty {
                await service.syncAll()
            }
        }
    }

    // MARK: - 提示条

    private var noticeBanner: some View {
        HStack(spacing: 8) {
            Image(systemName: "checkmark.circle.fill")
                .foregroundColor(.ptuGreen)
            Text(service.notice)
                .font(.footnote)
                .foregroundColor(.primary)
            Spacer(minLength: 0)
            Button {
                service.notice = ""
            } label: {
                Image(systemName: "xmark.circle.fill")
                    .foregroundColor(.secondary)
            }
            .buttonStyle(.plain)
        }
        .padding(12)
        .background(Color.ptuGreen.opacity(0.12))
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    // MARK: - 登录卡片

    private var loginCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("用智慧莆院账号登录教务")
                .font(.headline)

            Text("莆田学院「教学管理信息服务平台」（正方）在校内网，校外要经 WebVPN。"
                 + "统一认证带滑块验证码，网页登录最稳：在网页里完成登录后，本 App 会接着"
                 + "用同一个会话查成绩、考试和课表。")
                .font(.footnote)
                .foregroundColor(.secondary)
                .fixedSize(horizontal: false, vertical: true)

            VStack(alignment: .leading, spacing: 4) {
                Text("学号（智慧莆院账号）")
                    .font(.caption)
                    .foregroundColor(.secondary)
                TextField("学号", text: $service.account)
                    .textFieldStyle(.roundedBorder)
                    .keyboardType(.asciiCapable)
                    .autocapitalization(.none)
                    .disableAutocorrection(true)
            }

            VStack(alignment: .leading, spacing: 4) {
                Text("智慧莆院密码")
                    .font(.caption)
                    .foregroundColor(.secondary)
                SecureField("密码", text: $service.password)
                    .textFieldStyle(.roundedBorder)
                Toggle("记住密码（存本机钥匙串）", isOn: Binding(
                    get: { service.rememberPassword },
                    set: { service.setRememberPassword($0) }
                ))
                .font(.caption)
            }

            if service.canLoginWithPassword {
                FeaturePrimaryButton(
                    title: service.isLoading ? "登录中…" : "登录并同步课表与考试",
                    icon: "person.badge.key.fill",
                    color: .ptuBlue,
                    enabled: !service.isLoading
                ) {
                    Task { await service.loginWithPassword() }
                }
            } else {
                FeatureNoticeCard(
                    icon: "info.circle.fill",
                    title: "账号密码登录暂不可用",
                    message: "当前版本缺少 SM2 加密实现，请用网页登录。登录一次后，成绩 / 考试 / 课表的查询与同步都照常。",
                    tint: .ptuOrange
                )
            }

            FeaturePrimaryButton(
                title: service.isLoading ? "处理中…" : "打开教务网页登录",
                icon: "safari.fill",
                color: .ptuBlue,
                enabled: !service.isLoading
            ) {
                showWebLogin = true
            }

            if service.isLoading && !service.stage.isEmpty {
                HStack(spacing: 8) {
                    ProgressView()
                    Text(service.stage)
                        .font(.caption)
                        .foregroundColor(.secondary)
                }
            }

            Text("账号与密码只用于向学校统一认证提交；密码用系统钥匙串（Keychain）保存，"
                 + "不会写入 UserDefaults，也不会发到任何第三方。")
                .font(.caption2)
                .foregroundColor(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.card)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
    }

    // MARK: - 已登录头部

    private var signedInHeader: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                Text("已登录")
                    .font(.caption.bold())
                    .foregroundColor(.ptuGreen)
                Spacer(minLength: 0)
                if service.isLoading {
                    ProgressView()
                        .scaleEffect(0.8)
                }
            }
            Text(service.account.isEmpty ? "教务账号" : service.account)
                .font(.headline)
            if !service.student.name.isEmpty {
                ServiceInfoRow(label: "姓名", value: service.student.name)
            }
            if !service.student.classInfo.isEmpty {
                ServiceInfoRow(label: "班级", value: service.student.classInfo)
            }
            ServiceInfoRow(label: "学期", value: service.semester.label)
            ServiceInfoRow(label: "上次同步", value: JwFormat.relativeTime(service.lastSyncAt))
            ServiceInfoRow(
                label: "已同步",
                value: "\(service.timetable.courses.count) 个课表条目 · \(service.exams.count) 场考试 · \(service.practiceCount) 门实践课"
            )
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.card)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
    }

    // MARK: - 学期选择

    private var semesterPicker: some View {
        VStack(alignment: .leading, spacing: 6) {
            FeatureSectionTitle(text: "学年学期")
            // iOS 16 上 NavigationView 里用下拉菜单最稳；
            // .segmented 在这个宽度放不下 4 个长标签，.wheel 会撑高卡片。
            semesterMenu
        }
        .padding(.horizontal, 4)
    }

    private var semesterMenu: some View {
        Menu {
            ForEach(service.semesters) { item in
                Button {
                    service.selectSemester(item)
                } label: {
                    if service.semester.id == item.id {
                        Label(item.label, systemImage: "checkmark")
                    } else {
                        Text(item.label)
                    }
                }
            }
        } label: {
            HStack(spacing: 6) {
                Text(service.semester.label)
                    .font(.subheadline)
                    .foregroundColor(.primary)
                    .lineLimit(1)
                Image(systemName: "chevron.down")
                    .font(.caption2)
                    .foregroundColor(.secondary)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 9)
            .background(AppTheme.card)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
    }

    // MARK: - Tab

    private var tabBar: some View {
        HStack(spacing: 8) {
            ForEach(JwTab.allCases) { item in
                FeatureChip(
                    title: item.title,
                    subtitle: item.subtitle(for: service),
                    selected: tab == item,
                    color: .ptuBlue
                ) {
                    tab = item
                }
            }
        }
    }

    @ViewBuilder
    private var tabContent: some View {
        switch tab {
        case .grades:
            JwGradesSection(service: service)
        case .exams:
            JwExamsSection(service: service)
        case .timetable:
            JwTimetableSection(service: service)
        }
    }

    // MARK: - 底部

    private var footerActions: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 10) {
                Button {
                    Task { await service.syncAll() }
                } label: {
                    Text("重新同步")
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 10)
                        .background(AppTheme.subtle)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(.plain)
                .disabled(service.isLoading)

                Button {
                    showLogoutConfirm = true
                } label: {
                    Text("退出登录")
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(.ptuRed)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 10)
                        .background(Color.ptuRed.opacity(0.10))
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(.plain)
            }

            Text("说明：课表按周次/星期/节次写入本地课程表（支持单双周与连续周段），考试写入考试安排；"
                 + "实践课/网络课没有固定节次，只在课表页列出。")
                .font(.caption2)
                .foregroundColor(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(.top, 4)
        .confirmationDialog("退出教务登录？", isPresented: $showLogoutConfirm, titleVisibility: .visible) {
            Button("退出并保留已同步数据", role: .destructive) {
                service.logout()
            }
            Button("退出并清空已同步数据", role: .destructive) {
                service.logout()
                service.clearCachedData()
            }
            Button("取消", role: .cancel) {}
        } message: {
            Text("退出后需要重新登录才能查询成绩与考试。")
        }
    }
}

// MARK: - Tab 枚举

enum JwTab: String, CaseIterable, Identifiable {
    case grades
    case exams
    case timetable

    var id: String {
        return rawValue
    }

    var title: String {
        switch self {
        case .grades: return "成绩"
        case .exams: return "考试"
        case .timetable: return "课表"
        }
    }

    func subtitle(for service: JwService) -> String {
        switch self {
        case .grades:
            if service.grades.isEmpty { return "未查询" }
            return "\(service.grades.count) 门"
        case .exams:
            let upcoming = service.upcomingExams.count
            if service.exams.isEmpty { return "未查询" }
            return "待考 \(upcoming)"
        case .timetable:
            if service.timetable.courses.isEmpty { return "未抓取" }
            return "\(service.timetable.courses.count) 条"
        }
    }
}

// MARK: - 格式化

enum JwFormat {

    static func relativeTime(_ date: Date?) -> String {
        guard let date = date else { return "—" }
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "zh_CN")
        formatter.dateFormat = "MM-dd HH:mm"
        return formatter.string(from: date)
    }

    static func weekday(_ value: Int) -> String {
        let names = ["", "周一", "周二", "周三", "周四", "周五", "周六", "周日"]
        if value >= 1 && value <= 7 {
            return names[value]
        }
        return "周?"
    }
}
