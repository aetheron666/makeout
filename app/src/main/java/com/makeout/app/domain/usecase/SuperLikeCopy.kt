package com.makeout.app.domain.usecase

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Member-facing copy for Super Like entitlement states. */
object SuperLikeCopy {
    private val formatter = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.getDefault())

    fun unavailable(next: Instant?, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String {
        if (next == null) {
            return "You've used this week's free Super Like. Extra Super Likes cost Hearts."
        }
        if (next <= now) {
            return "Your free Super Like is available now."
        }
        return "You've used this week's free Super Like. The next free one is available on " +
            next.atZone(zone).format(formatter) + ". You can still send one for Hearts."
    }

    fun sent(matched: Boolean, heartsSpent: Int = 0): String {
        val base = if (matched) "Super Like sent — it's a match!" else "Super Like sent. They'll see it stands out."
        return if (heartsSpent > 0) "$base ${heartsSpent} Hearts spent." else base
    }

    fun failure(code: String?): String = when (code) {
        "entitlement_used" -> "You've already used this week's free Super Like."
        "insufficient_hearts" ->
            "Not enough Hearts for a Super Like. Open your Heart wallet to earn or buy Hearts."
        "blocked" -> "You can't Super Like this person."
        "profile_unavailable" -> "This profile is no longer available."
        "profile_incomplete" -> "This profile isn't available yet."
        "rate_limited" -> "Slow down a moment, then try again."
        else -> "Your Super Like couldn't be sent. Please try again."
    }
}
