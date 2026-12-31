package com.bumustudios.dualcam.reaction

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLSurface
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import com.bumustudios.dualcam.camera.Cam
import com.bumustudios.dualcam.camera.LayoutMath
import com.bumustudios.dualcam.camera.LayoutSpec
import com.bumustudios.dualcam.camera.MediaSaver
import com.bumustudios.dualcam.camera.VideoOutput
import com.bumustudios.dualcam.studio.DrawSlot
import com.bumustudios.dualcam.studio.StudioMath
import com.bumustudios.dualcam.studio.gl.EglCore
import com.bumustudios.dualcam.studio.gl.SlotRenderer
import com.bumustudios.dualcam.studio.gl.Tex
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Reaction mode: a picked clip in one slot and a camera in the other, composed live on a GL thread for the screen and,
 * while recording, for an H.264 encoder. The clip plays on the recording clock ([PausableClock]), so the file has the
 * clip in sync however the phone keeps up, and pausing stops both. The clip's sound is mixed with the microphone before
 * AAC (sample-accurate, by timestamp) and, if allowed, played to the user ([monitorAllowed]).
 *
 * In layouts, [Cam.BACK] is the clip's slot and [Cam.FRONT] the camera's, whichever camera is used.
 */
class ReactionEngine(private val context: Context) {
    interface Listener {
        fun onClipEnded()
        fun onError(what: String)
    }

    @Volatile var listener: Listener? = null

    private val glThread = HandlerThread("reaction-gl").apply { start() }
    private val gl = Handler(glThread.looper)
    private val glExecutor = Executor { gl.post(it) }
    private var egl: EglCore? = null
    private var renderer: SlotRenderer? = null
    private var camTexId = 0
    private var clipTexId = 0
    private var released = false
    @Volatile var failed = false
        private set

    // camera
    private var camSt: SurfaceTexture? = null
    private var camSize = Size(1280, 720)
    private val camSt4 = FloatArray(16)
    @Volatile private var camNew = false
    private var camHasFrame = false
    /** Frames the camera delivered; the screen shows "starting" until the first. */
    @Volatile var cameraFrames = 0
    /** uptimeMillis of the camera's last frame, 0 before the first one (the activity's watchdog reads it). */
    @Volatile var lastCameraFrameMs = 0L
        private set

    // clip
    private var clip: ClipVideo? = null
    private var clipAudio: ClipAudio? = null
    private var clipUri: Uri? = null

    // configuration
    @Volatile var layout = LayoutSpec()
    /** The camera is the front one: mirrored on screen like a selfie; in the file only if [mirrorSaved]. */
    @Volatile var cameraIsFront = true
    @Volatile var mirrorSaved = false
    @Volatile var clipGain = 0.8f
    /** May the clip's sound play out loud (headphones in, or the user allows the speaker)? */
    @Volatile var monitorAllowed = true

    private var screen: EGLSurface = EGL14.EGL_NO_SURFACE
    private var screenW = 0
    private var screenH = 0

    init {
        gl.post {
            try {
                egl = EglCore()
                renderer = SlotRenderer()
                camTexId = EglCore.newOesTexture()
                clipTexId = EglCore.newOesTexture()
                gl.post(tick)
            } catch (t: Throwable) { failed = true; listener?.onError("gl") }
        }
    }

    // ------------------------------------------------------------------------------------------ inputs

    /** CameraX hands its preview stream to this surface provider. */
    val surfaceProvider = Preview.SurfaceProvider { request: SurfaceRequest ->
        gl.post {
            if (released || egl == null) { request.willNotProvideSurface(); return@post }
            camSt?.release()
            camHasFrame = false; camNew = false
            camSize = request.resolution
            val st = SurfaceTexture(camTexId)
            st.setDefaultBufferSize(request.resolution.width, request.resolution.height)
            st.setOnFrameAvailableListener({ camNew = true; cameraFrames++; lastCameraFrameMs = android.os.SystemClock.uptimeMillis() }, gl)
            camSt = st
            val surface = Surface(st)
            request.provideSurface(surface, glExecutor) {
                surface.release()
                if (camSt === st) { camSt = null; camHasFrame = false }
                st.release()
            }
        }
    }

