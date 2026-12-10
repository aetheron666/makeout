package com.makeout.app.domain.usecase

import com.makeout.app.domain.model.DiscoveryFilters
import com.makeout.app.domain.model.DiscoveryIntent
import com.makeout.app.domain.model.DiscoveryProfile
import com.makeout.app.domain.model.ProfilePhoto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryRulesTest {

    private fun profile(
        id: String = "u1",
        age: Int? = 27,
        intent: DiscoveryIntent = DiscoveryIntent.BOTH,
        distanceKm: Double? = 4.0,
        photos: List<ProfilePhoto> = listOf(
            ProfilePhoto(
                id = "p1",
                variants = mapOf("card" to "https://example.test/a.webp"),
                isPrimary = true,
            ),
        ),
        verified: Boolean = false,
    ) = DiscoveryProfile(
        id = id,
        displayName = "Elizabeth",
        age = age,
        distanceKm = distanceKm,
        city = "Indore",
        bio = "Hello",
        photos = photos,
        interests = emptyList(),
        heightCm = 168,
        maritalStatus = null,
        zodiac = null,
        intent = intent,
        isVerified = verified,
    )

    @Test
    fun `both intents are compatible in each direction`() {
        assertTrue(DiscoveryRules.intentCompatible(DiscoveryIntent.BOTH, DiscoveryIntent.FRIENDSHIP))
        assertTrue(DiscoveryRules.intentCompatible(DiscoveryIntent.DATING, DiscoveryIntent.BOTH))
        assertFalse(DiscoveryRules.intentCompatible(DiscoveryIntent.DATING, DiscoveryIntent.FRIENDSHIP))
        assertFalse(DiscoveryRules.intentCompatible(DiscoveryIntent.FRIENDSHIP, DiscoveryIntent.DATING))
    }

    @Test
    fun `discovery requires an adult with a photo and finished onboarding`() {
        assertTrue(DiscoveryRules.canEnterDiscovery(18, 1, true))
        assertFalse(DiscoveryRules.canEnterDiscovery(17, 4, true))
        assertFalse(DiscoveryRules.canEnterDiscovery(25, 0, true))
        assertFalse(DiscoveryRules.canEnterDiscovery(25, 2, false))
        assertFalse(DiscoveryRules.canEnterDiscovery(null, 2, true))
    }

    @Test
    fun `filters exclude by age distance and verified`() {
        val filters = DiscoveryFilters(minAge = 25, maxAge = 35, maxDistanceKm = 20)
        assertTrue(DiscoveryRules.isEligible(profile(age = 30), filters))
        assertFalse(DiscoveryRules.isEligible(profile(age = 24), filters))
        assertFalse(DiscoveryRules.isEligible(profile(distanceKm = 400.0), filters))
        assertFalse(DiscoveryRules.isEligible(profile(age = null), filters))
        assertFalse(
            DiscoveryRules.isEligible(
                profile(id = "u2", verified = false),
                filters.copy(onlyVerified = true),
            ),
        )
    }

    @Test
    fun `feed sanitising drops ineligible and already seen profiles`() {
        val filters = DiscoveryFilters(minAge = 18, maxAge = 45)
        val feed = listOf(
            profile(id = "a"),
            profile(id = "b", age = 16),
            profile(id = "c", photos = emptyList()),
            profile(id = "d"),
        )
        val result = DiscoveryRules.sanitizeFeed(feed, filters, seenIds = setOf("d"))
        assertEquals(listOf("a"), result.map { it.id })
    }

    @Test
    fun `match pairs are canonical`() {
        assertEquals("a" to "b", DiscoveryRules.canonicalPair("b", "a"))
        assertEquals("a" to "b", DiscoveryRules.canonicalPair("a", "b"))
        assertEquals("a:b", DiscoveryRules.conversationKey("b", "a"))
        assertEquals(DiscoveryRules.conversationKey("b", "a"), DiscoveryRules.conversationKey("a", "b"))
    }
}
