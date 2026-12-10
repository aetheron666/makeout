package com.makeout.app.domain.model

import java.time.Instant

/** Where a prompt sits in the catalogue. Drives browsing, not storage. */
enum class PromptCategory(val apiValue: String, val label: String, val emoji: String) {
    DATING("dating", "Dating & first meetings", "☕"),
    PERSONALITY("personality", "Personality", "✨"),
    ATTRACTION("attraction", "Attraction & compatibility", "💗"),
    LIFESTYLE("lifestyle", "Lifestyle", "🌿"),
    FUN("fun", "Fun & creativity", "🎲");

    companion object {
        fun fromApi(value: String?): PromptCategory =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: PERSONALITY
    }
}

/**
 * One backend-managed prompt question. The client never owns this list: it is
 * read from `profile_prompt_catalog` (with a bundled fallback for offline use),
 * so wording and ordering can change without shipping an app update.
 */
data class ProfilePrompt(
    val key: String,
    val category: PromptCategory,
    val text: String,
    val displayOrder: Int = 0,
)

/** A prompt the member selected plus their own answer. */
data class PromptAnswer(
    val promptKey: String,
    val promptText: String,
    val category: PromptCategory,
    val answer: String,
    val displayOrder: Int,
) {
    val heading: String get() = promptText.uppercase()
}

/** An in-progress selection, before it is saved. */
data class PromptDraft(
    val prompt: ProfilePrompt,
    val answer: String,
    var isVisible: Boolean = true,
)

/** Result of spending Hearts on an unlock. */
data class HeartSpendResult(
    val ok: Boolean,
    val balance: Int,
    val cost: Int,
    val duplicate: Boolean = false,
    val code: String? = null,
)

data class SuperLikeStatus(
    val available: Boolean,
    val nextAvailableAt: Instant?,
    val windowDays: Int,
    /** Price of a Super Like after the free weekly one; server-owned. */
    val paidCost: Int = 30,
    val heartsBalance: Int = 0,
)

data class SuperLikeOutcome(
    val ok: Boolean,
    val code: String? = null,
    val matched: Boolean = false,
    val matchId: String? = null,
    val conversationId: String? = null,
    val nextAvailableAt: Instant? = null,
    val duplicate: Boolean = false,
    /** `free_weekly` or `paid_hearts`; null when the server refused. */
    val entitlementType: String? = null,
    val heartsSpent: Int = 0,
    val balance: Int? = null,
)

data class HeartFeature(
    val key: String,
    val enabled: Boolean,
    val cost: Int,
    val rewardAmount: Int,
    val dailyLimit: Int?,
    val description: String,
)

data class HeartTransaction(
    val id: String,
    val type: String,
    val amount: Int,
    val balanceAfter: Int,
    val description: String?,
    val createdAt: Instant?,
)

data class HeartWallet(
    val balance: Int,
    val lifetimeEarned: Int,
    val lifetimeSpent: Int,
    val earnedToday: Int,
    val dailyLimit: Int?,
    val features: List<HeartFeature>,
    val transactions: List<HeartTransaction>,
    val unlockedUserIds: Set<String>,
    /** Rewarded videos verified today (server count, used for the daily cap). */
    val rewardsToday: Int = 0,
) {
    fun feature(key: String): HeartFeature? = features.firstOrNull { it.key == key }
    val unlockCost: Int? get() = feature("unlock_like")?.takeIf { it.enabled }?.cost
    val adReward: Int? get() = feature("rewarded_ad")?.takeIf { it.enabled }?.rewardAmount
    val adLimitReached: Boolean get() = dailyLimit != null && rewardsToday >= dailyLimit
}

data class HeartAdSession(
    val nonce: String,
    val rewardAmount: Int,
    val dailyLimit: Int?,
)

data class HeartAdStatus(
    val state: String,
    val rewardAmount: Int,
    val balance: Int,
) {
    val verified: Boolean get() = state == "verified"
    val rejected: Boolean get() = state == "rejected" || state == "expired"
}

data class DeletionRequest(
    val reference: String,
    val status: String,
    val requestedAt: Instant?,
    val updatedAt: Instant?,
) {
    val label: String
        get() = when (status) {
            "pending" -> "Pending review"
            "under_review" -> "Under review"
            "processing" -> "Processing"
            "completed" -> "Completed"
            "more_information_required" -> "More information required"
            else -> status.replace('_', ' ').replaceFirstChar { it.uppercase() }
        }
}

/** Scalar profile fields edited together in the personal-information section. */
data class ProfileFieldUpdates(
    val displayName: String,
    val bio: String,
    val profession: String?,
    val heightCm: Int,
    val maritalStatus: MaritalStatus?,
    val zodiac: com.makeout.app.core.common.ZodiacSign?,
)
