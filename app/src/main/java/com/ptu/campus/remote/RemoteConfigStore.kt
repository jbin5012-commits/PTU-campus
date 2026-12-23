package com.ptu.campus.remote

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import com.ptu.campus.util.HttpClients
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 远程配置：拉取、缓存、对外只读快照。
 *
 * 行为约束（对应验收第 1、6、7 条）：
 * - **不阻塞首屏**：调用方永远先拿 [snapshot]（包内默认 + 本地缓存的上一份有效配置），
 *   网络拉取在后台线程跑，页面从不等待、从不转圈；
 * - **同一进程只拉一次**：[AtomicBoolean] 闸门，重复调用直接返回；
 * - **不加随机参数**：URL 固定，避免把 CDN / 代理打穿；
 * - **静默失败**：网络失败、超时、404、坏 JSON 全部走缓存或默认值，不弹错误、不崩溃；
 * - **只缓存校验通过的整份配置**：校验失败的那一份不写盘；
 * - **不落地任何个人数据**：缓存只有配置正文与拉取时间。
 *
 * 1.9.5 起，进程内快照本身是一个 Compose `MutableState`：拉取成功 → 写缓存 → [publish]，
 * 所有正在显示的页面（今天 / 服务 / 关于作者 / 赞助作者 / 学校功能）在同一次重组里拿到
 * 新的功能开关、QQ 群号与赞赏码地址。没有额外依赖，也没有各自的轮询。
 */
object RemoteConfigStore {

    /** 配置地址（固定，不带任何 query 参数）。 */
    const val CONFIG_URL =
        "https://raw.githubusercontent.com/jbin5012-commits/PTU-campus/main/remote-config.json"

    const val PREF_NAME = "ptu_remote_config"
    const val KEY_JSON = "config_json"
    const val KEY_FETCHED_AT = "config_fetched_at_ms"

    private const val USER_AGENT = "PTU-Campus"

    /** 请求超时：短到不会让用户察觉，长到弱网也能成。 */
    private const val TIMEOUT_SECONDS = 5L

    private val http = HttpClients.builder()
        .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    /**
     * 进程内唯一的「当前生效配置」；null 表示还没读到任何一份（用包内默认）。
     *
     * 用 Compose 的 `MutableState` 而不是普通字段：页面读它就是在订阅，
     * [publish] 写入时所有读到它的 Composable 自动重组。
     */
    private val current = mutableStateOf<RemoteConfig?>(null)

    /** 本进程是否已经发起过一次拉取（无论成败）。 */
    private val started = AtomicBoolean(false)

    /** 当前生效的配置；首屏直接读它，永远不等待网络。在 Composable 里读即自动订阅。 */
    fun snapshot(): RemoteConfig? = current.value

    /** 与 [snapshot] 同义，名字更明确：在 Composable 里读它。 */
    fun observe(): RemoteConfig? = current.value

    /**
     * 发布一份新配置（写快照 + 通知订阅者）。
     *
     * 拉取发生在后台线程，而 Compose 的状态写入最好落回主线程；
     * 拿不到主线程 Looper（单测 / 非 Android 环境）时才直接写。
     */
    internal fun publish(config: RemoteConfig?) {
        val posted = runCatching {
            val main = android.os.Looper.getMainLooper() ?: return@runCatching false
            android.os.Handler(main).post { current.value = config }
            true
        }.getOrDefault(false)
        if (!posted) current.value = config
    }

    /** 进程启动时先装载本地缓存，让首屏拿到上一份有效配置。 */
    fun warmUp(ctx: Context) {
        if (current.value != null) return
        val cached = readCache(ctx) ?: return
        // 主线程调用：直接写，保证首帧就能读到，不留一次 Handler 往返。
        if (current.value == null) current.value = cached
    }

    /**
     * 异步拉取一次。重复调用、或本进程已经拉过，都直接返回。
     *
     * @param onUpdate 拿到新配置后回调（在后台线程），调用方自己切主线程再触发重组。
     */
    fun fetchOnce(ctx: Context, onUpdate: (RemoteConfig) -> Unit = {}) {
        if (!started.compareAndSet(false, true)) return
        val appCtx = ctx.applicationContext
        Thread {
            val next = downloadAndParse() ?: return@Thread
            writeCache(appCtx, next)
            // 先发布状态再回调：页面在这一帧就拿到新开关，onUpdate 只是给老调用方留的钩子。
            publish(next)
            runCatching { onUpdate(next) }
        }.apply {
            name = "remote-config"
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }.start()
    }

    /** 拉取并解析；任何异常都返回 null（静默）。 */
    internal fun downloadAndParse(): RemoteConfig? = runCatching {
        val request = okhttp3.Request.Builder()
            .url(CONFIG_URL)
            .header("User-Agent", USER_AGENT)
            .build()
        http.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val body = resp.body?.string().orEmpty()
            // 只有整份校验通过才返回；坏 JSON / 版本不对 → null（不写缓存）。
            RemoteConfigPolicy.parse(body)
        }
    }.getOrNull()

    /** 读上一份校验通过的配置；缓存损坏时返回 null 并顺手清掉。 */
    fun readCache(ctx: Context): RemoteConfig? = runCatching {
        val prefs = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val json = prefs.getString(KEY_JSON, null) ?: return@runCatching null
        val parsed = RemoteConfigPolicy.parse(json)
        if (parsed == null) {
            // 缓存被写坏了：丢掉，别让它一直拖累启动。
            prefs.edit().remove(KEY_JSON).remove(KEY_FETCHED_AT).apply()
        }
        parsed
    }.getOrNull()

    /** 只写入校验通过的配置。 */
    fun writeCache(ctx: Context, config: RemoteConfig) {
        runCatching {
            // 注意：Config → JSON 的序列化由 [RemoteConfigPolicy] 之外的调用方保证一一对应，
            // 这里额外再校验一次，防止上游传进来的对象不合法。
            val json = toJson(config)
            if (RemoteConfigPolicy.parse(json) == null) return
            ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
                .putString(KEY_JSON, json)
                .putLong(KEY_FETCHED_AT, System.currentTimeMillis())
                .apply()
        }
    }

    fun cachedAt(ctx: Context): Long =
        runCatching { ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getLong(KEY_FETCHED_AT, 0L) }
            .getOrDefault(0L)

    /** 仅用于测试与「恢复默认」：清掉进程内状态。 */
    internal fun resetForTest() {
        current.value = null
        started.set(false)
    }

    /** 可测：把一份配置序列化回 JSON（与 [RemoteConfigPolicy.parse] 严格互为逆运算）。 */
    fun toJson(config: RemoteConfig): String {
        val root = org.json.JSONObject()
        root.put("version", RemoteConfigPolicy.SUPPORTED_VERSION)
        val flags = org.json.JSONObject()
        config.featureFlags.forEach { (k, v) -> flags.put(k, v) }
        root.put("feature_flags", flags)
        val links = org.json.JSONObject()
        config.serviceLinks.forEach { (k, v) -> links.put(k, v) }
        root.put("service_links", links)
        val author = org.json.JSONObject()
        author.put("qq_group", config.qqGroup)
        author.put("sponsor_code_url", config.sponsorCodeUrl)
        root.put("author", author)
        return root.toString()
    }
}
