package com.makeout.app.core.network

import android.util.Log
import com.makeout.app.BuildConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.engine.okhttp.OkHttpConfig
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

/**
 * Dedicated engine for the Supabase `/auth/v1` endpoints.
 *
 * OkHttp's `retryOnConnectionFailure` can replay a buffered POST after a
 * connection drop. For an OTP request that may already have been processed,
 * that replay is a duplicate email. Auth calls therefore use an engine that
 * never retries transparently; the user (or the coordinator's cooldown) owns
 * the retry decision.
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AuthHttpClient

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        isLenient = true
        encodeDefaults = true
        coerceInputValues = true
    }

    @Provides
    @Singleton
    fun provideOkHttp(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        // Signed media URLs are short-lived; never let an intermediary serve a
        // stale object for a deleted photo.
        .retryOnConnectionFailure(true)
        .build()

    @Provides
    @Singleton
    fun provideHttpClient(okHttp: OkHttpClient, json: Json): HttpClient = HttpClient(OkHttp) {
        engine { preconfigured = okHttp }
        applyDefaults(json)
    }

    @Provides
    @Singleton
    @AuthHttpClient
    fun provideAuthHttpClient(okHttp: OkHttpClient, json: Json): HttpClient = HttpClient(OkHttp) {
        engine { preconfigured = okHttp.newBuilder().retryOnConnectionFailure(false).build() }
        applyDefaults(json)
    }

    private fun HttpClientConfig<OkHttpConfig>.applyDefaults(json: Json) {
        expectSuccess = false
        install(ContentNegotiation) { json(json) }
        install(WebSockets) { pingIntervalMillis = 20_000 }
        install(HttpTimeout) {
            requestTimeoutMillis = 30_000
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 30_000
        }
        if (BuildConfig.DEBUG) {
            install(Logging) {
                level = LogLevel.INFO
                logger = object : Logger {
                    override fun log(message: String) {
                        // Never log bodies: they contain session tokens.
                        if (!message.contains("authorization", ignoreCase = true)) {
                            Log.d("MakeOutHttp", message.take(240))
                        }
                    }
                }
            }
        }
    }
}
