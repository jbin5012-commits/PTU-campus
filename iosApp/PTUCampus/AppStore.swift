import Foundation
import Combine

/// Local, file-backed store. Every mutation persists the supported AppData
/// subset to Application Support/PTUCampus/data.json on the next run loop.
final class AppStore: ObservableObject {
    @Published var data: AppData {
        didSet { persist() }
    }
    @Published var notice: String?

    let fileURL: URL
    private let encoder: JSONEncoder = {
        let e = JSONEncoder()
        e.outputFormatting = [.prettyPrinted, .sortedKeys]
        return e
    }()

    init() {
        let fm = FileManager.default
        let base = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? fm.temporaryDirectory
        let dir = base.appendingPathComponent("PTUCampus", isDirectory: true)
        try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
        fileURL = dir.appendingPathComponent("data.json")

        var loaded = AppData()
        if let raw = try? Data(contentsOf: fileURL) {
            if let decoded = try? JSONDecoder().decode(AppData.self, from: raw) {
                loaded = decoded
            } else {
                // Keep the unreadable file aside instead of overwriting it.
                let backup = dir.appendingPathComponent("data.unreadable.json")
                try? fm.removeItem(at: backup)
                try? fm.copyItem(at: fileURL, to: backup)
            }
        }
        data = loaded
    }

    // MARK: - Persistence

    func persist() {
        do {
            let encoded = try encoder.encode(data)
            try encoded.write(to: fileURL, options: [.atomic])
        } catch {
            DispatchQueue.main.async { [weak self] in
                self?.notice = "本地保存失败：\(error.localizedDescription)"
            }
        }
    }

    // MARK: - Calendar helpers

    var todayWeekday: Int {
        let wd = Calendar.current.component(.weekday, from: Date()) // Sunday = 1
        return ((wd + 5) % 7) + 1 // Monday = 1 … Sunday = 7
    }

    /// Week number for a date (1-based). Clamped to the configured semester.
    func week(for date: Date) -> Int {
        let cal = Calendar.current
        guard let start = Fmt.dateFromDay(data.semesterStart) else { return 1 }
        let from = cal.startOfDay(for: start)
        let to = cal.startOfDay(for: date)
        let days = cal.dateComponents([.day], from: from, to: to).day ?? 0
        let raw = Int(floor(Double(days) / 7.0)) + 1
        return min(max(raw, 1), max(data.totalWeeks, 1))
    }

    var currentWeek: Int { week(for: Date()) }

    var semesterStartDate: Date {
        Fmt.dateFromDay(data.semesterStart) ?? Date()
    }

    func courses(on weekday: Int, in week: Int) -> [Course] {
        data.courses
            .filter { $0.weekday == weekday && $0.isActive(in: week) }
            .sorted { $0.startPeriod < $1.startPeriod }
    }

    func courses(in week: Int) -> [Course] {
        data.courses
            .filter { $0.isActive(in: week) }
            .sorted { ($0.weekday, $0.startPeriod) < ($1.weekday, $1.startPeriod) }
    }

    var todayCourses: [Course] {
        courses(on: todayWeekday, in: currentWeek)
    }

    func pendingAssignments() -> [Assignment] {
        data.assignments.filter { !$0.submitted }.sorted { $0.dueAt < $1.dueAt }
    }

    var pendingAssignmentsCount: Int { data.assignments.filter { !$0.submitted }.count }
    var pickupParcelsCount: Int { data.parcels.filter { $0.status == "PICKUP" }.count }
    var transitParcelsCount: Int { data.parcels.filter { $0.status != "PICKUP" && $0.status != "SIGNED" }.count }

    /// Assignments and exams that are not completed, sorted by due time.
    var todoItems: [TodoItem] {
        var items: [TodoItem] = []
        for a in data.assignments where !a.submitted {
            items.append(TodoItem(id: "a-\(a.id)", refID: a.id, title: a.title, subtitle: a.subject,
                                  due: a.dueDate, isExam: false, submitted: false, source: a.source))
        }
        for e in data.exams {
            items.append(TodoItem(id: "e-\(e.id)", refID: e.id, title: e.name,
                                  subtitle: "\(e.date) \(e.start) · \(e.room)",
                                  due: e.startDate, isExam: true, submitted: false, source: e.source))
        }
        return items.sorted { lhs, rhs in
            switch (lhs.due, rhs.due) {
            case let (l?, r?): return l < r
            case (_?, nil): return true
            case (nil, _?): return false
            default: return lhs.id < rhs.id
            }
        }
    }

