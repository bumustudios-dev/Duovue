package com.bumustudios.dualcam.camera

/**
 * What happens when live dual does not start or stops. Plain rules without Android, so they can be tested:
 * a failed start is an interruption that is tried again, never a verdict on the phone. After the last try the screen
 * works with two shots for this visit only; the next visit tries live dual again.
 */
object LivePolicy {
    /** Waits before the next try, in ms. */
    val RETRY_MS = longArrayOf(500, 1500, 4000)
    /** Both cameras must have delivered a frame within this time after a start. 2.0 gave them 2 s, too short for slow phones. */
    const val WATCHDOG_MS = 6000

    sealed interface Next {
        data class Retry(val delayMs: Long, val smaller: Boolean) : Next
        /** Give up for this visit: two shots, quietly. The phone's support is not changed. */
        data object TwoShotsForNow : Next
    }

    /**
     * [failures] counts the failed starts of this visit, including the one just seen. A busy camera is tried at the same
     * size and never given up on; anything else steps the stream size down and ends in two shots for this visit.
     */
    fun afterFailure(failures: Int, busy: Boolean): Next = when {
        // a camera that Android or another app holds comes back by itself: wait for it, at the same size, for as long as it takes
        busy -> Next.Retry(waitMs(failures), smaller = false)
        failures <= RETRY_MS.size -> Next.Retry(RETRY_MS[failures - 1], smaller = failures >= 2)
        else -> Next.TwoShotsForNow
    }

    /** The wait before try number [failures] + 1 for a camera that is held elsewhere: 0.5, 1.5, then every 4 s. */
    fun waitMs(failures: Int): Long = RETRY_MS[(failures - 1).coerceIn(0, RETRY_MS.size - 1)]

    /** A bound camera that delivers no frame for this long has stopped (taken away, switched off in the system, crashed). */
    const val STALL_MS = 2500L
    /** The front camera of the second shot must deliver within this time, and its still within [SHOT_LIMIT_MS]. */
    const val FRONT_START_MS = 6000
    const val SHOT_LIMIT_MS = 8000L

    /**
     * The stream size (width to height) for a try: [accepted] by the probe (or 720p), stepped down by [steps] among the
     * sizes [offered] that are not larger. Plain numbers, so the rule can be tested without Android.
     */
    fun streamFor(accepted: Pair<Int, Int>?, offered: List<Pair<Int, Int>>, steps: Int): Pair<Int, Int> {
        val start = accepted ?: (1280 to 720)
        val ladder = offered.filter { it.first * it.second <= start.first * start.second }.distinct().sortedByDescending { it.first * it.second }
        if (ladder.isEmpty()) return start
        return ladder[steps.coerceIn(0, ladder.size - 1)]
    }
}

/** The stored result of "Try both cameras" on a phone that does not list the pair. */
enum class TrialState { NONE, RUNNING, OK, FAILED, CRASHED }

/** What the trial store holds: the state, the system build it was found on, and failed starts in real use since it passed. */
data class TrialRecord(val state: TrialState = TrialState.NONE, val fingerprint: String = "", val useFailures: Int = 0)

object TrialPolicy {
    /** After this many visits in a row in which a passed trial could not start, the phone goes back to two shots. */
    const val MAX_USE_FAILURES = 3
    /** Both cameras must reach this frame rate for [HOLD_MS] within [LIMIT_MS]. */
    const val MIN_FPS = 20f
    const val HOLD_MS = 3000
    const val LIMIT_MS = 10_000

    /**
     * The record as the app sees it when it starts. A trial still marked RUNNING means the process died in the middle of it
     * (a crash or a hang): it is never repeated by itself. A result from another system build is forgotten, since an update
     * can change what the cameras do.
     */
    fun atStart(r: TrialRecord, fingerprint: String): TrialRecord = when {
        r.state == TrialState.RUNNING -> r.copy(state = TrialState.CRASHED)
        r.state != TrialState.NONE && r.fingerprint != fingerprint -> TrialRecord()
        else -> r
    }

    /** Live dual through the direct path is on. */
    fun live(r: TrialRecord): Boolean = r.state == TrialState.OK

    /** A visit in which the passed trial did not start (after all retries), or one in which it did. */
    fun afterUse(r: TrialRecord, started: Boolean): TrialRecord = when {
        r.state != TrialState.OK -> r
        started -> r.copy(useFailures = 0)
        r.useFailures + 1 >= MAX_USE_FAILURES -> r.copy(state = TrialState.FAILED, useFailures = 0)
        else -> r.copy(useFailures = r.useFailures + 1)
    }

    /** The support the camera screen works with: the probe's answer, lifted by a passed trial. */
    fun effective(probe: DualSupport, r: TrialRecord): DualSupport =
        if (probe is DualSupport.Unsupported && probe.canTry && live(r)) DualSupport.Supported(featureFlag = false, direct = true) else probe
}
