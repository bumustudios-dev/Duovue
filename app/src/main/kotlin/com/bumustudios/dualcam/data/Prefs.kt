package com.bumustudios.dualcam.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.bumustudios.dualcam.camera.AudioSettings
import com.bumustudios.dualcam.camera.FileMode
import com.bumustudios.dualcam.camera.OutputAspect
import com.bumustudios.dualcam.camera.Timelapse
import com.bumustudios.dualcam.camera.BitrateLevel
import com.bumustudios.dualcam.camera.Corner
import com.bumustudios.dualcam.camera.FrameStyle
import com.bumustudios.dualcam.camera.LayoutMode
import com.bumustudios.dualcam.camera.LayoutSpec
import com.bumustudios.dualcam.camera.PipShape
import com.bumustudios.dualcam.camera.VideoCodec
import com.bumustudios.dualcam.camera.VideoQuality
import org.json.JSONArray
import org.json.JSONObject

/** Tiny settings store: language tag, capture defaults, review bookkeeping. SharedPreferences, read synchronously. */
class Prefs internal constructor(private val sp: SharedPreferences) {
    private constructor(context: Context) : this(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))

    private val _language = MutableStateFlow(sp.getString(KEY_LANG, null))
    val language: StateFlow<String?> = _language.asStateFlow()
    fun setLanguage(tag: String?) {
        sp.edit().apply { if (tag == null) remove(KEY_LANG) else putString(KEY_LANG, tag) }.apply()
        _language.value = tag
    }

    /** Output size of videos: 1080p when the phone's encoder takes it, else 720p. */
    private val _hd = MutableStateFlow(sp.getBoolean(KEY_HD, true))
    val hd: StateFlow<Boolean> = _hd.asStateFlow()
    fun setHd(v: Boolean) { sp.edit().putBoolean(KEY_HD, v).apply(); _hd.value = v }

    /** Is the front camera mirrored in the saved file? Off = the true picture. The preview is always mirrored like a selfie. */
    private val _mirrorSaved = MutableStateFlow(sp.getBoolean(KEY_MIRROR, false))
    val mirrorSaved: StateFlow<Boolean> = _mirrorSaved.asStateFlow()
    fun setMirrorSaved(v: Boolean) { sp.edit().putBoolean(KEY_MIRROR, v).apply(); _mirrorSaved.value = v }

    /** Debug builds only: feed the compositor from one camera twice. */
    private val _simulate = MutableStateFlow(sp.getBoolean(KEY_SIM, false))
    val simulateDual: StateFlow<Boolean> = _simulate.asStateFlow()
    fun setSimulateDual(v: Boolean) { sp.edit().putBoolean(KEY_SIM, v).apply(); _simulate.value = v }

    /** Debug only: the simulation uses the front camera. */
    var simulateFront: Boolean
        get() = sp.getBoolean("simulate_front", false)
        set(v) { sp.edit().putBoolean("simulate_front", v).apply() }

    /** Last layout choice: mode, corner, shape (enum names). */
    var layoutMode: String
        get() = sp.getString(KEY_LMODE, "PIP") ?: "PIP"
        set(v) { sp.edit().putString(KEY_LMODE, v).apply() }
    var pipCorner: String
        get() = sp.getString(KEY_LCORNER, "TOP_RIGHT") ?: "TOP_RIGHT"
        set(v) { sp.edit().putString(KEY_LCORNER, v).apply() }
    var pipShape: String
        get() = sp.getString(KEY_LSHAPE, "ROUNDED") ?: "ROUNDED"
        set(v) { sp.edit().putString(KEY_LSHAPE, v).apply() }
    var pipFraction: Float
        get() = sp.getFloat(KEY_LFRAC, 0.32f)
        set(v) { sp.edit().putFloat(KEY_LFRAC, v).apply() }

    /** The capture options of 2.0 (output shape, files, timelapse, sound, teleprompter, timer, grid), as one reactive value. */
    private val _capture = MutableStateFlow(readCapture())
    val capture: StateFlow<CaptureSettings> = _capture.asStateFlow()
    fun updateCapture(change: (CaptureSettings) -> CaptureSettings) {
        val c = change(_capture.value)
        _capture.value = c
        sp.edit()
            .putString("aspect", c.aspect.name).putString("file_mode", c.fileMode.name).putString("timelapse", c.timelapse.name)
            .putBoolean("stereo", c.audio.stereo).putInt("sample_rate", c.audio.sampleRate).putInt("gain_db", c.audio.gainDb)
            .putBoolean("noise_suppression", c.audio.noiseSuppression).putInt("audio_device", c.audio.deviceId ?: -1)
            .putBoolean("prompter_on", c.prompter.enabled).putString("prompter_text", c.prompter.text).putInt("prompter_speed", c.prompter.speed)
            .putInt("prompter_size", c.prompter.textSizeSp).putBoolean("prompter_mirror", c.prompter.mirror).putBoolean("prompter_autostart", c.prompter.startWithRecording)
            .putInt("timer_s", c.timerSeconds).putBoolean("grid", c.grid).putBoolean("volume_shutter", c.volumeKeyShutter)
            .putString("codec", c.quality.codec.name).putString("bitrate_level", c.quality.bitrate.name).putInt("fps", c.quality.fps)
            .putInt("style", c.styleIndex).putBoolean("animate_layout", c.animateLayout).putBoolean("auto_faces", c.autoFaces)
            .apply()
    }

    private fun readCapture(): CaptureSettings {
        fun <T : Enum<T>> e(key: String, values: Array<T>, def: T): T = values.firstOrNull { it.name == sp.getString(key, null) } ?: def
        return CaptureSettings(
            aspect = e("aspect", OutputAspect.entries.toTypedArray(), OutputAspect.PORTRAIT),
            fileMode = e("file_mode", FileMode.entries.toTypedArray(), FileMode.COMPOSITE),
            timelapse = e("timelapse", Timelapse.entries.toTypedArray(), Timelapse.OFF),
            audio = AudioSettings(
                sampleRate = sp.getInt("sample_rate", 44_100),
                stereo = sp.getBoolean("stereo", false),
                gainDb = sp.getInt("gain_db", 0),
                noiseSuppression = sp.getBoolean("noise_suppression", false),
                deviceId = sp.getInt("audio_device", -1).takeIf { it >= 0 },
            ),
            prompter = PrompterSettings(
                enabled = sp.getBoolean("prompter_on", false),
                text = sp.getString("prompter_text", "") ?: "",
                speed = sp.getInt("prompter_speed", 3),
                textSizeSp = sp.getInt("prompter_size", 28),
                mirror = sp.getBoolean("prompter_mirror", false),
                startWithRecording = sp.getBoolean("prompter_autostart", true),
            ),
            timerSeconds = sp.getInt("timer_s", 0),
            grid = sp.getBoolean("grid", false),
            volumeKeyShutter = sp.getBoolean("volume_shutter", true),
            quality = VideoQuality(
                codec = e("codec", VideoCodec.entries.toTypedArray(), VideoCodec.H264),
                bitrate = e("bitrate_level", BitrateLevel.entries.toTypedArray(), BitrateLevel.STANDARD),
                fps = sp.getInt("fps", 30),
            ),
            styleIndex = sp.getInt("style", 0).coerceIn(0, FrameStyle.ALL.size - 1),
            animateLayout = sp.getBoolean("animate_layout", false),
            autoFaces = sp.getBoolean("auto_faces", false),
        )
    }

    /** Saves that used a Pro feature without Pro, out of [com.bumustudios.dualcam.billing.ProGate.FREE_PRO_SAVES]. A lifetime count, no clock. */
    private val _freeProSavesUsed = MutableStateFlow(sp.getInt("free_pro_saves_used", 0))
    val freeProSavesUsed: StateFlow<Int> = _freeProSavesUsed.asStateFlow()
    fun useFreeProSave() { val n = _freeProSavesUsed.value + 1; sp.edit().putInt("free_pro_saves_used", n).apply(); _freeProSavesUsed.value = n }

    /** 60 fps was tried on this phone and did not reach 55 fps: the option stays hidden. */
    var fps60Failed: Boolean
        get() = sp.getBoolean("fps60_failed", false)
        set(v) { sp.edit().putBoolean("fps60_failed", v).apply() }

    /** Saved presets (Pro), at most [MAX_PRESETS], as JSON. */
    private val _presets = MutableStateFlow(Preset.listFromJson(sp.getString("presets", null)))
    val presets: StateFlow<List<Preset>> = _presets.asStateFlow()
    fun setPresets(list: List<Preset>) { val l = list.take(MAX_PRESETS); sp.edit().putString("presets", Preset.listToJson(l)).apply(); _presets.value = l }

    // ---- new in 3.0 (new keys only; every key above keeps its 2.0.2 name and type)

    /** The result screen has opened by itself once, after the first save. After that a tap on the thumbnail opens it. */
    var firstResultShown: Boolean
        get() = sp.getBoolean("first_result_shown", false)
        set(v) { sp.edit().putBoolean("first_result_shown", v).apply() }

    /** The microphone was asked for once (at the first switch to video). The system dialog is not raised by itself again. */
    var micAsked: Boolean
        get() = sp.getBoolean("mic_asked", false)
        set(v) { sp.edit().putBoolean("mic_asked", v).apply() }

    /** A two-take video was made once: the sentence that explains it is not shown again. */
    var twoTakeDone: Boolean
        get() = sp.getBoolean("two_take_done", false)
        set(v) { sp.edit().putBoolean("two_take_done", v).apply() }

    /** The daily reminder: off until the person turns it on. */
    private val _reminderOn = MutableStateFlow(sp.getBoolean("reminder_on", false))
    val reminderOn: StateFlow<Boolean> = _reminderOn.asStateFlow()
    fun setReminderOn(v: Boolean) { sp.edit().putBoolean("reminder_on", v).apply(); _reminderOn.value = v }

    /** The reminder's time as minutes after midnight. */
    private val _reminderMinutes = MutableStateFlow(sp.getInt("reminder_minutes", ReminderMath.DEFAULT_MINUTES))
    val reminderMinutes: StateFlow<Int> = _reminderMinutes.asStateFlow()
    fun setReminderMinutes(v: Int) { sp.edit().putInt("reminder_minutes", v).apply(); _reminderMinutes.value = v }

    /** The day (year * 10000 + month * 100 + day) of the last reminder notice: never two on one day. */
    var lastNoticeDay: Int
        get() = sp.getInt("reminder_last_day", 0)
        set(v) { sp.edit().putInt("reminder_last_day", v).apply() }

    /** The one offer of "Try both cameras" on the camera screen was answered (Try or Not now). It is never shown again. */
    var trialOfferDone: Boolean
        get() = sp.getBoolean("trial_offer_done", false)
        set(v) { sp.edit().putBoolean("trial_offer_done", v).apply() }

    /** "Try both cameras" was pressed on the This phone screen: the camera screen runs the trial when it opens next. */
    var trialRequested: Boolean
        get() = sp.getBoolean("trial_requested", false)
        set(v) { sp.edit().putBoolean("trial_requested", v).commit() }

    /**
     * The stored result of "Try both cameras". Written with commit(): the RUNNING mark must be on disk before the cameras
     * are opened, so a process that dies in the trial finds it at the next start.
     */
    var trial: com.bumustudios.dualcam.camera.TrialRecord
        get() = com.bumustudios.dualcam.camera.TrialRecord(
            state = com.bumustudios.dualcam.camera.TrialState.entries.firstOrNull { it.name == sp.getString("trial_state", null) } ?: com.bumustudios.dualcam.camera.TrialState.NONE,
            fingerprint = sp.getString("trial_fp", "") ?: "",
            useFailures = sp.getInt("trial_use_failures", 0),
        )
        set(v) { sp.edit().putString("trial_state", v.state.name).putString("trial_fp", v.fingerprint).putInt("trial_use_failures", v.useFailures).commit() }

    /** Successful saves in the app's life. */
    var successCount: Int
        get() = sp.getInt(KEY_SUCCESS, 0)
        set(v) { sp.edit().putInt(KEY_SUCCESS, v).apply() }

    /** Epoch millis of the last review request, 0 = never. */
    var lastReviewAt: Long
        get() = sp.getLong(KEY_REVIEW_AT, 0L)
        set(v) { sp.edit().putLong(KEY_REVIEW_AT, v).apply() }

    companion object {
        const val MAX_PRESETS = 5
        const val FILE = "dualcam"
        private const val KEY_LANG = "language"
        private const val KEY_HD = "hd"
        private const val KEY_MIRROR = "mirror_saved"
        private const val KEY_SIM = "simulate_dual"
        private const val KEY_LMODE = "layout_mode"
        private const val KEY_LCORNER = "pip_corner"
        private const val KEY_LSHAPE = "pip_shape"
        private const val KEY_LFRAC = "pip_fraction"
        private const val KEY_SUCCESS = "success_count"
        private const val KEY_REVIEW_AT = "review_at"

        @Volatile private var instance: Prefs? = null
        fun get(context: Context): Prefs = instance ?: synchronized(this) { instance ?: Prefs(context).also { instance = it } }
    }
}

