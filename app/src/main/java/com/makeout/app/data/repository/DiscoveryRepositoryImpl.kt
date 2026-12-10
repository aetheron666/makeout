package com.makeout.app.data.repository

import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult
import com.makeout.app.core.database.CachedProfileEntity
import com.makeout.app.core.database.DiscoveryBatchStateEntity
import com.makeout.app.core.database.DiscoveryCacheDao
import com.makeout.app.core.database.DiscoveryStateDao
import com.makeout.app.core.network.SessionProvider
import com.makeout.app.core.network.SupabaseApi
import com.makeout.app.data.remote.dto.FeedResponseDto
import com.makeout.app.data.remote.dto.NearbyMapDto
import com.makeout.app.data.remote.dto.PhotoDto
import com.makeout.app.data.remote.dto.ProfileCardDto
import com.makeout.app.data.remote.dto.QuotaDto
import com.makeout.app.data.remote.dto.SuperLikeResultDto
import com.makeout.app.data.remote.dto.SuperLikeStatusDto
import com.makeout.app.data.remote.dto.SwipeResultDto
import com.makeout.app.data.remote.dto.TimeParser
import com.makeout.app.data.remote.dto.toDomain
import com.makeout.app.domain.model.ApproximateMap
import com.makeout.app.domain.model.DiscoveryProfile
import com.makeout.app.domain.model.FeedPage
import com.makeout.app.domain.model.GeoFix
import com.makeout.app.domain.model.ProfilePhoto
import com.makeout.app.domain.model.RequestState
import com.makeout.app.domain.model.SearchPage
import com.makeout.app.domain.model.SearchResult
import com.makeout.app.domain.model.SuperLikeOutcome
import com.makeout.app.domain.model.SuperLikeStatus
import com.makeout.app.domain.model.SwipeAction
import com.makeout.app.domain.model.UsageQuota
import com.makeout.app.domain.repository.DiscoveryRepository
import com.makeout.app.domain.repository.FeedMode
import com.makeout.app.domain.repository.MediaRepository
import com.makeout.app.domain.repository.SwipeOutcome
import com.makeout.app.feature.search.SearchDiagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DiscoveryRepositoryImpl @Inject constructor(
    private val api: SupabaseApi,
    private val sessionProvider: SessionProvider,
    private val mediaRepository: MediaRepository,
    private val cacheDao: DiscoveryCacheDao,
    private val stateDao: DiscoveryStateDao,
    private val json: Json,
) : DiscoveryRepository {

    override suspend fun feed(
        mode: FeedMode,
        forceRefresh: Boolean,
        location: GeoFix?,
        cursor: String?,
    ): AppResult<FeedPage> {
        if (!forceRefresh) {
            val warm = cached(mode)
            if (warm is AppResult.Success && warm.data.profiles.isNotEmpty()) return warm
        }
        return batch(mode, cursor, location)
    }

    /**
     * One batch. Nearby stays a live, server-enforced 20 km query; For You is
     * cursor-paged and appended to the Room queue instead of replacing it, so
     * the prefetch can run while the member swipes through the current ten.
     */
    override suspend fun batch(
        mode: FeedMode,
        cursor: String?,
        location: GeoFix?,
    ): AppResult<FeedPage> {
        if (mode == FeedMode.NEARBY) return nearby(location, cursor)
        return try {
            val token = sessionProvider.accessToken()
            val body = buildJsonObject {
                put("p_mode", mode.apiValue)
                put("p_limit", BATCH_SIZE)
                if (cursor != null) put("p_cursor", cursor)
            }
            val raw = api.rpc("get_discovery_feed", body, token)
            val dto = json.decodeFromString(FeedResponseDto.serializer(), raw.toString())
            val cards = dto.profiles
            val urlMap = mediaRepository.resolveImages(cards.flatMap { it.photos.flatMap { p -> p.variants.values } })
            val profiles = cards.mapIndexed { index, card -> card.toDomainWith(urlMap, index) }
            cacheProfiles(mode, profiles)
            saveCursor(mode, dto.nextCursor)
            AppResult.Success(FeedPage(profiles = profiles, nextCursor = dto.nextCursor))
        } catch (e: Exception) {
            // Surface the failure: the prefetch manager decides whether the
            // already-cached queue is enough to keep swiping.
            AppResult.Failure(mapError(e))
        }
    }

    override suspend fun cached(mode: FeedMode): AppResult<FeedPage> = withContext(Dispatchers.IO) {
        // Never hand back a Nearby card from cache: its distance could be stale.
        if (mode == FeedMode.NEARBY) AppResult.Success(FeedPage(emptyList(), null))
        else AppResult.Success(cachedFeed(mode))
    }

    override suspend fun clearCache(): Unit = withContext(Dispatchers.IO) {
        cacheDao.clear()
        stateDao.clear()
    }

    /**
     * Strict Nearby. The client sends the product radius; the server clamps it
     * again, so a tampered request cannot widen the circle.
     */
    private suspend fun nearby(location: GeoFix?, cursor: String?): AppResult<FeedPage> = try {
        val token = sessionProvider.accessToken()

        // Persist a fresh fix first, so the query uses the position the member
        // just granted rather than an old one. Server-side coarsening applies.
        if (location != null) {
            runCatching {
                api.rpc(
                    "update_location",
                    buildJsonObject {
                        put("p_lat", location.lat)
                        put("p_lng", location.lng)
                    },
                    token,
                )
            }
        }

        val body = buildJsonObject {
            put("p_radius_meters", NEARBY_RADIUS_METERS)
            put("p_limit", BATCH_SIZE)
            if (cursor != null) put("p_cursor", cursor)
        }
        val raw = api.rpc("get_nearby_profiles", body, token)
        val dto = json.decodeFromString(FeedResponseDto.serializer(), raw.toString())
        val urlMap = mediaRepository.resolveImages(
            dto.profiles.flatMap { it.photos.flatMap { photo -> photo.variants.values } },
        )
        AppResult.Success(
            FeedPage(
                profiles = dto.profiles.mapIndexed { index, card -> card.toDomainWith(urlMap, index) },
                nextCursor = dto.nextCursor,
                radiusMeters = dto.radiusMeters,
                needsLocation = dto.needsLocation,
            ),
        )
    } catch (e: Exception) {
        AppResult.Failure(mapError(e))
    }

    override suspend fun search(query: String, cursor: String?, traceId: String?): AppResult<SearchPage> = try {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            put("p_query", query)
            put("p_limit", 20)
            if (cursor != null) put("p_cursor", cursor)
        }
        val startedAt = System.nanoTime()
        val raw = api.rpc("search_discoverable_profiles", body, token)
        val rpcMs = (System.nanoTime() - startedAt) / 1_000_000
        val rawRows = runCatching {
            json.parseToJsonElement(raw.toString())
                .jsonObject["profiles"]
                ?.jsonArray?.size
        }.getOrNull()
        val dto = json.decodeFromString(FeedResponseDto.serializer(), raw.toString())
        if (traceId != null) {
            SearchDiagnostics.event(
                stage = "backend",
                requestId = traceId,
                fields = arrayOf(
                    "qlen" to query.length,
                    "cursor" to (cursor != null),
                    "rpcMs" to rpcMs,
                    "rawRows" to rawRows,
                    "rows" to dto.profiles.size,
                    "nextCursor" to (dto.nextCursor != null),
                ),
            )
        }
        val urlMap = mediaRepository.resolveImages(
            dto.profiles.flatMap { it.photos.flatMap { photo -> photo.variants.values } },
        )
        AppResult.Success(
            SearchPage(
                results = dto.profiles.map { card ->
                    SearchResult(
                        profile = card.toDomainWith(urlMap, 0),
                        requestState = RequestState.fromApi(card.requestState),
                    )
                },
                nextCursor = dto.nextCursor,
            ),
        )
    } catch (e: Exception) {
        if (traceId != null) {
            SearchDiagnostics.event(
                stage = "backend_failed",
                requestId = traceId,
                fields = arrayOf(
                    "qlen" to query.length,
                    "error" to (e::class.simpleName ?: "Exception"),
                ),
            )
        }
        AppResult.Failure(mapError(e))
    }

    override suspend fun nearbyMap(userId: String): AppResult<ApproximateMap?> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("get_nearby_map", buildJsonObject { put("p_target", userId) }, token)
        val dto = json.decodeFromString(NearbyMapDto.serializer(), raw.toString())
        val viewerLat = dto.viewerLat
        val viewerLng = dto.viewerLng
        val peerLat = dto.peerLat
        val peerLng = dto.peerLng
        if (!dto.available || viewerLat == null || viewerLng == null || peerLat == null || peerLng == null) {
            AppResult.Success(null)
        } else {
            AppResult.Success(
                ApproximateMap(
                    viewer = GeoFix(viewerLat, viewerLng),
                    peer = GeoFix(peerLat, peerLng),
                    distanceKm = dto.distanceKm,
                    areaLabel = dto.areaLabel,
                ),
            )
        }
    } catch (e: Exception) {
        AppResult.Failure(mapError(e))
    }

    override suspend fun swipe(targetId: String, action: SwipeAction): AppResult<SwipeOutcome> = try {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            put("p_target", targetId)
            put("p_action", action.apiValue)
        }
        val raw = api.rpc("submit_swipe", body, token)
        val dto = json.decodeFromString(SwipeResultDto.serializer(), raw.toString())
        cacheDao.delete(targetId)
        AppResult.Success(
            SwipeOutcome(
                matched = dto.matched,
                matchId = dto.matchId,
                conversationId = dto.conversationId,
                likesRemaining = dto.likesRemaining,
            ),
        )
    } catch (e: Exception) {
        AppResult.Failure(mapError(e))
    }

    override suspend fun superLike(targetId: String, idempotencyKey: String): AppResult<SuperLikeOutcome> = try {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            put("p_recipient", targetId)
            put("p_idempotency_key", idempotencyKey)
        }
        val raw = api.rpc("send_super_like", body, token)
        val dto = json.decodeFromString(SuperLikeResultDto.serializer(), raw.toString())
        if (dto.ok) cacheDao.delete(targetId)
        AppResult.Success(
            SuperLikeOutcome(
                ok = dto.ok,
                code = dto.code,
                matched = dto.matched,
                matchId = dto.matchId,
                conversationId = dto.conversationId,
                nextAvailableAt = TimeParser.parse(dto.nextAvailableAt),
                duplicate = dto.duplicate,
                entitlementType = dto.entitlementType,
                heartsSpent = dto.heartsSpent,
                balance = dto.balance,
            ),
        )
    } catch (e: Exception) {
        AppResult.Failure(mapError(e))
    }

    override suspend fun superLikeStatus(): AppResult<SuperLikeStatus> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("super_like_status", buildJsonObject { }, token)
        val dto = json.decodeFromString(SuperLikeStatusDto.serializer(), raw.toString())
        AppResult.Success(
            SuperLikeStatus(
                available = dto.available,
                nextAvailableAt = TimeParser.parse(dto.nextAvailableAt),
                windowDays = dto.windowDays,
                paidCost = dto.paidCost,
                heartsBalance = dto.heartsBalance,
            ),
        )
    } catch (e: Exception) {
        AppResult.Failure(mapError(e))
    }

    override suspend fun profile(userId: String): AppResult<DiscoveryProfile> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("get_profile_by_id", buildJsonObject { put("p_user", userId) }, token)
        val card = json.decodeFromString(ProfileCardDto.serializer(), raw.toString())
        val urlMap = mediaRepository.resolveImages(card.photos.flatMap { it.variants.values })
        AppResult.Success(card.toDomainWith(urlMap, 0))
    } catch (e: Exception) {
        AppResult.Failure(mapError(e))
    }

    override suspend fun recordView(userId: String) {
        runCatching {
            val token = sessionProvider.accessToken()
            api.rpc("record_profile_view", buildJsonObject { put("p_target", userId) }, token)
        }
    }

    override suspend fun quota(): AppResult<UsageQuota> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("get_usage_quota", buildJsonObject { }, token)
        val dto = json.decodeFromString(QuotaDto.serializer(), raw.toString())
        AppResult.Success(
            UsageQuota(
                likesUsed = dto.likesUsed,
                likesLimit = dto.likesLimit,
                introsUsed = dto.introsUsed,
                introLimit = dto.introLimit,
                rewardedBonus = dto.rewardedBonus,
                nativeAdFrequency = dto.nativeAdFrequency.coerceIn(1, 20),
            ),
        )
    } catch (e: Exception) {
        AppResult.Failure(mapError(e))
    }

    // ---------------------------------------------------------------------
    // Cache
    // ---------------------------------------------------------------------
    /** Appends this batch at the end of the mode's queue, never clearing it. */
    private suspend fun cacheProfiles(
        mode: FeedMode,
        profiles: List<DiscoveryProfile>,
    ) = withContext(Dispatchers.IO) {
        if (profiles.isEmpty()) return@withContext
        val base = cacheDao.maxRank(mode.apiValue) + 1
        cacheDao.upsert(
            profiles.mapIndexed { index, profile ->
                CachedProfileEntity(
                    userId = profile.id,
                    displayName = profile.displayName,
                    age = profile.age,
                    distanceKm = profile.distanceKm,
                    city = profile.city,
                    bio = profile.bio,
                    heightCm = profile.heightCm,
                    maritalStatus = profile.maritalStatus?.apiValue,
                    zodiac = profile.zodiac?.name?.lowercase(),
                    intent = profile.intent.apiValue,
                    isPremium = profile.isPremium,
                    isVerified = profile.isVerified,
                    lastActiveAt = profile.lastActiveAt?.toEpochMilli(),
                    sharedInterestCount = profile.sharedInterestCount,
                    gender = profile.gender?.apiValue,
                    profession = profile.profession,
                    idealSunday = profile.idealSunday,
                    relationshipGoals = profile.relationshipGoals.joinToString("\u001F"),
                    photosJson = json.encodeToString(ListSerializer(PhotoDto.serializer()), profile.photos.map { it.toDto() }),
                    interestsJson = json.encodeToString(
                        ListSerializer(com.makeout.app.data.remote.dto.InterestDto.serializer()),
                        profile.interests.map {
                            com.makeout.app.data.remote.dto.InterestDto(
                                id = it.id, slug = it.slug, name = it.name, emoji = it.emoji,
                                categorySlug = it.categorySlug, categoryName = it.categoryName,
                            )
                        },
                    ),
                    rank = base + index,
                    cachedAt = System.currentTimeMillis(),
                    mode = mode.apiValue,
                )
            },
        )
    }

    private suspend fun saveCursor(mode: FeedMode, cursor: String?) = withContext(Dispatchers.IO) {
        stateDao.put(
            DiscoveryBatchStateEntity(
                mode = mode.apiValue,
                cursor = cursor,
                exhausted = cursor.isNullOrBlank(),
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    private suspend fun cachedFeed(mode: FeedMode): FeedPage = withContext(Dispatchers.IO) {
        val rows = cacheDao.all(mode.apiValue)
        val state = stateDao.get(mode.apiValue)
        val profiles = rows.mapNotNull { row ->
            runCatching {
                val photos = json.decodeFromString(ListSerializer(PhotoDto.serializer()), row.photosJson)
                val interests = json.decodeFromString(
                    ListSerializer(com.makeout.app.data.remote.dto.InterestDto.serializer()),
                    row.interestsJson,
                )
                DiscoveryProfile(
                    id = row.userId,
                    displayName = row.displayName,
                    age = row.age,
                    distanceKm = row.distanceKm,
                    city = row.city,
                    bio = row.bio,
                    photos = photos.map { it.toDomain() },
                    interests = interests.map { it.toDomain() },
                    heightCm = row.heightCm,
                    maritalStatus = row.maritalStatus?.let { com.makeout.app.domain.model.MaritalStatus.fromApi(it) },
                    zodiac = com.makeout.app.core.common.ZodiacSign.fromKey(row.zodiac),
                    intent = com.makeout.app.domain.model.DiscoveryIntent.fromApi(row.intent),
                    isPremium = row.isPremium,
                    isVerified = row.isVerified,
                    lastActiveAt = row.lastActiveAt?.let { java.time.Instant.ofEpochMilli(it) },
                    sharedInterestCount = row.sharedInterestCount,
                    gender = row.gender?.let { com.makeout.app.domain.model.GenderIdentity.fromApi(it) },
                    profession = row.profession,
                    idealSunday = row.idealSunday,
                    relationshipGoals = row.relationshipGoals
                        .split("\u001F")
                        .filter { it.isNotBlank() },
                )
            }.getOrNull()
        }
        FeedPage(profiles = profiles, nextCursor = state?.cursor)
    }

    private fun ProfileCardDto.toDomainWith(urlMap: Map<String, String>, index: Int): DiscoveryProfile {
        val domain = toDomain()
        return domain.copy(
            photos = domain.photos.map { photo ->
                photo.copy(variants = photo.variants.mapValues { (_, key) -> urlMap[key] ?: key })
            },
        )
    }

    private fun ProfilePhoto.toDto(): PhotoDto = PhotoDto(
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

    private fun mapError(e: Exception): AppError = when (e) {
        is com.makeout.app.core.network.SupabaseException -> e.error
        is java.io.IOException -> AppError.network(e)
        else -> AppError.unknown(e)
    }

    private companion object {
        /** The product rule. The server clamps to the same value. */
        const val NEARBY_RADIUS_METERS = 20_000

        /** Ten profiles per discovery batch. */
        const val BATCH_SIZE = 10
    }
}
