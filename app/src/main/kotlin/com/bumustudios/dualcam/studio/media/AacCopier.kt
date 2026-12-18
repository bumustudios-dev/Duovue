package com.bumustudios.dualcam.studio.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.bumustudios.dualcam.studio.TimelineMath
import java.nio.ByteBuffer

/**
 * Copies the compressed audio of [uri] between [startUs] (inclusive) and [endUs] (exclusive) into a muxer without
 * re-encoding: each AAC frame (1024 samples, about 21 ms) is kept or dropped whole. Output times start at zero.
 */
class AacCopier(context: Context, uri: Uri, private val startUs: Long, private val endUs: Long) {
    private val ex = MediaExtractor()
    val format: MediaFormat?
    private val buf: ByteBuffer
    private val info = MediaCodec.BufferInfo()
    private var done = false
    private var lastOut = -1L

    init {
        ex.setDataSource(context, uri, null)
        val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        format = track?.let { ex.getTrackFormat(it) }
        val max = format?.takeIf { it.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE) }?.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) ?: 0
        buf = ByteBuffer.allocateDirect(maxOf(max, 64 * 1024))
        if (track != null) {
            ex.selectTrack(track)
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        } else done = true
    }

    /** Writes every kept sample whose source time is before [untilUs] (the video written so far). */
    fun writeUntil(muxer: MediaMuxer, track: Int, untilUs: Long) {
        while (!done) {
            val t = ex.sampleTime
            if (t < 0 || t >= endUs) { done = true; return }
            if (t >= untilUs) return
            if (TimelineMath.keepAudio(t, startUs, endUs)) {
                buf.clear()
                val n = ex.readSampleData(buf, 0)
                if (n > 0) {
                    var out = TimelineMath.outPts(t, startUs)
                    if (out <= lastOut) out = lastOut + 1
                    lastOut = out
                    info.set(0, n, out, if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    muxer.writeSampleData(track, buf, info)
                }
            }
            if (!ex.advance()) { done = true; return }
        }
    }

    fun release() { runCatching { ex.release() } }
}
