package com.makeout.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class PhotoDto(
    val id: String,
    val variants: Map<String, String> = emptyMap(),
    val caption: String? = null,
    val position: Int = 0,
    @SerialName("is_primary") val isPrimary: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    @SerialName("blur_hash") val blurHash: String? = null,
    @SerialName("moderation_status") val moderationStatus: String = "pending",
)

@Serializable
data class InterestDto(
    val id: String,
    val slug: String,
    val name: String,
    val emoji: String = "•",
    @SerialName("category_slug") val categorySlug: String,
    @SerialName("category_name") val categoryName: String,
    @SerialName("category_emoji") val categoryEmoji: String? = null,
    @SerialName("is_adult") val isAdult: Boolean = false,
)

@Serializable
data class PreferencesDto(
    @SerialName("discover_genders") val discoverGenders: List<String> = emptyList(),
    @SerialName("min_age") val minAge: Int = 18,
    @SerialName("max_age") val maxAge: Int = 45,
    @SerialName("max_distance_km") val maxDistanceKm: Int = 50,
    val intent: String = "both",
    @SerialName("rediscover_passed") val rediscoverPassed: Boolean = false,
)

@Serializable
data class MyProfileDto(
    val id: String,
    @SerialName("display_name") val displayName: String = "",
    @SerialName("birth_date") val birthDate: String? = null,
    val gender: String = "prefer_not_to_say",
    val intent: String = "both",
    val bio: String = "",
    @SerialName("height_cm") val heightCm: Int? = null,
    @SerialName("marital_status") val maritalStatus: String? = null,
    val zodiac: String? = null,
    val city: String? = null,
    @SerialName("is_premium") val isPremium: Boolean = false,
    @SerialName("is_verified") val isVerified: Boolean = false,
    @SerialName("onboarding_completed") val onboardingCompleted: Boolean = false,
    @SerialName("is_discoverable") val isDiscoverable: Boolean = true,
    @SerialName("discovery_paused") val discoveryPaused: Boolean = false,
    @SerialName("show_height") val showHeight: Boolean = true,
    @SerialName("show_marital_status") val showMaritalStatus: Boolean = true,
    @SerialName("show_in_view_history") val showInViewHistory: Boolean = true,
    @SerialName("last_active_at") val lastActiveAt: String? = null,
    val photos: List<PhotoDto> = emptyList(),
    val interests: List<InterestDto> = emptyList(),
    val preferences: PreferencesDto = PreferencesDto(),
)

@Serializable
data class PromptDto(
    @SerialName("prompt_key") val promptKey: String,
    val category: String = "personality",
    @SerialName("prompt_text") val promptText: String,
    @SerialName("display_order") val displayOrder: Int = 0,
)

@Serializable
data class PromptAnswerDto(
    @SerialName("prompt_key") val promptKey: String,
    @SerialName("prompt_text") val promptText: String,
    val category: String = "personality",
    val answer: String,
    @SerialName("display_order") val displayOrder: Int = 0,
)

@Serializable
data class ProfileCardDto(
    val id: String,
    @SerialName("display_name") val displayName: String = "",
    val age: Int? = null,
    @SerialName("distance_km") val distanceKm: Double? = null,
    val city: String? = null,
    val bio: String = "",
    @SerialName("height_cm") val heightCm: Int? = null,
    @SerialName("marital_status") val maritalStatus: String? = null,
    val zodiac: String? = null,
    val intent: String = "both",
    val gender: String? = null,
    val profession: String? = null,
    @SerialName("ideal_sunday") val idealSunday: String? = null,
    @SerialName("relationship_goals") val relationshipGoals: List<String> = emptyList(),
    val prompts: List<PromptAnswerDto> = emptyList(),
    @SerialName("is_premium") val isPremium: Boolean = false,
    @SerialName("is_verified") val isVerified: Boolean = false,
    @SerialName("last_active_at") val lastActiveAt: String? = null,
    @SerialName("shared_interest_count") val sharedInterestCount: Int = 0,
    @SerialName("request_state") val requestState: String = "none",
    @SerialName("is_demo") val isDemo: Boolean = false,
    val photos: List<PhotoDto> = emptyList(),
    val interests: List<InterestDto> = emptyList(),
)

@Serializable
data class FeedResponseDto(
    val profiles: List<ProfileCardDto> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
    @SerialName("radius_meters") val radiusMeters: Int = 20000,
    @SerialName("needs_location") val needsLocation: Boolean = false,
)

