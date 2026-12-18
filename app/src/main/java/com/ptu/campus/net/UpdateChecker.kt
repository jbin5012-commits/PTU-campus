package com.ptu.campus.net

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * 远程更新检查与 APK 下载安装。
 *
 * - 更新源：GitHub Releases API `releases/latest`，解析 tag_name / body / assets 里 .apk 的
 *   `browser_download_url` 与 `size`。
 * - 版本比对：tag 去掉前缀 `v` 后按语义化版本与本地版本比较，只有候选版本更新才提示。
 * - 检查节奏：自动检查 30 分钟一次，跳过的版本不再自动弹；手动检查不受限制。
 * - 下载与安装：OkHttp 下载到应用私有目录，[FileProvider] 生成 URI 拉起系统安装器；
 *   Android 8+ 无「未知来源安装」权限时先引导到设置页。
 *
 * 所有网络与文件操作都在协程 IO 线程执行，任何异常都以 [CheckResult] 形式返回，绝不抛出崩溃。
 */
object UpdateChecker {
    const val GITHUB_RELEASES_URL =
        "https://api.github.com/repos/jbin5012-commits/PTU-campus/releases/latest"
    const val GITHUB_RELEASES_PAGE_URL =
        "https://github.com/jbin5012-commits/PTU-campus/releases/latest"
    const val PREF_NAME = "ptu_remote_update"
    const val KEY_LAST_CHECK_MS = "last_check_ms"
    const val KEY_SKIPPED = "skipped_versions"
    const val KEY_LAST_SEEN_VERSION = "last_seen_version"

    const val AUTO_CHECK_INTERVAL_MS: Long = 30L * 60 * 1000

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /** 更新检查结果。 */
    sealed class CheckResult {
        /** 有可用新版本。 */
        data class Update(val info: ReleaseInfo) : CheckResult()
        /** 已是最新。 */
        data object UpToDate : CheckResult()
        /** 检查失败（网络、解析等），静默跳过。 */
        data class Failed(val message: String) : CheckResult()
    }

    data class ReleaseInfo(
        val version: String,
        val tagName: String,
        val notes: String,
        val apkUrl: String,
        val apkSize: Long,
        val raw: String = "",
    ) {
        fun sizeText(): String {
            if (apkSize <= 0L) return "大小未知"
            val kb = apkSize / 1024.0
            val mb = apkSize / 1024.0 / 1024.0
            return when {
                mb >= 1024 -> String.format("%.2f GB", mb / 1024)
                mb >= 1 -> String.format("%.1f MB", mb)
                else -> String.format("%.1f KB", kb)
            }
        }
    }

    // ---------------- 版本比对 ----------------

    /**
     * 语义化版本比较：去掉前导 `v`，按 `.` 拆分逐段按数字比较，缺失段按 0。
     * 返回值：正数表示 [candidate] 更新，负数表示 [current] 更新，0 表示相等。
     * 任一版本无法解析时返回负数（视为不更新，静默跳过，避免误弹）。
     */
    fun compareVersions(current: String, candidate: String): Int {
        val a = normalize(current) ?: return -1
        val b = normalize(candidate) ?: return -1
        val size = maxOf(a.size, b.size)
        for (i in 0 until size) {
            val x = a.getOrNull(i) ?: 0
            val y = b.getOrNull(i) ?: 0
            if (x != y) return y - x
        }
        return 0
    }

    private fun normalize(version: String): List<Int>? {
        val v = version.trim().removePrefix("v").removePrefix("V")
        // 去掉预发布/构建元数据（如 1.1.0-beta.1）
        val core = v.substringBefore('-').substringBefore('+').trim()
        if (core.isBlank()) return null
        return core.split('.').mapNotNull { it.trim().toIntOrNull() }
            .takeIf { it.isNotEmpty() && it.size <= 4 }
    }

    /** 候选版本是否比当前版本更新。 */
    fun isNewer(current: String, candidate: String): Boolean =
        compareVersions(current, candidate) > 0

    fun shouldSkipForAutomatic(skipped: Boolean, forceRequired: Boolean): Boolean =
        skipped && !forceRequired

    // ---------------- 解析 ----------------

