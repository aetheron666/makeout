package com.makeout.app.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ValidationTest {

    private val today = LocalDate.of(2026, 11, 27)

    @Test
    fun `accepts ordinary display names`() {
        assertTrue(Validation.displayName("Elizabeth").isValid)
        assertTrue(Validation.displayName("Anne-Marie O'Neil").isValid)
        assertTrue(Validation.displayName("Rahúl").isValid)
    }

    @Test
    fun `rejects empty short long and numeric names`() {
        assertFalse(Validation.displayName(" ").isValid)
        assertFalse(Validation.displayName("A").isValid)
        assertFalse(Validation.displayName("A".repeat(31)).isValid)
        assertFalse(Validation.displayName("Rachit123").isValid)
        assertFalse(Validation.displayName("<script>").isValid)
    }

    @Test
    fun `rejects double spaces and blocked terms`() {
        assertFalse(Validation.displayName("Aria  Moon").isValid)
        assertFalse(Validation.displayName("fuckyou").isValid)
    }

    @Test
    fun `enforces eighteen plus exactly`() {
        // Turns 18 today: allowed.
        assertTrue(Validation.birthDate(LocalDate.of(2008, 11, 27), today).isValid)
        // One day short: rejected.
        assertFalse(Validation.birthDate(LocalDate.of(2008, 11, 28), today).isValid)
        assertFalse(Validation.birthDate(null, today).isValid)
        assertFalse(Validation.birthDate(LocalDate.of(2030, 1, 1), today).isValid)
    }

    @Test
    fun `age uses full years`() {
        assertEquals(25, Validation.age(LocalDate.of(2001, 3, 1), today))
        assertEquals(24, Validation.age(LocalDate.of(2001, 12, 1), today))
    }

    @Test
    fun `bio is length and language checked`() {
        assertTrue(Validation.bio("Coffee, long walks, bad puns.").isValid)
        assertFalse(Validation.bio("x".repeat(Validation.BIO_MAX + 1)).isValid)
    }

    @Test
    fun `detects contact details so they never become public`() {
        assertTrue(Validation.containsContactDetails("mail me at a@b.com"))
        assertTrue(Validation.containsContactDetails("call +91 98765 43210"))
        assertFalse(Validation.containsContactDetails("I like sunsets and dogs"))
    }

    @Test
    fun `age range and height sanity`() {
        assertTrue(Validation.ageRange(18, 45).isValid)
        assertFalse(Validation.ageRange(17, 45).isValid)
        assertFalse(Validation.ageRange(40, 30).isValid)
        assertTrue(Validation.height(175).isValid)
        assertFalse(Validation.height(90).isValid)
    }
}
