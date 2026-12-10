package com.makeout.app.feature.privacy

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeout.app.core.common.AppResult
import com.makeout.app.domain.model.ConsentRecord
import com.makeout.app.domain.model.LocationAudience
import com.makeout.app.domain.model.LocationSharing
import com.makeout.app.domain.model.MatchSummary
import com.makeout.app.domain.model.PrivacyRequest
import com.makeout.app.domain.model.PrivacyRequestType
import com.makeout.app.domain.repository.MatchesRepository
import com.makeout.app.domain.repository.PrivacyRepository
import com.makeout.app.feature.legal.LegalDoc
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PrivacyViewModel @Inject constructor(
    private val privacyRepository: PrivacyRepository,
    private val matchesRepository: MatchesRepository,
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val busy: Boolean = false,
        val sharing: LocationSharing = LocationSharing(),
        val matches: List<MatchSummary> = emptyList(),
        val consents: List<ConsentRecord> = emptyList(),
        val requests: List<PrivacyRequest> = emptyList(),
        val requestType: PrivacyRequestType = PrivacyRequestType.ACCESS,
        val requestDetails: String = "",
        val requestSending: Boolean = false,
        val requestReceipt: String? = null,
        val message: String? = null,
        val error: String? = null,
        val termsVersion: String = LegalDoc.TERMS_VERSION,
        val privacyVersion: String = LegalDoc.PRIVACY_VERSION,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val sharing = when (val result = privacyRepository.locationSharing()) {
                is AppResult.Success -> result.data
                is AppResult.Failure -> {
                    _state.update { it.copy(error = result.error.message) }
                    null
                }
            }
            val consents = when (val result = privacyRepository.consents()) {
                is AppResult.Success -> result.data
                is AppResult.Failure -> emptyList()
            }
            val requests = when (val result = privacyRepository.privacyRequests()) {
                is AppResult.Success -> result.data
                is AppResult.Failure -> emptyList()
            }
            when (val result = matchesRepository.refresh()) {
                is AppResult.Success -> _state.update { it.copy(matches = result.data) }
                is AppResult.Failure -> Unit
            }
            _state.update {
                it.copy(
                    loading = false,
                    sharing = sharing ?: it.sharing,
                    consents = consents,
                    requests = requests,
                )
            }
        }
    }

    fun setSharingEnabled(enabled: Boolean) {
        apply { privacyRepository.setLocationSharing(enabled, _state.value.sharing.audience) }
    }

    fun setAudience(audience: LocationAudience) {
        val current = _state.value.sharing
        // Changing the audience while sharing is on takes effect at once; when
        // it is off only the stored preference changes.
        apply { privacyRepository.setLocationSharing(current.enabled, audience) }
    }

    fun toggleSelected(userId: String) {
        val selected = _state.value.sharing.selectedUserIds
        apply {
            if (userId in selected) privacyRepository.removeViewer(userId)
            else privacyRepository.addViewer(userId)
        }
    }

    /** Records acceptance of the current Terms version. */
    fun acceptTerms() {
        record(LegalDoc.TERMS, LegalDoc.TERMS_VERSION, "core", "accepted", "Terms accepted")
    }

    /** Records acceptance of the current Privacy Policy version. */
    fun acceptPrivacy() {
        record(LegalDoc.PRIVACY, LegalDoc.PRIVACY_VERSION, "core", "accepted", "Privacy Policy acknowledged")
    }

    /** Withdraws the optional location-sharing consent and stops all sharing. */
    fun withdrawLocationConsent() {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null, message = null) }
            when (val result = privacyRepository.recordConsent(
                documentKey = "location_sharing",
                documentVersion = LegalDoc.PRIVACY_VERSION,
                purpose = "approximate_location",
                action = "withdrawn",
            )) {
                is AppResult.Success -> {
                    val off = privacyRepository.setLocationSharing(false, _state.value.sharing.audience)
                    if (off is AppResult.Success) {
                        _state.update {
                            it.copy(
                                busy = false,
                                sharing = off.data,
                                message = "Location sharing is off and consent is withdrawn.",
                            )
                        }
                        reloadConsents()
                    } else {
                        _state.update { it.copy(busy = false, message = "Consent withdrawn. Turn location sharing off again to be sure.") }
                    }
                }
                is AppResult.Failure -> _state.update {
                    it.copy(busy = false, error = result.error.message)
                }
            }
        }
    }

    private fun record(
        doc: LegalDoc,
        version: String,
        purpose: String,
        action: String,
        successMessage: String,
    ) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null, message = null) }
            when (val result = privacyRepository.recordConsent(doc.key, version, purpose, action)) {
                is AppResult.Success -> {
                    _state.update { it.copy(busy = false, message = successMessage) }
                    reloadConsents()
                }
                is AppResult.Failure -> _state.update {
                    it.copy(busy = false, error = result.error.message)
                }
            }
        }
    }

    private fun apply(block: suspend () -> AppResult<LocationSharing>) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null, message = null) }
            when (val result = block()) {
                is AppResult.Success -> _state.update {
                    it.copy(
                        busy = false,
                        sharing = result.data,
                        message = if (result.data.enabled) "Location sharing updated." else "Location sharing is off.",
                    )
                }
                is AppResult.Failure -> _state.update {
                    it.copy(busy = false, error = result.error.message)
                }
            }
        }
    }

    private fun reloadConsents() {
        viewModelScope.launch {
            val result = privacyRepository.consents()
            if (result is AppResult.Success) {
                _state.update { it.copy(consents = result.data) }
            }
        }
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    fun onRequestTypeChange(type: PrivacyRequestType) =
        _state.update { it.copy(requestType = type, error = null) }

    fun onRequestDetailsChange(details: String) =
        _state.update { it.copy(requestDetails = details.take(4000)) }

    fun dismissRequestReceipt() = _state.update { it.copy(requestReceipt = null) }

    /**
     * Submits the request through `submit_privacy_request`. The server is the
     * only writer and returns a reference number, which the member can quote.
     */
    fun submitPrivacyRequest() {
        val current = _state.value
        if (current.requestSending) return
        val details = current.requestDetails.trim()
        if (details.length < 5) {
            _state.update { it.copy(error = "Please describe your request in a few words.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(requestSending = true, error = null, requestReceipt = null) }
            when (val result = privacyRepository.submitPrivacyRequest(current.requestType, details)) {
                is AppResult.Success -> {
                    _state.update {
                        it.copy(
                            requestSending = false,
                            requestDetails = "",
                            requestReceipt = if (result.data.duplicate) {
                                "A matching request is already open. Reference ${result.data.reference}."
                            } else {
                                "Request submitted. Reference ${result.data.reference}."
                            },
                        )
                    }
                    reloadRequests()
                }
                is AppResult.Failure -> _state.update {
                    it.copy(requestSending = false, error = result.error.message)
                }
            }
        }
    }

    private fun reloadRequests() {
        viewModelScope.launch {
            val result = privacyRepository.privacyRequests()
            if (result is AppResult.Success) {
                _state.update { it.copy(requests = result.data) }
            }
        }
    }
}
