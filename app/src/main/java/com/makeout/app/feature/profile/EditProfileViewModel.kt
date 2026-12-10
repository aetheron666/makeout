package com.makeout.app.feature.profile

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeout.app.core.common.AppResult
import com.makeout.app.core.common.Validation
import com.makeout.app.core.common.ZodiacSign
import com.makeout.app.domain.model.Interest
import com.makeout.app.domain.model.MaritalStatus
import com.makeout.app.domain.model.MyProfile
import com.makeout.app.domain.model.ProfileFieldUpdates
import com.makeout.app.domain.model.ProfilePhoto
import com.makeout.app.domain.model.ProfilePrompt
import com.makeout.app.domain.model.PromptDraft
import com.makeout.app.domain.repository.AuthRepository
import com.makeout.app.domain.repository.MediaRepository
import com.makeout.app.domain.repository.ProfileRepository
import com.makeout.app.domain.usecase.PromptRules
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

/**
 * Dedicated Edit Profile.
 *
 * It never re-runs onboarding: it edits an existing completed profile in place,
 * section by section, and only sends what genuinely changed. The account email
 * is read from Auth and is not editable here.
 */
@HiltViewModel
class EditProfileViewModel @Inject constructor(
    private val profileRepository: ProfileRepository,
    private val mediaRepository: MediaRepository,
    private val authRepository: AuthRepository,
) : ViewModel() {

    data class UiState(
        val profile: MyProfile? = null,
        val email: String? = null,
        val displayName: String = "",
        val bio: String = "",
        val profession: String = "",
        val heightCm: Int = 170,
        val maritalStatus: MaritalStatus? = null,
        val zodiac: ZodiacSign? = null,
        val promptCatalog: List<ProfilePrompt> = emptyList(),
        val loadingPrompts: Boolean = true,
        val promptDrafts: List<PromptDraft> = emptyList(),
        val interests: List<Interest> = emptyList(),
        val selectedInterestIds: Set<String> = emptySet(),
        val interestSearch: String = "",
        val captionEdits: Map<String, String> = emptyMap(),
        val loading: Boolean = true,
        val saving: Boolean = false,
        val uploading: Boolean = false,
        val uploadProgress: Float = 0f,
        val error: String? = null,
        val savedMessage: String? = null,
        val filtersOpen: Boolean = false,
    ) {
        val personalError: String?
            get() = when {
                !Validation.displayName(displayName).isValid ->
                    Validation.displayName(displayName).error ?: "Check your name."
                !Validation.bio(bio).isValid -> Validation.bio(bio).error
                Validation.containsContactDetails(bio) -> "Don't share phone numbers or emails publicly."
                heightCm !in 120..230 -> "Pick a height between 120 and 230 cm."
                else -> null
            }

        val promptError: String?
            get() = promptDrafts.firstNotNullOfOrNull { PromptRules.validate(it.answer) }

        val canSave: Boolean
            get() = !saving && !uploading && personalError == null && promptError == null
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var original: MyProfile? = null
    private var originalPromptSignature: String = ""
    private var originalInterestIds: Set<String> = emptySet()
    private var originalPersonal: List<Any?> = emptyList()
    private var originalCaptions: Map<String, String> = emptyMap()

    init {
        viewModelScope.launch {
            authRepository.session.collect { session ->
                _state.update { it.copy(email = session?.email) }
            }
        }
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = it.profile == null, error = null) }
            profileRepository.refresh()
            val profile = profileRepository.myProfile.first() ?: profileRepository.restoreCached()
            if (profile == null) {
                _state.update { it.copy(loading = false, error = "Your profile couldn't be loaded.") }
                return@launch
            }
            original = profile
            originalInterestIds = profile.interests.map { it.id }.toSet()
            originalCaptions = profile.photos.associate { it.id to (it.caption ?: "") }
            _state.update {
                it.copy(
                    profile = profile,
                    displayName = profile.displayName,
                    bio = profile.bio,
                    profession = "",
                    heightCm = profile.heightCm ?: 170,
                    maritalStatus = profile.maritalStatus,
                    zodiac = profile.zodiac,
                    selectedInterestIds = originalInterestIds,
                    captionEdits = originalCaptions,
                    loading = false,
                )
            }
            originalPersonal = personalSnapshot(_state.value)

            when (val catalog = profileRepository.loadInterests()) {
                is AppResult.Success -> _state.update { it.copy(interests = catalog.data) }
                is AppResult.Failure -> Unit
            }

            val prompts = when (val result = profileRepository.loadPrompts()) {
                is AppResult.Success -> result.data
                is AppResult.Failure -> emptyList()
            }
            val mine = when (val result = profileRepository.myPrompts()) {
                is AppResult.Success -> result.data
                is AppResult.Failure -> emptyList()
            }
            val drafts = mine.mapNotNull { answer ->
                val prompt = prompts.firstOrNull { it.key == answer.promptKey }
                prompt?.let { PromptDraft(prompt = it, answer = answer.answer) }
            }
            originalPromptSignature = promptSignature(drafts)
            _state.update {
                it.copy(
                    promptCatalog = prompts,
                    promptDrafts = drafts,
                    loadingPrompts = false,
                )
            }
        }
    }

    // --- Personal ----------------------------------------------------------
    fun onName(value: String) = _state.update {
        it.copy(displayName = Validation.sanitizeDisplayName(value), error = null)
    }

    fun onBio(value: String) {
        if (value.length > Validation.BIO_MAX) return
        _state.update { it.copy(bio = value, error = null) }
    }

    fun onProfession(value: String) {
        if (value.length > 60) return
        _state.update { it.copy(profession = value, error = null) }
    }

    fun onHeight(cm: Int) = _state.update { it.copy(heightCm = cm) }

    fun onMarital(status: MaritalStatus?) = _state.update { it.copy(maritalStatus = status) }

    fun onZodiac(sign: ZodiacSign?) = _state.update { it.copy(zodiac = sign) }

    // --- Prompts -----------------------------------------------------------
    fun setPromptDrafts(drafts: List<PromptDraft>) = _state.update {
        it.copy(promptDrafts = drafts.take(PromptRules.MAX_PROMPTS), error = null)
    }

    // --- Interests ---------------------------------------------------------
    fun toggleInterest(id: String) = _state.update { state ->
        val next = if (id in state.selectedInterestIds) {
            state.selectedInterestIds - id
        } else {
            if (state.selectedInterestIds.size >= Validation.MAX_INTERESTS) return@update state
            state.selectedInterestIds + id
        }
        state.copy(selectedInterestIds = next)
    }

    fun onInterestSearch(value: String) = _state.update { it.copy(interestSearch = value) }

    // --- Photos ------------------------------------------------------------
    fun addPhoto(uri: Uri) {
        val profile = _state.value.profile ?: return
        if (_state.value.uploading) return
        if (profile.photos.size >= Validation.MAX_PHOTOS) {
            _state.update { it.copy(error = "You can have up to ${Validation.MAX_PHOTOS} photos.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(uploading = true, uploadProgress = 0f, error = null) }
            // One stable upload id per pick: a retry overwrites the same objects
            // and the same metadata row instead of creating a duplicate.
            val result = mediaRepository.uploadPhoto(
                uri = uri,
                caption = null,
                position = profile.photos.size,
                isPrimary = profile.photos.isEmpty(),
                uploadId = UUID.randomUUID().toString(),
                onProgress = { fraction -> _state.update { it.copy(uploadProgress = fraction) } },
            )
            _state.update { it.copy(uploading = false, uploadProgress = 1f) }
            when (result) {
                is AppResult.Success -> refreshProfile("Photo added")
                is AppResult.Failure -> _state.update { it.copy(error = result.error.message) }
            }
        }
    }

    fun deletePhoto(photoId: String) {
        viewModelScope.launch {
            when (val result = mediaRepository.deletePhoto(photoId)) {
                is AppResult.Success -> {
                    val remaining = _state.value.profile?.photos?.filterNot { it.id == photoId }.orEmpty()
                    // A profile must always keep a cover photo when it has any.
                    if (remaining.isNotEmpty() && remaining.none { it.isPrimary }) {
                        profileRepository.updatePhotoDetails(remaining.first().id, null, 0, true)
                    }
                    refreshProfile("Photo removed")
                }
                is AppResult.Failure -> _state.update { it.copy(error = result.error.message) }
            }
        }
    }

    fun setPrimary(photoId: String) {
        viewModelScope.launch {
            when (val result = profileRepository.updatePhotoDetails(photoId, null, 0, true)) {
                is AppResult.Success -> refreshProfile(null)
                is AppResult.Failure -> _state.update { it.copy(error = result.error.message) }
            }
        }
    }

    fun movePhoto(photo: ProfilePhoto, delta: Int) {
        val photos = _state.value.profile?.photos.orEmpty().toMutableList()
        val index = photos.indexOfFirst { it.id == photo.id }
        val target = index + delta
        if (index < 0 || target !in photos.indices) return
        val moved = photos.removeAt(index)
        photos.add(target, moved)
        viewModelScope.launch {
            when (val result = profileRepository.reorderPhotos(photos.map { it.id })) {
                is AppResult.Success -> refreshProfile(null)
                is AppResult.Failure -> _state.update { it.copy(error = result.error.message) }
            }
        }
    }

    fun editCaption(photoId: String, caption: String) {
        if (caption.length > Validation.MAX_PHOTO_CAPTION) return
        _state.update { it.copy(captionEdits = it.captionEdits + (photoId to caption)) }
    }

    // --- Discovery preferences --------------------------------------------
    fun openFilters() = _state.update { it.copy(filtersOpen = true) }
    fun closeFilters() = _state.update { it.copy(filtersOpen = false) }

    fun applyFilters(filters: com.makeout.app.domain.model.DiscoveryFilters) {
        _state.update { it.copy(filtersOpen = false) }
        viewModelScope.launch {
            when (val result = profileRepository.updateFilters(filters)) {
                is AppResult.Success -> _state.update { it.copy(savedMessage = "Discovery preferences updated") }
                is AppResult.Failure -> _state.update { it.copy(error = result.error.message) }
            }
        }
    }

    // --- Save --------------------------------------------------------------
    private fun personalSnapshot(state: UiState): List<Any?> = listOf(
        state.displayName.trim(),
        state.bio.trim(),
        state.profession.trim(),
        state.heightCm,
        state.maritalStatus,
        state.zodiac,
    )

    private fun promptSignature(drafts: List<PromptDraft>): String =
        drafts.joinToString("|") { "${it.prompt.key}:${it.answer.trim()}:${it.isVisible}" }

    /** Recomputed on demand; the screen calls it from composition. */
    fun hasUnsavedChanges(): Boolean {
        val state = _state.value
        return personalSnapshot(state) != originalPersonal ||
            promptSignature(state.promptDrafts) != originalPromptSignature ||
            state.selectedInterestIds != originalInterestIds ||
            changedCaptions(state.captionEdits, originalCaptions).isNotEmpty()
    }

    private fun changedCaptions(current: Map<String, String>, original: Map<String, String>): Map<String, String> =
        current.filter { (id, caption) -> original[id] != caption }

    fun save() {
        val state = _state.value
        val profile = state.profile ?: return
        if (!state.canSave) return
        if (state.selectedInterestIds.size < Validation.MIN_INTERESTS) {
            _state.update { it.copy(error = "Pick at least ${Validation.MIN_INTERESTS} interests.") }
            return
        }

        viewModelScope.launch {
            _state.update { it.copy(saving = true, error = null, savedMessage = null) }

            if (personalSnapshot(state) != originalPersonal) {
                val personal = profileRepository.updateProfileFields(
                    ProfileFieldUpdates(
                        displayName = state.displayName.trim(),
                        bio = state.bio.trim(),
                        profession = state.profession.trim().takeIf { it.isNotEmpty() },
                        heightCm = state.heightCm,
                        maritalStatus = state.maritalStatus,
                        zodiac = state.zodiac,
                    ),
                )
                if (personal is AppResult.Failure) return@launch fail(personal.error.message)
            }

            if (promptSignature(state.promptDrafts) != originalPromptSignature) {
                val saved = profileRepository.savePrompts(state.promptDrafts)
                if (saved is AppResult.Failure) return@launch fail(saved.error.message)
            }

            if (state.selectedInterestIds != originalInterestIds) {
                val interests = profileRepository.updateInterests(state.selectedInterestIds)
                if (interests is AppResult.Failure) return@launch fail(interests.error.message)
            }

            for ((photoId, caption) in changedCaptions(state.captionEdits, originalCaptions)) {
                val saved = profileRepository.updatePhotoDetails(photoId, caption)
                if (saved is AppResult.Failure) return@launch fail(saved.error.message)
            }

            // Never clears onboarding_completed: this path only updates fields.
            profileRepository.refresh()
            val refreshed = profileRepository.myProfile.first() ?: profile
            original = refreshed
            originalPersonal = personalSnapshot(_state.value)
            originalPromptSignature = promptSignature(state.promptDrafts)
            originalInterestIds = state.selectedInterestIds
            originalCaptions = state.captionEdits
            _state.update { it.copy(saving = false, profile = refreshed, savedMessage = "Profile updated") }
        }
    }

    private fun fail(message: String) {
        _state.update { it.copy(saving = false, error = message) }
    }

    private fun refreshProfile(message: String?) {
        viewModelScope.launch {
            profileRepository.refresh()
            val refreshed = profileRepository.myProfile.first() ?: return@launch
            originalCaptions = refreshed.photos.associate { it.id to (it.caption ?: "") }
            _state.update {
                it.copy(
                    profile = refreshed,
                    captionEdits = originalCaptions,
                    savedMessage = message ?: it.savedMessage,
                )
            }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }
    fun dismissSaved() = _state.update { it.copy(savedMessage = null) }
}
