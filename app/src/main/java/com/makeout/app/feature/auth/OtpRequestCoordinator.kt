package com.makeout.app.feature.auth

import com.makeout.app.core.common.AppResult
import com.makeout.app.domain.repository.AuthRepository
import kotlinx.coroutines.sync.Mutex
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

sealed interface OtpRequestOutcome {
    data class Sent(val attemptId: String, val durationMillis: Long) : OtpRequestOutcome
    data class Blocked(val cooldown: OtpCooldown) : OtpRequestOutcome
    data class Rejected(val attemptId: String, val issue: AuthIssue) : OtpRequestOutcome
    data class Uncertain(val attemptId: String, val issue: AuthIssue) : OtpRequestOutcome
    data object InFlight : OtpRequestOutcome
}

/**
 * The single flight controller for email OTP requests.
 *
 * - `tryLock` means overlapping callers (double tap, duplicate navigation
 *   event, stale ViewModel) cannot both reach Supabase.
 * - The cooldown check and the request are inside the same critical section, so
 *   a success cannot be followed by a second request from a racing caller.
 * - There is deliberately no retry loop. A rejected or timed-out request is
 *   returned to the caller, which decides when a user-initiated retry is safe.
 */
@Singleton
class OtpRequestCoordinator @Inject constructor(
    private val authRepository: AuthRepository,
    private val cooldowns: OtpCooldownManager,
    private val diagnostics: AuthDiagnostics,
    private val network: NetworkStateProvider,
    private val time: TimeSource,
) {

    private val singleFlight = Mutex()

    suspend fun request(email: String): OtpRequestOutcome {
        if (!singleFlight.tryLock()) {
            diagnostics.otpRequestSuppressed("in_flight")
            return OtpRequestOutcome.InFlight
        }
        try {
            cooldowns.checkRequest(email)?.let { cooldown ->
                diagnostics.otpRequestSuppressed("cooldown_${cooldown.scope.name.lowercase()}")
                return OtpRequestOutcome.Blocked(cooldown)
            }

            val attemptId = UUID.randomUUID().toString()
            val startedAt = time.nowMillis()
            val online = network.isOnline()
            diagnostics.otpRequestStarted(
                attemptId = attemptId,
                emailFingerprint = cooldowns.fingerprint(email),
                online = online,
            )

            val result = authRepository.requestEmailOtp(EmailNormalizer.apiValue(email))
            val duration = (time.nowMillis() - startedAt).coerceAtLeast(0L)

            return when (result) {
                is AppResult.Success -> {
                    cooldowns.recordSuccess(email)
                    val cooldown = cooldowns.checkRequest(email)
                    diagnostics.otpRequestFinished(
                        attemptId = attemptId,
                        durationMillis = duration,
                        result = "sent",
                        error = null,
                        cooldown = cooldown,
                        online = online,
                    )
                    OtpRequestOutcome.Sent(attemptId, duration)
                }

                is AppResult.Failure -> {
                    val issue = AuthErrorMapper.map(result.error)
                    cooldowns.recordIssue(email, issue)
                    val cooldown = cooldowns.checkRequest(email)
                    diagnostics.otpRequestFinished(
                        attemptId = attemptId,
                        durationMillis = duration,
                        result = if (issue.outcomeUnknown) "uncertain" else "rejected",
                        error = result.error,
                        cooldown = cooldown,
                        online = online,
                    )
                    if (issue.outcomeUnknown) {
                        OtpRequestOutcome.Uncertain(attemptId, issue)
                    } else {
                        OtpRequestOutcome.Rejected(attemptId, issue)
                    }
                }
            }
        } finally {
            singleFlight.unlock()
        }
    }
}
