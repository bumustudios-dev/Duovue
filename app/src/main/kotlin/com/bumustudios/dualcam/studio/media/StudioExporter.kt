package com.bumustudios.dualcam.studio.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import com.bumustudios.dualcam.camera.Cam
import com.bumustudios.dualcam.camera.MediaSaver
import com.bumustudios.dualcam.camera.VideoOutput
import com.bumustudios.dualcam.studio.StudioEdit
import com.bumustudios.dualcam.studio.StudioMath
import com.bumustudios.dualcam.studio.gl.EglCore
import com.bumustudios.dualcam.studio.gl.SlotRenderer
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Renders a [StudioEdit] into a new MP4 in Movies/Duovue, on the phone, faster than real time where the hardware allows:
 * the source files are decoded into textures, drawn with the edit's layouts by [SlotRenderer] into the encoder's input
 * surface, and the audio is copied over without re-encoding. The originals are never touched.
 *
 * [run] blocks; call it from a background thread. [cancel] from any thread makes it stop and delete the partial file.
 */
class StudioExporter(private val context: Context, private val edit: StudioEdit) {

    class CancelledException : IOException("cancelled")

    private val cancelled = AtomicBoolean(false)
    fun cancel() = cancelled.set(true)

    /** Optional: where the result goes. The default is a new file in Movies/Duovue. */
    var openOutput: () -> VideoOutput? = { MediaSaver.openVideo(context) }

