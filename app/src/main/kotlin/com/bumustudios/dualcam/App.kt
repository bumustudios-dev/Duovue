package com.bumustudios.dualcam

import android.app.Application

/**
 * Duovue 2.0 has no ads, no analytics and no crash reporting, and no network permission (owner, 2026-12-14).
 * The only service it talks to is the Play Store app on the phone, over IPC: Play Billing for the one-time
 * Duovue Pro unlock, In-App Review and In-App Updates.
 */
class App : Application()
