package com.makeout.app.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Google Play Billing for the five consumable Heart packages.
 *
 * Nothing here grants Hearts. A successful Play purchase only produces a token;
 * [com.makeout.app.domain.repository.HeartsRepository.verifyPurchase] sends that
 * token to the trusted backend, which validates it with the Play Developer API
 * and credits the wallet. Prices shown in the store are always the localized
 * strings Play returns, never a local price table.
 */
@Singleton
class PlayBillingManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** A purchasable package as Google Play currently describes it. */
    data class StoreOffer(
        val productId: String,
        val title: String,
        val formattedPrice: String,
        val priceAmountMicros: Long,
        val currencyCode: String,
    )

    sealed interface PurchaseLaunch {
        /** Play completed the flow; [token] still needs server verification. */
        data class Completed(val token: String, val productIds: List<String>) : PurchaseLaunch
        data object Cancelled : PurchaseLaunch
        /** Cash / delayed payment methods: no credit until Play reports PURCHASED. */
        data object Pending : PurchaseLaunch
        data class Failed(val message: String) : PurchaseLaunch
    }

    private val _offers = MutableStateFlow<Map<String, StoreOffer>>(emptyMap())
    val offers: StateFlow<Map<String, StoreOffer>> = _offers.asStateFlow()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    /**
     * Purchases found by `queryPurchasesAsync` that were completed while the app
     * was closed (or before verification finished). The wallet screen re-verifies
     * them with the backend, which is idempotent on the purchase token.
     */
    private val _recovered = MutableSharedFlow<Purchase>(extraBufferCapacity = 8)
    val recovered: SharedFlow<Purchase> = _recovered.asSharedFlow()

    @Volatile
    private var pending: CompletableDeferred<PurchaseLaunch>? = null

    private val listener = PurchasesUpdatedListener { result, purchases ->
        val deferred = pending ?: return@PurchasesUpdatedListener
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val purchase = purchases?.firstOrNull()
                if (purchase == null) {
                    deferred.complete(PurchaseLaunch.Failed("Google Play returned no purchase."))
                } else {
                    when (purchase.purchaseState) {
                        Purchase.PurchaseState.PURCHASED -> deferred.complete(
                            PurchaseLaunch.Completed(
                                token = purchase.purchaseToken,
                                productIds = purchase.products,
                            ),
                        )
                        Purchase.PurchaseState.PENDING -> deferred.complete(PurchaseLaunch.Pending)
                        else -> deferred.complete(
                            PurchaseLaunch.Failed("Google Play did not complete the purchase."),
                        )
                    }
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> deferred.complete(PurchaseLaunch.Cancelled)
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> deferred.complete(
                PurchaseLaunch.Failed("This package is already being processed. Reopen Hearts in a moment."),
            )
            else -> deferred.complete(
                PurchaseLaunch.Failed(
                    result.debugMessage.ifBlank { "Google Play could not start the purchase." },
                ),
            )
        }
    }

    private val client: BillingClient = BillingClient.newBuilder(context)
        .setListener(listener)
        .enablePendingPurchases()
        .build()

    val isReady: Boolean get() = client.isReady

    /** Connects once; returns false when Play Billing is unavailable (no Play Store). */
    suspend fun connect(): Boolean {
        if (client.isReady) {
            _connected.value = true
            return true
        }
        val connectedNow = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { continuation ->
                client.startConnection(object : BillingClientStateListener {
                    override fun onBillingSetupFinished(billingResult: BillingResult) {
                        if (continuation.isActive) {
                            continuation.resume(
                                billingResult.responseCode == BillingClient.BillingResponseCode.OK,
                            )
                        }
                    }

                    override fun onBillingServiceDisconnected() {
                        _connected.value = false
                    }
                })
            }
        }
        _connected.value = connectedNow
        if (connectedNow) recoverUnconsumedPurchases()
        return connectedNow
    }

    /** Loads localized prices for the server's product ids. */
    suspend fun refreshOffers(productIds: List<String>): Map<String, StoreOffer> {
        if (productIds.isEmpty()) return emptyMap()
        if (!connect()) return emptyMap()

        val products = productIds.map { id ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(id)
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        }
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(products)
            .build()

        val details = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<List<ProductDetails>> { continuation ->
                client.queryProductDetailsAsync(params) { result, list ->
                    if (continuation.isActive) {
                        continuation.resume(
                            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                                list
                            } else {
                                Log.w("PlayBilling", "queryProductDetails: ${result.responseCode} ${result.debugMessage}")
                                emptyList()
                            },
                        )
                    }
                }
            }
        }

        val mapped = details.mapNotNull { detail -> detail.toOffer() }.associateBy { it.productId }
        // A product Play knows about but cannot sell here (draft, no active
        // purchase option, not available in this country) simply does not come
        // back. Name it in the log instead of pretending the price is missing
        // for an unexplained reason.
        val unavailable = productIds.filterNot { it in mapped }
        if (unavailable.isNotEmpty()) {
            Log.w(
                "PlayBilling",
                "not purchasable on this account: ${unavailable.joinToString()} " +
                    "(check product state, purchase option and country availability)",
            )
        }
        // Replace known products' entries so a stale price can never outlive a
        // Play Console change; products Play no longer returns are dropped.
        _offers.value = _offers.value - productIds.toSet() + mapped
        return mapped
    }

    /**
     * Opens the real Google Play purchase sheet and waits for its result.
     * [accountBinding] is the SHA-256 of the member id, echoed back by Google as
     * `obfuscatedExternalAccountId` so the backend can bind the token to them.
     */
    suspend fun launchPurchase(
        activity: Activity,
        productId: String,
        accountBinding: String,
    ): PurchaseLaunch {
        if (!connect()) {
            return PurchaseLaunch.Failed("Google Play Billing is not available on this device.")
        }
        val offer = refreshOffers(listOf(productId))[productId]
            ?: return PurchaseLaunch.Failed("This Heart package is not available on Google Play yet.")

        val details = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<ProductDetails?> { continuation ->
                client.queryProductDetailsAsync(
                    QueryProductDetailsParams.newBuilder()
                        .setProductList(
                            listOf(
                                QueryProductDetailsParams.Product.newBuilder()
                                    .setProductId(offer.productId)
                                    .setProductType(BillingClient.ProductType.INAPP)
                                    .build(),
                            ),
                        )
                        .build(),
                ) { result, list ->
                    if (continuation.isActive) {
                        continuation.resume(
                            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                                list.firstOrNull()
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        } ?: return PurchaseLaunch.Failed("This Heart package is not available right now.")

        val deferred = CompletableDeferred<PurchaseLaunch>()
        pending = deferred

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(details)
                        .build(),
                ),
            )
            .setObfuscatedAccountId(accountBinding)
            .build()

        val launch = withContext(Dispatchers.Main) { client.launchBillingFlow(activity, flowParams) }
        if (launch.responseCode != BillingClient.BillingResponseCode.OK) {
            pending = null
            return PurchaseLaunch.Failed(
                launch.debugMessage.ifBlank { "Google Play could not open the purchase sheet." },
            )
        }

        val result = withTimeoutOrNull(5 * 60_000) { deferred.await() }
        pending = null
        return result ?: PurchaseLaunch.Failed(
            "Google Play did not return a result. If you were charged, Hearts appear after verification.",
        )
    }

    /** Consumes a credited token so the same package can be purchased again. */
    suspend fun consume(purchaseToken: String): Boolean = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { continuation ->
            client.consumeAsync(
                ConsumeParams.newBuilder().setPurchaseToken(purchaseToken).build(),
            ) { result, _ ->
                if (continuation.isActive) {
                    continuation.resume(result.responseCode == BillingClient.BillingResponseCode.OK)
                }
            }
        }
    }

    private suspend fun recoverUnconsumedPurchases() {
        val purchases = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<List<Purchase>> { continuation ->
                client.queryPurchasesAsync(
                    QueryPurchasesParams.newBuilder()
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build(),
                ) { result, list ->
                    if (continuation.isActive) {
                        continuation.resume(
                            if (result.responseCode == BillingClient.BillingResponseCode.OK) list else emptyList(),
                        )
                    }
                }
            }
        }
        purchases
            .filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
            .forEach { _recovered.tryEmit(it) }
    }

    /**
     * Maps the eligible one-time purchase option Play returned.
     *
     * Billing 7.1.1 (the installed version — not upgraded for this release)
     * exposes the eligible one-time product as a single offer object. `null`
     * means the product has no active Buy option for this account/country, so
     * it is reported as not purchasable instead of being given a made-up price.
     * The displayed price is always Play's `formattedPrice`, never a local table.
     */
    private fun ProductDetails.toOffer(): StoreOffer? {
        val oneTime = oneTimePurchaseOfferDetails ?: return null
        return StoreOffer(
            productId = productId,
            title = name,
            formattedPrice = oneTime.formattedPrice,
            priceAmountMicros = oneTime.priceAmountMicros,
            currencyCode = oneTime.priceCurrencyCode,
        )
    }

    companion object {
        /** Stable, non-reversible member binding attached to the Play flow. */
        fun accountBinding(userId: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(userId.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xFF) }
        }
    }
}
