package com.bumustudios.dualcam.ui.camera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.OrientationEventListener
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Subject
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CropPortrait
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Grid3x3
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.billing.Pro
import com.bumustudios.dualcam.billing.ProGate
import com.bumustudios.dualcam.camera.Cam
import com.bumustudios.dualcam.camera.CameraUiState
import com.bumustudios.dualcam.camera.CameraViewModel
import com.bumustudios.dualcam.camera.CaptureMode
import com.bumustudios.dualcam.camera.CoverKind
import com.bumustudios.dualcam.camera.DualSupport
import com.bumustudios.dualcam.camera.FrameTurn
import com.bumustudios.dualcam.camera.LayoutMath
import com.bumustudios.dualcam.camera.LayoutMode
import com.bumustudios.dualcam.camera.OutputAspect
import com.bumustudios.dualcam.camera.Pipe
import com.bumustudios.dualcam.camera.SeqStage
import com.bumustudios.dualcam.camera.SlotShape
import com.bumustudios.dualcam.camera.Timelapse
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.ui.HardwareKeys
import com.bumustudios.dualcam.ui.findActivity
import com.bumustudios.dualcam.ui.theme.DuoAmber
import com.bumustudios.dualcam.ui.theme.DuoBg
import com.bumustudios.dualcam.ui.theme.DuoInk
import com.bumustudios.dualcam.ui.theme.DuoLime
import com.bumustudios.dualcam.ui.theme.DuoMuted
import com.bumustudios.dualcam.ui.theme.DuoRed
import com.bumustudios.dualcam.ui.theme.DuoSurface
import com.bumustudios.dualcam.ui.theme.DuoSurfaceHigh
import kotlinx.coroutines.delay

private fun requiredPermissions(): List<String> = buildList {
    add(Manifest.permission.CAMERA)
    if (Build.VERSION.SDK_INT < 29) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
}

