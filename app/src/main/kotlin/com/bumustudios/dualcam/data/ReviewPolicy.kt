package com.bumustudios.dualcam.data

/**
 * When the Play review prompt may be requested: after the user's 3rd successful save, no earlier than 2 days after install,
 * at most once per 60 days, and never after a save with warnings.
 */
object ReviewPolicy {
    const val DAY = 24L * 60 * 60 * 1000
    fun mayAsk(successCount: Int, installedAt: Long, lastAskedAt: Long, now: Long, hadWarnings: Boolean, userActed: Boolean): Boolean =
        userActed && !hadWarnings && successCount >= 3 && now - installedAt >= 2 * DAY && (lastAskedAt == 0L || now - lastAskedAt >= 60 * DAY)
}
