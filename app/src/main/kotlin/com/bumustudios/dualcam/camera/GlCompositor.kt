package com.bumustudios.dualcam.camera

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

/**
 * The one pipeline of the app: two camera textures in, one composed frame out, to the screen, to the video encoder and to
 * photos, all drawn by the same code with the same [LayoutSpec], so what the user sees is what is saved.
 *
 * Every GL call runs on the single thread of [handler]. The public functions only post work to it.
 */
class GlCompositor {
    private val thread = HandlerThread("duovue-gl").apply { start() }
    private val handler = Handler(thread.looper)
    private val glExecutor = Executor { handler.post(it) }

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var config: EGLConfig? = null
    private var pbuffer: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var aPos = 0; private var aUv = 0
    private var uTex = 0; private var uSize = 0; private var uRadius = 0; private var uBorder = 0; private var uSampler = 0
    private var uSolid = 0; private var uColor = 0
    private var uMode = 0; private var uCell = 0; private var uBorderColor = 0; private var uShadow = 0
    /** The uniform and attribute locations of one program: the camera one (external texture) or the still one (2D texture). */
    private class Prog(val id: Int) {
        val aPos = GLES20.glGetAttribLocation(id, "aPos"); val aUv = GLES20.glGetAttribLocation(id, "aUv")
        val uTex = GLES20.glGetUniformLocation(id, "uTex"); val uSize = GLES20.glGetUniformLocation(id, "uSize")
        val uRadius = GLES20.glGetUniformLocation(id, "uRadius"); val uBorder = GLES20.glGetUniformLocation(id, "uBorder")
        val uSampler = GLES20.glGetUniformLocation(id, "uSampler"); val uSolid = GLES20.glGetUniformLocation(id, "uSolid")
        val uColor = GLES20.glGetUniformLocation(id, "uColor"); val uMode = GLES20.glGetUniformLocation(id, "uMode")
        val uCell = GLES20.glGetUniformLocation(id, "uCell"); val uBorderColor = GLES20.glGetUniformLocation(id, "uBorderColor")
        val uShadow = GLES20.glGetUniformLocation(id, "uShadow")
    }
    private var camProg: Prog? = null
    private var stillProg: Prog? = null
    private fun use(p: Prog) {
        GLES20.glUseProgram(p.id)
        program = p.id; aPos = p.aPos; aUv = p.aUv; uTex = p.uTex; uSize = p.uSize; uRadius = p.uRadius; uBorder = p.uBorder; uSampler = p.uSampler
        uSolid = p.uSolid; uColor = p.uColor; uMode = p.uMode; uCell = p.uCell; uBorderColor = p.uBorderColor; uShadow = p.uShadow
        GLES20.glUniform1i(uSampler, 0)
    }
    // animated layout change
    private var lastSpec: LayoutSpec? = null
    private var fromSpec: LayoutSpec? = null
    private var transitionStart = 0L
    private val texIds = IntArray(2)
    private var released = false

    private class Source {
        var st: SurfaceTexture? = null
        var newFrame = false
        var hasFrame = false
        var rotation = 0
        var size = Size(1280, 720)
        val st4 = FloatArray(16)
        val frames = AtomicInteger(0)
        @Volatile var fps = 0f
        /** uptimeMillis of the last frame, 0 before the first one. */
        @Volatile var lastFrameMs = 0L
        var windowStart = 0L
        var windowFrames = 0
        /** A still picture shown in place of the camera (two shots: the scene stays while the front camera runs). GL thread only. */
        var stillTex = 0
        var stillW = 0
        var stillH = 0
    }
    private val sources = mapOf(Cam.BACK to Source(), Cam.FRONT to Source())

