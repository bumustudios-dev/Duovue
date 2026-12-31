package com.bumustudios.dualcam.reaction

import android.app.Application
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bumustudios.dualcam.camera.LayoutSpec
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.studio.ProAccess
import com.bumustudios.dualcam.studio.media.StudioExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class TakeState { IDLE, COUNTDOWN, RECORDING, PAUSED, SAVING }

data class ReactionUi(
    val clip: Uri? = null,
    val clipFailed: Boolean = false,
    val layout: LayoutSpec = LayoutSpec(),
    val take: TakeState = TakeState.IDLE,
    val countdown: Int = 0,
    val elapsedMs: Long = 0,
    val clipDurationMs: Long = 0,
    val clipVolume: Float = 0.8f,
    val headphones: Boolean = false,
    /** Without headphones, play the clip out loud anyway (off by default: the microphone would record it twice). */
    val speakerAllowed: Boolean = false,
    val frontCamera: Boolean = true,
    val micOn: Boolean = true,
    val saved: Uri? = null,
    val failed: Boolean = false,
    val showProOffer: Boolean = false,
    /** The camera is held by Android or another app, or stopped: a sentence is shown and it is started again by itself. */
    val cameraWaiting: Boolean = false,
    /** The second take of a two-take video: the clip is the scene that was just filmed; free, starts by itself, closes when saved. */
    val twoTake: Boolean = false,
)

