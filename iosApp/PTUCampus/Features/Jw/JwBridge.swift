//
//  JwBridge.swift
//  PTUCampus
//
//  KMP 桥接层：把 `JwParse` 的 Kotlin 对象转成 Swift 值类型，并提供「课表 → 可导入结构」。
//
//  解析规则（周次拆分、单双周、考试时间切片、成绩字段兜底、滑块打分）**全部**在
//  shared/src/commonMain/kotlin/com/ptu/campus/shared/jw/JwParser.kt 里，
//  Android 单测与 iOS 跑的是同一份实现；本文件不重复实现任何解析逻辑。
//

import Foundation
import Shared

/// 一次课表导入的计划：直接喂给 AppStore / TimetableImport。
///
/// 拆成 `lessons` + `practice` 两部分：
///  - `lessons` 有星期与节次，可以进周课表（走 KMP 的 `TimetableImport` 统一落地）；
///  - `practice` 是实践课/网络课，没有固定节次，只做清单展示。
struct JwImportPlan {

    /// 可直接导入的课程（与 AppStore.importTimetable 接受的 JSON 同构）。
    var lessons: [TimetableImportableLesson] = []

    /// 无固定节次的实践课/网络课。
    var practice: [JwPracticeRowKt] = []

    /// 被丢弃的课表条目数（缺课程名 / 缺星期 / 周次不可表达）。
    var dropped: Int = 0

    var isEmpty: Bool {
        return lessons.isEmpty && practice.isEmpty
    }

    var summary: String {
        var parts: [String] = []
        parts.append("\(lessons.count) 个课表条目")
        if !practice.isEmpty {
            parts.append("\(practice.count) 门实践课")
        }
        if dropped > 0 {
            parts.append("\(dropped) 条无法解析已跳过")
        }
        return parts.joined(separator: " · ")
    }
}

/// 一条待导入课程（字段名与 `TimetableImport.parseJson` 认识的键保持一致）。
struct TimetableImportableLesson {
    var name: String
    var teacher: String
    var room: String
    var weekday: Int
    var startPeriod: Int
    var endPeriod: Int
    var weekStart: Int
    var weekEnd: Int
    var parity: String
    var courseCode: String
    var credit: String
    var campus: String

    /// 序列化成 `TimetableImport` 认识的 JSON 对象。
    /// 只写 `TimetableImport.parseJson` 明确支持的键：name/teacher/room/weekday/
    /// startPeriod/endPeriod/weeks/parity。
    var jsonObject: [String: Any] {
        var object: [String: Any] = [:]
        object["name"] = name
        object["teacher"] = teacher
        object["room"] = room
        object["weekday"] = weekday
        object["startPeriod"] = startPeriod
        object["endPeriod"] = endPeriod
        // 「1-16」/「1-16单」这类区间文本交给 KMP 的 parseWeeks 解析；
        // parity 会再被它读一次（ODD/EVEN），两边口径一致。
        var weeksText = "\(weekStart)-\(weekEnd)"
        if parity == "ODD" {
            weeksText += "单"
        } else if parity == "EVEN" {
            weeksText += "双"
        }
        object["weeks"] = weeksText
        object["parity"] = parity
        return object
    }
}

enum JwBridge {

    // MARK: - 成绩

    static func grades(from json: String) -> (rows: [JwGrade], dropped: Int) {
        let result = JwParse.shared.parseGrades(json: json)
        var rows: [JwGrade] = []
        for item in result.rows {
            rows.append(
                JwGrade(
                    id: item.id,
                    name: item.name,
                    code: item.code,
                    credit: item.credit,
                    score: item.score,
                    gpa: item.gpa,
                    category: item.category,
                    nature: item.nature,
                    term: item.term,
                    examType: item.examType
                )
            )
        }
        return (rows, Int(result.dropped))
    }

    // MARK: - 考试

    static func exams(from json: String) -> [JwExam] {
        let parsed = JwParse.shared.parseExams(json: json)
        var rows: [JwExam] = []
        for item in parsed {
            rows.append(
                JwExam(
                    name: item.name,
                    date: item.date,
                    start: item.start,
                    end: item.end,
                    room: item.room,
                    seat: item.seat,
                    method: item.method,
                    teacher: item.teacher,
                    campus: item.campus,
                    examName: item.examName,
                    courseCode: item.courseCode
                )
            )
        }
        return rows
    }

    // MARK: - 课表

    static func timetable(from json: String) -> JwTimetableSnapshot {
        let parsed = JwParse.shared.parseTimetable(json: json)
        var snapshot = JwTimetableSnapshot()
        for item in parsed.courses {
            snapshot.courses.append(
                JwCourseRowKt(
                    name: item.name,
                    teacher: item.teacher,
                    room: item.room,
                    campus: item.campus,
                    weekday: Int(item.weekday),
                    startPeriod: Int(item.startPeriod),
                    endPeriod: Int(item.endPeriod),
                    weekStart: Int(item.weekStart),
                    weekEnd: Int(item.weekEnd),
                    parity: item.parity,
                    courseCode: item.courseCode,
                    credit: item.credit,
                    category: item.category
                )
            )
        }
        for item in parsed.practice {
            snapshot.practice.append(
                JwPracticeRowKt(
                    name: item.name,
                    teacher: item.teacher,
                    weeks: item.weeks,
                    campus: item.campus,
                    credit: item.credit,
                    category: item.category
                )
            )
        }
        snapshot.dropped = Int(parsed.dropped)
        snapshot.hasKbList = parsed.hasKbList
        return snapshot
    }

