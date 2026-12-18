package com.bumustudios.dualcam.billing

import android.app.Activity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Where the Play connection stands, for the Pro screen's wording. */
enum class Connection { CONNECTING, READY, UNAVAILABLE }

/** A one-off line the Pro screen shows after an action; [ProBilling.consumeMessage] clears it. */
enum class ProMessage { PURCHASED, PENDING, CANCELLED, RESTORED, NOTHING_TO_RESTORE, UNAVAILABLE, ERROR }

data class ProState(
    /** The entitlement. Read from the on-device cache first, so Pro is on from the first frame, offline too. */
    val owned: Boolean,
    /** A purchase is waiting for payment (cash, bank transfer): not unlocked yet, and the buy button is not offered twice. */
    val pending: Boolean = false,
    /** Play's formatted price in the user's currency; null until Play answered. Never a hard-coded price. */
    val price: String? = null,
    val connection: Connection = Connection.CONNECTING,
    /** A restore the user asked for is running. */
    val restoring: Boolean = false,
    val message: ProMessage? = null,
)

/** The persisted entitlement (SharedPreferences in the app, a field in tests). */
interface ProCache {
    var owned: Boolean
}

/**
 * The one-time Duovue Pro unlock: connection, price, purchase, pending purchases, acknowledgement and restore.
 *
 * Rules, all pinned by ProBillingTest:
 * - The cached entitlement is the state on start; Play is asked to confirm it once connected.
 * - Only a successful purchases query may change the entitlement; a failed one (offline Play, service down) never revokes.
 *   A successful query without the product revokes (refund or chargeback), as Play is the record.
 * - A PURCHASED purchase unlocks at once and is acknowledged; unacknowledged ones from an earlier run are acknowledged
 *   on every start (Play refunds a purchase that stays unacknowledged for three days).
 * - Duovue Pro and the legacy remove_ads purchase both unlock; a purchase whose signature does not check out does nothing.
 * - A PENDING purchase does not unlock; it shows as pending until Play reports it PURCHASED (or drops it).
 * - Setup failures retry with a growing delay through [schedule]; Play Billing's own auto-reconnection covers later drops.
 */
