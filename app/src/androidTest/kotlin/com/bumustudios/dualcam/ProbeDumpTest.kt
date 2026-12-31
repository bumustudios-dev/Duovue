package com.bumustudios.dualcam

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Build
import android.util.Log
import android.util.Size
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Not a check: prints what this device reports about running two cameras at once (logcat tag DuoProbe). */
@RunWith(AndroidJUnit4::class)
class ProbeDumpTest {
    @get:Rule val perms: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA)

    @Test fun dump() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        fun log(s: String) = Log.i("DuoProbe", s)
        log("sdk=${Build.VERSION.SDK_INT} model=${Build.MODEL} flag=${ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT)}")
        for (id in cm.cameraIdList) {
            val c = cm.getCameraCharacteristics(id)
            val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            log("camera $id facing=${c.get(CameraCharacteristics.LENS_FACING)} level=${c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)} priv=${map?.getOutputSizes(SurfaceTexture::class.java)?.joinToString()} yuv=${map?.getOutputSizes(ImageFormat.YUV_420_888)?.joinToString()}")
            if (Build.VERSION.SDK_INT >= 30) log("camera $id mandatoryConcurrent=${c.get(CameraCharacteristics.SCALER_MANDATORY_CONCURRENT_STREAM_COMBINATIONS)?.joinToString { it.description.toString() }}")
        }
        if (Build.VERSION.SDK_INT < 30) return
        val pairs = cm.concurrentCameraIds
        log("pairs=$pairs")
        val p = ProcessCameraProvider.getInstance(ctx).get()
        log("camerax pairs=${p.availableConcurrentCameraInfos.map { l -> l.map { it.lensFacing } }}")
        val exec = java.util.concurrent.Executor { it.run() }
        val cb = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {}
            override fun onConfigureFailed(session: CameraCaptureSession) {}
        }
        for (pair in pairs) for ((w, h) in listOf(1920 to 1080, 1280 to 720, 960 to 540, 640 to 480, 320 to 240)) {
            val yuv = runCatching {
                val rs = ArrayList<ImageReader>()
                val m = pair.associateWith { ImageReader.newInstance(w, h, ImageFormat.YUV_420_888, 2).also { r -> rs += r }.let { r -> SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(r.surface)), exec, cb) } }
                cm.isConcurrentSessionConfigurationSupported(m).also { rs.forEach { it.close() } }
            }
            val priv = runCatching {
                val m = pair.associateWith { SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(Size(w, h), SurfaceTexture::class.java)), exec, cb) }
                cm.isConcurrentSessionConfigurationSupported(m)
            }
            val tex = runCatching {
                val ts = ArrayList<SurfaceTexture>()
                val m = pair.associateWith { SurfaceTexture(false).also { t -> t.setDefaultBufferSize(w, h); ts += t }.let { t -> SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(android.view.Surface(t))), exec, cb) } }
                cm.isConcurrentSessionConfigurationSupported(m).also { ts.forEach { it.release() } }
            }
            log("pair=$pair ${w}x$h yuvReader=$yuv privDeferred=$priv privSurface=$tex")
        }
    }
}
