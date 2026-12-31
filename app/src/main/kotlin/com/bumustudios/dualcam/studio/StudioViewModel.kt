package com.bumustudios.dualcam.studio

import android.app.Application
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bumustudios.dualcam.camera.Cam
import com.bumustudios.dualcam.camera.LayoutSpec
import com.bumustudios.dualcam.studio.media.MediaIndex
import com.bumustudios.dualcam.studio.media.MediaInfo
import com.bumustudios.dualcam.studio.media.QuickTrim
import com.bumustudios.dualcam.studio.media.StudioExporter
import com.bumustudios.dualcam.studio.media.StudioPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which point the timeline gesture and the ±1 frame buttons move. */
enum class Handle { PLAYHEAD, IN, OUT }

enum class ExportKind { STUDIO, QUICK }

sealed interface StudioPhase {
    data object Loading : StudioPhase
    data class Failed(val reason: String) : StudioPhase
    data object Editing : StudioPhase
    data class Exporting(val kind: ExportKind, val progress: Float) : StudioPhase
    data class Saved(val uri: Uri, val kind: ExportKind) : StudioPhase
    data class ExportFailed(val kind: ExportKind) : StudioPhase
}

data class StudioUi(
    val phase: StudioPhase = StudioPhase.Loading,
    /** Both cameras are their own files: the layout can be changed. Otherwise Studio trims only. */
    val relayout: Boolean = false,
    val frames: FrameIndex? = null,
    val trim: Trim = Trim(0, 0),
    val segments: List<Segment> = Recompose.single(LayoutSpec()),
    val aspect: StudioAspect = StudioAspect.PORTRAIT,
    /** Display size of the single file (trim only), for the preview box. */
    val sourceW: Int = 9,
    val sourceH: Int = 16,
    val mirrorFront: Boolean = false,
    val active: Handle = Handle.PLAYHEAD,
    val thumbs: List<Bitmap> = emptyList(),
    /** Asked to save without Pro and without free saves left. */
    val showProOffer: Boolean = false,
    /** Two separate takes opened as one project (two-take video). */
    val paired: Boolean = false,
) {
    /** Saving needs no Pro: two takes combined as they are, one layout for the whole video and nothing trimmed. */
    val freeCompose: Boolean get() = paired && segments.size == 1 && frames != null && TimelineMath.isFull(frames, trim)

    val previewAspect: Float get() = if (relayout) aspect.w.toFloat() / aspect.h else sourceW.toFloat() / sourceH
}

