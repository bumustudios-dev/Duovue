package com.bumustudios.dualcam.reaction

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Handler
import android.view.Surface
import com.bumustudios.dualcam.studio.gl.SlotRenderer
import com.bumustudios.dualcam.studio.gl.Tex
import java.io.IOException

/**
 * The picked clip's picture, played on the Reaction clock. A decoder thread keeps up to [MAX_HELD] decoded frames ready;
 * the GL thread releases the one that is due ([renderUpTo]) and picks it up with [latch] once it has arrived.
 */
class ClipVideo(context: Context, uri: Uri, private val texId: Int, glHandler: Handler) {
    private val extractor = MediaExtractor()
    private val codec: MediaCodec
    private val st = SurfaceTexture(texId)
    private val surface: Surface
    private val width: Int
    private val height: Int
    private val st4 = FloatArray(16)
    @Volatile private var newFrame = false
    @Volatile private var stop = false
    @Volatile private var outputEos = false
    @Volatile var failed: String? = null
        private set
    private class Held(val idx: Int, val pts: Long, val eos: Boolean)
    private val held = ArrayDeque<Held>()
    private val thread: Thread
    /** Presentation time of the last frame released to the screen; -1 before the first. */
    @Volatile var renderedPts = -1L
        private set
    private var hasFrame = false
    /** Clip length, from the container; 0 if it does not say. */
    val durationUs: Long

    init {
        extractor.setDataSource(context, uri, null)
        val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            ?: throw IOException("no video track")
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
        width = format.getInteger(MediaFormat.KEY_WIDTH); height = format.getInteger(MediaFormat.KEY_HEIGHT)
        st.setDefaultBufferSize(width, height)
        st.setOnFrameAvailableListener({ newFrame = true }, glHandler)
        surface = Surface(st)
        codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, surface, null, 0)
        codec.start()
        thread = Thread({ decodeLoop() }, "reaction-clip-video").also { it.start() }
    }

    /** The texture for drawing; null until the first frame arrived. */
    fun tex(): Tex? = if (!hasFrame) null else SlotRenderer.upright(st4, width, height).let { (w, h) -> Tex(texId, st4, w, h, false) }

    /** GL thread: takes a frame that arrived into the texture. */
    fun latch() {
        if (!newFrame) return
        newFrame = false
        runCatching { st.updateTexImage(); st.getTransformMatrix(st4); hasFrame = true }
    }

    /**
     * GL thread: sends the newest decoded frame with time <= [t] to the texture, dropping older ones. Before the first
     * frame was shown, the first one goes out whatever its time (the still picture before recording).
     */
    fun renderUpTo(t: Long) {
        var chosen: Held? = null
        synchronized(held) {
            while (held.isNotEmpty()) {
                val h = held.first()
                if (h.pts <= t || (chosen == null && renderedPts < 0)) {
                    held.removeFirst()
                    chosen?.let { runCatching { codec.releaseOutputBuffer(it.idx, false) } }
                    chosen = h
                    if (renderedPts < 0 && h.pts > t) break
                } else break
            }
        }
        chosen?.let { runCatching { codec.releaseOutputBuffer(it.idx, true) }; renderedPts = it.pts }
    }

    /** Every frame has been shown. */
    val ended get() = outputEos && synchronized(held) { held.isEmpty() }

    private fun decodeLoop() {
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        try {
            while (!stop && !outputEos) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(2_000)
                    if (i >= 0) {
                        val n = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else { codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0); extractor.advance() }
                    }
                }
                if (synchronized(held) { held.size } >= MAX_HELD) { Thread.sleep(3); continue }
                val o = codec.dequeueOutputBuffer(info, 3_000)
                if (o >= 0) {
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    if (info.size > 0) synchronized(held) { held.addLast(Held(o, info.presentationTimeUs, eos)) }
                    else codec.releaseOutputBuffer(o, false)
                    if (eos) outputEos = true
                }
            }
        } catch (t: Throwable) {
            if (!stop) { failed = t.message ?: "clip"; outputEos = true }
        }
    }

    fun release() {
        stop = true
        runCatching { thread.join(1000) }
        synchronized(held) { held.forEach { runCatching { codec.releaseOutputBuffer(it.idx, false) } }; held.clear() }
        runCatching { codec.stop() }; runCatching { codec.release() }
        runCatching { extractor.release() }
        runCatching { surface.release() }; runCatching { st.release() }
    }

    companion object { private const val MAX_HELD = 3 }
}

