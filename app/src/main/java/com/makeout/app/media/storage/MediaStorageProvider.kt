package com.makeout.app.media.storage

import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult

/**
 * Storage abstraction so OCI Object Storage, Cloudflare R2 or Supabase Storage
 * can be swapped without touching the profile/media UI.
 *
 * Android never holds bucket-wide credentials: it asks the trusted media
 * service (edge function) for a per-object, short-lived upload grant.
 */
interface MediaStorageProvider {
    val id: String

    /** Server-issued, object-scoped, short-lived write authorization. */
    data class UploadGrant(
        val provider: String,
        val objectKey: String,
        val uploadUrl: String,
        val method: String = "PUT",
        val headers: Map<String, String> = emptyMap(),
        val expiresAtEpochSeconds: Long = 0,
    )

    suspend fun requestUploadGrant(objectKey: String, contentType: String, sizeBytes: Long): AppResult<UploadGrant>

    suspend fun upload(grant: UploadGrant, bytes: ByteArray, contentType: String): AppResult<Unit>

    /** Batch read authorization; returns object key -> short-lived URL. */
    suspend fun resolveReadUrls(objectKeys: List<String>): AppResult<Map<String, String>>

    suspend fun delete(objectKeys: List<String>): AppResult<Unit>
}
