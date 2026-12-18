package com.bumustudios.dualcam

import com.bumustudios.dualcam.camera.Affine
import com.bumustudios.dualcam.camera.TexMath
import org.junit.Assert.assertEquals
import org.junit.Test

class TexMathTest {
    private val id = Affine.identity()

    private fun map(m: FloatArray, u: Float, v: Float) = Affine(m).apply(u, v)

    @Test fun fullAspectIsIdentity() {
        val m = TexMath.slotMatrix(id, false, 1280, 720, 1280f / 720)
        val (u, v) = map(m, 0.25f, 0.75f)
        assertEquals(0.25f, u, 1e-5f); assertEquals(0.75f, v, 1e-5f)
    }

    @Test fun mirrorFlipsHorizontally() {
        val (u, v) = map(TexMath.slotMatrix(id, true, 1000, 1000, 1f), 0.1f, 0.4f)
        assertEquals(0.9f, u, 1e-5f); assertEquals(0.4f, v, 1e-5f)
    }

    @Test fun cropToWideSlotShrinksTheSampledHeight() {
        // an upright square source shown in a slot twice as wide as tall samples the middle half of the height
        val m = TexMath.slotMatrix(id, false, 1000, 1000, 2f)
        assertEquals(0.25f, map(m, 0f, 0f).second, 1e-5f)
        assertEquals(0.75f, map(m, 0f, 1f).second, 1e-5f)
    }

    @Test fun cropToTallSlotShrinksTheSampledWidth() {
        // a 16:9 upright source shown in a 9:16 slot samples the middle of the width
        val m = TexMath.slotMatrix(id, false, 1600, 900, 9f / 16)
        val w = (9f / 16) / (16f / 9)
        assertEquals((1 - w) / 2, map(m, 0f, 0.5f).first, 1e-5f)
        assertEquals((1 + w) / 2, map(m, 1f, 0.5f).first, 1e-5f)
    }

    @Test fun surfaceTextureMatrixIsAppliedLast() {
        val flipV = Affine.scaleTranslate(1f, 0f, -1f, 1f).m
        val m = TexMath.slotMatrix(flipV, false, 1000, 1000, 1f)
        assertEquals(0.8f, map(m, 0.5f, 0.2f).second, 1e-5f)
    }

    @Test fun theEmulatorsQuarterTurnTransformIsKept() {
        // the transform seen from the emulator's back camera: u' = 1 - v, v' = 1 - u
        val st = floatArrayOf(0f, -1f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
        val (u, v) = map(TexMath.slotMatrix(st, false, 720, 1280, 720f / 1280), 0.2f, 0.9f)
        assertEquals(0.1f, u, 1e-5f); assertEquals(0.8f, v, 1e-5f)
    }
}
