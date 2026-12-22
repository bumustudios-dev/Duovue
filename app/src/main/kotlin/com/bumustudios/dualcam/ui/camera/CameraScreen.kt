package com.bumustudios.dualcam.ui.camera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.HorizontalSplit
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VerticalSplit
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.camera.CameraViewModel
import com.bumustudios.dualcam.camera.CaptureMode
import com.bumustudios.dualcam.camera.Corner
import com.bumustudios.dualcam.camera.DualSupport
import com.bumustudios.dualcam.camera.LayoutMath
import com.bumustudios.dualcam.camera.LayoutMode
import com.bumustudios.dualcam.camera.PipShape
import com.bumustudios.dualcam.camera.SeqStage
import com.bumustudios.dualcam.camera.UnsupportedReason
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.ui.findActivity
import com.bumustudios.dualcam.ui.HardwareKeys
import com.bumustudios.dualcam.billing.Pro
import com.bumustudios.dualcam.billing.ProFeature
import com.bumustudios.dualcam.billing.ProGate
import com.bumustudios.dualcam.camera.CameraUiState
import com.bumustudios.dualcam.camera.FrameTurn
import com.bumustudios.dualcam.camera.OutputAspect
import com.bumustudios.dualcam.camera.Timelapse
import android.view.OrientationEventListener
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Face
import androidx.compose.foundation.verticalScroll
import com.bumustudios.dualcam.camera.CoverKind
import androidx.compose.material.icons.rounded.BrightnessLow
import androidx.compose.material.icons.rounded.CropPortrait
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Grid3x3
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.automirrored.rounded.Subject
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private fun requiredPermissions(): List<String> = buildList {
    add(Manifest.permission.CAMERA)
    if (Build.VERSION.SDK_INT < 29) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
}

