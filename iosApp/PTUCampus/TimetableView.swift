import SwiftUI
import UIKit

struct TimetableView: View {
    @EnvironmentObject var store: AppStore
    @State private var selectedWeek = 0
    @State private var showImport = false
    @State private var showAdd = false
    @State private var detailCourse: Course?

    private var week: Int {
        let w = selectedWeek == 0 ? store.currentWeek : selectedWeek
        return min(max(w, 1), max(store.data.totalWeeks, 1))
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                weekBar
                if store.data.courses.isEmpty {
                    EmptyStateView(icon: "calendar.badge.plus", title: "课表还是空的",
                                   message: "点击右上角「+」添加课程，或导入教务 JSON / CSV 课表。")
                } else {
                    timetable
                    offWeekSection
                    allCoursesSection
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .padding(.bottom, 24)
        }
        .background(AppTheme.pageBackground.ignoresSafeArea())
        .navigationTitle("课表")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                Menu {
                    Button { showAdd = true } label: { Label("手动添加课程", systemImage: "plus") }
                    Button { showImport = true } label: { Label("导入 JSON / CSV", systemImage: "square.and.arrow.down") }
                } label: {
                    Image(systemName: "plus.circle.fill")
                        .font(.title3)
                }
                .accessibilityLabel("添加或导入课程")
            }
        }
        .onAppear {
            if selectedWeek == 0 { selectedWeek = store.currentWeek }
        }
        .sheet(isPresented: $showAdd) { AddCourseSheet().environmentObject(store) }
        .sheet(isPresented: $showImport) { TimetableImportSheet().environmentObject(store) }
        .sheet(item: $detailCourse) { course in
            CourseDetailSheet(course: course).environmentObject(store)
        }
    }

    private var weekBar: some View {
        HStack(spacing: 14) {
            Button {
                selectedWeek = max(1, week - 1)
            } label: {
                Image(systemName: "chevron.left")
                    .font(.headline)
                    .frame(width: 38, height: 38)
                    .background(AppTheme.card)
                    .clipShape(Circle())
            }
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
                VStack(spacing: 2) {
                    HStack(spacing: 4) {
                        Text("第 \(week) 周")
                            .font(.title3.bold())
                        Image(systemName: "chevron.down")
                            .font(.caption.weight(.semibold))
                    }
                    Text(week == store.currentWeek ? "本周" : "点击切换周次")
                        .font(.caption)
                        .foregroundColor(.secondary)
                }
                .frame(maxWidth: .infinity)
            }
            .buttonStyle(.plain)

            Button {
                selectedWeek = min(max(store.data.totalWeeks, 1), week + 1)
            } label: {
                Image(systemName: "chevron.right")
                    .font(.headline)
                    .frame(width: 38, height: 38)
                    .background(AppTheme.card)
                    .clipShape(Circle())
            }
            .disabled(week >= max(store.data.totalWeeks, 1))
            .accessibilityLabel("下一周")
        }
        .overlay(alignment: .topTrailing) {
            if week != store.currentWeek {
                Button("回到本周") { selectedWeek = store.currentWeek }
                    .font(.caption.weight(.medium))
                    .padding(.top, 42)
            }
        }
        .padding(.top, 4)
    }

    private var activeCourses: [Course] { store.courses(in: week) }

    private var timetable: some View {
        let maxPeriod = max(8, activeCourses.map { $0.endPeriod }.max() ?? 8)
        return VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .firstTextBaseline) {
                Text("周视图")
                    .font(.headline)
                Text("\(store.data.semesterName) · \(activeCourses.count) 节安排")
                    .font(.caption)
                    .foregroundColor(.secondary)
                    .lineLimit(1)
                Spacer()
            }
            ScrollView(.horizontal, showsIndicators: true) {
                Grid(horizontalSpacing: 4, verticalSpacing: 6) {
                    GridRow {
                        Text("节")
                            .font(.caption2)
                            .foregroundColor(.secondary)
                            .frame(width: 26)
                        ForEach(1...7, id: \.self) { day in
                            VStack(spacing: 2) {
                                Text(shortWeekday(day))
                                    .font(.caption.weight(.semibold))
                                Text(day == store.todayWeekday && week == store.currentWeek ? "今天" : " ")
                                    .font(.system(size: 9, weight: .medium))
                                    .foregroundColor(.ptuBlue)
                            }
                            .frame(width: 88)
                        }
                    }
                    Divider().gridCellColumns(8)
                    ForEach(1...maxPeriod, id: \.self) { period in
                        GridRow {
                            Text("\(period)")
                                .font(.caption.weight(.semibold))
                                .foregroundColor(.secondary)
                                .frame(width: 26)
                            ForEach(1...7, id: \.self) { day in
                                let cells = activeCourses.filter { $0.weekday == day && $0.startPeriod == period }
                                VStack(spacing: 3) {
                                    ForEach(cells) { course in
                                        Button {
                                            detailCourse = course
                                        } label: {
                                            CourseGridCell(course: course)
                                        }
                                        .buttonStyle(.plain)
                                    }
                                }
                                .frame(minWidth: 88, maxWidth: 88, minHeight: 46, alignment: .topLeading)
                            }
                        }
                    }
                }
                .padding(10)
            }
            .background(AppTheme.card)
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            Text("表格按起始节次展示；点击课程可查看完整周次、节次与实验信息。")
                .font(.caption)
                .foregroundColor(.secondary)
        }
    }

    private var offWeekSection: some View {
        let off = store.data.courses.filter { !$0.isActive(in: week) }
        return Group {
            if !off.isEmpty {
                VStack(alignment: .leading, spacing: 8) {
                    Text("本周不上 · \(off.count) 门")
                        .font(.headline)
                    ForEach(off) { course in
                        Button { detailCourse = course } label: {
                            CourseListRow(course: course, active: false)
                        }
                        .buttonStyle(.plain)
                        if course.id != off.last?.id { Divider() }
                    }
                }
                .card(padding: 14)
            }
        }
    }

    private var allCoursesSection: some View {
        let sorted = store.data.courses.sorted {
            ($0.weekday, $0.startPeriod, $0.name) < ($1.weekday, $1.startPeriod, $1.name)
        }
        return VStack(alignment: .leading, spacing: 8) {
            Text("全部课程 · \(sorted.count) 门")
                .font(.headline)
            ForEach(sorted) { course in
                Button { detailCourse = course } label: {
                    CourseListRow(course: course, active: course.isActive(in: week))
                }
                .buttonStyle(.plain)
                if course.id != sorted.last?.id { Divider() }
            }
        }
        .card(padding: 14)
    }
}

