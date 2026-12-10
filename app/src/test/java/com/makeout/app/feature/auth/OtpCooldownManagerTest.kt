package com.makeout.app.feature.auth

import com.makeout.app.core.common.AppError
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OtpCooldownManagerTest {

    private val store = FakeOtpCooldownStore()
    private val time = MutableTimeSource()
    private val manager = OtpCooldownManager(store, time)

    @Test
    fun `success starts a per-address cooldown that cannot lock another address`() = runTest {
        manager.recordSuccess("First@Example.com")

        val mine = manager.checkRequest("first@example.com")
        assertEquals(OtpCooldownScope.EMAIL, mine?.scope)
        assertEquals(60, mine?.remainingSeconds)

        assertNull(manager.checkRequest("second@example.com"))
    }

    @Test
    fun `cooldown expires from the persisted absolute timestamp`() = runTest {
        manager.recordSuccess("a@example.com")
        time.now += 59_000

        assertEquals(1, manager.checkRequest("a@example.com")?.remainingSeconds)

        time.now += 1_000
        assertNull(manager.checkRequest("a@example.com"))
    }

    @Test
    fun `project delivery quota is global and wins over a shorter email timer`() = runTest {
        manager.recordSuccess("a@example.com")
        manager.recordIssue(
            "a@example.com",
            AuthIssue(
                code = AppError.CODE_EMAIL_QUOTA,
                message = "limited",
                scope = OtpCooldownScope.DELIVERY,
                retryAfterSeconds = 3_600,
            ),
        )

        val a = manager.checkRequest("a@example.com")
        val b = manager.checkRequest("b@example.com")

        assertEquals(OtpCooldownScope.DELIVERY, a?.scope)
        assertEquals(3_600, a?.remainingSeconds)
        assertEquals(OtpCooldownScope.DELIVERY, b?.scope)
    }

    @Test
    fun `network requests are global while verification has its own bucket`() = runTest {
        manager.recordIssue(
            "a@example.com",
            AuthIssue(
                code = AppError.CODE_IP_RATE_LIMITED,
                message = "slow down",
                scope = OtpCooldownScope.NETWORK,
                retryAfterSeconds = 120,
            ),
        )
        manager.recordIssue(
            "a@example.com",
            AuthIssue(
                code = AppError.CODE_VERIFY_RATE_LIMITED,
                message = "wrong code",
                scope = OtpCooldownScope.VERIFY,
                retryAfterSeconds = 45,
            ),
        )

        assertEquals(OtpCooldownScope.NETWORK, manager.checkRequest("other.example@example.com")?.scope)
        assertEquals(45, manager.verifyRemaining()?.remainingSeconds)

        // The verification bucket expires independently of the request bucket.
        time.now += 45_000
        assertNull(manager.verifyRemaining())
        assertEquals(OtpCooldownScope.NETWORK, manager.checkRequest("other.example@example.com")?.scope)
    }

    @Test
    fun `a later shorter response never shortens an active global limit`() = runTest {
        manager.recordIssue(
            "a@example.com",
            AuthIssue(
                code = AppError.CODE_EMAIL_QUOTA,
                message = "limited",
                scope = OtpCooldownScope.DELIVERY,
                retryAfterSeconds = 3_600,
            ),
        )
        manager.recordIssue(
            "a@example.com",
            AuthIssue(
                code = AppError.CODE_EMAIL_QUOTA,
                message = "limited",
                scope = OtpCooldownScope.DELIVERY,
                retryAfterSeconds = 30,
            ),
        )

        assertEquals(3_600, manager.checkRequest("a@example.com")?.remainingSeconds)
    }

    @Test
    fun `missing retry window falls back to the scope policy`() = runTest {
        manager.recordIssue(
            "a@example.com",
            AuthIssue(
                code = AppError.CODE_EMAIL_QUOTA,
                message = "limited",
                scope = OtpCooldownScope.DELIVERY,
            ),
        )

        assertEquals(
            OtpCooldownPolicy.DELIVERY_SECONDS,
            manager.checkRequest("a@example.com")?.remainingSeconds?.toLong(),
        )
    }

    @Test
    fun `restored in-flight request keeps the server frequency window`() = runTest {
        time.now = 100_000L

        manager.recordRestoredUncertain("a@example.com", startedAtMillis = 50_000L)

        assertEquals(10, manager.checkRequest("a@example.com")?.remainingSeconds)
    }

    @Test
    fun `restored request older than the window does not create a cooldown`() = runTest {
        time.now = 200_000L

        manager.recordRestoredUncertain("a@example.com", startedAtMillis = 50_000L)

        assertNull(manager.checkRequest("a@example.com"))
    }
}
