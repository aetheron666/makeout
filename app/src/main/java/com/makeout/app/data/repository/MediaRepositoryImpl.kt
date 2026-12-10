package com.makeout.app.data.repository

import android.net.Uri
import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult
import com.makeout.app.core.network.SessionProvider
import com.makeout.app.core.network.SupabaseApi
import com.makeout.app.core.network.SupabaseException
import com.makeout.app.domain.model.MediaVariant
import com.makeout.app.domain.model.ProfilePhoto
import com.makeout.app.domain.repository.MediaRepository
import com.makeout.app.domain.repository.UploadedPhoto
import com.makeout.app.media.compression.ImageCompressor
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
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
class MediaRepositoryImpl @Inject constructor(
    private val api: SupabaseApi,
    private val sessionProvider: SessionProvider,
    private val compressor: ImageCompressor,
    private val json: Json,
) : MediaRepository {

    /** key -> (url, expiry). Signed URLs are reused until shortly before expiry. */
    private data class CachedUrl(val url: String, val expiresAt: Long)

    private val urlCache = mutableMapOf<String, CachedUrl>()
    private val cacheMutex = Mutex()

    /**
     * Uploads the variants, then registers the row through
     * `register_profile_photo`.
     *
     * Idempotency contract:
     *  - every object key is derived from `userId` + the stable [uploadId], and
     *    storage writes upsert, so a retry overwrites the same objects;
     *  - the RPC is keyed by the same [uploadId], locks the profile row and
     *    returns the existing record instead of inserting a second primary.
     *
     * This replaces the previous direct `profile_photos` insert, which is what
     * violated `profile_photos_one_primary` on every retry.
     */
    override suspend fun uploadPhoto(
        uri: Uri,
        caption: String?,
        position: Int,
        isPrimary: Boolean,
        uploadId: String,
        onProgress: (Float) -> Unit,
    ): AppResult<UploadedPhoto> = try {
        onProgress(0.05f)
        val compressed = compressor.compress(uri).getOrThrow()
        onProgress(0.25f)

        val token = sessionProvider.accessToken()
        val userId = sessionProvider.requireSession().userId
        onProgress(0.3f)

        val variants = mutableMapOf<String, String>()
        var uploaded = 0
        for (variant in compressed.variants) {
            val objectKey = "$userId/photos/${uploadId}_${variant.name}.webp"
            api.uploadObject(
                objectKey = objectKey,
                bytes = variant.bytes,
                contentType = "image/webp",
                accessToken = token,
            )
            variants[variant.name] = objectKey
            uploaded++
            onProgress(0.3f + 0.55f * (uploaded.toFloat() / compressed.variants.size))
        }

        val baseKey = "$userId/photos/$uploadId"
        val body = buildJsonObject {
            put("p_upload_id", uploadId)
            put("p_object_key", baseKey)
            put("p_variants", buildJsonObject { variants.forEach { (k, v) -> put(k, v) } })
            put("p_width", compressed.width)
            put("p_height", compressed.height)
            put("p_bytes", compressed.totalBytes)
            put("p_checksum", compressed.checksum)
            put("p_blur_hash", compressed.placeholder)
            put("p_caption", caption)
            put("p_position", position)
            put("p_is_primary", isPrimary)
        }
        api.rpc("register_profile_photo", body, token)
        onProgress(1f)

        AppResult.Success(
            UploadedPhoto(
                objectKey = baseKey,
                variants = variants,
                width = compressed.width,
                height = compressed.height,
                bytes = compressed.totalBytes,
                checksum = compressed.checksum,
                blurHash = compressed.placeholder,
            ),
        )
    } catch (e: SupabaseException) {
        AppResult.Failure(photoFailure(e.error))
    } catch (e: java.io.IOException) {
        AppResult.Failure(AppError.network(e))
    } catch (e: IllegalArgumentException) {
        AppResult.Failure(AppError.validation("This image couldn't be processed. Try a different photo."))
    } catch (e: Exception) {
        AppResult.Failure(
            AppError(
                code = AppError.CODE_UNKNOWN,
                message = "Photo upload failed. Check your connection and retry.",
                cause = e,
                retryable = true,
            ),
        )
    }

    /**
     * Maps PostgREST/storage failures onto member-facing copy. Raw SQL error
     * text (constraint names, table names, `23505`) never reaches the UI.
     */
    private fun photoFailure(error: AppError): AppError = when {
        error.httpStatus == 401 || error.code == AppError.CODE_UNAUTHORIZED ->
            AppError.unauthorized()

        error.httpStatus == 403 ->
            AppError.forbidden("You can only add photos to your own profile.")

        error.httpStatus == 409 || error.code == AppError.CODE_CONFLICT ->
            AppError(
                code = AppError.CODE_CONFLICT,
                message = "That photo is already saved — retrying will restore it.",
                retryable = true,
            )

        error.httpStatus == 400 || error.httpStatus == 422 || error.code == AppError.CODE_VALIDATION ->
            AppError.validation("This image couldn't be processed. Try a different photo.")

        error.code == AppError.CODE_NETWORK -> AppError.network(error.cause)

        error.code == AppError.CODE_TIMEOUT -> AppError.timeout(error.cause)

        error.httpStatus in 500..599 ->
            AppError.server(
                "Your photo was uploaded but couldn't be saved yet. Retry in a moment.",
                error.cause,
            )

        else -> AppError(
            code = AppError.CODE_UNKNOWN,
            message = "Photo upload failed. Check your connection and retry.",
            cause = error.cause,
            retryable = true,
        )
    }

    /**
     * Soft-deletes the row (ownership-checked in SQL) and queues the object
     * bytes for the janitor, which is the only component allowed to erase
     * storage. The client never deletes objects directly.
     */
    override suspend fun deletePhoto(photoId: String): AppResult<Unit> = try {
        val token = sessionProvider.accessToken()
        api.rpc("delete_photo", buildJsonObject { put("p_photo_id", photoId) }, token)
        AppResult.Success(Unit)
    } catch (e: com.makeout.app.core.network.SupabaseException) {
        AppResult.Failure(e.error)
    } catch (e: Exception) {
        AppResult.Failure(AppError.unknown(e))
    }

    override suspend fun resolveImages(objectKeys: List<String>): Map<String, String> {
        if (objectKeys.isEmpty()) return emptyMap()
        val distinct = objectKeys.distinct()

        val cached = cacheMutex.withLock {
            distinct.mapNotNull { key ->
                urlCache[key]?.takeIf { it.expiresAt > System.currentTimeMillis() + 30_000 }?.let { key to it.url }
            }.toMap()
        }
        val missing = distinct - cached.keys
        if (missing.isEmpty()) return cached

        val resolved = try {
            val token = sessionProvider.accessToken()
            val body = buildJsonObject {
                put("keys", buildJsonArray { missing.forEach { add(JsonPrimitive(it)) } })
            }
            // Preferred: signed by the media edge function after a visibility check.
            val response = api.invokeFunction("media-read", body, token)
            val map = response.jsonObject["urls"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }
                ?: emptyMap()
            if (map.isNotEmpty()) map
            else signDirectly(missing, token)
        } catch (e: Exception) {
            runCatching {
                val token = sessionProvider.accessToken()
                signDirectly(missing, token)
            }.getOrDefault(emptyMap())
        }

        cacheMutex.withLock {
            resolved.forEach { (key, url) -> urlCache[key] = CachedUrl(url, System.currentTimeMillis() + 50 * 60_000) }
            if (urlCache.size > 600) {
                val cutoff = System.currentTimeMillis()
                urlCache.entries.removeAll { it.value.expiresAt < cutoff }
            }
        }
        return cached + resolved
    }

    private suspend fun signDirectly(keys: List<String>, token: String): Map<String, String> =
        keys.associateWith { key ->
            api.createSignedUrl(objectKey = key, expiresInSeconds = 3600, accessToken = token)
        }

    override suspend fun resolvePhoto(photo: ProfilePhoto): ProfilePhoto {
        val keys = photo.variants.values.toList()
        val urls = resolveImages(keys)
        return photo.copy(variants = photo.variants.mapValues { (_, key) -> urls[key] ?: key })
    }

    /** Exposed for the media worker to reuse variant metadata. */
    fun variantKeys(baseKey: String): Map<String, String> = MediaVariant.entries.associate { variant ->
        variant.key to "${baseKey}_${variant.key}.webp"
    }

    @Suppress("unused")
    private fun parseArray(element: JsonArray?): List<String> =
        element?.jsonArray?.mapNotNull { it.jsonPrimitive.content } ?: emptyList()
}