private fun has(ctx: android.content.Context, p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

/** The height of the row with the shutter, under the picture. */
private val DeckHeight = 104.dp
private val PictureShape = RoundedCornerShape(24.dp)

/**
 * The camera, the first screen of the app. The picture has rounded corners and nothing is cut by its edge: the chip and the
 * settings button sit inside it at the top, the tools and the modes on one gradient at its lower end, and the shutter row
 * below it (on a short phone the row lies over the picture's end instead).
 */
@Composable
fun CameraScreen(onGallery: () -> Unit, onSettings: () -> Unit, onPro: () -> Unit, onSupport: () -> Unit, onSaved: (Boolean) -> Unit, vm: CameraViewModel = viewModel()) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val prefs = remember { Prefs.get(ctx) }
    var camGranted by remember { mutableStateOf(requiredPermissions().all { has(ctx, it) }) }
    var micGranted by remember { mutableStateOf(has(ctx, Manifest.permission.RECORD_AUDIO)) }
    var askedOnce by remember { mutableStateOf(false) }
    // The first open asks for the camera only, after the person's own tap. The microphone is asked at the first video.
    val camLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        askedOnce = true
        camGranted = requiredPermissions().all { r[it] == true || has(ctx, it) }
    }
    // While the system's dialog is open nothing is said about the microphone; "Microphone is off" appears only after a refusal.
    var micAsking by remember { mutableStateOf(false) }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> micAsking = false; micGranted = ok || has(ctx, Manifest.permission.RECORD_AUDIO) }
    val askMic = { prefs.micAsked = true; micAsking = true; micLauncher.launch(Manifest.permission.RECORD_AUDIO) }

    // permissions can change in system settings while we are away
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                camGranted = requiredPermissions().all { has(ctx, it) }
                micGranted = has(ctx, Manifest.permission.RECORD_AUDIO)
            }
        }
        owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
    }

    if (!camGranted) {
        FirstRun(denied = askedOnce, onStart = { camLauncher.launch(requiredPermissions().toTypedArray()) })
        return
    }

    val ui by vm.ui.collectAsState()
    val pro by Pro.get(ctx).state.collectAsState()
    val freeUsed by prefs.freeProSavesUsed.collectAsState()
    var prompterPaused by remember { mutableStateOf(false) }
    var dimmed by remember { mutableStateOf(false) }
    var showZoom by remember { mutableStateOf(false) }
    var layoutTray by remember { mutableStateOf(false) }
    var moreSheet by remember { mutableStateOf(false) }
    var presets by remember { mutableStateOf(false) }
    val prompterVisible = ui.capture.prompter.enabled && ui.live && ui.mode == CaptureMode.VIDEO && !ui.prompterSuppressed
    val prompterRunning = ui.recording && (ui.capture.prompter.startWithRecording || !prompterPaused)
    val view = LocalView.current
    val tick = { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); Unit }

    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> vm.start(owner)
                Lifecycle.Event.ON_RESUME -> vm.ensureBound(owner)
                Lifecycle.Event.ON_STOP -> vm.unbind()
                else -> {}
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); vm.unbind() }
    }

    // The phone's orientation: a landscape (16:9) frame follows it until a recording starts.
    DisposableEffect(Unit) {
        val l = object : OrientationEventListener(ctx) { override fun onOrientationChanged(o: Int) = vm.onOrientation(o) }
        if (l.canDetectOrientation()) l.enable()
        onDispose { l.disable() }
    }

    // Volume keys and Bluetooth remotes: the shutter, or pause and resume of the teleprompter while it scrolls.
    val latestUi = rememberUpdatedState(ui)
    val latestMic = rememberUpdatedState(micGranted)
    val latestPrompter = rememberUpdatedState(prompterVisible)
    DisposableEffect(Unit) {
        HardwareKeys.handler = { _ ->
            val st = latestUi.value
            when {
                st.result != null -> false
                latestPrompter.value && st.recording -> { prompterPaused = !prompterPaused; true }
                st.capture.volumeKeyShutter -> { vm.shutter(latestMic.value); true }
                else -> false
            }
        }
        onDispose { HardwareKeys.handler = null }
    }

    // keep the screen on while recording; dim mode turns the backlight down for long takes
    DisposableEffect(ui.recording, dimmed) {
        val w = ctx.findActivity()?.window
        if (ui.recording) w?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val lp = w?.attributes
        if (lp != null) { lp.screenBrightness = if (dimmed && ui.recording) 0.01f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE; w.attributes = lp }
        onDispose {
            w?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            w?.attributes?.let { a -> a.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE; w.attributes = a }
        }
    }
    LaunchedEffect(ui.recording) { if (!ui.recording) { dimmed = false; prompterPaused = false } else { layoutTray = false } }

    LaunchedEffect(ui.saved) {
        ui.saved ?: return@LaunchedEffect
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        onSaved(ui.savedIsVideo)
        delay(2500); vm.clearSaved()
    }
    // two-take video: the first take is saved; the second take opens with it, once
    LaunchedEffect(ui.launchSecondTake) {
        val first = ui.launchSecondTake ?: return@LaunchedEffect
        vm.secondTakeLaunched()
        ctx.startActivity(com.bumustudios.dualcam.reaction.ReactionActivity.intent(ctx, first, twoTake = true))
    }
    LaunchedEffect(ui.message) { if (ui.message != null) { delay(4500); vm.clearMessage() } }
    LaunchedEffect(ui.zoom) { if (ui.maxZoom > ui.minZoom) { showZoom = true; delay(1500); showZoom = false } }

    val sup = ui.support
    val twoCameras = sup !is DualSupport.Unsupported || (sup.hasBack && sup.hasFront)
    val secondShot = ui.pipe == Pipe.TWO_SHOT && ui.sceneKept
    val quiet = ui.recording || secondShot || ui.coverMode || ui.trialRunning   // no tools, no modes

    Box(Modifier.fillMaxSize().background(DuoBg)) {
        // under the result screen the camera's controls are neither read by a screen reader nor touched
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().then(if (ui.result != null) Modifier.clearAndSetSemantics { } else Modifier)) {
            val ratio = ui.capture.aspect.boxRatio
            val fullW = maxWidth
            // the shutter row goes under the picture when a 9:16 picture and the row both fit; else it lies over the picture's end
            val below = maxHeight - DeckHeight >= maxWidth / (9f / 16f) - 12.dp
            val areaH = if (below) maxHeight - DeckHeight else maxHeight
            val byWidth = maxWidth / areaH < ratio
            val w = if (byWidth) maxWidth else areaH * ratio
            val h = if (byWidth) maxWidth / ratio else areaH
            val fills = h >= areaH - 24.dp   // the picture reaches the tools: they sit on its gradient

            Box(Modifier.fillMaxWidth().height(areaH)) {
                // ---- the picture
                Box(Modifier.align(if (fills) Alignment.TopCenter else Alignment.Center).width(w).height(h).clip(PictureShape).background(Color.Black)) {
                    if (ui.support !is DualSupport.Checking) LivePreview(vm, ui.layout, ui.turn, ui.capture.aspect, ui.coverMode, Modifier.fillMaxSize())
                    if (ui.capture.grid) GridOverlay(ui.turn)
                    if (ui.pipe == Pipe.TWO_SHOT && twoCameras && ui.turn == FrameTurn.NONE && ui.layout.mode != LayoutMode.SINGLE) {
                        // the picture is not mirrored in a right-to-left language, so the window over it is placed left to right as well
                        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) { Box(Modifier.fillMaxSize()) { TwoShotWindow(ui, w, h) } }
                    }
                    ui.focusAt?.let { (fx, fy) -> FocusRing(fx, fy, ui.aeAfLocked) }
                    Box(Modifier.fillMaxWidth().height(110.dp).background(Brush.verticalGradient(listOf(Color(0x80000000), Color.Transparent))))
                    if (fills) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(if (below) 220.dp else 220.dp + DeckHeight).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x6B000000), Color(0xC7000000)))))
                    if (ui.waiting) {
                        // Android or another app holds the camera: one plain sentence; it comes back by itself
                        Box(Modifier.align(Alignment.Center).padding(horizontal = 24.dp).glass(RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                            Text(stringResource(R.string.msg_camera_waiting), color = Color.White, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                        }
                    } else if (ui.support is DualSupport.Checking || ui.starting || (ui.pipe != Pipe.NONE && !ui.hasFrames && !secondShot)) {
                        Text(stringResource(R.string.cam_starting), color = Color.White, style = MaterialTheme.typography.bodyLarge.copy(shadow = OnPicture), modifier = Modifier.align(Alignment.Center))
                    }
                    if (ui.trialRunning) GlassPill(stringResource(R.string.trial_running), Modifier.align(Alignment.Center).semantics { liveRegion = LiveRegionMode.Polite }, dot = DuoLime, bold = true)
                    if (ui.countdown > 0) {
                        Text("${ui.countdown}", color = Color.White, fontSize = 96.sp, style = MaterialTheme.typography.displayLarge.copy(shadow = OnPicture), modifier = Modifier.align(Alignment.Center).semantics { liveRegion = LiveRegionMode.Polite })
                    }
                }

                // ---- top: what the camera is doing, and the way to the settings
                // (as wide as the picture: on a short phone the picture is narrower than the screen, and nothing may hang over its edge)
                Column(Modifier.align(Alignment.TopCenter).width(if (fills) w else fullW).padding(start = 12.dp, end = 10.dp, top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (ui.recording) {
                            RecPill(ui.elapsedMs, ui.timelapseOutMs.takeIf { ui.capture.timelapse != Timelapse.OFF })
                            if (!ui.noAudio && ui.capture.timelapse == Timelapse.OFF && micGranted) {
                                Spacer(Modifier.width(8.dp))
                                Row(Modifier.heightIn(min = 32.dp).glass(RoundedCornerShape(50)).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Mic, null, tint = Color.White, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(8.dp))
                                    LevelBars(ui.level, stringResource(R.string.cd_level))
                                }
                            }
                        } else {
                            val label = chipLabel(ui, vm)
                            val d = stringResource(R.string.cd_chip, label)
                            GlassPill(label, Modifier.heightIn(min = 48.dp).padding(vertical = 8.dp).clip(RoundedCornerShape(50)).clickable(onClick = onSupport, role = Role.Button).semantics { contentDescription = d },
                                dot = if (ui.pipe == Pipe.DUAL && ui.hasFrames) DuoLime else Color.White)
                        }
                        Spacer(Modifier.weight(1f))
                        if (!ui.recording && !secondShot && !ui.trialRunning) GlassIconButton(Icons.Rounded.Tune, stringResource(R.string.nav_settings), onClick = onSettings)
                        else if (ui.recording && ui.mode == CaptureMode.VIDEO) GlassIconButton(Icons.Rounded.Bedtime, stringResource(R.string.cd_dim)) { dimmed = true }
                    }
                    if (ui.recording) {
                        // what is being recorded and how much more fits, in plain words under the time
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (ui.single && ui.twoTake) GlassPill(stringResource(R.string.take_1))
                            if (ui.minutesLeft in 0..600) GlassPill(stringResource(R.string.rec_room, ui.minutesLeft), dot = if (ui.minutesLeft < 3) DuoAmber else null)
                        }
                    }
                    if (ui.coverMode) CoverBar(vm, ui)
                    if (ui.capture.aspect == OutputAspect.LANDSCAPE && !ui.recording && !secondShot) Banner(stringResource(R.string.hint_landscape))
                    if (ui.recording && ui.noAudio) Banner(stringResource(R.string.msg_no_audio), icon = Icons.Rounded.MicOff)
                    if (!ui.recording && ui.mode == CaptureMode.VIDEO && ui.live && !micGranted && !micAsking && prefs.micAsked) Banner(stringResource(R.string.msg_mic_off), icon = Icons.Rounded.MicOff, onClick = { askMic() })
                    if (prompterVisible) TeleprompterOverlay(ui.capture.prompter, running = prompterRunning, paused = prompterPaused, onTogglePause = { prompterPaused = !prompterPaused })
                }

                // ---- lower end: messages, the second shot's words, the tools and the modes
                Column(
                    Modifier.align(Alignment.BottomCenter).width(if (fills) w else fullW).padding(bottom = if (below) 6.dp else DeckHeight + 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ui.message?.let { m ->
                        Box(Modifier.padding(horizontal = 16.dp).glass(RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                            Text(if (m.arg != null) stringResource(m.res, m.arg) else stringResource(m.res), color = Color.White, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                        }
                    }
                    if (ui.saved != null && ui.result == null) {
                        // said aloud by a screen reader; for the eye the thumbnail next to the shutter changes
                        GlassPill(stringResource(if (ui.savedIsVideo) R.string.saved_video else R.string.saved_photo), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, icon = Icons.Rounded.Check)
                    }
                    if (ui.aeAfLocked) Banner(stringResource(R.string.ae_af_locked), onClick = vm::unlockFocus)
                    if (showZoom && ui.maxZoom > ui.minZoom) GlassPill("%.1f×".format(ui.zoom))
                    if (secondShot) {
                        when (ui.seqStage) {
                            SeqStage.FRONT_COUNTDOWN -> {
                                val said = stringResource(R.string.cd_seq_count, ui.seqCountdown)
                                Text("${ui.seqCountdown}", color = Color.White, fontSize = 88.sp, style = MaterialTheme.typography.displayLarge.copy(shadow = OnPicture),
                                    modifier = Modifier.semantics { contentDescription = said; liveRegion = LiveRegionMode.Polite })
                                Text(stringResource(R.string.seq_now_you), color = Color.White, style = MaterialTheme.typography.titleLarge.copy(shadow = OnPicture), textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
                                Text(stringResource(R.string.seq_tap_now), color = Color.White.copy(alpha = 0.88f), style = MaterialTheme.typography.bodyMedium.copy(shadow = OnPicture), textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 10.dp))
                            }
                            SeqStage.FRONT_FAILED -> {
                                // the front camera did not start or stopped: the scene is kept, the button tries again, "start again" is at its left
                                Text(stringResource(R.string.seq_front_failed), color = Color.White, style = MaterialTheme.typography.titleLarge.copy(shadow = OnPicture), textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp).semantics { liveRegion = LiveRegionMode.Polite })
                                Text(stringResource(R.string.seq_front_retry), color = Color.White.copy(alpha = 0.88f), style = MaterialTheme.typography.bodyMedium.copy(shadow = OnPicture), textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 10.dp))
                            }
                            SeqStage.FRONT_WAIT -> Text(stringResource(R.string.seq_front_wait), color = Color.White, style = MaterialTheme.typography.titleLarge.copy(shadow = OnPicture), textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 10.dp))
                            else -> {}
                        }
                    } else if (ui.pipe == Pipe.TWO_SHOT && twoCameras && ui.layout.mode != LayoutMode.SINGLE && !layoutTray && ui.hasFrames && ui.lastItem == null && !prefs.firstResultShown) {
                        // the one sentence a new person needs; gone for good after the first picture
                        Box(Modifier.padding(horizontal = 16.dp).glass(RoundedCornerShape(18.dp)).padding(horizontal = 18.dp, vertical = 10.dp)) {
                            Text(stringResource(R.string.seq_one_tap), color = Color.White, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                        }
                    }
                    // one card at a time: the sentence a new person needs comes before the offer
                    val takeHint = ui.twoTake && !ui.recording && !layoutTray && !quiet && !prefs.twoTakeDone && ui.hasFrames
                    if (ui.offerTrial && !takeHint && !quiet && ui.result == null && !ui.waiting) TrialOffer(onTry = { vm.answerTrialOffer(true) }, onLater = { vm.answerTrialOffer(false) })
                    if (takeHint) {
                        // the one sentence about two-take video; gone for good after the first one
                        Box(Modifier.padding(horizontal = 16.dp).glass(RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Text(stringResource(R.string.take_hint), color = Color.White, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                        }
                    }
                    if (twoCameras && !ui.coverMode && ui.pipe != Pipe.NONE && ((layoutTray && !ui.recording) || (ui.recording && !ui.single))) {
                        // one camera fills the screen in a two-take or switch video: the tray then shows the layout the video will get
                        val current = if (ui.single) (ui.videoLayout?.takeIf { ui.twoTake }?.let { LayoutChoice.of(it.mode, it.pipShape) } ?: LayoutChoice.ONE) else LayoutChoice.of(ui.layout.mode, ui.layout.pipShape)
                        LayoutTray(current, compact = ui.recording) { c -> tick(); vm.chooseLayout(c.mode, c.shape) }
                    }
                    if (!quiet) {
                        ToolRow(vm, ui, pro.owned, twoCameras, layoutOpen = layoutTray, onLayout = { layoutTray = !layoutTray }, onMore = { layoutTray = false; moreSheet = true })
                        val modes = ui.live || ui.pipe == Pipe.TWO_SHOT
                        if (modes && ui.seqStage == SeqStage.BACK_READY) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                val photo = stringResource(R.string.mode_photo); val video = stringResource(R.string.mode_video); val react = stringResource(R.string.mode_react)
                                ModeWord(photo, stringResource(R.string.cd_mode, photo), ui.mode == CaptureMode.PHOTO) { tick(); vm.setMode(CaptureMode.PHOTO) }
                                ModeWord(video, stringResource(R.string.cd_mode, video), ui.mode == CaptureMode.VIDEO) {
                                    tick(); vm.setMode(CaptureMode.VIDEO)
                                    if (!micGranted && !prefs.micAsked) askMic()
                                }
                                ModeWord(react, stringResource(R.string.reaction_open), false) { ctx.startActivity(com.bumustudios.dualcam.reaction.ReactionActivity.intent(ctx, null)) }
                            }
                        }
                    }
                }
            }

            // ---- the shutter row
            Row(
                // on a tablet the two side buttons stay near the shutter instead of at the far edges
                Modifier.align(Alignment.BottomCenter).widthIn(max = 460.dp).fillMaxWidth().height(DeckHeight).padding(horizontal = 34.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                // left: the last picture (opens its result, or the gallery), or "start again" during the second shot
                Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                    when {
                        secondShot -> SideButton(Icons.Rounded.Replay, stringResource(R.string.cd_seq_again), onClick = vm::cancelSequential)
                        ui.recording || ui.trialRunning -> {}
                        else -> Thumbnail(ui, stringResource(if (ui.lastItem != null) R.string.cd_thumb else R.string.nav_gallery)) { if (!vm.openResult()) onGallery() }
                    }
                }
                val video = ui.live && ui.mode == CaptureMode.VIDEO
                val look = when { ui.recording -> ShutterLook.STOP; ui.seqStage == SeqStage.FRONT_COUNTDOWN && ui.pipe == Pipe.TWO_SHOT -> ShutterLook.COUNTDOWN; video -> ShutterLook.VIDEO; else -> ShutterLook.PHOTO }
                val retryFront = ui.pipe == Pipe.TWO_SHOT && ui.seqStage == SeqStage.FRONT_FAILED
                val disabled = !retryFront && (ui.trialRunning || ui.starting || ui.waiting || ui.pipe == Pipe.NONE || (ui.busy && ui.seqStage != SeqStage.FRONT_COUNTDOWN) || !ui.hasFrames || ui.seqStage == SeqStage.FRONT_WAIT)
                ShutterButton(look, stringResource(if (ui.recording) R.string.cd_stop else if (retryFront) R.string.cd_seq_retry else if (video) R.string.cd_record else R.string.cd_shutter), enabled = !disabled || ui.recording,
                    countdownMs = CameraViewModel.SEQ_COUNTDOWN * 1000, countdownKey = ui.seqStage) {
                    view.performHapticFeedback(if (video && !ui.recording) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.VIRTUAL_KEY)
                    layoutTray = false
                    vm.shutter(micGranted)
                }
                Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                    if (twoCameras && !secondShot && !ui.trialRunning && ui.pipe != Pipe.NONE && !(ui.single && ui.twoTake)) SideButton(Icons.Rounded.Cameraswitch, stringResource(R.string.cd_swap)) { tick(); vm.swap() }
                }
            }
        }

        // Dim mode: a black cover over everything; one tap wakes the screen. The recording goes on underneath.
        if (dimmed && ui.recording) {
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { dimmed = false }, contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.dim_wake, formatElapsed(ui.elapsedMs)), color = Color(0xFF8A8F98), style = MaterialTheme.typography.bodyMedium)
            }
        }

        ui.result?.let { r ->
            ResultScreen(r, vm, relooking = ui.relooking, onClose = vm::closeResult, onGallery = { vm.closeResult(); onGallery() })
        }
    }

    if (moreSheet) MoreSheet(vm, ui, pro.owned, freeUsed, onDismiss = { moreSheet = false }, onPro = { moreSheet = false; onPro() }, onSettings = { moreSheet = false; onSettings() }, onPresets = { moreSheet = false; presets = true })
    if (presets) PresetsDialog(vm, onDismiss = { presets = false })

    ui.proBlocked?.let { features ->
        AlertDialog(
            onDismissRequest = vm::dismissProBlocked,
            title = { Text(stringResource(R.string.pro_blocked_title)) },
            text = { Text(stringResource(if (ui.proBlockedPhoto) R.string.pro_blocked_photo_body else R.string.pro_blocked_body, features.joinToString(", ") { proFeatureName(ctx, it) })) },
            confirmButton = {
                if (ui.proBlockedPhoto) TextButton(onClick = vm::dismissProBlocked) { Text(stringResource(R.string.cancel)) }
                else TextButton(onClick = { vm.startRecording(micGranted, withoutPro = true) }) { Text(stringResource(R.string.pro_blocked_without)) }
            },
            dismissButton = { TextButton(onClick = { vm.dismissProBlocked(); onPro() }) { Text(stringResource(R.string.pro_title)) } },
        )
    }
}