    // --- configuration, written from any thread, read on the GL thread
    @Volatile var layout = LayoutSpec()
    /** Debug only: the front slot samples the back camera too, so one camera can exercise the whole pipeline. */
    @Volatile var simulateDual = false
    /** Debug only: which camera's texture both slots read while [simulateDual] is on. */
    @Volatile var simulateSource = Cam.BACK
    /** Is the front camera mirrored in the saved file (the preview is always mirrored, like a selfie)? */
    @Volatile var mirrorSaved = false
    /** How the saved frame is turned against the portrait screen (landscape output). The preview shows the frame turned back. */
    @Volatile var turn = FrameTurn.NONE
    /** Debug and tests only: every slot is filled with this colour (ARGB) instead of a camera, so a test can tell what is in the file. */
    @Volatile var testPattern: Int? = null
    /** Privacy covers drawn over the cameras (Pro), in picture space. */
    @Volatile var covers: List<Cover> = emptyList()
    /** Faces the camera reported (auto covers), each held for a moment after it was last seen. */
    @Volatile var faces: List<FaceCover> = emptyList()
    /** Draw interval: 33 ms (30 fps), or 16 ms when 60 fps recording is on (Pro quality controls, verified phones only). */
    @Volatile var frameMs = FRAME_MS
    /** Pro: a layout change slides over 300 ms instead of cutting, in the preview and in the file. */
    @Volatile var animateLayout = false
    /** The SurfaceTexture transform of [cam] (picture space to buffer), for mapping camera face rects. */
    fun stMatrix(cam: Cam): FloatArray = sources.getValue(cam).st4.copyOf()
    fun streamSize(cam: Cam): Size = sources.getValue(cam).size

    private var previewSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var previewW = 0
    private var previewH = 0
    /** What one encoder input receives: the composed frame, or one camera full frame (two-file recording). */
    sealed interface Content { data object Composite : Content; data class Camera(val cam: Cam) : Content }
    class EncoderTarget(val surface: Surface, val w: Int, val h: Int, val content: Content)
    private class LiveTarget(val egl: EGLSurface, val w: Int, val h: Int, val content: Content)
    private val targets = ArrayList<LiveTarget>()
    private var frameClock: FrameClock? = null
    private var onEncoderFrame: (() -> Unit)? = null
    private var photoRequest: PhotoRequest? = null
    private class PhotoRequest(val w: Int, val h: Int, val done: (Bitmap?) -> Unit)
    private var ticking = false

    /**
     * Forget the frames [cam] delivered so far. Called when a camera is bound: a camera that cannot be opened never asks
     * for a surface, so without this the counters of the binding before it would look like a camera that runs.
     */
    fun expectFrames(cam: Cam) { val src = sources.getValue(cam); src.frames.set(0); src.lastFrameMs = 0L; src.fps = 0f }

    /** Milliseconds since [cam] last delivered a frame (a camera that Android or another app took away stops delivering). */
    fun frameAgeMs(cam: Cam): Long = if (debugNoFrames) Long.MAX_VALUE else sources.getValue(cam).lastFrameMs.let { if (it == 0L) Long.MAX_VALUE else SystemClock.uptimeMillis() - it }

    /** Frames received from [cam] since it was bound; used by the black-frame watchdog. */
    fun framesFrom(cam: Cam): Int = if (debugNoFrames) 0 else sources.getValue(cam).frames.get()

    /** False when EGL or the shaders could not be set up; the controller then falls back instead of showing black. */
    @Volatile var failed = false
        private set

    init { if (com.bumustudios.dualcam.BuildConfig.DEBUG) debugLast = this; handler.post { try { initGl() } catch (t: Throwable) { failed = true; released = true } } }

    // ------------------------------------------------------------------------------------------ camera side

    /** GL thread: a fresh SurfaceTexture on [cam]'s texture, counting frames; the old one is released. */
    private fun attach(cam: Cam, w: Int, h: Int): SurfaceTexture {
        val src = sources.getValue(cam)
        src.st?.release()
        src.hasFrame = false; src.newFrame = false; src.frames.set(0); src.fps = 0f; src.windowStart = 0L; src.windowFrames = 0; src.lastFrameMs = 0L
        val st = SurfaceTexture(texIds[cam.ordinal])
        st.setDefaultBufferSize(w, h)
        st.setOnFrameAvailableListener({
            src.newFrame = true; src.frames.incrementAndGet()
            val now = SystemClock.uptimeMillis()
            src.lastFrameMs = now
            if (src.windowStart == 0L) src.windowStart = now
            src.windowFrames++
            if (now - src.windowStart >= 1000) { src.fps = src.windowFrames * 1000f / (now - src.windowStart); src.windowStart = now; src.windowFrames = 0 }
        }, handler)
        src.st = st
        return st
    }

