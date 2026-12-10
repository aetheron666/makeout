package com.makeout.app.feature.profile

import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult
import com.makeout.app.feature.auth.FakeAuthRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The states the member sees when signing out: confirmation, in-flight, failure
 * and the local-only escape hatch.
 */
class SignOutControllerTest {

    private fun controller(result: AppResult<Unit> = AppResult.Success(Unit)): Pair<SignOutController, FakeAuthRepository> {
        val repository = FakeAuthRepository().apply { signOutResult = result }
        return SignOutController(repository) to repository
    }

    @Test
    fun `sign out asks for confirmation before touching the session`() = runTest {
        val (controller, repository) = controller()

        val next = controller.request()

        assertTrue(next.dialogVisible)
        assertFalse(next.signingOut)
        assertEquals(0, repository.signOutCalls)
    }

    @Test
    fun `cancel closes the dialog and keeps the member signed in`() = runTest {
        val (controller, repository) = controller()

        val next = controller.cancel(SignOutUiState(dialogVisible = true))

        assertFalse(next.dialogVisible)
        assertNull(next.error)
        assertEquals(0, repository.signOutCalls)
    }

    @Test
    fun `confirming calls the repository once and dismisses on success`() = runTest {
        val (controller, repository) = controller()

        val next = controller.signOut(SignOutUiState(dialogVisible = true))

        assertEquals(1, repository.signOutCalls)
        assertFalse(next.dialogVisible)
        assertFalse(next.signingOut)
        assertNull(next.error)
    }

    @Test
    fun `a failed sign out keeps the dialog open with the reason and re-enables the action`() = runTest {
        val failure = AppResult.Failure(AppError.network())
        val (controller, repository) = controller(failure)

        val next = controller.signOut(SignOutUiState(dialogVisible = true))

        assertEquals(1, repository.signOutCalls)
        assertTrue(next.dialogVisible)
        assertFalse("the button must be usable again", next.signingOut)
        assertEquals(AppError.network().message, next.error)
    }

    @Test
    fun `a second tap while signing out does not start another request`() = runTest {
        val (controller, repository) = controller()

        val inFlight = SignOutUiState(dialogVisible = true, signingOut = true)
        val next = controller.signOut(inFlight)

        assertEquals(inFlight, next)
        assertEquals(0, repository.signOutCalls)
    }

    @Test
    fun `the local-only escape hatch is forwarded to the repository`() = runTest {
        val (controller, repository) = controller()

        controller.signOut(SignOutUiState(dialogVisible = true), localOnly = true)

        assertEquals(listOf(true), repository.signOutLocalOnly)
    }

    @Test
    fun `the default path revokes the server session`() = runTest {
        val (controller, repository) = controller()

        controller.signOut(SignOutUiState(dialogVisible = true))

        assertEquals(listOf(false), repository.signOutLocalOnly)
    }
}
