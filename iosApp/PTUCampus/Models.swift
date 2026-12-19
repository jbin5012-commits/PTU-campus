import Foundation
import SwiftUI
// The KMP shared framework is linked into the app target; Course's computed
// properties call CourseRules from it, so the target needs this import.
import Shared

// MARK: - Shared formatting

enum Fmt {
    static let day: DateFormatter = {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd"
        return f
    }()

    static let clock: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "HH:mm"
        return f
    }()

    static let dateTime: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "zh_CN")
        f.dateFormat = "M月d日 HH:mm"
        return f
    }()

    static let dayTitle: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "zh_CN")
        f.dateFormat = "M月d日 EEEE"
        return f
    }()

    static func dayString(_ date: Date) -> String { day.string(from: date) }
    static func clockString(_ date: Date) -> String { clock.string(from: date) }

    static func dateFromDay(_ value: String) -> Date? { day.date(from: value) }

    static func dateFromExam(date: String, time: String) -> Date? {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd HH:mm"
        return f.date(from: "\(date) \(time)")
    }

    static func short(_ date: Date?) -> String {
        guard let date else { return "时间待定" }
        return dateTime.string(from: date)
    }
}

func weekdayName(_ value: Int) -> String {
    let names = ["", "周一", "周二", "周三", "周四", "周五", "周六", "周日"]
    return names.indices.contains(value) ? names[value] : "周?"
}

// MARK: - Models (also accepts Android AppData JSON keys)

struct Course: Identifiable, Codable, Hashable {
    var id: String = UUID().uuidString
    var name: String = ""
    var teacher: String = ""
    var room: String = ""
    var weekday: Int = 1
    var startPeriod: Int = 1
    var endPeriod: Int = 2
    var weekStart: Int = 1
    var weekEnd: Int = 16
    var parity: String = "ALL"
    var source: String = ""
    var colorIndex: Int = 0
    var weeks: [Int] = []
    var labCenter: String = ""
    var labProject: String = ""
    var labGroup: String = ""

    init(id: String = UUID().uuidString, name: String = "", teacher: String = "", room: String = "",
         weekday: Int = 1, startPeriod: Int = 1, endPeriod: Int = 2, weekStart: Int = 1, weekEnd: Int = 16,
         parity: String = "ALL", source: String = "", colorIndex: Int = 0, weeks: [Int] = [],
         labCenter: String = "", labProject: String = "", labGroup: String = "") {
        self.id = id
        self.name = name
        self.teacher = teacher
        self.room = room
        self.weekday = weekday
        self.startPeriod = startPeriod
        self.endPeriod = endPeriod
        self.weekStart = weekStart
        self.weekEnd = weekEnd
        self.parity = parity
        self.source = source
        self.colorIndex = colorIndex
        self.weeks = weeks
        self.labCenter = labCenter
        self.labProject = labProject
        self.labGroup = labGroup
    }

    enum CodingKeys: String, CodingKey {
        case id, name, teacher, room, weekday, startPeriod, endPeriod, weekStart, weekEnd
        case parity, source, colorIndex, weeks, labCenter, labProject, labGroup
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        teacher = try c.decodeIfPresent(String.self, forKey: .teacher) ?? ""
        room = try c.decodeIfPresent(String.self, forKey: .room) ?? ""
        weekday = try c.decodeIfPresent(Int.self, forKey: .weekday) ?? 1
        startPeriod = try c.decodeIfPresent(Int.self, forKey: .startPeriod) ?? 1
        endPeriod = try c.decodeIfPresent(Int.self, forKey: .endPeriod) ?? 2
        weekStart = try c.decodeIfPresent(Int.self, forKey: .weekStart) ?? 1
        weekEnd = try c.decodeIfPresent(Int.self, forKey: .weekEnd) ?? 16
        parity = try c.decodeIfPresent(String.self, forKey: .parity) ?? "ALL"
        source = try c.decodeIfPresent(String.self, forKey: .source) ?? ""
        colorIndex = try c.decodeIfPresent(Int.self, forKey: .colorIndex) ?? 0
        weeks = try c.decodeIfPresent([Int].self, forKey: .weeks) ?? []
        labCenter = try c.decodeIfPresent(String.self, forKey: .labCenter) ?? ""
        labProject = try c.decodeIfPresent(String.self, forKey: .labProject) ?? ""
        labGroup = try c.decodeIfPresent(String.self, forKey: .labGroup) ?? ""
    }

