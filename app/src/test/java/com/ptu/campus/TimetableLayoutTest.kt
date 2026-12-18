package com.ptu.campus

import com.ptu.campus.data.Course
import com.ptu.campus.util.TimetableLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetableLayoutTest {
    private fun course(
        id: String,
        weekday: Int,
        start: Int,
        end: Int,
        weekStart: Int = 1,
        weekEnd: Int = 16,
        parity: String = "ALL",
    ) = Course(
        id = id, name = id, weekday = weekday, startPeriod = start, endPeriod = end,
        weekStart = weekStart, weekEnd = weekEnd, parity = parity,
    )

    @Test
    fun activeCoursesGoToTheirOwnWeekdayInStartOrder() {
        val blocks = TimetableLayout.blocksForWeek(
            listOf(course("fri", 5, 6, 8), course("mon", 1, 6, 8), course("wed", 3, 3, 4)),
            week = 16,
        )
        assertEquals(listOf(1, 3, 5), blocks.withIndex().filter { it.value.isNotEmpty() }.map { it.index + 1 })
        assertTrue(blocks[0].single().active)
        assertEquals("mon", blocks[0].single().course.id)
    }

    @Test
    fun oppositeParityIsGhostOnlyWhenSlotIsFree() {
        val blocks = TimetableLayout.blocksForWeek(
            listOf(
                course("odd-free", 4, 3, 4, weekEnd = 17, parity = "ODD"),
                course("even-active", 4, 6, 7, weekEnd = 17, parity = "EVEN"),
                course("odd-covered", 4, 6, 7, weekEnd = 17, parity = "ODD"),
            ),
            week = 16,
        )
        val thursday = blocks[3]
        assertEquals(listOf("odd-free", "even-active"), thursday.map { it.course.id })
        assertFalse(thursday.first().active)
        assertTrue(thursday.last().active)
    }

    @Test
    fun endedOrFutureRangeCoursesAreNotGhosts() {
        val blocks = TimetableLayout.blocksForWeek(
            listOf(
                course("finished", 2, 1, 2, weekStart = 1, weekEnd = 8),
                course("future", 2, 3, 4, weekStart = 17, weekEnd = 20),
            ),
            week = 16,
        )
        assertTrue(blocks.all { it.isEmpty() })
    }

    @Test
    fun onlyOneGhostIsKeptPerOverlappingSlot() {
        val blocks = TimetableLayout.blocksForWeek(
            listOf(
                course("b-later", 2, 1, 2, weekEnd = 17, parity = "ODD"),
                course("a-first", 2, 1, 2, weekEnd = 17, parity = "ODD"),
                course("longer", 2, 1, 4, weekEnd = 17, parity = "ODD"),
            ),
            week = 16,
        )
        val ghosts = blocks[1]
        assertEquals(1, ghosts.size)
        assertEquals("longer", ghosts.single().course.id)
        assertFalse(ghosts.single().active)
    }
}
