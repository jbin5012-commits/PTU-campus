import Foundation
import Shared

// MARK: - Loose decoding helpers
//
// Android backups are written by org.json with defaults filled in on read.  The
// iOS decoder mirrors that behaviour: unknown keys are ignored, a missing field
// falls back to the Android default and one malformed list entry does not make
// the whole backup unreadable.

private struct LossyElement<Element: Decodable>: Decodable {
    let value: Element?

    init(from decoder: Decoder) throws {
        value = try? Element(from: decoder)
    }
}

private extension KeyedDecodingContainer {
    func ptuString(_ key: Key) -> String? {
        if let value = try? decodeIfPresent(String.self, forKey: key) { return value }
        if let value = try? decodeIfPresent(Int.self, forKey: key) { return String(value) }
        if let value = try? decodeIfPresent(Int64.self, forKey: key) { return String(value) }
        if let value = try? decodeIfPresent(Double.self, forKey: key) { return String(value) }
        if let value = try? decodeIfPresent(Bool.self, forKey: key) { return value ? "true" : "false" }
        return nil
    }

    func ptuInt(_ key: Key) -> Int? {
        if let value = try? decodeIfPresent(Int.self, forKey: key) { return value }
        if let value = try? decodeIfPresent(Int64.self, forKey: key) { return Int(clamping: value) }
        if let value = try? decodeIfPresent(Double.self, forKey: key), value.isFinite { return Int(value) }
        if let text = try? decodeIfPresent(String.self, forKey: key) {
            let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
            if let value = Int(trimmed) { return value }
            if let value = Double(trimmed), value.isFinite { return Int(value) }
        }
        return nil
    }

    func ptuInt64(_ key: Key) -> Int64? {
        if let value = try? decodeIfPresent(Int64.self, forKey: key) { return value }
        if let value = try? decodeIfPresent(Int.self, forKey: key) { return Int64(value) }
        if let value = try? decodeIfPresent(Double.self, forKey: key), value.isFinite { return Int64(value) }
        if let text = try? decodeIfPresent(String.self, forKey: key) {
            let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
            if let value = Int64(trimmed) { return value }
            if let value = Double(trimmed), value.isFinite { return Int64(value) }
        }
        return nil
    }

    func ptuBool(_ key: Key) -> Bool? {
        if let value = try? decodeIfPresent(Bool.self, forKey: key) { return value }
        if let value = try? decodeIfPresent(Int.self, forKey: key) { return value != 0 }
        if let text = try? decodeIfPresent(String.self, forKey: key) {
            switch text.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
            case "true", "1", "yes": return true
            case "false", "0", "no": return false
            default: return nil
            }
        }
        return nil
    }

    func ptuArray<Element: Decodable>(_ type: Element.Type, _ key: Key) -> [Element] {
        guard let wrapped = try? decodeIfPresent([LossyElement<Element>].self, forKey: key) else { return [] }
        return wrapped.compactMap { $0.value }
    }

    func ptuStringArray(_ key: Key) -> [String] {
        guard let wrapped = try? decodeIfPresent([LossyElement<String>].self, forKey: key) else { return [] }
        return wrapped.compactMap { $0.value }
    }

    func ptuWeeks(_ key: Key) -> [Int]? {
        if let values = try? decodeIfPresent([Int].self, forKey: key) { return values }
        if let values = try? decodeIfPresent([String].self, forKey: key) {
            return WeekList.parse(values.joined(separator: ","))
        }
        if let text = try? decodeIfPresent(String.self, forKey: key) { return WeekList.parse(text) }
        return nil
    }
}

// MARK: - Shared value parsing

/// Parses weekday numbers such as "3,5,7" or "3-9" into a sorted, unique list.
enum WeekList {
    static func parse(_ raw: String) -> [Int] {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return [] }
        let allowed = "0123456789-~—–,，、;； \t\n"
        let cleaned = String(trimmed.filter { allowed.contains($0) })
            .replacingOccurrences(of: "，", with: ",")
            .replacingOccurrences(of: "、", with: ",")
            .replacingOccurrences(of: "；", with: ",")
            .replacingOccurrences(of: ";", with: ",")
            .replacingOccurrences(of: "~", with: "-")
            .replacingOccurrences(of: "—", with: "-")
            .replacingOccurrences(of: "–", with: "-")
        var result = Set<Int>()
        for rawToken in cleaned.split(separator: ",") {
            let token = String(rawToken).trimmingCharacters(in: .whitespacesAndNewlines)
            guard !token.isEmpty else { continue }
            let parts = token.split(separator: "-").map { String($0).trimmingCharacters(in: .whitespacesAndNewlines) }
            if parts.count == 1 {
                if let value = Int(parts[0]), (1...30).contains(value) { result.insert(value) }
            } else if parts.count == 2, let first = Int(parts[0]), let last = Int(parts[1]), first <= last {
                let low = max(1, first)
                let high = min(30, last)
                if low <= high {
                    for week in low...high { result.insert(week) }
                }
            }
        }
        return result.sorted()
    }
}