    /** Loads [uri] as the clip, at its start, showing its first frame. Replaces any clip loaded before. */
    fun loadClip(uri: Uri, done: (Boolean) -> Unit) = gl.post {
        try {
            releaseClip()
            clip = ClipVideo(context, uri, clipTexId, gl)
            clipUri = uri
            done(true)
        } catch (t: Throwable) { releaseClip(); done(false) }
    }

    val clipDurationUs: Long get() = clip?.durationUs ?: 0L

    fun setPreviewSurface(surface: Surface?, w: Int, h: Int) = gl.post {
        val e = egl ?: return@post
        e.destroy(screen); screen = EGL14.EGL_NO_SURFACE
        if (surface != null && surface.isValid && !released) {
            screen = runCatching { e.windowSurface(surface) }.getOrDefault(EGL14.EGL_NO_SURFACE)
            screenW = w; screenH = h
        }
    }

    // ------------------------------------------------------------------------------------------ recording

    /** A new clock per take (a [PausableClock] runs once); guarded by [clockLock]. */
    private var clock = PausableClock()
    private val clockLock = Object()
    @Volatile private var rec: Recording? = null
    private var endSent = false
    private var errorSent = false
    @Volatile var recording = false
        private set
    @Volatile var paused = false
        private set

    /** Recorded time, for the timer on screen. */
    fun elapsedUs(): Long = synchronized(clockLock) { if (recording) clock.elapsedUs(System.nanoTime()) else 0L }

    /** Starts the clip and the recording together. False if the encoder or the file could not be set up. */
    fun startRecording(outW: Int, outH: Int, withMic: Boolean): Boolean {
        val uri = clipUri ?: return false
        val latch = CountDownLatch(1)
        var ok = false
        gl.post {
            try {
                // the clip restarts from its first frame for every take
                releaseClip()
                clip = ClipVideo(context, uri, clipTexId, gl)
                clipUri = uri
                val store = PcmStore(SAMPLE_RATE * 3)
                clipAudio = ClipAudio(context, uri, SAMPLE_RATE, store).also { it.start() }
                val r = Recording(outW, outH, withMic, store)
                r.open()
                rec = r
                endSent = false
                synchronized(clockLock) { clock = PausableClock(); clock.start(System.nanoTime()) }
                r.startThreads()
                recording = true; paused = false
                ok = true
            } catch (t: Throwable) {
                rec?.abort(); rec = null
                ok = false
            } finally { latch.countDown() }
        }
        latch.await(5, TimeUnit.SECONDS)
        return ok
    }

    fun pause() = synchronized(clockLock) {
        if (!recording || paused) return@synchronized
        clock.pause(System.nanoTime()); paused = true
    }

    fun resume() = synchronized(clockLock) {
        if (!recording || !paused) return@synchronized
        clock.resume(System.nanoTime()); paused = false
        rec?.micStamper?.reanchor()
    }

    class Saved(val uri: Uri?, val durationMs: Long, val withMic: Boolean)

    /** Stops and saves. Blocks while the encoders drain; call from a background thread. */
    fun stopRecording(): Saved {
        val r = rec ?: return Saved(null, 0, false)
        val dur = elapsedUs() / 1000
        val latch = CountDownLatch(1)
        gl.post { r.stopVideo(); latch.countDown() }
        latch.await(2, TimeUnit.SECONDS)
        val uri = r.finish()
        rec = null
        recording = false; paused = false
        return Saved(uri, dur, r.micOn)
    }

    // ------------------------------------------------------------------------------------------ GL loop

    private val tick = object : Runnable {
        override fun run() {
            if (released) return
            val start = SystemClock.uptimeMillis()
            try { frame() } catch (t: Throwable) { /* a lost surface must not stop the loop */ }
            gl.postAtTime(this, start + FRAME_MS)
        }
    }

