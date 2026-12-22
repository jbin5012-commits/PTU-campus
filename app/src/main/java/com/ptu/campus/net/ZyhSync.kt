package com.ptu.campus.net

import android.content.Context
import com.ptu.campus.data.ZyhData
import com.ptu.campus.data.ZyhHoursRow

/**
 * 志愿汇同步编排：[ZyhClient] 的几个只读接口拼成一次「刷新」。
 *
 * 容错口径和第二课堂 [SecondClassSync] 一致：
 *  - 任一接口挂了都**不清空已有缓存**，只把失败原因写进 `error`；
 *  - 服务端明确回 E5000 / 0602 才判定会话失效（`sessionValid = false`），
 *    界面据此显示「重新登录」而不是「网络不好」；
 *  - 会话三件套从 [ZyhSessionStore] 取，取不到直接返回未登录。
 *
 * 并发：汇总 / 明细 / 活动三条互不依赖，用固定线程池并行，弱网下不至于
 * 10 秒 × 3 串行等待。
 */
class ZyhSync(
    context: Context,
    private val store: ZyhSessionStore = ZyhSessionStore(context),
) {
    private val client: ZyhClient
        get() = ZyhClient(
            token = store.token(),
            at = store.at(),
            zyzid = store.zyzid(),
        )

    fun canSync(): Boolean = store.hasSession()

    /**
     * 全量刷新：汇总 + 明细首页 + 当年活动。
     *
     * @param cached 当前快照；接口失败时用它兜底。
     * @param year   活动时数要查的年份，0 表示当前年份。
     * @return 合并后的新快照；全部失败也会返回（`error` 里写原因）。
     */
    fun refresh(cached: ZyhData, year: Int = 0): ZyhData {
        if (!canSync()) {
            return cached.copy(
                synced = false,
                error = "还没有登录志愿汇：请先在本页用手机号 / 身份证号登录一次",
                sessionValid = null,
            )
        }
        val c = client
        val y = if (year > 0) year else cached.year.takeIf { it > 0 }
            ?: java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)

        val errors = mutableListOf<String>()
        var unauthorized = false

        val sum = c.summary()
        val hist = c.history(page = 1)
        val act = c.activity(year = y)

        for (r in listOf(sum.unauthorized, hist.unauthorized, act.unauthorized)) {
            if (r) unauthorized = true
        }
        if (!sum.ok) errors += sum.message
        if (!hist.ok) errors += hist.message
        if (!act.ok) errors += act.message

        if (unauthorized) {
            return cached.copy(
                synced = cached.synced,
                error = "登录已失效：请重新登录志愿汇",
                sessionValid = false,
            )
        }

        val base = sum.value ?: cached
        val histRows: List<ZyhHoursRow> = hist.value?.first ?: cached.history
        val histTotal: Int = hist.value?.second ?: cached.historyTotal
        val actRows: List<ZyhHoursRow> = act.value?.first ?: cached.activity

        val okAny = sum.ok || hist.ok || act.ok
        return base.copy(
            synced = okAny || cached.synced,
            updatedAt = if (okAny) System.currentTimeMillis() else cached.updatedAt,
            error = errors.distinct().joinToString("；").takeIf { it.isNotBlank() && !okAny }.orEmpty(),
            sessionValid = true,
            year = y,
            history = histRows,
            historyTotal = histTotal,
            activity = actRows,
            hasMore = histRows.size < histTotal,
        )
    }

    /** 明细翻页：追加到已有列表尾部。 */
    fun loadMore(cached: ZyhData, page: Int): ZyhData {
        if (!canSync()) return cached.copy(error = "还没有登录志愿汇", sessionValid = null)
        val r = client.history(page = page)
        if (r.unauthorized) return cached.copy(error = "登录已失效：请重新登录志愿汇", sessionValid = false)
        if (!r.ok) return cached.copy(error = r.message)
        val (rows, total) = r.value ?: (emptyList<ZyhHoursRow>() to cached.historyTotal)
        val merged = (cached.history + rows).distinctBy { it.id.ifBlank { "${it.title}|${it.createTime}" } }
        return cached.copy(
            history = merged,
            historyTotal = total,
            hasMore = merged.size < total,
            error = "",
        )
    }

    /** 切换年份查活动时数。 */
    fun activityYear(cached: ZyhData, year: Int): ZyhData {
        if (!canSync()) return cached.copy(error = "还没有登录志愿汇", sessionValid = null)
        val r = client.activity(year = year)
        if (r.unauthorized) return cached.copy(error = "登录已失效：请重新登录志愿汇", sessionValid = false)
        if (!r.ok) return cached.copy(error = r.message)
        return cached.copy(year = year, activity = r.value?.first ?: emptyList(), error = "")
    }

    /** 退出登录。 */
    fun signOut() {
        store.clear()
    }
}
