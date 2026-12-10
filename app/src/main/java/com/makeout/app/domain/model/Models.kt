package com.makeout.app.domain.model

import com.makeout.app.core.common.ZodiacSign
import java.time.Instant
import java.time.LocalDate

enum class DiscoveryIntent(val apiValue: String, val label: String, val emoji: String) {
    DATING("dating", "Dating", "💘"),
    FRIENDSHIP("friendship", "Friendship", "🤝"),
    BOTH("both", "Both", "✨");

    companion object {
        fun fromApi(value: String?): DiscoveryIntent =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: BOTH
    }
}

enum class GenderIdentity(val apiValue: String, val label: String) {
    WOMAN("woman", "Woman"),
    MAN("man", "Man"),
    NON_BINARY("non_binary", "Non-binary"),
    OTHER("other", "Other"),
    PREFER_NOT_TO_SAY("prefer_not_to_say", "Prefer not to say");

    companion object {
        fun fromApi(value: String?): GenderIdentity =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: PREFER_NOT_TO_SAY
    }
}

enum class MaritalStatus(val apiValue: String, val label: String, val emoji: String) {
    SINGLE("single", "Single · Never married", "🌱"),
    DIVORCED("divorced", "Divorced", "🌤"),
    WIDOWED("widowed", "Widowed", "🕊"),
    SEPARATED("separated", "Separated", "🌗"),
    PREFER_NOT_TO_SAY("prefer_not_to_say", "Prefer not to say", "🤫");

    companion object {
        fun fromApi(value: String?): MaritalStatus? =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) }
    }
}

enum class PhotoModerationStatus(val apiValue: String) {
    PENDING("pending"), APPROVED("approved"), REJECTED("rejected"), REMOVED("removed");

    companion object {
        fun fromApi(value: String?): PhotoModerationStatus =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: PENDING
    }
}

enum class SwipeAction(val apiValue: String) { LIKE("like"), PASS("pass") }

enum class MessageStatus { SENDING, SENT, DELIVERED, READ, FAILED }

enum class AdPlacement(val apiValue: String) {
    LIKES_REWARDED("likes_rewarded"),
    VIEWS_REWARDED("views_rewarded"),
    BOOST_REWARDED("boost_rewarded"),
    EXTRA_LIKES("extra_likes"),
}

/** A single stored photo with its pre-generated variants (thumb / card / full). */
data class ProfilePhoto(
    val id: String,
    val variants: Map<String, String>,
    val caption: String? = null,
    val position: Int = 0,
    val isPrimary: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val blurHash: String? = null,
    val moderationStatus: PhotoModerationStatus = PhotoModerationStatus.PENDING,
    val checksum: String? = null,
) {
    fun url(variant: MediaVariant = MediaVariant.CARD): String? = variants[variant.key]

    companion object {
        const val VARIANT_THUMB = "thumb"
        const val VARIANT_CARD = "card"
        const val VARIANT_FULL = "full"
    }
}

enum class MediaVariant(val key: String) {
    THUMB(ProfilePhoto.VARIANT_THUMB),
    CARD(ProfilePhoto.VARIANT_CARD),
    FULL(ProfilePhoto.VARIANT_FULL),
}

data class Interest(
    val id: String,
    val slug: String,
    val name: String,
    val emoji: String,
    val categorySlug: String,
    val categoryName: String,
    val isAdult: Boolean = false,
)

data class InterestCategory(
    val slug: String,
    val name: String,
    val emoji: String,
    val interests: List<Interest>,
)

