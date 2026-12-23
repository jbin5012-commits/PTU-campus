package com.ptu.campus

import com.ptu.campus.net.JwParser
import com.ptu.campus.net.Kd100Client
import com.ptu.campus.ui.GradeCachePolicy
import com.ptu.campus.ui.IdCardCropGeometry
import com.ptu.campus.ui.ExifOrientationAction
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportedFeedbackRegressionTest {
    @Test
    fun gradeOptionsCarryExplicitXnmXqmAndLabels() {
        val options = JwParser.termOptions(1797700000000L)
        assertEquals(4, options.size)
        assertTrue(options.all { it.first.isNotBlank() && it.second in setOf("3", "12") })
        assertEquals("2026", options.first().first)
        assertEquals("3", options.first().second)
    }

    @Test
    fun expressSyncUsesOnlySavedItemsAndEmptyResponseDoesNotDeleteLocal() {
        val response = JSONObject("""{"status":"200","result":true,"items":[{"kuaidiNum":"SAVED1","kuaidiCom":"sf"}]}""")
        val rows = Kd100Client.parseItems(response)
        assertEquals(listOf("SAVED1"), rows.map { it.number })
        val existing = listOf(com.ptu.campus.data.Parcel("local", "platform", "carrier", "LOCAL1", "PICKUP", ""))
        val (merged, added) = Kd100Client.mergeAccount(existing, rows)
        assertEquals(1, added)
        assertEquals(setOf("LOCAL1", "SAVED1"), merged.map { it.tracking }.toSet())
        assertEquals(existing, Kd100Client.mergeAccount(existing, emptyList()).first)
    }

    @Test
    fun sourceConnectsAboutAuthorAndGradeSelectionRequest() {
        val root = java.io.File("..").canonicalFile
        val main = java.io.File(root, "app/src/main/java/com/ptu/campus/MainActivity.kt").readText()
        val grades = java.io.File(root, "app/src/main/java/com/ptu/campus/ui/screens/GradesScreen.kt").readText()
        val autoSync = java.io.File(root, "app/src/main/java/com/ptu/campus/sync/AutoSync.kt").readText()
        assertTrue(main.contains("onOpenAuthor = { onOpen(Route.Author) }"))
        assertTrue(grades.contains("vm.jwLoadGrades(term.first, term.second)"))
        assertTrue(autoSync.contains("gradesXnm = attempt.xnm"))
        assertTrue(autoSync.contains("gradesXqm = attempt.xqm"))
    }

    @Test
    fun gradeCacheRequiresExactExplicitTermAndEmptySuccessReplacesButFailureDoesNot() {
        assertTrue(GradeCachePolicy.matches("2026", "3", "2026", "3"))
        assertTrue(!GradeCachePolicy.matches("", "", "2026", "3"))
        assertTrue(!GradeCachePolicy.matches("2025", "12", "2026", "3"))
        assertTrue(GradeCachePolicy.shouldReplaceOnEmptyResponse(false))
        assertTrue(!GradeCachePolicy.shouldReplaceOnEmptyResponse(true))
        val options = JwParser.termOptions(1797700000000L)
        assertEquals("2026", options.first().first)
        assertEquals("3", options.first().second)
    }

    @Test
    fun cropGeometryClampsOffsetsAndRejectsInvalidScale() {
        val bounded = IdCardCropGeometry.clampTranslation(1000f, 1000f, 800f, 400f, 1f, 900f, -900f)
        assertEquals(0f, bounded.x, 0f)
        assertEquals(-200f, bounded.y, 0f)
        val enlarged = IdCardCropGeometry.clampTranslation(1000f, 1000f, 800f, 400f, 2f, 9999f, 0f)
        assertEquals(400f, enlarged.x, 0f)
        assertEquals(1f, IdCardCropGeometry.MIN_SCALE, 0f)
        assertEquals(2.5f, IdCardCropGeometry.MAX_SCALE, 0f)
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            IdCardCropGeometry.clampTranslation(100f, 100f, 50f, 50f, 3f, 0f, 0f)
        }
    }

    @Test
    fun cropGeometryMapsExifRotationAndMirroring() {
        assertEquals(ExifOrientationAction.IDENTITY, IdCardCropGeometry.orientationAction(1))
        assertEquals(ExifOrientationAction.FLIP_H, IdCardCropGeometry.orientationAction(2))
        assertEquals(ExifOrientationAction.ROTATE_90, IdCardCropGeometry.orientationAction(6))
        assertEquals(ExifOrientationAction.ROTATE_270, IdCardCropGeometry.orientationAction(8))
        assertEquals(ExifOrientationAction.IDENTITY, IdCardCropGeometry.orientationAction(99))
    }

    @Test
    fun cropSourceHasExifOrientationAndInvalidDecodeFailureHandling() {
        val root = java.io.File("..").canonicalFile
        val source = java.io.File(root, "app/src/main/java/com/ptu/campus/ui/Customization.kt").readText()
        assertTrue(source.contains("getAttributeInt(ExifInterface.TAG_ORIENTATION"))
        assertTrue(source.contains("ExifOrientationAction.ROTATE_90"))
        assertTrue(source.contains("require(longestSide > 0)"))
        assertTrue(source.contains("finally {\n        source.recycle()"))
        val identity = java.io.File(root, "app/src/main/java/com/ptu/campus/ui/screens/IdentityScreen.kt").readText()
        assertTrue(!identity.contains("stagedCropScale"))
        assertTrue(identity.contains("onFailure { cropError = true }"))
    }
}
