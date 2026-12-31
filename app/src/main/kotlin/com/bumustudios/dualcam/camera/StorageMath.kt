package com.bumustudios.dualcam.camera

/** Room on the phone, as the recording needs to know it. Cheap phones fill up; a full phone must never cost a recording. */
object StorageMath {
    /** Under this, a warning before a recording starts (the recording still starts). */
    const val WARN_BYTES = 200L * 1024 * 1024
    /** Under this, a running recording is stopped and saved, and no new one starts. */
    const val STOP_BYTES = 50L * 1024 * 1024
    /** A photo needs about this much. */
    const val PHOTO_BYTES = 8L * 1024 * 1024

    enum class Room { OK, LOW, FULL }

    fun room(freeBytes: Long): Room = when {
        freeBytes < STOP_BYTES -> Room.FULL
        freeBytes < WARN_BYTES -> Room.LOW
        else -> Room.OK
    }

    /** Whole minutes of video that fit before [STOP_BYTES] is reached, for [bitsPerSecond] of video and sound together. */
    fun minutesLeft(freeBytes: Long, bitsPerSecond: Int): Int {
        if (bitsPerSecond <= 0) return 0
        val usable = (freeBytes - STOP_BYTES).coerceAtLeast(0)
        return (usable * 8 / bitsPerSecond / 60).coerceAtMost(999).toInt()
    }

    /** The bit rate of a recording as the estimate uses it: every video file plus the sound. */
    fun bitsPerSecond(videoBitrates: List<Int>, hasAudio: Boolean): Int = videoBitrates.sum() + if (hasAudio) 128_000 else 0
}
