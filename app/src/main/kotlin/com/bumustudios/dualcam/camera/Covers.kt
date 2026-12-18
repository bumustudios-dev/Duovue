package com.bumustudios.dualcam.camera

import kotlin.math.max
import kotlin.math.min

enum class CoverKind { PIXELATE, BLUR, SOLID }

/**
 * A privacy cover (Pro) on one camera's picture. Centre and size are in picture space: the upright camera picture, u right,
 * v up, 0..1. Kept there (not in frame space) so a cover stays on the same part of the scene when the layout changes, and is
 * drawn by the compositor into preview, photo, video and the separate camera files alike.
 */
data class Cover(val id: Long, val cam: Cam, val cu: Float, val cv: Float, val w: Float, val h: Float, val kind: CoverKind)

/** A face the camera reported, as a rect in picture space, kept on screen until [untilNs]. */
data class FaceCover(val cam: Cam, val l: Float, val b: Float, val r: Float, val t: Float, val untilNs: Long)

object CoverMath {
    const val MAX_COVERS = 6
    const val DEFAULT_SIZE = 0.22f
    const val MIN_SIZE = 0.06f
    const val MAX_SIZE = 0.9f
    /** Faces get this much extra on each side, and stay covered this long after the camera last reported them. */
    const val FACE_MARGIN = 0.25f
    const val FACE_HOLD_NS = 500_000_000L

    /**
     * The part of a picture-space rect ([l], [b], [r], [t], v up) visible in a slot whose picture matrix is [pictureMatrix], as
     * slot uv (u0, v0, u1, v1), clipped to the slot; null when it is outside. The matrix is crop, mirror and a quarter turn at
     * most, so the image of a rect is a rect.
     */
    fun toSlot(l: Float, b: Float, r: Float, t: Float, pictureMatrix: FloatArray): FloatArray? {
        val inv = Affine(pictureMatrix).inverse2d()
        val (x0, y0) = inv.apply(l, b); val (x1, y1) = inv.apply(r, t)
        val u0 = max(0f, min(x0, x1)); val u1 = min(1f, max(x0, x1))
        val v0 = max(0f, min(y0, y1)); val v1 = min(1f, max(y0, y1))
        if (u1 - u0 <= 1e-4f || v1 - v0 <= 1e-4f) return null
        return floatArrayOf(u0, v0, u1, v1)
    }

    fun rectOf(c: Cover): FloatArray = floatArrayOf(c.cu - c.w / 2, c.cv - c.h / 2, c.cu + c.w / 2, c.cv + c.h / 2)

    /**
     * A face rect from Camera2 (active-array pixels) into picture space. [crop] is the result's crop region (l, t, r, b), the
     * stream is [streamW]x[streamH] (sensor orientation) and is centre-cropped from it; [st] is the SurfaceTexture transform that
     * maps picture space to buffer texture coordinates (s right, t down the buffer). Adds [FACE_MARGIN] on each side.
     */
    fun faceToPicture(faceL: Int, faceT: Int, faceR: Int, faceB: Int, crop: IntArray, streamW: Int, streamH: Int, st: FloatArray): FloatArray {
        val cw = (crop[2] - crop[0]).toFloat(); val ch = (crop[3] - crop[1]).toFloat()
        val streamA = streamW.toFloat() / streamH
        // the stream is the centre of the crop region at the stream's aspect
        val (vw, vh) = if (cw / ch > streamA) (ch * streamA) to ch else cw to (cw / streamA)
        val vx = crop[0] + (cw - vw) / 2f; val vy = crop[1] + (ch - vh) / 2f
        val mx = (faceR - faceL) * FACE_MARGIN; val my = (faceB - faceT) * FACE_MARGIN
        val s0 = (faceL - mx - vx) / vw; val s1 = (faceR + mx - vx) / vw
        val t0 = (faceT - my - vy) / vh; val t1 = (faceB + my - vy) / vh
        val inv = Affine(st).inverse2d()
        val (a, b) = inv.apply(s0, t0); val (c, d) = inv.apply(s1, t1)
        return floatArrayOf(min(a, c), min(b, d), max(a, c), max(b, d))
    }
}
