package com.bumustudios.dualcam.studio.ui

import android.content.Intent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.studio.ExportKind
import com.bumustudios.dualcam.ui.theme.DuoLime
import com.bumustudios.dualcam.studio.Handle
import com.bumustudios.dualcam.studio.Recompose
import com.bumustudios.dualcam.studio.StudioAspect
import com.bumustudios.dualcam.studio.StudioPhase
import com.bumustudios.dualcam.studio.StudioUi
import com.bumustudios.dualcam.studio.StudioViewModel
import com.bumustudios.dualcam.studio.TimelineMath
import com.bumustudios.dualcam.studio.Transition

@Composable
fun StudioScreen(vm: StudioViewModel, onClose: () -> Unit, onPair: (android.net.Uri) -> Unit = {}) {
    val ui by vm.ui.collectAsState()
    val ctx = LocalContext.current
    val isPro by vm.pro.isPro.collectAsState()
    Box(Modifier.fillMaxSize().background(EditorBg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back), tint = Color.White) }
                Text(stringResource(R.string.studio_title), style = MaterialTheme.typography.titleLarge, color = Color.White)
            }
            when (val ph = ui.phase) {
                // the video's own first picture while it is opened: never a black page
                StudioPhase.Loading -> Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                    Box(Modifier.fillMaxWidth(0.5f).aspectRatio(9f / 16f).clip(RoundedCornerShape(18.dp)).background(EditorPanel)) { Poster(vm) }
                    Text(stringResource(R.string.studio_loading), color = Color.White, modifier = Modifier.padding(top = 16.dp))
                }
                is StudioPhase.Failed -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) { Text(stringResource(R.string.studio_open_failed), color = Color.White) }
                else -> Editor(vm, ui, isPro, onPair)
            }
        }
        when (val ph = ui.phase) {
            is StudioPhase.Exporting -> ExportingDialog(ph.kind, ph.progress, onCancel = vm::cancelExport)
            is StudioPhase.Saved -> AlertDialog(
                onDismissRequest = vm::backToEditing,
                title = { Text(stringResource(R.string.studio_saved_title)) },
                text = { Text(stringResource(R.string.studio_saved_body)) },
                confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.studio_done)) } },
                dismissButton = {
                    TextButton(onClick = {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(ph.uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                    }) { Text(stringResource(R.string.saved_view)) }
                },
            )
            is StudioPhase.ExportFailed -> AlertDialog(
                onDismissRequest = vm::backToEditing,
                title = { Text(stringResource(R.string.studio_export_failed)) },
                confirmButton = { TextButton(onClick = vm::backToEditing) { Text(stringResource(R.string.close)) } },
            )
            else -> {}
        }
        if (ui.showProOffer) ProOfferDialog(
            canQuickTrim = ui.frames?.let { !TimelineMath.isFull(it, ui.trim) } ?: false,
            onQuick = vm::exportQuick,
            onPro = { vm.dismissProOffer(); vm.pro.openPro(ctx) },
            onDismiss = vm::dismissProOffer,
        )
    }
}

