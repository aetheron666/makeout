package com.makeout.app.core.common

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Result wrapper used across repositories so the UI never sees raw exceptions
 * and every failure carries a stable, translatable code.
 */
sealed interface AppResult<out T> {
    data class Success<T>(val data: T) : AppResult<T>
    data class Failure(val error: AppError) : AppResult<Nothing>

    val isSuccess: Boolean get() = this is Success

    fun getOrNull(): T? = (this as? Success)?.data
}

inline fun <T, R> AppResult<T>.map(transform: (T) -> R): AppResult<R> = when (this) {
    is AppResult.Success -> AppResult.Success(transform(data))
    is AppResult.Failure -> this
}

inline fun <T> AppResult<T>.onSuccess(block: (T) -> Unit): AppResult<T> {
    if (this is AppResult.Success) block(data)
    return this
}

inline fun <T> AppResult<T>.onFailure(block: (AppError) -> Unit): AppResult<T> {
    if (this is AppResult.Failure) block(error)
    return this
}

/**
 * Stable error taxonomy. [code] mirrors backend error codes so server messages
 * can be mapped to a single client-side presentation.
 *
 * [serverCode] preserves the structured Supabase code (`error_code` for Auth,
 * `code` for PostgREST) instead of collapsing every 429 into one bucket.
 */