    /** 解析 GitHub Releases JSON；失败或找不到 APK 返回 null（静默跳过）。 */
    fun parseRelease(json: String): ReleaseInfo? {
        return runCatching {
            val root = JSONObject(json)
            val tagName = root.optString("tag_name").trim()
            if (tagName.isBlank()) return null
            // version 去掉前导 v，用于展示与版本比较；tagName 保留原值。
            val version = tagName.removePrefix("v").removePrefix("V")
            val notes = root.optString("body").ifBlank { "新版本已发布。" }
            val assets = root.optJSONArray("assets") ?: return null
            val apk = pickApkAsset(assets) ?: return null
            ReleaseInfo(
                version = version,
                tagName = tagName.trim(),
                notes = notes,
                apkUrl = apk.optString("browser_download_url").ifBlank { return null },
                apkSize = apk.optLong("size", 0L),
                raw = json,
            )
        }.getOrNull()
    }

    private fun pickApkAsset(assets: org.json.JSONArray): JSONObject? {
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name").lowercase()
            if (name.endsWith(".apk")) return a
        }
        return null
    }

    // ---------------- 节奏与跳过 ----------------

    /** 读取上次自动检查时间戳；无记录返回 0。 */
    fun lastCheckMs(ctx: Context): Long =
        runCatching { ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getLong(KEY_LAST_CHECK_MS, 0L) }
            .getOrDefault(0L)

    fun lastSeenVersion(ctx: Context): String = runCatching {
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_SEEN_VERSION, "").orEmpty()
    }.getOrDefault("")

    fun hasVersionChanged(ctx: Context, currentVersion: String): Boolean =
        lastSeenVersion(ctx) != currentVersion

    fun markVersionSeen(ctx: Context, currentVersion: String) {
        runCatching {
            ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_LAST_SEEN_VERSION, currentVersion).apply()
        }
    }

    /** 首次安装、覆盖升级和失败重试可绕过普通自动检查节流。 */
    fun shouldAutoCheck(
        lastCheck: Long,
        now: Long,
        versionChanged: Boolean = false,
        force: Boolean = false,
    ): Boolean = force || versionChanged || now - lastCheck !in 0L until AUTO_CHECK_INTERVAL_MS

    /** 是否到了自动检查时机（30 分钟内只查一次）。 */
    fun shouldAutoCheck(ctx: Context, now: Long = System.currentTimeMillis()): Boolean =
        shouldAutoCheck(lastCheckMs(ctx), now)

    /** 记录一次自动检查，避免 30 分钟内重复请求。 */
    fun markChecked(ctx: Context) {
        runCatching {
            ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit().putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis()).apply()
        }
    }

    /** 已跳过的版本号集合。 */
    fun skippedVersions(ctx: Context): Set<String> =
        runCatching {
            val raw = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY_SKIPPED, "") ?: ""
            raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        }.getOrDefault(emptySet())

    /** 某个版本是否已被跳过（自动检查不再弹，手动检查仍可弹）。 */
    fun isSkipped(ctx: Context, version: String): Boolean = skippedVersions(ctx).contains(version)

    /** 跳过该版本。 */
    fun skipVersion(ctx: Context, version: String) {
        val set = (skippedVersions(ctx) + version).toMutableSet()
        runCatching {
            ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_SKIPPED, set.joinToString(",")).apply()
        }
    }

    // ---------------- 检查 ----------------

    /** 拉取并解析最新版本信息；不比较版本，返回原始结果。失败静默。 */
    suspend fun fetchLatest(currentVersion: String, manual: Boolean = false): CheckResult {
        return try {
            val req = Request.Builder()
                .url(GITHUB_RELEASES_URL)
                .header("User-Agent", "PTU-Campus/$currentVersion")
                .header("Accept", "application/vnd.github+json")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val rateLimited = resp.code == 429 ||
                        (resp.code == 403 && resp.header("X-RateLimit-Remaining") == "0")
                    if (rateLimited) {
                        return CheckResult.Failed("GitHub API 限流（HTTP ${resp.code}），请稍后重试")
                    }
                    return CheckResult.Failed("更新源返回 HTTP ${resp.code}")
                }
                val body = resp.body?.string().orEmpty()
                val info = parseRelease(body) ?: return CheckResult.Failed("更新信息解析失败")
                when {
                    isNewer(currentVersion, info.version) -> CheckResult.Update(info)
                    else -> CheckResult.UpToDate
                }
            }
        } catch (e: Exception) {
            CheckResult.Failed("网络请求失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** 自动检查入口；[force] 绕过节流，[ignoreSkipped] 仅供强制更新使用。 */
    suspend fun autoCheck(
        ctx: Context,
        currentVersion: String,
        now: Long = System.currentTimeMillis(),
        force: Boolean = false,
        ignoreSkipped: Boolean = false,
    ): CheckResult {
        val versionChanged = hasVersionChanged(ctx, currentVersion)
        if (!shouldAutoCheck(lastCheckMs(ctx), now, versionChanged, force)) return CheckResult.UpToDate
        val result = fetchLatest(currentVersion, manual = false)
        if (result is CheckResult.Update) {
            if (shouldSkipForAutomatic(isSkipped(ctx, result.info.version), ignoreSkipped)) {
                markChecked(ctx)
                return CheckResult.UpToDate
            }
        }
        if (result !is CheckResult.Failed) markChecked(ctx)
        return result
    }

    // ---------------- 下载与安装 ----------------

    sealed class DownloadResult {
        data object Success : DownloadResult()
        data object Cancelled : DownloadResult()
        data class Failed(val message: String) : DownloadResult()
    }

    /**
     * 可取消的 APK 下载器。调用 [cancel] 后协程在下一次读循环处停止并删除半成品。
     */
    class ApkDownloader private constructor(val target: File) {
        @Volatile
        var cancelled = false
            private set

        fun cancel() {
            cancelled = true
        }

        companion object {
            /** 下载到应用私有目录，无需存储权限。 */
            fun create(ctx: Context, version: String): ApkDownloader {
                val dir = File(ctx.filesDir, "downloads").apply { if (!exists()) mkdirs() }
                val safe = version.replace(Regex("[^A-Za-z0-9._-]"), "_")
                return ApkDownloader(File(dir, "PTU-Campus-$safe.apk"))
            }
        }
    }

    /**
     * 下载 APK 到 [downloader.target]。每读完一块回调一次进度（0~100，未知时传 -1）。
     * 取消时删除文件并返回失败，不抛异常。
     */
    suspend fun download(
        downloader: ApkDownloader,
        url: String,
        onProgress: (Float) -> Unit,
    ): Boolean = downloadDetailed(downloader, url, onProgress) is DownloadResult.Success

    suspend fun downloadDetailed(
        downloader: ApkDownloader,
        url: String,
        onProgress: (Float) -> Unit,
    ): DownloadResult {
        return try {
            withContext(Dispatchers.IO) {
                ensureActive()
                val req = Request.Builder().url(url).get().build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        onProgress(-1f)
                        return@withContext DownloadResult.Failed("下载服务器返回 HTTP ${resp.code}")
                    }
                    val total = resp.body?.contentLength() ?: -1L
                    val input = resp.body?.byteStream()
                        ?: return@withContext DownloadResult.Failed("下载响应为空")
                    val out = FileOutputStream(downloader.target)
                    try {
                        val buf = ByteArray(8192)
                        var read = 0L
                        while (true) {
                            if (downloader.cancelled) {
                                out.close()
                                downloader.target.delete()
                                return@withContext DownloadResult.Cancelled
                            }
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            read += n
                            if (total > 0) onProgress(read * 100f / total) else onProgress(-1f)
                        }
                        out.flush()
                        out.close()
                        DownloadResult.Success
                    } catch (e: Exception) {
                        runCatching { out.close() }
                        downloader.target.delete()
                        DownloadResult.Failed("下载中断：${e.message ?: e.javaClass.simpleName}")
                    } finally {
                        runCatching { input.close() }
                    }
                }
            }
        } catch (e: Exception) {
            runCatching { downloader.target.delete() }
            if (downloader.cancelled) DownloadResult.Cancelled
            else DownloadResult.Failed("下载失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun openReleasesPage(ctx: Context): Boolean = runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_RELEASES_PAGE_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        true
    }.getOrDefault(false)

    /** 安装状态。 */
    sealed class InstallState {
        /** 已拉起系统安装器。 */
        data object Started : InstallState()
        /** 需要先授予「未知来源安装」权限，返回后应再次调用 [install]。 */
        data object NeedPermission : InstallState()
        /** 安装流程失败（无 URI、无 Activity 等）。 */
        data object Failed : InstallState()
    }

    /**
     * 用 FileProvider URI 拉起系统安装器。Android 8+ 若无安装权限返回 [InstallState.NeedPermission]，
     * 调用方应引导用户到 [ACTION_MANAGE_UNKNOWN_APP_SOURCES] 设置页，回来后再次调用本方法。
     */
    fun install(ctx: Context, file: File): InstallState {
        return try {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val pm = ctx.packageManager
                if (!pm.canRequestPackageInstalls()) return InstallState.NeedPermission
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            // 先 try 一次拉起；异常时 runCatching 捕获，不重复弹第二个安装器。
            return runCatching { ctx.startActivity(intent) }
                .fold({ InstallState.Started }, { InstallState.Failed })
        } catch (e: Exception) {
            InstallState.Failed
        }
    }

    /** 引导用户到「未知来源安装」设置页。 */
    fun openInstallPermissionSettings(ctx: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${ctx.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
        }
    }
}