    private fun frame() {
        val e = egl ?: return
        val r = renderer ?: return
        camSt?.let { st -> if (camNew) { camNew = false; runCatching { st.updateTexImage(); st.getTransformMatrix(camSt4); camHasFrame = true } } }
        val c = clip
        c?.latch()
        val rr = rec
        val t: Long
        val running: Boolean
        synchronized(clockLock) {
            val k = clock
            t = if (recording) k.elapsedUs(System.nanoTime()) else 0L
            running = recording && k.isRunning
        }
        if (c != null) {
            // Frames sent now arrive for the next tick, so send what is due one frame ahead.
            if (recording) { if (running) c.renderUpTo(t + FRAME_MS * 1000) } else c.renderUpTo(Long.MIN_VALUE)
            if (recording && running && c.ended && !endSent) { endSent = true; listener?.onClipEnded() }
            if (c.failed != null && !errorSent) { errorSent = true; listener?.onError("clip") }
        }
        if (screen != EGL14.EGL_NO_SURFACE && e.makeCurrent(screen)) {
            r.draw(slots(screenW, screenH), screenW, screenH) { cam -> texFor(cam, onScreen = true) }
            e.swap(screen)
        }
        if (rr != null && running && rr.target != EGL14.EGL_NO_SURFACE && e.makeCurrent(rr.target)) {
            r.draw(slots(rr.w, rr.h), rr.w, rr.h) { cam -> texFor(cam, onScreen = false) }
            e.presentationTime(rr.target, rr.nextVideoPts(t) * 1000L)
            e.swap(rr.target)
        }
        e.makeCurrentPbuffer()
    }

    private fun slots(w: Int, h: Int): List<DrawSlot> = LayoutMath.slots(layout, w, h).map { DrawSlot(it.cam, it.rect, it.radiusPx, it.borderPx, 1f, it.borderColor, it.shadow) }

    private fun texFor(cam: Cam, onScreen: Boolean): Tex? = when (cam) {
        Cam.BACK -> clip?.tex()
        Cam.FRONT -> if (!camHasFrame) null else {
            val (w, h) = SlotRenderer.upright(camSt4, camSize.width, camSize.height)
            Tex(camTexId, camSt4, w, h, cameraIsFront && (onScreen || mirrorSaved))
        }
    }

    private fun releaseClip() {
        clip?.release(); clip = null
        clipAudio?.release(); clipAudio = null
    }

    fun release() {
        gl.post {
            released = true
            rec?.abort(); rec = null
            releaseClip()
            camSt?.release(); camSt = null
            egl?.let { e -> e.destroy(screen); runCatching { renderer?.release() }; e.release() }
            egl = null
            glThread.quitSafely()
        }
    }

    // ------------------------------------------------------------------------------------------ one take

