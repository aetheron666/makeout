package com.makeout.app.feature.discovery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeout.app.core.common.AppResult
import com.makeout.app.core.datastore.PreferencesStore
import com.makeout.app.core.location.LocationProvider
import com.makeout.app.data.discovery.DiscoveryPrefetchManager
import com.makeout.app.domain.model.DiscoveryFilters
import com.makeout.app.domain.model.DiscoveryIntent
import com.makeout.app.domain.model.DiscoveryProfile
import com.makeout.app.domain.model.FeedPage
import com.makeout.app.domain.model.GenderIdentity
import com.makeout.app.domain.model.GeoFix
import com.makeout.app.domain.model.SuperLikeStatus
import com.makeout.app.domain.model.SwipeAction
import com.makeout.app.domain.model.UsageQuota
import com.makeout.app.domain.repository.BadgeRepository
import com.makeout.app.domain.repository.DiscoveryRepository
import com.makeout.app.domain.repository.FeedMode
import com.makeout.app.domain.repository.HeartsRepository
import com.makeout.app.domain.repository.ProfileRepository
import com.makeout.app.domain.usecase.DiscoveryRules
import com.makeout.app.domain.usecase.SuperLikeCopy
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class MatchCelebration(
    val matchId: String,
    val conversationId: String?,
    val otherName: String,
    val otherUserId: String,
    val otherPhoto: com.makeout.app.domain.model.ProfilePhoto?,
    val myPhoto: com.makeout.app.domain.model.ProfilePhoto?,
)