class ReactionViewModel(app: Application) : AndroidViewModel(app) {
    val engine = ReactionEngine(app)
    private val _ui = MutableStateFlow(ReactionUi())
    val ui: StateFlow<ReactionUi> = _ui.asStateFlow()
    val pro: ProAccess get() = ProAccess.get(getApplication())
    private var decision = ProAccess.Decision.ALLOWED
    private var ticker: Job? = null
    private var countdownJob: Job? = null
    private val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = refreshHeadphones()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = refreshHeadphones()
    }

    init {
        val prefs = Prefs.get(app)
        engine.mirrorSaved = prefs.mirrorSaved.value
        engine.clipGain = _ui.value.clipVolume
        engine.layout = _ui.value.layout
        engine.listener = object : ReactionEngine.Listener {
            override fun onClipEnded() { main.post { stop() } }
            override fun onError(what: String) { main.post { if (what == "clip") _ui.update { it.copy(clipFailed = true) } } }
        }
        audio.registerAudioDeviceCallback(deviceCallback, main)
        refreshHeadphones()
    }

    private fun refreshHeadphones() {
        val outs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val types = buildSet {
            add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES); add(AudioDeviceInfo.TYPE_WIRED_HEADSET)
            add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP); add(AudioDeviceInfo.TYPE_USB_HEADSET)
            if (Build.VERSION.SDK_INT >= 31) { add(AudioDeviceInfo.TYPE_BLE_HEADSET) }
        }
        val on = outs.any { it.type in types }
        _ui.update { it.copy(headphones = on) }
        applyMonitor()
    }

    private fun applyMonitor() { val s = _ui.value; engine.monitorAllowed = s.headphones || s.speakerAllowed }

    fun setSpeakerAllowed(on: Boolean) { _ui.update { it.copy(speakerAllowed = on) }; applyMonitor() }

    fun setVolume(v: Float) { _ui.update { it.copy(clipVolume = v) }; engine.clipGain = v }

    fun setLayout(change: (LayoutSpec) -> LayoutSpec) {
        val l = change(_ui.value.layout)
        _ui.update { it.copy(layout = l) }
        engine.layout = l
    }

    fun setFrontCamera(front: Boolean) { _ui.update { it.copy(frontCamera = front) }; engine.cameraIsFront = front }

    fun setMic(on: Boolean) = _ui.update { it.copy(micOn = on) }
    fun setCameraWaiting(w: Boolean) { if (_ui.value.cameraWaiting != w) _ui.update { it.copy(cameraWaiting = w) } }

    fun pickClip(uri: Uri) {
        if (_ui.value.take != TakeState.IDLE) return
        _ui.update { it.copy(clip = uri, clipFailed = false, saved = null) }
        engine.loadClip(uri) { ok -> main.post { _ui.update { it.copy(clipFailed = !ok, clipDurationMs = engine.clipDurationUs / 1000) }; if (ok && _ui.value.twoTake) record() } }
    }

    /**
     * The second take of a two-take video ([first] is the scene the camera screen just filmed): the person's own layout,
     * the front camera, and the recording starts by itself after the countdown. Saving it is free: it is the plain video
     * of a phone without live dual, not the Reaction tool.
     */
    fun startTwoTake(first: Uri, layout: LayoutSpec) {
        _ui.update { it.copy(twoTake = true, layout = layout) }
        engine.layout = layout
        pickClip(first)
    }

    // ------------------------------------------------------------------------------------------ a take

    fun dismissProOffer() = _ui.update { it.copy(showProOffer = false) }

    /** The record button: a 3 s countdown, then the clip and the recording start together. */
    fun record() {
        val s = _ui.value
        if (s.clip == null || s.clipFailed || s.take != TakeState.IDLE) return
        decision = if (s.twoTake) ProAccess.Decision.ALLOWED else pro.decide(com.bumustudios.dualcam.billing.ProFeature.REACTION)
        if (decision == ProAccess.Decision.BLOCKED) { _ui.update { it.copy(showProOffer = true) }; return }
        _ui.update { it.copy(take = TakeState.COUNTDOWN, countdown = COUNTDOWN_S, saved = null, failed = false) }
        countdownJob = viewModelScope.launch {
            for (n in COUNTDOWN_S downTo 1) { _ui.update { it.copy(countdown = n) }; delay(1000) }
            val (w, h) = outputSize()
            val ok = withContext(Dispatchers.Default) { engine.startRecording(w, h, _ui.value.micOn) }
            if (!ok) { _ui.update { it.copy(take = TakeState.IDLE, failed = true) }; return@launch }
            _ui.update { it.copy(take = TakeState.RECORDING, elapsedMs = 0) }
            ticker = viewModelScope.launch { while (isActive) { _ui.update { it.copy(elapsedMs = engine.elapsedUs() / 1000) }; delay(200) } }
        }
    }

    fun cancelCountdown() {
        if (_ui.value.take != TakeState.COUNTDOWN) return
        countdownJob?.cancel(); _ui.update { it.copy(take = TakeState.IDLE) }
    }

    fun pause() { if (_ui.value.take != TakeState.RECORDING) return; engine.pause(); _ui.update { it.copy(take = TakeState.PAUSED) } }

    fun resume() { if (_ui.value.take != TakeState.PAUSED) return; engine.resume(); _ui.update { it.copy(take = TakeState.RECORDING) } }

    /** Stop and save (also when the clip ends or the app is left). */
    fun stop() {
        val t = _ui.value.take
        if (t == TakeState.COUNTDOWN) { cancelCountdown(); return }
        if (t != TakeState.RECORDING && t != TakeState.PAUSED) return
        ticker?.cancel()
        _ui.update { it.copy(take = TakeState.SAVING) }
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { engine.stopRecording() }
            if (saved.uri != null && decision == ProAccess.Decision.FREE_SAVE) pro.useFreeSave()
            _ui.update { it.copy(take = TakeState.IDLE, saved = saved.uri, failed = saved.uri == null) }
            // the clip waits at its first frame for the next take
            _ui.value.clip?.let { uri -> engine.loadClip(uri) { } }
        }
    }

    fun clearSaved() = _ui.update { it.copy(saved = null, failed = false) }

    private fun outputSize(): Pair<Int, Int> {
        val hd = Prefs.get(getApplication()).hd.value
        return if (hd && StudioExporter.encoderSupports(1080, 1920)) 1080 to 1920 else 720 to 1280
    }

    override fun onCleared() {
        audio.unregisterAudioDeviceCallback(deviceCallback)
        if (engine.recording) runCatching { engine.stopRecording() }
        engine.release()
    }

    companion object { const val COUNTDOWN_S = 3 }
}
