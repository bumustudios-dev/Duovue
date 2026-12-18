package com.bumustudios.dualcam

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.bumustudios.dualcam.camera.Cam
import com.bumustudios.dualcam.camera.LayoutMode
import com.bumustudios.dualcam.camera.LayoutSpec
import com.bumustudios.dualcam.camera.MediaSaver
import com.bumustudios.dualcam.reaction.ReactionActivity
import com.bumustudios.dualcam.studio.Part
import com.bumustudios.dualcam.studio.ProAccess
import com.bumustudios.dualcam.studio.Recompose
import com.bumustudios.dualcam.studio.StudioActivity
import com.bumustudios.dualcam.studio.StudioEdit
import com.bumustudios.dualcam.studio.StudioFiles
import com.bumustudios.dualcam.studio.TimelineMath
import com.bumustudios.dualcam.studio.Transition
import com.bumustudios.dualcam.studio.Trim
import com.bumustudios.dualcam.studio.media.MediaIndex
import com.bumustudios.dualcam.studio.media.QuickTrim
import com.bumustudios.dualcam.studio.media.StudioExporter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/**
 * Studio and Reaction on the device, with media made on the device (no camera needed for Studio):
 *  - the exporter re-lays out two camera files (red back, blue front) with a trim and a layout change, and the pixels of
 *    the result show the right camera in the right place at the right time;
 *  - Quick trim copies between sync frames without decoding;
 *  - the Studio screen finds the two files of a recording and saves an export end to end;
 *  - Reaction records a picked clip next to the camera into an MP4 with picture and sound.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class StudioReactionSmokeTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val perms: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val made = ArrayList<Uri>()
    private val before = HashSet<Uri>()
    private val key = "VID_Duovue_19990101_0000" + (10 + (System.currentTimeMillis() / 1000 % 80))

    private object AlwaysPro : ProAccess {
        override val isPro: StateFlow<Boolean> = MutableStateFlow(true)
        override fun freeSavesLeft() = 0
        override fun useFreeSave() {}
        override fun openPro(context: Context) {}
    }

    @Before fun setUp() {
        ProAccess.override = AlwaysPro
        before += MediaSaver.list(ctx).map { it.uri }
    }

    @After fun tearDown() {
        ProAccess.override = null
        // everything this test made: inputs and saved results
        (made + MediaSaver.list(ctx).map { it.uri }.filter { it !in before }).distinct().forEach { runCatching { ctx.contentResolver.delete(it, null, null) } }
    }

    private fun makeSet(frames: Int = 90): Pair<Uri, Uri> {
        val back = SyntheticVideo.intoMediaStore(ctx, StudioFiles.nameOf(key, Part.BACK), RED, frames).also { made += it }
        val front = SyntheticVideo.intoMediaStore(ctx, StudioFiles.nameOf(key, Part.FRONT), BLUE, frames).also { made += it }
        return back to front
    }

    @Test fun exporterRelaysOutTwoCameraFilesWithTrimAndALayoutChange() {
        val (back, front) = makeSet()
        val set = StudioFiles.findSet(ctx, back, null)
        assertEquals(back, set.back); assertEquals(front, set.front); assertTrue(set.canRelayout)

        val idx = MediaIndex.scan(ctx, back).frames
        assertEquals(90, idx.size)
        val trim = Trim(idx.pts[15], idx.pts[74])                      // 0.5 s .. 2.47 s: 60 frames
        var segs = Recompose.single(LayoutSpec(mode = LayoutMode.PIP))
        segs = Recompose.setLayout(Recompose.addCut(segs, idx.pts[45], Transition.CUT), 1, LayoutSpec(mode = LayoutMode.SPLIT_VERTICAL))
        val edit = StudioEdit(mapOf(Cam.BACK to back, Cam.FRONT to front), Cam.BACK, back, trim, segs, 720, 1280, false)
        val out = StudioExporter(ctx, edit).run()
        made += out

        val v = trackInfo(out)
        assertEquals(720, v.w); assertEquals(1280, v.h)
        assertTrue("audio track", v.hasAudio)
        assertTrue("frames ${v.frames}", abs(v.frames - 60) <= 1)
        assertTrue("first pts ${v.firstPts}", v.firstPts in 0..1_000)
        assertTrue("audio ${v.audioUs}", abs(v.audioUs - 60 * SyntheticVideo.FRAME_US) < 100_000)

        // 0.3 s in the result = 0.8 s in the source: picture in picture, back (red) full, front (blue) inset top right
        frameAt(out, 300_000).let { f ->
            assertTrue("centre is back", isRed(f.getPixel(f.width / 2, f.height / 2)))
            assertTrue("inset is front", isBlue(f.getPixel((f.width * 0.80).toInt(), (f.height * 0.15).toInt())))
        }
        // 1.3 s in the result = 1.8 s in the source: after the change at 1.5 s, top and bottom
        frameAt(out, 1_300_000).let { f ->
            assertTrue("top is back", isRed(f.getPixel(f.width / 2, f.height / 4)))
            assertTrue("bottom is front", isBlue(f.getPixel(f.width / 2, f.height * 3 / 4)))
        }
    }

    @Test fun quickTrimCopiesBetweenSyncFrames() {
        val (back, _) = makeSet()
        val idx = MediaIndex.scan(ctx, back).frames
        val wanted = Trim(idx.pts[36], idx.pts[65])
        val expected = TimelineMath.quickTrim(idx, wanted)
        val out = QuickTrim.run(ctx, back, TimelineMath.quickRange(idx, wanted))
        made += out
        val v = trackInfo(out)
        assertEquals(TimelineMath.frameCount(idx, expected), v.frames)
        assertTrue("starts on a sync frame", v.firstSync)
        assertTrue(v.hasAudio)
        assertEquals(720, v.w)
    }

    @Test fun studioScreenFindsTheRecordingAndSaves() {
        val (back, _) = makeSet(60)
        ActivityScenario.launch<StudioActivity>(StudioActivity.intent(ctx, back, StudioFiles.nameOf(key, Part.BACK))).use {
            compose.waitUntil(20_000) { compose.onAllNodes(hasText("Change layout here")).fetchSemanticsNodes().isNotEmpty() }
            Thread.sleep(2000)   // the preview decodes and draws the first frame meanwhile
            compose.onNodeWithText("Save video").performClick()
            compose.waitUntil(60_000) { compose.onAllNodes(hasText("Saved as a new video")).fetchSemanticsNodes().isNotEmpty() }
        }
        val saved = MediaSaver.list(ctx).filter { it.isVideo && it.uri !in before && it.uri !in made }
        assertEquals(1, saved.size)
        val v = trackInfo(saved[0].uri)
        assertTrue("frames ${v.frames}", abs(v.frames - 60) <= 1)
        assertTrue(v.hasAudio)
    }

    @Test fun twoSeparateTakesCombineIntoOneVideoWithoutPro() {
        // Not Pro and no free Pro saves left: combining two takes as they are must still save (the free two-take video).
        ProAccess.override = object : ProAccess {
            override val isPro: StateFlow<Boolean> = MutableStateFlow(false)
            override fun freeSavesLeft() = 0
            override fun useFreeSave() { throw AssertionError("a free combine must not use a free Pro save") }
            override fun openPro(context: Context) {}
        }
        val a = SyntheticVideo.intoFile(File(ctx.cacheDir, "take-a.mp4"), RED, 60)
        val b = SyntheticVideo.intoFile(File(ctx.cacheDir, "take-b.mp4"), BLUE, 45, audio = false)   // shorter, no sound
        ActivityScenario.launch<StudioActivity>(StudioActivity.pair(ctx, a, b)).use {
            compose.waitUntil(20_000) { compose.onAllNodes(hasText("Change layout here")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Save video").performClick()
            compose.waitUntil(60_000) { compose.onAllNodes(hasText("Saved as a new video")).fetchSemanticsNodes().isNotEmpty() }
        }
        val saved = MediaSaver.list(ctx).filter { it.isVideo && it.uri !in before }
        assertEquals(1, saved.size)
        val v = trackInfo(saved[0].uri)
        assertTrue("frames ${v.frames}", abs(v.frames - 60) <= 1)   // the first take sets the length
        assertTrue(v.hasAudio)
        frameAt(saved[0].uri, 500_000).let { f ->
            assertTrue("take A big", isRed(f.getPixel(f.width / 2, f.height / 2)))
            assertTrue("take B inset", isBlue(f.getPixel((f.width * 0.80).toInt(), (f.height * 0.15).toInt())))
        }
        File(ctx.cacheDir, "take-a.mp4").delete(); File(ctx.cacheDir, "take-b.mp4").delete()
    }

    @Test fun reactionRecordsTheClipNextToTheCameraWithSound() {
        val clip = SyntheticVideo.intoFile(File(ctx.cacheDir, "reaction-clip.mp4"), BLUE, 240)   // 8 s
        ActivityScenario.launch<ReactionActivity>(ReactionActivity.intent(ctx, clip)).use {
            compose.waitUntil(20_000) { compose.onAllNodes(hasContentDescription("Start recording")).fetchSemanticsNodes().isNotEmpty() }
            Thread.sleep(1500)   // let the camera start
            compose.onNodeWithContentDescription("Start recording").performClick()
            // 3 s countdown, then about 3 s of recording
            compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription("Stop recording")).fetchSemanticsNodes().isNotEmpty() }
            Thread.sleep(3000)
            compose.onNodeWithContentDescription("Stop recording").performClick()
            compose.waitUntil(20_000) { compose.onAllNodes(hasText("Video saved to Gallery")).fetchSemanticsNodes().isNotEmpty() }
        }
        val saved = MediaSaver.list(ctx).filter { it.isVideo && it.uri !in before }
        assertEquals(1, saved.size)
        val v = trackInfo(saved[0].uri)
        assertTrue("video ${v.w}x${v.h}", v.w * 16 == v.h * 9)
        assertTrue("audio track", v.hasAudio)
        assertTrue("duration ${v.videoUs}", v.videoUs in 2_000_000..5_000_000)
        // the clip (blue) fills the frame behind the camera inset
        frameAt(saved[0].uri, 1_000_000).let { f -> assertTrue("clip in the big slot", isBlue(f.getPixel(f.width / 2, f.height * 2 / 3))) }
        File(ctx.cacheDir, "reaction-clip.mp4").delete()
    }

    // ------------------------------------------------------------------------------------------ helpers

    private class Info(val w: Int, val h: Int, val frames: Int, val firstPts: Long, val firstSync: Boolean, val videoUs: Long, val hasAudio: Boolean, val audioUs: Long)

    private fun trackInfo(uri: Uri): Info {
        val ex = MediaExtractor()
        ex.setDataSource(ctx, uri, null)
        var w = 0; var h = 0; var frames = 0; var first = Long.MAX_VALUE; var firstSync = false; var last = 0L
        var audio = false; var aFirst = Long.MAX_VALUE; var aLast = 0L
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME)!!
            ex.selectTrack(i)
            ex.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            if (mime.startsWith("video/")) {
                w = f.getInteger(MediaFormat.KEY_WIDTH); h = f.getInteger(MediaFormat.KEY_HEIGHT)
                while (ex.sampleTime >= 0) {
                    if (frames == 0) firstSync = ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                    first = minOf(first, ex.sampleTime); last = maxOf(last, ex.sampleTime); frames++
                    if (!ex.advance()) break
                }
            } else if (mime.startsWith("audio/")) {
                audio = true
                while (ex.sampleTime >= 0) { aFirst = minOf(aFirst, ex.sampleTime); aLast = maxOf(aLast, ex.sampleTime); if (!ex.advance()) break }
            }
            ex.unselectTrack(i)
        }
        ex.release()
        return Info(w, h, frames, first, firstSync, last - first + SyntheticVideo.FRAME_US, audio, if (audio) aLast - aFirst + 23_220 else 0)
    }

    private fun frameAt(uri: Uri, us: Long): Bitmap {
        val m = MediaMetadataRetriever()
        try {
            m.setDataSource(ctx, uri)
            val f = m.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)
            assertNotNull("frame at $us", f)
            return f!!
        } finally { m.release() }
    }

    private fun isRed(c: Int) = Color.red(c) > 150 && Color.blue(c) < 100 && Color.green(c) < 100
    private fun isBlue(c: Int) = Color.blue(c) > 150 && Color.red(c) < 100 && Color.green(c) < 100

    companion object {
        private const val RED = 0xFFE01010.toInt()
        private const val BLUE = 0xFF1010E0.toInt()
    }
}