private func shortWeekday(_ value: Int) -> String {
    let names = ["", "一", "二", "三", "四", "五", "六", "日"]
    return names.indices.contains(value) ? names[value] : "?"
}

private func periodRange(_ course: Course) -> String {
    course.startPeriod == course.endPeriod
        ? "第\(course.startPeriod)节"
        : "第\(course.startPeriod)-\(course.endPeriod)节"
}

struct CourseGridCell: View {
    let course: Course

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(course.name)
                .font(.system(size: 11, weight: .semibold))
                .foregroundColor(.white)
                .lineLimit(2)
                .multilineTextAlignment(.leading)
            if !course.room.isEmpty {
                Text(course.room)
                    .font(.system(size: 9))
                    .foregroundColor(.white.opacity(0.9))
                    .lineLimit(1)
            }
        }
        .padding(5)
        .frame(maxWidth: .infinity, minHeight: 46, alignment: .topLeading)
        .background(AppTheme.courseColor(course.colorIndex))
        .clipShape(RoundedRectangle(cornerRadius: 7, style: .continuous))
    }
}

struct CourseListRow: View {
    let course: Course
    let active: Bool

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            RoundedRectangle(cornerRadius: 3, style: .continuous)
                .fill(AppTheme.courseColor(course.colorIndex).opacity(active ? 1 : 0.4))
                .frame(width: 4, height: 44)
            VStack(alignment: .leading, spacing: 5) {
                HStack(spacing: 6) {
                    Text(course.name)
                        .font(.subheadline.weight(.semibold))
                        .lineLimit(1)
                    if course.isLab {
                        Pill(text: "实验", color: .ptuPurple)
                    }
                    if !active {
                        Pill(text: "非本周", color: .secondary)
                    }
                }
                Text("\(weekdayName(course.weekday)) · \(periodRange(course)) · \(course.weeksLabel)")
                    .font(.caption)
                    .foregroundColor(.secondary)
                    .lineLimit(2)
                if !course.room.isEmpty || !course.teacher.isEmpty {
                    Text([course.room, course.teacher].filter { !$0.isEmpty }.joined(separator: " · "))
                        .font(.caption)
                        .foregroundColor(.secondary)
                        .lineLimit(1)
                }
            }
            Spacer(minLength: 4)
            Image(systemName: "chevron.right")
                .font(.caption)
                .foregroundColor(.secondary)
                .padding(.top, 4)
        }
        .contentShape(Rectangle())
    }
}