/** The words of the chip at the top: what the camera does on this phone right now. Only what is true. */
@Composable
private fun chipLabel(ui: CameraUiState, vm: CameraViewModel): String = when {
    // while both cameras are only being tried, nothing is called live yet
    ui.support is DualSupport.Checking || ui.starting || ui.trialRunning || ui.pipe == Pipe.NONE -> stringResource(R.string.chip_starting)
    ui.simulated -> stringResource(R.string.chip_test)
    ui.pipe == Pipe.DUAL -> {
        // the size both cameras really deliver, not the size that was asked for
        val a = vm.compositor.streamSize(Cam.BACK); val b = vm.compositor.streamSize(Cam.FRONT)
        stringResource(R.string.chip_live, "${minOf(minOf(a.width, a.height), minOf(b.width, b.height))}p")
    }
    ui.pipe == Pipe.SINGLE -> stringResource(if (ui.twoTake) R.string.chip_two_takes else R.string.chip_one_camera)
    ui.sceneKept -> stringResource(R.string.chip_scene_done)
    ui.layout.mode == LayoutMode.SINGLE || (ui.support as? DualSupport.Unsupported)?.let { !it.hasBack || !it.hasFront } == true -> stringResource(R.string.chip_one_camera)
    else -> stringResource(R.string.chip_two_shots)
}

