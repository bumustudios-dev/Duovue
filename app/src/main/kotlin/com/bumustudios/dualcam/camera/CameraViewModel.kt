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

/** Which camera pipeline feeds the screen: both cameras live, one camera with two shots (photo), or one camera (video). */
enum class Pipe { NONE, DUAL, TWO_SHOT, SINGLE }

/**
 * A saved picture or video as the result screen shows it. [relook]: both shots of a two-shot photo are still in memory, so
 * the layout can be changed. [version] changes when the file was written again. [first]: opened by itself after the first save.
 */
data class ResultInfo(val uri: Uri, val isVideo: Boolean, val relook: Boolean, val spec: LayoutSpec, val version: Int = 0, val first: Boolean = false)

/** What the sequential dual photo is doing. */
/**
 * BACK_READY: nothing taken yet. WORKING: a still is being taken. After the scene: FRONT_WAIT (the front camera is starting),
 * FRONT_COUNTDOWN (it runs, the countdown is on), FRONT_FAILED (it did not start or stopped: the scene is kept and the
 * person can try the front shot again or start over).
 */
enum class SeqStage { BACK_READY, FRONT_WAIT, FRONT_COUNTDOWN, WORKING, FRONT_FAILED }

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
    val pipe: Pipe = Pipe.NONE,
    /** Live dual is being started again after a failed start (an interruption, not a verdict on the phone). */
    val starting: Boolean = false,
    /** The camera is held by Android or another app (or stopped): one plain sentence is shown and it is started again by itself. */
    val waiting: Boolean = false,
    /** The second shot's scene is taken (kept while the front camera is started, counted down, or tried again). */
    val sceneKept: Boolean = false,
    /** "Try both cameras" is running. */
    val trialRunning: Boolean = false,
    /** The result screen, when open. */
    val result: ResultInfo? = null,
    /** The last save of this visit (the thumbnail opens it). */
    val lastItem: ResultInfo? = null,
    /** The thumbnail next to the shutter: the newest picture or video of the app. */
    val thumb: Bitmap? = null,
    val relooking: Boolean = false,
    /** The one quiet offer of "Try both cameras" (after the second saved picture, on a phone that may try). */
    val offerTrial: Boolean = false,
    /** Minutes of video that still fit on the phone, shown while recording; -1 = not known. */
    val minutesLeft: Int = -1,
    /** One-camera video on a phone with two cameras: after this take the front camera films the second one (two-take video). */
    val twoTake: Boolean = false,
    /** The layout a two-take video will get (the layout tray shows it while one camera fills the screen). */
    val videoLayout: LayoutSpec? = null,
    /** The first take is saved: the screen opens the second take with it, once. */
    val launchSecondTake: Uri? = null,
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