    static func studentInfo(from json: String) -> JwStudentIdentity? {
        guard let parsed = JwParse.shared.parseStudentInfo(json: json) else {
            return nil
        }
        return JwStudentIdentity(name: parsed.name, classInfo: parsed.classInfo)
    }

    // MARK: - 学期

    /// 学期选项。KMP 里也有同样的算法（`JwParse.termOptions`），
    /// 这里直接用 KMP 的，保证两端顺序完全一致。
    static func semesters(now: Date = Date()) -> [JwSemester] {
        let calendar = Calendar(identifier: .gregorian)
        let parts = calendar.dateComponents([.year, .month], from: now)
        let year = Int32(parts.year ?? 2026)
        let month = Int32(parts.month ?? 1)
        let options = JwParse.shared.termOptions(year: year, month: month)
        var out: [JwSemester] = []
        for item in options {
            out.append(JwSemester(xnm: item.xnm, xqm: item.xqm, label: item.label))
        }
        if out.isEmpty {
            out.append(JwSemester.current(now: now))
        }
        return out
    }

    /// 课表返回的学期名（xsxx.XNMC + XQMMC）能否匹配某个选项，用于自动对齐当前学期。
    static func matchesSemester(_ semester: JwSemester, name: String) -> Bool {
        let term = JwTerm(xnm: semester.xnm, xqm: semester.xqm, label: semester.label)
        return JwParse.shared.matchesSemesterName(term: term, semesterName: name)
    }

    // MARK: - 课表 → 导入计划

    /// 把抓到的课表转成可直接导入的结构。
    ///
    /// 这里**不再做任何切分**：KMP 的 `parseTimetable` 已经把每个 kbList 行按
    /// 「连续周段 + 单双周」拆成了多行（例如 "2-7周,12-13周" → 2 行），
    /// 每行之间互不重叠，直接一条条导入即可。
    static func importPlan(from snapshot: JwTimetableSnapshot) -> JwImportPlan {
        var plan = JwImportPlan()
        plan.dropped = snapshot.dropped
        plan.practice = snapshot.practice
        for row in snapshot.courses {
            if row.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                plan.dropped += 1
                continue
            }
            if row.weekday < 1 || row.weekday > 7 {
                plan.dropped += 1
                continue
            }
            plan.lessons.append(
                TimetableImportableLesson(
                    name: row.name,
                    teacher: row.teacher,
                    room: row.room,
                    weekday: row.weekday,
                    startPeriod: row.startPeriod,
                    endPeriod: row.endPeriod,
                    weekStart: row.weekStart,
                    weekEnd: row.weekEnd,
                    parity: row.parity,
                    courseCode: row.courseCode,
                    credit: row.credit,
                    campus: row.campus
                )
            )
        }
        return plan
    }

    /// 导入计划 → `TimetableImport` 吃的 JSON 文本。
    ///
    /// 先转文本再走 `TimetableImport.parse`，是为了让 iOS 与 Android 落地课程时
    /// 走**同一条**路径（同一份周次解析、同一套 parity 归一），避免两边出现
    /// 「iOS 少一周 / Android 多一周」的差异。
    ///
    /// JSON 的拼装本身也交给 KMP（`JwImportJson.coursesJson`）：
    /// 这份拼装逻辑在 shared/commonTest 里有往返单测覆盖（教务行 → JSON →
    /// `TimetableImport.parse` 必须还原星期/节次/周次/单双周），
    /// Swift 这边只做 Swift 结构 → Kotlin 结构的搬运，不再重复一份字符串拼接。
    static func timetableJSON(from plan: JwImportPlan) -> String {
        var kotlinRows: [JwCourseRowKt] = []
        for lesson in plan.lessons {
            let converted = JwCourseRowKt(
                name: lesson.name,
                teacher: lesson.teacher,
                room: lesson.room,
                campus: lesson.campus,
                weekday: Int32(lesson.weekday),
                startPeriod: Int32(lesson.startPeriod),
                endPeriod: Int32(lesson.endPeriod),
                weekStart: Int32(lesson.weekStart),
                weekEnd: Int32(lesson.weekEnd),
                parity: lesson.parity,
                courseCode: lesson.courseCode,
                credit: lesson.credit,
                category: ""
            )
            kotlinRows.append(converted)
        }
        if kotlinRows.isEmpty {
            return "{\"courses\":[]}"
        }
        return JwImportJson.shared.coursesJson(rows: kotlinRows)
    }

    /// 用 KMP 的导入器把计划再解析一遍，返回与 AppStore 同构的课程列表。
    ///
    /// `AppStore.importTimetable(_:)` 接受 JSON/CSV 文本并返回导入条数；
    /// 视图层只需要把本方法产出的文本交给它即可。
    static func importedLessonCount(in text: String) -> Int {
        let batch = TimetableImport.shared.parse(text: text)
        return batch.lessons.count
    }
}
