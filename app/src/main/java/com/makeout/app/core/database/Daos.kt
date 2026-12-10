package com.makeout.app.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DiscoveryCacheDao {
    @Query("SELECT * FROM cached_profiles WHERE mode = :mode ORDER BY rank ASC")
    fun observe(mode: String): Flow<List<CachedProfileEntity>>

    @Query("SELECT * FROM cached_profiles WHERE mode = :mode ORDER BY rank ASC")
    suspend fun all(mode: String): List<CachedProfileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profiles: List<CachedProfileEntity>)

    @Query("SELECT COALESCE(MAX(rank), -1) FROM cached_profiles WHERE mode = :mode")
    suspend fun maxRank(mode: String): Int

    @Query("DELETE FROM cached_profiles WHERE userId = :userId")
    suspend fun delete(userId: String)

    @Query("DELETE FROM cached_profiles WHERE mode = :mode")
    suspend fun clearMode(mode: String)

    @Query("DELETE FROM cached_profiles")
    suspend fun clear()

    @Query("DELETE FROM cached_profiles WHERE cachedAt < :cutoff")
    suspend fun evictOlderThan(cutoff: Long)
}

@Dao
interface DiscoveryStateDao {
    @Query("SELECT * FROM discovery_state WHERE mode = :mode")
    suspend fun get(mode: String): DiscoveryBatchStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(state: DiscoveryBatchStateEntity)

    @Query("DELETE FROM discovery_state")
    suspend fun clear()
}

@Dao
interface MatchCacheDao {
    @Query("SELECT * FROM cached_matches ORDER BY matchedAt DESC")
    fun observe(): Flow<List<CachedMatchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(matches: List<CachedMatchEntity>)

    @Query("DELETE FROM cached_matches WHERE otherUserId = :userId")
    suspend fun deleteByUser(userId: String)

    @Query("DELETE FROM cached_matches")
    suspend fun clear()
}

@Dao
interface ConversationDao {
    @Query("SELECT * FROM cached_conversations ORDER BY lastMessageAt DESC")
    fun observe(): Flow<List<CachedConversationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(conversations: List<CachedConversationEntity>)

    @Query("SELECT * FROM cached_conversations WHERE id = :id")
    suspend fun byId(id: String): CachedConversationEntity?

    @Query("UPDATE cached_conversations SET unreadCount = 0 WHERE id = :id")
    suspend fun clearUnread(id: String)

    @Query("DELETE FROM cached_conversations")
    suspend fun clear()
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM cached_messages WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    fun observe(conversationId: String): Flow<List<CachedMessageEntity>>

    @Query("SELECT * FROM cached_messages WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    suspend fun all(conversationId: String): List<CachedMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(messages: List<CachedMessageEntity>)

    @Query("DELETE FROM cached_messages WHERE clientId = :clientId")
    suspend fun deleteByClientId(clientId: String)

    @Query("UPDATE cached_messages SET status = :status, failed = :failed, errorMessage = :error WHERE clientId = :clientId")
    suspend fun updateStatus(clientId: String, status: String, failed: Boolean, error: String? = null)

    @Query("UPDATE cached_messages SET failed = true, status = 'FAILED', errorMessage = :message WHERE clientId = :clientId")
    suspend fun markFailed(clientId: String, message: String?)

    @Query("DELETE FROM cached_messages WHERE conversationId = :conversationId")
    suspend fun clearConversation(conversationId: String)

    @Query("DELETE FROM cached_messages")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM cached_messages WHERE pending = 1")
    suspend fun pendingCount(): Int
}

@Dao
interface InterestDao {
    @Query("SELECT * FROM cached_interests ORDER BY sortOrder ASC")
    fun observe(): Flow<List<CachedInterestEntity>>

    @Query("SELECT * FROM cached_interests ORDER BY sortOrder ASC")
    suspend fun all(): List<CachedInterestEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(interests: List<CachedInterestEntity>)

    @Query("DELETE FROM cached_interests")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM cached_interests")
    suspend fun count(): Int
}

@Dao
interface ProfileCacheDao {
    @Query("SELECT * FROM profile_cache WHERE id = 1")
    suspend fun get(): MyProfileCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entity: MyProfileCacheEntity)

    @Query("DELETE FROM profile_cache")
    suspend fun clear()
}
