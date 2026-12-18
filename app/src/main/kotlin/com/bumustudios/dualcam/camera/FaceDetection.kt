package com.bumustudios.dualcam.camera

import android.graphics.Rect
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.Preview

/**
 * The camera's own face detection (Camera2 statistics, done by the phone's camera hardware), for automatic privacy covers.
 * No ML library and no download: when the phone does not offer it, the option is not shown. It can miss faces; the UI says so.
 * Also answers whether a camera advertises 60 fps for the 60 fps quality option.
 */
@OptIn(ExperimentalCamera2Interop::class)
object FaceDetection {

    fun available(camera: Camera): Boolean = runCatching {
        val modes = Camera2CameraInfo.from(camera.cameraInfo).getCameraCharacteristic(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES)
        modes != null && modes.any { it == CaptureRequest.STATISTICS_FACE_DETECT_MODE_SIMPLE || it == CaptureRequest.STATISTICS_FACE_DETECT_MODE_FULL }
    }.getOrDefault(false)

    /** True when the camera lists an auto-exposure frame-rate range that reaches 60 fps. */
    fun supports60(camera: Camera): Boolean = runCatching {
        val ranges = Camera2CameraInfo.from(camera.cameraInfo).getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
        ranges != null && ranges.any { it.upper >= 60 }
    }.getOrDefault(false)

    /** Asks the preview stream for face statistics and passes each frame's face rects (active-array pixels) and crop region. */
    fun attach(builder: Preview.Builder, onFaces: (List<Rect>, Rect?) -> Unit) {
        Camera2Interop.Extender(builder)
            .setCaptureRequestOption(CaptureRequest.STATISTICS_FACE_DETECT_MODE, CaptureRequest.STATISTICS_FACE_DETECT_MODE_SIMPLE)
            .setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                    val faces = result.get(CaptureResult.STATISTICS_FACES) ?: return
                    if (faces.isEmpty()) return
                    onFaces(faces.filter { it.score >= 30 }.map { it.bounds }, result.get(CaptureResult.SCALER_CROP_REGION))
                }
            })
    }
}
