package com.ptu.campus

import com.ptu.campus.net.AnnouncementChecker
import com.ptu.campus.net.RemoteCheckPolicy
import com.ptu.campus.net.UpdateChecker
import com.ptu.campus.ui.RemoteDialogKind
import com.ptu.campus.ui.nextRemoteDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject

class RemoteFeatureTest {

    @Test
    fun remoteIntervals_matchV15Policy() {
        assertEquals(30L * 60 * 1000, UpdateChecker.AUTO_CHECK_INTERVAL_MS)
        assertEquals(60L * 60 * 1000, AnnouncementChecker.FETCH_INTERVAL_MS)
        assertTrue(RemoteCheckPolicy.STARTUP_DELAY_MS <= 800L)
        assertEquals(5_000L, RemoteCheckPolicy.ANNOUNCEMENT_YIELD_MS)
    }

    @Test
    fun updateThrottle_boundariesAndVersionChangeBypass() {
        val last = 100_000L
        assertTrue(!UpdateChecker.shouldAutoCheck(last, last + UpdateChecker.AUTO_CHECK_INTERVAL_MS - 1))
        assertTrue(UpdateChecker.shouldAutoCheck(last, last + UpdateChecker.AUTO_CHECK_INTERVAL_MS))
        assertTrue(UpdateChecker.shouldAutoCheck(last, last + 1_000L, versionChanged = true))
        assertTrue(UpdateChecker.shouldAutoCheck(last, last + 1_000L, force = true))
    }

    @Test
    fun announcementThrottle_boundariesAndForcedRetry() {
        val last = 100_000L
        assertTrue(!AnnouncementChecker.shouldFetch(last, last + AnnouncementChecker.FETCH_INTERVAL_MS - 1))
        assertTrue(AnnouncementChecker.shouldFetch(last, last + AnnouncementChecker.FETCH_INTERVAL_MS))
        assertTrue(AnnouncementChecker.shouldFetch(last, last + 1_000L, force = true))
    }

    @Test
    fun launchRetry_usesTenThirtySixtySecondsAndStopsAfterThree() {
        assertEquals(listOf(10_000L, 30_000L, 60_000L), RemoteCheckPolicy.RETRY_DELAYS_MS)
        assertEquals(10_000L, RemoteCheckPolicy.retryDelayMs(1))
        assertEquals(30_000L, RemoteCheckPolicy.retryDelayMs(2))
        assertEquals(60_000L, RemoteCheckPolicy.retryDelayMs(3))
        assertNull(RemoteCheckPolicy.retryDelayMs(4))
        assertTrue(RemoteCheckPolicy.shouldBypassThrottle(versionChanged = false, consecutiveFailures = 1))
        assertTrue(!RemoteCheckPolicy.shouldBypassThrottle(versionChanged = false, consecutiveFailures = 0))
    }

    private fun releaseJson(version: String, tag: String, apkUrl: String, apkSize: Long): String {
        val assets = JSONArray().put(
            JSONObject()
                .put("name", "app-$version.apk")
                .put("browser_download_url", apkUrl)
                .put("size", apkSize),
        )
        return JSONObject()
            .put("tag_name", tag)
            .put("name", "release")
            .put("body", "notes")
            .put("assets", assets)
            .toString()
    }

    @Test
    fun versionCompare_ignoresVAndPreRelease() {
        assertTrue(UpdateChecker.isNewer("1.1.0", "1.1.1"))
        assertTrue(UpdateChecker.isNewer("1.1.0", "v2.0.0"))
        // 预发布段在比对时被剥离，1.1.0-beta 与 1.1.0 视为同一核心版本
        assertTrue(!UpdateChecker.isNewer("1.1.0-beta", "1.1.0"))
        assertTrue(UpdateChecker.isNewer("1.0.0", "1.1.0"))
        assertTrue(!UpdateChecker.isNewer("1.1.0", "1.1.0"))
        assertTrue(!UpdateChecker.isNewer("1.2.0", "1.1.0"))
        assertEquals(0, UpdateChecker.compareVersions("1.1.0", "v1.1.0"))
        // 返回值为 candidate - current：正数表示 candidate 更新
        assertEquals(-1, UpdateChecker.compareVersions("1.2.0", "1.1.9"))
        assertEquals(1, UpdateChecker.compareVersions("1.0.0", "1.1.0"))
    }

