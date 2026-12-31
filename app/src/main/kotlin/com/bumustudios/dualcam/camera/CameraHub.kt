package com.bumustudios.dualcam.camera

import androidx.annotation.MainThread

/**
 * One owner of the phone's cameras at a time. The camera screen, Reaction and anything else that binds CameraX takes the
 * hub first; the previous holder is told at once and lets go of its own use cases. `ProcessCameraProvider.unbindAll()` is
 * global, so only the holder may call it: in 2.0.2 a screen that had already lost the camera called it and took the camera
 * away from the screen in front (and the other way round), and photos failed until the app was restarted.
 */
object CameraHub {
    interface Client {
        /** Another screen takes the cameras now: stop recording and unbind. Called on the main thread, before the other binds. */
        fun onCameraTaken()
    }

    private var holder: Client? = null

    @MainThread fun take(client: Client) {
        val old = holder
        if (old === client) return
        holder = client
        old?.onCameraTaken()
    }

    @MainThread fun drop(client: Client) { if (holder === client) holder = null }

    fun holds(client: Client): Boolean = holder === client
}
