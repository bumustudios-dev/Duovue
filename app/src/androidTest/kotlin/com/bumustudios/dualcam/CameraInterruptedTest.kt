package com.bumustudios.dualcam

import android.Manifest
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import com.bumustudios.dualcam.camera.MediaSaver
import com.bumustudios.dualcam.camera.TrialRecord
import com.bumustudios.dualcam.camera.TrialState
import com.bumustudios.dualcam.data.CaptureSettings
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.ui.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * A camera that Android takes away while the app is open (the system's camera switch, driven here with
 * `cmd sensor_privacy`): every pipeline says one sentence, starts the camera again by itself when it is back, and takes a
 * picture afterwards. In 2.0.2 and in the first 3.0 build the preview stood still on its last frame, and the second shot
 * hung forever with a "Live" label on an empty window.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CameraInterruptedTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val perms: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val prefs get() = Prefs.get(ctx)
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private var scenario: ActivityScenario<MainActivity>? = null
    private val waiting = "The camera is not available right now. Duovue starts it again by itself."

    private fun cameraOff(off: Boolean) { device.executeShellCommand("cmd sensor_privacy ${if (off) "enable" else "disable"} 0 camera") }

    @Before fun setUp() {
        assumeTrue("the system's camera switch needs Android 12", Build.VERSION.SDK_INT >= 31)
        cameraOff(false)
        prefs.updateCapture { CaptureSettings() }
        prefs.setSimulateDual(false); prefs.setMirrorSaved(false)
        prefs.layoutMode = "PIP"
        TestHooks.prepare(ctx)
        prefs.trialOfferDone = true
    }

    /** As when the camera is taken away and does not come back: no camera delivers a frame (debug hook of the compositor). */
    private fun noFrames(on: Boolean) { com.bumustudios.dualcam.camera.GlCompositor.debugNoFrames = on }

    @After fun tearDown() { noFrames(false); cameraOff(false); scenario?.close(); prefs.trial = TrialRecord(); prefs.setMirrorSaved(false) }

    private fun launch() { scenario = ActivityScenario.launch(MainActivity::class.java) }
    private fun shown(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    private fun waitText(text: String, ms: Long = 15_000) = compose.waitUntil(ms) { shown(text) }
    private fun waitGone(text: String, ms: Long = 25_000) = compose.waitUntil(ms) { !shown(text) }
    private fun waitShutter() = compose.waitUntil(25_000) { compose.onAllNodes(hasContentDescription("Take photo")).fetchSemanticsNodes().isNotEmpty() }

    private fun savedAfter(action: () -> Unit) {
        val before = MediaSaver.list(ctx).size
        action()
        val end = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < end && MediaSaver.list(ctx).size == before) Thread.sleep(250)
        assertEquals("a picture or video is saved", before + 1, MediaSaver.list(ctx).size)
    }

    @Test fun twoShotsSaysOneSentenceAndComesBackByItself() {
        launch(); waitText("Two shots"); waitShutter(); Thread.sleep(2000)
        cameraOff(true)
        waitText(waiting)
        cameraOff(false)
        waitGone(waiting)
        Thread.sleep(1500)
        savedAfter { compose.onNodeWithContentDescription("Take photo").performClick() }
    }

    @Test fun theSecondShotKeepsTheSceneAndOffersTheFrontShotAgain() {
        launch(); waitText("Two shots"); waitShutter(); Thread.sleep(2000)
        val before = MediaSaver.list(ctx).size
        compose.onNodeWithContentDescription("Take photo").performClick()
        compose.waitUntil(15_000) { shown("Two shots · scene done") }
        noFrames(true)   // the front camera never delivers
        waitText("The front camera did not start. Your scene is kept.", 25_000)
        // no "Live" on a window without a camera, the way out is there, and nothing was saved
        assertTrue(compose.onAllNodes(hasText("Live"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithContentDescription("Start again").assertExists()
        assertEquals(before, MediaSaver.list(ctx).size)
        Thread.sleep(3000)
        assertTrue("it waits for the person, it does not hang or leave", shown("The front camera did not start. Your scene is kept."))
        noFrames(false)
        savedAfter { compose.onNodeWithContentDescription("Try the front camera again").performClick() }
    }

    @Test fun theSecondShotCanAlwaysBeStartedAgain() {
        launch(); waitText("Two shots"); waitShutter(); Thread.sleep(2000)
        compose.onNodeWithContentDescription("Take photo").performClick()
        compose.waitUntil(15_000) { shown("Two shots · scene done") }
        // while the front camera is starting or counting down, the way out is already there
        compose.onNodeWithContentDescription("Start again").assertExists()
        noFrames(true)
        waitText("The front camera did not start. Your scene is kept.", 25_000)
        compose.onNodeWithContentDescription("Start again").performClick()
        // back at the first shot with a camera that still delivers nothing: the sentence, and then it comes back
        waitText(waiting, 20_000)
        noFrames(false)
        waitGone(waiting)
        waitText("Two shots")
        Thread.sleep(1500)
        savedAfter { compose.onNodeWithContentDescription("Take photo").performClick() }
    }

    @Test fun oneCameraVideoComesBackAndRecords() {
        launch(); waitText("Two shots"); waitShutter(); Thread.sleep(1500)
        compose.onNodeWithContentDescription(TestHooks.VIDEO_MODE).performClick()
        compose.waitUntil(15_000) { compose.onAllNodes(hasContentDescription("Start recording")).fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(2000)
        cameraOff(true)
        waitText(waiting)
        cameraOff(false)
        waitGone(waiting)
        Thread.sleep(2000)
        savedAfter {
            compose.onNodeWithContentDescription("Start recording").performClick()
            Thread.sleep(3000)
            compose.onNodeWithContentDescription("Stop recording").performClick()
        }
    }

    @Test fun liveDualWaitsAndComesBackAsLiveDual() {
        // the emulator runs both cameras through the direct path once the trial has passed
        assumeTrue(Build.VERSION.SDK_INT >= 30)
        prefs.trial = TrialRecord(TrialState.OK, Build.FINGERPRINT)
        launch()
        val live = { compose.onAllNodes(hasContentDescription("Live dual", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        try { compose.waitUntil(20_000) { live() } } catch (t: Throwable) { assumeTrue("this device does not run both cameras", false) }
        Thread.sleep(2500)
        cameraOff(true)
        waitText(waiting)
        // (Android may put its own "camera is blocked" dialog over the app while it keeps trying; the app must simply wait)
        Thread.sleep(8000)
        cameraOff(false)
        ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        compose.waitUntil(40_000) { runCatching { live() && !shown(waiting) }.getOrDefault(false) }
        assertTrue("it came back as live dual, not as two shots", !shown("Two shots"))
        assertEquals("the phone's support is untouched", TrialState.OK, prefs.trial.state)
        Thread.sleep(2000)
        savedAfter { compose.onNodeWithContentDescription("Take photo").performClick() }
    }

    @Test fun reactionSaysTheSentenceAndTheCameraScreenWorksAfterwards() {
        launch(); waitText("Two shots"); waitShutter(); Thread.sleep(1500)
        compose.onNodeWithContentDescription(TestHooks.REACTION).performClick()
        Thread.sleep(3500)
        noFrames(true)
        waitText(waiting, 20_000)
        noFrames(false)
        waitGone(waiting, 30_000)
        device.pressBack()
        waitText("Two shots"); waitShutter(); Thread.sleep(2000)
        savedAfter { compose.onNodeWithContentDescription("Take photo").performClick() }
    }

    /** "Mirror the front camera in saved files": off saves the true picture, on saves it flipped; two shots follows it. */
    @Test fun theMirrorSettingFlipsTheFrontWindowOfATwoShotPhoto() {
        fun shoot(mirror: Boolean): Bitmap {
            prefs.setMirrorSaved(mirror)
            launch(); waitText("Two shots"); waitShutter(); Thread.sleep(2000)
            savedAfter { compose.onNodeWithContentDescription("Take photo").performClick() }
            val item = MediaSaver.list(ctx).first { !it.isVideo }
            val bmp = ctx.contentResolver.openInputStream(item.uri)!!.use { BitmapFactory.decodeStream(it) }
            scenario!!.close(); scenario = null
            // the front window of the default layout: top right, 32 % of the width
            val w = bmp.width; val x0 = (w * 0.66f).toInt(); val y0 = (bmp.height * 0.085f).toInt()
            return Bitmap.createScaledBitmap(Bitmap.createBitmap(bmp, x0, y0, (w * 0.28f).toInt(), (w * 0.36f).toInt()), 32, 40, true)
        }
        fun diff(a: Bitmap, b: Bitmap, flip: Boolean): Long {
            var d = 0L
            for (y in 0 until 40) for (x in 0 until 32) {
                val p = a.getPixel(x, y); val q = b.getPixel(if (flip) 31 - x else x, y)
                d += abs((p shr 16 and 255) - (q shr 16 and 255)) + abs((p shr 8 and 255) - (q shr 8 and 255)) + abs((p and 255) - (q and 255))
            }
            return d
        }
        val plain = shoot(false); val mirrored = shoot(true)
        assertTrue("the mirrored picture is the plain one flipped (flipped ${diff(plain, mirrored, true)}, as it is ${diff(plain, mirrored, false)})", diff(plain, mirrored, true) < diff(plain, mirrored, false))
    }
}
