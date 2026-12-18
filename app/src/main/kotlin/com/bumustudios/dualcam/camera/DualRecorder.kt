package com.bumustudios.dualcam.camera

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import android.net.Uri
import android.os.Build
import android.os.Process
import android.view.Surface
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Which files a video recording writes. The two Pro modes add each camera as its own clean MP4. */
enum class FileMode { COMPOSITE, COMPOSITE_AND_CAMERAS, CAMERAS_ONLY }

/** Microphone settings. The defaults are the free ones: built-in mic, mono, 44.1 kHz, 128 kbps, no gain. */
data class AudioSettings(
    val sampleRate: Int = 44_100,
    val stereo: Boolean = false,
    val gainDb: Int = 0,
    val noiseSuppression: Boolean = false,
    /** An input from AudioManager.getDevices(GET_DEVICES_INPUTS); null = the system's choice. */
    val deviceId: Int? = null,
) {
    /** AAC 192 kbps for the Pro formats (stereo or 48 kHz), 128 kbps for the free mono 44.1 kHz. */
    val bitrate: Int get() = if (stereo || sampleRate != 44_100) 192_000 else 128_000
    val isPro: Boolean get() = stereo || sampleRate != 44_100 || gainDb != 0 || noiseSuppression || deviceId != null
}

enum class VideoCodec(val mime: String) { H264(MediaFormat.MIMETYPE_VIDEO_AVC), HEVC(MediaFormat.MIMETYPE_VIDEO_HEVC) }
enum class BitrateLevel(val factor: Float) { STANDARD(1f), HIGH(1.6f), MAX(2.5f) }

/** Quality controls (Pro): codec, bitrate and frame rate. The free default is H.264, standard bitrate, 30 fps. */
data class VideoQuality(val codec: VideoCodec = VideoCodec.H264, val bitrate: BitrateLevel = BitrateLevel.STANDARD, val fps: Int = 30) {
    val isPro: Boolean get() = this != VideoQuality()
}

/** Everything one recording writes: the composed frame and/or each camera, the timelapse rate, and the sound (null = none). */
data class RecordingPlan(
    val composite: EncoderBudget.Stream?,
    val cameras: Map<Cam, EncoderBudget.Stream>,
    val timelapse: Timelapse,
    val audio: AudioSettings?,
    val quality: VideoQuality = VideoQuality(),
)

/**
 * Records what the [GlCompositor] draws into one MP4 per output: the composite, and in two-file mode each camera on its own.
 * Every video track gets the same timestamps from one [FrameClock], and the AAC track is encoded once and written into every
 * file, so the files line up frame for frame and sample for sample.
 *
 * Threads: the compositor's GL thread feeds the encoder surfaces; one drain thread per video encoder and [audioPump] /
 * [audioDrain] move encoded data into the muxers. A muxer starts once its video format (and the audio format) is known.
 */
class DualRecorder(private val context: Context, private val compositor: GlCompositor) {

    class Result(val uris: List<Uri>, val durationMs: Long, val withAudio: Boolean, val error: String?) {
        val uri: Uri? get() = uris.firstOrNull()
    }

    private inner class Out(val content: GlCompositor.Content, val stream: EncoderBudget.Stream, val file: VideoOutput, val muxer: MediaMuxer, val enc: MediaCodec, val surface: Surface) {
        var videoTrack = -1
        var audioTrack = -1
        var started = false
        var failed: String? = null
        var lastVideoPts = -1L
        var lastAudioPts = -1L
    }

    private val stopRequested = AtomicBoolean(false)
    private val lock = Object()
    private val outs = ArrayList<Out>()
    private var audioEnc: MediaCodec? = null
    private var audioRec: AudioRecord? = null
    private var noise: NoiseSuppressor? = null
    private var audioFormat: MediaFormat? = null
    private var audio: AudioSettings? = null
    private var scoStarted = false
    private var commDevice = false
    private val threads = mutableListOf<Thread>()
    private var startNs = 0L
    private var frameClock: FrameClock? = null
    var running = false
        private set

    /** The microphone's peak level, 0..1, for the meter; 0 without sound. */
    @Volatile var level = 0f
        private set

    val hasAudio get() = audioEnc != null
    val startedAtNs get() = startNs
    /** Timelapse only: frames kept so far. */
    val timelapseFrames: Long get() = (frameClock as? TimelapseClock)?.frames ?: 0L

