package com.makeout.app.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.makeout.app.domain.repository.BadgeCounts
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.badgeDataStore: DataStore<Preferences> by preferencesDataStore(name = "makeout_badges")

/**
 * Last known navigation badge counts.
 *
 * Persisted so the bar paints the correct numbers immediately on cold start and
 * keeps them while offline. Never the source of truth: the server reconciles.
 */
@Singleton
class BadgeStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val likes = intPreferencesKey("badge_likes")
        val matches = intPreferencesKey("badge_matches")
        val messages = intPreferencesKey("badge_messages")
    }

    val counts: Flow<BadgeCounts> = context.badgeDataStore.data.map { prefs ->
        BadgeCounts(
            likes = prefs[Keys.likes] ?: 0,
            matches = prefs[Keys.matches] ?: 0,
            messages = prefs[Keys.messages] ?: 0,
        )
    }

    suspend fun save(counts: BadgeCounts) {
        context.badgeDataStore.edit { prefs ->
            prefs[Keys.likes] = counts.likes.coerceAtLeast(0)
            prefs[Keys.matches] = counts.matches.coerceAtLeast(0)
            prefs[Keys.messages] = counts.messages.coerceAtLeast(0)
        }
    }

    suspend fun clear() = save(BadgeCounts())
}
