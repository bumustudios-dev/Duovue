package com.bumustudios.dualcam.camera

import kotlin.math.min

/** Which physical camera. */
enum class Cam { BACK, FRONT }

/** SINGLE shows only the main camera, full frame; swap picks which one. */
enum class LayoutMode { PIP, SPLIT_VERTICAL, SPLIT_HORIZONTAL, SINGLE }

/** The shape of the saved frame. LANDSCAPE is filmed with the phone held sideways; the UI itself stays portrait. */
enum class OutputAspect(val w: Int, val h: Int) {
    PORTRAIT(9, 16), LANDSCAPE(16, 9), SQUARE(1, 1), FOUR_FIVE(4, 5);
    /** Width / height of the saved frame. */
    val ratio: Float get() = w.toFloat() / h
    /** 1:1 and 4:5 are Pro (PRO-PLAN.md 2, extras). */
    val isPro: Boolean get() = this == SQUARE || this == FOUR_FIVE
    /** The on-screen preview box: a landscape frame is shown turned, so its box is 9:16 as well. */
    val boxRatio: Float get() = if (this == LANDSCAPE) 9f / 16f else ratio
}

/** The border and shadow of an inset (Pro "frame styles"; the free default is a thin white border). */
data class FrameStyle(
    /** Border width as a fraction of the frame's short side: 0 = none. */
    val border: Float = LayoutMath.BORDER_FRACTION,
    /** ARGB. */
    val color: Int = 0xFFFFFFFF.toInt(),
    val shadow: Boolean = false,
) {
    val isDefault: Boolean get() = this == FrameStyle()
    companion object {
        val NONE = FrameStyle(border = 0f)
        val THICK = FrameStyle(border = LayoutMath.BORDER_FRACTION * 3)
        val BLACK = FrameStyle(color = 0xFF000000.toInt())
        val SHADOW = FrameStyle(border = 0f, shadow = true)
        val LIME = FrameStyle(border = LayoutMath.BORDER_FRACTION * 2, color = 0xFFC6F36B.toInt())
        val ALL = listOf(FrameStyle(), NONE, THICK, BLACK, LIME, SHADOW)
    }
}

/**
 * How the saved frame is turned against the phone's portrait screen. NONE for portrait output. For landscape output, CW is
 * the phone turned clockwise (its top to the right, OrientationEventListener ~90) and CCW counter-clockwise (~270).
 */
enum class FrameTurn { NONE, CW, CCW;
    companion object {
        /** The turn for a landscape frame from an OrientationEventListener angle; [fallback] while the phone is upright or flat. */
        fun fromOrientation(degrees: Int, fallback: FrameTurn): FrameTurn = when {
            degrees < 0 -> fallback
            degrees in 45..134 -> CW
            degrees in 225..314 -> CCW
            else -> fallback
        }
    }
}

enum class PipShape { ROUNDED, CIRCLE }

enum class Corner { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

/** Rectangle in output space: 0..1 on both axes, y grows downwards. */
data class NRect(val l: Float, val t: Float, val r: Float, val b: Float) {
    val w get() = r - l
    val h get() = b - t
    fun contains(x: Float, y: Float) = x in l..r && y in t..b
}

enum class SlotShape { RECT, ROUNDED, CIRCLE }

/** One camera drawn into [rect]. [radiusPx] and [borderPx] are in pixels of the output frame. */
data class Slot(val cam: Cam, val rect: NRect, val shape: SlotShape, val radiusPx: Float, val borderPx: Float, val borderColor: Int = 0xFFFFFFFF.toInt(), val shadow: Boolean = false)

/** Everything that decides how the two cameras are arranged. [pipOverride] is the top-left of the inset while it is being dragged. */
data class LayoutSpec(
    val mode: LayoutMode = LayoutMode.PIP,
    val swapped: Boolean = false,
    val pipCorner: Corner = Corner.TOP_RIGHT,
    val pipFraction: Float = 0.32f,
    val pipShape: PipShape = PipShape.ROUNDED,
    val pipOverride: Pair<Float, Float>? = null,
    val style: FrameStyle = FrameStyle(),
)

object LayoutMath {
    /** The portrait frame, and the on-screen preview box in every mode (a landscape frame is shown turned inside it). */
    const val OUT_ASPECT = 9f / 16f
    const val PIP_MARGIN = 0.04f          // of the frame width
    const val PIP_MIN = 0.2f
    const val PIP_MAX = 0.55f
    const val PIP_RECT_ASPECT = 3f / 4f   // width / height of the rounded inset
    const val BORDER_FRACTION = 0.006f    // of the frame width

    /**
     * The inset size as a fraction of the frame, for an output of [outW] x [outH] pixels. [fraction] is of the frame's short
     * side, so a landscape frame gets the same inset as a portrait one.
     */
    fun pipSize(fraction: Float, shape: PipShape, outW: Int, outH: Int): Pair<Float, Float> {
        val wPx = fraction * min(outW, outH)
        val hPx = if (shape == PipShape.CIRCLE) wPx else wPx / PIP_RECT_ASPECT
        return wPx / outW to hPx / outH
    }