    func countdown(to date: Date?) -> String {
        guard let date else { return "时间待定" }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let dueMs = Int64(date.timeIntervalSince1970 * 1000)
        return PortableText.shared.countdown(dueAt: dueMs, now: nowMs)
    }

    // MARK: - Courses

    @discardableResult
    func addCourse(name: String, teacher: String, room: String, weekday: Int,
                   startPeriod: Int, endPeriod: Int, weekStart: Int, weekEnd: Int,
                   parity: String, labCenter: String = "", labProject: String = "",
                   labGroup: String = "", source: String = "手动") -> Bool {
        let cleanName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanName.isEmpty else { return false }
        let c = Course(
            name: cleanName,
            teacher: teacher.trimmingCharacters(in: .whitespacesAndNewlines),
            room: room.trimmingCharacters(in: .whitespacesAndNewlines),
            weekday: min(max(weekday, 1), 7),
            startPeriod: min(max(startPeriod, 1), 10),
            endPeriod: min(max(endPeriod, 1), 10),
            weekStart: min(max(weekStart, 1), 30),
            weekEnd: min(max(weekEnd, 1), 30),
            parity: ["ALL", "ODD", "EVEN"].contains(parity) ? parity : "ALL",
            source: source,
            colorIndex: data.courses.count % 10,
            labCenter: labCenter.trimmingCharacters(in: .whitespacesAndNewlines),
            labProject: labProject.trimmingCharacters(in: .whitespacesAndNewlines),
            labGroup: labGroup.trimmingCharacters(in: .whitespacesAndNewlines)
        )
        data.courses.append(c)
        return true
    }

    func deleteCourse(id: String) {
        data.courses.removeAll { $0.id == id }
    }

    struct TimetableImportResult {
        let added: Int
        let errors: [String]
        var message: String {
            if added > 0 {
                return errors.isEmpty ? "已导入 \(added) 门课程" : "已导入 \(added) 门课程，另有 \(errors.count) 条问题"
            }
            return errors.first ?? "没有识别到课程"
        }
    }

    /// JSON / CSV text → shared Kotlin parser → Course models.
    func importTimetable(_ text: String) -> TimetableImportResult {
        let batch = TimetableImport.shared.parse(text: text)
        var courses = data.courses
        var added = 0
        for lesson in batch.lessons {
            let name = lesson.name.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !name.isEmpty else { continue }
            let exactWeeks = lesson.weeksCsv
                .split(separator: ",")
                .compactMap { Int($0.trimmingCharacters(in: .whitespaces)) }
                .filter { $0 > 0 }
            let course = Course(
                name: name,
                teacher: lesson.teacher.trimmingCharacters(in: .whitespacesAndNewlines),
                room: lesson.room.trimmingCharacters(in: .whitespacesAndNewlines),
                weekday: Int(lesson.weekday),
                startPeriod: Int(lesson.startPeriod),
                endPeriod: Int(lesson.endPeriod),
                weekStart: Int(lesson.weekStart),
                weekEnd: Int(lesson.weekEnd),
                parity: lesson.parity,
                source: "导入",
                colorIndex: courses.count % 10,
                weeks: exactWeeks,
                labCenter: lesson.labCenter.trimmingCharacters(in: .whitespacesAndNewlines),
                labProject: lesson.labProject.trimmingCharacters(in: .whitespacesAndNewlines),
                labGroup: lesson.labGroup.trimmingCharacters(in: .whitespacesAndNewlines)
            )
            courses.append(course)
            added += 1
        }
        if added > 0 { data.courses = courses }
        let errors = Array(batch.errors)
        return TimetableImportResult(added: added, errors: errors)
    }

    // MARK: - Assignments

    @discardableResult
    func addAssignment(title: String, subject: String, due: Date, source: String = "手动") -> Assignment? {
        let cleanTitle = title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanTitle.isEmpty else { return nil }
        let cleanSubject = subject.trimmingCharacters(in: .whitespacesAndNewlines)
        let a = Assignment(
            id: UUID().uuidString,
            subject: cleanSubject.isEmpty ? "未分类" : cleanSubject,
            title: cleanTitle,
            dueAt: Int64(due.timeIntervalSince1970 * 1000),
            source: source,
            submitted: false
        )
        data.assignments.append(a)
        scheduleAssignment(a)
        return a
    }

