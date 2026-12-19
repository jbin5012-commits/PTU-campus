//
//  JwModels.swift
//  PTUCampus
//
//  教务系统的 Swift 侧视图模型：成绩、考试、课表、学期、同步状态。
//
//  数据本体（字段名、解析规则）都在 KMP 的 `JwParse` 里，本文件只做两件事：
//   1. 把 Kotlin 对象摊平成 Swift 值类型（避免 SwiftUI 视图里到处出现 `Kotlin*` 类型）；
//   2. 放纯展示用的计算属性（分组、排序后的展示串）。
//
//  注意：KMP 生成的类型名以 `Kotlin` 前缀出现在 Swift 侧，
//  Int 参数是 `Int32`，可空 Int 是 `KotlinInt?`，列表是 `[T]`（Kotlin 的 List 映射成 Swift Array）。
//

import Foundation

// MARK: - 学期

/// 教务学年学期。`xnm` 形如 "2026"，`xqm` 是 "3"（第 1 学期）或 "12"（第 2 学期）。
struct JwSemester: Identifiable, Hashable {
    var xnm: String
    var xqm: String
    var label: String

    var id: String {
        return "\(xnm)-\(xqm)"
    }
}

extension JwSemester {

    /// 与 Android `JwParser.termOptions()` 同序：8 月及以后算新学年第一学期，
    /// 返回当前学年 + 上一学年共 4 项（最近的排最前）。
    /// 年份由调用方传入而不是这里取系统时钟，方便单测与跨年时对齐。
    static func options(year: Int, month: Int) -> [JwSemester] {
        let start = month >= 8 ? year : year - 1
        var out: [JwSemester] = []
        var y = start
        while y >= start - 1 {
            out.append(JwSemester(xnm: "\(y)", xqm: "3", label: "\(y)-\(y + 1) 学年 第1学期"))
            out.append(JwSemester(xnm: "\(y)", xqm: "12", label: "\(y)-\(y + 1) 学年 第2学期"))
            y -= 1
        }
        return out
    }

    /// 当前时间对应的默认学期（选项列表的第一项）。
    static func current(now: Date = Date()) -> JwSemester {
        let calendar = Calendar(identifier: .gregorian)
        let parts = calendar.dateComponents([.year, .month], from: now)
        let year = parts.year ?? 2026
        let month = parts.month ?? 1
        let options = JwSemester.options(year: year, month: month)
        if let first = options.first {
            return first
        }
        return JwSemester(xnm: "\(year)", xqm: "3", label: "\(year)-\(year + 1) 学年 第1学期")
    }
}

// MARK: - 成绩

/// 一条成绩。字段与 KMP `JwGradeRow` 一一对应。
struct JwGrade: Identifiable, Hashable {
    var id: String
    var name: String
    var code: String
    var credit: String
    var score: String
    var gpa: String
    var category: String
    var nature: String
    var term: String
    var examType: String

    /// 学分转 Double；"4" / "4.0" 都认，空或异常返回 0。
    var creditValue: Double {
        return Double(credit.trimmingCharacters(in: .whitespacesAndNewlines)) ?? 0
    }

    /// 数值分；「优秀」「合格」等返回 nil。
    var numericScore: Double? {
        let trimmed = score.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return nil }
        return Double(trimmed)
    }

    /// 是否及格；无法判断返回 nil。与 KMP `gradePassed` 同口径：
    /// 数值 ≥ 60；五级制「优秀/良好/中等/及格/合格/通过/P」算过；
    /// 「不合格/不及格/不通过/F」算没过。
    var passed: Bool? {
        let trimmed = score.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return nil }
        if let value = Double(trimmed) {
            return value >= 60
        }
        if trimmed == "优秀" || trimmed == "良好" || trimmed == "中等" || trimmed == "及格" {
            return true
        }
        if trimmed == "合格" || trimmed == "通过" || trimmed == "P" {
            return true
        }
        if trimmed == "不合格" || trimmed == "不及格" || trimmed == "不通过" || trimmed == "F" {
            return false
        }
        if trimmed.contains("不及格") || trimmed.contains("不合格") {
            return false
        }
        return nil
    }

    var scoreText: String {
        return score.isEmpty ? "—" : score
    }
}

/// 成绩汇总，算法与 KMP `JwParse.summarizeGrades` 一致（Android GradesScreen 口径）。
struct JwGradeSummary: Hashable {
    var count: Int
    var credits: Double
    var weightedAverage: Double
    var averageGpa: Double
    var passed: Int

    var weightedAverageText: String {
        return String(format: "%.2f", weightedAverage)
    }

