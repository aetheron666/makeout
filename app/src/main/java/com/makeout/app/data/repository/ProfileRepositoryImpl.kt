package com.makeout.app.data.repository

import android.content.Context
import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult
import com.makeout.app.core.common.Validation
import com.makeout.app.core.database.CachedInterestEntity
import com.makeout.app.core.database.InterestDao
import com.makeout.app.core.database.MyProfileCacheEntity
import com.makeout.app.core.database.ProfileCacheDao
import com.makeout.app.core.network.SessionProvider
import com.makeout.app.core.network.SupabaseApi
import com.makeout.app.core.network.SupabaseException
import com.makeout.app.data.remote.dto.InterestDto
import com.makeout.app.data.remote.dto.MyProfileDto
import com.makeout.app.data.remote.dto.OnboardingPayloadDto
import com.makeout.app.data.remote.dto.PromptAnswerDto
import com.makeout.app.data.remote.dto.PromptDto
import com.makeout.app.data.remote.dto.toDomain
import com.makeout.app.domain.model.DiscoveryFilters
import com.makeout.app.domain.model.DiscoveryIntent
import com.makeout.app.domain.model.GenderIdentity
import com.makeout.app.domain.model.Interest
import com.makeout.app.domain.model.InterestIds
import com.makeout.app.domain.model.MyProfile
import com.makeout.app.domain.model.NotificationSettings
import com.makeout.app.domain.model.OnboardingDraft
import com.makeout.app.domain.model.ProfileFieldUpdates
import com.makeout.app.domain.model.ProfilePrompt
import com.makeout.app.domain.model.PromptAnswer
import com.makeout.app.domain.model.PromptDraft
import com.makeout.app.domain.repository.MediaRepository
import com.makeout.app.domain.repository.ProfileRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProfileRepositoryImpl @Inject constructor(
    private val api: SupabaseApi,
    private val sessionProvider: SessionProvider,
    private val profileCacheDao: ProfileCacheDao,
    private val interestDao: InterestDao,
    private val mediaRepository: MediaRepository,
    private val json: Json,
    @ApplicationContext private val context: Context,
) : ProfileRepository {

    private val profileState = MutableStateFlow<MyProfile?>(null)
    override val myProfile: Flow<MyProfile?> = profileState.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        // The cached profile lives in memory, not only in Room: without this a
        // signed-out member's profile would still be readable by the next
        // account until its first refresh completes.
        scope.launch {
            sessionProvider.session.collect { session ->
                if (session == null) profileState.value = null
            }
        }
    }

    /** Catalogue cache: the server owns it, the bundled copy is the offline fallback. */
    private var promptCatalog: List<ProfilePrompt>? = null

    /** Returns the cached profile immediately when the network is unavailable. */
    override suspend fun refresh(): AppResult<MyProfile?> = runApi {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("get_my_profile", buildJsonObject { }, token)
        if (raw is JsonObject && raw.isEmpty()) {
            profileState.value = null
            return@runApi null
        }
        profileCacheDao.put(MyProfileCacheEntity(rawJson = raw.toString(), cachedAt = System.currentTimeMillis()))
        val dto = json.decodeFromString(MyProfileDto.serializer(), raw.toString())
        hydrateProfile(dto)
    }

    override suspend fun loadInterests(forceRefresh: Boolean): AppResult<List<Interest>> = runApi {
        val cached = interestDao.all()
        if (!forceRefresh && cached.isUsableCatalog()) {
            return@runApi cached.map { it.toDomain() }
        }

        val token = runCatching { sessionProvider.accessToken() }.getOrNull()
        val remote = if (token == null) {
            emptyList()
        } else {
            // The catalogue is public reference data. A network blip must never
            // leave the onboarding selector empty: fall back to the cache or
            // the bundled copy instead of surfacing a hard failure.
            try {
                val raw = api.rpc("list_interests", buildJsonObject { }, token)
                json.decodeFromString(
                    kotlinx.serialization.builtins.ListSerializer(InterestDto.serializer()),
                    raw.toString(),
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
        }

        if (remote.isEmpty()) {
            return@runApi cached.takeIf { it.isUsableCatalog() }?.map { it.toDomain() }
                ?: bundledCatalog()
        }

        val entities = remote.mapIndexed { index, dto ->
            CachedInterestEntity(
                id = dto.id,
                slug = dto.slug,
                name = dto.name,
                emoji = dto.emoji,
                categorySlug = dto.categorySlug,
                categoryName = dto.categoryName,
                isAdult = dto.isAdult,
                sortOrder = index,
            )
        }
        interestDao.upsert(entities)
        remote.map { it.toDomain() }
    }

    override suspend fun completeOnboarding(draft: OnboardingDraft): AppResult<MyProfile?> = runApi {
        val token = sessionProvider.accessToken()
        val interestIds = canonicalInterestIds(draft.selectedInterestIds)
        val payload = OnboardingPayloadDto(
            displayName = draft.displayName.trim(),
            birthDate = draft.birthDate?.toString() ?: throw SupabaseException(AppError.validation("Add your date of birth.")),
            gender = draft.gender?.apiValue ?: "prefer_not_to_say",
            intent = draft.intent.apiValue,
            bio = draft.bio.trim(),
            heightCm = draft.heightCm,
            maritalStatus = draft.maritalStatus?.apiValue,
            zodiac = draft.zodiac?.name?.lowercase(),
            interestIds = interestIds,
            discoverGenders = draft.discoverGenders.map { it.apiValue },
            minAge = draft.minAge,
            maxAge = draft.maxAge,
            maxDistanceKm = draft.maxDistanceKm,
            discoverIntent = draft.intent.apiValue,
        )
        val body = json.parseToJsonElement(json.encodeToString(OnboardingPayloadDto.serializer(), payload)).jsonObject
        // PostgREST matches RPC arguments by name, so the payload keys are the
        // canonical contract: display_name, birth_date, discover_genders, …
        val raw = try {
            api.rpc("complete_onboarding", body, token)
        } catch (e: SupabaseException) {
            throw SupabaseException(profileSaveError(e.error))
        }
        val dto = json.decodeFromString(MyProfileDto.serializer(), raw.toString())
        profileCacheDao.put(MyProfileCacheEntity(rawJson = raw.toString(), cachedAt = System.currentTimeMillis()))
        hydrateProfile(dto)
    }

    override suspend fun updateFilters(filters: DiscoveryFilters): AppResult<Unit> = runApi {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            put("p_min_age", filters.minAge)
            put("p_max_age", filters.maxAge)
            put("p_max_distance_km", filters.maxDistanceKm)
            put("p_intent", filters.intent.apiValue)
            put("p_genders", buildJsonArray {
                filters.gender.forEach { add(JsonPrimitive(it.apiValue)) }
            })
        }
        api.rpc("update_discovery_preferences", body, token)
        Unit
    }

    override suspend fun setPaused(paused: Boolean): AppResult<Unit> = runApi {
        val token = sessionProvider.accessToken()
        api.rpc("set_discovery_paused", buildJsonObject { put("p_paused", paused) }, token)
        profileState.value = profileState.value?.copy(discoveryPaused = paused)
        Unit
    }

    override suspend fun updatePrivacy(
        showHeight: Boolean,
        showMarital: Boolean,
        showInViews: Boolean,
        discoverable: Boolean,
    ): AppResult<Unit> = runApi {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            put("p_show_height", showHeight)
            put("p_show_marital_status", showMarital)
            put("p_show_in_view_history", showInViews)
            put("p_is_discoverable", discoverable)
        }
        val raw = api.rpc("update_privacy_settings", body, token)
        val dto = json.decodeFromString(MyProfileDto.serializer(), raw.toString())
        hydrateProfile(dto)
        Unit
    }

    override suspend fun updateLocation(lat: Double, lng: Double, city: String?): AppResult<Unit> = runApi {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            put("p_lat", lat)
            put("p_lng", lng)
            if (city != null) put("p_city", city)
        }
        api.rpc("update_location", body, token)
        Unit
    }

    override suspend fun updateNotificationSettings(settings: NotificationSettings): AppResult<Unit> = runApi {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            put("p_new_match", settings.newMatch)
            put("p_new_message", settings.newMessage)
            put("p_new_like", settings.newLike)
            put("p_profile_view", settings.profileView)
            put("p_security", settings.security)
            put("p_message_preview", settings.messagePreview)
        }
        api.rpc("update_notification_preferences", body, token)
        Unit
    }

    // -----------------------------------------------------------------------
    // Profile prompts
    // -----------------------------------------------------------------------
    override suspend fun loadPrompts(forceRefresh: Boolean): AppResult<List<ProfilePrompt>> = runApi {
        val cached = promptCatalog
        if (!forceRefresh && cached != null) return@runApi cached

        val remote = runCatching {
            val token = sessionProvider.accessToken()
            val raw = api.rpc("list_profile_prompts", buildJsonObject { }, token)
            json.decodeFromString(ListSerializer(PromptDto.serializer()), raw.toString())
                .map { it.toDomain() }
        }.getOrDefault(emptyList())

        val catalog = remote.ifEmpty { bundledPrompts() }
        if (catalog.isNotEmpty()) promptCatalog = catalog
        catalog
    }

    override suspend fun myPrompts(): AppResult<List<PromptAnswer>> = runApi {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("get_my_prompts", buildJsonObject { }, token)
        json.decodeFromString(ListSerializer(PromptAnswerDto.serializer()), raw.toString())
            .map { it.toDomain() }
    }

    override suspend fun savePrompts(prompts: List<PromptDraft>): AppResult<List<PromptAnswer>> = runApi {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            put("p_prompts", buildJsonArray {
                prompts.take(3).forEachIndexed { index, draft ->
                    add(buildJsonObject {
                        put("prompt_key", draft.prompt.key)
                        put("answer", draft.answer.trim())
                        put("display_order", index)
                        put("is_visible", draft.isVisible)
                    })
                }
            })
        }
        val raw = try {
            api.rpc("set_profile_prompts", body, token)
        } catch (e: SupabaseException) {
            throw SupabaseException(promptSaveError(e.error))
        }
        val root = raw.jsonObject
        // The public JSON carries the legacy field; MyProfile never did, so there
        // is nothing to mirror in the local cache beyond the prompts themselves.
        root["prompts"]?.jsonArray
            ?.map { json.decodeFromString(PromptAnswerDto.serializer(), it.toString()).toDomain() }
            ?: emptyList()
    }

    private fun promptSaveError(error: AppError): AppError {
        val message = error.message
        val friendly = when {
            message.contains("prompt_limit_reached") -> "You can show up to 3 prompts."
            message.contains("prompt_answer_too_short") -> "Write at least 3 characters."
            message.contains("prompt_answer_too_long") -> "Keep it to 300 characters."
            message.contains("contact_details_blocked") ->
                "Phone numbers, emails and links can't be shown on your profile."
            message.contains("answer_flagged") -> "That wording isn't allowed. Try rephrasing."
            message.contains("invalid_prompt") -> "That prompt is no longer available. Pick another."
            message.contains("duplicate_prompt") -> "You picked the same prompt twice."
            message.contains("PGRST202") -> "Profile prompts are temporarily unavailable."
            else -> null
        }
        return if (friendly != null) AppError.validation(friendly) else error
    }

    // -----------------------------------------------------------------------
    // Edit Profile
    // -----------------------------------------------------------------------
    override suspend fun updateProfileFields(fields: ProfileFieldUpdates): AppResult<MyProfile?> = runApi {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            put("p_fields", buildJsonObject {
                put("display_name", fields.displayName.trim())
                put("bio", fields.bio.trim())
                val profession = fields.profession?.trim()?.takeIf { it.isNotEmpty() }
                if (profession != null) put("profession", profession) else put("profession", JsonNull)
                put("height_cm", fields.heightCm)
                val marital = fields.maritalStatus?.apiValue
                if (marital != null) put("marital_status", marital) else put("marital_status", JsonNull)
                val zodiac = fields.zodiac?.name?.lowercase()
                if (zodiac != null) put("zodiac", zodiac) else put("zodiac", JsonNull)
            })
        }
        val raw = try {
            api.rpc("update_my_profile", body, token)
        } catch (e: SupabaseException) {
            throw SupabaseException(profileSaveError(e.error))
        }
        val dto = json.decodeFromString(MyProfileDto.serializer(), raw.toString())
        profileCacheDao.put(MyProfileCacheEntity(rawJson = raw.toString(), cachedAt = System.currentTimeMillis()))
        hydrateProfile(dto)
    }

    override suspend fun updateInterests(interestIds: Set<String>): AppResult<MyProfile?> = runApi {
        val token = sessionProvider.accessToken()
        val canonical = canonicalInterestIds(interestIds)
        val body = buildJsonObject {
            put("p_interest_ids", buildJsonArray { canonical.forEach { add(JsonPrimitive(it)) } })
        }
        val raw = api.rpc("update_my_interests", body, token)
        val dto = json.decodeFromString(MyProfileDto.serializer(), raw.toString())
        hydrateProfile(dto)
    }

    override suspend fun updatePhotoDetails(
        photoId: String,
        caption: String?,
        position: Int?,
        isPrimary: Boolean?,
    ): AppResult<MyProfile?> = runApi {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            put("p_photo_id", photoId)
            put("p_caption", caption ?: "")
            position?.let { put("p_position", it) }
            isPrimary?.let { put("p_is_primary", it) }
        }
        val raw = api.rpc("update_photo_details", body, token)
        val dto = json.decodeFromString(MyProfileDto.serializer(), raw.toString())
        hydrateProfile(dto)
    }

    override suspend fun reorderPhotos(photoIds: List<String>): AppResult<MyProfile?> = runApi {
        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            put("p_photo_ids", buildJsonArray { photoIds.forEach { add(JsonPrimitive(it)) } })
        }
        val raw = api.rpc("set_photo_order", body, token)
        val dto = json.decodeFromString(MyProfileDto.serializer(), raw.toString())
        hydrateProfile(dto)
    }

    private suspend fun bundledPrompts(): List<ProfilePrompt> = runCatching {
        val raw = context.assets.open("prompts.json").bufferedReader().use { it.readText() }
        json.decodeFromString(ListSerializer(PromptDto.serializer()), raw).map { it.toDomain() }
    }.getOrDefault(emptyList())

    /**
     * Turns PostgREST/SQL failures into member-facing copy.
     *
     * A missing function (PGRST202) is diagnosed as a deployment/cache problem
     * rather than shown verbatim, and the RPC's own validation codes get a
     * readable sentence. Raw SQL identifiers stay in logs only.
     */
    private fun profileSaveError(error: AppError): AppError {
        if (error.httpStatus == 401 || error.code == AppError.CODE_UNAUTHORIZED) {
            return AppError.unauthorized()
        }
        if (error.httpStatus == 403) {
            return AppError.forbidden("You can only complete your own profile.")
        }
        if (error.serverCode == "PGRST202" || error.httpStatus == 404) {
            return AppError.server("Profile service is temporarily unavailable. Please try again.")
        }

        val friendly = when {
            error.message.contains("invalid_interest") ->
                "We couldn't confirm your interests. Reconnect and pick them again."
            error.message.contains("interest_minimum") -> "Pick at least 3 interests."
            error.message.contains("interest_maximum") -> "Pick no more than 12 interests."
            error.message.contains("invalid_display_name") ->
                "Use 2–30 letters, spaces, apostrophes or hyphens for your name."
            error.message.contains("age_restricted") -> "MakeOut is for adults aged 18 and over."
            error.message.contains("bio_too_long") -> "Keep your intro to 200 characters."
            error.message.contains("invalid_height") -> "Pick a height between 120 and 230 cm."
            error.message.contains("invalid_zodiac") -> "Pick a valid star sign."
            error.message.contains("invalid_age_range") -> "Choose a valid age range."
            error.message.contains("invalid_distance") -> "Choose a distance between 1 and 500 km."
            error.message.contains("photo_required") -> "Add at least one photo before finishing."
            error.message.contains("caption_too_long") -> "Keep photo captions under 80 characters."
            else -> null
        }
        if (friendly != null) return AppError.validation(friendly)

        return when {
            error.code == AppError.CODE_NETWORK -> AppError.network(error.cause)
            error.code == AppError.CODE_TIMEOUT -> AppError.timeout(error.cause)
            else -> AppError(
                code = AppError.CODE_SERVER,
                message = "We couldn't save your profile. Please try again.",
                cause = error.cause,
                retryable = true,
                httpStatus = error.httpStatus,
                serverCode = error.serverCode,
                requestId = error.requestId,
            )
        }
    }

    /** Restores the last known profile so the app opens offline. */
    override suspend fun restoreCached(): MyProfile? {
        val cached = profileCacheDao.get() ?: return null
        val dto = runCatching {
            json.decodeFromString(MyProfileDto.serializer(), cached.rawJson)
        }.getOrNull() ?: return null
        return hydrateProfile(dto)
    }

    private suspend fun hydrateProfile(dto: MyProfileDto): MyProfile {
        val keys = dto.photos.flatMap { it.variants.values }
        val urlMap = mediaRepository.resolveImages(keys)
        val profile = dto.toDomain().let { p ->
            p.copy(photos = p.photos.map { photo ->
                photo.copy(variants = photo.variants.mapValues { (_, key) -> urlMap[key] ?: key })
            })
        }
        profileState.value = profile
        return profile
    }

    /**
     * A cache row is only usable when every id/slug is present and unique.
     * Older builds (or an interrupted sync) could otherwise leave duplicate or
     * blank ids behind, which makes every chip share one selection key.
     */
    private fun List<CachedInterestEntity>.isUsableCatalog(): Boolean =
        isNotEmpty() &&
            all { it.id.isNotBlank() && it.slug.isNotBlank() } &&
            map { it.id }.toSet().size == size

    private fun CachedInterestEntity.toDomain(): Interest =
        Interest(id, slug, name, emoji, categorySlug, categoryName, isAdult)

    /**
     * Resolves a selection to server UUIDs, refreshing the catalogue once when
     * it only contains offline slugs. Throws a validation error rather than
     * sending an id the RPC cannot cast, and never silently drops a choice.
     */
    private suspend fun canonicalInterestIds(selected: Set<String>): List<String> {
        if (selected.isEmpty()) return emptyList()

        var catalog = interestDao.all().map { it.toDomain() }
        var resolution = InterestIds.canonicalForServer(selected, catalog)

        if (resolution.unresolved.isNotEmpty()) {
            val refreshed = loadInterests(forceRefresh = true)
            if (refreshed is AppResult.Success) {
                catalog = refreshed.data
                resolution = InterestIds.canonicalForServer(selected, catalog)
            }
        }

        if (resolution.unresolved.isNotEmpty() || resolution.ids.size < Validation.MIN_INTERESTS) {
            throw SupabaseException(
                AppError.validation(
                    "We couldn't confirm your interests. Reconnect and pick them again.",
                ),
            )
        }
        return resolution.ids.toList()
    }

    /** Offline fallback that mirrors supabase/seed.sql. */
    private suspend fun bundledCatalog(): List<Interest> = runCatching {
        val raw = context.assets.open("interests.json").bufferedReader().use { it.readText() }
        val array = json.parseToJsonElement(raw) as kotlinx.serialization.json.JsonArray
        array.mapNotNull { element ->
            val obj = element.jsonObject
            Interest(
                id = obj["id"]?.jsonPrimitive?.content ?: obj["slug"]?.jsonPrimitive?.content.orEmpty(),
                slug = obj["slug"]?.jsonPrimitive?.content.orEmpty(),
                name = obj["name"]?.jsonPrimitive?.content.orEmpty(),
                emoji = obj["emoji"]?.jsonPrimitive?.content ?: "•",
                categorySlug = obj["category_slug"]?.jsonPrimitive?.content.orEmpty(),
                categoryName = obj["category_name"]?.jsonPrimitive?.content.orEmpty(),
                isAdult = obj["is_adult"]?.jsonPrimitive?.content == "true",
            )
        }
    }.getOrDefault(emptyList())

    private suspend inline fun <T> runApi(block: suspend () -> T): AppResult<T> = try {
        AppResult.Success(block())
    } catch (e: SupabaseException) {
        AppResult.Failure(e.error)
    } catch (e: kotlinx.serialization.SerializationException) {
        AppResult.Failure(AppError.server("We couldn't read the server response.", e))
    } catch (e: java.io.IOException) {
        AppResult.Failure(AppError.network(e))
    } catch (e: Exception) {
        AppResult.Failure(AppError.unknown(e))
    }
}
