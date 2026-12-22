package com.ptu.campus.net

import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 图书馆空间预约（mptu.ic.libtop.com）的数据模型与规则计算。
 * 这里不依赖 Android，解析、规则选择、时段生成、校验都能在 JVM 单测里直接跑。
 */

/** 所有图书馆接口的统一返回：成功带数据，失败带可直接展示的中文原因。 */
sealed class LibtopResult<out T> {
    data class Ok<T>(val value: T) : LibtopResult<T>()
    data class Err(val message: String, val unauthorized: Boolean = false) : LibtopResult<Nothing>()
}

/** 分页结果（content + totalElements）。 */
data class LibPage<T>(val items: List<T>, val total: Int)

/** 预约规则：时段单位、单次时长、人数、可提前天数、每周次数等，全部来自接口返回。 */
data class LibRule(
    val id: String = "",
    val name: String = "",
    val openTime: String = "07:00:00",
    val closeTime: String = "21:00:00",
    /** "2"=小时，"3"=分钟（后端枚举）。 */
    val timeUnit: String = "2",
    val minUnit: Int = 1,
    val maxUnit: Int = 4,
    val minParti: Int = 1,
    val maxParti: Int = 4,
    /** 最少签到人数（预约人数至少达到该值才允许提交/签到）。 */
    val minSign: Int = 1,
    /** 适用身份，如 ["学生"]、["教师","工作人员"]。 */
    val identLimits: List<String> = emptyList(),
    /** 可提前入场分钟数。 */
    val aheadOfTime: Int = 0,
    val lateTime: Int = 0,
    val banDuration: Int = 0,
    /** 可预约日期跨度（含今天）。 */
    val maxReserveDays: Int = 7,
    /** 每人每周可预约次数。 */
    val numWeek: Int = 0,
) {
    /** 人类可读的时长范围，如「1–4 小时」「30–120 分钟」；按规则单位换算。 */
    fun durationText(): String {
        val step = LibSlotPlanner.stepMinutes(this)
        return "${LibSlotPlanner.durationText(LibSlotPlanner.minDuration(this))}–${LibSlotPlanner.durationText(LibSlotPlanner.maxDuration(this))}"
    }

    fun identText(): String = identLimits.joinToString("/").ifBlank { "不限" }
}

/** 预约空间类型（静音舱 / 研讨室 / 朗读亭…）。 */
data class LibSpace(
    val id: String,
    val name: String,
    val campusCode: String = "",
    val needReserve: Int = 0,
    val sortId: Int = 0,
    val summary: String = "",
    val description: String = "",
    val rules: List<LibRule> = emptyList(),
)

/** 某个空间下的一间具体房间。 */
data class LibRoom(
    val id: String,
    val name: String,
    val area: String = "",
    val floor: String = "",
    val information: String = "",
    val description: String = "",
    val sortId: Int = 0,
    val icId: String = "",
    val icName: String = "",
    val campusCode: String = "",
    val rules: List<LibRule> = emptyList(),
)

/** 登录后的图书馆用户（来自统一认证换票后的 user 对象）。 */
data class LibUser(
    val id: String,
    val name: String = "",
    val username: String = "",
    val cardNo: String = "",
    val deptName: String = "",
    val identCode: String = "",
    val violationsCount: Int = 0,
    val isBlacklist: Boolean = false,
) {
    val identText: String
        get() = when (identCode.lowercase()) {
            "xs" -> "学生"
            "js", "jzg", "jszg" -> "教师"
            "gzry" -> "工作人员"
            else -> identCode.ifBlank { "读者" }
        }
}

/**
 * 图书馆会话：token 形如 "Bearer xxx"，只保存在本机加密首选项里，不落盘到 AppData。
 *
 * [savedAt]/[verifiedAt]/[expiresAt] 都是毫秒时间戳，0 表示「不知道」。
 * 之前只存 token 与用户名，导致冷启动后用户 id 丢失（提交预约被判「登录信息不完整」），
 * 也无法判断「多久之前才校验过」，每次进页面都必须重新校验——这正是反复掉线的来源。
 */
data class LibSession(
    val token: String,
    val user: LibUser,
    val permissions: List<String> = emptyList(),
    /** 首次写入本机的时间。 */
    val savedAt: Long = 0L,
    /** 最近一次被服务端确认有效的时刻。 */
    val verifiedAt: Long = 0L,
    /** 服务端给出的过期时刻；没给就是 0，不本地猜。 */
    val expiresAt: Long = 0L,
)

