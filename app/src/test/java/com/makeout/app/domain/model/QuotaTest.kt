package com.makeout.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class QuotaTest {

    @Test
    fun `remaining likes combine limit bonus and usage`() {
        assertEquals(50, UsageQuota().likesRemaining)
        assertEquals(10, UsageQuota(likesLimit = 20, likesUsed = 10).likesRemaining)
        assertEquals(25, UsageQuota(likesLimit = 20, likesUsed = 10, rewardedBonus = 15).likesRemaining)
    }

    @Test
    fun `remaining likes never goes negative`() {
        assertEquals(0, UsageQuota(likesUsed = 999).likesRemaining)
    }

    @Test
    fun `intent parsing is tolerant of unknown server values`() {
        assertEquals(DiscoveryIntent.DATING, DiscoveryIntent.fromApi("dating"))
        assertEquals(DiscoveryIntent.BOTH, DiscoveryIntent.fromApi("something-new"))
        assertEquals(DiscoveryIntent.BOTH, DiscoveryIntent.fromApi(null))
    }
}
