//
//  JwSections.swift
//  PTUCampus
//
//  JwView 的三个 Tab 主体：成绩 / 考试 / 课表。
//
//  拆成独立 struct 的理由：每个部分都要 @ObservedObject 订阅同一个 service，
//  拆开后 body 更小、SwiftUI 的 diff 更稳；也避免 JwView.body 超过编译器类型检查预算。
//

import SwiftUI

// MARK: - 成绩

struct JwGradesSection: View {

    @ObservedObject var service: JwService

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if service.isLoading && service.grades.isEmpty {
                ServiceLoadingView(message: "正在查询成绩…")
            } else if service.grades.isEmpty {
                emptyCard
            } else {
                summaryCard
                courseList
            }

            FeaturePrimaryButton(
                title: "查询本学期成绩",
                icon: "magnifyingglass",
                color: .ptuBlue,
                enabled: !service.isLoading
            ) {
                Task { await service.loadGrades() }
            }
        }
    }

    private var emptyCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(service.gradesUpdatedAt == nil ? "还没有成绩数据" : "该学期暂无成绩，或成绩尚未公布")
                .font(.subheadline.weight(.semibold))
            Text("点下方「查询本学期成绩」从教务拉取。成绩会缓存到本机，下次打开直接显示。")
                .font(.footnote)
                .foregroundColor(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.card)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
    }

    private var summaryCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("\(service.semester.label) · 共 \(service.gradeSummary.count) 门")
                .font(.subheadline.weight(.semibold))
            HStack(spacing: 0) {
                summaryCell("加权均分", service.gradeSummary.weightedAverageText, .ptuBlue)
                summaryCell("总绩点", service.gradeSummary.gpaText, .ptuPurple)
                summaryCell("及格", "\(service.gradeSummary.passed) / \(service.gradeSummary.count)", .ptuGreen)
                summaryCell("学分", service.gradeSummary.creditsText, .primary)
            }
            Text("更新：\(JwFormat.relativeTime(service.gradesUpdatedAt))")
                .font(.caption2)
                .foregroundColor(.secondary)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.card)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
    }

    private func summaryCell(_ title: String, _ value: String, _ color: Color) -> some View {
        VStack(spacing: 2) {
            Text(value)
                .font(.subheadline.weight(.bold))
                .foregroundColor(color)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
            Text(title)
                .font(.caption2)
                .foregroundColor(.secondary)
        }
        .frame(maxWidth: .infinity)
    }

    private var courseList: some View {
        VStack(alignment: .leading, spacing: 8) {
            FeatureSectionTitle(text: "课程成绩", accessory: "\(service.grades.count) 门")
            VStack(spacing: 0) {
                ForEach(Array(service.grades.enumerated()), id: \.element.id) { index, grade in
                    gradeRow(grade)
                    if index < service.grades.count - 1 {
                        Divider().padding(.leading, 12)
                    }
                }
            }
            .background(AppTheme.card)
            .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        }
    }

    private func gradeRow(_ grade: JwGrade) -> some View {
        HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 3) {
                Text(grade.name)
                    .font(.subheadline.weight(.medium))
                    .lineLimit(2)
                HStack(spacing: 6) {
                    if !grade.credit.isEmpty {
                        metaPill("\(grade.credit) 学分")
                    }
                    if !grade.gpa.isEmpty {
                        metaPill("绩点 \(grade.gpa)")
                    }
                    if !grade.category.isEmpty {
                        metaPill(grade.category)
                    }
                }
            }
            Spacer(minLength: 0)
            Text(grade.scoreText)
                .font(.headline)
                .foregroundColor(scoreColor(grade))
                .frame(minWidth: 44, alignment: .trailing)
        }
        .padding(12)
    }

    private func metaPill(_ text: String) -> some View {
        Text(text)
            .font(.system(size: 10))
            .foregroundColor(.secondary)
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .background(AppTheme.subtle)
            .clipShape(Capsule())
    }

    private func scoreColor(_ grade: JwGrade) -> Color {
        guard let passed = grade.passed else { return .primary }
        return passed ? .ptuGreen : .ptuRed
    }
}

