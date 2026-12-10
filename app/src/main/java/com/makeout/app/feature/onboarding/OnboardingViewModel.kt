package com.makeout.app.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeout.app.core.common.AppResult
import com.makeout.app.core.common.Validation
import com.makeout.app.core.common.ZodiacSign
import com.makeout.app.domain.model.DiscoveryIntent
import com.makeout.app.domain.model.GenderIdentity
import com.makeout.app.domain.model.Interest
import com.makeout.app.domain.model.InterestCategory
import com.makeout.app.domain.model.InterestIds
import com.makeout.app.domain.model.MaritalStatus
import com.makeout.app.domain.model.OnboardingDraft
import com.makeout.app.domain.model.ProfilePrompt
import com.makeout.app.domain.model.PromptDraft
import com.makeout.app.domain.repository.MediaRepository
import com.makeout.app.domain.repository.ProfileRepository
import com.makeout.app.domain.usecase.PromptRules
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val profileRepository: ProfileRepository,
    private val mediaRepository: MediaRepository,
) : ViewModel() {

    enum class Step(val title: String, val subtitle: String) {
        NAME("What should we call you?", "This is how you'll appear to other members."),
        BIRTH("When were you born?", "MakeOut is for adults 18 and over. Your birthday stays private."),
        GENDER("Who are you, and who are you looking for?", "You're in control of who sees you."),
        HEIGHT("How tall are you?", "Shown only if you keep height visible."),
        MARITAL("What's your relationship status?", "Optional, and only shown if you allow it."),
        ZODIAC("What's your sign?", "Pick it yourself, or let us read it from your birthday."),
        INTERESTS("What are you into?", "Pick at least 3 — this is how we find your people."),
        BIO("Say something real.", "Up to 200 characters. Keep it warm, keep it you."),
        PHOTOS("Add your photos", "One to four. The first is your cover."),
    }

    /**
     * A picked photograph.
     *
     * [uploadId] is generated once, when the image is selected, and survives
     * every retry (button, network, recomposition). It is the idempotency key
     * for both the storage object and the `profile_photos` row, so retrying can
     * never create a second primary photo.
     */
    data class PickedPhoto(
        val localId: String,
        val uri: String,
        val caption: String = "",
        val uploadId: String = UUID.randomUUID().toString(),
    )

    data class UiState(
        val step: Step = Step.NAME,
        val draft: OnboardingDraft = OnboardingDraft(),
        val pickedPhotos: List<PickedPhoto> = emptyList(),
        val interests: List<Interest> = emptyList(),
        val categories: List<InterestCategory> = emptyList(),
        val interestSearch: String = "",
        val expandedCategories: Set<String> = emptySet(),
        val loadingInterests: Boolean = true,
        val interestLoadError: String? = null,
        val submitting: Boolean = false,
        val uploadProgress: Float = 0f,
        /** Upload ids whose storage + metadata commit already succeeded. */
        val uploadedPhotoIds: Set<String> = emptySet(),
        val error: String? = null,
        val stepError: String? = null,
        val showDatePicker: Boolean = false,
        val completed: Boolean = false,
        /** Backend-managed prompt library (bundled copy when offline). */
        val promptCatalog: List<ProfilePrompt> = emptyList(),
        val loadingPrompts: Boolean = true,
        val promptDrafts: List<PromptDraft> = emptyList(),
    ) {
        val stepIndex: Int get() = Step.entries.indexOf(step)
        val progress: Float get() = (stepIndex + 1f) / Step.entries.size
        val selectedInterests: List<Interest>
            get() = interests.filter { it.id in draft.selectedInterestIds }
        val canContinue: Boolean
            get() = when (step) {
                Step.NAME -> Validation.displayName(draft.displayName).isValid
                Step.BIRTH -> Validation.birthDate(draft.birthDate).isValid
                Step.GENDER -> draft.gender != null
                Step.HEIGHT -> Validation.height(draft.heightCm).isValid
                Step.MARITAL -> draft.maritalStatus != null
                Step.ZODIAC -> draft.zodiac != null
                Step.INTERESTS -> draft.selectedInterestIds.size >= Validation.MIN_INTERESTS
                // A completed prompt satisfies the written-intro requirement;
                // the bio remains available as the alternative.
                Step.BIO -> (Validation.bio(draft.bio).isValid && draft.bio.isNotBlank()) ||
                    PromptRules.canSubmit(promptDrafts)
                Step.PHOTOS -> pickedPhotos.isNotEmpty()
            }
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        loadInterests(forceRefresh = false)
        loadPrompts()
    }

    private fun loadPrompts() {
        viewModelScope.launch {
            val catalog = when (val result = profileRepository.loadPrompts()) {
                is AppResult.Success -> result.data
                is AppResult.Failure -> emptyList()
            }
            _state.update { it.copy(promptCatalog = catalog, loadingPrompts = false) }
        }
    }

    fun setPromptDrafts(drafts: List<PromptDraft>) = _state.update {
        it.copy(promptDrafts = drafts.take(PromptRules.MAX_PROMPTS), stepError = null)
    }

    /** Retry is explicit: the catalogue is reference data, never a silent retry loop. */
    fun retryInterests() {
        if (_state.value.loadingInterests) return
        _state.update { it.copy(loadingInterests = true, interestLoadError = null) }
        loadInterests(forceRefresh = true)
    }

    private fun loadInterests(forceRefresh: Boolean) {
        viewModelScope.launch {
            when (val result = profileRepository.loadInterests(forceRefresh)) {
                is AppResult.Success -> {
                    val catalog = result.data
                    val categories = catalog
                        .groupBy { it.categorySlug }
                        .map { (slug, items) ->
                            InterestCategory(
                                slug = slug,
                                name = items.first().categoryName,
                                emoji = items.firstOrNull()?.emoji ?: "✨",
                                interests = items,
                            )
                        }
                        .sortedBy { it.name }
                    _state.update { current ->
                        // Selections made against the offline (slug-keyed)
                        // catalogue are rewritten onto the live ids so the
                        // chips stay highlighted after the catalogue arrives.
                        // Keys the catalogue cannot explain are kept so submit
                        // can report them instead of dropping a choice.
                        current.copy(
                            interests = catalog,
                            categories = categories,
                            loadingInterests = false,
                            interestLoadError = null,
                            draft = current.draft.copy(
                                selectedInterestIds = InterestIds.remap(
                                    current.draft.selectedInterestIds,
                                    catalog,
                                ),
                            ),
                            expandedCategories = if (current.expandedCategories.isEmpty()) {
                                categories.take(2).map { c -> c.slug }.toSet()
                            } else {
                                current.expandedCategories
                            },
                        )
                    }
                }
                is AppResult.Failure -> _state.update {
                    if (it.interests.isNotEmpty()) {
                        // A refresh failed but we already have a usable
                        // catalogue; keep showing it rather than replacing the
                        // grid with an error card.
                        it.copy(loadingInterests = false, interestLoadError = null)
                    } else {
                        it.copy(
                            loadingInterests = false,
                            interestLoadError = result.error.message,
                        )
                    }
                }
            }
        }
    }

    // --- Step 1 -------------------------------------------------------------
    fun onNameChange(value: String) {
        val sanitized = Validation.sanitizeDisplayName(value)
        _state.update {
            it.copy(draft = it.draft.copy(displayName = sanitized), stepError = null)
        }
    }

    // --- Step 2 -------------------------------------------------------------
    fun openDatePicker() = _state.update { it.copy(showDatePicker = true) }
    fun dismissDatePicker() = _state.update { it.copy(showDatePicker = false) }

    fun setBirthDate(date: LocalDate) {
        val check = Validation.birthDate(date)
        if (!check.isValid) {
            _state.update { it.copy(showDatePicker = false, stepError = check.error) }
            return
        }
        _state.update {
            it.copy(
                showDatePicker = false,
                stepError = null,
                draft = it.draft.copy(
                    birthDate = date,
                    zodiac = it.draft.zodiac ?: ZodiacSign.fromBirthDate(date),
                ),
            )
        }
    }

    // --- Step 3 -------------------------------------------------------------
    fun setGender(gender: GenderIdentity) = _state.update {
        it.copy(draft = it.draft.copy(gender = gender), stepError = null)
    }

    fun toggleDiscoverGender(gender: GenderIdentity) = _state.update { state ->
        val next = state.draft.discoverGenders.toMutableSet()
        if (!next.add(gender)) next.remove(gender)
        state.copy(draft = state.draft.copy(discoverGenders = next))
    }

    fun setIntent(intent: DiscoveryIntent) = _state.update {
        it.copy(draft = it.draft.copy(intent = intent), stepError = null)
    }

    fun setAgeRange(min: Int, max: Int) = _state.update {
        val check = Validation.ageRange(min, max)
        it.copy(
            draft = it.draft.copy(minAge = min, maxAge = max),
            stepError = check.error,
        )
    }

    fun setDistance(km: Int) = _state.update {
        it.copy(draft = it.draft.copy(maxDistanceKm = km))
    }

    // --- Step 4 -------------------------------------------------------------
    fun setHeight(cm: Int) = _state.update {
        it.copy(draft = it.draft.copy(heightCm = cm), stepError = null)
    }

    // --- Step 5 -------------------------------------------------------------
    fun setMarital(status: MaritalStatus) = _state.update {
        it.copy(draft = it.draft.copy(maritalStatus = status), stepError = null)
    }

    // --- Step 6 -------------------------------------------------------------
    fun setZodiac(sign: ZodiacSign) = _state.update {
        it.copy(draft = it.draft.copy(zodiac = sign), stepError = null)
    }

    // --- Step 7 -------------------------------------------------------------
    fun onInterestSearchChange(value: String) = _state.update { it.copy(interestSearch = value) }

    fun toggleCategory(slug: String) = _state.update { state ->
        val expanded = state.expandedCategories.toMutableSet()
        if (!expanded.add(slug)) expanded.remove(slug)
        state.copy(expandedCategories = expanded)
    }

    /**
     * Single source of truth for interest selection.
     *
     * Selection is stored as an immutable [Set] replace, never an in-place
     * mutation, so Compose always observes a new value. The event takes an id
     * rather than an object so the chip, the catalogue and persistence all
     * agree on the same key.
     */
    fun onInterestToggled(interestId: String) {
        val id = interestId.trim()
        if (id.isEmpty()) return
        _state.update { state ->
            val selected = state.draft.selectedInterestIds
            val next = if (id in selected) selected - id else selected + id
            when {
                next.size > Validation.MAX_INTERESTS -> state.copy(
                    stepError = "You can pick up to ${Validation.MAX_INTERESTS} interests.",
                )
                else -> state.copy(
                    draft = state.draft.copy(selectedInterestIds = next),
                    stepError = null,
                )
            }
        }
    }

    fun toggleInterest(interest: Interest) = onInterestToggled(interest.id)

    // --- Step 8 -------------------------------------------------------------
    fun onBioChange(value: String) {
        if (value.length > Validation.BIO_MAX) return
        _state.update {
            it.copy(draft = it.draft.copy(bio = value), stepError = null)
        }
    }

    // --- Step 9 -------------------------------------------------------------
    fun addPhotos(uris: List<String>) = _state.update { state ->
        val room = Validation.MAX_PHOTOS - state.pickedPhotos.size
        if (room <= 0) {
            state.copy(stepError = "You can add up to ${Validation.MAX_PHOTOS} photos.")
        } else {
            val added = uris.take(room).mapIndexed { index, uri ->
                                PickedPhoto(
                    localId = "local-${UUID.randomUUID()}",
                    uri = uri,
                    uploadId = UUID.randomUUID().toString(),
                )
            }
            state.copy(pickedPhotos = state.pickedPhotos + added, stepError = null)
        }
    }

    fun removePhoto(localId: String) = _state.update { state ->
        state.copy(pickedPhotos = state.pickedPhotos.filterNot { it.localId == localId })
    }

    fun setCaption(localId: String, caption: String) {
        if (caption.length > Validation.MAX_PHOTO_CAPTION) return
        _state.update { state ->
            state.copy(
                pickedPhotos = state.pickedPhotos.map {
                    if (it.localId == localId) it.copy(caption = caption) else it
                },
            )
        }
    }

    // --- Navigation ---------------------------------------------------------
    fun next() {
        val current = _state.value
        if (!current.canContinue) {
            _state.update { it.copy(stepError = validationMessage(it)) }
            return
        }
        val nextIndex = (current.stepIndex + 1).coerceAtMost(Step.entries.size - 1)
        if (nextIndex == current.stepIndex) {
            submit()
            return
        }
        _state.update { it.copy(step = Step.entries[nextIndex], stepError = null) }
    }

    fun back(): Boolean {
        val current = _state.value
        if (current.stepIndex == 0) return false
        _state.update { it.copy(step = Step.entries[current.stepIndex - 1], stepError = null) }
        return true
    }

    fun submit() {
        val current = _state.value
        if (current.submitting) return

        val nameCheck = Validation.displayName(current.draft.displayName)
        if (!nameCheck.isValid) {
            _state.update { it.copy(step = Step.NAME, stepError = nameCheck.error) }
            return
        }
        if (!Validation.birthDate(current.draft.birthDate).isValid) {
            _state.update { it.copy(step = Step.BIRTH, stepError = "Add a valid date of birth.") }
            return
        }
        if (current.draft.selectedInterestIds.size < Validation.MIN_INTERESTS) {
            _state.update { it.copy(step = Step.INTERESTS, stepError = "Pick at least 3 interests.") }
            return
        }
        if (current.pickedPhotos.isEmpty()) {
            _state.update { it.copy(step = Step.PHOTOS, stepError = "Add at least one photo.") }
            return
        }

        // Claim the submission synchronously: a double tap must not enqueue two
        // uploads and two `complete_onboarding` calls. The flag is only cleared
        // when the attempt finishes (success or failure).
        _state.update { it.copy(submitting = true, uploadProgress = 0f, error = null) }

        viewModelScope.launch {
            // Resolve offline slug selections to server UUIDs *before* any
            // photo upload. A failure here keeps every choice and every photo
            // intact and sends the user back to the interest step.
            val canonicalInterestIds = canonicalInterestIds(current)
            if (canonicalInterestIds == null) {
                _state.update {
                    it.copy(
                        submitting = false,
                        step = Step.INTERESTS,
                        stepError = "We couldn't confirm your interests. Reconnect and try again.",
                    )
                }
                return@launch
            }
            val draftToSave = current.draft.copy(selectedInterestIds = canonicalInterestIds)

            val photoCount = current.pickedPhotos.size
            for ((index, picked) in current.pickedPhotos.withIndex()) {
                // A photo that already committed is never uploaded twice; this is
                // what makes "Finish profile" retry after a failure cheap and
                // duplicate-free.
                if (picked.uploadId in _state.value.uploadedPhotoIds) {
                    _state.update { it.copy(uploadProgress = ((index + 1f) / photoCount) * 0.85f) }
                    continue
                }
                val upload = mediaRepository.uploadPhoto(
                    uri = android.net.Uri.parse(picked.uri),
                    caption = picked.caption.takeIf { it.isNotBlank() },
                    position = index,
                    isPrimary = index == 0,
                    uploadId = picked.uploadId,
                    onProgress = { fraction ->
                        val overall = (index + fraction) / photoCount
                        _state.update { it.copy(uploadProgress = overall * 0.85f) }
                    },
                )
                if (upload is AppResult.Failure) {
                    _state.update {
                        it.copy(
                            submitting = false,
                            error = upload.error.message,
                            step = Step.PHOTOS,
                        )
                    }
                    return@launch
                }
                _state.update {
                    it.copy(uploadedPhotoIds = it.uploadedPhotoIds + picked.uploadId)
                }
            }

            _state.update { it.copy(uploadProgress = 0.9f) }
            when (val result = profileRepository.completeOnboarding(draftToSave)) {
                is AppResult.Success -> {
                    // Prompts are saved after the profile exists (they reference
                    // it). A failure is reported honestly but never blocks a
                    // profile that has already been created.
                    val promptError = if (current.promptDrafts.isNotEmpty()) {
                        when (val saved = profileRepository.savePrompts(current.promptDrafts)) {
                            is AppResult.Success -> null
                            is AppResult.Failure ->
                                "Your profile is saved, but your prompt wasn't. Add it from Edit Profile."
                        }
                    } else {
                        null
                    }
                    _state.update {
                        it.copy(
                            submitting = false,
                            uploadProgress = 1f,
                            completed = true,
                            error = promptError,
                        )
                    }
                }
                is AppResult.Failure -> _state.update {
                    it.copy(submitting = false, error = result.error.message)
                }
            }
        }
    }

    /**
     * Offline catalogue entries are keyed by slug; the RPC needs UUIDs.
     * Returns null when a choice cannot be tied to a live catalogue row, so the
     * caller can ask the user to retry instead of persisting a partial set.
     */
    private suspend fun canonicalInterestIds(current: UiState): Set<String>? {
        val selected = current.draft.selectedInterestIds
        var catalog = current.interests
        var resolution = InterestIds.canonicalForServer(selected, catalog)

        if (resolution.unresolved.isNotEmpty()) {
            when (val refreshed = profileRepository.loadInterests(forceRefresh = true)) {
                is AppResult.Success -> {
                    catalog = refreshed.data
                    resolution = InterestIds.canonicalForServer(selected, catalog)
                }
                is AppResult.Failure -> return null
            }
        }

        return resolution.ids.takeIf {
            resolution.unresolved.isEmpty() && it.size >= Validation.MIN_INTERESTS
        }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    private fun validationMessage(state: UiState): String = when (state.step) {
        Step.NAME -> Validation.displayName(state.draft.displayName).error ?: "Add your name."
        Step.BIRTH -> Validation.birthDate(state.draft.birthDate).error ?: "Add your birthday."
        Step.GENDER -> "Tell us how you identify."
        Step.HEIGHT -> "Pick a height."
        Step.MARITAL -> "Pick a status, or choose 'prefer not to say'."
        Step.ZODIAC -> "Pick your sign."
        Step.INTERESTS -> "Pick at least ${Validation.MIN_INTERESTS} interests."
        Step.BIO -> "Add a short intro or answer one prompt."
        Step.PHOTOS -> "Add at least one photo."
    }
}