    /**
     * Encoders, muxer and audio threads of one take. Video comes from the GL loop; audio is the microphone (or, without
     * one, a clock-paced silence) mixed with the clip's sound by timestamp.
     */
    private inner class Recording(val w: Int, val h: Int, private val wantMic: Boolean, private val store: PcmStore) {
        var target: EGLSurface = EGL14.EGL_NO_SURFACE
        private var output: VideoOutput? = null
        private var muxer: MediaMuxer? = null
        private var video: MediaCodec? = null
        private var audio: MediaCodec? = null
        private var inputSurface: Surface? = null
        private var mic: AudioRecord? = null
        private var monitor: AudioTrack? = null
        val micStamper = MicStamper(SAMPLE_RATE)
        var micOn = false
        private val stop = AtomicBoolean(false)
        private val threads = ArrayList<Thread>()
        private val lock = Object()
        private var videoTrack = -1
        private var audioTrack = -1
        private var started = false
        @Volatile private var failure: String? = null
        private var lastVideoPts = -1L
        @Volatile private var mixIndex = 0L
        @Volatile private var monitorIndex = 0L

        fun nextVideoPts(t: Long): Long { val p = if (t <= lastVideoPts) lastVideoPts + 1 else t; lastVideoPts = p; return p }

        fun open() {
            output = MediaSaver.openVideo(context) ?: throw IllegalStateException("output")
            val o = output!!
            muxer = if (o.pfd != null && Build.VERSION.SDK_INT >= 26) MediaMuxer(o.pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            else MediaMuxer(o.path!!, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val vf = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, StudioMath.bitrate(w, h))
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val v = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            video = v
            v.configure(vf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = v.createInputSurface()
            v.start()
            target = egl!!.windowSurface(inputSurface!!)
            val af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            val a = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            audio = a
            a.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            a.start()
            if (wantMic) mic = openMic()
            micOn = mic != null
            monitor = openMonitor()
        }

        fun startThreads() {
            mic?.startRecording()
            threads += Thread({ drain(video!!, true) }, "reaction-vdrain").apply { start() }
            threads += Thread({ drain(audio!!, false) }, "reaction-adrain").apply { start() }
            threads += Thread({ audioPump() }, "reaction-apump").apply { start() }
            threads += Thread({ monitorLoop() }, "reaction-monitor").apply { start() }
        }

        /** GL thread: no frame goes to the encoder after this. */
        fun stopVideo() {
            egl?.destroy(target); target = EGL14.EGL_NO_SURFACE
        }

        fun finish(): Uri? {
            stop.set(true)
            runCatching { video?.signalEndOfInputStream() }
            threads.forEach { runCatching { it.join(5000) } }
            var ok = failure == null && started
            runCatching { if (started) muxer?.stop() }.onFailure { ok = false }
            close()
            return output?.finish(ok)
        }

        fun abort() {
            stop.set(true)
            runCatching { video?.signalEndOfInputStream() }
            threads.forEach { runCatching { it.join(1000) } }
            runCatching { if (started) muxer?.stop() }
            close()
            runCatching { output?.finish(false) }
            egl?.destroy(target); target = EGL14.EGL_NO_SURFACE
        }

        private fun close() {
            runCatching { muxer?.release() }
            runCatching { video?.stop() }; runCatching { video?.release() }
            runCatching { audio?.stop() }; runCatching { audio?.release() }
            runCatching { inputSurface?.release() }
            runCatching { mic?.stop() }; runCatching { mic?.release() }
            runCatching { monitor?.pause(); monitor?.flush() }; runCatching { monitor?.release() }
        }

        @SuppressLint("MissingPermission")
        private fun openMic(): AudioRecord? = runCatching {
            val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) return@runCatching null
            val r = AudioRecord(MediaRecorder.AudioSource.CAMCORDER, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 4, CHUNK * 8))
            if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); null } else r
        }.getOrNull()

        private fun openMonitor(): AudioTrack? = runCatching {
            val min = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(min, CHUNK * 4))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull()

        /** Microphone (or paced silence) + clip, stamped on the recording clock, into the AAC encoder. */
        private fun audioPump() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val enc = audio!!
            val micBuf = ShortArray(CHUNK)
            val out = ShortArray(CHUNK)
            val bytes = java.nio.ByteBuffer.allocate(CHUNK * 2).order(java.nio.ByteOrder.nativeOrder())
            var produced = 0L
            var lastPts = 0L
            try {
                while (!stop.get()) {
                    val m = mic
                    val pts: Long
                    if (m != null) {
                        val n = m.read(micBuf, 0, CHUNK)
                        if (n <= 0) { if (n < 0) break else continue }
                        val now = System.nanoTime()
                        val (isPaused, e) = synchronized(clockLock) { val k = clock; !k.isRunning to k.elapsedUs(now) }
                        if (isPaused) continue
                        pts = micStamper.stamp(e, n)
                        if (n < CHUNK) java.util.Arrays.fill(micBuf, n, CHUNK, 0)
                    } else {
                        val e = synchronized(clockLock) { clock.elapsedUs(System.nanoTime()) }
                        if (e * SAMPLE_RATE / 1_000_000L < produced + CHUNK) { Thread.sleep(5); continue }
                        pts = produced * 1_000_000L / SAMPLE_RATE
                        produced += CHUNK
                    }
                    val clipFrom = pts * SAMPLE_RATE / 1_000_000L
                    val clipPcm = store.read(clipFrom, CHUNK)
                    mixIndex = clipFrom + CHUNK
                    store.dropBefore(minOf(mixIndex, monitorIndex) - SAMPLE_RATE)   // keep a second for late readers
                    AudioMath.mix(if (m != null) micBuf else null, clipPcm, CHUNK, clipGain, out)
                    bytes.clear(); bytes.asShortBuffer().put(out, 0, CHUNK)
                    queue(enc, bytes.array(), CHUNK * 2, pts, 0)
                    lastPts = pts + CHUNK * 1_000_000L / SAMPLE_RATE
                }
            } catch (t: Throwable) {
                failure = failure ?: (t.message ?: "audio")
            }
            queue(enc, ByteArray(0), 0, lastPts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        }

        private fun queue(enc: MediaCodec, data: ByteArray, size: Int, pts: Long, flags: Int) {
            for (tries in 0 until 100) {
                val i = runCatching { enc.dequeueInputBuffer(10_000) }.getOrDefault(-1)
                if (i >= 0) {
                    val ib = enc.getInputBuffer(i)!!
                    ib.clear(); ib.put(data, 0, size)
                    enc.queueInputBuffer(i, 0, size, pts, flags)
                    return
                }
            }
        }

        /** Plays the clip's sound while the take runs, when allowed; the file gets it either way. */
        private fun monitorLoop() {
            val t = monitor ?: return
            val pcm = ShortArray(CHUNK)
            var playing = false
            try {
                while (!stop.get()) {
                    val running = synchronized(clockLock) { clock.isRunning }
                    if (!running || !monitorAllowed) {
                        if (playing) { t.pause(); playing = false }
                        if (!running) { Thread.sleep(10); continue }
                    } else if (!playing) { t.play(); playing = true }
                    val from = monitorIndex
                    val f = store.read(from, CHUNK)
                    val g = if (monitorAllowed) clipGain else 0f
                    for (i in 0 until CHUNK) pcm[i] = (AudioMath.limit(f[i] * g) * 32767f).toInt().toShort()
                    monitorIndex = from + CHUNK
                    if (playing) t.write(pcm, 0, CHUNK) else Thread.sleep(CHUNK * 1000L / SAMPLE_RATE)
                }
            } catch (_: Throwable) { }
        }

        private fun drain(enc: MediaCodec, isVideo: Boolean) {
            val info = MediaCodec.BufferInfo()
            var last = -1L
            try {
                while (true) {
                    val idx = enc.dequeueOutputBuffer(info, 10_000)
                    when {
                        idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> synchronized(lock) {
                            val mx = muxer!!
                            if (isVideo) videoTrack = mx.addTrack(enc.outputFormat) else audioTrack = mx.addTrack(enc.outputFormat)
                            if (videoTrack >= 0 && audioTrack >= 0) { mx.start(); started = true; lock.notifyAll() }
                        }
                        idx >= 0 -> {
                            val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                            if (info.size > 0) {
                                synchronized(lock) {
                                    val deadline = System.currentTimeMillis() + 3000
                                    while (!started && failure == null && System.currentTimeMillis() < deadline) lock.wait(50)
                                    if (!started) failure = failure ?: "muxer did not start"
                                }
                                if (started && failure == null) {
                                    if (info.presentationTimeUs <= last) info.presentationTimeUs = last + 1
                                    last = info.presentationTimeUs
                                    val b = enc.getOutputBuffer(idx)!!
                                    b.position(info.offset); b.limit(info.offset + info.size)
                                    synchronized(lock) { muxer!!.writeSampleData(if (isVideo) videoTrack else audioTrack, b, info) }
                                }
                            }
                            enc.releaseOutputBuffer(idx, false)
                            if (eos) return
                        }
                        idx == MediaCodec.INFO_TRY_AGAIN_LATER && stop.get() && !isVideo && audioEosOverdue() -> return
                    }
                }
            } catch (t: Throwable) {
                synchronized(lock) { failure = failure ?: (t.message ?: "encoder"); lock.notifyAll() }
            }
        }

        private var stopSeenAt = 0L
        private fun audioEosOverdue(): Boolean {
            if (stopSeenAt == 0L) stopSeenAt = System.currentTimeMillis()
            return System.currentTimeMillis() - stopSeenAt > 4000
        }
    }

    companion object {
        const val SAMPLE_RATE = 44_100
        private const val CHUNK = 1024
        private const val FRAME_MS = 33L
    }
}
