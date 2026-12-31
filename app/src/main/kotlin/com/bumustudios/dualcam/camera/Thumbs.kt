package com.bumustudios.dualcam.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Size

/** Small pictures of saved photos and videos, for the thumbnail next to the shutter and the result screen. */
object Thumbs {
    /** A picture of [uri] about [px] pixels on its short side, or null when it cannot be read. Call off the main thread. */
    fun load(context: Context, uri: Uri, isVideo: Boolean, px: Int): Bitmap? = runCatching {
        val cr = context.contentResolver
        if (isVideo) {
            if (Build.VERSION.SDK_INT >= 29) return@runCatching cr.loadThumbnail(uri, Size(px, px * 16 / 9), null)
            val r = MediaMetadataRetriever()
            try { r.setDataSource(context, uri); r.getFrameAtTime(0) } finally { r.release() }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= px) sample *= 2
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        }
    }.getOrNull()
}
