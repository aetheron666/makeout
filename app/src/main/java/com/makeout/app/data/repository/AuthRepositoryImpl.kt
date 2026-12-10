package com.makeout.app.data.repository

import com.makeout.app.core.chat.NexconnChatManager
import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult
import com.makeout.app.core.datastore.AuthSession
import com.makeout.app.core.datastore.SessionStore
import com.makeout.app.core.network.SessionProvider
import com.makeout.app.core.network.SupabaseApi
import com.makeout.app.core.network.SupabaseException
import com.makeout.app.core.session.UserSessionCleaner
import com.makeout.app.domain.repository.AuthRepository
import com.makeout.app.feature.auth.EmailNormalizer
import com.makeout.app.feature.notifications.PushRegistrar
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val api: SupabaseApi,
    private val sessionProvider: SessionProvider,
    private val sessionStore: SessionStore,
    private val pushRegistrar: PushRegistrar,
    private val nexconnChat: NexconnChatManager,
    private val sessionCleaner: UserSessionCleaner,
) : AuthRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val session: Flow<AuthSession?> = sessionProvider.session

    override fun isBackendConfigured(): Boolean = api.isConfigured()

    override suspend fun signInWithGoogle(idToken: String, nonce: String?): AppResult<Unit> = runCatchingApi {
        val session = api.signInWithIdToken(idToken, nonce)
        sessionProvider.establish(session)
    }

    override suspend fun requestEmailOtp(email: String): AppResult<Unit> = runCatchingApi {
        val value = EmailNormalizer.apiValue(email)
        if (!EmailNormalizer.isValid(value)) {
            throw SupabaseException(AppError.invalidEmail())
        }
        api.requestEmailOtp(value)
    }

    override suspend fun verifyEmailOtp(email: String, code: String): AppResult<Unit> = runCatchingApi {
        if (code.trim().length !in 6..8) {
            throw SupabaseException(AppError.validation("Enter the 6-digit code."))
        }
        val session = api.verifyEmailOtp(EmailNormalizer.apiValue(email), code.trim())
        sessionProvider.establish(session)
    }

    override suspend fun signOut(localOnly: Boolean): AppResult<Unit> {
        val session = sessionProvider.current()
        if (session == null) {
            // Nothing authenticated is left: still finish the cleanup so a
            // half-restored session cannot leave user data behind.
            finishLocalSignOut()
            return AppResult.Success(Unit)
        }

        if (!localOnly) {
            val failure = revokeSession(session)
            if (failure != null) {
                // The session is still live, so the member is still signed in.
                // Reporting success here would be a lie and would leave the
                // server-side tokens usable.
                return AppResult.Failure(failure)
            }
        }

        finishLocalSignOut()
        return AppResult.Success(Unit)
    }

    /**
     * Revokes the session server-side, retrying a transient failure once.
     *
     * A 401/403 means the token is already invalid — exactly the state a
     * sign-out wants — so it counts as success. Returns null on success and the
     * error to show otherwise.
     */
    private suspend fun revokeSession(session: AuthSession): AppError? {
        val token = runCatching { sessionProvider.accessToken() }
            .getOrElse { session.accessToken }
        var last: AppError? = null
        repeat(REVOKE_ATTEMPTS) { attempt ->
            try {
                api.signOut(token)
                return null
            } catch (e: CancellationException) {
                throw e
            } catch (e: SupabaseException) {
                // 401/403: the token is already invalid, which is the outcome a
                // sign-out wants. Not configured: there is no server session to
                // revoke in this build.
                if (e.error.httpStatus == 401 || e.error.httpStatus == 403) return null
                if (e.error.code == AppError.CODE_NOT_CONFIGURED) return null
                last = e.error
            } catch (e: HttpRequestTimeoutException) {
                last = AppError.timeout(e)
            } catch (e: SocketTimeoutException) {
                last = AppError.timeout(e)
            } catch (e: UnknownHostException) {
                last = AppError.network(e)
            } catch (e: IOException) {
                last = AppError.network(e)
            } catch (e: Exception) {
                last = AppError.unknown(e)
            }
            if (attempt < REVOKE_ATTEMPTS - 1) delay(REVOKE_RETRY_DELAY_MS)
        }
        return last
    }

    /**
     * Everything that must happen on this device once the session ends.
     *
     * Order matters: the push token association is removed while the bearer
     * token still works, chat transport is dropped before the caches, and the
     * stored session is cleared in a `finally` so a cleanup failure can never
     * leave the member apparently signed in.
     */
    private suspend fun finishLocalSignOut() {
        try {
            bestEffort { pushRegistrar.unregister() }
            nexconnChat.disconnect()
            bestEffort { sessionCleaner.clear() }
        } finally {
            sessionProvider.clear()
        }
    }

    /** Runs cleanup that must not block the sign-out, without eating cancellation. */
    private suspend fun bestEffort(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Sign-out continues: the local session still has to be cleared.
        }
    }

    /**
     * Server-side anonymisation runs first; the auth user is removed by the
     * delete-account edge function (which holds the service role key).
     */
    override suspend fun deleteAccount(): AppResult<Unit> = runCatchingApi {
        val token = sessionProvider.accessToken()
        api.rpc("delete_my_account", buildJsonObject { }, token)
        runCatching {
            api.invokeFunction("delete-account", buildJsonObject { put("confirm", true) }, token)
        }
        sessionProvider.clear()
    }

    override suspend fun currentUserId(): String? = sessionStore.current()?.userId

    private inline fun runCatchingApi(block: () -> Unit): AppResult<Unit> = try {
        block()
        AppResult.Success(Unit)
    } catch (e: CancellationException) {
        // Never convert coroutine cancellation into an authentication failure.
        throw e
    } catch (e: SupabaseException) {
        AppResult.Failure(e.error)
    } catch (e: HttpRequestTimeoutException) {
        AppResult.Failure(AppError.timeout(e))
    } catch (e: SocketTimeoutException) {
        AppResult.Failure(AppError.timeout(e))
    } catch (e: UnknownHostException) {
        AppResult.Failure(AppError.network(e))
    } catch (e: IOException) {
        AppResult.Failure(AppError.network(e))
    } catch (e: Exception) {
        AppResult.Failure(AppError.unknown(e))
    }

    @Suppress("unused")
    private fun clearLocalCachesAsync(block: suspend () -> Unit) {
        scope.launch { runCatching { block() } }
    }

    private companion object {
        /** One immediate attempt plus one retry covers a dropped connection. */
        const val REVOKE_ATTEMPTS = 2
        const val REVOKE_RETRY_DELAY_MS = 350L
    }
}
