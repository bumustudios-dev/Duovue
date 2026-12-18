package com.bumustudios.dualcam.billing

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import java.util.concurrent.ConcurrentHashMap

/** [BillingGateway] over Play Billing Library 9. Talks to the Play Store app on the phone over IPC; no server of ours. */
class PlayBillingGateway(context: Context) : BillingGateway {

    @Volatile private var listener: (BillingCode, List<OwnedPurchase>) -> Unit = { _, _ -> }
    private val details = ConcurrentHashMap<String, ProductDetails>()

    private val client: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener { result, purchases -> listener(result.code(), purchases.orEmpty().map { it.toOwned() }) }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    override val isReady: Boolean get() = client.isReady

    override fun setPurchasesListener(listener: (BillingCode, List<OwnedPurchase>) -> Unit) { this.listener = listener }

    override fun startConnection(onSetup: (BillingCode) -> Unit, onDisconnected: () -> Unit) {
        runCatching {
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(billingResult: BillingResult) = onSetup(billingResult.code())
                override fun onBillingServiceDisconnected() = onDisconnected()
            })
        }.onFailure { Log.w(TAG, "startConnection failed", it); onSetup(BillingCode.ERROR) }
    }

    override fun queryPrice(productId: String, done: (BillingCode, String?) -> Unit) {
        val params = QueryProductDetailsParams.newBuilder().setProductList(
            listOf(QueryProductDetailsParams.Product.newBuilder().setProductId(productId).setProductType(BillingClient.ProductType.INAPP).build()),
        ).build()
        client.queryProductDetailsAsync(params) { result, found ->
            val d = found.productDetailsList.firstOrNull { it.productId == productId }
            if (d != null) details[productId] = d
            val code = if (result.responseCode == BillingResponseCode.OK && d == null) BillingCode.ITEM_UNAVAILABLE else result.code()
            done(code, d?.offer()?.formattedPrice)
        }
    }

    override fun queryOwned(done: (BillingCode, List<OwnedPurchase>) -> Unit) {
        val params = QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        client.queryPurchasesAsync(params) { result, purchases -> done(result.code(), purchases.map { it.toOwned() }) }
    }

    override fun launchPurchase(activity: Activity, productId: String): BillingCode {
        val d = details[productId] ?: return BillingCode.ITEM_UNAVAILABLE
        val product = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d)
        d.offer()?.offerToken?.takeIf { it.isNotEmpty() }?.let(product::setOfferToken)
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(product.build())).build()
        return runCatching { client.launchBillingFlow(activity, params).code() }
            .onFailure { Log.w(TAG, "launchBillingFlow failed", it) }
            .getOrDefault(BillingCode.ERROR)
    }

    override fun acknowledge(token: String, done: (BillingCode) -> Unit) {
        client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(token).build()) { done(it.code()) }
    }

    /** Play Billing 8+ may list several purchase options for one product; Duovue Pro has one, the first is it. */
    private fun ProductDetails.offer(): ProductDetails.OneTimePurchaseOfferDetails? =
        oneTimePurchaseOfferDetailsList?.firstOrNull() ?: oneTimePurchaseOfferDetails

    private companion object {
        const val TAG = "DuovueBilling"

        fun BillingResult.code(): BillingCode = when (responseCode) {
            BillingResponseCode.OK -> BillingCode.OK
            BillingResponseCode.USER_CANCELED -> BillingCode.USER_CANCELED
            BillingResponseCode.ITEM_ALREADY_OWNED -> BillingCode.ITEM_ALREADY_OWNED
            BillingResponseCode.ITEM_UNAVAILABLE -> BillingCode.ITEM_UNAVAILABLE
            BillingResponseCode.BILLING_UNAVAILABLE, BillingResponseCode.FEATURE_NOT_SUPPORTED -> BillingCode.BILLING_UNAVAILABLE
            BillingResponseCode.SERVICE_UNAVAILABLE, BillingResponseCode.SERVICE_DISCONNECTED, BillingResponseCode.NETWORK_ERROR -> BillingCode.SERVICE_UNAVAILABLE
            else -> BillingCode.ERROR
        }

        fun Purchase.toOwned() = OwnedPurchase(
            products = products,
            state = when (purchaseState) {
                Purchase.PurchaseState.PURCHASED -> OwnedPurchase.State.PURCHASED
                Purchase.PurchaseState.PENDING -> OwnedPurchase.State.PENDING
                else -> OwnedPurchase.State.UNKNOWN
            },
            acknowledged = isAcknowledged,
            token = purchaseToken,
            originalJson = originalJson,
            signature = signature,
        )
    }
}