/**
 * Two shots, drawn over the front camera's window. Before the first shot the window is an outline that says "You, next"
 * (the front camera is not running yet, so nothing live is claimed). After it the window shows the front camera, and a lime
 * frame with "Live" marks it as the part that is still moving.
 */
@Composable
private fun TwoShotWindow(ui: CameraUiState, w: Dp, h: Dp) {
    val slot = LayoutMath.slots(ui.layout, 1080, (1080 * h.value / w.value).toInt()).firstOrNull { it.cam == Cam.FRONT } ?: return
    val shape = when (slot.shape) { SlotShape.CIRCLE -> CircleShape; SlotShape.ROUNDED -> RoundedCornerShape((slot.radiusPx / 1080f * w.value).dp); SlotShape.RECT -> RoundedCornerShape(0.dp) }
    val box = Modifier.offset(w * slot.rect.l, h * slot.rect.t).size(w * slot.rect.w, h * slot.rect.h)
    val frontRuns = ui.hasFrames && (ui.seqStage == SeqStage.FRONT_COUNTDOWN || ui.seqStage == SeqStage.WORKING) && ui.sceneKept
    if (!frontRuns) {
        // before the first shot, while the front camera is starting, and when it did not start: an outline, nothing called live
        Column(box.clip(shape).background(Color(0xB30B0D10)).border(2.dp, Color.White.copy(alpha = 0.9f), shape).clearAndSetSemantics { }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Rounded.Person, null, tint = Color.White, modifier = Modifier.size(34.dp))
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.seq_you_next), color = Color.White, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 6.dp))
        }
    } else {
        Box(box.border(3.dp, DuoLime, shape)) {
            Row(Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(50)).background(DuoLime).padding(horizontal = 8.dp, vertical = 3.dp).clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(DuoInk)); Spacer(Modifier.width(5.dp))
                Text(stringResource(R.string.seq_live), color = DuoInk, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
            }
        }
    }
}

