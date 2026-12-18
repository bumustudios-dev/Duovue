package com.bumustudios.dualcam

import com.bumustudios.dualcam.camera.Cam
import com.bumustudios.dualcam.camera.Corner
import com.bumustudios.dualcam.camera.CropMath
import com.bumustudios.dualcam.camera.LayoutMath
import com.bumustudios.dualcam.camera.LayoutMode
import com.bumustudios.dualcam.camera.LayoutSpec
import com.bumustudios.dualcam.camera.PipShape
import com.bumustudios.dualcam.camera.SlotShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutMathTest {
    private val W = 1080
    private val H = 1920

    @Test fun pipHasBackBigAndFrontSmall() {
        val s = LayoutMath.slots(LayoutSpec(), W, H)
        assertEquals(listOf(Cam.BACK, Cam.FRONT), s.map { it.cam })
        assertEquals(1f, s[0].rect.w, 0f); assertEquals(1f, s[0].rect.h, 0f)
        assertEquals(0.32f, s[1].rect.w, 1e-5f)
    }

    @Test fun swapExchangesTheCameras() {
        val s = LayoutMath.slots(LayoutSpec(swapped = true), W, H)
        assertEquals(listOf(Cam.FRONT, Cam.BACK), s.map { it.cam })
    }

    @Test fun roundedInsetIsThreeByFourInPixels() {
        val r = LayoutMath.slots(LayoutSpec(pipShape = PipShape.ROUNDED), W, H)[1]
        assertEquals(0.75f, (r.rect.w * W) / (r.rect.h * H), 1e-3f)
        assertEquals(SlotShape.ROUNDED, r.shape)
    }

    @Test fun circleInsetIsSquareInPixelsAndFullyRound() {
        val r = LayoutMath.slots(LayoutSpec(pipShape = PipShape.CIRCLE), W, H)[1]
        assertEquals(r.rect.w * W, r.rect.h * H, 1e-2f)
        assertEquals(r.rect.w * W / 2, r.radiusPx, 1e-2f)
    }

    @Test fun insetStaysInsideTheFrameInEveryCorner() {
        for (c in Corner.entries) for (shape in PipShape.entries) for (f in listOf(0.2f, 0.32f, 0.55f)) {
            val r = LayoutMath.slots(LayoutSpec(pipCorner = c, pipShape = shape, pipFraction = f), W, H)[1].rect
            assertTrue("$c $shape $f $r", r.l >= 0f && r.t >= 0f && r.r <= 1f && r.b <= 1f)
        }
    }

    @Test fun cornersAreOnTheirSides() {
        fun rect(c: Corner) = LayoutMath.slots(LayoutSpec(pipCorner = c), W, H)[1].rect
        assertTrue(rect(Corner.TOP_LEFT).l < 0.5f && rect(Corner.TOP_LEFT).t < 0.5f)
        assertTrue(rect(Corner.TOP_RIGHT).l > 0.5f && rect(Corner.TOP_RIGHT).t < 0.5f)
        assertTrue(rect(Corner.BOTTOM_LEFT).l < 0.5f && rect(Corner.BOTTOM_LEFT).t > 0.5f)
        assertTrue(rect(Corner.BOTTOM_RIGHT).l > 0.5f && rect(Corner.BOTTOM_RIGHT).t > 0.5f)
    }

    @Test fun splitVerticalIsTopAndBottomHalves() {
        val s = LayoutMath.slots(LayoutSpec(mode = LayoutMode.SPLIT_VERTICAL), W, H)
        assertEquals(0f, s[0].rect.t, 0f); assertEquals(0.5f, s[0].rect.b, 0f)
        assertEquals(0.5f, s[1].rect.t, 0f); assertEquals(1f, s[1].rect.b, 0f)
        assertEquals(Cam.BACK, s[0].cam)
    }

    @Test fun splitHorizontalIsLeftAndRightHalves() {
        val s = LayoutMath.slots(LayoutSpec(mode = LayoutMode.SPLIT_HORIZONTAL, swapped = true), W, H)
        assertEquals(Cam.FRONT, s[0].cam)
        assertEquals(0.5f, s[0].rect.r, 0f); assertEquals(0.5f, s[1].rect.l, 0f)
    }

    @Test fun dragSnapsToTheNearestCorner() {
        assertEquals(Corner.TOP_LEFT, LayoutMath.snapCorner(0.1f, 0.1f, 0.3f, 0.2f))
        assertEquals(Corner.BOTTOM_RIGHT, LayoutMath.snapCorner(0.6f, 0.7f, 0.3f, 0.2f))
        assertEquals(Corner.TOP_RIGHT, LayoutMath.snapCorner(0.6f, 0.1f, 0.3f, 0.2f))
        assertEquals(Corner.BOTTOM_LEFT, LayoutMath.snapCorner(0.05f, 0.8f, 0.3f, 0.2f))
    }

    @Test fun pipHitOnlyInsideTheInsetAndOnlyInPipMode() {
        val spec = LayoutSpec(pipCorner = Corner.TOP_RIGHT)
        val r = LayoutMath.slots(spec, W, H)[1].rect
        assertTrue(LayoutMath.pipHit(spec, (r.l + r.r) / 2, (r.t + r.b) / 2, W, H))
        assertFalse(LayoutMath.pipHit(spec, 0.1f, 0.9f, W, H))
        assertFalse(LayoutMath.pipHit(spec.copy(mode = LayoutMode.SPLIT_VERTICAL), (r.l + r.r) / 2, (r.t + r.b) / 2, W, H))
    }

    @Test fun pipSizeIsClamped() {
        assertEquals(LayoutMath.PIP_MIN, LayoutMath.clampPipFraction(0.01f), 0f)
        assertEquals(LayoutMath.PIP_MAX, LayoutMath.clampPipFraction(2f), 0f)
    }

    @Test fun dragOverrideWinsOverTheCorner() {
        val r = LayoutMath.slots(LayoutSpec(pipOverride = 0.2f to 0.3f), W, H)[1].rect
        assertEquals(0.2f, r.l, 1e-6f); assertEquals(0.3f, r.t, 1e-6f)
    }

    @Test fun centerCropOfWideSourceCutsTheSides() {
        val c = CropMath.centerCrop(1920, 1080, 1080f, 1920f)
        assertEquals(1080 * 9f / 16f, c[2] - c[0], 0.01f)
        assertEquals(0f, c[1], 0f); assertEquals(1080f, c[3], 0f)
        assertEquals((1920 - (c[2] - c[0])) / 2f, c[0], 0.01f)
    }

    @Test fun centerCropOfTallSourceCutsTopAndBottom() {
        val c = CropMath.centerCrop(1000, 3000, 1000f, 1000f)
        assertEquals(1000f, c[3] - c[1], 0.01f); assertEquals(1000f, c[1], 0.01f)
    }
}
