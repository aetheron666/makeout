package com.makeout.app.feature.auth

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AuthViewModelTest {

    private lateinit var dispatcher: TestDispatcher

    @Before
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class Harness(
        saved: Map<String, Any?> = emptyMap(),
        val time: MutableTimeSource = MutableTimeSource(),
        val store: FakeOtpCooldownStore = FakeOtpCooldownStore(),
        configured: Boolean = true,
    ) {
        val repository = FakeAuthRepository(configured = configured)
        val diagnostics = FakeAuthDiagnostics()
        val google = FakeGoogleAuthLauncher()
        val cooldowns = OtpCooldownManager(store, time)
        val coordinator = OtpRequestCoordinator(
            authRepository = repository,
            cooldowns = cooldowns,
            diagnostics = diagnostics,
            network = NetworkStateProvider { true },
            time = time,
        )
        val handle = SavedStateHandle(saved)
        val viewModel = AuthViewModel(
            authRepository = repository,
            otpCoordinator = coordinator,
            cooldowns = cooldowns,
            diagnostics = diagnostics,
            googleAuth = google,
            savedStateHandle = handle,
        )

        fun cancel() {
            viewModel.viewModelScope.cancel()
        }
    }

    private fun TestScope.send(harness: Harness, email: String = "member@example.com") {
        harness.viewModel.onEmailChange(email)
        harness.viewModel.requestCode()
        runCurrent()
    }

    @Test
    fun `tap sets loading synchronously and a duplicate tap sends nothing`() = runTest(dispatcher) {
        val harness = Harness()
        harness.repository.requestGate = CompletableDeferred()
        harness.viewModel.onEmailChange("member@example.com")

        harness.viewModel.requestCode()

        assertEquals(AuthState.SendingOtp, harness.viewModel.state.value.step)
        assertTrue(harness.viewModel.state.value.loading)

        harness.viewModel.requestCode()
        harness.repository.requestGate?.complete(Unit)
        runCurrent()

        assertEquals(1, harness.repository.requestCalls)
        assertEquals(AuthState.AwaitingOtp, harness.viewModel.state.value.step)
        harness.cancel()
    }

    @Test
    fun `successful send enters OTP state with a 60 second email window`() = runTest(dispatcher) {
        val harness = Harness()

        send(harness)

        val state = harness.viewModel.state.value
        assertEquals(AuthState.AwaitingOtp, state.step)
        assertTrue(state.pendingOtp)
        assertFalse(state.outcomeUnknown)
        assertEquals(60, state.cooldownSeconds)
        assertEquals(OtpCooldownScope.EMAIL, state.cooldownScope)
        assertTrue(state.info.orEmpty().contains("6-digit code"))
        assertTrue(state.info.orEmpty().contains("member@example.com"))

        harness.viewModel.requestCode()
        runCurrent()
        assertEquals(1, harness.repository.requestCalls)
        harness.cancel()
    }

    @Test
    fun `a cooldown for one address does not block another address`() = runTest(dispatcher) {
        val harness = Harness()
        send(harness, "first@example.com")
        runCurrent()

        harness.viewModel.backToEmail()
        runCurrent()
        harness.viewModel.onEmailChange("second@example.com")
        runCurrent()

        assertEquals(0, harness.viewModel.state.value.cooldownSeconds)
        harness.viewModel.requestCode()
        runCurrent()

        assertEquals(2, harness.repository.requestCalls)
        assertEquals(AuthState.AwaitingOtp, harness.viewModel.state.value.step)
        harness.cancel()
    }

    @Test
    fun `project quota becomes a delivery restriction that survives an email change`() = runTest(dispatcher) {
        val harness = Harness()
        harness.repository.requestResult = AppResult.Failure(
            AppError(
                code = AppError.CODE_EMAIL_QUOTA,
                message = "limited",
                retryAfterSeconds = 3_600,
            ),
        )

        send(harness)

        var state = harness.viewModel.state.value
        assertEquals(AuthState.RateLimited, state.step)
        assertEquals(OtpCooldownScope.DELIVERY, state.cooldownScope)
        assertEquals(3_600, state.cooldownSeconds)
        assertTrue(state.error.orEmpty().contains("temporarily limited"))

        harness.viewModel.onEmailChange("other@example.com")
        runCurrent()
        state = harness.viewModel.state.value
        assertEquals(AuthState.EmailEntry, state.step)
        assertEquals(OtpCooldownScope.DELIVERY, state.cooldownScope)
        assertEquals(3_600, state.cooldownSeconds)

        harness.viewModel.requestCode()
        runCurrent()
        assertEquals(1, harness.repository.requestCalls)
        harness.cancel()
    }

    @Test
    fun `network limit uses the network scope and blocks globally`() = runTest(dispatcher) {
        val harness = Harness()
        harness.repository.requestResult = AppResult.Failure(
            AppError(
                code = AppError.CODE_IP_RATE_LIMITED,
                message = "slow down",
                retryAfterSeconds = 120,
            ),
        )

        send(harness)

        val state = harness.viewModel.state.value
        assertEquals(AuthState.RateLimited, state.step)
        assertEquals(OtpCooldownScope.NETWORK, state.cooldownScope)
        assertEquals(120, state.cooldownSeconds)
        assertTrue(state.error.orEmpty().contains("network"))
        harness.cancel()
    }

    @Test
    fun `timeout keeps the OTP screen in an uncertain state`() = runTest(dispatcher) {
        val harness = Harness()
        harness.repository.requestResult = AppResult.Failure(AppError.timeout())

        send(harness)

        val state = harness.viewModel.state.value
        assertEquals(AuthState.NetworkError, state.step)
        assertTrue(state.pendingOtp)
        assertTrue(state.outcomeUnknown)
        assertEquals(OtpCooldownScope.EMAIL, state.cooldownScope)
        assertEquals(60, state.cooldownSeconds)
        assertTrue(state.error.orEmpty().contains("couldn't confirm"))
        assertEquals(true, harness.handle.get<Boolean>("auth_pending_otp"))
        assertEquals("member@example.com", harness.handle.get<String>("auth_pending_email"))
        harness.cancel()
    }

    @Test
    fun `a pending flag without an address cannot produce an empty OTP screen`() = runTest(dispatcher) {
        val harness = Harness(
            saved = mapOf(
                "auth_pending_otp" to true,
                "auth_pending_step" to "AwaitingOtp",
            ),
        )

        runCurrent()

        val state = harness.viewModel.state.value
        assertEquals(AuthState.EmailEntry, state.step)
        assertFalse(state.pendingOtp)
        assertEquals("", state.email)
        assertEquals(0, harness.repository.requestCalls)
        harness.cancel()
    }

    @Test
    fun `invalid address is rejected locally without a request`() = runTest(dispatcher) {
        val harness = Harness()

        harness.viewModel.onEmailChange("not-an-email")
        harness.viewModel.requestCode()
        runCurrent()

        assertEquals(AuthState.EmailEntry, harness.viewModel.state.value.step)
        assertEquals("Enter a valid email address.", harness.viewModel.state.value.error)
        assertEquals(0, harness.repository.requestCalls)
        harness.cancel()
    }

    @Test
    fun `missing backend fails before the network`() = runTest(dispatcher) {
        val harness = Harness(configured = false)
        assertFalse(harness.viewModel.state.value.backendConfigured)

        harness.viewModel.onEmailChange("member@example.com")
        harness.viewModel.requestCode()
        runCurrent()

        assertEquals(AuthState.AuthenticationError, harness.viewModel.state.value.step)
        assertTrue(harness.viewModel.state.value.error.orEmpty().contains("no backend configured"))
        assertEquals(0, harness.repository.requestCalls)
        harness.cancel()
    }

    @Test
    fun `completing the code verifies once and authenticates`() = runTest(dispatcher) {
        val harness = Harness()
        send(harness)
        harness.repository.verifyResult = AppResult.Success(Unit)

        harness.viewModel.onCodeChange("123456")
        assertEquals(AuthState.VerifyingOtp, harness.viewModel.state.value.step)

        runCurrent()

        val state = harness.viewModel.state.value
        assertEquals(AuthState.Authenticated, state.step)
        assertTrue(state.verified)
        assertEquals(listOf("123456"), harness.repository.verifiedCodes)
        assertNull(harness.handle.get<String>("auth_pending_email"))
        assertNull(harness.handle.get<String>("auth_pending_step"))
        harness.cancel()
    }

    @Test
    fun `wrong code keeps the OTP screen and allows a retry`() = runTest(dispatcher) {
        val harness = Harness()
        send(harness)
        harness.repository.verifyResult = AppResult.Failure(
            AppError(AppError.CODE_OTP_INVALID, "raw GoTrue text"),
        )

        harness.viewModel.onCodeChange("123456")
        runCurrent()

        val state = harness.viewModel.state.value
        assertEquals(AuthState.AwaitingOtp, state.step)
        assertTrue(state.pendingOtp)
        assertEquals("The code you entered is incorrect.", state.error)
        assertEquals(0, state.verifyCooldownSeconds)
        harness.cancel()
    }

    @Test
    fun `verification rate limit starts its own cooldown`() = runTest(dispatcher) {
        val harness = Harness()
        send(harness)
        harness.repository.verifyResult = AppResult.Failure(
            AppError(
                code = AppError.CODE_VERIFY_RATE_LIMITED,
                message = "slow down",
                retryAfterSeconds = 60,
            ),
        )

        harness.viewModel.onCodeChange("123456")
        runCurrent()

        val state = harness.viewModel.state.value
        assertEquals(AuthState.AwaitingOtp, state.step)
        assertEquals(60, state.verifyCooldownSeconds)
        assertTrue(state.error.orEmpty().contains("Too many code attempts"))
        assertFalse(state.canVerify)
        harness.cancel()
    }

    @Test
    fun `verification timeout is reported as a network uncertainty`() = runTest(dispatcher) {
        val harness = Harness()
        send(harness)
        harness.repository.verifyResult = AppResult.Failure(AppError.timeout())

        harness.viewModel.onCodeChange("123456")
        runCurrent()

        val state = harness.viewModel.state.value
        assertEquals(AuthState.NetworkError, state.step)
        assertTrue(state.pendingOtp)
        assertTrue(state.error.orEmpty().contains("couldn't confirm"))
        harness.cancel()
    }

    @Test
    fun `process recreation restores the OTP screen without sending`() = runTest(dispatcher) {
        val harness = Harness(
            saved = mapOf(
                "auth_pending_email" to "member@example.com",
                "auth_pending_otp" to true,
            ),
        )

        runCurrent()

        val state = harness.viewModel.state.value
        assertEquals(AuthState.AwaitingOtp, state.step)
        assertEquals("member@example.com", state.email)
        assertTrue(state.pendingOtp)
        assertTrue(state.info.orEmpty().contains("expires in 10 minutes"))
        assertEquals(0, harness.repository.requestCalls)
        harness.cancel()
    }

    @Test
    fun `persisted cooldown survives recreation and expires on resume`() = runTest(dispatcher) {
        val time = MutableTimeSource()
        val store = FakeOtpCooldownStore()
        val first = Harness(time = time, store = store)
        send(first)
        first.cancel()

        time.now += 20_000
        val second = Harness(
            saved = mapOf(
                "auth_pending_email" to "member@example.com",
                "auth_pending_otp" to true,
            ),
            time = time,
            store = store,
        )
        runCurrent()

        assertEquals(40, second.viewModel.state.value.cooldownSeconds)
        assertEquals(OtpCooldownScope.EMAIL, second.viewModel.state.value.cooldownScope)

        time.now += 60_000
        second.viewModel.refreshCooldownNow()
        runCurrent()

        assertEquals(0, second.viewModel.state.value.cooldownSeconds)
        assertEquals(AuthState.AwaitingOtp, second.viewModel.state.value.step)
        second.cancel()
    }

    @Test
    fun `an in-flight send restored after process death is treated as uncertain`() = runTest(dispatcher) {
        val time = MutableTimeSource(now = 1_000_000L)
        val harness = Harness(
            saved = mapOf(
                "auth_pending_email" to "member@example.com",
                "auth_in_flight_since" to 960_000L,
            ),
            time = time,
        )

        runCurrent()

        val state = harness.viewModel.state.value
        assertEquals(AuthState.NetworkError, state.step)
        assertTrue(state.pendingOtp)
        assertTrue(state.outcomeUnknown)
        assertEquals(20, state.cooldownSeconds)
        assertEquals(OtpCooldownScope.EMAIL, state.cooldownScope)
        assertEquals("AwaitingOtp", harness.handle.get<String>("auth_pending_step"))
        assertEquals(0, harness.repository.requestCalls)
        harness.cancel()
    }

    @Test
    fun `google success follows the same authenticated state`() = runTest(dispatcher) {
        val harness = Harness()
        harness.google.result = GoogleSignInResult.Success("id-token", "nonce")

        harness.viewModel.signInWithGoogle()
        assertEquals(AuthState.SendingOtp, harness.viewModel.state.value.step)

        runCurrent()

        assertEquals(AuthState.Authenticated, harness.viewModel.state.value.step)
        assertTrue(harness.viewModel.state.value.verified)
        assertEquals(1, harness.google.calls)
        assertEquals(1, harness.repository.googleCalls)
        harness.cancel()
    }

    @Test
    fun `google cancellation returns to email entry without an error`() = runTest(dispatcher) {
        val harness = Harness()
        harness.google.result = GoogleSignInResult.Cancelled

        harness.viewModel.signInWithGoogle()
        runCurrent()

        assertEquals(AuthState.EmailEntry, harness.viewModel.state.value.step)
        assertNull(harness.viewModel.state.value.error)
        harness.cancel()
    }

    @Test
    fun `google not configured explains the missing client id`() = runTest(dispatcher) {
        val harness = Harness()
        harness.google.result = GoogleSignInResult.NotConfigured

        harness.viewModel.signInWithGoogle()
        runCurrent()

        assertEquals(AuthState.EmailEntry, harness.viewModel.state.value.step)
        assertTrue(harness.viewModel.state.value.error.orEmpty().contains("OAuth web client id"))
        harness.cancel()
    }
}
