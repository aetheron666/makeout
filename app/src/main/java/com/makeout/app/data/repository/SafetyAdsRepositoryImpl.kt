package com.makeout.app.data.repository

import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult
import com.makeout.app.core.database.ConversationDao
import com.makeout.app.core.database.DiscoveryCacheDao
import com.makeout.app.core.database.MatchCacheDao
import com.makeout.app.core.database.MessageDao
import com.makeout.app.core.network.SessionProvider
import com.makeout.app.core.network.SupabaseApi
import com.makeout.app.data.remote.dto.AdClaimDto
import com.makeout.app.data.remote.dto.AdClaimStatusDto
import com.makeout.app.domain.model.AdPlacement
import com.makeout.app.domain.repository.AdClaim
import com.makeout.app.domain.repository.AdClaimState
import com.makeout.app.domain.repository.AdsRepository
import com.makeout.app.domain.repository.SafetyRepository
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SafetyRepositoryImpl @Inject constructor(
    private val api: SupabaseApi,
    private val sessionProvider: SessionProvider,
    private val discoveryCache: DiscoveryCacheDao,
    private val matchCache: MatchCacheDao,
    private val conversationDao: ConversationDao,
    private val messageDao: MessageDao,
) : SafetyRepository {

    override suspend fun block(userId: String): AppResult<Unit> = try {
        val token = sessionProvider.accessToken()
        api.rpc("block_user", buildJsonObject { put("p_target", userId) }, token)
        // Blocking must be effective immediately in every cached surface.
        discoveryCache.delete(userId)
        matchCache.deleteByUser(userId)
        AppResult.Success(Unit)
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun unblock(userId: String): AppResult<Unit> = try {
        val token = sessionProvider.accessToken()
        api.rpc("unblock_user", buildJsonObject { put("p_target", userId) }, token)
        AppResult.Success(Unit)
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun report(
        userId: String,
        reason: String,
        details: String?,
        messageId: String?,
    ): AppResult<Unit> = try {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            put("p_target", userId)
            put("p_reason", reason)
            if (!details.isNullOrBlank()) put("p_details", details)
            if (messageId != null) put("p_message_id", messageId)
        }
        api.rpc("report_user", body, token)
        AppResult.Success(Unit)
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }
}

@Singleton
class AdsRepositoryImpl @Inject constructor(
    private val api: SupabaseApi,
    private val sessionProvider: SessionProvider,
    private val json: Json,
) : AdsRepository {

    override suspend fun createClaim(placement: AdPlacement): AppResult<AdClaim> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("create_ad_claim", buildJsonObject { put("p_placement", placement.apiValue) }, token)
        val dto = json.decodeFromString(AdClaimDto.serializer(), raw.toString())
        AppResult.Success(AdClaim(dto.claimId, dto.customData, dto.placement))
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun checkClaim(claimId: String): AppResult<AdClaimState> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("get_ad_claim", buildJsonObject { put("p_claim_id", claimId) }, token)
        val dto = json.decodeFromString(AdClaimStatusDto.serializer(), raw.toString())
        AppResult.Success(
            when (dto.state) {
                "verified" -> AdClaimState.VERIFIED
                "rejected" -> AdClaimState.REJECTED
                "pending" -> AdClaimState.PENDING
                else -> AdClaimState.UNKNOWN
            },
        )
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun redeem(placement: AdPlacement): AppResult<Int> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("redeem_ad_grant", buildJsonObject { put("p_placement", placement.apiValue) }, token)
        val units = raw.jsonObject["units"]?.jsonPrimitive?.content?.toIntOrNull() ?: 1
        AppResult.Success(units)
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }
}
