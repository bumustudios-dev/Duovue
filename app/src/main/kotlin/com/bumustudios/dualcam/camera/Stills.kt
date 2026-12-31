package com.bumustudios.dualcam.camera

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect

/** Turning a captured still into the picture the person saw. */
object Stills {
    /**
     * The part [crop] of [raw] (the camera's view port, in the sensor's orientation), turned upright by [rotation] degrees and
     * scaled so its long side is at most [maxLong]. [raw] is recycled when a new bitmap is made.
     */
    fun upright(raw: Bitmap, crop: Rect, rotation: Int, maxLong: Int): Bitmap {
        val c = cropWithin(raw.width, raw.height, crop.left, crop.top, crop.right, crop.bottom)
        val w = c[2] - c[0]; val h = c[3] - c[1]
        val scale = minOf(1f, maxLong.toFloat() / maxOf(w, h))
        if (rotation == 0 && scale == 1f && w == raw.width && h == raw.height) return raw
        val out = Bitmap.createBitmap(raw, c[0], c[1], w, h, Matrix().apply { postScale(scale, scale); postRotate(rotation.toFloat()) }, true)
        if (out !== raw) raw.recycle()
        return out
    }

    /** A picture from the photo picker: upright (its EXIF turn applied) and at most [maxLong] pixels on its long side. */
    fun fromPicker(context: android.content.Context, uri: android.net.Uri, maxLong: Int): Bitmap? = runCatching {
        val cr = context.contentResolver
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxLong) sample *= 2
        val raw = cr.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return@runCatching null
        val turn = cr.openInputStream(uri)?.use { androidx.exifinterface.media.ExifInterface(it).rotationDegrees } ?: 0
        upright(raw, Rect(0, 0, raw.width, raw.height), turn, maxLong)
    }.getOrNull()

    /** [l], [t], [r], [b] held inside a [w] x [h] image; the whole image when the rectangle is empty or outside. */
    fun cropWithin(w: Int, h: Int, l: Int, t: Int, r: Int, b: Int): IntArray {
        val cl = l.coerceIn(0, w); val ct = t.coerceIn(0, h); val cr = r.coerceIn(0, w); val cb = b.coerceIn(0, h)
        return if (cr - cl < 2 || cb - ct < 2) intArrayOf(0, 0, w, h) else intArrayOf(cl, ct, cr, cb)
    }
}