    /** Opens every output and starts. False when any part could not start (then nothing is left behind). */
    fun start(plan: RecordingPlan): Boolean {
        if (running) return false
        try {
            val now = System.currentTimeMillis()
            val list = buildList {
                plan.composite?.let { add(GlCompositor.Content.Composite to it) }
                plan.cameras[Cam.BACK]?.let { add(GlCompositor.Content.Camera(Cam.BACK) to it) }
                plan.cameras[Cam.FRONT]?.let { add(GlCompositor.Content.Camera(Cam.FRONT) to it) }
            }
            if (list.isEmpty()) return false
            for ((content, stream) in list) {
                val suffix = when (content) { GlCompositor.Content.Composite -> ""; is GlCompositor.Content.Camera -> if (content.cam == Cam.BACK) "_back" else "_front" }
                val file = MediaSaver.openVideo(context, now, suffix) ?: throw IllegalStateException("open")
                val muxer = if (file.pfd != null && Build.VERSION.SDK_INT >= 26) MediaMuxer(file.pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                else MediaMuxer(file.path!!, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val q = plan.quality
                val fps = if (plan.timelapse == Timelapse.OFF) q.fps else 30
                val vf = MediaFormat.createVideoFormat(q.codec.mime, stream.w, stream.h).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    // HEVC reaches the same quality at about 60 % of the H.264 bitrate; the level multiplies either.
                    val base = VideoPresets.bitrateFor(stream.w, stream.h) * fps / 30f * (if (q.codec == VideoCodec.HEVC) 0.6f else 1f)
                    setInteger(MediaFormat.KEY_BIT_RATE, (base * q.bitrate.factor).toInt().coerceAtMost(40_000_000))
                    setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                }
                val enc = MediaCodec.createEncoderByType(q.codec.mime)
                outs += try {
                    enc.configure(vf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    val surface = enc.createInputSurface()
                    enc.start()
                    Out(content, stream, file, muxer, enc, surface)
                } catch (t: Throwable) { runCatching { enc.release() }; runCatching { muxer.release() }; file.finish(false); throw t }
            }

            audio = plan.audio
            val withAudio = plan.audio != null && plan.timelapse == Timelapse.OFF && startAudio(plan.audio)
            startNs = System.nanoTime()
            val clock = RecordingClock(startNs, audio?.sampleRate ?: 44_100)
            frameClock = when {
                plan.timelapse != Timelapse.OFF -> TimelapseClock(startNs, plan.timelapse.intervalNs)
                plan.quality.fps in 1..29 -> RateLimitedClock(clock, startNs, plan.quality.fps)
                else -> clock
            }
            stopRequested.set(false)

            for (o in outs) threads += Thread({ videoDrain(o) }, "duovue-vdrain").also { it.start() }
            if (withAudio) {
                threads += Thread({ audioPump(clock) }, "duovue-apump").also { it.start() }
                threads += Thread({ audioDrain(audioEnc!!) }, "duovue-adrain").also { it.start() }
            }
            running = true
            compositor.startEncoding(outs.map { GlCompositor.EncoderTarget(it.surface, it.stream.w, it.stream.h, it.content) }, frameClock!!) { }
            return true
        } catch (t: Throwable) {
            cleanupAfterFailure()
            return false
        }
    }

    /** Stops, finalises every file and returns them (composite first). Blocks briefly while the encoders drain. */
    fun stop(): Result {
        if (!running) return Result(emptyList(), 0, false, "not running")
        val durationMs = (System.nanoTime() - startNs) / 1_000_000
        val latch = CountDownLatch(1)
        compositor.stopEncoding { latch.countDown() }
        latch.await(2, TimeUnit.SECONDS)
        stopRequested.set(true)
        outs.forEach { runCatching { it.enc.signalEndOfInputStream() } }
        threads.forEach { runCatching { it.join(5000) } }
        threads.clear()
        val withAudio = audioEnc != null
        val uris = ArrayList<Uri>()
        var error: String? = null
        for (o in outs) {
            var ok = o.started && o.failed == null
            if (o.started) runCatching { o.muxer.stop() }.onFailure { ok = false }
            runCatching { o.muxer.release() }
            runCatching { o.enc.stop(); o.enc.release() }
            runCatching { o.surface.release() }
            val uri = o.file.finish(ok)
            if (uri != null) uris += uri else error = error ?: (o.failed ?: if (!o.started) "no frames" else "save")
        }
        releaseAudio()
        outs.clear()
        running = false
        level = 0f
        return Result(uris, durationMs, withAudio, if (uris.isEmpty()) (error ?: "save") else if (error != null) "partial: $error" else null)
    }

    private fun cleanupAfterFailure() {
        compositor.stopEncoding { }
        stopRequested.set(true)
        threads.forEach { runCatching { it.join(1000) } }; threads.clear()
        for (o in outs) {
            runCatching { o.enc.stop() }; runCatching { o.enc.release() }; runCatching { o.surface.release() }
            runCatching { o.muxer.release() }; runCatching { o.file.finish(false) }
        }
        outs.clear()
        releaseAudio()
        running = false
    }

    private fun releaseAudio() {
        runCatching { audioEnc?.stop() }; runCatching { audioEnc?.release() }
        runCatching { audioRec?.stop() }; runCatching { audioRec?.release() }
        runCatching { noise?.release() }
        val am = context.getSystemService(AudioManager::class.java)
        if (commDevice && Build.VERSION.SDK_INT >= 31) runCatching { am.clearCommunicationDevice() }
        @Suppress("DEPRECATION")
        if (scoStarted) runCatching { am.stopBluetoothSco(); am.isBluetoothScoOn = false }
        commDevice = false; scoStarted = false
        audioEnc = null; audioRec = null; noise = null; audioFormat = null
    }

    // ---------------------------------------------------------------------------------------------- audio

    @android.annotation.SuppressLint("MissingPermission")
    private fun startAudio(a: AudioSettings): Boolean = try {
        val channelMask = if (a.stereo) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        val channels = if (a.stereo) 2 else 1
        val min = AudioRecord.getMinBufferSize(a.sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
        val am = context.getSystemService(AudioManager::class.java)
        val device = a.deviceId?.let { id -> am.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.id == id } }
        val bluetooth = device?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        if (bluetooth) routeBluetooth(am, device!!)
        val source = if (bluetooth) MediaRecorder.AudioSource.MIC else MediaRecorder.AudioSource.CAMCORDER
        if (min <= 0) false else {
            val rec = AudioRecord(source, a.sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT, min * 4)
            if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); false } else {
                if (device != null) rec.preferredDevice = device
                if (a.noiseSuppression && NoiseSuppressor.isAvailable()) noise = runCatching { NoiseSuppressor.create(rec.audioSessionId)?.also { it.enabled = true } }.getOrNull()
                val af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, a.sampleRate, channels).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, a.bitrate)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
                }
                val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                enc.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                enc.start()
                rec.startRecording()
                audioRec = rec; audioEnc = enc
                true
            }
        }
    } catch (t: Throwable) { releaseAudio(); false }

    /** A Bluetooth headset microphone (SCO, call quality). Behaviour varies by phone; recording goes on with whatever Android routes. */
    private fun routeBluetooth(am: AudioManager, device: AudioDeviceInfo) {
        if (Build.VERSION.SDK_INT >= 31) {
            commDevice = runCatching { am.setCommunicationDevice(device) }.getOrDefault(false)
        } else {
            @Suppress("DEPRECATION")
            runCatching { am.startBluetoothSco(); am.isBluetoothScoOn = true; scoStarted = true }
        }
    }

    /** Reads microphone buffers, applies the gain, and queues them to the AAC encoder with sample-count based timestamps. */
    private fun audioPump(clock: RecordingClock) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val rec = audioRec ?: return; val enc = audioEnc ?: return
        val a = audio ?: AudioSettings()
        val bytesPerFrame = 2 * (if (a.stereo) 2 else 1)
        val buf = ByteArray(4096)
        while (true) {
            val stopping = stopRequested.get()
            val n = if (stopping) 0 else rec.read(buf, 0, buf.size)
            if (n < 0) break
            if (!stopping && n == 0) continue
            val idx = enc.dequeueInputBuffer(20_000)
            if (idx < 0) continue
            val ib = enc.getInputBuffer(idx)!!
            if (stopping) {
                enc.queueInputBuffer(idx, 0, 0, lastAudioPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                return
            }
            AudioDsp.applyGain(buf, n, a.gainDb)
            level = AudioDsp.peak(buf, n)
            ib.clear(); ib.put(buf, 0, n)
            val frames = n / bytesPerFrame
            val pts = clock.audioPtsUs(System.nanoTime(), frames)
            lastAudioPtsUs = pts + frames * 1_000_000L / a.sampleRate
            enc.queueInputBuffer(idx, 0, n, pts, 0)
        }
        // read failed: still close the stream
        val idx = enc.dequeueInputBuffer(100_000)
        if (idx >= 0) enc.queueInputBuffer(idx, 0, 0, lastAudioPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
    }
    @Volatile private var lastAudioPtsUs = 0L

    // ---------------------------------------------------------------------------------------------- drains

    private fun videoDrain(o: Out) {
        val info = MediaCodec.BufferInfo()
        try {
            while (true) {
                val idx = o.enc.dequeueOutputBuffer(info, 10_000)
                when {
                    idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> synchronized(lock) {
                        o.videoTrack = o.muxer.addTrack(o.enc.outputFormat)
                        audioFormat?.let { if (o.audioTrack < 0) o.audioTrack = o.muxer.addTrack(it) }
                        maybeStart(o)
                    }
                    idx >= 0 -> {
                        val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0 && waitStarted(o)) {
                            if (info.presentationTimeUs <= o.lastVideoPts) info.presentationTimeUs = o.lastVideoPts + 1
                            o.lastVideoPts = info.presentationTimeUs
                            val b = o.enc.getOutputBuffer(idx)!!
                            b.position(info.offset); b.limit(info.offset + info.size)
                            synchronized(lock) { o.muxer.writeSampleData(o.videoTrack, b, info) }
                        }
                        o.enc.releaseOutputBuffer(idx, false)
                        if (eos) return
                    }
                }
            }
        } catch (t: Throwable) {
            synchronized(lock) { o.failed = o.failed ?: (t.message ?: "encoder"); lock.notifyAll() }
        }
    }

    private fun audioDrain(enc: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        try {
            while (true) {
                val idx = enc.dequeueOutputBuffer(info, 10_000)
                when {
                    idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> synchronized(lock) {
                        audioFormat = enc.outputFormat
                        for (o in outs) if (o.videoTrack >= 0 && o.audioTrack < 0 && !o.started) { o.audioTrack = o.muxer.addTrack(enc.outputFormat); maybeStart(o) }
                    }
                    idx >= 0 -> {
                        val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0) {
                            val b: ByteBuffer = enc.getOutputBuffer(idx)!!
                            for (o in outs) {
                                if (!waitStarted(o)) continue
                                val copy = MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) }
                                if (copy.presentationTimeUs <= o.lastAudioPts) copy.presentationTimeUs = o.lastAudioPts + 1
                                o.lastAudioPts = copy.presentationTimeUs
                                b.position(info.offset); b.limit(info.offset + info.size)
                                synchronized(lock) { o.muxer.writeSampleData(o.audioTrack, b.slice(), copy) }
                            }
                        }
                        enc.releaseOutputBuffer(idx, false)
                        if (eos) return
                    }
                }
            }
        } catch (t: Throwable) {
            synchronized(lock) { outs.forEach { it.failed = it.failed ?: (t.message ?: "audio") }; lock.notifyAll() }
        }
    }

    /** Called under [lock]: starts [o]'s muxer once its video track, and the audio track when there is sound, are added. */
    private fun maybeStart(o: Out) {
        if (o.started || o.videoTrack < 0) return
        if (audioEnc != null && o.audioTrack < 0) return
        o.muxer.start(); o.started = true; lock.notifyAll()
    }

    /** Waits up to 3 s for [o]'s muxer; false when it failed or never started. */
    private fun waitStarted(o: Out): Boolean = synchronized(lock) {
        val deadline = System.currentTimeMillis() + 3000
        while (!o.started && o.failed == null && System.currentTimeMillis() < deadline) lock.wait(50)
        if (!o.started && o.failed == null) o.failed = "muxer did not start"
        o.started && o.failed == null
    }

    companion object {
        /** The phone's AVC encoder limits: how many instances, and the largest pixel rate its performance points cover (API 29+). */
        fun encoderLimits(): Pair<Int, Long?> = runCatching {
            val ci = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { c ->
                c.isEncoder && c.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) }
            } ?: return@runCatching 1 to null
            val caps = ci.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
            val instances = if (Build.VERSION.SDK_INT >= 23) caps.maxSupportedInstances else 1
            val limit: Long? = if (Build.VERSION.SDK_INT >= 29) {
                val points = caps.videoCapabilities.supportedPerformancePoints
                if (points.isNullOrEmpty()) null else {
                    // A PerformancePoint has no getters; probe 1080p at rising frame rates for the highest one it covers.
                    val fps = (30..480 step 30).lastOrNull { f ->
                        val probe = MediaCodecInfo.VideoCapabilities.PerformancePoint(1920, 1080, f)
                        points.any { it.covers(probe) }
                    }
                    fps?.let { 1920L * 1080 * it }
                }
            } else null
            instances to limit
        }.getOrDefault(1 to null)

        /** A hardware HEVC encoder that takes [w]x[h] (in either orientation); HEVC is offered only then. */
        fun hevcSupports(w: Int, h: Int): Boolean = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { ci ->
                ci.isEncoder && ci.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, true) } &&
                    (Build.VERSION.SDK_INT < 29 || ci.isHardwareAccelerated) &&
                    ci.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC).videoCapabilities.let { vc -> vc.isSizeSupported(w, h) || vc.isSizeSupported(h, w) }
            }
        }.getOrDefault(false)

        fun encoderSupports(w: Int, h: Int): Boolean = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { ci ->
                ci.isEncoder && ci.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) } &&
                    ci.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities.let { vc ->
                        vc.isSizeSupported(w, h) && vc.isSizeSupported(h, w)
                    }
            }
        }.getOrDefault(false)
    }
}
