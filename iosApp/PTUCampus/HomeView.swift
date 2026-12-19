import SwiftUI

struct HomeView: View {
    @EnvironmentObject var store: AppStore
    var onOpenTab: (Int) -> Void

    private var greeting: String {
        let hour = Calendar.current.component(.hour, from: Date())
        switch hour {
        case 5..<11: return "早上好"
        case 11..<14: return "中午好"
        case 14..<18: return "下午好"
        default: return "晚上好"
        }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                header

                if let notice = store.notice {
                    NoticeBanner(text: notice) { store.notice = nil }
                }

                HStack(spacing: 10) {
                    StatCard(value: "\(store.todayCourses.count)", label: "今日课程", icon: "book.closed.fill", color: .ptuBlue)
                    StatCard(value: "\(store.pendingAssignmentsCount)", label: "待交作业", icon: "doc.text.fill", color: .ptuOrange)
                    StatCard(value: "\(store.pickupParcelsCount)", label: "待取快递", icon: "shippingbox.fill", color: .ptuGreen)
                }

                todaySection
                todoSection
                parcelSection
                quickSection
            }
            .padding(.horizontal, 16)
            .padding(.top, 8)
            .padding(.bottom, 28)
        }
        .background(AppTheme.pageBackground.ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
    }

    private var header: some View {
        HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 4) {
                Text("\(greeting)，\(store.data.nickname)")
                    .font(.title2.bold())
                Text("\(Fmt.dayTitle.string(from: Date())) · 第 \(store.currentWeek) 周")
                    .font(.subheadline)
                    .foregroundColor(.secondary)
            }
            Spacer()
            ZStack {
                Circle().fill(Color.ptuBlue.opacity(0.14)).frame(width: 48, height: 48)
                Text(String(store.data.nickname.prefix(1)).isEmpty ? "P" : String(store.data.nickname.prefix(1)))
                    .font(.title3.bold())
                    .foregroundColor(.ptuBlue)
            }
        }
        .padding(.top, 6)
    }

    private var todaySection: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionHeader(title: "今日课表", action: "全部课表") { onOpenTab(1) }
            let today = store.todayCourses
            if today.isEmpty {
                EmptyStateView(icon: "cup.and.saucer.fill", title: "今天没有课程",
                               message: "可在「课表」中手动添加或导入 JSON / CSV 课表。")
            } else {
                VStack(spacing: 10) {
                    ForEach(today) { course in
                        HomeCourseRow(course: course, periodText: periodText(course))
                    }
                }
            }
        }
    }

    private func periodText(_ c: Course) -> String {
        let start = c.startPeriod >= 1 && c.startPeriod <= AppTheme.periodTimes.count ? AppTheme.periodTimes[c.startPeriod - 1] : ""
        let label = c.startPeriod == c.endPeriod ? "第\(c.startPeriod)节" : "第\(c.startPeriod)-\(c.endPeriod)节"
        return start.isEmpty ? label : "\(label) · \(start)"
    }

    private var todoSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionHeader(title: "即将截止", action: "全部待办") { onOpenTab(2) }
            let items = Array(store.todoItems.prefix(3))
            if items.isEmpty {
                EmptyStateView(icon: "checkmark.seal.fill", title: "暂无待办",
                               message: "作业和考试会按截止时间汇总在这里。")
            } else {
                VStack(spacing: 0) {
                    ForEach(Array(items.enumerated()), id: \.element.id) { index, item in
                        HStack(spacing: 10) {
                            Image(systemName: item.isExam ? "graduationcap.fill" : "doc.text.fill")
                                .foregroundColor(item.isExam ? .ptuPurple : .ptuOrange)
                                .frame(width: 24)
                            VStack(alignment: .leading, spacing: 3) {
                                Text(item.title)
                                    .font(.subheadline.weight(.semibold))
                                    .lineLimit(1)
                                Text(item.subtitle)
                                    .font(.caption)
                                    .foregroundColor(.secondary)
                                    .lineLimit(1)
                            }
                            Spacer()
                            Text(store.countdown(to: item.due))
                                .font(.caption.weight(.medium))
                                .foregroundColor(.ptuBlue)
                                .multilineTextAlignment(.trailing)
                        }
                        .padding(.vertical, 10)
                        if index < items.count - 1 { Divider() }
                    }
                }
                .card(padding: 14)
            }
        }
    }

    private var parcelSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionHeader(title: "快递取件", action: "管理快递") { onOpenTab(3) }
            let pickups = store.data.parcels.filter { $0.status == "PICKUP" }
            if pickups.isEmpty {
                VStack(alignment: .leading, spacing: 6) {
                    Text("暂无待取件")
                        .font(.subheadline.weight(.semibold))
                    Text(store.transitParcelsCount > 0 ? "还有 \(store.transitParcelsCount) 个包裹在运输途中。" : "可在「快递」中录入单号与取件码。")
                        .font(.caption)
                        .foregroundColor(.secondary)
                }
                .card(padding: 14)
            } else {
                VStack(spacing: 10) {
                    ForEach(pickups.prefix(3)) { parcel in
                        HStack(spacing: 12) {
                            Image(systemName: "shippingbox.fill")
                                .foregroundColor(.ptuGreen)
                            VStack(alignment: .leading, spacing: 3) {
                                Text(parcel.station.isEmpty ? parcel.platform : parcel.station)
                                    .font(.subheadline.weight(.semibold))
                                Text(parcel.tracking)
                                    .font(.caption)
                                    .foregroundColor(.secondary)
                                    .lineLimit(1)
                            }
                            Spacer()
                            if !parcel.pickupCode.isEmpty {
                                Text(parcel.pickupCode)
                                    .font(.system(.subheadline, design: .rounded).bold())
                                    .foregroundColor(.ptuGreen)
                            }
                        }
                        .card(padding: 14)
                    }
                }
            }
        }
    }

    private var quickSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("快捷入口")
                .font(.headline)
            HStack(spacing: 10) {
                QuickEntry(title: "添加课程", icon: "plus.circle.fill", color: .ptuBlue) { onOpenTab(1) }
                QuickEntry(title: "记录作业", icon: "square.and.pencil", color: .ptuOrange) { onOpenTab(2) }
                QuickEntry(title: "校园服务", icon: "square.grid.2x2.fill", color: .ptuGreen) { onOpenTab(3) }
                QuickEntry(title: "数据备份", icon: "externaldrive.fill", color: .ptuPurple) { onOpenTab(4) }
            }
        }
    }
}

