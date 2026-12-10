package com.makeout.app.feature.profile

import com.makeout.app.core.common.AppResult
import com.makeout.app.domain.repository.AuthRepository

/** The sign-out interaction: confirmation dialog, in-flight state and failure. */
data class SignOutUiState(
    val dialogVisible: Boolean = false,
    val signingOut: Boolean = false,
    val error: String? = null,
)

/**
 * The sign-out state machine, kept free of Android so the states the member
 * actually sees can be unit tested.
 *
 * Rules:
 *  * one request at a time — a second tap while signing out changes nothing;
 *  * a failure keeps the dialog open with the reason and re-enables the action;
 *  * success dismisses the dialog. Navigation is not done here: the root shell
 *    reacts to the stored session disappearing, so there is one navigation path.
 */
class SignOutController(private val authRepository: AuthRepository) {

    suspend fun request(current: SignOutUiState = SignOutUiState()): SignOutUiState =
        if (current.signingOut) current else SignOutUiState(dialogVisible = true)

    suspend fun cancel(current: SignOutUiState = SignOutUiState()): SignOutUiState =
        if (current.signingOut) current else SignOutUiState()

    /**
     * [localOnly] is the explicit "sign out on this device" escape hatch after a
     * server revocation failed; it never claims the remote session ended.
     */
    suspend fun signOut(
        current: SignOutUiState = SignOutUiState(dialogVisible = true),
        localOnly: Boolean = false,
    ): SignOutUiState {
        if (current.signingOut) return current
        val signing = current.copy(dialogVisible = true, signingOut = true, error = null)
        return when (val result = authRepository.signOut(localOnly)) {
            is AppResult.Success -> SignOutUiState()
            is AppResult.Failure -> signing.copy(signingOut = false, error = result.error.message)
        }
    }
}
