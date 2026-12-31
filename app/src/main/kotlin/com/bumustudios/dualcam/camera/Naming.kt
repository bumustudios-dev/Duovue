package com.bumustudios.dualcam.camera

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Where captures are saved and what they are called. Visible in the Gallery under these folders. */
object Naming {
    const val FOLDER = "Duovue"
    const val PICTURES_DIR = "Pictures/$FOLDER"
    const val MOVIES_DIR = "Movies/$FOLDER"

    fun photoName(timeMillis: Long, tz: TimeZone = TimeZone.getDefault()): String = base("IMG", timeMillis, tz) + ".jpg"
    fun videoName(timeMillis: Long, tz: TimeZone = TimeZone.getDefault(), suffix: String = ""): String = base("VID", timeMillis, tz) + suffix + ".mp4"

    private fun base(prefix: String, t: Long, tz: TimeZone): String {
        val f = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
        f.timeZone = tz
        return "${prefix}_${FOLDER}_${f.format(Date(t))}"
    }

    private val stamp = Regex("^(?:IMG|VID)_${FOLDER}_(\\d{8}_\\d{6})")

    /**
     * The moment a file of ours was made, read back from its name; null for a name that is not ours. The media library's
     * own "added" time is set by Android and moves when a file is copied or restored; the name does not.
     */
    fun timeOf(name: String, tz: TimeZone = TimeZone.getDefault()): Long? {
        val m = stamp.find(name) ?: return null
        val f = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
        f.timeZone = tz; f.isLenient = false
        return runCatching { f.parse(m.groupValues[1])?.time }.getOrNull()
    }

    /** [name] with " (n)" before the extension, for n >= 1; n = 0 is the name itself. */
    fun withCollisionSuffix(name: String, n: Int): String {
        if (n <= 0) return name
        val dot = name.lastIndexOf('.')
        return if (dot < 0) "$name ($n)" else name.substring(0, dot) + " ($n)" + name.substring(dot)
    }

    /** True for the media of this app, judged by a MediaStore relative path or an absolute path. */
    fun isOurs(path: String?): Boolean = path != null && (path.contains("/$FOLDER/") || path.endsWith("/$FOLDER") || path.startsWith("$PICTURES_DIR") || path.startsWith(MOVIES_DIR))
}