private fun has(ctx: android.content.Context, p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

@Composable
fun CameraScreen(onGallery: () -> Unit, onSettings: () -> Unit, onPro: () -> Unit, onSaved: (Boolean) -> Unit, vm: CameraViewModel = viewModel()) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var camGranted by remember { mutableStateOf(requiredPermissions().all { has(ctx, it) }) }
    var micGranted by remember { mutableStateOf(has(ctx, Manifest.permission.RECORD_AUDIO)) }
    var askedOnce by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        askedOnce = true
        camGranted = requiredPermissions().all { r[it] == true || has(ctx, it) }
        micGranted = r[Manifest.permission.RECORD_AUDIO] == true || has(ctx, Manifest.permission.RECORD_AUDIO)
    }
    val request = { launcher.launch((requiredPermissions() + Manifest.permission.RECORD_AUDIO).toTypedArray()) }
    // No system dialog on a grey screen at first launch: the screen below says what the permissions are for
    // and that nothing leaves the phone, and the dialog follows the person's own tap.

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
        PermissionGate(askedOnce, onRequest = request)
        return
    }

    val ui by vm.ui.collectAsState()
    val pro by Pro.get(ctx).state.collectAsState()
    val freeUsed by Prefs.get(ctx).freeProSavesUsed.collectAsState()
    var prompterPaused by remember { mutableStateOf(false) }
    var dimmed by remember { mutableStateOf(false) }
    var showZoom by remember { mutableStateOf(false) }
    val prompterVisible = ui.capture.prompter.enabled && ui.live && ui.mode == CaptureMode.VIDEO && !ui.prompterSuppressed
    val prompterRunning = ui.recording && (ui.capture.prompter.startWithRecording || !prompterPaused)

    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> vm.start(owner)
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
    LaunchedEffect(ui.recording) { if (!ui.recording) { dimmed = false; prompterPaused = false } }

    LaunchedEffect(ui.saved) {
        ui.saved ?: return@LaunchedEffect
        onSaved(ui.savedIsVideo)
        delay(3500); vm.clearSaved()
    }
    LaunchedEffect(ui.message) { if (ui.message != null) { delay(4500); vm.clearMessage() } }
    LaunchedEffect(ui.zoom) { if (ui.maxZoom > ui.minZoom) { showZoom = true; delay(1500); showZoom = false } }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val ratio = ui.capture.aspect.boxRatio
            val byWidth = maxWidth / maxHeight < ratio
            val w = if (byWidth) maxWidth else maxHeight * ratio
            val h = if (byWidth) maxWidth / ratio else maxHeight
            Box(Modifier.width(w).height(h)) {
                if (ui.live) LivePreview(vm, ui.layout, ui.turn, ui.capture.aspect, ui.coverMode, Modifier.fillMaxSize())
                else if (ui.support !is DualSupport.Checking) SequentialPreview(vm, Modifier.fillMaxSize())
                if (ui.capture.grid) GridOverlay(ui.turn)
                ui.focusAt?.let { (fx, fy) -> FocusRing(fx, fy, ui.aeAfLocked) }
                if (ui.support is DualSupport.Checking || (ui.live && !ui.hasFrames)) {
                    Text(stringResource(R.string.cam_starting), color = Color.White, modifier = Modifier.align(Alignment.Center))
                }
                if (ui.countdown > 0) {
                    Text("${ui.countdown}", color = Color.White, fontSize = 96.sp, modifier = Modifier.align(Alignment.Center).semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
        }

        // ---- top bar
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (ui.recording) {
                    RecBadge(ui.elapsedMs, ui.timelapseOutMs.takeIf { ui.capture.timelapse != Timelapse.OFF })
                    Spacer(Modifier.width(8.dp))
                }
                if (ui.live && !ui.single) {
                    // Layouts stay available while recording: switching cuts to the new layout in the file.
                    Row(Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0x66000000)).padding(horizontal = 4.dp)) {
                        LayoutButton(Icons.Rounded.PictureInPicture, R.string.cd_layout_pip, ui.layout.mode == LayoutMode.PIP) { vm.setLayout({ it.copy(mode = LayoutMode.PIP) }) }
                        LayoutButton(Icons.Rounded.HorizontalSplit, R.string.cd_layout_top_bottom, ui.layout.mode == LayoutMode.SPLIT_VERTICAL) { vm.setLayout({ it.copy(mode = LayoutMode.SPLIT_VERTICAL) }) }
                        LayoutButton(Icons.Rounded.VerticalSplit, R.string.cd_layout_left_right, ui.layout.mode == LayoutMode.SPLIT_HORIZONTAL) { vm.setLayout({ it.copy(mode = LayoutMode.SPLIT_HORIZONTAL) }) }
                        LayoutButton(Icons.Rounded.CropPortrait, R.string.cd_layout_single, ui.layout.mode == LayoutMode.SINGLE) { vm.setLayout({ it.copy(mode = LayoutMode.SINGLE) }) }
                    }
                }
                Spacer(Modifier.weight(1f))
                if (!ui.recording) {
                    RoundIcon(Icons.Rounded.EmojiEmotions, R.string.reaction_open, onClick = { ctx.startActivity(com.bumustudios.dualcam.reaction.ReactionActivity.intent(ctx, null)) })
                    Spacer(Modifier.width(8.dp))
                    RoundIcon(Icons.Rounded.Settings, R.string.nav_settings, onClick = onSettings)
                } else if (ui.mode == CaptureMode.VIDEO) {
                    RoundIcon(Icons.Rounded.BrightnessLow, R.string.cd_dim, onClick = { dimmed = true })
                }
            }
            if (ui.coverMode) CoverBar(vm, ui)
            else if (!ui.recording) ToolRow(vm, ui, onPro, pro.owned, freeUsed)
            val s = ui.support
            if (s is DualSupport.Unsupported && !ui.simulated) UnsupportedBanner(s.reason, s.hasBack, s.hasFront)
            if (ui.simulated) Banner(stringResource(R.string.sim_banner))
            if (ui.capture.aspect == OutputAspect.LANDSCAPE && !ui.recording) Banner(stringResource(R.string.hint_landscape))
            if (ui.recording && ui.noAudio) Banner(stringResource(R.string.msg_no_audio), icon = true)
            if (!ui.recording && ui.mode == CaptureMode.VIDEO && ui.live && !micGranted) {
                Banner(stringResource(R.string.msg_mic_off), onClick = { request() })
            }
            if (prompterVisible) {
                TeleprompterOverlay(ui.capture.prompter, running = prompterRunning, paused = prompterPaused, onTogglePause = { prompterPaused = !prompterPaused })
            }
        }

        // ---- bottom controls
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ui.message?.let { m ->
                Box(Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xCC000000)).padding(horizontal = 14.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text(if (m.arg != null) stringResource(m.res, m.arg) else stringResource(m.res), color = Color.White, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                }
            }
            if (ui.saved != null) SavedChip(ui.savedIsVideo, onGallery)
            if (ui.aeAfLocked) Banner(stringResource(R.string.ae_af_locked), onClick = vm::unlockFocus)
            if (showZoom && ui.maxZoom > ui.minZoom) Banner("%.1f×".format(ui.zoom))
            if (!ui.live && ui.seqStage == SeqStage.FRONT_COUNTDOWN) {
                Text(stringResource(R.string.seq_front_now, ui.seqCountdown), color = Color.White, style = MaterialTheme.typography.titleLarge)
            } else if (!ui.live && ui.support is DualSupport.Unsupported) {
                Text(stringResource(R.string.seq_hint), color = Color.White, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
            }
            if (ui.recording && !ui.noAudio && ui.capture.timelapse == Timelapse.OFF && micGranted) LevelMeter(ui.level)
            val sup = ui.support
            val modes = ui.live || (sup is DualSupport.Unsupported && !ui.simulated && (sup.hasBack || sup.hasFront))
            if (modes && !ui.recording && ui.seqStage == SeqStage.BACK_READY) {
                Row(Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0x66000000)).padding(4.dp)) {
                    ModeTab(R.string.mode_photo, ui.mode == CaptureMode.PHOTO) { vm.setMode(CaptureMode.PHOTO) }
                    ModeTab(R.string.mode_video, ui.mode == CaptureMode.VIDEO) { vm.setMode(CaptureMode.VIDEO) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(onClick = onGallery, enabled = !ui.recording, modifier = Modifier.size(52.dp), colors = IconButtonDefaults.iconButtonColors(containerColor = Color(0x66000000), contentColor = Color.White)) {
                    Icon(Icons.Rounded.PhotoLibrary, stringResource(R.string.nav_gallery))
                }
                Shutter(ui.mode, ui.live, ui.recording, ui.busy || (ui.live && !ui.hasFrames) || (!ui.live && ui.support is DualSupport.Checking)) { vm.shutter(micGranted) }
                if (ui.live || ui.seqStage == SeqStage.FRONT_COUNTDOWN) {
                    IconButton(onClick = { if (ui.live) vm.swap() else vm.cancelSequential() }, modifier = Modifier.size(52.dp), colors = IconButtonDefaults.iconButtonColors(containerColor = Color(0x66000000), contentColor = Color.White)) {
                        Icon(if (ui.live) Icons.Rounded.Cameraswitch else Icons.Rounded.Stop, stringResource(if (ui.live) R.string.cd_swap else R.string.cancel))
                    }
                } else Spacer(Modifier.size(52.dp))
            }
        }

        // Dim mode: a black cover over everything; one tap wakes the screen. The recording goes on underneath.
        if (dimmed && ui.recording) {
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { dimmed = false }, contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.dim_wake, formatElapsed(ui.elapsedMs)), color = Color(0xFF555555), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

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

