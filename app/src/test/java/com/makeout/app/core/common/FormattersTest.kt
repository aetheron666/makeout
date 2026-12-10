package com.makeout.app.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class FormattersTest {

    private val now = Instant.parse("2026-11-27T12:00:00Z")

    @Test
    fun `distance never shows false precision`() {
        assertEquals("Distance hidden", Formatters.distance(null))
        assertEquals("< 1 km", Formatters.distance(0.4))
        assertEquals("2.4 km", Formatters.distance(2.44))
        assertEquals("24 km", Formatters.distance(23.6))
    }

    @Test
    fun `height renders in both units`() {
        assertEquals("180 cm · 5′ 10″", Formatters.heightDual(180))
        assertEquals("", Formatters.heightCm(null))
    }

    @Test
    fun `relative time buckets`() {
        assertEquals("now", Formatters.relativeTime(now.minusSeconds(20), now))
        assertEquals("5 min", Formatters.relativeTime(now.minusSeconds(300), now))
        assertEquals("3 h", Formatters.relativeTime(now.minusSeconds(3 * 3600), now))
        assertEquals("2 d", Formatters.relativeTime(now.minusSeconds(2 * 86_400), now))
        assertEquals("", Formatters.relativeTime(null, now))
    }

    @Test
    fun `presence hides exact timestamps`() {
        assertEquals("Online", Formatters.presence(now.minusSeconds(60), now))
        assertEquals("Active 12m ago", Formatters.presence(now.minusSeconds(12 * 60), now))
        assertEquals("Offline", Formatters.presence(null, now))
        assertTrue(Formatters.isOnline(now.minusSeconds(120), now))
        assertFalse(Formatters.isOnline(now.minusSeconds(600), now))
    }

    @Test
    fun `zodiac boundaries`() {
        assertEquals(ZodiacSign.ARIES, ZodiacSign.fromBirthDate(LocalDate.of(1998, 3, 21)))
        assertEquals(ZodiacSign.PISCES, ZodiacSign.fromBirthDate(LocalDate.of(1998, 3, 20)))
        assertEquals(ZodiacSign.CAPRICORN, ZodiacSign.fromBirthDate(LocalDate.of(1998, 1, 10)))
        assertEquals(ZodiacSign.AQUARIUS, ZodiacSign.fromBirthDate(LocalDate.of(1998, 1, 20)))
        assertEquals(ZodiacSign.CAPRICORN, ZodiacSign.fromBirthDate(LocalDate.of(1998, 12, 22)))
    }

    @Test
    fun `activity labels stay coarse and never guess online`() {
        assertEquals("", Formatters.activityLabel(null, now))
        assertEquals("Online", Formatters.activityLabel(now.minusSeconds(30), now))
        assertEquals("Recently online", Formatters.activityLabel(now.minusSeconds(9 * 60), now))
        // 5-minute buckets: presence cannot be used to reconstruct movement.
        assertEquals("Active 20m ago", Formatters.activityLabel(now.minusSeconds(24 * 60), now))
        assertEquals("Active 3h ago", Formatters.activityLabel(now.minusSeconds(3 * 3600), now))
        assertEquals("Last active yesterday", Formatters.activityLabel(now.minusSeconds(30 * 3600), now))
        assertEquals("Offline", Formatters.activityLabel(now.minusSeconds(30L * 86_400), now))
    }

    @Test
    fun `badge counts cap at 99 plus and hide zero`() {
        assertEquals("", Formatters.badgeCount(0))
        assertEquals("", Formatters.badgeCount(-3))
        assertEquals("1", Formatters.badgeCount(1))
        assertEquals("99", Formatters.badgeCount(99))
        assertEquals("99+", Formatters.badgeCount(100))
        assertEquals("99+", Formatters.badgeCount(4_020))
    }

    @Test
    fun `discovery distance line is approximate and never invents a value`() {
        assertEquals(null, Formatters.distanceAway(null))
        assertEquals("< 1 km away", Formatters.distanceAway(0.4))
        assertEquals("2.5 km away", Formatters.distanceAway(2.5))
        assertEquals("42 km away", Formatters.distanceAway(42.4))
    }

    @Test
    fun `initials and truncation`() {
        assertEquals("EP", Formatters.initials("Elizabeth Prescott"))
        assertEquals("?", Formatters.initials("   "))
        assertEquals("abc…", Formatters.truncate("abcdef", 4))
        assertEquals("abc", Formatters.truncate("abc", 4))
    }
}
