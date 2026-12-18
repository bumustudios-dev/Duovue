package com.bumustudios.dualcam.studio

import kotlin.math.abs

/**
 * The frames of one video track, by presentation time (microseconds, sorted), and which of them are sync frames.
 * Built from the container's sample table ([MediaIndex]) without decoding anything.
 */
class FrameIndex(pts: LongArray, sync: BooleanArray) {
    val pts: LongArray
    /** Presentation times of the sync (key) frames, sorted. */
    val keys: LongArray

    init {
        require(pts.size == sync.size) { "pts and sync differ in size" }
        // Samples come in decode order; with B-frames that is not presentation order.
        val order = pts.indices.sortedBy { pts[it] }
        this.pts = LongArray(pts.size) { pts[order[it]] }
        keys = order.filter { sync[it] }.map { pts[it] }.toLongArray().let { if (it.isEmpty() && pts.isNotEmpty()) longArrayOf(this.pts[0]) else it }
    }

    val size get() = pts.size
    val isEmpty get() = pts.isEmpty()
    val first get() = pts.first()
    val last get() = pts.last()

    /** Typical frame spacing: the median gap, so one late frame does not skew it. 33 333 us for a single frame. */
    val frameUs: Long by lazy {
        if (pts.size < 2) 33_333L else {
            val gaps = LongArray(pts.size - 1) { pts[it + 1] - pts[it] }.filter { it > 0 }.sorted()
            if (gaps.isEmpty()) 33_333L else gaps[gaps.size / 2]
        }
    }

    /** Duration as a player shows it: first frame to the end of the last frame. */
    val durationUs get() = if (pts.isEmpty()) 0L else last - first + frameUs

    /** Index of the last frame shown at time [t] (presentation time <= t); 0 before the first frame. */
    fun indexAt(t: Long): Int {
        if (pts.isEmpty()) return -1
        var lo = 0; var hi = pts.size - 1
        if (t < pts[0]) return 0
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (pts[mid] <= t) lo = mid else hi = mid - 1
        }
        return lo
    }

    /** The frame shown at [t], as its presentation time. */
    fun frameAt(t: Long): Long = pts[indexAt(t)]

    /** The frame [delta] frames from the one shown at [t], clamped to the clip. */
    fun step(t: Long, delta: Int): Long = pts[(indexAt(t) + delta).coerceIn(0, pts.size - 1)]

    /** The sync frame nearest to [t]. */
    fun nearestKey(t: Long): Long = keys.minByOrNull { abs(it - t) } ?: first
}

/** The part of the source that is kept: both ends are frame presentation times and both frames are included. */
data class Trim(val inUs: Long, val outUs: Long) {
    init { require(outUs >= inUs) { "out before in" } }
}

/** A lossless cut: copy samples with presentation time in [startUs, endUs). [endUs] = Long.MAX_VALUE runs to the end. */
data class CopyRange(val startUs: Long, val endUs: Long)

object TimelineMath {
    /** Shortest kept part, so an export never ends up as a single frame by a slip of the finger. */
    const val MIN_FRAMES = 3

    fun full(index: FrameIndex) = Trim(index.first, index.last)

    /** Number of frames a trim keeps. */
    fun frameCount(index: FrameIndex, trim: Trim): Int = index.indexAt(trim.outUs) - index.indexAt(trim.inUs) + 1

    /** Duration of the result: from the in frame to the end of the out frame. */
    fun durationUs(index: FrameIndex, trim: Trim): Long = trim.outUs - trim.inUs + index.frameUs

    /**
     * Moves the in point to [t] (snapped to the frame shown there), keeping at least [MIN_FRAMES] frames before the out
     * point. Clips shorter than that keep everything.
     */
    fun setIn(index: FrameIndex, trim: Trim, t: Long): Trim {
        val maxIn = (index.indexAt(trim.outUs) - (MIN_FRAMES - 1)).coerceAtLeast(0)
        val i = index.indexAt(t).coerceAtMost(maxIn)
        return Trim(index.pts[i], trim.outUs.coerceAtLeast(index.pts[i]))
    }

    /** Moves the out point to [t] (snapped to the frame shown there), keeping at least [MIN_FRAMES] frames after the in point. */
    fun setOut(index: FrameIndex, trim: Trim, t: Long): Trim {
        val minOut = (index.indexAt(trim.inUs) + (MIN_FRAMES - 1)).coerceAtMost(index.size - 1)
        val o = index.indexAt(t).coerceAtLeast(minOut)
        return Trim(trim.inUs.coerceAtMost(index.pts[o]), index.pts[o])
    }

    /** The in point moved by [frames] frames (the ±1 buttons). */
    fun nudgeIn(index: FrameIndex, trim: Trim, frames: Int) = setIn(index, trim, index.step(trim.inUs, frames))

    fun nudgeOut(index: FrameIndex, trim: Trim, frames: Int) = setOut(index, trim, index.step(trim.outUs, frames))

    /** Is [trim] the whole clip? Then there is nothing to cut. */
    fun isFull(index: FrameIndex, trim: Trim) = trim.inUs <= index.first && trim.outUs >= index.last

    /**
     * Quick trim (free, lossless): a copy can only start on a sync frame, and it ends where the next group of pictures
     * starts so that no copied frame loses a reference. Both ends snap to the nearest sync frame (about a 1 s grid, the
     * recorder's I-frame interval); the end runs to the end of the file when that is nearer.
     */
    fun quickRange(index: FrameIndex, trim: Trim): CopyRange {
        val start = index.nearestKey(trim.inUs)
        val endTarget = trim.outUs + index.frameUs   // exclusive end the user asked for
        val fileEnd = index.last + index.frameUs
        val candidates = index.keys.filter { it > start } + fileEnd
        val end = candidates.minByOrNull { abs(it - endTarget) } ?: fileEnd
        return CopyRange(start, if (end >= fileEnd) Long.MAX_VALUE else end)
    }

    /** The trim a quick copy will actually produce, for showing it before saving. */
    fun quickTrim(index: FrameIndex, trim: Trim): Trim {
        val r = quickRange(index, trim)
        val lastIncluded = if (r.endUs == Long.MAX_VALUE) index.last else index.pts[index.indexAt(r.endUs - 1)]
        return Trim(r.startUs, lastIncluded.coerceAtLeast(r.startUs))
    }

    /**
     * Audio samples kept for a cut that starts at [startUs] and ends before [endUs]: AAC is copied frame by frame, so
     * the cut lands on the first 1024-sample frame that starts at or after the video's first frame (about 21 ms at 48 kHz).
     */
    fun keepAudio(samplePtsUs: Long, startUs: Long, endUs: Long) = samplePtsUs >= startUs && samplePtsUs < endUs

    /** Output timestamp of a kept sample: the cut starts at zero. */
    fun outPts(samplePtsUs: Long, startUs: Long) = samplePtsUs - startUs

    /** m:ss.cc for the timeline labels (hundredths, so single frames are visible). */
    fun label(us: Long): String {
        val cs = (us.coerceAtLeast(0) + 5_000) / 10_000
        val s = cs / 100
        return "%d:%02d.%02d".format(s / 60, s % 60, cs % 100)
    }
}