    /** Top-left of the inset when it sits in [corner]. */
    fun pipTopLeft(corner: Corner, w: Float, h: Float, outW: Int, outH: Int): Pair<Float, Float> {
        val short = min(outW, outH).toFloat()
        val mx = PIP_MARGIN * short / outW
        val my = PIP_MARGIN * short / outH
        // Portrait: leave room under the top bar and above the shutter row, which float over the frame. A landscape frame is
        // filmed sideways, where those controls sit along the frame's short edges, so plain margins are enough.
        val tall = outH.toFloat() / outW > 1.5f
        val top = if (tall) 0.06f else 0f
        val bottom = if (tall) 0.16f else 0f
        val x = if (corner == Corner.TOP_LEFT || corner == Corner.BOTTOM_LEFT) mx else 1f - mx - w
        val y = if (corner == Corner.TOP_LEFT || corner == Corner.TOP_RIGHT) my + top else 1f - my - h - bottom
        return x to y
    }

    /** The corner whose inset is nearest to a drag that ended with its top-left at ([x], [y]). */
    fun snapCorner(x: Float, y: Float, w: Float, h: Float): Corner {
        val cx = x + w / 2
        val cy = y + h / 2
        return when {
            cx < 0.5f && cy < 0.5f -> Corner.TOP_LEFT
            cx >= 0.5f && cy < 0.5f -> Corner.TOP_RIGHT
            cx < 0.5f -> Corner.BOTTOM_LEFT
            else -> Corner.BOTTOM_RIGHT
        }
    }

    fun clampPipFraction(f: Float) = f.coerceIn(PIP_MIN, PIP_MAX)

    /** Slots in draw order (background first). */
    fun slots(spec: LayoutSpec, outW: Int, outH: Int): List<Slot> {
        val big = if (spec.swapped) Cam.FRONT else Cam.BACK
        val small = if (spec.swapped) Cam.BACK else Cam.FRONT
        return when (spec.mode) {
            LayoutMode.SPLIT_VERTICAL -> listOf(
                Slot(big, NRect(0f, 0f, 1f, 0.5f), SlotShape.RECT, 0f, 0f),
                Slot(small, NRect(0f, 0.5f, 1f, 1f), SlotShape.RECT, 0f, 0f),
            )
            LayoutMode.SPLIT_HORIZONTAL -> listOf(
                Slot(big, NRect(0f, 0f, 0.5f, 1f), SlotShape.RECT, 0f, 0f),
                Slot(small, NRect(0.5f, 0f, 1f, 1f), SlotShape.RECT, 0f, 0f),
            )
            LayoutMode.SINGLE -> listOf(Slot(big, NRect(0f, 0f, 1f, 1f), SlotShape.RECT, 0f, 0f))
            LayoutMode.PIP -> {
                val (w, h) = pipSize(spec.pipFraction, spec.pipShape, outW, outH)
                val (x, y) = spec.pipOverride ?: pipTopLeft(spec.pipCorner, w, h, outW, outH)
                val rect = NRect(x, y, x + w, y + h)
                val radius = if (spec.pipShape == PipShape.CIRCLE) min(w * outW, h * outH) / 2f else 0.14f * w * outW
                val shape = if (spec.pipShape == PipShape.CIRCLE) SlotShape.CIRCLE else SlotShape.ROUNDED
                listOf(
                    Slot(big, NRect(0f, 0f, 1f, 1f), SlotShape.RECT, 0f, 0f),
                    Slot(small, rect, shape, radius, spec.style.border * min(outW, outH), spec.style.color, spec.style.shadow),
                )
            }
        }
    }

    /**
     * Slots part way ([t] 0..1, eased) from [from] to [to], matched by camera, for the animated layout change (Pro). A camera
     * that is in only one of the two lists fades by keeping its rect.
     */
    fun lerpSlots(from: List<Slot>, to: List<Slot>, t: Float): List<Slot> {
        val e = t * t * (3 - 2 * t)
        fun l(a: Float, b: Float) = a + (b - a) * e
        return to.map { target ->
            val src = from.firstOrNull { it.cam == target.cam } ?: return@map target
            target.copy(
                rect = NRect(l(src.rect.l, target.rect.l), l(src.rect.t, target.rect.t), l(src.rect.r, target.rect.r), l(src.rect.b, target.rect.b)),
                radiusPx = l(src.radiusPx, target.radiusPx),
                borderPx = l(src.borderPx, target.borderPx),
            )
        }.sortedBy { s -> if (s.rect.w >= 0.999f && s.rect.h >= 0.999f) 0 else 1 }
    }

    /** The camera seen at a point of the frame (normalised, y down): the topmost slot that contains it. */
    fun camAt(spec: LayoutSpec, x: Float, y: Float, outW: Int, outH: Int): Slot? =
        slots(spec, outW, outH).lastOrNull { it.rect.contains(x, y) }

    /**
     * A point of the on-screen preview box (normalised, y down) as a point of the saved frame, for a frame turned by [turn].
     * The preview shows a landscape frame turned a quarter so that it is upright while the phone is held sideways.
     */
    fun screenToFrame(x: Float, y: Float, turn: FrameTurn): Pair<Float, Float> = when (turn) {
        FrameTurn.NONE -> x to y
        FrameTurn.CCW -> y to 1f - x
        FrameTurn.CW -> 1f - y to x
    }