    /**
     * A surface on [cam]'s texture for a camera opened directly with Camera2 (the "try both cameras" path), [w]x[h] in sensor
     * orientation. [ready] runs on the GL thread with the surface, or null when the compositor is gone. Give it back with
     * [closeDirectSurface] after the camera is closed.
     */
    fun openDirectSurface(cam: Cam, w: Int, h: Int, ready: (Surface?) -> Unit) = handler.post {
        if (released) { ready(null); return@post }
        sources.getValue(cam).size = Size(w, h)
        val st = attach(cam, w, h)
        val surface = Surface(st)
        directSurfaces[cam]?.release()
        directSurfaces[cam] = surface
        ready(surface)
    }

    fun closeDirectSurface(cam: Cam) = handler.post {
        directSurfaces.remove(cam)?.release()
        val src = sources.getValue(cam)
        src.st?.release(); src.st = null; src.hasFrame = false; src.fps = 0f
    }
    private val directSurfaces = HashMap<Cam, Surface>()

    /**
     * Shows [bitmap] in [cam]'s window instead of the camera (null: the camera again). Two shots uses it: the scene that was
     * just taken stays as the big picture while the front camera runs in the small window. The compositor keeps its own copy.
     */
    fun setStill(cam: Cam, bitmap: Bitmap?) {
        val copy = bitmap?.let { b ->
            val scale = minOf(1f, 1600f / maxOf(b.width, b.height))
            if (scale < 1f) Bitmap.createScaledBitmap(b, (b.width * scale).toInt(), (b.height * scale).toInt(), true) else b.copy(Bitmap.Config.ARGB_8888, false)
        }
        handler.post {
            val src = sources.getValue(cam)
            if (src.stillTex != 0) { GLES20.glDeleteTextures(1, intArrayOf(src.stillTex), 0); src.stillTex = 0 }
            if (copy != null && !released) {
                val t = IntArray(1); GLES20.glGenTextures(1, t, 0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                android.opengl.GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, copy, 0)
                src.stillTex = t[0]; src.stillW = copy.width; src.stillH = copy.height
            }
            copy?.recycle()
        }
    }

    /** A CameraX [Preview.SurfaceProvider] that hands the camera a surface backed by this compositor's texture of [cam]. */
    fun surfaceProvider(cam: Cam): Preview.SurfaceProvider = Preview.SurfaceProvider { request: SurfaceRequest ->
        val src = sources.getValue(cam)
        src.size = request.resolution
        request.setTransformationInfoListener(glExecutor) { info -> src.rotation = info.rotationDegrees }
        handler.post {
            if (released) { request.willNotProvideSurface(); return@post }
            val st = attach(cam, request.resolution.width, request.resolution.height)
            val surface = Surface(st)
            request.provideSurface(surface, glExecutor) {
                surface.release()
                if (src.st === st) { src.st = null; src.hasFrame = false }
                st.release()
            }
        }
    }

    // ------------------------------------------------------------------------------------------ screen side

    fun setPreviewSurface(surface: Surface?, w: Int, h: Int) = handler.post {
        destroySurface(previewSurface); previewSurface = EGL14.EGL_NO_SURFACE
        if (surface != null && surface.isValid && !released) {
            previewSurface = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
            previewW = w; previewH = h
        }
        startTicking()
    }

    // ------------------------------------------------------------------------------------------ recording side

    /**
     * Starts feeding every target; [clock] decides per drawn frame whether it is encoded and with which timestamp, the same for
     * all targets, so the files of one recording line up frame for frame. [onFrame] runs after each encoded frame.
     */
    fun startEncoding(list: List<EncoderTarget>, clock: FrameClock, onFrame: () -> Unit) = handler.post {
        for (t in list) targets += LiveTarget(EGL14.eglCreateWindowSurface(display, config, t.surface, intArrayOf(EGL14.EGL_NONE), 0), t.w, t.h, t.content)
        frameClock = clock; onEncoderFrame = onFrame
    }