    var weeksCsv: String {
        weeks.filter { $0 > 0 }.sorted().map(String.init).joined(separator: ",")
    }

    var isLab: Bool {
        !labCenter.isEmpty || !labProject.isEmpty || !labGroup.isEmpty || name.contains("实验")
    }

    var parityLabel: String {
        CourseRules.shared.parityLabel(parity: parity)
    }

    var weeksLabel: String {
        CourseRules.shared.weeksLabel(
            weekStart: Int32(weekStart), weekEnd: Int32(weekEnd), parity: parity, weeksCsv: weeksCsv
        )
    }

    func isActive(in week: Int) -> Bool {
        CourseRules.shared.isActive(
            weekStart: Int32(weekStart), weekEnd: Int32(weekEnd), parity: parity,
            weeksCsv: weeksCsv, week: Int32(week)
        )
    }
}

struct Exam: Identifiable, Codable, Hashable {
    var id: String = UUID().uuidString
    var name: String = ""
    var date: String = ""
    var start: String = ""
    var end: String = ""
    var room: String = ""
    var seat: String = ""
    var method: String = "闭卷"
    var teacher: String = ""
    var campus: String = "紫霄校区"
    var source: String = ""

    init(id: String = UUID().uuidString, name: String = "", date: String = "", start: String = "",
         end: String = "", room: String = "", seat: String = "", method: String = "闭卷",
         teacher: String = "", campus: String = "紫霄校区", source: String = "") {
        self.id = id
        self.name = name
        self.date = date
        self.start = start
        self.end = end
        self.room = room
        self.seat = seat
        self.method = method
        self.teacher = teacher
        self.campus = campus
        self.source = source
    }

    enum CodingKeys: String, CodingKey {
        case id, name, date, start, end, room, seat, method, teacher, campus, source
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        date = try c.decodeIfPresent(String.self, forKey: .date) ?? ""
        start = try c.decodeIfPresent(String.self, forKey: .start) ?? ""
        end = try c.decodeIfPresent(String.self, forKey: .end) ?? ""
        room = try c.decodeIfPresent(String.self, forKey: .room) ?? ""
        seat = try c.decodeIfPresent(String.self, forKey: .seat) ?? ""
        method = try c.decodeIfPresent(String.self, forKey: .method) ?? "闭卷"
        teacher = try c.decodeIfPresent(String.self, forKey: .teacher) ?? ""
        campus = try c.decodeIfPresent(String.self, forKey: .campus) ?? "紫霄校区"
        source = try c.decodeIfPresent(String.self, forKey: .source) ?? ""
    }

    var startDate: Date? { Fmt.dateFromExam(date: date, time: start) }
    var endDate: Date? { Fmt.dateFromExam(date: date, time: end) }
}

struct Assignment: Identifiable, Codable, Hashable {
    var id: String = UUID().uuidString
    var subject: String = ""
    var title: String = ""
    var dueAt: Int64 = 0
    var source: String = "手动"
    var submitted: Bool = false

    init(id: String = UUID().uuidString, subject: String = "", title: String = "",
         dueAt: Int64 = 0, source: String = "手动", submitted: Bool = false) {
        self.id = id
        self.subject = subject
        self.title = title
        self.dueAt = dueAt
        self.source = source
        self.submitted = submitted
    }

    enum CodingKeys: String, CodingKey { case id, subject, title, dueAt, source, submitted }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        subject = try c.decodeIfPresent(String.self, forKey: .subject) ?? ""
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        dueAt = try c.decodeIfPresent(Int64.self, forKey: .dueAt) ?? 0
        source = try c.decodeIfPresent(String.self, forKey: .source) ?? "学习通"
        submitted = try c.decodeIfPresent(Bool.self, forKey: .submitted) ?? false
    }

    var dueDate: Date? {
        guard dueAt > 0 else { return nil }
        return Date(timeIntervalSince1970: Double(dueAt) / 1000)
    }
}

