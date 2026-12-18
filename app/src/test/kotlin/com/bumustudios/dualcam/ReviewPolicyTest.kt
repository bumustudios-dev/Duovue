package com.bumustudios.dualcam

import com.bumustudios.dualcam.data.ReviewPolicy
import com.bumustudios.dualcam.data.ReviewPolicy.DAY
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewPolicyTest {
    private val now = 1_000L * DAY
    private val installed = now - 3 * DAY

    private fun ask(success: Int = 3, installedAt: Long = installed, last: Long = 0L, warnings: Boolean = false, acted: Boolean = true) =
        ReviewPolicy.mayAsk(success, installedAt, last, now, warnings, acted)

    @Test fun asksAfterTheThirdSuccessOnceTheUserActed() = assertTrue(ask())
    @Test fun notBeforeTheThirdSuccess() = assertFalse(ask(success = 2))
    @Test fun notWithinTheFirstDay() = assertFalse(ask(installedAt = now - 3 * DAY / 2))
    @Test fun notAgainWithinSixtyDays() { assertFalse(ask(last = now - 59 * DAY)); assertTrue(ask(last = now - 61 * DAY)) }
    @Test fun neverAfterAResultWithWarnings() = assertFalse(ask(warnings = true))
    @Test fun neverBeforeOpenOrShare() = assertFalse(ask(acted = false))
}