class StudioViewModel(app: Application) : AndroidViewModel(app) {
    private val _ui = MutableStateFlow(StudioUi())
    val ui: StateFlow<StudioUi> = _ui.asStateFlow()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** State changes happen on the main thread only (export progress comes from worker threads). */
    private fun set(change: (StudioUi) -> StudioUi) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) _ui.update(change) else main.post { _ui.update(change) }
    }

    var player: StudioPlayer? = null
        private set
    private var sources: Map<Cam, Uri> = emptyMap()
    private var audioUri: Uri? = null
    /** The video that was opened (the editor shows its first picture while the player gets ready). */
    var opened: Uri? = null
        private set
    private var masterInfo: MediaInfo? = null
    private var exporter: StudioExporter? = null
    @Volatile private var quickCancelled = false
    private var started = false

    val pro: ProAccess get() = ProAccess.get(getApplication())

    /** Opens [uri] (a gallery video); finds the other files of its recording. */
    /**
     * Opens [uri] (a gallery video); finds the other files of its recording. With [pairFront], two separate takes become
     * one project (two-take video, Tier C1): [uri] in the back camera's place and [pairFront] in the front's, both from t = 0.
     */
    fun open(uri: Uri, name: String?, pairFront: Uri? = null) {
        if (started) return
        started = true
        opened = uri
        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val loaded = withContext(Dispatchers.IO) {
                    val set = if (pairFront != null) RecordingSet(null, uri, pairFront) else StudioFiles.findSet(app, uri, name)
                    if (set.canRelayout) {
                        val back = MediaIndex.scan(app, set.back!!)
                        val front = MediaIndex.scan(app, set.front!!)
                        val audio = when { back.hasAudio -> set.back; front.hasAudio -> set.front; else -> set.composite }
                        Loaded(mapOf(Cam.BACK to set.back, Cam.FRONT to set.front), back, audio, true)
                    } else {
                        val info = MediaIndex.scan(app, uri)
                        Loaded(mapOf(Cam.BACK to uri), info, if (info.hasAudio) uri else null, false)
                    }
                }
                sources = loaded.sources; audioUri = loaded.audio; masterInfo = loaded.master
                val info = loaded.master
                val p = StudioPlayer(app, sources, Cam.BACK, audioUri)
                player = p
                set {
                    it.copy(
                        phase = StudioPhase.Editing,
                        relayout = loaded.relayout,
                        paired = pairFront != null,
                        frames = info.frames,
                        trim = TimelineMath.full(info.frames),
                        aspect = if (info.displayW > info.displayH) StudioAspect.LANDSCAPE else StudioAspect.PORTRAIT,
                        sourceW = info.displayW, sourceH = info.displayH,
                    )
                }
                applyPlan()
                p.seekTo(info.frames.first)
                loadThumbs(info)
            } catch (t: Throwable) {
                set { it.copy(phase = StudioPhase.Failed(t.message ?: "open")) }
            }
        }
    }

    private class Loaded(val sources: Map<Cam, Uri>, val master: MediaInfo, val audio: Uri?, val relayout: Boolean)

    private fun loadThumbs(info: MediaInfo) = viewModelScope.launch(Dispatchers.IO) {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(getApplication(), info.uri)
            val n = 10
            val out = ArrayList<Bitmap>()
            for (i in 0 until n) {
                val t = info.frames.first + info.frames.durationUs * (2 * i + 1) / (2 * n)
                val bmp = if (Build.VERSION.SDK_INT >= 27) mmr.getScaledFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 160)
                else mmr.getFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                bmp?.let { out += it }
            }
            set { it.copy(thumbs = out) }
        } catch (_: Throwable) {
        } finally { runCatching { mmr.release() } }
    }

    /** The current edit as the export will see it; the preview draws the same. */
    private fun edit(outW: Int, outH: Int): StudioEdit {
        val s = _ui.value
        return StudioEdit(sources, Cam.BACK, audioUri, s.trim, s.segments, outW, outH, s.mirrorFront)
    }

    private fun applyPlan() {
        val p = player ?: return
        val e = edit(1, 1)
        p.mirrorFront = e.mirrorFront
        p.plan = { t, w, h -> e.copy(outW = w, outH = h).slotsAt(t, w, h) }
        p.redraw()
    }

    // ------------------------------------------------------------------------------------------ timeline

    val position: StateFlow<Long>? get() = player?.position

    fun select(h: Handle) = set { it.copy(active = h) }

    /** Moves the active point to [t] (a drag or tap on the timeline). */
    fun moveTo(h: Handle, t: Long) {
        val f = _ui.value.frames ?: return
        when (h) {
            Handle.PLAYHEAD -> player?.seekTo(f.frameAt(t.coerceIn(f.first, f.last)))
            Handle.IN -> { val tr = TimelineMath.setIn(f, _ui.value.trim, t); setTrim(tr); player?.seekTo(tr.inUs) }
            Handle.OUT -> { val tr = TimelineMath.setOut(f, _ui.value.trim, t); setTrim(tr); player?.seekTo(tr.outUs) }
        }
        set { it.copy(active = h) }
    }

    /** The ±1 frame buttons. */
    fun nudge(h: Handle, frames: Int) {
        val f = _ui.value.frames ?: return
        val pos = player?.position?.value ?: f.first
        when (h) {
            Handle.PLAYHEAD -> player?.seekTo(f.step(pos, frames))
            Handle.IN -> { val tr = TimelineMath.nudgeIn(f, _ui.value.trim, frames); setTrim(tr); player?.seekTo(tr.inUs) }
            Handle.OUT -> { val tr = TimelineMath.nudgeOut(f, _ui.value.trim, frames); setTrim(tr); player?.seekTo(tr.outUs) }
        }
        set { it.copy(active = h) }
    }

    /** Puts the start or the end at the frame on screen. */
    fun setHere(h: Handle) {
        val f = _ui.value.frames ?: return
        val pos = player?.position?.value ?: return
        setTrim(if (h == Handle.IN) TimelineMath.setIn(f, _ui.value.trim, pos) else TimelineMath.setOut(f, _ui.value.trim, pos))
    }

    private fun setTrim(t: Trim) { set { it.copy(trim = t) }; applyPlan() }

    fun togglePlay() {
        val p = player ?: return
        if (p.playing.value) { p.pause(); return }
        val s = _ui.value
        val pos = p.position.value
        // From the start of the kept part when the playhead is outside it or at its end.
        if (pos < s.trim.inUs || pos >= s.trim.outUs) p.seekTo(s.trim.inUs)
        p.play(s.trim.outUs) { }
    }

    // ------------------------------------------------------------------------------------------ layouts

    fun segmentIndexAt(t: Long) = Recompose.indexAt(_ui.value.segments, t)

    fun updateLayout(atUs: Long, change: (LayoutSpec) -> LayoutSpec) {
        val s = _ui.value
        val i = Recompose.indexAt(s.segments, atUs)
        set { it.copy(segments = Recompose.setLayout(s.segments, i, change(s.segments[i].layout))) }
        applyPlan()
    }

    fun addCut(atUs: Long) {
        val s = _ui.value
        if (!Recompose.canCut(s.segments, atUs)) return
        set { it.copy(segments = Recompose.addCut(s.segments, atUs)) }
        applyPlan()
    }

    fun removeCutAt(atUs: Long) {
        val s = _ui.value
        set { it.copy(segments = Recompose.removeCut(s.segments, Recompose.indexAt(s.segments, atUs))) }
        applyPlan()
    }

    fun setTransition(atUs: Long, t: Transition) {
        val s = _ui.value
        set { it.copy(segments = Recompose.setTransition(s.segments, Recompose.indexAt(s.segments, atUs), t)) }
        applyPlan()
    }

    fun setAspect(a: StudioAspect) { set { it.copy(aspect = a) }; applyPlan() }

    fun setMirrorFront(on: Boolean) { set { it.copy(mirrorFront = on) }; applyPlan() }

    // ------------------------------------------------------------------------------------------ saving

    fun dismissProOffer() = set { it.copy(showProOffer = false) }

    /** "Save video": the full Studio export (Pro, or one of the free Pro saves). */
    fun exportStudio() {
        // Two takes saved as they are (one layout, nothing cut) are the free two-take video; any Studio edit is Pro.
        val decision = if (_ui.value.freeCompose) ProAccess.Decision.ALLOWED else pro.decide(com.bumustudios.dualcam.billing.ProFeature.STUDIO)
        if (decision == ProAccess.Decision.BLOCKED) { set { it.copy(showProOffer = true) }; return }
        val s = _ui.value
        val info = masterInfo ?: return
        player?.pause()
        val (w, h) = StudioMath.outputSize(s.relayout, s.aspect, info.displayW, info.displayH) { a, b -> StudioExporter.encoderSupports(a, b) }
        val ex = StudioExporter(getApplication(), edit(w, h))
        exporter = ex
        set { it.copy(phase = StudioPhase.Exporting(ExportKind.STUDIO, 0f), showProOffer = false) }
        viewModelScope.launch(Dispatchers.Default) {
            val result = runCatching { ex.run { p -> set { u -> if (u.phase is StudioPhase.Exporting) u.copy(phase = StudioPhase.Exporting(ExportKind.STUDIO, p)) else u } } }
            exporter = null
            result.onSuccess { uri ->
                if (decision == ProAccess.Decision.FREE_SAVE) pro.useFreeSave()
                set { it.copy(phase = StudioPhase.Saved(uri, ExportKind.STUDIO)) }
            }.onFailure { e ->
                set { it.copy(phase = if (e is StudioExporter.CancelledException) StudioPhase.Editing else StudioPhase.ExportFailed(ExportKind.STUDIO)) }
            }
        }
    }

    /** The trim Quick trim will really make (both ends on sync frames). */
    fun quickPreview(): Trim? {
        val s = _ui.value
        val f = s.frames ?: return null
        return TimelineMath.quickTrim(f, s.trim)
    }

    /** Free, lossless: copies the opened file between the sync frames nearest to the start and the end. */
    fun exportQuick() {
        val s = _ui.value
        val f = s.frames ?: return
        val src = opened ?: return
        player?.pause()
        quickCancelled = false
        set { it.copy(phase = StudioPhase.Exporting(ExportKind.QUICK, 0f), showProOffer = false) }
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                // The opened file's own sync frames decide the cut (the master may be another file of the set).
                val index = if (src == masterInfo?.uri) f else MediaIndex.scan(getApplication(), src).frames
                val trim = Trim(index.frameAt(s.trim.inUs), index.frameAt(s.trim.outUs).coerceAtLeast(index.frameAt(s.trim.inUs)))
                QuickTrim.run(getApplication(), src, TimelineMath.quickRange(index, trim), isCancelled = { quickCancelled }) { p ->
                    set { u -> if (u.phase is StudioPhase.Exporting) u.copy(phase = StudioPhase.Exporting(ExportKind.QUICK, p)) else u }
                }
            }
            result.onSuccess { uri -> set { it.copy(phase = StudioPhase.Saved(uri, ExportKind.QUICK)) } }
                .onFailure { e -> set { it.copy(phase = if (e is StudioExporter.CancelledException) StudioPhase.Editing else StudioPhase.ExportFailed(ExportKind.QUICK)) } }
        }
    }

    fun cancelExport() { exporter?.cancel(); quickCancelled = true }

    fun backToEditing() = set { it.copy(phase = StudioPhase.Editing) }

    override fun onCleared() {
        exporter?.cancel()
        player?.release()
        _ui.value.thumbs.forEach { it.recycle() }
    }
}