struct Parcel: Identifiable, Codable, Hashable {
    var id: String = UUID().uuidString
    var platform: String = "手动"
    var carrier: String = ""
    var tracking: String = ""
    var status: String = "TRANSIT"
    var station: String = ""
    var pickupCode: String = ""
    var summary: String = ""
    var timeText: String = ""

    init(id: String = UUID().uuidString, platform: String = "手动", carrier: String = "",
         tracking: String = "", status: String = "TRANSIT", station: String = "",
         pickupCode: String = "", summary: String = "", timeText: String = "") {
        self.id = id
        self.platform = platform
        self.carrier = carrier
        self.tracking = tracking
        self.status = status
        self.station = station
        self.pickupCode = pickupCode
        self.summary = summary
        self.timeText = timeText
    }

    enum CodingKeys: String, CodingKey {
        case id, platform, carrier, tracking, status, station, pickupCode, summary, timeText
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        platform = try c.decodeIfPresent(String.self, forKey: .platform) ?? ""
        carrier = try c.decodeIfPresent(String.self, forKey: .carrier) ?? ""
        tracking = try c.decodeIfPresent(String.self, forKey: .tracking) ?? ""
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? "TRANSIT"
        station = try c.decodeIfPresent(String.self, forKey: .station) ?? ""
        pickupCode = try c.decodeIfPresent(String.self, forKey: .pickupCode) ?? ""
        summary = try c.decodeIfPresent(String.self, forKey: .summary) ?? ""
        timeText = try c.decodeIfPresent(String.self, forKey: .timeText) ?? ""
    }

    var statusLabel: String {
        switch status {
        case "PICKUP": return "待取件"
        case "TRANSIT": return "运输中"
        case "DELIVERING": return "派件中"
        case "PROBLEM": return "派送异常"
        case "RETURN": return "已退回"
        default: return "已签收"
        }
    }
}

struct AppData: Codable {
    var semesterStart: String = "2026-08-31"
    var totalWeeks: Int = 20
    var semesterName: String = "2026-2027学年 第1学期"
    var nickname: String = "PTUer"
    var courses: [Course] = []
    var exams: [Exam] = []
    var assignments: [Assignment] = []
    var parcels: [Parcel] = []
    var assignmentLeadMinutes: Int = 60
    var examLeadMinutes: Int = 60

    init() {}

    enum CodingKeys: String, CodingKey {
        case semesterStart, totalWeeks, semesterName, nickname, courses, exams, assignments, parcels
        case assignmentLeadMinutes, examLeadMinutes
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        semesterStart = try c.decodeIfPresent(String.self, forKey: .semesterStart) ?? "2026-08-31"
        totalWeeks = try c.decodeIfPresent(Int.self, forKey: .totalWeeks) ?? 20
        semesterName = try c.decodeIfPresent(String.self, forKey: .semesterName) ?? "2026-2027学年 第1学期"
        nickname = try c.decodeIfPresent(String.self, forKey: .nickname) ?? "PTUer"
        courses = try c.decodeIfPresent([Course].self, forKey: .courses) ?? []
        exams = try c.decodeIfPresent([Exam].self, forKey: .exams) ?? []
        assignments = try c.decodeIfPresent([Assignment].self, forKey: .assignments) ?? []
        parcels = try c.decodeIfPresent([Parcel].self, forKey: .parcels) ?? []
        assignmentLeadMinutes = try c.decodeIfPresent(Int.self, forKey: .assignmentLeadMinutes) ?? 60
        examLeadMinutes = try c.decodeIfPresent(Int.self, forKey: .examLeadMinutes) ?? 60
    }
}

// MARK: - Presentation helpers

struct TodoItem: Identifiable {
    let id: String
    let refID: String
    let title: String
    let subtitle: String
    let due: Date?
    let isExam: Bool
    let submitted: Bool
    let source: String
}

enum StudyFilter: String, CaseIterable, Identifiable {
    case todo = "待办"
    case assignments = "作业"
    case exams = "考试"
    var id: String { rawValue }
}
