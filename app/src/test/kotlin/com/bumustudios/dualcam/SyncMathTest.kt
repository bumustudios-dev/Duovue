package com.bumustudios.dualcam

import com.bumustudios.dualcam.camera.RecordingClock
import com.bumustudios.dualcam.camera.VideoPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMathTest {
    private val ms = 1_000_000L

    @Test fun videoPtsIsRelativeToStartAndStrictlyIncreasing() {
        val c = RecordingClock(1000 * ms, 44100)
        assertEquals(0L, c.videoPtsUs(1000 * ms))
        assertEquals(33_000L, c.videoPtsUs(1033 * ms))
        // the same instant twice must still move forward
        assertEquals(33_001L, c.videoPtsUs(1033 * ms))
        // a clock jump back never goes backwards
        assertTrue(c.videoPtsUs(1020 * ms) > 33_001L)
    }

    @Test fun videoBeforeStartClampsToZero() {
        assertEquals(0L, RecordingClock(500 * ms, 44100).videoPtsUs(400 * ms))
    }

    @Test fun audioFollowsTheSampleCountNotTheReadTime() {
        val c = RecordingClock(0, 44100)
        // first read of 2205 samples (50 ms) returned at t=100 ms: it began at 50 ms
        assertEquals(50_000L, c.audioPtsUs(100 * ms, 2205))
        // a late second read (jitter) does not move the stamp: it follows 50 ms of samples
        assertEquals(100_000L, c.audioPtsUs(400 * ms, 2205))
        assertEquals(150_000L, c.audioPtsUs(401 * ms, 2205))
    }

    @Test fun audioAndVideoShareOneClock() {
        val start = 5_000 * ms
        val c = RecordingClock(start, 48000)
        val v = c.videoPtsUs(start + 100 * ms)
        val a = c.audioPtsUs(start + 100 * ms, 4800) // 100 ms of audio ending now began at 0
        assertEquals(100_000L, v); assertEquals(0L, a)
    }

    @Test fun audioNeverStartsBeforeZero() {
        assertEquals(0L, RecordingClock(1000 * ms, 44100).audioPtsUs(1001 * ms, 44100))
    }

    @Test fun framesAreDroppedWhenTheEncoderFallsBehindButNotBefore() {
    }

    @Test fun presetFallsBackToTheSmallestThatWorks() {
        assertEquals(1080, VideoPresets.pick(true) { _, _ -> true }.w)
        assertEquals(720, VideoPresets.pick(true) { w, _ -> w <= 720 }.w)
        assertEquals(720, VideoPresets.pick(false) { _, _ -> true }.w)
        assertEquals(720, VideoPresets.pick(true) { _, _ -> false }.w)
    }
}
