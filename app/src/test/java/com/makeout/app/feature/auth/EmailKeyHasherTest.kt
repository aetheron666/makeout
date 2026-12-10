package com.makeout.app.feature.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmailKeyHasherTest {

    private val salt = ByteArray(32) { index -> index.toByte() }

    @Test
    fun `hash is stable for one salt and one address`() {
        val first = EmailKeyHasher.hash(salt, "member@example.com")
        val second = EmailKeyHasher.hash(salt, "member@example.com")

        assertEquals(first, second)
        assertEquals(64, first.length)
        assertTrue(first.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun `different salt produces a different digest`() {
        val other = ByteArray(32) { index -> (index + 1).toByte() }

        assertNotEquals(
            EmailKeyHasher.hash(salt, "member@example.com"),
            EmailKeyHasher.hash(other, "member@example.com"),
        )
    }

    @Test
    fun `digest never contains the plaintext address`() {
        val digest = EmailKeyHasher.hash(salt, "member@example.com")

        assertFalse(digest.contains("member"))
        assertFalse(digest.contains("example"))
        assertFalse(digest.contains("@"))
    }

    @Test
    fun `normalisation treats casing and a trailing root dot as the same identity`() {
        assertEquals(
            EmailNormalizer.normalizedKey("  Member@Example.COM.  "),
            EmailNormalizer.normalizedKey("member@example.com"),
        )
        // The address sent upstream keeps local-part casing.
        assertEquals("Member@Example.com", EmailNormalizer.apiValue("  Member@Example.com  "))
    }

    @Test
    fun `validation rejects malformed addresses`() {
        assertTrue(EmailNormalizer.isValid("member@example.com"))
        assertFalse(EmailNormalizer.isValid("member@example"))
        assertFalse(EmailNormalizer.isValid("member example@example.com"))
        assertFalse(EmailNormalizer.isValid("@example.com"))
    }
}
