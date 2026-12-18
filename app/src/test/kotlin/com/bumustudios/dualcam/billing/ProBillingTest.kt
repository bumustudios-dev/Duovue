package com.bumustudios.dualcam.billing

import android.app.Activity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Pro state machine against a fake Play: restore, acknowledgement, pending, revocation, retries and messages. */
class ProBillingTest {

    private class FakeGateway : BillingGateway {
        override var isReady = false
        var setupCode = BillingCode.OK
        var priceCode = BillingCode.OK
        var price: String? = "€3,49"
        var ownedCode = BillingCode.OK
        var owned: List<OwnedPurchase> = emptyList()
        var launchCode = BillingCode.OK
        var ackCode = BillingCode.OK
        val acknowledged = mutableListOf<String>()
        var launches = 0
        var connects = 0
        var disconnect: () -> Unit = {}
        lateinit var listener: (BillingCode, List<OwnedPurchase>) -> Unit

        override fun setPurchasesListener(listener: (BillingCode, List<OwnedPurchase>) -> Unit) { this.listener = listener }
        override fun startConnection(onSetup: (BillingCode) -> Unit, onDisconnected: () -> Unit) {
            connects++
            disconnect = onDisconnected
            isReady = setupCode == BillingCode.OK
            onSetup(setupCode)
        }
        override fun queryPrice(productId: String, done: (BillingCode, String?) -> Unit) = done(priceCode, if (priceCode == BillingCode.OK) price else null)
        override fun queryOwned(done: (BillingCode, List<OwnedPurchase>) -> Unit) = done(ownedCode, if (ownedCode == BillingCode.OK) owned else emptyList())
        override fun launchPurchase(activity: Activity, productId: String): BillingCode { launches++; return launchCode }
        override fun acknowledge(token: String, done: (BillingCode) -> Unit) { acknowledged += token; done(ackCode) }
    }

    private class MemCache(override var owned: Boolean = false) : ProCache

    private val scheduled = mutableListOf<Pair<Long, () -> Unit>>()
    private val gw = FakeGateway()
    private val activity = Activity()

    private fun pro(cache: MemCache = MemCache()) = ProBilling(gw, cache, schedule = { d, a -> scheduled += d to a })
    private fun bought(token: String = "t1", ack: Boolean = false, product: String = ProBilling.PRODUCT_ID) =
        OwnedPurchase(listOf(product), OwnedPurchase.State.PURCHASED, ack, token)
    private fun pending(token: String = "p1") = OwnedPurchase(listOf(ProBilling.PRODUCT_ID), OwnedPurchase.State.PENDING, false, token)

    @Test fun cachedEntitlementIsTheStateBeforePlayAnswers() {
        val p = pro(MemCache(owned = true))
        assertTrue(p.state.value.owned)
        assertEquals(Connection.CONNECTING, p.state.value.connection)
    }

    @Test fun connectLoadsTheRealPriceAndRestoresSilently() {
        gw.owned = listOf(bought(ack = true))
        val cache = MemCache()
        val p = pro(cache).also { it.start() }
        assertEquals(Connection.READY, p.state.value.connection)
        assertEquals("€3,49", p.state.value.price)
        assertTrue(p.state.value.owned)
        assertTrue(cache.owned)
        assertEquals(ProMessage.RESTORED, p.state.value.message)
        assertTrue(gw.acknowledged.isEmpty())
    }

    @Test fun noPriceWithoutPlay() {
        gw.priceCode = BillingCode.ITEM_UNAVAILABLE
        val p = pro().also { it.start() }
        assertNull(p.state.value.price)
        p.buy(activity)
        assertEquals(0, gw.launches)
        assertEquals(ProMessage.UNAVAILABLE, p.state.value.message)
    }

    @Test fun purchaseUnlocksAndIsAcknowledged() {
        val cache = MemCache()
        val p = pro(cache).also { it.start() }
        p.buy(activity)
        assertEquals(1, gw.launches)
        gw.listener(BillingCode.OK, listOf(bought("tok")))
        assertTrue(p.state.value.owned)
        assertTrue(cache.owned)
        assertEquals(listOf("tok"), gw.acknowledged)
        assertEquals(ProMessage.PURCHASED, p.state.value.message)
    }

