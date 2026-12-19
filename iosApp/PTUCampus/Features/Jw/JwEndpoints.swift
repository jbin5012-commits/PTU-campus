//
//  JwEndpoints.swift
//  PTUCampus
//
//  教务接口的**请求体**与**展示排序**。
//
//  JwLoginClient.swift 里的 `JwEndpoints` 放的是域名/路径常量；
//  这里放的是每次查询要带的表单字段（逐字照抄 Android `JwClient`）与结果整理。
//
//  为什么单独一个文件：
//  - 表单字段是「协议的一部分」，改错一个键名接口就返回空数组，值得集中在一处审查；
//  - 排序/分组是纯函数，放在这里便于在 Swift 侧单测（KMP 那边也有同名实现，
//    这里保留 Swift 版本是因为 UI 需要在每次筛选时重排，不必跨桥）。
//

import Foundation

/// 教务查询的参数与结果整理。
enum JwServiceImpl {

    // MARK: - 课表

    /// `/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151` 的 POST 表单。
    static func timetablePairs(xnm: String, xqm: String) -> [(String, String)] {
        return [
            ("xnm", xnm),
            ("xqm", xqm),
            ("kzlx", "ck"),
            ("xsdm", ""),
            ("kclbdm", ""),
            ("kclxdm", "")
        ]
    }

    // MARK: - 考试

    /// `/kwgl/kscx_cxXsksxxIndex.html?doType=query` 的 POST 表单。
    /// `nd` 是毫秒时间戳（服务端用它防缓存），必须每次变化。
    static func examPairs(xnm: String, xqm: String) -> [(String, String)] {
        let now = UInt64(Date().timeIntervalSince1970 * 1000)
        return [
            ("xnm", xnm),
            ("xqm", xqm),
            ("ksmcdmb_id", ""),
            ("kch", ""),
            ("kc", ""),
            ("ksrq", ""),
            ("kkbm_id", ""),
            ("_search", "false"),
            ("nd", "\(now)"),
            ("queryModel.showCount", "200"),
            ("queryModel.currentPage", "1"),
            ("queryModel.sortName", ""),
            ("queryModel.sortOrder", "asc"),
            ("time", "0")
        ]
    }

    // MARK: - 成绩

    /// `/cjcx/cjcx_cxXsgrcj.html?doType=query&gnmkdm=N305005` 的 POST 表单。
    static func gradePairs(xnm: String, xqm: String) -> [(String, String)] {
        let now = UInt64(Date().timeIntervalSince1970 * 1000)
        return [
            ("xnm", xnm),
            ("xqm", xqm),
            ("kcmc", ""),
            ("sfzgcj", ""),
            ("kcbj", ""),
            ("kcbm", ""),
            ("xsfs", ""),
            ("zscjl", ""),
            ("zscjr", ""),
            ("pkey", ""),
            ("_search", "false"),
            ("nd", "\(now)"),
            ("queryModel.showCount", "100"),
            ("queryModel.currentPage", "1"),
            ("queryModel.sortName", ""),
            ("queryModel.sortOrder", "asc"),
            ("time", "0")
        ]
    }

    // MARK: - 空教室（可选能力，界面暂未开放）

    /// 校区 id：紫霄 / 学园（与 Android `JwClient.XQH_*` 一致）。
    static let campusZiXiao = "A6CFC2903F07009EE0537F000001009E"
    static let campusXueYuan = "1"

    /// `/cdjy/cdjy_cxKxcdlb.html?doType=query` 的 POST 表单。
    /// `zcd` 是周次位掩码、`jcd` 是节次位掩码（第 N 周/节 → bit N-1）。
    static func roomPairs(xqhId: String, xnm: String, xqm: String, week: Int, weekday: Int, periods: [Int]) -> [(String, String)] {
        let now = UInt64(Date().timeIntervalSince1970 * 1000)
        return [
            ("xqh_id", xqhId),
            ("xnm", xnm),
            ("xqm", xqm),
            ("cdlb_id", ""),
            ("lh", ""),
            ("jyfs", "0"),
            ("zcd", "\(weekMask(week))"),
            ("xqj", "\(weekday)"),
            ("jcd", "\(periodMask(periods))"),
            ("_search", "false"),
            ("nd", "\(now)"),
            ("queryModel.showCount", "500"),
            ("queryModel.currentPage", "1"),
            ("queryModel.sortName", "cdbh"),
            ("queryModel.sortOrder", "asc"),
            ("time", "0")
        ]
    }

    /// 第 N 周 → bit N-1（1..30）。
    static func weekMask(_ week: Int) -> Int64 {
        if week < 1 || week > 30 {
            return 0
        }
        let shift: Int64 = Int64(week - 1)
        return Int64(1) << shift
    }

    /// 第 N 节 → bit N-1（1..10）。
    static func periodMask(_ periods: [Int]) -> Int64 {
        var mask: Int64 = 0
        for period in periods {
            if period >= 1 && period <= 10 {
                let shift: Int64 = Int64(period - 1)
                mask = mask | (Int64(1) << shift)
            }
        }
        return mask
    }

    // MARK: - 错误文案

    static func describe(_ error: Error) -> String {
        if let httpError = error as? JwHttpError {
            return httpError.errorDescription ?? "未知错误"
        }
        return error.localizedDescription
    }

    // MARK: - 结果整理

