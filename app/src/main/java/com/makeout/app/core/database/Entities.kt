package com.makeout.app.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room is a cache, never a source of truth for other users' data. Every row
 * carries `cachedAt` so the repository can expire it, and blocking/deleting
 * clears the affected rows immediately.
 */
@Entity(tableName = "cached_profiles")
data class CachedProfileEntity(
    @PrimaryKey val userId: String,
    val displayName: String,
    val age: Int?,
    val distanceKm: Double?,
    val city: String?,
    val bio: String,
    val heightCm: Int?,
    val maritalStatus: String?,
    val zodiac: String?,
    val intent: String,
    val isPremium: Boolean,
    val isVerified: Boolean,
    val lastActiveAt: Long?,
    val sharedInterestCount: Int,
    val gender: String? = null,
    val profession: String? = null,
    val idealSunday: String? = null,
    val relationshipGoals: String = "",
    val photosJson: String,
    val interestsJson: String,
    val rank: Int,
    val cachedAt: Long,
    /** Feed the row belongs to: For You and Nearby never share a queue. */
    val mode: String = "for_you",
)

/** Cursor state for one discovery mode, so a warm start resumes the same batch. */
@Entity(tableName = "discovery_state")
data class DiscoveryBatchStateEntity(
    @PrimaryKey val mode: String,
    val cursor: String?,
    val exhausted: Boolean,
    val updatedAt: Long,
)

@Entity(tableName = "cached_matches")
data class CachedMatchEntity(
    @PrimaryKey val id: String,
    val otherUserId: String,
    val conversationId: String?,
    val displayName: String,
    val age: Int?,
    val photoJson: String?,
    val matchedAt: Long?,
    val lastActiveAt: Long?,
    val cachedAt: Long,
)

@Entity(tableName = "cached_conversations")
data class CachedConversationEntity(
    @PrimaryKey val id: String,
    val matchId: String,
    val otherUserId: String,
    val displayName: String,
    val photoJson: String?,
    val lastMessage: String?,
    val lastMessageAt: Long?,
    val unreadCount: Int,
    val lastActiveAt: Long?,
    val cachedAt: Long,
)

@Entity(
    tableName = "cached_messages",
    indices = [Index(value = ["conversationId", "createdAt"])],
)
data class CachedMessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val senderId: String,
    val body: String,
    val createdAt: Long,
    val status: String,
    val isMine: Boolean,
    val clientId: String?,
    val readAt: Long?,
    val pending: Boolean,
    val failed: Boolean = false,
    val errorMessage: String? = null,
)

@Entity(tableName = "cached_interests")
data class CachedInterestEntity(
    @PrimaryKey val id: String,
    val slug: String,
    val name: String,
    val emoji: String,
    val categorySlug: String,
    val categoryName: String,
    val isAdult: Boolean,
    val sortOrder: Int,
)

@Entity(tableName = "profile_cache")
data class MyProfileCacheEntity(
    @PrimaryKey val id: Int = 1,
    val rawJson: String,
    val cachedAt: Long,
)
