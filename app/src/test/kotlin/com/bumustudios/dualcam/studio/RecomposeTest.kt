package com.bumustudios.dualcam.studio

import com.bumustudios.dualcam.camera.Cam
import com.bumustudios.dualcam.camera.LayoutMath
import com.bumustudios.dualcam.camera.LayoutMode
import com.bumustudios.dualcam.camera.LayoutSpec
import com.bumustudios.dualcam.camera.NRect
import com.bumustudios.dualcam.camera.Slot
import com.bumustudios.dualcam.camera.SlotShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecomposeTest {
    private val W = 1080
    private val H = 1920
    private val pip = LayoutSpec(mode = LayoutMode.PIP)
    private val split = LayoutSpec(mode = LayoutMode.SPLIT_VERTICAL)

    private fun assertRect(e: NRect, a: NRect) {
        assertEquals(e.l, a.l, 1e-4f); assertEquals(e.t, a.t, 1e-4f); assertEquals(e.r, a.r, 1e-4f); assertEquals(e.b, a.b, 1e-4f)
    }

    @Test fun oneSegmentDrawsExactlyTheCameraLayout() {
        val segs = Recompose.single(pip)
        val drawn = Recompose.slotsAt(segs, 5_000_000, W, H)
        val expected = LayoutMath.slots(pip, W, H)
        assertEquals(expected.map { it.cam }, drawn.map { it.cam })
        expected.zip(drawn).forEach { (e, d) -> assertRect(e.rect, d.rect); assertEquals(e.radiusPx, d.radiusPx, 1e-3f); assertEquals(1f, d.alpha) }
    }

    @Test fun cutsSplitTheTimelineAndKeepTheLayoutUntilEdited() {
        var segs = Recompose.single(pip)
        segs = Recompose.addCut(segs, 2_000_000)
        assertEquals(2, segs.size)
        assertEquals(pip, segs[1].layout)
        segs = Recompose.setLayout(segs, 1, split)
        assertEquals(0, Recompose.indexAt(segs, 1_999_999))
        assertEquals(1, Recompose.indexAt(segs, 2_000_000))
        // well after the transition: the split layout as is
        val after = Recompose.slotsAt(segs, 3_000_000, W, H)
        assertRect(NRect(0f, 0f, 1f, 0.5f), after.first { it.cam == Cam.BACK }.rect)
        assertRect(NRect(0f, 0.5f, 1f, 1f), after.first { it.cam == Cam.FRONT }.rect)
        // before the cut: picture in picture
        val before = Recompose.slotsAt(segs, 1_000_000, W, H)
        assertRect(NRect(0f, 0f, 1f, 1f), before.first { it.cam == Cam.BACK }.rect)
    }

    @Test fun aCutChangesAtOnceAndASmoothChangeMovesOver300ms() {
        val base = Recompose.setLayout(Recompose.addCut(Recompose.single(pip), 2_000_000, Transition.CUT), 1, split)
        val atCut = Recompose.slotsAt(base, 2_000_000, W, H)
        assertRect(NRect(0f, 0f, 1f, 0.5f), atCut.first { it.cam == Cam.BACK }.rect)

        val smooth = Recompose.setTransition(base, 1, Transition.SMOOTH)
        val start = Recompose.slotsAt(smooth, 2_000_000, W, H).first { it.cam == Cam.BACK }.rect
        assertRect(NRect(0f, 0f, 1f, 1f), start)                              // p = 0: still the old place
        val mid = Recompose.slotsAt(smooth, 2_150_000, W, H).first { it.cam == Cam.BACK }.rect
        assertEquals(0.75f, mid.b, 1e-3f)                                       // halfway (smoothstep(0.5) = 0.5)
        val end = Recompose.slotsAt(smooth, 2_000_000 + Recompose.TRANSITION_US, W, H).first { it.cam == Cam.BACK }.rect
        assertRect(NRect(0f, 0f, 1f, 0.5f), end)
    }

    @Test fun blendMovesTheInsetAndRoundsItsCornersAway() {
        val a = LayoutMath.slots(pip, W, H).first { it.cam == Cam.FRONT }
        val b = LayoutMath.slots(split, W, H).first { it.cam == Cam.FRONT }
        val mid = Recompose.blend(pip, split, 0.5f, W, H).first { it.cam == Cam.FRONT }
        assertEquals((a.rect.l + b.rect.l) / 2, mid.rect.l, 1e-4f)
        assertEquals((a.rect.b + b.rect.b) / 2, mid.rect.b, 1e-4f)
        assertEquals((a.radiusPx + b.radiusPx) / 2, mid.radiusPx, 1e-3f)
        assertEquals(1f, mid.alpha)
    }

    @Test fun duringASwapTheShrinkingPictureIsDrawnOnTop() {
        val swapped = pip.copy(swapped = true)
        // late in the move the back camera is nearly the inset: it must be drawn last (on top)
        val late = Recompose.blend(pip, swapped, 0.9f, W, H)
        assertEquals(Cam.BACK, late.last().cam)
        val early = Recompose.blend(pip, swapped, 0.1f, W, H)
        assertEquals(Cam.FRONT, early.last().cam)
    }

    @Test fun aCameraThatIsOnlyInOneLayoutFades() {
        val full = NRect(0f, 0f, 1f, 1f)
        val both = LayoutMath.slots(pip, W, H)
        val backOnly = listOf(Slot(Cam.BACK, full, SlotShape.RECT, 0f, 0f))
        val mid = Recompose.blendSlots(both, backOnly, 0.25f)
        assertEquals(1f, mid.first { it.cam == Cam.BACK }.alpha)
        assertEquals(0.75f, mid.first { it.cam == Cam.FRONT }.alpha, 1e-6f)   // fading out, still where it was
        assertRect(both.first { it.cam == Cam.FRONT }.rect, mid.first { it.cam == Cam.FRONT }.rect)
        val back = Recompose.blendSlots(backOnly, both, 0.25f)
        assertEquals(0.25f, back.first { it.cam == Cam.FRONT }.alpha, 1e-6f)  // fading in
        assertEquals(Cam.FRONT, back.last().cam)                              // the inset over the full frame
    }

    @Test fun cutPointsAreLimitedAndKeptApart() {
        var segs = Recompose.single(pip)
        assertFalse(Recompose.canCut(segs, 0))
        segs = Recompose.addCut(segs, 1_000_000)
        assertFalse(Recompose.canCut(segs, 1_200_000))               // closer than MIN_GAP_US
        assertEquals(segs, Recompose.addCut(segs, 1_200_000))        // refused: unchanged
        for (k in 2..Recompose.MAX_CUTS) segs = Recompose.addCut(segs, k * 1_000_000L)
        assertEquals(Recompose.MAX_CUTS + 1, segs.size)
        assertFalse(Recompose.canCut(segs, 50_000_000))
        // removing one frees a place; the first segment cannot be removed
        segs = Recompose.removeCut(segs, 3)
        assertEquals(Recompose.MAX_CUTS, segs.size)
        assertEquals(segs, Recompose.removeCut(segs, 0))
        assertTrue(segs.zipWithNext().all { (x, y) -> x.startUs < y.startUs })
    }

    @Test fun cutsAreKeptInTimeOrder() {
        var segs = Recompose.single(pip)
        segs = Recompose.addCut(segs, 5_000_000)
        segs = Recompose.addCut(segs, 2_000_000)
        assertEquals(listOf(0L, 2_000_000L, 5_000_000L), segs.map { it.startUs })
    }

    @Test fun easingStartsAndEndsAtRest() {
        assertEquals(0f, Recompose.ease(0f), 0f)
        assertEquals(1f, Recompose.ease(1f), 0f)
        assertEquals(0.5f, Recompose.ease(0.5f), 1e-6f)
        assertTrue(Recompose.ease(0.1f) < 0.1f)
    }

    @Test fun aSingleFileEditIsOneFullFramePicture() {
        val e = StudioEdit(emptyMap(), Cam.BACK, null, Trim(0, 1), Recompose.single(split), 720, 1280, false)
        assertFalse(e.relayout)
        val s = e.slotsAt(0)
        assertEquals(1, s.size)
        assertRect(NRect(0f, 0f, 1f, 1f), s[0].rect)
    }

    @Test fun outputSizeFollowsTheSourcesAndTheEncoder() {
        val all = { _: Int, _: Int -> true }
        assertEquals(1080 to 1920, StudioMath.outputSize(true, StudioAspect.PORTRAIT, 1080, 1920, all))
        assertEquals(1920 to 1080, StudioMath.outputSize(true, StudioAspect.LANDSCAPE, 1080, 1920, all))
        assertEquals(720 to 1280, StudioMath.outputSize(true, StudioAspect.PORTRAIT, 720, 1280, all))       // no upscaling
        assertEquals(720 to 1280, StudioMath.outputSize(true, StudioAspect.PORTRAIT, 1080, 1920) { w, _ -> w <= 720 })
        assertEquals(1080 to 1920, StudioMath.outputSize(false, StudioAspect.PORTRAIT, 1080, 1920, all))
        assertEquals(1080 to 1920, StudioMath.outputSize(false, StudioAspect.PORTRAIT, 1081, 1921, all))    // made even
        assertEquals(720 to 1280, StudioMath.outputSize(false, StudioAspect.PORTRAIT, 2160, 3840) { w, h -> w * h <= 1280 * 720 })
    }

    @Test fun outputTimesStartAtZero() {
        assertEquals(0L, StudioMath.outPts(1_000_000, Trim(1_000_000, 2_000_000)))
        assertEquals(33_333L, StudioMath.outPts(1_033_333, Trim(1_000_000, 2_000_000)))
        assertTrue(StudioMath.bitrate(1080, 1920) in 8_500_000..9_500_000)   // like the recorder's 9 Mbit/s
        assertEquals(2_000_000, StudioMath.bitrate(320, 240))
    }
}
