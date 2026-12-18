package com.bumustudios.dualcam.studio

import com.bumustudios.dualcam.camera.LayoutMode
import com.bumustudios.dualcam.camera.LayoutSpec
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Two-take video (two separate clips combined as they are) is free; any Studio edit of it is Pro. */
class StudioUiTest {
    private val frames = FrameIndex(LongArray(90) { it * 33_333L }, BooleanArray(90) { it % 30 == 0 })
    private val paired = StudioUi(relayout = true, paired = true, frames = frames, trim = TimelineMath.full(frames))

    @Test fun combiningTwoTakesAsTheyAreIsFree() = assertTrue(paired.freeCompose)

    @Test fun aDifferentSingleLayoutIsStillFree() =
        assertTrue(paired.copy(segments = Recompose.single(LayoutSpec(mode = LayoutMode.SPLIT_VERTICAL))).freeCompose)

    @Test fun trimmingIsPro() = assertFalse(paired.copy(trim = TimelineMath.setIn(frames, paired.trim, frames.pts[10])).freeCompose)

    @Test fun layoutChangesOverTimeArePro() = assertFalse(paired.copy(segments = Recompose.addCut(paired.segments, 1_000_000)).freeCompose)

    @Test fun aRecordingsOwnCameraFilesAreNotATwoTake() = assertFalse(paired.copy(paired = false).freeCompose)
}
