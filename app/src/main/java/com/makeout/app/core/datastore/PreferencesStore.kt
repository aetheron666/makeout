package com.makeout.app.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.makeout.app.core.designsystem.AppThemeMode
import com.makeout.app.domain.model.DiscoveryIntent
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.prefsDataStore: DataStore<Preferences> by preferencesDataStore(name = "makeout_prefs")

data class LocalPreferences(
    val distanceUnitMetric: Boolean = true,
    val discoveryIntent: DiscoveryIntent = DiscoveryIntent.BOTH,
    val notifyMessages: Boolean = true,
    val notifyMatches: Boolean = true,
    val messagePreview: Boolean = false,
    val reductionLevel: Int = 0,
    val adsConsentGiven: Boolean = false,
    val onboardingDraftCompleted: Boolean = false,
    val themeMode: AppThemeMode = AppThemeMode.DEFAULT,
)

/**
 * Non-sensitive device preferences. Anything security relevant (tokens) lives in
 * [SessionStore] encrypted instead.
 */
@Singleton
class PreferencesStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val metric = booleanPreferencesKey("metric_units")
        val intent = stringPreferencesKey("discovery_intent")
        val notifyMessages = booleanPreferencesKey("notify_messages")
        val notifyMatches = booleanPreferencesKey("notify_matches")
        val messagePreview = booleanPreferencesKey("message_preview")
        val adsConsent = booleanPreferencesKey("ads_consent")
        val onboardingDone = booleanPreferencesKey("onboarding_draft_done")
        val themeMode = stringPreferencesKey("theme_mode")
        val lastSeenLikes = intPreferencesKey("last_seen_likes")
    }

    val preferences: Flow<LocalPreferences> = context.prefsDataStore.data.map { prefs ->
        LocalPreferences(
            distanceUnitMetric = prefs[Keys.metric] ?: true,
            discoveryIntent = DiscoveryIntent.fromApi(prefs[Keys.intent]),
            notifyMessages = prefs[Keys.notifyMessages] ?: true,
            notifyMatches = prefs[Keys.notifyMatches] ?: true,
            messagePreview = prefs[Keys.messagePreview] ?: false,
            adsConsentGiven = prefs[Keys.adsConsent] ?: false,
            onboardingDraftCompleted = prefs[Keys.onboardingDone] ?: false,
            themeMode = AppThemeMode.fromStorage(prefs[Keys.themeMode]),
        )
    }

    suspend fun current(): LocalPreferences = preferences.first()

    suspend fun setMetricUnits(metric: Boolean) = edit { it[Keys.metric] = metric }

    suspend fun setDiscoveryIntent(intent: DiscoveryIntent) =
        edit { it[Keys.intent] = intent.apiValue }

    suspend fun setNotifyMessages(enabled: Boolean) = edit { it[Keys.notifyMessages] = enabled }

    suspend fun setNotifyMatches(enabled: Boolean) = edit { it[Keys.notifyMatches] = enabled }

    suspend fun setMessagePreview(enabled: Boolean) = edit { it[Keys.messagePreview] = enabled }

    suspend fun setAdsConsent(given: Boolean) = edit { it[Keys.adsConsent] = given }

    suspend fun setOnboardingDraftCompleted(done: Boolean) = edit { it[Keys.onboardingDone] = done }

    /** Persisted appearance choice; the theme observes this flow directly. */
    suspend fun setThemeMode(mode: AppThemeMode) = edit { it[Keys.themeMode] = mode.storageValue }

    suspend fun setLastSeenLikes(count: Int) = edit { it[Keys.lastSeenLikes] = count }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.prefsDataStore.edit(block)
    }
}
