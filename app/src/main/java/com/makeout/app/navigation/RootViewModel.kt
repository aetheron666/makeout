package com.makeout.app.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeout.app.core.chat.NexconnChatManager
import com.makeout.app.core.common.AppResult
import com.makeout.app.data.discovery.DiscoveryPrefetchManager
import com.makeout.app.domain.repository.AuthRepository
import com.makeout.app.domain.repository.BadgeCounts
import com.makeout.app.domain.repository.BadgeRepository
import com.makeout.app.domain.repository.BadgeSection
import com.makeout.app.domain.repository.ProfileRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

sealed interface RootState {
    data object Loading : RootState
    data class Ready(val destination: String) : RootState
}

/** A foreground like/match arrived while the app was open. */
data class ActivityBanner(val section: BadgeSection, val count: Int)

/**
 * New activity only. A rise in a count is the signal; an unchanged or shrinking
 * count is not, so reopening the app or marking a section seen never announces
 * old activity. Matches win when both rise together, because a match is the
 * stronger event and points at the list the member actually wants to open.
 */
internal fun activityBannerFor(previous: BadgeCounts, counts: BadgeCounts): ActivityBanner? = when {
    counts.matches > previous.matches -> ActivityBanner(BadgeSection.MATCHES, counts.matches)
    counts.likes > previous.likes -> ActivityBanner(BadgeSection.LIKES, counts.likes)
    else -> null
}

/**
 * Owns the only decision that matters at launch: authenticated (Discover or
 * Onboarding) or not (Welcome). There is no guest shell: an unauthenticated
 * member can only reach the welcome and legal screens.
 */
@HiltViewModel
class RootViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val profileRepository: ProfileRepository,
    private val badgeRepository: BadgeRepository,
    private val nexconnChat: NexconnChatManager,
    private val discoveryPrefetch: DiscoveryPrefetchManager,
) : ViewModel() {

    private val _state = MutableStateFlow<RootState>(RootState.Loading)
    val state: StateFlow<RootState> = _state.asStateFlow()

    /** Persisted last-known counts; replaced by the server on every refresh. */
    val badges: StateFlow<BadgeCounts> = badgeRepository.counts
        .stateIn(viewModelScope, SharingStarted.Eagerly, BadgeCounts())

    private val _activityBanner = MutableStateFlow<ActivityBanner?>(null)
    val activityBanner: StateFlow<ActivityBanner?> = _activityBanner.asStateFlow()

    private var badgeJob: Job? = null
    private var bannerArmed = false
    private var lastBadges: BadgeCounts? = null

    init {
        resolve()
        viewModelScope.launch {
            // Deltas only: the persisted count is the baseline, so reopening the
            // app does not replay old activity as if it just happened.
            badges.collect { counts ->
                val previous = lastBadges
                lastBadges = counts
                if (!bannerArmed || previous == null) return@collect
                val banner = activityBannerFor(previous, counts)
                if (banner != null) _activityBanner.value = banner
            }
        }
        viewModelScope.launch {
            authRepository.session.collect { session ->
                if (session == null) signedOut() else resolve()
            }
        }
        viewModelScope.launch {
            // Completing onboarding flips the shell into the main tabs.
            profileRepository.myProfile.collect { profile ->
                val ready = _state.value as? RootState.Ready ?: return@collect
                if (profile != null && profile.onboardingCompleted && ready.destination == Routes.ONBOARDING) {
                    _state.value = RootState.Ready(Routes.DISCOVER)
                }
            }
        }
    }

    /**
     * The one reaction to a lost session, whatever ended it: the Profile sign-out,
     * a revoked refresh token, or a cold start with no session at all.
     *
     * Replacing the destination re-keys the NavHost, so the authenticated back
     * stack is gone and Back cannot reopen Profile or Messages.
     */
    private fun signedOut() {
        stopBadgeUpdates()
        nexconnChat.disconnect()
        // No discovery cache may leak into the next account.
        viewModelScope.launch { discoveryPrefetch.clearAll() }

        if ((_state.value as? RootState.Ready)?.destination != Routes.WELCOME) {
            _state.value = RootState.Ready(Routes.WELCOME)
        }
    }

    private fun resolve() {
        viewModelScope.launch {
            val firstResolution = _state.value is RootState.Loading
            val startedAt = System.currentTimeMillis()

            val session = authRepository.session.first()
            if (session == null) {
                finishSplash(firstResolution, startedAt)
                _state.value = RootState.Ready(Routes.WELCOME)
                stopBadgeUpdates()
                nexconnChat.disconnect()
                return@launch
            }

            val profile = when (val result = profileRepository.refresh()) {
                is AppResult.Success -> result.data
                is AppResult.Failure -> profileRepository.restoreCached()
            }
            val destination = if (profile?.onboardingCompleted == true) Routes.DISCOVER else Routes.ONBOARDING

            // Spend the splash on the first discovery batch instead of making
            // Discover wait for it. It is bounded: a slow or failed prefetch can
            // never hold the app on the splash screen.
            if (destination == Routes.DISCOVER) {
                withTimeoutOrNull(PREFETCH_BUDGET_MS) { discoveryPrefetch.warmUp() }
            }
            finishSplash(firstResolution, startedAt)

            _state.value = RootState.Ready(destination = destination)
            startBadgeUpdates()
            syncChatTransport()
        }
    }

    /**
     * Holds the branded screen only long enough for its one-shot entrance to be
     * seen on first resolution. Returning from a background process is not
     * delayed, and prefetch work is never awaited beyond [PREFETCH_BUDGET_MS].
     */
    private suspend fun finishSplash(firstResolution: Boolean, startedAt: Long) {
        if (!firstResolution) return
        val elapsed = System.currentTimeMillis() - startedAt
        delay((MIN_SPLASH_MS - elapsed).coerceAtLeast(0))
    }

    private fun startBadgeUpdates() {
        if (badgeJob?.isActive == true) return
        badgeJob = viewModelScope.launch {
            badgeRepository.refresh()
            // Arm the foreground banner only after the baseline refresh, so
            // existing likes/matches are not announced as brand-new.
            lastBadges = badges.value
            bannerArmed = true
            // Realtime is a hint, not the data: every signal runs a query so a
            // duplicated or dropped event can never desynchronise the counts.
            badgeRepository.signals().collect { badgeRepository.refresh() }
        }
    }

    private fun stopBadgeUpdates() {
        badgeJob?.cancel()
        badgeJob = null
        bannerArmed = false
        lastBadges = null
        _activityBanner.value = null
        viewModelScope.launch { badgeRepository.refresh() }
    }

    /** Connects Nexconn only when the backend advertises it and a key exists. */
    private fun syncChatTransport() {
        viewModelScope.launch {
            if (authRepository.session.first() == null) {
                nexconnChat.disconnect()
            } else {
                nexconnChat.connectIfEnabled()
            }
        }
    }

    fun dismissActivityBanner() {
        _activityBanner.value = null
    }

    /** Called on every app resume: reconciliation without relying on Realtime. */
    fun refreshBadges() {
        viewModelScope.launch { badgeRepository.refresh() }
    }

    fun markSectionSeen(section: BadgeSection) {
        viewModelScope.launch { badgeRepository.markSeen(section) }
    }

    private companion object {
        /** Covers the splash entrance animation without an artificial hold. */
        const val MIN_SPLASH_MS = 650L

        /** Discovery warm-up budget; Discover itself stays responsive after it. */
        const val PREFETCH_BUDGET_MS = 1_500L
    }
}
