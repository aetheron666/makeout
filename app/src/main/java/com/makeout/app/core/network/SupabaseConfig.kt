package com.makeout.app.core.network

import com.makeout.app.BuildConfig
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Backend endpoint configuration. Values come from the Gradle build config so a
 * build without a Supabase project still starts and shows an honest
 * "backend not configured" state instead of failing silently.
 */
@Singleton
class SupabaseConfig @Inject constructor() {
    val url: String = BuildConfig.SUPABASE_URL.trim().trimEnd('/')
    val anonKey: String = BuildConfig.SUPABASE_ANON_KEY.trim()
    val mediaBucket: String = BuildConfig.MEDIA_BUCKET

    val isConfigured: Boolean
        get() = url.startsWith("https://") && anonKey.length > 20

    /** Project ref is needed for the Realtime websocket host. */
    val projectRef: String?
        get() = runCatching {
            val host = url.removePrefix("https://")
            val ref = host.substringBefore('.')
            if (ref.isNotBlank() && host.contains(".supabase.")) ref else null
        }.getOrNull()

    val realtimeUrl: String?
        get() = projectRef?.let { "wss://$it.supabase.co/realtime/v1/websocket" }

    val functionsUrl: String
        get() = "$url/functions/v1"
}
