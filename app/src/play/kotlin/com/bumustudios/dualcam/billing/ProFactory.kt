package com.bumustudios.dualcam.billing

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.bumustudios.dualcam.BuildConfig

/** Google Play build: the one-time Duovue Pro product through Play Billing, signatures checked on the phone. */
internal fun createProBilling(app: Context): ProBilling {
    val main = Handler(Looper.getMainLooper())
    val verifier = PurchaseVerifier(BuildConfig.PLAY_LICENSE_KEY)
    return ProBilling(
        gateway = PlayBillingGateway(app),
        cache = PrefsProCache(app),
        verify = verifier::verify,
        schedule = { delay, action -> main.postDelayed(action, delay) },
    )
}
