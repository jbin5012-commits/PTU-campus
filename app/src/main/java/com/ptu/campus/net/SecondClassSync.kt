package com.ptu.campus.net

import android.content.Context
import com.ptu.campus.data.ScActivity
import com.ptu.campus.data.ScActivityStat
import com.ptu.campus.data.ScBadges
import com.ptu.campus.data.ScCheckIn
import com.ptu.campus.data.ScOption
import com.ptu.campus.data.ScProfile
import com.ptu.campus.data.SecondClassData
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 第二课堂同步编排：把 [SecondClassClient] 的一堆只读接口拼成一次「刷新」。
 *
 * 分三层，职责不混：
 *  - [SecondClassClient]：单个接口 → DTO，不认识缓存；
 *  - 本类：**并发 + 容错 + 合并**，输出一份新的 [SecondClassData]；
 *  - `AppViewModel`：只管把结果 `set` 进 AppData 并弹提示。
 *
 * 容错口径（重要）：
 *  - 一次刷新（[refresh]）里任何一个接口挂了都**不清空已有缓存**，只把失败原因写进 `error`；
 *  - 只要有接口明确返回 401/403，就判定会话失效（`sessionValid = false`），
 *    界面据此显示「重新登录」而不是「网络不好」；
 *  - 学生 id / 学校 id 从 [SecondClassSessionStore] 取，取不到就退回接口里的默认值。
 *
 * 并发：抓包里官方 H5 一次进首页就并发打了 20 多个接口，这里同样用固定线程池并发，
 * 避免弱网下串行等待（10 个接口 × 3 秒读超时 = 30 秒的卡顿）。
 */
