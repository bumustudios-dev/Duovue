package com.bumustudios.dualcam

import android.Manifest
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.bumustudios.dualcam.camera.ConcurrentSupport
import com.bumustudios.dualcam.camera.DualSupport
import com.bumustudios.dualcam.camera.MediaSaver
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.ui.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device flows. The emulator has no concurrent cameras, so:
 *  - [unsupportedPhoneGetsTheHonestFallbackAndASequentialPhoto] runs the real unsupported path end to end;
 *  - [simulatedDualRecordsAnMp4WithVideoAndAudio] runs the real GL compositor, MediaCodec and muxer path with one camera shown twice (debug switch).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CaptureFlowTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val perms: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    private var scenario: ActivityScenario<MainActivity>? = null

    @After fun tearDown() { scenario?.close(); Prefs.get(ctx).setSimulateDual(false) }

    /** Other suites change capture options; these flows need the defaults (one combined file, nothing Pro). */
    @org.junit.Before fun freeDefaults() {
        Prefs.get(ctx).updateCapture { com.bumustudios.dualcam.data.CaptureSettings() }
        TestHooks.prepare(ctx)
        Prefs.get(ctx).layoutMode = "PIP"
    }

    private fun launch(simulate: Boolean) {
        Prefs.get(ctx).setSimulateDual(simulate)
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    /**
     * A phone without live dual, first open: no banner about what the phone cannot do, one tap takes the scene and then the
     * front picture, the file is in Pictures/Duovue, and the result opens by itself this once with Share and the sentence
     * about the files staying on the phone. The second picture does not open it again.
     */
    @Test fun aPhoneWithoutLiveDualTakesATwoShotPhotoAndShowsTheResultOnce() {
        assumeTrue("needs a phone without live dual", ConcurrentSupport.probe(ctx) is DualSupport.Unsupported)
        Prefs.get(ctx).firstResultShown = false
        Prefs.get(ctx).trial = com.bumustudios.dualcam.camera.TrialRecord()
        val before = MediaSaver.list(ctx).size
        val namesBefore = MediaSaver.list(ctx).map { it.name }.toSet()
        launch(simulate = false)
        compose.waitUntil(20_000) { compose.onAllNodes(hasText("Two shots")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(compose.onAllNodes(hasText("not on this phone", substring = true)).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("One tap: first the scene, then you.").assertExists()
        compose.onNodeWithText("You, next", useUnmergedTree = true).assertExists()
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription("Take photo")).fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(1500)
        compose.onNodeWithContentDescription("Take photo").performClick()
        // the second shot: the scene stays, the front camera is announced
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Now you. Look at the lens.")).fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(30_000) { compose.onAllNodes(hasText("Saved")).fetchSemanticsNodes().isNotEmpty() }
        val after = MediaSaver.list(ctx)
        assertEquals(before + 1, after.size)
        assertTrue(after.first().name.startsWith("IMG_Duovue_"))
        compose.onNodeWithText("Share").assertExists()
        compose.onNodeWithText("Change the look").assertExists()
        compose.onNodeWithText("It stays there even if you remove the app.", substring = true).assertExists()
        // another layout from the same two shots: the same file, written again
        compose.onNodeWithContentDescription("Stacked").performClick()
        Thread.sleep(2500)
        assertEquals(before + 1, MediaSaver.list(ctx).size)
        compose.onNodeWithText("Next").performClick()

        // the second picture: fast, no result screen, the thumbnail changes
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription("Take photo")).fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(1500)
        compose.onNodeWithContentDescription("Take photo").performClick()
        // (wait for the file, not for the "saved" words: delays inside the composition follow the test clock, not real time)
        val end = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < end && MediaSaver.list(ctx).size < before + 2) Thread.sleep(250)
        val namesNow = MediaSaver.list(ctx).map { it.name }.toSet()
        assertEquals("gone: ${namesBefore - namesNow}, new: ${namesNow - namesBefore}", before + 2, MediaSaver.list(ctx).size)
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription("Last picture")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(compose.onAllNodes(hasText("Share")).fetchSemanticsNodes().isEmpty())
        // a tap on the thumbnail opens the result, and from there the gallery lists the file
        compose.onNodeWithContentDescription("Last picture").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Share")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(compose.onAllNodes(hasText("It stays there even if you remove the app.", substring = true)).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithContentDescription("Open the gallery").performClick()
        // the gallery says what a picture is and when it was made, not its file name
        val newest = MediaSaver.list(ctx).first()
        val said = "Photo, " + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(newest.dateMillis))
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription(said)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun simulatedDualRecordsAnMp4WithVideoAndAudio() {
        assumeTrue("debug build only", BuildConfig.DEBUG)
        val before = MediaSaver.list(ctx).count { it.isVideo }
        launch(simulate = true)
        compose.waitUntil(20_000) { compose.onAllNodes(hasContentDescription("Video mode")).fetchSemanticsNodes().isNotEmpty() }
        // wait until frames flow: the shutter is enabled when the first frame arrived
        Thread.sleep(3000)
        compose.onNodeWithContentDescription("Video mode").performClick()
        compose.onNodeWithContentDescription("Start recording").performClick()
        Thread.sleep(5000)
        compose.onNodeWithContentDescription("Stop recording").performClick()
        compose.waitUntil(30_000) { compose.onAllNodes(hasText("Video saved to Gallery")).fetchSemanticsNodes().isNotEmpty() }

        val videos = MediaSaver.list(ctx).filter { it.isVideo }
        assertEquals(before + 1, videos.size)
        val item = videos.first()
        assertTrue(item.name.startsWith("VID_Duovue_"))
        val ex = MediaExtractor()
        ctx.contentResolver.openFileDescriptor(item.uri, "r")!!.use { ex.setDataSource(it.fileDescriptor) }
        val mimes = (0 until ex.trackCount).map { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!! }
        assertTrue("video track in $mimes", mimes.any { it.startsWith("video/") })
        assertTrue("audio track in $mimes", mimes.any { it.startsWith("audio/") })
        val video = (0 until ex.trackCount).map { ex.getTrackFormat(it) }.first { it.getString(MediaFormat.KEY_MIME)!!.startsWith("video/") }
        val seconds = video.getLong(MediaFormat.KEY_DURATION) / 1_000_000.0
        assertTrue("duration $seconds", seconds in 4.0..7.5)
        val w = video.getInteger(MediaFormat.KEY_WIDTH); val h = video.getInteger(MediaFormat.KEY_HEIGHT)
        assertEquals("portrait 9:16, got ${w}x$h", w * 16, h * 9)
        ex.release()
    }
}
