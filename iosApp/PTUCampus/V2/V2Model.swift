import Foundation
import SwiftUI

// MARK: - 节次时间表
//
// 与 Android TimeUtils.PERIOD_TIMES 同一张表，保证两端显示一致。
// 课程只记录起始节次，起止时间由这张表换算得出，不做额外估算。

enum V2Period {
    static let table: [(start: String, end: String)] = [
        ("08:30", "09:15"),
        ("09:20", "10:05"),
        ("10:25", "11:10"),
        ("11:15", "12:00"),
        ("14:30", "15:15"),
        ("15:20", "16:05"),
        ("16:25", "17:10"),
        ("17:15", "18:00"),
        ("19:30", "20:15"),
        ("20:20", "21:05"),
    ]

    static var count: Int { table.count }

    static func start(_ period: Int) -> String {
        guard period >= 1, period <= table.count else { return "" }
        return table[period - 1].start
    }

    static func end(_ period: Int) -> String {
        guard period >= 1, period <= table.count else { return "" }
        return table[period - 1].end
    }

    /// "08:30–10:05"：首节开始到末节结束。
    static func range(from startPeriod: Int, to endPeriod: Int) -> String {
        let s = start(startPeriod)
        let e = end(max(endPeriod, startPeriod))
        if s.isEmpty || e.isEmpty { return "" }
        return "\(s)–\(e)"
    }

    static func label(start: Int, end: Int) -> String {
        start == end ? "第\(start)节" : "第\(start)-\(end)节"
    }

    /// 把 "HH:mm" 与某天拼成 Date。
    static func date(on day: Date, clock: String) -> Date? {
        guard !clock.isEmpty else { return nil }
        let parts = clock.split(separator: ":")
        guard parts.count == 2, let hour = Int(parts[0]), let minute = Int(parts[1]) else { return nil }
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .current
        var components = calendar.dateComponents([.year, .month, .day], from: day)
        components.hour = hour
        components.minute = minute
        components.second = 0
        return calendar.date(from: components)
    }

    /// 午休分隔：第 4 节之后。
    static let noonBreakAfterPeriod = 4
}

// MARK: - 日期与周次

enum V2Date {
    /// 周一 = 1 … 周日 = 7，与 Course.weekday 一致。
    static func weekdayIndex(_ date: Date) -> Int {
        ((Calendar(identifier: .gregorian).component(.weekday, from: date) + 5) % 7) + 1
    }

    static func startOfDay(_ date: Date) -> Date {
        Calendar(identifier: .gregorian).startOfDay(for: date)
    }

    static func adding(days: Int, to date: Date) -> Date {
        Calendar(identifier: .gregorian).date(byAdding: .day, value: days, to: date) ?? date
    }

    static func sameDay(_ lhs: Date, _ rhs: Date) -> Bool {
        Calendar(identifier: .gregorian).isDate(lhs, inSameDayAs: rhs)
    }

    /// "今天" / "明天" / "周二" / "M月d日 周二"：只有确实在次日才标「明天」。
    static func relativeLabel(_ date: Date, now: Date = Date()) -> String {
        let today = startOfDay(now)
        let target = startOfDay(date)
        let diff = Calendar(identifier: .gregorian)
            .dateComponents([.day], from: today, to: target).day ?? 0
        switch diff {
        case 0: return "今天"
        case 1: return "明天"
        case 2: return "后天"
        default:
            let formatter = DateFormatter()
            formatter.locale = Locale(identifier: "zh_CN")
            formatter.dateFormat = diff >= 0 && diff < 7 ? "EEEE" : "M月d日 EEEE"
            return formatter.string(from: date)
        }
    }
}

// MARK: - 一节课

struct V2ClassSlot: Identifiable {
    let course: Course
    let day: Date
    let start: Date
    let end: Date

    var id: String { "\(course.id)-\(Int(day.timeIntervalSince1970))" }

    var timeRange: String { V2Period.range(from: course.startPeriod, to: course.endPeriod) }

    var isOngoing: Bool {
        let now = Date()
        return now >= start && now < end
    }
}

enum V2Schedule {
    /// 某一天的课，按起始节次排序（复用 AppStore 的周次过滤）。
    static func slots(on day: Date, store: AppStore) -> [V2ClassSlot] {
        let weekday = V2Date.weekdayIndex(day)
        let week = store.week(for: day)
        guard week >= 1, week <= store.data.totalWeeks else { return [] }
        return store.courses(on: weekday, in: week).compactMap { course in
            guard let start = V2Period.date(on: day, clock: V2Period.start(course.startPeriod)),
                  let end = V2Period.date(on: day, clock: V2Period.end(max(course.endPeriod, course.startPeriod)))
            else { return nil }
            return V2ClassSlot(course: course, day: day, start: start, end: end)
        }
        .sorted { $0.start < $1.start }
    }

