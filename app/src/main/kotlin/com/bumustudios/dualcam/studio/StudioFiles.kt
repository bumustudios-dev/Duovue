package com.bumustudios.dualcam.studio

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.bumustudios.dualcam.camera.Naming

/** The files of one recording, as far as they exist: composite, back camera and front camera. */
data class RecordingSet(val composite: Uri?, val back: Uri?, val front: Uri?) {
    /** Both cameras are there as their own files, so the layout can be chosen again. */
    val canRelayout get() = back != null && front != null
}

/** Which file of a recording a name is. */
enum class Part { COMPOSITE, BACK, FRONT }

/**
 * Two-file recording saves `VID_Duovue_<ts>.mp4`, `VID_Duovue_<ts>_back.mp4` and `VID_Duovue_<ts>_front.mp4` (see
 * docs/COORD.md). These helpers find the other files of a recording from any one of them, by name only.
 */
object StudioFiles {
    const val BACK_SUFFIX = "_back"
    const val FRONT_SUFFIX = "_front"

    data class Parsed(val key: String, val part: Part)

    /**
     * The recording key of a file name, and which part it is. "VID_Duovue_20261214_101010_front (1).mp4" gives
     * ("VID_Duovue_20261214_101010 (1)", FRONT): a collision number belongs to the whole set.
     */
    fun parse(name: String): Parsed {
        var stem = name.substringBeforeLast('.', name)
        val collision = Regex(""" \(\d+\)$""").find(stem)?.value ?: ""
        stem = stem.removeSuffix(collision)
        val part = when {
            stem.endsWith(BACK_SUFFIX) -> Part.BACK
            stem.endsWith(FRONT_SUFFIX) -> Part.FRONT
            else -> Part.COMPOSITE
        }
        stem = stem.removeSuffix(BACK_SUFFIX).removeSuffix(FRONT_SUFFIX)
        return Parsed(stem + collision, part)
    }

    /** The name of [part] in the recording [key] (the inverse of [parse]). */
    fun nameOf(key: String, part: Part): String {
        val collision = Regex(""" \(\d+\)$""").find(key)?.value ?: ""
        val base = key.removeSuffix(collision)
        val suffix = when (part) { Part.COMPOSITE -> ""; Part.BACK -> BACK_SUFFIX; Part.FRONT -> FRONT_SUFFIX }
        return "$base$suffix$collision.mp4"
    }

    /** Groups display names into recordings: key to the parts present. */
    fun group(names: Collection<String>): Map<String, Map<Part, String>> =
        names.map { parse(it) to it }.groupBy({ it.first.key }, { it.first.part to it.second }).mapValues { it.value.toMap() }

    /** The recording [uri] belongs to, looked up in our Movies folder. A file that is not ours stands alone. */
    fun findSet(context: Context, uri: Uri, displayName: String?): RecordingSet {
        val name = displayName ?: queryName(context, uri) ?: return RecordingSet(uri, null, null)
        val p = parse(name)
        fun find(part: Part): Uri? = if (part == p.part) uri else queryByName(context, nameOf(p.key, part))
        return RecordingSet(find(Part.COMPOSITE), find(Part.BACK), find(Part.FRONT))
    }

    fun queryName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()

    private fun queryByName(context: Context, name: String): Uri? = runCatching {
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val (sel, args) = if (Build.VERSION.SDK_INT >= 29) {
            "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?" to arrayOf(name, Naming.MOVIES_DIR + "/%")
        } else {
            "${MediaStore.MediaColumns.DISPLAY_NAME}=?" to arrayOf(name)
        }
        context.contentResolver.query(collection, arrayOf(MediaStore.MediaColumns._ID), sel, args, null)?.use {
            if (it.moveToFirst()) ContentUris.withAppendedId(collection, it.getLong(0)) else null
        }
    }.getOrNull()
}
