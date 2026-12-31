package com.bumustudios.dualcam.ui.camera

import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.camera.CameraViewModel
import com.bumustudios.dualcam.camera.LayoutMode
import com.bumustudios.dualcam.camera.ResultInfo
import com.bumustudios.dualcam.camera.Thumbs
import com.bumustudios.dualcam.ui.theme.DuoBg
import com.bumustudios.dualcam.ui.theme.DuoInk
import com.bumustudios.dualcam.ui.theme.DuoLime
import com.bumustudios.dualcam.ui.theme.DuoMuted
import com.bumustudios.dualcam.ui.theme.DuoSurface
import com.bumustudios.dualcam.ui.theme.DuoSurfaceHigh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The result of a save: the picture, Share as the main button, and Next back to the camera. It opens by itself only after
 * the very first save; later a tap on the thumbnail opens it. For a two-shot photo both shots are still there, so the
 * layout can be changed after the shot ("Change the look"); the file is written again under the same name.
 */
@Composable
internal fun ResultScreen(r: ResultInfo, vm: CameraViewModel, relooking: Boolean, onClose: () -> Unit, onGallery: () -> Unit) {
    val ctx = LocalContext.current
    var picture by remember { mutableStateOf<Bitmap?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(r.uri, r.version) { picture = withContext(Dispatchers.IO) { Thumbs.load(ctx, r.uri, r.isVideo, 720) } }
    BackHandler(onBack = onClose)

    Column(Modifier.fillMaxSize().background(DuoBg).pointerInput(Unit) { detectTapGestures { } }.statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back), tint = Color.White) }
            Row(Modifier.weight(1f).semantics(mergeDescendants = true) { heading(); liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(DuoLime), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Check, null, tint = DuoInk, modifier = Modifier.size(16.dp)) }
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.res_saved), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
            }
            IconButton(onClick = onGallery) { Icon(Icons.Rounded.PhotoLibrary, stringResource(R.string.res_open_gallery), tint = DuoMuted) }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.cd_delete), tint = DuoMuted) }
        }

        // the picture takes the room that is left; everything under it keeps its size
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
            val bmp = picture
            if (bmp != null) {
                val said = stringResource(if (r.isVideo) R.string.res_video else R.string.res_picture)
                Box(Modifier.aspectRatio(bmp.width.toFloat() / bmp.height, matchHeightConstraintsFirst = true).clip(RoundedCornerShape(22.dp))) {
                    Image(bmp.asImageBitmap(), said, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    if (r.isVideo) {
                        val play = stringResource(R.string.res_play)
                        Box(Modifier.align(Alignment.Center).size(64.dp).glass(CircleShape).clickable(role = Role.Button) {
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(r.uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                        }.semantics { contentDescription = play }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(34.dp)) }
                    }
                }
            }
        }

        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (r.relook) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(DuoSurface).padding(horizontal = 10.dp, vertical = 12.dp)) {
                    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.res_look), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                        Text(stringResource(R.string.res_kept), style = MaterialTheme.typography.bodySmall, color = DuoMuted)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                        val current = LayoutChoice.of(r.spec.mode, r.spec.pipShape)
                        for (c in LayoutChoice.entries) {
                            if (c == LayoutChoice.ONE) continue
                            LayoutOption(c, layoutName(c), c == current, onDark = true) { if (!relooking) vm.relook { it.copy(mode = c.mode, pipShape = c.shape ?: it.pipShape) } }
                        }
                        val swap = stringResource(R.string.res_swap)
                        Column(
                            Modifier.defaultMinSize(minWidth = 56.dp, minHeight = 56.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { if (!relooking) vm.relook { it.copy(swapped = !it.swapped) } }
                                .semantics(mergeDescendants = true) { contentDescription = swap }.padding(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(Modifier.size(40.dp, 54.dp).clip(RoundedCornerShape(9.dp)).background(DuoSurfaceHigh), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Cameraswitch, null, tint = Color.White, modifier = Modifier.size(22.dp)) }
                            Text(swap, color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = linesFor(swap), autoSize = shrink(MaterialTheme.typography.labelSmall), textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 68.dp).clearAndSetSemantics { })
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BigButton(Icons.Rounded.IosShare, stringResource(R.string.res_share), lime = true, modifier = Modifier.weight(1.7f)) {
                    val send = Intent(Intent.ACTION_SEND).setType(if (r.isVideo) "video/mp4" else "image/jpeg").putExtra(Intent.EXTRA_STREAM, r.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching { ctx.startActivity(Intent.createChooser(send, null)) }
                }
                BigButton(Icons.Rounded.PhotoCamera, stringResource(R.string.res_next), lime = false, modifier = Modifier.weight(1f), onClick = onClose)
            }
            if (r.first) {
                // said once, at the first save: what a person fears to lose when they think of removing the app
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DuoSurface).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.VerifiedUser, null, tint = DuoLime, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.res_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            text = { Text(stringResource(R.string.res_delete_q)) },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteResult() }) { Text(stringResource(R.string.cd_delete)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
internal fun BigButton(icon: ImageVector, label: String, lime: Boolean, modifier: Modifier = Modifier, said: String? = null, onClick: () -> Unit) {
    val tint = if (lime) DuoInk else Color.White
    Row(
        modifier.heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp)).background(if (lime) DuoLime else DuoSurfaceHigh).clickable(onClick = onClick, role = Role.Button)
            .then(if (said != null) Modifier.clearAndSetSemantics { contentDescription = said; role = Role.Button; onClick { onClick(); true } } else Modifier).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(8.dp))
        Text(label, color = tint, style = MaterialTheme.typography.titleMedium, maxLines = linesFor(label), autoSize = shrink(MaterialTheme.typography.titleMedium), textAlign = TextAlign.Center)
    }
}