@HiltViewModel
class DiscoveryViewModel @Inject constructor(
    private val discoveryRepository: DiscoveryRepository,
    private val prefetch: DiscoveryPrefetchManager,
    private val heartsRepository: HeartsRepository,
    private val profileRepository: ProfileRepository,
    private val preferencesStore: PreferencesStore,
    private val badgeRepository: BadgeRepository,
    private val locationProvider: LocationProvider,
) : ViewModel() {

    data class UiState(
        val deck: List<DiscoveryProfile> = emptyList(),
        val index: Int = 0,
        val loading: Boolean = true,
        val refreshing: Boolean = false,
        val error: String? = null,
        val message: String? = null,
        val mode: FeedMode = FeedMode.FOR_YOU,
        val quota: UsageQuota? = null,
        val filters: DiscoveryFilters = DiscoveryFilters(),
        val filtersOpen: Boolean = false,
        val celebration: MatchCelebration? = null,
        val likesRemainingLabel: String? = null,
        /** Nearby answered but this member has no stored position yet. */
        val needsLocation: Boolean = false,
        /** The radius the server actually applied (never above 20 km). */
        val radiusMeters: Int = 20_000,
        /** The member declined the system location prompt or no fix was found. */
        val locationNotice: String? = null,
        /** Server-controlled weekly Super Like entitlement. */
        val superLikeStatus: SuperLikeStatus? = null,
        /** Live wallet balance for the Discover toolbar chip; null until read. */
        val heartsBalance: Int? = null,
    ) {
        val current: DiscoveryProfile? get() = deck.getOrNull(index)
        val next: DiscoveryProfile? get() = deck.getOrNull(index + 1)
        val exhausted: Boolean get() = !loading && index >= deck.size
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val profile = profileRepository.myProfile.first()
            if (profile != null) {
                _state.update {
                    it.copy(
                        filters = DiscoveryFilters(
                            intent = profile.intent,
                            minAge = 18,
                            maxAge = 45,
                        ),
                    )
                }
            }
            // The splash has usually warmed this queue already, so this is
            // a local read rather than a second network round trip.
            loadFeed(force = false)
            loadQuota()
            loadSuperLikeStatus()
            refreshHearts()
        }
    }

    /** Keeps the Home heart counter honest on every resume. */
    fun refreshHearts() {
        viewModelScope.launch {
            when (val result = heartsRepository.wallet()) {
                is AppResult.Success -> _state.update { it.copy(heartsBalance = result.data.balance) }
                is AppResult.Failure -> Unit
            }
        }
    }

    fun loadSuperLikeStatus() {
        viewModelScope.launch {
            when (val result = discoveryRepository.superLikeStatus()) {
                is AppResult.Success -> _state.update { it.copy(superLikeStatus = result.data) }
                is AppResult.Failure -> Unit
            }
        }
    }

    /** Last fix granted in this session; sent with each Nearby query. */
    private var lastFix: GeoFix? = null

    /**
     * Switches feed mode. [location] is supplied only when the member grants
     * location for Nearby; passing it also retries a previous "no location"
     * answer, which is why re-selecting Nearby is not always a no-op.
     */
    fun setMode(mode: FeedMode, location: GeoFix? = null) {
        if (location != null) lastFix = location
        val sameMode = _state.value.mode == mode
        if (sameMode && location == null && !_state.value.needsLocation) return

        _state.update {
            it.copy(
                mode = mode,
                loading = true,
                index = 0,
                deck = emptyList(),
                error = null,
                needsLocation = false,
            )
        }
        // A mode switch serves that mode's own queue; For You and Nearby
        // never share cached cards.
        loadFeed(force = false)
    }

    fun loadFeed(force: Boolean = false) {
        viewModelScope.launch {
            _state.update { it.copy(loading = it.deck.isEmpty(), refreshing = it.deck.isNotEmpty(), error = null) }
            val mode = _state.value.mode
            when (val result = prefetch.start(mode, lastFix.takeIf { mode == FeedMode.NEARBY }, reset = force)) {
                is AppResult.Success -> applyPage(result.data, mode, replace = true)
                is AppResult.Failure -> _state.update {
                    it.copy(loading = false, refreshing = false, error = result.error.message)
                }
            }
        }
    }

    private fun applyPage(page: FeedPage, mode: FeedMode, replace: Boolean) {
        _state.update { current ->
            val known = if (replace) emptySet() else current.deck.map { it.id }.toSet()
            val incoming = page.profiles.filter { it.id !in known }
            // Nearby eligibility is decided by the server; client filters could
            // only hide results, never widen them.
            val visible = if (mode == FeedMode.NEARBY) incoming
            else DiscoveryRules.sanitizeFeed(profiles = incoming, filters = current.filters)
            current.copy(
                deck = if (replace) visible else current.deck + visible,
                index = if (replace) 0 else current.index,
                loading = false,
                refreshing = false,
                error = null,
                needsLocation = page.needsLocation,
                radiusMeters = page.radiusMeters,
            )
        }
    }

    /**
     * Records one served card. The eighth card of a batch starts the next ten in
     * the background while the two still-cached cards are served normally.
     */
    private fun consumeCard(profileId: String) {
        viewModelScope.launch {
            val mode = _state.value.mode
            val location = lastFix.takeIf { mode == FeedMode.NEARBY }
            val appended = prefetch.consume(mode, profileId, location)
            if (appended) {
                applyPage(prefetchPage(mode), mode, replace = false)
                return@launch
            }
            if (_state.value.index < _state.value.deck.size) return@launch
            if (prefetch.isExhausted(mode)) return@launch
            when (val result = prefetch.more(mode, location)) {
                is AppResult.Success -> applyPage(result.data, mode, replace = false)
                is AppResult.Failure -> Unit
            }
        }
    }

    private fun prefetchPage(mode: FeedMode) = FeedPage(
        profiles = prefetch.snapshot(mode),
        nextCursor = null,
        radiusMeters = _state.value.radiusMeters,
        needsLocation = _state.value.needsLocation,
    )

    fun loadQuota() {
        viewModelScope.launch {
            when (val result = discoveryRepository.quota()) {
                is AppResult.Success -> _state.update { it.copy(quota = result.data) }
                is AppResult.Failure -> Unit
            }
        }
    }

    fun onCardShown(profile: DiscoveryProfile) {
        viewModelScope.launch { discoveryRepository.recordView(profile.id) }
    }

    fun like() = swipe(SwipeAction.LIKE)

    fun pass() = swipe(SwipeAction.PASS)

    /**
     * Super Like. The server owns the weekly entitlement; the client only
     * dispatches with a fresh idempotency key and reflects the answer.
     *
     * The card is advanced optimistically for a responsive gesture and restored
     * if the server refuses, so a stale local entitlement check can never make a
     * profile disappear without a Super Like being recorded.
     */
    fun superLike() {
        val current = _state.value.current ?: return
        if (inFlightTarget == current.id) return
        // A double tap is two taps: the deck advances between them, so guarding
        // only the target id would let the second tap Super Like the *next*
        // person. This lock makes one recognised gesture one request.
        if (superLikeLocked) return

        // No local entitlement gate: after the free weekly use the server
        // charges 30 Hearts. An early client block would make paid Super Likes
        // impossible, and a stale local balance must never decide a purchase.
        inFlightTarget = current.id
        superLikeLocked = true
        _state.update { it.copy(index = it.index + 1, message = null) }
        consumeCard(current.id)
        viewModelScope.launch {
            when (val result = discoveryRepository.superLike(current.id, UUID.randomUUID().toString())) {
                is AppResult.Success -> {
                    val outcome = result.data
                    if (outcome.ok) {
                        if (outcome.matched && outcome.matchId != null) {
                            val myPhoto = profileRepository.myProfile.first()?.primaryPhoto
                            _state.update {
                                it.copy(
                                    celebration = MatchCelebration(
                                        matchId = outcome.matchId,
                                        conversationId = outcome.conversationId,
                                        otherName = current.displayName,
                                        otherUserId = current.id,
                                        otherPhoto = current.primaryPhoto,
                                        myPhoto = myPhoto,
                                    ),
                                    superLikeStatus = it.superLikeStatus?.copy(
                                        available = false,
                                        nextAvailableAt = outcome.nextAvailableAt,
                                        heartsBalance = outcome.balance ?: it.superLikeStatus.heartsBalance,
                                    ) ?: SuperLikeStatus(
                                        available = false,
                                        nextAvailableAt = outcome.nextAvailableAt,
                                        windowDays = 7,
                                    ),
                                )
                            }
                        } else {
                            _state.update {
                                it.copy(
                                    message = SuperLikeCopy.sent(
                                        matched = false,
                                        heartsSpent = outcome.heartsSpent,
                                    ),
                                    superLikeStatus = it.superLikeStatus?.copy(
                                        available = false,
                                        nextAvailableAt = outcome.nextAvailableAt,
                                        heartsBalance = outcome.balance ?: it.superLikeStatus.heartsBalance,
                                    ) ?: SuperLikeStatus(
                                        available = false,
                                        nextAvailableAt = outcome.nextAvailableAt,
                                        windowDays = 7,
                                    ),
                                )
                            }
                        }
                        badgeRepository.refresh()
                    } else {
                        _state.update {
                            it.copy(
                                index = (it.index - 1).coerceAtLeast(0),
                                message = SuperLikeCopy.failure(outcome.code),
                            )
                        }
                        loadSuperLikeStatus()
                    }
                }
                is AppResult.Failure -> {
                    _state.update {
                        it.copy(
                            index = (it.index - 1).coerceAtLeast(0),
                            message = result.error.message,
                        )
                    }
                }
            }
            inFlightTarget = null
            superLikeLocked = false
        }
    }

    /** One in-flight action per card: a gesture can never dispatch twice. */
    private var inFlightTarget: String? = null

    /** One Super Like request at a time, across cards. */
    private var superLikeLocked = false

    private fun swipe(action: SwipeAction) {
        val current = _state.value.current
        if (current == null) {
            loadFeed(force = true)
            return
        }
        if (inFlightTarget == current.id) return

        // Advance optimistically; the server call resolves in the background.
        inFlightTarget = current.id
        _state.update { it.copy(index = it.index + 1, message = null) }
        consumeCard(current.id)
        viewModelScope.launch {
            try {
            when (val result = discoveryRepository.swipe(current.id, action)) {
                is AppResult.Success -> {
                    val outcome = result.data
                    if (outcome.matched) badgeRepository.refresh()
                    if (outcome.matched && outcome.matchId != null) {
                        val myPhoto = profileRepository.myProfile.first()?.primaryPhoto
                        _state.update {
                            it.copy(
                                celebration = MatchCelebration(
                                    matchId = outcome.matchId,
                                    conversationId = outcome.conversationId,
                                    otherName = current.displayName,
                                    otherUserId = current.id,
                                    otherPhoto = current.primaryPhoto,
                                    myPhoto = myPhoto,
                                ),
                                quota = it.quota?.copy(likesUsed = (it.quota?.likesUsed ?: 0) + if (action == SwipeAction.LIKE) 1 else 0),
                            )
                        }
                    } else if (action == SwipeAction.LIKE) {
                        _state.update {
                            it.copy(
                                likesRemainingLabel = "${outcome.likesRemaining} likes left today",
                                quota = it.quota?.copy(likesUsed = (it.quota?.likesUsed ?: 0) + 1),
                            )
                        }
                    }
                }
                is AppResult.Failure -> _state.update {
                    it.copy(
                        error = result.error.message,
                        index = (it.index - 1).coerceAtLeast(0),
                    )
                }
            }
            } finally {
                inFlightTarget = null
            }
        }
    }

    fun dismissCelebration() = _state.update { it.copy(celebration = null) }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    fun openFilters() = _state.update { it.copy(filtersOpen = true) }

    fun closeFilters() = _state.update { it.copy(filtersOpen = false) }

    fun applyFilters(filters: DiscoveryFilters) {
        _state.update { it.copy(filters = filters, filtersOpen = false, loading = true, deck = emptyList(), index = 0) }
        // Cached cards were selected under the old rules; none of them may
        // survive into a differently-filtered queue.
        prefetch.reset(_state.value.mode)
        viewModelScope.launch {
            preferencesStore.setDiscoveryIntent(filters.intent)
            profileRepository.updateFilters(filters)
            loadFeed(force = true)
        }
    }

    /** True when the runtime permission is already granted. */
    fun hasLocationPermission(): Boolean = locationProvider.hasPermission()

    /**
     * Reads one foreground fix and switches to Nearby. Called only from an
     * explicit member action, never at launch or during onboarding.
     */
    fun enableNearby() {
        viewModelScope.launch {
            val fix = locationProvider.currentFix()
            if (fix == null) {
                _state.update {
                    it.copy(
                        mode = FeedMode.FOR_YOU,
                        locationNotice = "We couldn't get your location. Check that location is on, then try Nearby again.",
                    )
                }
                return@launch
            }
            setMode(FeedMode.NEARBY, fix)
        }
    }

    /** The system prompt was declined; stay on For you rather than guessing. */
    fun onLocationDenied() {
        _state.update {
            it.copy(
                mode = FeedMode.FOR_YOU,
                loading = false,
                locationNotice = "Nearby needs location to show people within 20 km. You can enable it in Settings any time.",
            )
        }
        loadFeed(force = true)
    }

    fun dismissLocationNotice() = _state.update { it.copy(locationNotice = null) }

    /** "Return to For you" from the Nearby empty state. */
    fun backToForYou() {
        _state.update { it.copy(locationNotice = null) }
        setMode(FeedMode.FOR_YOU)
    }

    /** Empty-state shortcut: widen the radius instead of hiding behind filters. */
    fun increaseDistance() {
        val current = _state.value.filters
        val next = current.copy(
            maxDistanceKm = (current.maxDistanceKm.coerceAtLeast(10) * 2).coerceAtMost(500),
        )
        applyFilters(next)
    }

    fun clearError() = _state.update { it.copy(error = null) }
}
