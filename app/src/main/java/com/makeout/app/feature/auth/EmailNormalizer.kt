package com.makeout.app.feature.auth

import java.util.Locale

/**
 * One normalisation rule for the whole authentication flow.
 *
 * The value sent to Supabase keeps the user's local-part casing (Supabase is
 * case-insensitive but the server remains the authority). The client-side
 * cooldown key lower-cases the complete address so `First@Example.com` and
 * `first@example.com` cannot create two independent local budgets for what the
 * server treats as one identity.
 */
object EmailNormalizer {

    private val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]{2,}$")

    fun isValid(raw: String): Boolean = EMAIL_REGEX.matches(raw.trim())

    /** The address as submitted; trimming does not change identity. */
    fun apiValue(raw: String): String = raw.trim()

    /** Stable, lower-cased key used only for local cooldown bookkeeping. */
    fun normalizedKey(raw: String): String {
        val trimmed = raw.trim()
        val at = trimmed.lastIndexOf('@')
        if (at <= 0 || at == trimmed.lastIndex) return trimmed.lowercase(Locale.ROOT)
        val local = trimmed.substring(0, at).lowercase(Locale.ROOT)
        val domain = trimmed.substring(at + 1).trimEnd('.').lowercase(Locale.ROOT)
        return "$local@$domain"
    }
}
