package com.bumustudios.dualcam.reaction

import android.content.Intent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.studio.ui.EditorBg
import com.bumustudios.dualcam.studio.ui.EditorPanel
import com.bumustudios.dualcam.studio.ui.LayoutPicker
import com.bumustudios.dualcam.studio.ui.PipGestureLayer
import com.bumustudios.dualcam.studio.ui.ProTag

@Composable
fun ReactionScreen(vm: ReactionViewModel, onClose: () -> Unit, onFlip: () -> Unit) {
    val ui by vm.ui.collectAsState()
    val isPro by vm.pro.isPro.collectAsState()
    val ctx = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(vm::pickClip) }
    fun pick() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    val idle = ui.take == TakeState.IDLE
    val busy = ui.take == TakeState.RECORDING || ui.take == TakeState.PAUSED

    Box(Modifier.fillMaxSize().background(EditorBg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // ---- top bar
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose, enabled = idle) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back), tint = Color.White) }
                if (busy) RecBadge(ui.elapsedMs, ui.take == TakeState.PAUSED)
                else Text(stringResource(if (ui.twoTake) R.string.take_2 else R.string.reaction_title), style = MaterialTheme.typography.titleLarge, color = Color.White)
                Spacer(Modifier.weight(1f))
                if (idle && ui.clip != null && !ui.twoTake) IconButton(onClick = ::pick) { Icon(Icons.Rounded.VideoLibrary, stringResource(R.string.reaction_change_clip), tint = Color.White) }
                if (idle && !ui.twoTake) IconButton(onClick = onFlip) { Icon(Icons.Rounded.Cameraswitch, stringResource(R.string.reaction_flip_camera), tint = Color.White) }
            }
            if (ui.twoTake) Text(stringResource(R.string.take_2_hint), color = Color.White, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            if (idle && ui.clip != null && !ui.twoTake) {
                LayoutPicker(ui.layout, onChange = vm::setLayout, modifier = Modifier.padding(horizontal = 12.dp), swapLabel = stringResource(R.string.reaction_swap))
            }

            // ---- preview
            Box(Modifier.fillMaxWidth().weight(1f).padding(12.dp), contentAlignment = Alignment.Center) {
                var size by remember { mutableStateOf(IntSize.Zero) }
                Box(Modifier.aspectRatio(9f / 16f, matchHeightConstraintsFirst = true).clip(RoundedCornerShape(8.dp)).background(Color.Black).onSizeChanged { size = it }) {
                    AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                        SurfaceView(c).apply {
                            holder.addCallback(object : SurfaceHolder.Callback {
                                override fun surfaceCreated(h: SurfaceHolder) {}
                                override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hh: Int) { vm.engine.setPreviewSurface(h.surface, w, hh) }
                                override fun surfaceDestroyed(h: SurfaceHolder) { vm.engine.setPreviewSurface(null, 0, 0) }
                            })
                        }
                    })
                    if (ui.clip != null && idle) PipGestureLayer(ui.layout, size) { change, _ -> vm.setLayout(change) }
                    if (ui.clip == null) PickCard(Modifier.align(Alignment.Center), onPick = ::pick)
                    if (ui.clipFailed) Text(stringResource(R.string.reaction_clip_failed), color = Color.White, modifier = Modifier.align(Alignment.Center).padding(24.dp))
                    if (ui.cameraWaiting) Text(stringResource(R.string.msg_camera_waiting), color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.align(Alignment.BottomCenter).padding(20.dp).background(Color(0x99000000), androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 10.dp))
                    if (ui.take == TakeState.COUNTDOWN) {
                        Text(
                            "${ui.countdown}", color = Color.White, fontSize = 96.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.align(Alignment.Center).semantics { contentDescription = "${ui.countdown}" },
                        )
                    }
                }
            }

            // ---- sound
            if (ui.clip != null) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.reaction_clip_volume), color = Color.White, style = MaterialTheme.typography.labelLarge)
                        Slider(ui.clipVolume, onValueChange = vm::setVolume, modifier = Modifier.weight(1f).padding(start = 12.dp))
                    }
                    if (!ui.headphones) {
                        Row(Modifier.clip(RoundedCornerShape(12.dp)).background(EditorPanel).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Headphones, null, tint = Color.White)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.reaction_echo_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                Text(stringResource(R.string.reaction_speaker), color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
                            }
                            Switch(ui.speakerAllowed, onCheckedChange = vm::setSpeakerAllowed)
                        }
                    }
                    if (!ui.micOn) Text(stringResource(R.string.reaction_no_mic), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                }
            }

            // ---- controls
            Row(Modifier.fillMaxWidth().padding(16.dp).height(88.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                when (ui.take) {
                    TakeState.IDLE, TakeState.COUNTDOWN -> {
                        Box(contentAlignment = Alignment.TopEnd) {
                            RecordButton(enabled = ui.clip != null && !ui.clipFailed, countdown = ui.take == TakeState.COUNTDOWN) {
                                if (ui.take == TakeState.COUNTDOWN) vm.cancelCountdown() else vm.record()
                            }
                            if (!isPro && !ui.twoTake) ProTag()
                        }
                    }
                    TakeState.RECORDING, TakeState.PAUSED -> {
                        val paused = ui.take == TakeState.PAUSED
                        RoundIcon(if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, stringResource(if (paused) R.string.reaction_resume else R.string.reaction_pause)) { if (paused) vm.resume() else vm.pause() }
                        RoundIcon(Icons.Rounded.Stop, stringResource(R.string.cd_stop), red = true) { vm.stop() }
                    }
                    TakeState.SAVING -> Text(stringResource(R.string.reaction_saving), color = Color.White)
                }
            }
        }

        if (!ui.twoTake) ui.saved?.let { uri ->
            SavedChip(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 120.dp)) {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                vm.clearSaved()
            }
        }
        if (ui.failed) AlertDialog(
            onDismissRequest = vm::clearSaved,
            title = { Text(stringResource(R.string.msg_record_failed)) },
            confirmButton = { TextButton(onClick = vm::clearSaved) { Text(stringResource(R.string.close)) } },
        )
        if (ui.showProOffer) AlertDialog(
            onDismissRequest = vm::dismissProOffer,
            title = { Text(stringResource(R.string.reaction_pro_title)) },
            text = { Text(stringResource(R.string.reaction_pro_body)) },
            confirmButton = { TextButton(onClick = { vm.dismissProOffer(); vm.pro.openPro(ctx) }) { Text(stringResource(R.string.studio_pro_see)) } },
            dismissButton = { TextButton(onClick = vm::dismissProOffer) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun PickCard(modifier: Modifier, onPick: () -> Unit) {
    Column(modifier.padding(24.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xCC17191F)).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.VideoLibrary, null, tint = Color.White, modifier = Modifier.size(40.dp))
        Text(stringResource(R.string.reaction_pick_title), color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        Text(stringResource(R.string.reaction_pick_body), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        Button(onClick = onPick, modifier = Modifier.padding(top = 12.dp)) { Text(stringResource(R.string.reaction_pick)) }
    }
}

@Composable
private fun RecordButton(enabled: Boolean, countdown: Boolean, onClick: () -> Unit) {
    val label = stringResource(if (countdown) R.string.cancel else R.string.cd_record)
    Box(
        Modifier.size(76.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape).padding(8.dp)
            .clip(CircleShape).background(if (enabled) Color(0xFFE53935) else Color(0xFF5A2A2A))
            .clickable(enabled = enabled, onClick = onClick).semantics { contentDescription = label },
    )
}

@Composable
private fun RoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, red: Boolean = false, onClick: () -> Unit) {
    IconButton(
        onClick = onClick, modifier = Modifier.size(64.dp),
        colors = IconButtonDefaults.iconButtonColors(containerColor = if (red) Color(0xFFE53935) else Color(0x33FFFFFF), contentColor = Color.White),
    ) { Icon(icon, label, modifier = Modifier.size(32.dp)) }
}

@Composable
private fun RecBadge(ms: Long, paused: Boolean) {
    val s = ms / 1000
    Row(Modifier.clip(RoundedCornerShape(16.dp)).background(if (paused) Color(0x66FFFFFF) else Color(0xCCE53935)).padding(horizontal = 12.dp, vertical = 4.dp)) {
        Text("%d:%02d".format(s / 60, s % 60), color = Color.White, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SavedChip(modifier: Modifier, onOpen: () -> Unit) {
    Row(modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xE61B5E20)).clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.saved_video), color = Color.White)
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.saved_view), color = Color.White, fontWeight = FontWeight.Bold)
    }
}