@Composable
private fun Editor(vm: StudioViewModel, ui: StudioUi, isPro: Boolean, onPair: (android.net.Uri) -> Unit) {
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { it?.let(onPair) }
    val player = vm.player ?: return
    val position by player.position.collectAsState()
    val playing by player.playing.collectAsState()
    val frames = ui.frames ?: return
    val segIndex = Recompose.indexAt(ui.segments, position)
    val seg = ui.segments[segIndex]

    Column(Modifier.fillMaxSize()) {
        // ---- preview
        Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            var size by remember { mutableStateOf(IntSize.Zero) }
            Box(Modifier.aspectRatio(ui.previewAspect, matchHeightConstraintsFirst = ui.previewAspect < 1f).clip(RoundedCornerShape(8.dp)).background(Color.Black).onSizeChanged { size = it }) {
                PreviewSurface(vm)
                // until the player has drawn its first frame the poster covers the empty surface
                var drawn by remember { mutableStateOf(false) }
                androidx.compose.runtime.LaunchedEffect(Unit) { while (!drawn) { if ((vm.player?.framesShown ?: 0) > 0) drawn = true else kotlinx.coroutines.delay(40) } }
                if (!drawn) Poster(vm)
                if (ui.relayout) PipGestureLayer(seg.layout, size) { change, _ -> vm.updateLayout(position, change) }
            }
        }

        // ---- transport
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.nudge(Handle.PLAYHEAD, -1) }) { Icon(Icons.Rounded.SkipPrevious, stringResource(R.string.studio_prev_frame), tint = Color.White) }
            IconButton(onClick = vm::togglePlay) {
                Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, stringResource(if (playing) R.string.studio_pause else R.string.studio_play), tint = Color.White)
            }
            IconButton(onClick = { vm.nudge(Handle.PLAYHEAD, 1) }) { Icon(Icons.Rounded.SkipNext, stringResource(R.string.studio_next_frame), tint = Color.White) }
            Spacer(Modifier.weight(1f))
            Text(
                TimelineMath.label(position - frames.first) + " / " + TimelineMath.label(frames.durationUs),
                color = Color.White, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.width(8.dp))
        }

        // ---- timeline
        Timeline(ui, position, onMove = vm::moveTo, modifier = Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 16.dp))

        // the controls scroll; a soft fade at the lower edge says there is more, instead of a line cut in half
        Box(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 12.dp).padding(bottom = 16.dp)) {
            // ---- trim
            TrimPoint(R.string.studio_start, ui.trim.inUs - frames.first, ui.active == Handle.IN, Modifier.fillMaxWidth().padding(top = 8.dp),
                onMinus = { vm.nudge(Handle.IN, -1) }, onPlus = { vm.nudge(Handle.IN, 1) }, onHere = { vm.setHere(Handle.IN) })
            TrimPoint(R.string.studio_end, ui.trim.outUs - frames.first, ui.active == Handle.OUT, Modifier.fillMaxWidth().padding(top = 6.dp),
                onMinus = { vm.nudge(Handle.OUT, -1) }, onPlus = { vm.nudge(Handle.OUT, 1) }, onHere = { vm.setHere(Handle.OUT) })
            Text(
                stringResource(R.string.studio_length, TimelineMath.label(TimelineMath.durationUs(frames, ui.trim)), TimelineMath.frameCount(frames, ui.trim)),
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp),
            )

            // ---- layout
            if (ui.relayout) {
                Spacer(Modifier.height(12.dp))
                Text(
                    if (segIndex == 0) stringResource(R.string.studio_layout) else stringResource(R.string.studio_layout_from, TimelineMath.label(seg.startUs - frames.first)),
                    color = Color.White, style = MaterialTheme.typography.titleSmall,
                )
                LayoutPicker(seg.layout, onChange = { change -> vm.updateLayout(position, change) }, modifier = Modifier.padding(top = 6.dp))
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.addCut(position) }, enabled = Recompose.canCut(ui.segments, position)) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.studio_add_change))
                    }
                    if (segIndex > 0) {
                        OutlinedButton(onClick = { vm.removeCutAt(position) }) {
                            Icon(Icons.Rounded.Close, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.studio_remove_change))
                        }
                    }
                }
                if (segIndex > 0) {
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(seg.transition == Transition.SMOOTH, onClick = { vm.setTransition(position, Transition.SMOOTH) }, label = { Text(stringResource(R.string.studio_transition_smooth)) })
                        FilterChip(seg.transition == Transition.CUT, onClick = { vm.setTransition(position, Transition.CUT) }, label = { Text(stringResource(R.string.studio_transition_cut)) })
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.studio_shape), color = Color.White, modifier = Modifier.weight(1f))
                    FilterChip(ui.aspect == StudioAspect.PORTRAIT, onClick = { vm.setAspect(StudioAspect.PORTRAIT) }, label = { Text("9:16") })
                    Spacer(Modifier.width(8.dp))
                    FilterChip(ui.aspect == StudioAspect.LANDSCAPE, onClick = { vm.setAspect(StudioAspect.LANDSCAPE) }, label = { Text("16:9") })
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.studio_mirror_front), color = Color.White, modifier = Modifier.weight(1f))
                    Switch(ui.mirrorFront, onCheckedChange = vm::setMirrorFront)
                }
            } else {
                Text(stringResource(R.string.studio_single_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp))
                OutlinedButton(
                    onClick = { picker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                    modifier = Modifier.padding(top = 8.dp),
                ) { Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.studio_pair)) }
                Text(stringResource(R.string.studio_pair_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            }
        }

        if (scroll.canScrollForward) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(56.dp).background(Brush.verticalGradient(listOf(Color.Transparent, EditorBg))))
        }

        // ---- save
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = vm::exportQuick, enabled = !TimelineMath.isFull(frames, ui.trim), modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.studio_quick_trim))
            }
            Button(onClick = vm::exportStudio, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.studio_save))
                if (!isPro && !ui.freeCompose) { Spacer(Modifier.width(6.dp)); ProTag(onLime = true) }
            }
        }
    }
}

/** The first picture of the opened video, from the phone's own thumbnail of it. */
@Composable
private fun Poster(vm: StudioViewModel) {
    val ctx = LocalContext.current
    val uri = vm.opened
    val bmp by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, uri) {
        value = if (uri == null) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.bumustudios.dualcam.camera.Thumbs.load(ctx, uri, true, 480) }
    }
    bmp?.let { androidx.compose.foundation.Image(it.asImageBitmap(), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
}

@Composable
private fun PreviewSurface(vm: StudioViewModel) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { c ->
            SurfaceView(c).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(h: SurfaceHolder) {}
                    override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hh: Int) { vm.player?.setSurface(h.surface, w, hh) }
                    override fun surfaceDestroyed(h: SurfaceHolder) { vm.player?.setSurface(null, 0, 0) }
                })
            }
        },
    )
}

