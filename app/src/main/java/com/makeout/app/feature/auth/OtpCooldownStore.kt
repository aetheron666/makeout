package com.makeout.app.feature.auth

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persisted cooldown metadata. Only absolute expiry timestamps are stored; no
 * OTP, email address or authentication payload ever reaches disk.
 */
interface OtpCooldownStore {
    suspend fun emailFingerprint(normalizedEmail: String): String
    suspend fun getEmailExpiry(normalizedEmail: String): Long?
    suspend fun putEmailExpiry(normalizedEmail: String, expiresAtMillis: Long)
    suspend fun getNetworkExpiry(): Long?
    suspend fun putNetworkExpiry(expiresAtMillis: Long)
    suspend fun getDeliveryExpiry(): Long?
    suspend fun putDeliveryExpiry(expiresAtMillis: Long)
    suspend fun getVerifyExpiry(): Long?
    suspend fun putVerifyExpiry(expiresAtMillis: Long)
    suspend fun clearExpired(nowMillis: Long)
}

private val Context.otpCooldownDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "makeout_otp_cooldown")

/**
 * DataStore implementation.
 *
 * Email records are keyed by `HMAC-SHA256(per-install random salt, lower-cased
 * address)`. The salt lives beside the hashes, so this is pseudonymisation
 * rather than a secret vault; it prevents plaintext PII in a file dump or a
 * backup and gives diagnostics a stable, non-reversible correlation id.
 */
@Singleton
class DataStoreOtpCooldownStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : OtpCooldownStore {

    private val saltMutex = Mutex()

    private object Keys {
        val salt = stringPreferencesKey("otp_hash_salt")
        val network = longPreferencesKey("otp_network_cooldown_until")
        val delivery = longPreferencesKey("otp_delivery_cooldown_until")
        val verify = longPreferencesKey("otp_verify_cooldown_until")
        const val EMAIL_PREFIX = "otp_email_"
    }

    override suspend fun emailFingerprint(normalizedEmail: String): String =
        emailKey(normalizedEmail).take(FINGERPRINT_LENGTH)

    override suspend fun getEmailExpiry(normalizedEmail: String): Long? =
        context.otpCooldownDataStore.data.first()[emailPreference(emailKey(normalizedEmail))]

    override suspend fun putEmailExpiry(normalizedEmail: String, expiresAtMillis: Long) {
        val key = emailPreference(emailKey(normalizedEmail))
        context.otpCooldownDataStore.edit { it[key] = expiresAtMillis }
    }

    override suspend fun getNetworkExpiry(): Long? =
        context.otpCooldownDataStore.data.first()[Keys.network]

    override suspend fun putNetworkExpiry(expiresAtMillis: Long) {
        context.otpCooldownDataStore.edit { it[Keys.network] = expiresAtMillis }
    }

    override suspend fun getDeliveryExpiry(): Long? =
        context.otpCooldownDataStore.data.first()[Keys.delivery]

    override suspend fun putDeliveryExpiry(expiresAtMillis: Long) {
        context.otpCooldownDataStore.edit { it[Keys.delivery] = expiresAtMillis }
    }

    override suspend fun getVerifyExpiry(): Long? =
        context.otpCooldownDataStore.data.first()[Keys.verify]

    override suspend fun putVerifyExpiry(expiresAtMillis: Long) {
        context.otpCooldownDataStore.edit { it[Keys.verify] = expiresAtMillis }
    }

    override suspend fun clearExpired(nowMillis: Long) {
        context.otpCooldownDataStore.edit { prefs ->
            val expired = prefs.asMap().entries.mapNotNull { entry ->
                val value = entry.value
                if (entry.key.name.startsWith(Keys.EMAIL_PREFIX) && value is Long && value <= nowMillis) {
                    @Suppress("UNCHECKED_CAST")
                    entry.key as Preferences.Key<Long>
                } else {
                    null
                }
            }
            expired.forEach { prefs.remove(it) }

            if ((prefs[Keys.network] ?: Long.MAX_VALUE) <= nowMillis) prefs.remove(Keys.network)
            if ((prefs[Keys.delivery] ?: Long.MAX_VALUE) <= nowMillis) prefs.remove(Keys.delivery)
            if ((prefs[Keys.verify] ?: Long.MAX_VALUE) <= nowMillis) prefs.remove(Keys.verify)
        }
    }

    private suspend fun emailKey(normalizedEmail: String): String =
        EmailKeyHasher.hash(salt(), EmailNormalizer.normalizedKey(normalizedEmail))

    private fun emailPreference(key: String) = longPreferencesKey(Keys.EMAIL_PREFIX + key)

    private suspend fun salt(): ByteArray = saltMutex.withLock {
        val stored = context.otpCooldownDataStore.data.first()[Keys.salt]
        if (stored != null) {
            val decoded = runCatching { Base64.getDecoder().decode(stored) }.getOrNull()
            if (decoded != null && decoded.size >= 16) return@withLock decoded
        }
        val generated = ByteArray(32).also { SecureRandom().nextBytes(it) }
        context.otpCooldownDataStore.edit {
            it[Keys.salt] = Base64.getEncoder().encodeToString(generated)
        }
        generated
    }

    private companion object {
        const val FINGERPRINT_LENGTH = 12
    }
}

/**
 * HMAC-SHA256 over the normalised address. Kept pure so it can be unit-tested
 * without Android.
 */
internal object EmailKeyHasher {
    fun hash(salt: ByteArray, normalizedEmail: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(salt, "HmacSHA256"))
        val digest = mac.doFinal(normalizedEmail.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            digest.forEach { byte ->
                val value = byte.toInt() and 0xFF
                append(HEX[value ushr 4])
                append(HEX[value and 0x0F])
            }
        }
    }

    private const val HEX = "0123456789abcdef"
}
