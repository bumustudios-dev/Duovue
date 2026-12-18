package com.bumustudios.dualcam.studio.media

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock

/**
 * Sound for the Studio preview: decodes the audio track from [fromUs] and plays it, and is the clock the picture follows
 * ([positionUs]), so the preview is in sync the way the exported file will be. Without a usable audio track it is a plain
 * wall clock. One instance per play; [stop] ends it.
 */
class PreviewAudio(private val context: Context, private val uri: Uri?, private val fromUs: Long) {
    @Volatile private var stopped = false
    @Volatile private var track: AudioTrack? = null
    @Volatile private var rate = 0
    @Volatile private var baseUs = fromUs
    private val startedAt = SystemClock.elapsedRealtimeNanos()
    @Volatile private var wallClock = uri == null
    private val thread = Thread({ runCatching { play() }.onFailure { wallClock = true } }, "studio-audio")

    fun start() { if (!wallClock) thread.start() }

    /** Where playback is, in source time. */
    fun positionUs(): Long {
        if (wallClock) return fromUs + (SystemClock.elapsedRealtimeNanos() - startedAt) / 1000
        val t = track ?: return fromUs
        val r = rate.takeIf { it > 0 } ?: return fromUs
        val frames = t.playbackHeadPosition.toLong() and 0xFFFFFFFFL
        return baseUs + frames * 1_000_000L / r
    }

    fun stop() {
        stopped = true
        runCatching { track?.pause(); track?.flush() }
        runCatching { thread.join(500) }
        runCatching { track?.release() }
        track = null
    }

    private fun play() {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(context, uri!!, null)
            val i = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            if (i == null) { wallClock = true; return }
            ex.selectTrack(i)
            ex.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val f = ex.getTrackFormat(i)
            val c = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(f, null, null, 0); c.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var first = true
            while (!stopped) {
                if (!inputDone) {
                    val idx = c.dequeueInputBuffer(5_000)
                    if (idx >= 0) {
                        val n = ex.readSampleData(c.getInputBuffer(idx)!!, 0)
                        if (n < 0) { c.queueInputBuffer(idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else { c.queueInputBuffer(idx, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 5_000)
                if (o >= 0) {
                    if (info.size > 0) {
                        if (track == null) openTrack(c.outputFormat)
                        val t = track ?: return
                        if (first) { baseUs = info.presentationTimeUs; first = false; t.play() }
                        val b = c.getOutputBuffer(o)!!
                        b.position(info.offset); b.limit(info.offset + info.size)
                        val arr = ByteArray(info.size); b.get(arr)
                        t.write(arr, 0, arr.size)   // blocking: paces the decoder
                    }
                    c.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        } finally {
            runCatching { codec?.stop() }; runCatching { codec?.release() }
            ex.release()
        }
    }

    private fun openTrack(f: MediaFormat) {
        val r = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val mask = if (ch >= 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        if (ch > 2) { wallClock = true; return }
        val min = AudioTrack.getMinBufferSize(r, mask, AudioFormat.ENCODING_PCM_16BIT)
        track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(r).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(min * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        rate = r
    }
}
