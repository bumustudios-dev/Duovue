package com.bumustudios.dualcam.camera

import android.os.Environment
import android.os.StatFs

/** Free room where the pictures and videos go (the phone's shared storage). */
object Storage {
    /** Instrumented tests only (debug builds): the free room the app is told. */
    @Volatile var debugFreeBytes: Long? = null

    fun freeBytes(): Long = debugFreeBytes ?: runCatching { StatFs(Environment.getExternalStorageDirectory().path).availableBytes }.getOrDefault(Long.MAX_VALUE)
}

/** A two-take video on its way: the camera screen hands the first take to Reaction and gets the finished video back. */
object TwoTake {
    /** Set by Reaction when it closes: the video to show as saved (the joined one, or the first take if the second was not made). */
    @Volatile var result: android.net.Uri? = null
    /** The first take, while the second one is being made. */
    @Volatile var firstTake: android.net.Uri? = null
    /** Longest first take, in ms. The second take is as long as the first. */
    const val MAX_MS = 60_000L

    /**
     * May the first take be deleted? Only when the joined video is really there (it opens and has a picture track) and holds
     * the first take as good as whole. A second take that was stopped early keeps the first take as a video of its own.
     */
    fun firstIsSpare(joinedMs: Long?, firstMs: Long?): Boolean =
        joinedMs != null && firstMs != null && joinedMs > 0 && firstMs > 0 && (joinedMs * 10 >= firstMs * 9 || firstMs - joinedMs <= 500)

    /** How long the video at [uri] is, read from the file itself; null when it cannot be opened, is empty or has no picture track. */
    fun readableMs(context: android.content.Context, uri: android.net.Uri): Long? = runCatching {
        val size = context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: return null
        if (size == 0L) return null
        val r = android.media.MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            if (r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == null) return null
            r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 }
        } finally { runCatching { r.release() } }
    }.getOrNull()

    /**
     * The second take is over. Checks the joined video, deletes the first take only if it is spare, and sets [result]:
     * the joined video, or null when it is not usable (the camera screen then shows the first take and says it is kept).
     */
    fun finish(context: android.content.Context, joined: android.net.Uri) {
        val first = firstTake
        val joinedMs = readableMs(context, joined)
        result = if (joinedMs != null) joined else null
        if (first == null || first == joined) return
        val spare = firstIsSpare(joinedMs, readableMs(context, first))
        // the camera screen may have taken the first take over in the meantime (the person left quickly): then it stays
        if (spare && firstTake == first) runCatching { context.contentResolver.delete(first, null, null) }
    }
}

/** Two pictures chosen in the gallery ("Join 2 photos"), waiting for the camera screen to join them. */
object JoinRequest {
    @Volatile var pending: Pair<android.net.Uri, android.net.Uri>? = null
}