internal fun formatElapsed(ms: Long): String { val s = ms / 1000; return "%02d:%02d".format(s / 60, s % 60) }

internal fun proFeatureName(ctx: android.content.Context, f: ProFeature): String = ctx.getString(
    when (f) {
        ProFeature.TWO_FILES -> R.string.pro_f_two_files
        ProFeature.PRO_AUDIO -> R.string.pro_f_audio
        ProFeature.TELEPROMPTER -> R.string.pro_f_prompter
        ProFeature.TIMELAPSE -> R.string.pro_f_timelapse
        ProFeature.COVERS -> R.string.pro_f_covers
        ProFeature.QUALITY -> R.string.pro_f_quality
        ProFeature.TRANSITIONS -> R.string.pro_f_transitions
        ProFeature.FRAME_STYLE -> R.string.pro_f_styles
        ProFeature.FRAME_SHAPE -> R.string.pro_f_shapes
        ProFeature.STUDIO -> R.string.pro_f_studio
        ProFeature.REACTION -> R.string.pro_f_reaction
    },
)

/** The second row: shape of the inset, self-timer, torch, frame shape, grid, and in video mode timelapse and teleprompter (Pro). */
@Composable
private fun ToolRow(vm: CameraViewModel, ui: CameraUiState, onPro: () -> Unit, isPro: Boolean, freeUsed: Int) {
    val c = ui.capture
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (ui.live && ui.layout.mode == LayoutMode.PIP) {
            Row(Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0x66000000)).padding(horizontal = 4.dp)) {
                LayoutButton(Icons.Rounded.RoundedCorner, R.string.cd_shape_rounded, ui.layout.pipShape == PipShape.ROUNDED) { vm.setLayout({ it.copy(pipShape = PipShape.ROUNDED) }) }
                LayoutButton(Icons.Rounded.Circle, R.string.cd_shape_circle, ui.layout.pipShape == PipShape.CIRCLE) { vm.setLayout({ it.copy(pipShape = PipShape.CIRCLE) }) }
            }
        }
        val timerLabel = if (c.timerSeconds == 0) stringResource(R.string.timer_off) else stringResource(R.string.timer_s, c.timerSeconds)
        ToolChip(Icons.Rounded.Timer, timerLabel, stringResource(R.string.cd_timer, timerLabel), c.timerSeconds > 0) {
            vm.updateCapture { it.copy(timerSeconds = when (it.timerSeconds) { 0 -> 3; 3 -> 10; else -> 0 }) }
        }
        if (ui.torchAvailable) {
            ToolChip(if (ui.torchOn) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff, null, stringResource(if (ui.torchOn) R.string.cd_torch_off else R.string.cd_torch_on), ui.torchOn) { vm.setTorch(!ui.torchOn) }
        }
        val aspectLabel = "${c.aspect.w}:${c.aspect.h}"
        ToolChip(Icons.Rounded.AspectRatio, aspectLabel, stringResource(R.string.cd_aspect, aspectLabel), false, pro = c.aspect.isPro && !isPro, onProTag = onPro) {
            vm.updateCapture { it.copy(aspect = OutputAspect.entries[(it.aspect.ordinal + 1) % OutputAspect.entries.size]) }
        }
        ToolChip(Icons.Rounded.Grid3x3, null, stringResource(if (c.grid) R.string.cd_grid_off else R.string.cd_grid_on), c.grid) { vm.updateCapture { it.copy(grid = !it.grid) } }
        if (ui.live) {
            ToolChip(Icons.Rounded.BlurOn, stringResource(R.string.covers_short), stringResource(R.string.cd_covers), ui.covers.isNotEmpty(), pro = !isPro, onProTag = onPro) { vm.setCoverMode(true) }
        }
        run {
            var presets by remember { mutableStateOf(false) }
            ToolChip(Icons.Rounded.Bookmarks, stringResource(R.string.presets_short), stringResource(R.string.cd_presets), false, pro = !isPro, onProTag = onPro) {
                if (isPro) presets = true else onPro()
            }
            if (presets) PresetsDialog(vm, onDismiss = { presets = false })
        }
        if (ui.live && ui.mode == CaptureMode.VIDEO) {
            var menu by remember { mutableStateOf(false) }
            Box {
                val tl = timelapseLabel(c.timelapse)
                ToolChip(Icons.Rounded.Speed, tl, stringResource(R.string.cd_timelapse, tl), c.timelapse != Timelapse.OFF, pro = !isPro, onProTag = onPro) { menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    for (t in Timelapse.entries) DropdownMenuItem(text = { Text(timelapseLabel(t)) }, onClick = { menu = false; vm.updateCapture { it.copy(timelapse = t) } })
                }
            }
            ToolChip(Icons.AutoMirrored.Rounded.Subject, stringResource(R.string.prompter_short), stringResource(if (c.prompter.enabled) R.string.cd_prompter_off else R.string.cd_prompter_on), c.prompter.enabled, pro = !isPro, onProTag = onPro) {
                vm.updateCapture { it.copy(prompter = it.prompter.copy(enabled = !it.prompter.enabled)) }
            }
        }
        if (!isPro && (vm.proFeaturesInUse(true).isNotEmpty())) {
            run {
                Text(stringResource(R.string.pro_free_saves_left, ProGate.freeLeft(freeUsed)), color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
internal fun timelapseLabel(t: Timelapse): String = when (t) {
    Timelapse.OFF -> stringResource(R.string.timelapse_off)
    Timelapse.X2 -> "2×"; Timelapse.X5 -> "5×"; Timelapse.X10 -> "10×"; Timelapse.X30 -> "30×"
    Timelapse.S1 -> stringResource(R.string.timelapse_every_s, 1)
    Timelapse.S2 -> stringResource(R.string.timelapse_every_s, 2)
    Timelapse.S5 -> stringResource(R.string.timelapse_every_s, 5)
}

/** A small control on the camera screen; [pro] adds the "Pro" tag, which opens the Pro screen when tapped. */
@Composable
private fun ToolChip(icon: ImageVector, label: String?, description: String, selected: Boolean, pro: Boolean = false, onProTag: () -> Unit = {}, onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).background(if (selected) Color(0x88FFFFFF) else Color(0x66000000))
            .clickable(onClick = onClick, role = Role.Button).semantics { contentDescription = description }.padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
        if (label != null) { Spacer(Modifier.width(6.dp)); Text(label, color = Color.White, style = MaterialTheme.typography.labelLarge) }
        if (pro) { Spacer(Modifier.width(6.dp)); ProTag(onProTag) }
    }
}

@Composable
internal fun ProTag(onClick: () -> Unit) {
    val d = stringResource(R.string.cd_pro_tag)
    Text(
        "Pro", color = Color(0xFF1B1B1F), style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFFC6F36B)).clickable(onClick = onClick, role = Role.Button)
            .semantics { contentDescription = d }.padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun RoundIcon(icon: ImageVector, desc: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick, colors = IconButtonDefaults.iconButtonColors(containerColor = Color(0x66000000), contentColor = Color.White)) {
        Icon(icon, stringResource(desc))
    }
}