    @Test
    fun parseRelease_picksFirstApkAsset() {
        val officialUrl = "https://github.com/jbin5012-commits/PTU-campus/releases/download/v1.1.1/PTU-Campus-v1.1.1.apk"
        val info = UpdateChecker.parseRelease(releaseJson("1.1.1", "v1.1.1", officialUrl, 12345L))
        assertNotNull(info)
        assertEquals("1.1.1", info?.version)
        assertEquals("v1.1.1", info?.tagName)
        assertEquals(officialUrl, info?.apkUrl)
        assertEquals("12345", info?.apkSize?.toString())
        assertEquals("12.1 KB", info?.sizeText())
    }

    @Test
    fun parseRelease_rejectsApkLinksOutsideOfficialReleasePath() {
        val urls = listOf(
            "http://github.com/jbin5012-commits/PTU-campus/releases/download/v1.1.1/app.apk",
            "https://example.com/jbin5012-commits/PTU-campus/releases/download/v1.1.1/app.apk",
            "https://github.com/attacker/PTU-campus/releases/download/v1.1.1/app.apk",
            "https://github.com/jbin5012-commits/PTU-campus/releases/latest/app.apk",
        )
        urls.forEach { assertNull(UpdateChecker.parseRelease(releaseJson("1.1.1", "v1.1.1", it, 123L))) }
    }

    @Test
    fun parseRelease_noApkReturnsNull() {
        val json = JSONObject()
            .put("tag_name", "v1.0.0")
            .put("assets", JSONArray())
            .toString()
        assertNull(UpdateChecker.parseRelease(json))
    }

    @Test
    fun parseRelease_invalidJsonReturnsNull() {
        assertNull(UpdateChecker.parseRelease("not json"))
        assertNull(UpdateChecker.parseRelease(""))
    }

    @Test
    fun announcement_parse_and_force_flags() {
        val json = JSONObject()
            .put("id", 7)
            .put("title", "标题")
            .put("content", "正文\n第二行")
            .put("force", true)
            .put("enabled", true)
            .toString()
        val ann = AnnouncementChecker.parse(json)
        assertNotNull(ann)
        assertEquals(7, ann?.id)
        assertEquals("标题", ann?.title)
        assertEquals("正文\n第二行", ann?.content)
        assertTrue(ann?.force == true)
        assertTrue(ann?.enabled == true)

        assertNull(AnnouncementChecker.parse(""))
        // id 是必填项；缺 id 或 id 非法返回 null
        assertNull(AnnouncementChecker.parse(JSONObject().put("title", "无id").toString()))
        assertNull(AnnouncementChecker.parse(JSONObject().put("id", -1).toString()))
        // enabled=false 仍可解析，是否展示由 fetch 阶段过滤
        val disabled = AnnouncementChecker.parse(JSONObject().put("id", 1).put("enabled", false).toString())
        assertNotNull(disabled)
        assertTrue(disabled?.enabled == false)
    }

    @Test
    fun announcement_failureStates_and_successState() {
        val show: AnnouncementChecker.Result.Show = AnnouncementChecker.Result.Show(
            AnnouncementChecker.Announcement(1, "t", "c", force = false, enabled = true),
        )
        assertEquals(1, show.announcement.id)

        val failed = AnnouncementChecker.Result.Failed("网络错误")
        assertEquals("网络错误", failed.message)

        assertEquals(AnnouncementChecker.Result.None, AnnouncementChecker.Result.None)
    }

    @Test
    fun announcement_minimumSupportAndMessage_areParsedAndCachedModelIsFailOpen() {
        val ann = AnnouncementChecker.parse(
            JSONObject().put("id", 8)
                .put("min_supported_version", "1.4.0")
                .put("force_update_message", "请立即更新").toString(),
        )
        assertEquals("1.4.0", ann?.minSupportedVersion)
        assertEquals("请立即更新", ann?.forceUpdateMessage)
        assertTrue(AnnouncementChecker.isBelowMinimum("1.3.9", ann?.minSupportedVersion.orEmpty()))
        assertTrue(!AnnouncementChecker.isBelowMinimum("1.4.0", ann?.minSupportedVersion.orEmpty()))

        val missing = AnnouncementChecker.parse(JSONObject().put("id", 9).toString())
        assertEquals("", missing?.minSupportedVersion)
        assertEquals("", missing?.forceUpdateMessage)
        assertTrue(!AnnouncementChecker.isBelowMinimum("1.0.0", missing?.minSupportedVersion.orEmpty()))
        assertTrue(!AnnouncementChecker.isBelowMinimum("1.0.0", "not-a-version"))
        assertNull(AnnouncementChecker.parse("{broken"))
    }

