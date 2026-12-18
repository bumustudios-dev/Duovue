package com.bumustudios.dualcam.billing

import org.junit.Assert.assertEquals
import org.junit.Test

class ProGateTest {
    private val two = setOf(ProFeature.TWO_FILES)

    @Test fun noProFeatureIsAlwaysFreeAndCountsNothing() {
        assertEquals(ProGate.Decision.Allowed(false), ProGate.decide(isPro = false, freeUsed = 99, features = emptySet()))
    }

    @Test fun proNeverCounts() {
        assertEquals(ProGate.Decision.Allowed(false), ProGate.decide(isPro = true, freeUsed = 0, features = two))
        assertEquals(ProGate.Decision.Allowed(false), ProGate.decide(isPro = true, freeUsed = 3, features = two))
    }

    @Test fun firstThreeProSavesAreFreeThenBlocked() {
        for (used in 0 until ProGate.FREE_PRO_SAVES) assertEquals(ProGate.Decision.Allowed(true), ProGate.decide(false, used, two))
        assertEquals(ProGate.Decision.Blocked(two), ProGate.decide(false, ProGate.FREE_PRO_SAVES, two))
    }

    @Test fun freeLeftNeverNegative() {
        assertEquals(3, ProGate.freeLeft(0))
        assertEquals(0, ProGate.freeLeft(7))
    }

    @Test fun blockedListsEveryFeatureInUse() {
        val all = ProFeature.entries.toSet()
        assertEquals(ProGate.Decision.Blocked(all), ProGate.decide(false, 3, all))
    }
}