class ProBilling(
    private val gateway: BillingGateway,
    private val cache: ProCache,
    private val productId: String = PRODUCT_ID,
    /** Products that unlock Pro: Duovue Pro, and the 1.x "remove ads" purchase, whose buyers get Pro. */
    private val unlocking: Set<String> = setOf(productId, LEGACY_REMOVE_ADS),
    /** The on-device signature check (PurchaseVerifier); a purchase that fails it is ignored, not acknowledged. */
    private val verify: (OwnedPurchase) -> Boolean = { true },
    private val schedule: (delayMillis: Long, action: () -> Unit) -> Unit,
) {
    private val _state = MutableStateFlow(ProState(owned = cache.owned))
    val state: StateFlow<ProState> = _state.asStateFlow()

    private val lock = Any()
    private var connecting = false
    private var retryDelay = FIRST_RETRY_MILLIS
    private val acknowledging = HashSet<String>()

    init {
        gateway.setPurchasesListener(::onPurchasesUpdated)
    }

    fun start() = connect()

    private fun connect() {
        synchronized(lock) {
            if (connecting || gateway.isReady) return
            connecting = true
        }
        _state.update { if (it.connection == Connection.READY) it else it.copy(connection = Connection.CONNECTING) }
        gateway.startConnection(
            onSetup = { code ->
                synchronized(lock) { connecting = false }
                if (code == BillingCode.OK) {
                    retryDelay = FIRST_RETRY_MILLIS
                    _state.update { it.copy(connection = Connection.READY) }
                    loadPrice()
                    refresh(userAsked = false)
                } else {
                    _state.update { it.copy(connection = Connection.UNAVAILABLE) }
                    // No Play Store on the phone, or Play unreachable: try again later, slower each time.
                    val wait = retryDelay
                    retryDelay = (retryDelay * 2).coerceAtMost(MAX_RETRY_MILLIS)
                    schedule(wait) { connect() }
                }
            },
            onDisconnected = {
                synchronized(lock) { connecting = false }
                // enableAutoServiceReconnection re-binds on the next call; the next screen visit calls refresh().
            },
        )
    }

    private fun loadPrice() {
        gateway.queryPrice(productId) { code, price ->
            if (code == BillingCode.OK && price != null) _state.update { it.copy(price = price) }
        }
    }

    /** Re-reads ownership from Play. [userAsked] = the Restore button, which reports its outcome. */
    fun refresh(userAsked: Boolean = false) {
        if (!gateway.isReady) {
            if (userAsked) _state.update { it.copy(message = ProMessage.UNAVAILABLE) }
            connect()
            return
        }
        if (userAsked) _state.update { it.copy(restoring = true) }
        if (_state.value.price == null) loadPrice()
        gateway.queryOwned { code, purchases ->
            if (code != BillingCode.OK) {
                _state.update { it.copy(restoring = false, message = if (userAsked) ProMessage.UNAVAILABLE else it.message) }
                return@queryOwned
            }
            val wasOwned = _state.value.owned
            val owned = apply(purchases, replaceAll = true)
            if (userAsked) {
                _state.update { it.copy(restoring = false, message = if (owned) ProMessage.RESTORED else if (it.pending) ProMessage.PENDING else ProMessage.NOTHING_TO_RESTORE) }
            } else if (owned && !wasOwned) {
                _state.update { it.copy(message = ProMessage.RESTORED) }
            }
        }
    }

    /** The buy button. Opens Play's sheet; nothing happens here when Pro is already owned or a purchase is pending. */
    fun buy(activity: Activity) {
        val s = _state.value
        if (s.owned || s.pending) return
        if (!gateway.isReady || s.price == null) {
            _state.update { it.copy(message = ProMessage.UNAVAILABLE) }
            if (!gateway.isReady) connect() else loadPrice()
            return
        }
        when (gateway.launchPurchase(activity, productId)) {
            BillingCode.OK -> {}
            BillingCode.ITEM_ALREADY_OWNED -> refresh(userAsked = true)
            BillingCode.USER_CANCELED -> _state.update { it.copy(message = ProMessage.CANCELLED) }
            BillingCode.BILLING_UNAVAILABLE, BillingCode.SERVICE_UNAVAILABLE, BillingCode.ITEM_UNAVAILABLE -> _state.update { it.copy(message = ProMessage.UNAVAILABLE) }
            BillingCode.ERROR -> _state.update { it.copy(message = ProMessage.ERROR) }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    private fun onPurchasesUpdated(code: BillingCode, purchases: List<OwnedPurchase>) {
        when (code) {
            BillingCode.OK -> {
                val before = _state.value
                val owned = apply(purchases, replaceAll = false)
                val msg = when {
                    owned && !before.owned -> ProMessage.PURCHASED
                    _state.value.pending && !owned -> ProMessage.PENDING
                    else -> null
                }
                if (msg != null) _state.update { it.copy(message = msg) }
            }
            BillingCode.USER_CANCELED -> _state.update { it.copy(message = ProMessage.CANCELLED) }
            BillingCode.ITEM_ALREADY_OWNED -> refresh(userAsked = true)
            BillingCode.BILLING_UNAVAILABLE, BillingCode.SERVICE_UNAVAILABLE, BillingCode.ITEM_UNAVAILABLE -> _state.update { it.copy(message = ProMessage.UNAVAILABLE) }
            BillingCode.ERROR -> _state.update { it.copy(message = ProMessage.ERROR) }
        }
    }

    /**
     * Folds Play's purchases of our product into the state and returns the entitlement. [replaceAll] = this is the full
     * list (a purchases query), so absence revokes; the purchase-flow listener only reports what changed and never revokes.
     */
    private fun apply(purchases: List<OwnedPurchase>, replaceAll: Boolean): Boolean {
        val ours = purchases.filter { p -> p.products.any { it in unlocking } && verify(p) }
        val purchased = ours.filter { it.state == OwnedPurchase.State.PURCHASED }
        val pending = ours.any { it.state == OwnedPurchase.State.PENDING }
        val owned = if (replaceAll) purchased.isNotEmpty() else _state.value.owned || purchased.isNotEmpty()
        cache.owned = owned
        _state.update { it.copy(owned = owned, pending = pending && !owned) }
        purchased.filter { !it.acknowledged }.forEach(::acknowledge)
        return owned
    }

    private fun acknowledge(p: OwnedPurchase) {
        synchronized(lock) { if (!acknowledging.add(p.token)) return }
        gateway.acknowledge(p.token) {
            // On failure the next start (or Restore) tries again; the entitlement stays, Play has the purchase.
            synchronized(lock) { acknowledging.remove(p.token) }
        }
    }

    /** Debug builds only: lets the emulator, which has no Play account, show and test the Pro features. */
    fun debugSetOwned(owned: Boolean) {
        cache.owned = owned
        _state.update { it.copy(owned = owned, pending = false) }
    }

    companion object {
        const val PRODUCT_ID = "duovue_pro"
        const val LEGACY_REMOVE_ADS = "remove_ads"
        const val FIRST_RETRY_MILLIS = 2_000L
        const val MAX_RETRY_MILLIS = 5 * 60_000L
    }
}
