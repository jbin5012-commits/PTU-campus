import SwiftUI

struct StudyView: View {
    @EnvironmentObject var store: AppStore
    @State private var filter: StudyFilter = .todo
    @State private var showAddAssignment = false
    @State private var showAddExam = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Picker("学习筛选", selection: $filter) {
                    ForEach(StudyFilter.allCases) { item in
                        Text(item.rawValue).tag(item)
                    }
                }
                .pickerStyle(.segmented)
                .padding(.top, 4)

                if let notice = store.notice {
                    NoticeBanner(text: notice) { store.notice = nil }
                }

                content
            }
            .padding(.horizontal, 16)
            .padding(.top, 8)
            .padding(.bottom, 26)
        }
        .background(AppTheme.pageBackground.ignoresSafeArea())
        .navigationTitle("学习")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                Menu {
                    Button { showAddAssignment = true } label: { Label("添加作业", systemImage: "square.and.pencil") }
                    Button { showAddExam = true } label: { Label("添加考试", systemImage: "graduationcap") }
                } label: {
                    Image(systemName: "plus.circle.fill")
                        .font(.title3)
                }
                .accessibilityLabel("添加作业或考试")
            }
        }
        .sheet(isPresented: $showAddAssignment) { AddAssignmentSheet().environmentObject(store) }
        .sheet(isPresented: $showAddExam) { AddExamSheet().environmentObject(store) }
    }

    @ViewBuilder
    private var content: some View {
        switch filter {
        case .todo: todoList
        case .assignments: assignmentList
        case .exams: examList
        }
    }

    private var todoList: some View {
        let items = store.todoItems
        return VStack(alignment: .leading, spacing: 10) {
            if items.isEmpty {
                EmptyStateView(icon: "checkmark.seal.fill", title: "待办已清空",
                               message: "还没有未完成的作业或考试。点击右上角「+」手动添加。")
            } else {
                Text("未完成 · \(items.count) 项")
                    .font(.subheadline)
                    .foregroundColor(.secondary)
                ForEach(items) { item in
                    TodoCard(item: item)
                }
            }
        }
    }

    private var assignmentList: some View {
        let sorted = store.data.assignments.sorted { lhs, rhs in
            if lhs.submitted != rhs.submitted { return !lhs.submitted }
            return lhs.dueAt < rhs.dueAt
        }
        return VStack(alignment: .leading, spacing: 10) {
            if sorted.isEmpty {
                EmptyStateView(icon: "doc.text.magnifyingglass", title: "还没有作业",
                               message: "手动记录作业后，可在到期前收到本地提醒。")
            } else {
                Text("共 \(sorted.count) 项 · 未交 \(store.pendingAssignmentsCount) 项")
                    .font(.subheadline)
                    .foregroundColor(.secondary)
                ForEach(sorted) { assignment in
                    AssignmentCard(assignment: assignment)
                }
            }
        }
    }

    private var examList: some View {
        let sorted = store.data.exams.sorted { lhs, rhs in
            let l = lhs.startDate ?? .distantFuture
            let r = rhs.startDate ?? .distantFuture
            return l < r
        }
        return VStack(alignment: .leading, spacing: 10) {
            if sorted.isEmpty {
                EmptyStateView(icon: "graduationcap.fill", title: "还没有考试安排",
                               message: "添加考试日期与时间后，可在开考前收到本地提醒。")
            } else {
                Text("共 \(sorted.count) 场考试")
                    .font(.subheadline)
                    .foregroundColor(.secondary)
                ForEach(sorted) { exam in
                    ExamCard(exam: exam)
                }
            }
        }
    }
}

