package com.bumustudios.dualcam

import android.content.Context
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.uiautomator.UiDevice
import com.bumustudios.dualcam.data.Prefs

/** What the on-device tests need to know about the screens, in one place. */
object TestHooks {
    const val REACTION = "Reaction mode"
    const val SHUTTER = "Take photo"
    const val VIDEO_MODE = "Video mode"

    /** Flows that are not about the first open: the result screen has already opened once, the microphone was asked. */
    fun prepare(ctx: Context) { Prefs.get(ctx).firstResultShown = true; Prefs.get(ctx).micAsked = true; Prefs.get(ctx).trial = com.bumustudios.dualcam.camera.TrialRecord(); Prefs.get(ctx).trialRequested = false; Prefs.get(ctx).trialOfferDone = true }
    fun dismissResult(compose: ComposeTestRule, device: UiDevice) {}
}
