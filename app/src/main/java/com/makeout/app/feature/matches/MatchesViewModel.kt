package com.makeout.app.feature.matches

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeout.app.core.common.AppResult
import com.makeout.app.domain.model.LikerEntry
import com.makeout.app.domain.model.MatchSummary
import com.makeout.app.domain.model.SwipeAction
import com.makeout.app.domain.repository.BadgeCounts
import com.makeout.app.domain.repository.BadgeRepository
import com.makeout.app.domain.repository.DiscoveryRepository
import com.makeout.app.domain.repository.LikesRepository
import com.makeout.app.domain.repository.MatchSort
import com.makeout.app.domain.repository.MatchesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Matches is the member's relationship home: mutual matches *and* the requests
 * waiting for an answer.
 *
 * Incoming requests were previously only visible in the Likes tab, so a request
 * sent from Search (or from a discovery swipe) had no clear destination and was
 * easy to miss. They are read from the same authoritative source the Likes tab
 * uses — `get_profile_likes`, which derives them from `swipes` — and answered
 * with `submit_swipe`, so a match is still created only by the existing
 * transactional rule on the backend.
 */
@HiltViewModel
class MatchesViewModel @Inject constructor(
    private val matchesRepository: MatchesRepository,
    private val likesRepository: LikesRepository,
    private val discoveryRepository: DiscoveryRepository,
    private val badgeRepository: BadgeRepository,
) : ViewModel() {

    data class UiState(
        val matches: List<MatchSummary> = emptyList(),
        val loading: Boolean = true,
        val error: String? = null,
        val sort: MatchSort = MatchSort.RECENT,
        val requests: List<LikerEntry> = emptyList(),
        val requestsTotal: Int = 0,
        val superLikeRequests: Int = 0,
        val loadingRequests: Boolean = true,
        /** User ids with an in-flight Like/Pass, so a tap can never double-send. */
        val responding: Set<String> = emptySet(),
        val message: String? = null,
    ) {
        /** Locked (blurred) likes are counted but not identified. */
        val revealedRequests: List<LikerEntry> get() = requests.filter { it.isRevealed }
        val hiddenRequestCount: Int get() = (requestsTotal - revealedRequests.size).coerceAtLeast(0)
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var lastRequestCount = -1

    init {
        viewModelScope.launch {
            matchesRepository.matches.collect { matches ->
                _state.update { it.copy(matches = matches, loading = false) }
            }
        }
        // The badge count is refreshed by the root shell on every Realtime
        // signal and on resume, so a new request arrives without a restart.
        viewModelScope.launch {
            badgeRepository.counts
                .map { counts: BadgeCounts -> counts.likes }
                .distinctUntilChanged()
                .collect { count ->
                    if (count != lastRequestCount) loadRequests()
                }
        }
        refresh(MatchSort.RECENT)
        loadRequests()
    }

    fun refresh(sort: MatchSort = _state.value.sort) {
        viewModelScope.launch {
            _state.update { it.copy(sort = sort, loading = it.matches.isEmpty()) }
            when (val result = matchesRepository.refresh(sort)) {
                is AppResult.Success -> _state.update { it.copy(loading = false, error = null) }
                is AppResult.Failure -> _state.update {
                    it.copy(loading = false, error = result.error.message)
                }
            }
        }
    }

    fun loadRequests() {
        viewModelScope.launch {
            _state.update { it.copy(loadingRequests = it.requests.isEmpty()) }
            when (val result = likesRepository.likes()) {
                is AppResult.Success -> {
                    lastRequestCount = result.data.total
                    _state.update {
                        it.copy(
                            requests = result.data.likes,
                            requestsTotal = result.data.total,
                            superLikeRequests = result.data.superLikeTotal,
                            loadingRequests = false,
                        )
                    }
                }
                is AppResult.Failure -> _state.update { it.copy(loadingRequests = false) }
            }
        }
    }

    /** Called on every resume: reconciliation without relying on Realtime. */
    fun refreshAll() {
        refresh()
        loadRequests()
    }

    fun likeBack(userId: String) {
        respond(userId, SwipeAction.LIKE)
    }

    fun passRequest(userId: String) {
        respond(userId, SwipeAction.PASS)
    }

    private fun respond(userId: String, action: SwipeAction) {
        val current = _state.value
        if (userId in current.responding) return
        if (current.matches.any { it.otherUserId == userId } && action == SwipeAction.LIKE) return

        _state.update {
            it.copy(
                responding = it.responding + userId,
                requests = it.requests.filterNot { request -> request.userId == userId },
                requestsTotal = (it.requestsTotal - 1).coerceAtLeast(0),
                message = null,
            )
        }
        viewModelScope.launch {
            when (val result = discoveryRepository.swipe(userId, action)) {
                is AppResult.Success -> {
                    _state.update {
                        it.copy(
                            responding = it.responding - userId,
                            message = if (result.data.matched) {
                                "It's a match — say hello from Messages."
                            } else {
                                null
                            },
                        )
                    }
                    if (result.data.matched) {
                        badgeRepository.refresh()
                        refresh()
                    }
                }
                is AppResult.Failure -> {
                    _state.update {
                        it.copy(
                            responding = it.responding - userId,
                            error = result.error.message,
                        )
                    }
                    // The row was removed optimistically; put the true state back.
                    loadRequests()
                }
            }
        }
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    fun dismissError() = _state.update { it.copy(error = null) }
}