enum WeekParity {
    static func normalize(_ raw: String) -> String {
        let value = raw.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if value == "ODD" || value.contains("单") { return "ODD" }
        if value == "EVEN" || value.contains("双") { return "EVEN" }
        return "ALL"
    }
}

// MARK: - Course

struct Course: Codable, Identifiable, Hashable {
    var id: String
    var name: String
    var teacher: String
    var room: String
    /// 1 = Monday ... 7 = Sunday.
    var weekday: Int
    /// 1-based period numbers.
    var startPeriod: Int
    var endPeriod: Int
    var weekStart: Int
    var weekEnd: Int
    /// ALL / ODD / EVEN.  A non-empty `weeks` list takes priority (same as Android).
    var parity: String
    var source: String
    var colorIndex: Int
    /// Exact teaching weeks used by lab courses (for example [3, 5, 7]).
    var weeks: [Int]
    var labCenter: String
    var labProject: String
    var labGroup: String

    init(
        id: String = "",
        name: String,
        teacher: String = "",
        room: String = "",
        weekday: Int,
        startPeriod: Int,
        endPeriod: Int,
        weekStart: Int = 1,
        weekEnd: Int = 16,
        parity: String = "ALL",
        source: String = "",
        colorIndex: Int = 0,
        weeks: [Int] = [],
        labCenter: String = "",
        labProject: String = "",
        labGroup: String = ""
    ) {
        self.id = id
        self.name = name
        self.teacher = teacher
        self.room = room
        self.weekday = weekday
        self.startPeriod = startPeriod
        self.endPeriod = endPeriod
        self.weekStart = weekStart
        self.weekEnd = weekEnd
        self.parity = WeekParity.normalize(parity)
        self.source = source
        self.colorIndex = colorIndex
        self.weeks = weeks
        self.labCenter = labCenter
        self.labProject = labProject
        self.labGroup = labGroup
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        let rawId = container.ptuString(.id)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        id = rawId.isEmpty ? "course-" + UUID().uuidString : rawId
        name = container.ptuString(.name) ?? ""
        teacher = container.ptuString(.teacher) ?? ""
        room = container.ptuString(.room) ?? ""

        let start = min(max(container.ptuInt(.startPeriod) ?? 1, 1), 10)
        let suggestedEnd = container.ptuInt(.endPeriod) ?? min(start + 1, 10)
        let end = min(max(suggestedEnd, start), 10)
        startPeriod = start
        endPeriod = end

        let firstWeek = min(max(container.ptuInt(.weekStart) ?? 1, 1), 30)
        let suggestedLast = container.ptuInt(.weekEnd) ?? max(firstWeek, 16)
        let lastWeek = min(max(suggestedLast, firstWeek), 30)
        weekStart = firstWeek
        weekEnd = lastWeek

        weekday = min(max(container.ptuInt(.weekday) ?? 1, 1), 7)
        parity = WeekParity.normalize(container.ptuString(.parity) ?? "ALL")
        source = container.ptuString(.source) ?? ""
        colorIndex = min(max(container.ptuInt(.colorIndex) ?? 0, 0), 9)
        weeks = Array(Set((container.ptuWeeks(.weeks) ?? []).filter { (1...30).contains($0) })).sorted()
        labCenter = container.ptuString(.labCenter) ?? ""
        labProject = container.ptuString(.labProject) ?? ""
        labGroup = container.ptuString(.labGroup) ?? ""
    }

    /// Exact weeks as the comma separated string expected by the Shared framework.
    var weeksCsv: String {
        Array(Set(weeks.filter { (1...30).contains($0) })).sorted().map(String.init).joined(separator: ",")
    }

    var isLab: Bool {
        !labCenter.isEmpty || !labProject.isEmpty || !labGroup.isEmpty || name.contains("实验")
    }

    var displayName: String { name.isEmpty ? "未命名课程" : name }

    /// Uses the shared week rule so Android and iOS agree on odd/even and exact weeks.
    func activeInWeek(_ week: Int) -> Bool {
        CourseRules.shared.isActive(
            weekStart: Int32(weekStart),
            weekEnd: Int32(weekEnd),
            parity: parity,
            weeksCsv: weeksCsv,
            week: Int32(week)
        )
    }

    func weeksLabel() -> String {
        CourseRules.shared.weeksLabel(
            weekStart: Int32(weekStart),
            weekEnd: Int32(weekEnd),
            parity: parity,
            weeksCsv: weeksCsv
        )
    }