/** Rule-of-thirds lines over the preview, for the frame as it is saved (turned with a landscape frame). Never in the file. */
@Composable
private fun GridOverlay(turn: FrameTurn) {
    Canvas(Modifier.fillMaxSize()) {
        val c = Color(0x66FFFFFF)
        for (i in 1..2) {
            val x = size.width * i / 3f; val y = size.height * i / 3f
            drawLine(c, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
            drawLine(c, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        }
    }
}

@Composable
private fun FocusRing(x: Float, y: Float, locked: Boolean) {
    Canvas(Modifier.fillMaxSize()) {
        val r = 36.dp.toPx()
        drawCircle(if (locked) Color(0xFFFFD54F) else Color.White, r, Offset(x * size.width, y * size.height), style = Stroke(2.dp.toPx()))
    }
}

/** The free sound level meter while recording: one bar, green to amber near full scale. */
@Composable
private fun LevelMeter(level: Float) {
    val d = stringResource(R.string.cd_level)
    Box(Modifier.width(160.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x55FFFFFF)).semantics { contentDescription = d }) {
        Box(Modifier.fillMaxWidth(level.coerceIn(0f, 1f)).height(6.dp).background(if (level > 0.89f) Color(0xFFFFB300) else Color(0xFF8BC34A)))
    }
}

@Composable
private fun LivePreview(vm: CameraViewModel, layoutSpec: com.bumustudios.dualcam.camera.LayoutSpec, turn: FrameTurn, aspect: OutputAspect, coverMode: Boolean, modifier: Modifier) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    Box(modifier.onSizeChanged { size = it }) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c ->
                SurfaceView(c).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(h: SurfaceHolder) {}
                        override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hh: Int) { vm.compositor.setPreviewSurface(h.surface, w, hh) }
                        override fun surfaceDestroyed(h: SurfaceHolder) { vm.compositor.setPreviewSurface(null, 0, 0) }
                    })
                }
            },
        )
        if (coverMode) CoverGestures(vm, size) else PreviewGestures(vm, layoutSpec, turn, aspect, size)
    }
}