/** 我的预约条目。raw 保留接口原始对象，取消时按前端做法改 handlingStatusId 后整条回传。 */
data class LibReserve(
    val id: String,
    val roomName: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val createTime: String = "",
    val statusId: String = "",
    val openPass: String = "",
    val minParti: Int = 0,
    val maxParti: Int = 0,
    val numberCurrent: Int = 0,
    val raw: JSONObject? = null,
) {
    /** 无需用户再操作的状态：已取消 / 审核不通过 / 审核超时。 */
    val isCancelled: Boolean get() = statusId == "3" || statusId == "4" || statusId == "5"
}

/** 已被占用的时段。 */
data class LibBusySlot(val id: String = "", val startDate: String = "", val endDate: String = "")

/** 字典项（handling_status / campus 等）。 */
data class LibDictItem(val value: String, val label: String)

/** 按登录身份选择适用的规则：学生优先「学生」规则，教师优先「教师」规则，没有则回退第一条。 */
object LibRules {
    fun identityKeyword(identCode: String): String = when (identCode.lowercase()) {
        "xs" -> "学生"
        "js", "jzg", "jszg" -> "教师"
        "gzry" -> "工作人员"
        else -> ""
    }

    fun forUser(rules: List<LibRule>, identCode: String): LibRule? {
        if (rules.isEmpty()) return null
        val want = identityKeyword(identCode)
        return rules.firstOrNull { r -> want.isNotEmpty() && r.identLimits.any { it.contains(want) } } ?: rules.first()
    }
}

/**
 * 预约时段规划：把规则翻译成可选的日期 / 开始时间 / 结束时间，并做提交前校验。
 * 时间统一用「当天 00:00 起的分钟数」表示（07:00 = 420）。
 */
object LibSlotPlanner {
    /** 一个「单位」的分钟数：timeunit 2=小时，3=分钟。 */
    fun stepMinutes(rule: LibRule): Int = when (rule.timeUnit) {
        "2" -> 60
        "3" -> 30
        else -> 30
    }

    fun isSupported(rule: LibRule): Boolean = rule.timeUnit == "2" || rule.timeUnit == "3"

    fun minDuration(rule: LibRule): Int = when (rule.timeUnit) {
        // 小时制：minunit/maxunit 是「几小时」；分钟制：minunit/maxunit 本身就是分钟数。
        "2" -> rule.minUnit.coerceAtLeast(0) * 60
        "3" -> rule.minUnit.coerceAtLeast(0)
        else -> 0
    }

    fun maxDuration(rule: LibRule): Int = when (rule.timeUnit) {
        "2" -> rule.maxUnit.coerceAtLeast(0) * 60
        "3" -> rule.maxUnit.coerceAtLeast(0)
        else -> 0
    }

    /** "HH:mm:ss" → 当天分钟数；解析失败返回 null。 */
    fun parseClock(text: String): Int? {
        val parts = text.trim().split(":")
        if (parts.isEmpty() || parts.size > 3) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
        if (h !in 0..24 || m !in 0..59) return null
        if (h == 24 && m != 0) return null
        return h * 60 + m
    }

    fun fmt(minutes: Int): String {
        val safe = minutes.coerceAtLeast(0)
        return String.format(java.util.Locale.ROOT, "%02d:%02d", safe / 60, safe % 60)
    }

    fun openMinutes(rule: LibRule): Int = parseClock(rule.openTime) ?: 0

    fun closeMinutes(rule: LibRule): Int = parseClock(rule.closeTime) ?: 24 * 60

    /** 可预约的日期：从 today 起连续 maxReserveDays 天（含今天）。 */
    fun dates(rule: LibRule, today: LocalDate): List<LocalDate> {
        val count = rule.maxReserveDays.coerceIn(1, 31)
        return (0 until count).map { today.plusDays(it.toLong()) }
    }

    /** 可选的开始时间（分钟）：从开放时间起按单位步进，且保证至少还能约最短时长。 */
    fun startOptions(rule: LibRule): List<Int> {
        if (!isSupported(rule)) return emptyList()
        val step = stepMinutes(rule)
        val open = openMinutes(rule)
        val close = closeMinutes(rule)
        val minDur = minDuration(rule)
        val result = ArrayList<Int>()
        if (step <= 0 || minDur <= 0 || maxDuration(rule) < minDur) return result
        var t = open
        while (t + minDur <= close && t < close) {
            result.add(t)
            t += step
        }
        return result
    }

