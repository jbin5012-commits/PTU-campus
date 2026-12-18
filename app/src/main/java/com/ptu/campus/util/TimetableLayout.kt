package com.ptu.campus.util

import com.ptu.campus.data.Course

/** 一格课程块；active=false 表示单双周轮空、仅作占位提示的「非本周」。 */
data class TimetableBlock(val course: Course, val active: Boolean)

/**
 * 把课程按星期排进周视图。
 *
 * 本周生效的课程始终保留；只有同一周次范围内、因单双周而轮空的课程才会作为
 * 淡色占位，并且避开本周已占用的时段，不覆盖正常课程，也不展示已结课的旧课。
 */
object TimetableLayout {
    fun blocksForWeek(courses: List<Course>, week: Int): Array<List<TimetableBlock>> =
        Array(7) { dayIndex ->
            val sameDay = courses.filter { it.weekday == dayIndex + 1 }
            val active = sameDay.filter { it.activeInWeek(week) }
                .sortedWith(compareBy<Course> { it.startPeriod }.thenBy { it.endPeriod }.thenBy { it.name })
            val pending = ArrayList<Course>()
            sameDay.asSequence()
                .filter { week in it.weekStart..it.weekEnd && !it.activeInWeek(week) }
                .sortedWith(
                    compareBy<Course> { it.startPeriod }
                        .thenByDescending { it.endPeriod }
                        .thenBy { it.name },
                )
                .forEach { candidate ->
                    if (active.none { overlaps(it, candidate) } && pending.none { overlaps(it, candidate) }) {
                        pending.add(candidate)
                    }
                }
            (active.map { TimetableBlock(it, true) } + pending.map { TimetableBlock(it, false) })
                .sortedWith(compareBy<TimetableBlock> { it.course.startPeriod }.thenBy { it.course.endPeriod })
        }

    private fun overlaps(a: Course, b: Course): Boolean =
        a.startPeriod <= b.endPeriod && b.startPeriod <= a.endPeriod
}
