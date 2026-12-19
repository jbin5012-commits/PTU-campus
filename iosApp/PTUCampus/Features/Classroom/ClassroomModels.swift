import Foundation
import SwiftUI
import Shared

// MARK: - Classroom screening data
//
// 空教室查询的 iOS 侧模型。教学楼目录与筛选逻辑全部来自共享 Kotlin 模块
// (com.ptu.campus.shared.classroom)，这里只做「Swift 模型 ⇄ Kotlin 模型」转换
// 与 SwiftUI 需要的展示字段。

/// 一间空闲教室（对应 ClassroomQuery.rooms 返回的 ClassroomRoomInfo）。
struct ClassroomRoom: Identifiable, Hashable {
    var buildingId: String
    var building: String
    var campus: String
    var name: String
    var category: String
    /// 当天被占用的节次（用于展开时的说明文字；空教室列表里一般为空）。
    var occupied: [Int]

    var id: String { buildingId + "|" + name }

    init(buildingId: String, building: String, campus: String, name: String, category: String, occupied: [Int] = []) {
        self.buildingId = buildingId
        self.building = building
        self.campus = campus
        self.name = name
        self.category = category
        self.occupied = occupied
    }

    /// 共享层 ClassroomRoomInfo → Swift 模型（不依赖 Kotlin 构造器的生成名）。
    init(kotlin: ClassroomRoomInfo, occupied: [Int] = []) {
        self.init(
            buildingId: kotlin.buildingId,
            building: kotlin.building,
            campus: kotlin.campus,
            name: kotlin.name,
            category: kotlin.category,
            occupied: occupied
        )
    }

    var subtitle: String {
        if occupied.isEmpty {
            return category
        }
        var text: String = "占用 第"
        for (index, period) in occupied.enumerated() {
            if index > 0 {
                text += "、"
            }
            text += String(period)
        }
        return text + " 节"
    }
}

/// 一栋教学楼（带当前条件下空闲教室数）。
struct ClassroomBuildingSummary: Identifiable, Hashable {
    var buildingId: String
    var name: String
    var campus: String
    var freeCount: Int
    var totalRooms: Int

    var id: String { buildingId }

    init(buildingId: String, name: String, campus: String, freeCount: Int, totalRooms: Int) {
        self.buildingId = buildingId
        self.name = name
        self.campus = campus
        self.freeCount = freeCount
        self.totalRooms = totalRooms
    }
}

/// 快选节次。
enum ClassroomQuickPeriod: String, CaseIterable, Identifiable {
    case morning = "上午"
    case afternoon = "下午"
    case evening = "晚上"
    case allDay = "全天"

    var id: String { rawValue }

    var periods: [Int] {
        switch self {
        case .morning: return [1, 2, 3, 4]
        case .afternoon: return [5, 6, 7, 8]
        case .evening: return [9, 10]
        case .allDay: return [1, 2, 3, 4, 5, 6, 7, 8, 9, 10]
        }
    }

    /// 判断某个节次集合是否正好等于这个快选（用于高亮）。
    func matches(_ values: [Int]) -> Bool {
        return values == periods
    }
}

// MARK: - Catalogue (thin wrappers over the shared Kotlin catalogue)

enum ClassroomShared {
    static let allCategory: String = ClassroomCatalog.shared.CATEGORY_ALL

    static var campuses: [String] {
        let list: [String] = ClassroomCatalog.shared.campuses()
        return list
    }

    static var categories: [String] {
        let list: [String] = ClassroomCatalog.shared.categories()
        return list
    }

    static func buildings(_ campus: String) -> [ClassroomBuildingSummary] {
        var out: [ClassroomBuildingSummary] = []
        let list: [ClassroomBuilding] = ClassroomCatalog.shared.buildings(campus: campus)
        for item in list {
            out.append(
                ClassroomBuildingSummary(
                    buildingId: item.id,
                    name: item.name,
                    campus: item.campus,
                    freeCount: 0,
                    totalRooms: item.rooms.count
                )
            )
        }
        return out
    }

    static func totalRooms(_ campus: String) -> Int {
        let value: Int32 = ClassroomCatalog.shared.totalRooms(campus: campus)
        return Int(value)
    }

    /// "第 3、4 节" / "3,4" → [3, 4]（交给共享逻辑清洗非法与越界节次）。
    static func parsePeriods(_ csv: String) -> [Int] {
        let values: [KotlinInt] = ClassroomQuery.shared.parsePeriods(periodsCsv: csv)
        var out: [Int] = []
        for value in values {
            out.append(Int(value.int32Value))
        }
        return out
    }

    /// [3, 4] → "3,4"（空数组表示不按节次过滤）。
    static func periodsCsv(_ periods: [Int]) -> String {
        let values: [KotlinInt] = periods.map { KotlinInt(int: Int32($0)) }
        return ClassroomQuery.shared.periodsToCsv(periods: values)
    }

    static func weekdays() -> [String] {
        let list: [String] = ["周一", "周二", "周三", "周四", "周五", "周六", "周日"]
        return list
    }

    static func weekdayName(_ weekday: Int) -> String {
        let names: [String] = ClassroomShared.weekdays()
        if weekday >= 1 && weekday <= names.count {
            return names[weekday - 1]
        }
        return "第 " + String(weekday) + " 天"
    }

