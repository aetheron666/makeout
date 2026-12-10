package com.makeout.app.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeout.app.core.common.AppResult
import com.makeout.app.domain.model.RequestState
import com.makeout.app.domain.model.SearchResult
import com.makeout.app.domain.model.SwipeAction
import com.makeout.app.domain.repository.DiscoveryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Profile search.
 *
 * Requests are debounced, the minimum length is enforced here as well as on the
 * server, and every result comes from `search_discoverable_profiles` — the app
 * never filters a cached feed to fake a search.
 */
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val discoveryRepository: DiscoveryRepository,
) : ViewModel() {

    data class UiState(
        val query: String = "",
        val results: List<SearchResult> = emptyList(),
        val loading: Boolean = false,
        val loadingMore: Boolean = false,
        val searched: Boolean = false,
        val error: String? = null,
        val nextCursor: String? = null,
        val sending: Set<String> = emptySet(),
        /** Confirmation for a request that the server accepted. */
        val sentMessage: String? = null,
        /** Debug-only id shared with the repository and screen traces. */
        val traceId: String? = null,
    ) {
        val tooShort: Boolean get() = query.trim().length in 1 until MIN_QUERY
        val showEmpty: Boolean get() = searched && !loading && error == null && results.isEmpty()
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var searchJob: Job? = null

    /**
     * Monotonic token. A response is applied only if it belongs to the newest
     * query, so a slow answer for "ale" can never replace the results for
     * "alex" — the case-insensitivity fix would otherwise look broken whenever
     * the member types quickly.
     */
    private var requestSeq = 0

    fun onQueryChange(raw: String) {
        val query = raw.take(MAX_QUERY)
        _state.update { it.copy(query = query, error = null) }
        searchJob?.cancel()
        val seq = ++requestSeq
        val traceId = SearchDiagnostics.newRequestId()

        val trimmed = normalize(query)
        SearchDiagnostics.event(
            stage = "input",
            requestId = traceId,
            fields = arrayOf(
                "seq" to seq,
                "rawLen" to raw.length,
                "queryLen" to query.length,
                "normalizedLen" to trimmed.length,
                "whitespaceCollapsed" to (trimmed.length != query.trim().length),
            ),
        )
        if (trimmed.length < MIN_QUERY) {
            SearchDiagnostics.event("skipped_too_short", traceId, "minLen" to MIN_QUERY)
            _state.update {
                it.copy(
                    results = emptyList(),
                    searched = false,
                    loading = false,
                    nextCursor = null,
                    traceId = traceId,
                )
            }
            return
        }

        _state.update { it.copy(loading = true, traceId = traceId) }
        searchJob = viewModelScope.launch {
            delay(DEBOUNCE_MS)
            val startedAt = System.nanoTime()
            val result = discoveryRepository.search(trimmed, traceId = traceId)
            val totalMs = (System.nanoTime() - startedAt) / 1_000_000
            if (seq != requestSeq) {
                // A newer keystroke owns the screen; this answer is dropped on
                // purpose, which is why it must not be mistaken for "no results".
                SearchDiagnostics.event("stale_dropped", traceId, "seq" to seq, "latest" to requestSeq)
                return@launch
            }
            when (result) {
                is AppResult.Success -> {
                    SearchDiagnostics.event(
                        stage = "applied",
                        requestId = traceId,
                        fields = arrayOf(
                            "seq" to seq,
                            "results" to result.data.results.size,
                            "nextCursor" to (result.data.nextCursor != null),
                            "totalMs" to totalMs,
                        ),
                    )
                    _state.update {
                        it.copy(
                            results = result.data.results,
                            nextCursor = result.data.nextCursor,
                            loading = false,
                            searched = true,
                            error = null,
                        )
                    }
                }
                is AppResult.Failure -> {
                    SearchDiagnostics.event(
                        stage = "failed",
                        requestId = traceId,
                        fields = arrayOf("seq" to seq, "totalMs" to totalMs, "message" to result.error.message),
                    )
                    _state.update {
                        it.copy(loading = false, searched = true, error = result.error.message)
                    }
                }
            }
        }
    }

    fun clear() {
        searchJob?.cancel()
        requestSeq++
        _state.value = UiState()
    }

    fun dismissSentMessage() = _state.update { it.copy(sentMessage = null) }

    fun loadMore() {
        val current = _state.value
        val cursor = current.nextCursor ?: return
        if (current.loading || current.loadingMore) return
        val query = normalize(current.query)
        if (query.length < MIN_QUERY) return

        val traceId = current.traceId ?: SearchDiagnostics.newRequestId()
        SearchDiagnostics.event("page_more_started", traceId, "qlen" to query.length, "cursor" to cursor)
        _state.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            when (val result = discoveryRepository.search(query, cursor, traceId)) {
                is AppResult.Success -> {
                    SearchDiagnostics.event(
                        stage = "page_more_applied",
                        requestId = traceId,
                        fields = arrayOf(
                            "rows" to result.data.results.size,
                            "nextCursor" to (result.data.nextCursor != null),
                        ),
                    )
                    _state.update {
                        it.copy(
                            // A page can repeat an id if ranking shifted mid-scroll.
                            results = (it.results + result.data.results)
                                .distinctBy { entry -> entry.profile.id },
                            nextCursor = result.data.nextCursor,
                            loadingMore = false,
                        )
                    }
                }
                is AppResult.Failure -> {
                    SearchDiagnostics.event(
                        stage = "page_more_failed",
                        requestId = traceId,
                        fields = arrayOf("message" to result.error.message),
                    )
                    _state.update {
                        it.copy(loadingMore = false, error = result.error.message)
                    }
                }
            }
        }
    }

    fun retry() {
        val query = normalize(_state.value.query)
        if (query.length >= MIN_QUERY) onQueryChange(_state.value.query)
    }

    /**
     * Send Request reuses the canonical like path, so duplicate requests,
     * blocking, self-requests and mutual-match creation are all handled by the
     * same server transaction as discovery swipes.
     */
    fun sendRequest(userId: String) {
        if (userId in _state.value.sending) return
        val existing = _state.value.results.firstOrNull { it.profile.id == userId }
        if (existing != null && existing.requestState != RequestState.NONE &&
            existing.requestState != RequestState.INCOMING
        ) {
            return
        }

        _state.update { it.copy(sending = it.sending + userId, error = null) }
        viewModelScope.launch {
            val result = discoveryRepository.swipe(userId, SwipeAction.LIKE)
            _state.update { previous ->
                val nextState = when (result) {
                    is AppResult.Success ->
                        if (result.data.matched) RequestState.MATCHED else RequestState.LIKED
                    is AppResult.Failure -> null
                }
                previous.copy(
                    sending = previous.sending - userId,
                    sentMessage = if (nextState == null) {
                        previous.sentMessage
                    } else {
                        val name = previous.results.firstOrNull { it.profile.id == userId }
                            ?.profile?.displayName
                        when (nextState) {
                            RequestState.MATCHED -> "It's a match with ${name ?: "them"}!"
                            else -> "Request sent to ${name ?: "them"}."
                        }
                    },
                    results = if (nextState == null) {
                        previous.results
                    } else {
                        previous.results.map { entry ->
                            if (entry.profile.id == userId) {
                                entry.copy(requestState = nextState)
                            } else {
                                entry
                            }
                        }
                    },
                    error = (result as? AppResult.Failure)?.error?.message ?: previous.error,
                )
            }
        }
    }

    companion object {
        const val MIN_QUERY = 2
        const val MAX_QUERY = 40
        const val DEBOUNCE_MS = 320L

        /**
         * Trim and collapse internal whitespace. The server also trims, but
         * normalising here keeps the debounce key and the request identical for
         * " alex ", "alex  " and "alex".
         */
        fun normalize(raw: String): String = raw.trim().replace(WHITESPACE, " ")

        private val WHITESPACE = Regex("\\s+")
    }
}