    var gpaText: String {
        return String(format: "%.2f", averageGpa)
    }

    var creditsText: String {
        return String(format: "%.0f", credits)
    }

    static let empty = JwGradeSummary(count: 0, credits: 0, weightedAverage: 0, averageGpa: 0, passed: 0)
}

extension JwGradeSummary {

    static func summarize(_ rows: [JwGrade]) -> JwGradeSummary {
        var credits = 0.0
        var weighted = 0.0
        var numericSum = 0.0
        var numericCount = 0
        var gpaSum = 0.0
        var gpaCount = 0
        var passed = 0
        for row in rows {
            let credit = Double(row.credit) ?? 0
            credits += credit
            if let value = row.numericScore {
                numericSum += value
                numericCount += 1
                weighted += value * credit
            }
            if let gpa = Double(row.gpa), !gpa.isNaN, !gpa.isInfinite {
                gpaSum += gpa
                gpaCount += 1
            }
            if row.passed == true {
                passed += 1
            }
        }
        var average = 0.0
        if credits > 0 {
            average = weighted / credits
        } else if numericCount > 0 {
            average = numericSum / Double(numericCount)
        }
        if average.isNaN || average.isInfinite {
            average = 0
        }
        var gpaAverage = gpaCount > 0 ? gpaSum / Double(gpaCount) : 0
        if gpaAverage.isNaN || gpaAverage.isInfinite {
            gpaAverage = 0
        }
        return JwGradeSummary(
            count: rows.count,
            credits: credits,
            weightedAverage: average,
            averageGpa: gpaAverage,
            passed: passed
        )
    }
}

// MARK: - 考试

/// 一场考试。字段与 KMP `JwExamRow` 一一对应；`date` 为空表示教务没给日期（应丢弃）。
struct JwExam: Identifiable, Hashable {
    var name: String
    var date: String
    var start: String
    var end: String
    var room: String
    var seat: String
    var method: String
    var teacher: String
    var campus: String
    var examName: String
    var courseCode: String

    /// 稳定 id：科目 + 日期 + 开始时间。重复同步不会重复插卡。
    var id: String {
        return "\(courseCode)|\(name)|\(date)|\(start)"
    }

    /// "2026-11-11 19:00-21:00"；时间缺失时只显示日期。
    var timeText: String {
        if start.isEmpty && end.isEmpty {
            return date
        }
        if end.isEmpty || end == start {
            return "\(date) \(start)"
        }
        return "\(date) \(start)-\(end)"
    }

    /// 考试开始的绝对时间；日期非法返回 nil。
    var startDate: Date? {
        if date.isEmpty { return nil }
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone.current
        formatter.dateFormat = "yyyy-MM-dd HH:mm"
        let clock = start.isEmpty ? "00:00" : start
        return formatter.date(from: "\(date) \(clock)")
    }
}

// MARK: - 课表

/// 课表一行（kbList）。周次已经由 KMP 拆成「连续区间 + 奇偶」。
struct JwCourseRowKt: Hashable {
    var name: String
    var teacher: String
    var room: String
    var campus: String
    var weekday: Int
    var startPeriod: Int
    var endPeriod: Int
    var weekStart: Int
    var weekEnd: Int
    var parity: String
    var courseCode: String
    var credit: String
    var category: String
}

/// 实践课 / 网络课（sjkList）：没有节次，只能列清单。
struct JwPracticeRowKt: Hashable {
    var name: String
    var teacher: String
    var weeks: String
    var campus: String
    var credit: String
    var category: String
}

/// 一次课表抓取的结果。
struct JwTimetableSnapshot {
    var courses: [JwCourseRowKt] = []
    var practice: [JwPracticeRowKt] = []
    var dropped: Int = 0
    var hasKbList: Bool = false

    var isEmpty: Bool {
        return courses.isEmpty && practice.isEmpty
    }
}

// MARK: - 学生信息

struct JwStudentIdentity: Hashable {
    var name: String
    var classInfo: String

    static let empty = JwStudentIdentity(name: "", classInfo: "")
}

// MARK: - 登录阶段

/// 登录链路的分阶段提示（对应 Android 的 `stage` 文案）。
enum JwLoginStage: String {
    case idle = ""
    case captcha = "正在获取验证码…"
    case sso = "统一身份认证中…"
    case webvpn = "经 WebVPN 建立会话…"
    case ticket = "获取教务票据…"
    case sso2 = "教务单点登录中…"
    case done = "登录成功"

    var text: String {
        return rawValue
    }
}
