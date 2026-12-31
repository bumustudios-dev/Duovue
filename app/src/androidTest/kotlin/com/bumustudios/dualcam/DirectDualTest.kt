package com.bumustudios.dualcam

import android.Manifest
import android.os.Build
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
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import com.bumustudios.dualcam.camera.ConcurrentSupport
import com.bumustudios.dualcam.camera.DualSupport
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

/**
 * "Try both cameras" on a phone that does not list the pair (the Android emulator is one: it lists no front and back pair,
 * yet opens both through Camera2). The trial runs for real: both cameras, the frame-rate check, the stored result. Then live
 * dual must come back by itself at the next start, take a picture, and survive a visit to Reaction.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class DirectDualTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val perms: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val prefs get() = Prefs.get(ctx)
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before fun setUp() {
        val probe = ConcurrentSupport.probe(ctx)
        assumeTrue("needs Android 11+ and an unlisted front and back pair", Build.VERSION.SDK_INT >= 30 && probe is DualSupport.Unsupported && probe.canTry)
        prefs.updateCapture { CaptureSettings() }
        prefs.setSimulateDual(false)
        prefs.layoutMode = "PIP"
        TestHooks.prepare(ctx)
        prefs.trial = TrialRecord()
    }

    @After fun tearDown() { scenario?.close(); prefs.trial = TrialRecord(); prefs.trialRequested = false }

    private fun waitLive(ms: Long) = compose.waitUntil(ms) { compose.onAllNodes(hasContentDescription("Live dual", substring = true)).fetchSemanticsNodes().isNotEmpty() }

    private fun photoIsSaved() {
        Thread.sleep(1500)
        val before = MediaSaver.list(ctx).size
        compose.onNodeWithContentDescription("Take photo").performClick()
        val end = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < end && MediaSaver.list(ctx).size == before) Thread.sleep(250)
        assertEquals(before + 1, MediaSaver.list(ctx).size)
    }

    @Test fun theTrialPassesAndLiveDualStaysOn() {
        // without the trial: two shots
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(20_000) { compose.onAllNodes(hasText("Two shots")).fetchSemanticsNodes().isNotEmpty() }
        scenario!!.close()

        // the person pressed "Try both cameras now": the camera screen runs the trial when it opens
        prefs.trialRequested = true
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(8_000) { compose.onAllNodes(hasText("Trying both cameras")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("the mark is on disk while the cameras are tried", TrialState.RUNNING, prefs.trial.state)
        compose.waitUntil(20_000) { compose.onAllNodes(hasText("Both cameras run together on this phone. Live dual is on.")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(TrialState.OK, prefs.trial.state)
        waitLive(5_000)
        photoIsSaved()
        scenario!!.close()

        // the next start: live dual by itself, no trial again
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitLive(20_000)
        assertTrue(compose.onAllNodes(hasText("Trying both cameras")).fetchSemanticsNodes().isEmpty())
        photoIsSaved()

        // Reaction takes the cameras and gives them back
        compose.onNodeWithContentDescription(TestHooks.REACTION).performClick()
        Thread.sleep(2500)
        device.pressBack()
        waitLive(20_000)
        photoIsSaved()
    }

    @Test fun aTrialThatWasCutShortIsNotRepeatedAndTheButtonStays() {
        // as left behind by a process that died in the middle of the trial
        prefs.trial = TrialRecord(TrialState.RUNNING, Build.FINGERPRINT)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(20_000) { compose.onAllNodes(hasText("Two shots")).fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(1500)
        assertEquals(TrialState.CRASHED, prefs.trial.state)
        assertTrue(compose.onAllNodes(hasText("Trying both cameras")).fetchSemanticsNodes().isEmpty())
        photoTwoShots()
    }

    /** The trial is offered once, quietly, after the second saved picture. "Not now" ends it; "Try" runs it. */
    @Test fun theTrialIsOfferedOnceAfterTheSecondPicture() {
        val offer = "Your phone may be able to run both cameras at once."
        prefs.trialOfferDone = false; prefs.successCount = 0
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(20_000) { compose.onAllNodes(hasText("Two shots")).fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(2000)
        photoTwoShots()
        Thread.sleep(2500)
        assertTrue("not after the first picture", compose.onAllNodes(hasText(offer)).fetchSemanticsNodes().isEmpty())
        photoTwoShots()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(offer)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Not now").performClick()
        Thread.sleep(2500)
        photoTwoShots()
        Thread.sleep(2500)
        assertTrue("never again after an answer", compose.onAllNodes(hasText(offer)).fetchSemanticsNodes().isEmpty())
        assertTrue(prefs.trialOfferDone)
        scenario!!.close()

        // the other answer, on a phone that has not answered yet
        prefs.trialOfferDone = false
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(20_000) { compose.onAllNodes(hasText("Two shots")).fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(2000)
        photoTwoShots()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(offer)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Try").performClick()
        compose.waitUntil(25_000) { compose.onAllNodes(hasText("Both cameras run together on this phone. Live dual is on.")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(TrialState.OK, prefs.trial.state)
        assertTrue(prefs.trialOfferDone)
    }

    private fun photoTwoShots() {
        val before = MediaSaver.list(ctx).size
        compose.onNodeWithContentDescription("Take photo").performClick()
        val end = System.currentTimeMillis() + 25_000
        while (System.currentTimeMillis() < end && MediaSaver.list(ctx).size == before) Thread.sleep(250)
        assertEquals(before + 1, MediaSaver.list(ctx).size)
    }
}