struct CourseDetailSheet: View {
    @EnvironmentObject var store: AppStore
    @Environment(\.dismiss) private var dismiss
    let course: Course
    @State private var confirmDelete = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack(spacing: 8) {
                            Pill(text: course.isActive(in: store.currentWeek) ? "本周上课" : "本周不上",
                                 color: course.isActive(in: store.currentWeek) ? .ptuGreen : .secondary)
                            if course.isLab { Pill(text: "实验课", color: .ptuPurple) }
                        }
                        Text(course.name)
                            .font(.title2.bold())
                        Text("\(weekdayName(course.weekday)) · \(periodRange(course))")
                            .font(.subheadline)
                            .foregroundColor(.secondary)
                    }
                    .card()

                    VStack(alignment: .leading, spacing: 10) {
                        InfoRow(label: "教师", value: course.teacher)
                        InfoRow(label: "教室", value: course.room)
                        InfoRow(label: "周次", value: "\(course.weeksLabel)（\(course.parityLabel)）")
                        InfoRow(label: "当前周", value: course.isActive(in: store.currentWeek) ? "正常上课" : "不在上课周次")
                        InfoRow(label: "来源", value: course.source.isEmpty ? "手动" : course.source)
                    }
                    .card()

                    if course.isLab {
                        VStack(alignment: .leading, spacing: 10) {
                            Text("实验信息").font(.headline)
                            InfoRow(label: "实验中心", value: course.labCenter)
                            InfoRow(label: "实验项目", value: course.labProject)
                            InfoRow(label: "分组", value: course.labGroup)
                        }
                        .card()
                    }

                    Button(role: .destructive) {
                        confirmDelete = true
                    } label: {
                        Label("删除这门课程", systemImage: "trash")
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 12)
                            .background(Color.ptuRed.opacity(0.12))
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                }
                .padding(16)
            }
            .background(AppTheme.pageBackground.ignoresSafeArea())
            .navigationTitle("课程详情")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("关闭") { dismiss() }
                }
            }
            .alert("删除这门课程？", isPresented: $confirmDelete) {
                Button("删除", role: .destructive) {
                    store.deleteCourse(id: course.id)
                    dismiss()
                }
                Button("取消", role: .cancel) {}
            } message: {
                Text("「\(course.name)」将从本地课表移除，此操作不可撤销。")
            }
        }
    }
}

struct AddCourseSheet: View {
    @EnvironmentObject var store: AppStore
    @Environment(\.dismiss) private var dismiss

    @State private var name = ""
    @State private var teacher = ""
    @State private var room = ""
    @State private var weekday = 1
    @State private var startPeriod = 1
    @State private var endPeriod = 2
    @State private var weekStart = 1
    @State private var weekEnd = 16
    @State private var parity = "ALL"
    @State private var labCenter = ""
    @State private var labProject = ""
    @State private var labGroup = ""
    @State private var errorText = ""

