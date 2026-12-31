package com.bumustudios.dualcam

import android.Manifest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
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
import com.bumustudios.dualcam.data.CaptureSettings
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.ui.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every way back to the camera screen must leave a camera that takes a picture. 2.0.2 failed after Reaction: its activity
 * bound the camera again after the camera screen had it back, and every photo failed until the app was restarted.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CameraReturnTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val perms: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before fun setUp() {
        Prefs.get(ctx).updateCapture { CaptureSettings() }
        Prefs.get(ctx).setSimulateDual(false)
        TestHooks.prepare(ctx)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitShutter()
    }

    @After fun tearDown() { scenario?.close() }

    private fun waitShutter() = compose.waitUntil(25_000) { compose.onAllNodes(hasContentDescription("Take photo")).fetchSemanticsNodes().isNotEmpty() }

    /** Back inside the activity (the system key, sent by the test tool, closed the whole activity on the Android 17 emulator). */
    private fun back() { scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }; Thread.sleep(600) }

    /** Takes a dual photo and returns once the file exists (both pipelines: the two-shot photo needs up to its countdown). */
    private fun photoIsSaved() {
        waitShutter()
        Thread.sleep(1500)
        val before = MediaSaver.list(ctx).size
        compose.onNodeWithContentDescription("Take photo").performClick()
        val end = System.currentTimeMillis() + 25_000
        while (System.currentTimeMillis() < end && MediaSaver.list(ctx).size == before) Thread.sleep(250)
        assertEquals("a photo is saved after coming back", before + 1, MediaSaver.list(ctx).size)
        TestHooks.dismissResult(compose, device)
    }

    @Test fun afterReaction() {
        compose.onNodeWithContentDescription(TestHooks.REACTION).performClick()
        Thread.sleep(2500)
        device.pressBack()
        photoIsSaved()
    }

    @Test fun afterSettings() {
        Thread.sleep(1500)
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitUntil(8_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Language")).fetchSemanticsNodes().isNotEmpty() }
        back()
        photoIsSaved()
    }

    @Test fun afterGallery() {
        Thread.sleep(1500)
        compose.onNodeWithContentDescription("Gallery").performClick()
        compose.waitUntil(8_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Gallery")).fetchSemanticsNodes().isNotEmpty() }
        back()
        photoIsSaved()
    }

    @Test fun afterHomeAndBack() {
        device.pressHome()
        Thread.sleep(1500)
        ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        photoIsSaved()
    }

    @Test fun afterScreenOffAndOn() {
        device.sleep()
        Thread.sleep(1500)
        device.wakeUp()
        device.executeShellCommand("wm dismiss-keyguard")
        photoIsSaved()
    }

    @Test fun afterReactionTwice() {
        repeat(2) {
            compose.onNodeWithContentDescription(TestHooks.REACTION).performClick()
            Thread.sleep(2000)
            device.pressBack()
            Thread.sleep(800)
        }
        photoIsSaved()
    }
}
