//
//  ChaoxingView.swift
//  PTUCampus
//
//  学习通入口：登录 → 同步作业/考试 → 落入「学习」页。
//
//  依赖注入：
//    ChaoxingView()                                  // 独立使用（不写本地数据）
//    ChaoxingView(studySink: store.mergeChaoxing)    // 集成到 AppStore（推荐）
//
//  UI 语言与 JwView 一致：FeatureSectionTitle / FeatureNoticeCard /
//  FeaturePrimaryButton / Pill + AppTheme，不重复定义公共组件。
//

import SwiftUI

struct ChaoxingView: View {

    @StateObject private var service: ChaoxingService
    @State private var showWebLogin: Bool = false
    @State private var showLogoutConfirm: Bool = false

    init() {
        _service = StateObject(wrappedValue: ChaoxingService(studySink: nil))
    }

    init(studySink: ChaoxingService.StudySink?, clearSink: ChaoxingService.ClearSink? = nil) {
        _service = StateObject(
            wrappedValue: ChaoxingService(studySink: studySink, clearSink: clearSink)
        )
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
                    actionRow
                    if !service.lastErrors.isEmpty {
                        partialErrors
                    }
                    courseSection
                    pendingSection
                    submittedSection
                    footerActions
                } else {
                    loginCard
                    webLoginEntry
                    helpCard
                }
            }
            .padding(16)
        }
        .background(AppTheme.pageBackground.ignoresSafeArea())
        .navigationTitle("学习通")
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $showWebLogin) {
            ChaoxingWebLoginView(service: service)
        }
        .onAppear {
            Task {
                if service.isSignedIn { await service.loadCourses() }
            }
        }
    }

    // MARK: - 提示条

    private var noticeBanner: some View {
        HStack(alignment: .top, spacing: 8) {
            Image(systemName: "checkmark.circle.fill")
                .foregroundColor(.ptuGreen)
            Text(service.notice)
                .font(.footnote)
                .foregroundColor(.secondary)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
        }
        .padding(12)
        .background(Color.ptuGreen.opacity(0.10))
        .cornerRadius(12)
    }

    // MARK: - 未登录

    private var loginCard: some View {
        VStack(alignment: .leading, spacing: 14) {
            FeatureSectionTitle(text: "登录学习通", accessory: "自动同步课程作业与考试安排")

            TextField("学校 ID（fid）", text: $service.fid)
                .textFieldStyle(.roundedBorder)
                .keyboardType(.numberPad)
                .textInputAutocapitalization(.never)
                .disableAutocorrection(true)

            TextField("手机号 / 学号", text: $service.account)
                .textFieldStyle(.roundedBorder)
                .keyboardType(.asciiCapable)
                .textInputAutocapitalization(.never)
                .disableAutocorrection(true)

            SecureField("密码", text: $service.password)
                .textFieldStyle(.roundedBorder)

            if service.isLoading {
                HStack(spacing: 10) {
                    ProgressView()
                    Text(service.stage.isEmpty ? "正在登录…" : service.stage)
                        .font(.footnote)
                        .foregroundColor(.secondary)
                    Spacer(minLength: 0)
                }
            }

            FeaturePrimaryButton(
                title: service.isLoading ? "请稍候…" : "登录并同步",
                icon: "arrow.right.circle.fill",
                color: .ptuBlue,
                enabled: !service.isLoading && !service.fid.isEmpty
                    && !service.account.isEmpty && !service.password.isEmpty
            ) {
                Task { await service.login() }
            }

            Text("密码只保存在本机钥匙串；会话过期时若存过密码会自动重登一次。")
                .font(.caption2)
                .foregroundColor(.secondary)
        }
        .padding(14)
        .background(AppTheme.card)
        .cornerRadius(14)
    }

    private var webLoginEntry: some View {
        Button {
            showWebLogin = true
        } label: {
            HStack {
                Image(systemName: "safari.fill")
                Text("网页登录（需要验证码 / 滑块时用这个）")
                    .font(.subheadline.weight(.medium))
                Spacer()
                Image(systemName: "chevron.right")
                    .font(.caption)
                    .foregroundColor(.secondary)
            }
            .padding(14)
            .background(AppTheme.card)
            .cornerRadius(14)
        }
        .buttonStyle(.plain)
    }

    private var helpCard: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("学校 ID 怎么找？")
                .font(.footnote.weight(.semibold))
            Text("在浏览器里打开学习通登录页，地址栏里 fid= 后面那串数字就是；登录失败时优先用上面的网页登录。")
                .font(.caption)
                .foregroundColor(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.card)
        .cornerRadius(14)
    }

    // MARK: - 已登录

    private var signedInHeader: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 10) {
                Image(systemName: "person.crop.circle.badge.checkmark")
                    .font(.title2)
                    .foregroundColor(.ptuGreen)
                VStack(alignment: .leading, spacing: 2) {
                    Text("已登录学习通")
                        .font(.subheadline.weight(.semibold))
                    Text(service.lastSyncText)
                        .font(.caption2)
                        .foregroundColor(.secondary)
                }
                Spacer()
            }
            HStack(spacing: 8) {
                Pill(text: "\(service.courses.count) 门课程", color: .ptuBlue)
                Pill(text: "待做 \(service.pendingAssignments.count)", color: .ptuOrange)
                Pill(text: "已交 \(service.submittedCount)", color: .ptuGreen)
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.card)
        .cornerRadius(14)
    }

    private var actionRow: some View {
        HStack(spacing: 10) {
            FeaturePrimaryButton(
                title: service.isLoading ? "同步中…" : "同步作业 / 考试",
                icon: "arrow.triangle.2.circlepath",
                color: .ptuBlue,
                enabled: !service.isLoading
            ) {
                Task { await service.sync() }
            }
            Button {
                showLogoutConfirm = true
            } label: {
                Text("退出")
                    .font(.subheadline.weight(.medium))
                    .padding(.horizontal, 18)
                    .padding(.vertical, 12)
                    .background(AppTheme.card)
                    .foregroundColor(.ptuRed)
                    .cornerRadius(12)
            }
            .buttonStyle(.plain)
            .disabled(service.isLoading)
        }
        .alert("退出学习通？", isPresented: $showLogoutConfirm) {
            Button("取消", role: .cancel) {}
            Button("退出", role: .destructive) {
                service.logout()
            }
        } message: {
            Text("退出后本机保存的密码会被清除，已同步的作业/考试也会从「学习」页移除，手动记录不受影响。")
        }
    }

    private var partialErrors: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("部分课程读取失败（其余已同步）")
                .font(.caption2.weight(.semibold))
                .foregroundColor(.ptuOrange)
            ForEach(Array(service.lastErrors.prefix(6).enumerated()), id: \.offset) { _, line in
                Text("· \(line)")
                    .font(.caption2)
                    .foregroundColor(.secondary)
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.ptuOrange.opacity(0.10))
        .cornerRadius(12)
    }

    private var courseSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            FeatureSectionTitle(text: "课程", accessory: "按课程看待做项")
            if service.courses.isEmpty {
                emptyRow("还没有课程数据，点上面的「同步作业 / 考试」")
            } else {
                ForEach(service.courses) { course in
                    courseRow(course)
                }
            }
        }
    }

    private func courseRow(_ course: CxCourseItem) -> some View {
        let pending = service.pendingAssignments.filter { $0.subject == course.name }.count
        return HStack(alignment: .top, spacing: 10) {
            Image(systemName: "book.closed.fill")
                .foregroundColor(.ptuBlue)
                .frame(width: 22)
            VStack(alignment: .leading, spacing: 3) {
                Text(course.name)
                    .font(.subheadline.weight(.medium))
                    .lineLimit(2)
                if !course.teacher.isEmpty {
                    Text(course.teacher)
                        .font(.caption2)
                        .foregroundColor(.secondary)
                }
            }
            Spacer(minLength: 6)
            if pending > 0 {
                Pill(text: "待做 \(pending)", color: .ptuOrange)
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.card)
        .cornerRadius(12)
    }

    private var pendingSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            FeatureSectionTitle(text: "待做", accessory: "按截止时间排序，同步时写入「学习」页")
            if service.pendingAssignments.isEmpty {
                emptyRow(service.assignments.isEmpty ? "还没有同步到作业" : "没有待做作业，全部已交 🎉")
            } else {
                ForEach(service.pendingAssignments) { item in
                    pendingRow(item)
                }
            }
        }
    }

    private func pendingRow(_ item: CxAssignmentItem) -> some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: "clock.badge.exclamationmark.fill")
                .foregroundColor(.ptuOrange)
                .frame(width: 22)
            VStack(alignment: .leading, spacing: 3) {
                Text(item.subject)
                    .font(.caption2)
                    .foregroundColor(.secondary)
                Text(item.title)
                    .font(.subheadline)
                    .lineLimit(2)
                if let date = item.dueDate {
                    Text("截止 " + Fmt.dateTime.string(from: date))
                        .font(.caption2)
                        .foregroundColor(.secondary)
                } else {
                    Text("截止时间待确认（同步时会去详情页补）")
                        .font(.caption2)
                        .foregroundColor(.ptuOrange)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.card)
        .cornerRadius(12)
    }

    private var submittedSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            FeatureSectionTitle(text: "已交 / 已完成", accessory: "只作为记录，不再提醒")
            let done = service.assignments.filter { $0.submitted }
            if done.isEmpty {
                emptyRow("还没有已交记录")
            } else {
                ForEach(done.prefix(30)) { item in
                    HStack(spacing: 10) {
                        Image(systemName: "checkmark.seal.fill")
                            .foregroundColor(.ptuGreen)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(item.title)
                                .font(.subheadline)
                                .lineLimit(2)
                            Text(item.subject)
                                .font(.caption2)
                                .foregroundColor(.secondary)
                        }
                        Spacer(minLength: 0)
                    }
                    .padding(12)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(AppTheme.card)
                    .cornerRadius(12)
                }
            }
        }
    }

    private var footerActions: some View {
        VStack(alignment: .leading, spacing: 6) {
            if !service.lastSummary.isEmpty {
                Text("已写入学习页：\(service.lastSummary)")
                    .font(.caption2)
                    .foregroundColor(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Text("数据只来自你自己的学习通账号；停用同步不影响手动记录。")
                .font(.caption2)
                .foregroundColor(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(.top, 4)
    }

    // MARK: - 小工具

    private func emptyRow(_ text: String) -> some View {
        Text(text)
            .font(.footnote)
            .foregroundColor(.secondary)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(12)
            .background(AppTheme.card)
            .cornerRadius(12)
    }
}
