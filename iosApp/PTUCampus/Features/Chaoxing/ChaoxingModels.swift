//
//  ChaoxingModels.swift
//  PTUCampus
//
//  学习通模块的 Swift 侧模型。
//
//  为什么又定义一套而不是直接用 KMP 的 `CxAssignment`：同步过程中要「先解析、
//  再补详情页截止时间」，需要可变字段；Kotlin data class 在 Swift 里没有 copy，
//  硬改很别扭。所以 Swift 只信 KMP 的解析函数（ChaoxingParser），数据结构在这里。
//

import Foundation

struct CxCourseItem: Identifiable, Hashable {
    var courseId: String
    var classId: String
    var name: String
    var teacher: String

    var id: String { "\(courseId)/\(classId)" }
    var displayName: String { name.isEmpty ? "课程 \(courseId)" : name }
}

struct CxAssignmentItem: Identifiable, Hashable {
    var id: String
    var subject: String
    var title: String
    /// 毫秒时间戳；0 表示还没拿到真实截止时间。
    var dueAt: Int64
    var submitted: Bool
    var taskRef: String
    var detailPath: String
    var score: String
    var listDate: String

    var dueDate: Date? {
        guard dueAt > 0 else { return nil }
        return Date(timeIntervalSince1970: Double(dueAt) / 1000)
    }
}

struct CxExamItem: Identifiable, Hashable {
    var id: String
    var name: String
    var subject: String
    var startAt: Int64
    var endAt: Int64
    var room: String

    var startDate: Date { Date(timeIntervalSince1970: Double(startAt) / 1000) }
    var endDate: Date { Date(timeIntervalSince1970: Double(endAt > 0 ? endAt : startAt) / 1000) }
}

struct ChaoxingLoginResult {
    var ok: Bool
    var message: String
}

struct ChaoxingSyncOutcome {
    var ok: Bool
    var assignments: [CxAssignmentItem] = []
    var exams: [CxExamItem] = []
    var courses: [CxCourseItem] = []
    var errors: [String] = []
    var syncedAt: Date = Date()
    var elapsedMs: Int = 0
    var detailFetched: Int = 0
    var detailCached: Int = 0

    var pendingCount: Int { assignments.filter { !$0.submitted }.count }

    func failure(_ message: String) -> ChaoxingSyncOutcome {
        var copy = self
        copy.ok = false
        copy.errors = [message]
        return copy
    }
}
