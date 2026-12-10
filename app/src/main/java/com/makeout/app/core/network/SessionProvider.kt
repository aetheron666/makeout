package com.makeout.app.core.network

import com.makeout.app.core.common.AppError
import com.makeout.app.core.datastore.AuthSession
import com.makeout.app.core.datastore.SessionStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the current session and performs single-flight refresh.
 *
 * If ten screens ask for a token while it is expiring, exactly one refresh
 * request leaves the device and the rest await its result.
 */
@Singleton
class SessionProvider @Inject constructor(
    private val store: SessionStore,
    private val api: SupabaseApi,
) {
    private val refreshMutex = Mutex()

    val session: Flow<AuthSession?> = store.session

    suspend fun current(): AuthSession? = store.current()

    suspend fun requireSession(): AuthSession =
        current() ?: throw SupabaseException(AppError.unauthorized())

    /** Returns a valid access token, refreshing it when it is close to expiry. */
    suspend fun accessToken(): String {
        val session = requireSession()
        if (!session.needsRefresh() || session.refreshToken.isBlank()) return session.accessToken

        return refreshMutex.withLock {
            val latest = store.current() ?: throw SupabaseException(AppError.unauthorized())
            if (!latest.needsRefresh()) return@withLock latest.accessToken
            val refreshed = try {
                api.refreshSession(latest.refreshToken)
            } catch (t: Throwable) {
                // A revoked refresh token must force a clean sign-out.
                if (t is SupabaseException && t.error.code == AppError.CODE_UNAUTHORIZED) {
                    store.clear()
                }
                throw t
            }
            store.save(refreshed)
            refreshed.accessToken
        }
    }

    suspend fun establish(session: AuthSession) {
        store.save(session)
    }

    suspend fun signOut() {
        val token = runCatching { accessToken() }.getOrNull()
        if (token != null) api.signOut(token)
        store.clear()
    }

    suspend fun clear() = store.clear()
}