/** Languages the UI is translated into. Keep in sync with res/xml/locales_config.xml and resourceConfigurations. */
enum class AppLanguage(val tag: String?, val nativeName: String) {
    SYSTEM(null, ""),
    EN("en", "English"),
    TR("tr", "Türkçe"),
    ES("es", "Español"),
    PT("pt", "Português"),
    AR("ar", "العربية"),
    MY("my", "မြန်မာ"),
    TH("th", "ไทย"),
    VI("vi", "Tiếng Việt"),
    FIL("fil", "Filipino"),
    ID("id", "Bahasa Indonesia");

    companion object { fun of(tag: String?) = entries.firstOrNull { it.tag == tag } ?: SYSTEM }
}

/** Teleprompter: a script scrolled on screen near the front lens. Never drawn into a photo or a video. */
data class PrompterSettings(
    val enabled: Boolean = false,
    val text: String = "",
    /** 1 (slow) to 10 (fast). */
    val speed: Int = 3,
    val textSizeSp: Int = 28,
    /** For a mirror rig (beam splitter): the text is flipped left to right. */
    val mirror: Boolean = false,
    val startWithRecording: Boolean = true,
)

/** The capture options that are not the layout. */
data class CaptureSettings(
    val aspect: OutputAspect = OutputAspect.PORTRAIT,
    val fileMode: FileMode = FileMode.COMPOSITE,
    val timelapse: Timelapse = Timelapse.OFF,
    val audio: AudioSettings = AudioSettings(),
    val prompter: PrompterSettings = PrompterSettings(),
    /** 0, 3 or 10 seconds before a photo is taken or a recording starts. */
    val timerSeconds: Int = 0,
    val grid: Boolean = false,
    val volumeKeyShutter: Boolean = true,
    /** Pro quality controls. */
    val quality: VideoQuality = VideoQuality(),
    /** Index into [FrameStyle.ALL]; 0 = the free thin white border. */
    val styleIndex: Int = 0,
    /** Pro: layout changes slide instead of cutting. */
    val animateLayout: Boolean = false,
    /** Pro: cover faces the back camera reports, where the phone has face detection. */
    val autoFaces: Boolean = false,
) {
    val style: FrameStyle get() = FrameStyle.ALL.getOrElse(styleIndex) { FrameStyle() }
}

