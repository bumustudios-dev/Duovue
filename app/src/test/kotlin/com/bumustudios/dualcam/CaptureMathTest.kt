package com.bumustudios.dualcam

import com.bumustudios.dualcam.camera.Affine
import com.bumustudios.dualcam.camera.AudioDsp
import com.bumustudios.dualcam.camera.Cam
import com.bumustudios.dualcam.camera.EncoderBudget
import com.bumustudios.dualcam.camera.FrameTurn
import com.bumustudios.dualcam.camera.LayoutMath
import com.bumustudios.dualcam.camera.LayoutMode
import com.bumustudios.dualcam.camera.LayoutSpec
import com.bumustudios.dualcam.camera.PipShape
import com.bumustudios.dualcam.camera.TexMath
import com.bumustudios.dualcam.camera.Timelapse
import com.bumustudios.dualcam.camera.TimelapseClock
import com.bumustudios.dualcam.camera.VideoPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Timelapse timestamps, gain and limiter, encoder budget, single and landscape layouts, frame turns and file sizes. */
class CaptureMathTest {

    // ---- timelapse
    @Test fun timelapseKeepsOneFramePerIntervalAt30fps() {
        val start = 1_000_000_000L
        val clock = TimelapseClock(start, Timelapse.X10.intervalNs)
        val kept = ArrayList<Long>()
        var t = start
        repeat(300) { clock.ptsFor(t)?.let(kept::add); t += 33_333_333L }   // 10 s of 30 fps drawing
        assertEquals(30.0, kept.size.toDouble(), 1.0)
        assertEquals(0L, kept.first())
        for (i in 1 until kept.size) assertEquals(TimelapseClock.FRAME_US, kept[i] - kept[i - 1])
    }

    @Test fun timelapseIntervalOfSecondsAndNoBurstAfterAStall() {
        val clock = TimelapseClock(0L, Timelapse.S2.intervalNs)
        assertEquals(0L, clock.ptsFor(0L))
        assertNull(clock.ptsFor(1_000_000_000L))
        assertEquals(TimelapseClock.FRAME_US, clock.ptsFor(2_000_000_000L))
        // the app stalled for 10 s: one frame, then the next one interval later, not five at once
        assertEquals(2 * TimelapseClock.FRAME_US, clock.ptsFor(12_000_000_000L))
        assertNull(clock.ptsFor(12_100_000_000L))
        assertEquals(3, clock.frames.toInt())
    }

    @Test fun timelapseOutputLength() {
        // 60 s at 30x keeps 60 frames: 2 s of video
        assertEquals(2000.0, TimelapseClock.outputMs(60_000, Timelapse.X30.intervalNs).toDouble(), 40.0)
    }

    @Test fun rateLimitedClockKeepsTheAskedFrameRate() {
        for (fps in listOf(24, 25)) {
            val clock = com.bumustudios.dualcam.camera.RateLimitedClock(com.bumustudios.dualcam.camera.RecordingClock(0L, 44_100), 0L, fps)
            var kept = 0
            var t = 0L
            repeat(300) { if (clock.ptsFor(t) != null) kept++; t += 33_333_333L }   // 10 s of drawing at 30 fps
            assertEquals(fps * 10.0, kept.toDouble(), 3.0)
        }
    }

    // ---- covers
    @Test fun coverInPictureSpaceMapsIntoTheSlot() {
        // identity picture matrix: picture space is slot space
        val id = Affine.identity()
        val r = com.bumustudios.dualcam.camera.CoverMath.toSlot(0.2f, 0.3f, 0.4f, 0.6f, id)!!
        assertEquals(0.2f, r[0], 1e-5f); assertEquals(0.3f, r[1], 1e-5f); assertEquals(0.4f, r[2], 1e-5f); assertEquals(0.6f, r[3], 1e-5f)
        // a cover outside a cropped slot is dropped; one on its edge is clipped
        val crop = TexMath.pictureMatrix(false, 1000, 1000, 2f)   // slot samples picture v 0.25..0.75
        assertNull(com.bumustudios.dualcam.camera.CoverMath.toSlot(0.1f, 0.8f, 0.2f, 0.9f, crop))
        val clipped = com.bumustudios.dualcam.camera.CoverMath.toSlot(0.1f, 0.7f, 0.2f, 0.9f, crop)!!
        assertEquals(1f, clipped[3], 1e-5f)
    }

    @Test fun affineInverse() {
        val m = Affine(TexMath.pictureMatrix(true, 720, 1280, 16f / 9, FrameTurn.CW))
        val (u, v) = m.apply(0.3f, 0.7f)
        val (u2, v2) = m.inverse2d().apply(u, v)
        assertEquals(0.3f, u2, 1e-5f); assertEquals(0.7f, v2, 1e-5f)
    }