/** The six tools with their words. Pro tools live in More. */
@Composable
private fun ToolRow(vm: CameraViewModel, ui: CameraUiState, isPro: Boolean, twoCameras: Boolean, layoutOpen: Boolean, onLayout: () -> Unit, onMore: () -> Unit) {
    val c = ui.capture
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
        if (twoCameras) ToolButton(Icons.Rounded.PictureInPicture, stringResource(R.string.tool_layout), stringResource(R.string.lay_title), on = layoutOpen, onClick = onLayout)
        val aspectLabel = "${c.aspect.w}:${c.aspect.h}"
        ToolButton(Icons.Rounded.CropPortrait, aspectLabel, stringResource(R.string.cd_aspect, aspectLabel), pro = c.aspect.isPro && !isPro) {
            vm.updateCapture { it.copy(aspect = OutputAspect.entries[(it.aspect.ordinal + 1) % OutputAspect.entries.size]) }
        }
        val timerLabel = if (c.timerSeconds == 0) stringResource(R.string.timer_off) else stringResource(R.string.timer_s, c.timerSeconds)
        ToolButton(Icons.Rounded.Timer, if (c.timerSeconds == 0) stringResource(R.string.tool_timer) else timerLabel, stringResource(R.string.cd_timer, timerLabel), on = c.timerSeconds > 0) {
            vm.updateCapture { it.copy(timerSeconds = when (it.timerSeconds) { 0 -> 3; 3 -> 10; else -> 0 }) }
        }
        ToolButton(Icons.Rounded.Grid3x3, stringResource(R.string.tool_grid), stringResource(if (c.grid) R.string.cd_grid_off else R.string.cd_grid_on), on = c.grid, state = stringResource(if (c.grid) R.string.cd_on else R.string.cd_off)) {
            vm.updateCapture { it.copy(grid = !it.grid) }
        }
        if (ui.torchAvailable) ToolButton(Icons.Rounded.Bolt, stringResource(R.string.tool_light), stringResource(if (ui.torchOn) R.string.cd_torch_off else R.string.cd_torch_on), on = ui.torchOn, state = stringResource(if (ui.torchOn) R.string.cd_on else R.string.cd_off)) {
            vm.setTorch(!ui.torchOn)
        }
        val proOn = ui.covers.isNotEmpty() || c.prompter.enabled || c.timelapse != Timelapse.OFF
        ToolButton(Icons.Rounded.AutoAwesome, stringResource(R.string.tool_more), stringResource(R.string.more_title), on = proOn, onClick = onMore)
    }
}

