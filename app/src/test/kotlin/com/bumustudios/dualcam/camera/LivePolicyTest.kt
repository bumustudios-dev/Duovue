package com.bumustudios.dualcam.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A failed start of live dual is an interruption that is tried again, never a verdict on the phone. */
class LivePolicyTest {
    @Test fun aCameraHeldElsewhereIsWaitedForAtTheSameSizeAndNeverGivenUp() {
        for (n in 1..40) {
            val next = LivePolicy.afterFailure(n, busy = true)
            assertTrue("try $n", next is LivePolicy.Next.Retry)
            assertFalse((next as LivePolicy.Next.Retry).smaller)
        }
        assertEquals(listOf(500L, 1500L, 4000L, 4000L, 4000L), (1..5).map { (LivePolicy.afterFailure(it, busy = true) as LivePolicy.Next.Retry).delayMs })
    }

    @Test fun aSlowOrFailedStartStepsTheSizeDownFromTheSecondTry() {
        assertFalse((LivePolicy.afterFailure(1, busy = false) as LivePolicy.Next.Retry).smaller)
        assertTrue((LivePolicy.afterFailure(2, busy = false) as LivePolicy.Next.Retry).smaller)
        assertTrue((LivePolicy.afterFailure(3, busy = false) as LivePolicy.Next.Retry).smaller)
    }

    @Test fun afterTheLastTryItIsTwoShotsForThisVisitOnly() {
        assertEquals(LivePolicy.Next.TwoShotsForNow, LivePolicy.afterFailure(4, busy = false))
        // the policy has no answer that says "unsupported": the phone's support is not its business
        for (n in 1..50) for (busy in listOf(true, false)) when (LivePolicy.afterFailure(n, busy)) { is LivePolicy.Next.Retry, LivePolicy.Next.TwoShotsForNow -> {} }
    }

    @Test fun theWatchdogGivesSlowPhonesMoreThanTheOldTwoSeconds() {
        assertTrue(LivePolicy.WATCHDOG_MS >= 5000)
        assertTrue(LivePolicy.FRONT_START_MS >= 5000)
        // a stall is noticed quickly, but not by one slow frame
        assertTrue(LivePolicy.STALL_MS in 1500..4000)
    }

    @Test fun aStillIsCutToTheViewPortAndABadRectangleMeansTheWholeImage() {
        assertEquals(listOf(0, 180, 2560, 1620), Stills.cropWithin(2560, 1920, 0, 180, 2560, 1620).toList())
        assertEquals(listOf(0, 0, 2560, 1440), Stills.cropWithin(2560, 1440, -5, -5, 4000, 4000).toList())
        assertEquals(listOf(0, 0, 2560, 1440), Stills.cropWithin(2560, 1440, 0, 0, 0, 0).toList())
    }

    @Test fun theStreamSizeStepsDownOnlyThroughSizesTheCamerasOffer() {
        val emulator = listOf(1920 to 1080, 1280 to 720, 640 to 480, 320 to 240)   // no 960x540, as on the emulator
        assertEquals(1280 to 720, LivePolicy.streamFor(null, emulator, 0))
        assertEquals(640 to 480, LivePolicy.streamFor(null, emulator, 1))
        assertEquals(320 to 240, LivePolicy.streamFor(null, emulator, 2))
        assertEquals(320 to 240, LivePolicy.streamFor(null, emulator, 9))
        assertEquals(1920 to 1080, LivePolicy.streamFor(1920 to 1080, emulator, 0))
        assertEquals(1280 to 720, LivePolicy.streamFor(1920 to 1080, emulator, 1))
        assertEquals(1280 to 720, LivePolicy.streamFor(null, emptyList(), 3))
    }
}

/** "Try both cameras": the crash-safe mark, the system-update rule and the way back to two shots. */
class TrialPolicyTest {
    private val fp = "brand/model:16/build1"

    @Test fun aTrialThatWasCutShortIsNeverRepeatedByItself() {
        val atStart = TrialPolicy.atStart(TrialRecord(TrialState.RUNNING, fp), fp)
        assertEquals(TrialState.CRASHED, atStart.state)
        assertFalse(TrialPolicy.live(atStart))
        // and it stays that way on every later start
        assertEquals(TrialState.CRASHED, TrialPolicy.atStart(atStart, fp).state)
    }

    @Test fun aSystemUpdateForgetsTheResultButNotAMarkOfACrash() {
        assertEquals(TrialRecord(), TrialPolicy.atStart(TrialRecord(TrialState.OK, fp), "brand/model:17/build2"))
        assertEquals(TrialRecord(), TrialPolicy.atStart(TrialRecord(TrialState.FAILED, fp), "brand/model:17/build2"))
        assertEquals(TrialState.OK, TrialPolicy.atStart(TrialRecord(TrialState.OK, fp), fp).state)
        assertEquals(TrialState.CRASHED, TrialPolicy.atStart(TrialRecord(TrialState.RUNNING, fp), "brand/model:17/build2").state)
    }

    @Test fun aPassedTrialLiftsOnlyAPhoneThatMayTry() {
        val ok = TrialRecord(TrialState.OK, fp)
        val canTry = DualSupport.Unsupported(UnsupportedReason.NO_PAIR, canTry = true)
        val lifted = TrialPolicy.effective(canTry, ok)
        assertTrue(lifted is DualSupport.Supported && lifted.direct)
        // Android 10 and older, or one camera: the trial does not apply, whatever is stored
        val old = DualSupport.Unsupported(UnsupportedReason.OLD_ANDROID)
        assertEquals(old, TrialPolicy.effective(old, ok))
        val one = DualSupport.Unsupported(UnsupportedReason.NO_CAMERAS, hasFront = false)
        assertEquals(one, TrialPolicy.effective(one, ok))
        // a failed or crashed trial lifts nothing, and a listed phone is not touched
        assertEquals(canTry, TrialPolicy.effective(canTry, TrialRecord(TrialState.FAILED, fp)))
        assertEquals(canTry, TrialPolicy.effective(canTry, TrialRecord(TrialState.CRASHED, fp)))
        val listed = DualSupport.Supported(featureFlag = true)
        assertEquals(listed, TrialPolicy.effective(listed, TrialRecord(TrialState.FAILED, fp)))
    }

    @Test fun threeVisitsInARowWithoutAStartGoBackToTwoShotsAndOneGoodVisitResetsTheCount() {
        var r = TrialRecord(TrialState.OK, fp)
        r = TrialPolicy.afterUse(r, started = false); assertEquals(TrialState.OK, r.state)
        r = TrialPolicy.afterUse(r, started = false); assertEquals(TrialState.OK, r.state)
        r = TrialPolicy.afterUse(r, started = true); assertEquals(0, r.useFailures)
        repeat(2) { r = TrialPolicy.afterUse(r, started = false) }
        assertEquals(TrialState.OK, r.state)
        r = TrialPolicy.afterUse(r, started = false)
        assertEquals(TrialState.FAILED, r.state)
        // the button stays: a failed record still lets the person try again (canTry comes from the probe, not from here)
        assertEquals(r, TrialPolicy.afterUse(r, started = false))
    }
}
