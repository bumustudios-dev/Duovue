package com.bumustudios.dualcam.camera

/** What the support probe found in this process, for screens other than the camera (the Pro screen). Null = not probed yet. */
object DeviceCaps {
    @Volatile var liveDual: Boolean? = null
    /** Why live dual is not available (UnsupportedReason name), for the phone report. */
    @Volatile var reason: String? = null
    /** The last capture error text, kept only in memory, for the phone report the user can choose to send. */
    @Volatile var lastError: String? = null
    /** Both cameras advertise 60 fps (set by the camera screen once bound). */
    @Volatile var fps60: Boolean = false
}