    /** Stops feeding the encoders; [done] runs on the GL thread once no further frame will be queued. */
    fun stopEncoding(done: () -> Unit) = handler.post {
        targets.forEach { destroySurface(it.egl) }; targets.clear()
        frameClock = null; onEncoderFrame = null
        done()
    }

    /** The camera picture's size once upright for the portrait phone (the stream size with width and height swapped as needed). */
    fun uprightSize(cam: Cam): Pair<Int, Int> { val src = sources.getValue(cam); return uprightW(src) to uprightH(src) }

    /**
     * Where a point of a slot (u right, v up, 0..1) lands in [cam]'s camera buffer, as normalised (x, y-down) coordinates for a
     * CameraX SurfaceOrientedMeteringPointFactory(1, 1, preview). Used for tap to focus; read without locking, a frame-old
     * transform is close enough.
     */
    fun bufferPoint(cam: Cam, u: Float, v: Float, slotAspect: Float, mirror: Boolean, frameTurn: FrameTurn): Pair<Float, Float> {
        val src = sources.getValue(if (simulateDual) simulateSource else cam)
        val m = TexMath.slotMatrix(src.st4.copyOf(), mirror, uprightW(src), uprightH(src), slotAspect, frameTurn)
        val (s, t) = Affine(m).apply(u, v)
        // texture t runs down the buffer (row 0 at t = 0), the same direction as the metering point's y
        return s.coerceIn(0f, 1f) to t.coerceIn(0f, 1f)
    }

    /** Frames drawn from each camera per second over the last second, for the low-frame-rate fallback. */
    fun cameraFps(cam: Cam): Float = sources.getValue(cam).fps

    /** One composed frame as a bitmap, [w]x[h]; null when no camera has delivered a frame. */
    fun capturePhoto(w: Int, h: Int, done: (Bitmap?) -> Unit) = handler.post { photoRequest = PhotoRequest(w, h, done) }

