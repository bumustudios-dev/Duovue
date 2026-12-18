package com.bumustudios.dualcam.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineMathTest {
    /** [n] frames at 30 fps from [startUs], a sync frame every [gop] frames. */
    private fun clip(n: Int, gop: Int = 30, startUs: Long = 0, frameUs: Long = 33_333): FrameIndex =
        FrameIndex(LongArray(n) { startUs + it * frameUs }, BooleanArray(n) { it % gop == 0 })

    @Test fun framesAreSortedIntoPresentationOrderAndKeysKept() {
        // decode order I P B B (B-frames shown before the P)
        val idx = FrameIndex(longArrayOf(0, 100, 33, 66), booleanArrayOf(true, false, false, false))
        assertEquals(listOf(0L, 33L, 66L, 100L), idx.pts.toList())
        assertEquals(listOf(0L), idx.keys.toList())
    }

    @Test fun indexAtFindsTheFrameOnScreen() {
        val idx = clip(10)
        assertEquals(0, idx.indexAt(-5))           // before the first frame: the first one
        assertEquals(0, idx.indexAt(0))
        assertEquals(0, idx.indexAt(33_332))       // still frame 0 on screen
        assertEquals(1, idx.indexAt(33_333))
        assertEquals(9, idx.indexAt(10_000_000))   // after the end: the last one
    }

    @Test fun stepMovesOneFrameAndClamps() {
        val idx = clip(10)
        assertEquals(33_333L, idx.step(0, 1))
        assertEquals(0L, idx.step(0, -1))
        assertEquals(idx.last, idx.step(idx.last, 1))
        assertEquals(idx.pts[4], idx.step(idx.pts[5] + 10, -1))
    }

    @Test fun frameDurationIsTheMedianGapAndDurationCountsTheLastFrame() {
        val pts = longArrayOf(0, 33_333, 66_666, 200_000, 233_333, 266_666)   // one long gap (a dropped frame)
        val idx = FrameIndex(pts, BooleanArray(pts.size) { it == 0 })
        assertEquals(33_333L, idx.frameUs)
        assertEquals(266_666L + 33_333L, idx.durationUs)
    }

    @Test fun trimSnapsToFramesAndKeepsAMinimumLength() {
        val idx = clip(100)
        var t = TimelineMath.full(idx)
        assertTrue(TimelineMath.isFull(idx, t))
        t = TimelineMath.setIn(idx, t, idx.pts[10] + 5_000)   // between frames: the one on screen
        assertEquals(idx.pts[10], t.inUs)
        t = TimelineMath.setOut(idx, t, idx.pts[50])
        assertEquals(idx.pts[50], t.outUs)
        assertEquals(41, TimelineMath.frameCount(idx, t))
        // in cannot pass out - (MIN_FRAMES - 1)
        t = TimelineMath.setIn(idx, t, idx.pts[60])
        assertEquals(idx.pts[50 - (TimelineMath.MIN_FRAMES - 1)], t.inUs)
        assertEquals(TimelineMath.MIN_FRAMES, TimelineMath.frameCount(idx, t))
        // out cannot go before in + (MIN_FRAMES - 1)
        t = TimelineMath.setOut(idx, t, 0)
        assertEquals(TimelineMath.MIN_FRAMES, TimelineMath.frameCount(idx, t))
        assertFalse(TimelineMath.isFull(idx, t))
    }

    @Test fun nudgeMovesTheHandlesByExactlyOneFrame() {
        val idx = clip(100)
        val t0 = Trim(idx.pts[20], idx.pts[80])
        assertEquals(idx.pts[21], TimelineMath.nudgeIn(idx, t0, 1).inUs)
        assertEquals(idx.pts[19], TimelineMath.nudgeIn(idx, t0, -1).inUs)
        assertEquals(idx.pts[79], TimelineMath.nudgeOut(idx, t0, -1).outUs)
        assertEquals(idx.last, TimelineMath.nudgeOut(idx, Trim(idx.pts[20], idx.last), 1).outUs)
        assertEquals(idx.first, TimelineMath.nudgeIn(idx, Trim(idx.first, idx.last), -1).inUs)
    }

    @Test fun durationOfATrimIncludesTheOutFrame() {
        val idx = clip(90)
        assertEquals(31 * 33_333L, TimelineMath.durationUs(idx, Trim(idx.pts[30], idx.pts[60])))
    }

    @Test fun quickTrimStartsOnTheNearestSyncFrameAndEndsOnAGroupBoundary() {
        val idx = clip(300)   // 10 s, sync frame every second
        // asked 1.2 s .. 6.6 s: starts at the sync frame at 1 s, ends before the sync frame at 7 s (nearest to 6.63 s)
        val r = TimelineMath.quickRange(idx, Trim(idx.pts[36], idx.pts[198]))
        assertEquals(idx.pts[30], r.startUs)
        assertEquals(idx.pts[210], r.endUs)
        // asked 1.8 s: the sync frame at 2 s is nearer
        assertEquals(idx.pts[60], TimelineMath.quickRange(idx, Trim(idx.pts[54], idx.pts[198])).startUs)
        // the shown result matches the copy
        val shown = TimelineMath.quickTrim(idx, Trim(idx.pts[36], idx.pts[198]))
        assertEquals(idx.pts[30], shown.inUs)
        assertEquals(idx.pts[209], shown.outUs)
    }

    @Test fun quickTrimRunsToTheEndWhenTheEndIsNearer() {
        val idx = clip(300)
        val r = TimelineMath.quickRange(idx, Trim(idx.pts[0], idx.pts[295]))
        assertEquals(Long.MAX_VALUE, r.endUs)
        assertEquals(idx.last, TimelineMath.quickTrim(idx, Trim(idx.pts[0], idx.pts[295])).outUs)
    }

    @Test fun quickTrimNeverEndsBeforeItStarts() {
        val idx = clip(300)
        val r = TimelineMath.quickRange(idx, Trim(idx.pts[150], idx.pts[152]))
        assertTrue(r.endUs > r.startUs)
    }

    @Test fun audioIsKeptByWholeAacFramesFromTheCut() {
        val frame = 1024 * 1_000_000L / 48_000   // 21 333 us
        val start = 1_000_000L; val end = 2_000_000L
        val kept = (0 until 200).map { it * frame }.filter { TimelineMath.keepAudio(it, start, end) }
        assertTrue(kept.first() >= start && kept.first() - start < frame)   // first AAC frame at or after the cut, within 21 ms
        assertTrue(kept.last() < end)
        assertEquals(kept.first() - start, TimelineMath.outPts(kept.first(), start))
    }

    @Test fun labelsShowHundredths() {
        assertEquals("0:00.00", TimelineMath.label(0))
        assertEquals("0:01.03", TimelineMath.label(1_033_333))
        assertEquals("1:05.50", TimelineMath.label(65_500_000))
    }
}