/** The signed-in user's own profile. Contains private fields never sent to others. */
data class MyProfile(
    val id: String,
    val displayName: String,
    val birthDate: LocalDate?,
    val gender: GenderIdentity,
    val intent: DiscoveryIntent,
    val bio: String,
    val heightCm: Int?,
    val maritalStatus: MaritalStatus?,
    val zodiac: ZodiacSign?,
    val city: String?,
    val interests: List<Interest>,
    val photos: List<ProfilePhoto>,
    val isPremium: Boolean = false,
    val isVerified: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val isDiscoverable: Boolean = true,
    val discoveryPaused: Boolean = false,
    val showHeight: Boolean = true,
    val showMaritalStatus: Boolean = true,
    val showInViewHistory: Boolean = true,
    val lastActiveAt: Instant? = null,
) {
    val age: Int? get() = birthDate?.let { com.makeout.app.core.common.Validation.age(it) }
    val primaryPhoto: ProfilePhoto? get() = photos.firstOrNull { it.isPrimary } ?: photos.firstOrNull()
    val approvedPhotos: List<ProfilePhoto>
        get() = photos.filter { it.moderationStatus == PhotoModerationStatus.APPROVED }

    /** Server enforces the same rules; this drives the "finish your profile" banner. */
    fun missingOnboardingSteps(): List<String> = buildList {
        if (displayName.isBlank()) add("Name")
        if (birthDate == null) add("Date of birth")
        if (interests.size < 3) add("At least 3 interests")
        if (approvedPhotos.isEmpty()) add("An approved photo")
    }

    val isReadyForDiscovery: Boolean
        get() = onboardingCompleted && isDiscoverable && !discoveryPaused && missingOnboardingSteps().isEmpty()
}

/** A profile as shown to other users. Deliberately excludes private fields. */
data class DiscoveryProfile(
    val id: String,
    val displayName: String,
    val age: Int?,
    val distanceKm: Double?,
    val city: String?,
    val bio: String,
    val photos: List<ProfilePhoto>,
    val interests: List<Interest>,
    val heightCm: Int?,
    val maritalStatus: MaritalStatus?,
    val zodiac: ZodiacSign?,
    val intent: DiscoveryIntent,
    val isPremium: Boolean = false,
    val isVerified: Boolean = false,
    val lastActiveAt: Instant? = null,
    val sharedInterestCount: Int = 0,
    val gender: GenderIdentity? = null,
    /** Optional, member-provided. Hidden when the backend has no value. */
    val profession: String? = null,
    /** Legacy single prompt, still populated for older backends/clients. */
    val idealSunday: String? = null,
    val relationshipGoals: List<String> = emptyList(),
    /** The member's chosen prompts, already ordered by them. */
    val prompts: List<PromptAnswer> = emptyList(),
    /**
     * True for seeded fixture profiles. They are labelled as samples in the UI
     * and the backend refuses to create likes/matches/messages for them.
     */
    val isDemo: Boolean = false,
) {
    val primaryPhoto: ProfilePhoto? get() = photos.firstOrNull { it.isPrimary } ?: photos.firstOrNull()
    val isOnline: Boolean get() = com.makeout.app.core.common.Formatters.isOnline(lastActiveAt)
}

data class DiscoveryFilters(
    val intent: DiscoveryIntent = DiscoveryIntent.BOTH,
    val minAge: Int = 18,
    val maxAge: Int = 45,
    val maxDistanceKm: Int = 50,
    val gender: Set<GenderIdentity> = emptySet(),
    val onlyVerified: Boolean = false,
)

data class MatchSummary(
    val id: String,
    val otherUserId: String,
    val conversationId: String?,
    val displayName: String,
    val age: Int?,
    val photo: ProfilePhoto?,
    val matchedAt: Instant?,
    val lastActiveAt: Instant?,
    val hasConversation: Boolean,
)

data class ConversationSummary(
    val id: String,
    val matchId: String,
    val otherUserId: String,
    val displayName: String,
    val photo: ProfilePhoto?,
    val lastMessage: String?,
    val lastMessageAt: Instant?,
    val unreadCount: Int,
    val lastActiveAt: Instant?,
    val isTyping: Boolean = false,
)

data class ChatMessage(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val body: String,
    val createdAt: Instant,
    val status: MessageStatus,
    val isMine: Boolean,
    val clientId: String? = null,
    val readAt: Instant? = null,
)

