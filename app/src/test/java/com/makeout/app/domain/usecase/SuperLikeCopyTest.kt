package com.makeout.app.domain.usecase

import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class SuperLikeCopyTest {

    private val now = Instant.parse("2026-12-05T12:00:00Z")

    @Test
    fun `a future entitlement states when it returns`() {
        val next = Instant.parse("2026-12-09T12:00:00Z")
        val message = SuperLikeCopy.unavailable(next, now, ZoneId.of("UTC"))
        assertTrue(message.contains("9 Dec"))
        assertTrue(message.contains("12:00"))
    }

    @Test
    fun `an elapsed entitlement never claims a future wait`() {
        val next = Instant.parse("2026-12-01T12:00:00Z")
        val message = SuperLikeCopy.unavailable(next, now, ZoneId.of("UTC"))
        assertTrue(message.contains("available now"))
    }

    @Test
    fun `a missing timestamp still explains the weekly limit`() {
        assertTrue(SuperLikeCopy.unavailable(null, now).contains("week's free Super Like"))
    }

    @Test
    fun `a matched super like says so`() {
        assertTrue(SuperLikeCopy.sent(matched = true).contains("match"))
    }

    @Test
    fun `a paid super like reports the hearts it spent`() {
        val message = SuperLikeCopy.sent(matched = false, heartsSpent = 30)
        assertTrue(message.contains("30 Hearts"))
    }

    @Test
    fun `a free super like does not mention hearts`() {
        val message = SuperLikeCopy.sent(matched = false, heartsSpent = 0)
        assertTrue(!message.contains("Hearts"))
    }

    @Test
    fun `a short wallet explains how to get more hearts`() {
        assertTrue(SuperLikeCopy.failure("insufficient_hearts").contains("Heart wallet"))
    }

    @Test
    fun `entitlement and blocking codes have specific copy`() {
        assertTrue(SuperLikeCopy.failure("entitlement_used").contains("already used"))
        assertTrue(SuperLikeCopy.failure("blocked").contains("can't"))
        assertTrue(SuperLikeCopy.failure(null).contains("couldn't be sent"))
    }
}