/**
 * Gestures on the live preview. On the inset: drag (snaps to the nearest corner on release), pinch to resize, tap to swap.
 * Elsewhere: pinch to zoom the main camera, tap to focus and expose there, long press to lock focus and exposure. Points are
 * taken into the frame's own coordinates, so a turned landscape frame behaves the same.
 */
@Composable
private fun PreviewGestures(vm: CameraViewModel, spec: com.bumustudios.dualcam.camera.LayoutSpec, turn: FrameTurn, aspect: OutputAspect, size: IntSize) {
    if (size.width == 0) return
    val specState = rememberUpdatedState(spec)
    val turnState = rememberUpdatedState(turn)
    val fw = if (aspect == OutputAspect.LANDSCAPE) size.height else size.width
    val fh = if (aspect == OutputAspect.LANDSCAPE) size.width else size.height   // the box has the frame's aspect (turned for 16:9)
    Box(
        Modifier.fillMaxSize().pointerInput(size, aspect) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val s0 = specState.value
                val t = turnState.value
                val (fx, fy) = LayoutMath.screenToFrame(down.position.x / size.width, down.position.y / size.height, t)
                val onInset = LayoutMath.pipHit(s0, fx, fy, fw, fh)
                val t0 = System.currentTimeMillis()
                var moved = false
                if (onInset) {
                    val slot = LayoutMath.slots(s0, fw, fh).last().rect
                    var tl = (slot.l to slot.t)
                    var frac = s0.pipFraction
                    do {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val pan = ev.calculatePan(); val zoom = ev.calculateZoom()
                        if (pan != Offset.Zero || zoom != 1f) {
                            moved = moved || pan.getDistance() > 6f || zoom != 1f
                            if (zoom != 1f) frac = LayoutMath.clampPipFraction(frac * zoom)
                            val (dx, dy) = LayoutMath.screenDeltaToFrame(pan.x / size.width, pan.y / size.height, t)
                            tl = (tl.first + dx) to (tl.second + dy)
                            val cur = specState.value
                            val (w, h) = LayoutMath.pipSize(frac, cur.pipShape, fw, fh)
                            val x = tl.first.coerceIn(0f, 1f - w); val y = tl.second.coerceIn(0f, 1f - h)
                            vm.setLayout({ it.copy(pipFraction = frac, pipOverride = x to y) }, persist = false)
                            ev.changes.forEach { it.consume() }
                        }
                    } while (ev.changes.any { it.pressed })
                    if (!moved && System.currentTimeMillis() - t0 < 400) {
                        vm.setLayout({ it.copy(swapped = !it.swapped, pipOverride = null) }, persist = false)
                    } else {
                        val cur = specState.value
                        val (w, h) = LayoutMath.pipSize(cur.pipFraction, cur.pipShape, fw, fh)
                        val o = cur.pipOverride
                        val corner = if (o != null) LayoutMath.snapCorner(o.first, o.second, w, h) else cur.pipCorner
                        vm.setLayout({ it.copy(pipCorner = corner, pipOverride = null) })
                    }
                } else {
                    var longPressed = false
                    do {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val zoom = ev.calculateZoom()
                        if (ev.changes.size > 1 && zoom != 1f) { moved = true; vm.zoomBy(zoom); ev.changes.forEach { it.consume() } }
                        else if (ev.calculatePan().getDistance() > 12f) moved = true
                        if (!moved && !longPressed && System.currentTimeMillis() - t0 > 600) {
                            longPressed = true
                            vm.focusLive(down.position.x / size.width, down.position.y / size.height, lock = true)
                        }
                    } while (ev.changes.any { it.pressed })
                    if (!moved && !longPressed) vm.focusLive(down.position.x / size.width, down.position.y / size.height, lock = false)
                }
            }
        },
    )
}

