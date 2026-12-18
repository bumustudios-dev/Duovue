package com.bumustudios.dualcam.ui.gallery

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.camera.GalleryItem
import com.bumustudios.dualcam.camera.MediaSaver
import com.bumustudios.dualcam.reaction.ReactionActivity
import com.bumustudios.dualcam.studio.StudioActivity
import com.bumustudios.dualcam.ui.Routes
import com.bumustudios.dualcam.ui.components.AppBottomNav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private object ThumbCache : LruCache<String, Bitmap>(80)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(onNavigate: (String) -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<GalleryItem>?>(null) }
    var open by remember { mutableStateOf<GalleryItem?>(null) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(reload) { items = withContext(Dispatchers.IO) { MediaSaver.list(ctx) } }
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner) {
        var first = true
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) { if (first) first = false else reload++ } }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text(stringResource(R.string.nav_gallery)) }, colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)) },
        bottomBar = {
            Column(Modifier.navigationBarsPadding()) {
                AppBottomNav(currentRoute = Routes.GALLERY, onNavigate = onNavigate)
            }
        },
    ) { inner ->
        val list = items
        Box(Modifier.fillMaxSize().padding(inner)) {
            when {
                list == null -> {}
                list.isEmpty() -> Text(stringResource(R.string.gallery_empty), modifier = Modifier.align(Alignment.Center).padding(32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> LazyVerticalGrid(GridCells.Fixed(3), contentPadding = PaddingValues(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(list, key = { it.uri.toString() }) { item -> Thumb(item) { open = item } }
                }
            }
        }
    }

    open?.let { item ->
        Viewer(
            item,
            onClose = { open = null },
            onDeleted = { open = null; reload++ },
        )
    }
}

@Composable
private fun Thumb(item: GalleryItem, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(ThumbCache.get(item.uri.toString()), item.uri) {
        if (value == null) value = withContext(Dispatchers.IO) { loadThumb(ctx, item) }?.also { ThumbCache.put(item.uri.toString(), it) }
    }
    Box(Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = onClick)) {
        bmp?.let { Image(it.asImageBitmap(), item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        if (item.isVideo) {
            Row(Modifier.align(Alignment.BottomStart).padding(4.dp).background(Color(0x99000000), androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.padding(end = 2.dp))
                val s = item.durationMs / 1000
                Text("%d:%02d".format(s / 60, s % 60), color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun loadThumb(ctx: android.content.Context, item: GalleryItem): Bitmap? = runCatching {
    if (Build.VERSION.SDK_INT >= 29) ctx.contentResolver.loadThumbnail(item.uri, Size(320, 320), null)
    else {
        val path = ctx.contentResolver.query(item.uri, arrayOf(android.provider.MediaStore.MediaColumns.DATA), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: return@runCatching null
        if (item.isVideo) ThumbnailUtils.createVideoThumbnail(path, android.provider.MediaStore.Video.Thumbnails.MINI_KIND)
        else BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = 8 })
    }
}.getOrNull()

@Composable
private fun Viewer(item: GalleryItem, onClose: () -> Unit, onDeleted: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (item.isVideo) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { c -> VideoView(c).apply { setMediaController(MediaController(c).also { it.setAnchorView(this) }); setVideoURI(item.uri); setOnPreparedListener { start() } } },
                )
            } else {
                val bmp by produceState<Bitmap?>(null, item.uri) {
                    value = withContext(Dispatchers.IO) {
                        runCatching {
                            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            ctx.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, o) }
                            var sample = 1
                            while (o.outWidth / sample > 2048 || o.outHeight / sample > 2048) sample *= 2
                            ctx.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
                        }.getOrNull()
                    }
                }
                bmp?.let { Image(it.asImageBitmap(), item.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
            }
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val colors = IconButtonDefaults.iconButtonColors(containerColor = Color(0x66000000), contentColor = Color.White)
                IconButton(onClick = onClose, colors = colors) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back)) }
                Spacer(Modifier.weight(1f))
                if (item.isVideo) {
                    IconButton(onClick = { ctx.startActivity(StudioActivity.intent(ctx, item.uri, item.name)) }, colors = colors) { Icon(Icons.Rounded.ContentCut, stringResource(R.string.studio_open)) }
                    IconButton(onClick = { ctx.startActivity(ReactionActivity.intent(ctx, item.uri)) }, colors = colors) { Icon(Icons.Rounded.EmojiEmotions, stringResource(R.string.reaction_open_with)) }
                }
                IconButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType(if (item.isVideo) "video/mp4" else "image/jpeg")
                        .putExtra(Intent.EXTRA_STREAM, item.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching { ctx.startActivity(Intent.createChooser(send, null)) }
                }, colors = colors) { Icon(Icons.Rounded.Share, stringResource(R.string.cd_share)) }
                IconButton(onClick = { confirm = true }, colors = colors) { Icon(Icons.Rounded.Delete, stringResource(R.string.cd_delete)) }
            }
        }
        BackHandler { onClose() }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.delete_title)) },
            text = { Text(stringResource(R.string.delete_body)) },
            confirmButton = { TextButton(onClick = { confirm = false; scope.launch { if (withContext(Dispatchers.IO) { MediaSaver.delete(ctx, item) }) onDeleted() else failed = true } }) { Text(stringResource(R.string.cd_delete)) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (failed) {
        AlertDialog(onDismissRequest = { failed = false }, title = { Text(stringResource(R.string.delete_failed)) }, confirmButton = { TextButton(onClick = { failed = false }) { Text(stringResource(R.string.close)) } })
    }
}
