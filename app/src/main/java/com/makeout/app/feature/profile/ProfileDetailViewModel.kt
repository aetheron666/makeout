package com.makeout.app.feature.profile

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeout.app.core.common.AppResult
import com.makeout.app.domain.model.ApproximateMap
import com.makeout.app.domain.model.DiscoveryProfile
import com.makeout.app.domain.model.SwipeAction
import com.makeout.app.domain.repository.DiscoveryRepository
import com.makeout.app.domain.repository.SafetyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ProfileDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val discoveryRepository: DiscoveryRepository,
    private val safetyRepository: SafetyRepository,
) : ViewModel() {

    private val userId: String = savedStateHandle["userId"] ?: ""

    data class UiState(
        val profile: DiscoveryProfile? = null,
        val loading: Boolean = true,
        val error: String? = null,
        val actionMessage: String? = null,
        val dismissed: Boolean = false,
        val reportSheetOpen: Boolean = false,
        val reportSending: Boolean = false,
        val reportSent: Boolean = false,
        val matched: Boolean = false,
        /** Null when either side lacks a usable, generalised position. */
        val map: ApproximateMap? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch { load() }
    }

    fun load() {
        if (userId.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            when (val result = discoveryRepository.profile(userId)) {
                is AppResult.Success -> {
                    _state.update { it.copy(profile = result.data, loading = false) }
                    discoveryRepository.recordView(userId)
                    loadMap()
                }
                is AppResult.Failure -> _state.update {
                    it.copy(loading = false, error = result.error.message)
                }
            }
        }
    }

    /**
     * Approximate markers. A failure or an "unavailable" answer simply means no
     * map is shown — the app never invents positions to fill the card.
     */
    private fun loadMap() {
        viewModelScope.launch {
            when (val result = discoveryRepository.nearbyMap(userId)) {
                is AppResult.Success -> _state.update { it.copy(map = result.data) }
                is AppResult.Failure -> Unit
            }
        }
    }

    fun like() {
        viewModelScope.launch {
            when (val result = discoveryRepository.swipe(userId, SwipeAction.LIKE)) {
                is AppResult.Success -> _state.update {
                    it.copy(dismissed = true, matched = result.data.matched)
                }
                is AppResult.Failure -> _state.update { it.copy(actionMessage = result.error.message) }
            }
        }
    }

    fun pass() {
        viewModelScope.launch {
            discoveryRepository.swipe(userId, SwipeAction.PASS)
            _state.update { it.copy(dismissed = true) }
        }
    }

    fun block() {
        viewModelScope.launch {
            when (val result = safetyRepository.block(userId)) {
                is AppResult.Success -> _state.update {
                    it.copy(dismissed = true, actionMessage = "Blocked. You won't see each other again.")
                }
                is AppResult.Failure -> _state.update { it.copy(actionMessage = result.error.message) }
            }
        }
    }

    fun openReport() = _state.update { it.copy(reportSheetOpen = true) }
    fun closeReport() = _state.update { it.copy(reportSheetOpen = false, reportSent = false) }

    fun report(reason: String, details: String) {
        viewModelScope.launch {
            _state.update { it.copy(reportSending = true) }
            when (val result = safetyRepository.report(userId, reason, details.ifBlank { null })) {
                is AppResult.Success -> _state.update {
                    it.copy(reportSending = false, reportSent = true)
                }
                is AppResult.Failure -> _state.update {
                    it.copy(reportSending = false, actionMessage = result.error.message)
                }
            }
        }
    }

    fun dismissMessage() = _state.update { it.copy(actionMessage = null) }
}