// MARK: - 考试

struct JwExamsSection: View {

    @ObservedObject var service: JwService

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if service.isLoading && service.exams.isEmpty {
                ServiceLoadingView(message: "正在查询考试…")
            } else if service.exams.isEmpty {
                emptyCard
            } else {
                let upcoming = service.upcomingExams
                let past = service.pastExams
                if !upcoming.isEmpty {
                    FeatureSectionTitle(text: "待考", accessory: "\(upcoming.count) 场")
                    listCard(upcoming)
                }
                if !past.isEmpty {
                    FeatureSectionTitle(text: "已结束", accessory: "\(past.count) 场")
                    listCard(past)
                }
            }

            FeaturePrimaryButton(
                title: "查询本学期考试",
                icon: "calendar.badge.clock",
                color: .ptuBlue,
                enabled: !service.isLoading
            ) {
                Task { await service.loadExams() }
            }
        }
    }

    private var emptyCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(service.examsUpdatedAt == nil ? "还没有考试安排" : "该学期暂无考试安排")
                .font(.subheadline.weight(.semibold))
            Text("考试时间、考场、座位以教务系统为准。点下方按钮从教务同步；"
                 + "同步后的考试可以在考试页参与开考前提醒。")
                .font(.footnote)
                .foregroundColor(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.card)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
    }

    private func listCard(_ rows: [JwExam]) -> some View {
        VStack(spacing: 0) {
            ForEach(Array(rows.enumerated()), id: \.element.id) { index, exam in
                examRow(exam)
                if index < rows.count - 1 {
                    Divider().padding(.leading, 12)
                }
            }
        }
        .background(AppTheme.card)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
    }

    private func examRow(_ exam: JwExam) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text(exam.name)
                    .font(.subheadline.weight(.semibold))
                    .lineLimit(2)
                Spacer(minLength: 0)
                if !exam.method.isEmpty {
                    Text(exam.method)
                        .font(.system(size: 10))
                        .foregroundColor(.ptuBlue)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(Color.ptuBlue.opacity(0.12))
                        .clipShape(Capsule())
                }
            }
            Text(exam.timeText)
                .font(.caption)
                .foregroundColor(.secondary)
            HStack(spacing: 10) {
                if !exam.room.isEmpty {
                    labelValue("考场", exam.room)
                }
                if !exam.seat.isEmpty {
                    labelValue("座位", exam.seat)
                }
                if !exam.campus.isEmpty {
                    labelValue("校区", exam.campus)
                }
            }
            if !exam.teacher.isEmpty {
                labelValue("监考", exam.teacher)
            }
        }
        .padding(12)
    }

    private func labelValue(_ label: String, _ value: String) -> some View {
        HStack(spacing: 3) {
            Text(label)
                .font(.system(size: 10))
                .foregroundColor(.secondary)
            Text(value)
                .font(.system(size: 11))
                .foregroundColor(.primary)
                .lineLimit(1)
        }
    }
}

// MARK: - 课表

struct JwTimetableSection: View {

    @ObservedObject var service: JwService
    @State private var showPractice: Bool = false

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if service.timetable.isEmpty && !service.isLoading {
                emptyCard
            } else if service.timetable.isEmpty && service.isLoading {
                ServiceLoadingView(message: "正在抓取课表…")
            } else {
                summaryCard
                groupedList
                if !service.timetable.practice.isEmpty {
                    practiceCard
                }
            }

