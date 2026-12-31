package com.bumustudios.dualcam

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.bumustudios.dualcam.billing.Pro
import com.bumustudios.dualcam.camera.FileMode
import com.bumustudios.dualcam.camera.GlCompositor
import com.bumustudios.dualcam.camera.LayoutMode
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
import kotlin.math.abs

/** 2.0 on the emulator: two-file recording, the teleprompter never in the file, the Pro screen without a network, the support screen. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class Duovue20Test {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val perms: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val prefs get() = Prefs.get(ctx)
    private var scenario: ActivityScenario<MainActivity>? = null

    /** The result screen opens by itself only after the very first save; these flows start after it. */
    @org.junit.Before fun afterTheFirstSave() { prefs.firstResultShown = true; prefs.micAsked = true }

    @After fun tearDown() {
        scenario?.close()
        GlCompositor.debugTestPattern = null
        prefs.setSimulateDual(false)
        prefs.updateCapture { it.copy(fileMode = FileMode.COMPOSITE, prompter = it.prompter.copy(enabled = false)) }
        if (BuildConfig.DEBUG && BuildConfig.PLAY_BILLING) Pro.get(ctx).debugSetOwned(false)
    }

    private fun launchSimulated() {
        prefs.setSimulateDual(true)
        prefs.layoutMode = LayoutMode.SPLIT_VERTICAL.name
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(20_000) { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Video mode")).fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(3000)
    }

    private fun record(ms: Long) {
        compose.onNodeWithContentDescription("Video mode").performClick()
        compose.onNodeWithContentDescription("Start recording").performClick()
        Thread.sleep(ms)
        compose.onNodeWithContentDescription("Stop recording").performClick()
        compose.waitUntil(30_000) { compose.onAllNodes(hasText("Video saved to Gallery")).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun videoSamples(uri: android.net.Uri): Pair<Int, List<String>> {
        val ex = MediaExtractor()
        ctx.contentResolver.openFileDescriptor(uri, "r")!!.use { ex.setDataSource(it.fileDescriptor) }
        val mimes = (0 until ex.trackCount).map { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!! }
        val v = mimes.indexOfFirst { it.startsWith("video/") }
        ex.selectTrack(v)
        var n = 0
        while (ex.sampleTrackIndex >= 0) { n++; ex.advance() }
        ex.release()
        return n to mimes
    }

    @Test fun twoFileRecordingWritesThreeFilesThatLineUp() {
        assumeTrue("debug build only", BuildConfig.DEBUG)
        Pro.get(ctx).debugSetOwned(true)
        prefs.updateCapture { it.copy(fileMode = FileMode.COMPOSITE_AND_CAMERAS) }
        val before = MediaSaver.list(ctx).filter { it.isVideo }.map { it.uri }.toSet()
        launchSimulated()
        record(4000)
        val fresh = MediaSaver.list(ctx).filter { it.isVideo && it.uri !in before }
        assertEquals("three files: ${fresh.map { it.name }}", 3, fresh.size)
        assertTrue(fresh.any { it.name.endsWith("_back.mp4") }); assertTrue(fresh.any { it.name.endsWith("_front.mp4") })
        val counts = fresh.map { videoSamples(it.uri) }
        for ((_, mimes) in counts) assertTrue("audio in $mimes", mimes.any { it.startsWith("audio/") })
        val frames = counts.map { it.first }
        assertTrue("frame counts $frames", frames.max() - frames.min() <= 1 && frames.min() >= 30)
    }

    @Test fun teleprompterIsNeverInTheFile() {
        assumeTrue("debug build only", BuildConfig.DEBUG)
        Pro.get(ctx).debugSetOwned(true)
        GlCompositor.debugTestPattern = 0xFFE53935.toInt()   // every camera slot is solid red
        prefs.updateCapture { it.copy(prompter = it.prompter.copy(enabled = true, text = "W".repeat(400), textSizeSp = 48, startWithRecording = true)) }
        val before = MediaSaver.list(ctx).filter { it.isVideo }.map { it.uri }.toSet()
        launchSimulated()
        compose.onNodeWithContentDescription("Video mode").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("teleprompter")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Start recording").performClick()
        Thread.sleep(2500)
        compose.onNodeWithContentDescription("Stop recording").performClick()
        compose.waitUntil(30_000) { compose.onAllNodes(hasText("Video saved to Gallery")).fetchSemanticsNodes().isNotEmpty() }
        val item = MediaSaver.list(ctx).first { it.isVideo && it.uri !in before }
        val mmr = MediaMetadataRetriever()
        ctx.contentResolver.openFileDescriptor(item.uri, "r")!!.use { mmr.setDataSource(it.fileDescriptor) }
        val frame: Bitmap = mmr.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST)!!
        mmr.release()
        // The teleprompter panel (dark, white text) sits over the top of the preview; in the file every pixel is the red pattern.
        var off = 0
        for (y in 0 until frame.height step 8) for (x in 0 until frame.width step 8) {
            val p = frame.getPixel(x, y)
            if (abs(Color.red(p) - 0xE5) > 40 || Color.green(p) > 90 || Color.blue(p) > 90) off++
        }
        assertEquals("pixels that are not the test colour", 0, off)
    }

    @Test fun quickSwitchVideoOnAPhoneWithoutLiveDual() {
        assumeTrue("needs a phone without concurrent cameras", com.bumustudios.dualcam.camera.ConcurrentSupport.probe(ctx) is com.bumustudios.dualcam.camera.DualSupport.Unsupported)
        prefs.setSimulateDual(false)
        prefs.layoutMode = "SINGLE"   // 3.0: with a two-window layout, video on such a phone is a two-take video; "One camera" keeps the quick switch
        val before = MediaSaver.list(ctx).filter { it.isVideo }.map { it.uri }.toSet()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(20_000) { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Video mode")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Video mode").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Start recording")).fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(2500)
        compose.onNodeWithContentDescription("Start recording").performClick()
        Thread.sleep(3000)
        compose.onNodeWithContentDescription("Swap cameras").performClick()   // the other camera, while recording
        Thread.sleep(3000)
        compose.onNodeWithContentDescription("Stop recording").performClick()
        compose.waitUntil(30_000) { compose.onAllNodes(hasText("Video saved to Gallery")).fetchSemanticsNodes().isNotEmpty() }
        val item = MediaSaver.list(ctx).first { it.isVideo && it.uri !in before }
        val ex = MediaExtractor()
        ctx.contentResolver.openFileDescriptor(item.uri, "r")!!.use { ex.setDataSource(it.fileDescriptor) }
        val v = (0 until ex.trackCount).map { ex.getTrackFormat(it) }.first { it.getString(MediaFormat.KEY_MIME)!!.startsWith("video/") }
        val seconds = v.getLong(MediaFormat.KEY_DURATION) / 1_000_000.0
        ex.release()
        assertTrue("one file across the switch, $seconds s", seconds in 4.5..8.0)
    }

    @Test fun proScreenWorksWithoutANetwork() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(15_000) { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Settings")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Duovue Pro")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Duovue Pro").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("pro_screen")).fetchSemanticsNodes().isNotEmpty() }
        if (BuildConfig.PLAY_BILLING) {
            compose.onNodeWithText("Tools for people who film for others. Pay once and keep it. No subscription.").performScrollTo().assertExists()
            compose.onNodeWithText("Restore purchase").performScrollTo().performClick()
            // Either Play answered (emulator with Play) or it says it is unreachable; the app must stay up either way.
            Thread.sleep(3000)
            compose.onAllNodes(hasTestTag("pro_screen")).fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        } else {
            compose.onNodeWithText("All Pro features are included in this build.").assertExists()
        }
    }

    @Test fun supportScreenAnswersOffline() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(15_000) { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Settings")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("This phone")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("This phone").performClick()
        compose.waitUntil(15_000) {
            compose.onAllNodes(hasText("Live dual works on this phone.")).fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodes(hasText("Duovue takes the scene first, then you.")).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
