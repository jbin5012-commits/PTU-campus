package com.ptu.campus.data

/**
 * 莆田学院教学楼配置 + 空教室推算。
 *
 * 楼栋与校区按学校公开名称配置（紫霄校区 / 学园校区）；教室占用状态完全由
 * 「已导入的课表」推算：同一星期、同一周次、节次有重叠、且课程地点能匹配到该教室的，
 * 对应节次计为占用。没有导入的课程不会凭空出现，也不使用任何随机/演示占用数据。
 */
object ClassroomData {
    data class Building(
        val id: String,
        val name: String,
        val campus: String,
        val defaultCategory: String,
        val rooms: List<String>,
    )

    data class RoomInfo(
        val buildingId: String,
        val building: String,
        val name: String,
        val category: String,
    )

    const val CAMPUS_ZIXIAO = "紫霄校区"
    const val CAMPUS_XUEYUAN = "学园校区"
    val CAMPUSES = listOf(CAMPUS_ZIXIAO, CAMPUS_XUEYUAN)
    val CATEGORIES = listOf("全部类别", "普通教室", "多媒体教室", "机房", "实验室")

    private fun rooms(prefix: String, floors: Int = 4, perFloor: Int = 4): List<String> =
        (1..floors).flatMap { f -> (1..perFloor).map { r -> "$prefix-$f${if (r < 10) "0$r" else "$r"}" } }

    private val zixiao = listOf(
        Building("zx_e1", "东1教学楼", CAMPUS_ZIXIAO, "普通教室", rooms("东1")),
        Building("zx_e2", "东2教学楼", CAMPUS_ZIXIAO, "普通教室", rooms("东2")),
        Building("zx_e3", "东3教学楼", CAMPUS_ZIXIAO, "多媒体教室", rooms("东3")),
        Building("zx_e4", "东4教学楼", CAMPUS_ZIXIAO, "多媒体教室", rooms("东4")),
        Building("zx_e5", "东5教学楼", CAMPUS_ZIXIAO, "普通教室", rooms("东5")),
        Building("zx_e6", "东6教学楼", CAMPUS_ZIXIAO, "多媒体教室", rooms("东6")),
        Building("zx_w1", "西1教学楼", CAMPUS_ZIXIAO, "普通教室", rooms("西1")),
        Building("zx_w2", "西2教学楼", CAMPUS_ZIXIAO, "多媒体教室", rooms("西2")),
        Building("zx_w3", "西3教学楼", CAMPUS_ZIXIAO, "机房", rooms("西3", 3, 3)),
        Building("zx_w4", "西4教学楼", CAMPUS_ZIXIAO, "实验室", rooms("西4", 3, 3)),
        Building("zx_w5", "西5教学楼", CAMPUS_ZIXIAO, "普通教室", rooms("西5")),
    )

    private val xueyuan = listOf(
        Building("xy_c1", "中区1号楼", CAMPUS_XUEYUAN, "普通教室", rooms("中1", 4, 3)),
        Building("xy_c2", "中区2号楼", CAMPUS_XUEYUAN, "多媒体教室", rooms("中2", 4, 3)),
        Building("xy_c3", "中区3号楼", CAMPUS_XUEYUAN, "普通教室", rooms("中3", 4, 3)),
        Building("xy_n1", "北区1号楼", CAMPUS_XUEYUAN, "普通教室", rooms("北1", 4, 3)),
        Building("xy_n2", "北区2号楼", CAMPUS_XUEYUAN, "多媒体教室", rooms("北2", 4, 3)),
        Building("xy_s1", "南区1号楼", CAMPUS_XUEYUAN, "普通教室", rooms("南1", 4, 3)),
        Building("xy_s2", "南区2号楼", CAMPUS_XUEYUAN, "实验室", rooms("南2", 3, 2)),
    )

    val buildings: List<Building> = zixiao + xueyuan

    fun buildingsIn(campus: String): List<Building> = buildings.filter { it.campus == campus }

    /** 统一教室名的写法：去空格、去括号备注、去「教学楼/教室/楼」、统一连字符、转大写。 */
    private fun norm(s: String): String = s.trim().uppercase()
        .replace(Regex("[（(【\\[].*?[)）】\\]]"), "")
        .replace(Regex("[\\s\\u3000]"), "")
        .replace('－', '-').replace('–', '-').replace('—', '-').replace('_', '-')
        .replace("教学楼", "").replace("教室", "").replace("楼", "")

