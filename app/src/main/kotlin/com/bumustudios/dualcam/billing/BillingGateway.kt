package com.bumustudios.dualcam.billing

import android.app.Activity

/** Play's response codes, reduced to what the Pro state machine distinguishes. */
enum class BillingCode { OK, USER_CANCELED, ITEM_ALREADY_OWNED, ITEM_UNAVAILABLE, BILLING_UNAVAILABLE, SERVICE_UNAVAILABLE, ERROR }

/** One purchase as Play reports it. The token is only ever handed back to Play (acknowledge), never logged or stored. */
data class OwnedPurchase(
    val products: List<String>,
    val state: State,
    val acknowledged: Boolean,
    val token: String,
    /** Play's signed purchase JSON and its signature, checked on the phone against the app's licensing key. */
    val originalJson: String = "",
    val signature: String = "",
) {
    enum class State { PURCHASED, PENDING, UNKNOWN }
}

/**
 * The narrow slice of Play Billing that [ProBilling] needs. [PlayBillingGateway] is the real one; the JVM tests drive the
 * state machine through a fake, so every rule (restore, acknowledgement, pending, revocation) is pinned without a device.
 * Callbacks may arrive on any thread.
 */
interface BillingGateway {
    val isReady: Boolean

    /** Purchases finished or changed by the purchase flow (and pending purchases completing later). */
    fun setPurchasesListener(listener: (BillingCode, List<OwnedPurchase>) -> Unit)

    fun startConnection(onSetup: (BillingCode) -> Unit, onDisconnected: () -> Unit)

    /** The formatted, localized price of [productId] as Play shows it in the user's country, or null. */
    fun queryPrice(productId: String, done: (BillingCode, String?) -> Unit)

    /** The user's current one-time purchases (Play's own cache: answers offline too). */
    fun queryOwned(done: (BillingCode, List<OwnedPurchase>) -> Unit)

    /** Opens Play's purchase sheet. The outcome arrives through the purchases listener. */
    fun launchPurchase(activity: Activity, productId: String): BillingCode

    fun acknowledge(token: String, done: (BillingCode) -> Unit)
}
