package com.ptu.campus.sync

import android.content.Context
import org.json.JSONObject

/** 同步健康中心覆盖的模块。[id] 同时是持久化键，不要随意改名。 */
data class SyncModule(
    val id: String,
    val title: String,
    val detail: String,
    /** 该模块是否有定时/自动同步（否则只有登录态与手动操作）。 */
    val autoSync: Boolean,
) {
    companion object {
        const val CX = "cx"
        const val JW = "jw"
        const val WX = "wx"
        const val PARCEL = "parcel"
        const val ZHS = "zhs"
        const val PANG = "pang"
        const val NET = "net"
    }
}

/** 模块状态。取值顺序即「越靠后越需要注意」，用于排序与配色。 */
enum class SyncHealthStatus(val key: String, val label: String) {
    UNKNOWN("unknown", "无记录"),
    OK("ok", "正常"),
    SYNCING("syncing", "同步中"),
    NOT_LOGGED_IN("no_login", "未登录"),
    FAILED("failed", "同步失败"),
    EXPIRED("expired", "登录过期");

    val needsAttention: Boolean get() = this == NOT_LOGGED_IN || this == FAILED || this == EXPIRED

    companion object {
        fun of(key: String?): SyncHealthStatus = entries.firstOrNull { it.key == key } ?: UNKNOWN
    }
}

/** 单个模块的健康记录（只存本机，不含任何凭据）。 */
data class SyncHealthEntry(
    val moduleId: String,
    val status: SyncHealthStatus = SyncHealthStatus.UNKNOWN,
    val lastSuccessAt: Long = 0L,
    val lastAttemptAt: Long = 0L,
    val lastError: String = "",
    val lastErrorAt: Long = 0L,
    /** 已经是「最新结果」的尝试序号；更旧的晚到结果不再覆盖。 */
    val appliedToken: Long = 0L,
    /** 正在进行的尝试序号，0 表示空闲。 */
    val runningToken: Long = 0L,
    /** 连续失败次数：用于指数退避，成功一次即清零。 */
    val failures: Int = 0,
) {
    val running: Boolean get() = runningToken > 0L
}

/** 一次同步尝试的结论。 */
data class SyncOutcome(
    val ok: Boolean,
    val message: String,
    val at: Long = System.currentTimeMillis(),
)

/**
 * 同步健康中心的全部纯逻辑：状态判定、并发先后裁决、错误信息脱敏。
 *
 * 关键约束：并发同步时不同模块互不影响；同一模块的旧任务即使后返回，
 * 也不能把「更新的状态」回滚成旧值（用单调递增的 token 裁决）。
 */
object SyncHealthPolicy {
    private const val MAX_ERROR_LEN = 120
    private val PHONE = Regex("1[3-9]\\d{9}")
    private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val SECRET_KV = Regex(
        "(?i)(token|cookie|session|sessionid|ticket|sid|sign|authorization)=([^\\s&;,\\]]+)",
    )
    private val BLOB = Regex("[A-Za-z0-9+/=_-]{24,}")

    /**
     * 把同步结果归类成状态。
     * 「未登录，跳过」不是失败，但也不能算一次成功的同步。
     */
    fun classify(ok: Boolean, message: String): SyncHealthStatus {
        val msg = message.trim()
        if (ok) {
            val skipped = msg.contains("未登录") || msg.contains("跳过") || msg.contains("无需")
            return if (skipped) SyncHealthStatus.NOT_LOGGED_IN else SyncHealthStatus.OK
        }
        val expired = listOf("重登", "重新登录", "登录过期", "会话失效", "未登录", "Unauthorized", "401")
            .any { msg.contains(it, ignoreCase = true) }
        return if (expired) SyncHealthStatus.EXPIRED else SyncHealthStatus.FAILED
    }

    /**
     * 应用一次尝试的结论。
     *
     * @return 新的记录；如果该尝试已经被更新的尝试超越（晚到的旧任务），返回 null，调用方应丢弃结果。
     */
    fun applyFinish(
        current: SyncHealthEntry?,
        moduleId: String,
        token: Long,
        outcome: SyncOutcome,
    ): SyncHealthEntry? {
        if (current != null && token < current.appliedToken) return null
        val status = classify(outcome.ok, outcome.message)
        val base = current ?: SyncHealthEntry(moduleId = moduleId)
        return base.copy(
            moduleId = moduleId,
            status = status,
            lastAttemptAt = maxOf(base.lastAttemptAt, outcome.at),
            lastSuccessAt = if (status == SyncHealthStatus.OK) maxOf(base.lastSuccessAt, outcome.at) else base.lastSuccessAt,
            lastError = if (status.needsAttention) sanitizeMessage(outcome.message) else "",
            lastErrorAt = if (status.needsAttention) outcome.at else base.lastErrorAt,
            // 只有真正的失败才累计退避；「未登录，跳过」不算失败，但也不清零
            failures = when {
                status == SyncHealthStatus.OK -> 0
                status.needsAttention -> (base.failures + 1).coerceAtMost(99)
                else -> base.failures
            },
            appliedToken = maxOf(base.appliedToken, token),
            runningToken = if (base.runningToken == token) 0L else base.runningToken,
        )
    }

