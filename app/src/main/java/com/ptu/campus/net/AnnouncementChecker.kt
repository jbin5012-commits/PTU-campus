package com.ptu.campus.net

import com.ptu.campus.util.HttpClients

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 远程公告拉取。
 *
 * - 公告源：GitHub 仓库项目根目录的 `announcement.json`（raw 文件）。
 * - 格式：`{"id":1,"title":"标题","content":"正文","force":false,"enabled":true}`
 * - 启动及回到前台自动拉取，1 小时内不重复拉取；`enabled=false` 或 id 与本地已读 id 相同时不展示。
 * - 拉取失败静默跳过，任何异常都以 [Result] 返回，不崩溃。
 */
object AnnouncementChecker {
    const val ANNOUNCEMENT_URL =
        "https://raw.githubusercontent.com/jbin5012-commits/PTU-campus/main/announcement.json"
    const val PREF_NAME = "ptu_remote_announcement"
    const val KEY_LAST_FETCH_MS = "last_fetch_ms"
    private const val KEY_CACHE = "latest_json"
    const val KEY_READ_ID = "read_id"

    const val FETCH_INTERVAL_MS: Long = 60L * 60 * 1000

    private val http = HttpClients.builder()
        .callTimeout(10, TimeUnit.SECONDS)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    data class Announcement(
        val id: Int,
        val title: String,
        val content: String,
        val force: Boolean,
        val enabled: Boolean,
        val minSupportedVersion: String = "",
        val forceUpdateMessage: String = "",
    )

    /** 公告拉取结果。 */
    sealed class Result {
        /** 有需要展示的公告。 */
        data class Show(val announcement: Announcement, val offline: Boolean = false) : Result()
        /** 无公告（未启用、已读、无变化或暂不展示）。 */
        data object None : Result()
        /** 拉取失败，静默跳过。 */
        data class Failed(val message: String) : Result()
    }

    /** 解析公告 JSON，字段不合法时返回 null。 */
    fun parse(json: String): Announcement? = runCatching {
        val root = JSONObject(json)
        val id = root.optInt("id", -1)
        if (id < 0) return null
        Announcement(
            id = id,
            title = root.optString("title").ifBlank { "公告" },
            content = root.optString("content").ifBlank { "（暂无内容）" },
            force = root.optBoolean("force", false),
            enabled = root.optBoolean("enabled", true),
            minSupportedVersion = root.optString("min_supported_version").trim(),
            forceUpdateMessage = root.optString("force_update_message"),
        )
    }.getOrNull()

    /** 仅使用最后一次成功缓存；从未成功拉取或版本无效时均 fail-open。 */
    fun cached(ctx: Context): Announcement? = runCatching {
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CACHE, null)?.let(::parse)
    }.getOrNull()

    fun isBelowMinimum(currentVersion: String, minSupportedVersion: String): Boolean =
        minSupportedVersion.isNotBlank() && UpdateChecker.isNewer(currentVersion, minSupportedVersion)

    /** 上次拉取时间戳（毫秒），未记录返回 0。 */
    fun lastFetchMs(ctx: Context): Long =
        runCatching { ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getLong(KEY_LAST_FETCH_MS, 0L) }
            .getOrDefault(0L)

    fun shouldFetch(lastFetch: Long, now: Long, force: Boolean = false): Boolean =
        force || now - lastFetch !in 0L until FETCH_INTERVAL_MS

    /** 是否允许自动拉取（1 小时内不重复拉取）。 */
    fun shouldFetch(ctx: Context, now: Long = System.currentTimeMillis()): Boolean =
        shouldFetch(lastFetchMs(ctx), now)

    /** 已读过公告 id，从未记录返回 -1。 */
    fun readId(ctx: Context): Int =
        runCatching { ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getInt(KEY_READ_ID, -1) }
            .getOrDefault(-1)

    /** 标记公告已读。 */
    fun markRead(ctx: Context, id: Int) {
        runCatching {
            ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit().putInt(KEY_READ_ID, id).apply()
        }
    }

    /**
     * 拉取公告并判断是否展示。
     * @param manual true 为手动重读，允许查看已读公告。两种入口共享 1 小时缓存。
     * @param force 升级或失败重试时绕过缓存有效期，仍复用本地缓存作离线兜底。
     */
    suspend fun fetch(
        ctx: Context,
        manual: Boolean = false,
        now: Long = System.currentTimeMillis(),
        force: Boolean = false,
    ): Result {
        val prefs = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val cached = prefs.getString(KEY_CACHE, null)?.let(::parse)
        // 首页入口用于阅读。短时间重复打开时直接读本地，避免每次都等待网络。
        val fresh = !shouldFetch(lastFetchMs(ctx), now, force)
        if (cached != null && fresh) {
            return decide(cached, readId(ctx), manual)
        }
        return try {
            val req = Request.Builder().url(ANNOUNCEMENT_URL).header("User-Agent", "PTU-Campus").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body?.string().orEmpty()
                val ann = parse(body) ?: error("公告解析失败")
                prefs.edit().putString(KEY_CACHE, body).putLong(KEY_LAST_FETCH_MS, now).apply()
                decide(ann, readId(ctx), manual)
            }
        } catch (e: Exception) {
            if (cached != null) {
                val previous = decide(cached, readId(ctx), manual)
                if (previous is Result.Show) return previous.copy(offline = true)
            }
            Result.Failed(e.message.orEmpty())
        }
    }

    internal fun decide(ann: Announcement, readId: Int, manual: Boolean): Result =
        if (ann.enabled && (manual || ann.id != readId)) Result.Show(ann) else Result.None
}
