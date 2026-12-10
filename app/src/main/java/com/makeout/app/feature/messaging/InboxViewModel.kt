package com.makeout.app.feature.messaging

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeout.app.core.common.AppResult
import com.makeout.app.domain.model.ConversationSummary
import com.makeout.app.domain.repository.MessagingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

@HiltViewModel
class InboxViewModel @Inject constructor(
    private val messagingRepository: MessagingRepository,
) : ViewModel() {

    data class UiState(
        val conversations: List<ConversationSummary> = emptyList(),
        val loading: Boolean = true,
        val error: String? = null,
        val query: String = "",
    ) {
        val filtered: List<ConversationSummary>
            get() = if (query.isBlank()) conversations else conversations.filter {
                it.displayName.contains(query, ignoreCase = true) ||
                    it.lastMessage?.contains(query, ignoreCase = true) == true
            }
        val totalUnread: Int get() = conversations.sumOf { it.unreadCount }
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            messagingRepository.conversations.collect { conversations ->
                _state.update { it.copy(conversations = conversations, loading = false) }
            }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            when (val result = messagingRepository.refreshConversations()) {
                is AppResult.Success -> _state.update { it.copy(error = null) }
                is AppResult.Failure -> _state.update { it.copy(error = result.error.message, loading = false) }
            }
        }
    }

    fun onQueryChange(query: String) = _state.update { it.copy(query = query) }
}
