package com.makeout.app.feature.matches

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.makeout.app.core.common.AppResult
import com.makeout.app.core.designsystem.MakeOutColors
import com.makeout.app.core.designsystem.MakeOutTypography
import com.makeout.app.domain.model.DiscoveryProfile
import com.makeout.app.domain.repository.DiscoveryRepository
import com.makeout.app.domain.repository.MatchesRepository
import com.makeout.app.domain.repository.ProfileRepository
import com.makeout.app.feature.discovery.MatchCelebration
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Deep-linkable celebration (e.g. tapped "It's a match!" push). */
@HiltViewModel
class MatchCelebrationViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val discoveryRepository: DiscoveryRepository,
    private val matchesRepository: MatchesRepository,
    private val profileRepository: ProfileRepository,
) : ViewModel() {

    private val matchId: String = savedStateHandle["matchId"] ?: ""
    private val otherUserId: String = savedStateHandle["otherUserId"] ?: ""

    data class UiState(
        val celebration: MatchCelebration? = null,
        val conversationId: String? = null,
        val error: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val conversation = matchesRepository.conversationForMatch(matchId)
            val myPhoto = runCatching {
                profileRepository.myProfile.first()
            }.getOrNull()?.primaryPhoto
            when (val profile = discoveryRepository.profile(otherUserId)) {
                is AppResult.Success -> _state.update {
                    it.copy(
                        celebration = MatchCelebration(
                            matchId = matchId,
                            conversationId = (conversation as? AppResult.Success)?.data,
                            otherName = profile.data.displayName,
                            otherUserId = otherUserId,
                            otherPhoto = profile.data.primaryPhoto,
                            myPhoto = myPhoto,
                        ),
                        conversationId = (conversation as? AppResult.Success)?.data,
                    )
                }
                is AppResult.Failure -> _state.update {
                    it.copy(
                        error = profile.error.message,
                        celebration = MatchCelebration(
                            matchId = matchId,
                            conversationId = (conversation as? AppResult.Success)?.data,
                            otherName = "your match",
                            otherUserId = otherUserId,
                            otherPhoto = null,
                            myPhoto = myPhoto,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
fun MatchCelebrationScreen(
    onBack: () -> Unit,
    onOpenChat: (String) -> Unit,
    onDiscover: () -> Unit,
    viewModel: MatchCelebrationViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize().background(MakeOutColors.Black)) {
        val celebration = state.celebration
        if (celebration == null) {
            Text(
                state.error ?: "Loading your match…",
                style = MakeOutTypography.bodyMedium,
                color = MakeOutColors.TextSecondary,
                modifier = Modifier.align(Alignment.Center),
            )
        } else {
            MatchCelebrationOverlay(
                celebration = celebration,
                onChat = {
                    val conversationId = celebration.conversationId
                    if (conversationId != null) onOpenChat(conversationId) else onBack()
                },
                onKeepDiscovering = onDiscover,
            )
        }
    }
}
