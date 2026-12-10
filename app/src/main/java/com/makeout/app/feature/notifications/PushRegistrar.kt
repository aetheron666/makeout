package com.makeout.app.feature.notifications

import android.content.Context
import com.google.firebase.messaging.FirebaseMessaging
import com.makeout.app.core.network.SessionProvider
import com.makeout.app.core.network.SupabaseApi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Registers the FCM token with the backend. Fails silently when Firebase is not
 * configured in this build (no google-services.json) — push is optional and its
 * absence must never block the app.
 */
@Singleton
class PushRegistrar @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: SupabaseApi,
    private val sessionProvider: SessionProvider,
) {
    suspend fun sync() = withContext(Dispatchers.IO) {
        if (!api.isConfigured()) return@withContext
        val token = runCatching { FirebaseMessaging.getInstance().token.await() }
            .getOrNull()
            ?: PushTokenRegistrar.pendingToken(context)
            ?: return@withContext

        runCatching {
            val accessToken = sessionProvider.accessToken()
            api.rpc(
                "register_device_token",
                buildJsonObject {
                    put("p_token", token)
                    put("p_platform", "android")
                    put("p_locale", Locale.getDefault().toLanguageTag())
                },
                accessToken,
            )
            PushTokenRegistrar.clear(context)
        }
    }

    /**
     * Removes this device's token association for the member who is signing out.
     *
     * Runs while the session is still valid, because the delete is authorised
     * by the bearer token and restricted by row level security to the member's
     * own rows. The FCM token itself is left untouched: it is a property of the
     * device, and the next sign-in registers it again through [sync].
     */
    suspend fun unregister() = withContext(Dispatchers.IO) {
        if (!api.isConfigured()) return@withContext
        val session = sessionProvider.current() ?: return@withContext
        val token = runCatching { FirebaseMessaging.getInstance().token.await() }
            .getOrNull()
            ?: PushTokenRegistrar.pendingToken(context)
            ?: return@withContext
        val accessToken = runCatching { sessionProvider.accessToken() }
            .getOrElse { session.accessToken }
        api.deleteRows(
            table = "notification_devices",
            filters = mapOf(
                "fcm_token" to "eq.$token",
                "user_id" to "eq.${session.userId}",
            ),
            accessToken = accessToken,
        )
    }
}
