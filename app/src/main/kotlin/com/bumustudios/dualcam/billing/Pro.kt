package com.bumustudios.dualcam.billing

import android.content.Context

/**
 * The app-wide [ProBilling], created on first use by the flavour's [createProBilling]: Play Billing in the `play` flavour,
 * everything unlocked in the `fdroid` flavour (no proprietary libraries there). The entitlement is cached on the phone.
 */
object Pro {
    /** Set when the Pro screen was opened in this process: the review prompt then waits for another session (no-nag rule). */
    @Volatile var shownThisSession = false

    @Volatile private var instance: ProBilling? = null

    fun get(context: Context): ProBilling = instance ?: synchronized(this) {
        instance ?: createProBilling(context.applicationContext).also { instance = it; it.start() }
    }
}

/** SharedPreferences-backed [ProCache] ("pro" file, one boolean). */
internal class PrefsProCache(context: Context) : ProCache {
    private val sp = context.getSharedPreferences("pro", Context.MODE_PRIVATE)
    override var owned: Boolean
        get() = sp.getBoolean("owned", false)
        set(v) { if (sp.getBoolean("owned", false) != v) sp.edit().putBoolean("owned", v).apply() }
}
