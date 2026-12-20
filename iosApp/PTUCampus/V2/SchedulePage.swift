import SwiftUI

// MARK: - 日程

struct SchedulePage: View {
    @EnvironmentObject var store: AppStore
    @EnvironmentObject var router: V2Router

    /// 0 = 跟随规则自动选择，5 / 7 = 用户手动选定。
    @AppStorage("v2.schedule.columns") private var columnChoice = 0

    @State private var selectedWeek = 0
    @State private var showAdd = false
    @State private var showImport = false
    @State private var showCalendar = false
    @State private var showCampusInfo = false
    @State private var detailCourse: Course?

    private let baseRowHeight: CGFloat = 54
    private let noonGap: CGFloat = 26
    private let gutterWidth: CGFloat = 46
    private let columnGap: CGFloat = 4
    private let dateHeaderHeight: CGFloat = 46

    private var week: Int {
        let raw = selectedWeek == 0 ? store.currentWeek : selectedWeek
        return min(max(raw, 1), max(store.data.totalWeeks, 1))
    }

    private var activeCourses: [Course] {
        store.courses(in: week)
    }

    private var weekendHasCourses: Bool {
        activeCourses.contains { $0.weekday >= 6 }
    }

    /// 自动模式：本周数据完整、周末确实无课才默认工作日五列。
    private var autoColumns: Int {
        if activeCourses.isEmpty { return 7 }
        return weekendHasCourses ? 7 : 5
    }

    private var columns: Int {
        switch columnChoice {
        case 5, 7: return columnChoice
        default: return autoColumns
        }
    }

    private var visibleDays: [Int] {
        columns == 5 ? Array(1...5) : Array(1...7)
    }

