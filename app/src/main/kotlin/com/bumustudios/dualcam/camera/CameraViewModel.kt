package com.bumustudios.dualcam.camera

import android.app.Application
import android.graphics.Bitmap
import android.media.MediaActionSound
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Size
import android.view.Surface
import androidx.annotation.StringRes
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.MeteringPoint
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.ConcurrentCamera
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import com.bumustudios.dualcam.BuildConfig
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.billing.Pro
import com.bumustudios.dualcam.billing.ProFeature
import com.bumustudios.dualcam.billing.ProGate
import com.bumustudios.dualcam.data.CaptureSettings
import com.bumustudios.dualcam.data.Prefs
import android.os.PowerManager
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class CaptureMode { PHOTO, VIDEO }

/** What the sequential dual photo is doing. */
enum class SeqStage { BACK_READY, FRONT_COUNTDOWN, WORKING }

data class UiMessage(@StringRes val res: Int, val arg: String? = null, val id: Long = System.nanoTime())

data class CameraUiState(
    val support: DualSupport = DualSupport.Checking,
    /** The GL pipeline is running (concurrent, or simulated in a debug build). */
    val live: Boolean = false,
    val simulated: Boolean = false,
    /**
     * Phones without live dual, video mode: one camera at a time through the same compositor (quick-switch video). Swap
     * changes the camera, also while recording; the file keeps going with a short dark moment at the switch.
     */
    val single: Boolean = false,
    val mode: CaptureMode = CaptureMode.PHOTO,
    val layout: LayoutSpec = LayoutSpec(),
    val recording: Boolean = false,
    val elapsedMs: Long = 0,
    val busy: Boolean = false,
    val message: UiMessage? = null,
    /** "Saved to Gallery" confirmation: the last saved item. */
    val saved: Uri? = null,
    val savedIsVideo: Boolean = false,
    val seqStage: SeqStage = SeqStage.BACK_READY,
    val seqCountdown: Int = 0,
    val seqFront: Boolean = false,
    val noAudio: Boolean = false,
    val hasFrames: Boolean = false,
    /** Capture options from Settings and the camera's tool row (mirrors Prefs.capture). */
    val capture: CaptureSettings = CaptureSettings(),
    /** How a landscape frame is turned (follows the phone while not recording, fixed while recording). */
    val turn: FrameTurn = FrameTurn.NONE,
    val zoom: Float = 1f,
    val maxZoom: Float = 1f,
    val minZoom: Float = 1f,
    val torchAvailable: Boolean = false,
    val torchOn: Boolean = false,
    /** Last tap-to-focus point on the preview box (normalised, y down), shown as a ring for a moment. */
    val focusAt: Pair<Float, Float>? = null,
    val aeAfLocked: Boolean = false,
    /** Seconds left of the self-timer, 0 = none running. */
    val countdown: Int = 0,
    /** Microphone peak level while recording, 0..1. */
    val level: Float = 0f,
    /** Timelapse: length of the video so far, in ms. */
    val timelapseOutMs: Long = 0,
    /** Set when a recording with Pro features was asked for with no free Pro saves left: the screen offers to record without them. */
    val proBlocked: Set<ProFeature>? = null,
    /** The teleprompter is hidden for this take ("record without Pro features"). */
    val prompterSuppressed: Boolean = false,
    /** Which files the running recording writes (after the encoder check), for the recording badge. */
    val recordingFiles: FileMode = FileMode.COMPOSITE,
    /** Privacy covers (Pro) and the cover editing mode. */
    val covers: List<Cover> = emptyList(),
    val coverMode: Boolean = false,
    val coverKind: CoverKind = CoverKind.PIXELATE,
    val selectedCover: Long? = null,
    /** The back camera reports faces (Camera2 face detection), so automatic face covers can be offered. */
    val faceDetectAvailable: Boolean = false,
    /** Both cameras advertise 60 fps and the phone has not failed the 60 fps check. */
    val fps60Available: Boolean = false,
    /** The Pro dialog was raised by a photo (it then offers only Pro or Cancel). */
    val proBlockedPhoto: Boolean = false,
)

class CameraViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs.get(app)
    private val main = Handler(Looper.getMainLooper())
    private val sound by lazy { MediaActionSound().also { it.load(MediaActionSound.SHUTTER_CLICK); it.load(MediaActionSound.START_VIDEO_RECORDING); it.load(MediaActionSound.STOP_VIDEO_RECORDING) } }

    private val _ui = MutableStateFlow(
        CameraUiState(
            layout = LayoutSpec(
                mode = runCatching { LayoutMode.valueOf(prefs.layoutMode) }.getOrDefault(LayoutMode.PIP),
                pipCorner = runCatching { Corner.valueOf(prefs.pipCorner) }.getOrDefault(Corner.TOP_RIGHT),
                pipShape = runCatching { PipShape.valueOf(prefs.pipShape) }.getOrDefault(PipShape.ROUNDED),
                pipFraction = LayoutMath.clampPipFraction(prefs.pipFraction),
            ),
        ),
    )
    val ui: StateFlow<CameraUiState> = _ui.asStateFlow()

    private var comp: GlCompositor? = null
    val compositor: GlCompositor get() = comp ?: GlCompositor().also { it.layout = _ui.value.layout; comp = it }
    private var provider: ProcessCameraProvider? = null
    private var recorder: DualRecorder? = null
    private var timerJob: Job? = null
    private var bindGeneration = 0
    private var imageCapture: ImageCapture? = null
    private var seqBack: Bitmap? = null
    private var seqJob: Job? = null
    private var lastOwner: LifecycleOwner? = null
    private var previewSurfaceProvider: Preview.SurfaceProvider? = null
    /** The bound cameras and their preview use cases (live: both, or one when simulated; sequential: one). */
    private val cameras = HashMap<Cam, Camera>()
    private val previews = HashMap<Cam, Preview>()
    /** 1080p camera streams when the phone accepted them; dropped to 720p for good once the frame rate stays low. */
    private var streamFullHd = false
    private var fullHdFailed = false
    private var countdownJob: Job? = null
    private var meterJob: Job? = null
    private var consumeFreeSave = false
    private var thermalListener: Any? = null
    /** The phone's last landscape orientation, used while it is upright. */
    @Volatile private var lastLandscape = FrameTurn.CCW

    private var faceCounter = 0L
    /** The free options were forced for the running take ("record without Pro features"); restored when it stops. */
    private var stripped = false

    init {
        viewModelScope.launch {
            var last: CaptureSettings? = null
            prefs.capture.collect { c ->
                _ui.update { it.copy(capture = c) }
                if (!stripped) applyLook(c)
                applyTurn()
                val before = last
                last = c
                // the camera streams change with 60 fps or face detection: rebind (never while recording)
                if (before != null && (before.quality.fps == 60) != (c.quality.fps == 60) || before != null && before.autoFaces != c.autoFaces) {
                    if (!_ui.value.recording) lastOwner?.let { bindForSupport(it) }
                }
            }
        }
    }

    /** Frame style, animated layouts and covers into the compositor (what is drawn is what is saved). */
    private fun applyLook(c: CaptureSettings) {
        setLayout({ it.copy(style = c.style) }, persist = false)
        compositor.animateLayout = c.animateLayout
        compositor.covers = _ui.value.covers
        compositor.frameMs = if (c.quality.fps == 60 && _ui.value.fps60Available) 16L else 33L
    }

    // ------------------------------------------------------------------------------------ start up

    /** Probes the phone once and binds the right pipeline. [owner] is the camera screen's lifecycle. */
    fun start(owner: LifecycleOwner) {
        lastOwner = owner
        viewModelScope.launch {
            val p = provider ?: withContext(Dispatchers.IO) { ProcessCameraProvider.getInstance(getApplication()).get() }.also { provider = it }
            var support = _ui.value.support
            if (support == DualSupport.Checking) {
                support = withContext(Dispatchers.Default) { ConcurrentSupport.probe(getApplication()) }
                // CameraX has its own list; both must agree
                if (support is DualSupport.Supported && runCatching { p.availableConcurrentCameraInfos.isEmpty() }.getOrDefault(true)) {
                    support = DualSupport.Unsupported(UnsupportedReason.NO_PAIR)
                }
                _ui.update { it.copy(support = support) }
                DeviceCaps.liveDual = support is DualSupport.Supported
                DeviceCaps.reason = (support as? DualSupport.Unsupported)?.reason?.name
                streamFullHd = support is DualSupport.Supported && support.fullHd && !fullHdFailed
            }
            bindForSupport(owner)
        }
    }

    private fun simulate() = BuildConfig.DEBUG && prefs.simulateDual.value

    private fun bindForSupport(owner: LifecycleOwner) {
        val s = _ui.value.support
        compositor.simulateDual = simulate()
        compositor.simulateSource = if (prefs.simulateFront) Cam.FRONT else Cam.BACK
        compositor.mirrorSaved = prefs.mirrorSaved.value
        if (s is DualSupport.Supported || (s is DualSupport.Unsupported && simulate())) bindLive(owner, s is DualSupport.Supported)
        else if (s is DualSupport.Unsupported && _ui.value.mode == CaptureMode.VIDEO && canSingle(s)) bindSingle(owner, singleCam)
        else bindSequential(owner)
    }

    /** Video on a phone without live dual needs at least one camera; photo keeps the two-shot dual photo. */
    private fun canSingle(s: DualSupport.Unsupported) = s.hasBack || s.hasFront
    private var singleCam = Cam.BACK

    /**
     * Quick-switch video (phones without live dual): one camera feeds the compositor, shown full frame. Everything the
     * recorder and the Pro features do works the same; only the separate camera files need two cameras at once.
     */
    private fun bindSingle(owner: LifecycleOwner, cam0: Cam) {
        val p = provider ?: return
        val s = _ui.value.support as? DualSupport.Unsupported
        val cam = if (cam0 == Cam.BACK && s?.hasBack == false) Cam.FRONT else if (cam0 == Cam.FRONT && s?.hasFront == false) Cam.BACK else cam0
        singleCam = cam
        val gen = ++bindGeneration
        try {
            p.unbindAll()
            imageCapture = null
            cameras.clear(); previews.clear()
            compositor.simulateDual = false
            val camera = p.bindToLifecycle(owner, selector(cam), previewFor(cam))
            cameras[cam] = camera
            setLayout({ it.copy(mode = LayoutMode.SINGLE, swapped = cam == Cam.FRONT, pipOverride = null) }, persist = false)
            _ui.update { it.copy(live = true, single = true, hasFrames = it.recording, aeAfLocked = false, torchOn = false) }
            refreshCameraInfo()
            viewModelScope.launch {
                var waited = 0
                while (gen == bindGeneration && waited < 3000) {
                    delay(100); waited += 100
                    if (compositor.framesFrom(cam) > 0) { _ui.update { it.copy(hasFrames = true) }; return@launch }
                }
                if (gen == bindGeneration && !_ui.value.recording) _ui.update { it.copy(message = UiMessage(R.string.msg_camera_failed)) }
            }
        } catch (t: Throwable) {
            if (gen == bindGeneration) _ui.update { it.copy(message = UiMessage(R.string.msg_camera_failed)) }
        }
    }

    /** Called when the screen comes back or a setting that changes the pipeline was toggled. */
    fun rebind(owner: LifecycleOwner) {
        lastOwner = owner
        if (provider == null || _ui.value.support == DualSupport.Checking) { start(owner); return }
        if (_ui.value.recording) return
        bindForSupport(owner)
    }

    fun unbind() {
        bindGeneration++
        if (_ui.value.recording) stopRecording()
        runCatching { provider?.unbindAll() }
        _ui.update { it.copy(live = false, hasFrames = false) }
    }

    // ------------------------------------------------------------------------------------ live (GL) mode

    private fun previewFor(cam: Cam): Preview {
        val size = if (streamFullHd) Size(1920, 1080) else Size(1280, 720)
        val sel = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(ResolutionStrategy(size, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
            .build()
        val builder = Preview.Builder().setResolutionSelector(sel).setTargetRotation(Surface.ROTATION_0)
        val c = _ui.value.capture
        if (c.quality.fps == 60 && _ui.value.fps60Available) builder.setTargetFrameRate(android.util.Range(60, 60))
        if (cam == Cam.BACK && c.autoFaces) FaceDetection.attach(builder) { faces, crop -> onFaces(cam, faces, crop) }
        return builder.build().also { it.setSurfaceProvider(compositor.surfaceProvider(cam)); previews[cam] = it }
    }

    /** Camera2 face rects (back camera) into held picture-space covers for the compositor. */
    private fun onFaces(cam: Cam, faces: List<android.graphics.Rect>, crop: android.graphics.Rect?) {
        if (crop == null) return
        val now = System.nanoTime()
        val size = compositor.streamSize(cam)
        val st = compositor.stMatrix(cam)
        // the stream is in sensor orientation; its long side runs along the crop region's long side
        val sw = maxOf(size.width, size.height); val sh = minOf(size.width, size.height)
        val fresh = faces.map { f ->
            val r = CoverMath.faceToPicture(f.left, f.top, f.right, f.bottom, intArrayOf(crop.left, crop.top, crop.right, crop.bottom), sw, sh, st)
            FaceCover(cam, r[0], r[1], r[2], r[3], now + CoverMath.FACE_HOLD_NS)
        }
        compositor.faces = compositor.faces.filter { it.untilNs > now } + fresh
        faceCounter += fresh.size
    }

    private fun selector(cam: Cam) = CameraSelector.Builder()
        .requireLensFacing(if (cam == Cam.BACK) CameraSelector.LENS_FACING_BACK else CameraSelector.LENS_FACING_FRONT).build()

    private fun bindLive(owner: LifecycleOwner, real: Boolean) {
        val p = provider ?: return
        val gen = ++bindGeneration
        try {
            p.unbindAll()
            imageCapture = null
            cameras.clear(); previews.clear()
            val camera: Any = if (real) {
                val b = UseCaseGroup.Builder().addUseCase(previewFor(Cam.BACK)).build()
                val f = UseCaseGroup.Builder().addUseCase(previewFor(Cam.FRONT)).build()
                p.bindToLifecycle(listOf(
                    ConcurrentCamera.SingleCameraConfig(selector(Cam.BACK), b, owner),
                    ConcurrentCamera.SingleCameraConfig(selector(Cam.FRONT), f, owner),
                ))
            } else {
                p.bindToLifecycle(owner, selector(compositor.simulateSource), previewFor(compositor.simulateSource))
            }
            if (camera is ConcurrentCamera) { camera.cameras.getOrNull(0)?.let { cameras[Cam.BACK] = it }; camera.cameras.getOrNull(1)?.let { cameras[Cam.FRONT] = it } }
            else if (camera is Camera) cameras[compositor.simulateSource] = camera
            _ui.update { it.copy(live = true, simulated = !real, hasFrames = false, aeAfLocked = false, torchOn = false, message = if (real) it.message else UiMessage(R.string.sim_banner)) }
            refreshCameraInfo()
            watchFrames(gen, real)
            observeErrors(camera, owner, gen)
        } catch (t: Throwable) {
            fallBack(UnsupportedReason.OPEN_FAILED, t)
        }
    }

    /** The black-frame watchdog: two seconds after binding, both cameras must have delivered frames; else the honest fallback. */
    private fun watchFrames(gen: Int, real: Boolean) {
        viewModelScope.launch {
            var waited = 0
            while (gen == bindGeneration && waited < WATCHDOG_MS) {
                delay(100); waited += 100
                if (compositor.failed) break
                val ok = if (real) compositor.framesFrom(Cam.BACK) > 0 && compositor.framesFrom(Cam.FRONT) > 0 else compositor.framesFrom(compositor.simulateSource) > 0
                if (ok) {
                    _ui.update { it.copy(hasFrames = true) }
                    if (real && streamFullHd) watchFrameRate(gen)
                    if (real && _ui.value.capture.quality.fps == 60 && _ui.value.fps60Available) check60(gen)
                    return@launch
                }
            }
            if (gen == bindGeneration) fallBack(UnsupportedReason.WATCHDOG, null)
        }
    }

    /**
     * 1080p streams on both cameras can be more than a phone delivers at 30 fps even when the framework accepted them. When
     * either camera stays under 25 fps for 3 s, rebind at 720p (once, and never while recording).
     */
    private fun watchFrameRate(gen: Int) {
        viewModelScope.launch {
            delay(1500)
            var low = 0
            while (gen == bindGeneration && streamFullHd) {
                delay(500)
                val fps = minOf(compositor.cameraFps(Cam.BACK), compositor.cameraFps(Cam.FRONT))
                low = if (fps in 0.1f..24.9f) low + 1 else 0
                if (low >= 6 && !_ui.value.recording) {
                    fullHdFailed = true; streamFullHd = false
                    lastOwner?.let { bindForSupport(it) }
                    return@launch
                }
            }
        }
    }

    /** 60 fps is kept only if both cameras deliver 55 fps or more over 3 s; otherwise the phone is marked and 30 fps comes back. */
    private fun check60(gen: Int) {
        viewModelScope.launch {
            delay(1500)
            var good = 0; var samples = 0
            while (gen == bindGeneration && samples < 6) {
                delay(500); samples++
                if (minOf(compositor.cameraFps(Cam.BACK), compositor.cameraFps(Cam.FRONT)) >= 55f) good++
            }
            if (gen == bindGeneration && good < 5) {
                prefs.fps60Failed = true
                _ui.update { it.copy(fps60Available = false, message = UiMessage(R.string.msg_60fps_failed)) }
                prefs.updateCapture { it.copy(quality = it.quality.copy(fps = 30)) }
            }
        }
    }

    private fun observeErrors(camera: Any, owner: LifecycleOwner, gen: Int) {
        val infos = if (camera is ConcurrentCamera) camera.cameras.map { it.cameraInfo } else listOfNotNull((camera as? androidx.camera.core.Camera)?.cameraInfo)
        for (info in infos) {
            info.cameraState.observe(owner) { st ->
                val err = st.error ?: return@observe
                if (gen != bindGeneration) return@observe
                when (err.code) {
                    androidx.camera.core.CameraState.ERROR_MAX_CAMERAS_IN_USE, androidx.camera.core.CameraState.ERROR_CAMERA_IN_USE ->
                        fallBack(UnsupportedReason.OPEN_FAILED, null, busy = true)
                    androidx.camera.core.CameraState.ERROR_OTHER_RECOVERABLE_ERROR, androidx.camera.core.CameraState.ERROR_STREAM_CONFIG -> {}
                    else -> fallBack(UnsupportedReason.OPEN_FAILED, null)
                }
            }
        }
    }

    private fun fallBack(reason: UnsupportedReason, t: Throwable?, busy: Boolean = false) {
        main.post {
            if (_ui.value.recording) stopRecording()
            val msg = if (busy) UiMessage(R.string.msg_camera_busy) else UiMessage(R.string.msg_dual_failed)
            _ui.update { it.copy(support = DualSupport.Unsupported(reason), live = false, single = false, mode = CaptureMode.PHOTO, hasFrames = false, message = msg) }
            DeviceCaps.liveDual = false
            DeviceCaps.reason = reason.name
            lastOwner?.let { bindSequential(it) }
        }
    }

    // ------------------------------------------------------------------------------------ layout controls

    fun setLayout(transform: (LayoutSpec) -> LayoutSpec, persist: Boolean = true) {
        _ui.update { st -> st.copy(layout = transform(st.layout)) }
        val l = _ui.value.layout
        compositor.layout = l
        if (persist) { prefs.layoutMode = l.mode.name; prefs.pipCorner = l.pipCorner.name; prefs.pipShape = l.pipShape.name; prefs.pipFraction = l.pipFraction }
    }

    fun swap() {
        if (_ui.value.single) { lastOwner?.let { bindSingle(it, if (singleCam == Cam.BACK) Cam.FRONT else Cam.BACK) }; return }
        setLayout({ it.copy(swapped = !it.swapped) }, persist = false); refreshCameraInfo()
    }

    fun updateCapture(change: (CaptureSettings) -> CaptureSettings) { if (!_ui.value.recording) prefs.updateCapture(change) }

    /** The phone's orientation (OrientationEventListener degrees). A landscape frame follows it until recording starts. */
    fun onOrientation(degrees: Int) {
        val t = FrameTurn.fromOrientation(degrees, FrameTurn.NONE)
        if (t != FrameTurn.NONE) lastLandscape = t
        if (!_ui.value.recording) applyTurn()
    }

    private fun applyTurn() {
        val t = if (_ui.value.capture.aspect == OutputAspect.LANDSCAPE) lastLandscape else FrameTurn.NONE
        compositor.turn = t
        if (_ui.value.turn != t) _ui.update { it.copy(turn = t) }
    }

    // ------------------------------------------------------------------------------------ zoom, torch, focus

    /** The camera that fills the frame: the back one unless swapped (or the only one in a simulation or sequential mode). */
    private fun mainCam(): Cam {
        if (cameras.size == 1) return cameras.keys.first()
        return if (_ui.value.layout.swapped) Cam.FRONT else Cam.BACK
    }

    private fun refreshCameraInfo() {
        val cam = cameras[mainCam()]
        val back = cameras[Cam.BACK] ?: cameras.values.firstOrNull()
        val z = cam?.cameraInfo?.zoomState?.value
        _ui.update {
            it.copy(
                zoom = z?.zoomRatio ?: 1f, minZoom = z?.minZoomRatio ?: 1f, maxZoom = z?.maxZoomRatio ?: 1f,
                torchAvailable = back?.cameraInfo?.hasFlashUnit() == true,
                faceDetectAvailable = cameras[Cam.BACK]?.let { FaceDetection.available(it) } == true,
                fps60Available = !prefs.fps60Failed && _ui.value.live && cameras.size == 2 && cameras.values.all { FaceDetection.supports60(it) },
            )
        }
        if (cameras.size == 2) DeviceCaps.fps60 = cameras.values.all { FaceDetection.supports60(it) }
    }

    /** Pinch: multiplies the main camera's zoom by [factor], within what the lens offers. */
    fun zoomBy(factor: Float) {
        val cam = cameras[mainCam()] ?: return
        val z = cam.cameraInfo.zoomState.value ?: return
        val next = (z.zoomRatio * factor).coerceIn(z.minZoomRatio, z.maxZoomRatio)
        cam.cameraControl.setZoomRatio(next)
        _ui.update { it.copy(zoom = next, minZoom = z.minZoomRatio, maxZoom = z.maxZoomRatio) }
    }

    fun setTorch(on: Boolean) {
        val cam = cameras[Cam.BACK] ?: cameras.values.firstOrNull { it.cameraInfo.hasFlashUnit() } ?: return
        if (!cam.cameraInfo.hasFlashUnit()) return
        cam.cameraControl.enableTorch(on)
        _ui.update { it.copy(torchOn = on) }
    }

    /**
     * Tap to focus and expose at a point of the preview box (normalised, y down); [lock] (long press) keeps focus and
     * exposure there until the next tap. Live mode maps the point through the layout to the camera under it.
     */
    fun focusLive(x: Float, y: Float, lock: Boolean) {
        val st = _ui.value
        val (fx, fy) = LayoutMath.screenToFrame(x, y, st.turn)
        val (fw, fh) = frameSize(st.capture.aspect)
        val slot = LayoutMath.camAt(st.layout, fx, fy, fw, fh) ?: return
        val cam = if (cameras.size == 1) cameras.keys.first() else slot.cam
        val preview = previews[cam] ?: return
        val u = (fx - slot.rect.l) / slot.rect.w
        val v = 1f - (fy - slot.rect.t) / slot.rect.h
        val (bx, by) = compositor.bufferPoint(slot.cam, u, v, slot.rect.w * fw / (slot.rect.h * fh), slot.cam == Cam.FRONT, st.turn)
        val point = SurfaceOrientedMeteringPointFactory(1f, 1f, preview).createPoint(bx, by)
        focus(cam, point, lock, x to y)
    }

    /** Sequential mode: the PreviewView made [point]. */
    fun focusSequential(point: MeteringPoint, lock: Boolean, at: Pair<Float, Float>) {
        val cam = cameras.keys.firstOrNull() ?: return
        focus(cam, point, lock, at)
    }

    private fun focus(cam: Cam, point: MeteringPoint, lock: Boolean, at: Pair<Float, Float>) {
        val camera = cameras[cam] ?: return
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
            .apply { if (lock) disableAutoCancel() else setAutoCancelDuration(5, TimeUnit.SECONDS) }
            .build()
        runCatching { camera.cameraControl.startFocusAndMetering(action) }
        _ui.update { it.copy(focusAt = at, aeAfLocked = lock) }
        viewModelScope.launch { delay(1200); _ui.update { s -> if (s.focusAt == at) s.copy(focusAt = null) else s } }
    }

    fun unlockFocus() {
        cameras.values.forEach { runCatching { it.cameraControl.cancelFocusAndMetering() } }
        _ui.update { it.copy(aeAfLocked = false) }
    }

    /** A frame of [aspect] at 1080 pixels on the short side (used for layout math, not for encoding). */
    private fun frameSize(aspect: OutputAspect): Pair<Int, Int> = VideoPresets.frameSize(1080, aspect)

    // ------------------------------------------------------------------------------------ shutter, timer

    /**
     * The shutter button, the volume keys and remotes. Starts the self-timer when one is set (a second press cancels it), then
     * takes the photo or starts/stops the recording. Stopping is never delayed.
     */
    fun shutter(micGranted: Boolean) {
        val st = _ui.value
        if (st.countdown > 0) { countdownJob?.cancel(); _ui.update { it.copy(countdown = 0) }; return }
        if (st.recording) { stopRecording(); return }
        val action: () -> Unit = when {
            st.live && st.mode == CaptureMode.PHOTO -> ::takeLivePhoto
            st.live -> { { startRecording(micGranted) } }
            else -> ::sequentialShutter
        }
        val secs = st.capture.timerSeconds
        if (secs <= 0 || (!st.live && st.seqStage != SeqStage.BACK_READY)) { action(); return }
        countdownJob = viewModelScope.launch {
            for (n in secs downTo 1) { _ui.update { it.copy(countdown = n) }; delay(1000) }
            _ui.update { it.copy(countdown = 0) }
            action()
        }
    }
    fun setMode(m: CaptureMode) {
        val st = _ui.value
        if (st.recording || st.mode == m) return
        _ui.update { it.copy(mode = m) }
        // Without live dual, photo is the two-shot dual photo and video is the quick-switch single camera: different bindings.
        if (st.support is DualSupport.Unsupported && !st.simulated) {
            if (m == CaptureMode.PHOTO) _ui.update { it.copy(single = false, live = false) }
            lastOwner?.let { bindForSupport(it) }
        }
    }
    fun clearMessage() = _ui.update { it.copy(message = null) }
    fun clearSaved() = _ui.update { it.copy(saved = null) }

    // ------------------------------------------------------------------------------------ photo (live)

    fun takeLivePhoto() {
        val st = _ui.value
        if (!st.live || !st.hasFrames || st.busy) return
        if (!photoAllowed()) return
        _ui.update { it.copy(busy = true) }
        sound.play(MediaActionSound.SHUTTER_CLICK)
        compositor.mirrorSaved = prefs.mirrorSaved.value
        applyTurn()
        val (pw, ph) = VideoPresets.frameSize(PHOTO_W, _ui.value.capture.aspect)
        compositor.capturePhoto(pw, ph) { bmp ->
            viewModelScope.launch {
                if (bmp == null) { fail(R.string.msg_capture_failed); return@launch }
                val uri = withContext(Dispatchers.IO) { MediaSaver.savePhoto(getApplication(), bmp).also { bmp.recycle() } }
                if (uri == null) fail(R.string.msg_save_failed) else saved(uri, false)
            }
        }
    }

    // ------------------------------------------------------------------------------------ video

    /** The Pro features the next recording would use, given the current options. */
    fun proFeaturesInUse(micGranted: Boolean): Set<ProFeature> {
        val c = _ui.value.capture
        return buildSet {
            if (c.fileMode != FileMode.COMPOSITE && !_ui.value.single) add(ProFeature.TWO_FILES)
            if (c.timelapse != Timelapse.OFF) add(ProFeature.TIMELAPSE)
            if (micGranted && c.timelapse == Timelapse.OFF && c.audio.isPro) add(ProFeature.PRO_AUDIO)
            if (c.prompter.enabled) add(ProFeature.TELEPROMPTER)
            if (c.quality.isPro) add(ProFeature.QUALITY)
            if (c.animateLayout) add(ProFeature.TRANSITIONS)
            addAll(photoProFeatures())
        }
    }

    /** Pro features that also shape a photo: covers, frame style, 1:1 and 4:5. */
    fun photoProFeatures(): Set<ProFeature> {
        val st = _ui.value
        return buildSet {
            if (st.covers.isNotEmpty() || (st.capture.autoFaces && st.faceDetectAvailable)) add(ProFeature.COVERS)
            if (!st.capture.style.isDefault && st.layout.mode == LayoutMode.PIP) add(ProFeature.FRAME_STYLE)
            if (st.capture.aspect.isPro) add(ProFeature.FRAME_SHAPE)
        }
    }

    /** Photos with Pro looks need Pro or a free Pro save, like videos. Returns false (and asks) when none is left. */
    private fun photoAllowed(): Boolean {
        val pro = Pro.get(getApplication()).state.value.owned
        return when (val d = ProGate.decide(pro, prefs.freeProSavesUsed.value, photoProFeatures())) {
            is ProGate.Decision.Blocked -> { _ui.update { it.copy(proBlocked = d.features, proBlockedPhoto = true) }; false }
            is ProGate.Decision.Allowed -> { consumeFreeSave = d.consumesFreeSave; true }
        }
    }

    // ------------------------------------------------------------------------------------ privacy covers

    fun setCoverMode(on: Boolean) = _ui.update { it.copy(coverMode = on, selectedCover = null) }
    fun setCoverKind(k: CoverKind) {
        _ui.update { st -> st.copy(coverKind = k, covers = st.covers.map { if (it.id == st.selectedCover) it.copy(kind = k) else it }) }
        compositor.covers = _ui.value.covers
    }

    /** The camera and picture-space point under a point of the preview box (normalised, y down), as the preview draws it. */
    private fun pictureAt(x: Float, y: Float): Pair<Cam, Pair<Float, Float>>? {
        val st = _ui.value
        val (fx, fy) = LayoutMath.screenToFrame(x, y, st.turn)
        val (fw, fh) = frameSize(st.capture.aspect)
        val slot = LayoutMath.camAt(st.layout, fx, fy, fw, fh) ?: return null
        val u = (fx - slot.rect.l) / slot.rect.w
        val v = 1f - (fy - slot.rect.t) / slot.rect.h
        val (uw, uh) = compositor.uprightSize(if (compositor.simulateDual) compositor.simulateSource else slot.cam)
        val m = TexMath.pictureMatrix(slot.cam == Cam.FRONT, uw, uh, slot.rect.w * fw / (slot.rect.h * fh), st.turn)
        return slot.cam to Affine(m).apply(u, v)
    }

    /** A tap in cover mode: selects the cover under the finger, or adds one there (at most [CoverMath.MAX_COVERS]). */
    fun tapCover(x: Float, y: Float) {
        val (cam, p) = pictureAt(x, y) ?: return
        val st = _ui.value
        val hit = st.covers.lastOrNull { c -> c.cam == cam && CoverMath.rectOf(c).let { r -> p.first in r[0]..r[2] && p.second in r[1]..r[3] } }
        if (hit != null) { _ui.update { it.copy(selectedCover = hit.id) }; return }
        if (st.covers.size >= CoverMath.MAX_COVERS) { _ui.update { it.copy(message = UiMessage(R.string.msg_max_covers)) }; return }
        val (uw, uh) = compositor.uprightSize(cam)
        val w = CoverMath.DEFAULT_SIZE; val h = (CoverMath.DEFAULT_SIZE * uw / uh).coerceIn(CoverMath.MIN_SIZE, CoverMath.MAX_SIZE)
        val c = Cover(System.nanoTime(), cam, p.first, p.second, w, h, st.coverKind)
        _ui.update { it.copy(covers = it.covers + c, selectedCover = c.id) }
        compositor.covers = _ui.value.covers
    }

    /** Is there a cover under this point? (for starting a drag) */
    fun coverAt(x: Float, y: Float): Long? {
        val (cam, p) = pictureAt(x, y) ?: return null
        return _ui.value.covers.lastOrNull { c -> c.cam == cam && CoverMath.rectOf(c).let { r -> p.first in r[0]..r[2] && p.second in r[1]..r[3] } }?.id
    }

    /** Drag: the cover's centre follows the finger, on its own camera. Pinch: [scale] multiplies its size. */
    fun moveCover(id: Long, x: Float, y: Float, scale: Float) {
        val (cam, p) = pictureAt(x, y) ?: return
        _ui.update { st ->
            st.copy(covers = st.covers.map { c ->
                if (c.id != id || c.cam != cam) c else c.copy(
                    cu = p.first.coerceIn(0f, 1f), cv = p.second.coerceIn(0f, 1f),
                    w = (c.w * scale).coerceIn(CoverMath.MIN_SIZE, CoverMath.MAX_SIZE), h = (c.h * scale).coerceIn(CoverMath.MIN_SIZE, CoverMath.MAX_SIZE),
                )
            }, selectedCover = id)
        }
        compositor.covers = _ui.value.covers
    }

    fun removeCover(id: Long?) {
        _ui.update { st -> st.copy(covers = if (id == null) emptyList() else st.covers.filterNot { it.id == id }, selectedCover = null) }
        compositor.covers = _ui.value.covers
    }

    // ------------------------------------------------------------------------------------ presets

    fun applyPreset(p: com.bumustudios.dualcam.data.Preset) {
        if (_ui.value.recording) return
        setLayout({ p.layout.copy(style = it.style) })
        prefs.updateCapture { it.copy(aspect = p.aspect, styleIndex = p.styleIndex, fileMode = p.fileMode) }
    }

    fun saveCurrentAsPreset(name: String) {
        val st = _ui.value
        val p = com.bumustudios.dualcam.data.Preset(name, st.layout.copy(pipOverride = null), st.capture.aspect, st.capture.styleIndex, st.capture.fileMode)
        prefs.setPresets((prefs.presets.value + p).takeLast(Prefs.MAX_PRESETS))
    }

    fun deletePreset(p: com.bumustudios.dualcam.data.Preset) = prefs.setPresets(prefs.presets.value - p)

    /**
     * Starts a recording. Pro features are free to try in the preview; a recording that uses them needs Pro or one of the free
     * Pro saves. With none left the screen asks first ([CameraUiState.proBlocked]); [withoutPro] records with the free options.
     */
    fun startRecording(micGranted: Boolean, withoutPro: Boolean = false) {
        val st = _ui.value
        if (!st.live || !st.hasFrames || st.recording || st.busy) return
        val features = if (withoutPro) emptySet() else proFeaturesInUse(micGranted)
        val pro = Pro.get(getApplication()).state.value.owned
        when (val d = ProGate.decide(pro, prefs.freeProSavesUsed.value, features)) {
            is ProGate.Decision.Blocked -> { _ui.update { it.copy(proBlocked = d.features) }; return }
            is ProGate.Decision.Allowed -> consumeFreeSave = d.consumesFreeSave
        }
        val c0 = if (withoutPro) st.capture.copy(
            fileMode = FileMode.COMPOSITE, timelapse = Timelapse.OFF, audio = AudioSettings(), prompter = st.capture.prompter.copy(enabled = false),
            quality = VideoQuality(), animateLayout = false, styleIndex = 0, autoFaces = false,
            aspect = if (st.capture.aspect.isPro) OutputAspect.PORTRAIT else st.capture.aspect,
        ) else st.capture
        if (withoutPro) {
            // The take uses the free look; the preview shows exactly that, and the user's choices come back when it stops.
            stripped = true
            applyLook(c0)
            compositor.covers = emptyList(); compositor.faces = emptyList()
            if (c0.aspect != st.capture.aspect) compositor.turn = FrameTurn.NONE
        }
        // one camera at a time: the separate camera files need both cameras running together
        val c = if (st.single) c0.copy(fileMode = FileMode.COMPOSITE) else c0
        compositor.mirrorSaved = prefs.mirrorSaved.value
        applyTurn()
        _ui.update { it.copy(busy = true, proBlocked = null, proBlockedPhoto = false, prompterSuppressed = withoutPro) }
        // Opening the encoders, the muxers and the microphone can take a moment (and the microphone can block on some devices): never on the main thread.
        viewModelScope.launch {
            val (plan, notice) = withContext(Dispatchers.Default) { planFor(c, micGranted) }
            val rec = DualRecorder(getApplication(), compositor)
            val ok = withContext(Dispatchers.Default) { rec.start(plan) }
            if (!ok) { fail(R.string.msg_record_failed); return@launch }
            recorder = rec
            if (c.timelapse == Timelapse.OFF) sound.play(MediaActionSound.START_VIDEO_RECORDING)
            val files = when { plan.composite == null -> FileMode.CAMERAS_ONLY; plan.cameras.isNotEmpty() -> FileMode.COMPOSITE_AND_CAMERAS; else -> FileMode.COMPOSITE }
            _ui.update { it.copy(recording = true, busy = false, elapsedMs = 0, noAudio = plan.audio != null && !rec.hasAudio, recordingFiles = files, message = notice?.let { n -> UiMessage(n) } ?: it.message) }
            watchThermal(true)
            timerJob = launch {
                while (true) {
                    delay(250)
                    val ms = (System.nanoTime() - rec.startedAtNs) / 1_000_000
                    _ui.update { it.copy(elapsedMs = ms, timelapseOutMs = if (c.timelapse != Timelapse.OFF) rec.timelapseFrames * TimelapseClock.FRAME_US / 1000 else 0) }
                }
            }
            meterJob = launch { while (true) { delay(100); _ui.update { it.copy(level = rec.level) } } }
        }
    }

    /**
     * The files and sizes for a recording with options [c]. Two-file recording needs up to three encoders at once: when the
     * phone's encoder cannot take them at the chosen size, everything drops to 720p, then to the two camera files only, and the
     * returned message says what was recorded. A file is never left out silently.
     */
    private fun planFor(c: CaptureSettings, micGranted: Boolean): Pair<RecordingPlan, Int?> {
        val audio = if (micGranted && c.timelapse == Timelapse.OFF) c.audio else null
        // HEVC only where a hardware encoder takes the size; otherwise H.264 (the setting shows the same rule).
        val q = c.quality.let { qq -> if (qq.codec == VideoCodec.HEVC && !DualRecorder.hevcSupports(1080, 1920)) qq.copy(codec = VideoCodec.H264) else qq }
        fun composite(hd: Boolean): EncoderBudget.Stream {
            val p = VideoPresets.pick(hd) { w, h -> DualRecorder.encoderSupports(w, h) }
            val (w, h) = VideoPresets.frameSize(p.w, c.aspect)
            return EncoderBudget.Stream(w, h, c.quality.fps)
        }
        fun cams(maxLong: Int): Map<Cam, EncoderBudget.Stream> = Cam.entries.associateWith { cam ->
            val (uw, uh) = compositor.uprightSize(cam)
            val (w0, h0) = if (c.aspect == OutputAspect.LANDSCAPE) uh to uw else uw to uh
            val (w, h) = VideoPresets.cameraFile(w0, h0, maxLong)
            EncoderBudget.Stream(w, h, c.quality.fps)
        }
        if (c.fileMode == FileMode.COMPOSITE) return RecordingPlan(composite(prefs.hd.value), emptyMap(), c.timelapse, audio, q) to null
        val (instances, rate) = DualRecorder.encoderLimits()
        val hd = prefs.hd.value
        val candidates = buildList {
            val full = if (hd) 1920 else 1280
            if (c.fileMode == FileMode.COMPOSITE_AND_CAMERAS) {
                add(RecordingPlan(composite(hd), cams(full), c.timelapse, audio, q) to null)
                add(RecordingPlan(composite(false), cams(1280), c.timelapse, audio, q) to R.string.msg_two_file_720)
                add(RecordingPlan(null, cams(1280), c.timelapse, audio, q) to R.string.msg_two_file_cameras_only)
            } else {
                add(RecordingPlan(null, cams(full), c.timelapse, audio, q) to null)
                add(RecordingPlan(null, cams(1280), c.timelapse, audio, q) to R.string.msg_two_file_720)
            }
        }
        for ((plan, msg) in candidates) {
            val streams = listOfNotNull(plan.composite) + plan.cameras.values
            if (EncoderBudget.fits(streams, instances, rate)) return plan to msg
        }
        return RecordingPlan(composite(hd), emptyMap(), c.timelapse, audio, q) to R.string.msg_two_file_unsupported
    }

    /** Heat: a warning at SEVERE; at CRITICAL the recording stops and every file is saved (API 29+). */
    private fun watchThermal(on: Boolean) {
        if (Build.VERSION.SDK_INT < 29) return
        val pm = getApplication<Application>().getSystemService(PowerManager::class.java) ?: return
        (thermalListener as? PowerManager.OnThermalStatusChangedListener)?.let { runCatching { pm.removeThermalStatusListener(it) } }
        thermalListener = null
        if (!on) return
        val l = PowerManager.OnThermalStatusChangedListener { status ->
            when {
                status >= PowerManager.THERMAL_STATUS_CRITICAL -> { stopRecording(); _ui.update { it.copy(message = UiMessage(R.string.msg_too_hot_stopped)) } }
                status >= PowerManager.THERMAL_STATUS_SEVERE -> _ui.update { it.copy(message = UiMessage(R.string.msg_too_hot)) }
            }
        }
        runCatching { pm.addThermalStatusListener(ContextCompat.getMainExecutor(getApplication()), l) }
        thermalListener = l
    }

    fun dismissProBlocked() = _ui.update { it.copy(proBlocked = null, proBlockedPhoto = false) }

    fun stopRecording() {
        val rec = recorder ?: return
        recorder = null
        timerJob?.cancel(); meterJob?.cancel()
        watchThermal(false)
        _ui.update { it.copy(recording = false, busy = true, level = 0f, prompterSuppressed = false) }
        if (stripped) { stripped = false; applyLook(_ui.value.capture); compositor.covers = _ui.value.covers }
        sound.play(MediaActionSound.STOP_VIDEO_RECORDING)
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { rec.stop() }
            val uri = r.uri
            if (uri == null) { fail(R.string.msg_record_failed, r.error ?: "stop"); return@launch }
            if (consumeFreeSave) { prefs.useFreeProSave(); consumeFreeSave = false }
            if (r.error != null) _ui.update { it.copy(message = UiMessage(R.string.msg_some_files_failed)) }
            saved(uri, true)
            applyTurn()
        }
    }

    // ------------------------------------------------------------------------------------ sequential dual photo

    /** Hands CameraX the PreviewView's provider; call before [rebind]/[start] binds the sequential pipeline. */
    fun setPreviewView(p: Preview.SurfaceProvider?) { previewSurfaceProvider = p }

    private fun bindSequential(owner: LifecycleOwner, front: Boolean = false) {
        val p = provider ?: return
        val gen = ++bindGeneration
        val surfaceProvider = previewSurfaceProvider
        if (surfaceProvider == null) { _ui.update { it.copy(live = false, seqFront = front) }; pendingSequentialBind = true; return }
        pendingSequentialBind = false
        try {
            p.unbindAll()
            val preview = Preview.Builder().setTargetRotation(Surface.ROTATION_0).build().also { it.setSurfaceProvider(surfaceProvider) }
            val capture = ImageCapture.Builder().setTargetRotation(Surface.ROTATION_0).setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
            imageCapture = capture
            val cam = if (front) Cam.FRONT else Cam.BACK
            val bound = p.bindToLifecycle(owner, selector(cam), preview, capture)
            cameras.clear(); previews.clear(); cameras[cam] = bound; previews[cam] = preview
            _ui.update { it.copy(live = false, single = false, seqFront = front, hasFrames = true, aeAfLocked = false, torchOn = false) }
            refreshCameraInfo()
        } catch (t: Throwable) {
            if (gen == bindGeneration) _ui.update { it.copy(message = UiMessage(R.string.msg_camera_failed)) }
        }
    }
    private var pendingSequentialBind = false

    /** The PreviewView arrived after the probe: finish the sequential bind. */
    fun onPreviewViewReady(owner: LifecycleOwner) {
        lastOwner = owner
        if (pendingSequentialBind) bindSequential(owner, _ui.value.seqFront)
    }

    /** The shutter in sequential mode: back photo now, then the front photo after a short countdown (or a second tap). */
    fun sequentialShutter() {
        val owner = lastOwner ?: return
        val st = _ui.value
        if (st.live || st.busy && st.seqStage != SeqStage.FRONT_COUNTDOWN) return
        when (st.seqStage) {
            SeqStage.BACK_READY -> {
                if (!photoAllowed()) return
                _ui.update { it.copy(seqStage = SeqStage.WORKING, busy = true) }
                sound.play(MediaActionSound.SHUTTER_CLICK)
                capture { bmp ->
                    if (bmp == null) { _ui.update { it.copy(seqStage = SeqStage.BACK_READY) }; fail(R.string.msg_capture_failed); return@capture }
                    seqBack = bmp
                    bindSequential(owner, front = true)
                    seqJob = viewModelScope.launch {
                        _ui.update { it.copy(seqStage = SeqStage.FRONT_COUNTDOWN, busy = false, seqCountdown = 3) }
                        for (n in 3 downTo 1) { _ui.update { it.copy(seqCountdown = n) }; delay(1000) }
                        takeFront()
                    }
                }
            }
            SeqStage.FRONT_COUNTDOWN -> { seqJob?.cancel(); viewModelScope.launch { takeFront() } }
            SeqStage.WORKING -> {}
        }
    }

    fun cancelSequential() {
        seqJob?.cancel(); seqBack?.recycle(); seqBack = null
        _ui.update { it.copy(seqStage = SeqStage.BACK_READY, busy = false) }
        lastOwner?.let { bindSequential(it, front = false) }
    }

    private fun takeFront() {
        _ui.update { it.copy(seqStage = SeqStage.WORKING, busy = true) }
        sound.play(MediaActionSound.SHUTTER_CLICK)
        capture { front ->
            val back = seqBack
            if (front == null || back == null) { fail(R.string.msg_capture_failed); resetSeq(); return@capture }
            viewModelScope.launch {
                val uri = withContext(Dispatchers.Default) {
                    val turn = _ui.value.turn
                    val land = turn != FrameTurn.NONE
                    val b2 = PhotoComposer.turn(back, turn); val f2 = PhotoComposer.turn(front, turn)
                    val (sw, sh) = VideoPresets.frameSize(SEQ_W, _ui.value.capture.aspect)
                    val out = PhotoComposer.compose(b2, f2, _ui.value.layout, sw, sh, prefs.mirrorSaved.value)
                    if (b2 !== back) b2.recycle(); if (f2 !== front) f2.recycle()
                    val u = MediaSaver.savePhoto(getApplication(), out)
                    out.recycle(); back.recycle(); front.recycle(); u
                }
                seqBack = null
                if (uri == null) fail(R.string.msg_save_failed) else saved(uri, false)
                resetSeq()
            }
        }
    }

    private fun resetSeq() {
        _ui.update { it.copy(seqStage = SeqStage.BACK_READY, busy = false) }
        lastOwner?.let { bindSequential(it, front = false) }
    }

    private fun capture(done: (Bitmap?) -> Unit) {
        val ic = imageCapture ?: return done(null)
        ic.takePicture(ContextCompat.getMainExecutor(getApplication()), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val bmp = runCatching {
                    val raw = image.toBitmap()
                    val r = image.imageInfo.rotationDegrees
                    if (r == 0) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, android.graphics.Matrix().apply { postRotate(r.toFloat()) }, true)
                }.getOrNull()
                image.close()
                done(bmp)
            }
            override fun onError(exception: ImageCaptureException) { done(null) }
        })
    }

    // ------------------------------------------------------------------------------------ results

    private fun saved(uri: Uri, video: Boolean) {
        if (!video && consumeFreeSave) { prefs.useFreeProSave(); consumeFreeSave = false }
        prefs.successCount = prefs.successCount + 1
        _ui.update { it.copy(busy = false, saved = uri, savedIsVideo = video) }
    }

    private fun fail(@StringRes res: Int, reason: String = "") {
        DeviceCaps.lastError = getApplication<Application>().getString(res) + (if (reason.isNotEmpty()) " ($reason)" else "")
        _ui.update { it.copy(busy = false, message = UiMessage(res)) }
    }

    override fun onCleared() {
        watchThermal(false)
        runCatching { if (_ui.value.recording) recorder?.stop() }
        runCatching { provider?.unbindAll() }
        comp?.release()
        sound.release()
    }

    companion object {
        const val WATCHDOG_MS = 2000
        const val PHOTO_W = 1080
        const val PHOTO_H = 1920
        const val SEQ_W = 1440
        const val SEQ_H = 2560
    }
}