data class AppError(
    val code: String,
    val message: String,
    val cause: Throwable? = null,
    val retryable: Boolean = false,
    val serverCode: String? = null,
    val httpStatus: Int? = null,
    val retryAfterSeconds: Long? = null,
    val requestId: String? = null,
) {
    companion object {
        const val CODE_NETWORK = "network_unavailable"
        const val CODE_TIMEOUT = "network_timeout"
        const val CODE_UNAUTHORIZED = "unauthorized"
        const val CODE_FORBIDDEN = "forbidden"
        const val CODE_RATE_LIMITED = "rate_limited"
        const val CODE_NOT_CONFIGURED = "backend_not_configured"
        const val CODE_VALIDATION = "validation_failed"
        const val CODE_NOT_FOUND = "not_found"
        const val CODE_CONFLICT = "conflict"
        const val CODE_QUOTA = "quota_exceeded"
        const val CODE_SERVER = "server_error"
        const val CODE_UNKNOWN = "unknown"

        // Auth-specific classifications. These names are intentionally stable:
        // diagnostics and tests assert on them.
        const val CODE_OTP_COOLDOWN = "otp_email_cooldown"
        const val CODE_EMAIL_QUOTA = "email_delivery_quota"
        const val CODE_EMAIL_UNAVAILABLE = "email_delivery_unavailable"
        const val CODE_IP_RATE_LIMITED = "ip_rate_limited"
        const val CODE_VERIFY_RATE_LIMITED = "verify_rate_limited"
        const val CODE_INVALID_EMAIL = "invalid_email"
        const val CODE_OTP_INVALID = "invalid_otp"
        const val CODE_OTP_EXPIRED = "otp_expired"
        const val CODE_SIGNUP_DISABLED = "signup_disabled"

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun network(cause: Throwable? = null) =
            AppError(CODE_NETWORK, "You're offline. We'll retry when you're back.", cause, retryable = true)

        fun timeout(cause: Throwable? = null) =
            AppError(CODE_TIMEOUT, "That took too long. Try again.", cause, retryable = true)

        fun unauthorized() = AppError(CODE_UNAUTHORIZED, "Your session expired. Please sign in again.")

        fun forbidden(message: String = "You don't have access to that.") =
            AppError(CODE_FORBIDDEN, message)

        fun rateLimited(
            message: String = "Too many attempts. Take a breath and try again shortly.",
            retryAfterSeconds: Long? = null,
        ) = AppError(CODE_RATE_LIMITED, message, retryable = true, retryAfterSeconds = retryAfterSeconds)

        fun notConfigured() =
            AppError(CODE_NOT_CONFIGURED, "This build has no backend configured yet. Add your Supabase URL and anon key.")

        fun validation(message: String) = AppError(CODE_VALIDATION, message)

        fun invalidEmail(message: String = "Enter a valid email address.") =
            AppError(CODE_INVALID_EMAIL, message)

        fun notFound(message: String = "We couldn't find that.") = AppError(CODE_NOT_FOUND, message)

        fun quota(message: String = "You've reached today's free limit.") = AppError(CODE_QUOTA, message)

        fun server(message: String = "Something broke on our side.", cause: Throwable? = null) =
            AppError(CODE_SERVER, message, cause, retryable = true)

        fun unknown(cause: Throwable? = null) =
            AppError(CODE_UNKNOWN, "Something went wrong.", cause, retryable = true)

        /**
         * Maps Supabase Auth and PostgREST error payloads.
         *
         * Supabase Auth returns `error_code` plus `msg`; PostgREST returns a
         * string `code` plus `message`. Both shapes are parsed without trusting
         * the raw message for user-facing copy.
         */
        fun fromServer(
            status: Int,
            payload: String?,
            retryAfterSeconds: Long? = null,
            requestId: String? = null,
        ): AppError {
            val text = payload.orEmpty()
            val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()

            fun field(vararg names: String): String? = names.firstNotNullOfOrNull { name ->
                (root?.get(name) as? JsonPrimitive)?.contentOrNull
            }

            val authCode = field("error_code")
            val postgrestCode = field("code")?.takeIf { value -> value.any(Char::isLetter) }
            val serverCode = authCode ?: postgrestCode
            val serverMessage = field("msg", "message", "error_description")
            val bodyRetry = RetryAfterRegex.find(text)?.groupValues?.get(1)?.toLongOrNull()
                ?: RetryAfterWordRegex.find(text)?.groupValues?.get(1)?.toLongOrNull()
            val retry = retryAfterSeconds ?: bodyRetry

            fun auth(
                code: String,
                userMessage: String,
                retryable: Boolean = false,
                fallbackRetry: Long? = null,
            ) = AppError(
                code = code,
                message = userMessage,
                retryable = retryable,
                serverCode = serverCode,
                httpStatus = status,
                retryAfterSeconds = retry ?: fallbackRetry,
                requestId = requestId,
            )

            when {
                status == 429 && authCode == "over_email_send_rate_limit" -> {
                    // Supabase uses the same error_code for two different limits:
                    //  - project-wide email delivery quota ("email rate limit exceeded")
                    //  - per-address frequency ("... only request this after N seconds")
                    val perEmail = text.contains("security purposes", ignoreCase = true) ||
                        text.contains("only request this after", ignoreCase = true) ||
                        bodyRetry != null
                    return if (perEmail) {
                        auth(
                            CODE_OTP_COOLDOWN,
                            "Please wait before requesting another code.",
                            retryable = true,
                            fallbackRetry = 60,
                        )
                    } else {
                        auth(
                            CODE_EMAIL_QUOTA,
                            "Email delivery is temporarily limited.",
                            retryable = true,
                            fallbackRetry = 3_600,
                        )
                    }
                }

                status == 429 && authCode == "over_request_rate_limit" ->
                    return auth(
                        CODE_IP_RATE_LIMITED,
                        "Too many requests from this network. Please try again shortly.",
                        retryable = true,
                        fallbackRetry = 300,
                    )

                status == 429 && authCode == "over_verify_rate_limit" ->
                    return auth(
                        CODE_VERIFY_RATE_LIMITED,
                        "Too many code attempts. Please wait before trying again.",
                        retryable = true,
                        fallbackRetry = 60,
                    )

                status == 429 ->
                    return auth(
                        CODE_RATE_LIMITED,
                        "Too many requests. Please try again shortly.",
                        retryable = true,
                        fallbackRetry = 60,
                    )

                authCode == "over_verify_rate_limit" ->
                    return auth(
                        CODE_VERIFY_RATE_LIMITED,
                        "Too many code attempts. Please wait before trying again.",
                        retryable = true,
                        fallbackRetry = 60,
                    )

                authCode == "email_address_invalid" ||
                    (authCode == "validation_failed" && text.contains("email", ignoreCase = true)) ->
                    return auth(CODE_INVALID_EMAIL, "Enter a valid email address.")

                authCode == "signup_disabled" ->
                    return auth(CODE_SIGNUP_DISABLED, "Sign-ups are unavailable right now. Please try again later.")

                authCode == "otp_disabled" || authCode == "email_provider_disabled" ->
                    return auth(
                        CODE_EMAIL_UNAVAILABLE,
                        "Verification emails are temporarily unavailable.",
                        retryable = true,
                        fallbackRetry = 60,
                    )

                authCode == "otp_expired" ->
                    return auth(CODE_OTP_EXPIRED, "This code has expired. Request a new one.", retryable = true)

                authCode == "invalid_credentials" ||
                    authCode == "user_not_found" ||
                    authCode == "email_not_confirmed" ->
                    return auth(CODE_OTP_INVALID, "The code you entered is incorrect.")

                status in 500..599 && text.contains("email", ignoreCase = true) ||
                    status in 500..599 && text.contains("mail", ignoreCase = true) ||
                    status in 500..599 && text.contains("smtp", ignoreCase = true) ->
                    return auth(
                        CODE_EMAIL_UNAVAILABLE,
                        "Verification emails are temporarily unavailable.",
                        retryable = true,
                        fallbackRetry = 60,
                    )

                authCode == "bad_json" || authCode == "validation_failed" ->
                    return auth(CODE_VALIDATION, "Please check the details and try again.")

                authCode != null && status !in 200..299 ->
                    return AppError(
                        code = authCode,
                        message = "Authentication failed. Please try again.",
                        retryable = status in 500..599,
                        serverCode = serverCode,
                        httpStatus = status,
                        retryAfterSeconds = retry,
                        requestId = requestId,
                    )
            }

            return when {
                status == 401 -> auth(CODE_UNAUTHORIZED, "Your session expired. Please sign in again.")
                status == 403 -> auth(CODE_FORBIDDEN, serverMessage ?: "You don't have access to that.")
                status == 404 -> auth(CODE_NOT_FOUND, serverMessage ?: "We couldn't find that.")
                status == 409 -> auth(CODE_CONFLICT, serverMessage ?: "That already exists.")
                status == 429 -> auth(
                    CODE_RATE_LIMITED,
                    serverMessage ?: "Too many requests.",
                    retryable = true,
                )
                postgrestCode == "42501" -> auth(
                    CODE_FORBIDDEN,
                    serverMessage ?: "Row level security blocked that action.",
                )
                postgrestCode == "23505" -> auth(CODE_CONFLICT, serverMessage ?: "Already exists.")
                postgrestCode?.startsWith("P0") == true ->
                    auth(CODE_QUOTA, serverMessage ?: "Daily limit reached.")
                status in 500..599 -> auth(
                    CODE_SERVER,
                    serverMessage ?: "Server error ($status).",
                    retryable = true,
                )
                else -> AppError(
                    code = serverCode ?: CODE_UNKNOWN,
                    message = serverMessage ?: "Request failed ($status).",
                    serverCode = serverCode,
                    httpStatus = status,
                    retryAfterSeconds = retry,
                    requestId = requestId,
                )
            }
        }

        private val RetryAfterRegex =
            Regex("""after\s+(\d+)\s+seconds?""", RegexOption.IGNORE_CASE)
        private val RetryAfterWordRegex =
            Regex("""retry\s+after\s+(\d+)""", RegexOption.IGNORE_CASE)
    }
}
