package com.makeout.app.feature.auth

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult
import com.makeout.app.domain.repository.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Explicit authentication states.
 *
 * The whole flow is driven by this single enum, so the back stack, the OTP
 * screen and the app shell can never disagree about where the member is.
 */
enum class AuthState {
    Unauthenticated,
    EmailEntry,
    SendingOtp,
    AwaitingOtp,
    VerifyingOtp,
    RateLimited,
    NetworkError,
    Authenticated,
    NeedsOnboarding,
    AuthenticationError,
}

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val otpCoordinator: OtpRequestCoordinator,
    private val cooldowns: OtpCooldownManager,
    private val diagnostics: AuthDiagnostics,
    private val googleAuth: GoogleAuthLauncher,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    data class UiState(
        val step: AuthState = AuthState.EmailEntry,
        val email: String = "",
        val code: String = "",
        val error: String? = null,
        val info: String? = null,
        val cooldownSeconds: Int = 0,
        val cooldownScope: OtpCooldownScope? = null,
        val verifyCooldownSeconds: Int = 0,
        val pendingOtp: Boolean = false,
        val outcomeUnknown: Boolean = false,
        val backendConfigured: Boolean = true,
        val verified: Boolean = false,
        /** Separate from [loading] so the Google button spins on its own. */
        val googleLoading: Boolean = false,
    ) {
        val emailValid: Boolean
            get() = EmailNormalizer.isValid(email)

        val loading: Boolean
            get() = step == AuthState.SendingOtp || step == AuthState.VerifyingOtp

        /** A code was (or may have been) delivered; keep the code-entry context. */
        val onOtpStep: Boolean
            get() = pendingOtp || step == AuthState.AwaitingOtp || step == AuthState.VerifyingOtp

        val canSendCode: Boolean
            get() = !loading && emailValid && cooldownSeconds == 0

        val canVerify: Boolean
            get() = !loading && pendingOtp && code.length == OTP_LENGTH && verifyCooldownSeconds == 0

        val cooldownMessage: String?
            get() = CooldownFormatter.describe(cooldownScope, cooldownSeconds)

        val verifyCooldownMessage: String?
            get() = if (verifyCooldownSeconds > 0) {
                "Too many code attempts. Try again in ${CooldownFormatter.human(verifyCooldownSeconds)}."
            } else {
                null
            }
    }

    private val savedEmail = savedStateHandle.get<String>(KEY_EMAIL).orEmpty()
    private val savedStep = savedStateHandle.get<String>(KEY_STEP)
    private val savedPending = (
        savedStateHandle.get<Boolean>(KEY_PENDING_OTP)
            ?: (savedStep == AuthState.AwaitingOtp.name && savedEmail.isNotBlank())
        ) && savedEmail.isNotBlank()
    private val savedOutcomeUnknown = savedStateHandle.get<Boolean>(KEY_OUTCOME_UNKNOWN) ?: false
    private val savedInFlightAt = savedStateHandle.get<Long>(KEY_IN_FLIGHT) ?: 0L

    private val _state = MutableStateFlow(
        UiState(
            backendConfigured = authRepository.isBackendConfigured(),
            email = savedEmail,
            step = if (savedPending) AuthState.AwaitingOtp else AuthState.EmailEntry,
            pendingOtp = savedPending,
            outcomeUnknown = savedOutcomeUnknown,
            info = if (savedPending && !savedOutcomeUnknown) {
                "We sent a $OTP_LENGTH-digit code to $savedEmail. It expires in 10 minutes."
            } else {
                null
            },
            error = if (savedOutcomeUnknown) {
                "We couldn't confirm delivery. Please wait before retrying."
            } else {
                null
            },
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val handle = savedStateHandle
    private var cooldownJob: Job? = null

    init {
        if (savedInFlightAt > 0L) {
            viewModelScope.launch {
                val age = cooldowns.nowMillis() - savedInFlightAt
                if (savedEmail.isNotBlank() && age in 0..IN_FLIGHT_UNCERTAIN_WINDOW_MS) {
                    // The process died after the request left the device. The
                    // server may have sent a code; keep the OTP context and the
                    // 60-second server window instead of silently re-sending.
                    cooldowns.recordRestoredUncertain(savedEmail, savedInFlightAt)
                    handle[KEY_STEP] = AuthState.AwaitingOtp.name
                    handle[KEY_PENDING_OTP] = true
                    handle[KEY_OUTCOME_UNKNOWN] = true
                    _state.update {
                        it.copy(
                            step = AuthState.NetworkError,
                            pendingOtp = true,
                            outcomeUnknown = true,
                            error = "We couldn't confirm delivery. Please wait before retrying.",
                            info = "If the code arrives, enter it below.",
                        )
                    }
                }
                handle[KEY_IN_FLIGHT] = null
                startCooldownTicker()
            }
        } else {
            startCooldownTicker()
        }
    }

    fun onEmailChange(value: String) {
        if (_state.value.loading) return
        val trimmed = value.trim()
        if (trimmed == _state.value.email) return
        _state.update {
            it.copy(
                email = trimmed,
                error = null,
                info = if (it.pendingOtp) it.info else null,
                step = when {
                    it.onOtpStep -> it.step
                    it.step == AuthState.RateLimited ||
                        it.step == AuthState.NetworkError ||
                        it.step == AuthState.AuthenticationError -> AuthState.EmailEntry
                    else -> it.step
                },
                // Never show the previous address's timer while the new value
                // is being typed; the ticker re-reads the per-email record.
                cooldownSeconds = 0,
                cooldownScope = null,
            )
        }
        startCooldownTicker()
    }

    fun onCodeChange(raw: String) {
        val digits = raw.filter(Char::isDigit).take(OTP_LENGTH)
        val wasComplete = _state.value.code.length == OTP_LENGTH
        _state.update { it.copy(code = digits, error = null) }
        // Auto-submit once the full code is present (paste included), but never
        // re-fire for a code that already auto-submitted.
        if (digits.length == OTP_LENGTH && !wasComplete && !_state.value.loading) verifyCode()
    }

    /** Clears the field without leaving the OTP screen. */
    fun clearCode() = _state.update { it.copy(code = "", error = null) }

    /**
     * Explicit user action only. No composable side effect calls this method.
     */
    fun requestCode() {
        val current = _state.value
        if (current.loading) return
        if (!current.emailValid) {
            _state.update {
                it.copy(step = AuthState.EmailEntry, error = "Enter a valid email address.")
            }
            return
        }
        if (current.cooldownSeconds > 0) return
        if (!current.backendConfigured) {
            _state.update {
                it.copy(
                    step = AuthState.AuthenticationError,
                    error = AuthErrorMapper.map(AppError.notConfigured()).message,
                )
            }
            return
        }

        val email = current.email

        // Set the loading state synchronously. A second tap in the same frame
        // sees `loading == true` even before Compose recomposes the button.
        _state.update { it.copy(step = AuthState.SendingOtp, error = null) }
        handle[KEY_IN_FLIGHT] = cooldowns.nowMillis()

        viewModelScope.launch {
            try {
                when (val outcome = otpCoordinator.request(email)) {
                    is OtpRequestOutcome.Sent -> onOtpSent(email, outcome)
                    is OtpRequestOutcome.Blocked -> onOtpBlocked(outcome)
                    is OtpRequestOutcome.Rejected -> onOtpRejected(outcome)
                    is OtpRequestOutcome.Uncertain -> onOtpUncertain(email, outcome)
                    OtpRequestOutcome.InFlight -> {
                        _state.update {
                            it.copy(
                                step = if (it.pendingOtp) AuthState.AwaitingOtp else AuthState.EmailEntry,
                                error = "A request is already in progress. Please wait.",
                            )
                        }
                    }
                }
            } finally {
                handle[KEY_IN_FLIGHT] = null
                startCooldownTicker()
            }
        }
    }

    fun verifyCode() {
        val current = _state.value
        if (current.loading) return
        if (!current.pendingOtp) {
            _state.update {
                it.copy(step = AuthState.EmailEntry, error = "Request a code first.")
            }
            return
        }
        if (current.code.length != OTP_LENGTH) {
            _state.update { it.copy(error = "Enter the $OTP_LENGTH-digit code.") }
            return
        }
        if (current.verifyCooldownSeconds > 0) return
        if (!current.backendConfigured) {
            _state.update {
                it.copy(
                    step = AuthState.AuthenticationError,
                    error = AuthErrorMapper.map(AppError.notConfigured()).message,
                )
            }
            return
        }

        val email = current.email
        val code = current.code
        _state.update { it.copy(step = AuthState.VerifyingOtp, error = null) }

        viewModelScope.launch {
            val startedAt = cooldowns.nowMillis()
            when (val result = authRepository.verifyEmailOtp(email, code)) {
                is AppResult.Success -> {
                    diagnostics.otpVerificationFinished(
                        success = true,
                        durationMillis = (cooldowns.nowMillis() - startedAt).coerceAtLeast(0L),
                        error = null,
                    )
                    handle[KEY_EMAIL] = null
                    handle[KEY_STEP] = null
                    handle[KEY_PENDING_OTP] = false
                    handle[KEY_OUTCOME_UNKNOWN] = false
                    handle[KEY_IN_FLIGHT] = null
                    _state.update {
                        it.copy(
                            step = AuthState.Authenticated,
                            info = null,
                            error = null,
                            verified = true,
                        )
                    }
                }

                is AppResult.Failure -> {
                    val issue = AuthErrorMapper.map(result.error)
                    if (issue.scope == OtpCooldownScope.VERIFY) {
                        cooldowns.recordIssue(email, issue)
                    }
                    diagnostics.otpVerificationFinished(
                        success = false,
                        durationMillis = (cooldowns.nowMillis() - startedAt).coerceAtLeast(0L),
                        error = result.error,
                    )
                    val seconds = issue.retryAfterSeconds?.toInt()?.coerceAtLeast(0) ?: 0
                    val message = if (
                        issue.code == AppError.CODE_NETWORK || issue.code == AppError.CODE_TIMEOUT
                    ) {
                        listOfNotNull(
                            issue.message,
                            CooldownFormatter.describe(issue.scope, seconds),
                        ).joinToString(" ")
                    } else if (issue.scope != null && seconds > 0) {
                        CooldownFormatter.describe(issue.scope, seconds) ?: issue.message
                    } else {
                        issue.message
                    }
                    _state.update {
                        it.copy(
                            step = if (
                                issue.code == AppError.CODE_NETWORK ||
                                issue.code == AppError.CODE_TIMEOUT
                            ) {
                                AuthState.NetworkError
                            } else {
                                AuthState.AwaitingOtp
                            },
                            pendingOtp = true,
                            error = message,
                            verifyCooldownSeconds = if (issue.scope == OtpCooldownScope.VERIFY) {
                                seconds
                            } else {
                                it.verifyCooldownSeconds
                            },
                        )
                    }
                    startCooldownTicker()
                }
            }
        }
    }

    /** Explicit "I typed the wrong address" action. */
    fun backToEmail() {
        handle[KEY_STEP] = null
        handle[KEY_PENDING_OTP] = false
        handle[KEY_OUTCOME_UNKNOWN] = false
        handle[KEY_IN_FLIGHT] = null
        _state.update {
            it.copy(
                step = AuthState.EmailEntry,
                code = "",
                error = null,
                info = null,
                pendingOtp = false,
                outcomeUnknown = false,
                cooldownSeconds = 0,
                cooldownScope = null,
            )
        }
        startCooldownTicker()
    }

    fun signInWithGoogle() {
        if (_state.value.loading) return
        // Same synchronous guard as requestCode: a second tap in the same frame
        // must not start a second Credential Manager flow.
        _state.update { it.copy(step = AuthState.SendingOtp, error = null, googleLoading = true) }
        viewModelScope.launch {
            try {
            when (val google = googleAuth.signIn()) {
                is GoogleSignInResult.Success -> {
                    when (val result = authRepository.signInWithGoogle(google.idToken, google.nonce)) {
                        is AppResult.Success -> _state.update {
                            it.copy(step = AuthState.Authenticated, verified = true)
                        }
                        is AppResult.Failure -> _state.update {
                            it.copy(
                                step = AuthState.EmailEntry,
                                error = AuthErrorMapper.map(result.error).message,
                            )
                        }
                    }
                }
                GoogleSignInResult.Cancelled -> _state.update { it.copy(step = AuthState.EmailEntry) }
                GoogleSignInResult.NotConfigured -> _state.update {
                    it.copy(
                        step = AuthState.EmailEntry,
                        error = "Google sign-in needs an OAuth web client id (makeout.googleWebClientId).",
                    )
                }
                GoogleSignInResult.NoAccounts -> _state.update {
                    it.copy(
                        step = AuthState.EmailEntry,
                        error = "No Google account found on this device. Use email instead.",
                    )
                }
                is GoogleSignInResult.Failed -> _state.update {
                    it.copy(step = AuthState.EmailEntry, error = google.message)
                }
            }
            } finally {
                _state.update { it.copy(googleLoading = false) }
            }
        }
    }

    fun clearError() = _state.update {
        it.copy(
            error = null,
            step = when {
                it.pendingOtp -> AuthState.AwaitingOtp
                it.step == AuthState.NetworkError ||
                    it.step == AuthState.AuthenticationError -> AuthState.EmailEntry
                else -> it.step
            },
        )
    }

    /** Called on screen resume: recalculate from persisted absolute timestamps. */
    fun refreshCooldownNow() = startCooldownTicker()

    private fun onOtpSent(email: String, outcome: OtpRequestOutcome.Sent) {
        handle[KEY_EMAIL] = email
        handle[KEY_STEP] = AuthState.AwaitingOtp.name
        handle[KEY_PENDING_OTP] = true
        handle[KEY_OUTCOME_UNKNOWN] = false
        _state.update {
            it.copy(
                step = AuthState.AwaitingOtp,
                pendingOtp = true,
                outcomeUnknown = false,
                code = "",
                error = null,
                info = "We sent a $OTP_LENGTH-digit code to $email. It expires in 10 minutes.",
            )
        }
    }

    private fun onOtpBlocked(outcome: OtpRequestOutcome.Blocked) {
        val cooldown = outcome.cooldown
        val seconds = cooldown.remainingSeconds
        val message = CooldownFormatter.describe(cooldown.scope, seconds)
            ?: "Please wait before retrying."
        _state.update {
            it.copy(
                step = if (it.pendingOtp) AuthState.AwaitingOtp else AuthState.RateLimited,
                error = message,
                cooldownSeconds = seconds,
                cooldownScope = cooldown.scope,
            )
        }
    }

    private fun onOtpRejected(outcome: OtpRequestOutcome.Rejected) {
        val issue = outcome.issue
        val seconds = issue.retryAfterSeconds?.toInt()?.coerceAtLeast(0) ?: 0
        val message = when {
            issue.code == AppError.CODE_NETWORK || issue.code == AppError.CODE_TIMEOUT ->
                listOfNotNull(issue.message, CooldownFormatter.describe(issue.scope, seconds))
                    .joinToString(" ")
            issue.scope != null && seconds > 0 ->
                CooldownFormatter.describe(issue.scope, seconds) ?: issue.message
            else -> issue.message
        }
        val step = when {
            _state.value.pendingOtp -> AuthState.AwaitingOtp
            issue.code == AppError.CODE_NETWORK -> AuthState.NetworkError
            issue.code == AppError.CODE_INVALID_EMAIL ||
                issue.code == AppError.CODE_VALIDATION -> AuthState.EmailEntry
            issue.scope != null -> AuthState.RateLimited
            else -> AuthState.AuthenticationError
        }
        _state.update {
            it.copy(
                step = step,
                error = message,
                // A retry window without a scope would disable the button with
                // no explanation; only scoped limits may gate the next send.
                cooldownSeconds = if (issue.scope != null) seconds else 0,
                cooldownScope = issue.scope,
            )
        }
    }

    private fun onOtpUncertain(email: String, outcome: OtpRequestOutcome.Uncertain) {
        val issue = outcome.issue
        val seconds = issue.retryAfterSeconds?.toInt()?.coerceAtLeast(0) ?: 60
        handle[KEY_EMAIL] = email
        handle[KEY_STEP] = AuthState.AwaitingOtp.name
        handle[KEY_PENDING_OTP] = true
        handle[KEY_OUTCOME_UNKNOWN] = true
        _state.update {
            it.copy(
                step = AuthState.NetworkError,
                pendingOtp = true,
                outcomeUnknown = true,
                error = issue.message,
                info = "If the code arrives, enter it below.",
                cooldownSeconds = seconds,
                cooldownScope = issue.scope,
            )
        }
    }

    /**
     * Recomputes both request and verification cooldowns from persisted expiry
     * timestamps. Runs only while a cooldown is active, and stops when both are
     * clear so a backgrounded auth screen does not tick forever.
     */
    private fun startCooldownTicker() {
        cooldownJob?.cancel()
        cooldownJob = viewModelScope.launch {
            while (isActive) {
                val email = _state.value.email
                val requestCooldown = if (EmailNormalizer.isValid(email)) {
                    cooldowns.checkRequest(email)
                } else {
                    null
                }
                val verifyCooldown = cooldowns.verifyRemaining()
                val requestSeconds = requestCooldown?.remainingSeconds ?: 0
                val verifySeconds = verifyCooldown?.remainingSeconds ?: 0

                _state.update { previous ->
                    val next = previous.copy(
                        cooldownSeconds = requestSeconds,
                        cooldownScope = requestCooldown?.scope,
                        verifyCooldownSeconds = verifySeconds,
                    )
                    when {
                        requestSeconds == 0 &&
                            verifySeconds == 0 &&
                            previous.step == AuthState.RateLimited ->
                            next.copy(step = AuthState.EmailEntry, error = null)
                        requestSeconds == 0 && previous.cooldownScope != null ->
                            next.copy(error = null)
                        else -> next
                    }
                }

                if (requestSeconds == 0 && verifySeconds == 0) break
                delay(500)
            }
        }
    }

    private companion object {
        const val OTP_LENGTH = 6
        const val KEY_EMAIL = "auth_pending_email"
        const val KEY_STEP = "auth_pending_step"
        const val KEY_PENDING_OTP = "auth_pending_otp"
        const val KEY_OUTCOME_UNKNOWN = "auth_outcome_unknown"
        const val KEY_IN_FLIGHT = "auth_in_flight_since"
        const val IN_FLIGHT_UNCERTAIN_WINDOW_MS = 120_000L
    }
}
