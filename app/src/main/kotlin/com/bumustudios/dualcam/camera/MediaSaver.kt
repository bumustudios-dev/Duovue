package com.bumustudios.dualcam.camera

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File

/** A saved capture as the gallery lists it. */
data class GalleryItem(val uri: Uri, val isVideo: Boolean, val name: String, val dateMillis: Long, val durationMs: Long)

/** A video being written: the muxer writes to [pfd] (API 29+) or [path]; [finish] publishes it to the Gallery. */
class VideoOutput(val uri: Uri, val pfd: ParcelFileDescriptor?, val path: String?, private val context: Context) {
    fun finish(success: Boolean): Uri? {
        runCatching { pfd?.close() }
        val cr = context.contentResolver
        if (!success) { runCatching { cr.delete(uri, null, null) }; path?.let { File(it).delete() }; return null }
        if (Build.VERSION.SDK_INT >= 29) {
            cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } else {
            val f = path?.let { File(it) }
            cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.SIZE, f?.length() ?: 0L) }, null, null)
        }
        return uri
    }
}

/** Writes into MediaStore: Pictures/Duovue and Movies/Duovue, visible in the Gallery. API < 29 needs WRITE_EXTERNAL_STORAGE. */
object MediaSaver {

    fun savePhoto(context: Context, bitmap: Bitmap, quality: Int = 95, now: Long = System.currentTimeMillis()): Uri? {
        val cr = context.contentResolver
        val name = uniqueName(cr, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, Naming.photoName(now))
        val uri = newEntry(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, name, "image/jpeg", Naming.PICTURES_DIR, Environment.DIRECTORY_PICTURES, now)
            ?: return null
        return try {
            val ok = if (Build.VERSION.SDK_INT >= 29) {
                cr.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) } ?: false
            } else {
                val f = fileOf(cr, uri) ?: return null
                f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }
            }
            if (!ok) throw IllegalStateException("compress")
            publish(context, uri, Build.VERSION.SDK_INT < 29)
            uri
        } catch (t: Throwable) {
            runCatching { cr.delete(uri, null, null) }
            null
        }
    }

    /** Writes [bitmap] over a photo this app saved before (the result screen's "Change the look"). The name and the date stay. */
    fun overwritePhoto(context: Context, uri: Uri, bitmap: Bitmap, quality: Int = 95): Boolean = runCatching {
        context.contentResolver.openOutputStream(uri, "wt")?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) } ?: false
    }.getOrDefault(false)

    /** A new video file in Movies/Duovue. [suffix] tells the files of a two-file recording apart ("_back", "_front"). */
    fun openVideo(context: Context, now: Long = System.currentTimeMillis(), suffix: String = ""): VideoOutput? {
        val cr = context.contentResolver
        val name = uniqueName(cr, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, Naming.videoName(now, suffix = suffix))
        val uri = newEntry(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, name, "video/mp4", Naming.MOVIES_DIR, Environment.DIRECTORY_MOVIES, now)
            ?: return null
        return try {
            if (Build.VERSION.SDK_INT >= 29) VideoOutput(uri, cr.openFileDescriptor(uri, "rw"), null, context)
            else VideoOutput(uri, null, fileOf(cr, uri)?.path, context)
        } catch (t: Throwable) { runCatching { cr.delete(uri, null, null) }; null }
    }

    private fun newEntry(context: Context, collection: Uri, name: String, mime: String, relDir: String, publicDir: String, now: Long): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.DATE_ADDED, now / 1000)
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, relDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(publicDir), Naming.FOLDER)
                if (!dir.exists() && !dir.mkdirs()) return null
                @Suppress("DEPRECATION")
                put(MediaStore.MediaColumns.DATA, File(dir, name).path)
            }
        }
        return runCatching { context.contentResolver.insert(collection, values) }.getOrNull()
    }

    private fun publish(context: Context, uri: Uri, legacy: Boolean) {
        if (!legacy) context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    }

    @Suppress("DEPRECATION")
    private fun fileOf(cr: ContentResolver, uri: Uri): File? =
        cr.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { if (it.moveToFirst()) File(it.getString(0)) else null }

    /** A display name not yet used in our folder. */
    private fun uniqueName(cr: ContentResolver, collection: Uri, wanted: String): String {
        var n = 0
        while (n < 100) {
            val candidate = Naming.withCollisionSuffix(wanted, n)
            val taken = cr.query(collection, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), "${MediaStore.MediaColumns.DISPLAY_NAME}=?", arrayOf(candidate), null)?.use { it.count > 0 } ?: false
            if (!taken) return candidate
            n++
        }
        return wanted
    }

    /** Our photos and videos, newest first. */
    fun list(context: Context): List<GalleryItem> {
        val out = ArrayList<GalleryItem>()
        fun query(collection: Uri, video: Boolean) {
            val proj = buildList {
                add(MediaStore.MediaColumns._ID); add(MediaStore.MediaColumns.DISPLAY_NAME); add(MediaStore.MediaColumns.DATE_ADDED)
                if (video) add(MediaStore.Video.VideoColumns.DURATION)
            }.toTypedArray()
            val (sel, args) = if (Build.VERSION.SDK_INT >= 29) {
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?" to arrayOf((if (video) Naming.MOVIES_DIR else Naming.PICTURES_DIR) + "/%")
            } else {
                @Suppress("DEPRECATION") ("${MediaStore.MediaColumns.DATA} LIKE ?" to arrayOf("%/${Naming.FOLDER}/%"))
            }
            runCatching {
                context.contentResolver.query(collection, proj, sel, args, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
                    while (c.moveToNext()) {
                        val name = c.getString(1) ?: ""
                        out += GalleryItem(ContentUris.withAppendedId(collection, c.getLong(0)), video, name, Naming.timeOf(name) ?: (c.getLong(2) * 1000), if (video) c.getLong(3) else 0L)
                    }
                }
            }
        }
        query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false)
        query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true)
        // newest first; two made in the same second: the one added later first
        return out.sortedWith(compareByDescending<GalleryItem> { it.dateMillis }.thenByDescending { it.uri.lastPathSegment?.toLongOrNull() ?: 0L })
    }

    fun delete(context: Context, item: GalleryItem): Boolean =
        runCatching { context.contentResolver.delete(item.uri, null, null) > 0 }.getOrDefault(false)
}