    fun release() {
        handler.post {
            released = true
            sources.values.forEach { it.st?.release(); it.st = null }
            destroySurface(previewSurface); targets.forEach { destroySurface(it.egl) }; targets.clear()
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                destroySurface(pbuffer)
                camProg?.let { GLES20.glDeleteProgram(it.id) }; stillProg?.let { GLES20.glDeleteProgram(it.id) }
                EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
            }
            display = EGL14.EGL_NO_DISPLAY
            thread.quitSafely()
        }
    }

    // ------------------------------------------------------------------------------------------ GL thread

    private fun initGl() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val v = IntArray(2)
        check(EGL14.eglInitialize(display, v, 0, v, 1)) { "eglInitialize" }
        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE,
        )
        val cfgs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        check(EGL14.eglChooseConfig(display, attribs, 0, cfgs, 0, 1, n, 0) && n[0] > 0) { "eglChooseConfig" }
        config = cfgs[0]
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        pbuffer = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 16, EGL14.EGL_HEIGHT, 16, EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context)

        GLES20.glGenTextures(2, texIds, 0)
        for (id in texIds) {
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, id)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }
        camProg = Prog(buildProgram(VERTEX, FRAGMENT))
        // the same shader for a still picture: an ordinary 2D texture instead of the camera's external one
        stillProg = Prog(buildProgram(VERTEX, FRAGMENT.replace("#extension GL_OES_EGL_image_external : require", "").replace("samplerExternalOES", "sampler2D")))
        startTicking()
    }

    private fun startTicking() {
        if (ticking || released || display == EGL14.EGL_NO_DISPLAY) return
        ticking = true
        handler.post(tick)
    }

    private val tick = object : Runnable {
        override fun run() {
            if (released) return
            val start = SystemClock.uptimeMillis()
            try { frame() } catch (t: Throwable) { /* a lost surface must not kill the loop */ }
            handler.postAtTime(this, start + frameMs)
        }
    }

    private fun frame() {
        for (s in sources.values) {
            val st = s.st ?: continue
            if (s.newFrame) {
                s.newFrame = false
                try { st.updateTexImage(); st.getTransformMatrix(s.st4); if (!s.hasFrame && com.bumustudios.dualcam.BuildConfig.DEBUG) android.util.Log.d("DuovueGL", "first frame rot=${s.rotation} size=${s.size} st=${s.st4.joinToString(",") { "%.2f".format(it) }}"); s.hasFrame = true } catch (_: Throwable) { }
            }
        }
        val spec = layout
        trackLayout(spec)
        val frameTurn = turn
        val any = testPattern != null || debugTestPattern != null || sources.values.any { it.hasFrame || it.stillTex != 0 }
        photoRequest?.let { req ->
            photoRequest = null
            req.done(if (any) renderToBitmap(req.w, req.h, spec, frameTurn) else null)
        }
        if (previewSurface != EGL14.EGL_NO_SURFACE) {
            if (EGL14.eglMakeCurrent(display, previewSurface, previewSurface, context)) {
                // A landscape frame is drawn turned into the portrait preview box, upright for the phone held sideways.
                val fw = if (frameTurn == FrameTurn.NONE) previewW else previewH
                val fh = if (frameTurn == FrameTurn.NONE) previewH else previewW
                draw(spec, previewW, previewH, fw, fh, frameTurn, mirrorFront = true, Content.Composite, onScreen = true)
                EGL14.eglSwapBuffers(display, previewSurface)
            }
        }
        val clock = frameClock
        if (targets.isNotEmpty() && clock != null && any) {
            val ptsUs = clock.ptsFor(System.nanoTime())
            if (ptsUs != null) {
                for (t in targets) {
                    if (EGL14.eglMakeCurrent(display, t.egl, t.egl, context)) {
                        draw(spec, t.w, t.h, t.w, t.h, frameTurn, mirrorFront = mirrorSaved, t.content, onScreen = false)
                        EGLExt.eglPresentationTimeANDROID(display, t.egl, ptsUs * 1000L)
                        EGL14.eglSwapBuffers(display, t.egl)
                    }
                }
                onEncoderFrame?.invoke()
            }
        }
        EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context)
    }

    private fun renderToBitmap(w: Int, h: Int, spec: LayoutSpec, frameTurn: FrameTurn): Bitmap? {
        val fbo = IntArray(1); val tex = IntArray(1)
        GLES20.glGenFramebuffers(1, fbo, 0); GLES20.glGenTextures(1, tex, 0)
        try {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0])
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo[0])
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex[0], 0)
            if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) return null
            draw(spec, w, h, w, h, frameTurn, mirrorFront = mirrorSaved, Content.Composite, onScreen = false)
            val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
            val raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            raw.copyPixelsFromBuffer(buf)
            val flipped = Bitmap.createBitmap(raw, 0, 0, w, h, Matrix().apply { postScale(1f, -1f) }, false)
            if (flipped !== raw) raw.recycle()
            return flipped
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glDeleteFramebuffers(1, fbo, 0); GLES20.glDeleteTextures(1, tex, 0)
        }
    }

    private val quad = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    /**
     * Draws the frame ([fw]x[fh] logical pixels) into a [vw]x[vh] viewport. [onScreen] with a turned frame: the frame is drawn
     * turned a quarter into the portrait viewport. Encoders and photos get the frame upright ([fw] = [vw]).
     */
    private fun draw(spec: LayoutSpec, vw: Int, vh: Int, fw: Int, fh: Int, frameTurn: FrameTurn, mirrorFront: Boolean, content: Content, onScreen: Boolean) {
        if (vw <= 0 || vh <= 0) return
        GLES20.glViewport(0, 0, vw, vh)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        val pattern = testPattern ?: debugTestPattern
        val cp = camProg ?: return
        val sp = stillProg ?: return
        val slots = when (content) {
            Content.Composite -> compositeSlots(spec, fw, fh)
            is Content.Camera -> listOf(Slot(content.cam, NRect(0f, 0f, 1f, 1f), SlotShape.RECT, 0f, 0f))
        }
        val screenTurn = if (onScreen) frameTurn else FrameTurn.NONE
        val now = System.nanoTime()
        val faceList = faces.filter { it.untilNs > now }
        val coverList = covers
        for (slot in slots) {
            // simulation: the front slot reads the back camera's texture
            val srcCam = if (simulateDual) simulateSource else slot.cam
            val src = sources.getValue(srcCam)
            val still = src.stillTex != 0 && pattern == null
            if (!src.hasFrame && !still && pattern == null) continue
            val pw = slot.rect.w * fw; val ph = slot.rect.h * fh
            val mirror = slot.cam == Cam.FRONT && mirrorFront
            use(if (still) sp else cp)
            GLES20.glUniform1f(uSolid, if (pattern != null) 1f else 0f)
            if (pattern != null) GLES20.glUniform4f(uColor, ((pattern shr 16) and 0xFF) / 255f, ((pattern shr 8) and 0xFF) / 255f, (pattern and 0xFF) / 255f, 1f)
            // The SurfaceTexture transform already carries the buffer-to-upright turn for a ROTATION_0 preview (seen on the emulator:
            // rotationDegrees 90 and a transform with a 90 degree turn in it), so only the landscape frame turn is added here.
            val picture = TexMath.pictureMatrix(mirror, if (still) src.stillW else uprightW(src), if (still) src.stillH else uprightH(src), pw / ph, frameTurn)
            // a still is already upright; its first row is the top of the picture, so picture v (up) becomes 1 - v
            val m = Affine(if (still) STILL_ST else src.st4).times(Affine(picture)).m
            if (still) GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, src.stillTex)
            else GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texIds[srcCam.ordinal])
            GLES20.glUniformMatrix4fv(uTex, 1, false, m, 0)
            GLES20.glUniform2f(uSize, pw, ph)
            GLES20.glUniform1f(uRadius, slot.radiusPx)
            GLES20.glUniform3f(uBorderColor, ((slot.borderColor shr 16) and 0xFF) / 255f, ((slot.borderColor shr 8) and 0xFF) / 255f, (slot.borderColor and 0xFF) / 255f)
            if (slot.shadow) {
                // A soft shadow under the inset: the same rounded shape, grown by the shadow size, drawn first.
                val grow = 0.04f
                GLES20.glUniform1f(uBorder, 0f); GLES20.glUniform1f(uShadow, minOf(pw, ph) * grow)
                GLES20.glUniform1i(uMode, MODE_SHADOW)
                quadIn(slot, -grow, -grow, 1 + grow, 1 + grow, fw, fh, screenTurn, dy = -grow * 0.5f)
            }
            GLES20.glUniform1f(uBorder, slot.borderPx)
            GLES20.glUniform1i(uMode, MODE_CAMERA)
            quadIn(slot, 0f, 0f, 1f, 1f, fw, fh, screenTurn)
            // Privacy covers on this camera, clipped to the slot's shape; the border is not drawn again.
            GLES20.glUniform1f(uBorder, 0f)
            for (c in coverList) {
                if (c.cam != slot.cam) continue
                val r = CoverMath.rectOf(c)
                drawCover(slot, CoverMath.toSlot(r[0], r[1], r[2], r[3], picture) ?: continue, c.kind, pw, ph, fw, fh, screenTurn)
            }
            for (f in faceList) {
                if (f.cam != slot.cam) continue
                drawCover(slot, CoverMath.toSlot(f.l, f.b, f.r, f.t, picture) ?: continue, CoverKind.BLUR, pw, ph, fw, fh, screenTurn)
            }
        }
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun drawCover(slot: Slot, uv: FloatArray, kind: CoverKind, pw: Float, ph: Float, fw: Int, fh: Int, screenTurn: FrameTurn) {
        val mode = when (kind) { CoverKind.PIXELATE -> MODE_PIXELATE; CoverKind.BLUR -> MODE_BLUR; CoverKind.SOLID -> MODE_SOLID }
        GLES20.glUniform1i(uMode, mode)
        // 8 cells across the cover's short side (in slot uv): coarse enough that a face or a number plate cannot be read
        val cellPx = maxOf(8f, minOf((uv[2] - uv[0]) * pw, (uv[3] - uv[1]) * ph) / 8f)
        GLES20.glUniform2f(uCell, cellPx / pw, cellPx / ph)
        quadIn(slot, uv[0], uv[1], uv[2], uv[3], fw, fh, screenTurn)
    }

    /**
     * Draws the part (u0, v0)..(u1, v1) of [slot] (slot uv, v up; may reach outside 0..1 for the shadow), placed in the frame
     * and, for a turned frame on screen, turned into the viewport. aUv carries slot uv, so texture and shape follow the slot.
     */
    private fun quadIn(slot: Slot, u0: Float, v0: Float, u1: Float, v1: Float, fw: Int, fh: Int, screenTurn: FrameTurn, dy: Float = 0f) {
        val r = slot.rect
        fun fx(u: Float) = r.l + u * r.w
        fun fy(v: Float) = (1 - r.b) + (v + dy) * r.h   // frame v (up)
        val corners = arrayOf(floatArrayOf(fx(u0), fy(v0), u0, v0), floatArrayOf(fx(u1), fy(v0), u1, v0), floatArrayOf(fx(u0), fy(v1), u0, v1), floatArrayOf(fx(u1), fy(v1), u1, v1))
        quad.clear()
        for (c in corners) {
            val (du, dv) = when (screenTurn) {
                FrameTurn.NONE -> c[0] to c[1]
                FrameTurn.CCW -> c[1] to 1f - c[0]   // device u = frame v, device v = 1 - frame u
                FrameTurn.CW -> 1f - c[1] to c[0]    // device u = 1 - frame v, device v = frame u
            }
            quad.put(du * 2 - 1); quad.put(dv * 2 - 1); quad.put(c[2]); quad.put(c[3])
        }
        quad.position(0); GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad); GLES20.glEnableVertexAttribArray(aPos)
        quad.position(2); GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 16, quad); GLES20.glEnableVertexAttribArray(aUv)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    /**
     * The composite's slots, sliding from the previous layout over [TRANSITION_MS] when [animateLayout] is on. Computed once per
     * GL frame for the frame size, so preview, photo and video show the same step.
     */
    private fun compositeSlots(spec: LayoutSpec, fw: Int, fh: Int): List<Slot> {
        val target = LayoutMath.slots(spec, fw, fh)
        val from = fromSpec ?: return target
        val t = (SystemClock.uptimeMillis() - transitionStart).toFloat() / TRANSITION_MS
        if (!animateLayout || t >= 1f) return target
        return LayoutMath.lerpSlots(LayoutMath.slots(from, fw, fh), target, t)
    }

    /** Once per GL frame: notes a layout change (not a drag of the inset) as the start of a transition. */
    private fun trackLayout(spec: LayoutSpec) {
        val plain = spec.copy(pipOverride = null)
        val last = lastSpec
        if (last != null && last != plain && spec.pipOverride == null && animateLayout) {
            fromSpec = last
            transitionStart = SystemClock.uptimeMillis()
        }
        // While the inset is dragged nothing animates, and the drop into a corner is not a transition either.
        lastSpec = if (spec.pipOverride == null) plain else null
    }

    /** Size of the camera image after the SurfaceTexture transform: a quarter turn in the transform swaps width and height. */
    private fun quarter(src: Source) = Math.abs(src.st4[0]) < 0.5f
    private fun uprightW(src: Source) = if (quarter(src)) src.size.height else src.size.width
    private fun uprightH(src: Source) = if (quarter(src)) src.size.width else src.size.height

    private fun destroySurface(s: EGLSurface) {
        if (s != EGL14.EGL_NO_SURFACE && display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context)
            EGL14.eglDestroySurface(display, s)
        }
    }

    private fun buildProgram(vs: String, fs: String): Int {
        fun compile(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src); GLES20.glCompileShader(s)
            val ok = IntArray(1); GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "shader: " + GLES20.glGetShaderInfoLog(s) }
            return s
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, compile(GLES20.GL_VERTEX_SHADER, vs))
        GLES20.glAttachShader(p, compile(GLES20.GL_FRAGMENT_SHADER, fs))
        GLES20.glLinkProgram(p)
        val ok = IntArray(1); GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "link: " + GLES20.glGetProgramInfoLog(p) }
        return p
    }

    companion object {
        private const val EGL_RECORDABLE_ANDROID = 0x3142
        /** Instrumented tests only (debug builds): a solid colour instead of the cameras, in every compositor. */
        @Volatile var debugTestPattern: Int? = null
        /** Instrumented tests only: every watchdog sees a camera that delivers nothing, as when the camera is taken away. */
        @Volatile var debugNoFrames = false
        /** Debug builds only: the newest compositor, so that the store pictures can show a sample photograph in a window. */
        @Volatile var debugLast: GlCompositor? = null
        private const val TRANSITION_MS = 300L
        /** Column-major: s = u, t = 1 - v. */
        private val STILL_ST = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f)
        private const val MODE_CAMERA = 0
        private const val MODE_PIXELATE = 1
        private const val MODE_BLUR = 2
        private const val MODE_SOLID = 3
        private const val MODE_SHADOW = 4
        private const val FRAME_MS = 33L

        private const val VERTEX = """
            attribute vec2 aPos;
            attribute vec2 aUv;
            uniform vec2 uSize;
            varying vec2 vUv;
            varying vec2 vLocal;
            void main() {
                gl_Position = vec4(aPos, 0.0, 1.0);
                vUv = aUv;
                vLocal = (aUv - 0.5) * uSize;
            }
        """
        // aUv / vUv is the point in the slot (u right, v up); uTex takes it to the camera texture. vLocal is the same point in
        // slot pixels from the centre, for the rounded or round shape (signed distance) and the border.
        private const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision highp float;
            uniform samplerExternalOES uSampler;
            uniform mat4 uTex;
            uniform vec2 uSize;
            uniform float uRadius;
            uniform float uBorder;
            uniform vec3 uBorderColor;
            uniform float uSolid;
            uniform vec4 uColor;
            uniform int uMode;
            uniform vec2 uCell;
            uniform float uShadow;
            varying vec2 vUv;
            varying vec2 vLocal;
            vec3 cam(vec2 uv) {
                vec3 c = texture2D(uSampler, (uTex * vec4(uv, 0.0, 1.0)).xy).rgb;
                return mix(c, uColor.rgb, uSolid);
            }
            void main() {
                vec2 q = abs(vLocal) - uSize * 0.5 + vec2(uRadius);
                float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - uRadius;
                if (uMode == 4) {
                    float a = 0.45 * (1.0 - smoothstep(-uShadow, uShadow, d));
                    gl_FragColor = vec4(0.0, 0.0, 0.0, a);
                    return;
                }
                float alpha = 1.0 - smoothstep(-0.75, 0.75, d);
                vec3 col;
                if (uMode == 1) {
                    col = cam((floor(vUv / uCell) + 0.5) * uCell);
                } else if (uMode == 2) {
                    vec3 acc = vec3(0.0);
                    for (int i = -2; i <= 2; i++) {
                        for (int j = -2; j <= 2; j++) {
                            acc += cam(vUv + vec2(float(i), float(j)) * uCell * 0.9);
                        }
                    }
                    col = acc / 25.0;
                } else if (uMode == 3) {
                    col = vec3(0.07, 0.07, 0.08);
                } else {
                    col = cam(vUv);
                }
                if (uBorder > 0.0) {
                    float inner = 1.0 - smoothstep(-0.75, 0.75, d + uBorder);
                    col = mix(uBorderColor, col, inner);
                }
                gl_FragColor = vec4(col, alpha);
            }
        """
    }
}
