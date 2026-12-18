package com.bumustudios.dualcam.reaction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class ReactionMathTest {
    private val ms = 1_000_000L   // ns

    @Test fun pausedTimeDoesNotCount() {
        val c = PausableClock()
        c.start(1_000 * ms)
        assertEquals(500_000L, c.elapsedUs(1_500 * ms))
        c.pause(2_000 * ms)
        assertEquals(1_000_000L, c.elapsedUs(9_000 * ms))      // stands still while paused
        c.resume(10_000 * ms)
        assertEquals(1_250_000L, c.elapsedUs(10_250 * ms))
        assertTrue(c.isRunning)
        c.pause(11_000 * ms); c.pause(12_000 * ms)              // a second pause changes nothing
        assertEquals(2_000_000L, c.elapsedUs(20_000 * ms))
    }

    @Test fun micStampsFollowTheSampleCountAndReanchorAfterAPause() {
        val s = MicStamper(44_100)
        // first read: 1024 samples returned at 100 ms of recording -> first sample captured 23.2 ms earlier
        val p0 = s.stamp(100_000, 1024)
        assertEquals(100_000 - 1024 * 1_000_000L / 44_100, p0)
        val p1 = s.stamp(999_999, 1024)                          // later reads follow the count, not the clock
        assertEquals(p0 + 1024 * 1_000_000L / 44_100, p1)
        // after a pause the clock is the anchor again, but time never goes back
        s.reanchor()
        val p2 = s.stamp(5_000_000, 1024)
        assertEquals(5_000_000 - 1024 * 1_000_000L / 44_100, p2)
        s.reanchor()
        val p3 = s.stamp(10, 1024)
        assertTrue(p3 > p2)
    }

    @Test fun downmixAveragesChannels() {
        val m = AudioMath.toMono(shortArrayOf(16384, 0, -16384, -16384), 4, 2)
        assertEquals(2, m.size)
        assertEquals(0.25f, m[0], 1e-6f)
        assertEquals(-0.5f, m[1], 1e-6f)
    }

    @Test fun resamplingKeepsLengthAndPitchAcrossBuffers() {
        val inRate = 48_000; val outRate = 44_100
        val r = AudioMath.Resampler(inRate, outRate)
        val tone = FloatArray(48_000) { sin(2 * PI * 440 * it / inRate).toFloat() }
        // feed in uneven chunks, as a decoder does
        val out = ArrayList<Float>()
        var i = 0
        for (n in generateSequence(1000) { if (it == 1000) 777 else 1000 }) {
            if (i >= tone.size) break
            val end = minOf(tone.size, i + n)
            out += r.process(tone.copyOfRange(i, end)).toList()
            i = end
        }
        assertTrue(abs(out.size - outRate) <= 2)                 // one second in, one second out
        // compare with the ideal tone at the output rate (linear interpolation error is small at 440 Hz)
        var maxErr = 0f
        for (k in 10 until out.size - 10) maxErr = maxOf(maxErr, abs(out[k] - sin(2 * PI * 440 * k / outRate).toFloat()))
        assertTrue("max error $maxErr", maxErr < 0.01f)
    }

    @Test fun sameRateIsUntouched() {
        val r = AudioMath.Resampler(44_100, 44_100)
        val x = floatArrayOf(0.1f, 0.2f)
        assertTrue(r.process(x) === x)
    }

    @Test fun mixAddsTheClipUnderTheVoiceAndNeverClips() {
        val out = ShortArray(3)
        AudioMath.mix(shortArrayOf(8192, 30000, -30000), floatArrayOf(0.25f, 0.9f, -0.9f), 3, 0.5f, out)
        assertEquals(((0.25f + 0.125f) * 32767).toInt().toShort(), out[0])   // below the knee: a plain sum
        assertTrue(out[1] in 26000..32767)                                    // above: bent, not wrapped
        assertTrue(out[2] in -32768..-26000)
        // no microphone: the clip alone
        AudioMath.mix(null, floatArrayOf(0.5f), 1, 1f, out)
        assertEquals((0.5f * 32767).toInt().toShort(), out[0])
    }

    @Test fun limiterIsMonotonicAndBounded() {
        var prev = -2f
        var x = -3f
        while (x <= 3f) {
            val y = AudioMath.limit(x)
            assertTrue(y >= prev); assertTrue(abs(y) < 1f || abs(x) < 1f)
            prev = y; x += 0.01f
        }
        assertEquals(0.5f, AudioMath.limit(0.5f), 0f)
    }
}