    /** Returns the new file. [onProgress] gets 0..1 from the export thread. */
    fun run(onProgress: (Float) -> Unit = {}): Uri {
        val frameThread = HandlerThread("studio-frames").apply { start() }
        val frameHandler = Handler(frameThread.looper)
        var egl: EglCore? = null
        var renderer: SlotRenderer? = null
        val decoders = HashMap<Cam, SurfaceDecoder>()
        var encoder: MediaCodec? = null
        var inputSurface: android.view.Surface? = null
        var output: VideoOutput? = null
        var muxer: MediaMuxer? = null
        var audio: AacCopier? = null
        var drain: Drain? = null
        var ok = false
        try {
            egl = EglCore()
            renderer = SlotRenderer()
            for ((cam, uri) in edit.sources) {
                decoders[cam] = SurfaceDecoder(context, uri, EglCore.newOesTexture(), frameHandler, mirror = cam == Cam.FRONT && edit.mirrorFront)
            }
            val master = decoders.getValue(edit.master)
            val endUs = edit.trim.outUs + 1   // the out frame is kept
            val audioEnd = edit.trim.outUs + frameUsOf(master)

            output = openOutput() ?: throw IOException("output")
            val out = output
            muxer = if (out.pfd != null && Build.VERSION.SDK_INT >= 26) MediaMuxer(out.pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            else MediaMuxer(out.path!!, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            audio = edit.audio?.let { AacCopier(context, it, edit.trim.inUs, audioEnd) }?.takeIf { it.format != null }

            val vf = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, edit.outW, edit.outH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, StudioMath.bitrate(edit.outW, edit.outH))
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder = enc
            enc.configure(vf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = enc.createInputSurface()
            enc.start()
            val target = egl.windowSurface(inputSurface)
            drain = Drain(enc, muxer, audio, edit.trim.inUs).also { it.start() }

            // First frame: the one shown at the in point. Then every master frame up to the out point, in order.
            for (d in decoders.values) d.seek(edit.trim.inUs)
            if (!master.showAt(edit.trim.inUs)) throw IOException("no frame at the in point")
            val span = (edit.trim.outUs - edit.trim.inUs).coerceAtLeast(1)
            while (true) {
                if (cancelled.get()) throw CancelledException()
                drain.failure?.let { throw IOException(it) }
                val p = master.shownPts
                for ((cam, d) in decoders) if (cam != edit.master) d.showAt(p)
                egl.makeCurrent(target)
                renderer.draw(edit.slotsAt(p), edit.outW, edit.outH) { cam -> decoders[cam]?.tex() }
                egl.presentationTime(target, StudioMath.outPts(p, edit.trim) * 1000L)
                egl.swap(target)
                onProgress(((p - edit.trim.inUs).toFloat() / span).coerceIn(0f, 1f))
                val next = master.peekNext() ?: break
                if (next >= endUs) break
                master.showAt(next)
            }
            enc.signalEndOfInputStream()
            drain.join(30_000)
            drain.failure?.let { throw IOException(it) }
            if (!drain.finished) throw IOException("encoder did not finish")
            egl.destroy(target)
            muxer.stop()
            ok = true
            onProgress(1f)
        } finally {
            drain?.let { if (!ok) { it.abort(); it.join(2_000) } }
            runCatching { encoder?.stop() }; runCatching { encoder?.release() }
            runCatching { inputSurface?.release() }
            runCatching { if (!ok) muxer?.stop() }
            runCatching { muxer?.release() }
            audio?.release()
            decoders.values.forEach { it.release() }
            runCatching { renderer?.release() }
            runCatching { egl?.release() }
            frameThread.quitSafely()
            if (!ok) output?.finish(false)
        }
        return output.finish(true) ?: throw IOException("save")
    }

    /** The master file's typical frame spacing, from the decoder's format, else 30 fps. */
    private fun frameUsOf(d: SurfaceDecoder): Long =
        d.format.takeIf { it.containsKey(MediaFormat.KEY_FRAME_RATE) }?.let { f ->
            runCatching { 1_000_000L / f.getInteger(MediaFormat.KEY_FRAME_RATE).coerceAtLeast(1) }.getOrNull()
        } ?: 33_333L

    /**
     * Moves encoded video into the muxer, and the copied audio along with it, so the file is interleaved. The muxer starts
     * when the encoder reports its format; the audio track (from the source container) is added at the same moment.
     */
    private class Drain(private val enc: MediaCodec, private val muxer: MediaMuxer, private val audio: AacCopier?, private val inUs: Long) : Thread("studio-drain") {
        @Volatile var failure: String? = null
        @Volatile var finished = false
        @Volatile private var stop = false
        private var videoTrack = -1
        private var audioTrack = -1
        private var started = false

        fun abort() { stop = true }

        override fun run() {
            val info = MediaCodec.BufferInfo()
            var lastPts = -1L
            try {
                while (!stop) {
                    val idx = enc.dequeueOutputBuffer(info, 10_000)
                    when {
                        idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            videoTrack = muxer.addTrack(enc.outputFormat)
                            audio?.format?.let { audioTrack = muxer.addTrack(it) }
                            muxer.start(); started = true
                        }
                        idx >= 0 -> {
                            val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                            if (info.size > 0) {
                                check(started) { "muxer not started" }
                                if (info.presentationTimeUs <= lastPts) info.presentationTimeUs = lastPts + 1
                                lastPts = info.presentationTimeUs
                                val b = enc.getOutputBuffer(idx)!!
                                b.position(info.offset); b.limit(info.offset + info.size)
                                muxer.writeSampleData(videoTrack, b, info)
                                // audio up to the video written so far (source time = output time + in point)
                                if (audioTrack >= 0) audio!!.writeUntil(muxer, audioTrack, info.presentationTimeUs + inUs)
                            }
                            enc.releaseOutputBuffer(idx, false)
                            if (eos) {
                                if (audioTrack >= 0) audio!!.writeUntil(muxer, audioTrack, Long.MAX_VALUE)
                                finished = true
                                return
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                failure = t.message ?: t.javaClass.simpleName
            }
        }
    }

    companion object {
        fun encoderSupports(w: Int, h: Int): Boolean = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { ci ->
                ci.isEncoder && ci.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) } &&
                    ci.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities?.isSizeSupported(w, h) == true
            }
        }.getOrDefault(false)
    }
}
