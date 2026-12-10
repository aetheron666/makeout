package com.makeout.app.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.makeout.app.core.security.KeystoreCipher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(name = "makeout_session")

@Serializable
data class AuthSession(
    val userId: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSeconds: Long,
    val email: String? = null,
    val isAnonymous: Boolean = false,
) {
    val expiresAt: Instant get() = Instant.ofEpochSecond(expiresAtEpochSeconds)

    /** Refresh a minute early to avoid mid-request expiry. */
    fun needsRefresh(now: Instant = Instant.now()): Boolean =
        now.plusSeconds(60).isAfter(expiresAt)
}

/**
 * Encrypted session persistence. The token payload is encrypted with a
 * Keystore-held AES key before it is written to DataStore, so a pulled backup
 * or rooted file dump yields ciphertext only.
 */
@Singleton
class SessionStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cipher: KeystoreCipher,
    private val json: Json,
) {
    private val encryptedKey = stringPreferencesKey("session_blob")

    val session: Flow<AuthSession?> = context.sessionDataStore.data.map { prefs ->
        val blob = prefs[encryptedKey] ?: return@map null
        val bytes = cipher.decrypt(blob) ?: return@map null
        runCatching { json.decodeFromString<AuthSession>(bytes.decodeToString()) }.getOrNull()
    }

    suspend fun current(): AuthSession? = session.first()

    suspend fun save(session: AuthSession) {
        val payload = json.encodeToString(AuthSession.serializer(), session)
        val encrypted = cipher.encrypt(payload.encodeToByteArray())
        context.sessionDataStore.edit { it[encryptedKey] = encrypted }
    }

    suspend fun clear() {
        context.sessionDataStore.edit { it.remove(encryptedKey) }
    }
}
