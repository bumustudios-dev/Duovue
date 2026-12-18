package com.bumustudios.dualcam.studio.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import com.bumustudios.dualcam.camera.MediaSaver
import com.bumustudios.dualcam.camera.VideoOutput
import com.bumustudios.dualcam.studio.CopyRange
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Free "Quick trim": copies every track of [uri] between two sync frames into a new MP4, without decoding or
 * re-encoding, so it is lossless and takes about as long as copying the file. The range comes from
 * [com.bumustudios.dualcam.studio.TimelineMath.quickRange]. The original is never touched.
 */
object QuickTrim {
    fun run(context: Context, uri: Uri, range: CopyRange, openOutput: () -> VideoOutput? = { MediaSaver.openVideo(context) }, isCancelled: () -> Boolean = { false }, onProgress: (Float) -> Unit = {}): Uri {
        val ex = MediaExtractor()
        var out: VideoOutput? = null
        var muxer: MediaMuxer? = null
        var ok = false
        try {
            ex.setDataSource(context, uri, null)
            out = openOutput() ?: throw IOException("output")
            val o = out
            muxer = if (o.pfd != null && Build.VERSION.SDK_INT >= 26) MediaMuxer(o.pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            else MediaMuxer(o.path!!, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val map = HashMap<Int, Int>()
            var maxSize = 256 * 1024
            var videoEnd = 0L
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
                if (mime.startsWith("video/") && f.containsKey(MediaFormat.KEY_ROTATION)) muxer.setOrientationHint(f.getInteger(MediaFormat.KEY_ROTATION))
                if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) maxSize = maxOf(maxSize, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                if (f.containsKey(MediaFormat.KEY_DURATION)) videoEnd = maxOf(videoEnd, f.getLong(MediaFormat.KEY_DURATION))
                ex.selectTrack(i)
                map[i] = muxer.addTrack(f)
            }
            if (map.isEmpty()) throw IOException("no tracks")
            muxer.start()
            // Sync frame first: every selected track is positioned at or before the start (audio frames are all sync).
            ex.seekTo(range.startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val buf = ByteBuffer.allocateDirect(maxSize)
            val info = MediaCodec.BufferInfo()
            val last = HashMap<Int, Long>()
            val end = if (range.endUs == Long.MAX_VALUE) Long.MAX_VALUE else range.endUs
            val span = ((if (end == Long.MAX_VALUE) videoEnd else end) - range.startUs).coerceAtLeast(1)
            var n = 0
            while (true) {
                if (isCancelled()) throw StudioExporter.CancelledException()
                val track = ex.sampleTrackIndex
                if (track < 0) break
                val t = ex.sampleTime
                if (t >= range.startUs && t < end) {
                    buf.clear()
                    val size = ex.readSampleData(buf, 0)
                    if (size > 0) {
                        var pts = t - range.startUs
                        val prev = last[track]
                        if (prev != null && pts <= prev && !isVideo(ex, track)) pts = prev + 1
                        last[track] = pts
                        info.set(0, size, pts, if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        muxer.writeSampleData(map.getValue(track), buf, info)
                    }
                    if (++n % 30 == 0) onProgress(((t - range.startUs).toFloat() / span).coerceIn(0f, 1f))
                }
                if (!ex.advance()) break
            }
            muxer.stop()
            ok = true
        } finally {
            runCatching { if (!ok) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { ex.release() }
            if (!ok) out?.finish(false)
        }
        onProgress(1f)
        return out.finish(true) ?: throw IOException("save")
    }

    private fun isVideo(ex: MediaExtractor, track: Int) = ex.getTrackFormat(track).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
}
