package com.makeout.app.data.remote.dto

import com.makeout.app.core.common.ZodiacSign
import com.makeout.app.domain.model.ChatMessage
import com.makeout.app.domain.model.ConversationSummary
import com.makeout.app.domain.model.DiscoveryIntent
import com.makeout.app.domain.model.DiscoveryProfile
import com.makeout.app.domain.model.GenderIdentity
import com.makeout.app.domain.model.Interest
import com.makeout.app.domain.model.LikerEntry
import com.makeout.app.domain.model.MaritalStatus
import com.makeout.app.domain.model.MatchSummary
import com.makeout.app.domain.model.MessageStatus
import com.makeout.app.domain.model.MyProfile
import com.makeout.app.domain.model.PhotoModerationStatus
import com.makeout.app.domain.model.ProfilePhoto
import com.makeout.app.domain.model.ProfilePrompt
import com.makeout.app.domain.model.PromptAnswer
import com.makeout.app.domain.model.PromptCategory
import com.makeout.app.domain.model.ViewerEntry
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/** Tolerant timestamp parsing: Postgres emits offsets, the client wants Instant. */
object TimeParser {
    fun parse(value: String?): Instant? {
        if (value.isNullOrBlank()) return null
        return runCatching { Instant.parse(value) }
            .recoverCatching { OffsetDateTime.parse(value).toInstant() }
            .recoverCatching {
                LocalDate.parse(value, DateTimeFormatter.ISO_LOCAL_DATE)
                    .atStartOfDay(java.time.ZoneOffset.UTC).toInstant()
            }
            .getOrNull()
    }

    fun date(value: String?): LocalDate? =
        value?.takeIf { it.isNotBlank() }?.let {
            runCatching { LocalDate.parse(it, DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()
        }
}

fun PhotoDto.toDomain(): ProfilePhoto = ProfilePhoto(
    id = id,
    variants = variants,
    caption = caption?.takeIf { it.isNotBlank() },
    position = position,
    isPrimary = isPrimary,
    width = width,
    height = height,
    blurHash = blurHash,
    moderationStatus = PhotoModerationStatus.fromApi(moderationStatus),
)

fun InterestDto.toDomain(): Interest = Interest(
    id = id,
    slug = slug,
    name = name,
    emoji = emoji,
    categorySlug = categorySlug,
    categoryName = categoryName,
    isAdult = isAdult,
)

fun ProfileCardDto.toDomain(): DiscoveryProfile = DiscoveryProfile(
    id = id,
    displayName = displayName,
    age = age,
    distanceKm = distanceKm,
    city = city,
    bio = bio,
    photos = photos.map { it.toDomain() }.sortedBy { it.position },
    interests = interests.map { it.toDomain() },
    heightCm = heightCm,
    maritalStatus = maritalStatus?.let { MaritalStatus.fromApi(it) },
    zodiac = ZodiacSign.fromKey(zodiac),
    intent = DiscoveryIntent.fromApi(intent),
    isPremium = isPremium,
    isVerified = isVerified,
    lastActiveAt = TimeParser.parse(lastActiveAt),
    sharedInterestCount = sharedInterestCount,
    gender = gender?.takeIf { it.isNotBlank() }?.let { GenderIdentity.fromApi(it) },
    profession = profession?.takeIf { it.isNotBlank() },
    idealSunday = idealSunday?.takeIf { it.isNotBlank() },
    relationshipGoals = relationshipGoals.filter { it.isNotBlank() },
    prompts = prompts.map { it.toDomain() }.sortedBy { it.displayOrder },
    isDemo = isDemo,
)

fun PromptDto.toDomain(): ProfilePrompt = ProfilePrompt(
    key = promptKey,
    category = PromptCategory.fromApi(category),
    text = promptText,
    displayOrder = displayOrder,
)

fun PromptAnswerDto.toDomain(): PromptAnswer = PromptAnswer(
    promptKey = promptKey,
    promptText = promptText,
    category = PromptCategory.fromApi(category),
    answer = answer,
    displayOrder = displayOrder,
)

fun MyProfileDto.toDomain(): MyProfile = MyProfile(
    id = id,
    displayName = displayName,
    birthDate = TimeParser.date(birthDate),
    gender = GenderIdentity.fromApi(gender),
    intent = DiscoveryIntent.fromApi(intent),
    bio = bio,
    heightCm = heightCm,
    maritalStatus = maritalStatus?.let { MaritalStatus.fromApi(it) },
    zodiac = ZodiacSign.fromKey(zodiac),
    city = city,
    interests = interests.map { it.toDomain() },
    photos = photos.map { it.toDomain() }.sortedWith(compareBy({ it.position }, { it.id })),
    isPremium = isPremium,
    isVerified = isVerified,
    onboardingCompleted = onboardingCompleted,
    isDiscoverable = isDiscoverable,
    discoveryPaused = discoveryPaused,
    showHeight = showHeight,
    showMaritalStatus = showMaritalStatus,
    showInViewHistory = showInViewHistory,
    lastActiveAt = TimeParser.parse(lastActiveAt),
)

fun LikerDto.toDomain(): LikerEntry = LikerEntry(
    userId = userId,
    displayName = if (isRevealed) displayName else "Someone",
    age = if (isRevealed) age else null,
    photo = if (isRevealed) photo?.toDomain() else null,
    likedAt = TimeParser.parse(likedAt),
    isMutual = isMutual,
    isRevealed = isRevealed,
    isSuper = isSuper,
    superLikedAt = TimeParser.parse(superLikedAt),
    isUnlocked = isUnlocked,
)

fun ViewerDto.toDomain(): ViewerEntry = ViewerEntry(
    userId = userId,
    displayName = if (isRevealed) displayName else "Someone",
    age = if (isRevealed) age else null,
    photo = if (isRevealed) photo?.toDomain() else null,
    viewedAt = TimeParser.parse(viewedAt),
    isMutual = isMutual,
    isRevealed = isRevealed,
)

fun MatchDto.toDomain(): MatchSummary = MatchSummary(
    id = id,
    otherUserId = otherUserId,
    conversationId = conversationId,
    displayName = displayName,
    age = age,
    photo = photo?.toDomain(),
    matchedAt = TimeParser.parse(matchedAt),
    lastActiveAt = TimeParser.parse(lastActiveAt),
    hasConversation = hasConversation,
)

fun ConversationDto.toDomain(): ConversationSummary = ConversationSummary(
    id = id,
    matchId = matchId,
    otherUserId = otherUserId,
    displayName = displayName,
    photo = photo?.toDomain(),
    lastMessage = lastMessage,
    lastMessageAt = TimeParser.parse(lastMessageAt),
    unreadCount = unreadCount,
    lastActiveAt = TimeParser.parse(lastActiveAt),
)

fun MessageDto.toDomain(currentUserId: String, pending: Boolean = false): ChatMessage = ChatMessage(
    id = id,
    conversationId = conversationId,
    senderId = senderId,
    body = body,
    createdAt = TimeParser.parse(createdAt) ?: Instant.now(),
    status = when {
        pending -> MessageStatus.SENDING
        readAt != null -> MessageStatus.READ
        else -> MessageStatus.SENT
    },
    isMine = senderId == currentUserId,
    clientId = clientMessageId,
    readAt = TimeParser.parse(readAt),
)