struct TodoCard: View {
    @EnvironmentObject var store: AppStore
    let item: TodoItem

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            if item.isExam {
                Image(systemName: "graduationcap.fill")
                    .font(.title3)
                    .foregroundColor(.ptuPurple)
                    .frame(width: 26)
            } else {
                Button {
                    store.toggleAssignment(id: item.refID)
                } label: {
                    Image(systemName: "circle")
                        .font(.title3)
                        .foregroundColor(.ptuOrange)
                        .frame(width: 26)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("标记为已完成")
            }
            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 6) {
                    Pill(text: item.isExam ? "考试" : "作业", color: item.isExam ? .ptuPurple : .ptuOrange)
                    Text(item.source.isEmpty ? "手动" : item.source)
                        .font(.caption)
                        .foregroundColor(.secondary)
                }
                Text(item.title)
                    .font(.subheadline.weight(.semibold))
                Text(item.subtitle)
                    .font(.caption)
                    .foregroundColor(.secondary)
                    .lineLimit(1)
            }
            Spacer(minLength: 4)
            VStack(alignment: .trailing, spacing: 3) {
                Text(store.countdown(to: item.due))
                    .font(.caption.weight(.semibold))
                    .foregroundColor(countdownColor)
                Text(Fmt.short(item.due))
                    .font(.caption2)
                    .foregroundColor(.secondary)
                    .multilineTextAlignment(.trailing)
            }
        }
        .card(padding: 12)
    }

    private var countdownColor: Color {
        guard let due = item.due else { return .secondary }
        return due < Date() ? .ptuRed : .ptuBlue
    }
}

struct AssignmentCard: View {
    @EnvironmentObject var store: AppStore
    let assignment: Assignment
    @State private var confirmDelete = false

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            Button {
                store.toggleAssignment(id: assignment.id)
            } label: {
                Image(systemName: assignment.submitted ? "checkmark.circle.fill" : "circle")
                    .font(.title3)
                    .foregroundColor(assignment.submitted ? .ptuGreen : .ptuOrange)
                    .frame(width: 26)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(assignment.submitted ? "标记为未完成" : "标记为已完成")

            VStack(alignment: .leading, spacing: 4) {
                Text(assignment.title)
                    .font(.subheadline.weight(.semibold))
                    .strikethrough(assignment.submitted)
                    .foregroundColor(assignment.submitted ? .secondary : .primary)
                Text("\(assignment.subject) · \(assignment.source.isEmpty ? "手动" : assignment.source)")
                    .font(.caption)
                    .foregroundColor(.secondary)
                    .lineLimit(1)
                HStack(spacing: 6) {
                    Text("截止 \(Fmt.short(assignment.dueDate))")
                        .font(.caption)
                        .foregroundColor(.secondary)
                    if !assignment.submitted {
                        Text("· \(store.countdown(to: assignment.dueDate))")
                            .font(.caption.weight(.medium))
                            .foregroundColor(isOverdue ? .ptuRed : .ptuBlue)
                    }
                }
            }
            Spacer(minLength: 2)
            Button(role: .destructive) {
                confirmDelete = true
            } label: {
                Image(systemName: "trash")
                    .font(.footnote)
                    .foregroundColor(.ptuRed)
                    .padding(8)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("删除作业")
        }
        .card(padding: 12)
        .alert("删除这项作业？", isPresented: $confirmDelete) {
            Button("删除", role: .destructive) { store.deleteAssignment(id: assignment.id) }
            Button("取消", role: .cancel) {}
        } message: {
            Text("同时取消它的本地提醒。")
        }
    }

    private var isOverdue: Bool {
        guard let due = assignment.dueDate else { return false }
        return due < Date() && !assignment.submitted
    }
}

struct ExamCard: View {
    @EnvironmentObject var store: AppStore
    let exam: Exam
    @State private var confirmDelete = false

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top, spacing: 12) {
                Image(systemName: "graduationcap.fill")
                    .font(.title3)
                    .foregroundColor(.ptuPurple)
                    .frame(width: 26)
                VStack(alignment: .leading, spacing: 4) {
                    Text(exam.name)
                        .font(.subheadline.weight(.semibold))
                    Text("\(exam.date) \(exam.start)–\(exam.end)")
                        .font(.caption)
                        .foregroundColor(.secondary)
                    let place = [exam.room, exam.seat.isEmpty ? "" : "座位 \(exam.seat)"].filter { !$0.isEmpty }.joined(separator: " · ")
                    if !place.isEmpty {
                        Text(place)
                            .font(.caption)
                            .foregroundColor(.secondary)
                    }
                }
                Spacer(minLength: 2)
                Button(role: .destructive) {
                    confirmDelete = true
                } label: {
                    Image(systemName: "trash")
                        .font(.footnote)
                        .foregroundColor(.ptuRed)
                        .padding(8)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("删除考试")
            }
            HStack(spacing: 6) {
                Pill(text: exam.method.isEmpty ? "考试" : exam.method, color: .ptuPurple)
                Pill(text: exam.campus, color: .ptuBlue)
                Spacer()
                Text(store.countdown(to: exam.startDate))
                    .font(.caption.weight(.semibold))
                    .foregroundColor(.ptuBlue)
            }
        }
        .card(padding: 12)
        .alert("删除这场考试？", isPresented: $confirmDelete) {
            Button("删除", role: .destructive) { store.deleteExam(id: exam.id) }
            Button("取消", role: .cancel) {}
        } message: {
            Text("「\(exam.name)」及其本地提醒将被移除。")
        }
    }
}

