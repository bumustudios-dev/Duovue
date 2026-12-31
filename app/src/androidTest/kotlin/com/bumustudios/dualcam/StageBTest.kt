package com.bumustudios.dualcam

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import com.bumustudios.dualcam.camera.GalleryItem
import com.bumustudios.dualcam.camera.JoinRequest
import com.bumustudios.dualcam.camera.MediaSaver
import com.bumustudios.dualcam.camera.Storage
import com.bumustudios.dualcam.camera.TwoTake
import com.bumustudios.dualcam.data.CaptureSettings
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.days.BootReceiver
import com.bumustudios.dualcam.days.Reminder
import com.bumustudios.dualcam.ui.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/**
 * What 3.0 adds on top of the camera: room on the phone, a two-take video on phones without live dual, Join 2 photos, the
 * gallery with Days and the film of the month, the reminder that does nothing until it is turned on, and the ways back to
 * a working camera from the gallery, the system's photo picker and Studio.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class StageBTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val perms: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val prefs get() = Prefs.get(ctx)
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private var scenario: ActivityScenario<MainActivity>? = null
    private val made = ArrayList<Uri>()

    @Before fun setUp() {
        prefs.updateCapture { CaptureSettings() }
        prefs.setSimulateDual(false); prefs.setMirrorSaved(false)
        prefs.layoutMode = "PIP"
        TestHooks.prepare(ctx)
        prefs.setReminderOn(false); Reminder.apply(ctx)
        Storage.debugFreeBytes = null; JoinRequest.pending = null; TwoTake.result = null; TwoTake.firstTake = null
    }

    @After fun tearDown() {
        Storage.debugFreeBytes = null; com.bumustudios.dualcam.camera.ConcurrentSupport.debugNoFront = false
        scenario?.close()
        prefs.setReminderOn(false); Reminder.apply(ctx)
        val all = MediaSaver.list(ctx)
        for (u in made) all.firstOrNull { it.uri == u }?.let { MediaSaver.delete(ctx, it) }
    }

    private fun launch() { scenario = ActivityScenario.launch(MainActivity::class.java) }
    private fun shown(text: String, substring: Boolean = false) = compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()
    private fun said(text: String) = compose.onAllNodes(hasContentDescription(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitText(text: String, ms: Long = 20_000, substring: Boolean = false) = compose.waitUntil(ms) { shown(text, substring) }
    private fun waitSaid(text: String, ms: Long = 25_000) = compose.waitUntil(ms) { said(text) }
    private fun cameraReady() { waitText("Two shots"); waitSaid("Take photo"); Thread.sleep(2000) }
    /** The square next to the shutter: the last result of this visit (and from there the gallery), or the gallery itself. */
    private fun openGallery() {
        if (said("Last picture")) { compose.onNodeWithContentDescription("Last picture").performClick(); waitText("Open the gallery"); compose.onNodeWithText("Open the gallery").performClick() }
        else compose.onNodeWithContentDescription("Gallery").performClick()
    }
    private fun count() = MediaSaver.list(ctx).size
    private fun waitCount(n: Int, ms: Long = 40_000): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (count() == n) return true; Thread.sleep(300) }
        return count() == n
    }

    private fun picture(color: Int, label: String, now: Long = System.currentTimeMillis()): Uri {
        val b = Bitmap.createBitmap(720, 960, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(color); drawText(label, 60f, 500f, Paint().apply { this.color = Color.WHITE; textSize = 160f }) }
        return MediaSaver.savePhoto(ctx, b, now = now)!!.also { made += it }
    }

    private fun tracks(item: GalleryItem): Pair<MediaFormat?, MediaFormat?> {
        val ex = MediaExtractor(); ex.setDataSource(ctx, item.uri, null)
        var v: MediaFormat? = null; var a: MediaFormat? = null
        for (i in 0 until ex.trackCount) { val f = ex.getTrackFormat(i); val m = f.getString(MediaFormat.KEY_MIME) ?: ""; if (m.startsWith("video/")) v = f; if (m.startsWith("audio/")) a = f }
        ex.release(); return v to a
    }

    // ---- the reminder -------------------------------------------------------------------------------------------------

    @Test fun nothingRemindsUntilThePersonTurnsItOn() {
        val boot = ComponentName(ctx, BootReceiver::class.java)
        fun bootOn() = ctx.packageManager.getComponentEnabledSetting(boot) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancelAll()
        // as installed, and after the camera screen was open: no alarm, no start-up receiver, no notice
        launch(); cameraReady(); scenario!!.close(); scenario = null
        assertFalse(prefs.reminderOn.value); assertFalse(Reminder.isScheduled(ctx)); assertFalse(bootOn())
        Reminder.ring(ctx)
        assertEquals(0, nm.activeNotifications.size); assertFalse(Reminder.isScheduled(ctx))

        // turned on: one alarm, the start-up receiver, and one notice on a day without a picture
        if (android.os.Build.VERSION.SDK_INT >= 33) device.executeShellCommand("pm grant ${ctx.packageName} android.permission.POST_NOTIFICATIONS")
        val today = MediaSaver.list(ctx).filter { com.bumustudios.dualcam.data.Days.dayKey(it.dateMillis) == com.bumustudios.dualcam.data.Days.dayKey(System.currentTimeMillis()) }
        for (i in today) MediaSaver.delete(ctx, i)
        prefs.lastNoticeDay = 0
        prefs.setReminderOn(true); Reminder.apply(ctx)
        assertTrue(Reminder.isScheduled(ctx)); assertTrue(bootOn())
        Reminder.ring(ctx); Thread.sleep(500)
        assertEquals(1, nm.activeNotifications.size)
        nm.cancelAll()
        Reminder.ring(ctx); Thread.sleep(500)
        assertEquals("one notice a day", 0, nm.activeNotifications.size)
        // a day that has a picture gets none
        prefs.lastNoticeDay = 0
        picture(Color.DKGRAY, "T")
        Reminder.ring(ctx); Thread.sleep(500)
        assertEquals(0, nm.activeNotifications.size)

        // turned off again: nothing is left
        prefs.setReminderOn(false); Reminder.apply(ctx)
        assertFalse(Reminder.isScheduled(ctx)); assertFalse(bootOn())
    }

    // ---- room on the phone ----------------------------------------------------------------------------------------------

    @Test fun aFullPhoneSaysSoBeforeThePictureIsTaken() {
        launch(); cameraReady()
        val before = count()
        Storage.debugFreeBytes = 1L shl 20
        compose.onNodeWithContentDescription("Take photo").performClick()
        waitText("There is no room left on this phone. Free some space first.")
        Thread.sleep(1500)
        assertEquals(before, count())
        assertTrue("the first shot is still there to take", shown("Two shots"))
        Storage.debugFreeBytes = null
        compose.onNodeWithContentDescription("Take photo").performClick()
        assertTrue(waitCount(before + 1))
    }

    @Test fun aVideoStopsAndIsSavedBeforeThePhoneIsFull() {
        prefs.updateCapture { it.copy() }
        prefs.layoutMode = "SINGLE"
        launch(); waitSaid("Take photo"); Thread.sleep(1500)
        compose.onNodeWithContentDescription(TestHooks.VIDEO_MODE).performClick()
        waitSaid("Start recording"); Thread.sleep(2000)
        val before = count()
        Storage.debugFreeBytes = 120L shl 20   // little room: it says so and shows the minutes
        compose.onNodeWithContentDescription("Start recording").performClick()
        waitText("Room for", substring = true)
        Thread.sleep(2500)
        Storage.debugFreeBytes = 20L shl 20    // nearly full while recording
        waitText("The phone is almost full. The video was stopped and saved.", 20_000)
        assertTrue(waitCount(before + 1))
        val v = MediaSaver.list(ctx).first(); made += v.uri
        assertTrue(v.isVideo); assertNotNull(tracks(v).first)
        // and with no room at all a recording does not start
        Storage.debugFreeBytes = 20L shl 20
        waitSaid("Start recording"); Thread.sleep(1500)
        compose.onNodeWithContentDescription("Start recording").performClick()
        waitText("There is no room left on this phone. Free some space first.")
        assertEquals(before + 1, count())
    }

    // ---- two takes --------------------------------------------------------------------------------------------------------

    @Test fun aTwoTakeVideoHasBothWindowsAndSoundAndIsFree() {
        prefs.twoTakeDone = false
        val freeBefore = prefs.freeProSavesUsed.value
        launch(); cameraReady()
        compose.onNodeWithContentDescription(TestHooks.VIDEO_MODE).performClick()
        waitText("Two takes"); waitSaid("Start recording"); Thread.sleep(2000)
        assertTrue(shown("First film the scene. Then it plays while the front camera films you."))
        val before = count()
        compose.onNodeWithContentDescription("Start recording").performClick()
        waitText("Take 1 of 2: the scene")
        Thread.sleep(4000)
        compose.onNodeWithContentDescription("Stop recording").performClick()
        // the second take starts by itself, plays the first one and records the front camera; it ends with the first take
        waitText("Take 2 of 2", 30_000)
        val end = System.currentTimeMillis() + 60_000
        while (System.currentTimeMillis() < end && !(count() == before + 1 && TwoTake.firstTake == null && prefs.twoTakeDone)) Thread.sleep(400)
        assertEquals("one video: the joined one, the first take is gone", before + 1, count())
        val v = MediaSaver.list(ctx).first(); made += v.uri
        val (video, audio) = tracks(v)
        assertNotNull(video); assertNotNull("sound is in the file", audio)
        assertTrue("about as long as the first take", v.durationMs in 2500..8000)
        assertEquals("a two-take video costs no Pro save", freeBefore, prefs.freeProSavesUsed.value)
        assertTrue(prefs.twoTakeDone)
        // back on the camera screen, which still works
        waitSaid("Start recording")
    }

    /** The first take is deleted only when the joined video opens and holds all of it. */
    @Test fun theFirstTakeStaysWhenTheJoinedVideoIsNotWhole() {
        fun there(u: android.net.Uri) = MediaSaver.list(ctx).any { it.uri == u }
        fun clip(name: String, frames: Int) = SyntheticVideo.intoMediaStore(ctx, name, 0xFF3060C0.toInt(), frames).also { made += it }
        val first = clip("VID_Duovue_test_first.mp4", 90)
        // a file that says it is a video and is not
        val broken = ctx.contentResolver.insert(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "VID_Duovue_test_broken.mp4"); put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Movies/Duovue")
        })!!.also { made += it }
        ctx.contentResolver.openOutputStream(broken)!!.use { it.write(ByteArray(2048)) }
        TwoTake.firstTake = first; TwoTake.finish(ctx, broken)
        assertTrue("broken joined video", there(first)); assertEquals(null, TwoTake.result)
        // stopped early
        val short = clip("VID_Duovue_test_short.mp4", 20)
        TwoTake.finish(ctx, short)
        assertTrue("short joined video", there(first)); assertEquals(short, TwoTake.result)
        // whole
        val whole = clip("VID_Duovue_test_whole.mp4", 90)
        TwoTake.finish(ctx, whole)
        assertTrue("whole joined video", !there(first)); assertEquals(whole, TwoTake.result)
    }

    @Test fun leavingTheSecondTakeKeepsTheFirstOne() {
        launch(); cameraReady()
        compose.onNodeWithContentDescription(TestHooks.VIDEO_MODE).performClick()
        waitText("Two takes"); waitSaid("Start recording"); Thread.sleep(2000)
        val before = count()
        compose.onNodeWithContentDescription("Start recording").performClick()
        Thread.sleep(3500)
        compose.onNodeWithContentDescription("Stop recording").performClick()
        waitText("Take 2 of 2", 30_000)
        Thread.sleep(800)
        device.pressBack()
        waitText("Your first take is kept as a video.", 20_000)
        assertTrue(waitCount(before + 1))
        made += MediaSaver.list(ctx).first().uri
        // and the camera works
        waitSaid("Start recording")
    }

    // ---- join 2 photos, the picker, the gallery ---------------------------------------------------------------------------

    @Test fun twoChosenPhotosBecomeOnePicture() {
        val a = picture(Color.rgb(20, 90, 160), "A"); val b = picture(Color.rgb(170, 60, 40), "B")
        val before = count()
        JoinRequest.pending = a to b
        launch()
        assertTrue(waitCount(before + 1))
        val joined = MediaSaver.list(ctx).first { it.uri != a && it.uri != b }; made += joined.uri
        val bmp = ctx.contentResolver.openInputStream(joined.uri)!!.use { BitmapFactory.decodeStream(it) }
        // the first picture fills the frame, the second sits in the window at the top right
        val big = bmp.getPixel(bmp.width / 4, bmp.height * 3 / 4); val small = bmp.getPixel((bmp.width * 0.82f).toInt(), (bmp.height * 0.16f).toInt())
        assertTrue("blue scene", Color.blue(big) > Color.red(big) + 40)
        assertTrue("red window ${bmp.width}x${bmp.height} big=${Integer.toHexString(big)} small=${Integer.toHexString(small)} " + (1..9).joinToString { Integer.toHexString(bmp.getPixel(bmp.width * it / 10, bmp.height * 15 / 100)) }, Color.red(small) > Color.blue(small) + 40)
        waitText("Saved")
    }

    @Test fun theGalleryThePickerAndBackToAWorkingCamera() {
        picture(Color.rgb(30, 120, 90), "G")
        launch(); cameraReady()
        prefs.firstResultShown = true
        // the thumbnail opens the last result, from there the gallery
        openGallery()
        waitText("All"); waitText("Days")
        waitText("Today")
        // the system's photo picker opens without any permission and coming back leaves a working gallery
        compose.onNodeWithText("Join 2 photos").performClick()
        Thread.sleep(2500)
        assertFalse("the picker is the system's, not ours", device.currentPackageName == ctx.packageName)
        device.pressBack()
        waitText("Join 2 photos", 15_000)
        assertEquals(PackageManager.PERMISSION_DENIED, ctx.checkSelfPermission(if (android.os.Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE))
        // back to the camera, which takes a picture
        compose.onNodeWithText("Camera").performClick()
        cameraReady()
        val before = count()
        compose.onNodeWithContentDescription("Take photo").performClick()
        assertTrue(waitCount(before + 1, 45_000))
        made += MediaSaver.list(ctx).first().uri
    }

    @Test fun daysShowsTheMonthAndMakesTheFilmFromThreePictures() {
        val cal = Calendar.getInstance()
        val early = cal.get(Calendar.DAY_OF_MONTH) < 4
        if (early) { cal.set(Calendar.DAY_OF_MONTH, 1); cal.add(Calendar.DAY_OF_MONTH, -1) }
        val base = cal.timeInMillis; val day = 86_400_000L
        // start from a month without pictures of ours
        val key = com.bumustudios.dualcam.data.Days.dayKey(base) / 100
        for (i in MediaSaver.list(ctx).filter { !it.isVideo && com.bumustudios.dualcam.data.Days.dayKey(it.dateMillis) / 100 == key }) MediaSaver.delete(ctx, i)
        picture(Color.rgb(200, 120, 30), "1", base - 3 * day); picture(Color.rgb(40, 140, 90), "2", base - 2 * day)
        launch(); cameraReady()
        openGallery()
        waitText("Days"); compose.onNodeWithText("Days").performClick()
        if (early) { waitSaid("Previous month"); compose.onNodeWithContentDescription("Previous month").performClick() }
        // two pictures: it says how many are needed, in plain words, and the reminder is off
        waitText("A film needs 3 pictures on 3 days. This month has 2.")
        waitText("Remind me once a day"); assertTrue(shown("Off"))
        picture(Color.rgb(60, 80, 190), "3", base - 1 * day)
        // the gallery reads the folder again when it comes back to the front
        scenario!!.moveToState(androidx.lifecycle.Lifecycle.State.STARTED); scenario!!.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        waitText("3 pictures, 5 seconds. Made on your phone.")
        val before = count()
        compose.onNodeWithText("Make the film of", substring = true).performScrollTo().performClick()
        assertTrue(waitCount(before + 1, 60_000))
        val film = MediaSaver.list(ctx).first { it.isVideo && it.name.contains("_film") }; made += film.uri
        val (video, audio) = tracks(film)
        assertEquals(720, video!!.getInteger(MediaFormat.KEY_WIDTH)); assertEquals(1280, video.getInteger(MediaFormat.KEY_HEIGHT))
        assertTrue("three pictures of 1.5 s", film.durationMs in 4000..5200)
        assertEquals(null, audio)
    }

    @Test fun afterStudioTheCameraWorks() {
        prefs.layoutMode = "SINGLE"
        launch(); waitSaid("Take photo"); Thread.sleep(1500)
        compose.onNodeWithContentDescription(TestHooks.VIDEO_MODE).performClick()
        waitSaid("Start recording"); Thread.sleep(2000)
        var before = count()
        compose.onNodeWithContentDescription("Start recording").performClick()
        Thread.sleep(3000)
        compose.onNodeWithContentDescription("Stop recording").performClick()
        assertTrue(waitCount(before + 1)); made += MediaSaver.list(ctx).first().uri
        Thread.sleep(1500)
        // Studio in front of the camera screen (as from the gallery's viewer), then back
        val video = MediaSaver.list(ctx).first { it.isVideo }
        scenario!!.onActivity { it.startActivity(com.bumustudios.dualcam.studio.StudioActivity.intent(it, video.uri, video.name)) }
        waitText("Studio", 20_000)
        Thread.sleep(4000)
        device.pressBack()
        waitSaid("Start recording", 20_000); Thread.sleep(2000)
        before = count()
        compose.onNodeWithContentDescription("Start recording").performClick()
        Thread.sleep(2500)
        compose.onNodeWithContentDescription("Stop recording").performClick()
        assertTrue(waitCount(before + 1)); made += MediaSaver.list(ctx).first().uri
    }

    // ---- a phone with one camera ------------------------------------------------------------------------------------------

    @Test fun aPhoneWithOneCameraTakesPicturesAndVideosAndSaysWhy() {
        com.bumustudios.dualcam.camera.ConcurrentSupport.debugNoFront = true
        launch()
        waitText("One camera"); waitSaid("Take photo"); Thread.sleep(2000)
        assertFalse("no second shot is promised", shown("Two shots") || shown("You, next"))
        assertFalse("nothing to swap", said("Swap cameras"))
        var before = count()
        compose.onNodeWithContentDescription("Take photo").performClick()
        assertTrue(waitCount(before + 1)); made += MediaSaver.list(ctx).first().uri
        // video is one plain video: no second take
        compose.onNodeWithContentDescription(TestHooks.VIDEO_MODE).performClick()
        waitSaid("Start recording"); Thread.sleep(2000)
        assertFalse(shown("Two takes"))
        before = count()
        compose.onNodeWithContentDescription("Start recording").performClick()
        Thread.sleep(3000)
        compose.onNodeWithContentDescription("Stop recording").performClick()
        assertTrue(waitCount(before + 1)); made += MediaSaver.list(ctx).first().uri
        Thread.sleep(1500)
        assertTrue("still on the camera screen", said("Start recording"))
        // the page about this phone says it in one sentence and offers no trial
        compose.onNodeWithContentDescription("One camera", substring = true).performClick()
        waitText("This phone reports one camera only, so a picture has one side.")
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasTestTag("try_both")).fetchSemanticsNodes().isEmpty())
    }
}
