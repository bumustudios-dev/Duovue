package com.bumustudios.dualcam.camera

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the first take of a two-take video may be deleted. In doubt it stays. */
class TwoTakeTest {
    @Test fun aWholeJoinedVideoMakesTheFirstTakeSpare() {
        assertTrue(TwoTake.firstIsSpare(4957, 5000))
        assertTrue(TwoTake.firstIsSpare(5100, 5000))
        assertTrue("a very short take may miss half a second", TwoTake.firstIsSpare(700, 1100))
        assertTrue(TwoTake.firstIsSpare(54_000, 60_000))
    }

    @Test fun aSecondTakeStoppedEarlyKeepsTheFirst() {
        assertFalse(TwoTake.firstIsSpare(2_000, 60_000))
        assertFalse(TwoTake.firstIsSpare(53_000, 60_000))
    }

    @Test fun anUnreadableJoinedVideoKeepsTheFirst() {
        assertFalse(TwoTake.firstIsSpare(null, 5000))
        assertFalse(TwoTake.firstIsSpare(0, 5000))
        assertFalse("the first one cannot be read: do not touch it", TwoTake.firstIsSpare(5000, null))
    }
}