    @Test
    fun forcedUpdate_ignoresThrottleAndSkippedVersion() {
        val last = 100_000L
        assertTrue(UpdateChecker.shouldAutoCheck(last, last + 1_000L, force = true))
        assertTrue(!UpdateChecker.shouldSkipForAutomatic(skipped = true, forceRequired = true))
        assertTrue(UpdateChecker.shouldSkipForAutomatic(skipped = true, forceRequired = false))
    }

    @Test
    fun dialogPriority_agreementBeforeAnnouncementBeforeUpdate() {
        // 三个都存在时，协议优先
        assertEquals(RemoteDialogKind.AGREEMENT,
            nextRemoteDialog(true, true, true))
        // 协议已同意，公告优先于更新
        assertEquals(RemoteDialogKind.ANNOUNCEMENT,
            nextRemoteDialog(false, true, true))
        // 只有更新
        assertEquals(RemoteDialogKind.UPDATE,
            nextRemoteDialog(false, false, true))
        // 都没有
        assertNull(nextRemoteDialog(false, false, false))
        assertNull(nextRemoteDialog(false, false, true, waitingForAnnouncement = true))
        assertEquals(RemoteDialogKind.UPDATE,
            nextRemoteDialog(false, false, true, waitingForAnnouncement = false))
        // 协议优先于更新
        assertEquals(RemoteDialogKind.AGREEMENT,
            nextRemoteDialog(true, false, true))
    }

    @Test
    fun dialogPriority_forcedUpdatePrecedesAnnouncementAndNeverWaits() {
        assertEquals(
            RemoteDialogKind.FORCE_UPDATE,
            nextRemoteDialog(false, true, true, waitingForAnnouncement = true, hasForcedUpdate = true),
        )
        assertEquals(
            RemoteDialogKind.FORCE_UPDATE,
            nextRemoteDialog(false, false, false, hasForcedUpdate = true),
        )
        assertEquals(
            RemoteDialogKind.AGREEMENT,
            nextRemoteDialog(true, true, true, hasForcedUpdate = true),
        )
    }

    @Test
    fun foregroundGate_inRetryWindowIgnoredWithoutResettingTimer() {
        // 退避等待期内：前台触发不放行（不取消、不重置计时）
        assertTrue(!RemoteCheckPolicy.shouldAllowForegroundCheck(retryPending = true, forced = false, consecutiveFailures = 1))
        assertTrue(!RemoteCheckPolicy.shouldAllowForegroundCheck(retryPending = true, forced = false, consecutiveFailures = 3))
        // 无等待中的重试：首次启动和失败已耗尽后的前台触发按节流决定，由调用方继续判断
        assertTrue(RemoteCheckPolicy.shouldAllowForegroundCheck(retryPending = false, forced = false, consecutiveFailures = 0))
        assertTrue(!RemoteCheckPolicy.shouldAllowForegroundCheck(retryPending = false, forced = false, consecutiveFailures = RemoteCheckPolicy.RETRY_DELAYS_MS.size))
        // 强制更新始终放行
        assertTrue(RemoteCheckPolicy.shouldAllowForegroundCheck(retryPending = true, forced = true, consecutiveFailures = 9))
    }

    @Test
    fun retryDelays_backoffAndCap() {
        assertEquals(10_000L, RemoteCheckPolicy.retryDelayMs(1))
        assertEquals(30_000L, RemoteCheckPolicy.retryDelayMs(2))
        assertEquals(60_000L, RemoteCheckPolicy.retryDelayMs(3))
        // 最多重试 3 次：第 4 次失败后不再等待
        assertNull(RemoteCheckPolicy.retryDelayMs(4))
    }

    @Test
    fun announcementOfflineCopy_isNotSuccess() {
        // 离线副本允许展示，但客户端不得把它当作刷新成功
        val offline = AnnouncementChecker.Result.Show(
            AnnouncementChecker.Announcement(id = 1, title = "t", content = "b", force = false, enabled = true),
            offline = true,
        )
        assertTrue(offline.offline)
        val fresh = AnnouncementChecker.Result.Show(
            AnnouncementChecker.Announcement(id = 1, title = "t", content = "b", force = false, enabled = true),
        )
        assertTrue(!fresh.offline)
}
}