@Serializable
data class NearbyMapDto(
    val available: Boolean = false,
    val reason: String? = null,
    @SerialName("viewer_lat") val viewerLat: Double? = null,
    @SerialName("viewer_lng") val viewerLng: Double? = null,
    @SerialName("peer_lat") val peerLat: Double? = null,
    @SerialName("peer_lng") val peerLng: Double? = null,
    @SerialName("distance_km") val distanceKm: Double? = null,
    @SerialName("area_label") val areaLabel: String? = null,
)

@Serializable
data class SwipeResultDto(
    val matched: Boolean = false,
    @SerialName("match_id") val matchId: String? = null,
    @SerialName("conversation_id") val conversationId: String? = null,
    @SerialName("likes_remaining") val likesRemaining: Int = 0,
    @SerialName("like_limit") val likeLimit: Int = 50,
)

@Serializable
data class LikerDto(
    @SerialName("user_id") val userId: String,
    @SerialName("display_name") val displayName: String = "",
    val age: Int? = null,
    @SerialName("liked_at") val likedAt: String? = null,
    @SerialName("is_mutual") val isMutual: Boolean = false,
    @SerialName("is_revealed") val isRevealed: Boolean = true,
    @SerialName("is_super") val isSuper: Boolean = false,
    @SerialName("super_liked_at") val superLikedAt: String? = null,
    @SerialName("is_unlocked") val isUnlocked: Boolean = false,
    val photo: PhotoDto? = null,
)

@Serializable
data class LikesResponseDto(
    val likes: List<LikerDto> = emptyList(),
    val total: Int = 0,
    @SerialName("reveal_limit") val revealLimit: Int = 0,
    @SerialName("super_like_total") val superLikeTotal: Int = 0,
)

@Serializable
data class SuperLikeStatusDto(
    val available: Boolean = false,
    @SerialName("next_available_at") val nextAvailableAt: String? = null,
    @SerialName("window_days") val windowDays: Int = 7,
    @SerialName("paid_cost") val paidCost: Int = 30,
    @SerialName("hearts_balance") val heartsBalance: Int = 0,
)

@Serializable
data class SuperLikeResultDto(
    val ok: Boolean = false,
    val code: String? = null,
    val matched: Boolean = false,
    @SerialName("match_id") val matchId: String? = null,
    @SerialName("conversation_id") val conversationId: String? = null,
    @SerialName("next_available_at") val nextAvailableAt: String? = null,
    val duplicate: Boolean = false,
    @SerialName("entitlement_type") val entitlementType: String? = null,
    @SerialName("hearts_spent") val heartsSpent: Int = 0,
    val balance: Int? = null,
)

@Serializable
data class LocationSharingDto(
    val enabled: Boolean = false,
    val audience: String = "matches",
    @SerialName("selected_user_ids") val selectedUserIds: List<String> = emptyList(),
    @SerialName("consent_at") val consentAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
) {
    fun toDomain(): com.makeout.app.domain.model.LocationSharing =
        com.makeout.app.domain.model.LocationSharing(
            enabled = enabled,
            audience = com.makeout.app.domain.model.LocationAudience.fromApi(audience),
            selectedUserIds = selectedUserIds.toSet(),
            consentAt = TimeParser.parse(consentAt),
            updatedAt = TimeParser.parse(updatedAt),
        )
}

