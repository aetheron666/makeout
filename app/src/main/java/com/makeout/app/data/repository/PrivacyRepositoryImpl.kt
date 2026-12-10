package com.makeout.app.data.repository

import com.makeout.app.core.common.AppResult
import com.makeout.app.core.network.SessionProvider
import com.makeout.app.core.network.SupabaseApi
import com.makeout.app.data.remote.dto.ConsentDto
import com.makeout.app.data.remote.dto.ConsentListDto
import com.makeout.app.data.remote.dto.LocationSharingDto
import com.makeout.app.data.remote.dto.PrivacyRequestListDto
import com.makeout.app.data.remote.dto.PrivacyRequestReceiptDto
import com.makeout.app.data.remote.dto.TimeParser
import com.makeout.app.domain.model.ConsentRecord
import com.makeout.app.domain.model.LocationAudience
import com.makeout.app.domain.model.LocationSharing
import com.makeout.app.domain.model.PrivacyRequest
import com.makeout.app.domain.model.PrivacyRequestReceipt
import com.makeout.app.domain.model.PrivacyRequestType
import com.makeout.app.domain.repository.PrivacyRepository
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Consent and approximate location sharing are decided by the server.
 *
 * The client can read its own settings and ask for a change. It can never
 * write a row, choose another member's audience, or read their coordinates.
 */
@Singleton
class PrivacyRepositoryImpl @Inject constructor(
    private val api: SupabaseApi,
    private val sessionProvider: SessionProvider,
    private val json: Json,
) : PrivacyRepository {

    override suspend fun locationSharing(): AppResult<LocationSharing> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("get_location_sharing", buildJsonObject { }, token)
        AppResult.Success(json.decodeFromString(LocationSharingDto.serializer(), raw.toString()).toDomain())
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun setLocationSharing(
        enabled: Boolean,
        audience: LocationAudience,
    ): AppResult<LocationSharing> = try {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            put("p_enabled", enabled)
            put("p_audience", audience.apiValue)
        }
        val raw = api.rpc("set_location_sharing", body, token)
        AppResult.Success(json.decodeFromString(LocationSharingDto.serializer(), raw.toString()).toDomain())
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun addViewer(userId: String): AppResult<LocationSharing> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc(
            "add_location_sharing_viewer",
            buildJsonObject { put("p_viewer", userId) },
            token,
        )
        AppResult.Success(json.decodeFromString(LocationSharingDto.serializer(), raw.toString()).toDomain())
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun removeViewer(userId: String): AppResult<LocationSharing> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc(
            "remove_location_sharing_viewer",
            buildJsonObject { put("p_viewer", userId) },
            token,
        )
        AppResult.Success(json.decodeFromString(LocationSharingDto.serializer(), raw.toString()).toDomain())
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun recordConsent(
        documentKey: String,
        documentVersion: String,
        purpose: String,
        action: String,
    ): AppResult<Unit> = try {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            put("p_document_key", documentKey)
            put("p_document_version", documentVersion)
            put("p_purpose", purpose)
            put("p_action", action)
            put("p_interface", "android")
            put("p_language", "en")
        }
        api.rpc("record_legal_consent", body, token)
        AppResult.Success(Unit)
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun consents(): AppResult<List<ConsentRecord>> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("get_legal_consents", buildJsonObject { }, token)
        val dto = json.decodeFromString(ConsentListDto.serializer(), raw.toString())
        AppResult.Success(
            dto.consents.map { c: ConsentDto ->
                ConsentRecord(
                    documentKey = c.documentKey,
                    documentVersion = c.documentVersion,
                    purpose = c.purpose,
                    action = c.action,
                    createdAt = TimeParser.parse(c.createdAt),
                )
            },
        )
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun submitPrivacyRequest(
        type: PrivacyRequestType,
        details: String,
    ): AppResult<PrivacyRequestReceipt> = try {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            put("p_type", type.apiValue)
            put("p_details", details.trim())
        }
        val raw = api.rpc("submit_privacy_request", body, token)
        val dto = json.decodeFromString(PrivacyRequestReceiptDto.serializer(), raw.toString())
        AppResult.Success(
            PrivacyRequestReceipt(
                reference = dto.reference,
                status = dto.status,
                duplicate = dto.duplicate,
            ),
        )
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun privacyRequests(): AppResult<List<PrivacyRequest>> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("get_my_privacy_requests", buildJsonObject { }, token)
        val dto = json.decodeFromString(PrivacyRequestListDto.serializer(), raw.toString())
        AppResult.Success(
            dto.requests.map { r ->
                PrivacyRequest(
                    reference = r.reference,
                    type = r.requestType,
                    status = r.status,
                    details = r.details,
                    resolutionNote = r.resolutionNote,
                    requestedAt = TimeParser.parse(r.requestedAt),
                    updatedAt = TimeParser.parse(r.updatedAt),
                )
            },
        )
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }
}
