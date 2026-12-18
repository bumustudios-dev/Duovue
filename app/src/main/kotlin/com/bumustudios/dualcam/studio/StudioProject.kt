package com.bumustudios.dualcam.studio

import com.bumustudios.dualcam.camera.Cam
import com.bumustudios.dualcam.camera.NRect

/** The frame shape of a Studio export with two camera files. A single file keeps its own shape. */
enum class StudioAspect(val w: Int, val h: Int) { PORTRAIT(9, 16), LANDSCAPE(16, 9) }

/**
 * Everything an export needs, as plain values. [sources] maps a slot camera to its file; one entry ([Cam.BACK]) for a
 * single file, which can only be trimmed. [master] gives the frame times of the result; the other file shows the frame
 * that is on screen at each of those times. [audioIndex] picks the file whose AAC track is copied.
 */
data class StudioEdit(
    val sources: Map<Cam, android.net.Uri>,
    val master: Cam,
    val audio: android.net.Uri?,
    val trim: Trim,
    val segments: List<Segment>,
    val outW: Int,
    val outH: Int,
    val mirrorFront: Boolean,
) {
    val relayout get() = sources.size == 2

    /** What to draw at source time [t]. */
    fun slotsAt(t: Long, w: Int = outW, h: Int = outH): List<DrawSlot> =
        if (relayout) Recompose.slotsAt(segments, t, w, h) else listOf(DrawSlot(Cam.BACK, NRect(0f, 0f, 1f, 1f), 0f, 0f))
}

object StudioMath {
    /** Output sizes tried in order: the long side follows the sources (no upscaling of 720p files), then smaller. */
    private val LONG_SIDES = listOf(1920, 1280)

    /**
     * Output size for an export. Two camera files: [aspect] at 1080p, or 720p when the files are no bigger than that or the
     * encoder refuses 1080p. A single file: its own displayed size, made even, or scaled down to what the encoder takes.
     */
    fun outputSize(relayout: Boolean, aspect: StudioAspect, srcW: Int, srcH: Int, supports: (Int, Int) -> Boolean): Pair<Int, Int> {
        if (relayout) {
            val srcLong = maxOf(srcW, srcH)
            for (long in LONG_SIDES) {
                if (long > srcLong && long != LONG_SIDES.last()) continue
                val short = long * minOf(aspect.w, aspect.h) / maxOf(aspect.w, aspect.h)
                val (w, h) = if (aspect.w < aspect.h) short to long else long to short
                if (supports(w, h)) return w to h
            }
            val (w, h) = if (aspect.w < aspect.h) 720 to 1280 else 1280 to 720
            return w to h
        }
        var w = srcW and 1.inv(); var h = srcH and 1.inv()
        if (supports(w, h)) return w to h
        for (long in LONG_SIDES) {
            val scale = long.toFloat() / maxOf(srcW, srcH)
            if (scale >= 1f) continue
            w = (srcW * scale).toInt() and 1.inv(); h = (srcH * scale).toInt() and 1.inv()
            if (supports(w, h)) return w to h
        }
        return w to h
    }

    /** About 0.15 bits per pixel at 30 fps: 9 Mbit/s at 1080p, like the recorder, and never under 2 Mbit/s. */
    fun bitrate(w: Int, h: Int): Int = (w.toLong() * h * 30 * 0.145).toInt().coerceIn(2_000_000, 20_000_000)

    /** Output timestamp of a source frame: the trim starts at zero. */
    fun outPts(framePts: Long, trim: Trim) = framePts - trim.inUs
}
