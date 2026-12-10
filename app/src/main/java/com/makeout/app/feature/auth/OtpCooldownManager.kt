package com.makeout.app.feature.auth

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cooldown scopes are independent. A restriction caused by one email must not
 * silently lock every other address, while a project/network restriction must
 * remain global.
 */
enum class OtpCooldownScope {
    /** Per-address OTP frequency (server `smtp_max_frequency`). */
    EMAIL,

    /** IP / network request bucket (`over_request_rate_limit`). */
    NETWORK,

    /** Project-wide email delivery quota/quota provider. */
    DELIVERY,

    /** Verification attempt bucket (`over_verify_rate_limit`). */
    VERIFY,
}

object OtpCooldownPolicy {
    /** Matches the hosted `auth.email.max_frequency = 60s`. */
    const val EMAIL_SECONDS = 60L

    /** Supabase's IP request window is 5 minutes; retry conservatively. */
    const val NETWORK_SECONDS = 300L

    /** Built-in provider quota is hourly; custom SMTP removes this cap. */
    const val DELIVERY_SECONDS = 3_600L

    const val VERIFY_SECONDS = 60L
}

data class OtpCooldown(
    val scope: OtpCooldownScope,
    val remainingMillis: Long,
) {
    val remainingSeconds: Int
        get() = ((remainingMillis + 999L) / 1000L).toInt().coerceAtLeast(0)
}

fun interface TimeSource {
    fun nowMillis(): Long
}

object CooldownFormatter {

    fun human(seconds: Int): String {
        if (seconds < 60) return "${seconds}s"
        val minutes = seconds / 60
        val rest = seconds % 60
        return if (rest == 0) "$minutes min" else "$minutes min ${rest}s"
    }

    fun describe(scope: OtpCooldownScope?, seconds: Int): String? {
        if (scope == null || seconds <= 0) return null
        val remaining = human(seconds)
        return when (scope) {
            OtpCooldownScope.EMAIL -> "You can request another code in $remaining."
            OtpCooldownScope.NETWORK -> "Too many requests from this network. Try again in $remaining."
            OtpCooldownScope.DELIVERY -> "Email delivery is temporarily limited. Try again in $remaining."
            OtpCooldownScope.VERIFY -> "Too many code attempts. Try again in $remaining."
        }
    }
}

/**
 * The only authority over OTP request cooldowns.
 *
 * Every check returns the *binding* restriction (the one with the longest
 * remaining time), so a global quota is never hidden by a shorter per-email
 * timer. Expiry is persisted as an absolute timestamp and recalculated from the
 * wall clock; nothing is decremented in memory.
 */
@Singleton
class OtpCooldownManager @Inject constructor(
    private val store: OtpCooldownStore,
    private val time: TimeSource,
) {

    suspend fun checkRequest(email: String): OtpCooldown? {
        val now = time.nowMillis()
        store.clearExpired(now)
        val normalized = EmailNormalizer.normalizedKey(email)
        val candidates = listOfNotNull(
            active(OtpCooldownScope.DELIVERY, store.getDeliveryExpiry(), now),
            active(OtpCooldownScope.NETWORK, store.getNetworkExpiry(), now),
            active(OtpCooldownScope.EMAIL, store.getEmailExpiry(normalized), now),
        )
        return candidates.maxByOrNull { it.remainingMillis }
    }

    suspend fun verifyRemaining(): OtpCooldown? {
        val now = time.nowMillis()
        return active(OtpCooldownScope.VERIFY, store.getVerifyExpiry(), now)
    }

    suspend fun recordSuccess(email: String) {
        raiseEmailExpiry(
            EmailNormalizer.normalizedKey(email),
            time.nowMillis() + OtpCooldownPolicy.EMAIL_SECONDS * 1_000L,
        )
    }

    suspend fun recordIssue(email: String, issue: AuthIssue) {
        val seconds = issue.retryAfterSeconds ?: when (issue.scope) {
            OtpCooldownScope.EMAIL -> OtpCooldownPolicy.EMAIL_SECONDS
            OtpCooldownScope.NETWORK -> OtpCooldownPolicy.NETWORK_SECONDS
            OtpCooldownScope.DELIVERY -> OtpCooldownPolicy.DELIVERY_SECONDS
            OtpCooldownScope.VERIFY -> OtpCooldownPolicy.VERIFY_SECONDS
            null -> return
        }
        val expiry = time.nowMillis() + maxOf(1L, seconds) * 1_000L
        when (issue.scope) {
            OtpCooldownScope.EMAIL ->
                raiseEmailExpiry(EmailNormalizer.normalizedKey(email), expiry)

            OtpCooldownScope.NETWORK -> if (expiry > (store.getNetworkExpiry() ?: 0L)) {
                store.putNetworkExpiry(expiry)
            }

            OtpCooldownScope.DELIVERY -> if (expiry > (store.getDeliveryExpiry() ?: 0L)) {
                store.putDeliveryExpiry(expiry)
            }

            OtpCooldownScope.VERIFY -> if (expiry > (store.getVerifyExpiry() ?: 0L)) {
                store.putVerifyExpiry(expiry)
            }

            null -> Unit
        }
    }

    /**
     * A process may die after the request left the device but before the
     * response was persisted. On restore, keep the server's 60-second window so
     * the app cannot immediately send a second email.
     */
    suspend fun recordRestoredUncertain(email: String, startedAtMillis: Long) {
        val expiry = startedAtMillis + OtpCooldownPolicy.EMAIL_SECONDS * 1_000L
        if (expiry > time.nowMillis()) {
            raiseEmailExpiry(EmailNormalizer.normalizedKey(email), expiry)
        }
    }

    suspend fun fingerprint(email: String): String =
        store.emailFingerprint(EmailNormalizer.normalizedKey(email))

    fun nowMillis(): Long = time.nowMillis()

    /** A new observation may extend a limit, never shorten an active one. */
    private suspend fun raiseEmailExpiry(normalizedKey: String, expiry: Long) {
        if (expiry > (store.getEmailExpiry(normalizedKey) ?: 0L)) {
            store.putEmailExpiry(normalizedKey, expiry)
        }
    }

    private fun active(scope: OtpCooldownScope, expiry: Long?, now: Long): OtpCooldown? =
        if (expiry != null && expiry > now) OtpCooldown(scope, expiry - now) else null
}