    @Test fun animatedLayoutStartsAndEndsOnTheLayouts() {
        val a = LayoutMath.slots(LayoutSpec(mode = LayoutMode.PIP), 1080, 1920)
        val b = LayoutMath.slots(LayoutSpec(mode = LayoutMode.SPLIT_VERTICAL), 1080, 1920)
        val start = LayoutMath.lerpSlots(a, b, 0f); val end = LayoutMath.lerpSlots(a, b, 1f)
        assertEquals(a.first { it.cam == Cam.FRONT }.rect, start.first { it.cam == Cam.FRONT }.rect)
        assertEquals(b.first { it.cam == Cam.FRONT }.rect, end.first { it.cam == Cam.FRONT }.rect)
    }

    @Test fun frameStylesChangeOnlyTheInset() {
        val thick = LayoutMath.slots(LayoutSpec(style = com.bumustudios.dualcam.camera.FrameStyle.THICK), 1080, 1920)
        val none = LayoutMath.slots(LayoutSpec(style = com.bumustudios.dualcam.camera.FrameStyle.NONE), 1080, 1920)
        assertEquals(0f, none.last().borderPx, 1e-5f)
        assertTrue(thick.last().borderPx > LayoutMath.slots(LayoutSpec(), 1080, 1920).last().borderPx)
        assertEquals(0f, thick.first().borderPx, 1e-5f)
    }

    // ---- audio
    @Test fun zeroGainLeavesSamplesUntouched() {
        val b = byteArrayOf(0x34, 0x12, 0xCC.toByte(), 0xED.toByte())
        val copy = b.copyOf()
        AudioDsp.applyGain(b, b.size, 0)
        assertTrue(copy.contentEquals(b))
    }

    @Test fun gainOfSixDbDoublesQuietSamples() {
        val s = 1000
        val b = byteArrayOf((s and 0xFF).toByte(), (s shr 8).toByte())
        AudioDsp.applyGain(b, 2, 6)
        val out = ((b[0].toInt() and 0xFF) or (b[1].toInt() shl 8)).toShort().toInt()
        assertEquals(1995.0, out.toDouble(), 10.0)
    }

    @Test fun limiterNeverClipsAndIsMonotonic() {
        var last = 0f
        for (i in 0..400) {
            val x = i / 100f   // up to 4x full scale
            val y = AudioDsp.limit(x)
            assertTrue(y <= 1f && y >= last - 1e-6f)
            last = y
        }
        assertEquals(0.5f, AudioDsp.limit(0.5f), 1e-6f)
        assertEquals(-AudioDsp.limit(0.95f), AudioDsp.limit(-0.95f), 1e-6f)
    }

    @Test fun peakOfPcm() {
        val b = byteArrayOf(0, 0, 0x00, 0x40, 0x00, 0xC0.toByte())   // 0, 16384, -16384
        assertEquals(0.5f, AudioDsp.peak(b, b.size), 1e-3f)
    }

    // ---- encoder budget
    @Test fun budgetChecksInstancesAndPixelRate() {
        val hd = EncoderBudget.Stream(1080, 1920); val cam = EncoderBudget.Stream(720, 1280)
        assertTrue(EncoderBudget.fits(listOf(hd, cam, cam), maxInstances = 4, pixelRateLimit = null))
        assertFalse(EncoderBudget.fits(listOf(hd, cam, cam), maxInstances = 2, pixelRateLimit = null))
        val fourK30 = 3840L * 2160 * 30
        assertTrue(EncoderBudget.fits(listOf(hd, cam, cam), 8, fourK30))
        assertFalse(EncoderBudget.fits(listOf(hd, hd, hd, hd, hd), 8, fourK30))
    }

    @Test fun cameraFileSizesAreEvenAndCapped() {
        assertEquals(720 to 1280, VideoPresets.cameraFile(720, 1280, 1920))
        assertEquals(720 to 1280, VideoPresets.cameraFile(1080, 1920, 1280))
        val (w, h) = VideoPresets.cameraFile(1001, 777, 4000)
        assertEquals(0, w % 16); assertEquals(0, h % 16)
    }

    @Test fun bitrateFollowsSize() {
        assertEquals(9_000_000.0, VideoPresets.bitrateFor(1080, 1920).toDouble(), 100_000.0)
        assertEquals(VideoPresets.bitrateFor(1920, 1080), VideoPresets.bitrateFor(1080, 1920))
    }

