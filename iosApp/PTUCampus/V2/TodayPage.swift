import SwiftUI

/// 五个服务页共用的入口与数据桥。
struct V2ServiceLinks {
    let store: AppStore

    var timetableSink: (String) -> (added: Int, errors: [String]) {
        { text in
            let result = store.importTimetable(text)
            return (added: result.added, errors: result.errors)
        }
    }

    var studySink: ChaoxingService.StudySink {
        { outcome in store.mergeChaoxing(outcome) }
    }

    var clearStudySink: ChaoxingService.ClearSink {
        { store.clearChaoxingData() }
    }
}

// MARK: - 今天

struct TodayPage: View {
    @EnvironmentObject var store: AppStore
    @EnvironmentObject var router: V2Router

    @State private var showSearch = false
    @State private var showReminders = false
    @State private var detailCourse: Course?

    private var today: [V2ClassSlot] { V2Schedule.today(store: store) }
    private var ongoing: V2ClassSlot? { today.first { $0.isOngoing } }
    private var nextToday: V2ClassSlot? { today.first { $0.start > Date() } }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    header
                    dateLine
                    searchBar
                    if let notice = store.notice {
                        noticeBanner(notice)
                    }
                    courseCard
                    servicesSection
                    dynamicsSection
                }
                .padding(.horizontal, V2Metric.hMargin)
                .padding(.top, 4)
                .padding(.bottom, V2Metric.tabBarClearance)
            }
            .scrollIndicators(.hidden)
            .background(V2Color.page.ignoresSafeArea())
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(for: ServiceDestination.self) { destination in
                serviceDestination(destination)
            }
            .sheet(isPresented: $showSearch) {
                V2SearchSheet()
                    .environmentObject(store)
                    .environmentObject(router)
            }
            .sheet(isPresented: $showReminders) {
                V2ReminderSheet()
                    .environmentObject(store)
            }
            .sheet(item: $detailCourse) { course in
                CourseDetailSheet(course: course)
                    .environmentObject(store)
            }
        }
    }

    // MARK: 头部

    private var header: some View {
        HStack(alignment: .center, spacing: 12) {
            Text("今天")
                .font(V2Font.largeTitle)
                .foregroundStyle(V2Color.text)
            Spacer(minLength: 8)
            V2HeaderButton(systemName: "bell", badge: !store.todoItems.isEmpty) {
                showReminders = true
            }
            .accessibilityLabel("通知")
            Button {
                router.open(.profile)
            } label: {
                V2Avatar(name: store.data.nickname, size: 40)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("我的")
        }
        .padding(.top, 6)
    }

    private var dateLine: some View {
        HStack(spacing: 6) {
            Text(dateText)
                .font(V2Font.mono)
                .foregroundStyle(V2Color.secondary)
            Text("·")
                .foregroundStyle(V2Color.tertiary)
            Text(weekText)
                .font(V2Font.mono)
                .foregroundStyle(V2Color.secondary)
        }
    }

    private var dateText: String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "zh_CN")
        formatter.dateFormat = "M月d日，EEEE"
        return formatter.string(from: Date())
    }

    private var weekText: String {
        let week = store.currentWeek
        if week < 1 { return "未开学" }
        if week > store.data.totalWeeks { return "学期已结束" }
        return "第\(week)周"
    }

    private var searchBar: some View {
        V2SearchField(
            placeholder: "搜索课程、待办或服务",
            action: { showSearch = true },
            trailingIcon: "qrcode.viewfinder",
            onTrailing: {
                store.notice = "扫码还没有接入：iOS 版本没有摄像头扫码入口，请用相机 App 扫描或到对应服务里复制内容。"
            }
        )
    }

    private func noticeBanner(_ notice: String) -> some View {
        HStack(alignment: .top, spacing: 8) {
            Image(systemName: "exclamationmark.circle.fill")
                .foregroundStyle(V2Color.amber)
                .font(.system(size: 14))
            Text(notice)
                .font(V2Font.caption)
                .foregroundStyle(V2Color.secondary)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button {
                store.notice = nil
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundStyle(V2Color.tertiary)
                    .frame(width: 28, height: 28)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("关闭提示")
        }
        .padding(12)
        .background(V2Color.amber.opacity(0.12))
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    // MARK: 课程卡

    private var courseCard: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .firstTextBaseline) {
                Text(courseStatusTitle)
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(V2Color.text)
                Spacer(minLength: 8)
                Button {
                    router.openSchedule(week: store.currentWeek)
                } label: {
                    HStack(spacing: 3) {
                        Text("周课表")
                        Image(systemName: "chevron.right")
                            .font(.system(size: 10.5, weight: .semibold))
                    }
                    .font(V2Font.caption)
                    .foregroundStyle(V2Color.accent)
                    .frame(minHeight: V2Metric.touchTarget)
                }
                .buttonStyle(.plain)
            }

            if let slot = ongoing ?? nextToday {
                slotBlock(slot, caption: ongoing == nil ? "下一节" : "进行中")
            } else if let later = V2Schedule.next(store: store) {
                slotBlock(later, caption: V2Date.relativeLabel(later.day) + "的课")
            } else {
                V2EmptyState(
                    icon: "calendar.badge.clock",
                    title: store.data.courses.isEmpty ? "还没有课表" : "接下来没有课程",
                    message: store.data.courses.isEmpty
                        ? "到「日程」手动添加课程，或在「服务 · 教务系统」里同步课表。"
                        : "往后三周的课表里没有找到下一节课。"
                )
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(V2Color.card)
        .clipShape(RoundedRectangle(cornerRadius: V2Metric.cardRadiusLarge, style: .continuous))
    }

    private var courseStatusTitle: String {
        if ongoing != nil { return "正在上课" }
        if !today.isEmpty && nextToday == nil { return "今天的课已结束" }
        if nextToday != nil { return "今天还有课" }
        return "今天没有课"
    }

    private func slotBlock(_ slot: V2ClassSlot, caption: String) -> some View {
        Button {
            detailCourse = slot.course
        } label: {
            HStack(alignment: .top, spacing: 12) {
                Rectangle()
                    .fill(V2Color.course(slot.course.colorIndex))
                    .frame(width: 4)
                    .clipShape(Capsule())
                    .frame(height: 58)

                VStack(alignment: .leading, spacing: 5) {
                    HStack(spacing: 6) {
                        V2Tag(text: caption, tint: V2Color.course(slot.course.colorIndex))
                        Text(V2Date.relativeLabel(slot.day))
                            .font(V2Font.mono)
                            .foregroundStyle(V2Color.tertiary)
                    }
                    Text(slot.course.name)
                        .font(.system(size: 20, weight: .semibold))
                        .foregroundStyle(V2Color.text)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                    HStack(spacing: 8) {
                        Text(slot.timeRange.isEmpty
                             ? V2Period.label(start: slot.course.startPeriod, end: slot.course.endPeriod)
                             : slot.timeRange)
                            .font(V2Font.mono)
                            .foregroundStyle(V2Color.secondary)
                        if !slot.course.room.isEmpty {
                            Text(slot.course.room)
                                .font(V2Font.mono)
                                .foregroundStyle(V2Color.secondary)
                                .lineLimit(1)
                        }
                    }
                }
                Spacer(minLength: 0)
            }
        }
        .buttonStyle(.plain)
    }

    // MARK: 常用服务

    private var servicesSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            V2SectionHeader(title: "常用服务", trailing: "全部") {
                router.open(.services)
            }
            HStack(spacing: 10) {
                ForEach(V2ServiceCatalog.homeRow()) { destination in
                    NavigationLink(value: destination) {
                        VStack(spacing: 8) {
                            V2IconBadge(systemName: destination.icon, tint: destination.color, size: 40)
                            Text(destination.title)
                                .font(.system(size: 12, weight: .medium))
                                .foregroundStyle(V2Color.text)
                                .lineLimit(1)
                                .minimumScaleFactor(0.8)
                        }
                        .frame(maxWidth: .infinity)
                        .frame(minHeight: 76)
                        .background(V2Color.card)
                        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    // MARK: 最新动态

    private var dynamicsSection: some View {
        let summary = V2TodoSummary.build(store.data)
        let pickups = store.data.parcels.filter { $0.status == "PICKUP" }
        return VStack(alignment: .leading, spacing: 10) {
            V2SectionHeader(title: "最新动态")
            VStack(spacing: 0) {
                V2Row(action: { router.openTodo(.exam) }) {
                    rowBody(icon: "graduationcap.fill", tint: V2Color.violet, title: "考试安排",
                            detail: examDetail(summary), badge: summary.upcomingExamCount)
                }
                V2Hairline(inset: 46)
                V2Row(action: { router.openTodo(.assignment) }) {
                    rowBody(icon: "doc.text.fill", tint: V2Color.amber, title: "未交作业",
                            detail: assignmentDetail(summary), badge: summary.pendingAssignmentsCount)
                }
                V2Hairline(inset: 46)
                V2Row(action: { router.openService(.parcelTrack) }) {
                    rowBody(icon: "shippingbox.fill", tint: V2Color.ok, title: "快递物流",
                            detail: parcelDetail(pickups), badge: pickups.count)
                }
            }
            .padding(.vertical, 4)
            .background(V2Color.card)
            .clipShape(RoundedRectangle(cornerRadius: V2Metric.cardRadius, style: .continuous))
        }
    }

    private func rowBody(icon: String, tint: Color, title: String, detail: String, badge: Int) -> some View {
        HStack(spacing: 12) {
            V2IconBadge(systemName: icon, tint: tint, size: 32)
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(V2Font.rowTitle)
                    .foregroundStyle(V2Color.text)
                Text(detail)
                    .font(V2Font.rowSub)
                    .foregroundStyle(V2Color.secondary)
                    .lineLimit(1)
            }
            Spacer(minLength: 4)
            if badge > 0 {
                Text("\(badge)")
                    .font(V2Font.monoBold)
                    .foregroundStyle(V2Color.secondary)
            }
        }
    }

    private func examDetail(_ summary: V2TodoSummary) -> String {
        if let exam = summary.ongoingExams.first { return "正在考 · \(exam.name)" }
        guard let exam = summary.upcomingExams.first else {
            return summary.upcomingExamCount == 0 ? "暂无待考科目" : "共 \(summary.upcomingExamCount) 场待考"
        }
        let date = exam.startDate.map { Fmt.short($0) } ?? exam.date
        return "最近 · \(date)"
    }

    private func assignmentDetail(_ summary: V2TodoSummary) -> String {
        guard let nearest = summary.upcomingAssignments.first else {
            if !summary.overdueAssignments.isEmpty {
                return "已逾期 \(summary.overdueAssignments.count) 项"
            }
            return summary.pendingAssignmentsCount == 0 ? "没有未交作业" : "共 \(summary.pendingAssignmentsCount) 项待交"
        }
        return "最近截止 · \(Fmt.short(nearest.dueDate))"
    }

    private func parcelDetail(_ pickups: [Parcel]) -> String {
        if let first = pickups.first {
            let station = first.station.isEmpty ? first.platform : first.station
            return "\(pickups.count) 个待取 · \(station)"
        }
        return store.transitParcelsCount > 0 ? "\(store.transitParcelsCount) 个在途" : "暂无在途包裹"
    }

    @ViewBuilder
    private func serviceDestination(_ destination: ServiceDestination) -> some View {
        let links = V2ServiceLinks(store: store)
        destination.destinationView(
            timetableSink: links.timetableSink,
            studySink: links.studySink,
            clearStudySink: links.clearStudySink
        )
        .navigationTitle(destination.title)
        .navigationBarTitleDisplayMode(.inline)
    }
}

// MARK: - 头像

struct V2Avatar: View {
    let name: String
    var size: CGFloat = 40

    private var initial: String {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? "P" : String(trimmed.prefix(1))
    }

    var body: some View {
        ZStack {
            Circle()
                .fill(V2Color.accent.opacity(0.16))
            Text(initial)
                .font(.system(size: size * 0.42, weight: .semibold))
                .foregroundStyle(V2Color.accent)
        }
        .frame(width: size, height: size)
        .overlay {
            Circle().strokeBorder(V2Color.hairline, lineWidth: 0.5)
        }
    }
}

// MARK: - 通知

struct V2ReminderSheet: View {
    @EnvironmentObject var store: AppStore
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                if store.todoItems.isEmpty {
                    Text("还没有需要提醒的事项。作业与考试会按截止时间排在这里。")
                        .font(V2Font.rowSub)
                        .foregroundStyle(V2Color.secondary)
                } else {
                    ForEach(store.todoItems.prefix(10)) { item in
                        HStack(spacing: 10) {
                            Image(systemName: item.isExam ? "graduationcap.fill" : "doc.text.fill")
                                .font(.system(size: 13))
                                .foregroundStyle(item.isExam ? V2Color.violet : V2Color.amber)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(item.title)
                                    .font(V2Font.rowTitle)
                                    .lineLimit(1)
                                Text(item.subtitle)
                                    .font(V2Font.rowSub)
                                    .foregroundStyle(V2Color.secondary)
                                    .lineLimit(1)
                            }
                            Spacer(minLength: 4)
                            Text(store.countdown(to: item.due))
                                .font(V2Font.mono)
                                .foregroundStyle(V2Color.secondary)
                        }
                    }
                }
            }
            .navigationTitle("提醒")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

// MARK: - 搜索

struct V2SearchSheet: View {
    @EnvironmentObject var store: AppStore
    @EnvironmentObject var router: V2Router
    @Environment(\.dismiss) private var dismiss

    @State private var query = ""

    private var trimmed: String {
        query.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private var courseHits: [Course] {
        guard !trimmed.isEmpty else { return [] }
        return store.data.courses.filter { course in
            course.name.localizedCaseInsensitiveContains(trimmed)
                || course.teacher.localizedCaseInsensitiveContains(trimmed)
                || course.room.localizedCaseInsensitiveContains(trimmed)
        }
    }

    private var todoHits: [TodoItem] {
        guard !trimmed.isEmpty else { return [] }
        return store.todoItems.filter {
            $0.title.localizedCaseInsensitiveContains(trimmed) || $0.subtitle.localizedCaseInsensitiveContains(trimmed)
        }
    }

    private var serviceHits: [ServiceDestination] {
        guard !trimmed.isEmpty else { return [] }
        return ServiceDestination.allCases.filter {
            $0.title.localizedCaseInsensitiveContains(trimmed) || $0.subtitle.localizedCaseInsensitiveContains(trimmed)
        }
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    V2SearchField(placeholder: "课程、待办、服务", text: $query)
                        .padding(.horizontal, V2Metric.hMargin)
                        .padding(.top, 8)

                    if trimmed.isEmpty {
                        V2EmptyState(icon: "magnifyingglass", title: "输入关键词开始搜索",
                                     message: "课程按名称、教师、教室查找；待办按标题查找；服务按名称查找。")
                    } else if courseHits.isEmpty && todoHits.isEmpty && serviceHits.isEmpty {
                        V2EmptyState(icon: "questionmark.circle", title: "没有匹配结果",
                                     message: "换一个关键词试试，或确认课表是否已经导入。")
                    } else {
                        if !courseHits.isEmpty {
                            V2SectionHeader(title: "课程 · \(courseHits.count)")
                            VStack(spacing: 0) {
                                ForEach(Array(courseHits.prefix(8).enumerated()), id: \.element.id) { index, course in
                                    V2Row {
                                        VStack(alignment: .leading, spacing: 2) {
                                            Text(course.name)
                                                .font(V2Font.rowTitle)
                                            Text("\(weekdayName(course.weekday)) · \(V2Period.label(start: course.startPeriod, end: course.endPeriod))\(course.room.isEmpty ? "" : " · \(course.room)")")
                                                .font(V2Font.rowSub)
                                                .foregroundStyle(V2Color.secondary)
                                        }
                                    }
                                    if index < min(courseHits.count, 8) - 1 { V2Hairline(inset: 0) }
                                }
                            }
                            .padding(.vertical, 4)
                            .background(V2Color.card)
                            .clipShape(RoundedRectangle(cornerRadius: V2Metric.cardRadius, style: .continuous))
                        }

                        if !todoHits.isEmpty {
                            V2SectionHeader(title: "待办 · \(todoHits.count)")
                            VStack(spacing: 0) {
                                ForEach(Array(todoHits.prefix(8).enumerated()), id: \.element.id) { index, item in
                                    V2Row(action: {
                                        dismiss()
                                        router.openTodo(item.isExam ? .exam : .assignment)
                                    }) {
                                        VStack(alignment: .leading, spacing: 2) {
                                            Text(item.title)
                                                .font(V2Font.rowTitle)
                                                .lineLimit(1)
                                            Text("\(item.isExam ? "考试" : "作业") · \(store.countdown(to: item.due))")
                                                .font(V2Font.rowSub)
                                                .foregroundStyle(V2Color.secondary)
                                        }
                                    }
                                    if index < min(todoHits.count, 8) - 1 { V2Hairline(inset: 0) }
                                }
                            }
                            .padding(.vertical, 4)
                            .background(V2Color.card)
                            .clipShape(RoundedRectangle(cornerRadius: V2Metric.cardRadius, style: .continuous))
                        }

                        if !serviceHits.isEmpty {
                            V2SectionHeader(title: "服务 · \(serviceHits.count)")
                            VStack(spacing: 0) {
                                ForEach(Array(serviceHits.enumerated()), id: \.element.id) { index, destination in
                                    V2Row(action: {
                                        dismiss()
                                        router.openService(destination)
                                    }) {
                                        HStack(spacing: 10) {
                                            V2IconBadge(systemName: destination.icon, tint: destination.color, size: 30)
                                            VStack(alignment: .leading, spacing: 2) {
                                                Text(destination.title)
                                                    .font(V2Font.rowTitle)
                                                Text(destination.subtitle)
                                                    .font(V2Font.rowSub)
                                                    .foregroundStyle(V2Color.secondary)
                                            }
                                        }
                                    }
                                    if index < serviceHits.count - 1 { V2Hairline(inset: 40) }
                                }
                            }
                            .padding(.vertical, 4)
                            .background(V2Color.card)
                            .clipShape(RoundedRectangle(cornerRadius: V2Metric.cardRadius, style: .continuous))
                        }
                    }
                }
                .padding(.bottom, 24)
            }
            .scrollIndicators(.hidden)
            .background(V2Color.page.ignoresSafeArea())
            .navigationTitle("搜索")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("关闭") { dismiss() }
                }
            }
        }
    }
}
