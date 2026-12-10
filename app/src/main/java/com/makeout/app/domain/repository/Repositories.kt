package com.makeout.app.domain.repository

import android.net.Uri
import com.makeout.app.core.common.AppResult
import com.makeout.app.core.datastore.AuthSession
import com.makeout.app.domain.model.AdPlacement
import com.makeout.app.domain.model.ChatMessage
import com.makeout.app.domain.model.ConversationSummary
import com.makeout.app.domain.model.DiscoveryFilters
import com.makeout.app.domain.model.ApproximateMap
import com.makeout.app.domain.model.DiscoveryProfile
import com.makeout.app.domain.model.DeletionRequest
import com.makeout.app.domain.model.FeedPage
import com.makeout.app.domain.model.GeoFix
import com.makeout.app.domain.model.DailyRewardClaim
import com.makeout.app.domain.model.DailyRewardStatus
import com.makeout.app.domain.model.HeartAdSession
import com.makeout.app.domain.model.HeartAdStatus
import com.makeout.app.domain.model.HeartHistoryPage
import com.makeout.app.domain.model.HeartPurchaseReceipt
import com.makeout.app.domain.model.HeartSpendResult
import com.makeout.app.domain.model.HeartStoreProduct
import com.makeout.app.domain.model.HeartWallet
import com.makeout.app.domain.model.Interest
import com.makeout.app.domain.model.LikerEntry
import com.makeout.app.domain.model.MatchSummary
import com.makeout.app.domain.model.MyProfile
import com.makeout.app.domain.model.NotificationSettings
import com.makeout.app.domain.model.OnboardingDraft
import com.makeout.app.domain.model.ProfileFieldUpdates
import com.makeout.app.domain.model.ProfilePhoto
import com.makeout.app.domain.model.ProfilePrompt
import com.makeout.app.domain.model.PromptAnswer
import com.makeout.app.domain.model.SearchPage
import com.makeout.app.domain.model.SuperLikeOutcome
import com.makeout.app.domain.model.SuperLikeStatus
import com.makeout.app.domain.model.SwipeAction
import com.makeout.app.domain.model.UsageQuota
import com.makeout.app.domain.model.ViewerEntry
import kotlinx.coroutines.flow.Flow

data class SwipeOutcome(
    val matched: Boolean,
    val matchId: String?,
    val conversationId: String?,
    val likesRemaining: Int,
)

data class UploadedPhoto(
    val objectKey: String,
    val variants: Map<String, String>,
    val width: Int,
    val height: Int,
    val bytes: Int,
    val checksum: String,
    val blurHash: String?,
)

data class LikesSnapshot(
    val likes: List<LikerEntry>,
    val total: Int,
    val revealLimit: Int,
    val superLikeTotal: Int = 0,
)

data class ViewsSnapshot(
    val views: List<ViewerEntry>,
    val revealLimit: Int,
)

data class AdClaim(
    val claimId: String,
    val customData: String,
    val placement: String,
)

enum class AdClaimState { PENDING, VERIFIED, REJECTED, UNKNOWN }

/** Counts shown on the bottom navigation. All three come from the server. */
data class BadgeCounts(
    val likes: Int = 0,
    val matches: Int = 0,
    val messages: Int = 0,
) {
    val total: Int get() = likes + matches + messages
}

enum class BadgeSection(val apiValue: String) {
    LIKES("likes"),
    MATCHES("matches"),
    MESSAGES("messages"),
}

interface BadgeRepository {
    val counts: Flow<BadgeCounts>
    suspend fun refresh(): AppResult<BadgeCounts>
    /** Marks a section as seen server-side, then reconciles the counters. */
    suspend fun markSeen(section: BadgeSection)
    /** Emits when a new like/match arrives over Realtime (reconciliation hint). */
    fun signals(): Flow<Unit>
}

interface AuthRepository {
    val session: Flow<AuthSession?>
    fun isBackendConfigured(): Boolean
    suspend fun signInWithGoogle(idToken: String, nonce: String?): AppResult<Unit>
    suspend fun requestEmailOtp(email: String): AppResult<Unit>
    suspend fun verifyEmailOtp(email: String, code: String): AppResult<Unit>

    /**
     * Ends the authenticated session.
     *
     * The server-side session is revoked first so the access and refresh tokens
     * stop working everywhere. If that call cannot reach the backend the local
     * session is kept and a failure is returned, so the member can retry rather
     * than being told a sign-out happened remotely when it did not.
     *
     * [localOnly] skips revocation and clears just this device; the remote
     * session then expires on its own. It is only used when the member
     * explicitly chooses it.
     */
    suspend fun signOut(localOnly: Boolean = false): AppResult<Unit>

    suspend fun deleteAccount(): AppResult<Unit>
    suspend fun currentUserId(): String?
}

