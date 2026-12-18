package com.bumustudios.dualcam.reaction

import kotlin.math.abs

/**
 * The recording clock of a Reaction take: time that runs only while recording and stands still while paused. The clip
 * plays on this clock and the file is stamped with it, so a paused take has no gap and the clip resumes exactly where
 * it stopped. Times are System.nanoTime() values; results in microseconds.
 */
class PausableClock {
    private var runningSinceNs = -1L
    private var bankedNs = 0L
    private var started = false

    val isRunning get() = runningSinceNs >= 0

    fun start(nowNs: Long) { check(!started) { "started twice" }; started = true; runningSinceNs = nowNs }

    fun pause(nowNs: Long) {
        if (runningSinceNs < 0) return
        bankedNs += (nowNs - runningSinceNs).coerceAtLeast(0)
        runningSinceNs = -1
    }

    fun resume(nowNs: Long) { if (started && runningSinceNs < 0) runningSinceNs = nowNs }

    /** Recorded time at [nowNs]. */
    fun elapsedUs(nowNs: Long): Long = (bankedNs + if (runningSinceNs >= 0) (nowNs - runningSinceNs).coerceAtLeast(0) else 0) / 1000
}

/**
 * Timestamps for the microphone: sample-count based (so audio never drifts), anchored to the [PausableClock] at the
 * first read after each start or resume, because the microphone's samples during a pause are thrown away. The anchor
 * never goes back, so timestamps always increase.
 */
class MicStamper(private val sampleRate: Int) {
    private var nextUs = -1L
    private var needAnchor = true

    /** Call on resume: the next read is anchored to the clock again. */
    fun reanchor() { needAnchor = true }

    /**
     * PTS of a read of [frames] samples that returned at recorded time [elapsedAtReturnUs]: the first sample was captured
     * one buffer before the read returned.
     */
    fun stamp(elapsedAtReturnUs: Long, frames: Int): Long {
        val dur = frames * 1_000_000L / sampleRate
        if (needAnchor) {
            val anchored = (elapsedAtReturnUs - dur).coerceAtLeast(0)
            nextUs = if (nextUs < 0) anchored else maxOf(nextUs, anchored)
            needAnchor = false
        }
        val pts = nextUs
        nextUs += dur
        return pts
    }
}

object AudioMath {
    /** 16-bit interleaved PCM to mono floats (-1..1), averaging the channels. */
    fun toMono(pcm: ShortArray, count: Int, channels: Int): FloatArray {
        val frames = count / channels
        val out = FloatArray(frames)
        for (i in 0 until frames) {
            var s = 0f
            for (c in 0 until channels) s += pcm[i * channels + c]
            out[i] = s / channels / 32768f
        }
        return out
    }

    /**
     * Linear resampler with state between calls, so a stream cut into buffers resamples like one long buffer. Good
     * enough for a clip that is mixed under a voice; the clip's own audio is never the only thing in the file.
     */
    class Resampler(private val inRate: Int, private val outRate: Int) {
        private var pos = 0.0          // position of the next output sample, in input samples, relative to [last]
        private var last = 0f
        private var primed = false

        fun process(input: FloatArray): FloatArray {
            if (inRate == outRate) return input
            if (input.isEmpty()) return input
            val step = inRate.toDouble() / outRate
            val out = ArrayList<Float>(((input.size + 1) / step).toInt() + 2)
            // virtual stream: [last] at index -1, then input[0..]
            if (!primed) { last = input[0]; primed = true; pos = 1.0 }
            while (pos < input.size) {
                val i = Math.floor(pos).toInt()
                val f = (pos - i).toFloat()
                val a = if (i - 1 < 0) last else input[i - 1]
                val b = input[i]
                // pos is measured from [last] = -1 so sample i is at pos i + 1; interpolate between i - 1 and i
                out.add(a + (b - a) * f)
                pos += step
            }
            pos -= input.size
            last = input[input.size - 1]
            return out.toFloatArray()
        }
    }

    /**
     * Voice plus clip at [clipGain], with a soft limiter: below 0.8 nothing changes, above it the peak is bent smoothly
     * towards 1.0 instead of clipping hard. Returns 16-bit PCM.
     */
    fun mix(mic: ShortArray?, clip: FloatArray?, frames: Int, clipGain: Float, out: ShortArray) {
        for (i in 0 until frames) {
            val m = if (mic != null) mic[i] / 32768f else 0f
            val c = if (clip != null && i < clip.size) clip[i] * clipGain else 0f
            out[i] = (limit(m + c) * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    fun limit(x: Float): Float {
        val a = abs(x)
        if (a <= KNEE) return x
        val over = (a - KNEE) / (1 - KNEE)
        val bent = KNEE + (1 - KNEE) * (over / (1 + over))
        return if (x < 0) -bent else bent
    }

    private const val KNEE = 0.8f
}