    func toggleAssignment(id: String) {
        guard let i = data.assignments.firstIndex(where: { $0.id == id }) else { return }
        data.assignments[i].submitted.toggle()
        let a = data.assignments[i]
        if a.submitted {
            NotificationScheduler.shared.cancel(id: "assignment-\(a.id)")
        } else {
            scheduleAssignment(a)
        }
    }

    func deleteAssignment(id: String) {
        NotificationScheduler.shared.cancel(id: "assignment-\(id)")
        data.assignments.removeAll { $0.id == id }
    }

    private func scheduleAssignment(_ a: Assignment) {
        let due = a.dueDate
        let title = "作业即将截止"
        let body = "\(a.subject) · \(a.title)"
        schedule(id: "assignment-\(a.id)", title: title, body: body, at: due,
                 leadMinutes: data.assignmentLeadMinutes)
    }

    // MARK: - Exams

    @discardableResult
    func addExam(name: String, date: String, start: String, end: String, room: String, seat: String = "",
                 method: String = "闭卷", teacher: String = "", campus: String = "紫霄校区") -> Exam? {
        let cleanName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanName.isEmpty, !date.isEmpty, !start.isEmpty else { return nil }
        let e = Exam(
            id: UUID().uuidString, name: cleanName, date: date, start: start,
            end: end.isEmpty ? start : end,
            room: room.trimmingCharacters(in: .whitespacesAndNewlines),
            seat: seat.trimmingCharacters(in: .whitespacesAndNewlines),
            method: method, teacher: teacher.trimmingCharacters(in: .whitespacesAndNewlines),
            campus: campus, source: "手动"
        )
        data.exams.append(e)
        scheduleExam(e)
        return e
    }

    func deleteExam(id: String) {
        NotificationScheduler.shared.cancel(id: "exam-\(id)")
        data.exams.removeAll { $0.id == id }
    }

    private func scheduleExam(_ e: Exam) {
        let title = "考试即将开始"
        let body = "\(e.name) · \(e.start) \(e.room)"
        schedule(id: "exam-\(e.id)", title: title, body: body, at: e.startDate,
                 leadMinutes: data.examLeadMinutes)
    }

    private func schedule(id: String, title: String, body: String, at date: Date?, leadMinutes: Int) {
        NotificationScheduler.shared.schedule(id: id, title: title, body: body, at: date,
                                              leadMinutes: leadMinutes) { [weak self] message in
            guard let message = message else { return }
            DispatchQueue.main.async {
                // Only surface the first issue; clearing it is a no-op success path.
                if self?.notice == nil { self?.notice = message }
            }
        }
    }

    // MARK: - Parcels

    @discardableResult
    func addParcel(platform: String, carrier: String, tracking: String, station: String,
                   pickupCode: String, status: String) -> Parcel? {
        let cleanTracking = tracking.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanTracking.isEmpty else { return nil }
        let p = Parcel(
            id: UUID().uuidString,
            platform: platform.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "手动" : platform.trimmingCharacters(in: .whitespacesAndNewlines),
            carrier: carrier.trimmingCharacters(in: .whitespacesAndNewlines),
            tracking: cleanTracking,
            status: status,
            station: station.trimmingCharacters(in: .whitespacesAndNewlines),
            pickupCode: pickupCode.trimmingCharacters(in: .whitespacesAndNewlines),
            summary: "手动录入",
            timeText: Fmt.short(Date())
        )
        data.parcels.insert(p, at: 0)
        return p
    }

    func setParcelStatus(id: String, status: String) {
        guard let i = data.parcels.firstIndex(where: { $0.id == id }) else { return }
        data.parcels[i].status = status
    }

    func deleteParcel(id: String) {
        data.parcels.removeAll { $0.id == id }
    }

    // MARK: - 学习通同步结果