    /// 把 KMP 已经夹好的值再兜一层（防御异常数据让 SwiftUI 的下标越界）。
    static func clamp(_ snapshot: JwTimetableSnapshot) -> JwTimetableSnapshot {
        var out = snapshot
        var rows: [JwCourseRowKt] = []
        for row in snapshot.courses {
            var copy = row
            copy.weekday = min(max(copy.weekday, 1), 7)
            copy.startPeriod = min(max(copy.startPeriod, 1), 10)
            copy.endPeriod = min(max(copy.endPeriod, copy.startPeriod), 10)
            copy.weekStart = min(max(copy.weekStart, 1), 30)
            copy.weekEnd = min(max(copy.weekEnd, copy.weekStart), 30)
            if copy.parity != "ODD" && copy.parity != "EVEN" {
                copy.parity = "ALL"
            }
            rows.append(copy)
        }
        out.courses = rows
        return out
    }
}

// MARK: - 展示用排序 / 分组

extension JwBridge {

    /// 成绩排序：按分数降序，非数值分排末尾，同分按课程名。
    /// 与 KMP `JwParse.sortGrades(rows, byScore = true)` 同口径，
    /// 但在 Swift 侧实现是为了避免每次切换排序都跨桥。
    static func sortGradesDescending(_ rows: [JwGrade]) -> [JwGrade] {
        if rows.count < 2 {
            return rows
        }
        return rows.sorted { left, right in
            let a = left.numericScore ?? -1
            let b = right.numericScore ?? -1
            if a != b {
                return a > b
            }
            return left.name < right.name
        }
    }

    /// 按课程名排序（同一门课的重修记录相邻）。
    static func sortGradesByName(_ rows: [JwGrade]) -> [JwGrade] {
        if rows.count < 2 {
            return rows
        }
        return rows.sorted { $0.name < $1.name }
    }

    /// 按学期分组，组序按学期文本首次出现的顺序（与 KMP `groupGradesByTerm` 一致）；
    /// 学期为空的行归入「学期未标注」。
    static func groupGradesByTerm(_ rows: [JwGrade]) -> [(term: String, rows: [JwGrade])] {
        var order: [String] = []
        var buckets: [String: [JwGrade]] = [:]
        for row in rows {
            let key = row.term.isEmpty ? "学期未标注" : row.term
            if buckets[key] == nil {
                buckets[key] = []
                order.append(key)
            }
            var bucket = buckets[key] ?? []
            bucket.append(row)
            buckets[key] = bucket
        }
        var out: [(term: String, rows: [JwGrade])] = []
        for key in order {
            out.append((key, buckets[key] ?? []))
        }
        return out
    }

    /// 考试排序：日期 + 开始时间升序，同时间按课程名；没日期的排最后。
    static func sortExams(_ rows: [JwExam]) -> [JwExam] {
        return rows.sorted { left, right in
            let a = left.date.isEmpty ? "9999-99-99" : left.date
            let b = right.date.isEmpty ? "9999-99-99" : right.date
            if a != b {
                return a < b
            }
            if left.start != right.start {
                return left.start < right.start
            }
            return left.name < right.name
        }
    }

    /// 按当前时间拆成「未开考 / 已结束」，组内按时间升序。
    static func splitExams(_ rows: [JwExam], now: Date) -> (upcoming: [JwExam], past: [JwExam]) {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone.current
        formatter.dateFormat = "yyyy-MM-dd"
        let today = formatter.string(from: now)
        let clockFormatter = DateFormatter()
        clockFormatter.locale = Locale(identifier: "en_US_POSIX")
        clockFormatter.timeZone = TimeZone.current
        clockFormatter.dateFormat = "HH:mm"
        let nowTime = clockFormatter.string(from: now)

        var upcoming: [JwExam] = []
        var past: [JwExam] = []
        for row in sortExams(rows) {
            if row.date.isEmpty {
                past.append(row)
                continue
            }
            let ended = row.date < today || (row.date == today && row.start < nowTime)
            if ended {
                past.append(row)
            } else {
                upcoming.append(row)
            }
        }
        return (upcoming, past)
    }

    /// 课表按星期分组（周一…周日，1...7），空的天也会出现，方便界面固定 7 行。
    static func groupCoursesByWeekday(_ rows: [JwCourseRowKt]) -> [(weekday: Int, rows: [JwCourseRowKt])] {
        var out: [(weekday: Int, rows: [JwCourseRowKt])] = []
        for day in 1...7 {
            let dayRows = rows
                .filter { $0.weekday == day }
                .sorted { left, right in
                    if left.startPeriod != right.startPeriod {
                        return left.startPeriod < right.startPeriod
                    }
                    return left.name < right.name
                }
            out.append((day, dayRows))
        }
        return out
    }

    /// 课程周次展示："1-16" / "1-16 单" / "1-16 双"。
    static func weeksLabel(_ row: JwCourseRowKt) -> String {
        var text = row.weekStart == row.weekEnd ? "\(row.weekStart)周" : "\(row.weekStart)-\(row.weekEnd)周"
        if row.parity == "ODD" {
            text += " 单"
        } else if row.parity == "EVEN" {
            text += " 双"
        }
        return text
    }

    /// 节次展示："3-4 节" / "3 节"。
    static func periodsLabel(_ row: JwCourseRowKt) -> String {
        if row.startPeriod == row.endPeriod {
            return "\(row.startPeriod) 节"
        }
        return "\(row.startPeriod)-\(row.endPeriod) 节"
    }
}
