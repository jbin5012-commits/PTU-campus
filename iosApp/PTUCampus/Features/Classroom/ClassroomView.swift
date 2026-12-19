import SwiftUI
import Shared

// MARK: - ClassroomView
//
// 空教室查询：选校区 / 周次 / 星期 / 节次 → 列出当前没有课的空闲教室。
//
// 教学楼目录与「哪些教室被占用」的筛选逻辑全部来自共享 Kotlin 模块
// (com.ptu.campus.shared.classroom)，本视图只负责状态与展示。课表数据来自
// AppStore（PTUCampusApp 已经 environmentObject 注入）。
//
// 无参数初始化：`ClassroomView()`。

struct ClassroomView: View {
    @EnvironmentObject private var store: AppStore

    @State private var campus: String = ""
    @State private var category: String = ""
    @State private var weekday: Int = 1
    @State private var selectedPeriods: [Int] = [1, 2, 3, 4]
    @State private var week: Int = 1
    @State private var focusBuildingId: String = ""
    @State private var categoryExpanded: Bool = false
    @State private var didPrepare: Bool = false

    // MARK: - Derived data

    private var courses: [Course] {
        let list: [Course] = store.data.courses
        return list
    }

    private var campusList: [String] {
        let list: [String] = ClassroomShared.campuses
        return list
    }

    private var categoryList: [String] {
        let list: [String] = ClassroomShared.categories
        return list
    }

    private var maxWeeks: Int {
        let value: Int = store.data.totalWeeks
        return max(value, 1)
    }

    private var summaries: [ClassroomBuildingSummary] {
        let list: [ClassroomBuildingSummary] = ClassroomEngine.buildingSummaries(
            campus: campus,
            category: category,
            weekday: weekday,
            periods: selectedPeriods,
            week: week,
            courses: courses
        )
        return list
    }

    private var freeTotal: Int {
        let list: [ClassroomBuildingSummary] = summaries
        var total: Int = 0
        for item in list {
            total = total + item.freeCount
        }
        return total
    }

    private var roomTotal: Int {
        let list: [ClassroomBuildingSummary] = summaries
        var total: Int = 0
        for item in list {
            total = total + item.totalRooms
        }
        return total
    }

    private var matchedCourses: Int {
        let value: Int = ClassroomEngine.matchedCourseCount(campus: campus, courses: courses)
        return value
    }

    private var activePeriods: [Int] {
        // 先过一遍共享层的清洗（去重、排序、丢弃越界节次）。
        let cleaned: [Int] = ClassroomShared.parsePeriods(ClassroomShared.periodsCsv(selectedPeriods))
        return cleaned
    }

    private var periodText: String {
        let text: String = ClassroomShared.periodsLabel(activePeriods)
        return text
    }

    private var weekdayText: String {
        let text: String = ClassroomShared.weekdayName(weekday)
        return text
    }

    private var visibleCategories: [String] {
        let list: [String] = categoryList
        if categoryExpanded || list.count <= 4 {
            return list
        }
        return Array(list.prefix(4))
    }

    private var shownBuildings: [ClassroomBuildingSummary] {
        let list: [ClassroomBuildingSummary] = summaries
        if focusBuildingId.isEmpty {
            return list
        }
        var out: [ClassroomBuildingSummary] = []
        for item in list where item.buildingId == focusBuildingId {
            out.append(item)
        }
        return out
    }

    // MARK: - Body