@Composable
internal fun layoutName(c: LayoutChoice): String = stringResource(when (c) {
    LayoutChoice.WINDOW -> R.string.lay_window; LayoutChoice.CIRCLE -> R.string.lay_circle; LayoutChoice.STACKED -> R.string.lay_stacked
    LayoutChoice.SIDE -> R.string.lay_side; LayoutChoice.ONE -> R.string.lay_one
})

/** The layouts as small drawings. With their names when opened from the tool; drawings only ([compact]) while recording. */
@Composable
private fun LayoutTray(current: LayoutChoice, compact: Boolean, onPick: (LayoutChoice) -> Unit) {
    val chosen = stringResource(R.string.cd_selected)
    Row(Modifier.padding(horizontal = 12.dp).glass(RoundedCornerShape(24.dp)).padding(horizontal = 6.dp, vertical = if (compact) 2.dp else 6.dp), horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 2.dp)) {
        for (c in LayoutChoice.entries) {
            if (compact) {
                val name = layoutName(c)
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.RadioButton) { onPick(c) }.semantics { contentDescription = name; if (c == current) stateDescription = chosen }, contentAlignment = Alignment.Center) {
                    LayoutDiagram(c, c == current, 24.dp, 32.dp)
                }
            } else LayoutOption(c, layoutName(c), c == current, onDark = false) { onPick(c) }
        }
    }
}

