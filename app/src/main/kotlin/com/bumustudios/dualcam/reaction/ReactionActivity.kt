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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Reaction mode: play a video from the phone in one slot and record yourself in the other. Its own activity with its own
 * camera binding; the camera screen releases its cameras when it stops, and binds them again when it comes back.
 * Optional data: the clip to start with (the gallery's "React" button).
 */
class ReactionActivity : ComponentActivity() {
    private val vm: ReactionViewModel by viewModels()
    private var bound: Boolean? = null
    private var provider: ProcessCameraProvider? = null
    private var preview: Preview? = null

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
        if (savedInstanceState == null) intent?.data?.let { vm.pickClip(it) }
        vm.setMic(granted(Manifest.permission.RECORD_AUDIO))
        setContent {
            EditorTheme {
                val ask by askPermissions
                val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onPermissionsResult() }
                LaunchedEffect(ask) { if (ask) launcher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }
                ReactionScreen(vm, onClose = { finish() }, onFlip = { bindCamera(!vm.ui.value.frontCamera) })
            }
        }
        // ProcessCameraProvider.unbindAll() is global: the camera screen below calls it when it stops, which happens after
        // this activity has started and bound. So check while started, and bind again if our preview lost its camera.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    val p = provider; val pv = preview
                    if (p != null && pv != null && bound != null && !p.isBound(pv) && granted(Manifest.permission.CAMERA)) {
                        val front = bound!!
                        bound = null
                        bindCamera(front)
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

    override fun onStart() {
        super.onStart()
        if (granted(Manifest.permission.CAMERA)) bindCamera(vm.ui.value.frontCamera)
        else askPermissions.value = true
    }

    override fun onStop() {
        // Leaving stops and saves, as in the camera.
        vm.stop()
        bound = null
        super.onStop()
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun bindCamera(front: Boolean) {
        if (bound == front) return
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val p = runCatching { future.get() }.getOrNull() ?: return@addListener
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@addListener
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
                p.unbindAll()
                p.bindToLifecycle(this, selector, pv)
                provider = p; preview = pv
                bound = useFront
                vm.setFrontCamera(useFront)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    companion object {
        fun intent(context: Context, clip: Uri?): Intent =
            Intent(context, ReactionActivity::class.java).apply { if (clip != null) { data = clip; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
    }
}