    static func buildingName(id: String, campus: String) -> String {
        let list: [ClassroomBuilding] = ClassroomCatalog.shared.buildings(campus: campus)
        for building in list where building.id == id {
            return building.name
        }
        return id
    }

    /// "3、4" 这样的节次文案（用于 chip 与统计卡）。
    static func periodsLabel(_ periods: [Int]) -> String {
        if periods.isEmpty {
            return "不限节次"
        }
        let csv: String = ClassroomShared.periodsCsv(periods)
        if csv.isEmpty {
            return "不限节次"
        }
        return "第 " + csv.replacingOccurrences(of: ",", with: "、") + " 节"
    }
}

// MARK: - Query engine (Swift ⇄ Kotlin brewing)

/// 把 Swift 侧课程映射成共享模块的 ClassroomBooking 并执行查询。
enum ClassroomEngine {

    /// 周次是否落在课程的起止/单双周范围内（展示用，避免界面自己算错）。
    static func isCourseActive(weekStart: Int, weekEnd: Int, parity: String, week: Int) -> Bool {
        if week < weekStart || week > weekEnd {
            return false
        }
        let flag: String = parity.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if flag == "ODD" || flag == "单" || flag == "1" {
            return week % 2 == 1
        }
        if flag == "EVEN" || flag == "双" || flag == "2" {
            return week % 2 == 0
        }
        return true
    }

    static func bookings(_ courses: [Course]) -> [ClassroomBooking] {
        var out: [ClassroomBooking] = []
        let list: [Course] = courses
        for course in list {
            if course.room.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                continue
            }
            out.append(
                ClassroomBooking(
                    room: course.room,
                    weekday: Int32(min(max(course.weekday, 1), 7)),
                    startPeriod: Int32(min(max(course.startPeriod, 1), 10)),
                    endPeriod: Int32(min(max(course.endPeriod, 1), 10)),
                    weekStart: Int32(max(course.weekStart, 1)),
                    weekEnd: Int32(max(course.weekEnd, 1)),
                    parity: course.parity,
                    weeksCsv: course.weeksCsv
                )
            )
        }
        return out
    }

    /// 空闲教室列表（periods 为空表示不按节次过滤）。
    static func freeRooms(campus: String, buildingId: String?, category: String, weekday: Int, periods: [Int], week: Int, courses: [Course]) -> [ClassroomRoom] {
        let csv: String = ClassroomShared.periodsCsv(periods)
        let mapped: [ClassroomBooking] = bookings(courses)
        let list: [ClassroomRoomInfo] = ClassroomQuery.shared.rooms(
            campus: campus,
            buildingId: buildingId,
            category: category,
            weekday: Int32(weekday),
            periodsCsv: csv,
            week: Int32(week),
            bookings: mapped
        )
        var out: [ClassroomRoom] = []
        let infos: [ClassroomRoomInfo] = list
        for info in infos {
            out.append(ClassroomRoom(kotlin: info))
        }
        return out
    }

    /// 每栋教学楼的空闲教室数（顺序与目录一致）。
    static func buildingSummaries(campus: String, category: String, weekday: Int, periods: [Int], week: Int, courses: [Course]) -> [ClassroomBuildingSummary] {
        let csv: String = ClassroomShared.periodsCsv(periods)
        let mapped: [ClassroomBooking] = bookings(courses)
        let counts: [ClassroomBuildingCount] = ClassroomQuery.shared.freeCounts(
            campus: campus,
            buildingId: nil,
            category: category,
            weekday: Int32(weekday),
            periodsCsv: csv,
            week: Int32(week),
            bookings: mapped
        )
        let catalog: [ClassroomBuilding] = ClassroomCatalog.shared.buildings(campus: campus)
        var out: [ClassroomBuildingSummary] = []
        for building in catalog {
            var free: Int = 0
            for count in counts where count.buildingId == building.id {
                free = Int(count.count)
            }
            out.append(
                ClassroomBuildingSummary(
                    buildingId: building.id,
                    name: building.name,
                    campus: building.campus,
                    freeCount: free,
                    totalRooms: building.rooms.count
                )
            )
        }
        return out
    }

    /// 某教室在指定星期/周次被占用的节次（展开楼栋时的说明用）。
    static func occupiedPeriods(courses: [Course], roomName: String, weekday: Int, week: Int) -> [Int] {
        let all: [ClassroomBooking] = bookings(courses)
        let mask: Int32 = ClassroomQuery.shared.occupiedMask(
            bookings: all,
            roomName: roomName,
            weekday: Int32(weekday),
            week: Int32(week)
        )
        let values: [KotlinInt] = ClassroomQuery.shared.occupiedPeriods(mask: mask)
        var out: [Int] = []
        for value in values {
            out.append(Int(value.int32Value))
        }
        return out
    }

    /// 课表里有几门课的地点能被当前校区的教室目录识别。
    static func matchedCourseCount(campus: String, courses: [Course]) -> Int {
        let mapped: [ClassroomBooking] = bookings(courses)
        let count: Int32 = ClassroomQuery.shared.matchedBookingCount(campus: campus, bookings: mapped)
        return Int(count)
    }
}
