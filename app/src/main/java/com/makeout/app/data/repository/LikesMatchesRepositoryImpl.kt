package com.makeout.app.data.repository

import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult
import com.makeout.app.core.database.CachedMatchEntity
import com.makeout.app.core.database.MatchCacheDao
import com.makeout.app.core.network.SessionProvider
import com.makeout.app.core.network.SupabaseApi
import com.makeout.app.core.network.SupabaseException
import com.makeout.app.data.remote.dto.ConversationIdDto
import com.makeout.app.data.remote.dto.LikesResponseDto
import com.makeout.app.data.remote.dto.MatchDto
import com.makeout.app.data.remote.dto.MatchesResponseDto
import com.makeout.app.data.remote.dto.PhotoDto
import com.makeout.app.data.remote.dto.ViewsResponseDto
import com.makeout.app.data.remote.dto.toDomain
import com.makeout.app.domain.model.MatchSummary
import com.makeout.app.domain.repository.LikesRepository
import com.makeout.app.domain.repository.LikesSnapshot
import com.makeout.app.domain.repository.MatchSort
import com.makeout.app.domain.repository.MatchesRepository
import com.makeout.app.domain.repository.MediaRepository
import com.makeout.app.domain.repository.ViewsSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LikesRepositoryImpl @Inject constructor(
    private val api: SupabaseApi,
    private val sessionProvider: SessionProvider,
    private val mediaRepository: MediaRepository,
    private val json: Json,
) : LikesRepository {

    override suspend fun likes(): AppResult<LikesSnapshot> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("get_profile_likes", buildJsonObject { put("p_limit", 40) }, token)
        val dto = json.decodeFromString(LikesResponseDto.serializer(), raw.toString())
        val urlMap = mediaRepository.resolveImages(
            dto.likes.mapNotNull { it.photo?.variants?.values?.toList() }.flatten(),
        )
        val entries = dto.likes.map { liker ->
            liker.toDomain().let { entry ->
                entry.copy(photo = entry.photo?.let { photo ->
                    photo.copy(variants = photo.variants.mapValues { (_, key) -> urlMap[key] ?: key })
                })
            }
        }
        AppResult.Success(
            LikesSnapshot(
                likes = entries,
                total = dto.total,
                revealLimit = dto.revealLimit,
                superLikeTotal = dto.superLikeTotal,
            ),
        )
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun views(): AppResult<ViewsSnapshot> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("get_profile_views", buildJsonObject { put("p_limit", 40) }, token)
        val dto = json.decodeFromString(ViewsResponseDto.serializer(), raw.toString())
        val urlMap = mediaRepository.resolveImages(
            dto.views.mapNotNull { it.photo?.variants?.values?.toList() }.flatten(),
        )
        val entries = dto.views.map { viewer ->
            viewer.toDomain().let { entry ->
                entry.copy(photo = entry.photo?.let { photo ->
                    photo.copy(variants = photo.variants.mapValues { (_, key) -> urlMap[key] ?: key })
                })
            }
        }
        AppResult.Success(ViewsSnapshot(entries, dto.revealLimit))
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }
}

@Singleton
class MatchesRepositoryImpl @Inject constructor(
    private val api: SupabaseApi,
    private val sessionProvider: SessionProvider,
    private val mediaRepository: MediaRepository,
    private val cacheDao: MatchCacheDao,
    private val json: Json,
) : MatchesRepository {

    /**
     * Room-backed flow keeps the grid populated offline; [refresh] replaces it
     * with the server's authoritative list.
     */
    override val matches: Flow<List<MatchSummary>> = cacheDao.observe().map { rows ->
        rows.mapNotNull { row ->
            runCatching {
                MatchSummary(
                    id = row.id,
                    otherUserId = row.otherUserId,
                    conversationId = row.conversationId,
                    displayName = row.displayName,
                    age = row.age,
                    photo = row.photoJson?.let {
                        json.decodeFromString(PhotoDto.serializer(), it).toDomain()
                    },
                    matchedAt = row.matchedAt?.let { java.time.Instant.ofEpochMilli(it) },
                    lastActiveAt = row.lastActiveAt?.let { java.time.Instant.ofEpochMilli(it) },
                    hasConversation = row.conversationId != null,
                )
            }.getOrNull()
        }
    }

    override suspend fun refresh(sort: MatchSort): AppResult<List<MatchSummary>> = try {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            put("p_limit", 40)
            put("p_sort", sort.apiValue)
        }
        val raw = api.rpc("get_user_matches", body, token)
        val dto = json.decodeFromString(MatchesResponseDto.serializer(), raw.toString())
        val urlMap = mediaRepository.resolveImages(dto.matches.mapNotNull { it.photo?.variants?.values?.toList() }.flatten())
        val summaries = dto.matches.map { match ->
            match.toDomainWith(urlMap, json)
        }
        cacheDao.upsert(summaries.map { summary ->
            CachedMatchEntity(
                id = summary.id,
                otherUserId = summary.otherUserId,
                conversationId = summary.conversationId,
                displayName = summary.displayName,
                age = summary.age,
                photoJson = summary.photo?.let { json.encodeToString(PhotoDto.serializer(), it.toDto()) },
                matchedAt = summary.matchedAt?.toEpochMilli(),
                lastActiveAt = summary.lastActiveAt?.toEpochMilli(),
                cachedAt = System.currentTimeMillis(),
            )
        })
        AppResult.Success(summaries)
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun conversationForMatch(matchId: String): AppResult<String> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("get_or_create_conversation", buildJsonObject { put("p_match_id", matchId) }, token)
        val dto = json.decodeFromString(ConversationIdDto.serializer(), raw.toString())
        AppResult.Success(dto.conversationId)
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    private fun MatchDto.toDomainWith(urlMap: Map<String, String>, json: Json): MatchSummary {
        val domain = toDomain()
        return domain.copy(
            photo = domain.photo?.let { photo ->
                photo.copy(variants = photo.variants.mapValues { (_, key) -> urlMap[key] ?: key })
            },
        )
    }

    private fun com.makeout.app.domain.model.ProfilePhoto.toDto(): PhotoDto = PhotoDto(
        id = id,
        variants = variants,
        caption = caption,
        position = position,
        isPrimary = isPrimary,
        width = width,
        height = height,
        blurHash = blurHash,
        moderationStatus = moderationStatus.apiValue,
    )
}

internal fun Throwable.toAppError(): AppError = when (this) {
    is SupabaseException -> error
    is java.io.IOException -> AppError.network(this)
    is kotlinx.serialization.SerializationException -> AppError.server("We couldn't read the server response.", this)
    else -> AppError.unknown(this)
}
