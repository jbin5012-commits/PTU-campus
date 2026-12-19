package com.ptu.campus.util

import com.ptu.campus.data.Course

/**
 * 一格课程块；active=false 表示单双周轮空、仅作占位提示的「非本周」。
 * lane / lanes 用于把同一时段互相冲突的课程并排显示：lane 从 0 开始，lanes 是当天最大并行数。
 */
data class TimetableBlock(
    val course: Course,
    val active: Boolean,
    val lane: Int = 0,
    val lanes: Int = 1,
)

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
            // 区间着色：每条泳道记录最后一门课的结束节，按开始节贪心分配；重叠课程自动分到不同泳道。
            val laneEnds = ArrayList<Int>()
            val assigned = active.map { course ->
                var lane = laneEnds.indexOfFirst { it < course.startPeriod }
                if (lane < 0) {
                    lane = laneEnds.size
                    laneEnds.add(course.endPeriod)
                } else {
                    laneEnds[lane] = course.endPeriod
                }
                course to lane
            }
            val laneCount = maxOf(1, laneEnds.size)
            (assigned.map { (course, lane) -> TimetableBlock(course, true, lane, laneCount) } +
                pending.map { TimetableBlock(it, false, 0, laneCount) })
                .sortedWith(compareBy<TimetableBlock> { it.course.startPeriod }.thenBy { it.course.endPeriod })
        }

    private fun overlaps(a: Course, b: Course): Boolean =
        a.startPeriod <= b.endPeriod && b.startPeriod <= a.endPeriod
}
