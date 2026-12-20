import SwiftUI

/// Navigation entry for the services this app talks to. Keeping the list in one
/// place means the hub, the home quick entries and the tests all agree on the
/// identifiers.
enum ServiceDestination: String, CaseIterable, Identifiable {
    case jw
    case cpdaily
    case chaoxing
    case library
    case wanxiao
    case campusNet
    case parcelTrack
    case classroom

    var id: String { rawValue }

    var title: String {
        switch self {
        case .jw: return "教务系统"
        case .cpdaily: return "今日校园"
        case .chaoxing: return "学习通"
        case .library: return "图书馆"
        case .wanxiao: return "完美校园"
        case .campusNet: return "校园网"
        case .parcelTrack: return "快递跟踪"
        case .classroom: return "空教室"
        }
    }

    var subtitle: String {
        switch self {
        case .jw: return "成绩 · 考试 · 课表导入"
        case .cpdaily: return "待办 · 签到"
        case .chaoxing: return "作业 · 考试"
        case .library: return "借阅 · 检索"
        case .wanxiao: return "余额 · 网费 · 能量"
        case .campusNet: return "Portal 认证"
        case .parcelTrack: return "单号查轨迹"
        case .classroom: return "按节次找教室"
        }
    }

    var icon: String {
        switch self {
        case .jw: return "graduationcap.fill"
        case .cpdaily: return "checkmark.shield.fill"
        case .chaoxing: return "book.closed.fill"
        case .library: return "books.vertical.fill"
        case .wanxiao: return "creditcard.fill"
        case .campusNet: return "wifi"
        case .parcelTrack: return "shippingbox.and.arrow.backward.fill"
        case .classroom: return "door.left.hand.open"
        }
    }

    var color: Color {
        switch self {
        case .jw: return .ptuBlue
        case .cpdaily: return .ptuGreen
        case .chaoxing: return .ptuSky
        case .library: return .ptuPurple
        case .wanxiao: return .ptuOrange
        case .campusNet: return .ptuSky
        case .parcelTrack: return .ptuRed
        case .classroom: return .ptuPurple
        }
    }

    /// Whether the ported screen for this service is part of this build. The
    /// service modules are added incrementally, so the hub keeps listing them
    /// but only pushes a destination once the module exists: referencing a
    /// missing view in a switch would fail the whole target compile.
    var isAvailable: Bool {
        switch self {
        // Each type reference below only compiles while that module is part of
        // the app target; keeping them here makes a missing module a build error
        // instead of a silently empty tab.
        case .jw: return JwService.self != nil
        case .cpdaily: return CpdailyService.self != nil
        case .chaoxing: return ChaoxingService.self != nil
        case .library: return LibraryService.self != nil
        case .wanxiao: return WanxiaoService.self != nil
        case .campusNet: return CampusNetService.self != nil
        case .parcelTrack: return ParcelTrackService.self != nil
        case .classroom: return ClassroomEngine.self != nil
        }
    }

    /// Every service screen is pushed into an existing NavigationStack, so the
    /// hub only has to build the destination itself.
    /// - Parameter timetableSink: lets 教务 write the fetched timetable into the
    ///   local data store; `nil` keeps the sync in-memory only.
    /// - Parameter studySink: lets 学习通 merge fetched assignments/exams into
    ///   the 学习 tab; `nil` keeps the sync in-memory only.
    @ViewBuilder
    func destinationView(
        timetableSink: ((String) -> (added: Int, errors: [String]))? = nil,
        studySink: ChaoxingService.StudySink? = nil,
        clearStudySink: ChaoxingService.ClearSink? = nil
    ) -> some View {
        switch self {
        case .jw:
            JwView(timetableSink: timetableSink)
        case .cpdaily: CpdailyView()
        case .chaoxing: ChaoxingView(studySink: studySink, clearSink: clearStudySink)
        case .library: LibraryView()
        case .wanxiao: WanxiaoView()
        case .campusNet: CampusNetView()
        case .parcelTrack: ParcelTrackView()
        case .classroom: ClassroomView()
        }
    }

}

