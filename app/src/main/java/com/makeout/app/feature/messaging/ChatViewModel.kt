package com.makeout.app.feature.messaging

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeout.app.core.common.AppResult
import com.makeout.app.domain.model.ChatMessage
import com.makeout.app.domain.model.MessageStatus
import com.makeout.app.domain.model.ProfilePhoto
import com.makeout.app.domain.repository.BadgeRepository
import com.makeout.app.domain.repository.BadgeSection
import com.makeout.app.domain.repository.MessagingRepository
import com.makeout.app.domain.repository.RealtimeSignal
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ChatViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val messagingRepository: MessagingRepository,
    private val badgeRepository: BadgeRepository,
) : ViewModel() {

    val conversationId: String = savedStateHandle["conversationId"] ?: ""

    data class UiState(
        val messages: List<ChatMessage> = emptyList(),
        val otherName: String = "Chat",
        val otherPhoto: ProfilePhoto? = null,
        val online: Boolean = false,
        val typing: Boolean = false,
        val loading: Boolean = true,
        val sending: Boolean = false,
        val error: String? = null,
        val draft: String = "",
    ) {
        val canSend: Boolean get() = draft.isNotBlank() && !sending
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var typingResetJob: kotlinx.coroutines.Job? = null

    init {
        viewModelScope.launch {
            messagingRepository.conversations.collect { conversations ->
                conversations.firstOrNull { it.id == conversationId }?.let { conversation ->
                    _state.update {
                        it.copy(
                            otherName = conversation.displayName,
                            otherPhoto = conversation.photo,
                            online = com.makeout.app.core.common.Formatters.isOnline(conversation.lastActiveAt),
                        )
                    }
                }
            }
        }

        if (conversationId.isNotBlank()) observe()
    }

    private fun observe() {
        viewModelScope.launch {
            messagingRepository.messages(conversationId).collect { messages ->
                _state.update { it.copy(messages = messages, loading = false) }
            }
        }
        viewModelScope.launch {
            when (val loaded = messagingRepository.loadMessages(conversationId)) {
                is AppResult.Success -> {
                    messagingRepository.markRead(conversationId)
                    // Opening the thread reconciles the unread nav counter.
                    badgeRepository.refresh()
                    _state.update { it.copy(loading = false) }
                }
                is AppResult.Failure -> _state.update {
                    it.copy(loading = false, error = loaded.error.message)
                }
            }
        }
        viewModelScope.launch {
            messagingRepository.realtime(conversationId).collect { signal ->
                when (signal) {
                    is RealtimeSignal.NewMessage -> {
                        _state.update { it.copy(typing = false) }
                        messagingRepository.markRead(conversationId)
                        badgeRepository.refresh()
                    }
                    is RealtimeSignal.Typing -> {
                        _state.update { it.copy(typing = true) }
                        typingResetJob?.cancel()
                        typingResetJob = viewModelScope.launch {
                            kotlinx.coroutines.delay(4_000)
                            _state.update { it.copy(typing = false) }
                        }
                    }
                    RealtimeSignal.Subscribed -> Unit
                    is RealtimeSignal.Failed -> _state.update { it.copy(error = signal.message) }
                }
            }
        }
    }

    fun onDraftChange(value: String) = _state.update { it.copy(draft = value.take(2000)) }

    fun send() {
        val draft = _state.value.draft.trim()
        if (draft.isEmpty()) return
        _state.update { it.copy(draft = "", sending = true) }
        viewModelScope.launch {
            val result = messagingRepository.send(conversationId, draft)
            _state.update {
                it.copy(
                    sending = false,
                    error = (result as? AppResult.Failure)?.error?.message,
                )
            }
        }
    }

    fun retry(clientId: String) {
        viewModelScope.launch { messagingRepository.retry(conversationId, clientId) }
    }

    fun refresh() {
        if (conversationId.isBlank()) return
        viewModelScope.launch {
            messagingRepository.loadMessages(conversationId)
            messagingRepository.markRead(conversationId)
        }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    fun messageStatusLabel(message: ChatMessage): String? = when {
        !message.isMine -> null
        message.status == MessageStatus.SENDING -> "Sending"
        message.status == MessageStatus.FAILED -> "Tap to retry"
        message.status == MessageStatus.READ -> "Read"
        else -> "Delivered"
    }
}