    /** 给定开始时间后可选的结束时间（分钟）：时长取 minUnit..maxUnit 个单位，且不能超过闭馆时间。 */
    fun endOptions(rule: LibRule, startMinutes: Int): List<Int> {
        if (!isSupported(rule)) return emptyList()
        val step = stepMinutes(rule)
        val close = closeMinutes(rule)
        val minDur = minDuration(rule)
        val maxDur = maxDuration(rule)
        val result = ArrayList<Int>()
        if (step <= 0 || minDur <= 0 || maxDur < minDur) return result
        var dur = minDur
        while (dur <= maxDur) {
            val end = startMinutes + dur
            if (end > close) break
            result.add(end)
            dur += step
        }
        return result
    }

    fun durationText(minutes: Int): String {
        if (minutes <= 0) return "0 分钟"
        if (minutes < 60) return "$minutes 分钟"
        val h = minutes / 60
        val m = minutes % 60
        return if (m == 0) "$h 小时" else "${h}小时${m}分钟"
    }

    /** 今天相对所选日期：用于显示「今天 / 明天 / 周几」。 */
    fun dayLabel(date: LocalDate, today: LocalDate): String = when ((date.toEpochDay() - today.toEpochDay()).toInt()) {
        0 -> "今天"
        1 -> "明天"
        2 -> "后天"
        else -> weekLabel(date)
    }

    fun weekLabel(date: LocalDate): String = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")[date.dayOfWeek.value - 1]

    /**
     * 提交前本地校验，返回 null 表示通过；否则返回可直接展示的原因。
     * 只校验规则确定的约束（日期范围、开放时段、时长、是否已过），最终以服务端审核为准。
     */
    fun validate(
        rule: LibRule,
        date: LocalDate,
        startMin: Int,
        endMin: Int,
        today: LocalDate,
        nowMinutes: Int? = null,
    ): String? {
        if (!isSupported(rule)) return "暂不支持该预约规则的时间单位"
        val count = rule.maxReserveDays.coerceIn(1, 31)
        val last = today.plusDays((count - 1).toLong())
        if (date.isBefore(today) || date.isAfter(last)) return "仅可预约今天起 $count 天内的时段"
        val open = openMinutes(rule)
        val close = closeMinutes(rule)
        if (startMin < open || endMin > close || startMin >= close) {
            return "预约时段需在开放时间 ${fmt(open)}–${fmt(close)} 内"
        }
        if (endMin <= startMin) return "结束时间需晚于开始时间"
        val step = stepMinutes(rule)
        val dur = endMin - startMin
        val minDur = minDuration(rule)
        val maxDur = maxDuration(rule)
        if (dur < minDur || dur > maxDur) {
            return "单次预约时长需为 ${durationText(minDur)}–${durationText(maxDur)}"
        }
        if ((dur - minDur) % step != 0) return "预约时长需为 ${durationText(step)} 的整数倍"
        if ((startMin - open) % step != 0) return "开始时间需从 ${fmt(open)} 起按 ${durationText(step)} 选择"
        if (date == today && nowMinutes != null && startMin <= nowMinutes) return "该时段已开始或已过，请选择更晚的时间"
        return null
    }

    /** "yyyy-MM-dd HH:mm:ss"（也兼容到分钟）→ LocalDateTime；格式不对返回 null。 */
    fun parseDateTime(text: String): LocalDateTime? {
        val s = text.trim()
        for (pattern in arrayOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm")) {
            val r = runCatching { LocalDateTime.parse(s, DateTimeFormatter.ofPattern(pattern)) }.getOrNull()
            if (r != null) return r
        }
        return null
    }

    /** 已占用时段与 [date] 当天 startMin..endMin 是否重叠；解析不了的条目忽略。 */
    fun overlaps(busy: List<LibBusySlot>, date: LocalDate, startMin: Int, endMin: Int): Boolean {
        val day = date.atStartOfDay()
        val start = day.plusMinutes(startMin.toLong())
        val end = day.plusMinutes(endMin.toLong())
        return busy.any { slot ->
            val s = parseDateTime(slot.startDate)
            val e = parseDateTime(slot.endDate)
            s != null && e != null && s.isBefore(end) && start.isBefore(e)
        }
    }

    /** 由一天中的分钟数生成接口需要的 "yyyy-MM-dd HH:mm:ss"。 */
    fun apiDateTime(date: LocalDate, minutes: Int): String = "$date ${fmt(minutes)}:00"

    /** 日终时刻 "23:59:59"。 */
    fun dayEnd(date: LocalDate): String = "$date 23:59:59"
}