    /** A movement on screen (normalised) as a movement in the frame. */
    fun screenDeltaToFrame(dx: Float, dy: Float, turn: FrameTurn): Pair<Float, Float> = when (turn) {
        FrameTurn.NONE -> dx to dy
        FrameTurn.CCW -> dy to -dx
        FrameTurn.CW -> -dy to dx
    }

    /** Is the point (normalised, y down) inside the inset of a PIP layout? */
    fun pipHit(spec: LayoutSpec, x: Float, y: Float, outW: Int, outH: Int): Boolean {
        if (spec.mode != LayoutMode.PIP) return false
        return slots(spec, outW, outH).last().rect.contains(x, y)
    }
}

/** A column-major 4x4 affine transform, enough for texture coordinates (u, v, 0, 1). */
class Affine(val m: FloatArray = identity()) {
    fun apply(u: Float, v: Float): Pair<Float, Float> =
        (m[0] * u + m[4] * v + m[12]) to (m[1] * u + m[5] * v + m[13])

    /** this * other: other is applied first. */
    /** Inverse of the 2D part (u, v); the transforms used here are always invertible. */
    fun inverse2d(): Affine {
        val a = m[0]; val b = m[4]; val c = m[12]; val d = m[1]; val e = m[5]; val f = m[13]
        val det = a * e - b * d
        val r = identity()
        r[0] = e / det; r[4] = -b / det; r[1] = -d / det; r[5] = a / det
        r[12] = (b * f - e * c) / det; r[13] = (d * c - a * f) / det
        return Affine(r)
    }

    fun times(o: Affine): Affine {
        val r = FloatArray(16)
        for (c in 0 until 4) for (rI in 0 until 4) {
            var s = 0f
            for (k in 0 until 4) s += m[k * 4 + rI] * o.m[c * 4 + k]
            r[c * 4 + rI] = s
        }
        return Affine(r)
    }

    companion object {
        fun identity() = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
        /** u' = a*u + c, v' = d*v + f */
        fun scaleTranslate(a: Float, c: Float, d: Float, f: Float): Affine {
            val m = identity(); m[0] = a; m[12] = c; m[5] = d; m[13] = f; return Affine(m)
        }
    }
}

object TexMath {
    /**
     * Matrix taking a point (u, v) of a slot (u right, v up, 0..1) to a texture coordinate of the camera's external texture.
     *
     * Steps, applied in this order to the slot point: centre-crop the upright image to the slot's aspect, mirror, then the
     * SurfaceTexture transform ([stMatrix], 16 floats), which already turns the sensor buffer upright for a ROTATION_0 preview.
     *
     * [upW]x[upH] is the camera image size after that transform; [slotAspect] is slot width / slot height in pixels.
     */
    /**
     * For a frame turned by [turn]: the camera picture, upright for the portrait phone, is turned a quarter so that it
     * is upright in a landscape frame filmed sideways. Order, applied to the slot point: crop (in the turned picture), mirror
     * (in the frame, so a mirrored front camera stays a left-right mirror), turn, then the SurfaceTexture transform.
     */
    fun slotMatrix(stMatrix: FloatArray, mirror: Boolean, upW: Int, upH: Int, slotAspect: Float, turn: FrameTurn = FrameTurn.NONE): FloatArray =
        Affine(stMatrix.copyOf()).times(Affine(pictureMatrix(mirror, upW, upH, slotAspect, turn))).m

    /**
     * Slot point (u right, v up) to a point of the upright camera picture (u right, v up, 0..1): crop, mirror and turn, without
     * the SurfaceTexture transform. Privacy covers live in picture space, so they stay on the scene when the layout changes.
     */
    fun pictureMatrix(mirror: Boolean, upW: Int, upH: Int, slotAspect: Float, turn: FrameTurn = FrameTurn.NONE): FloatArray {
        val quarter = turn != FrameTurn.NONE
        val srcAspect = if (quarter) upH.toFloat() / upW else upW.toFloat() / upH
        val sx: Float; val sy: Float
        if (srcAspect > slotAspect) { sx = slotAspect / srcAspect; sy = 1f } else { sx = 1f; sy = srcAspect / slotAspect }
        val crop = Affine.scaleTranslate(sx, (1f - sx) / 2f, sy, (1f - sy) / 2f)
        val mirrorA = if (mirror) Affine.scaleTranslate(-1f, 1f, 1f, 0f) else Affine()
        // Slot coordinates are v-up. CW (phone top to the right): picture u = 1 - v, v = u. CCW: picture u = v, v = 1 - u.
        val turnA = when (turn) {
            FrameTurn.NONE -> Affine()
            FrameTurn.CW -> Affine(floatArrayOf(0f, 1f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 0f, 0f, 1f))
            FrameTurn.CCW -> Affine(floatArrayOf(0f, -1f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f))
        }
        return turnA.times(mirrorA).times(crop).m
    }
}
