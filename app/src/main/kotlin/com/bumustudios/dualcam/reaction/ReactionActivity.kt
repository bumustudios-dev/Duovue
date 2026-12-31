package com.bumustudios.dualcam.reaction

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.util.Size
import android.view.Surface
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.studio.ui.EditorTheme
import com.bumustudios.dualcam.ui.LocaleCompat
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Reaction mode: play a video from the phone in one slot and record yourself in the other. Its own activity with its own
 * camera binding. It takes the cameras through [com.bumustudios.dualcam.camera.CameraHub] while it is in front and gives
 * them up the moment another screen takes them.
 * Optional data: the clip to start with (the gallery's "React" button).
 */
class ReactionActivity : ComponentActivity(), com.bumustudios.dualcam.camera.CameraHub.Client {
    private val vm: ReactionViewModel by viewModels()
    private var bound: Boolean? = null
    private var provider: ProcessCameraProvider? = null
    private var preview: Preview? = null
    private var boundAtMs = 0L

    /** Set when the camera permission is missing; the screen asks (Compose's launcher, as the camera screen does). */
    private val askPermissions = mutableStateOf(false)

    private fun onPermissionsResult() {
        askPermissions.value = false
        vm.setMic(granted(Manifest.permission.RECORD_AUDIO))
        if (granted(Manifest.permission.CAMERA)) bindCamera(vm.ui.value.frontCamera)
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleCompat.wrap(newBase, Prefs.get(newBase).language.value))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) intent?.data?.let { clip ->
            if (intent.getBooleanExtra(EXTRA_TWO_TAKE, false)) {
                val prefs = Prefs.get(this)
                val layout = com.bumustudios.dualcam.camera.LayoutSpec(
                    mode = runCatching { com.bumustudios.dualcam.camera.LayoutMode.valueOf(prefs.layoutMode) }.getOrDefault(com.bumustudios.dualcam.camera.LayoutMode.PIP)
                        .let { if (it == com.bumustudios.dualcam.camera.LayoutMode.SINGLE) com.bumustudios.dualcam.camera.LayoutMode.PIP else it },
                    pipCorner = runCatching { com.bumustudios.dualcam.camera.Corner.valueOf(prefs.pipCorner) }.getOrDefault(com.bumustudios.dualcam.camera.Corner.TOP_RIGHT),
                    pipShape = runCatching { com.bumustudios.dualcam.camera.PipShape.valueOf(prefs.pipShape) }.getOrDefault(com.bumustudios.dualcam.camera.PipShape.ROUNDED),
                    pipFraction = com.bumustudios.dualcam.camera.LayoutMath.clampPipFraction(prefs.pipFraction),
                )
                vm.startTwoTake(clip, layout)
            } else vm.pickClip(clip)
        }
        // A two-take video: when the joined video is saved and checked, the first take is no longer needed as a file of its own, and
        // the camera screen shows the result. If the second take is not made, the first take stays as an ordinary video.
        lifecycleScope.launch {
            vm.ui.collect { u ->
                if (u.twoTake && u.saved != null) {
                    withContext(Dispatchers.IO) { com.bumustudios.dualcam.camera.TwoTake.finish(applicationContext, u.saved) }
                    finish()
                }
            }
        }
        vm.setMic(granted(Manifest.permission.RECORD_AUDIO))
        setContent {
            EditorTheme {
                val ask by askPermissions
                val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onPermissionsResult() }
                LaunchedEffect(ask) { if (ask) launcher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }
                ReactionScreen(vm, onClose = { finish() }, onFlip = { bindCamera(!vm.ui.value.frontCamera) })
            }
        }
        // The watchdog while this screen is in front (and only then): bind again when our preview lost its camera, and
        // when the camera stopped delivering frames (Android or another app took it). A take is stopped and saved first.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    val p = provider; val pv = preview
                    val now = android.os.SystemClock.uptimeMillis()
                    if (p != null && pv != null && bound != null && granted(Manifest.permission.CAMERA)) {
                        val last = vm.engine.lastCameraFrameMs
                        val stalled = com.bumustudios.dualcam.camera.GlCompositor.debugNoFrames || (if (last == 0L || last < boundAtMs) now - boundAtMs > 6000 else now - last > 2500)
                        if (!stalled) vm.setCameraWaiting(false)
                        if (!p.isBound(pv) || stalled) {
                            if (stalled) { vm.stop(); vm.setCameraWaiting(true) }
                            val front = bound!!
                            bound = null
                            runCatching { if (com.bumustudios.dualcam.camera.CameraHub.holds(this@ReactionActivity)) p.unbindAll() }
                            bindCamera(front)
                            if (stalled) delay(3500)
                        }
                    }
                    delay(500)
                }
            }
        }
        // Keep the screen on during a take, like the camera screen.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.ui.map { it.take == TakeState.RECORDING || it.take == TakeState.PAUSED || it.take == TakeState.COUNTDOWN }.distinctUntilChanged().collect { on ->
                    if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (granted(Manifest.permission.CAMERA)) bindCamera(vm.ui.value.frontCamera)
        else askPermissions.value = true
    }

    /** The camera screen (or another one) takes the cameras: let go, and do not bind again until this screen is in front. */
    override fun onCameraTaken() {
        vm.stop()
        runCatching { provider?.unbindAll() }
        bound = null
    }

    override fun onDestroy() {
        if (com.bumustudios.dualcam.camera.CameraHub.holds(this)) { runCatching { provider?.unbindAll() }; com.bumustudios.dualcam.camera.CameraHub.drop(this) }
        super.onDestroy()
    }

    override fun onStop() {
        // Leaving stops and saves, as in the camera.
        vm.stop()
        if (com.bumustudios.dualcam.camera.CameraHub.holds(this)) { runCatching { provider?.unbindAll() }; com.bumustudios.dualcam.camera.CameraHub.drop(this) }
        bound = null
        super.onStop()
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun bindCamera(front: Boolean) {
        if (bound == front) return
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val p = runCatching { future.get() }.getOrNull() ?: return@addListener
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@addListener
            val wanted = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            val useFront = if (runCatching { p.hasCamera(wanted) }.getOrDefault(false)) front else !front
            val selector = if (useFront) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            val sel = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                .build()
            val pv = Preview.Builder().setResolutionSelector(sel).setTargetRotation(Surface.ROTATION_0).build()
            pv.setSurfaceProvider(vm.engine.surfaceProvider)
            runCatching {
                com.bumustudios.dualcam.camera.CameraHub.take(this)
                p.unbindAll()
                p.bindToLifecycle(this, selector, pv)
                provider = p; preview = pv
                boundAtMs = android.os.SystemClock.uptimeMillis()
                bound = useFront
                vm.setFrontCamera(useFront)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    companion object {
        const val EXTRA_TWO_TAKE = "two_take"
        fun intent(context: Context, clip: Uri?, twoTake: Boolean = false): Intent =
            Intent(context, ReactionActivity::class.java).apply { if (clip != null) { data = clip; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }; if (twoTake) putExtra(EXTRA_TWO_TAKE, true) }
    }
}