            HStack(spacing: 10) {
                Button {
                    Task { await service.loadTimetable(importAfterFetch: false) }
                } label: {
                    Text("抓取课表")
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 11)
                        .background(AppTheme.subtle)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(.plain)
                .disabled(service.isLoading)

                FeaturePrimaryButton(
                    title: service.isLoading ? "处理中…" : "同步并导入课表",
                    icon: "square.and.arrow.down",
                    color: .ptuBlue,
                    enabled: !service.isLoading
                ) {
                    Task { await service.loadTimetable(importAfterFetch: true) }
                }
            }
        }
    }

    private var emptyCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("还没有抓取课表")
                .font(.subheadline.weight(.semibold))
            Text("从教务抓取本学期的课表，按周次/星期/节次写进本地课程表。"
                 + "支持单双周与连续周段，散周会拆成多段；实践课/网络课没有固定节次，只列清单。")
                .font(.footnote)
                .foregroundColor(.secondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.card)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
    }

    private var summaryCard: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("\(service.semester.label)")
                .font(.subheadline.weight(.semibold))
            Text("\(service.timetable.courses.count) 个课表条目"
                 + (service.timetable.dropped > 0 ? " · \(service.timetable.dropped) 条无法解析已跳过" : "")
                 + (service.practiceCount > 0 ? " · \(service.practiceCount) 门实践课" : ""))
                .font(.footnote)
                .foregroundColor(.secondary)
            if !service.lastImportMessage.isEmpty {
                Text(service.lastImportMessage)
                    .font(.caption)
                    .foregroundColor(.ptuGreen)
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppTheme.card)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
    }

    private var groupedList: some View {
        VStack(alignment: .leading, spacing: 8) {
            ForEach(JwBridge.groupCoursesByWeekday(service.timetable.courses), id: \.weekday) { group in
                if !group.rows.isEmpty {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(JwFormat.weekday(group.weekday))
                            .font(.caption.weight(.semibold))
                            .foregroundColor(.secondary)
                            .padding(.leading, 4)
                        VStack(spacing: 0) {
                            ForEach(Array(group.rows.enumerated()), id: \.offset) { index, row in
                                courseRow(row)
                                if index < group.rows.count - 1 {
                                    Divider().padding(.leading, 12)
                                }
                            }
                        }
                        .background(AppTheme.card)
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                }
            }
        }
    }

    private func courseRow(_ row: JwCourseRowKt) -> some View {
        HStack(alignment: .top, spacing: 10) {
            VStack(spacing: 2) {
                Text("\(row.startPeriod)")
                    .font(.caption.weight(.bold))
                    .foregroundColor(.ptuBlue)
                Text("\(row.endPeriod)")
                    .font(.system(size: 9))
                    .foregroundColor(.secondary)
            }
            .frame(width: 22)

            VStack(alignment: .leading, spacing: 3) {
                Text(row.name)
                    .font(.subheadline.weight(.medium))
                    .lineLimit(2)
                HStack(spacing: 8) {
                    if !row.room.isEmpty {
                        meta(row.room)
                    }
                    if !row.teacher.isEmpty {
                        meta(row.teacher)
                    }
                    meta(JwBridge.weeksLabel(row))
                }
            }
            Spacer(minLength: 0)
        }
        .padding(12)
    }

    private func meta(_ text: String) -> some View {
        Text(text)
            .font(.system(size: 10))
            .foregroundColor(.secondary)
            .lineLimit(1)
    }

    private var practiceCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            Button {
                showPractice.toggle()
            } label: {
                HStack(spacing: 8) {
                    FeatureSectionTitle(
                        text: "实践课 / 网络课",
                        accessory: "\(service.timetable.practice.count) 门 · 不进周课表"
                    )
                    Image(systemName: showPractice ? "chevron.up" : "chevron.down")
                        .font(.caption)
                        .foregroundColor(.secondary)
                }
            }
            .buttonStyle(.plain)

            if showPractice {
                VStack(spacing: 0) {
                    ForEach(Array(service.timetable.practice.enumerated()), id: \.offset) { index, row in
                        HStack(alignment: .top, spacing: 8) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(row.name)
                                    .font(.subheadline)
                                    .lineLimit(2)
                                Text([row.teacher, row.weeks, row.campus]
                                        .filter { !$0.isEmpty }
                                        .joined(separator: " · "))
                                    .font(.caption2)
                                    .foregroundColor(.secondary)
                            }
                            Spacer(minLength: 0)
                            if !row.credit.isEmpty {
                                Text("\(row.credit) 学分")
                                    .font(.caption2)
                                    .foregroundColor(.secondary)
                            }
                        }
                        .padding(12)
                        if index < service.timetable.practice.count - 1 {
                            Divider().padding(.leading, 12)
                        }
                    }
                }
                .background(AppTheme.card)
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
        }
    }
}
