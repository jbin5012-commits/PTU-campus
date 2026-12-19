package com.ptu.campus.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SharedCoreTest {
    @Test
    fun weekRangeParity() {
        assertTrue(CourseRules.isActive(1, 16, "ALL", "", 1))
        assertTrue(CourseRules.isActive(1, 16, "ODD", "", 3))
        assertFalse(CourseRules.isActive(1, 16, "ODD", "", 4))
        assertTrue(CourseRules.isActive(2, 16, "EVEN", "", 4))
        assertFalse(CourseRules.isActive(2, 16, "EVEN", "", 3))
        assertFalse(CourseRules.isActive(1, 16, "ALL", "", 17))
        assertEquals("每周", CourseRules.parityLabel("ALL"))
        assertEquals("单周", CourseRules.parityLabel("ODD"))
        assertEquals("双周", CourseRules.parityLabel("EVEN"))
    }

    @Test
    fun exactWeeksOverrideTheRange() {
        assertTrue(CourseRules.isActive(1, 20, "ODD", "3,5,8", 8))
        assertFalse(CourseRules.isActive(1, 20, "ODD", "3,5,8", 4))
        assertFalse(CourseRules.isActive(1, 20, "ODD", "3,5,8", 9))
        assertEquals("第3、5、8周", CourseRules.weeksLabel(1, 20, "ODD", "3,5,8"))
        assertEquals("第3-5、8周", CourseRules.weeksLabel(1, 20, "ALL", "3,4,5,8"))
        assertEquals("第3、4、8周", CourseRules.weeksLabel(1, 20, "ALL", "8,3,4,3"))
        assertEquals("第1-16周单周", CourseRules.weeksLabel(1, 16, "ODD", ""))
    }

    @Test
    fun countdownMatchesAndroidWording() {
        assertEquals("已截止", PortableText.countdown(1000, 1000))
        assertEquals("已截止", PortableText.countdown(500, 1000))
        assertEquals("剩 2 分钟", PortableText.countdown(1_000 + 120_000, 1_000))
        assertEquals("剩 2 小时 0 分", PortableText.countdown(1_000 + 7_200_000, 1_000))
        assertEquals("剩 2 天 3 小时", PortableText.countdown(1_000 + 2 * 86_400_000 + 3 * 3_600_000, 1_000))
        assertEquals("未标明截止", PortableText.countdown(0, 1_000))
    }

    @Test
    fun barcodeMatchesCode128BShape() {
        val bits = Barcode128.encodeBits("A")
        // Start-B (104) + data (33) + checksum ((104+33) % 103 = 34) + stop (106).
        assertEquals(11 + 11 + 11 + 13, bits.length)
        assertTrue(bits.all { it == '0' || it == '1' })
        // Unsupported-only text falls back to "PTU", the same as the Android encoder.
        assertEquals(Barcode128.encodeBits("PTU"), Barcode128.encodeBits("中文"))
        assertTrue(Barcode128.encodeBits("").startsWith("11010010000"))
        assertTrue(bits.startsWith("11010010000"))
        assertTrue(bits.endsWith("1100011101011"))
    }

    @Test
    fun emptyTimetableIsReported() {
        val batch = TimetableImport.parse("   ")
        assertTrue(batch.lessons.isEmpty())
        assertEquals(listOf("内容为空"), batch.errors)
    }

    @Test
    fun csvTimetableAndWeekRules() {
        val text = "name\tweekday\tstart\tend\tweeks\troom\tteacher\n数据结构\t周一\t3\t4\t3,5,8\t博学楼101\t张三"
        val batch = TimetableImport.parse(text)
        assertEquals(1, batch.lessons.size, batch.errors.joinToString())
        val l = batch.lessons.single()
        assertEquals("数据结构", l.name)
        assertEquals(1, l.weekday)
        assertEquals(3, l.startPeriod)
        assertEquals(4, l.endPeriod)
        assertEquals("3,5,8", l.weeksCsv)
        assertEquals("博学楼101", l.room)
        assertEquals("张三", l.teacher)
        assertTrue(CourseRules.isActive(l.weekStart, l.weekEnd, l.parity, l.weeksCsv, 5))
        assertTrue(CourseRules.isActive(l.weekStart, l.weekEnd, l.parity, l.weeksCsv, 4).not())
    }

    @Test
    fun jsonTimetableWithAliasesAndErrors() {
        val text = """
            {"courses":[
              {"course":"操作系统","weekday":"星期二","start":"7","end":"8","weeks":"1-16双周","room":"明理楼202","xm":"李四"},
              {"name":"缺星期","start":1,"end":2}
            ]}
        """.trimIndent()
        val batch = TimetableImport.parse(text)
        assertEquals(1, batch.lessons.size)
        val l = batch.lessons.single()
        assertEquals("操作系统", l.name)
        assertEquals(2, l.weekday)
        assertEquals("EVEN", l.parity)
        assertEquals(1, l.weekStart)
        assertEquals(16, l.weekEnd)
        assertEquals("李四", l.teacher)
        assertTrue(batch.errors.any { it.contains("缺星期") }, "errors=${batch.errors}")
        assertFalse(CourseRules.isActive(l.weekStart, l.weekEnd, l.parity, l.weeksCsv, 3))
    }
}
