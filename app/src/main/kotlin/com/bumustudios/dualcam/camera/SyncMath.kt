package com.bumustudios.dualcam.camera

/**
 * Presentation timestamps of one recording, all on one clock: [System.nanoTime] minus the recording's start.
 *
 * Video frames are stamped with the time the compositor drew them. Audio is stamped from the sample count, anchored at the
 * first buffer: its first sample was captured one buffer-duration before the read returned. Because the audio PTS follows
 * the sample count it never drifts, and a slow video frame never moves audio: the compositor draws at a fixed 30 fps and an encoder that falls behind skips frames, audio is never dropped.
 */
class RecordingClock(private val startNs: Long, private val sampleRate: Int) : FrameClock {
    override fun ptsFor(nowNs: Long): Long = videoPtsUs(nowNs)

    private var audioAnchorNs = Long.MIN_VALUE
    private var audioSamples = 0L
    private var lastVideoPtsUs = -1L

    /** PTS in microseconds for a video frame drawn at [nowNs]; strictly increasing. */
    fun videoPtsUs(nowNs: Long): Long {
        var us = (nowNs - startNs) / 1000
        if (us < 0) us = 0
        if (us <= lastVideoPtsUs) us = lastVideoPtsUs + 1
        lastVideoPtsUs = us
        return us
    }

    /** PTS in microseconds of the first sample of a read that returned [frames] samples at [readReturnedNs]. */
    fun audioPtsUs(readReturnedNs: Long, frames: Int): Long {
        if (audioAnchorNs == Long.MIN_VALUE) {
            val bufferNs = frames * 1_000_000_000L / sampleRate
            audioAnchorNs = (readReturnedNs - bufferNs - startNs).coerceAtLeast(0)
        }
        val us = (audioAnchorNs + audioSamples * 1_000_000_000L / sampleRate) / 1000
        audioSamples += frames
        return us
    }
}

/** Decides, for each frame the compositor draws while recording, whether it is encoded and with which timestamp (us). */
fun interface FrameClock {
    /** The PTS in microseconds for a frame drawn at [nowNs], or null to leave this frame out. */
    fun ptsFor(nowNs: Long): Long?
}

/**
 * Timelapse: one frame is kept every [intervalNs] of real time, and the kept frames are played back at 30 fps, so the video is
 * [intervalNs] / 33.3 ms times faster than life. The first frame is kept at once. There is no audio in a timelapse.
 */
class TimelapseClock(private val startNs: Long, private val intervalNs: Long) : FrameClock {
    private var kept = 0L
    private var nextNs = startNs

    override fun ptsFor(nowNs: Long): Long? {
        if (nowNs < nextNs) return null
        // Catch up without bursts: the next frame is due one interval after this one, not after the missed slot.
        nextNs = if (nowNs - nextNs > intervalNs) nowNs + intervalNs else nextNs + intervalNs
        return kept++ * FRAME_US
    }

    /** Frames kept so far. */
    val frames: Long get() = kept

    companion object {
        const val FRAME_US = 1_000_000L / 30
        /** Output seconds for [realMs] of recording at [intervalNs]. */
        fun outputMs(realMs: Long, intervalNs: Long): Long = if (intervalNs <= 0) realMs else (realMs * 1_000_000L / intervalNs + 1) * FRAME_US / 1000
    }
}

/**
 * 24 or 25 fps: the compositor draws at 30 fps, and this keeps the frames nearest to an even [fps] grid. Timestamps stay the real
 * draw times from [inner], so sound and picture stay in step.
 */
class RateLimitedClock(private val inner: RecordingClock, startNs: Long, fps: Int) : FrameClock {
    private val intervalNs = 1_000_000_000L / fps
    private var nextNs = startNs

    override fun ptsFor(nowNs: Long): Long? {
        // half a 30 fps tick of tolerance, so a frame drawn a little early still counts for its slot
        if (nowNs + 16_000_000L < nextNs) return null
        nextNs = maxOf(nextNs + intervalNs, nowNs + intervalNs / 2)
        return inner.videoPtsUs(nowNs)
    }
}

/** The timelapse choices: a speed (frames kept every N x 33.3 ms) or a fixed interval of whole seconds. */
enum class Timelapse(val intervalNs: Long) {
    OFF(0), X2(2 * 33_333_333L), X5(5 * 33_333_333L), X10(10 * 33_333_333L), X30(30 * 33_333_333L),
    S1(1_000_000_000L), S2(2_000_000_000L), S5(5_000_000_000L);
}

/** Output sizes, tried in order until the device's encoder accepts one. */
object VideoPresets {
    data class Preset(val w: Int, val h: Int, val bitrate: Int)
    val ALL = listOf(Preset(1080, 1920, 9_000_000), Preset(720, 1280, 5_000_000))

    /** About 4.3 bits per 100 pixels per frame at 30 fps: 9 Mbps at 1080p, 4 Mbps at 720p, with a floor of 2 Mbps. */
    fun bitrateFor(w: Int, h: Int): Int = (w.toLong() * h * 30 * 0.145).toInt().coerceIn(2_000_000, 12_000_000)

    /** A frame of [aspect] whose short side is [short] pixels (rounded to 16): 9:16, 16:9, 1:1 or 4:5. */
    fun frameSize(short: Int, aspect: OutputAspect): Pair<Int, Int> {
        fun r16(x: Float) = (Math.round(x / 16f) * 16).coerceAtLeast(16)
        return when (aspect) {
            OutputAspect.PORTRAIT -> short to r16(short * 16f / 9f)
            OutputAspect.LANDSCAPE -> r16(short * 16f / 9f) to short
            OutputAspect.SQUARE -> short to short
            OutputAspect.FOUR_FIVE -> short to r16(short * 5f / 4f)
        }
    }

    /** [p] for the frame [aspect]: a landscape frame swaps width and height. */
    fun oriented(p: Preset, aspect: OutputAspect): Preset = if (aspect == OutputAspect.LANDSCAPE) Preset(p.h, p.w, p.bitrate) else p

    /** A size for one camera's own file: the camera picture's upright size, even, at most [maxLong] on the long side. */
    fun cameraFile(uprightW: Int, uprightH: Int, maxLong: Int): Pair<Int, Int> {
        val long = maxOf(uprightW, uprightH)
        val scale = if (long > maxLong) maxLong.toFloat() / long else 1f
        fun even16(x: Float) = (Math.round(x / 16f) * 16).coerceAtLeast(16)
        return even16(uprightW * scale) to even16(uprightH * scale)
    }

    /** [maxLongSide] is what the encoder reports; the first preset that fits, or the smallest. */
    fun pick(wantHd: Boolean, supports: (Int, Int) -> Boolean): Preset {
        val order = if (wantHd) ALL else ALL.reversed()
        return order.firstOrNull { supports(it.w, it.h) } ?: ALL.last()
    }
}
