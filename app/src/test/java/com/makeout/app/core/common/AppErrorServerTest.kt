package com.makeout.app.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppErrorServerTest {

    @Test
    fun `project email quota is distinct from per-address cooldown`() {
        val error = AppError.fromServer(
            status = 429,
            payload = """{"code":429,"error_code":"over_email_send_rate_limit","msg":"email rate limit exceeded"}""",
        )

        assertEquals(AppError.CODE_EMAIL_QUOTA, error.code)
        assertEquals("over_email_send_rate_limit", error.serverCode)
        assertEquals(429, error.httpStatus)
        assertEquals(3_600L, error.retryAfterSeconds)
        assertTrue(error.retryable)
    }

    @Test
    fun `per-address cooldown keeps the server retry window`() {
        val error = AppError.fromServer(
            status = 429,
            payload = """{"error_code":"over_email_send_rate_limit","msg":"For security purposes, you can only request this after 37 seconds."}""",
        )

        assertEquals(AppError.CODE_OTP_COOLDOWN, error.code)
        assertEquals(37L, error.retryAfterSeconds)
        assertEquals(429, error.httpStatus)
    }

    @Test
    fun `header Retry-After wins over the body`() {
        val error = AppError.fromServer(
            status = 429,
            payload = """{"error_code":"over_email_send_rate_limit","msg":"For security purposes, you can only request this after 37 seconds."}""",
            retryAfterSeconds = 12,
            requestId = "req-123",
        )

        assertEquals(AppError.CODE_OTP_COOLDOWN, error.code)
        assertEquals(12L, error.retryAfterSeconds)
        assertEquals("req-123", error.requestId)
    }

    @Test
    fun `ip bucket is classified as network-wide`() {
        val error = AppError.fromServer(
            status = 429,
            payload = """{"error_code":"over_request_rate_limit","msg":"Request rate limit reached"}""",
        )

        assertEquals(AppError.CODE_IP_RATE_LIMITED, error.code)
        assertEquals(300L, error.retryAfterSeconds)
    }

    @Test
    fun `verification bucket is classified separately`() {
        val error = AppError.fromServer(
            status = 429,
            payload = """{"error_code":"over_verify_rate_limit","msg":"Too many verification attempts"}""",
        )

        assertEquals(AppError.CODE_VERIFY_RATE_LIMITED, error.code)
        assertEquals(60L, error.retryAfterSeconds)
    }

    @Test
    fun `unknown 429 stays generic and retryable`() {
        val error = AppError.fromServer(
            status = 429,
            payload = """{"error_code":"some_new_limit","msg":"slow down"}""",
        )

        assertEquals(AppError.CODE_RATE_LIMITED, error.code)
        assertEquals("some_new_limit", error.serverCode)
        assertTrue(error.retryable)
    }

    @Test
    fun `invalid email is not shown as a rate limit`() {
        val error = AppError.fromServer(
            status = 400,
            payload = """{"error_code":"email_address_invalid","msg":"Email address is invalid"}""",
        )

        assertEquals(AppError.CODE_INVALID_EMAIL, error.code)
        assertFalse(error.retryable)
    }

    @Test
    fun `wrong code and expired code are different outcomes`() {
        val invalid = AppError.fromServer(
            status = 400,
            payload = """{"error_code":"invalid_credentials","msg":"Invalid login credentials"}""",
        )
        val expired = AppError.fromServer(
            status = 403,
            payload = """{"error_code":"otp_expired","msg":"Token has expired or is invalid"}""",
        )

        assertEquals(AppError.CODE_OTP_INVALID, invalid.code)
        assertFalse(invalid.retryable)
        assertEquals(AppError.CODE_OTP_EXPIRED, expired.code)
        assertTrue(expired.retryable)
    }

    @Test
    fun `disabled provider is delivery unavailable not validation`() {
        val error = AppError.fromServer(
            status = 422,
            payload = """{"error_code":"email_provider_disabled","msg":"Email signups are disabled"}""",
        )

        assertEquals(AppError.CODE_EMAIL_UNAVAILABLE, error.code)
        assertEquals(60L, error.retryAfterSeconds)
        assertTrue(error.retryable)
    }

    @Test
    fun `smtp failure on 5xx is delivery unavailable`() {
        val error = AppError.fromServer(
            status = 500,
            payload = """{"message":"Error sending confirmation email: SMTP connection refused"}""",
        )

        assertEquals(AppError.CODE_EMAIL_UNAVAILABLE, error.code)
        assertTrue(error.retryable)
    }

    @Test
    fun `unauthorized and rls errors keep their own codes`() {
        assertEquals(
            AppError.CODE_UNAUTHORIZED,
            AppError.fromServer(401, """{"message":"JWT expired"}""").code,
        )
        assertEquals(
            AppError.CODE_FORBIDDEN,
            AppError.fromServer(403, """{"code":"42501","message":"new row violates row-level security policy"}""").code,
        )
    }

    @Test
    fun `non json bodies do not crash classification`() {
        val error = AppError.fromServer(status = 503, payload = "<html>Service unavailable</html>")

        assertEquals(AppError.CODE_SERVER, error.code)
        assertEquals(503, error.httpStatus)
        assertNull(error.serverCode)
        assertTrue(error.retryable)
    }
}