/** Cover mode: tap adds or selects a cover, drag moves it, pinch resizes it, long press removes it. */
@Composable
private fun CoverGestures(vm: CameraViewModel, size: IntSize) {
    if (size.width == 0) return
    Box(
        Modifier.fillMaxSize().pointerInput(size) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val x0 = down.position.x / size.width; val y0 = down.position.y / size.height
                val id = vm.coverAt(x0, y0)
                val t0 = System.currentTimeMillis()
                var moved = false
                var pos = down.position
                do {
                    val ev = awaitPointerEvent()
                    val zoom = ev.calculateZoom(); val pan = ev.calculatePan()
                    if (id != null && (pan != Offset.Zero || zoom != 1f)) {
                        moved = moved || pan.getDistance() > 6f || zoom != 1f
                        pos += pan
                        vm.moveCover(id, pos.x / size.width, pos.y / size.height, zoom)
                        ev.changes.forEach { it.consume() }
                    }
                } while (ev.changes.any { it.pressed })
                val held = System.currentTimeMillis() - t0
                when {
                    !moved && id != null && held > 600 -> vm.removeCover(id)
                    !moved && held < 600 -> vm.tapCover(x0, y0)
                }
            }
        },
    )
}

/** The bar shown while placing covers: kind, automatic faces (where the phone detects faces), clear, done. */
@Composable
private fun CoverBar(vm: CameraViewModel, ui: CameraUiState) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xCC1B1B1F)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.covers_hint), color = Color.White, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((k, label) in listOf(CoverKind.PIXELATE to R.string.cover_pixelate, CoverKind.BLUR to R.string.cover_blur, CoverKind.SOLID to R.string.cover_solid)) {
                ToolChip(Icons.Rounded.BlurOn, stringResource(label), stringResource(label), ui.coverKind == k) { vm.setCoverKind(k) }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (ui.faceDetectAvailable) {
                ToolChip(Icons.Rounded.Face, stringResource(R.string.covers_faces), stringResource(R.string.covers_faces), ui.capture.autoFaces) {
                    vm.updateCapture { it.copy(autoFaces = !it.autoFaces) }
                }
            }
            ToolChip(Icons.Rounded.Delete, stringResource(R.string.covers_clear), stringResource(R.string.covers_clear), false) { vm.removeCover(null) }
            ToolChip(Icons.Rounded.Check, stringResource(R.string.covers_done), stringResource(R.string.covers_done), true) { vm.setCoverMode(false) }
        }
        if (ui.capture.autoFaces && ui.faceDetectAvailable) Text(stringResource(R.string.covers_faces_note), color = Color(0xFFFFD54F), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun PresetsDialog(vm: CameraViewModel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val saved by Prefs.get(ctx).presets.collectAsState()
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.presets_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (p in StarterPresets) {
                    TextButton(onClick = { vm.applyPreset(p); onDismiss() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(p.nameRes)) }
                }
                for (p in saved) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { vm.applyPreset(p); onDismiss() }, modifier = Modifier.weight(1f)) { Text(p.name) }
                        IconButton(onClick = { vm.deletePreset(p) }) { Icon(Icons.Rounded.Delete, stringResource(R.string.presets_delete, p.name)) }
                    }
                }
                if (naming) {
                    androidx.compose.material3.OutlinedTextField(name, { name = it.take(30) }, singleLine = true, label = { Text(stringResource(R.string.presets_name)) })
                } else if (saved.size < Prefs.MAX_PRESETS) {
                    val defaultName = stringResource(R.string.presets_default_name, saved.size + 1)
                    TextButton(onClick = { naming = true; name = defaultName }) { Text(stringResource(R.string.presets_save)) }
                }
            }
        },
        confirmButton = {
            if (naming) TextButton(onClick = { if (name.isNotBlank()) vm.saveCurrentAsPreset(name.trim()); onDismiss() }) { Text(stringResource(R.string.save)) }
            else TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        },
    )
}

