package com.bumustudios.dualcam.camera

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.tanh

/** Software gain with a soft limiter, and the level the meter shows. Plain Kotlin over 16-bit PCM, pinned by AudioDspTest. */
object AudioDsp {
    const val MIN_GAIN_DB = -12
    const val MAX_GAIN_DB = 12
    /** Above this (about -1 dBFS) the limiter bends the signal instead of clipping it. */
    private const val KNEE = 0.89f

    fun linear(gainDb: Int): Float = 10f.pow(gainDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB) / 20f)

    /** One sample in -1..1 after [gain]: unchanged below the knee, smoothly compressed above it, never past full scale. */
    fun limit(x: Float): Float {
        val a = abs(x)
        if (a <= KNEE) return x
        val over = (a - KNEE) / (1f - KNEE)
        val y = KNEE + (1f - KNEE) * tanh(over)
        return if (x < 0) -y else y
    }

    /** Applies [gainDb] in place to [n] bytes of little-endian 16-bit PCM in [buf]. 0 dB leaves the bytes untouched. */
    fun applyGain(buf: ByteArray, n: Int, gainDb: Int) {
        if (gainDb == 0) return
        val g = linear(gainDb)
        var i = 0
        while (i + 1 < n) {
            val s = ((buf[i].toInt() and 0xFF) or (buf[i + 1].toInt() shl 8)).toShort()
            val y = limit(s / 32768f * g)
            val out = (y * 32767f).toInt().coerceIn(-32768, 32767)
            buf[i] = (out and 0xFF).toByte(); buf[i + 1] = (out shr 8).toByte()
            i += 2
        }
    }

    /** Peak of [n] bytes of 16-bit PCM as 0..1, for the level meter. */
    fun peak(buf: ByteArray, n: Int): Float {
        var m = 0
        var i = 0
        while (i + 1 < n) {
            val s = abs(((buf[i].toInt() and 0xFF) or (buf[i + 1].toInt() shl 8)).toShort().toInt())
            if (s > m) m = s
            i += 2
        }
        return (m / 32768f).coerceIn(0f, 1f)
    }
}

/**
 * Can the phone's H.264 encoder run [streams] at once (two-file recording runs up to three)? [maxInstances] is
 * CodecCapabilities.getMaxSupportedInstances(); [pixelRateLimit] the largest pixel rate (pixels x fps) the encoder's
 * performance points cover, or null when the phone does not publish them (API < 29 or no points): then only the
 * instance count decides.
 */
object EncoderBudget {
    data class Stream(val w: Int, val h: Int, val fps: Int = 30) { val pixelRate: Long get() = w.toLong() * h * fps }

    fun fits(streams: List<Stream>, maxInstances: Int, pixelRateLimit: Long?): Boolean {
        if (streams.size > maxInstances) return false
        if (pixelRateLimit == null) return true
        return streams.sumOf { it.pixelRate } <= pixelRateLimit
    }
}
