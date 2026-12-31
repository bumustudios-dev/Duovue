package com.bumustudios.dualcam.data

import android.content.SharedPreferences
import com.bumustudios.dualcam.camera.FileMode
import com.bumustudios.dualcam.camera.OutputAspect
import com.bumustudios.dualcam.camera.Timelapse
import com.bumustudios.dualcam.camera.TrialState
import com.bumustudios.dualcam.camera.VideoCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An update over 2.0.2: the settings file of that version, with every key it wrote and the type it wrote it in, must be
 * read by 3.0 without a crash and with the same values; what 3.0 adds starts in its off state; and 3.0 writes the old keys
 * back in their old types (so a later version, or a downgrade for a test, still reads them).
 */
class PrefsUpgradeTest {
    /** The file as 2.0.2 leaves it after a person used the settings, the camera, Pro tools and a language. */
    private fun v202(): MutableMap<String, Any> = mutableMapOf(
        "language" to "tr", "hd" to false, "mirror_saved" to true, "simulate_dual" to false,
        "layout_mode" to "SPLIT_VERTICAL", "pip_corner" to "BOTTOM_LEFT", "pip_shape" to "CIRCLE", "pip_fraction" to 0.41f,
        "aspect" to "SQUARE", "file_mode" to "COMPOSITE_AND_CAMERAS", "timelapse" to "X5",
        "stereo" to true, "sample_rate" to 48_000, "gain_db" to 6, "noise_suppression" to true, "audio_device" to -1,
        "prompter_on" to true, "prompter_text" to "Merhaba", "prompter_speed" to 5, "prompter_size" to 32, "prompter_mirror" to false, "prompter_autostart" to false,
        "timer_s" to 3, "grid" to true, "volume_shutter" to false,
        "codec" to "HEVC", "bitrate_level" to "HIGH", "fps" to 25,
        "style" to 2, "animate_layout" to true, "auto_faces" to false,
        "free_pro_saves_used" to 2, "fps60_failed" to true,
        "presets" to """[{"name":"Benim","mode":"PIP","swapped":true,"corner":"TOP_LEFT","fraction":0.3,"shape":"ROUNDED","aspect":"PORTRAIT","style":1,"files":"COMPOSITE"}]""",
        "success_count" to 7, "review_at" to 1_766_000_000_000L,
    )

    @Test fun everyValueOf202IsReadAsItWas() {
        val p = Prefs(FakePrefs(v202()))
        assertEquals("tr", p.language.value)
        assertFalse(p.hd.value); assertTrue(p.mirrorSaved.value)
        assertEquals("SPLIT_VERTICAL", p.layoutMode); assertEquals("BOTTOM_LEFT", p.pipCorner); assertEquals("CIRCLE", p.pipShape); assertEquals(0.41f, p.pipFraction, 0.0001f)
        val c = p.capture.value
        assertEquals(OutputAspect.SQUARE, c.aspect); assertEquals(FileMode.COMPOSITE_AND_CAMERAS, c.fileMode); assertEquals(Timelapse.X5, c.timelapse)
        assertTrue(c.audio.stereo); assertEquals(48_000, c.audio.sampleRate); assertEquals(6, c.audio.gainDb); assertTrue(c.audio.noiseSuppression); assertEquals(null, c.audio.deviceId)
        assertTrue(c.prompter.enabled); assertEquals("Merhaba", c.prompter.text); assertEquals(5, c.prompter.speed); assertEquals(32, c.prompter.textSizeSp); assertFalse(c.prompter.startWithRecording)
        assertEquals(3, c.timerSeconds); assertTrue(c.grid); assertFalse(c.volumeKeyShutter)
        assertEquals(VideoCodec.HEVC, c.quality.codec); assertEquals(25, c.quality.fps)
        assertEquals(2, c.styleIndex); assertTrue(c.animateLayout)
        assertEquals(2, p.freeProSavesUsed.value)
        assertTrue(p.fps60Failed)
        // the presets are JSON text; org.json is not on the unit-test classpath, so only the key and its type are checked (below)
        assertEquals(7, p.successCount); assertEquals(1_766_000_000_000L, p.lastReviewAt)
    }