interface ProfileRepository {
    val myProfile: Flow<MyProfile?>
    suspend fun refresh(): AppResult<MyProfile?>
    suspend fun restoreCached(): MyProfile?
    suspend fun loadInterests(forceRefresh: Boolean = false): AppResult<List<Interest>>
    suspend fun completeOnboarding(draft: OnboardingDraft): AppResult<MyProfile?>
    suspend fun updateFilters(filters: DiscoveryFilters): AppResult<Unit>
    suspend fun setPaused(paused: Boolean): AppResult<Unit>
    suspend fun updatePrivacy(showHeight: Boolean, showMarital: Boolean, showInViews: Boolean, discoverable: Boolean): AppResult<Unit>
    suspend fun updateLocation(lat: Double, lng: Double, city: String?): AppResult<Unit>
    suspend fun updateNotificationSettings(settings: NotificationSettings): AppResult<Unit>

    // --- Profile prompts ---------------------------------------------------
    /** Backend-managed prompt catalogue, with a bundled offline fallback. */
    suspend fun loadPrompts(forceRefresh: Boolean = false): AppResult<List<ProfilePrompt>>
    suspend fun myPrompts(): AppResult<List<PromptAnswer>>
    suspend fun savePrompts(prompts: List<com.makeout.app.domain.model.PromptDraft>): AppResult<List<PromptAnswer>>

    // --- Dedicated Edit Profile -------------------------------------------
    suspend fun updateProfileFields(fields: ProfileFieldUpdates): AppResult<MyProfile?>
    suspend fun updateInterests(interestIds: Set<String>): AppResult<MyProfile?>
    suspend fun updatePhotoDetails(
        photoId: String,
        caption: String?,
        position: Int? = null,
        isPrimary: Boolean? = null,
    ): AppResult<MyProfile?>
    suspend fun reorderPhotos(photoIds: List<String>): AppResult<MyProfile?>
}

interface DiscoveryRepository {
    /**
     * Cached first for `for_you`; every `nearby` call is a live server query
     * because distance eligibility must never come from a stale list.
     */
    suspend fun feed(
        mode: FeedMode,
        forceRefresh: Boolean = false,
        location: GeoFix? = null,
        cursor: String? = null,
    ): AppResult<FeedPage>
    /**
     * One discovery batch (ten profiles). Cursor-paged and never cached for
     * Nearby, whose 20 km eligibility is always decided by the server now.
     */
    suspend fun batch(
        mode: FeedMode,
        cursor: String? = null,
        location: GeoFix? = null,
    ): AppResult<FeedPage>
    /** Warm-start queue from Room; empty for Nearby. */
    suspend fun cached(mode: FeedMode): AppResult<FeedPage>
    /** Sign-out / preference change: drops this member's cached discovery data. */
    suspend fun clearCache()
    suspend fun swipe(targetId: String, action: SwipeAction): AppResult<SwipeOutcome>
    /** Server-authorised weekly Super Like. Entitlement lives entirely in SQL. */
    suspend fun superLike(targetId: String, idempotencyKey: String): AppResult<SuperLikeOutcome>
    suspend fun superLikeStatus(): AppResult<SuperLikeStatus>
    suspend fun profile(userId: String): AppResult<DiscoveryProfile>
    /**
     * Server-side search over discoverable public profile attributes.
     *
     * [traceId] is used only by the debug search trace; the server never sees it.
     */
    suspend fun search(
        query: String,
        cursor: String? = null,
        traceId: String? = null,
    ): AppResult<SearchPage>
    /** Approximate marker positions for one profile; null when unavailable. */
    suspend fun nearbyMap(userId: String): AppResult<ApproximateMap?>
    suspend fun recordView(userId: String)
    suspend fun quota(): AppResult<UsageQuota>
}

enum class FeedMode(val apiValue: String) { FOR_YOU("for_you"), NEARBY("nearby") }

interface LikesRepository {
    suspend fun likes(): AppResult<LikesSnapshot>
    suspend fun views(): AppResult<ViewsSnapshot>
}

interface MatchesRepository {
    val matches: Flow<List<MatchSummary>>
    suspend fun refresh(sort: MatchSort = MatchSort.RECENT): AppResult<List<MatchSummary>>
    suspend fun conversationForMatch(matchId: String): AppResult<String>
}

enum class MatchSort(val apiValue: String) { RECENT("recent"), ACTIVE("active"), NEARBY("nearby") }

interface MessagingRepository {
    val conversations: Flow<List<ConversationSummary>>
    fun messages(conversationId: String): Flow<List<ChatMessage>>
    suspend fun refreshConversations(): AppResult<Unit>
    suspend fun loadMessages(conversationId: String, before: Long? = null): AppResult<Unit>
    suspend fun send(conversationId: String, body: String): AppResult<ChatMessage>
    suspend fun retry(conversationId: String, clientId: String)
    suspend fun markRead(conversationId: String)
    fun realtime(conversationId: String): Flow<RealtimeSignal>
}

