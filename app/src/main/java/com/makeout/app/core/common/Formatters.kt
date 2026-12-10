package com.makeout.app.core.common

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Presentation helpers. Pure functions so they are trivially unit-testable. */
object Formatters {

    /** Distance is always approximate: never show sub-100 m precision. */
    fun distance(km: Double?): String {
        if (km == null) return "Distance hidden"
        return when {
            km < 1.0 -> "< 1 km"
            km < 10.0 -> String.format(Locale.US, "%.1f km", km)
            else -> "${km.roundToInt()} km"
        }
    }

    private fun Double.roundToInt(): Int = kotlin.math.round(this).toInt()

    /**
     * Discovery-card distance line ("5 km away"). Coarse on purpose: null when
     * the backend has no distance, so Nearby never invents "0 km".
     */
    fun distanceAway(km: Double?): String? {
        if (km == null) return null
        return when {
            km < 1.0 -> "< 1 km away"
            km < 10.0 -> String.format(Locale.US, "%.1f km away", km)
            else -> "${km.roundToInt()} km away"
        }
    }

    fun heightCm(cm: Int?): String = cm?.let { "$it cm" } ?: ""

    fun heightImperial(cm: Int): String {
        val totalInches = (cm / 2.54).toInt()
        return "${totalInches / 12}′ ${totalInches % 12}″"
    }

    fun heightDual(cm: Int): String = "$cm cm · ${heightImperial(cm)}"

    /** Relative timestamps: "now", "5 min", "3 h", "2 d", else a date. */
    fun relativeTime(instant: Instant?, now: Instant = Instant.now()): String {
        if (instant == null) return ""
        val seconds = Duration.between(instant, now).seconds.coerceAtLeast(0)
        return when {
            seconds < 60 -> "now"
            seconds < 3600 -> "${seconds / 60} min"
            seconds < 86_400 -> "${seconds / 3600} h"
            seconds < 7 * 86_400 -> "${seconds / 86_400} d"
            else -> DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
                .withZone(ZoneId.systemDefault())
                .format(instant)
        }
    }

    fun clockTime(instant: Instant?): String {
        if (instant == null) return ""
        return DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
            .withZone(ZoneId.systemDefault())
            .format(instant)
    }

    fun dayLabel(instant: Instant, now: Instant = Instant.now()): String {
        val zone = ZoneId.systemDefault()
        val date = instant.atZone(zone).toLocalDate()
        val today = now.atZone(zone).toLocalDate()
        return when (date) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()).format(date)
        }
    }

    fun zodiacSymbol(sign: String?): String = when (sign?.lowercase()) {
        "aries" -> "♈"
        "taurus" -> "♉"
        "gemini" -> "♊"
        "cancer" -> "♋"
        "leo" -> "♌"
        "virgo" -> "♍"
        "libra" -> "♎"
        "scorpio" -> "♏"
        "sagittarius" -> "♐"
        "capricorn" -> "♑"
        "aquarius" -> "♒"
        "pisces" -> "♓"
        else -> "✦"
    }

    /** Presence label derived from last activity; no exact timestamps leak presence. */
    fun presence(lastActiveAt: Instant?, now: Instant = Instant.now()): String {
        if (lastActiveAt == null) return "Offline"
        val minutes = Duration.between(lastActiveAt, now).toMinutes()
        return when {
            minutes < 5 -> "Online"
            minutes < 60 -> "Active ${minutes}m ago"
            minutes < 24 * 60 -> "Active ${minutes / 60}h ago"
            else -> "Active ${minutes / (24 * 60)}d ago"
        }
    }

    fun isOnline(lastActiveAt: Instant?, now: Instant = Instant.now()): Boolean =
        lastActiveAt != null && Duration.between(lastActiveAt, now).toMinutes() in 0..4

    /**
     * Activity label for the discovery card.
     *
     * Deliberately coarse (5-minute buckets) so presence can never be used to
     * reconstruct someone's exact movements. Returns an empty string when the
     * server has no activity data, which hides the pill entirely.
     */
    fun activityLabel(lastActiveAt: Instant?, now: Instant = Instant.now()): String {
        if (lastActiveAt == null) return ""
        val minutes = Duration.between(lastActiveAt, now).toMinutes().coerceAtLeast(0)
        return when {
            minutes < 5 -> "Online"
            minutes < 15 -> "Recently online"
            minutes < 60 -> "Active ${(minutes / 5) * 5}m ago"
            minutes < 12 * 60 -> "Active ${minutes / 60}h ago"
            minutes < 24 * 60 -> "Active today"
            minutes < 48 * 60 -> "Last active yesterday"
            minutes < 7 * 24 * 60 -> "Last active ${minutes / (24 * 60)}d ago"
            else -> "Offline"
        }
    }

    /** Navigation badge text. Caps at 99+ so the pill never widens the tab. */
    fun badgeCount(count: Int): String = when {
        count <= 0 -> ""
        count > 99 -> "99+"
        else -> count.toString()
    }

    fun initials(name: String): String =
        name.trim().split(" ").filter { it.isNotBlank() }.take(2)
            .map { it.first().uppercaseChar() }.joinToString("").ifBlank { "?" }

    fun truncate(text: String, max: Int): String =
        if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"
}
