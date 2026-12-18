package com.bumustudios.dualcam.studio.media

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
 * Decodes the video track of [uri] into an external texture, frame-accurately: [showAt] makes the texture hold the last
 * frame whose presentation time is <= t (a frame stays on screen until the next one is due), decoding forward and
 * skipping frames without drawing them. Seeking goes to the sync frame before the target and decodes forward.
 *
 * All calls on the GL thread that owns [texId]. [frameHandler] runs the SurfaceTexture callbacks; it must be another
 * thread, because [showAt] waits for them.
 */
class SurfaceDecoder(context: Context, uri: Uri, private val texId: Int, frameHandler: Handler, private val mirror: Boolean = false) {
    private val extractor = MediaExtractor()
    private val codec: MediaCodec
    private val st = SurfaceTexture(texId)
    private val surface: Surface
    val format: MediaFormat
    private val width: Int
    private val height: Int
    private val st4 = FloatArray(16)
    private val info = MediaCodec.BufferInfo()
    private val lock = Object()
    private var frameReady = false

    private var inputDone = false
    private var outputDone = false
    private var pendingIdx = -1
    private var pendingPts = 0L
    private var pendingEos = false

    /** Presentation time of the frame in the texture; -1 before the first one. */
    var shownPts = -1L
        private set

    init {
        extractor.setDataSource(context, uri, null)
        val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            ?: throw IOException("no video track")
        extractor.selectTrack(track)
        format = extractor.getTrackFormat(track)
        width = format.getInteger(MediaFormat.KEY_WIDTH); height = format.getInteger(MediaFormat.KEY_HEIGHT)
        st.setDefaultBufferSize(width, height)
        st.setOnFrameAvailableListener({ synchronized(lock) { frameReady = true; lock.notifyAll() } }, frameHandler)
        surface = Surface(st)
        // The format carries rotation-degrees: a decoder with a Surface output applies it, and the SurfaceTexture
        // transform then turns the picture upright.
        codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, surface, null, 0)
        codec.start()
    }

    /** The texture as the renderer needs it; null until a frame has been shown. */
    fun tex(): Tex? {
        if (shownPts < 0) return null
        val (w, h) = SlotRenderer.upright(st4, width, height)
        return Tex(texId, st4, w, h, mirror)
    }

    /** Positions the decoder so that the next [showAt] starts from the sync frame at or before [t]. */
    fun seek(t: Long) {
        if (pendingIdx >= 0) { codec.releaseOutputBuffer(pendingIdx, false); pendingIdx = -1 }
        extractor.seekTo(t.coerceAtLeast(0), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        codec.flush()
        inputDone = false; outputDone = false; pendingEos = false
    }

    /**
     * Shows the last frame with presentation time <= [t], decoding forward from where the decoder is. Returns true when
     * the texture changed. A frame later than [t] is kept for the next call, so playing forward never decodes twice.
     */
    fun showAt(t: Long): Boolean {
        var held = -1; var heldPts = 0L
        while (true) {
            if (pendingIdx < 0 && !nextOutput()) break
            // Before anything was ever shown, the first frame is better than black even if it is a little late.
            val take = pendingPts <= t || (held < 0 && shownPts < 0)
            if (!take) break
            if (held >= 0) codec.releaseOutputBuffer(held, false)
            held = pendingIdx; heldPts = pendingPts; pendingIdx = -1
            if (pendingEos) { outputDone = true; break }
            if (heldPts > t) break
        }
        if (held < 0) return false
        synchronized(lock) { frameReady = false }
        codec.releaseOutputBuffer(held, true)
        awaitFrame()
        st.updateTexImage()
        st.getTransformMatrix(st4)
        shownPts = heldPts
        return true
    }

    /** True once every frame has been taken out of the decoder. */
    val ended get() = outputDone && pendingIdx < 0

    /** Presentation time of the next frame the decoder holds, or null when none is decoded yet (or at the end). */
    fun peekNext(): Long? { if (pendingIdx < 0 && !nextOutput()) return null; return pendingPts }

    /** Shows the next frame in presentation order, whatever its time; returns it, or null at the end of the video. */
    fun showNext(): Long? {
        val pts = peekNext() ?: return null
        return if (showAt(pts)) shownPts else null
    }

    private fun awaitFrame() {
        synchronized(lock) {
            val deadline = System.nanoTime() + FRAME_WAIT_NS
            while (!frameReady) {
                val left = (deadline - System.nanoTime()) / 1_000_000
                if (left <= 0) throw IOException("decoder frame timeout")
                lock.wait(left)
            }
            frameReady = false
        }
    }

    /** Decodes until one output frame is pending. False at the end of the stream. */
    private fun nextOutput(): Boolean {
        if (outputDone) return false
        var idle = 0
        while (true) {
            if (!inputDone) feed()
            val idx = codec.dequeueOutputBuffer(info, 5_000)
            when {
                idx >= 0 -> {
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    if (info.size == 0 && eos) { codec.releaseOutputBuffer(idx, false); outputDone = true; return false }
                    if (info.size == 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) { codec.releaseOutputBuffer(idx, false); continue }
                    pendingIdx = idx; pendingPts = info.presentationTimeUs; pendingEos = eos
                    return true
                }
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (++idle > STALL_TRIES) throw IOException("decoder stalled")
                else -> { /* format or buffers changed: keep going */ }
            }
        }
    }

    private fun feed() {
        val idx = codec.dequeueInputBuffer(2_000)
        if (idx < 0) return
        val buf = codec.getInputBuffer(idx)!!
        val n = extractor.readSampleData(buf, 0)
        if (n < 0) {
            codec.queueInputBuffer(idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            inputDone = true
        } else {
            codec.queueInputBuffer(idx, 0, n, extractor.sampleTime, 0)
            extractor.advance()
        }
    }

    fun release() {
        runCatching { if (pendingIdx >= 0) codec.releaseOutputBuffer(pendingIdx, false) }
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { extractor.release() }
        runCatching { surface.release() }
        runCatching { st.release() }
    }

    companion object {
        private const val FRAME_WAIT_NS = 3_000_000_000L
        /** About 4 s of nothing at 5 ms + 2 ms per try: a broken file or a stuck codec, not a slow one. */
        private const val STALL_TRIES = 600
    }
}
