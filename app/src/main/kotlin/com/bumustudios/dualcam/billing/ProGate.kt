package com.bumustudios.dualcam.billing

/** The Pro features of 2.0. Each one can be tried freely in the preview; saving with one counts. */
enum class ProFeature {
    TWO_FILES, PRO_AUDIO, TELEPROMPTER, TIMELAPSE,
    /** Privacy covers, manual or automatic faces. */
    COVERS,
    /** HEVC, higher bitrate, 24/25/60 fps. */
    QUALITY,
    /** Animated layout changes. */
    TRANSITIONS,
    /** Border and shadow styles of the inset. */
    FRAME_STYLE,
    /** 1:1 and 4:5 frames. */
    FRAME_SHAPE,
    /** Studio: re-layout and frame-accurate trim after shooting (Quick trim stays free). */
    STUDIO,
    /** Reaction mode: saving a clip-and-camera recording. */
    REACTION,
}

/**
 * Whether a recording that uses [ProFeature]s may start. No trial clock: without Pro the first [FREE_PRO_SAVES] saves that
 * use a Pro feature are free (a lifetime count), so people see the real files on their own phone before they pay.
 */
object ProGate {
    const val FREE_PRO_SAVES = 3

    sealed interface Decision {
        /** Go ahead; [consumesFreeSave] = count one free Pro save once the file is saved. */
        data class Allowed(val consumesFreeSave: Boolean) : Decision
        /** No free saves left: offer to record without [features], or Duovue Pro. */
        data class Blocked(val features: Set<ProFeature>) : Decision
    }

    fun freeLeft(used: Int): Int = (FREE_PRO_SAVES - used).coerceAtLeast(0)

    fun decide(isPro: Boolean, freeUsed: Int, features: Set<ProFeature>): Decision = when {
        features.isEmpty() || isPro -> Decision.Allowed(consumesFreeSave = false)
        freeLeft(freeUsed) > 0 -> Decision.Allowed(consumesFreeSave = true)
        else -> Decision.Blocked(features)
    }
}
