package com.makeout.app.navigation

import com.makeout.app.domain.repository.BadgeCounts
import com.makeout.app.domain.repository.BadgeSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The foreground banner is driven by count *deltas*. These cases pin down the
 * rule that only genuinely new activity is announced, which is what stops the
 * app from re-announcing liked/matched history after a resume.
 */
class ActivityBannerTest {

    @Test
    fun `a new like raises a likes banner`() {
        val banner = activityBannerFor(
            previous = BadgeCounts(likes = 2, matches = 1, messages = 0),
            counts = BadgeCounts(likes = 3, matches = 1, messages = 0),
        )

        assertEquals(ActivityBanner(BadgeSection.LIKES, 3), banner)
    }

    @Test
    fun `a new match raises a matches banner`() {
        val banner = activityBannerFor(
            previous = BadgeCounts(likes = 2, matches = 0, messages = 4),
            counts = BadgeCounts(likes = 2, matches = 1, messages = 4),
        )

        assertEquals(ActivityBanner(BadgeSection.MATCHES, 1), banner)
    }

    @Test
    fun `a match wins when a like and a match arrive together`() {
        val banner = activityBannerFor(
            previous = BadgeCounts(likes = 1, matches = 1, messages = 0),
            counts = BadgeCounts(likes = 2, matches = 2, messages = 0),
        )

        assertEquals(ActivityBanner(BadgeSection.MATCHES, 2), banner)
    }

    @Test
    fun `unchanged counts never announce anything`() {
        val counts = BadgeCounts(likes = 4, matches = 2, messages = 7)

        assertNull(activityBannerFor(previous = counts, counts = counts))
    }

    @Test
    fun `marking a section seen is not new activity`() {
        // Opening Likes clears its badge: the count falls, nothing is announced.
        assertNull(
            activityBannerFor(
                previous = BadgeCounts(likes = 5, matches = 2, messages = 1),
                counts = BadgeCounts(likes = 0, matches = 2, messages = 1),
            ),
        )
    }

    @Test
    fun `a new message alone does not raise a like or match banner`() {
        // Messages are handled by their own badge; the banner is for likes and
        // matches only, so a chat message must not claim a match happened.
        assertNull(
            activityBannerFor(
                previous = BadgeCounts(likes = 0, matches = 0, messages = 1),
                counts = BadgeCounts(likes = 0, matches = 0, messages = 2),
            ),
        )
    }
}