sealed interface RealtimeSignal {
    data class NewMessage(val message: ChatMessage) : RealtimeSignal
    data class Typing(val displayName: String) : RealtimeSignal
    data object Subscribed : RealtimeSignal
    data class Failed(val message: String) : RealtimeSignal
}

interface AdsRepository {
    suspend fun createClaim(placement: AdPlacement): AppResult<AdClaim>
    suspend fun checkClaim(claimId: String): AppResult<AdClaimState>
    suspend fun redeem(placement: AdPlacement): AppResult<Int>
}

interface MediaRepository {
    /**
     * Uploads (or re-registers) one picked photograph.
     *
     * [uploadId] is generated once when the member picks the image and reused
     * for every retry, so storage keys and the metadata row are stable and a
     * retry can never create a second primary photo.
     */
    suspend fun uploadPhoto(
        uri: Uri,
        caption: String?,
        position: Int,
        isPrimary: Boolean,
        uploadId: String,
        onProgress: (Float) -> Unit = {},
    ): AppResult<UploadedPhoto>
    suspend fun deletePhoto(photoId: String): AppResult<Unit>
    /** Resolves stored object keys to short-lived signed URLs (batched, cached). */
    suspend fun resolveImages(objectKeys: List<String>): Map<String, String>
    suspend fun resolvePhoto(photo: ProfilePhoto): ProfilePhoto
}

interface SafetyRepository {
    suspend fun block(userId: String): AppResult<Unit>
    suspend fun unblock(userId: String): AppResult<Unit>
    suspend fun report(userId: String, reason: String, details: String?, messageId: String? = null): AppResult<Unit>
}

/**
 * Hearts wallet and reward flow.
 *
 * The client can open a reward session and ask for its status; it can never
 * credit a balance. Credits only happen after AdMob's signed SSV callback is
 * verified server-side.
 */
interface HeartsRepository {
    suspend fun wallet(): AppResult<HeartWallet>
    suspend fun beginAdSession(adUnitId: String?): AppResult<HeartAdSession>
    suspend fun adStatus(nonce: String): AppResult<HeartAdStatus>
    suspend fun unlockLiker(userId: String): AppResult<HeartSpendResult>

    /** The one-time seven-day welcome track, as the server sees it. */
    suspend fun dailyRewardStatus(): AppResult<DailyRewardStatus>

    /** Claims the next reward; the server decides the day and the amount. */
    suspend fun claimDailyReward(): AppResult<DailyRewardClaim>

    /** Purchasable packages. Prices are fetched separately from Play Billing. */
    suspend fun storeProducts(): AppResult<List<HeartStoreProduct>>

    /** Sends a Play purchase token to the verification function. */
    suspend fun verifyPurchase(productId: String, purchaseToken: String): AppResult<HeartPurchaseReceipt>

    /** Paginated ledger, newest first. */
    suspend fun transactionHistory(limit: Int = 20, before: java.time.Instant? = null): AppResult<HeartHistoryPage>
}

/** Consent and consent-controlled approximate location sharing. */
interface PrivacyRepository {
    suspend fun locationSharing(): AppResult<com.makeout.app.domain.model.LocationSharing>
    suspend fun setLocationSharing(
        enabled: Boolean,
        audience: com.makeout.app.domain.model.LocationAudience,
    ): AppResult<com.makeout.app.domain.model.LocationSharing>
    suspend fun addViewer(userId: String): AppResult<com.makeout.app.domain.model.LocationSharing>
    suspend fun removeViewer(userId: String): AppResult<com.makeout.app.domain.model.LocationSharing>
    suspend fun recordConsent(
        documentKey: String,
        documentVersion: String,
        purpose: String,
        action: String,
    ): AppResult<Unit>
    suspend fun consents(): AppResult<List<com.makeout.app.domain.model.ConsentRecord>>

    /**
     * Submits an authenticated privacy request (access, correction, deletion,
     * consent withdrawal or complaint). Returns the stored reference number.
     */
    suspend fun submitPrivacyRequest(
        type: com.makeout.app.domain.model.PrivacyRequestType,
        details: String,
    ): AppResult<com.makeout.app.domain.model.PrivacyRequestReceipt>

    /** The member's own privacy-request history, newest first. */
    suspend fun privacyRequests(): AppResult<List<com.makeout.app.domain.model.PrivacyRequest>>
}

/** Account-deletion requests, processed by the MakeOut team. */
interface AccountRepository {
    suspend fun requestDeletion(reason: String?): AppResult<DeletionRequest>
    suspend fun currentRequest(): AppResult<DeletionRequest?>
}
