package com.bumustudios.dualcam.studio.gl

import android.opengl.GLES11Ext
import android.opengl.GLES20
import com.bumustudios.dualcam.camera.Cam
import com.bumustudios.dualcam.camera.TexMath
import com.bumustudios.dualcam.studio.DrawSlot
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** An external texture with its SurfaceTexture transform and the picture size once that transform is applied. */
class Tex(val id: Int, val st4: FloatArray, val uprightW: Int, val uprightH: Int, val mirror: Boolean)

/**
 * Draws [DrawSlot]s from external textures: the same rounded-rectangle shader, white border and centre crop as the camera
 * compositor (`GlCompositor`), plus a per-slot alpha for Studio's smooth layout changes. Must be used on one GL thread.
 */
class SlotRenderer {
    private val program = buildProgram(VERTEX, FRAGMENT)
    private val aPos = GLES20.glGetAttribLocation(program, "aPos")
    private val aUv = GLES20.glGetAttribLocation(program, "aUv")
    private val uTex = GLES20.glGetUniformLocation(program, "uTex")
    private val uSize = GLES20.glGetUniformLocation(program, "uSize")
    private val uRadius = GLES20.glGetUniformLocation(program, "uRadius")
    private val uBorder = GLES20.glGetUniformLocation(program, "uBorder")
    private val uAlpha = GLES20.glGetUniformLocation(program, "uAlpha")
    private val uBorderColor = GLES20.glGetUniformLocation(program, "uBorderColor")
    private val uShadow = GLES20.glGetUniformLocation(program, "uShadow")
    private val uSampler = GLES20.glGetUniformLocation(program, "uSampler")
    private val quad = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    /** Clears a [w]x[h] viewport to black and draws [slots] in order; a slot whose camera has no texture is left out. */
    fun draw(slots: List<DrawSlot>, w: Int, h: Int, texFor: (Cam) -> Tex?) {
        if (w <= 0 || h <= 0) return
        GLES20.glViewport(0, 0, w, h)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glUniform1i(uSampler, 0)
        for (slot in slots) {
            if (slot.alpha <= 0.001f) continue
            val tex = texFor(slot.cam) ?: continue
            val pw = slot.rect.w * w; val ph = slot.rect.h * h
            if (pw < 1f || ph < 1f) continue
            val m = TexMath.slotMatrix(tex.st4, tex.mirror, tex.uprightW, tex.uprightH, pw / ph)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex.id)
            GLES20.glUniformMatrix4fv(uTex, 1, false, m, 0)
            GLES20.glUniform2f(uSize, pw, ph)
            GLES20.glUniform1f(uRadius, slot.radiusPx.coerceAtMost(minOf(pw, ph) / 2f))
            GLES20.glUniform1f(uAlpha, slot.alpha)
            val c = slot.borderColor
            GLES20.glUniform3f(uBorderColor, ((c shr 16) and 0xFF) / 255f, ((c shr 8) and 0xFF) / 255f, (c and 0xFF) / 255f)
            if (slot.shadow) {
                // A soft shadow under the inset, as GlCompositor draws it: the same shape grown by 4 %, a little lower.
                val grow = SHADOW_GROW
                GLES20.glUniform1f(uBorder, 0f); GLES20.glUniform1f(uShadow, minOf(pw, ph) * grow)
                quad(slot, -grow, -grow, 1 + grow, 1 + grow, dy = -grow * 0.5f)
            }
            GLES20.glUniform1f(uShadow, 0f)
            GLES20.glUniform1f(uBorder, slot.borderPx)
            quad(slot, 0f, 0f, 1f, 1f)
        }
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    /** Draws the part (u0, v0)..(u1, v1) of [slot] (slot uv, v up; outside 0..1 for the shadow). */
    private fun quad(slot: DrawSlot, u0: Float, v0: Float, u1: Float, v1: Float, dy: Float = 0f) {
        val r = slot.rect
        fun x(u: Float) = (r.l + u * r.w) * 2 - 1
        fun y(v: Float) = ((1 - r.b) + (v + dy) * r.h) * 2 - 1   // rect is y-down, NDC is y-up
        quad.clear()
        quad.put(floatArrayOf(x(u0), y(v0), u0, v0, x(u1), y(v0), u1, v0, x(u0), y(v1), u0, v1, x(u1), y(v1), u1, v1)).position(0)
        quad.position(0); GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad); GLES20.glEnableVertexAttribArray(aPos)
        quad.position(2); GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 16, quad); GLES20.glEnableVertexAttribArray(aUv)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    fun release() { GLES20.glDeleteProgram(program) }

    companion object {
        private const val SHADOW_GROW = 0.04f

        /** Size of a picture after its SurfaceTexture transform: a quarter turn in the transform swaps width and height. */
        fun upright(st4: FloatArray, w: Int, h: Int): Pair<Int, Int> = if (Math.abs(st4[0]) < 0.5f) h to w else w to h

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

        private const val VERTEX = """
            attribute vec2 aPos;
            attribute vec2 aUv;
            uniform mat4 uTex;
            uniform vec2 uSize;
            varying vec2 vTex;
            varying vec2 vLocal;
            void main() {
                gl_Position = vec4(aPos, 0.0, 1.0);
                vTex = (uTex * vec4(aUv, 0.0, 1.0)).xy;
                vLocal = (aUv - 0.5) * uSize;
            }
        """
        private const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision highp float;
            uniform samplerExternalOES uSampler;
            uniform vec2 uSize;
            uniform float uRadius;
            uniform float uBorder;
            uniform float uAlpha;
            uniform vec3 uBorderColor;
            uniform float uShadow;
            varying vec2 vTex;
            varying vec2 vLocal;
            void main() {
                vec2 q = abs(vLocal) - uSize * 0.5 + vec2(uRadius);
                float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - uRadius;
                if (uShadow > 0.0) {
                    gl_FragColor = vec4(0.0, 0.0, 0.0, 0.45 * (1.0 - smoothstep(-uShadow, uShadow, d)) * uAlpha);
                    return;
                }
                float alpha = 1.0 - smoothstep(-0.75, 0.75, d);
                vec3 col = texture2D(uSampler, vTex).rgb;
                if (uBorder > 0.0) {
                    float inner = 1.0 - smoothstep(-0.75, 0.75, d + uBorder);
                    col = mix(uBorderColor, col, inner);
                }
                gl_FragColor = vec4(col, alpha * uAlpha);
            }
        """
    }
}