struct AddAssignmentSheet: View {
    @EnvironmentObject var store: AppStore
    @Environment(\.dismiss) private var dismiss

    @State private var title = ""
    @State private var subject = ""
    @State private var due = Date().addingTimeInterval(86_400)
    @State private var source = "手动"
    @State private var errorText = ""

    private let sources = ["手动", "学习通", "智慧树", "教务"]

    var body: some View {
        NavigationStack {
            Form {
                Section("作业内容") {
                    TextField("标题（必填）", text: $title)
                    TextField("课程 / 科目", text: $subject)
                }
                Section("截止与来源") {
                    DatePicker("截止时间", selection: $due, displayedComponents: [.date, .hourAndMinute])
                    Picker("来源", selection: $source) {
                        ForEach(sources, id: \.self) { Text($0).tag($0) }
                    }
                }
                Section {
                    Text("保存后会在截止前 \(store.data.assignmentLeadMinutes) 分钟请求本地通知提醒；可到「我的」调整提前量或关闭。")
                        .font(.footnote)
                        .foregroundColor(.secondary)
                    if !errorText.isEmpty {
                        Text(errorText)
                            .font(.footnote)
                            .foregroundColor(.ptuRed)
                    }
                }
            }
            .navigationTitle("添加作业")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        if store.addAssignment(title: title, subject: subject, due: due, source: source) == nil {
                            errorText = "请填写作业标题"
                        } else {
                            dismiss()
                        }
                    }
                }
            }
        }
    }
}

struct AddExamSheet: View {
    @EnvironmentObject var store: AppStore
    @Environment(\.dismiss) private var dismiss

    @State private var name = ""
    @State private var date = Date().addingTimeInterval(86_400 * 3)
    @State private var startTime = Date().addingTimeInterval(86_400 * 3)
    @State private var endTime = Date().addingTimeInterval(86_400 * 3 + 7_200)
    @State private var room = ""
    @State private var seat = ""
    @State private var method = "闭卷"
    @State private var teacher = ""
    @State private var errorText = ""

    private let methods = ["闭卷", "开卷", "机考", "其他"]

    var body: some View {
        NavigationStack {
            Form {
                Section("考试信息") {
                    TextField("考试名称（必填）", text: $name)
                    TextField("考场", text: $room)
                    TextField("座位号", text: $seat)
                }
                Section("时间") {
                    DatePicker("考试日期", selection: $date, displayedComponents: .date)
                    DatePicker("开始时间", selection: $startTime, displayedComponents: .hourAndMinute)
                    DatePicker("结束时间", selection: $endTime, displayedComponents: .hourAndMinute)
                }
                Section("其他") {
                    Picker("考试方式", selection: $method) {
                        ForEach(methods, id: \.self) { Text($0).tag($0) }
                    }
                    TextField("教师", text: $teacher)
                }
                Section {
                    Text("保存后会在开考前 \(store.data.examLeadMinutes) 分钟请求本地通知提醒。")
                        .font(.footnote)
                        .foregroundColor(.secondary)
                    if !errorText.isEmpty {
                        Text(errorText)
                            .font(.footnote)
                            .foregroundColor(.ptuRed)
                    }
                }
            }
            .navigationTitle("添加考试")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") { save() }
                }
            }
        }
    }

    private func save() {
        let trimmedName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedName.isEmpty else {
            errorText = "请填写考试名称"
            return
        }
        let start = Fmt.clockString(startTime)
        let end = Fmt.clockString(endTime)
        guard start < end else {
            errorText = "结束时间应晚于开始时间"
            return
        }
        let created = store.addExam(name: trimmedName, date: Fmt.dayString(date), start: start, end: end,
                                    room: room, seat: seat, method: method, teacher: teacher)
        if created == nil {
            errorText = "请检查考试名称与时间"
        } else {
            dismiss()
        }
    }
}
