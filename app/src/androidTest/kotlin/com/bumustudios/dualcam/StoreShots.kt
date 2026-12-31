package com.bumustudios.dualcam

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bumustudios.dualcam.camera.Cam
import com.bumustudios.dualcam.camera.GlCompositor
import com.bumustudios.dualcam.camera.JoinRequest
import com.bumustudios.dualcam.camera.MediaSaver
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.ui.MainActivity
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Calendar

/**
 * Not a test: the pictures for the store. The screens are the app's own; only the photographs in them are sample ones
 * (files/store/<name>-s.jpg the scene, <name>-b.jpg the selfie), joined and saved by the app itself.
 * `-e store seed` fills the gallery, `-e store shots -e lang tr` writes files/shots/<lang>-<n>.png.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class StoreShots {
    @get:Rule val compose = createEmptyComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val arg = InstrumentationRegistry.getArguments()
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val prefs get() = Prefs.get(ctx)
    private val store = File(ctx.filesDir, "store")
    private val names = listOf("gol", "pazar", "kopek", "konser", "pasta", "balon", "mutfak", "yagmur")
    private fun s(id: Int, vararg a: Any): String {
        val c = android.content.res.Configuration(ctx.resources.configuration); c.setLocale(java.util.Locale.forLanguageTag(arg.getString("lang") ?: "en"))
        return ctx.createConfigurationContext(c).getString(id, *a)
    }
    private fun said(t: String) = compose.onAllNodes(hasContentDescription(t))
    private fun text(t: String) = compose.onAllNodes(hasText(t))
    private fun waitSaid(t: String) = compose.waitUntil(25_000) { said(t).fetchSemanticsNodes().isNotEmpty() }
    private fun waitText(t: String) = compose.waitUntil(25_000) { text(t).fetchSemanticsNodes().isNotEmpty() }
    private fun source(name: String): Uri = Uri.fromFile(File(store, "$name.jpg"))
    private fun shot(n: String) {
        compose.waitForIdle()
        val b = inst.uiAutomation.takeScreenshot(); val d = File(ctx.filesDir, "shots").apply { mkdirs() }
        File(d, "${arg.getString("lang") ?: "en"}-$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun join(name: String, mode: String, shape: String): ActivityScenario<MainActivity> {
        prefs.layoutMode = mode; prefs.pipShape = shape
        JoinRequest.pending = source("$name-s") to source("$name-b")
        return ActivityScenario.launch(MainActivity::class.java)
    }

    @Test fun seed() {
        assumeTrue(arg.getString("store") == "seed")
        TestHooks.prepare(ctx); prefs.setLanguage(null)
        for (i in MediaSaver.list(ctx)) MediaSaver.delete(ctx, i)
        val looks = listOf("PIP" to "ROUNDED", "PIP" to "CIRCLE", "SPLIT_VERTICAL" to "ROUNDED", "PIP" to "ROUNDED")
        val made = ArrayList<Bitmap>()
        for (round in 0..1) for ((k, n) in names.withIndex()) {
            val (mode, shape) = looks[(k + round * 2 + round) % looks.size]
            val before = MediaSaver.list(ctx).size
            join(n, mode, shape).use {
                val end = System.currentTimeMillis() + 25_000
                while (System.currentTimeMillis() < end && MediaSaver.list(ctx).size == before) Thread.sleep(200)
                Thread.sleep(600)
            }
            val item = MediaSaver.list(ctx).first()
            made += ctx.contentResolver.openInputStream(item.uri)!!.use { BitmapFactory.decodeStream(it) }
            MediaSaver.delete(ctx, item)
        }
        // one picture on most days of the month before today
        val today = Calendar.getInstance().get(Calendar.DAY_OF_MONTH)
        val back = (0 until today).filter { it % 5 != 3 }
        // a few more on the last days, so the gallery looks used
        for ((k, d) in listOf(1, 1, 1, 0, 0, 0, 0, 0).withIndex()) MediaSaver.savePhoto(ctx, made[(k * 3 + 2) % made.size], now = System.currentTimeMillis() - d * 86_400_000L - (9 - k) * 600_000L)
        for ((k, d) in back.withIndex()) MediaSaver.savePhoto(ctx, made[(k * 5) % made.size], now = System.currentTimeMillis() - d * 86_400_000L - (k % 7) * 1_800_000L)
    }

    @Test fun shots() {
        assumeTrue(arg.getString("store") == "shots")
        val lang = arg.getString("lang") ?: "en"
        TestHooks.prepare(ctx); prefs.setLanguage(if (lang == "id") "id" else lang)
        val only = arg.getString("only")
        // 1: the second shot, the scene already in its place, the person in the small window
        if (only == null || "1" in only) {
            prefs.layoutMode = "PIP"; prefs.pipShape = "ROUNDED"
            ActivityScenario.launch(MainActivity::class.java).use {
                waitSaid(s(R.string.cd_shutter)); Thread.sleep(2000)
                val scene = BitmapFactory.decodeFile(File(store, "gol-s.jpg").path); val me = BitmapFactory.decodeFile(File(store, "gol-b.jpg").path)
                GlCompositor.debugLast!!.setStill(Cam.BACK, scene); Thread.sleep(500); shot("0")
                said(s(R.string.cd_shutter))[0].performClick()
                waitText(s(R.string.seq_now_you))
                GlCompositor.debugLast!!.let { c -> c.setStill(Cam.BACK, scene); c.setStill(Cam.FRONT, me) }
                Thread.sleep(400); shot("1"); Thread.sleep(6000)
            }
            MediaSaver.delete(ctx, MediaSaver.list(ctx).first())
        }
        // 2 and 3: the result, and the same pair in another layout
        for ((n, look) in listOf("2" to Triple("pazar", "PIP", "CIRCLE"), "3" to Triple("konser", "SPLIT_VERTICAL", "ROUNDED"), "4" to Triple("kopek", "PIP", "ROUNDED"))) {
            if (only != null && n !in only) continue
            val before = MediaSaver.list(ctx).size
            join(look.first, look.second, look.third).use { waitText(s(R.string.res_look)); Thread.sleep(1500); shot(n) }
            if (MediaSaver.list(ctx).size > before) MediaSaver.delete(ctx, MediaSaver.list(ctx).first())
        }
        // 5 and 6: the gallery and the month
        if (only == null || "5" in only) ActivityScenario.launch(MainActivity::class.java).use {
            waitSaid(s(R.string.nav_gallery)); Thread.sleep(1000); said(s(R.string.nav_gallery))[0].performClick()
            waitText(s(R.string.gallery_days)); Thread.sleep(6000); shot("5")
            text(s(R.string.gallery_days))[0].performClick(); Thread.sleep(8000); shot("6")
        }
        // the process ends with the test: give the setting time to reach the disk, or the next tests open in this language
        prefs.setLanguage(null); Thread.sleep(1000)
    }
}