    /** 一门课的地点可能写了多个教室（"东1-101,东1-102" 或 "东1-101、东1-102"），拆开逐个匹配。 */
    private fun courseRoomTokens(room: String): List<String> =
        room.split(',', '，', '、', ';', '；', '/', '|').map { norm(it) }.filter { it.isNotEmpty() }

    private fun roomMatches(courseRoom: String, roomName: String): Boolean {
        val target = norm(roomName)
        if (target.isEmpty()) return false
        return courseRoomTokens(courseRoom).any { tok -> tok == target || tok.contains(target) }
    }

    /** 某教室在某周某天的占用位图（bit0 = 第 1 节），只看课表，不含人工覆盖。 */
    fun occupiedMaskFromTimetable(courses: List<Course>, roomName: String, weekday: Int, week: Int): Int {
        var mask = 0
        courses.forEach { c ->
            if (c.weekday == weekday && c.activeInWeek(week) && c.room.isNotBlank() && roomMatches(c.room, roomName)) {
                for (p in c.startPeriod..c.endPeriod) if (p in 1..10) mask = mask or (1 shl (p - 1))
            }
        }
        return mask
    }

    /** 占用该教室的课程（用于界面解释「为什么这间被占用」）。 */
    fun occupyingCourses(courses: List<Course>, roomName: String, weekday: Int, week: Int): List<Course> =
        courses.filter { it.weekday == weekday && it.activeInWeek(week) && it.room.isNotBlank() && roomMatches(it.room, roomName) }
            .sortedBy { it.startPeriod }

    /** 某教室在某周某天的占用位图：人工覆盖（classroomOverrides）优先，否则按已导入课表推算。 */
    fun occupiedMask(
        courses: List<Course>,
        buildingId: String,
        room: String,
        weekday: Int,
        week: Int,
        overrides: Map<String, String>,
    ): Int {
        val key = "$buildingId|$room|$weekday|$week"
        overrides[key]?.toIntOrNull()?.let { return it }
        return occupiedMaskFromTimetable(courses, room, weekday, week)
    }

    fun categoryOf(building: Building, room: String): String = building.defaultCategory

    fun roomsFor(
        campus: String,
        buildingId: String?,       // null = all buildings
        category: String,          // 全部类别 or specific
        weekday: Int,              // 1..7
        periods: Set<Int>,         // selected periods
        week: Int,
        overrides: Map<String, String> = emptyMap(),
        courses: List<Course> = emptyList(),
    ): List<RoomInfo> {
        val list = buildingsIn(campus)
            .filter { buildingId == null || it.id == buildingId }
            .flatMap { b ->
                b.rooms.map { r -> RoomInfo(b.id, b.name, r, categoryOf(b, r)) }
            }
            .filter { category == "全部类别" || it.category == category }
        if (periods.isEmpty()) return list
        return list.filter { info ->
            val mask = occupiedMask(courses, info.buildingId, info.name, weekday, week, overrides)
            periods.all { p -> p in 1..10 && (mask and (1 shl (p - 1))) == 0 }
        }
    }

    /** Free-room count per building for the current filter (category + periods respected). */
    fun freeCountByBuilding(
        campus: String,
        category: String,
        weekday: Int,
        periods: Set<Int>,
        week: Int,
        buildingId: String?,
        overrides: Map<String, String>,
        courses: List<Course> = emptyList(),
    ): Map<String, Int> {
        val list = roomsFor(campus, buildingId, category, weekday, periods, week, overrides, courses)
        val grouped = list.groupingBy { it.buildingId }.eachCount()
        return buildingsIn(campus).filter { buildingId == null || it.id == buildingId }
            .associate { it.id to (grouped[it.id] ?: 0) }
    }

    fun totalRooms(campus: String): Int = buildingsIn(campus).sumOf { it.rooms.size }

    /**
     * 课表里能匹配到本配置教室的课程数（用于提示用户「课表地点写法是否被识别」）。
     * 返回匹配上的课程条目数，以及去重后的教室数。
     */
    fun matchStats(campus: String, courses: List<Course>): Pair<Int, Int> {
        val all = buildingsIn(campus).flatMap { b -> b.rooms.map { b.id to it } }
        var courseHits = 0
        val hitRooms = HashSet<String>()
        courses.forEach { c ->
            if (c.room.isBlank()) return@forEach
            val hit = all.firstOrNull { (_, room) -> roomMatches(c.room, room) }
            if (hit != null) {
                courseHits++
                hitRooms.add(hit.second)
            }
        }
        return courseHits to hitRooms.size
    }
}
