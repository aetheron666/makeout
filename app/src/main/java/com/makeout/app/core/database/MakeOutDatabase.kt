package com.makeout.app.core.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        CachedProfileEntity::class,
        CachedMatchEntity::class,
        CachedConversationEntity::class,
        CachedMessageEntity::class,
        CachedInterestEntity::class,
        MyProfileCacheEntity::class,
        DiscoveryBatchStateEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class MakeOutDatabase : RoomDatabase() {
    abstract fun discoveryCacheDao(): DiscoveryCacheDao
    abstract fun discoveryStateDao(): DiscoveryStateDao
    abstract fun matchCacheDao(): MatchCacheDao
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao
    abstract fun interestDao(): InterestDao
    abstract fun profileCacheDao(): ProfileCacheDao

    companion object {
        const val NAME = "makeout.db"
    }
}
