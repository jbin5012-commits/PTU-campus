package com.ptu.campus

import com.ptu.campus.net.AnnouncementChecker
import com.ptu.campus.net.UpdateChecker
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateCheckerTest {

    @get:Rule
    val temp = TemporaryFolder()

    @get:Rule
    val server = MockWebServer()

    @Test
    fun normalize_anyNonNumericSegmentInvalidatesWholeVersion() {
        assertEquals(-1, UpdateChecker.compareVersions("1.4.0", "1.5.bad"))
        assertEquals(-1, UpdateChecker.compareVersions("1.0.0", "1.bad.9"))
        assertEquals(-1, UpdateChecker.compareVersions("1.0.0", "1..5"))
        assertEquals(-1, UpdateChecker.compareVersions("1.0.0", "1.5."))
        assertEquals(-1, UpdateChecker.compareVersions("1.0.0", "1.-5.0"))
        assertFalse(UpdateChecker.isNewer("1.4.0", "1.5.bad"))
        assertFalse(UpdateChecker.isNewer("1.0.0", "1.bad.9"))
    }

    @Test
    fun invalidMinimumVersion_failsOpen() {
        assertFalse(AnnouncementChecker.isBelowMinimum("1.4.0", "1.5.bad"))
        assertFalse(AnnouncementChecker.isBelowMinimum("1.0.0", "1.bad.9"))
        assertTrue(AnnouncementChecker.isBelowMinimum("1.4.0", "1.5.0"))
    }

    @Test
    fun knownSize_validApkSucceedsAndWritesExactBytes() = runBlocking {
        val payload = apkBytes(32_768)
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))
        val (downloader, target) = newDownloader()

        val result = UpdateChecker.downloadDetailed(downloader, release(payload.size.toLong())) { }

        assertSame(UpdateChecker.DownloadResult.Success, result)
        assertArrayEquals(payload, target.readBytes())
    }

    @Test
    fun knownSize_unknownSizeApiStillAcceptsValidZip() = runBlocking {
        val payload = apkBytes(64)
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))
        val (downloader, target) = newDownloader()

        val result = UpdateChecker.downloadDetailed(downloader, apkUrl()) { }

        assertSame(UpdateChecker.DownloadResult.Success, result)
        assertArrayEquals(payload, target.readBytes())
    }

    @Test
    fun knownSize_shortAndLongBodiesFailAndDeleteTarget() = runBlocking {
        val shortBody = apkBytes(31)
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(shortBody)))
        val (shortDownloader, shortTarget) = newDownloader("short.apk")
        val shortResult = UpdateChecker.downloadDetailed(shortDownloader, release(64L)) { }
        assertTrue(shortResult is UpdateChecker.DownloadResult.Failed)
        assertTrue((shortResult as UpdateChecker.DownloadResult.Failed).message.contains("大小不匹配"))
        assertFalse(shortTarget.exists())

        val longBody = apkBytes(65)
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(longBody)))
        val (longDownloader, longTarget) = newDownloader("long.apk")
        val longResult = UpdateChecker.downloadDetailed(longDownloader, release(64L)) { }
        assertTrue(longResult is UpdateChecker.DownloadResult.Failed)
        assertTrue((longResult as UpdateChecker.DownloadResult.Failed).message.contains("大小不匹配"))
        assertFalse(longTarget.exists())
    }

    @Test
    fun knownSize_truncatedBodyWithoutContentLengthFails() = runBlocking {
        val truncated = apkBytes(37)
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody(Buffer().write(truncated))
                .removeHeader("Content-Length")
                .setSocketPolicy(SocketPolicy.DISCONNECT_AT_END),
        )
        val (downloader, target) = newDownloader()

        val result = UpdateChecker.downloadDetailed(downloader, release(128L)) { }

        assertTrue(result is UpdateChecker.DownloadResult.Failed)
        assertTrue((result as UpdateChecker.DownloadResult.Failed).message.contains("大小不匹配"))
        assertFalse(target.exists())
    }

    @Test
    fun emptyResponse_failsAndDeletesOldSameVersionTarget() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody(""))
        val (downloader, target) = newDownloader()
        target.writeBytes(apkBytes(16))

        val result = UpdateChecker.downloadDetailed(downloader, release(16L)) { }

        assertTrue(result is UpdateChecker.DownloadResult.Failed)
        assertTrue((result as UpdateChecker.DownloadResult.Failed).message.contains("为空"))
        assertFalse(target.exists())
    }

    @Test
    fun nonZipResponse_failsAndDeletesPartialFile() = runBlocking {
        val payload = "this is not an apk".toByteArray()
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(payload)))
        val (downloader, target) = newDownloader()

        val result = UpdateChecker.downloadDetailed(downloader, release(payload.size.toLong())) { }

        assertTrue(result is UpdateChecker.DownloadResult.Failed)
        assertTrue((result as UpdateChecker.DownloadResult.Failed).message.contains("APK/ZIP"))
        assertFalse(target.exists())
    }

    @Test
    fun httpFailure_deletesOldSameVersionTarget() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        val (downloader, target) = newDownloader()
        target.writeBytes(apkBytes(16))

        val result = UpdateChecker.downloadDetailed(downloader, release(16L)) { }

        assertTrue(result is UpdateChecker.DownloadResult.Failed)
        assertTrue((result as UpdateChecker.DownloadResult.Failed).message.contains("HTTP 404"))
        assertFalse(target.exists())
    }

    @Test
    fun malformedUrl_failureDoesNotThrowAndDeletesOldTarget() = runBlocking {
        val (downloader, target) = newDownloader()
        target.writeBytes(apkBytes(16))

        val result = UpdateChecker.downloadDetailed(downloader, "not a valid url") { }

        assertTrue(result is UpdateChecker.DownloadResult.Failed)
        assertTrue((result as UpdateChecker.DownloadResult.Failed).message.isNotBlank())
        assertFalse(target.exists())
    }

    @Test
    fun explicitCancel_returnsCancelledAndDeletesPartialFile() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody(Buffer().write(apkBytes(64 * 1024)))
                .throttleBody(8192, 1, TimeUnit.SECONDS),
        )
        val (downloader, target) = newDownloader()

        val result = UpdateChecker.downloadDetailed(downloader, release((64 * 1024).toLong())) {
            downloader.cancel()
        }

        assertSame(UpdateChecker.DownloadResult.Cancelled, result)
        assertFalse(target.exists())
    }

    private fun apkUrl(): String = server.url("update.apk").toString()

    private fun release(size: Long): UpdateChecker.ReleaseInfo = UpdateChecker.ReleaseInfo(
        version = "2.0.0",
        tagName = "v2.0.0",
        notes = "test",
        apkUrl = apkUrl(),
        apkSize = size,
    )

    private fun newDownloader(name: String = "update.apk"): Pair<UpdateChecker.ApkDownloader, File> {
        val target = temp.newFile(name)
        val constructor = UpdateChecker.ApkDownloader::class.java.getDeclaredConstructor(File::class.java)
        constructor.isAccessible = true
        return constructor.newInstance(target) to target
    }

    private fun apkBytes(size: Int): ByteArray {
        require(size >= 4)
        return ByteArray(size) { index ->
            when (index) {
                0 -> 0x50
                1 -> 0x4b
                2 -> 0x03
                3 -> 0x04
                else -> index and 0xff
            }.toByte()
        }
    }
}