    @Test fun otherProductsAreIgnored() {
        val p = pro().also { it.start() }
        gw.listener(BillingCode.OK, listOf(bought("x", product = "something_else")))
        assertFalse(p.state.value.owned)
        assertTrue(gw.acknowledged.isEmpty())
    }

    @Test fun legacyRemoveAdsBuyersGetPro() {
        gw.owned = listOf(bought("legacy", ack = true, product = ProBilling.LEGACY_REMOVE_ADS))
        val p = pro().also { it.start() }
        assertTrue(p.state.value.owned)
    }

    @Test fun aPurchaseThatFailsTheSignatureCheckDoesNothing() {
        gw.owned = listOf(bought("forged"))
        val cache = MemCache()
        val p = ProBilling(gw, cache, verify = { it.token != "forged" }, schedule = { _, _ -> })
        p.start()
        assertFalse(p.state.value.owned)
        assertFalse(cache.owned)
        assertTrue(gw.acknowledged.isEmpty())
        gw.listener(BillingCode.OK, listOf(bought("forged")))
        assertFalse(p.state.value.owned)
    }

    @Test fun refundRevokesOnTheNextSuccessfulQuery() {
        gw.owned = listOf(bought(ack = true))
        val cache = MemCache()
        val p = pro(cache).also { it.start() }
        assertTrue(p.state.value.owned)
        gw.owned = emptyList()
        p.refresh()
        assertFalse(p.state.value.owned)
        assertFalse(cache.owned)
    }

    @Test fun offlineStartKeepsTheCachedEntitlement() {
        gw.setupCode = BillingCode.SERVICE_UNAVAILABLE
        val p = pro(MemCache(owned = true)).also { it.start() }
        assertTrue(p.state.value.owned)
        assertEquals(Connection.UNAVAILABLE, p.state.value.connection)
    }

    @Test fun pendingDoesNotUnlockAndBlocksASecondPurchase() {
        val p = pro().also { it.start() }
        gw.listener(BillingCode.OK, listOf(pending()))
        assertFalse(p.state.value.owned)
        assertTrue(p.state.value.pending)
        assertEquals(ProMessage.PENDING, p.state.value.message)
        assertTrue(gw.acknowledged.isEmpty())
        p.buy(activity)
        assertEquals(0, gw.launches)
        // Payment arrives later: Play reports the same purchase as PURCHASED.
        gw.listener(BillingCode.OK, listOf(bought("p1")))
        assertTrue(p.state.value.owned)
        assertFalse(p.state.value.pending)
        assertEquals(listOf("p1"), gw.acknowledged)
    }

    @Test fun pendingFoundOnStartIsShown() {
        gw.owned = listOf(pending())
        val p = pro().also { it.start() }
        assertTrue(p.state.value.pending)
        assertFalse(p.state.value.owned)
    }

    @Test fun unacknowledgedPurchaseFromEarlierRunIsAcknowledgedOnStart() {
        gw.owned = listOf(bought("old"))
        pro().start()
        assertEquals(listOf("old"), gw.acknowledged)
    }

    @Test fun failedQueryNeverRevokes() {
        gw.ownedCode = BillingCode.SERVICE_UNAVAILABLE
        val cache = MemCache(owned = true)
        val p = pro(cache).also { it.start() }
        assertTrue(p.state.value.owned)
        assertTrue(cache.owned)
    }

    @Test fun successfulQueryWithoutTheProductRevokes() {
        val cache = MemCache(owned = true)
        val p = pro(cache).also { it.start() }
        assertFalse(p.state.value.owned)
        assertFalse(cache.owned)
    }

    @Test fun listenerUpdatesNeverRevoke() {
        gw.owned = listOf(bought(ack = true))
        val p = pro().also { it.start() }
        gw.listener(BillingCode.OK, emptyList())
        assertTrue(p.state.value.owned)
    }