@Composable
private fun TrimPoint(label: Int, us: Long, active: Boolean, modifier: Modifier, onMinus: () -> Unit, onPlus: () -> Unit, onHere: () -> Unit) {
    val small = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
    val minus = stringResource(R.string.studio_minus_frame); val plus = stringResource(R.string.studio_plus_frame)
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).background(if (active) DuoLime.copy(alpha = 0.16f) else EditorPanel).padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(label), color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        Spacer(Modifier.width(8.dp))
        Text(TimelineMath.label(us), color = Color.White, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.weight(1f))
        TextButton(onClick = onMinus, contentPadding = small, modifier = Modifier.semantics { contentDescription = minus }) { Text("−1") }
        TextButton(onClick = onPlus, contentPadding = small, modifier = Modifier.semantics { contentDescription = plus }) { Text("+1") }
        TextButton(onClick = onHere, contentPadding = small) { Text(stringResource(R.string.studio_set_here), maxLines = 1) }
    }
}

/**
 * The timeline: thumbnails, the kept part between two handles (the rest dimmed), change points as markers and the
 * playhead. Dragging near a handle moves it (and shows its frame); anywhere else it scrubs.
 */
@Composable
private fun Timeline(ui: StudioUi, position: Long, onMove: (Handle, Long) -> Unit, modifier: Modifier) {
    val frames = ui.frames ?: return
    val first = frames.first
    val span = (frames.last - first).coerceAtLeast(1).toFloat()
    val grab = with(LocalDensity.current) { 24.dp.toPx() }
    val desc = stringResource(R.string.studio_timeline_cd)
    var width by remember { mutableStateOf(1f) }
    fun xOf(t: Long) = (t - first) / span * width
    fun tOf(x: Float) = first + ((x / width).coerceIn(0f, 1f) * span).toLong()
    val uiState = androidx.compose.runtime.rememberUpdatedState(ui)
    Box(
        modifier
            .semantics { contentDescription = desc }
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) { detectTapGestures { onMove(Handle.PLAYHEAD, tOf(it.x)) } }
            .pointerInput(Unit) {
                var target = Handle.PLAYHEAD
                detectDragGestures(
                    onDragStart = { o ->
                        val u = uiState.value
                        val dIn = kotlin.math.abs(o.x - xOf(u.trim.inUs)); val dOut = kotlin.math.abs(o.x - xOf(u.trim.outUs))
                        target = when {
                            dIn <= grab && dIn <= dOut -> Handle.IN
                            dOut <= grab -> Handle.OUT
                            else -> Handle.PLAYHEAD
                        }
                        onMove(target, tOf(o.x))
                    },
                    onDrag = { change, _ -> change.consume(); onMove(target, tOf(change.position.x)) },
                )
            },
    ) {
        Row(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(EditorPanel)) {
            for (b in ui.thumbs) Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.weight(1f).fillMaxHeight())
        }
        Canvas(Modifier.fillMaxSize()) {
            val h = size.height
            val xi = xOf(ui.trim.inUs); val xo = xOf(ui.trim.outUs)
            val dim = Color(0xB3000000)
            drawRect(dim, Offset.Zero, Size(xi.coerceAtLeast(0f), h))
            drawRect(dim, Offset(xo, 0f), Size((size.width - xo).coerceAtLeast(0f), h))
            val accent = DuoLime
            drawRect(accent, Offset(xi, 0f), Size((xo - xi).coerceAtLeast(0f), 3.dp.toPx()))
            drawRect(accent, Offset(xi, h - 3.dp.toPx()), Size((xo - xi).coerceAtLeast(0f), 3.dp.toPx()))
            val hw = 10.dp.toPx()
            drawRoundRect(accent, Offset(xi - hw, 0f), Size(hw, h), CornerRadius(4.dp.toPx()))
            drawRoundRect(accent, Offset(xo, 0f), Size(hw, h), CornerRadius(4.dp.toPx()))
            if (ui.relayout) for (s in ui.segments.drop(1)) {
                val x = xOf(s.startUs); val m = 6.dp.toPx()
                val p = Path().apply { moveTo(x - m, 0f); lineTo(x + m, 0f); lineTo(x, m * 1.4f); close() }
                drawPath(p, Color.White)
                drawLine(Color(0x99FFFFFF), Offset(x, 0f), Offset(x, h), 1.dp.toPx())
            }
            val xp = xOf(position)
            drawLine(Color.White, Offset(xp, -4.dp.toPx()), Offset(xp, h + 4.dp.toPx()), 2.dp.toPx())
        }
    }
}

@Composable
private fun ExportingDialog(kind: ExportKind, progress: Float, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(if (kind == ExportKind.QUICK) R.string.studio_trimming else R.string.studio_exporting)) },
        text = {
            Column {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                Text("${(progress * 100).toInt()} %", modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ProOfferDialog(canQuickTrim: Boolean, onQuick: () -> Unit, onPro: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.studio_pro_title)) },
        text = { Text(stringResource(if (canQuickTrim) R.string.studio_pro_body_quick else R.string.studio_pro_body)) },
        confirmButton = { TextButton(onClick = onPro) { Text(stringResource(R.string.studio_pro_see)) } },
        dismissButton = {
            Row {
                if (canQuickTrim) TextButton(onClick = onQuick) { Text(stringResource(R.string.studio_quick_trim)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}
