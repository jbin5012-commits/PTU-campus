package com.ptu.campus.shared.classroom

import com.ptu.campus.shared.CourseRules

/**
 * 空教室查询（纯函数）。对应 Android ClassroomData.roomsFor / occupiedMask /
 * roomMatches / matchStats 的逻辑，iOS 侧只做渲染。
 *
 * 调用约定：
 *  - bookings 传入「所有出现在课表里的课程」，由本对象按 week 过滤是否当周上课；
 *  - periodsCsv 为空串表示「不按节次过滤，返回全部教室」；
 *  - buildingId 为 null 表示全部教学楼。
 */
object ClassroomQuery {

    private val SUFFIX_PATTERN = Regex("[（(【\\[].*?[)）】\\]]")
    private val SPACE_PATTERN = Regex("[\\s\\u3000]")

    /** 统一教室名：去空格、去括号备注、去「教学楼/教室/楼」、统一连字符、转大写。 */
    fun norm(text: String): String {
        var value = text.trim().uppercase()
        value = SUFFIX_PATTERN.replace(value, "")
        value = SPACE_PATTERN.replace(value, "")
        value = value.replace('－', '-').replace('–', '-').replace('—', '-').replace('_', '-')
        value = value.replace("教学楼", "").replace("教室", "").replace("楼", "")
        return value
    }

    /** 课程地点可能写多个教室（"东1-101,东1-102"），逐个 token 匹配。 */
    private fun roomTokens(courseRoom: String): List<String> =
        courseRoom.split(',', '，', '、', ';', '；', '/', '|')
            .map { norm(it) }
            .filter { it.isNotEmpty() }

    fun roomMatches(courseRoom: String, roomName: String): Boolean {
        val target = norm(roomName)
        if (target.isEmpty()) return false
        return roomTokens(courseRoom).any { token -> token == target || token.contains(target) }
    }

    /** "1,2,3" → [1,2,3]，非法与越界的节次直接丢弃。 */
    fun parsePeriods(periodsCsv: String): List<Int> {
        if (periodsCsv.trim().isEmpty()) return emptyList()
        return periodsCsv.split(',', '，', ' ')
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 1..10 }
            .distinct()
            .sorted()
    }

    fun periodsToCsv(periods: List<Int>): String =
        periods.filter { it in 1..10 }.distinct().sorted().joinToString(",")

    /** 某教室在某周某天的占用位图（bit0 = 第 1 节）。 */
    fun occupiedMask(
        bookings: List<ClassroomBooking>,
        roomName: String,
        weekday: Int,
        week: Int,
    ): Int {
        var mask = 0
        for (booking in bookings) {
            if (booking.weekday != weekday) continue
            if (booking.room.trim().isEmpty()) continue
            if (!CourseRules.isActive(
                    weekStart = booking.weekStart,
                    weekEnd = booking.weekEnd,
                    parity = booking.parity,
                    weeksCsv = booking.weeksCsv,
                    week = week,
                )
            ) {
                continue
            }
            if (!roomMatches(booking.room, roomName)) continue
            for (period in booking.startPeriod..booking.endPeriod) {
                if (period in 1..10) mask = mask or (1 shl (period - 1))
            }
        }
        return mask
    }

    /** 位图 → 被占用的节次列表（用于界面解释「为什么这间被占用」）。 */
    fun occupiedPeriods(mask: Int): List<Int> {
        val out = ArrayList<Int>(10)
        for (period in 1..10) {
            if ((mask and (1 shl (period - 1))) != 0) out.add(period)
        }
        return out
    }

    /** 选中的节次是否全部空闲。 */
    fun isFree(bookings: List<ClassroomBooking>, roomName: String, weekday: Int, week: Int, periods: List<Int>): Boolean {
        if (periods.isEmpty()) return true
        val mask = occupiedMask(bookings, roomName, weekday, week)
        return periods.all { period -> (mask and (1 shl (period - 1))) == 0 }
    }

    /**
     * 按校区 / 教学楼 / 类别 / 节次筛选空闲教室。
     * periodsCsv 为空时不过滤节次（列出该教学楼全部教室）。
     */
    fun rooms(
        campus: String,
        buildingId: String?,
        category: String,
        weekday: Int,
        periodsCsv: String,
        week: Int,
        bookings: List<ClassroomBooking>,
    ): List<ClassroomRoomInfo> {
        val periods = parsePeriods(periodsCsv)
        val candidates = ArrayList<ClassroomRoomInfo>()
        for (building in ClassroomCatalog.buildings(campus)) {
            if (buildingId != null && building.id != buildingId) continue
            for (room in building.rooms) {
                candidates.add(
                    ClassroomRoomInfo(
                        buildingId = building.id,
                        building = building.name,
                        campus = building.campus,
                        name = room,
                        category = building.defaultCategory,
                    ),
                )
            }
        }
        return candidates.filter { info ->
            if (category != ClassroomCatalog.CATEGORY_ALL && info.category != category) return@filter false
            if (periods.isEmpty()) return@filter true
            isFree(bookings, info.name, weekday, week, periods)
        }
    }

    /** 每栋教学楼的空闲教室数（顺序与 ClassroomCatalog.buildings(campus) 一致）。 */
    fun freeCounts(
        campus: String,
        buildingId: String?,
        category: String,
        weekday: Int,
        periodsCsv: String,
        week: Int,
        bookings: List<ClassroomBooking>,
    ): List<ClassroomBuildingCount> {
        val free = rooms(campus, null, category, weekday, periodsCsv, week, bookings)
        val counter = HashMap<String, Int>()
        for (info in free) {
            counter[info.buildingId] = (counter[info.buildingId] ?: 0) + 1
        }
        return ClassroomCatalog.buildings(campus)
            .filter { buildingId == null || it.id == buildingId }
            .map { ClassroomBuildingCount(it.id, it.name, counter[it.id] ?: 0) }
    }

    /**
     * 课表里有几条课程的地点能被本配置识别（用于提示「课表地点写法是否被识别」）。
     * 返回可识别的课程条数。
     */
    fun matchedBookingCount(campus: String, bookings: List<ClassroomBooking>): Int {
        val roomsByCampus = ClassroomCatalog.buildings(campus).flatMap { it.rooms }
        if (roomsByCampus.isEmpty()) return 0
        return bookings.count { booking ->
            booking.room.trim().isNotEmpty() && roomsByCampus.any { roomMatches(booking.room, it) }
        }
    }
}

/** 教学楼 → 空闲教室数。 */
data class ClassroomBuildingCount(
    val buildingId: String,
    val building: String,
    val count: Int,
)
