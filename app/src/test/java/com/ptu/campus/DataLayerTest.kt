package com.ptu.campus

import com.ptu.campus.data.AppData
import com.ptu.campus.data.Codec
import com.ptu.campus.data.Course
import com.ptu.campus.data.Recovery
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.7.0 本地数据层：坏快照的容错读取与逐条跳过。
 *
 * 目标是「写坏了也能尽量救回来，救不回来也要明说」——而不是抛异常、
 * 也不是悄悄用空库覆盖用户一学期的课表。
 */
class DataLayerTest {

    private fun sample(): AppData = AppData(
        courses = listOf(
            Course(id = "c1", name = "高等数学", teacher = "张老师", room = "教三-201", weekday = 1, startPeriod = 1, endPeriod = 2),
            Course(id = "c2", name = "大学物理", teacher = "李老师", room = "教二-101", weekday = 2, startPeriod = 3, endPeriod = 4),
        ),
    )

    @Test
    fun `healthy snapshot parses without repair`() {
        val raw = Codec.toJson(sample())
        val load = Recovery.decode(raw)
        assertTrue(load is Recovery.Load.Ok)
        val ok = load as Recovery.Load.Ok
        assertTrue(!ok.repaired)
        assertEquals(2, ok.data.courses.size)
        assertEquals("高等数学", ok.data.courses[0].name)
    }

    @Test
    fun `null and blank snapshot is reported as corrupt`() {
        assertTrue(Recovery.decode(null) is Recovery.Load.Corrupt)
        assertTrue(Recovery.decode("   ") is Recovery.Load.Corrupt)
    }

    @Test
    fun `truncated snapshot is repaired and keeps earlier records`() {
        val raw = Codec.toJson(sample())
        // 典型场景：写到一半被系统杀掉，末尾少了收尾的括号。
        val load = Recovery.decode(raw.dropLast(1))
        assertTrue("截断的 JSON 应该能修回来", load is Recovery.Load.Ok)
        val ok = load as Recovery.Load.Ok
        assertTrue(ok.repaired)
        assertEquals(2, ok.data.courses.size)
    }

    @Test
    fun `cut inside a string is reported instead of guessed`() {
        val raw = Codec.toJson(sample())
        // 断在字符串中间时内容本身不可信，宁可报损坏并走副本，也不要拼出半个名字。
        val cut = raw.substring(0, raw.indexOf("\"高等数学\"") + 4)
        assertTrue(Recovery.decode(cut) is Recovery.Load.Corrupt)
    }

    @Test
    fun `trailing garbage after the root object is dropped`() {
        val raw = Codec.toJson(sample()) + "}}garbage\u0000"
        val load = Recovery.decode(raw)
        assertTrue(load is Recovery.Load.Ok)
        assertEquals(2, (load as Recovery.Load.Ok).data.courses.size)
    }

    @Test
    fun `garbage that is not an object cannot be repaired`() {
        assertTrue(Recovery.decode("[]") is Recovery.Load.Corrupt)
        assertTrue(Recovery.decode("<html>502</html>") is Recovery.Load.Corrupt)
        assertNull(Recovery.repairText("[]"))
        assertNull(Recovery.repairText("{\"a\":\"unterminated"))
    }

    @Test
    fun `repair is idempotent for healthy text`() {
        val raw = Codec.toJson(sample())
        assertEquals(raw, Recovery.repairText(raw))
    }

    @Test
    fun `one bad row no longer kills the whole library`() {
        val root = JSONObject(Codec.toJson(sample()))
        val courses = root.getJSONArray("courses")
        courses.put("这不是课程对象")
        val load = Recovery.decode(root.toString())
        assertTrue(load is Recovery.Load.Ok)
        val ok = load as Recovery.Load.Ok
        assertEquals("坏行只应丢掉自己", 2, ok.data.courses.size)
        assertEquals("大学物理", ok.data.courses[1].name)
    }

    @Test
    fun `bad bills array does not block the rest of the data`() {
        val root = JSONObject(Codec.toJson(sample()))
        val hotWater = JSONObject()
        hotWater.put("balance", 12.5)
        val bills = JSONArray()
        bills.put("oops")
        hotWater.put("bills", bills)
        root.put("hotWater", hotWater)
        val ok = Recovery.decode(root.toString()) as Recovery.Load.Ok
        assertEquals(0, ok.data.hotWater.bills.size)
        assertEquals(2, ok.data.courses.size)
    }

    @Test
    fun `previous copy is reusable only when it parses`() {
        val good = Codec.toJson(sample())
        assertNotNull(Recovery.reusable(good))
        assertNull(Recovery.reusable(null))
        assertNull(Recovery.reusable("{\"courses\": ["))
    }

    @Test
    fun `repaired snapshot round trips through the codec`() {
        val raw = Codec.toJson(sample())
        val broken = raw.substring(0, raw.length - 3)
        val ok = Recovery.decode(broken) as Recovery.Load.Ok
        val again = Codec.fromJson(Codec.toJson(ok.data))
        assertEquals(ok.data.courses.size, again.courses.size)
    }

    @Test
    fun `legacy snapshot without newer fields still decodes`() {
        // 老版本只有课表和少量设置：新增字段必须走默认值，不能让升级读不出来。
        val legacy = JSONObject().apply {
            put("schema", 3)
            put("courses", JSONArray().apply {
                put(JSONObject().apply { put("id", "old-1"); put("name", "线性代数"); put("weekday", 3) })
            })
            put("experimentalCourse", "")
        }
        val data = Codec.fromJson(legacy.toString())
        assertEquals(1, data.courses.size)
        assertEquals("线性代数", data.courses[0].name)
        assertEquals(3, data.courses[0].weekday)
        assertTrue(data.userFonts.isEmpty())
        assertTrue(data.fontStyle.isNotBlank())
    }

    @Test
    fun `concurrent encode and decode stay consistent on a shared snapshot`() {
        // Repository 的缓存是「一份 AppData 多处复用」，前提是编解码不修改入参、可并发调用。
        val data = sample()
        val raw = Codec.toJson(data)
        val errors = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
        val threads = (1..8).map {
            Thread {
                repeat(50) {
                    runCatching {
                        val parsed = Codec.fromJson(raw)
                        check(parsed.courses.size == 2) { "解析结果条目数不对" }
                        check(Codec.toJson(parsed) == raw) { "往返结果不稳定" }
                    }.onFailure { errors.add(it) }
                }
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertTrue("并发编解码出错：${errors.firstOrNull()}", errors.isEmpty())
        assertEquals(2, data.courses.size)
    }
}
