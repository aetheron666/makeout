package com.makeout.app.core.network

import com.makeout.app.core.common.AppError
import com.makeout.app.core.datastore.AuthSession
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/** Thrown for every non-2xx Supabase response, carrying a mapped [AppError]. */
class SupabaseException(val error: AppError) : Exception(error.message, error.cause)

/**
 * Thin, explicit Supabase REST client.
 *
 * Hand-rolled on Ktor rather than a generated SDK so that:
 *  - tokens are never cached inside a third-party layer,
 *  - every call maps to a documented endpoint (auditable),
 *  - RPC payloads stay typed at the repository boundary.
 */
@Singleton
class SupabaseApi @Inject constructor(
    private val config: SupabaseConfig,
    private val http: HttpClient,
    @AuthHttpClient private val authHttp: HttpClient,
    private val json: Json,
) {
    fun isConfigured(): Boolean = config.isConfigured

    private fun requireConfig() {
        if (!config.isConfigured) throw SupabaseException(AppError.notConfigured())
    }

    private fun url(path: String): String = "${config.url}$path"

    // -----------------------------------------------------------------------
    // Auth
    // -----------------------------------------------------------------------
    suspend fun signInWithIdToken(idToken: String, nonce: String?): AuthSession {
        requireConfig()
        val body = buildJsonObject {
            put("provider", "google")
            put("id_token", idToken)
            if (nonce != null) put("nonce", nonce)
        }
        return parseSession(
            postJson("/auth/v1/token?grant_type=id_token", body, accessToken = null, client = authHttp),
        )
    }

    /** Sends a 6-digit email OTP (Supabase Auth). */
    suspend fun requestEmailOtp(email: String) {
        requireConfig()
        val body = buildJsonObject {
            put("email", email)
            put("create_user", true)
        }
        postJson("/auth/v1/otp", body, accessToken = null, client = authHttp)
    }

    suspend fun verifyEmailOtp(email: String, token: String): AuthSession {
        requireConfig()
        val body = buildJsonObject {
            put("type", "email")
            put("email", email)
            put("token", token)
        }
        return parseSession(
            postJson("/auth/v1/verify", body, accessToken = null, client = authHttp),
        )
    }

    suspend fun refreshSession(refreshToken: String): AuthSession {
        requireConfig()
        val body = buildJsonObject { put("refresh_token", refreshToken) }
        val response = postJson(
            "/auth/v1/token?grant_type=refresh_token",
            body,
            accessToken = null,
            client = authHttp,
        )
        return parseSession(response)
    }

    /**
     * Revokes the session server-side.
     *
     * Throws like every other endpoint: the caller has to know whether the
     * remote session actually ended before it reports a sign-out.
     */
    suspend fun signOut(accessToken: String) {
        requireConfig()
        postJson("/auth/v1/logout", buildJsonObject { }, accessToken, client = authHttp)
    }

    /**
     * Deletes rows this member owns through PostgREST. Row level security
     * limits the delete to rows the bearer token may see, so a wrong filter can
     * never reach another account.
     */
    suspend fun deleteRows(table: String, filters: Map<String, String>, accessToken: String) {
        requireConfig()
        val response = http.request(url("/rest/v1/$table")) {
            method = HttpMethod.Delete
            header("apikey", config.anonKey)
            header("Authorization", "Bearer $accessToken")
            header("Prefer", "return=minimal")
            filters.forEach { (key, value) -> parameter(key, value) }
        }
        if (response.status.value !in 200..299) handle(response)
    }

    // -----------------------------------------------------------------------
    // RPC
    // -----------------------------------------------------------------------
    suspend fun rpc(name: String, body: JsonObject = buildJsonObject { }, accessToken: String): JsonElement {
        requireConfig()
        val response = http.post(url("/rest/v1/rpc/$name")) {
            header("apikey", config.anonKey)
            header("Authorization", "Bearer $accessToken")
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }
        return json.parseToJsonElement(handle(response))
    }

    // -----------------------------------------------------------------------
    // Storage (used only for the upload path; reads go through signed URLs
    // issued by the media edge function so buckets stay private)
    // -----------------------------------------------------------------------
    suspend fun uploadObject(
        objectKey: String,
        bytes: ByteArray,
        contentType: String,
        accessToken: String,
        bucket: String = config.mediaBucket,
    ) {
        requireConfig()
        val response = http.post(url("/storage/v1/object/$bucket/$objectKey")) {
            header("apikey", config.anonKey)
            header("Authorization", "Bearer $accessToken")
            // Object keys are derived from the member id + a stable upload id, so
            // re-writing the same key is the intended retry behaviour. Without
            // upsert a retried upload fails with 409 even though it is the same
            // photograph.
            header("x-upsert", "true")
            header("cache-control", "max-age=31536000")
            this.contentType(ContentType.parse(contentType))
            setBody(bytes)
        }
        if (response.status.value !in 200..299) {
            handle(response)
        }
    }

    suspend fun createSignedUrl(
        objectKey: String,
        expiresInSeconds: Long,
        accessToken: String,
        bucket: String = config.mediaBucket,
    ): String {
        requireConfig()
        val body = buildJsonObject { put("expiresIn", expiresInSeconds) }
        val response = postJson("/storage/v1/object/sign/$bucket/$objectKey", body, accessToken)
        val root = json.parseToJsonElement(response).jsonObject
        val signed = root["signedURL"]?.jsonPrimitive?.content
            ?: root["signedUrl"]?.jsonPrimitive?.content
            ?: throw SupabaseException(AppError.notFound("Image unavailable"))
        // Supabase returns a path relative to /storage/v1.
        return if (signed.startsWith("http")) signed else url("/storage/v1$signed")
    }

    suspend fun deleteObjects(objectKeys: List<String>, accessToken: String) {
        requireConfig()
        if (objectKeys.isEmpty()) return
        val body = buildJsonObject {
            put("prefixes", kotlinx.serialization.json.JsonArray(objectKeys.map { kotlinx.serialization.json.JsonPrimitive(it) }))
        }
        val response = http.request(url("/storage/v1/object/${config.mediaBucket}")) {
            method = HttpMethod.Delete
            header("apikey", config.anonKey)
            header("Authorization", "Bearer $accessToken")
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }
        if (response.status.value !in 200..299) handle(response)
    }

    // -----------------------------------------------------------------------
    // Edge functions
    // -----------------------------------------------------------------------
    suspend fun invokeFunction(
        name: String,
        body: JsonObject,
        accessToken: String,
    ): JsonElement {
        requireConfig()
        val response = http.post("${config.functionsUrl}/$name") {
            header("apikey", config.anonKey)
            header("Authorization", "Bearer $accessToken")
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }
        return json.parseToJsonElement(handle(response))
    }

    // -----------------------------------------------------------------------
    // PostgREST (only for self-owned tables and config reads)
    // -----------------------------------------------------------------------
    suspend fun insert(
        table: String,
        body: JsonElement,
        accessToken: String,
        returning: Boolean = true,
    ): JsonElement {
        requireConfig()
        val response = http.post(url("/rest/v1/$table")) {
            header("apikey", config.anonKey)
            header("Authorization", "Bearer $accessToken")
            header("Prefer", if (returning) "return=representation" else "return=minimal")
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }
        return json.parseToJsonElement(handle(response))
    }

    suspend fun select(
        table: String,
        accessToken: String,
        columns: String = "*",
        filters: Map<String, String> = emptyMap(),
        order: String? = null,
        limit: Int? = null,
    ): JsonElement {
        requireConfig()
        val response = http.request(url("/rest/v1/$table")) {
            method = HttpMethod.Get
            header("apikey", config.anonKey)
            header("Authorization", "Bearer $accessToken")
            parameter("select", columns)
            filters.forEach { (key, value) -> parameter(key, value) }
            order?.let { parameter("order", it) }
            limit?.let { parameter("limit", it) }
        }
        return json.parseToJsonElement(handle(response))
    }

    // -----------------------------------------------------------------------
    // Internals
    // -----------------------------------------------------------------------
    private suspend fun postJson(
        path: String,
        body: JsonObject,
        accessToken: String?,
        client: HttpClient = http,
    ): String {
        val response = client.post(url(path)) {
            header("apikey", config.anonKey)
            header("Authorization", "Bearer ${accessToken ?: config.anonKey}")
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }
        return handle(response)
    }

    private suspend fun handle(response: HttpResponse): String = withContext(Dispatchers.IO) {
        val text = response.bodyAsText()
        if (response.status.value in 200..299) {
            text
        } else {
            throw SupabaseException(
                AppError.fromServer(
                    status = response.status.value,
                    payload = text,
                    retryAfterSeconds = parseRetryAfter(response.headers["Retry-After"]),
                    requestId = response.headers["x-request-id"]
                        ?: response.headers["sb-request-id"],
                ),
            )
        }
    }

    /** `Retry-After` may be delta-seconds or an RFC 1123 date. */
    private fun parseRetryAfter(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        raw.trim().toLongOrNull()?.let { return it.coerceAtLeast(0L) }
        return runCatching {
            val target = ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
            (target.epochSecond - Instant.now().epochSecond).coerceAtLeast(0L)
        }.getOrNull()
    }

    private fun parseSession(raw: String): AuthSession {
        val root = json.parseToJsonElement(raw).jsonObject
        val access = root["access_token"]?.jsonPrimitive?.content
            ?: throw SupabaseException(AppError.unauthorized())
        val refresh = root["refresh_token"]?.jsonPrimitive?.content ?: ""
        val expiresIn = root["expires_in"]?.jsonPrimitive?.content?.toLongOrNull() ?: 3600
        val user = root["user"]?.jsonObject
        val userId = user?.get("id")?.jsonPrimitive?.content
            ?: throw SupabaseException(AppError.server("Sign-in response was incomplete."))
        val email = user["email"]?.jsonPrimitive?.contentOrNullSafe()
        return AuthSession(
            userId = userId,
            accessToken = access,
            refreshToken = refresh,
            expiresAtEpochSeconds = Instant.now().epochSecond + expiresIn,
            email = email,
        )
    }

    private fun JsonElement?.contentOrNullSafe(): String? =
        (this as? kotlinx.serialization.json.JsonPrimitive)?.content
}
