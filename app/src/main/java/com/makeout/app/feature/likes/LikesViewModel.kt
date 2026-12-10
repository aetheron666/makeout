package com.makeout.app.feature.likes

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeout.app.ads.AdsManager
import com.makeout.app.ads.RewardResult
import com.makeout.app.core.common.AppResult
import com.makeout.app.domain.model.AdPlacement
import com.makeout.app.domain.model.LikerEntry
import com.makeout.app.domain.model.SwipeAction
import com.makeout.app.domain.model.ViewerEntry
import com.makeout.app.domain.repository.AdsRepository
import com.makeout.app.domain.repository.DiscoveryRepository
import com.makeout.app.domain.repository.HeartsRepository
import com.makeout.app.domain.repository.LikesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LikesViewModel @Inject constructor(
    private val likesRepository: LikesRepository,
    private val discoveryRepository: DiscoveryRepository,
    private val adsRepository: AdsRepository,
    private val adsManager: AdsManager,
    private val heartsRepository: HeartsRepository,
) : ViewModel() {

    enum class Tab { LIKES, VIEWS }

    data class UiState(
        val tab: Tab = Tab.LIKES,
        val likes: List<LikerEntry> = emptyList(),
        val totalLikes: Int = 0,
        val superLikeTotal: Int = 0,
        val views: List<ViewerEntry> = emptyList(),
        val revealLimit: Int = 0,
        val loading: Boolean = true,
        val unlocking: Boolean = false,
        val error: String? = null,
        val message: String? = null,
        /** Server catalogue + balance for Heart unlocking. */
        val unlockCost: Int? = null,
        val heartsBalance: Int = 0,
        val unlockedUserIds: Set<String> = emptySet(),
        val showWalletPrompt: Boolean = false,
        /** Server reward for one verified rewarded video, shown in the earn copy. */
        val adReward: Int? = null,
        /** The profile awaiting the 10-Heart confirmation. */
        val pendingUnlock: LikerEntry? = null,
        /** The balance is short; the dialog offers the Earn Hearts flow. */
        val unlockInsufficient: Boolean = false,
        val earning: Boolean = false,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            load()
            loadHearts()
            adsManager.preloadRewarded()
        }
    }

    fun setTab(tab: Tab) {
        _state.update { it.copy(tab = tab) }
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = it.likes.isEmpty() && it.views.isEmpty(), error = null) }
            when (val likes = likesRepository.likes()) {
                is AppResult.Success -> _state.update {
                    it.copy(
                        likes = likes.data.likes,
                        totalLikes = likes.data.total,
                        superLikeTotal = likes.data.superLikeTotal,
                        revealLimit = likes.data.revealLimit,
                        loading = false,
                    )
                }
                is AppResult.Failure -> _state.update {
                    it.copy(loading = false, error = likes.error.message)
                }
            }
            when (val views = likesRepository.views()) {
                is AppResult.Success -> _state.update {
                    it.copy(views = views.data.views, loading = false)
                }
                is AppResult.Failure -> Unit
            }
        }
    }

    fun likeBack(userId: String) {
        viewModelScope.launch {
            _state.update { it.copy(likes = it.likes.filterNot { liker -> liker.userId == userId }) }
            when (val result = discoveryRepository.swipe(userId, SwipeAction.LIKE)) {
                is AppResult.Success -> {
                    if (result.data.matched) {
                        _state.update { it.copy(message = "It's a match! Find them in Matches.") }
                    }
                    load()
                }
                is AppResult.Failure -> _state.update { it.copy(error = result.error.message) }
            }
        }
    }

    private fun loadHearts() {
        viewModelScope.launch {
            when (val result = heartsRepository.wallet()) {
                is AppResult.Success -> _state.update {
                    it.copy(
                        unlockCost = result.data.unlockCost,
                        heartsBalance = result.data.balance,
                        unlockedUserIds = result.data.unlockedUserIds,
                        adReward = result.data.adReward,
                        unlockInsufficient = it.pendingUnlock != null &&
                            result.data.balance < (result.data.unlockCost ?: DEFAULT_UNLOCK_COST),
                    )
                }
                is AppResult.Failure -> Unit
            }
        }
    }

    /** Asks for confirmation before any Hearts are spent. */
    fun requestUnlock(liker: LikerEntry) {
        _state.update {
            it.copy(
                pendingUnlock = liker,
                unlockInsufficient = it.heartsBalance < (it.unlockCost ?: DEFAULT_UNLOCK_COST),
                message = null,
            )
        }
    }

    fun cancelUnlock() = _state.update { it.copy(pendingUnlock = null, unlockInsufficient = false) }

    fun confirmUnlock() {
        val liker = _state.value.pendingUnlock ?: return
        unlockWithHearts(liker.userId)
    }

    /**
     * Reveals one genuine incoming liker with Hearts. The server checks that the
     * person really liked you and never charges for an already-unlocked profile,
     * so the client only reflects the answer.
     */
    fun unlockWithHearts(userId: String) {
        if (_state.value.unlocking) return
        viewModelScope.launch {
            _state.update { it.copy(unlocking = true, error = null, message = null) }
            when (val result = heartsRepository.unlockLiker(userId)) {
                is AppResult.Success -> {
                    val spend = result.data
                    if (spend.ok) {
                        _state.update {
                            it.copy(
                                unlocking = false,
                                pendingUnlock = null,
                                unlockInsufficient = false,
                                heartsBalance = spend.balance.coerceAtLeast(0),
                                unlockedUserIds = it.unlockedUserIds + userId,
                                message = "Unlocked. Their profile is now visible.",
                            )
                        }
                        load()
                        loadHearts()
                    } else {
                        _state.update { state ->
                            val short = spend.code == "insufficient_hearts"
                            state.copy(
                                unlocking = false,
                                unlockInsufficient = short,
                                // Keep the dialog open on a short balance so the
                                // member can earn more without hunting for it.
                                pendingUnlock = if (short) state.pendingUnlock else null,
                                message = when (spend.code) {
                                    "insufficient_hearts" ->
                                        "Not enough Hearts. Watch a rewarded video to earn " +
                                            "${state.adReward ?: DEFAULT_AD_REWARD} Hearts."
                                    "not_a_liker" -> "That like is no longer available."
                                    "feature_disabled" -> "Heart unlocks are unavailable right now."
                                    else -> "That couldn't be unlocked. Please try again."
                                },
                                showWalletPrompt = short,
                            )
                        }
                    }
                }
                is AppResult.Failure -> _state.update {
                    it.copy(unlocking = false, error = result.error.message)
                }
            }
        }
    }

    fun dismissWalletPrompt() = _state.update { it.copy(showWalletPrompt = false) }

    /**
     * Earn flow inside Likes: open a verified ad session and wait for AdMob's
     * signed server callback. Nothing is credited by the client.
     */
    fun earnHearts(activity: Activity) {
        if (_state.value.earning) return
        viewModelScope.launch {
            _state.update { it.copy(earning = true, error = null, message = null) }
            val session = when (val result = heartsRepository.beginAdSession(null)) {
                is AppResult.Success -> result.data
                is AppResult.Failure -> {
                    _state.update { it.copy(earning = false, error = result.error.message) }
                    return@launch
                }
            }
            when (val shown = adsManager.showRewarded(activity, session.nonce)) {
                RewardResult.Earned -> {
                    val verified = awaitHeartVerification(session.nonce)
                    _state.update {
                        it.copy(
                            earning = false,
                            message = if (verified) {
                                "Hearts credited. Balance updated."
                            } else {
                                "Reward pending verification. Hearts appear as soon as AdMob confirms."
                            },
                        )
                    }
                    loadHearts()
                }
                RewardResult.Dismissed -> _state.update {
                    it.copy(earning = false, message = "Ad closed early, so no Hearts were awarded.")
                }
                RewardResult.NotReady -> _state.update {
                    it.copy(earning = false, message = "No ad available right now. Try again in a moment.")
                }
                RewardResult.Disabled -> _state.update {
                    it.copy(earning = false, message = "Ads are disabled in this build.")
                }
                is RewardResult.Failed -> _state.update {
                    it.copy(earning = false, error = "Ad failed: ${shown.message}")
                }
            }
        }
    }

    private suspend fun awaitHeartVerification(nonce: String): Boolean {
        repeat(8) {
            delay(1_500)
            when (val status = heartsRepository.adStatus(nonce)) {
                is AppResult.Success -> {
                    if (status.data.verified) return true
                    if (status.data.rejected) return false
                }
                is AppResult.Failure -> Unit
            }
        }
        return false
    }

    fun passLiker(userId: String) {
        viewModelScope.launch {
            _state.update { it.copy(likes = it.likes.filterNot { liker -> liker.userId == userId }) }
            discoveryRepository.swipe(userId, SwipeAction.PASS)
        }
    }

    /**
     * Reward flow: claim -> ad -> server-side verification poll -> redeem.
     * The client never grants anything itself; if verification does not arrive
     * within the window we say so instead of pretending it worked.
     */
    fun unlockWithAd(activity: Activity) {
        val placement = if (_state.value.tab == Tab.LIKES) AdPlacement.LIKES_REWARDED else AdPlacement.VIEWS_REWARDED
        viewModelScope.launch {
            _state.update { it.copy(unlocking = true, error = null, message = null) }

            val claim = when (val result = adsRepository.createClaim(placement)) {
                is AppResult.Success -> result.data
                is AppResult.Failure -> {
                    _state.update { it.copy(unlocking = false, error = result.error.message) }
                    return@launch
                }
            }

            when (val shown = adsManager.showRewarded(activity, claim.customData)) {
                RewardResult.Earned -> {
                    val verified = awaitVerification(claim.claimId)
                    if (!verified) {
                        _state.update {
                            it.copy(
                                unlocking = false,
                                message = "Ad finished, but the reward couldn't be verified yet. It will appear shortly.",
                            )
                        }
                        return@launch
                    }
                    when (val redeemed = adsRepository.redeem(placement)) {
                        is AppResult.Success -> {
                            _state.update {
                                it.copy(unlocking = false, message = "${redeemed.data} more revealed")
                            }
                            load()
                        }
                        is AppResult.Failure -> _state.update {
                            it.copy(unlocking = false, error = redeemed.error.message)
                        }
                    }
                }
                RewardResult.Dismissed -> _state.update { it.copy(unlocking = false) }
                RewardResult.NotReady -> _state.update {
                    it.copy(unlocking = false, message = "No ad available right now. Try again in a moment.")
                }
                RewardResult.Disabled -> _state.update {
                    it.copy(unlocking = false, message = "Ads are disabled in this build.")
                }
                is RewardResult.Failed -> _state.update {
                    it.copy(unlocking = false, error = "Ad failed: ${shown.message}")
                }
            }
        }
    }

    private suspend fun awaitVerification(claimId: String): Boolean {
        repeat(6) {
            delay(1_500)
            when (val status = adsRepository.checkClaim(claimId)) {
                is AppResult.Success -> if (status.data == com.makeout.app.domain.repository.AdClaimState.VERIFIED) return true
                is AppResult.Failure -> Unit
            }
        }
        return false
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    private companion object {
        /** Fallback copy only; the real values come from the server catalogue. */
        const val DEFAULT_UNLOCK_COST = 30
        const val DEFAULT_AD_REWARD = 30
    }
}
