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
    }

    private fun launch(simulate: Boolean) {
        Prefs.get(ctx).setSimulateDual(simulate)
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @Test fun unsupportedPhoneGetsTheHonestFallbackAndASequentialPhoto() {
        assumeTrue("needs a phone without concurrent cameras", ConcurrentSupport.probe(ctx) is DualSupport.Unsupported)
        val before = MediaSaver.list(ctx).size
        launch(simulate = false)
        compose.waitUntil(20_000) { compose.onAllNodes(hasText("Two cameras at once: not on this phone")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Live dual video is not supported", substring = true).assertExists()
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription("Take photo")).fetchSemanticsNodes().isNotEmpty() }
        // video is offered as one camera at a time (quick-switch), photo as the two-shot dual photo
        compose.onAllNodes(hasText("Video")).fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        compose.onNodeWithContentDescription("Take photo").performClick()
        compose.waitUntil(30_000) { compose.onAllNodes(hasText("Photo saved to Gallery")).fetchSemanticsNodes().isNotEmpty() }
        val after = MediaSaver.list(ctx)
        assertEquals(before + 1, after.size)
        assertTrue(after.first().name.startsWith("IMG_Duovue_"))

        // the gallery lists it
        compose.onNodeWithContentDescription("Gallery").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription(after.first().name)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun simulatedDualRecordsAnMp4WithVideoAndAudio() {
        assumeTrue("debug build only", BuildConfig.DEBUG)
        val before = MediaSaver.list(ctx).count { it.isVideo }
        launch(simulate = true)
        compose.waitUntil(20_000) { compose.onAllNodes(hasText("Video")).fetchSemanticsNodes().isNotEmpty() }
        // wait until frames flow: the shutter is enabled when the first frame arrived
        Thread.sleep(3000)
        compose.onNodeWithText("Video").performClick()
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
