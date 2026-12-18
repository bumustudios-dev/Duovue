package com.bumustudios.dualcam.ui

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * Per-app language without androidx.appcompat.
 *
 * Two different mechanisms are needed, and both are used:
 *
 * 1. **[wrap] is what actually makes the app speak the chosen language on API 24-32.** Those
 *    platform versions have no per-app language concept at all, so the only lever available is
 *    to hand the activity a base [Context] whose [Configuration] already carries the chosen
 *    locale. Every `getString`, every `stringResource`, every resource lookup made through
 *    that activity then resolves against `values-tr` instead of the system default. Miss this
 *    call and the in-app picker does nothing on three quarters of the supported API range.
 *
 * 2. [applySystemLocale] mirrors the choice into the platform's own per-app language registry
 *    on API 33+, so the entry under Settings -> Apps -> DualCam -> Language agrees with the
 *    in-app picker. It is a *synchronisation* step, not the mechanism: [wrap] keeps working on
 *    API 33+ too, which is why the app behaves identically across the whole range.
 */
object LocaleCompat {

    /**
     * Returns a context that resolves resources in [tag], or [base] itself when [tag] is null.
     *
     * Null means "follow the phone", and the phone's own configuration is already exactly that
     * — overriding it with a copy would only freeze the app's language at whatever the system
     * happened to be set to when the activity was created.
     *
     * Call this from `Activity.attachBaseContext`, before anything reads a resource.
     */
    fun wrap(base: Context, tag: String?): Context {
        if (tag.isNullOrBlank()) {
            // Undo any default left behind by a previous choice, so number and date formatting
            // done through java.util/java.text follows the phone again.
            base.resources.configuration.locales.takeIf { !it.isEmpty() }?.let { Locale.setDefault(it[0]) }
            return base
        }

        val locales = LocaleList.forLanguageTags(tag)
        if (locales.isEmpty()) return base

        // Keeps String.format, NumberFormat and friends in step with the resources; without it
        // a Turkish UI could still format numbers the English way.
        Locale.setDefault(locales[0])

        val config = Configuration(base.resources.configuration).apply { setLocales(locales) }
        return base.createConfigurationContext(config)
    }

    /**
     * Pushes [tag] into the platform's per-app language setting on API 33+, where such a
     * setting exists. Null clears it back to "follow the phone". No-op below API 33.
     *
     * The platform reacts to this by recreating the activity itself, so callers must not treat
     * their own recreate as an additional requirement — see MainActivity's single-shot guard.
     */
    fun applySystemLocale(context: Context, tag: String?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val manager = context.getSystemService(LocaleManager::class.java) ?: return
        manager.applicationLocales = if (tag.isNullOrBlank()) {
            LocaleList.getEmptyLocaleList()
        } else {
            LocaleList.forLanguageTags(tag)
        }
    }
}