class SecondClassSync(
    context: Context,
    private val store: SecondClassSessionStore = SecondClassSessionStore(context),
) {
    private val pool = Executors.newFixedThreadPool(4) { r ->
        Thread(r, "second-class-sync").apply { isDaemon = true }
    }

    /** 学生 id：优先用保存的，其次用已有快照里的。 */
    private fun uid(cached: SecondClassData): String =
        store.studentUserId().ifBlank { cached.profile.studentUserId }

    /** 学校 id：同上。 */
    private fun schoolId(cached: SecondClassData): String =
        store.schoolId().ifBlank { cached.profile.schoolId }.ifBlank { SecondClassClient.DEFAULT_SCHOOL_ID }

    private fun client(cached: SecondClassData, base: String, uidOverride: String = ""): SecondClassClient? {
        val u = uidOverride.ifBlank { uid(cached) }
        if (u.isBlank()) return null
        return SecondClassClient(
            auth = store.authHeader(),
            cookieHeader = store.cookieHeader(),
            base = base,
            token = store.token(),
        )
    }

    /** 是否具备同步条件（有学生 id 且有凭据）。 */
    fun canSync(cached: SecondClassData): Boolean =
        uid(cached).isNotBlank() && (store.hasAuth() || store.cookieHeader().isNotBlank())

    /**
     * 全量刷新：学分 / 统计 / 排行 / 活动首页 / 字典 / 徽标 / 签到。
     *
     * @param cached 当前快照，用作「哪条接口没成功就用旧值」的兜底来源。
     * @return 合并后的新快照；即使全部失败也会返回（`error` 里写原因）。
     */
    fun refresh(cached: SecondClassData, page: Int = 1, rows: Int = SecondClassClient.ROWS): SecondClassData {
        val u = uid(cached)
        val sid = schoolId(cached)
        val c = client(cached, SecondClassClient.BASE)
            ?: return cached.copy(
                synced = false,
                error = "还没有学生 id：请先在第二课堂页面登录一次",
                sessionValid = cached.sessionValid,
            )

        var unauthorized = false
        val errors = mutableListOf<String>()

        /**
         * 跑一个任务，记下失败原因；401/403 顺手标记会话失效。
         * 任务自身返回 `Result<*>`，这里只把它摊平成「值或 null」。
         */
        fun one(label: String, block: () -> SecondClassClient.Result<*>): Any? {
            val r = runCatching(block).getOrElse {
                errors += "$label：${it.message ?: it.javaClass.simpleName}"
                return null
            }
            if (!r.ok) {
                if (r.unauthorized) unauthorized = true
                if (r.message.isNotBlank()) errors += "$label：${r.message}"
                return null
            }
            return r.value
        }

        // 一批并发任务：返回顺序与提交顺序一致，失败位是 null。
        fun batch(tasks: List<Pair<String, () -> SecondClassClient.Result<*>>>): List<Any?> {
            if (tasks.isEmpty()) return emptyList()
            val futures = tasks.map { (label, fn) -> pool.submit(Callable { one(label, fn) }) }
            return futures.map { f ->
                runCatching { f.get(60, TimeUnit.SECONDS) }.getOrElse {
                    errors += "同步超时"
                    null
                }
            }
        }

        val core = batch(
            listOf(
                "学生资料" to { c.profile(u) },
                "学分总览" to { c.score(u) },
                "学分分项" to { c.creditStats(u, cached.schoolYearId) },
                "分类统计" to { c.cateStats(u) },
                "活动列表" to { c.activities(u, page = 1, rows = rows) },
                "活动统计" to { c.activityStat(u) },
                "待签到" to { c.checkIns(u, 0) },
                "待签退" to { c.checkIns(u, 1) },
            ),
        )

        @Suppress("UNCHECKED_CAST")
        val profile = core[0] as ScProfile?
        @Suppress("UNCHECKED_CAST")
        val score = core[1] as com.ptu.campus.data.ScScore?
        @Suppress("UNCHECKED_CAST")
        val credits = core[2] as List<com.ptu.campus.data.ScCreditStat>?
        @Suppress("UNCHECKED_CAST")
        val cates = core[3] as List<com.ptu.campus.data.ScCateStat>?
        @Suppress("UNCHECKED_CAST")
        val activityPage = core[4] as Pair<List<ScActivity>, Boolean>?
        @Suppress("UNCHECKED_CAST")
        val stat = core[5] as ScActivityStat?
        @Suppress("UNCHECKED_CAST")
        val waitIn = core[6] as List<ScCheckIn>?
        @Suppress("UNCHECKED_CAST")
        val waitOut = core[7] as List<ScCheckIn>?

        val dict = batch(
            listOf(
                "学期" to { c.terms(sid) },
                "学年" to { c.schoolYears(sid) },
                "活动分类" to { c.categories(sid) },
                "活动等级" to { c.levels(sid) },
                "徽标" to { c.badges(u, sid) },
            ),
        )

        @Suppress("UNCHECKED_CAST")
        val terms = dict[0] as List<ScOption>?
        @Suppress("UNCHECKED_CAST")
        val years = dict[1] as List<ScOption>?
        @Suppress("UNCHECKED_CAST")
        val cats = dict[2] as List<ScOption>?
        @Suppress("UNCHECKED_CAST")
        val levels = dict[3] as List<ScOption>?
        @Suppress("UNCHECKED_CAST")
        val badges = dict[4] as ScBadges?

        val list = activityPage?.first
        val hasMore = activityPage?.second ?: false

        // 全部核心接口都失败：保留旧缓存，只更新失败原因。
        val coreOk = listOf(profile, score, activityPage, stat).any { it != null }
        val errText = errors.joinToString("；").take(240)

        val merged = cached.copy(
            synced = cached.synced || coreOk,
            updatedAt = if (coreOk) System.currentTimeMillis() else cached.updatedAt,
            error = if (coreOk) "" else errText.ifBlank { "第二课堂接口不可用" },
            sessionValid = when {
                unauthorized -> false
                coreOk -> true
                else -> cached.sessionValid
            },
            profile = profile ?: cached.profile.copy(
                // 资料接口可能没返回，但 id 一定是有的（路径里就带着）。
                studentUserId = u.ifBlank { cached.profile.studentUserId },
                schoolId = sid.ifBlank { cached.profile.schoolId },
            ),
            score = score ?: cached.score,
            creditStats = credits ?: cached.creditStats,
            cateStats = cates ?: cached.cateStats,
            activities = list ?: cached.activities,
            hasMore = if (list != null) hasMore else cached.hasMore,
            terms = terms?.takeIf { it.isNotEmpty() } ?: cached.terms,
            schoolYears = years?.takeIf { it.isNotEmpty() } ?: cached.schoolYears,
            categories = cats?.takeIf { it.isNotEmpty() } ?: cached.categories,
            levels = levels?.takeIf { it.isNotEmpty() } ?: cached.levels,
            stat = stat ?: cached.stat,
            badges = badges ?: cached.badges,
            checkIns = when {
                waitIn == null && waitOut == null -> cached.checkIns
                else -> (waitIn.orEmpty() + waitOut.orEmpty()).distinctBy { it.activityId + ":" + it.type }
            },
        )

        if (coreOk) {
            store.saveIdentity(merged.profile.studentUserId, merged.profile.schoolId)
            store.markSynced(merged.updatedAt)
        }
        return merged
    }

    /**
     * 只翻页：把第 `page` 页活动追加到已有列表尾部。
     * 已有相同 id 的活动直接跳过——官方列表按时间排序，翻页时可能因为新活动插入而重复。
     */
    fun loadMore(cached: SecondClassData, page: Int): SecondClassData {
        val c = client(cached, SecondClassClient.BASE)
            ?: return cached.copy(error = "还没有学生 id：请先登录")
        val r = c.activities(uid(cached), page = page, rows = SecondClassClient.ROWS)
        if (!r.ok || r.value == null) {
            return cached.copy(error = r.message.ifBlank { "加载更多失败" }, sessionValid = if (r.unauthorized) false else cached.sessionValid)
        }
        val (fresh, hasMore) = r.value
        val seen = cached.activities.map { it.key }.toHashSet()
        val merged = cached.activities + fresh.filter { seen.add(it.key) }
        return cached.copy(activities = merged, hasMore = hasMore, error = "")
    }

    /** 拉一条活动详情（不写回缓存，交给调用方决定要不要合并）。 */
    fun detail(cached: SecondClassData, activityId: String): SecondClassClient.Result<ScActivity> {
        val c = client(cached, SecondClassClient.BASE)
            ?: return SecondClassClient.Result(false, message = "还没有学生 id：请先登录")
        return c.activityDetail(uid(cached), activityId)
    }

    /** 换一个排行分类：`activityCateId` 为空表示全部。 */
    fun rank(cached: SecondClassData, cateId: String): SecondClassClient.Result<List<com.ptu.campus.data.ScRankRow>> {
        val c = client(cached, SecondClassClient.BASE)
            ?: return SecondClassClient.Result(false, message = "还没有学生 id：请先登录")
        return c.rank(uid(cached), cateId)
    }

    /** 换学年重新算学分分项。 */
    fun creditStats(cached: SecondClassData, yearId: String): SecondClassClient.Result<List<com.ptu.campus.data.ScCreditStat>> {
        val c = client(cached, SecondClassClient.BASE)
            ?: return SecondClassClient.Result(false, message = "还没有学生 id：请先登录")
        return c.creditStats(uid(cached), yearId)
    }

    /** 活动列表换筛选条件（学期 / 分类 / 报名状态 / 排序）。 */
    fun activities(
        cached: SecondClassData,
        page: Int = 1,
        termId: String = "",
        bigCateId: String = "",
        smallCateId: String = "",
        signUpState: String = "",
        orderBy: Int = 0,
        type: Int = -1,
    ): SecondClassClient.Result<Pair<List<ScActivity>, Boolean>> {
        val c = client(cached, SecondClassClient.BASE)
            ?: return SecondClassClient.Result(false, message = "还没有学生 id：请先登录")
        return c.activities(
            uid(cached),
            page = page,
            rows = SecondClassClient.ROWS,
            orderBy = orderBy,
            termId = termId,
            bigCateId = bigCateId,
            smallCateId = smallCateId,
            signUpState = signUpState,
            type = type,
        )
    }

    /**
     * 从 WebView 拦到的请求头里收下会话。
     *
     * 交给 [SecondClassSessionStore] 去重后落盘：同一个 Authorization 往往被拦到几十次，
     * 每次都写盘既费 IO 又没意义，所以比较后一致就不写。
     */
    fun captureSession(authorization: String, cookie: String) {
        if (authorization.isNotBlank()) {
            val parts = SecondClassAuth.parse(authorization)
            if (parts != null && parts.encode() != store.authHeader()) store.saveAuth(parts)
        }
        if (cookie.isNotBlank()) store.mergeCookie(cookie)
    }

    /** 只保存学生 id（从网页 URL / 接口路径里抓到时用）。 */
    fun captureIdentity(studentUserId: String, schoolId: String) {
        if (studentUserId.isBlank() && schoolId.isBlank()) return
        store.saveIdentity(
            studentUserId.ifBlank { store.studentUserId() },
            schoolId.ifBlank { store.schoolId() },
        )
    }

    fun signOut() = store.clearAuth()

    fun shutdown() {
        pool.shutdownNow()
    }
}