    /// 把学习通同步结果合并进本地数据。
    ///
    /// 与 Android `runSync` 同口径：
    ///  - 只替换 `source == "学习通"` 且 id 以 cx / cxe 开头的同步条目，手动记录不动；
    ///  - 作业按「科目|标题」、考试按「名称|日期|开始」去重，重复同步不会堆积。
    func mergeChaoxing(_ outcome: ChaoxingSyncOutcome) -> String {
        let incomingAssignments = outcome.assignments.map { item in
            Assignment(
                id: item.id, subject: item.subject, title: item.title, dueAt: item.dueAt,
                source: "学习通", submitted: item.submitted
            )
        }
        let keptAssignments = data.assignments.filter { !($0.source == "学习通" && $0.id.hasPrefix("cx")) }
        let mergedAssignments = AppStore.dedupe(incomingAssignments + keptAssignments) {
            "\($0.subject)|\($0.title)"
        }

        let incomingExams = outcome.exams.map { item in
            Exam(
                id: item.id, name: item.name,
                date: Fmt.dayString(item.startDate),
                start: Fmt.clockString(item.startDate),
                end: Fmt.clockString(item.endDate),
                room: item.room, method: "超星考试", source: "学习通"
            )
        }
        let mergedExams = AppStore.dedupe((data.exams.filter { !$0.id.hasPrefix("cxe") } + incomingExams)) {
            "\($0.name)|\($0.date)|\($0.start)"
        }

        data.assignments = mergedAssignments
        data.exams = mergedExams
        // 同步进来的截止时间可能变了，重新排一次提醒（同 id 覆盖，不会重复弹）。
        for assignment in mergedAssignments where !assignment.submitted && assignment.dueAt > 0 {
            scheduleAssignment(assignment)
        }
        for exam in incomingExams { scheduleExam(exam) }

        let pending = incomingAssignments.filter { !$0.submitted }.count
        return "学习通：\(outcome.courses.count) 门课程 · 待做 \(pending) 项 / 已交 \(incomingAssignments.count - pending) 项"
    }

    /// 退出学习通：移除同步进来的条目，手动记录保留。
    func clearChaoxingData() {
        data.assignments.removeAll { $0.source == "学习通" && $0.id.hasPrefix("cx") }
        data.exams.removeAll { $0.id.hasPrefix("cxe") }
    }

    /// 保持首次出现顺序的去重。
    private static func dedupe<T>(_ items: [T], key: (T) -> String) -> [T] {
        var seen = Set<String>()
        var out: [T] = []
        for item in items where seen.insert(key(item)).inserted {
            out.append(item)
        }
        return out
    }

    // MARK: - Backup / restore

    func exportBackup() -> String {
        guard let encoded = try? encoder.encode(data),
              let text = String(data: encoded, encoding: .utf8) else {
            return ""
        }
        return text
    }

    /// Imports the subset of Android's AppData backup understood by this MVP.
    /// Unknown keys (accounts, cookies, timetables from other apps, etc.) are ignored.
    func importBackup(_ text: String) -> String {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let raw = trimmed.data(using: .utf8),
              let object = try? JSONSerialization.jsonObject(with: raw) as? [String: Any] else {
            return "剪贴板内容不是有效的备份 JSON"
        }
        let knownKeys = ["courses", "exams", "assignments", "parcels", "semesterStart", "totalWeeks"]
        guard knownKeys.contains(where: { object[$0] != nil }) else {
            return "没有找到备份数据（需要 courses / exams / assignments / parcels 等字段）"
        }
        do {
            var imported = try JSONDecoder().decode(AppData.self, from: raw)
            imported.totalWeeks = min(max(imported.totalWeeks, 1), 30)
            imported.assignmentLeadMinutes = max(0, imported.assignmentLeadMinutes)
            imported.examLeadMinutes = max(0, imported.examLeadMinutes)
            for i in imported.courses.indices where imported.courses[i].id.isEmpty {
                imported.courses[i].id = UUID().uuidString
            }
            for i in imported.exams.indices where imported.exams[i].id.isEmpty {
                imported.exams[i].id = UUID().uuidString
            }
            for i in imported.assignments.indices where imported.assignments[i].id.isEmpty {
                imported.assignments[i].id = UUID().uuidString
            }
            for i in imported.parcels.indices where imported.parcels[i].id.isEmpty {
                imported.parcels[i].id = UUID().uuidString
            }
            data = imported
            rescheduleAll()
            return "已恢复：\(data.courses.count) 门课程、\(data.assignments.count) 项作业、\(data.exams.count) 场考试、\(data.parcels.count) 个包裹"
        } catch {
            return "备份解析失败，数据未改动：\(error.localizedDescription)"
        }
    }

    func rescheduleAll() {
        NotificationScheduler.shared.cancelAll()
        for a in data.assignments where !a.submitted { scheduleAssignment(a) }
        for e in data.exams { scheduleExam(e) }
    }

    func clearAll() {
        NotificationScheduler.shared.cancelAll()
        data = AppData()
        notice = "已清除本地数据"
    }
}
