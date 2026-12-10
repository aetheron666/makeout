package com.makeout.app.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeout.app.core.common.AppResult
import com.makeout.app.core.datastore.PreferencesStore
import com.makeout.app.core.designsystem.AppThemeMode
import com.makeout.app.domain.model.DiscoveryFilters
import com.makeout.app.domain.model.MyProfile
import com.makeout.app.domain.model.DeletionRequest
import com.makeout.app.domain.model.NotificationSettings
import com.makeout.app.domain.repository.AccountRepository
import com.makeout.app.domain.repository.AuthRepository
import com.makeout.app.domain.repository.ProfileRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val profileRepository: ProfileRepository,
    private val authRepository: AuthRepository,
    private val preferencesStore: PreferencesStore,
    private val adConsent: com.makeout.app.ads.AdConsentManager,
    private val accountRepository: AccountRepository,
) : ViewModel() {

    /** True when the provider requires a persistent way to re-open consent. */
    fun adConsentRequired(): Boolean = adConsent.isPrivacyOptionsRequired()

    fun showAdConsent(activity: android.app.Activity) = adConsent.showPrivacyOptions(activity)

    data class UiState(
        val profile: MyProfile? = null,
        val loading: Boolean = true,
        val busy: Boolean = false,
        val error: String? = null,
        val message: String? = null,
        /** Request flow, not an immediate irreversible delete. */
        val showDeleteDialog: Boolean = false,
        val deletionReason: String = "",
        val deletionSubmitting: Boolean = false,
        val deletionRequest: DeletionRequest? = null,
        val showDeletionStatus: Boolean = false,
        val filtersOpen: Boolean = false,
        val notifications: NotificationSettings = NotificationSettings(),
        val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
        /** Sign-out is a confirmed, single-flight operation, never a tap-through. */
        val signOutDialog: Boolean = false,
        val signingOut: Boolean = false,
        val signOutError: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val signOut = SignOutController(authRepository)
    private var signOutJob: Job? = null

    init {
        viewModelScope.launch {
            // Appearance is device-local, so it is collected outside the
            // profile load and survives a session change.
            preferencesStore.preferences.collect { prefs ->
                _state.update { it.copy(themeMode = prefs.themeMode) }
            }
        }
        viewModelScope.launch {
            profileRepository.refresh()
            loadDeletionRequest()
            profileRepository.myProfile.collect { profile ->
                _state.update { it.copy(profile = profile, loading = false) }
            }
        }
    }

    /** Persists the appearance choice; the activity observes it and repaints. */
    fun setThemeMode(mode: AppThemeMode) {
        _state.update { it.copy(themeMode = mode) }
        viewModelScope.launch { preferencesStore.setThemeMode(mode) }
    }

    fun load() {
        viewModelScope.launch {
            when (val result = profileRepository.refresh()) {
                is AppResult.Success -> _state.update { it.copy(loading = false, error = null) }
                is AppResult.Failure -> _state.update {
                    it.copy(loading = false, error = result.error.message)
                }
            }
        }
    }

    fun togglePaused(paused: Boolean) {
        val profile = _state.value.profile ?: return
        _state.update { it.copy(profile = profile.copy(discoveryPaused = paused)) }
        viewModelScope.launch {
            when (val result = profileRepository.setPaused(paused)) {
                is AppResult.Success -> _state.update {
                    it.copy(message = if (paused) "Discovery paused" else "You're visible again")
                }
                is AppResult.Failure -> {
                    _state.update { it.copy(profile = profile, error = result.error.message) }
                }
            }
        }
    }

    fun toggleShowHeight(enabled: Boolean) = updatePrivacy { it.copy(showHeight = enabled) }

    fun toggleShowMarital(enabled: Boolean) = updatePrivacy { it.copy(showMaritalStatus = enabled) }

    fun toggleShowInViews(enabled: Boolean) = updatePrivacy { it.copy(showInViewHistory = enabled) }

    fun toggleDiscoverable(enabled: Boolean) = updatePrivacy { it.copy(isDiscoverable = enabled) }

    private fun updatePrivacy(transform: (MyProfile) -> MyProfile) {
        val profile = _state.value.profile ?: return
        val updated = transform(profile)
        _state.update { it.copy(profile = updated, busy = true) }
        viewModelScope.launch {
            val result = profileRepository.updatePrivacy(
                showHeight = updated.showHeight,
                showMarital = updated.showMaritalStatus,
                showInViews = updated.showInViewHistory,
                discoverable = updated.isDiscoverable,
            )
            _state.update {
                it.copy(
                    busy = false,
                    profile = if (result is AppResult.Failure) profile else it.profile,
                    error = (result as? AppResult.Failure)?.error?.message,
                )
            }
        }
    }

    fun toggleNotification(
        newMatch: Boolean = _state.value.notifications.newMatch,
        newMessage: Boolean = _state.value.notifications.newMessage,
        newLike: Boolean = _state.value.notifications.newLike,
        profileView: Boolean = _state.value.notifications.profileView,
        messagePreview: Boolean = _state.value.notifications.messagePreview,
    ) {
        val settings = NotificationSettings(
            newMatch = newMatch,
            newMessage = newMessage,
            newLike = newLike,
            profileView = profileView,
            security = true,
            messagePreview = messagePreview,
        )
        _state.update { it.copy(notifications = settings) }
        viewModelScope.launch {
            val result = profileRepository.updateNotificationSettings(settings)
            if (result is AppResult.Failure) {
                _state.update { it.copy(error = result.error.message) }
            }
        }
    }

    fun openFilters() = _state.update { it.copy(filtersOpen = true) }
    fun closeFilters() = _state.update { it.copy(filtersOpen = false) }

    fun applyFilters(filters: DiscoveryFilters) {
        _state.update { it.copy(filtersOpen = false) }
        viewModelScope.launch {
            val result = profileRepository.updateFilters(filters)
            if (result is AppResult.Failure) {
                _state.update { it.copy(error = result.error.message) }
            } else {
                _state.update { it.copy(message = "Discovery preferences updated") }
            }
        }
    }

    // --- Account deletion request -----------------------------------------
    fun askDeleteAccount() = _state.update { it.copy(showDeleteDialog = true, error = null) }

    fun cancelDeleteAccount() = _state.update {
        it.copy(showDeleteDialog = false, deletionReason = "")
    }

    fun onDeletionReasonChange(value: String) {
        if (value.length > 500) return
        _state.update { it.copy(deletionReason = value) }
    }

    fun openDeletionStatus() = _state.update { it.copy(showDeletionStatus = true) }
    fun closeDeletionStatus() = _state.update { it.copy(showDeletionStatus = false) }

    private fun loadDeletionRequest() {
        viewModelScope.launch {
            when (val result = accountRepository.currentRequest()) {
                is AppResult.Success -> _state.update { it.copy(deletionRequest = result.data) }
                is AppResult.Failure -> Unit
            }
        }
    }

    /**
     * Submits a request for the MakeOut team to review and process. Nothing is
     * deleted here, and the member can never mark their own request completed.
     */
    fun submitDeletionRequest() {
        if (_state.value.deletionSubmitting) return
        viewModelScope.launch {
            _state.update { it.copy(deletionSubmitting = true, error = null) }
            when (val result = accountRepository.requestDeletion(_state.value.deletionReason)) {
                is AppResult.Success -> {
                    _state.update {
                        it.copy(
                            deletionSubmitting = false,
                            showDeleteDialog = false,
                            deletionRequest = result.data,
                            showDeletionStatus = true,
                            deletionReason = "",
                        )
                    }
                }
                is AppResult.Failure -> _state.update {
                    it.copy(deletionSubmitting = false, error = result.error.message)
                }
            }
        }
    }

    // --- Sign out ----------------------------------------------------------

    fun askSignOut() {
        if (_state.value.signingOut) return
        viewModelScope.launch { applySignOut(signOut.request(currentSignOutState())) }
    }

    fun cancelSignOut() {
        if (_state.value.signingOut) return
        viewModelScope.launch { applySignOut(signOut.cancel(currentSignOutState())) }
    }

    /**
     * Ends the session. The root shell navigates to Welcome when the stored
     * session disappears, so nothing is navigated from here.
     *
     * [localOnly] skips server revocation and is only reachable from the failure
     * state, where the dialog explains that the remote session expires on its own.
     */
    fun confirmSignOut(localOnly: Boolean = false) {
        if (signOutJob?.isActive == true) return
        signOutJob = viewModelScope.launch {
            // Publish the in-flight state before the request so a second tap
            // can neither start another sign-out nor dismiss the dialog.
            _state.update { it.copy(signOutDialog = true, signingOut = true, signOutError = null) }
            applySignOut(signOut.signOut(SignOutUiState(dialogVisible = true), localOnly))
        }
    }

    private fun currentSignOutState() = SignOutUiState(
        dialogVisible = _state.value.signOutDialog,
        signingOut = _state.value.signingOut,
        error = _state.value.signOutError,
    )

    private fun applySignOut(next: SignOutUiState) {
        _state.update {
            it.copy(
                signOutDialog = next.dialogVisible,
                signingOut = next.signingOut,
                signOutError = next.error,
            )
        }
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }
    fun dismissError() = _state.update { it.copy(error = null) }
}
