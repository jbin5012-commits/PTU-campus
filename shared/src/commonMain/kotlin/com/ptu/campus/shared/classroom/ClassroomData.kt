package com.ptu.campus.shared.classroom

/**
 * 莆田学院教学楼配置（与 Android ClassroomData 的楼栋/教室命名保持一致）。
 *
 * 教室占用完全由「已导入的课表」推算：同一星期、同一周次、节次有重叠、且课程地点能
 * 匹配到该教室的，对应节次计为占用。没有导入的课程不会凭空出现，也不使用随机数据。
 */
data class ClassroomBuilding(
    val id: String,
    val name: String,
    val campus: String,
    val defaultCategory: String,
    val rooms: List<String>,
)

/** 一间具体教室。campus 一并带出，省得界面反复按楼栋反查。 */
data class ClassroomRoomInfo(
    val buildingId: String,
    val building: String,
    val campus: String,
    val name: String,
    val category: String,
)

/**
 * 一门课在本地的占用信息（Swift 侧由 Course 映射而来）。
 * weeksCsv 为空时按 weekStart..weekEnd + parity 判断；非空则以精确周次为准。
 */
data class ClassroomBooking(
    val room: String,
    val weekday: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val weekStart: Int,
    val weekEnd: Int,
    val parity: String,
    val weeksCsv: String,
)

object ClassroomCatalog {
    const val CAMPUS_ZIXIAO: String = "紫霄校区"
    const val CAMPUS_XUEYUAN: String = "学园校区"
    const val CATEGORY_ALL: String = "全部类别"

    private fun rooms(prefix: String, floors: Int = 4, perFloor: Int = 4): List<String> {
        val out = ArrayList<String>(floors * perFloor)
        for (floor in 1..floors) {
            for (index in 1..perFloor) {
                val suffix = if (index < 10) "0$index" else "$index"
                out.add("$prefix-$floor$suffix")
            }
        }
        return out
    }

    private val ZIXIAO: List<ClassroomBuilding> = listOf(
        ClassroomBuilding("zx_e1", "东1教学楼", CAMPUS_ZIXIAO, "普通教室", rooms("东1")),
        ClassroomBuilding("zx_e2", "东2教学楼", CAMPUS_ZIXIAO, "普通教室", rooms("东2")),
        ClassroomBuilding("zx_e3", "东3教学楼", CAMPUS_ZIXIAO, "多媒体教室", rooms("东3")),
        ClassroomBuilding("zx_e4", "东4教学楼", CAMPUS_ZIXIAO, "多媒体教室", rooms("东4")),
        ClassroomBuilding("zx_e5", "东5教学楼", CAMPUS_ZIXIAO, "普通教室", rooms("东5")),
        ClassroomBuilding("zx_e6", "东6教学楼", CAMPUS_ZIXIAO, "多媒体教室", rooms("东6")),
        ClassroomBuilding("zx_w1", "西1教学楼", CAMPUS_ZIXIAO, "普通教室", rooms("西1")),
        ClassroomBuilding("zx_w2", "西2教学楼", CAMPUS_ZIXIAO, "多媒体教室", rooms("西2")),
        ClassroomBuilding("zx_w3", "西3教学楼", CAMPUS_ZIXIAO, "机房", rooms("西3", 3, 3)),
        ClassroomBuilding("zx_w4", "西4教学楼", CAMPUS_ZIXIAO, "实验室", rooms("西4", 3, 3)),
        ClassroomBuilding("zx_w5", "西5教学楼", CAMPUS_ZIXIAO, "普通教室", rooms("西5")),
    )

    private val XUEYUAN: List<ClassroomBuilding> = listOf(
        ClassroomBuilding("xy_c1", "中区1号楼", CAMPUS_XUEYUAN, "普通教室", rooms("中1", 4, 3)),
        ClassroomBuilding("xy_c2", "中区2号楼", CAMPUS_XUEYUAN, "多媒体教室", rooms("中2", 4, 3)),
        ClassroomBuilding("xy_c3", "中区3号楼", CAMPUS_XUEYUAN, "普通教室", rooms("中3", 4, 3)),
        ClassroomBuilding("xy_n1", "北区1号楼", CAMPUS_XUEYUAN, "普通教室", rooms("北1", 4, 3)),
        ClassroomBuilding("xy_n2", "北区2号楼", CAMPUS_XUEYUAN, "多媒体教室", rooms("北2", 4, 3)),
        ClassroomBuilding("xy_s1", "南区1号楼", CAMPUS_XUEYUAN, "普通教室", rooms("南1", 4, 3)),
        ClassroomBuilding("xy_s2", "南区2号楼", CAMPUS_XUEYUAN, "实验室", rooms("南2", 3, 2)),
    )

    private val ALL: List<ClassroomBuilding> = ZIXIAO + XUEYUAN

    fun campuses(): List<String> = listOf(CAMPUS_ZIXIAO, CAMPUS_XUEYUAN)

    fun categories(): List<String> = listOf(CATEGORY_ALL, "普通教室", "多媒体教室", "机房", "实验室")

    fun allBuildings(): List<ClassroomBuilding> = ALL

    fun buildings(campus: String): List<ClassroomBuilding> {
        val key = campus.trim()
        return ALL.filter { it.campus == key }
    }

    fun building(id: String): ClassroomBuilding? = ALL.firstOrNull { it.id == id }

    fun totalRooms(campus: String): Int = buildings(campus).sumOf { it.rooms.size }
}
