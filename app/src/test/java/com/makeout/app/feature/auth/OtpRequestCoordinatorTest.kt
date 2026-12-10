package com.makeout.app.feature.auth

import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OtpRequestCoordinatorTest {

    private val repository = FakeAuthRepository()
    private val store = FakeOtpCooldownStore()
    private val time = MutableTimeSource()
    private val cooldowns = OtpCooldownManager(store, time)
    private val diagnostics = FakeAuthDiagnostics()
    private val coordinator = OtpRequestCoordinator(
        authRepository = repository,
        cooldowns = cooldowns,
        diagnostics = diagnostics,
        network = NetworkStateProvider { true },
        time = time,
    )

    @Test
    fun `one request sends once and starts the per-email window`() = runTest {
        val outcome = coordinator.request("Member@Example.com")

        assertTrue(outcome is OtpRequestOutcome.Sent)
        assertEquals(1, repository.requestCalls)
        assertEquals(listOf("Member@Example.com"), repository.requestedEmails)
        assertEquals(OtpCooldownScope.EMAIL, cooldowns.checkRequest("member@example.com")?.scope)
        assertTrue(diagnostics.events.any { it.startsWith("finished:sent") })
    }

    @Test
    fun `a second tap inside the window is blocked before the network`() = runTest {
        coordinator.request("member@example.com")
        val second = coordinator.request("member@example.com")

        assertTrue(second is OtpRequestOutcome.Blocked)
        assertEquals(OtpCooldownScope.EMAIL, (second as OtpRequestOutcome.Blocked).cooldown.scope)
        assertEquals(1, repository.requestCalls)
    }

    @Test
    fun `a per-email window does not block another address`() = runTest {
        coordinator.request("first@example.com")
        val other = coordinator.request("second@example.com")

        assertTrue(other is OtpRequestOutcome.Sent)
        assertEquals(2, repository.requestCalls)
    }

    @Test
    fun `project delivery quota blocks every address`() = runTest {
        repository.requestResult = AppResult.Failure(
            AppError(
                code = AppError.CODE_EMAIL_QUOTA,
                message = "limited",
                retryAfterSeconds = 3_600,
            ),
        )

        val first = coordinator.request("first@example.com")
        val second = coordinator.request("second@example.com")

        assertTrue(first is OtpRequestOutcome.Rejected)
        assertTrue(second is OtpRequestOutcome.Blocked)
        assertEquals(OtpCooldownScope.DELIVERY, (second as OtpRequestOutcome.Blocked).cooldown.scope)
        assertEquals(1, repository.requestCalls)
    }

    @Test
    fun `ip limit blocks every address without retrying`() = runTest {
        repository.requestResult = AppResult.Failure(
            AppError(
                code = AppError.CODE_IP_RATE_LIMITED,
                message = "slow down",
                retryAfterSeconds = 120,
            ),
        )

        coordinator.request("first@example.com")
        val second = coordinator.request("second@example.com")

        assertEquals(1, repository.requestCalls)
        assertTrue(second is OtpRequestOutcome.Blocked)
        assertEquals(OtpCooldownScope.NETWORK, (second as OtpRequestOutcome.Blocked).cooldown.scope)
    }

    @Test
    fun `timeout is uncertain and is not transparently retried`() = runTest {
        repository.requestResult = AppResult.Failure(AppError.timeout())

        val outcome = coordinator.request("member@example.com")

        assertTrue(outcome is OtpRequestOutcome.Uncertain)
        assertEquals(1, repository.requestCalls)
        assertEquals(OtpCooldownScope.EMAIL, cooldowns.checkRequest("member@example.com")?.scope)
    }

    @Test
    fun `invalid email is rejected without a cooldown and without retry`() = runTest {
        repository.requestResult = AppResult.Failure(AppError.invalidEmail())

        val outcome = coordinator.request("member@example.com")

        assertTrue(outcome is OtpRequestOutcome.Rejected)
        assertEquals(1, repository.requestCalls)
        assertNull(cooldowns.checkRequest("member@example.com"))
    }

    @Test
    fun `overlapping requests are collapsed by single-flight`() = runTest {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        repository.requestStarted = started
        repository.requestGate = gate

        val first = async { coordinator.request("member@example.com") }
        started.await()

        val second = coordinator.request("member@example.com")
        assertEquals(OtpRequestOutcome.InFlight, second)
        assertTrue(diagnostics.events.contains("suppressed:in_flight"))

        gate.complete(Unit)
        assertTrue(first.await() is OtpRequestOutcome.Sent)
        assertEquals(1, repository.requestCalls)
    }
}