    func parityLabel() -> String {
        CourseRules.shared.parityLabel(parity: parity)
    }

    /// Key used to skip the same course when an import is merged twice.
    var signatureKey: String {
        [
            name.trimmingCharacters(in: .whitespacesAndNewlines),
            teacher.trimmingCharacters(in: .whitespacesAndNewlines),
            room.trimmingCharacters(in: .whitespacesAndNewlines),
            String(weekday), String(startPeriod), String(endPeriod),
            String(weekStart), String(weekEnd), parity, weeksCsv,
            source, labCenter, labProject, labGroup
        ].joined(separator: "|")
    }
}

// MARK: - Exam

struct Exam: Codable, Identifiable, Hashable {
    var id: String
    var name: String
    /// yyyy-MM-dd
    var date: String
    /// HH:mm
    var start: String
    /// HH:mm
    var end: String
    var room: String
    var seat: String
    var method: String
    var teacher: String
    var campus: String
    var source: String

    init(
        id: String = "",
        name: String,
        date: String,
        start: String,
        end: String,
        room: String = "",
        seat: String = "",
        method: String = "闭卷",
        teacher: String = "",
        campus: String = "紫霄校区",
        source: String = ""
    ) {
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

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        let rawId = container.ptuString(.id)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        id = rawId.isEmpty ? "exam-" + UUID().uuidString : rawId
        name = container.ptuString(.name) ?? ""
        date = container.ptuString(.date) ?? ""
        start = container.ptuString(.start) ?? ""
        end = container.ptuString(.end) ?? ""
        room = container.ptuString(.room) ?? ""
        seat = container.ptuString(.seat) ?? ""
        let rawMethod = container.ptuString(.method) ?? ""
        method = rawMethod.isEmpty ? "闭卷" : rawMethod
        teacher = container.ptuString(.teacher) ?? ""
        let rawCampus = container.ptuString(.campus) ?? ""
        campus = rawCampus.isEmpty ? "紫霄校区" : rawCampus
        source = container.ptuString(.source) ?? ""
    }

    var displayName: String { name.isEmpty ? "未命名考试" : name }

    /// Start instant in the device's current time zone, or nil when date/time is malformed.
    var startDate: Date? { TimeUtils.examDateTime(date: date, time: start) }
    var endDate: Date? { TimeUtils.examDateTime(date: date, time: end) }
}

// MARK: - Assignment

struct Assignment: Codable, Identifiable, Hashable {
    var id: String
    var subject: String
    var title: String
    /// Epoch milliseconds; 0 means "deadline not given".
    var dueAt: Int64
    var source: String
    var submitted: Bool

    init(
        id: String = "",
        subject: String,
        title: String,
        dueAt: Int64,
        source: String = "学习通",
        submitted: Bool = false
    ) {
        self.id = id
        self.subject = subject
        self.title = title
        self.dueAt = dueAt
        self.source = source
        self.submitted = submitted
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        let rawId = container.ptuString(.id)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        id = rawId.isEmpty ? "assign-" + UUID().uuidString : rawId
        subject = container.ptuString(.subject) ?? ""
        title = container.ptuString(.title) ?? ""
        dueAt = max(container.ptuInt64(.dueAt) ?? 0, 0)
        let rawSource = container.ptuString(.source) ?? ""
        source = rawSource.isEmpty ? "学习通" : rawSource
        submitted = container.ptuBool(.submitted) ?? false
    }

    var displayTitle: String { title.isEmpty ? "未命名作业" : title }
    var displaySubject: String { subject.isEmpty ? "未填写科目" : subject }
    var dueDate: Date? {
        guard dueAt > 0 else { return nil }
        return Date(timeIntervalSince1970: Double(dueAt) / 1000.0)
    }

    func isOverdue(now: Date = Date()) -> Bool {
        guard dueAt > 0 else { return false }
        return Double(dueAt) <= now.timeIntervalSince1970 * 1000.0
    }

    /// Android and iOS show the exact same countdown wording (via Shared PortableText).
    func countdown(now: Date = Date()) -> String {
        TimeUtils.countdown(dueAtMs: dueAt, now: now)
    }
}

// MARK: - Parcel

struct Parcel: Codable, Identifiable, Hashable {
    var id: String
    var platform: String
    /// Carrier code such as ZTO / YTO / SF / JD.
    var carrier: String
    var tracking: String
    /// PICKUP / TRANSIT / DELIVERING / SIGNED / PROBLEM / RETURN
    var status: String
    var station: String
    var pickupCode: String
    var summary: String
    var timeText: String