    @Test fun restoreReportsItsOutcome() {
        val p = pro().also { it.start() }
        p.consumeMessage()
        p.refresh(userAsked = true)
        assertEquals(ProMessage.NOTHING_TO_RESTORE, p.state.value.message)
        assertFalse(p.state.value.restoring)
        gw.owned = listOf(bought(ack = true))
        p.refresh(userAsked = true)
        assertEquals(ProMessage.RESTORED, p.state.value.message)
        assertTrue(p.state.value.owned)
    }

    @Test fun restoreWhilePlayIsDownSaysUnavailable() {
        gw.setupCode = BillingCode.BILLING_UNAVAILABLE
        val p = pro().also { it.start() }
        p.refresh(userAsked = true)
        assertEquals(ProMessage.UNAVAILABLE, p.state.value.message)
    }

    @Test fun cancelAndErrorAreReportedWithoutUnlocking() {
        val p = pro().also { it.start() }
        gw.listener(BillingCode.USER_CANCELED, emptyList())
        assertEquals(ProMessage.CANCELLED, p.state.value.message)
        gw.listener(BillingCode.ERROR, emptyList())
        assertEquals(ProMessage.ERROR, p.state.value.message)
        assertFalse(p.state.value.owned)
    }

    @Test fun alreadyOwnedOnLaunchRestores() {
        val p = pro().also { it.start() }
        gw.launchCode = BillingCode.ITEM_ALREADY_OWNED
        gw.owned = listOf(bought(ack = true))
        p.buy(activity)
        assertTrue(p.state.value.owned)
        assertEquals(ProMessage.RESTORED, p.state.value.message)
    }

    @Test fun buyIsIgnoredWhenOwned() {
        gw.owned = listOf(bought(ack = true))
        val p = pro().also { it.start() }
        p.buy(activity)
        assertEquals(0, gw.launches)
    }

    @Test fun setupFailureRetriesWithGrowingDelay() {
        gw.setupCode = BillingCode.SERVICE_UNAVAILABLE
        val p = pro().also { it.start() }
        assertEquals(Connection.UNAVAILABLE, p.state.value.connection)
        assertEquals(ProBilling.FIRST_RETRY_MILLIS, scheduled.single().first)
        scheduled.removeAt(0).second()
        assertEquals(ProBilling.FIRST_RETRY_MILLIS * 2, scheduled.single().first)
        gw.setupCode = BillingCode.OK
        scheduled.removeAt(0).second()
        assertEquals(Connection.READY, p.state.value.connection)
        assertEquals(3, gw.connects)
        assertTrue(scheduled.isEmpty())
    }

    @Test fun retryDelayIsCapped() {
        gw.setupCode = BillingCode.SERVICE_UNAVAILABLE
        pro().start()
        repeat(20) { scheduled.removeAt(0).second() }
        assertEquals(ProBilling.MAX_RETRY_MILLIS, scheduled.single().first)
    }

    @Test fun acknowledgementIsNotSentTwiceWhileInFlight() {
        val slow = object : BillingGateway by gw {
            val acks = mutableListOf<String>()
            override fun acknowledge(token: String, done: (BillingCode) -> Unit) { acks += token }   // never completes
            override fun setPurchasesListener(listener: (BillingCode, List<OwnedPurchase>) -> Unit) = gw.setPurchasesListener(listener)
        }
        val p = ProBilling(slow, MemCache(), schedule = { _, _ -> })
        p.start()
        gw.listener(BillingCode.OK, listOf(bought("t")))
        gw.listener(BillingCode.OK, listOf(bought("t")))
        assertEquals(listOf("t"), slow.acks)
    }

    @Test fun failedAcknowledgementIsRetriedOnTheNextRefresh() {
        gw.ackCode = BillingCode.SERVICE_UNAVAILABLE
        gw.owned = listOf(bought("t"))
        val p = pro().also { it.start() }
        p.refresh()
        assertEquals(listOf("t", "t"), gw.acknowledged)
        assertTrue(p.state.value.owned)
    }
}
