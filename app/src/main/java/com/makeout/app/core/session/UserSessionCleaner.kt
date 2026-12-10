package com.makeout.app.core.session

import com.makeout.app.core.chat.NexconnChatManager
import com.makeout.app.core.database.ConversationDao
import com.makeout.app.core.database.DiscoveryCacheDao
import com.makeout.app.core.database.DiscoveryStateDao
import com.makeout.app.core.database.MatchCacheDao
import com.makeout.app.core.database.MessageDao
import com.makeout.app.core.database.ProfileCacheDao
import com.makeout.app.core.datastore.BadgeStore
import com.makeout.app.core.datastore.PreferencesStore
import com.makeout.app.data.discovery.DiscoveryPrefetchManager
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Drops everything that belongs to the member who is signing out.
 *
 * The database is a cache, so only account-scoped rows are removed: the shared
 * interest catalogue stays (it is public application data), and the Room file
 * itself is never deleted. Device preferences that are not personal — theme,
 * language, distance units, ad consent — are deliberately kept. Chat transport
 * state is torn down here too, so a queued message or typing event from the
 * previous account cannot surface in the next session.
 */
@Singleton
class UserSessionCleaner @Inject constructor(
    private val discoveryCacheDao: DiscoveryCacheDao,
    private val discoveryStateDao: DiscoveryStateDao,
    private val matchCacheDao: MatchCacheDao,
    private val conversationDao: ConversationDao,
    private val messageDao: MessageDao,
    private val profileCacheDao: ProfileCacheDao,
    private val badgeStore: BadgeStore,
    private val preferencesStore: PreferencesStore,
    private val discoveryPrefetch: DiscoveryPrefetchManager,
    private val nexconnChat: NexconnChatManager,
) {
    suspend fun clear() {
        // Transport first: no listener may keep delivering the old account's
        // messages while the caches below are being wiped.
        nexconnChat.disconnect()
        discoveryPrefetch.clearAll()

        discoveryCacheDao.clear()
        discoveryStateDao.clear()
        matchCacheDao.clear()
        conversationDao.clear()
        messageDao.clear()
        profileCacheDao.clear()

        // Badges are per-account counts; the next member starts at zero.
        badgeStore.clear()

        // Personal, not device-level: the onboarding draft and the seen-likes
        // watermark belong to the account that just left.
        preferencesStore.setLastSeenLikes(0)
        preferencesStore.setOnboardingDraftCompleted(false)
    }
}
