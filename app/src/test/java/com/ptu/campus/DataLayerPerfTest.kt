package com.ptu.campus

import com.ptu.campus.data.AppData
import com.ptu.campus.data.Assignment
import com.ptu.campus.data.Codec
import com.ptu.campus.data.Course
import com.ptu.campus.data.Exam
import com.ptu.campus.data.Grade
import com.ptu.campus.data.Parcel
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/**
 * v1.7.0 本地数据层基准：一份「用了两学期」的整库快照有多大、读写一次要多久。
 * 只输出 `PERF_BENCH`，不做耗时断言（CI 调度噪声大，断言只会带来误报）。
 */
class DataLayerPerfTest {

    private inline fun measure(iters: Int, block: () -> Any?): Long {
        var sink = 0
        var i = 0
        val t0 = System.nanoTime()
        while (i < iters) {
            sink = sink xor (block()?.hashCode() ?: 0)
            i++
        }
        val dt = System.nanoTime() - t0
        if (sink == Int.MIN_VALUE) println(sink)
        return dt
    }

    private fun realistic(): AppData {
        val courses = List(200) { i ->
            Course(
                id = "course-$i", name = "第${i + 1}门课 · 专业课名称", teacher = "教师$i",
                room = "教学楼 A-${100 + i}", weekday = i % 7 + 1,
                startPeriod = i % 6 + 1, endPeriod = i % 6 + 2, weekStart = 1, weekEnd = 16,
            )
        }
        val exams = List(60) { i ->
            Exam(
                id = "exam-$i", name = "考试$i", date = "2026-12-%02d".format(i % 28 + 1),
                start = "09:00", end = "11:00", room = "教三-${200 + i}",
            )
        }
        val assignments = List(400) { i ->
            Assignment(
                id = "hw-$i", subject = "课程${i % 12}", title = "第${i}次作业 · 课后习题",
                dueAt = 1_790_000_000_000L + i * 86_400_000L,
            )
        }
        val parcels = List(60) { i ->
            Parcel(
                id = "p-$i", platform = "淘宝", carrier = "ZTO", tracking = "7812345678$i",
                status = "PICKUP", station = "紫霄驿站$i",
            )
        }
        val grades = List(80) { i ->
            Grade(id = "g-$i", name = "课程$i", code = "C$i", credit = "3", score = "8${i % 10}", gpa = "3.5")
        }
        return AppData(courses = courses, exams = exams, assignments = assignments, parcels = parcels, grades = grades)
    }

    @Test
    fun snapshotSizeAndCost() {
        val data = realistic()
        val raw = Codec.toJson(data)
        val bytes = raw.toByteArray(Charsets.UTF_8).size
        assertEquals(200, Codec.fromJson(raw).courses.size)

        val encode = { Codec.toJson(data) }
        val decode = { Codec.fromJson(raw) }
        repeat(3) { encode(); decode() }
        val iters = 20
        val rounds = 5
        val encTs = LongArray(rounds) { measure(iters, encode) }.also { it.sort() }
        val decTs = LongArray(rounds) { measure(iters, decode) }.also { it.sort() }
        val encNs = encTs[rounds / 2].toDouble() / iters
        val decNs = decTs[rounds / 2].toDouble() / iters

        println(
            String.format(
                Locale.US,
                "PERF_BENCH %-24s size=%6.1f KB encode=%8.1f us decode=%8.1f us keys=2x",
                "library(200c/60e/400a/60p/80g)", bytes / 1024.0, encNs / 1000.0, decNs / 1000.0,
            ),
        )
    }
}