/** A saved set of layout and capture options (Pro). [nameRes] is set for the three starters, [name] for the user's own. */
data class Preset(
    val name: String,
    val layout: LayoutSpec,
    val aspect: OutputAspect,
    val styleIndex: Int,
    val fileMode: FileMode,
    val nameRes: Int = 0,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name).put("mode", layout.mode.name).put("swapped", layout.swapped).put("corner", layout.pipCorner.name)
        .put("fraction", layout.pipFraction.toDouble()).put("shape", layout.pipShape.name).put("aspect", aspect.name)
        .put("style", styleIndex).put("files", fileMode.name)

    companion object {
        fun fromJson(o: JSONObject): Preset? = runCatching {
            Preset(
                name = o.getString("name"),
                layout = LayoutSpec(
                    mode = LayoutMode.valueOf(o.getString("mode")), swapped = o.optBoolean("swapped"),
                    pipCorner = Corner.valueOf(o.getString("corner")), pipFraction = o.getDouble("fraction").toFloat(),
                    pipShape = PipShape.valueOf(o.getString("shape")),
                ),
                aspect = OutputAspect.valueOf(o.getString("aspect")),
                styleIndex = o.optInt("style"),
                fileMode = FileMode.valueOf(o.getString("files")),
            )
        }.getOrNull()

        fun listFromJson(s: String?): List<Preset> = runCatching {
            val a = JSONArray(s ?: return emptyList())
            (0 until a.length()).mapNotNull { fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())

        fun listToJson(l: List<Preset>): String = JSONArray().apply { l.forEach { put(it.toJson()) } }.toString()
    }
}