    @Test fun whatIsNewIn30StartsOff() {
        val p = Prefs(FakePrefs(v202()))
        assertFalse(p.firstResultShown)
        assertFalse(p.micAsked)
        assertFalse(p.trialRequested)
        assertEquals(TrialState.NONE, p.trial.state)
    }

    @Test fun writingKeepsEveryOldKeyAndItsType() {
        val before = v202()
        val store = FakePrefs(v202())
        val p = Prefs(store)
        // touch everything 3.0 writes
        p.updateCapture { it.copy(grid = !it.grid) }; p.updateCapture { it.copy(grid = !it.grid) }
        p.setHd(p.hd.value); p.setMirrorSaved(p.mirrorSaved.value); p.setLanguage(p.language.value)
        p.layoutMode = p.layoutMode; p.pipCorner = p.pipCorner; p.pipShape = p.pipShape; p.pipFraction = p.pipFraction
        p.successCount = p.successCount; p.lastReviewAt = p.lastReviewAt; p.fps60Failed = p.fps60Failed
        p.firstResultShown = true; p.micAsked = true
        for ((k, v) in before) {
            assertTrue("key $k is still there", store.map.containsKey(k))
            assertEquals("type of $k", v::class, store.map.getValue(k)::class)
            if (k != "presets") assertEquals("value of $k", v, store.map[k])
        }
        // the free Pro saves count only goes up by a save
        p.useFreeProSave()
        assertEquals(3, store.map["free_pro_saves_used"])
    }

    @Test fun aFreshInstallHasTheSameDefaultsAs202() {
        val p = Prefs(FakePrefs(mutableMapOf()))
        assertTrue(p.hd.value); assertFalse(p.mirrorSaved.value)
        assertEquals("PIP", p.layoutMode); assertEquals("TOP_RIGHT", p.pipCorner); assertEquals("ROUNDED", p.pipShape)
        assertEquals(CaptureSettings(), p.capture.value)
        assertEquals(0, p.freeProSavesUsed.value)
    }
}

/** SharedPreferences in memory that is strict about types, like the real one: reading a key as another type throws. */
private class FakePrefs(val map: MutableMap<String, Any>) : SharedPreferences {
    override fun getAll(): MutableMap<String, *> = map
    override fun getString(key: String, defValue: String?): String? = if (map.containsKey(key)) map[key] as String else defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = if (map.containsKey(key)) map[key] as MutableSet<String> else defValues
    override fun getInt(key: String, defValue: Int): Int = if (map.containsKey(key)) map[key] as Int else defValue
    override fun getLong(key: String, defValue: Long): Long = if (map.containsKey(key)) map[key] as Long else defValue
    override fun getFloat(key: String, defValue: Float): Float = if (map.containsKey(key)) map[key] as Float else defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean = if (map.containsKey(key)) map[key] as Boolean else defValue
    override fun contains(key: String): Boolean = map.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val pending = HashMap<String, Any?>()
        private fun put(k: String, v: Any?) = apply { pending[k] = v }
        override fun putString(key: String, value: String?) = put(key, value)
        override fun putStringSet(key: String, values: MutableSet<String>?) = put(key, values)
        override fun putInt(key: String, value: Int) = put(key, value)
        override fun putLong(key: String, value: Long) = put(key, value)
        override fun putFloat(key: String, value: Float) = put(key, value)
        override fun putBoolean(key: String, value: Boolean) = put(key, value)
        override fun remove(key: String) = put(key, null)
        override fun clear() = apply { map.clear() }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() { for ((k, v) in pending) if (v == null) map.remove(k) else map[k] = v; pending.clear() }
    }
}
