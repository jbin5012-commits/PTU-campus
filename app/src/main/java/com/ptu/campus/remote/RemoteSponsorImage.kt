package com.ptu.campus.remote

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.ptu.campus.util.HttpClients
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 远程赞赏码：只做**内存**缓存的图片加载。
 *
 * 约束：
 * - 页面先显示包内 drawable，加载成功后才替换（失败就一直是包内图，不弹错误、不卡页面）；
 * - 超时 5 秒、请求带 User-Agent；
 * - 同一进程内同一地址只请求一次（[inFlight] + [cache]）；
 * - 只接受 https + raw.githubusercontent.com（复用 [RemoteConfigPolicy] 的判定）；
 * - 不落盘，进程结束即失效；
 * - 响应不是图片、解码失败、图片过大 → 静默返回 null。
 */
object RemoteSponsorImage {

    private const val USER_AGENT = "PTU-Campus"
    private const val TIMEOUT_SECONDS = 5L

    /** 单张图上限：二维码类图片 4 MB 已经非常宽松，超过就是异常响应。 */
    private const val MAX_BYTES = 4 * 1024 * 1024

    /** 解码后的边长上限：画到 220dp 的卡片上足够，避免大图吃内存。 */
    private const val MAX_EDGE = 1_200

    private val http = HttpClients.builder()
        .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    /** 地址 -> 已解码的位图（成功才有条目）。 */
    private val cache = ConcurrentHashMap<String, Bitmap>()

    /** 地址 -> 是否已经有请求在飞（成功、失败都算一次）。 */
    private val inFlight = ConcurrentHashMap<String, AtomicBoolean>()

    /** 命中的内存缓存。 */
    fun peek(url: String?): Bitmap? {
        val key = url?.trim().orEmpty()
        if (key.isEmpty()) return null
        return cache[key]
    }

    /**
     * 异步加载一次。同一地址只会真正请求一次；结果通过 [onResult] 回调（后台线程）。
     *
     * 地址不合法（不是 https + 允许的主机）时直接回调 null，不发任何请求。
     */
    fun load(url: String?, onResult: (Bitmap?) -> Unit = {}) {
        val key = url?.trim().orEmpty()
        if (key.isEmpty()) {
            onResult(null)
            return
        }
        cache[key]?.let {
            onResult(it)
            return
        }
        if (!RemoteConfigPolicy.isAllowedSponsorUrl(key)) {
            onResult(null)
            return
        }
        val gate = inFlight.computeIfAbsent(key) { AtomicBoolean(false) }
        if (!gate.compareAndSet(false, true)) return
        Thread {
            val bitmap = download(key)
            if (bitmap != null) cache[key] = bitmap
            runCatching { onResult(bitmap) }
        }.apply {
            name = "sponsor-image"
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }.start()
    }

    private fun download(url: String): Bitmap? = runCatching {
        val request = okhttp3.Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        http.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val type = resp.header("Content-Type").orEmpty().lowercase()
            // 明确不是图片就早退（有些代理会把 404 页面伪装成 200）。
            if (type.isNotEmpty() && !type.startsWith("image/")) return@use null
            val body = resp.body ?: return@use null
            if (body.contentLength() > MAX_BYTES) return@use null
            val bytes = body.bytes()
            if (bytes.isEmpty() || bytes.size > MAX_BYTES) return@use null
            decodeBounded(bytes)
        }
    }.getOrNull()

    /** 先读尺寸再按需采样，避免整张大图进内存。 */
    private fun decodeBounded(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > MAX_EDGE || bounds.outHeight / sample > MAX_EDGE) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    /** 仅用于测试。 */
    internal fun resetForTest() {
        cache.clear()
        inFlight.clear()
    }
}
