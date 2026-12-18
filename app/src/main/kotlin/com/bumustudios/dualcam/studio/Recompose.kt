package com.bumustudios.dualcam.studio

import com.bumustudios.dualcam.camera.Cam
import com.bumustudios.dualcam.camera.LayoutMath
import com.bumustudios.dualcam.camera.LayoutSpec
import com.bumustudios.dualcam.camera.NRect
import com.bumustudios.dualcam.camera.Slot

/** How a layout change joins the previous one. */
enum class Transition { CUT, SMOOTH }

/** From [startUs] (source time) on, the video is laid out as [layout]. [transition] is how it arrives (unused for the first). */
data class Segment(val startUs: Long, val layout: LayoutSpec, val transition: Transition = Transition.SMOOTH)

/**
 * One picture to draw: [cam]'s video into [rect], faded by [alpha]. Radius and border are in output pixels; [borderColor]
 * (ARGB) and [shadow] are the inset's frame style, as the camera compositor draws them.
 */
data class DrawSlot(
    val cam: Cam, val rect: NRect, val radiusPx: Float, val borderPx: Float, val alpha: Float = 1f,
    val borderColor: Int = 0xFFFFFFFF.toInt(), val shadow: Boolean = false,
)

/**
 * The layout plan of a Studio edit: up to [MAX_CUTS] change points, each with its own layout, joined by a cut or a
 * [TRANSITION_US] smooth move. Pure and immutable, so the preview and the export draw exactly the same frames.
 */
object Recompose {
    const val MAX_CUTS = 10
    const val TRANSITION_US = 300_000L
    /** Change points closer than this are refused: a transition needs room, and a flicker is never meant. */
    const val MIN_GAP_US = 500_000L

    fun single(layout: LayoutSpec) = listOf(Segment(0L, layout, Transition.CUT))

    /** Index of the segment in force at [t]. */
    fun indexAt(segments: List<Segment>, t: Long): Int {
        var i = 0
        for (k in 1 until segments.size) if (segments[k].startUs <= t) i = k else break
        return i
    }

    /** Can a change point go at [t]? Not on top of another, not too close, and not beyond [MAX_CUTS]. */
    fun canCut(segments: List<Segment>, t: Long): Boolean =
        segments.size - 1 < MAX_CUTS && t > 0 && segments.none { kotlin.math.abs(it.startUs - t) < MIN_GAP_US }

    /** Splits the segment under [t]: the new one starts with the same layout, so nothing changes until it is edited. */
    fun addCut(segments: List<Segment>, t: Long, transition: Transition = Transition.SMOOTH): List<Segment> {
        if (!canCut(segments, t)) return segments
        val cur = segments[indexAt(segments, t)]
        return (segments + Segment(t, cur.layout, transition)).sortedBy { it.startUs }
    }

    /** Removes change point [i] (>= 1); the segment before it runs on. */
    fun removeCut(segments: List<Segment>, i: Int): List<Segment> =
        if (i <= 0 || i >= segments.size) segments else segments.filterIndexed { k, _ -> k != i }

    fun setLayout(segments: List<Segment>, i: Int, layout: LayoutSpec): List<Segment> =
        segments.mapIndexed { k, s -> if (k == i) s.copy(layout = layout) else s }

    fun setTransition(segments: List<Segment>, i: Int, t: Transition): List<Segment> =
        segments.mapIndexed { k, s -> if (k == i && k > 0) s.copy(transition = t) else s }

    /** Smoothstep easing: starts and ends at rest. */
    fun ease(p: Float): Float { val x = p.coerceIn(0f, 1f); return x * x * (3 - 2 * x) }

    /**
     * What to draw at source time [t] into a [w]x[h] frame: the layout of the segment in force, or, during the first
     * [TRANSITION_US] after a smooth change, a blend from the previous layout to the new one.
     */
    fun slotsAt(segments: List<Segment>, t: Long, w: Int, h: Int): List<DrawSlot> {
        val i = indexAt(segments, t)
        val seg = segments[i]
        val into = t - seg.startUs
        if (i > 0 && seg.transition == Transition.SMOOTH && into in 0 until TRANSITION_US) {
            return blend(segments[i - 1].layout, seg.layout, ease(into.toFloat() / TRANSITION_US), w, h)
        }
        return LayoutMath.slots(seg.layout, w, h).map { it.toDraw() }
    }

    /**
     * A frame part way ([p], 0..1) from layout [a] to layout [b]. A camera in both moves and resizes between its two
     * places (and its corners round or square off); a camera in only one fades. Larger pictures are drawn first, so the
     * picture that is shrinking into an inset ends up on top, as it will be once the change is done.
     */
    fun blend(a: LayoutSpec, b: LayoutSpec, p: Float, w: Int, h: Int): List<DrawSlot> =
        blendSlots(LayoutMath.slots(a, w, h), LayoutMath.slots(b, w, h), p)

    /** [blend] on slot lists (a layout may show one camera only, the lead's full-frame SINGLE mode). */
    fun blendSlots(aList: List<Slot>, sbList: List<Slot>, p: Float): List<DrawSlot> {
        val sa = aList.associateBy { it.cam }
        val sb = sbList.associateBy { it.cam }
        val cams = (sbList.map { it.cam } + sa.keys).distinct()
        val out = cams.map { cam ->
            val x = sa[cam]; val y = sb[cam]
            when {
                x != null && y != null -> DrawSlot(
                    cam, lerp(x.rect, y.rect, p), lerp(x.radiusPx, y.radiusPx, p), lerp(x.borderPx, y.borderPx, p), 1f,
                    borderColor = if (p < 0.5f) x.borderColor else y.borderColor, shadow = if (p < 0.5f) x.shadow else y.shadow,
                )
                y != null -> y.toDraw().copy(alpha = p)
                else -> x!!.toDraw().copy(alpha = 1f - p)
            }
        }
        // Stable sort: equal areas keep the new layout's order.
        return out.sortedByDescending { it.rect.w * it.rect.h }
    }

    private fun Slot.toDraw() = DrawSlot(cam, rect, radiusPx, borderPx, 1f, borderColor, shadow)
    private fun lerp(a: Float, b: Float, p: Float) = a + (b - a) * p
    private fun lerp(a: NRect, b: NRect, p: Float) = NRect(lerp(a.l, b.l, p), lerp(a.t, b.t, p), lerp(a.r, b.r, p), lerp(a.b, b.b, p))
}
