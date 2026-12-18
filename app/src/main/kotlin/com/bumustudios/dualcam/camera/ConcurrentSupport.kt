package com.bumustudios.dualcam.camera

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Build

/** Why live front+back is not available on this phone. */
enum class UnsupportedReason { OLD_ANDROID, NO_PAIR, SESSION_REJECTED, WATCHDOG, OPEN_FAILED, NO_CAMERAS }

sealed interface DualSupport {
    data object Checking : DualSupport
    /** [fullHd]: the framework accepted a 1920x1080 stream on each camera at once (API 31+ check); else 1280x720 is used. */
    data class Supported(val featureFlag: Boolean, val fullHd: Boolean = false) : DualSupport
    data class Unsupported(val reason: UnsupportedReason, val hasBack: Boolean = true, val hasFront: Boolean = true) : DualSupport
}

/** The support probe: feature flag, advertised concurrent pairs, and (API 31+) a real session-configuration check. */
object ConcurrentSupport {

    fun probe(context: Context): DualSupport {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val ids = runCatching { cm.cameraIdList.toList() }.getOrDefault(emptyList())
        fun facing(id: String) = runCatching { cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) }.getOrNull()
        val back = ids.firstOrNull { facing(it) == CameraCharacteristics.LENS_FACING_BACK }
        val front = ids.firstOrNull { facing(it) == CameraCharacteristics.LENS_FACING_FRONT }
        if (back == null || front == null) return DualSupport.Unsupported(UnsupportedReason.NO_CAMERAS, back != null, front != null)
        if (Build.VERSION.SDK_INT < 30) return DualSupport.Unsupported(UnsupportedReason.OLD_ANDROID)
        val flag = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT)
        val pairs = runCatching { cm.concurrentCameraIds }.getOrDefault(emptySet())
        val pair = pairs.firstOrNull { s -> s.any { facing(it) == CameraCharacteristics.LENS_FACING_BACK } && s.any { facing(it) == CameraCharacteristics.LENS_FACING_FRONT } }
            ?: return DualSupport.Unsupported(UnsupportedReason.NO_PAIR)
        if (Build.VERSION.SDK_INT >= 31) {
            val backId = pair.first { facing(it) == CameraCharacteristics.LENS_FACING_BACK }
            val frontId = pair.first { facing(it) == CameraCharacteristics.LENS_FACING_FRONT }
            if (sessionRejected(cm, backId, frontId, 1280, 720)) return DualSupport.Unsupported(UnsupportedReason.SESSION_REJECTED)
            return DualSupport.Supported(flag, fullHd = sessionAccepted(cm, backId, frontId, 1920, 1080))
        }
        return DualSupport.Supported(flag)
    }

    /** True only when the framework clearly answers "supported" for a [w]x[h] stream on each camera. */
    @androidx.annotation.RequiresApi(31)
    private fun sessionAccepted(cm: CameraManager, backId: String, frontId: String, w: Int, h: Int): Boolean =
        check(cm, backId, frontId, w, h) == true

    /** True only when the framework answers "not supported" for a [w]x[h] stream on each camera; an inconclusive check does not block. */
    @androidx.annotation.RequiresApi(31)
    private fun sessionRejected(cm: CameraManager, backId: String, frontId: String, w: Int, h: Int): Boolean =
        check(cm, backId, frontId, w, h) == false

    /** The framework's answer for one [w]x[h] YUV stream per camera, or null when the check itself failed. */
    @androidx.annotation.RequiresApi(31)
    @android.annotation.SuppressLint("MissingPermission") // the probe only runs once the camera permission is granted; a SecurityException counts as inconclusive
    private fun check(cm: CameraManager, backId: String, frontId: String, w: Int, h: Int): Boolean? {
        val readers = ArrayList<ImageReader>()
        return try {
            val exec = java.util.concurrent.Executor { it.run() }
            val cb = object : android.hardware.camera2.CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: android.hardware.camera2.CameraCaptureSession) {}
                override fun onConfigureFailed(session: android.hardware.camera2.CameraCaptureSession) {}
            }
            val map = HashMap<String, SessionConfiguration>()
            for (id in listOf(backId, frontId)) {
                val r = ImageReader.newInstance(w, h, ImageFormat.YUV_420_888, 2); readers += r
                map[id] = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(r.surface)), exec, cb)
            }
            cm.isConcurrentSessionConfigurationSupported(map)
        } catch (t: Throwable) { null } finally { readers.forEach { runCatching { it.close() } } }
    }
}
