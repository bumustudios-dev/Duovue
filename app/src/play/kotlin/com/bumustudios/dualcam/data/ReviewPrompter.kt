package com.bumustudios.dualcam.data

import android.app.Activity
import com.bumustudios.dualcam.BuildConfig
import com.google.android.play.core.review.ReviewManagerFactory

/** Play In-App Review, asked at most when [ReviewPolicy] allows it, after the user opened or shared the result. */
object ReviewPrompter {
    fun maybeAsk(activity: Activity, hadWarnings: Boolean) {
        if (BuildConfig.DEBUG) return
        val prefs = Prefs.get(activity)
        val now = System.currentTimeMillis()
        val installed = runCatching { activity.packageManager.getPackageInfo(activity.packageName, 0).firstInstallTime }.getOrDefault(now)
        if (!ReviewPolicy.mayAsk(prefs.successCount, installed, prefs.lastReviewAt, now, hadWarnings, userActed = true)) return
        runCatching {
            val manager = ReviewManagerFactory.create(activity)
            manager.requestReviewFlow().addOnCompleteListener { req ->
                if (req.isSuccessful && !activity.isFinishing) {
                    prefs.lastReviewAt = now
                    manager.launchReviewFlow(activity, req.result)
                }
            }
        }
    }
}
