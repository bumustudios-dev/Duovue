package com.bumustudios.dualcam.ui.camera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.view.OrientationEventListener
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Subject
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.BrightnessLow
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.CropPortrait
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Grid3x3
import androidx.compose.material.icons.rounded.HorizontalSplit
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VerticalSplit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.billing.Pro
import com.bumustudios.dualcam.billing.ProFeature
import com.bumustudios.dualcam.billing.ProGate
import com.bumustudios.dualcam.camera.CameraUiState
import com.bumustudios.dualcam.camera.CameraViewModel
import com.bumustudios.dualcam.camera.CaptureMode
import com.bumustudios.dualcam.camera.Corner
import com.bumustudios.dualcam.camera.CoverKind
import com.bumustudios.dualcam.camera.DualSupport
import com.bumustudios.dualcam.camera.FrameTurn
import com.bumustudios.dualcam.camera.LayoutMath
import com.bumustudios.dualcam.camera.LayoutMode
import com.bumustudios.dualcam.camera.OutputAspect
import com.bumustudios.dualcam.camera.PipShape
import com.bumustudios.dualcam.camera.SeqStage
import com.bumustudios.dualcam.camera.Timelapse
import com.bumustudios.dualcam.camera.UnsupportedReason
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.ui.HardwareKeys
import com.bumustudios.dualcam.ui.findActivity
import kotlinx.coroutines.delay

// The picture surface, its gestures and a few helpers, kept from 2.0 (CameraScreen.kt holds the 3.0 screen).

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

@Composable
internal fun timelapseLabel(t: Timelapse): String = when (t) {
    Timelapse.OFF -> stringResource(R.string.timelapse_off)
    Timelapse.X2 -> "2×"; Timelapse.X5 -> "5×"; Timelapse.X10 -> "10×"; Timelapse.X30 -> "30×"
    Timelapse.S1 -> stringResource(R.string.timelapse_every_s, 1)
    Timelapse.S2 -> stringResource(R.string.timelapse_every_s, 2)
    Timelapse.S5 -> stringResource(R.string.timelapse_every_s, 5)
}

/** Rule-of-thirds lines over the preview, for the frame as it is saved (turned with a landscape frame). Never in the file. */
@Composable
internal fun GridOverlay(turn: FrameTurn) {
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
internal fun FocusRing(x: Float, y: Float, locked: Boolean) {
    Canvas(Modifier.fillMaxSize()) {
        val r = 36.dp.toPx()
        drawCircle(if (locked) com.bumustudios.dualcam.ui.theme.DuoAmber else Color.White, r, Offset(x * size.width, y * size.height), style = Stroke(2.dp.toPx()))
    }
}

@Composable
internal fun LivePreview(vm: CameraViewModel, layoutSpec: com.bumustudios.dualcam.camera.LayoutSpec, turn: FrameTurn, aspect: OutputAspect, coverMode: Boolean, modifier: Modifier) {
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

@Composable
internal fun PresetsDialog(vm: CameraViewModel, onDismiss: () -> Unit) {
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
