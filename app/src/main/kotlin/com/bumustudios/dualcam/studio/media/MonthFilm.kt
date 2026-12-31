package com.bumustudios.dualcam.studio.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Build
import com.bumustudios.dualcam.camera.MediaSaver
import com.bumustudios.dualcam.data.Days
import com.bumustudios.dualcam.studio.gl.EglCore
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The film of a month: the month's pictures, one a day, each for a moment and faded into the next, as one MP4 in
 * Movies/Duovue. Made on the phone, with no sound and nothing added. A small frame (720 x 1280) and 30 pictures a second
 * keep it quick and cool on a modest phone: fifteen pictures are a 23 second film and a few megabytes.
 *
 * [run] blocks; call it from a background thread. [cancel] from any thread stops it and deletes the partial file.
 */
class MonthFilm(private val context: Context, private val pictures: List<Uri>) {
    private val cancelled = AtomicBoolean(false)
    fun cancel() = cancelled.set(true)

    fun run(onProgress: (Float) -> Unit = {}): Uri {
        require(pictures.size >= Days.FILM_MIN) { "a film needs ${Days.FILM_MIN} pictures" }
        var egl: EglCore? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var started = false
        var ok = false
        val output = MediaSaver.openVideo(context, suffix = "_film") ?: throw IOException("output")
        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, W, H).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder = enc
            enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val input = enc.createInputSurface()
            enc.start()
            val mux = if (output.pfd != null && Build.VERSION.SDK_INT >= 26) MediaMuxer(output.pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            else MediaMuxer(output.path!!, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux
            var track = -1
            val info = MediaCodec.BufferInfo()
            fun drain(end: Boolean) {
                if (end) enc.signalEndOfInputStream()
                while (true) {
                    val i = enc.dequeueOutputBuffer(info, if (end) 10_000 else 0)
                    when {
                        i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = mux.addTrack(enc.outputFormat); mux.start(); started = true }
                        i >= 0 -> {
                            val buf = enc.getOutputBuffer(i)
                            if (buf != null && info.size > 0 && started && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) mux.writeSampleData(track, buf, info)
                            enc.releaseOutputBuffer(i, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                        }
                        i == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!end) return
                    }
                }
            }

            val core = EglCore(); egl = core
            val window = core.windowSurface(input)
            core.makeCurrent(window)
            val program = program()
            GLES20.glUseProgram(program)
            val aPos = GLES20.glGetAttribLocation(program, "aPos"); val aUv = GLES20.glGetAttribLocation(program, "aUv")
            val uAlpha = GLES20.glGetUniformLocation(program, "uAlpha")
            GLES20.glViewport(0, 0, W, H)
            GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            val quad = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

            /** The picture as a texture and the half sizes of its rectangle on the frame: fitted inside, never cut. */
            class Pic(val tex: Int, val hw: Float, val hh: Float)
            fun load(uri: Uri): Pic? {
                val bmp = decode(uri) ?: return null
                val t = IntArray(1); GLES20.glGenTextures(1, t, 0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
                for (p in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, p, GLES20.GL_LINEAR)
                for (p in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, p, GLES20.GL_CLAMP_TO_EDGE)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
                val (hw, hh) = fit(bmp.width, bmp.height, W, H)
                bmp.recycle()
                return Pic(t[0], hw, hh)
            }
            fun draw(p: Pic, alpha: Float) {
                quad.clear()
                // x, y, u, v: the bitmap's first row is the top of the picture
                quad.put(floatArrayOf(-p.hw, -p.hh, 0f, 1f, p.hw, -p.hh, 1f, 1f, -p.hw, p.hh, 0f, 0f, p.hw, p.hh, 1f, 0f))
                quad.position(0); GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad); GLES20.glEnableVertexAttribArray(aPos)
                quad.position(2); GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 16, quad); GLES20.glEnableVertexAttribArray(aUv)
                GLES20.glUniform1f(uAlpha, alpha)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, p.tex)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            }

            val perPicture = (Days.FILM_PICTURE_MS * FPS / 1000).toInt()
            val fade = (Days.FILM_FADE_MS * FPS / 1000).toInt()
            var frame = 0L
            var previous: Pic? = null
            for ((n, uri) in pictures.withIndex()) {
                if (cancelled.get()) throw IOException("cancelled")
                val pic = load(uri) ?: continue
                for (f in 0 until perPicture) {
                    GLES20.glClearColor(0.043f, 0.051f, 0.063f, 1f)
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                    val prev = previous
                    if (prev != null && f < fade) { draw(prev, 1f); draw(pic, (f + 1f) / (fade + 1f)) } else draw(pic, 1f)
                    core.presentationTime(window, frame * 1_000_000_000L / FPS)
                    core.swap(window)
                    frame++
                    drain(false)
                }
                previous?.let { GLES20.glDeleteTextures(1, intArrayOf(it.tex), 0) }
                previous = pic
                onProgress((n + 1f) / pictures.size)
            }
            if (frame == 0L) throw IOException("no picture could be read")
            drain(true)
            core.destroy(window)
            ok = true
        } finally {
            runCatching { encoder?.stop() }; runCatching { encoder?.release() }
            runCatching { if (started) muxer?.stop() }; runCatching { muxer?.release() }
            runCatching { egl?.release() }
        }
        return output.finish(ok) ?: throw IOException("the film could not be saved")
    }

    private fun decode(uri: Uri): Bitmap? = runCatching {
        val cr = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= W && bounds.outHeight / (sample * 2) >= H / 2) sample *= 2
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    }.getOrNull()

    private fun program(): Int {
        fun compile(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type); GLES20.glShaderSource(s, src); GLES20.glCompileShader(s)
            val ok = IntArray(1); GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "shader: " + GLES20.glGetShaderInfoLog(s) }
            return s
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, compile(GLES20.GL_VERTEX_SHADER, "attribute vec2 aPos; attribute vec2 aUv; varying vec2 vUv; void main() { gl_Position = vec4(aPos, 0.0, 1.0); vUv = aUv; }"))
        GLES20.glAttachShader(p, compile(GLES20.GL_FRAGMENT_SHADER, "precision mediump float; uniform sampler2D uTex; uniform float uAlpha; varying vec2 vUv; void main() { gl_FragColor = vec4(texture2D(uTex, vUv).rgb, uAlpha); }"))
        GLES20.glLinkProgram(p)
        return p
    }

    companion object {
        const val W = 720
        const val H = 1280
        const val FPS = 30

        /** Half width and half height (in clip space, 0..1) of a [pw] x [ph] picture fitted inside a [fw] x [fh] frame. */
        fun fit(pw: Int, ph: Int, fw: Int, fh: Int): Pair<Float, Float> {
            val pictureAspect = pw.toFloat() / ph; val frameAspect = fw.toFloat() / fh
            return if (pictureAspect > frameAspect) 1f to frameAspect / pictureAspect else pictureAspect / frameAspect to 1f
        }
    }
}
