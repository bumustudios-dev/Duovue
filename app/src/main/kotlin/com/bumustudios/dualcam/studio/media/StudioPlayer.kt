package com.bumustudios.dualcam.studio.media

import android.content.Context
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLSurface
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.bumustudios.dualcam.camera.Cam
import com.bumustudios.dualcam.studio.DrawSlot
import com.bumustudios.dualcam.studio.gl.EglCore
import com.bumustudios.dualcam.studio.gl.SlotRenderer
import com.bumustudios.dualcam.studio.gl.Tex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The Studio preview: the same decoders and the same renderer as the export, drawn to the screen. Scrubbing seeks to
 * the sync frame before the target and decodes forward, so every position shows the exact frame the export will use.
 * Requests are coalesced (only the newest seek runs), so dragging the timeline never queues up work.
 *
 * Everything runs on one GL thread; the public functions only post to it.
 */
class StudioPlayer(
    private val context: Context,
    private val sources: Map<Cam, Uri>,
    private val master: Cam,
    private val audioUri: Uri?,
) {
    private val glThread = HandlerThread("studio-gl").apply { start() }
    private val gl = Handler(glThread.looper)
    private val frameThread = HandlerThread("studio-preview-frames").apply { start() }
    private val frameHandler = Handler(frameThread.looper)

    private var egl: EglCore? = null
    private var renderer: SlotRenderer? = null
    private val decoders = HashMap<Cam, SurfaceDecoder>()
    private var screen: EGLSurface = EGL14.EGL_NO_SURFACE
    private var screenW = 0
    private var screenH = 0
    private var released = false

    /** What to draw at a source time into a w x h frame; set by the screen whenever the edit changes. */
    @Volatile var plan: (t: Long, w: Int, h: Int) -> List<DrawSlot> = { _, _, _ -> emptyList() }
    @Volatile var mirrorFront = false

    private val _position = MutableStateFlow(0L)
    /** Source time of the frame on screen. */
    val position: StateFlow<Long> = _position.asStateFlow()
    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    private val main = Handler(android.os.Looper.getMainLooper())
    @Volatile private var shownPos = 0L

    /** The frame on screen, published on the main thread (the UI's state is only written there). */
    private fun publish(t: Long) { shownPos = t; main.post { _position.value = t } }

    init {
        gl.post {
            try {
                egl = EglCore()
                renderer = SlotRenderer()
                for ((cam, uri) in sources) decoders[cam] = SurfaceDecoder(context, uri, EglCore.newOesTexture(), frameHandler, mirror = false)
            } catch (t: Throwable) { _error.value = t.message ?: "open" }
        }
    }

    /** Frames drawn on the screen so far: the editor keeps the video's poster up until the first one. */
    @Volatile var framesShown = 0
        private set

    fun setSurface(surface: Surface?, w: Int, h: Int) = gl.post {
        val e = egl ?: return@post
        e.destroy(screen); screen = EGL14.EGL_NO_SURFACE
        if (surface != null && surface.isValid && !released) {
            screen = runCatching { e.windowSurface(surface) }.getOrDefault(EGL14.EGL_NO_SURFACE)
            screenW = w; screenH = h
            draw()
        }
    }

    // ------------------------------------------------------------------------------------------ seeking

    @Volatile private var seekTarget = -1L
    @Volatile private var seekPosted = false

    /** Shows the frame at [t] (source time). Cheap to call on every drag event. */
    fun seekTo(t: Long) {
        pause()
        seekTarget = t
        if (!seekPosted) { seekPosted = true; gl.post(seekRun) }
    }

    private val seekRun = Runnable {
        seekPosted = false
        val t = seekTarget
        if (released || t < 0) return@Runnable
        try {
            for (d in decoders.values) {
                val shown = d.shownPts
                val forward = shown >= 0 && t >= shown && t - shown <= FORWARD_DECODE_US && !d.ended
                if (!forward) d.seek(t)
                d.showAt(t)
            }
            publish(decoders[master]?.shownPts?.takeIf { it >= 0 } ?: t)
            draw()
        } catch (e: Throwable) { _error.value = e.message ?: "seek" }
    }

    /** Draws again with the current frames (the layout changed). */
    fun redraw() = gl.post { draw() }

    // ------------------------------------------------------------------------------------------ playing

    private var audio: PreviewAudio? = null
    private var playUntil = 0L
    private var onEnd: (() -> Unit)? = null

    /** Plays with sound from the frame on screen to [untilUs]; [ended] runs (on the GL thread) when it gets there. */
    fun play(untilUs: Long, ended: () -> Unit) = gl.post {
        if (released || _playing.value) return@post
        val from = shownPos
        playUntil = untilUs; onEnd = ended
        try {
            for (d in decoders.values) { d.seek(from); d.showAt(from) }
        } catch (e: Throwable) { _error.value = e.message ?: "play"; return@post }
        audio = PreviewAudio(context, audioUri, from).also { it.start() }
        _playing.value = true
        gl.post(playTick)
    }

    fun pause() {
        if (!_playing.value) return
        _playing.value = false
        gl.post { stopAudio() }
    }

    private fun stopAudio() { audio?.stop(); audio = null; gl.removeCallbacks(playTick) }

    private val playTick = object : Runnable {
        override fun run() {
            if (!_playing.value || released) return
            val a = audio ?: return
            val t = a.positionUs()
            try {
                val m = decoders[master]
                for (d in decoders.values) d.showAt(t)
                publish(m?.shownPts?.takeIf { it >= 0 } ?: t)
                draw()
                if (t >= playUntil || m == null || m.ended) {
                    _playing.value = false
                    stopAudio()
                    onEnd?.invoke()
                    return
                }
                val next = m.peekNext()
                val waitMs = if (next == null) 5L else ((next - a.positionUs()) / 1000).coerceIn(1, 40)
                gl.postDelayed(this, waitMs)
            } catch (e: Throwable) {
                _playing.value = false; stopAudio(); _error.value = e.message ?: "play"
            }
        }
    }

    // ------------------------------------------------------------------------------------------ drawing

    private fun draw() {
        val e = egl ?: return
        val r = renderer ?: return
        if (screen == EGL14.EGL_NO_SURFACE) return
        if (!e.makeCurrent(screen)) return
        val t = shownPos
        val mirror = mirrorFront
        r.draw(plan(t, screenW, screenH), screenW, screenH) { cam ->
            decoders[cam]?.tex()?.let { tex -> if (cam == Cam.FRONT && mirror) Tex(tex.id, tex.st4, tex.uprightW, tex.uprightH, true) else tex }
        }
        e.swap(screen); framesShown++
        e.makeCurrentPbuffer()
    }

    fun release() {
        _playing.value = false
        gl.post {
            released = true
            stopAudio()
            decoders.values.forEach { it.release() }; decoders.clear()
            egl?.let { e -> e.destroy(screen); runCatching { renderer?.release() }; e.release() }
            egl = null
            glThread.quitSafely()
            frameThread.quitSafely()
        }
    }

    companion object {
        /** Forward jumps up to this are decoded on from where the decoder is; longer ones seek. */
        private const val FORWARD_DECODE_US = 1_000_000L
    }
}
