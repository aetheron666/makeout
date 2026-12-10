package com.makeout.app.feature.auth

import com.makeout.app.core.common.AppError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthErrorMapperTest {

    private fun error(
        code: String,
        retryAfterSeconds: Long? = null,
        retryable: Boolean = false,
    ) = AppError(
        code = code,
        message = "raw server text that must never reach the UI",
        retryable = retryable,
        retryAfterSeconds = retryAfterSeconds,
    )

    @Test
    fun `rate limit classes map to distinct scopes and copy`() {
        val email = AuthErrorMapper.map(error(AppError.CODE_OTP_COOLDOWN, 42))
        val delivery = AuthErrorMapper.map(error(AppError.CODE_EMAIL_QUOTA, 3600))
        val network = AuthErrorMapper.map(error(AppError.CODE_IP_RATE_LIMITED, 120))
        val verify = AuthErrorMapper.map(error(AppError.CODE_VERIFY_RATE_LIMITED, 30))

        assertEquals(OtpCooldownScope.EMAIL, email.scope)
        assertEquals(42L, email.retryAfterSeconds)
        assertEquals(OtpCooldownScope.DELIVERY, delivery.scope)
        assertEquals(OtpCooldownScope.NETWORK, network.scope)
        assertEquals(OtpCooldownScope.VERIFY, verify.scope)

        val messages = listOf(email, delivery, network, verify).map { it.message }
        assertEquals(messages.size, messages.toSet().size)
        messages.forEach { assertFalse(it.contains("raw server text")) }
    }

    @Test
    fun `delivery unavailable is temporary and distinct from the quota`() {
        val issue = AuthErrorMapper.map(error(AppError.CODE_EMAIL_UNAVAILABLE, 60))

        assertEquals(OtpCooldownScope.DELIVERY, issue.scope)
        assertEquals(60L, issue.retryAfterSeconds)
        assertTrue(issue.message.contains("temporarily unavailable"))
    }

    @Test
    fun `timeout is uncertain and never auto-retried`() {
        val issue = AuthErrorMapper.map(error(AppError.CODE_TIMEOUT))

        assertTrue(issue.outcomeUnknown)
        assertEquals(OtpCooldownScope.EMAIL, issue.scope)
        assertEquals(OtpCooldownPolicy.EMAIL_SECONDS, issue.retryAfterSeconds)
        assertEquals("We couldn't confirm delivery. Please wait before retrying.", issue.message)
    }

    @Test
    fun `offline is not treated as a delivered request`() {
        val issue = AuthErrorMapper.map(error(AppError.CODE_NETWORK))

        assertFalse(issue.outcomeUnknown)
        assertEquals(OtpCooldownScope.EMAIL, issue.scope)
        assertEquals(30L, issue.retryAfterSeconds)
    }

    @Test
    fun `invalid email and validation do not create a cooldown`() {
        val invalid = AuthErrorMapper.map(error(AppError.CODE_INVALID_EMAIL))
        val validation = AuthErrorMapper.map(error(AppError.CODE_VALIDATION))

        assertNull(invalid.scope)
        assertEquals("Enter a valid email address.", invalid.message)
        assertNull(validation.scope)
    }

    @Test
    fun `wrong and expired code get different guidance`() {
        val wrong = AuthErrorMapper.map(error(AppError.CODE_OTP_INVALID))
        val expired = AuthErrorMapper.map(error(AppError.CODE_OTP_EXPIRED))

        assertEquals("The code you entered is incorrect.", wrong.message)
        assertEquals("This code has expired. Request a new one.", expired.message)
        assertTrue(expired.retryable)
        assertNotEquals(wrong.message, expired.message)
    }

    @Test
    fun `missing backend points at configuration instead of the network`() {
        val issue = AuthErrorMapper.map(AppError.notConfigured())

        assertTrue(issue.message.contains("no backend configured"))
        assertNull(issue.scope)
    }
}
