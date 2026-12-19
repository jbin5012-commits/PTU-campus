package com.ptu.campus.shared.classroom

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ClassroomLogicTest {

    private fun booking(
        room: String,
        weekday: Int = 1,
        startPeriod: Int = 1,
        endPeriod: Int = 2,
        weekStart: Int = 1,
        weekEnd: Int = 20,
        parity: String = "ALL",
        weeksCsv: String = "",
    ) = ClassroomBooking(room, weekday, startPeriod, endPeriod, weekStart, weekEnd, parity, weeksCsv)

    // MARK: - 目录

    @Test
    fun catalogMatchesAndroidRoomCounts() {
        assertEquals(162, ClassroomCatalog.totalRooms(ClassroomCatalog.CAMPUS_ZIXIAO))
        assertEquals(78, ClassroomCatalog.totalRooms(ClassroomCatalog.CAMPUS_XUEYUAN))
        assertEquals(2, ClassroomCatalog.campuses().size)
        assertEquals(5, ClassroomCatalog.categories().size)
        assertEquals(11, ClassroomCatalog.buildings(ClassroomCatalog.CAMPUS_ZIXIAO).size)
        assertEquals(7, ClassroomCatalog.buildings(ClassroomCatalog.CAMPUS_XUEYUAN).size)
        assertEquals(16, ClassroomCatalog.buildings(ClassroomCatalog.CAMPUS_ZIXIAO).first().rooms.size)
        assertEquals("东1-101", ClassroomCatalog.buildings(ClassroomCatalog.CAMPUS_ZIXIAO).first().rooms.first())
        assertEquals("西3-303", ClassroomCatalog.buildings(ClassroomCatalog.CAMPUS_ZIXIAO)[8].rooms.last())
        assertEquals("多媒体教室", ClassroomCatalog.buildings(ClassroomCatalog.CAMPUS_ZIXIAO)[2].defaultCategory)
        assertNotNull(ClassroomCatalog.building("xy_s2"))
        assertTrue(ClassroomCatalog.buildings("不存在").isEmpty())
    }

    // MARK: - 教室名归一化

    @Test
    fun roomNameNormalisation() {
        assertEquals("东1-101", ClassroomQuery.norm("  东1-101 "))
        assertEquals("东1-101", ClassroomQuery.norm("东1－101"))
        assertEquals("东1-101", ClassroomQuery.norm("东1-101（多媒体）"))
        assertEquals("东1101", ClassroomQuery.norm("东1教学楼101"))
        // 与 Android 一致：「教室」两个字被整体删掉，而不是替换成空格。
        assertEquals("中2301", ClassroomQuery.norm("中2教室301"))

        assertTrue(ClassroomQuery.roomMatches("东1-101", "东1-101"))
        assertTrue(ClassroomQuery.roomMatches("东1-101（多媒体）", "东1-101"))
        assertTrue(ClassroomQuery.roomMatches("东1-101、东1-102", "东1-102"))
        assertTrue(ClassroomQuery.roomMatches("东1-101/东1-102", "东1-101"))
        assertFalse(ClassroomQuery.roomMatches("东2-101", "东1-101"))
        assertFalse(ClassroomQuery.roomMatches("", "东1-101"))
    }

    // MARK: - 节次

    @Test
    fun periodCsvIsCleaned() {
        assertEquals(listOf(1, 2, 3), ClassroomQuery.parsePeriods("3,1,2"))
        assertEquals(listOf(5, 8), ClassroomQuery.parsePeriods("5,11,0,8"))
        assertTrue(ClassroomQuery.parsePeriods("").isEmpty())
        assertEquals("1,2,3", ClassroomQuery.periodsToCsv(listOf(3, 1, 2, 2)))
    }

    // MARK: - 占用位图

    @Test
    fun occupiedMaskUsesWeekdayPeriodsAndWeeks() {
        val bookings = listOf(booking("东1-101", weekday = 3, startPeriod = 3, endPeriod = 4))
        // 0b1100 = 第 3、4 节
        assertEquals(0b1100, ClassroomQuery.occupiedMask(bookings, "东1-101", 3, 5))
        assertEquals(0, ClassroomQuery.occupiedMask(bookings, "东1-101", 4, 5))
        assertEquals(0, ClassroomQuery.occupiedMask(bookings, "东1-102", 3, 5))
        assertEquals(listOf(3, 4), ClassroomQuery.occupiedPeriods(0b1100))
    }

    @Test
    fun exactWeeksAndParityAreRespected() {
        val oddOnly = listOf(booking("东1-101", parity = "ODD"))
        assertEquals(0b11, ClassroomQuery.occupiedMask(oddOnly, "东1-101", 1, 3))
        assertEquals(0, ClassroomQuery.occupiedMask(oddOnly, "东1-101", 1, 4))

        val exact = listOf(booking("东1-101", weeksCsv = "3,5,7"))
        assertEquals(0b11, ClassroomQuery.occupiedMask(exact, "东1-101", 1, 5))
        assertEquals(0, ClassroomQuery.occupiedMask(exact, "东1-101", 1, 6))
    }

    // MARK: - 空教室列表

    @Test
    fun emptyPeriodFilterListsAllRooms() {
        val rooms = ClassroomQuery.rooms(
            campus = ClassroomCatalog.CAMPUS_ZIXIAO,
            buildingId = null,
            category = ClassroomCatalog.CATEGORY_ALL,
            weekday = 1,
            periodsCsv = "",
            week = 1,
            bookings = emptyList(),
        )
        assertEquals(162, rooms.size)
        assertTrue(rooms.first().buildingId == "zx_e1")
        assertEquals(ClassroomCatalog.CAMPUS_ZIXIAO, rooms.first().campus)
    }

    @Test
    fun filtersByBuildingAndCategory() {
        val buildingRooms = ClassroomQuery.rooms(
            ClassroomCatalog.CAMPUS_ZIXIAO, "zx_e3", ClassroomCatalog.CATEGORY_ALL, 2, "", 1, emptyList(),
        )
        assertEquals(16, buildingRooms.size)
        assertTrue(buildingRooms.all { it.building == "东3教学楼" })

        val labs = ClassroomQuery.rooms(
            ClassroomCatalog.CAMPUS_ZIXIAO, null, "实验室", 2, "", 1, emptyList(),
        )
        assertEquals(9, labs.size)
        assertTrue(labs.all { it.category == "实验室" })
    }

    @Test
    fun occupiedRoomIsExcludedForTheSelectedPeriods() {
        val bookings = listOf(booking("东1-101", weekday = 2, startPeriod = 1, endPeriod = 2))
        val freePeriod1 = ClassroomQuery.rooms(
            ClassroomCatalog.CAMPUS_ZIXIAO, "zx_e1", ClassroomCatalog.CATEGORY_ALL, 2, "1", 3, bookings,
        )
        assertEquals(15, freePeriod1.size)
        assertTrue(freePeriod1.none { it.name == "东1-101" })

        // 第 5 节不受影响
        val freePeriod5 = ClassroomQuery.rooms(
            ClassroomCatalog.CAMPUS_ZIXIAO, "zx_e1", ClassroomCatalog.CATEGORY_ALL, 2, "5", 3, bookings,
        )
        assertEquals(16, freePeriod5.size)

        // 换一天也不受影响
        val otherDay = ClassroomQuery.rooms(
            ClassroomCatalog.CAMPUS_ZIXIAO, "zx_e1", ClassroomCatalog.CATEGORY_ALL, 3, "1", 3, bookings,
        )
        assertEquals(16, otherDay.size)
    }

    @Test
    fun isFreeHonoursEverySelectedPeriod() {
        val bookings = listOf(booking("东1-101", weekday = 1, startPeriod = 3, endPeriod = 4))
        assertTrue(ClassroomQuery.isFree(bookings, "东1-101", 1, 1, listOf(1, 2)))
        assertFalse(ClassroomQuery.isFree(bookings, "东1-101", 1, 1, listOf(1, 3)))
    }

    @Test
    fun freeCountsCoverEveryBuilding() {
        val bookings = listOf(booking("东1-101", weekday = 1, startPeriod = 1, endPeriod = 2))
        val counts = ClassroomQuery.freeCounts(
            ClassroomCatalog.CAMPUS_ZIXIAO, null, ClassroomCatalog.CATEGORY_ALL, 1, "1", 1, bookings,
        )
        assertEquals(11, counts.size)
        assertEquals("zx_e1", counts.first().buildingId)
        assertEquals(15, counts.first().count)
        assertEquals(9, counts[8].count) // 西3 共 9 间
    }

    @Test
    fun matchedBookingCountExplainsUnrecognisedRooms() {
        val bookings = listOf(
            booking("东1-101"),
            booking("明理楼202"),
            booking(""),
            booking("西3-302（机房）"),
        )
        assertEquals(2, ClassroomQuery.matchedBookingCount(ClassroomCatalog.CAMPUS_ZIXIAO, bookings))
        assertEquals(0, ClassroomQuery.matchedBookingCount("不存在", bookings))
    }
}
