package com.bumustudios.dualcam.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import androidx.annotation.RequiresApi
import java.util.concurrent.Executor

/**
 * The front and the back camera opened directly with Camera2, both feeding the compositor. This is the path for phones
 * that do not list the two cameras as a pair: CameraX refuses such a pair, and the framework's own check answers "no" for
 * every unlisted pair without looking. Android 11 and newer only: there `openCamera` is documented to fail cleanly, and to
 * leave an open camera alone, when the phone cannot run the combination.
 *
 * Both cameras are opened before either session is configured, as the platform asks for concurrent use. Zoom stays between
 * 1x and the digital zoom limit (the rule for concurrent cameras). Every failure goes to [onFailed] exactly once.
 */
@RequiresApi(30)
class DirectDual(context: Context, private val compositor: GlCompositor, private val onFailed: (busy: Boolean) -> Unit) {
    private val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val thread = HandlerThread("duovue-cam2").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }

    private class Side(val cam: Cam, val id: String, val chars: CameraCharacteristics) {
        var surface: Surface? = null
        var device: CameraDevice? = null
        var session: CameraCaptureSession? = null
        var zoom = 1f
        var torch = false
        var regions: Array<MeteringRectangle>? = null
        var locked = false
    }
    private val sides = java.util.concurrent.ConcurrentHashMap<Cam, Side>()
    @Volatile private var closed = false
    private var failed = false
    private var size = Size(1280, 720)

    /** Sizes both cameras offer, for the step-down ladder. */
    fun commonSizes(): List<Size> {
        val f = ids() ?: return emptyList()
        return ConcurrentSupport.commonSizes(cm, f.first, f.second).toList()
    }

    private fun ids(): Pair<String, String>? {
        var back: String? = null; var front: String? = null
        for (id in runCatching { cm.cameraIdList.toList() }.getOrDefault(emptyList())) {
            when (runCatching { cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) }.getOrNull()) {
                CameraCharacteristics.LENS_FACING_BACK -> if (back == null) back = id
                CameraCharacteristics.LENS_FACING_FRONT -> if (front == null) front = id
            }
        }
        return if (back != null && front != null) back to front else null
    }

    /** Opens both cameras with one [streamSize] stream each. Frames then arrive in the compositor; nothing is reported on success. */
    fun open(streamSize: Size) = handler.post {
        val pair = ids() ?: return@post fail(false)
        size = streamSize
        try {
            sides[Cam.BACK] = Side(Cam.BACK, pair.first, cm.getCameraCharacteristics(pair.first))
            sides[Cam.FRONT] = Side(Cam.FRONT, pair.second, cm.getCameraCharacteristics(pair.second))
        } catch (t: Throwable) { return@post fail(false) }
        var waiting = 2
        for (side in sides.values) {
            compositor.openDirectSurface(side.cam, size.width, size.height) { surface ->
                handler.post {
                    if (surface == null) return@post fail(false)
                    side.surface = surface
                    if (--waiting == 0 && !closed) openDevice(Cam.BACK)
                }
            }
        }
    }

    @SuppressLint("MissingPermission") // the camera screen only exists with the permission; a SecurityException is a failed start
    private fun openDevice(cam: Cam) {
        val side = sides[cam] ?: return fail(false)
        try {
            cm.openCamera(side.id, executor, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    if (closed) { device.close(); return }
                    side.device = device
                    // the second camera is opened before any session exists
                    if (cam == Cam.BACK) openDevice(Cam.FRONT) else sides.values.forEach { configure(it) }
                }
                override fun onDisconnected(device: CameraDevice) { device.close(); side.device = null; fail(true) }
                // in use, too many open, switched off by the system or by policy: held elsewhere, it comes back; anything else is a failure
                override fun onError(device: CameraDevice, error: Int) { device.close(); side.device = null; fail(error == ERROR_CAMERA_IN_USE || error == ERROR_MAX_CAMERAS_IN_USE || error == ERROR_CAMERA_DISABLED) }
            })
        } catch (e: CameraAccessException) {
            fail(e.reason == CameraAccessException.CAMERA_IN_USE || e.reason == CameraAccessException.MAX_CAMERAS_IN_USE || e.reason == CameraAccessException.CAMERA_DISABLED)
        } catch (t: Throwable) { fail(false) }
    }

    private fun configure(side: Side) {
        val device = side.device ?: return fail(false)
        val surface = side.surface ?: return fail(false)
        try {
            device.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(surface)), executor, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (closed) return
                    side.session = session
                    repeat(side)
                }
                override fun onConfigureFailed(session: CameraCaptureSession) = fail(false)
            }))
        } catch (t: Throwable) { fail(false) }
    }

    private fun request(side: Side, trigger: Boolean = false): CaptureRequest? {
        val device = side.device ?: return null
        val surface = side.surface ?: return null
        val b = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
        b.addTarget(surface)
        b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
        val afModes = side.chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: intArrayOf()
        val regions = side.regions
        if (regions != null && CameraMetadata.CONTROL_AF_MODE_AUTO in afModes) {
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
            b.set(CaptureRequest.CONTROL_AF_REGIONS, regions)
            if ((side.chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0) > 0) b.set(CaptureRequest.CONTROL_AE_REGIONS, regions)
            if (trigger) b.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
        } else if (CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO in afModes) {
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        }
        if (side.zoom != 1f) b.set(CaptureRequest.CONTROL_ZOOM_RATIO, side.zoom)
        if (side.torch) b.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_TORCH)
        return b.build()
    }

    private fun repeat(side: Side) {
        val session = side.session ?: return
        try { session.setRepeatingRequest(request(side) ?: return, null, handler) } catch (t: Throwable) { fail(false) }
    }

    private fun fail(busy: Boolean) {
        if (failed || closed) return
        failed = true
        closeNow()
        onFailed(busy)
    }

    /** Closes both cameras and gives the surfaces back. Safe to call more than once. */
    fun close() {
        closed = true
        handler.post { closeNow(); thread.quitSafely() }
    }

    private fun closeNow() {
        for (side in sides.values) {
            runCatching { side.session?.close() }; side.session = null
            runCatching { side.device?.close() }; side.device = null
            if (side.surface != null) { compositor.closeDirectSurface(side.cam); side.surface = null }
        }
    }

    // ------------------------------------------------------------------------------------ controls

    /** The zoom [cam] may use while both cameras run: 1x up to the digital zoom limit. */
    fun zoomRange(cam: Cam): Pair<Float, Float> {
        val c = sides[cam]?.chars ?: return 1f to 1f
        val max = c.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f
        val range = c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        return 1f to minOf(max, range?.upper ?: max).coerceAtLeast(1f)
    }

    fun zoom(cam: Cam): Float = sides[cam]?.zoom ?: 1f

    fun setZoom(cam: Cam, ratio: Float) = handler.post {
        val side = sides[cam] ?: return@post
        val (lo, hi) = zoomRange(cam)
        side.zoom = ratio.coerceIn(lo, hi)
        repeat(side)
    }

    val hasTorch: Boolean get() = sides[Cam.BACK]?.chars?.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true

    fun setTorch(on: Boolean) = handler.post {
        val side = sides[Cam.BACK] ?: return@post
        side.torch = on
        repeat(side)
    }

    /** Can [cam] focus at a point? Fixed-focus front cameras cannot; the screen then shows no focus ring. */
    fun canFocus(cam: Cam): Boolean = (sides[cam]?.chars?.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0) > 0

    /**
     * Focus and expose at ([x], [y]), a point of [cam]'s buffer (0..1, sensor orientation, y down), the same point the CameraX
     * path gives its metering factory. [lock] keeps it; otherwise continuous focus comes back after five seconds.
     */
    fun focus(cam: Cam, x: Float, y: Float, lock: Boolean) = handler.post {
        val side = sides[cam] ?: return@post
        if (!canFocus(cam)) return@post
        val array = side.chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return@post
        side.regions = arrayOf(meteringRect(array, size, x, y))
        side.locked = lock
        val session = side.session ?: return@post
        try {
            session.capture(request(side, trigger = true) ?: return@post, null, handler)
            repeat(side)
        } catch (t: Throwable) { fail(false); return@post }
        val mine = side.regions
        if (!lock) handler.postDelayed({ if (side.regions === mine && !side.locked) { side.regions = null; repeat(side) } }, 5000)
    }

    fun cancelFocus() = handler.post {
        for (side in sides.values) if (side.regions != null) { side.regions = null; side.locked = false; repeat(side) }
    }

    companion object {
        /**
         * The metering rectangle for a point of the stream. The stream is the active array cropped to its aspect, centred;
         * with CONTROL_ZOOM_RATIO the regions are given in the zoomed view's coordinates, so zoom needs no extra step.
         */
        fun meteringRect(array: Rect, stream: Size, x: Float, y: Float): MeteringRectangle {
            val aw = array.width().toFloat(); val ah = array.height().toFloat()
            val streamAspect = stream.width.toFloat() / stream.height
            val cropW = if (aw / ah > streamAspect) ah * streamAspect else aw
            val cropH = if (aw / ah > streamAspect) ah else aw / streamAspect
            val cx = array.left + (aw - cropW) / 2f + x.coerceIn(0f, 1f) * cropW
            val cy = array.top + (ah - cropH) / 2f + y.coerceIn(0f, 1f) * cropH
            val half = minOf(cropW, cropH) * 0.075f
            val l = (cx - half).toInt().coerceIn(array.left, array.right - 1); val t = (cy - half).toInt().coerceIn(array.top, array.bottom - 1)
            val r = (cx + half).toInt().coerceIn(l + 1, array.right); val b = (cy + half).toInt().coerceIn(t + 1, array.bottom)
            return MeteringRectangle(l, t, r - l, b - t, MeteringRectangle.METERING_WEIGHT_MAX)
        }
    }
}
