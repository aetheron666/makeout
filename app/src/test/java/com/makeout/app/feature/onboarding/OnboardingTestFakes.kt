package com.makeout.app.feature.onboarding

import android.net.Uri
import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult
import com.makeout.app.domain.model.DiscoveryFilters
import com.makeout.app.domain.model.Interest
import com.makeout.app.domain.model.MyProfile
import com.makeout.app.domain.model.NotificationSettings
import com.makeout.app.domain.model.OnboardingDraft
import com.makeout.app.domain.model.ProfileFieldUpdates
import com.makeout.app.domain.model.ProfilePhoto
import com.makeout.app.domain.model.ProfilePrompt
import com.makeout.app.domain.model.PromptAnswer
import com.makeout.app.domain.model.PromptDraft
import com.makeout.app.domain.repository.MediaRepository
import com.makeout.app.domain.repository.ProfileRepository
import com.makeout.app.domain.repository.UploadedPhoto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** Shared fakes for the onboarding unit and Compose tests. */
internal class FakeProfileRepository(
    initialProfile: MyProfile? = null,
    var loadHandler: (Boolean) -> AppResult<List<Interest>> = { AppResult.Success(emptyList()) },
) : ProfileRepository {

    private val profileState = MutableStateFlow(initialProfile)
    override val myProfile: Flow<MyProfile?> = profileState

    var loadCalls = 0
    val forcedRefreshCalls = mutableListOf<Boolean>()

    var completeResult: AppResult<MyProfile?> = AppResult.Success(null)
    var completeCalls = 0
    var completeGate: CompletableDeferred<Unit>? = null
    val submittedDrafts = mutableListOf<OnboardingDraft>()

    override suspend fun loadInterests(forceRefresh: Boolean): AppResult<List<Interest>> {
        loadCalls++
        forcedRefreshCalls += forceRefresh
        return loadHandler(forceRefresh)
    }

    override suspend fun completeOnboarding(draft: OnboardingDraft): AppResult<MyProfile?> {
        completeCalls++
        submittedDrafts += draft
        completeGate?.await()
        return completeResult
    }

    override suspend fun refresh(): AppResult<MyProfile?> = AppResult.Success(profileState.value)
    override suspend fun restoreCached(): MyProfile? = profileState.value
    override suspend fun updateFilters(filters: DiscoveryFilters): AppResult<Unit> = AppResult.Success(Unit)
    override suspend fun setPaused(paused: Boolean): AppResult<Unit> = AppResult.Success(Unit)
    override suspend fun updatePrivacy(
        showHeight: Boolean,
        showMarital: Boolean,
        showInViews: Boolean,
        discoverable: Boolean,
    ): AppResult<Unit> = AppResult.Success(Unit)

    override suspend fun updateLocation(lat: Double, lng: Double, city: String?): AppResult<Unit> =
        AppResult.Success(Unit)

    override suspend fun updateNotificationSettings(settings: NotificationSettings): AppResult<Unit> =
        AppResult.Success(Unit)

    // --- Profile prompts / Edit Profile -----------------------------------
    var promptCatalog: List<ProfilePrompt> = emptyList()
    var savedPrompts: List<PromptDraft> = emptyList()

    override suspend fun loadPrompts(forceRefresh: Boolean): AppResult<List<ProfilePrompt>> =
        AppResult.Success(promptCatalog)

    override suspend fun myPrompts(): AppResult<List<PromptAnswer>> = AppResult.Success(emptyList())

    override suspend fun savePrompts(prompts: List<PromptDraft>): AppResult<List<PromptAnswer>> {
        savedPrompts = prompts
        return AppResult.Success(emptyList())
    }

    override suspend fun updateProfileFields(fields: ProfileFieldUpdates): AppResult<MyProfile?> =
        AppResult.Success(null)

    override suspend fun updateInterests(interestIds: Set<String>): AppResult<MyProfile?> =
        AppResult.Success(null)

    override suspend fun updatePhotoDetails(
        photoId: String,
        caption: String?,
        position: Int?,
        isPrimary: Boolean?,
    ): AppResult<MyProfile?> = AppResult.Success(null)

    override suspend fun reorderPhotos(photoIds: List<String>): AppResult<MyProfile?> =
        AppResult.Success(null)
}

internal class FakeMediaRepository : MediaRepository {
    var uploadCalls = 0
    /** Upload ids the ViewModel sent, in call order. */
    val uploadIds = mutableListOf<String>()
    /** Fail this many uploads before succeeding (simulates a retry scenario). */
    var failuresRemaining = 0
    var uploadResult: AppResult<UploadedPhoto> = AppResult.Success(
        UploadedPhoto(
            objectKey = "key",
            variants = emptyMap(),
            width = 1080,
            height = 1350,
            bytes = 1024,
            checksum = "checksum",
            blurHash = null,
        ),
    )

    override suspend fun uploadPhoto(
        uri: Uri,
        caption: String?,
        position: Int,
        isPrimary: Boolean,
        uploadId: String,
        onProgress: (Float) -> Unit,
    ): AppResult<UploadedPhoto> {
        uploadCalls++
        uploadIds += uploadId
        onProgress(1f)
        if (failuresRemaining > 0) {
            failuresRemaining--
            return AppResult.Failure(AppError.network())
        }
        return uploadResult
    }

    override suspend fun deletePhoto(photoId: String): AppResult<Unit> = AppResult.Success(Unit)
    override suspend fun resolveImages(objectKeys: List<String>): Map<String, String> = emptyMap()
    override suspend fun resolvePhoto(photo: ProfilePhoto): ProfilePhoto = photo
}

internal fun interest(
    id: String,
    slug: String,
    name: String,
    category: String = "food-drinks",
    categoryName: String = "Food & Drinks",
) = Interest(
    id = id,
    slug = slug,
    name = name,
    emoji = "•",
    categorySlug = category,
    categoryName = categoryName,
)

internal fun liveCatalog() = listOf(
    interest("11111111-1111-4111-8111-111111111111", "coffee", "Coffee"),
    interest("22222222-2222-4222-8222-222222222222", "tea", "Tea"),
    interest("33333333-3333-4333-8333-333333333333", "beer", "Beer"),
    interest(
        "44444444-4444-4444-8444-444444444444",
        "books",
        "Books",
        category = "lifestyle",
        categoryName = "Lifestyle",
    ),
)

internal fun offlineCatalog() = listOf(
    interest("coffee", "coffee", "Coffee"),
    interest("tea", "tea", "Tea"),
    interest("beer", "beer", "Beer"),
    interest("books", "books", "Books", category = "lifestyle", categoryName = "Lifestyle"),
)
