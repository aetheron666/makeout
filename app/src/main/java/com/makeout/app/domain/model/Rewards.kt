package com.makeout.app.domain.model

import java.time.Instant

/** One card of the one-time seven-day welcome track. */
data class DailyRewardDay(
    val day: Int,
    val hearts: Int,
    val state: DailyRewardState,
    val claimedAt: Instant? = null,
)

enum class DailyRewardState {
    /** Next reward, inside its 24-hour window, claimable now. */
    AVAILABLE,

    /** Already credited to the wallet. */
    CLAIMED,

    /** Later day, or today's window has not elapsed yet. */
    UPCOMING,

    /** Day 7 is claimed and the track is closed. */
    COMPLETED,
}

data class DailyRewardStatus(
    val eligible: Boolean,
    val reason: String?,
    val currentDay: Int,
    val lastClaimedAt: Instant?,
    val nextAvailableAt: Instant?,
    val completed: Boolean,
    val claimedHearts: Int,
    val totalHearts: Int,
    val days: List<DailyRewardDay>,
) {
    val claimedCount: Int get() = days.count { it.state == DailyRewardState.CLAIMED }
    val nextDay: DailyRewardDay? get() = days.firstOrNull { it.state == DailyRewardState.AVAILABLE }
    val nextHearts: Int get() = nextDay?.hearts ?: 0
}

/** Result of `claim_daily_signup_reward()`. The amount is always the server's. */
data class DailyRewardClaim(
    val ok: Boolean,
    val code: String? = null,
    val day: Int = 0,
    val hearts: Int = 0,
    val balance: Int = 0,
    val duplicate: Boolean = false,
    val nextAvailableAt: Instant? = null,
    val completed: Boolean = false,
)

/** A purchasable Heart package. Price is never part of this model: it comes
 *  from Google Play's ProductDetails at render time. */
data class HeartStoreProduct(
    val productId: String,
    val hearts: Int,
    val title: String,
    val sortOrder: Int,
    val badge: String? = null,
)

/** Server answer after a Play purchase token has been validated. */
data class HeartPurchaseReceipt(
    val ok: Boolean,
    val code: String? = null,
    val hearts: Int = 0,
    val balance: Int = 0,
    val duplicate: Boolean = false,
    val consumed: Boolean = false,
    val pending: Boolean = false,
)

data class HeartHistoryPage(
    val transactions: List<HeartTransaction>,
    val hasMore: Boolean,
    val nextBefore: Instant?,
)