    /** 开始一次尝试：标记同步中，并记住 token。 */
    fun applyBegin(current: SyncHealthEntry?, moduleId: String, token: Long, at: Long): SyncHealthEntry =
        (current ?: SyncHealthEntry(moduleId = moduleId)).copy(
            moduleId = moduleId,
            status = SyncHealthStatus.SYNCING,
            lastAttemptAt = maxOf(current?.lastAttemptAt ?: 0L, at),
            runningToken = token,
        )

    /** 登录态变化（例如退出登录）时直接落到「未登录」，但不清除历史成功时间。 */
    fun applyLoggedOut(current: SyncHealthEntry?, moduleId: String, at: Long): SyncHealthEntry =
        (current ?: SyncHealthEntry(moduleId = moduleId)).copy(
            moduleId = moduleId,
            status = SyncHealthStatus.NOT_LOGGED_IN,
            lastAttemptAt = maxOf(current?.lastAttemptAt ?: 0L, at),
        )

    /** 错误信息脱敏：手机号、邮箱、token/cookie 键值、长串票据一律打码。 */
    fun sanitizeMessage(raw: String?): String {
        var s = raw.orEmpty().lineSequence().firstOrNull().orEmpty().trim()
        if (s.isEmpty()) return ""
        s = PHONE.replace(s, "1**********")
        s = EMAIL.replace(s, "***")
        s = SECRET_KV.replace(s) { m -> "${m.groupValues[1]}=***" }
        s = BLOB.replace(s, "***")
        if (s.length > MAX_ERROR_LEN) s = s.take(MAX_ERROR_LEN - 1) + "…"
        return s
    }

    /** 状态排序：需要处理的排在前面，其余按最近尝试时间倒序。 */
    fun sort(entries: List<SyncHealthEntry>, order: List<String>): List<SyncHealthEntry> =
        entries.sortedWith(
            compareByDescending<SyncHealthEntry> { it.status.needsAttention }
                .thenByDescending { it.lastAttemptAt }
                .thenBy { order.indexOf(it.moduleId).let { i -> if (i < 0) Int.MAX_VALUE else i } },
        )
}

/** 健康记录的 JSON 读写（独立出来便于单测，坏数据只丢自己）。 */
object SyncHealthCodec {
    private const val KEY_MODULES = "modules"
    private const val KEY_SEQ = "seq"

    fun toJson(entries: Map<String, SyncHealthEntry>, seq: Long): String {
        val modules = JSONObject()
        entries.forEach { (id, e) ->
            modules.put(id, JSONObject().apply {
                put("status", e.status.key)
                put("lastSuccessAt", e.lastSuccessAt)
                put("lastAttemptAt", e.lastAttemptAt)
                put("lastError", e.lastError)
                put("lastErrorAt", e.lastErrorAt)
                put("appliedToken", e.appliedToken)
                put("runningToken", e.runningToken)
                put("failures", e.failures)
            })
        }
        return JSONObject().apply {
            put(KEY_SEQ, seq)
            put(KEY_MODULES, modules)
        }.toString()
    }

    fun fromJson(text: String?): Pair<Map<String, SyncHealthEntry>, Long> {
        if (text.isNullOrBlank()) return emptyMap<String, SyncHealthEntry>() to 0L
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: return emptyMap<String, SyncHealthEntry>() to 0L
        val seq = root.optLong(KEY_SEQ, 0L)
        val modules = root.optJSONObject(KEY_MODULES) ?: return emptyMap<String, SyncHealthEntry>() to seq
        val out = LinkedHashMap<String, SyncHealthEntry>()
        modules.keys().forEach { id ->
            val o = modules.optJSONObject(id) ?: return@forEach
            runCatching {
                SyncHealthEntry(
                    moduleId = id,
                    status = SyncHealthStatus.of(o.optString("status")),
                    lastSuccessAt = o.optLong("lastSuccessAt", 0L),
                    lastAttemptAt = o.optLong("lastAttemptAt", 0L),
                    lastError = o.optString("lastError"),
                    lastErrorAt = o.optLong("lastErrorAt", 0L),
                    appliedToken = o.optLong("appliedToken", 0L),
                    runningToken = o.optLong("runningToken", 0L),
                    failures = o.optInt("failures", 0),
                )
            }.getOrNull()?.let { out[id] = it }
        }
        return out to seq
    }
}