    static func today(store: AppStore) -> [V2ClassSlot] {
        slots(on: Date(), store: store)
    }

    /// 正在进行的一节（按结束时间判断，下课后就算下一节）。
    static func ongoing(store: AppStore, now: Date = Date()) -> V2ClassSlot? {
        today(store: store).first { now >= $0.start && now < $0.end }
    }

    /// 今天还没开始的下一节。
    static func nextToday(store: AppStore, now: Date = Date()) -> V2ClassSlot? {
        today(store: store).first { $0.start > now }
    }

    /// 跨日、跨周找下一节：最多向后看 horizonDays 天。
    static func next(store: AppStore, now: Date = Date(), horizonDays: Int = 21) -> V2ClassSlot? {
        if let same = nextToday(store: store, now: now) { return same }
        for offset in 1...horizonDays {
            let day = V2Date.adding(days: offset, to: V2Date.startOfDay(now))
            if let slot = slots(on: day, store: store).first { return slot }
        }
        return nil
    }

    /// 周一日期，用于「周课表」跳转。
    static func monday(ofWeek week: Int, store: AppStore) -> Date {
        let start = V2Date.startOfDay(store.semesterStartDate)
        return V2Date.adding(days: (week - 1) * 7, to: start)
    }
}

// MARK: - 待办摘要

struct V2TodoSummary {
    var overdueAssignments: [Assignment] = []
    var upcomingAssignments: [Assignment] = []
    var untimedAssignments: [Assignment] = []
    var ongoingExams: [Exam] = []
    var upcomingExams: [Exam] = []
    var untimedExams: [Exam] = []

    static func build(_ data: AppData, now: Date = Date()) -> V2TodoSummary {
        var summary = V2TodoSummary()
        for assignment in data.assignments where !assignment.submitted {
            if assignment.dueAt <= 0 {
                summary.untimedAssignments.append(assignment)
            } else if let due = assignment.dueDate, due <= now {
                summary.overdueAssignments.append(assignment)
            } else {
                summary.upcomingAssignments.append(assignment)
            }
        }
        summary.overdueAssignments.sort { $0.dueAt < $1.dueAt }
        summary.upcomingAssignments.sort { $0.dueAt < $1.dueAt }
        summary.untimedAssignments.sort { ($0.subject, $0.title) < ($1.subject, $1.title) }

        for exam in data.exams {
            guard let start = exam.startDate else {
                summary.untimedExams.append(exam)
                continue
            }
            let end = exam.endDate ?? start
            if now >= end { continue }
            if now >= start { summary.ongoingExams.append(exam) } else { summary.upcomingExams.append(exam) }
        }
        summary.ongoingExams.sort { ($0.startDate ?? .distantPast) < ($1.startDate ?? .distantPast) }
        summary.upcomingExams.sort { ($0.startDate ?? .distantFuture) < ($1.startDate ?? .distantFuture) }
        summary.untimedExams.sort { $0.name < $1.name }
        return summary
    }

    var pendingAssignmentsCount: Int {
        overdueAssignments.count + upcomingAssignments.count + untimedAssignments.count
    }

    var upcomingExamCount: Int { ongoingExams.count + upcomingExams.count }

    /// 「最近事件」：作业按截止、考试按开考，取最早的。
    var nearestDate: Date? {
        var dates: [Date] = []
        if let a = upcomingAssignments.first?.dueDate { dates.append(a) }
        if let e = (ongoingExams.first ?? upcomingExams.first)?.startDate { dates.append(e) }
        return dates.min()
    }
}

// MARK: - 服务入口
//
// 与「服务」页共用同一份配置：首页展示前四个，服务页展示全部八项，
// 用户固定的入口存本地，不写死顺序。

enum V2ServiceCatalog {
    private static let storageKey = "v2.services.pinned"

    /// 设计稿顺序；「胖乖生活」在服务页作为未接入项单独列出。
    static let ordered: [ServiceDestination] = [
        .library, .jw, .classroom, .campusNet,
        .parcelTrack, .cpdaily, .wanxiao, .chaoxing,
    ]

    static func pinned() -> [ServiceDestination] {
        guard let raw = UserDefaults.standard.array(forKey: storageKey) as? [String] else {
            return Array(ordered.prefix(4))
        }
        let values = raw.compactMap { ServiceDestination(rawValue: $0) }
        return values.isEmpty ? Array(ordered.prefix(4)) : values
    }

    static func savePinned(_ values: [ServiceDestination]) {
        UserDefaults.standard.set(values.map(\.rawValue), forKey: storageKey)
    }

    /// 首页「常用服务」一行四项。
    static func homeRow() -> [ServiceDestination] {
        let pinnedValues = pinned()
        var row = Array(pinnedValues.prefix(4))
        for item in ordered where row.count < 4 && !row.contains(item) {
            row.append(item)
        }
        return row
    }
}
