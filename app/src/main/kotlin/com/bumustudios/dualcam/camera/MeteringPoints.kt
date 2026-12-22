package com.bumustudios.dualcam.camera

import androidx.camera.core.MeteringPoint
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory

/**
 * The focus point on [preview]'s surface, or null while that preview is not bound to a camera. CameraX throws
 * IllegalStateException then: 2.0.0 crashed when the screen was tapped while the cameras were starting or switching.
 */
internal fun meteringPoint(preview: Preview, x: Float, y: Float): MeteringPoint? =
    try {
        SurfaceOrientedMeteringPointFactory(1f, 1f, preview).createPoint(x, y)
    } catch (_: IllegalStateException) {
        null
    }