/**
 * 同步健康状态的本机存储（SharedPreferences，单键 JSON）。
 *
 * 所有写入都在同一把进程级锁里做「读-改-写」，因此并发同步的不同模块不会互相覆盖；
 * token 单调递增并持久化，进程重启后旧任务也不会被误判成新结果。
 */
object SyncHealth {
    private const val PREFS = "ptu_sync_health"
    private const val KEY_STATE = "state"
    private val LOCK = Any()

    val modules: List<SyncModule> = listOf(
        SyncModule(SyncModule.CX, "学习通", "作业 / 考试 / 课程", autoSync = true),
        SyncModule(SyncModule.JW, "正方教务", "课表 / 考试 / 成绩 / 空教室", autoSync = true),
        SyncModule(SyncModule.WX, "水电与一卡通", "完美校园智能水电、校园卡余额", autoSync = true),
        SyncModule(SyncModule.PARCEL, "快递物流", "菜鸟 / 快递100 在途轨迹", autoSync = true),
        SyncModule(SyncModule.NET, "校园网", "Portal 认证与后台守护", autoSync = false),
        SyncModule(SyncModule.ZHS, "智慧树", "在线课程（网页登录，无定时同步）", autoSync = false),
        SyncModule(SyncModule.PANG, "胖乖生活", "设备只读查询（无定时同步）", autoSync = false),
    )

    fun moduleTitle(id: String): String = modules.firstOrNull { it.id == id }?.title ?: id

    /** 单个模块的记录（用于退避判断）。 */
    fun entry(ctx: Context, moduleId: String): SyncHealthEntry? =
        synchronized(LOCK) { runCatching { read(ctx).first[moduleId] }.getOrNull() }

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun read(ctx: Context): Pair<MutableMap<String, SyncHealthEntry>, Long> {
        val (map, seq) = SyncHealthCodec.fromJson(prefs(ctx).getString(KEY_STATE, null))
        return LinkedHashMap(map) to seq
    }

    private fun write(ctx: Context, entries: Map<String, SyncHealthEntry>, seq: Long) {
        prefs(ctx).edit().putString(KEY_STATE, SyncHealthCodec.toJson(entries, seq)).apply()
    }

    /** 读取全部记录（只读，不改盘）。坏数据按空处理，不会影响界面。 */
    fun snapshot(ctx: Context): Map<String, SyncHealthEntry> = synchronized(LOCK) {
        runCatching { read(ctx).first }.getOrDefault(emptyMap())
    }

    /** 开始一次同步，返回本次尝试的 token。 */
    fun begin(ctx: Context, moduleId: String, now: Long = System.currentTimeMillis()): Long =
        synchronized(LOCK) {
            runCatching {
                val (entries, seq) = read(ctx)
                val token = seq + 1
                entries[moduleId] = SyncHealthPolicy.applyBegin(entries[moduleId], moduleId, token, now)
                write(ctx, entries, token)
                token
            }.getOrDefault(0L)
        }

    /**
     * 记录一次同步结果。晚到的旧任务会被 [SyncHealthPolicy.applyFinish] 拒绝，不会回滚新状态。
     * @return 是否真正写入了状态。
     */
    fun finish(ctx: Context, moduleId: String, token: Long, outcome: SyncOutcome): Boolean =
        synchronized(LOCK) {
            runCatching {
                val (entries, seq) = read(ctx)
                val next = SyncHealthPolicy.applyFinish(entries[moduleId], moduleId, token, outcome)
                    ?: return@synchronized false
                entries[moduleId] = next
                write(ctx, entries, maxOf(seq, token))
                true
            }.getOrDefault(false)
        }

    /** 登录态明确失效时收敛为「未登录」，同时保留历史成功时间。 */
    fun markLoggedOut(ctx: Context, moduleId: String, now: Long = System.currentTimeMillis()) {
        synchronized(LOCK) {
            runCatching {
                val (entries, seq) = read(ctx)
                entries[moduleId] = SyncHealthPolicy.applyLoggedOut(entries[moduleId], moduleId, now)
                write(ctx, entries, seq)
            }
        }
    }

    /** 手动清除本机健康记录（不含各模块自身的登录态）。 */
    fun clear(ctx: Context) {
        synchronized(LOCK) {
            runCatching { prefs(ctx).edit().remove(KEY_STATE).apply() }
        }
    }

    /** 进程被结束后仍处于「同步中」的记录，启动时收敛掉，避免页面永远显示转圈。 */
    fun clearStaleRunning(ctx: Context) {
        synchronized(LOCK) {
            runCatching {
                val (entries, seq) = read(ctx)
                var changed = false
                entries.forEach { (id, e) ->
                    if (e.running) {
                        entries[id] = e.copy(runningToken = 0L, status = SyncHealthStatus.UNKNOWN)
                        changed = true
                    }
                }
                if (changed) write(ctx, entries, seq)
            }
        }
    }
}