struct SectionHeader: View {
    let title: String
    var action: String? = nil
    var onAction: (() -> Void)? = nil

    var body: some View {
        HStack {
            Text(title)
                .font(.headline)
            Spacer()
            if let action = action, let onAction = onAction {
                Button(action: onAction) {
                    Text(action)
                        .font(.footnote.weight(.medium))
                }
            }
        }
    }
}

struct HomeCourseRow: View {
    let course: Course
    let periodText: String

    var body: some View {
        HStack(spacing: 12) {
            RoundedRectangle(cornerRadius: 3, style: .continuous)
                .fill(AppTheme.courseColor(course.colorIndex))
                .frame(width: 5, height: 44)
            VStack(alignment: .leading, spacing: 4) {
                Text(course.name)
                    .font(.subheadline.weight(.semibold))
                    .lineLimit(1)
                Text("\(periodText)\(course.room.isEmpty ? "" : " · \(course.room)")")
                    .font(.caption)
                    .foregroundColor(.secondary)
                    .lineLimit(1)
            }
            Spacer()
            if !course.teacher.isEmpty {
                Text(course.teacher)
                    .font(.caption)
                    .foregroundColor(.secondary)
                    .lineLimit(1)
            }
        }
        .card(padding: 12)
    }
}

struct QuickEntry: View {
    let title: String
    let icon: String
    let color: Color
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: 8) {
                Image(systemName: icon)
                    .font(.title3)
                    .foregroundColor(color)
                Text(title)
                    .font(.caption)
                    .foregroundColor(.primary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 14)
            .background(AppTheme.card)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .buttonStyle(.plain)
    }
}