/** The three starters (PRO-PLAN.md 2): Vlog, Reaction, Interview. */
private val StarterPresets = listOf(
    com.bumustudios.dualcam.data.Preset("Vlog", com.bumustudios.dualcam.camera.LayoutSpec(mode = LayoutMode.PIP, pipCorner = com.bumustudios.dualcam.camera.Corner.TOP_RIGHT, pipFraction = 0.30f, pipShape = PipShape.CIRCLE), OutputAspect.PORTRAIT, 0, com.bumustudios.dualcam.camera.FileMode.COMPOSITE, R.string.preset_vlog),
    com.bumustudios.dualcam.data.Preset("Reaction", com.bumustudios.dualcam.camera.LayoutSpec(mode = LayoutMode.PIP, pipCorner = com.bumustudios.dualcam.camera.Corner.BOTTOM_RIGHT, pipFraction = 0.40f, pipShape = PipShape.ROUNDED), OutputAspect.PORTRAIT, 5, com.bumustudios.dualcam.camera.FileMode.COMPOSITE, R.string.preset_reaction),
    com.bumustudios.dualcam.data.Preset("Interview", com.bumustudios.dualcam.camera.LayoutSpec(mode = LayoutMode.SPLIT_VERTICAL), OutputAspect.PORTRAIT, 0, com.bumustudios.dualcam.camera.FileMode.COMPOSITE_AND_CAMERAS, R.string.preset_interview),
)