@Serializable
data class ConsentDto(
    @SerialName("document_key") val documentKey: String,
    @SerialName("document_version") val documentVersion: String,
    val purpose: String = "core",
    val action: String = "accepted",
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class ConsentListDto(val consents: List<ConsentDto> = emptyList())

@Serializable
data class PrivacyRequestReceiptDto(
    val ok: Boolean = false,
    val duplicate: Boolean = false,
    val reference: String,
    val status: String = "submitted",
)

@Serializable
data class PrivacyRequestDto(
    val reference: String,
    @SerialName("type") val requestType: String = "",
    val status: String = "submitted",
    val details: String = "",
    @SerialName("resolution_note") val resolutionNote: String? = null,
    @SerialName("requested_at") val requestedAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
data class PrivacyRequestListDto(val requests: List<PrivacyRequestDto> = emptyList())

@Serializable
data class HeartFeatureDto(
    @SerialName("feature_key") val featureKey: String,
    val enabled: Boolean = false,
    @SerialName("heart_cost") val heartCost: Int = 0,
    @SerialName("reward_amount") val rewardAmount: Int = 0,
    @SerialName("daily_limit") val dailyLimit: Int? = null,
    val description: String? = null,
)

@Serializable
data class HeartTransactionDto(
    val id: String,
    val type: String,
    val amount: Int,
    @SerialName("balance_after") val balanceAfter: Int = 0,
    val description: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class HeartWalletDto(
    val balance: Int = 0,
    @SerialName("lifetime_earned") val lifetimeEarned: Int = 0,
    @SerialName("lifetime_spent") val lifetimeSpent: Int = 0,
    @SerialName("earned_today") val earnedToday: Int = 0,
    @SerialName("rewards_today") val rewardsToday: Int = 0,
    @SerialName("daily_limit") val dailyLimit: Int? = null,
    val features: List<HeartFeatureDto> = emptyList(),
    val transactions: List<HeartTransactionDto> = emptyList(),
    @SerialName("unlocked_user_ids") val unlockedUserIds: List<String> = emptyList(),
)

@Serializable
data class HeartAdSessionDto(
    val ok: Boolean = false,
    val code: String? = null,
    val nonce: String? = null,
    @SerialName("reward_amount") val rewardAmount: Int = 0,
    @SerialName("daily_limit") val dailyLimit: Int? = null,
)

@Serializable
data class HeartAdStatusDto(
    val state: String = "unknown",
    @SerialName("reward_amount") val rewardAmount: Int = 0,
    val balance: Int = 0,
)

@Serializable
data class HeartSpendDto(
    val ok: Boolean = false,
    val code: String? = null,
    val balance: Int = 0,
    val cost: Int = 0,
    val duplicate: Boolean = false,
    val revealed: Boolean = false,
)

@Serializable
data class DailyRewardDayDto(
    val day: Int = 0,
    val hearts: Int = 0,
    val state: String = "upcoming",
    @SerialName("claimed_at") val claimedAt: String? = null,
)

@Serializable
data class DailyRewardStatusDto(
    val eligible: Boolean = false,
    val reason: String? = null,
    @SerialName("current_day") val currentDay: Int = 0,
    @SerialName("last_claimed_at") val lastClaimedAt: String? = null,
    @SerialName("next_available_at") val nextAvailableAt: String? = null,
    val completed: Boolean = false,
    @SerialName("claimed_hearts") val claimedHearts: Int = 0,
    @SerialName("total_hearts") val totalHearts: Int = 0,
    val days: List<DailyRewardDayDto> = emptyList(),
)

@Serializable
data class DailyRewardClaimDto(
    val ok: Boolean = false,
    val code: String? = null,
    val day: Int = 0,
    val hearts: Int = 0,
    val balance: Int = 0,
    val duplicate: Boolean = false,
    @SerialName("next_available_at") val nextAvailableAt: String? = null,
    val completed: Boolean = false,
)

@Serializable
data class HeartStoreProductDto(
    @SerialName("product_id") val productId: String,
    val hearts: Int = 0,
    val title: String = "",
    val badge: String? = null,
    @SerialName("sort_order") val sortOrder: Int = 0,
)

@Serializable
data class HeartPurchaseReceiptDto(
    val ok: Boolean = false,
    val code: String? = null,
    val error: String? = null,
    val hearts: Int = 0,
    val balance: Int = 0,
    val duplicate: Boolean = false,
    val consumed: Boolean = false,
    val pending: Boolean = false,
)

@Serializable
data class HeartHistoryPageDto(
    val transactions: List<HeartTransactionDto> = emptyList(),
    @SerialName("has_more") val hasMore: Boolean = false,
    @SerialName("next_before") val nextBefore: String? = null,
)

@Serializable
data class DeletionRequestDto(
    @SerialName("reference") val reference: String,
    val status: String = "pending",
    @SerialName("requested_at") val requestedAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
data class DeletionRequestLookupDto(
    val exists: Boolean = false,
    val reference: String? = null,
    val status: String? = null,
    @SerialName("requested_at") val requestedAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
data class ViewerDto(
    @SerialName("user_id") val userId: String,
    @SerialName("display_name") val displayName: String = "",
    val age: Int? = null,
    @SerialName("viewed_at") val viewedAt: String? = null,
    @SerialName("is_mutual") val isMutual: Boolean = false,
    @SerialName("is_revealed") val isRevealed: Boolean = true,
    val photo: PhotoDto? = null,
)

@Serializable
data class ViewsResponseDto(
    val views: List<ViewerDto> = emptyList(),
    @SerialName("reveal_limit") val revealLimit: Int = 0,
)

@Serializable
data class MatchDto(
    val id: String,
    @SerialName("other_user_id") val otherUserId: String,
    @SerialName("conversation_id") val conversationId: String? = null,
    @SerialName("display_name") val displayName: String = "",
    val age: Int? = null,
    @SerialName("matched_at") val matchedAt: String? = null,
    @SerialName("last_active_at") val lastActiveAt: String? = null,
    @SerialName("has_conversation") val hasConversation: Boolean = false,
    val photo: PhotoDto? = null,
)

@Serializable
data class MatchesResponseDto(
    val matches: List<MatchDto> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class ConversationDto(
    val id: String,
    @SerialName("match_id") val matchId: String,
    @SerialName("other_user_id") val otherUserId: String,
    @SerialName("display_name") val displayName: String = "",
    @SerialName("last_message") val lastMessage: String? = null,
    @SerialName("last_message_at") val lastMessageAt: String? = null,
    @SerialName("last_active_at") val lastActiveAt: String? = null,
    @SerialName("unread_count") val unreadCount: Int = 0,
    val photo: PhotoDto? = null,
)

@Serializable
data class ConversationsResponseDto(
    val conversations: List<ConversationDto> = emptyList(),
)

@Serializable
data class MessageDto(
    val id: String,
    @SerialName("conversation_id") val conversationId: String,
    @SerialName("sender_id") val senderId: String,
    val body: String,
    @SerialName("client_message_id") val clientMessageId: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("read_at") val readAt: String? = null,
)

@Serializable
data class MessagesResponseDto(
    val messages: List<MessageDto> = emptyList(),
    @SerialName("has_more") val hasMore: Boolean = false,
)

@Serializable
data class QuotaDto(
    @SerialName("likes_used") val likesUsed: Int = 0,
    @SerialName("likes_limit") val likesLimit: Int = 50,
    @SerialName("intros_used") val introsUsed: Int = 0,
    @SerialName("intro_limit") val introLimit: Int = 3,
    @SerialName("rewarded_bonus") val rewardedBonus: Int = 0,
    @SerialName("native_ad_frequency") val nativeAdFrequency: Int = 6,
)

@Serializable
data class AdClaimDto(
    @SerialName("claim_id") val claimId: String,
    @SerialName("custom_data") val customData: String,
    val placement: String,
)

@Serializable
data class AdClaimStatusDto(
    val state: String,
    val units: Int = 0,
    val placement: String = "",
)

@Serializable
data class ReportResponseDto(
    @SerialName("report_id") val reportId: String,
)

@Serializable
data class ConversationIdDto(
    @SerialName("conversation_id") val conversationId: String,
)

@Serializable
data class OkResponseDto(val ok: Boolean = true)

@Serializable
data class OnboardingPayloadDto(
    @SerialName("display_name") val displayName: String,
    // The RPC takes a `date` named `birth_date`. Without the explicit
    // SerialName this encoded as `birthDate`, which is one of the argument
    // names PostgREST reported as missing.
    @SerialName("birth_date") val birthDate: String,
    val gender: String,
    val intent: String,
    val bio: String,
    @SerialName("height_cm") val heightCm: Int,
    @SerialName("marital_status") val maritalStatus: String?,
    val zodiac: String?,
    @SerialName("interest_ids") val interestIds: List<String>,
    @SerialName("discover_genders") val discoverGenders: List<String>,
    @SerialName("min_age") val minAge: Int,
    @SerialName("max_age") val maxAge: Int,
    @SerialName("max_distance_km") val maxDistanceKm: Int,
    @SerialName("discover_intent") val discoverIntent: String,
)

@Serializable
data class CompleteProfilePhotoDto(
    @SerialName("object_key") val objectKey: String,
    val variants: Map<String, String>,
    val width: Int,
    val height: Int,
    val bytes: Int,
    val checksum: String,
    val caption: String? = null,
    @SerialName("is_primary") val isPrimary: Boolean,
    @SerialName("blur_hash") val blurHash: String? = null,
)
