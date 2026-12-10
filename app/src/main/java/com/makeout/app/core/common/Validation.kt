package com.makeout.app.core.common

import java.time.LocalDate
import java.time.Period

/**
 * All user-supplied text validation. Mirrored server-side in
 * `supabase/migrations/0004_functions.sql` — the server is always the authority;
 * this exists for immediate, specific feedback.
 */
object Validation {

    const val NAME_MIN = 2
    const val NAME_MAX = 30
    const val BIO_MAX = 200
    const val MIN_INTERESTS = 3
    const val MAX_INTERESTS = 12
    const val MAX_PHOTOS = 4
    const val MIN_AGE = 18
    const val MAX_AGE = 99
    const val MAX_PHOTO_CAPTION = 80

    private val allowedNameRegex = Regex("^[\\p{L}][\\p{L}\\p{M}'’\\- ]*$")
    private val profanity = listOf(
        "fuck", "shit", "bitch", "bastard", "asshole", "cunt", "dick", "porn", "slut", "whore",
        "nigger", "faggot", "rape",
    )

    data class FieldResult(val isValid: Boolean, val error: String? = null) {
        companion object {
            val Valid = FieldResult(true)
            fun invalid(message: String) = FieldResult(false, message)
        }
    }

    /**
     * Display name rules: 2–30 characters, Unicode letters plus spaces,
     * apostrophes and hyphens, no digits, no leading/trailing spaces.
     */
    fun displayName(raw: String): FieldResult {
        val value = raw.trim()
        return when {
            value.isBlank() -> FieldResult.invalid("Tell us what to call you.")
            value.length < NAME_MIN -> FieldResult.invalid("At least $NAME_MIN characters.")
            value.length > NAME_MAX -> FieldResult.invalid("Keep it under $NAME_MAX characters.")
            value.any { it.isDigit() } -> FieldResult.invalid("Numbers aren't allowed in a display name.")
            value != value.replace(Regex("\\s{2,}"), " ") -> FieldResult.invalid("Use a single space between words.")
            !allowedNameRegex.matches(value) ->
                FieldResult.invalid("Letters, spaces, apostrophes and hyphens only.")
            containsBlockedTerm(value) -> FieldResult.invalid("Let's keep it friendly.")
            else -> FieldResult.Valid
        }
    }

    fun sanitizeDisplayName(raw: String): String =
        raw.trim().replace(Regex("\\s{2,}"), " ").take(NAME_MAX)

    fun birthDate(date: LocalDate?, today: LocalDate = LocalDate.now()): FieldResult {
        if (date == null) return FieldResult.invalid("Add your date of birth.")
        if (date.isAfter(today)) return FieldResult.invalid("That date is in the future.")
        val age = age(date, today)
        return when {
            age < MIN_AGE -> FieldResult.invalid("MakeOut is for adults 18 and over.")
            age > MAX_AGE -> FieldResult.invalid("Please check the year.")
            else -> FieldResult.Valid
        }
    }

    fun age(birthDate: LocalDate, today: LocalDate = LocalDate.now()): Int =
        Period.between(birthDate, today).years

    fun bio(raw: String): FieldResult {
        val value = raw.trim()
        return when {
            value.length > BIO_MAX -> FieldResult.invalid("Keep it under $BIO_MAX characters.")
            containsBlockedTerm(value) -> FieldResult.invalid("That language won't pass moderation.")
            else -> FieldResult.Valid
        }
    }

    /** Contact-detail scraping protection: emails and phone numbers are not public. */
    fun containsContactDetails(raw: String): Boolean {
        val email = Regex("[\\w.+-]+@[\\w-]+\\.[\\w.]{2,}")
        val phone = Regex("(\\+?\\d[\\d\\s().-]{7,}\\d)")
        return email.containsMatchIn(raw) || phone.containsMatchIn(raw)
    }

    fun photoCaption(raw: String): FieldResult {
        val value = raw.trim()
        return when {
            value.length > MAX_PHOTO_CAPTION -> FieldResult.invalid("Captions are up to $MAX_PHOTO_CAPTION characters.")
            containsBlockedTerm(value) -> FieldResult.invalid("That caption won't pass moderation.")
            else -> FieldResult.Valid
        }
    }

    fun containsBlockedTerm(raw: String): Boolean {
        val normalized = raw.lowercase()
        return profanity.any { normalized.contains(it) }
    }

    /** Age-range sanity for discovery filters. */
    fun ageRange(min: Int, max: Int): FieldResult = when {
        min < MIN_AGE || max > MAX_AGE -> FieldResult.invalid("Age range must be between $MIN_AGE and $MAX_AGE.")
        min > max -> FieldResult.invalid("Minimum age can't be above maximum age.")
        else -> FieldResult.Valid
    }

    /** Height range in centimetres. */
    fun height(cm: Int): FieldResult = when {
        cm < 120 || cm > 230 -> FieldResult.invalid("Pick a height between 120 and 230 cm.")
        else -> FieldResult.Valid
    }
}
