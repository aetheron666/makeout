package com.makeout.app.data.repository

import com.makeout.app.core.common.AppResult
import com.makeout.app.core.network.SessionProvider
import com.makeout.app.core.network.SupabaseApi
import com.makeout.app.data.remote.dto.DailyRewardClaimDto
import com.makeout.app.data.remote.dto.DailyRewardStatusDto
import com.makeout.app.data.remote.dto.DeletionRequestDto
import com.makeout.app.data.remote.dto.DeletionRequestLookupDto
import com.makeout.app.data.remote.dto.HeartAdSessionDto
import com.makeout.app.data.remote.dto.HeartAdStatusDto
import com.makeout.app.data.remote.dto.HeartHistoryPageDto
import com.makeout.app.data.remote.dto.HeartPurchaseReceiptDto
import com.makeout.app.data.remote.dto.HeartSpendDto
import com.makeout.app.data.remote.dto.HeartStoreProductDto
import com.makeout.app.data.remote.dto.HeartWalletDto
import com.makeout.app.data.remote.dto.TimeParser
import com.makeout.app.domain.model.DailyRewardClaim
import com.makeout.app.domain.model.DailyRewardDay
import com.makeout.app.domain.model.DailyRewardState
import com.makeout.app.domain.model.DailyRewardStatus
import com.makeout.app.domain.model.DeletionRequest
import com.makeout.app.domain.model.HeartAdSession
import com.makeout.app.domain.model.HeartAdStatus
import com.makeout.app.domain.model.HeartFeature
import com.makeout.app.domain.model.HeartHistoryPage
import com.makeout.app.domain.model.HeartPurchaseReceipt
import com.makeout.app.domain.model.HeartSpendResult
import com.makeout.app.domain.model.HeartStoreProduct
import com.makeout.app.domain.model.HeartTransaction
import com.makeout.app.domain.model.HeartWallet
import com.makeout.app.domain.repository.AccountRepository
import com.makeout.app.domain.repository.HeartsRepository
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Hearts are server-authoritative.
 *
 * The client can only: read the wallet, open a rewarded-ad session, poll that
 * session's verification state, and ask the server to spend Hearts. There is no
 * code path here that writes a balance.
 */