    private var periodCount: Int {
        max(8, activeCourses.map(\.endPeriod).max() ?? 8)
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    header
                    weekBar
                    if let notice = store.notice {
                        noticeBanner(notice)
                    }
                    if store.data.courses.isEmpty {
                        V2EmptyState(
                            icon: "calendar.badge.plus",
                            title: "课表还是空的",
                            message: "点右上角「+」手动添加课程，或从教务系统导入 JSON / CSV 课表。"
                        )
                        .background(V2Color.card)
                        .clipShape(RoundedRectangle(cornerRadius: V2Metric.cardRadius, style: .continuous))
                    } else {
                        grid
                        if columnChoice == 5 || (columnChoice == 0 && columns == 5) {
                            if weekendHasCourses { weekendHint } else { noWeekendHint }
                        }
                        offWeekSection
                    }
                }
                .padding(.horizontal, V2Metric.hMargin)
                .padding(.top, 4)
                .padding(.bottom, V2Metric.tabBarClearance)
            }
            .scrollIndicators(.hidden)
            .background(V2Color.page.ignoresSafeArea())
            .toolbar(.hidden, for: .navigationBar)
            .onAppear {
                if selectedWeek == 0 { selectedWeek = store.currentWeek }
            }
            .onChange(of: router.scheduleWeek) { newValue in
                if let week = newValue {
                    selectedWeek = week
                    router.scheduleWeek = nil
                }
            }
            .sheet(isPresented: $showAdd) { AddCourseSheet().environmentObject(store) }
            .sheet(isPresented: $showImport) { TimetableImportSheet().environmentObject(store) }
            .sheet(isPresented: $showCalendar) { calendarSheet }
            .sheet(item: $detailCourse) { course in
                CourseDetailSheet(course: course).environmentObject(store)
            }
            .sheet(isPresented: $showCampusInfo) { campusSheet }
        }
    }

    // MARK: 顶部

    private var header: some View {
        HStack(alignment: .center, spacing: 8) {
            VStack(alignment: .leading, spacing: 1) {
                Text(monthTitle)
                    .font(V2Font.largeTitle)
                    .foregroundStyle(V2Color.text)
                Text(yearTitle)
                    .font(V2Font.caption)
                    .foregroundStyle(V2Color.secondary)
            }
            Spacer(minLength: 4)
            Button {
                showCampusInfo = true
            } label: {
                HStack(spacing: 3) {
                    Text(campusTitle)
                        .font(.system(size: 13, weight: .medium))
                    Image(systemName: "chevron.down")
                        .font(.system(size: 9, weight: .semibold))
                }
                .foregroundStyle(V2Color.secondary)
                .padding(.horizontal, 10)
                .frame(height: 32)
                .background(V2Color.fill)
                .clipShape(Capsule())
                .frame(minHeight: V2Metric.touchTarget)
            }
            .buttonStyle(.plain)

            V2GlassChip(title: "校历") {
                showCalendar = true
            }
            V2GlassChip(title: "", systemImage: "plus") {
                showAdd = false
                showAddMenu = true
            }
            .confirmationDialog("添加课程", isPresented: $showAddMenu, titleVisibility: .visible) {
                Button("手动添加课程") { showAdd = true }
                Button("导入 JSON / CSV") { showImport = true }
                Button("取消", role: .cancel) {}
            }
        }
    }

    @State private var showAddMenu = false

    private var monthTitle: String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "zh_CN")
        formatter.dateFormat = "M月"
        return formatter.string(from: mondayOfCurrentWeek)
    }

    private var yearTitle: String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "zh_CN")
        formatter.dateFormat = "yyyy年"
        return "\(formatter.string(from: mondayOfCurrentWeek)) · \(store.data.semesterName)"
    }

    private var campusTitle: String {
        store.data.exams.first(where: { !$0.campus.isEmpty })?.campus ?? "紫霄校区"
    }

    private var mondayOfCurrentWeek: Date {
        V2Schedule.monday(ofWeek: week, store: store)
    }

    // MARK: 周切换

    private var weekBar: some View {
        VStack(spacing: 10) {
            HStack(spacing: 12) {
                Button {
                    selectedWeek = max(1, week - 1)
                } label: {
                    Image(systemName: "chevron.left")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(week <= 1 ? V2Color.tertiary : V2Color.text)
                        .frame(width: 36, height: 36)
                        .background(V2Color.card)
                        .clipShape(Circle())
                }
                .buttonStyle(.plain)
                .disabled(week <= 1)
                .accessibilityLabel("上一周")

                Menu {
                    ForEach(1...max(store.data.totalWeeks, 1), id: \.self) { w in
                        Button {
                            selectedWeek = w
                        } label: {
                            if w == week {
                                Label("第 \(w) 周", systemImage: "checkmark")
                            } else {
                                Text("第 \(w) 周")
                            }
                        }
                    }
                } label: {
                    HStack(spacing: 4) {
                        Text("第 \(week) 周")
                            .font(.system(size: 17, weight: .semibold))
                            .foregroundStyle(V2Color.text)
                        Image(systemName: "chevron.down")
                            .font(.system(size: 9, weight: .semibold))
                            .foregroundStyle(V2Color.tertiary)
                    }
                    .frame(minHeight: V2Metric.touchTarget)
                }
                .buttonStyle(.plain)

                if week != store.currentWeek {
                    Button {
                        selectedWeek = store.currentWeek
                    } label: {
                        Text("本周")
                            .font(.system(size: 12.5, weight: .semibold))
                            .foregroundStyle(V2Color.accent)
                            .padding(.horizontal, 9)
                            .padding(.vertical, 4)
                            .background(V2Color.accent.opacity(0.12))
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }

                Spacer(minLength: 0)

                Button {
                    selectedWeek = min(max(store.data.totalWeeks, 1), week + 1)
                } label: {
                    Image(systemName: "chevron.right")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(week >= store.data.totalWeeks ? V2Color.tertiary : V2Color.text)
                        .frame(width: 36, height: 36)
                        .background(V2Color.card)
                        .clipShape(Circle())
                }
                .buttonStyle(.plain)
                .disabled(week >= store.data.totalWeeks)
                .accessibilityLabel("下一周")
            }

            V2Segmented(
                options: [(5, "工作日"), (7, "整周")],
                selection: Binding(
                    get: { columns },
                    set: { columnChoice = $0 }
                )
            )
        }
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

    // MARK: 网格

    private var gridHeight: CGFloat {
        dateHeaderHeight + rowsHeight
    }

    private var rowsHeight: CGFloat {
        (1...periodCount).reduce(0) { $0 + rowHeight($1) }
    }

    private func rowHeight(_ period: Int) -> CGFloat {
        period == V2Period.noonBreakAfterPeriod ? baseRowHeight + noonGap : baseRowHeight
    }

    private func yOffset(for period: Int) -> CGFloat {
        guard period > 1 else { return 0 }
        return (1..<period).reduce(0) { $0 + rowHeight($1) }
    }

    private func blockHeight(from start: Int, to end: Int) -> CGFloat {
        let last = max(end, start)
        var height: CGFloat = 0
        for period in start...last where period >= 1 {
            height += rowHeight(period)
        }
        return max(height - 4, baseRowHeight - 6)
    }

    private var grid: some View {
        GeometryReader { proxy in
            let dayCount = CGFloat(visibleDays.count)
            let available = proxy.size.width - gutterWidth - columnGap * (dayCount - 1)
            let columnWidth = max(available / dayCount, 36)
            HStack(alignment: .top, spacing: columnGap) {
                gutterColumn
                ForEach(visibleDays, id: \.self) { day in
                    dayColumn(day, width: columnWidth)
                }
            }
        }
        .frame(height: gridHeight)
        .padding(0)
    }

    private var gutterColumn: some View {
        VStack(spacing: 0) {
            Color.clear.frame(height: dateHeaderHeight)
            ForEach(1...periodCount, id: \.self) { period in
                VStack(spacing: 1) {
                    Text("\(period)")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(V2Color.secondary)
                    Text(V2Period.start(period))
                        .font(.system(size: 9, weight: .regular).monospacedDigit())
                        .foregroundStyle(V2Color.tertiary)
                    if period == V2Period.noonBreakAfterPeriod {
                        Text("午休")
                            .font(.system(size: 9, weight: .medium))
                            .foregroundStyle(V2Color.tertiary)
                            .padding(.top, 6)
                    }
                }
                .frame(width: gutterWidth, height: rowHeight(period))
            }
        }
    }

    private func dayColumn(_ day: Int, width: CGFloat) -> some View {
        let date = V2Date.adding(days: day - 1, to: mondayOfCurrentWeek)
        let isToday = V2Date.sameDay(date, Date())
        return VStack(spacing: 0) {
            VStack(spacing: 2) {
                Text(shortWeekday(day))
                    .font(.system(size: 11.5, weight: .medium))
                    .foregroundStyle(isToday ? V2Color.accent : V2Color.secondary)
                Text(dayNumber(date))
                    .font(.system(size: 15, weight: .semibold).monospacedDigit())
                    .foregroundStyle(isToday ? V2Color.accent : V2Color.text)
            }
            .frame(height: dateHeaderHeight)

            ZStack(alignment: .topLeading) {
                rowBackground
                courseBlocks(day: day, width: width)
            }
            .frame(width: width, height: rowsHeight, alignment: .topLeading)
        }
    }

    private var rowBackground: some View {
        VStack(spacing: 0) {
            ForEach(1...periodCount, id: \.self) { period in
                Rectangle()
                    .fill(period == V2Period.noonBreakAfterPeriod
                          ? V2Color.fill.opacity(0.6)
                          : Color.clear)
                    .frame(height: rowHeight(period))
                    .overlay(alignment: .bottom) {
                        Rectangle()
                            .fill(V2Color.hairline)
                            .frame(height: 0.5)
                    }
            }
        }
    }

    private func courseBlocks(day: Int, width: CGFloat) -> some View {
        let dayCourses = activeCourses
            .filter { $0.weekday == day }
            .sorted { ($0.startPeriod, $0.name) < ($1.startPeriod, $1.name) }
        // 同一格有冲突课时并排展示，各占一半宽度。
        let grouped = Dictionary(grouping: dayCourses, by: { $0.startPeriod })
        return ForEach(dayCourses) { course in
            let peers = grouped[course.startPeriod] ?? [course]
            let index = peers.firstIndex(where: { $0.id == course.id }) ?? 0
            let gap: CGFloat = 3
            let blockWidth = max((width - gap * CGFloat(max(peers.count - 1, 0))) / CGFloat(peers.count) - 2, 24)
            Button {
                detailCourse = course
            } label: {
                V2CourseBlock(course: course, height: blockHeight(from: course.startPeriod, to: course.endPeriod))
            }
            .buttonStyle(.plain)
            .frame(width: blockWidth, alignment: .topLeading)
            .offset(x: CGFloat(index) * (blockWidth + gap), y: yOffset(for: course.startPeriod) + 2)
            .accessibilityLabel("\(course.name) \(V2Period.label(start: course.startPeriod, end: course.endPeriod))")
        }
    }

    private func shortWeekday(_ value: Int) -> String {
        let names = ["", "一", "二", "三", "四", "五", "六", "日"]
        return names.indices.contains(value) ? "周" + names[value] : "?"
    }

    private func dayNumber(_ date: Date) -> String {
        let formatter = DateFormatter()
        formatter.dateFormat = "d"
        return formatter.string(from: date)
    }

    // MARK: 提示与列表

    private var weekendHint: some View {
        Button {
            columnChoice = 7
        } label: {
            HStack(spacing: 8) {
                Image(systemName: "info.circle.fill")
                    .font(.system(size: 13))
                    .foregroundStyle(V2Color.accent)
                Text("周末也有课，当前五列视图隐藏了周六周日的安排")
                    .font(V2Font.caption)
                    .foregroundStyle(V2Color.text)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Text("看整周")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(V2Color.accent)
            }
            .padding(12)
            .background(V2Color.accent.opacity(0.10))
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            .frame(minHeight: V2Metric.touchTarget)
        }
        .buttonStyle(.plain)
    }

    private var noWeekendHint: some View {
        Text("本周没有周末课程，默认显示工作日；可在上方切到「整周」。")
            .font(V2Font.caption)
            .foregroundStyle(V2Color.tertiary)
    }

    private var offWeekSection: some View {
        let offWeek = store.data.courses.filter { !$0.isActive(in: week) }
        return VStack(alignment: .leading, spacing: 10) {
            if !offWeek.isEmpty {
                V2SectionHeader(title: "本周不上 · \(offWeek.count) 门")
                VStack(spacing: 0) {
                    ForEach(Array(offWeek.enumerated()), id: \.element.id) { index, course in
                        Button {
                            detailCourse = course
                        } label: {
                            V2Row {
                                HStack(spacing: 10) {
                                    Rectangle()
                                        .fill(V2Color.course(course.colorIndex).opacity(0.5))
                                        .frame(width: 3, height: 30)
                                        .clipShape(Capsule())
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(course.name)
                                            .font(V2Font.rowTitle)
                                            .foregroundStyle(V2Color.text)
                                            .lineLimit(1)
                                        Text("\(weekdayName(course.weekday)) · \(V2Period.label(start: course.startPeriod, end: course.endPeriod)) · \(course.weeksLabel)")
                                            .font(V2Font.rowSub)
                                            .foregroundStyle(V2Color.secondary)
                                            .lineLimit(1)
                                    }
                                }
                            }
                        }
                        .buttonStyle(.plain)
                        if index < offWeek.count - 1 { V2Hairline(inset: 16) }
                    }
                }
                .padding(.vertical, 4)
                .background(V2Color.card)
                .clipShape(RoundedRectangle(cornerRadius: V2Metric.cardRadius, style: .continuous))
            }
        }
    }

    // MARK: 弹层

    private var calendarSheet: some View {
        NavigationStack {
            List {
                Section("学期") {
                    LabeledContent("名称", value: store.data.semesterName)
                    LabeledContent("开学日", value: store.data.semesterStart)
                    LabeledContent("总周数", value: "\(store.data.totalWeeks) 周")
                    LabeledContent("当前周", value: "第 \(store.currentWeek) 周")
                }
                Section("校历说明") {
                    Text("校历按开学日与总周数推算周次；放假、调休与考试周的校历接口尚未接入，当前只显示学期起止。")
                        .font(V2Font.caption)
                        .foregroundStyle(V2Color.secondary)
                }
            }
            .navigationTitle("校历")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { showCalendar = false }
                }
            }
        }
        .presentationDetents([.medium])
    }

    private var campusSheet: some View {
        NavigationStack {
            List {
                let campuses = Set(store.data.exams.map(\.campus).filter { !$0.isEmpty })
                if campuses.isEmpty {
                    Text("还没有考试数据，无法列出校区。")
                        .font(V2Font.caption)
                        .foregroundStyle(V2Color.secondary)
                } else {
                    ForEach(Array(campuses).sorted(), id: \.self) { campus in
                        Text(campus)
                    }
                }
                Section {
                    Text("课表数据不带校区字段，切换校区不会过滤课程；这里显示的是考试数据里出现过的校区。")
                        .font(V2Font.caption)
                        .foregroundStyle(V2Color.secondary)
                }
            }
            .navigationTitle("校区")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { showCampusInfo = false }
                }
            }
        }
        .presentationDetents([.medium])
    }
}

