package com.bumustudios.dualcam.studio.media

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.bumustudios.dualcam.studio.FrameIndex
import java.io.IOException

/** What Studio needs to know about one file before decoding it. */
class MediaInfo(
    val uri: Uri,
    val frames: FrameIndex,
    val width: Int,
    val height: Int,
    val rotation: Int,
    val hasAudio: Boolean,
) {
    /** Size as it is seen, rotation applied. */
    val displayW get() = if (rotation % 180 != 0) height else width
    val displayH get() = if (rotation % 180 != 0) width else height
}

object MediaIndex {
    /** Reads the video track's sample table (times and sync flags) without decoding. Throws for a file without video. */
    fun scan(context: Context, uri: Uri): MediaInfo {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(context, uri, null)
            var video = -1; var audio = false
            for (i in 0 until ex.trackCount) {
                val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") && video < 0) video = i
                if (mime.startsWith("audio/")) audio = true
            }
            if (video < 0) throw IOException("no video track")
            val f = ex.getTrackFormat(video)
            ex.selectTrack(video)
            ex.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var pts = LongArray(4096); var sync = BooleanArray(4096); var n = 0
            while (true) {
                val t = ex.sampleTime
                if (t < 0) break
                if (n == pts.size) { pts = pts.copyOf(n * 2); sync = sync.copyOf(n * 2) }
                pts[n] = t; sync[n] = ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0; n++
                if (!ex.advance()) break
            }
            if (n == 0) throw IOException("empty video track")
            val rotation = if (f.containsKey(MediaFormat.KEY_ROTATION)) f.getInteger(MediaFormat.KEY_ROTATION) else 0
            return MediaInfo(uri, FrameIndex(pts.copyOf(n), sync.copyOf(n)), f.getInteger(MediaFormat.KEY_WIDTH), f.getInteger(MediaFormat.KEY_HEIGHT), (rotation % 360 + 360) % 360, audio)
        } finally {
            ex.release()
        }
    }
}