@Composable
private fun SequentialPreview(vm: CameraViewModel, modifier: Modifier) {
    val owner = LocalLifecycleOwner.current
    var view by remember { mutableStateOf<PreviewView?>(null) }
    Box(modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c ->
                PreviewView(c).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    vm.setPreviewView(surfaceProvider)
                    vm.onPreviewViewReady(owner)
                    view = this
                }
            },
            onRelease = { vm.setPreviewView(null) },
        )
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures(
                    onTap = { p -> view?.let { v -> vm.focusSequential(v.meteringPointFactory.createPoint(p.x, p.y), false, p.x / size.width to p.y / size.height) } },
                    onLongPress = { p -> view?.let { v -> vm.focusSequential(v.meteringPointFactory.createPoint(p.x, p.y), true, p.x / size.width to p.y / size.height) } },
                )
            }.pointerInput(Unit) {
                detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) vm.zoomBy(zoom) }
            },
        )
    }
}

@Composable
private fun PermissionGate(askedOnce: Boolean, onRequest: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(stringResource(R.string.perm_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.size(12.dp))
        Text(stringResource(R.string.perm_body), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.size(12.dp))
        Text(stringResource(R.string.perm_promise), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.size(24.dp))
        Button(onClick = onRequest) { Text(stringResource(R.string.perm_grant)) }
        if (askedOnce) {
            TextButton(onClick = {
                runCatching {
                    ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }) { Text(stringResource(R.string.perm_settings)) }
        }
    }
}

@Composable
private fun UnsupportedBanner(reason: UnsupportedReason, hasBack: Boolean, hasFront: Boolean) {
    val text = when {
        !hasBack || !hasFront -> stringResource(R.string.unsupported_one_camera)
        reason == UnsupportedReason.OLD_ANDROID -> stringResource(R.string.unsupported_old_android)
        else -> stringResource(R.string.unsupported_body)
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xCC1B1B1F)).padding(12.dp)) {
        Text(stringResource(R.string.unsupported_title), color = Color.White, style = MaterialTheme.typography.titleSmall)
        Text(text, color = Color(0xFFE0E0E0), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Banner(text: String, icon: Boolean = false, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xCC1B1B1F)).let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon) { Icon(Icons.Rounded.MicOff, null, tint = Color.White, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, color = Color.White, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun RecBadge(ms: Long, timelapseOutMs: Long?) {
    Row(Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(Color.Red))
        Spacer(Modifier.width(8.dp))
        Text(formatElapsed(ms), color = Color.White, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { contentDescription = "timer" })
        if (timelapseOutMs != null) {
            Spacer(Modifier.width(8.dp))
            Text("→ " + formatElapsed(timelapseOutMs), color = Color(0xFFC6F36B), style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun LayoutButton(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: Int, selected: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        colors = IconButtonDefaults.iconButtonColors(containerColor = if (selected) Color(0x55FFFFFF) else Color.Transparent, contentColor = Color.White),
    ) { Icon(icon, stringResource(desc)) }
}

@Composable
private fun ModeTab(label: Int, selected: Boolean, onClick: () -> Unit) {
    Text(
        stringResource(label), color = Color.White, style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(if (selected) Color(0x55FFFFFF) else Color.Transparent).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 8.dp),
    )
}

@Composable
private fun Shutter(mode: CaptureMode, live: Boolean, recording: Boolean, disabled: Boolean, onClick: () -> Unit) {
    val video = live && mode == CaptureMode.VIDEO
    val desc = stringResource(if (recording) R.string.cd_stop else if (video) R.string.cd_record else R.string.cd_shutter)
    Box(
        Modifier.size(76.dp).clip(CircleShape).border(BorderStroke(4.dp, Color.White), CircleShape)
            .clickable(enabled = !disabled, onClick = onClick).semantics { contentDescription = desc }.padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        val inner = if (recording) RoundedCornerShape(10.dp) else CircleShape
        Box(Modifier.size(if (recording) 28.dp else 56.dp).clip(inner).background(if (video) Color.Red else Color.White.copy(alpha = if (disabled) 0.4f else 1f)))
    }
}

@Composable
private fun SavedChip(video: Boolean, onOpen: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xE61B5E20)).clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(if (video) R.string.saved_video else R.string.saved_photo), color = Color.White, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.saved_view), color = Color(0xFFB9F6CA), style = MaterialTheme.typography.labelLarge)
    }
}