class CameraViewModel(app: Application) : AndroidViewModel(app), CameraHub.Client {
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
    private var facts: CameraFacts? = null
    /** What the probe found, before a passed trial lifts it. */
    private var probed: DualSupport = DualSupport.Checking
    private var trial = TrialRecord()
    private var direct: DirectDual? = null
    /** Failed starts of live dual in this visit, and how far the stream size was stepped down for the next try. */
    private var failures = 0
    private var stepDown = 0
    /** Live dual gave up for this visit; the next visit tries again. */
    private var twoShotsForNow = false
    private var retryJob: Job? = null
    /** Both shots of the last two-shot photo (front is null for a one-camera picture), kept for "Change the look". */
    private var pair: Pair<Bitmap, Bitmap?>? = null
    private var pairAspect = OutputAspect.PORTRAIT
    private var pairTurn = FrameTurn.NONE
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
        refreshLatest()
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
            if (_ui.value.support == DualSupport.Checking) {
                facts = withContext(Dispatchers.Default) { ConcurrentSupport.facts(getApplication()) }
                var found = withContext(Dispatchers.Default) { ConcurrentSupport.probe(getApplication()) }
                // CameraX keeps its own list and binds only pairs on it; a pair it does not know goes the direct way, if the person tries it
                if (found is DualSupport.Supported && runCatching { p.availableConcurrentCameraInfos.isEmpty() }.getOrDefault(true)) {
                    found = DualSupport.Unsupported(UnsupportedReason.NO_PAIR, canTry = Build.VERSION.SDK_INT >= 30)
                }
                probed = found
                val stored = prefs.trial
                trial = TrialPolicy.atStart(stored, Build.FINGERPRINT)
                if (trial != stored) prefs.trial = trial
                val support = TrialPolicy.effective(found, trial)
                _ui.update { it.copy(support = support) }
                DeviceCaps.liveDual = support is DualSupport.Supported
                DeviceCaps.reason = (support as? DualSupport.Unsupported)?.reason?.name
                streamFullHd = support is DualSupport.Supported && support.fullHd && !fullHdFailed
            }
            collectTwoTake()
            JoinRequest.pending?.let { (a, b) -> JoinRequest.pending = null; joinPhotos(a, b) }
            // a new visit: live dual is tried again, whatever happened last time
            failures = 0; stepDown = 0; twoShotsForNow = false
            val s = _ui.value.support
            if (prefs.trialRequested && Build.VERSION.SDK_INT >= 30 && s is DualSupport.Unsupported && s.canTry && !simulate()) runTrial()
            else { prefs.trialRequested = false; bindForSupport(owner) }
        }
    }

    private fun simulate() = BuildConfig.DEBUG && prefs.simulateDual.value

    /** Both cameras can run together right now (the phone can, and it has not failed in this visit), or the debug simulation is on. */
    private fun dualNow(): Boolean = simulate() || (_ui.value.support is DualSupport.Supported && !twoShotsForNow)

    private fun bindForSupport(owner: LifecycleOwner) {
        val s = _ui.value.support
        compositor.simulateDual = simulate()
        compositor.simulateSource = if (prefs.simulateFront) Cam.FRONT else Cam.BACK
        compositor.mirrorSaved = prefs.mirrorSaved.value
        restoreLayout()
        when {
            simulate() -> bindLive(owner, real = false)
            s is DualSupport.Supported && !twoShotsForNow -> if (s.direct && Build.VERSION.SDK_INT >= 30) bindDirect(forTrial = false) else bindLive(owner, real = true)
            _ui.value.mode == CaptureMode.VIDEO && (hasBack() || hasFront()) -> bindSingle(owner, singleCam)
            else -> bindTwoShot(owner, front = false)
        }
    }

    private fun hasBack() = facts?.backId != null
    private fun hasFront() = facts?.frontId != null
    private var singleCam = Cam.BACK

    /** One-camera video changes the layout to "one camera" without storing it; every other pipeline gets the person's layout back. */
    private fun restoreLayout() {
        val saved = layoutBeforeSingle ?: return
        layoutBeforeSingle = null
        _ui.update { it.copy(twoTake = false, videoLayout = null) }
        setLayout({ it.copy(mode = saved.mode, swapped = saved.swapped) }, persist = false)
    }
    private var layoutBeforeSingle: LayoutSpec? = null

    /**
     * Quick-switch video (phones without live dual): one camera feeds the compositor, shown full frame. Everything the
     * recorder and the Pro features do works the same; only the separate camera files need two cameras at once.
     */
    private fun bindSingle(owner: LifecycleOwner, cam0: Cam) {
        val p = provider ?: return
        val mine = layoutBeforeSingle ?: _ui.value.layout
        // With two cameras and a two-sided layout this is the first take of a two-take video: the scene, with the back camera.
        // With the "one camera" layout it is the switch-while-recording video of 2.0.
        val twoTake = hasBack() && hasFront() && mine.mode != LayoutMode.SINGLE
        val wanted = if (twoTake) Cam.BACK else cam0
        val cam = if (wanted == Cam.BACK && !hasBack()) Cam.FRONT else if (wanted == Cam.FRONT && !hasFront()) Cam.BACK else wanted
        singleCam = cam
        val gen = ++bindGeneration
        try {
            takeCameras(p)
            imageCapture = null
            cameras.clear(); previews.clear()
            compositor.simulateDual = false
            compositor.setStill(Cam.BACK, null)
            val camera = p.bindToLifecycle(owner, selector(cam), previewFor(cam))
            cameras[cam] = camera
            layoutBeforeSingle = mine
            setLayout({ it.copy(mode = LayoutMode.SINGLE, swapped = cam == Cam.FRONT, pipOverride = null) }, persist = false)
            _ui.update { it.copy(live = true, single = true, pipe = Pipe.SINGLE, twoTake = twoTake, videoLayout = mine, simulated = false, starting = false, hasFrames = it.recording, aeAfLocked = false, torchOn = false) }
            refreshCameraInfo()
            watchCamera(gen, listOf(singleCam), LivePolicy.FRONT_START_MS) {}
        } catch (t: Throwable) {
            cameraLost(gen)
        }
    }

    /**
     * The frame watchdog of every pipeline with one camera (two shots, the second shot, one-camera video) and, once it runs,
     * of live dual: [cams] must deliver a first frame within [startMs] ([onStarted] then runs once) and keep delivering.
     * A camera that Android or another app takes away simply stops delivering; without this the preview stood still on
     * its last frame with no word (2.0.2, and 3.0 before this fix).
     */
    private fun watchCamera(gen: Int, cams: List<Cam>, startMs: Int, onStarted: () -> Unit) {
        viewModelScope.launch {
            var waited = 0
            while (gen == bindGeneration && cams.any { compositor.framesFrom(it) == 0 }) {
                delay(100); waited += 100
                if (waited >= startMs || compositor.failed) { cameraLost(gen); return@launch }
            }
            if (gen != bindGeneration) return@launch
            lost = 0
            _ui.update { it.copy(hasFrames = true, waiting = false, starting = false) }
            onStarted()
            while (gen == bindGeneration) {
                delay(250)
                if (gen == bindGeneration && cams.any { compositor.frameAgeMs(it) > LivePolicy.STALL_MS }) {
                    if (_ui.value.pipe == Pipe.DUAL) liveFailed(gen, UnsupportedReason.WATCHDOG, busy = cams.all { compositor.frameAgeMs(it) > LivePolicy.STALL_MS })
                    else cameraLost(gen)
                    return@launch
                }
            }
        }
    }

    /**
     * A one-camera pipeline lost its camera or never got it. Nothing is said about the phone: one sentence on the screen,
     * and the camera is started again by itself (0.5 s, 1.5 s, then every 4 s) until it is back. A recording is stopped and
     * saved. In the second shot the scene that was taken is kept and the person is offered the front shot again.
     */
    private fun cameraLost(gen: Int) {
        main.post {
            if (gen != bindGeneration) return@post
            bindGeneration++
            if (_ui.value.recording) stopRecording()
            seqJob?.cancel(); shotJob?.cancel()
            runCatching { if (CameraHub.holds(this)) provider?.unbindAll() }
            cameras.clear(); previews.clear(); imageCapture = null
            DeviceCaps.lastError = "camera stopped (${_ui.value.pipe.name.lowercase()})"
            if (seqBack != null) {
                _ui.update { it.copy(seqStage = SeqStage.FRONT_FAILED, busy = false, hasFrames = false, waiting = false) }
                return@post
            }
            lost++
            _ui.update { it.copy(seqStage = SeqStage.BACK_READY, sceneKept = false, busy = false, hasFrames = false, waiting = true, countdown = 0) }
            countdownJob?.cancel()
            val owner = lastOwner ?: return@post
            val mine = bindGeneration
            retryJob?.cancel()
            retryJob = viewModelScope.launch { delay(LivePolicy.waitMs(lost)); if (mine == bindGeneration) bindForSupport(owner) }
        }
    }
    private var lost = 0
    private var shotJob: Job? = null

    /** Called when the screen comes back or a setting that changes the pipeline was toggled. */
    fun rebind(owner: LifecycleOwner) {
        lastOwner = owner
        if (provider == null || _ui.value.support == DualSupport.Checking) { start(owner); return }
        if (_ui.value.recording) return
        bindForSupport(owner)
    }

    /** Leaving the screen in the middle of the second shot: the scene shot is dropped, the next visit starts clean. */
    private fun dropSecondShot() {
        seqJob?.cancel(); shotJob?.cancel(); countdownJob?.cancel()
        seqBack?.recycle(); seqBack = null
        compositor.setStill(Cam.BACK, null)
        _ui.update { it.copy(seqStage = SeqStage.BACK_READY, sceneKept = false, busy = false, countdown = 0) }
    }

    fun unbind() {
        bindGeneration++
        if (_ui.value.recording) stopRecording()
        dropSecondShot()
        seqJob?.cancel(); retryJob?.cancel()
        closeDirect()
        if (CameraHub.holds(this)) { runCatching { provider?.unbindAll() }; CameraHub.drop(this) }
        imageCapture = null
        _ui.update { it.copy(live = false, hasFrames = false, starting = false, waiting = false, pipe = Pipe.NONE) }
    }

    /** Takes the cameras from whoever holds them (that screen unbinds first), then clears this screen's own old binding. */
    private fun takeCameras(p: ProcessCameraProvider) {
        CameraHub.take(this)
        closeDirect()
        p.unbindAll()
    }

    /** Another screen (Reaction) took the cameras: let go now. The screen binds again when it comes back ([ensureBound]). */
    override fun onCameraTaken() {
        bindGeneration++
        if (_ui.value.recording) stopRecording()
        dropSecondShot()
        seqJob?.cancel(); retryJob?.cancel()
        closeDirect()
        runCatching { provider?.unbindAll() }
        imageCapture = null
        _ui.update { it.copy(live = false, hasFrames = false, starting = false, pipe = Pipe.NONE) }
    }

    /** The screen is in front again: bind if the cameras were taken or lost meanwhile. */
    fun ensureBound(owner: LifecycleOwner) {
        lastOwner = owner
        if (_ui.value.recording || _ui.value.support == DualSupport.Checking || _ui.value.starting || _ui.value.waiting || _ui.value.trialRunning || _ui.value.seqStage == SeqStage.FRONT_FAILED) return
        val ic = imageCapture
        val p = provider
        val bound = CameraHub.holds(this) && (direct != null || (p != null && (previews.values.any { runCatching { p.isBound(it) }.getOrDefault(false) } || (ic != null && runCatching { p.isBound(ic) }.getOrDefault(false)))))
        if (!bound) rebind(owner)
    }

    // ------------------------------------------------------------------------------------ live (GL) mode

    private fun previewFor(cam: Cam): Preview {
        val size = LivePolicy.streamFor(if (streamFullHd) 1920 to 1080 else 1280 to 720, ConcurrentSupport.LADDER.map { it.width to it.height }, stepDown).let { Size(it.first, it.second) }
        val sel = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(ResolutionStrategy(size, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
            .build()
        val builder = Preview.Builder().setResolutionSelector(sel).setTargetRotation(Surface.ROTATION_0)
        val c = _ui.value.capture
        if (c.quality.fps == 60 && _ui.value.fps60Available) builder.setTargetFrameRate(android.util.Range(60, 60))
        if (cam == Cam.BACK && c.autoFaces) FaceDetection.attach(builder) { faces, crop -> onFaces(cam, faces, crop) }
        compositor.expectFrames(cam)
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
            takeCameras(p)
            imageCapture = null
            cameras.clear(); previews.clear()
            compositor.setStill(Cam.BACK, null)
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
            _ui.update { it.copy(live = true, single = false, pipe = Pipe.DUAL, simulated = !real, hasFrames = false, aeAfLocked = false, torchOn = false) }
            refreshCameraInfo()
            watchFrames(gen, real)
            observeErrors(camera, owner, gen)
        } catch (t: Throwable) {
            liveFailed(gen, UnsupportedReason.OPEN_FAILED, busy = false)
        }
    }

    /**
     * Live dual on a phone that passed "Try both cameras": both cameras through Camera2 ([DirectDual]). [forTrial] is the
     * trial itself, which has its own stricter check ([watchTrial]) and its own ending.
     */
    @androidx.annotation.RequiresApi(30)
    private fun bindDirect(forTrial: Boolean) {
        val p = provider ?: return
        val gen = ++bindGeneration
        takeCameras(p)
        imageCapture = null
        cameras.clear(); previews.clear()
        compositor.simulateDual = false
        compositor.setStill(Cam.BACK, null)
        val d = DirectDual(getApplication(), compositor) { busy ->
            main.post { if (gen == bindGeneration) { if (forTrial) trialDone(false) else liveFailed(gen, UnsupportedReason.OPEN_FAILED, busy) } }
        }
        compositor.expectFrames(Cam.BACK); compositor.expectFrames(Cam.FRONT)
        direct = d
        d.open(LivePolicy.streamFor(null, d.commonSizes().map { it.width to it.height }, stepDown).let { Size(it.first, it.second) })
        _ui.update { it.copy(live = true, single = false, pipe = Pipe.DUAL, simulated = false, hasFrames = false, aeAfLocked = false, torchOn = false) }
        refreshCameraInfo()
        if (forTrial) watchTrial(gen) else watchFrames(gen, real = true)
    }

    @android.annotation.SuppressLint("NewApi")   // [direct] is only ever made on Android 11 and newer (bindDirect)
    private fun closeDirect() { direct?.close(); direct = null }

    /** The black-frame watchdog: after binding, both cameras must have delivered frames in time; else the start counts as failed. */
    private fun watchFrames(gen: Int, real: Boolean) {
        viewModelScope.launch {
            var waited = 0
            while (gen == bindGeneration && waited < WATCHDOG_MS) {
                delay(100); waited += 100
                if (compositor.failed) break
                val ok = if (real) compositor.framesFrom(Cam.BACK) > 0 && compositor.framesFrom(Cam.FRONT) > 0 else compositor.framesFrom(compositor.simulateSource) > 0
                if (ok) {
                    failures = 0
                    _ui.update { it.copy(hasFrames = true, starting = false, waiting = false) }
                    watchCamera(gen, if (real) listOf(Cam.BACK, Cam.FRONT) else listOf(compositor.simulateSource), LivePolicy.FRONT_START_MS) {}
                    if (real && direct != null) noteDirectUse(started = true)
                    refreshCameraInfo()
                    if (real && streamFullHd && direct == null) watchFrameRate(gen)
                    if (real && direct == null && _ui.value.capture.quality.fps == 60 && _ui.value.fps60Available) check60(gen)
                    return@launch
                }
            }
            if (gen == bindGeneration) liveFailed(gen, UnsupportedReason.WATCHDOG, busy = false)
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
                    androidx.camera.core.CameraState.ERROR_MAX_CAMERAS_IN_USE, androidx.camera.core.CameraState.ERROR_CAMERA_IN_USE,
                    androidx.camera.core.CameraState.ERROR_CAMERA_DISABLED, androidx.camera.core.CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED ->
                        liveFailed(gen, UnsupportedReason.OPEN_FAILED, busy = true)
                    androidx.camera.core.CameraState.ERROR_OTHER_RECOVERABLE_ERROR, androidx.camera.core.CameraState.ERROR_STREAM_CONFIG -> {}
                    else -> liveFailed(gen, UnsupportedReason.OPEN_FAILED, busy = false)
                }
            }
        }
    }

    /**
     * Live dual did not start, or stopped. This is an interruption, not a verdict: the phone's support is left as it is.
     * The start is tried again ([LivePolicy]); after the last try the screen works with two shots until the next visit.
     * 2.0 wrote "unsupported" for the whole process here, after one busy camera or a slow first frame.
     */
    private fun liveFailed(gen: Int, reason: UnsupportedReason, busy: Boolean) {
        main.post {
            if (gen != bindGeneration) return@post
            bindGeneration++
            if (_ui.value.recording) stopRecording()
            closeDirect()
            runCatching { provider?.unbindAll() }
            cameras.clear(); previews.clear()
            failures++
            DeviceCaps.lastError = "live dual start $failures: ${reason.name}${if (busy) " (busy)" else ""}"
            val owner = lastOwner
            when (val next = LivePolicy.afterFailure(failures, busy)) {
                is LivePolicy.Next.Retry -> {
                    if (next.smaller) stepDown++
                    _ui.update { it.copy(live = false, hasFrames = false, starting = true, waiting = busy, pipe = Pipe.NONE) }
                    retryJob?.cancel()
                    val mine = bindGeneration
                    retryJob = viewModelScope.launch { delay(next.delayMs); if (mine == bindGeneration && owner != null) bindForSupport(owner) }
                }
                LivePolicy.Next.TwoShotsForNow -> {
                    twoShotsForNow = true
                    if ((_ui.value.support as? DualSupport.Supported)?.direct == true) noteDirectUse(started = false)
                    _ui.update { it.copy(live = false, single = false, hasFrames = false, starting = false, waiting = false, pipe = Pipe.NONE, mode = CaptureMode.PHOTO, message = UiMessage(R.string.msg_live_paused)) }
                    if (owner != null) bindForSupport(owner)
                }
            }
        }
    }

    /** Bookkeeping for a passed trial: three visits in a row without a start take the phone back to two shots (the button stays). */
    private fun noteDirectUse(started: Boolean) {
        val next = TrialPolicy.afterUse(trial, started)
        if (next == trial) return
        trial = next; prefs.trial = next
        if (!TrialPolicy.live(next)) {
            val s = TrialPolicy.effective(probed, next)
            _ui.update { it.copy(support = s) }
            DeviceCaps.liveDual = false; DeviceCaps.reason = (s as? DualSupport.Unsupported)?.reason?.name
        }
    }

    // ------------------------------------------------------------------------------------ "Try both cameras"

    /**
     * The trial the person asked for on the This phone screen. The mark is on disk before a camera is opened; a process
     * that dies here finds it at the next start and does not repeat the trial by itself ([TrialPolicy.atStart]).
     */
    @androidx.annotation.RequiresApi(30)
    private fun runTrial() {
        prefs.trialRequested = false
        trial = TrialRecord(TrialState.RUNNING, Build.FINGERPRINT); prefs.trial = trial
        restoreLayout()
        setLayout({ it.copy(mode = if (it.mode == LayoutMode.SINGLE) LayoutMode.PIP else it.mode) }, persist = false)
        _ui.update { it.copy(trialRunning = true, mode = CaptureMode.PHOTO, message = null) }
        bindDirect(forTrial = true)
    }

    /** Passed when both cameras hold [TrialPolicy.MIN_FPS] for [TrialPolicy.HOLD_MS] within [TrialPolicy.LIMIT_MS]. */
    private fun watchTrial(gen: Int) {
        viewModelScope.launch {
            var waited = 0; var good = 0
            while (gen == bindGeneration && waited < TrialPolicy.LIMIT_MS) {
                delay(250); waited += 250
                if (compositor.framesFrom(Cam.BACK) > 0 && compositor.framesFrom(Cam.FRONT) > 0) _ui.update { it.copy(hasFrames = true) }
                val fps = minOf(compositor.cameraFps(Cam.BACK), compositor.cameraFps(Cam.FRONT))
                good = if (fps >= TrialPolicy.MIN_FPS) good + 250 else 0
                if (good >= TrialPolicy.HOLD_MS) { trialDone(true); return@launch }
            }
            if (gen == bindGeneration) trialDone(false)
        }
    }

    private fun trialDone(ok: Boolean) {
        if (!_ui.value.trialRunning) return
        trial = TrialRecord(if (ok) TrialState.OK else TrialState.FAILED, Build.FINGERPRINT); prefs.trial = trial
        val support = TrialPolicy.effective(probed, trial)
        DeviceCaps.liveDual = support is DualSupport.Supported
        DeviceCaps.reason = (support as? DualSupport.Unsupported)?.reason?.name
        _ui.update { it.copy(trialRunning = false, support = support, message = UiMessage(if (ok) R.string.msg_trial_ok else R.string.msg_trial_failed)) }
        if (ok) { failures = 0; _ui.update { it.copy(hasFrames = true) }; refreshCameraInfo(); watchCamera(bindGeneration, listOf(Cam.BACK, Cam.FRONT), LivePolicy.FRONT_START_MS) {} }
        else { bindGeneration++; closeDirect(); lastOwner?.let { bindForSupport(it) } }
    }

    // ------------------------------------------------------------------------------------ layout controls

    fun setLayout(transform: (LayoutSpec) -> LayoutSpec, persist: Boolean = true) {
        _ui.update { st -> st.copy(layout = transform(st.layout)) }
        val l = _ui.value.layout
        compositor.layout = l
        if (persist) { prefs.layoutMode = l.mode.name; prefs.pipCorner = l.pipCorner.name; prefs.pipShape = l.pipShape.name; prefs.pipFraction = l.pipFraction }
    }

    fun swap() {
        if (_ui.value.single) { if (!_ui.value.twoTake) lastOwner?.let { bindSingle(it, if (singleCam == Cam.BACK) Cam.FRONT else Cam.BACK) }; return }
        setLayout({ it.copy(swapped = !it.swapped) }, persist = false)
        // two shots with the "one camera" layout: the other camera is the picture now
        if (_ui.value.pipe == Pipe.TWO_SHOT && _ui.value.layout.mode == LayoutMode.SINGLE && _ui.value.seqStage == SeqStage.BACK_READY) lastOwner?.let { bindTwoShot(it, front = false) }
        else refreshCameraInfo()
    }

    /** A layout from the layout tray. With two shots, going to or from "one camera" changes which camera is bound. */
    fun chooseLayout(mode: LayoutMode, shape: PipShape? = null) {
        if (_ui.value.pipe == Pipe.SINGLE) {
            if (_ui.value.recording) return
            val base = layoutBeforeSingle ?: _ui.value.layout
            val next = base.copy(mode = mode, pipShape = shape ?: base.pipShape, swapped = false)
            layoutBeforeSingle = next
            prefs.layoutMode = next.mode.name; prefs.pipShape = next.pipShape.name
            lastOwner?.let { bindSingle(it, singleCam) }
            return
        }
        val before = _ui.value.layout.mode
        setLayout({ it.copy(mode = mode, pipShape = shape ?: it.pipShape) })
        if (_ui.value.pipe == Pipe.TWO_SHOT && (before == LayoutMode.SINGLE) != (mode == LayoutMode.SINGLE) && _ui.value.seqStage == SeqStage.BACK_READY) lastOwner?.let { bindTwoShot(it, front = false) }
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

    /** The camera that fills the frame: the back one unless swapped (or the only one in a simulation, two shots or one-camera video). */
    private fun mainCam(): Cam {
        if (direct != null) return if (_ui.value.layout.swapped) Cam.FRONT else Cam.BACK
        if (cameras.size == 1) return cameras.keys.first()
        return if (_ui.value.layout.swapped) Cam.FRONT else Cam.BACK
    }

    @android.annotation.SuppressLint("NewApi")   // [direct] is only ever made on Android 11 and newer (bindDirect)
    private fun refreshCameraInfo() {
        val d = direct
        if (d != null) {
            // the direct path offers what it can really do: zoom within the concurrent limit, the torch, tap to focus where the lens can
            val (lo, hi) = d.zoomRange(mainCam())
            _ui.update { it.copy(zoom = d.zoom(mainCam()), minZoom = lo, maxZoom = hi, torchAvailable = d.hasTorch, faceDetectAvailable = false, fps60Available = false) }
            return
        }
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
    @android.annotation.SuppressLint("NewApi")   // [direct] is only ever made on Android 11 and newer (bindDirect)
    fun zoomBy(factor: Float) {
        val d = direct
        if (d != null) {
            val cam = mainCam()
            val (lo, hi) = d.zoomRange(cam)
            val next = (d.zoom(cam) * factor).coerceIn(lo, hi)
            d.setZoom(cam, next)
            _ui.update { it.copy(zoom = next, minZoom = lo, maxZoom = hi) }
            return
        }
        val cam = cameras[mainCam()] ?: return
        val z = cam.cameraInfo.zoomState.value ?: return
        val next = (z.zoomRatio * factor).coerceIn(z.minZoomRatio, z.maxZoomRatio)
        cam.cameraControl.setZoomRatio(next)
        _ui.update { it.copy(zoom = next, minZoom = z.minZoomRatio, maxZoom = z.maxZoomRatio) }
    }

    @android.annotation.SuppressLint("NewApi")   // [direct] is only ever made on Android 11 and newer (bindDirect)
    fun setTorch(on: Boolean) {
        val d = direct
        if (d != null) { if (d.hasTorch) { d.setTorch(on); _ui.update { it.copy(torchOn = on) } }; return }
        val cam = cameras[Cam.BACK] ?: cameras.values.firstOrNull { it.cameraInfo.hasFlashUnit() } ?: return
        if (!cam.cameraInfo.hasFlashUnit()) return
        cam.cameraControl.enableTorch(on)
        _ui.update { it.copy(torchOn = on) }
    }

    /**
     * Tap to focus and expose at a point of the preview box (normalised, y down); [lock] (long press) keeps focus and
     * exposure there until the next tap. The point is mapped through the layout to the camera under it. A window that shows
     * a still picture (two shots, after the first shot) has no camera to focus.
     */
    @android.annotation.SuppressLint("NewApi")   // [direct] is only ever made on Android 11 and newer (bindDirect)
    fun focusLive(x: Float, y: Float, lock: Boolean) {
        val st = _ui.value
        val (fx, fy) = LayoutMath.screenToFrame(x, y, st.turn)
        val (fw, fh) = frameSize(st.capture.aspect)
        val slot = LayoutMath.camAt(st.layout, fx, fy, fw, fh) ?: return
        val d = direct
        val cam = if (d == null && cameras.size == 1) cameras.keys.first() else slot.cam
        if (st.pipe == Pipe.TWO_SHOT && slot.cam != cam) return
        val u = (fx - slot.rect.l) / slot.rect.w
        val v = 1f - (fy - slot.rect.t) / slot.rect.h
        val (bx, by) = compositor.bufferPoint(slot.cam, u, v, slot.rect.w * fw / (slot.rect.h * fh), slot.cam == Cam.FRONT, st.turn)
        if (d != null) {
            if (!d.canFocus(cam)) return
            d.focus(cam, bx, by, lock)
            showFocus(x to y, lock)
            return
        }
        val preview = previews[cam] ?: return
        val point = meteringPoint(preview, bx, by) ?: return
        val camera = cameras[cam] ?: return
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
            .apply { if (lock) disableAutoCancel() else setAutoCancelDuration(5, TimeUnit.SECONDS) }
            .build()
        runCatching { camera.cameraControl.startFocusAndMetering(action) }
        showFocus(x to y, lock)
    }

    private fun showFocus(at: Pair<Float, Float>, lock: Boolean) {
        _ui.update { it.copy(focusAt = at, aeAfLocked = lock) }
        viewModelScope.launch { delay(1200); _ui.update { s -> if (s.focusAt == at) s.copy(focusAt = null) else s } }
    }

    @android.annotation.SuppressLint("NewApi")   // [direct] is only ever made on Android 11 and newer (bindDirect)
    fun unlockFocus() {
        direct?.cancelFocus()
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
        if (st.mode == CaptureMode.PHOTO && st.seqStage == SeqStage.BACK_READY && Storage.freeBytes() < StorageMath.PHOTO_BYTES) { _ui.update { it.copy(message = UiMessage(R.string.msg_storage_full)) }; return }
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
        // Without live dual, photo is two shots and video is one camera at a time: different bindings.
        if (!dualNow()) {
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
        // a full phone must never cost a recording: none is started that could not be finished
        val room = StorageMath.room(Storage.freeBytes())
        if (room == StorageMath.Room.FULL) { _ui.update { it.copy(message = UiMessage(R.string.msg_storage_full)) }; return }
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
            val bps = StorageMath.bitsPerSecond((listOfNotNull(plan.composite) + plan.cameras.values).map { (VideoPresets.bitrateFor(it.w, it.h) * plan.quality.bitrate.factor).toInt() }, rec.hasAudio)
            val twoTake = st.single && st.twoTake && !withoutPro
            _ui.update { it.copy(recording = true, busy = false, elapsedMs = 0, noAudio = plan.audio != null && !rec.hasAudio, recordingFiles = files, minutesLeft = StorageMath.minutesLeft(Storage.freeBytes(), bps),
                message = notice?.let { n -> UiMessage(n) } ?: if (room == StorageMath.Room.LOW) UiMessage(R.string.msg_storage_low) else it.message) }
            watchThermal(true)
            timerJob = launch {
                var n = 0
                while (true) {
                    delay(250)
                    val ms = (System.nanoTime() - rec.startedAtNs) / 1_000_000
                    _ui.update { it.copy(elapsedMs = ms, timelapseOutMs = if (c.timelapse != Timelapse.OFF) rec.timelapseFrames * TimelapseClock.FRAME_US / 1000 else 0) }
                    // every two seconds: the room that is left; when it runs out the recording is stopped and saved
                    if (++n % 8 == 0) {
                        val free = Storage.freeBytes()
                        if (StorageMath.room(free) == StorageMath.Room.FULL) { stopRecording(); _ui.update { it.copy(message = UiMessage(R.string.msg_storage_stopped)) }; break }
                        _ui.update { it.copy(minutesLeft = StorageMath.minutesLeft(free, bps)) }
                    }
                    // the first take of a two-take video has a length limit; the second take is as long
                    if (twoTake && ms >= TwoTake.MAX_MS) { stopRecording(); break }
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

    fun secondTakeLaunched() = _ui.update { it.copy(launchSecondTake = null) }

    /** Back from the second take: the joined video (or, if it was not made, the first take) counts as the save. */
    private fun collectTwoTake() {
        val first = TwoTake.firstTake ?: return
        val done = TwoTake.result
        TwoTake.firstTake = null; TwoTake.result = null
        if (done != null) prefs.twoTakeDone = true else _ui.update { it.copy(message = UiMessage(R.string.take_kept)) }
        saved(done ?: first, true)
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
            val st = _ui.value
            if (st.pipe == Pipe.SINGLE && st.twoTake && r.error == null && !st.waiting) {
                // two-take video: the scene is filmed; it now plays while the front camera films the person
                TwoTake.firstTake = uri; TwoTake.result = null
                _ui.update { it.copy(busy = false, launchSecondTake = uri) }
            } else saved(uri, true)
            applyTurn()
        }
    }

    // ------------------------------------------------------------------------------------ two shots (phones without live dual)

    /**
     * One camera through the same compositor as live dual, with a still capture next to the preview. The first shot is the
     * back camera; it then stays in its window as a still while the front camera runs live in the other window, so the
     * person sees the picture as it will be saved. With the "one camera" layout the single shot is the picture.
     */
    /** When the camera of the two-shot path was last asked to start (its opening is not instant). */
    private var twoShotBoundAt = 0L

    private fun bindTwoShot(owner: LifecycleOwner, front: Boolean, onStarted: () -> Unit = {}) {
        val p = provider ?: return
        val gen = ++bindGeneration
        twoShotBoundAt = android.os.SystemClock.elapsedRealtime()
        val wanted = if (front) Cam.FRONT else if (_ui.value.layout.mode == LayoutMode.SINGLE && _ui.value.layout.swapped) Cam.FRONT else Cam.BACK
        val cam = if (wanted == Cam.BACK && !hasBack()) Cam.FRONT else if (wanted == Cam.FRONT && !hasFront()) Cam.BACK else wanted
        try {
            takeCameras(p)
            cameras.clear(); previews.clear()
            compositor.simulateDual = false
            if (!front) compositor.setStill(Cam.BACK, null)
            val preview = previewFor(cam)
            // The still has the preview's shape (16:9 from the sensor) and one view port with it, so the picture that is
            // saved shows the field that was on the screen. A 4:3 still was visibly wider than the preview.
            val still = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(ResolutionStrategy(Size(2560, 1440), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                .build()
            // CameraX does not mirror a still (its builder refuses a mirror mode); "Mirror the front camera in saved files" decides, in composePair
            val capture = ImageCapture.Builder().setTargetRotation(Surface.ROTATION_0).setResolutionSelector(still).setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
            imageCapture = capture
            val group = UseCaseGroup.Builder().addUseCase(preview).addUseCase(capture)
                .setViewPort(androidx.camera.core.ViewPort.Builder(android.util.Rational(9, 16), Surface.ROTATION_0).setScaleType(androidx.camera.core.ViewPort.FILL_CENTER).build())
                .build()
            cameras[cam] = p.bindToLifecycle(owner, selector(cam), group)
            _ui.update { it.copy(live = false, single = false, pipe = Pipe.TWO_SHOT, simulated = false, starting = false, seqFront = front, hasFrames = false, aeAfLocked = false, torchOn = false) }
            refreshCameraInfo()
            watchCamera(gen, listOf(cam), LivePolicy.FRONT_START_MS, onStarted)
        } catch (t: Throwable) {
            if (BuildConfig.DEBUG) android.util.Log.w("Duovue", "two shots: bind failed", t)
            imageCapture = null
            cameraLost(gen)
        }
    }

    /** Does the picture need the second shot? Not with one camera, and not with the "one camera" layout. */
    private fun needsSecondShot(): Boolean = hasBack() && hasFront() && _ui.value.layout.mode != LayoutMode.SINGLE

    /**
     * The shutter with two shots: the scene now, then the front camera after a short countdown (or a second tap). When the
     * front camera did not start, the same button tries it again; the scene stays.
     */
    fun sequentialShutter() {
        val owner = lastOwner ?: return
        val st = _ui.value
        if (st.live) return
        when (st.seqStage) {
            SeqStage.BACK_READY -> {
                if (st.busy || !photoAllowed()) return
                _ui.update { it.copy(seqStage = SeqStage.WORKING, busy = true) }
                sound.play(MediaActionSound.SHUTTER_CLICK)
                capture(owner) { bmp ->
                    if (_ui.value.seqStage != SeqStage.WORKING) { bmp?.recycle(); return@capture }   // the camera was lost meanwhile
                    if (bmp == null) { _ui.update { it.copy(seqStage = SeqStage.BACK_READY) }; fail(R.string.msg_capture_failed); return@capture }
                    if (!needsSecondShot()) { finishTwoShot(bmp, null); return@capture }
                    seqBack = bmp
                    compositor.setStill(Cam.BACK, bmp)
                    startFront(owner)
                }
            }
            SeqStage.FRONT_COUNTDOWN -> { seqJob?.cancel(); takeFront() }
            SeqStage.FRONT_FAILED -> startFront(owner)
            SeqStage.FRONT_WAIT, SeqStage.WORKING -> {}
        }
    }

    /** The second shot: the front camera is started, and only when its frames arrive does the countdown begin. */
    private fun startFront(owner: LifecycleOwner) {
        if (seqBack == null) return
        _ui.update { it.copy(seqStage = SeqStage.FRONT_WAIT, sceneKept = true, busy = false, seqCountdown = SEQ_COUNTDOWN) }
        bindTwoShot(owner, front = true) {
            seqJob?.cancel()
            seqJob = viewModelScope.launch {
                _ui.update { it.copy(seqStage = SeqStage.FRONT_COUNTDOWN, busy = false, seqCountdown = SEQ_COUNTDOWN) }
                for (n in SEQ_COUNTDOWN downTo 1) { _ui.update { it.copy(seqCountdown = n) }; delay(1000) }
                takeFront()
            }
        }
    }

    /** "Start again": always there during the second shot. The scene shot is dropped and the back camera comes back. */
    fun cancelSequential() {
        seqJob?.cancel(); shotJob?.cancel(); seqBack?.recycle(); seqBack = null
        compositor.setStill(Cam.BACK, null)
        _ui.update { it.copy(seqStage = SeqStage.BACK_READY, sceneKept = false, busy = false) }
        lastOwner?.let { bindTwoShot(it, front = false) }
    }

    private fun takeFront() {
        val owner = lastOwner ?: return
        if (_ui.value.seqStage != SeqStage.FRONT_COUNTDOWN) return
        _ui.update { it.copy(seqStage = SeqStage.WORKING, busy = true) }
        sound.play(MediaActionSound.SHUTTER_CLICK)
        // a still that does not come back within the limit counts as a failed front shot: the scene is kept
        val gen = bindGeneration
        shotJob?.cancel()
        shotJob = viewModelScope.launch { delay(LivePolicy.SHOT_LIMIT_MS); if (_ui.value.seqStage == SeqStage.WORKING && seqBack != null) cameraLost(gen) }
        capture(owner) { front ->
            shotJob?.cancel()
            val back = seqBack
            if (_ui.value.seqStage != SeqStage.WORKING || back == null) { front?.recycle(); return@capture }
            if (front == null) { cameraLost(bindGeneration); return@capture }
            seqBack = null
            finishTwoShot(back, front)
        }
    }

    /** Joins the shots in the chosen layout, saves the picture and keeps both shots for "Change the look". */
    private fun finishTwoShot(back: Bitmap, front: Bitmap?) {
        viewModelScope.launch {
            val spec = _ui.value.layout.copy(pipOverride = null)
            val aspect = _ui.value.capture.aspect
            val turn = _ui.value.turn
            val uri = withContext(Dispatchers.Default) {
                val out = composePair(back, front, spec, aspect, turn)
                MediaSaver.savePhoto(getApplication(), out).also { out.recycle() }
            }
            if (uri == null) { back.recycle(); front?.recycle(); fail(R.string.msg_save_failed) }
            else {
                pair?.let { (b, f) -> b.recycle(); f?.recycle() }
                pair = back to front
                pairAspect = aspect; pairTurn = turn
                saved(uri, false, relook = front != null, spec = spec)
            }
            resetSeq()
        }
    }

    /**
     * The two stills in the layout. The front still is the true picture (as the lens saw it); "Mirror the front camera in
     * saved files" flips it, the same rule as in live dual, where the compositor draws the saved frame.
     */
    private fun composePair(back: Bitmap, front: Bitmap?, spec: LayoutSpec, aspect: OutputAspect, turn: FrameTurn): Bitmap {
        val b2 = PhotoComposer.turn(back, turn); val f2 = if (front != null) PhotoComposer.turn(front, turn) else b2
        val (sw, sh) = VideoPresets.frameSize(SEQ_W, aspect)
        val out = PhotoComposer.compose(b2, f2, if (front == null) spec.copy(mode = LayoutMode.SINGLE, swapped = false) else spec, sw, sh, prefs.mirrorSaved.value)
        if (b2 !== back) b2.recycle(); if (f2 !== front && f2 !== b2) f2.recycle()
        return out
    }

    private fun resetSeq() {
        compositor.setStill(Cam.BACK, null)
        _ui.update { it.copy(seqStage = SeqStage.BACK_READY, sceneKept = false, busy = false) }
        if (_ui.value.pipe == Pipe.TWO_SHOT || _ui.value.pipe == Pipe.NONE) lastOwner?.let { bindTwoShot(it, front = false) }
    }

    /**
     * One still from the bound camera: upright, cut to the field the preview shows (the view port), never mirrored, and at
     * most [MAX_SHOT] pixels on its long side (two of them are kept in memory). A capture that finds its use case unbound
     * (the cameras were taken meanwhile) binds again and tries once more.
     */
    private fun capture(owner: LifecycleOwner, retry: Boolean = true, done: (Bitmap?) -> Unit) {
        val ic = imageCapture
        val p = provider
        if (ic == null || p == null || !CameraHub.holds(this) || !runCatching { p.isBound(ic) }.getOrDefault(false)) {
            if (!retry) return done(null)
            bindTwoShot(owner, _ui.value.seqFront) { capture(owner, retry = false, done = done) }
            return
        }
        ic.takePicture(ContextCompat.getMainExecutor(getApplication()), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val bmp = runCatching { Stills.upright(image.toBitmap(), image.cropRect, image.imageInfo.rotationDegrees, MAX_SHOT) }.getOrNull()
                image.close()
                done(bmp)
            }
            override fun onError(exception: ImageCaptureException) {
                if (retry) bindTwoShot(owner, _ui.value.seqFront) { capture(owner, retry = false, done = done) }
                else done(null)
            }
        })
    }

    // ------------------------------------------------------------------------------------ results

    private fun saved(uri: Uri, video: Boolean, relook: Boolean = false, spec: LayoutSpec = _ui.value.layout) {
        if (!video && consumeFreeSave) { prefs.useFreeProSave(); consumeFreeSave = false }
        prefs.successCount = prefs.successCount + 1
        if (!relook) { pair?.let { (b, f) -> b.recycle(); f?.recycle() }; pair = null }
        val info = ResultInfo(uri, video, relook, spec)
        // The result opens by itself once, after the very first save. After that only the thumbnail changes, so shooting stays fast.
        val first = !prefs.firstResultShown
        if (first) prefs.firstResultShown = true
        // once, after the second save, on a phone that does not list the pair and has never tried: the quiet offer
        val s = _ui.value.support
        val offer = !first && !prefs.trialOfferDone && Build.VERSION.SDK_INT >= 30 && s is DualSupport.Unsupported && s.canTry && trial.state == TrialState.NONE && prefs.successCount >= 2 && !simulate()
        _ui.update { it.copy(busy = false, saved = uri, savedIsVideo = video, lastItem = info, result = if (first) info.copy(first = true) else it.result, offerTrial = it.offerTrial || offer) }
        loadThumb(info)
        com.bumustudios.dualcam.days.DayWidget.refresh(getApplication())
    }

    private fun loadThumb(info: ResultInfo) {
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.IO) { Thumbs.load(getApplication(), info.uri, info.isVideo, 256) }
            _ui.update { if (it.lastItem?.uri == info.uri) it.copy(thumb = bmp) else it }
        }
    }

    /** The answer to the offer. Either answer ends it for good; the button on the This phone screen stays. */
    fun answerTrialOffer(tryIt: Boolean) {
        prefs.trialOfferDone = true
        _ui.update { it.copy(offerTrial = false) }
        val s = _ui.value.support
        if (!tryIt || Build.VERSION.SDK_INT < 30 || s !is DualSupport.Unsupported || !s.canTry) return
        // the offer comes right after a save, while the camera may still be on its way back to the first shot: wait for it
        viewModelScope.launch {
            var waited = 0
            // ... and until that camera has really opened: opening both directly while it is still on its way loses them again
            fun settled() = !_ui.value.recording && !_ui.value.busy && _ui.value.seqStage == SeqStage.BACK_READY && _ui.value.hasFrames &&
                android.os.SystemClock.elapsedRealtime() - twoShotBoundAt > 1500
            while (waited < 8000 && !settled()) { delay(100); waited += 100 }
            val now = _ui.value
            if (Build.VERSION.SDK_INT >= 30 && !now.recording && !now.trialRunning && now.seqStage == SeqStage.BACK_READY && now.pipe == Pipe.TWO_SHOT) runTrial()
            else if (BuildConfig.DEBUG) android.util.Log.d("Duovue", "trial after the offer not started: stage=${now.seqStage} pipe=${now.pipe} busy=${now.busy}")
        }
    }

    /** A tap on the thumbnail: the result of the last save, if there is one from this visit. */
    fun openResult(): Boolean {
        val last = _ui.value.lastItem ?: return false
        _ui.update { it.copy(result = last) }
        return true
    }

    fun closeResult() = _ui.update { it.copy(result = null) }

    /** "Change the look" on the result of a two-shot photo: the same two shots in another layout, written over the same file. */
    fun relook(change: (LayoutSpec) -> LayoutSpec) {
        val r = _ui.value.result ?: return
        val (back, front) = pair ?: return
        if (!r.relook || _ui.value.relooking) return
        val spec = change(r.spec).copy(pipOverride = null)
        if (spec == r.spec) return
        _ui.update { it.copy(relooking = true) }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.Default) {
                val out = composePair(back, front, spec, pairAspect, pairTurn)
                MediaSaver.overwritePhoto(getApplication(), r.uri, out).also { out.recycle() }
            }
            val info = r.copy(spec = spec, version = r.version + 1)
            _ui.update { it.copy(relooking = false, result = if (ok) info else it.result, lastItem = if (ok && it.lastItem?.uri == r.uri) info else it.lastItem, message = if (ok) it.message else UiMessage(R.string.msg_save_failed)) }
            if (ok) loadThumb(info)
        }
    }

    /**
     * "Join 2 photos": two pictures the person chose with the system's photo picker become a two-sided picture, the first
     * as the big one. No camera and no permission are needed, so it also gives older pictures a use. The result opens with
     * "Change the look", like a two-shot photo.
     */
    fun joinPhotos(a: Uri, b: Uri) {
        if (_ui.value.busy) return
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            val spec = (layoutBeforeSingle ?: _ui.value.layout).let { if (it.mode == LayoutMode.SINGLE) it.copy(mode = LayoutMode.PIP) else it }.copy(pipOverride = null, swapped = false)
            val made = withContext(Dispatchers.IO) {
                val first = Stills.fromPicker(getApplication(), a, MAX_SHOT); val second = Stills.fromPicker(getApplication(), b, MAX_SHOT)
                if (first == null || second == null) { first?.recycle(); second?.recycle(); return@withContext null }
                val out = composePair(first, second, spec, OutputAspect.PORTRAIT, FrameTurn.NONE)
                val uri = MediaSaver.savePhoto(getApplication(), out).also { out.recycle() }
                if (uri == null) { first.recycle(); second.recycle(); null } else Triple(uri, first, second)
            }
            if (made == null) { fail(R.string.msg_join_failed); return@launch }
            pair?.let { (x, y) -> x.recycle(); y?.recycle() }
            pair = made.second to made.third
            pairAspect = OutputAspect.PORTRAIT; pairTurn = FrameTurn.NONE
            saved(made.first, false, relook = true, spec = spec)
            _ui.update { it.copy(result = it.lastItem) }
        }
    }

    /** Delete on the result screen. */
    fun deleteResult() {
        val r = _ui.value.result ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { getApplication<Application>().contentResolver.delete(r.uri, null, null) } }
            if (pair != null && r.relook) { pair?.let { (b, f) -> b.recycle(); f?.recycle() }; pair = null }
            _ui.update { it.copy(result = null, lastItem = if (it.lastItem?.uri == r.uri) null else it.lastItem, thumb = if (it.lastItem?.uri == r.uri) null else it.thumb) }
            refreshLatest()
        }
    }

    /** The newest picture or video of the app for the thumbnail next to the shutter (after a start, or a change in the gallery). */
    fun refreshLatest() {
        viewModelScope.launch {
            val newest = withContext(Dispatchers.IO) { MediaSaver.list(getApplication()).firstOrNull() }
            if (newest == null) { if (_ui.value.lastItem == null) _ui.update { it.copy(thumb = null) }; return@launch }
            if (_ui.value.lastItem?.uri == newest.uri) return@launch
            val bmp = withContext(Dispatchers.IO) { Thumbs.load(getApplication(), newest.uri, newest.isVideo, 256) }
            _ui.update { if (it.lastItem == null) it.copy(thumb = bmp) else it }
        }
    }

    private fun fail(@StringRes res: Int, reason: String = "") {
        DeviceCaps.lastError = getApplication<Application>().getString(res) + (if (reason.isNotEmpty()) " ($reason)" else "")
        _ui.update { it.copy(busy = false, message = UiMessage(res)) }
    }

    override fun onCleared() {
        watchThermal(false)
        runCatching { if (_ui.value.recording) recorder?.stop() }
        closeDirect()
        if (CameraHub.holds(this)) { runCatching { provider?.unbindAll() }; CameraHub.drop(this) }
        comp?.release()
        sound.release()
    }

    companion object {
        const val WATCHDOG_MS = LivePolicy.WATCHDOG_MS
        const val PHOTO_W = 1080
        const val PHOTO_H = 1920
        const val SEQ_W = 1440
        const val SEQ_H = 2560
        /** Seconds between the scene shot and the front shot. */
        const val SEQ_COUNTDOWN = 2
        /** Long side of a kept shot, in pixels. */
        const val MAX_SHOT = 2560
    }
}