/// Grid of service cards used from the "我的" tab.
struct ServicesHubView: View {
    @EnvironmentObject var store: AppStore

    private let columns = [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)]

    /// Bridge from the 教务 module to the shared local store, so a successful
    /// 教务 sync can fill the timetable this app already renders.
    private var timetableSink: (String) -> (added: Int, errors: [String]) {
        { text in
            let result = store.importTimetable(text)
            return (added: result.added, errors: result.errors)
        }
    }

    /// Bridge from the 学习通 module to the shared store, so a successful sync
    /// shows up on the 学习 tab with reminders.
    private var studySink: ChaoxingService.StudySink {
        { outcome in store.mergeChaoxing(outcome) }
    }

    private var clearStudySink: ChaoxingService.ClearSink {
        { store.clearChaoxingData() }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                if let notice = store.notice {
                    NoticeBanner(text: notice) { store.notice = nil }
                }
                Text("需要用学校账号登录的服务都在这里；账号和 Cookie 只保存在本机钥匙串中，不上传到任何第三方服务器。")
                    .font(.footnote)
                    .foregroundColor(.secondary)

                LazyVGrid(columns: columns, spacing: 12) {
                    ForEach(ServiceDestination.allCases) { item in
                        if item.isAvailable {
                            NavigationLink {
                                item.destinationView(
                                    timetableSink: timetableSink,
                                    studySink: studySink,
                                    clearStudySink: clearStudySink
                                )
                                    .navigationTitle(item.title)
                                    .navigationBarTitleDisplayMode(.inline)
                            } label: {
                                ServiceCard(item: item, available: true)
                            }
                            .buttonStyle(.plain)
                        } else {
                            ServiceCard(item: item, available: false)
                        }
                    }
                }
            }
            .padding(16)
        }
        .background(AppTheme.pageBackground.ignoresSafeArea())
        .navigationTitle("校园服务")
        .navigationBarTitleDisplayMode(.inline)
    }
}

private struct ServiceCard: View {
    let item: ServiceDestination
    var available: Bool = false

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            ZStack {
                RoundedRectangle(cornerRadius: 10, style: .continuous)
                    .fill(item.color.opacity(available ? 0.14 : 0.07))
                    .frame(width: 36, height: 36)
                Image(systemName: item.icon)
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundColor(available ? item.color : item.color.opacity(0.5))
            }
            Text(item.title)
                .font(.subheadline.weight(.semibold))
                .foregroundColor(available ? .primary : .secondary)
            Text(available ? item.subtitle : "即将上线")
                .font(.caption)
                .foregroundColor(.secondary)
                .lineLimit(2)
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, minHeight: 118, alignment: .topLeading)
        .padding(14)
        .background(AppTheme.card)
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .opacity(available ? 1 : 0.72)
    }
}

/// Placeholder shown if an unavailable service is reached through a deep link.
struct ServiceUnavailableView: View {
    let title: String

    var body: some View {
        EmptyStateView(icon: "lock.fill", title: "\(title) 尚未上线",
                       message: "这个服务还在移植中，下个版本会开放。")
            .padding(16)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            .background(AppTheme.pageBackground.ignoresSafeArea())
    }
}

/// Small shared row for "label on the left, value on the right" inside service
/// screens; keeps every ported module visually consistent.
struct ServiceInfoRow: View {
    let label: String
    let value: String

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 10) {
            Text(label)
                .font(.caption)
                .foregroundColor(.secondary)
            Spacer(minLength: 8)
            Text(value.isEmpty ? "—" : value)
                .font(.subheadline)
                .foregroundColor(.primary)
                .multilineTextAlignment(.trailing)
        }
    }
}

/// Standard spinner + message block for async loading states.
struct ServiceLoadingView: View {
    var message: String = "正在加载…"

    var body: some View {
        HStack(spacing: 10) {
            ProgressView()
            Text(message)
                .font(.footnote)
                .foregroundColor(.secondary)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 18)
        .background(AppTheme.card)
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}