    var body: some View {
        NavigationStack {
            Form {
                Section("基本信息") {
                    TextField("课程名称（必填）", text: $name)
                    TextField("教师", text: $teacher)
                    TextField("教室", text: $room)
                }
                Section("时间") {
                    Stepper(value: $weekday, in: 1...7) {
                        LabeledStepperRow(label: "星期", value: weekdayName(weekday))
                    }
                    Stepper(value: $startPeriod, in: 1...10) {
                        LabeledStepperRow(label: "开始节次", value: "第\(startPeriod)节")
                    }
                    Stepper(value: $endPeriod, in: 1...10) {
                        LabeledStepperRow(label: "结束节次", value: "第\(endPeriod)节")
                    }
                }
                Section("上课周次") {
                    Stepper(value: $weekStart, in: 1...30) {
                        LabeledStepperRow(label: "起始周", value: "第\(weekStart)周")
                    }
                    Stepper(value: $weekEnd, in: 1...30) {
                        LabeledStepperRow(label: "结束周", value: "第\(weekEnd)周")
                    }
                    Picker("单双周", selection: $parity) {
                        Text("每周").tag("ALL")
                        Text("单周").tag("ODD")
                        Text("双周").tag("EVEN")
                    }
                    .pickerStyle(.segmented)
                }
                Section("实验信息（可选）") {
                    TextField("实验中心", text: $labCenter)
                    TextField("实验项目", text: $labProject)
                    TextField("分组", text: $labGroup)
                }
                if !errorText.isEmpty {
                    Section {
                        Text(errorText)
                            .font(.footnote)
                            .foregroundColor(.ptuRed)
                    }
                }
            }
            .navigationTitle("添加课程")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") { save() }
                }
            }
            .onAppear { weekEnd = max(1, store.data.totalWeeks) }
        }
    }

    private func save() {
        if name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            errorText = "请填写课程名称"
            return
        }
        if endPeriod < startPeriod {
            errorText = "结束节次不能早于开始节次"
            return
        }
        if weekEnd < weekStart {
            errorText = "结束周不能早于起始周"
            return
        }
        let ok = store.addCourse(name: name, teacher: teacher, room: room, weekday: weekday,
                                  startPeriod: startPeriod, endPeriod: endPeriod,
                                  weekStart: weekStart, weekEnd: weekEnd, parity: parity,
                                  labCenter: labCenter, labProject: labProject, labGroup: labGroup)
        if ok { dismiss() } else { errorText = "课程名称无效，未保存" }
    }
}

struct LabeledStepperRow: View {
    let label: String
    let value: String

    var body: some View {
        HStack {
            Text(label)
            Spacer()
            Text(value)
                .foregroundColor(.ptuBlue)
        }
    }
}

struct TimetableImportSheet: View {
    @EnvironmentObject var store: AppStore
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""
    @State private var result: AppStore.TimetableImportResult?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    Text("粘贴 JSON 或 CSV 课表")
                        .font(.headline)
                    Text("支持课程 JSON 数组、{\"courses\":[...]} 以及 CSV / 制表符文本。解析规则与 Android 版共用同一份 Kotlin 代码。")
                        .font(.footnote)
                        .foregroundColor(.secondary)
                    Text("JSON 常用字段：name、weekday、startPeriod、endPeriod、weekStart、weekEnd、parity、weeks、room、teacher、labCenter、labProject、labGroup。")
                        .font(.caption)
                        .foregroundColor(.secondary)
                    ZStack(alignment: .topLeading) {
                        if text.isEmpty {
                            Text("在这粘贴课表内容…")
                                .font(.subheadline)
                                .foregroundColor(.secondary)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 12)
                        }
                        TextEditor(text: $text)
                            .font(.system(.footnote, design: .monospaced))
                            .frame(minHeight: 190)
                            .padding(4)
                            .scrollContentBackground(.hidden)
                    }
                    .background(AppTheme.subtle)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                    Button {
                        if let pasted = UIPasteboard.general.string {
                            text = pasted
                        }
                    } label: {
                        Label("从剪贴板粘贴", systemImage: "doc.on.clipboard")
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 10)
                            .background(AppTheme.card)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    Button {
                        result = store.importTimetable(text)
                    } label: {
                        Text("导入课表")
                            .font(.headline)
                            .foregroundColor(.white)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 13)
                            .background(Color.ptuBlue)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    .disabled(text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)

                    if let result = result {
                        VStack(alignment: .leading, spacing: 6) {
                            Text(result.message)
                                .font(.subheadline.weight(.semibold))
                                .foregroundColor(result.added > 0 ? .ptuGreen : .ptuRed)
                            ForEach(Array(result.errors.prefix(8).enumerated()), id: \.offset) { _, error in
                                Text("· \(error)")
                                    .font(.caption)
                                    .foregroundColor(.secondary)
                            }
                            if result.errors.count > 8 {
                                Text("另有 \(result.errors.count - 8) 条问题未显示，可修正后重新导入。")
                                    .font(.caption)
                                    .foregroundColor(.secondary)
                            }
                            if result.added > 0 && result.errors.isEmpty {
                                Button("完成") { dismiss() }
                                    .font(.subheadline.weight(.semibold))
                                    .padding(.top, 2)
                            }
                        }
                        .card(padding: 12)
                    }
                }
                .padding(16)
            }
            .background(AppTheme.pageBackground.ignoresSafeArea())
            .navigationTitle("导入课表")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("关闭") { dismiss() }
                }
            }
        }
    }
}
