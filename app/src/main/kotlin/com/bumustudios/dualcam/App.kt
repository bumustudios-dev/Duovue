package com.bumustudios.dualcam

import android.app.Application
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi

/**
 * Duovue 2.0 has no ads, no analytics and no crash reporting, and no network permission (owner, 2026-12-14).
 * The only service it talks to is the Play Store app on the phone, over IPC: Play Billing for the one-time
 * Duovue Pro unlock, In-App Review and In-App Updates.
 */
class App : Application() {

    override fun onCreate() {
        super.onCreate()
        // Compose's smart selection hands Android's text classifier a selection that can already lie
        // past the end of the text (a long press while the field changes) and the app closes with an
        // IllegalArgumentException. Not fixed in Compose up to 1.13.1. Ordinary selection is unaffected.
        @OptIn(ExperimentalFoundationApi::class)
        ComposeFoundationFlags.isSmartSelectionEnabled = false
    }
}
