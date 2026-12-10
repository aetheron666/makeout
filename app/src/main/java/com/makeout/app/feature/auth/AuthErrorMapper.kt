package com.makeout.app.feature.auth

import com.makeout.app.core.common.AppError

/**
 * A classified authentication failure. [scope] decides which persisted
 * cooldown, if any, the coordinator must apply; [message] is the only string
 * that may reach the UI.
 */
data class AuthIssue(
    val code: String,
    val message: String,
    val scope: OtpCooldownScope? = null,
    val retryAfterSeconds: Long? = null,
    val retryable: Boolean = false,
    val outcomeUnknown: Boolean = false,
)

/**
 * Single translation layer from structured [AppError] codes to safe user copy.
 * Raw Supabase/GoTrue messages are never shown because they can contain the
 * address, SMTP diagnostics or provider internals.
 */
object AuthErrorMapper {

    fun map(error: AppError): AuthIssue = when (error.code) {
        AppError.CODE_OTP_COOLDOWN -> issue(
            error,
            "Please wait before requesting another code.",
            OtpCooldownScope.EMAIL,
            OtpCooldownPolicy.EMAIL_SECONDS,
        )

        AppError.CODE_EMAIL_QUOTA -> issue(
            error,
            "Email delivery is temporarily limited.",
            OtpCooldownScope.DELIVERY,
            OtpCooldownPolicy.DELIVERY_SECONDS,
        )

        AppError.CODE_IP_RATE_LIMITED -> issue(
            error,
            "Too many requests from this network. Please try again shortly.",
            OtpCooldownScope.NETWORK,
            OtpCooldownPolicy.NETWORK_SECONDS,
        )

        AppError.CODE_RATE_LIMITED -> issue(
            error,
            "Too many requests. Please try again shortly.",
            OtpCooldownScope.NETWORK,
            OtpCooldownPolicy.NETWORK_SECONDS,
        )

        AppError.CODE_VERIFY_RATE_LIMITED -> issue(
            error,
            "Too many code attempts. Please wait before trying again.",
            OtpCooldownScope.VERIFY,
            OtpCooldownPolicy.VERIFY_SECONDS,
        )

        AppError.CODE_EMAIL_UNAVAILABLE -> issue(
            error,
            "Verification emails are temporarily unavailable. Please try again shortly.",
            OtpCooldownScope.DELIVERY,
            60,
        )

        AppError.CODE_NETWORK -> issue(
            error,
            "Check your internet connection and retry.",
            OtpCooldownScope.EMAIL,
            30,
            outcomeUnknown = false,
        )

        AppError.CODE_TIMEOUT -> issue(
            error,
            "We couldn't confirm delivery. Please wait before retrying.",
            OtpCooldownScope.EMAIL,
            OtpCooldownPolicy.EMAIL_SECONDS,
            outcomeUnknown = true,
        )

        AppError.CODE_INVALID_EMAIL -> issue(error, "Enter a valid email address.")

        AppError.CODE_VALIDATION -> issue(error, "Please check the details and try again.")

        AppError.CODE_OTP_INVALID -> issue(error, "The code you entered is incorrect.")

        AppError.CODE_OTP_EXPIRED -> issue(
            error,
            "This code has expired. Request a new one.",
            retryable = true,
        )

        AppError.CODE_SIGNUP_DISABLED -> issue(
            error,
            "Sign-ups are unavailable right now. Please try again later.",
        )

        AppError.CODE_NOT_CONFIGURED -> issue(
            error,
            "This build has no backend configured. Add your Supabase URL and anon key.",
        )

        AppError.CODE_UNAUTHORIZED -> issue(error, "Your session expired. Please sign in again.")

        AppError.CODE_FORBIDDEN -> issue(error, "You don't have access to that.")

        AppError.CODE_SERVER -> issue(
            error,
            "Something went wrong on our side. Please try again.",
        )

        else -> issue(error, "Something went wrong. Please try again.")
    }

    private fun issue(
        error: AppError,
        message: String,
        scope: OtpCooldownScope? = null,
        fallbackRetrySeconds: Long? = null,
        retryable: Boolean = error.retryable,
        outcomeUnknown: Boolean = false,
    ) = AuthIssue(
        code = error.code,
        message = message,
        scope = scope,
        retryAfterSeconds = error.retryAfterSeconds ?: fallbackRetrySeconds,
        retryable = retryable,
        outcomeUnknown = outcomeUnknown,
    )
}
