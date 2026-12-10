package com.makeout.app.domain.usecase

import com.makeout.app.core.common.Validation
import com.makeout.app.domain.model.DiscoveryFilters
import com.makeout.app.domain.model.DiscoveryIntent
import com.makeout.app.domain.model.DiscoveryProfile

/**
 * Pure discovery rules shared by the client's defensive filtering and unit
 * tests. The server RPC is the authority; these checks exist so a malformed or
 * stale feed can never put an ineligible profile on screen.
 */
object DiscoveryRules {

    /** Intent is a preference, not a wall: "Both" and compatible intents match. */
    fun intentCompatible(viewer: DiscoveryIntent, candidate: DiscoveryIntent): Boolean = when (viewer) {
        DiscoveryIntent.BOTH -> true
        DiscoveryIntent.DATING -> candidate != DiscoveryIntent.FRIENDSHIP
        DiscoveryIntent.FRIENDSHIP -> candidate != DiscoveryIntent.DATING
    }

    /** A profile may appear only with an approved photo and an adult age. */
    fun canEnterDiscovery(age: Int?, approvedPhotoCount: Int, onboardingCompleted: Boolean): Boolean =
        onboardingCompleted &&
            approvedPhotoCount > 0 &&
            age != null &&
            age >= Validation.MIN_AGE &&
            age <= Validation.MAX_AGE

    fun isEligible(profile: DiscoveryProfile, filters: DiscoveryFilters): Boolean {
        val age = profile.age ?: return false
        if (age < Validation.MIN_AGE) return false
        if (age < filters.minAge || age > filters.maxAge) return false
        if (profile.photos.isEmpty()) return false
        if (filters.onlyVerified && !profile.isVerified) return false
        if (!intentCompatible(filters.intent, profile.intent)) return false

        val distance = profile.distanceKm
        if (distance != null && distance > filters.maxDistanceKm) return false

        return true
    }

    /** Defensive pass over a server page; preserves server ordering. */
    fun sanitizeFeed(
        profiles: List<DiscoveryProfile>,
        filters: DiscoveryFilters,
        seenIds: Set<String> = emptySet(),
    ): List<DiscoveryProfile> =
        profiles.filter { it.id !in seenIds && isEligible(it, filters) }

    /** Deterministic match key so a pair can never produce two match rows. */
    fun canonicalPair(first: String, second: String): Pair<String, String> =
        if (first <= second) first to second else second to first

    /** A single conversation is keyed by the same canonical pair. */
    fun conversationKey(first: String, second: String): String =
        canonicalPair(first, second).let { (a, b) -> "$a:$b" }
}
