import SwiftUI

// MARK: - 待办

struct TodoPage: View {
    @EnvironmentObject var store: AppStore
    @EnvironmentObject var router: V2Router

    @State private var kind: V2TodoKind = .all
    @State private var query = ""
    @State private var showAddAssignment = false
    @State private var showAddExam = false
    @State private var showAddMenu = false
    @State private var expanded = false

    private var summary: V2TodoSummary {
        V2TodoSummary.build(store.data)
    }

    private var trimmedQuery: String {
        query.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    header
                    searchBar
                    if let notice = store.notice { noticeBanner(notice) }
                    summaryCards
                    statusRow
                    upcomingSection
                }
                .padding(.horizontal, V2Metric.hMargin)
                .padding(.top, 4)
                .padding(.bottom, V2Metric.tabBarClearance)
            }
            .scrollIndicators(.hidden)
            .background(V2Color.page.ignoresSafeArea())
            .toolbar(.hidden, for: .navigationBar)
            .onChange(of: router.todoFilter) { newValue in
                if let requested = newValue {
                    kind = requested
                    router.todoFilter = nil
                }
            }
            .sheet(isPresented: $showAddAssignment) { AddAssignmentSheet().environmentObject(store) }
            .sheet(isPresented: $showAddExam) { AddExamSheet().environmentObject(store) }
        }
    }

    private var header: some View {
        HStack(alignment: .center, spacing: 8) {
            Text("待办")
                .font(V2Font.largeTitle)
                .foregroundStyle(V2Color.text)
            Spacer(minLength: 4)
            V2HeaderButton(systemName: "plus") {
                showAddMenu = true
            }
            .confirmationDialog("新增", isPresented: $showAddMenu, titleVisibility: .visible) {
                Button("添加作业") { showAddAssignment = true }
                Button("添加考试") { showAddExam = true }
                Button("取消", role: .cancel) {}
            }
        }
        .padding(.top, 6)
    }

    private var searchBar: some View {
        V2SearchField(placeholder: "搜索作业或考试", text: $query)
    }

    private func noticeBanner(_ notice: String) -> some View {
        HStack(alignment: .top, spacing: 8) {
            Image(systemName: "exclamationmark.circle.fill")
                .font(.system(size: 14))
                .foregroundStyle(V2Color.amber)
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
        }
        .padding(12)
        .background(V2Color.amber.opacity(0.12))
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    // MARK: 摘要卡

    private var summaryCards: some View {
        HStack(spacing: 12) {
            summaryCard(
                title: "未交作业",
                count: summary.pendingAssignmentsCount,
                icon: "doc.text.fill",
                tint: V2Color.amber,
                detail: nearestAssignmentText,
                action: { kind = .assignment; expanded = true }
            )
            summaryCard(
                title: "待考科目",
                count: summary.upcomingExamCount,
                icon: "graduationcap.fill",
                tint: V2Color.violet,
                detail: nearestExamText,
                action: { kind = .exam; expanded = true }
            )
        }
    }

    private func summaryCard(title: String, count: Int, icon: String, tint: Color,
                             detail: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 6) {
                    Image(systemName: icon)
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(tint)
                    Text(title)
                        .font(.system(size: 13, weight: .medium))
                        .foregroundStyle(V2Color.secondary)
                    Spacer(minLength: 0)
                }
                Text("\(count)")
                    .font(.system(size: 30, weight: .bold).monospacedDigit())
                    .foregroundStyle(V2Color.text)
                Text(detail)
                    .font(V2Font.caption)
                    .foregroundStyle(V2Color.tertiary)
                    .lineLimit(1)
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(V2Color.card)
            .clipShape(RoundedRectangle(cornerRadius: V2Metric.cardRadius, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    private var nearestAssignmentText: String {
        if let overdue = summary.overdueAssignments.first {
            return "已逾期 · \(Fmt.short(overdue.dueDate))"
        }
        if let next = summary.upcomingAssignments.first {
            return "最近截止 · \(Fmt.short(next.dueDate))"
        }
        if !summary.untimedAssignments.isEmpty { return "\(summary.untimedAssignments.count) 项时间待定" }
        return "暂无待交"
    }

    private var nearestExamText: String {
        if let exam = summary.ongoingExams.first { return "正在考 · \(exam.name)" }
        if let exam = summary.upcomingExams.first {
            return "最近开考 · \(exam.startDate.map { Fmt.short($0) } ?? exam.date)"
        }
        if !summary.untimedExams.isEmpty { return "\(summary.untimedExams.count) 场时间待定" }
        return "暂无待考"
    }

    // MARK: 逾期 / 待定

    private var statusRow: some View {
        let overdueCount = summary.overdueAssignments.count
        let timedUnknown = summary.untimedAssignments.count + summary.untimedExams.count
        return HStack(spacing: 10) {
            statusPill(
                title: "已逾期",
                count: overdueCount,
                tint: overdueCount > 0 ? V2Color.warn : V2Color.tertiary,
                emphasis: overdueCount > 0
            ) {
                kind = .assignment
                expanded = true
            }
            statusPill(
                title: "时间待定",
                count: timedUnknown,
                tint: V2Color.tertiary,
                emphasis: false
            ) {
                kind = .all
                expanded = true
            }
            Spacer(minLength: 0)
        }
    }

    private func statusPill(title: String, count: Int, tint: Color, emphasis: Bool,
                            action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 5) {
                Text(title)
                    .font(.system(size: 13, weight: emphasis ? .semibold : .regular))
                Text("\(count)")
                    .font(.system(size: 13, weight: .semibold).monospacedDigit())
            }
            .foregroundStyle(emphasis || count > 0 ? tint : V2Color.tertiary.opacity(0.7))
            .padding(.horizontal, 12)
            .frame(height: 34)
            .background(V2Color.card)
            .clipShape(Capsule())
            .frame(minHeight: V2Metric.touchTarget)
        }
        .buttonStyle(.plain)
    }

    // MARK: 近期安排

    private var filteredItems: [V2AgendaItem] {
        V2AgendaItem.list(store: store, kind: kind, query: trimmedQuery)
    }

    private var visibleItems: [V2AgendaItem] {
        expanded ? filteredItems : Array(filteredItems.prefix(4))
    }

    private var upcomingSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .firstTextBaseline) {
                Text("近期安排")
                    .font(V2Font.section)
                    .foregroundStyle(V2Color.text)
                Spacer(minLength: 8)
                Button {
                    withAnimation(.easeInOut(duration: 0.2)) { expanded.toggle() }
                } label: {
                    Text(expanded ? "收起" : "查看全部 \(filteredItems.count)")
                        .font(V2Font.caption)
                        .foregroundStyle(V2Color.accent)
                        .frame(minHeight: V2Metric.touchTarget)
                }
                .buttonStyle(.plain)
            }

            V2Segmented(
                options: V2TodoKind.allCases.map { ($0, $0.rawValue) },
                selection: $kind
            )

            if filteredItems.isEmpty {
                V2EmptyState(
                    icon: "checkmark.seal",
                    title: trimmedQuery.isEmpty ? "没有需要处理的事项" : "没有匹配的事项",
                    message: trimmedQuery.isEmpty
                        ? "作业与考试会按时间排在「近期安排」里。"
                        : "换个关键词，或切换上方的筛选。"
                )
                .background(V2Color.card)
                .clipShape(RoundedRectangle(cornerRadius: V2Metric.cardRadius, style: .continuous))
            } else {
                VStack(spacing: 0) {
                    ForEach(Array(visibleItems.enumerated()), id: \.element.id) { index, item in
                        agendaRow(item)
                        if index < visibleItems.count - 1 { V2Hairline(inset: 16) }
                    }
                }
                .padding(.vertical, 4)
                .background(V2Color.card)
                .clipShape(RoundedRectangle(cornerRadius: V2Metric.cardRadius, style: .continuous))
            }
        }
    }

    private func agendaRow(_ item: V2AgendaItem) -> some View {
        HStack(alignment: .center, spacing: 12) {
            VStack(spacing: 1) {
                Text(item.dayText)
                    .font(.system(size: 17, weight: .semibold).monospacedDigit())
                    .foregroundStyle(item.isOverdue ? V2Color.warn : V2Color.text)
                Text(item.weekdayText)
                    .font(.system(size: 10.5, weight: .regular))
                    .foregroundStyle(V2Color.tertiary)
            }
            .frame(width: 38)

            VStack(alignment: .leading, spacing: 3) {
                Text(item.title)
                    .font(V2Font.rowTitle)
                    .foregroundStyle(item.submitted ? V2Color.secondary : V2Color.text)
                    .strikethrough(item.submitted)
                    .lineLimit(2)
                Text(item.detailText)
                    .font(V2Font.rowSub)
                    .foregroundStyle(V2Color.secondary)
                    .lineLimit(1)
            }
            Spacer(minLength: 4)

            VStack(alignment: .trailing, spacing: 4) {
                Text(item.typeLabel)
                    .font(.system(size: 11.5, weight: .semibold))
                    .foregroundStyle(item.tint)
                    .padding(.horizontal, 7)
                    .padding(.vertical, 2)
                    .background(item.tint.opacity(0.13))
                    .clipShape(Capsule())
                if let countdown = item.countdownText {
                    Text(countdown)
                        .font(.system(size: 11, weight: .regular).monospacedDigit())
                        .foregroundStyle(item.isOverdue ? V2Color.warn : V2Color.tertiary)
                }
            }

            if !item.isExam {
                Button {
                    store.toggleAssignment(id: item.refID)
                } label: {
                    Image(systemName: item.submitted ? "checkmark.circle.fill" : "circle")
                        .font(.system(size: 19))
                        .foregroundStyle(item.submitted ? V2Color.ok : V2Color.tertiary)
                        .frame(width: 36, height: 44)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(item.submitted ? "标记为未完成" : "标记为已完成")
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 6)
        .frame(minHeight: V2Metric.touchTarget)
        .contextMenu {
            if item.isExam {
                Button(role: .destructive) {
                    store.deleteExam(id: item.refID)
                } label: {
                    Label("删除考试", systemImage: "trash")
                }
            } else {
                Button {
                    store.toggleAssignment(id: item.refID)
                } label: {
                    Label(item.submitted ? "标记为未完成" : "标记为已完成", systemImage: "checkmark.circle")
                }
                Button(role: .destructive) {
                    store.deleteAssignment(id: item.refID)
                } label: {
                    Label("删除作业", systemImage: "trash")
                }
            }
        }
    }
}

// MARK: - 一条安排

struct V2AgendaItem: Identifiable {
    enum Kind {
        case assignment(Assignment)
        case exam(Exam)
    }

    let id: String
    let refID: String
    let title: String
    let kind: Kind
    let due: Date?
    let submitted: Bool
    let source: String
    let place: String
    let isOverdue: Bool

    var isExam: Bool {
        if case .exam = kind { return true }
        return false
    }

    var tint: Color { isExam ? V2Color.violet : V2Color.amber }

    var typeLabel: String { isExam ? "考试" : "作业" }

    var dayText: String {
        guard let due = due else { return "待定" }
        let formatter = DateFormatter()
        formatter.dateFormat = "d"
        return formatter.string(from: due)
    }

    var weekdayText: String {
        guard let due = due else { return "" }
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "zh_CN")
        formatter.dateFormat = "EEE"
        return formatter.string(from: due)
    }

    var detailText: String {
        var parts: [String] = []
        if let due = due {
            let formatter = DateFormatter()
            formatter.locale = Locale(identifier: "zh_CN")
            formatter.dateFormat = isExam ? "M月d日 HH:mm" : "M月d日 HH:mm"
            parts.append(formatter.string(from: due))
        } else {
            parts.append("时间待定")
        }
        if !place.isEmpty { parts.append(place) }
        if !source.isEmpty { parts.append(source) }
        return parts.joined(separator: " · ")
    }

    var countdownText: String? {
        guard let due = due else { return nil }
        if isExam { return nil }
        return due < Date() ? "已逾期" : "剩 " + Self.remaining(due)
    }

    private static func remaining(_ date: Date) -> String {
        let seconds = max(date.timeIntervalSinceNow, 0)
        let days = Int(seconds / 86_400)
        let hours = Int(seconds.truncatingRemainder(dividingBy: 86_400) / 3_600)
        if days >= 1 { return "\(days) 天" }
        if hours >= 1 { return "\(hours) 小时" }
        return "\(max(Int(seconds / 60), 1)) 分钟"
    }

    static func list(store: AppStore, kind: V2TodoKind, query: String) -> [V2AgendaItem] {
        let summary = V2TodoSummary.build(store.data)
        var assignments: [Assignment] = []
        var exams: [Exam] = []
        switch kind {
        case .all:
            assignments = summary.overdueAssignments + summary.upcomingAssignments + summary.untimedAssignments
            exams = summary.ongoingExams + summary.upcomingExams + summary.untimedExams
        case .assignment:
            assignments = summary.overdueAssignments + summary.upcomingAssignments + summary.untimedAssignments
        case .exam:
            exams = summary.ongoingExams + summary.upcomingExams + summary.untimedExams
        }

        var items: [V2AgendaItem] = assignments.map { assignment in
            let due = assignment.dueDate
            return V2AgendaItem(
                id: "a-\(assignment.id)",
                refID: assignment.id,
                title: assignment.title,
                kind: .assignment(assignment),
                due: due,
                submitted: assignment.submitted,
                source: assignment.source.isEmpty ? "本机记录" : assignment.source,
                place: assignment.subject,
                isOverdue: due.map { $0 < Date() } ?? false
            )
        }
        items += exams.map { exam in
            let start = exam.startDate
            var place = exam.room
            if !exam.seat.isEmpty { place = place.isEmpty ? "座位 \(exam.seat)" : "\(place) · 座位 \(exam.seat)" }
            return V2AgendaItem(
                id: "e-\(exam.id)",
                refID: exam.id,
                title: exam.name,
                kind: .exam(exam),
                due: start,
                submitted: false,
                source: exam.method.isEmpty ? exam.campus : "\(exam.method) · \(exam.campus)",
                place: place,
                isOverdue: false
            )
        }

        if !query.isEmpty {
            items = items.filter {
                $0.title.localizedCaseInsensitiveContains(query)
                    || $0.place.localizedCaseInsensitiveContains(query)
                    || $0.source.localizedCaseInsensitiveContains(query)
            }
        }

        // 考试按开考时间、作业按截止时间；时间待定的排在最后。
        return items.sorted { lhs, rhs in
            switch (lhs.due, rhs.due) {
            case let (l?, r?): return l < r
            case (_?, nil): return true
            case (nil, _?): return false
            default: return lhs.title < rhs.title
            }
        }
    }
}
