package com.ptu.campus.cpdaily

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.Instant
import java.util.Locale

/**
 * v1.4 热路径微基准：对比「每次调用重新编译正则 / ofPattern」的旧写法与提常量后的新实现。
 * 纯 JVM 计算，不触网；结果打印为 PERF_BENCH 行，并写入 docs/v1.4-optimization.md。
 * 正确性断言始终启用；加速门槛默认仅作为基准输出，不随 CI 失败。
 * 在受控的本机环境回归性能时设置 PTU_PERF_ENFORCE=true，才启用严格加速门槛。
 */
class HotPathPerfTest {
    private fun bench(name: String, iters: Int, rounds: Int = 5, old: () -> Any?, opt: () -> Any?): Double {
        repeat(3000) { old(); opt() }
        val o = LongArray(rounds)
        val n = LongArray(rounds)
        for (r in 0 until rounds) {
            o[r] = measure(iters, old)
            n[r] = measure(iters, opt)
        }
        o.sort()
        n.sort()
        val oldNs = o[rounds / 2].toDouble() / iters
        val newNs = n[rounds / 2].toDouble() / iters
        val ratio = oldNs / newNs.coerceAtLeast(0.001)
        println(String.format(Locale.US, "PERF_BENCH %-22s old=%10.1f ns/op  new=%8.1f ns/op  speedup=%8.1fx", name, oldNs, newNs, ratio))
        return ratio
    }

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

    @Test fun hotPaths() {
        val cookie = "JSESSIONID=abc; MOD_AUTH_CAS=ST-iap:2023123456:ST:9f8e7d6c:1766000000; route=x"
        val oldWid = { Regex("""ST-iap[:=]\s*(\d{5,})""").find(cookie)?.groupValues?.get(1) ?: "" }
        val newWid = { CpdailyProtocol.callerWid(cookie) }
        assertEquals(oldWid(), newWid())
        assertEquals("2023123456", newWid())

        val account = "2023级-计算机 科学与技术（卓越班）_01-测试账号"
        val oldSafe = { account.replace(Regex("""[^\p{L}\p{N}_]"""), "").take(32) }
        val newSafe = { CpdailyProtocol.safeAccount(account) }
        assertEquals(oldSafe(), newSafe())

        val zone = ZoneId.systemDefault()
        val nowMs = LocalDateTime.of(2026, 12, 18, 22, 30, 0).atZone(zone).toInstant().toEpochMilli()
        val datas = JSONObject()
            .put("taskBeginTime", "2026-12-18 22:00:00")
            .put("taskEndTime", "2026-12-18 23:00:00")
        // v1.4 之前的真实 parseTime 实现：顺序尝试格式化器（秒级字符串会先抛一次不匹配异常）。
        val legacyFormats = listOf(
            "yyyy-MM-dd HH:mm", "yyyy-MM-dd HH:mm:ss", "yyyy/MM/dd HH:mm",
            "yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd'T'HH:mm:ss",
        ).map { DateTimeFormatter.ofPattern(it, Locale.US) }
        fun legacyParse(txt: String?): LocalDateTime? {
            val t = txt?.trim().orEmpty()
            if (t.isEmpty()) return null
            for (f in legacyFormats) {
                try { return LocalDateTime.parse(t, f) } catch (_: Exception) { }
            }
            return null
        }
        // 旧 inTimeWindow：每次重新解析 JSON 里的起止时间并构造提示，没有任何记忆化。
        val oldWin = {
            val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone)
            val b = legacyParse(CpdailyProtocol.firstString(datas, "singleTaskBeginTime", "taskBeginTime", "beginTime"))
            val e = legacyParse(CpdailyProtocol.firstString(datas, "singleTaskEndTime", "taskEndTime", "endTime"))
            if (b != null && now.isBefore(b.minusMinutes(1))) false to "未开始" else if (e != null && now.isAfter(e.plusMinutes(1))) false to "已结束" else true to ""
        }
        val newWin = { CpdailyProtocol.inTimeWindow(datas, nowMs, zone) }
        assertTrue(newWin().first)

        // 同一天的 ISO 秒级写法（parseTime 支持的格式之一）：旧实现要先后吃 4 次解析异常才命中最后一个格式。
        val datasIso = JSONObject()
            .put("beginTime", "2026-12-18T22:00:00")
            .put("endTime", "2026-12-18T23:00:00")
        val oldWinIso = {
            val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone)
            val b = legacyParse(CpdailyProtocol.firstString(datasIso, "singleTaskBeginTime", "taskBeginTime", "beginTime"))
            val e = legacyParse(CpdailyProtocol.firstString(datasIso, "singleTaskEndTime", "taskEndTime", "endTime"))
            if (b != null && now.isBefore(b.minusMinutes(1))) false to "未开始" else if (e != null && now.isAfter(e.plusMinutes(1))) false to "已结束" else true to ""
        }
        val newWinIso = { CpdailyProtocol.inTimeWindow(datasIso, nowMs, zone) }
        assertTrue(newWinIso().first)

        val r1 = bench("callerWid(regex)", 20000, old = oldWid, opt = newWid)
        val r2 = bench("safeAccount(regex)", 20000, old = oldSafe, opt = newSafe)
        val r3 = bench("inTimeWindow(space)", 20000, old = oldWin, opt = newWin)
        val r4 = bench("inTimeWindow(ISO-ss)", 20000, old = oldWinIso, opt = newWinIso)
        val measured = "实测 ${"%.1f".format(Locale.US, r1)}x / ${"%.1f".format(Locale.US, r2)}x / ${"%.1f".format(Locale.US, r3)}x / ${"%.1f".format(Locale.US, r4)}x"
        assertTrue("微基准应返回有限正加速比（$measured）", listOf(r1, r2, r3, r4).all { it.isFinite() && it > 0.0 })
        // 共享 CI runner 的调度、JIT 编译和邻居负载会让新旧实现的中位数比值波动；
        // 时间阈值不是功能正确性断言。保留为可选的受控环境性能回归门槛。
        if (System.getenv("PTU_PERF_ENFORCE").equals("true", ignoreCase = true)) {
            assertTrue(
                "热路径优化应显著快于旧实现（$measured；门槛 3.0x / 1.3x / 5.0x / 20.0x）",
                r1 > 3.0 && r2 > 1.3 && r3 > 5.0 && r4 > 20.0,
            )
        }
    }
}