data class LikerEntry(
    val userId: String,
    val displayName: String,
    val age: Int?,
    val photo: ProfilePhoto?,
    val likedAt: Instant?,
    val isMutual: Boolean,
    val isRevealed: Boolean,
    /** A distinct weekly Super Like from this member. */
    val isSuper: Boolean = false,
    val superLikedAt: Instant? = null,
    /** Revealed by spending Hearts, even when the free preview limit is used up. */
    val isUnlocked: Boolean = false,
)

data class ViewerEntry(
    val userId: String,
    val displayName: String,
    val age: Int?,
    val photo: ProfilePhoto?,
    val viewedAt: Instant?,
    val isMutual: Boolean,
    val isRevealed: Boolean,
)

data class UsageQuota(
    val likesUsed: Int = 0,
    val likesLimit: Int = 50,
    val introsUsed: Int = 0,
    val introLimit: Int = 3,
    val rewardedBonus: Int = 0,
    /** Server-controlled ad frequency, so it can change without an app update. */
    val nativeAdFrequency: Int = 6,
) {
    val likesRemaining: Int get() = (likesLimit + rewardedBonus - likesUsed).coerceAtLeast(0)
}

data class FeedPage(
    val profiles: List<DiscoveryProfile>,
    val nextCursor: String?,
    val sponsoredEvery: Int = 6,
    /** Effective Nearby radius the server applied, in metres. */
    val radiusMeters: Int = 20_000,
    /** Nearby needs a stored position before it can answer honestly. */
    val needsLocation: Boolean = false,
)

/** A coarse position. The server coarsens it again before storing it. */
data class GeoFix(val lat: Double, val lng: Double)

/** Where a like already stands between the viewer and a search result. */
enum class RequestState(val apiValue: String, val label: String) {
    NONE("none", "Send Request"),
    LIKED("liked", "Request Sent"),
    INCOMING("incoming", "Liked You"),
    MATCHED("matched", "Matched");

    companion object {
        fun fromApi(value: String?): RequestState =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: NONE
    }
}

data class SearchResult(
    val profile: DiscoveryProfile,
    val requestState: RequestState,
)

data class SearchPage(
    val results: List<SearchResult>,
    val nextCursor: String?,
)

/**
 * Approximate positions for the illustrative map. Both points are already
 * generalised server-side; the peer point is a per-viewer, per-day fuzz of a
 * coarse grid cell, never a real position.
 */
data class ApproximateMap(
    val viewer: GeoFix,
    val peer: GeoFix,
    val distanceKm: Double?,
    val areaLabel: String?,
)

data class OnboardingDraft(
    val displayName: String = "",
    val birthDate: LocalDate? = null,
    val gender: GenderIdentity? = null,
    val discoverGenders: Set<GenderIdentity> = emptySet(),
    val intent: DiscoveryIntent = DiscoveryIntent.BOTH,
    val minAge: Int = 18,
    val maxAge: Int = 45,
    val maxDistanceKm: Int = 50,
    val heightCm: Int = 170,
    val maritalStatus: MaritalStatus? = null,
    val zodiac: ZodiacSign? = null,
    val selectedInterestIds: Set<String> = emptySet(),
    val bio: String = "",
    val photos: List<DraftPhoto> = emptyList(),
) {
    val completedSteps: Int
        get() = listOf(
            displayName.isNotBlank(),
            birthDate != null,
            gender != null && discoverGenders.isNotEmpty(),
            true,
            maritalStatus != null,
            zodiac != null,
            selectedInterestIds.size >= 3,
            bio.isNotBlank(),
            photos.isNotEmpty(),
        ).count { it }
}

/** A photo picked locally, before it is compressed and uploaded. */
data class DraftPhoto(
    val localId: String,
    val uri: String,
    val caption: String? = null,
    val uploadState: UploadState = UploadState.QUEUED,
) {
    enum class UploadState { QUEUED, COMPRESSING, UPLOADING, UPLOADED, FAILED }
}

data class NotificationSettings(
    val newMatch: Boolean = true,
    val newMessage: Boolean = true,
    val newLike: Boolean = true,
    val profileView: Boolean = false,
    val security: Boolean = true,
    val messagePreview: Boolean = false,
)
