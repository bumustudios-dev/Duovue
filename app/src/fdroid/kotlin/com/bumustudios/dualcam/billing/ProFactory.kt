package com.bumustudios.dualcam.billing

import android.app.Activity
import android.content.Context

/**
 * F-Droid build: no Google libraries and no purchase. Every Pro feature is unlocked, through the same [ProBilling] state
 * machine, fed by a gateway that always reports Duovue Pro as owned.
 */
internal fun createProBilling(app: Context): ProBilling =
    ProBilling(gateway = UnlockedGateway, cache = AlwaysOwned, schedule = { _, _ -> })

private object AlwaysOwned : ProCache {
    override var owned: Boolean
        get() = true
        set(_) {}
}

private object UnlockedGateway : BillingGateway {
    private val unlocked = listOf(OwnedPurchase(listOf(ProBilling.PRODUCT_ID), OwnedPurchase.State.PURCHASED, acknowledged = true, token = "fdroid"))
    override val isReady = true
    override fun setPurchasesListener(listener: (BillingCode, List<OwnedPurchase>) -> Unit) {}
    override fun startConnection(onSetup: (BillingCode) -> Unit, onDisconnected: () -> Unit) = onSetup(BillingCode.OK)
    override fun queryPrice(productId: String, done: (BillingCode, String?) -> Unit) = done(BillingCode.OK, null)
    override fun queryOwned(done: (BillingCode, List<OwnedPurchase>) -> Unit) = done(BillingCode.OK, unlocked)
    override fun launchPurchase(activity: Activity, productId: String) = BillingCode.OK
    override fun acknowledge(token: String, done: (BillingCode) -> Unit) = done(BillingCode.OK)
}
