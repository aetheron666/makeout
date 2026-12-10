package com.makeout.app.feature.hearts

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeout.app.ads.AdsManager
import com.makeout.app.ads.PlayBillingManager
import com.makeout.app.ads.RewardResult
import com.makeout.app.core.common.AppResult
import com.makeout.app.domain.model.DailyRewardStatus
import com.makeout.app.domain.model.HeartStoreProduct
import com.makeout.app.domain.model.HeartTransaction
import com.makeout.app.domain.model.HeartWallet
import com.makeout.app.domain.repository.AuthRepository
import com.makeout.app.domain.repository.HeartsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

/** The rewarded-video state machine shown on the Watch & Earn card. */
enum class AdPhase {
    IDLE,
    LOADING,
    VERIFYING,
    CONFIRMED,
    UNAVAILABLE,
    FAILED,
    COOLDOWN,
}

@HiltViewModel
class HeartsViewModel @Inject constructor(
    private val heartsRepository: HeartsRepository,
    private val adsManager: AdsManager,
    private val authRepository: AuthRepository,
    private val billing: PlayBillingManager,
) : ViewModel() {

    data class UiState(
        val wallet: HeartWallet? = null,
        val daily: DailyRewardStatus? = null,
        val dailyError: String? = null,
        // One failure field per backend read: a wallet, store or ledger problem
        // must never be able to blank the rest of the screen.
        val walletError: String? = null,
        val productsError: String? = null,
        val historyError: String? = null,
        val products: List<HeartStoreProduct> = emptyList(),
        val offers: Map<String, PlayBillingManager.StoreOffer> = emptyMap(),
        val billingReady: Boolean = false,
        val billingChecked: Boolean = false,
        val history: List<HeartTransaction> = emptyList(),
        val historyCursor: Instant? = null,
        val historyHasMore: Boolean = false,
        val historyLoading: Boolean = false,
        val historyExpanded: Boolean = false,
        val loading: Boolean = true,
        val refreshing: Boolean = false,
        val claimingDay: Int? = null,
        val purchasingProductId: String? = null,
        val adPhase: AdPhase = AdPhase.IDLE,
        val adReward: Int? = null,
        val error: String? = null,
        val message: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** Tokens already handed to the backend, so a reconnect cannot retry one. */
    private val verifiedTokens = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            load()
            adsManager.preloadRewarded()
            billing.connect()
            _state.update { it.copy(billingReady = billing.connected.value, billingChecked = true) }
        }

        viewModelScope.launch {
            billing.offers.collect { offers ->
                _state.update { it.copy(offers = offers) }
            }
        }
        viewModelScope.launch {
            billing.connected.collect { ready ->
                _state.update { it.copy(billingReady = ready) }
            }
        }
        // A purchase that completed while the app was closed is recovered here
        // and re-verified server-side (idempotent on the purchase token).
        viewModelScope.launch {
            billing.recovered.collect { purchase ->
                val productId = purchase.products.firstOrNull() ?: return@collect
                if (!verifiedTokens.add(purchase.purchaseToken)) return@collect
                verifyPurchase(productId, purchase.purchaseToken, fromRecovery = true)
            }
        }
    }

    fun load() {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    loading = it.wallet == null,
                    refreshing = it.wallet != null,
                    walletError = null,
                    productsError = null,
                    error = null,
                )
            }

            val walletResult: AppResult<HeartWallet>
            val dailyResult: AppResult<DailyRewardStatus>
            val productsResult: AppResult<List<HeartStoreProduct>>
            coroutineScope {
                val wallet = async { heartsRepository.wallet() }
                val daily = async { heartsRepository.dailyRewardStatus() }
                val products = async { heartsRepository.storeProducts() }
                walletResult = wallet.await()
                dailyResult = daily.await()
                productsResult = products.await()
            }

            when (walletResult) {
                is AppResult.Success -> _state.update {
                    it.copy(wallet = walletResult.data, loading = false, error = null)
                }
                is AppResult.Failure -> _state.update {
                    // Keep any last-known wallet; the screen labels it as stale.
                    it.copy(loading = false, walletError = walletResult.error.message)
                }
            }

            when (dailyResult) {
                is AppResult.Success -> _state.update {
                    it.copy(daily = dailyResult.data, dailyError = null)
                }
                is AppResult.Failure -> _state.update {
                    it.copy(dailyError = dailyResult.error.message)
                }
            }

            when (productsResult) {
                is AppResult.Success -> {
                    _state.update { it.copy(products = productsResult.data, productsError = null) }
                    val offers = billing.refreshOffers(productsResult.data.map { product -> product.productId })
                    _state.update {
                        it.copy(
                            offers = it.offers + offers,
                            billingReady = billing.connected.value,
                            billingChecked = true,
                        )
                    }
                }
                is AppResult.Failure -> _state.update {
                    it.copy(productsError = productsResult.error.message)
                }
            }

            _state.update { it.copy(refreshing = false) }
        }
    }

    /** Balance + track + history after any server-side credit. */
    private suspend fun refreshAfterCredit() {
        when (val wallet = heartsRepository.wallet()) {
            is AppResult.Success -> _state.update { it.copy(wallet = wallet.data) }
            is AppResult.Failure -> Unit
        }
        when (val daily = heartsRepository.dailyRewardStatus()) {
            is AppResult.Success -> _state.update { it.copy(daily = daily.data, dailyError = null) }
            is AppResult.Failure -> Unit
        }
        if (_state.value.historyExpanded || _state.value.history.isNotEmpty()) {
            loadHistory(append = false)
        }
    }

    fun claimReward(day: Int) {
        val current = _state.value
        if (current.claimingDay != null || current.daily?.completed == true) return
        viewModelScope.launch {
            _state.update { it.copy(claimingDay = day, error = null, message = null) }
            when (val result = heartsRepository.claimDailyReward()) {
                is AppResult.Success -> {
                    val claim = result.data
                    if (claim.ok) {
                        _state.update {
                            it.copy(
                                claimingDay = null,
                                message = if (claim.completed) {
                                    "Day ${claim.day} collected: +${claim.hearts} ❤️. All seven welcome rewards are complete!"
                                } else {
                                    "Day ${claim.day} collected: +${claim.hearts} ❤️"
                                },
                            )
                        }
                        refreshAfterCredit()
                    } else {
                        _state.update {
                            it.copy(claimingDay = null, message = claimMessage(claim.code))
                        }
                        // A refusal usually means the track moved on another
                        // device; re-read the authoritative state.
                        when (val daily = heartsRepository.dailyRewardStatus()) {
                            is AppResult.Success -> _state.update { it.copy(daily = daily.data) }
                            is AppResult.Failure -> Unit
                        }
                    }
                }
                is AppResult.Failure -> _state.update {
                    it.copy(claimingDay = null, error = result.error.message)
                }
            }
        }
    }

    private fun claimMessage(code: String?): String = when (code) {
        "too_early" -> "That reward isn't available yet. The next one unlocks 24 hours after your last claim."
        "completed" -> "You've collected all seven welcome rewards."
        "not_eligible" -> "Complete your profile to start your welcome rewards."
        "schedule_missing" -> "Welcome rewards are temporarily unavailable."
        else -> "That reward couldn't be collected. Try again in a moment."
    }

    /**
     * Rewarded video: open a server session, show Google's rewarded ad with the
     * session nonce as custom data, then wait for AdMob's signed SSV callback.
     * The client never credits a balance.
     */
    fun earnHearts(activity: Activity) {
        val current = _state.value
        if (current.adPhase == AdPhase.LOADING || current.adPhase == AdPhase.VERIFYING) return
        if (current.wallet?.adLimitReached == true) {
            _state.update {
                it.copy(
                    adPhase = AdPhase.COOLDOWN,
                    message = "You've reached today's rewarded-video limit. Come back tomorrow.",
                )
            }
            return
        }

        viewModelScope.launch {
            _state.update { it.copy(adPhase = AdPhase.LOADING, error = null, message = "Loading reward…") }

            val session = when (val result = heartsRepository.beginAdSession(null)) {
                is AppResult.Success -> result.data
                is AppResult.Failure -> {
                    _state.update {
                        it.copy(adPhase = AdPhase.UNAVAILABLE, error = result.error.message, message = null)
                    }
                    return@launch
                }
            }
            _state.update { it.copy(adReward = session.rewardAmount) }

            when (val shown = adsManager.showRewarded(activity, session.nonce)) {
                RewardResult.Earned -> {
                    _state.update {
                        it.copy(
                            adPhase = AdPhase.VERIFYING,
                            message = "Verifying your reward…",
                        )
                    }
                    awaitVerification(session.nonce, session.rewardAmount)
                }
                RewardResult.Dismissed -> _state.update {
                    it.copy(adPhase = AdPhase.IDLE, message = "Ad closed early, so no Hearts were awarded.")
                }
                RewardResult.NotReady -> _state.update {
                    it.copy(
                        adPhase = AdPhase.UNAVAILABLE,
                        message = "Advertisement unavailable. Please try again later.",
                    )
                }
                RewardResult.Disabled -> _state.update {
                    it.copy(adPhase = AdPhase.UNAVAILABLE, message = "Ads are disabled in this build.")
                }
                is RewardResult.Failed -> _state.update {
                    it.copy(
                        adPhase = AdPhase.FAILED,
                        error = "Advertisement failed: ${shown.message}",
                        message = null,
                    )
                }
            }
        }
    }

    private suspend fun awaitVerification(nonce: String, rewardAmount: Int) {
        repeat(10) {
            delay(1_500)
            when (val status = heartsRepository.adStatus(nonce)) {
                is AppResult.Success -> {
                    if (status.data.verified) {
                        _state.update {
                            it.copy(
                                adPhase = AdPhase.CONFIRMED,
                                message = "$rewardAmount Hearts added!",
                            )
                        }
                        refreshAfterCredit()
                        return
                    }
                    if (status.data.rejected) {
                        _state.update {
                            it.copy(
                                adPhase = AdPhase.FAILED,
                                message = "The ad reward couldn't be verified, so no Hearts were credited.",
                            )
                        }
                        return
                    }
                }
                is AppResult.Failure -> Unit
            }
        }
        // Honest pending state: no credit is assumed. The refresh control and
        // the next wallet load pick up the balance once AdMob's callback lands.
        _state.update {
            it.copy(
                adPhase = AdPhase.IDLE,
                message = "Still verifying. Pull the refresh button once AdMob confirms; Hearts appear automatically.",
            )
        }
    }

    fun purchase(activity: Activity, productId: String) {
        val current = _state.value
        if (current.purchasingProductId != null) return
        val product = current.products.firstOrNull { it.productId == productId } ?: return
        if (current.offers[productId] == null) {
            _state.update {
                it.copy(
                    error = "This Heart package isn't available from Google Play in this build yet.",
                )
            }
            return
        }

        viewModelScope.launch {
            _state.update {
                it.copy(purchasingProductId = productId, error = null, message = "Opening Google Play…")
            }
            val userId = authRepository.currentUserId()
            if (userId == null) {
                _state.update { it.copy(purchasingProductId = null, error = "Your session expired. Sign in again.") }
                return@launch
            }

            when (
                val launch = billing.launchPurchase(
                    activity,
                    product.productId,
                    PlayBillingManager.accountBinding(userId),
                )
            ) {
                is PlayBillingManager.PurchaseLaunch.Completed -> {
                    verifiedTokens.add(launch.token)
                    verifyPurchase(product.productId, launch.token, fromRecovery = false)
                }
                PlayBillingManager.PurchaseLaunch.Cancelled -> _state.update {
                    it.copy(purchasingProductId = null, message = "Purchase cancelled. You weren't charged.")
                }
                PlayBillingManager.PurchaseLaunch.Pending -> _state.update {
                    it.copy(
                        purchasingProductId = null,
                        message = "Payment pending. Hearts appear after Google Play confirms it.",
                    )
                }
                is PlayBillingManager.PurchaseLaunch.Failed -> _state.update {
                    it.copy(purchasingProductId = null, error = launch.message, message = null)
                }
            }
        }
    }

    private suspend fun verifyPurchase(productId: String, purchaseToken: String, fromRecovery: Boolean) {
        if (!fromRecovery) {
            _state.update { it.copy(message = "Verifying your purchase with Google Play…") }
        }
        when (val result = heartsRepository.verifyPurchase(productId, purchaseToken)) {
            is AppResult.Success -> {
                val receipt = result.data
                if (receipt.ok) {
                    billing.consume(purchaseToken)
                    _state.update {
                        it.copy(
                            purchasingProductId = null,
                            message = if (receipt.duplicate) {
                                "This purchase was already credited."
                            } else {
                                "${receipt.hearts} Hearts added!"
                            },
                        )
                    }
                    refreshAfterCredit()
                } else {
                    _state.update {
                        it.copy(
                            purchasingProductId = null,
                            message = purchaseMessage(receipt.code, receipt.pending),
                        )
                    }
                }
            }
            is AppResult.Failure -> _state.update {
                it.copy(
                    purchasingProductId = null,
                    error = "Purchase verification failed: ${result.error.message}",
                    message = null,
                )
            }
        }
    }

    private fun purchaseMessage(code: String?, pending: Boolean): String = when {
        pending || code == "purchase_pending" ->
            "Payment pending. Hearts appear after Google Play confirms it."
        code == "purchase_owned_by_another_account" ->
            "This purchase belongs to another MakeOut account."
        code == "account_mismatch" || code == "account_not_bound" ->
            "This purchase couldn't be linked to your account. Contact support with your Play receipt."
        code == "play_not_configured" ->
            "Purchases aren't configured on the server yet. No charge was credited."
        code == "purchase_revoked" ->
            "This purchase was refunded, so it can't be credited again."
        code == "play_unavailable" ->
            "Google Play verification is unavailable right now. Try again shortly."
        else -> "The purchase couldn't be verified, so no Hearts were credited."
    }

    fun loadHistory(append: Boolean = false) {
        val current = _state.value
        if (current.historyLoading) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    historyLoading = true,
                    historyError = null,
                    historyCursor = if (append) it.historyCursor else null,
                )
            }
            val before = if (append) _state.value.historyCursor else null
            when (val page = heartsRepository.transactionHistory(limit = 20, before = before)) {
                is AppResult.Success -> _state.update {
                    it.copy(
                        history = if (append) it.history + page.data.transactions else page.data.transactions,
                        historyHasMore = page.data.hasMore,
                        historyCursor = page.data.nextBefore,
                        historyLoading = false,
                        historyError = null,
                    )
                }
                is AppResult.Failure -> _state.update {
                    it.copy(historyLoading = false, historyError = page.error.message)
                }
            }
        }
    }

    fun toggleHistory() {
        val expanded = !_state.value.historyExpanded
        _state.update { it.copy(historyExpanded = expanded) }
        if (expanded && _state.value.history.isEmpty()) loadHistory()
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }
    fun dismissError() = _state.update { it.copy(error = null) }

    fun resetAdPhase() = _state.update {
        if (it.adPhase == AdPhase.CONFIRMED || it.adPhase == AdPhase.FAILED) {
            it.copy(adPhase = AdPhase.IDLE)
        } else {
            it
        }
    }
}
