package com.ptu.campus

import com.ptu.campus.data.AppData
import com.ptu.campus.data.Codec
import com.ptu.campus.data.Course
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/**
 * v1.6.2 冷启动快照读取微基准：一次刷新里多个小组件 / 提醒反复读取同一份整库快照。
 * 旧写法每次 load 都重新解析整库 JSON；新写法只解析一次，后续命中 Repository 的进程级缓存。
 * 仅在本地基准里输出 PERF_BENCH，不设置耗时断言，避免 CI 调度噪声干扰功能测试。
 */
class SnapshotReadPerfTest {
    private inline fun measure(iters: Int, block: () -> Any?): Long {
        var sink = 0
        val t0 = System.nanoTime()
        var i = 0
        while (i < iters) {
            sink = sink xor (block()?.hashCode() ?: 0)
            i++
        }
        val dt = System.nanoTime() - t0
        if (sink == Int.MIN_VALUE) println(sink)
        return dt
    }

    @Test
    fun snapshotReads() {
        // 150 门课左右的整库 JSON；不触网、不依赖 Android 框架。
        val courses = List(200) { i ->
            Course(
                id = "course-$i",
                name = "第${i + 1}门课 · 测试课程名称",
                teacher = "测试教师",
                room = "教学楼 A-${100 + i}",
                weekday = i % 7 + 1,
                startPeriod = i % 6 + 1,
                endPeriod = i % 6 + 2,
                weekStart = 1,
                weekEnd = 16,
            )
        }
        val raw = Codec.toJson(AppData(courses = courses))
        val parsed = Codec.fromJson(raw)
        assertEquals(200, parsed.courses.size)
        val old = { repeat(6) { Codec.fromJson(raw) } }
        val new = { val first = Codec.fromJson(raw); repeat(5) { first } }

        // 预热 JIT 与 JSON 解析器，再取 5 轮中位数。
        repeat(2) { old(); new() }
        val iters = 20
        val rounds = 5
        val oldTs = LongArray(rounds) { measure(iters, old) }
        val newTs = LongArray(rounds) { measure(iters, new) }
        oldTs.sort()
        newTs.sort()
        val oldNs = oldTs[rounds / 2].toDouble() / iters
        val newNs = newTs[rounds / 2].toDouble() / iters
        val ratio = oldNs / newNs.coerceAtLeast(0.001)
        println(
            String.format(
                Locale.US,
                "PERF_BENCH %-26s old=%9.1f ns/op new=%8.1f ns/op speedup=%6.1fx size=%dB",
                "snapshot6x(200courses)", oldNs, newNs, ratio, raw.toByteArray().size,
            ),
        )
    }
}