// MARK: - 课程块

struct V2CourseBlock: View {
    let course: Course
    let height: CGFloat

    var body: some View {
        HStack(alignment: .top, spacing: 4) {
            RoundedRectangle(cornerRadius: 1.5, style: .continuous)
                .fill(V2Color.course(course.colorIndex))
                .frame(width: 3)
                .padding(.vertical, 4)

            VStack(alignment: .leading, spacing: 2) {
                Text(course.name)
                    .font(.system(size: 11.5, weight: .semibold))
                    .foregroundStyle(V2Color.text)
                    .lineLimit(4)
                    .multilineTextAlignment(.leading)
                    .fixedSize(horizontal: false, vertical: true)
                if !course.room.isEmpty {
                    Text(course.room)
                        .font(.system(size: 9.5, weight: .regular))
                        .foregroundStyle(V2Color.secondary)
                        .lineLimit(2)
                        .fixedSize(horizontal: false, vertical: true)
                }
                if course.isLab {
                    Text("实验")
                        .font(.system(size: 8.5, weight: .semibold))
                        .foregroundStyle(V2Color.violet)
                }
            }
            .padding(.vertical, 4)
            .padding(.trailing, 2)
            Spacer(minLength: 0)
        }
        .frame(height: height, alignment: .topLeading)
        .frame(maxWidth: .infinity, alignment: .topLeading)
        .background(V2Color.course(course.colorIndex).opacity(0.13))
        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
    }
}
