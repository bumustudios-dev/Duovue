package com.bumustudios.dualcam.camera

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Build
import android.util.Size

/**
 * Why live front+back is not running. NO_PAIR, OLD_ANDROID and NO_CAMERAS come from the probe and describe the phone.
 * SESSION_REJECTED, WATCHDOG and OPEN_FAILED describe one failed start and are never stored as a verdict on the phone.
 */
enum class UnsupportedReason { OLD_ANDROID, NO_PAIR, SESSION_REJECTED, WATCHDOG, OPEN_FAILED, NO_CAMERAS }

sealed interface DualSupport {
    data object Checking : DualSupport
    /**
     * [fullHd]: the framework accepted a 1920x1080 stream on each camera at once. [stream]: the largest size of the ladder it
     * accepted (null: it accepted none or could not say; the camera is started anyway and the watchdog decides).
     * [direct]: the phone does not list the pair, but both cameras ran together when the person tried it ([DualTrial]).
     */
    data class Supported(val featureFlag: Boolean, val fullHd: Boolean = false, val stream: Size? = null, val direct: Boolean = false) : DualSupport
    /** [canTry]: Android 11 or newer with a front and a back camera, so "Try both cameras" may be offered. */
    data class Unsupported(val reason: UnsupportedReason, val hasBack: Boolean = true, val hasFront: Boolean = true, val canTry: Boolean = false) : DualSupport
}

/** What the phone itself says about its cameras, for the probe and for the "This phone" screen. */
data class CameraFacts(
    val backId: String?, val frontId: String?, val backCount: Int, val frontCount: Int,
    val featureFlag: Boolean,
    /** A front and a back camera that the phone lists as able to run together (Android 11+), or null. */
    val listedPair: Pair<String, String>?,
)

/** The support probe: what the phone lists, and (for a listed pair) which stream size the framework accepts. */
object ConcurrentSupport {
    /** Largest first. Sizes the cameras do not offer are skipped (the emulator, for one, has no 960x540). */
    val LADDER = listOf(Size(1920, 1080), Size(1280, 720), Size(960, 540), Size(640, 480))

    /** Instrumented tests only (debug builds): a phone that reports no front camera. */
    @Volatile var debugNoFront = false

    fun facts(context: Context): CameraFacts {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val ids = runCatching { cm.cameraIdList.toList() }.getOrDefault(emptyList())
        fun facing(id: String) = runCatching { cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) }.getOrNull()
        val backs = ids.filter { facing(it) == CameraCharacteristics.LENS_FACING_BACK }
        val fronts = if (debugNoFront) emptyList() else ids.filter { facing(it) == CameraCharacteristics.LENS_FACING_FRONT }
        val flag = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT)
        var pair: Pair<String, String>? = null
        if (Build.VERSION.SDK_INT >= 30) {
            // A "combination" may hold one camera only (the emulator lists {front}); only a set with a back and a front one counts.
            val sets = runCatching { cm.concurrentCameraIds }.getOrDefault(emptySet())
            for (s in sets) {
                val b = s.firstOrNull { it in backs }; val f = s.firstOrNull { it in fronts }
                if (b != null && f != null) { pair = b to f; break }
            }
        }
        return CameraFacts(backs.firstOrNull(), fronts.firstOrNull(), backs.size, fronts.size, flag, pair)
    }

    fun probe(context: Context): DualSupport {
        val f = facts(context)
        if (f.backId == null || f.frontId == null) return DualSupport.Unsupported(UnsupportedReason.NO_CAMERAS, f.backId != null, f.frontId != null)
        if (Build.VERSION.SDK_INT < 30) return DualSupport.Unsupported(UnsupportedReason.OLD_ANDROID)
        val pair = f.listedPair ?: return DualSupport.Unsupported(UnsupportedReason.NO_PAIR, canTry = true)
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val sizes = commonSizes(cm, pair.first, pair.second)
        val accepted = LADDER.filter { it in sizes }.firstOrNull { check(cm, pair.first, pair.second, it) == true }
        // No accepted size is not a verdict: the answer of the check is not trusted over a real start. The camera screen
        // starts at 720p and its watchdog steps down or goes to two shots for this session.
        return DualSupport.Supported(f.featureFlag, fullHd = accepted == LADDER[0], stream = accepted)
    }

    /** Preview sizes both cameras offer for a SurfaceTexture. */
    fun commonSizes(cm: CameraManager, a: String, b: String): Set<Size> {
        fun sizes(id: String) = runCatching {
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(SurfaceTexture::class.java)?.toSet()
        }.getOrNull() ?: emptySet()
        return sizes(a) intersect sizes(b)
    }

    /**
     * The framework's answer for one [size] stream per camera of the kind the app really uses (a SurfaceTexture), or null
     * when the check itself failed. 2.0 asked with a YUV reader, which is a different stream type.
     */
    @android.annotation.SuppressLint("MissingPermission") // only runs once the camera permission is granted; a SecurityException counts as "could not say"
    private fun check(cm: CameraManager, backId: String, frontId: String, size: Size): Boolean? {
        if (Build.VERSION.SDK_INT < 30) return null
        return try {
            val exec = java.util.concurrent.Executor { it.run() }
            val cb = object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {}
                override fun onConfigureFailed(session: CameraCaptureSession) {}
            }
            val map = HashMap<String, SessionConfiguration>()
            for (id in listOf(backId, frontId)) {
                map[id] = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(size, SurfaceTexture::class.java)), exec, cb)
            }
            cm.isConcurrentSessionConfigurationSupported(map)
        } catch (t: Throwable) { null }
    }
}
