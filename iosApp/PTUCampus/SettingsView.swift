import SwiftUI
import UIKit

struct SettingsView: View {
    @EnvironmentObject var store: AppStore
    @State private var showImportConfirm = false
    @State private var showClearConfirm = false

    private let leadOptions: [Int] = [0, 15, 30, 60, 120, 180]

    var body: some View {
        Form {
            Section {
                HStack(spacing: 12) {
                    ZStack {
                        Circle().fill(Color.ptuBlue.opacity(0.16)).frame(width: 52, height: 52)
                        Text(avatarLetter)
                            .font(.title2.bold())
                            .foregroundColor(.ptuBlue)
                    }
                    VStack(alignment: .leading, spacing: 3) {
                        TextField("昵称", text: text(\.nickname))
                            .font(.headline)
                        Text("数据仅保存在这台 iPhone")
                            .font(.caption)
                            .foregroundColor(.secondary)
                    }
                }
                .padding(.vertical, 4)
            }

            Section("学期设置") {
                TextField("学期名称", text: text(\.semesterName))
                DatePicker("第 1 周开始日", selection: startDate, displayedComponents: .date)
                Stepper(value: int(\.totalWeeks), in: 1...30) {
                    HStack {
                        Text("总周数")
                        Spacer()
                        Text("\(store.data.totalWeeks) 周")
                            .foregroundColor(.secondary)
                    }
                }
                HStack {
                    Text("当前周")
                    Spacer()
                    Text("第 \(store.currentWeek) 周")
                        .foregroundColor(.ptuBlue)
                        .fontWeight(.semibold)
                }
                Text("校历第 1 周应为周一。当前推算学期结束日：\(semesterEndText)。")
                    .font(.caption)
                    .foregroundColor(.secondary)
            }

            Section("本地提醒") {
                Picker("作业提前提醒", selection: int(\.assignmentLeadMinutes)) {
                    ForEach(leadOptions, id: \.self) { minutes in
                        Text(leadLabel(minutes)).tag(minutes)
                    }
                }
                Picker("考试提前提醒", selection: int(\.examLeadMinutes)) {
                    ForEach(leadOptions, id: \.self) { minutes in
                        Text(leadLabel(minutes)).tag(minutes)
                    }
                }
                Button("按当前设置重新安排提醒") {
                    store.rescheduleAll()
                    store.notice = "已重新安排任务；未获通知权限或时间已过的提醒不会生效"
                }
                Text("提醒由 iOS 本地通知实现，关闭 App 后仍会按系统时间触发。修改提前量后请重新安排提醒；也可在系统设置中管理通知权限。")
                    .font(.caption)
                    .foregroundColor(.secondary)
            }

            Section("数据管理") {
                Text("本地快递（取件码、驿站）仍在「快递」页面；在线查询轨迹与其它校园服务在「服务」标签页。")
                    .font(.caption)
                    .foregroundColor(.secondary)
                Button {
                    copyBackup()
                } label: {
                    Label("复制备份 JSON 到剪贴板", systemImage: "doc.on.doc")
                }
                Button {
                    if let pasted = UIPasteboard.general.string, !pasted.isEmpty {
                        showImportConfirm = true
                    } else {
                        store.notice = "剪贴板中没有文本"
                    }
                } label: {
                    Label("从剪贴板导入备份", systemImage: "square.and.arrow.down")
                }
                Button(role: .destructive) {
                    showClearConfirm = true
                } label: {
                    Label("清除全部本地数据", systemImage: "trash")
                }
                Text("备份包含课程、作业、考试、快递与学期设置；可从 Android 版整库 JSON 备份中读取上述基础数据。账号、密码、Cookie 与 Android 专有设置不会导入。")
                    .font(.caption)
                    .foregroundColor(.secondary)
            }

            Section("关于 PTU Campus · iOS") {
                HStack {
                    Text("版本")
                    Spacer()
                    Text("1.6.2 · iOS MVP")
                        .foregroundColor(.secondary)
                }
                Text("原生 SwiftUI 客户端，课程周次规则、课表 JSON/CSV 解析、倒计时文案和 Code128 编码由 Kotlin Multiplatform 共享层提供。")
                    .font(.footnote)
                    .foregroundColor(.secondary)
                Text("首版范围：本地课表、作业与考试待办、手动快递取件码、本地备份与提醒。暂不支持学习通/教务在线登录同步、自动查寝、NFC、校园网自动认证、桌面小组件、应用内更新等 Android 专有能力。")
                    .font(.footnote)
                    .foregroundColor(.secondary)
            }
        }
        .scrollContentBackground(.hidden)
        .background(AppTheme.pageBackground.ignoresSafeArea())
        .navigationTitle("我的")
        .navigationBarTitleDisplayMode(.inline)
        .confirmationDialog("从剪贴板导入备份？", isPresented: $showImportConfirm, titleVisibility: .visible) {
            Button("导入并覆盖当前数据", role: .destructive) {
                let message = store.importBackup(UIPasteboard.general.string ?? "")
                store.notice = message
            }
            Button("取消", role: .cancel) {}
        } message: {
            Text("这会用剪贴板里的备份替换当前 iOS 本地数据。")
        }
        .alert("清除全部本地数据？", isPresented: $showClearConfirm) {
            Button("清除", role: .destructive) { store.clearAll() }
            Button("取消", role: .cancel) {}
        } message: {
            Text("课程、作业、考试、快递、学期设置及已安排的提醒都会被移除，且不可撤销。")
        }
    }

    private var avatarLetter: String {
        let trimmed = store.data.nickname.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? "P" : String(trimmed.prefix(1))
    }

    private func leadLabel(_ minutes: Int) -> String {
        switch minutes {
        case 0: return "关闭"
        case 60: return "提前 1 小时"
        case 120: return "提前 2 小时"
        case 180: return "提前 3 小时"
        default: return "提前 \(minutes) 分钟"
        }
    }

    private var semesterEndText: String {
        guard let start = Fmt.dateFromDay(store.data.semesterStart) else { return "—" }
        let days = max(store.data.totalWeeks, 1) * 7 - 1
        let end = Calendar.current.date(byAdding: .day, value: days, to: start) ?? start
        return Fmt.dayString(end)
    }

    private func text(_ keyPath: WritableKeyPath<AppData, String>) -> Binding<String> {
        Binding(
            get: { store.data[keyPath: keyPath] },
            set: { store.data[keyPath: keyPath] = $0 }
        )
    }

    private func int(_ keyPath: WritableKeyPath<AppData, Int>) -> Binding<Int> {
        Binding(
            get: { store.data[keyPath: keyPath] },
            set: { store.data[keyPath: keyPath] = $0 }
        )
    }

    private var startDate: Binding<Date> {
        Binding(
            get: { Fmt.dateFromDay(store.data.semesterStart) ?? Date() },
            set: { store.data.semesterStart = Fmt.dayString($0) }
        )
    }

    private func copyBackup() {
        let text = store.exportBackup()
        if text.isEmpty {
            store.notice = "备份生成失败，请重试"
            return
        }
        UIPasteboard.general.string = text
        store.notice = "已复制备份到剪贴板（\(text.count) 个字符）"
    }
}