    var body: some View {
        ScrollView {
            content
        }
        .background(AppTheme.pageBackground.ignoresSafeArea())
        .navigationTitle("空教室")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            prepare()
        }
    }

    private var content: some View {
        VStack(alignment: .leading, spacing: 12) {
            FeatureNoticeCard(
                icon: "building.columns",
                title: "教室目录内置，占用按课表推算",
                message: "空闲教室 = 教学楼目录 − 课表里这一天这几节有课的教室。地点写得不规范（如缺楼栋号）的课可能匹配不上，结果仅供参考。",
                tint: .ptuPurple
            )

            if courses.isEmpty {
                FeatureNoticeCard(
                    icon: "calendar.badge.exclamationmark",
                    title: "课表为空，结果不可信",
                    message: "现在会把目录里的教室全部当成空闲。请先在「课表」里导入教务系统或今日校园的数据，这里才会按课程地点扣掉被占用的教室。",
                    tint: .ptuOrange
                )
            }

            filtersCard
            statRow
            buildingList
            footNote
        }
        .padding(.horizontal, 16)
        .padding(.top, 10)
        .padding(.bottom, 28)
    }

    // MARK: - Filters

    private var filtersCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("筛选条件")
                    .font(.system(size: 15, weight: .semibold))
                Spacer()
                Pill(text: String(freeTotal) + " / " + String(roomTotal) + " 空闲", color: .ptuPurple)
            }

            campusRow
            weekRow
            weekdayRow
            quickPeriodRow
            periodRow
            categoryRow

            if !focusBuildingId.isEmpty {
                focusRow
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.card)
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    private var campusRow: some View {
        VStack(alignment: .leading, spacing: 6) {
            filterHeader("校区")
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    ForEach(campusList, id: \.self) { item in
                        Button(action: {
                            campus = item
                            focusBuildingId = ""
                        }) {
                            chipText(item, active: campus == item, tint: .ptuPurple)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }

    private var weekRow: some View {
        HStack(spacing: 8) {
            filterHeader("周次")
            Spacer(minLength: 8)
            Button(action: { stepWeek(-1) }) {
                Image(systemName: "minus.circle")
                    .font(.system(size: 18))
                    .foregroundColor(week > 1 ? .ptuPurple : .secondary.opacity(0.4))
            }
            .buttonStyle(.plain)
            .disabled(week <= 1)
            .accessibilityLabel("上一周")

            Text("第 " + String(week) + " 周")
                .font(.system(size: 13, weight: .semibold))
                .frame(minWidth: 62)

            Button(action: { stepWeek(1) }) {
                Image(systemName: "plus.circle")
                    .font(.system(size: 18))
                    .foregroundColor(week < maxWeeks ? .ptuPurple : .secondary.opacity(0.4))
            }
            .buttonStyle(.plain)
            .disabled(week >= maxWeeks)
            .accessibilityLabel("下一周")
        }
    }

    private var weekdayRow: some View {
        VStack(alignment: .leading, spacing: 6) {
            filterHeader("星期")
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    ForEach(1...7, id: \.self) { item in
                        Button(action: {
                            weekday = item
                            focusBuildingId = ""
                        }) {
                            chipText(ClassroomShared.weekdayName(item), active: weekday == item, tint: .ptuPurple)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }

    private var quickPeriodRow: some View {
        VStack(alignment: .leading, spacing: 6) {
            filterHeader("快选时段")
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    ForEach(ClassroomQuickPeriod.allCases) { item in
                        Button(action: {
                            selectedPeriods = item.periods
                            focusBuildingId = ""
                        }) {
                            chipText(item.rawValue, active: item.matches(activePeriods), tint: .ptuBlue)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }

    private var periodRow: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                filterHeader("上课节次")
                Spacer()
                Text(periodText)
                    .font(.system(size: 11))
                    .foregroundColor(.secondary)
            }
            periodGrid
        }
    }

    private var periodGrid: some View {
        VStack(spacing: 6) {
            HStack(spacing: 6) {
                ForEach(1...5, id: \.self) { item in
                    periodButton(item)
                }
            }
            HStack(spacing: 6) {
                ForEach(6...10, id: \.self) { item in
                    periodButton(item)
                }
            }
        }
    }

    private var categoryRow: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                filterHeader("教室类别")
                Spacer()
                Button(action: { categoryExpanded.toggle() }) {
                    Text(categoryExpanded ? "收起" : "展开全部")
                        .font(.system(size: 11))
                        .foregroundColor(.ptuPurple)
                }
                .buttonStyle(.plain)
            }
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    ForEach(visibleCategories, id: \.self) { item in
                        Button(action: {
                            category = item
                            focusBuildingId = ""
                        }) {
                            chipText(item, active: category == item, tint: .ptuGreen)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }

    private var focusRow: some View {
        HStack(spacing: 6) {
            Text("只看：" + ClassroomShared.buildingName(id: focusBuildingId, campus: campus))
                .font(.system(size: 11))
                .foregroundColor(.secondary)
            Button(action: { focusBuildingId = "" }) {
                Text("取消")
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundColor(.ptuRed)
            }
            .buttonStyle(.plain)
        }
    }

    // MARK: - Stats & list

    private var statRow: some View {
        HStack(spacing: 10) {
            StatCard(
                value: String(freeTotal),
                label: weekdayText + " " + periodText + " 空闲",
                icon: "door.left.hand.open",
                color: .ptuPurple
            )
            StatCard(
                value: String(roomTotal),
                label: "目录教室",
                icon: "building.2",
                color: .ptuBlue
            )
            StatCard(
                value: String(matchedCourses),
                label: "识别到的课",
                icon: "book.closed",
                color: .ptuGreen
            )
        }
    }

    private var buildingList: some View {
        VStack(alignment: .leading, spacing: 10) {
            FeatureSectionTitle(text: "空闲教室", accessory: String(shownBuildings.count) + " 栋")

            if shownBuildings.isEmpty {
                EmptyStateView(
                    icon: "building.2.crop.circle",
                    title: "没有可显示的教学楼",
                    message: "这个校区在当前类别下没有教室，换个校区或把类别切回「" + ClassroomShared.allCategory + "」试试。"
                )
            } else {
                ForEach(shownBuildings) { item in
                    ClassroomBuildingCard(
                        summary: item,
                        isExpanded: focusBuildingId == item.buildingId,
                        weekday: weekday,
                        periodsLabel: periodText,
                        week: week,
                        category: category,
                        courses: courses,
                        onToggle: {
                            if focusBuildingId == item.buildingId {
                                focusBuildingId = ""
                            } else {
                                focusBuildingId = item.buildingId
                            }
                        }
                    )
                }
            }
        }
    }

    private var footNote: some View {
        Text("提示：空闲教室按「这一周这几节没有排课」推算，不含临时调课、考试占用与实验轮次；找自习室时优先看同一栋楼里连续多节空闲的教室。")
            .font(.system(size: 10))
            .foregroundColor(.secondary)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, 4)
    }

    // MARK: - Building card

    private func periodButton(_ item: Int) -> some View {
        let active: Bool = activePeriods.contains(item)
        return Button(action: { togglePeriod(item) }) {
            Text(String(item))
                .font(.system(size: 12, weight: active ? .semibold : .regular))
                .foregroundColor(active ? Color.white : Color.primary)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 8)
                .background(active ? Color.ptuPurple : AppTheme.subtle)
                .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    // MARK: - Small pieces

    private func filterHeader(_ text: String) -> some View {
        return Text(text)
            .font(.system(size: 11, weight: .semibold))
            .foregroundColor(.secondary)
    }

    private func chipText(_ text: String, active: Bool, tint: Color) -> some View {
        return Text(text)
            .font(.system(size: 11, weight: active ? .semibold : .regular))
            .foregroundColor(active ? Color.white : Color.primary)
            .padding(.horizontal, 10)
            .padding(.vertical, 6)
            .background(active ? tint : AppTheme.subtle)
            .clipShape(Capsule())
    }

    // MARK: - Actions

    private func stepWeek(_ delta: Int) {
        let next: Int = week + delta
        week = min(max(next, 1), maxWeeks)
    }

    private func togglePeriod(_ item: Int) {
        var list: [Int] = selectedPeriods
        if let index: Int = list.firstIndex(of: item) {
            list.remove(at: index)
        } else {
            list.append(item)
        }
        list.sort()
        selectedPeriods = list
        focusBuildingId = ""
    }

    private func prepare() {
        let camps: [String] = campusList
        if !didPrepare {
            didPrepare = true
            campus = camps.first ?? campus
            category = ClassroomShared.allCategory
            let current: Int = store.currentWeek
            week = min(max(current, 1), maxWeeks)
            let today: Int = store.todayWeekday
            weekday = min(max(today, 1), 7)
            return
        }
        if campus.isEmpty {
            campus = camps.first ?? ""
        }
        if category.isEmpty {
            category = ClassroomShared.allCategory
        }
    }
}

// MARK: - 一栋教学楼（点开显示这栋楼的空闲教室）

private struct ClassroomBuildingCard: View {
    let summary: ClassroomBuildingSummary
    let isExpanded: Bool
    let weekday: Int
    let periodsLabel: String
    let week: Int
    let category: String
    let courses: [Course]
    let onToggle: () -> Void

    private var rooms: [ClassroomRoom] {
        if !isExpanded {
            return []
        }
        let list: [ClassroomRoom] = ClassroomEngine.freeRooms(
            campus: summary.campus,
            buildingId: summary.buildingId,
            category: category,
            weekday: weekday,
            periods: [],
            week: week,
            courses: courses
        )
        return list
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            headerButton
            if isExpanded {
                if rooms.isEmpty {
                    Text("这个时间段这栋楼没有空闲教室。")
                        .font(.system(size: 11))
                        .foregroundColor(.secondary)
                        .padding(.vertical, 4)
                } else {
                    roomGrid(rooms)
                }
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.card)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private var headerButton: some View {
        Button(action: onToggle) {
            HStack(spacing: 8) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(summary.name)
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundColor(.primary)
                    Text(String(summary.freeCount) + " / " + String(summary.totalRooms) + " 间空闲 · " + periodsLabel)
                        .font(.system(size: 11))
                        .foregroundColor(.secondary)
                }
                Spacer(minLength: 0)
                Image(systemName: isExpanded ? "chevron.up" : "chevron.down")
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundColor(.secondary)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func roomGrid(_ list: [ClassroomRoom]) -> some View {
        let columns: [GridItem] = [
            GridItem(.flexible(), spacing: 6),
            GridItem(.flexible(), spacing: 6),
            GridItem(.flexible(), spacing: 6)
        ]
        return LazyVGrid(columns: columns, spacing: 6) {
            ForEach(list) { room in
                Text(room.name)
                    .font(.system(size: 11, weight: .medium))
                    .foregroundColor(.ptuPurple)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 7)
                    .background(Color.ptuPurple.opacity(0.1))
                    .clipShape(RoundedRectangle(cornerRadius: 7, style: .continuous))
            }
        }
    }
}