    // ---- layouts
    @Test fun singleLayoutIsTheMainCameraFullFrame() {
        val s = LayoutMath.slots(LayoutSpec(mode = LayoutMode.SINGLE), 1080, 1920)
        assertEquals(1, s.size); assertEquals(Cam.BACK, s[0].cam)
        val swapped = LayoutMath.slots(LayoutSpec(mode = LayoutMode.SINGLE, swapped = true), 1080, 1920)
        assertEquals(Cam.FRONT, swapped[0].cam)
    }

    @Test fun landscapeInsetHasTheSamePixelSizeAsPortrait() {
        val (pw, ph) = LayoutMath.pipSize(0.3f, PipShape.ROUNDED, 1080, 1920)
        val (lw, lh) = LayoutMath.pipSize(0.3f, PipShape.ROUNDED, 1920, 1080)
        assertEquals(pw * 1080, lw * 1920, 0.5f)
        assertEquals(ph * 1920, lh * 1080, 0.5f)
        val inset = LayoutMath.slots(LayoutSpec(pipFraction = 0.3f), 1920, 1080).last().rect
        assertTrue(inset.l >= 0f && inset.r <= 1f && inset.t >= 0f && inset.b <= 1f)
    }

    @Test fun camAtFindsTheTopmostSlot() {
        val spec = LayoutSpec(pipCorner = com.bumustudios.dualcam.camera.Corner.TOP_LEFT)
        val r = LayoutMath.slots(spec, 1080, 1920).last().rect
        assertEquals(Cam.FRONT, LayoutMath.camAt(spec, (r.l + r.r) / 2, (r.t + r.b) / 2, 1080, 1920)!!.cam)
        assertEquals(Cam.BACK, LayoutMath.camAt(spec, 0.9f, 0.9f, 1080, 1920)!!.cam)
    }

    @Test fun screenToFrameRoundTripsWithTheTurnedPreview() {
        // Phone turned counter-clockwise (top edge to the left): the screen's top-right corner is the world's top-left.
        assertEquals(0f to 0f, LayoutMath.screenToFrame(1f, 0f, FrameTurn.CCW))
        // turned clockwise (top edge to the right): the screen's bottom-left corner is the world's top-left
        assertEquals(0f to 0f, LayoutMath.screenToFrame(0f, 1f, FrameTurn.CW))
        assertEquals(0.3f to 0.6f, LayoutMath.screenToFrame(0.3f, 0.6f, FrameTurn.NONE))
        val (dx, dy) = LayoutMath.screenDeltaToFrame(0f, -0.1f, FrameTurn.CCW)   // CCW: up the screen is towards the world's left
        assertEquals(-0.1f, dx, 1e-6f); assertEquals(0f, abs(dy), 1e-6f)
    }

    @Test fun turnedSlotMatrixSamplesTheUprightPictureTurned() {
        val id = Affine.identity()
        // CW: frame point (u=1, v=1), top-right, comes from the picture's top-left (0, 1)
        val cw = Affine(TexMath.slotMatrix(id, false, 720, 1280, 1280f / 720, FrameTurn.CW)).apply(1f, 1f)
        assertEquals(0f, cw.first, 1e-5f); assertEquals(1f, cw.second, 1e-5f)
        // CCW: frame top-right comes from the picture's bottom-right (1, 0)
        val ccw = Affine(TexMath.slotMatrix(id, false, 720, 1280, 1280f / 720, FrameTurn.CCW)).apply(1f, 1f)
        assertEquals(1f, ccw.first, 1e-5f); assertEquals(0f, ccw.second, 1e-5f)
    }

    @Test fun turnedPortraitPictureFillsALandscapeSlotWithoutCrop() {
        // a 720x1280 upright picture turned into a 16:9 slot uses the whole picture: u spans 0..1
        val m = TexMath.slotMatrix(Affine.identity(), false, 720, 1280, 16f / 9, FrameTurn.CCW)
        val a = Affine(m).apply(0f, 0.5f); val b = Affine(m).apply(1f, 0.5f)
        assertEquals(1f, abs(a.second - b.second), 1e-4f)
    }

    @Test fun orientationToTurn() {
        assertEquals(FrameTurn.CW, FrameTurn.fromOrientation(90, FrameTurn.CCW))
        assertEquals(FrameTurn.CCW, FrameTurn.fromOrientation(270, FrameTurn.CW))
        assertEquals(FrameTurn.CW, FrameTurn.fromOrientation(10, FrameTurn.CW))
        assertEquals(FrameTurn.CCW, FrameTurn.fromOrientation(-1, FrameTurn.CCW))
    }
}