    init(
        id: String = "",
        platform: String = "",
        carrier: String = "",
        tracking: String = "",
        status: String = "TRANSIT",
        station: String = "",
        pickupCode: String = "",
        summary: String = "",
        timeText: String = ""
    ) {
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

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        let rawId = container.ptuString(.id)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        id = rawId.isEmpty ? "parcel-" + UUID().uuidString : rawId
        platform = container.ptuString(.platform) ?? ""
        carrier = container.ptuString(.carrier) ?? ""
        tracking = container.ptuString(.tracking) ?? ""
        let rawStatus = container.ptuString(.status) ?? ""
        status = rawStatus.isEmpty ? "TRANSIT" : rawStatus
        station = container.ptuString(.station) ?? ""
        pickupCode = container.ptuString(.pickupCode) ?? ""
        summary = container.ptuString(.summary) ?? ""
        timeText = container.ptuString(.timeText) ?? ""
    }

    func statusLabel() -> String {
        switch status {
        case "PICKUP": return "待取件"
        case "TRANSIT": return "运输中"
        case "DELIVERING": return "派件中"
        case "PROBLEM": return "派送异常"
        case "RETURN": return "已退回"
        case "SIGNED": return "已签收"
        default: return "已签收"
        }
    }
}

// MARK: - App data

struct AppData: Codable {
    // Defaults mirror the Android Codec so an Android backup without some keys
    // still imports cleanly.
    var schema: Int = 6
    var semesterStart: String = "2026-08-31"
    var totalWeeks: Int = 20
    /// Custom period times, index 0 = period 1, e.g. "08:30-09:15".
    var periodTimes: [String] = []
    var semesterName: String = "2026-2027学年 第1学期"
    var nickname: String = "PTUer"
    var campus: String = "紫霄校区"
    /// Minutes before the deadline; 0 disables the reminder.
    var assignmentLeadMinutes: Int = 60
    /// Minutes before the exam starts; 0 disables the reminder.
    var examLeadMinutes: Int = 60
    var courses: [Course] = []
    var exams: [Exam] = []
    var assignments: [Assignment] = []
    var parcels: [Parcel] = []

    static let defaultSemesterStart = "2026-08-31"
    static let defaultSemesterName = "2026-2027学年 第1学期"

    init() {}

    init(
        schema: Int = 6,
        semesterStart: String = AppData.defaultSemesterStart,
        totalWeeks: Int = 20,
        periodTimes: [String] = [],
        semesterName: String = AppData.defaultSemesterName,
        nickname: String = "PTUer",
        campus: String = "紫霄校区",
        assignmentLeadMinutes: Int = 60,
        examLeadMinutes: Int = 60,
        courses: [Course] = [],
        exams: [Exam] = [],
        assignments: [Assignment] = [],
        parcels: [Parcel] = []
    ) {
        self.schema = schema
        self.semesterStart = semesterStart
        self.totalWeeks = totalWeeks
        self.periodTimes = periodTimes
        self.semesterName = semesterName
        self.nickname = nickname
        self.campus = campus
        self.assignmentLeadMinutes = assignmentLeadMinutes
        self.examLeadMinutes = examLeadMinutes
        self.courses = courses
        self.exams = exams
        self.assignments = assignments
        self.parcels = parcels
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)

        let decodedStart = (container.ptuString(.semesterStart) ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        if !decodedStart.isEmpty, TimeUtils.parseDate(decodedStart) != nil {
            semesterStart = decodedStart
        } else {
            semesterStart = AppData.defaultSemesterStart
        }

        totalWeeks = min(max(container.ptuInt(.totalWeeks) ?? 20, 1), 30)
        periodTimes = container.ptuStringArray(.periodTimes)
            .filter { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }

        let decodedSemesterName = (container.ptuString(.semesterName) ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        semesterName = decodedSemesterName.isEmpty ? AppData.defaultSemesterName : decodedSemesterName

        let decodedNickname = (container.ptuString(.nickname) ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        nickname = decodedNickname.isEmpty ? "PTUer" : decodedNickname

        let decodedCampus = (container.ptuString(.campus) ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        campus = decodedCampus.isEmpty ? "紫霄校区" : decodedCampus

        assignmentLeadMinutes = min(max(container.ptuInt(.assignmentLeadMinutes) ?? 60, 0), 7 * 24 * 60)
        examLeadMinutes = min(max(container.ptuInt(.examLeadMinutes) ?? 60, 0), 7 * 24 * 60)

        courses = container.ptuArray(Course.self, .courses)
        exams = container.ptuArray(Exam.self, .exams)
        assignments = container.ptuArray(Assignment.self, .assignments)
        parcels = container.ptuArray(Parcel.self, .parcels)
        schema = 6
    }
}