/**
 * Mono PCM at the recording rate, indexed by absolute sample number from the clip's start, written by the clip's audio
 * decoder and read by the mixer (by timestamp) and the headphone monitor (in order). Missing samples read as silence.
 */
class PcmStore(private val maxAheadSamples: Int) {
    private var buf = FloatArray(1 shl 16)
    private var base = 0L       // absolute index of buf[0]
    private var size = 0
    private var started = false
    private val lock = Object()
    @Volatile var closed = false
        private set

    /** Index just after the last stored sample. */
    val end get() = synchronized(lock) { base + size }

    fun append(firstIndex: Long?, samples: FloatArray) = synchronized(lock) {
        if (!started) { base = (firstIndex ?: 0L).coerceAtLeast(0); size = 0; started = true }
        if (size + samples.size > buf.size) {
            var cap = buf.size
            while (size + samples.size > cap) cap *= 2
            buf = buf.copyOf(cap)
        }
        System.arraycopy(samples, 0, buf, size, samples.size)
        size += samples.size
        lock.notifyAll()
    }

    /** [n] samples from absolute index [from]; silence where nothing is stored. */
    fun read(from: Long, n: Int): FloatArray = synchronized(lock) {
        val out = FloatArray(n)
        for (i in 0 until n) {
            val k = from + i - base
            if (k in 0 until size) out[i] = buf[k.toInt()]
        }
        out
    }

    /** Forgets everything before [index] (both readers are past it). */
    fun dropBefore(index: Long) = synchronized(lock) {
        val k = (index - base).coerceIn(0, size.toLong()).toInt()
        if (k == 0) return@synchronized
        System.arraycopy(buf, k, buf, 0, size - k)
        size -= k; base += k
        lock.notifyAll()
    }

    /** Blocks the writer while it is more than [maxAheadSamples] ahead of what was dropped. */
    fun awaitRoom(isStopped: () -> Boolean) = synchronized(lock) {
        while (size > maxAheadSamples && !isStopped() && !closed) lock.wait(50)
    }

    fun close() = synchronized(lock) { closed = true; lock.notifyAll() }
}

/** Decodes the clip's sound to mono at [outRate] into a [PcmStore]. A clip without sound simply leaves it empty. */
class ClipAudio(private val context: Context, private val uri: Uri, private val outRate: Int, val store: PcmStore) {
    @Volatile private var stop = false
    private val thread = Thread({ runCatching { decode() } }, "reaction-clip-audio")

    fun start() = thread.start()

    private fun decode() {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(context, uri, null)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return
            ex.selectTrack(track)
            val f = ex.getTrackFormat(track)
            val c = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(f, null, null, 0); c.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var resampler = AudioMath.Resampler(rate, outRate)
            var first = true
            var shorts = ShortArray(8192)
            while (!stop) {
                if (!inputDone) {
                    val i = c.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (n < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else { c.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    channels = c.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    rate = c.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    resampler = AudioMath.Resampler(rate, outRate)
                } else if (o >= 0) {
                    if (info.size > 0) {
                        val b = c.getOutputBuffer(o)!!
                        b.position(info.offset); b.limit(info.offset + info.size)
                        val count = info.size / 2
                        if (shorts.size < count) shorts = ShortArray(count)
                        b.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().get(shorts, 0, count)
                        val mono = resampler.process(AudioMath.toMono(shorts, count, channels.coerceAtLeast(1)))
                        val firstIndex = if (first) info.presentationTimeUs * outRate / 1_000_000L else null
                        first = false
                        store.append(firstIndex, mono)
                    }
                    c.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    store.awaitRoom { stop }
                }
            }
        } finally {
            runCatching { codec?.stop() }; runCatching { codec?.release() }
            ex.release()
        }
    }

    fun release() { stop = true; store.close(); runCatching { thread.join(1000) } }
}