/** The last picture, next to the shutter. Without one, the gallery sign. */
@Composable
private fun Thumbnail(ui: CameraUiState, description: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(Modifier.size(52.dp).clip(shape).background(DuoSurfaceHigh).clickable(onClick = onClick, role = Role.Button).semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        val bmp = ui.thumb
        if (bmp != null) {
            androidx.compose.foundation.Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().border(2.dp, Color.White.copy(alpha = 0.9f), shape))
        } else Icon(Icons.Rounded.PhotoLibrary, null, tint = Color.White, modifier = Modifier.size(24.dp))
    }
}

/** The recording time, with the red dot. For a timelapse the length of the film so far follows in lime. */
@Composable
private fun RecPill(ms: Long, timelapseOutMs: Long?) {
    Row(Modifier.heightIn(min = 36.dp).glass(RoundedCornerShape(50)).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(DuoRed))
        Spacer(Modifier.width(8.dp))
        Text(formatElapsed(ms), color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.semantics { contentDescription = "timer" })
        if (timelapseOutMs != null) {
            Spacer(Modifier.width(8.dp))
            Text("→ " + formatElapsed(timelapseOutMs), color = DuoLime, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** A short notice on the picture; with [onClick] it is a button. */
@Composable
private fun Banner(text: String, icon: ImageVector? = null, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.glass(RoundedCornerShape(16.dp)).let { if (onClick != null) it.clickable(onClick = onClick, role = Role.Button) else it }.heightIn(min = if (onClick != null) 48.dp else 0.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, color = Color.White, style = MaterialTheme.typography.bodySmall)
    }
}

/** A choice inside the cover bar. */
@Composable
private fun BarChip(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val chosen = stringResource(R.string.cd_selected)
    Row(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(if (selected) DuoLime else DuoSurfaceHigh)
            .clickable(onClick = onClick, role = Role.Button).semantics { if (selected) stateDescription = chosen }.padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tint = if (selected) DuoInk else Color.White
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(6.dp))
        Text(label, color = tint, style = MaterialTheme.typography.labelMedium)
    }
}

/** The bar shown while placing covers: kind, automatic faces (where the phone detects faces), clear, done. */
@Composable
private fun CoverBar(vm: CameraViewModel, ui: CameraUiState) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(DuoSurface.copy(alpha = 0.92f)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.covers_hint), color = Color.White, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((k, label) in listOf(CoverKind.PIXELATE to R.string.cover_pixelate, CoverKind.BLUR to R.string.cover_blur, CoverKind.SOLID to R.string.cover_solid)) {
                BarChip(Icons.Rounded.BlurOn, stringResource(label), ui.coverKind == k) { vm.setCoverKind(k) }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (ui.faceDetectAvailable) BarChip(Icons.Rounded.Face, stringResource(R.string.covers_faces), ui.capture.autoFaces) { vm.updateCapture { it.copy(autoFaces = !it.autoFaces) } }
            BarChip(Icons.Rounded.Delete, stringResource(R.string.covers_clear), false) { vm.removeCover(null) }
            BarChip(Icons.Rounded.Check, stringResource(R.string.covers_done), true) { vm.setCoverMode(false) }
        }
        if (ui.capture.autoFaces && ui.faceDetectAvailable) Text(stringResource(R.string.covers_faces_note), color = DuoAmber, style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * More tools: the Pro tools that used to crowd the first row, each with its name and one line. A tool that cannot work in
 * the current mode says why and does nothing else. Each one can be tried here for free; saving with one counts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoreSheet(vm: CameraViewModel, ui: CameraUiState, isPro: Boolean, freeUsed: Int, onDismiss: () -> Unit, onPro: () -> Unit, onSettings: () -> Unit, onPresets: () -> Unit) {
    val c = ui.capture
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = DuoSurface, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 44.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.more_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                if (!isPro) Text(stringResource(R.string.pro_free_saves_left, ProGate.freeLeft(freeUsed)), style = MaterialTheme.typography.bodySmall, color = DuoMuted)
            }
            val liveNeeded = stringResource(R.string.more_needs_live); val videoOnly = stringResource(R.string.more_video_only)
            val dual = ui.pipe == Pipe.DUAL
            val videoLive = ui.live && ui.mode == CaptureMode.VIDEO
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MoreTile(Icons.Rounded.BlurOn, stringResource(R.string.pro_f_covers), if (ui.live) stringResource(R.string.more_covers_sub) else liveNeeded, isPro, on = ui.covers.isNotEmpty(), enabled = ui.live, modifier = Modifier.weight(1f)) { onDismiss(); vm.setCoverMode(true) }
                MoreTile(Icons.AutoMirrored.Rounded.Subject, stringResource(R.string.pro_f_prompter), if (videoLive) stringResource(R.string.more_prompter_sub) else videoOnly, isPro, on = c.prompter.enabled, enabled = videoLive, modifier = Modifier.weight(1f)) {
                    vm.updateCapture { it.copy(prompter = it.prompter.copy(enabled = !it.prompter.enabled)) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val tl = if (c.timelapse == Timelapse.OFF) stringResource(R.string.more_timelapse_sub) else timelapseLabel(c.timelapse)
                MoreTile(Icons.Rounded.Speed, stringResource(R.string.pro_f_timelapse), if (videoLive) tl else videoOnly, isPro, on = c.timelapse != Timelapse.OFF, enabled = videoLive, modifier = Modifier.weight(1f)) {
                    vm.updateCapture { it.copy(timelapse = Timelapse.entries[(it.timelapse.ordinal + 1) % Timelapse.entries.size]) }
                }
                MoreTile(Icons.Rounded.Bookmarks, stringResource(R.string.presets_title), stringResource(R.string.more_presets_sub), isPro, on = false, enabled = true, modifier = Modifier.weight(1f)) { if (isPro) onPresets() else onPro() }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MoreTile(Icons.Rounded.FileCopy, stringResource(R.string.pro_f_two_files), if (dual) stringResource(R.string.more_files_sub) else liveNeeded, isPro, on = false, enabled = dual, modifier = Modifier.weight(1f), onClick = onSettings)
                MoreTile(Icons.Rounded.GraphicEq, stringResource(R.string.pro_f_audio), stringResource(R.string.more_sound_sub), isPro, on = false, enabled = true, modifier = Modifier.weight(1f), onClick = onSettings)
            }
            if (!isPro) Text(stringResource(R.string.more_note), style = MaterialTheme.typography.bodySmall, color = DuoMuted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        }
    }
}

@Composable
private fun MoreTile(icon: ImageVector, name: String, sub: String, isPro: Boolean, on: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val proWord = if (isPro) "" else ", Pro"
    val chosen = stringResource(R.string.cd_on)
    Column(
        modifier.heightIn(min = 104.dp).clip(shape).background(DuoSurfaceHigh).then(if (on) Modifier.border(1.5.dp, DuoLime, shape) else Modifier)
            .clickable(enabled = enabled, onClick = onClick, role = Role.Button)
            .semantics(mergeDescendants = true) { contentDescription = "$name$proWord. $sub"; if (on) stateDescription = chosen }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = if (on) DuoLime else if (enabled) Color.White else DuoMuted, modifier = Modifier.size(24.dp))
            Spacer(Modifier.weight(1f))
            if (!isPro) ProMark()
        }
        Text(name, color = if (enabled) MaterialTheme.colorScheme.onSurface else DuoMuted, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.clearAndSetSemantics { })
        Text(sub, color = DuoMuted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.clearAndSetSemantics { })
    }
}

/** The one quiet offer of the both-cameras trial: a sentence, Try, Not now. Either answer ends it for good. */
@Composable
private fun TrialOffer(onTry: () -> Unit, onLater: () -> Unit) {
    Column(Modifier.padding(horizontal = 14.dp).fillMaxWidth().glass(RoundedCornerShape(22.dp)).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.offer_title), color = Color.White, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(DuoLime).clickable(onClick = onTry, role = Role.Button).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.offer_try), color = DuoInk, style = MaterialTheme.typography.labelLarge)
            }
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(DuoSurfaceHigh).clickable(onClick = onLater, role = Role.Button).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.offer_later), color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