@Singleton
class HeartsRepositoryImpl @Inject constructor(
    private val api: SupabaseApi,
    private val sessionProvider: SessionProvider,
    private val json: Json,
) : HeartsRepository {

    override suspend fun wallet(): AppResult<HeartWallet> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("get_heart_wallet", buildJsonObject { }, token)
        val dto = json.decodeFromString(HeartWalletDto.serializer(), raw.toString())
        AppResult.Success(
            HeartWallet(
                balance = dto.balance,
                lifetimeEarned = dto.lifetimeEarned,
                lifetimeSpent = dto.lifetimeSpent,
                earnedToday = dto.earnedToday,
                dailyLimit = dto.dailyLimit,
                rewardsToday = dto.rewardsToday,
                features = dto.features.map { feature ->
                    HeartFeature(
                        key = feature.featureKey,
                        enabled = feature.enabled,
                        cost = feature.heartCost,
                        rewardAmount = feature.rewardAmount,
                        dailyLimit = feature.dailyLimit,
                        description = feature.description.orEmpty(),
                    )
                },
                transactions = dto.transactions.map { tx ->
                    HeartTransaction(
                        id = tx.id,
                        type = tx.type,
                        amount = tx.amount,
                        balanceAfter = tx.balanceAfter,
                        description = tx.description,
                        createdAt = TimeParser.parse(tx.createdAt),
                    )
                },
                unlockedUserIds = dto.unlockedUserIds.toSet(),
            ),
        )
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun beginAdSession(adUnitId: String?): AppResult<HeartAdSession> = try {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            if (!adUnitId.isNullOrBlank()) put("p_ad_unit_id", adUnitId)
        }
        val raw = api.rpc("begin_heart_ad_session", body, token)
        val dto = json.decodeFromString(HeartAdSessionDto.serializer(), raw.toString())
        val nonce = dto.nonce
        if (!dto.ok || nonce.isNullOrBlank()) {
            AppResult.Failure(
                com.makeout.app.core.common.AppError.validation(
                    when (dto.code) {
                        "daily_limit_reached" -> "You've reached today's Hearts limit. Come back tomorrow."
                        "rewards_disabled" -> "Heart rewards are unavailable right now."
                        "too_many_open_sessions" -> "Finish the ad you already opened first."
                        else -> "Rewards are unavailable right now. Try again shortly."
                    },
                ),
            )
        } else {
            AppResult.Success(
                HeartAdSession(
                    nonce = nonce,
                    rewardAmount = dto.rewardAmount,
                    dailyLimit = dto.dailyLimit,
                ),
            )
        }
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun adStatus(nonce: String): AppResult<HeartAdStatus> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("get_ad_reward_status", buildJsonObject { put("p_nonce", nonce) }, token)
        val dto = json.decodeFromString(HeartAdStatusDto.serializer(), raw.toString())
        AppResult.Success(HeartAdStatus(dto.state, dto.rewardAmount, dto.balance))
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun dailyRewardStatus(): AppResult<DailyRewardStatus> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("get_daily_reward_status", buildJsonObject { }, token)
        val dto = json.decodeFromString(DailyRewardStatusDto.serializer(), raw.toString())
        AppResult.Success(
            DailyRewardStatus(
                eligible = dto.eligible,
                reason = dto.reason,
                currentDay = dto.currentDay,
                lastClaimedAt = TimeParser.parse(dto.lastClaimedAt),
                nextAvailableAt = TimeParser.parse(dto.nextAvailableAt),
                completed = dto.completed,
                claimedHearts = dto.claimedHearts,
                totalHearts = dto.totalHearts,
                days = dto.days.map { day ->
                    DailyRewardDay(
                        day = day.day,
                        hearts = day.hearts,
                        state = when (day.state) {
                            "available" -> DailyRewardState.AVAILABLE
                            "claimed" -> DailyRewardState.CLAIMED
                            "completed" -> DailyRewardState.COMPLETED
                            else -> DailyRewardState.UPCOMING
                        },
                        claimedAt = TimeParser.parse(day.claimedAt),
                    )
                },
            ),
        )
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun claimDailyReward(): AppResult<DailyRewardClaim> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("claim_daily_signup_reward", buildJsonObject { }, token)
        val dto = json.decodeFromString(DailyRewardClaimDto.serializer(), raw.toString())
        AppResult.Success(
            DailyRewardClaim(
                ok = dto.ok,
                code = dto.code,
                day = dto.day,
                hearts = dto.hearts,
                balance = dto.balance,
                duplicate = dto.duplicate,
                nextAvailableAt = TimeParser.parse(dto.nextAvailableAt),
                completed = dto.completed,
            ),
        )
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun storeProducts(): AppResult<List<HeartStoreProduct>> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("get_heart_store_products", buildJsonObject { }, token)
        val dtos = json.decodeFromString(
            ListSerializer(HeartStoreProductDto.serializer()),
            raw.toString(),
        )
        AppResult.Success(
            dtos.map { dto ->
                HeartStoreProduct(
                    productId = dto.productId,
                    hearts = dto.hearts,
                    title = dto.title,
                    sortOrder = dto.sortOrder,
                    badge = dto.badge,
                )
            }.sortedBy { it.sortOrder },
        )
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun verifyPurchase(
        productId: String,
        purchaseToken: String,
    ): AppResult<HeartPurchaseReceipt> = try {
        val token = sessionProvider.accessToken()
        val raw = api.invokeFunction(
            "verify-heart-purchase",
            buildJsonObject {
                put("product_id", productId)
                put("purchase_token", purchaseToken)
            },
            token,
        )
        val dto = json.decodeFromString(HeartPurchaseReceiptDto.serializer(), raw.toString())
        AppResult.Success(
            HeartPurchaseReceipt(
                ok = dto.ok,
                code = dto.code ?: dto.error,
                hearts = dto.hearts,
                balance = dto.balance,
                duplicate = dto.duplicate,
                consumed = dto.consumed,
                pending = dto.pending,
            ),
        )
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun transactionHistory(
        limit: Int,
        before: java.time.Instant?,
    ): AppResult<HeartHistoryPage> = try {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            put("p_limit", limit)
            if (before != null) put("p_before", before.toString())
        }
        val raw = api.rpc("get_heart_transaction_history", body, token)
        val dto = json.decodeFromString(HeartHistoryPageDto.serializer(), raw.toString())
        AppResult.Success(
            HeartHistoryPage(
                transactions = dto.transactions.map { tx ->
                    HeartTransaction(
                        id = tx.id,
                        type = tx.type,
                        amount = tx.amount,
                        balanceAfter = tx.balanceAfter,
                        description = tx.description,
                        createdAt = TimeParser.parse(tx.createdAt),
                    )
                },
                hasMore = dto.hasMore,
                nextBefore = TimeParser.parse(dto.nextBefore),
            ),
        )
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun unlockLiker(userId: String): AppResult<HeartSpendResult> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc(
            // Transactional and idempotent per (viewer, liker): a double tap or
            // a retry can never charge twice. The client key is advisory.
            "unlock_incoming_like",
            buildJsonObject {
                put("p_liker", userId)
                put("p_idempotency_key", java.util.UUID.randomUUID().toString())
            },
            token,
        )
        val dto = json.decodeFromString(HeartSpendDto.serializer(), raw.toString())
        AppResult.Success(
            HeartSpendResult(
                ok = dto.ok,
                balance = dto.balance,
                cost = dto.cost,
                duplicate = dto.duplicate,
                code = dto.code,
            ),
        )
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }
}

/**
 * Account deletion is a request, not an immediate destructive action. The client
 * can submit and read its own request; only an admin can mark it completed.
 */
@Singleton
class AccountRepositoryImpl @Inject constructor(
    private val api: SupabaseApi,
    private val sessionProvider: SessionProvider,
    private val json: Json,
) : AccountRepository {

    override suspend fun requestDeletion(reason: String?): AppResult<DeletionRequest> = try {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            if (!reason.isNullOrBlank()) put("p_reason", reason.trim())
        }
        val raw = api.rpc("request_account_deletion", body, token)
        val dto = json.decodeFromString(DeletionRequestDto.serializer(), raw.toString())
        AppResult.Success(
            DeletionRequest(
                reference = dto.reference,
                status = dto.status,
                requestedAt = TimeParser.parse(dto.requestedAt),
                updatedAt = TimeParser.parse(dto.updatedAt),
            ),
        )
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun currentRequest(): AppResult<DeletionRequest?> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("get_my_deletion_request", buildJsonObject { }, token)
        val dto = json.decodeFromString(DeletionRequestLookupDto.serializer(), raw.toString())
        val reference = dto.reference
        if (!dto.exists || reference.isNullOrBlank()) {
            AppResult.Success(null)
        } else {
            AppResult.Success(
                DeletionRequest(
                    reference = reference,
                    status = dto.status ?: "pending",
                    requestedAt = TimeParser.parse(dto.requestedAt),
                    updatedAt = TimeParser.parse(dto.updatedAt),
                ),
            )
        }
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }
}
