package com.makeout.app.feature.auth

import android.util.Log
import com.makeout.app.core.common.AppError
import java.util.ArrayDeque
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Small, privacy-conscious diagnostic surface.
 *
 * Allowed fields: attempt id, keyed email fingerprint, HTTP status, structured
 * Supabase code, duration, connectivity, cooldown scope and retry eligibility.
 * Never logged: OTP values, passwords, access/refresh tokens, raw email
 * addresses or full request bodies.
 */
interface AuthDiagnostics {
    fun otpRequestStarted(attemptId: String, emailFingerprint: String, online: Boolean?)
    fun otpRequestSuppressed(reason: String)
    fun otpRequestFinished(
        attemptId: String,
        durationMillis: Long,
        result: String,
        error: AppError?,
        cooldown: OtpCooldown?,
        online: Boolean?,
    )
    fun otpVerificationFinished(success: Boolean, durationMillis: Long, error: AppError?)
    fun cooldownRestored(scope: OtpCooldownScope, remainingSeconds: Int)
    fun recent(): List<String>
}

/** Connectivity abstraction so the coordinator remains JVM-testable. */
fun interface NetworkStateProvider {
    fun isOnline(): Boolean?
}

@Singleton
class LogAuthDiagnostics @Inject constructor() : AuthDiagnostics {

    private val lock = Any()
    private val recentLines = ArrayDeque<String>()

    override fun otpRequestStarted(attemptId: String, emailFingerprint: String, online: Boolean?) {
        record(
            "otp_request_started",
            "attempt" to attemptId,
            "email" to emailFingerprint,
            "online" to online,
        )
    }

    override fun otpRequestSuppressed(reason: String) {
        record("otp_request_suppressed", "reason" to reason)
    }

    override fun otpRequestFinished(
        attemptId: String,
        durationMillis: Long,
        result: String,
        error: AppError?,
        cooldown: OtpCooldown?,
        online: Boolean?,
    ) {
        record(
            "otp_request_finished",
            "attempt" to attemptId,
            "durationMs" to durationMillis,
            "result" to result,
            "status" to error?.httpStatus,
            "serverCode" to error?.serverCode,
            "code" to error?.code,
            "requestId" to error?.requestId,
            "scope" to cooldown?.scope,
            "retryAfter" to cooldown?.remainingSeconds,
            "retryable" to error?.retryable,
            "online" to online,
        )
    }

    override fun otpVerificationFinished(success: Boolean, durationMillis: Long, error: AppError?) {
        record(
            "otp_verification_finished",
            "success" to success,
            "durationMs" to durationMillis,
            "status" to error?.httpStatus,
            "serverCode" to error?.serverCode,
            "code" to error?.code,
            "requestId" to error?.requestId,
        )
    }

    override fun cooldownRestored(scope: OtpCooldownScope, remainingSeconds: Int) {
        record("otp_cooldown_restored", "scope" to scope, "remaining" to remainingSeconds)
    }

    override fun recent(): List<String> = synchronized(lock) { recentLines.toList() }

    private fun record(event: String, vararg fields: Pair<String, Any?>) {
        val line = buildString {
            append(event)
            fields.forEach { (key, value) ->
                if (value != null) append(' ').append(key).append('=').append(value)
            }
        }
        synchronized(lock) {
            recentLines.addLast(line)
            while (recentLines.size > MAX_LINES) recentLines.removeFirst()
        }
        Log.i(TAG, line)
    }

    private companion object {
        const val TAG = "MakeOutAuth"
        const val MAX_LINES = 20
    }
}
