package com.makeout.app.data.repository

import com.makeout.app.core.chat.NexconnChatManager
import com.makeout.app.core.common.AppError
import com.makeout.app.core.common.AppResult
import com.makeout.app.core.database.CachedConversationEntity
import com.makeout.app.core.database.CachedMessageEntity
import com.makeout.app.core.database.ConversationDao
import com.makeout.app.core.database.MessageDao
import com.makeout.app.core.network.RealtimeClient
import com.makeout.app.core.network.RealtimeEvent
import com.makeout.app.core.network.SessionProvider
import com.makeout.app.core.network.SupabaseApi
import com.makeout.app.data.remote.dto.ConversationDto
import com.makeout.app.data.remote.dto.ConversationsResponseDto
import com.makeout.app.data.remote.dto.MessageDto
import com.makeout.app.data.remote.dto.MessagesResponseDto
import com.makeout.app.data.remote.dto.PhotoDto
import com.makeout.app.data.remote.dto.TimeParser
import com.makeout.app.data.remote.dto.toDomain
import com.makeout.app.domain.model.ChatMessage
import com.makeout.app.domain.model.ConversationSummary
import com.makeout.app.domain.model.MessageStatus
import com.makeout.app.domain.model.ProfilePhoto
import com.makeout.app.domain.repository.MediaRepository
import com.makeout.app.domain.repository.MessagingRepository
import com.makeout.app.domain.repository.RealtimeSignal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Nexconn identifies a member by their Supabase UUID without dashes. A
 * conversation that is not cached locally, or a blank id, has no peer: the
 * caller then stays on the Supabase transport instead of opening a direct
 * channel to an invented id.
 */
internal fun nexconnPeerId(otherUserId: String?): String? =
    otherUserId?.replace("-", "")?.takeIf { it.isNotBlank() }

@Singleton
class MessagingRepositoryImpl @Inject constructor(
    private val api: SupabaseApi,
    private val sessionProvider: SessionProvider,
    private val realtimeClient: RealtimeClient,
    private val conversationDao: ConversationDao,
    private val messageDao: MessageDao,
    private val mediaRepository: MediaRepository,
    private val nexconnChat: NexconnChatManager,
    private val json: Json,
) : MessagingRepository {

    override val conversations: Flow<List<ConversationSummary>> = conversationDao.observe().map { rows ->
        rows.map { row ->
            ConversationSummary(
                id = row.id,
                matchId = row.matchId,
                otherUserId = row.otherUserId,
                displayName = row.displayName,
                photo = row.photoJson?.let { runCatching { json.decodeFromString(PhotoDto.serializer(), it).toDomain() }.getOrNull() },
                lastMessage = row.lastMessage,
                lastMessageAt = row.lastMessageAt?.let { Instant.ofEpochMilli(it) },
                unreadCount = row.unreadCount,
                lastActiveAt = row.lastActiveAt?.let { Instant.ofEpochMilli(it) },
            )
        }
    }

    override fun messages(conversationId: String): Flow<List<ChatMessage>> =
        messageDao.observe(conversationId).map { rows ->
            rows.map { row ->
                ChatMessage(
                    id = row.id,
                    conversationId = row.conversationId,
                    senderId = row.senderId,
                    body = row.body,
                    createdAt = Instant.ofEpochMilli(row.createdAt),
                    status = when {
                        row.failed -> MessageStatus.FAILED
                        row.pending -> MessageStatus.SENDING
                        else -> runCatching { MessageStatus.valueOf(row.status) }.getOrDefault(MessageStatus.SENT)
                    },
                    isMine = row.isMine,
                    clientId = row.clientId,
                    readAt = row.readAt?.let { Instant.ofEpochMilli(it) },
                )
            }
        }

    override suspend fun refreshConversations(): AppResult<Unit> = try {
        val token = sessionProvider.accessToken()
        val raw = api.rpc("get_conversations", buildJsonObject { put("p_limit", 40) }, token)
        val dto = json.decodeFromString(ConversationsResponseDto.serializer(), raw.toString())
        val urlMap = mediaRepository.resolveImages(dto.conversations.mapNotNull { it.photo?.variants?.values?.toList() }.flatten())
        val entities = dto.conversations.map { conversation ->
            CachedConversationEntity(
                id = conversation.id,
                matchId = conversation.matchId,
                otherUserId = conversation.otherUserId,
                displayName = conversation.displayName,
                photoJson = conversation.photo?.let { photo ->
                    json.encodeToString(PhotoDto.serializer(), photo.copy(
                        variants = photo.variants.mapValues { (_, key) -> urlMap[key] ?: key },
                    ))
                },
                lastMessage = conversation.lastMessage,
                lastMessageAt = TimeParser.parse(conversation.lastMessageAt)?.toEpochMilli(),
                unreadCount = conversation.unreadCount,
                lastActiveAt = TimeParser.parse(conversation.lastActiveAt)?.toEpochMilli(),
                cachedAt = System.currentTimeMillis(),
            )
        }
        conversationDao.upsert(entities)
        AppResult.Success(Unit)
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun loadMessages(conversationId: String, before: Long?): AppResult<Unit> {
        return try {
        if (nexconnChat.isConnected) {
            val peer = nexconnPeer(conversationId)
            if (peer != null) {
                val history = nexconnChat.history(peer, before)
                if (history.isNotEmpty()) {
                    val me = sessionProvider.requireSession().userId
                    val pending = messageDao.all(conversationId).filter { it.pending && !it.failed }
                    withContext(Dispatchers.IO) {
                        if (before == null) messageDao.clearConversation(conversationId)
                        messageDao.upsert(history.map { it.toEntity(conversationId, me) } + pending)
                    }
                    return AppResult.Success(Unit)
                }
            }
        }

        val token = sessionProvider.accessToken()
        val body = buildJsonObject {
            put("p_conversation_id", conversationId)
            put("p_limit", 40)
            if (before != null) put("p_before", Instant.ofEpochMilli(before).toString())
        }
        val raw = api.rpc("get_messages", body, token)
        val dto = json.decodeFromString(MessagesResponseDto.serializer(), raw.toString())
        val me = sessionProvider.requireSession().userId
        val pending = messageDao.all(conversationId).filter { it.pending && !it.failed }
        withContext(Dispatchers.IO) {
            messageDao.clearConversation(conversationId)
            messageDao.upsert(dto.messages.map { it.toEntity(me) } + pending)
        }
        AppResult.Success(Unit)
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }
    }

    /**
     * Optimistic send: the row exists locally before the network call, so the
     * UI never waits on round-trip latency. The client id is the idempotency
     * key, so a retry can never duplicate the message server-side.
     */
    override suspend fun send(conversationId: String, body: String): AppResult<ChatMessage> {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return AppResult.Failure(AppError.validation("Write something first."))
        if (trimmed.length > 2000) return AppResult.Failure(AppError.validation("That message is too long."))

        val me = runCatching { sessionProvider.requireSession().userId }.getOrNull()
            ?: return AppResult.Failure(AppError.unauthorized())
        val clientId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()

        val optimistic = CachedMessageEntity(
            id = "local_$clientId",
            conversationId = conversationId,
            senderId = me,
            body = trimmed,
            createdAt = now,
            status = MessageStatus.SENDING.name,
            isMine = true,
            clientId = clientId,
            readAt = null,
            pending = true,
        )
        messageDao.upsert(listOf(optimistic))

        // Nexconn is the transport only while it is actually connected. Any
        // failure falls through to the Supabase RPC below, so chat never dies
        // because the SDK is unavailable.
        if (nexconnChat.isConnected) {
            val peer = nexconnPeer(conversationId)
            if (peer != null) {
                val sent = nexconnChat.send(peer, trimmed)
                if (sent != null) {
                    messageDao.deleteByClientId(clientId)
                    messageDao.upsert(listOf(sent.toEntity(conversationId, me)))
                    return AppResult.Success(sent.toDomain(conversationId, me))
                }
            }
        }

        return try {
            val token = sessionProvider.accessToken()
            val payload = buildJsonObject {
                put("p_conversation_id", conversationId)
                put("p_client_message_id", clientId)
                put("p_body", trimmed)
            }
            val raw = api.rpc("send_message", payload, token)
            val dto = json.decodeFromString(MessageDto.serializer(), raw.toString())
            messageDao.deleteByClientId(clientId)
            messageDao.upsert(listOf(dto.toEntity(me)))
            AppResult.Success(dto.toDomain(me))
        } catch (e: Exception) {
            messageDao.markFailed(clientId, e.message)
            AppResult.Failure(e.toAppError().copy(retryable = true))
        }
    }

    /** Re-sends a failed message with the same client id (server dedupes). */
    override suspend fun retry(conversationId: String, clientId: String) {
        val row = messageDao.all(conversationId).firstOrNull { it.clientId == clientId } ?: return
        val me = runCatching { sessionProvider.requireSession().userId }.getOrNull() ?: return
        messageDao.updateStatus(clientId, MessageStatus.SENDING.name, failed = false)
        try {
            val token = sessionProvider.accessToken()
            val payload = buildJsonObject {
                put("p_conversation_id", conversationId)
                put("p_client_message_id", clientId)
                put("p_body", row.body)
            }
            val raw = api.rpc("send_message", payload, token)
            val dto = json.decodeFromString(MessageDto.serializer(), raw.toString())
            messageDao.deleteByClientId(clientId)
            messageDao.upsert(listOf(dto.toEntity(me)))
        } catch (e: Exception) {
            messageDao.markFailed(clientId, e.message)
        }
    }

    override suspend fun markRead(conversationId: String) {
        conversationDao.clearUnread(conversationId)
        if (nexconnChat.isConnected) {
            nexconnPeer(conversationId)?.let(nexconnChat::markRead)
        }
        runCatching {
            val token = sessionProvider.accessToken()
            api.rpc("mark_messages_read", buildJsonObject { put("p_conversation_id", conversationId) }, token)
        }
    }

    override fun realtime(conversationId: String): Flow<RealtimeSignal> =
        kotlinx.coroutines.flow.flow {
            if (nexconnChat.isConnected) {
                val peer = nexconnPeer(conversationId)
                if (peer != null) {
                    emit(RealtimeSignal.Subscribed)
                    val me = sessionProvider.current()?.userId.orEmpty()
                    merge(
                        nexconnChat.incoming
                            .filter { it.peerUserId == peer }
                            .map { message ->
                                val entity = message.toEntity(conversationId, me)
                                messageDao.upsert(listOf(entity))
                                RealtimeSignal.NewMessage(entity.toDomain())
                            },
                        nexconnChat.typing
                            .filter { it == peer }
                            .map { RealtimeSignal.Typing("Typing…") },
                    ).collect { emit(it) }
                    return@flow
                }
            }

            val session = sessionProvider.current()
            if (session == null) {
                emit(RealtimeSignal.Failed("Not signed in"))
                return@flow
            }
            realtimeClient.conversationStream(conversationId, session.accessToken).collect { event ->
                when (event) {
                    is RealtimeEvent.Subscribed -> emit(RealtimeSignal.Subscribed)
                    is RealtimeEvent.Typing -> emit(RealtimeSignal.Typing(event.displayName))
                    is RealtimeEvent.MessageInserted -> {
                        val message = parseRealtimeMessage(event.payload, session.userId)
                        if (message != null) {
                            messageDao.upsert(listOf(message))
                            emit(RealtimeSignal.NewMessage(message.toDomain()))
                        }
                    }
                }
            }
        }

    /** Direct channel peer: only ever a member we already have a match with. */
    private suspend fun nexconnPeer(conversationId: String): String? =
        conversationDao.byId(conversationId)?.otherUserId?.let(::nexconnPeerId)

    private fun com.makeout.app.core.chat.NexconnMessage.toEntity(
        conversationId: String,
        me: String,
    ): CachedMessageEntity = CachedMessageEntity(
        id = messageId,
        conversationId = conversationId,
        senderId = if (isMine) me else peerUserId,
        body = text,
        createdAt = sentTime,
        status = MessageStatus.SENT.name,
        isMine = isMine,
        clientId = null,
        readAt = null,
        pending = false,
    )

    private fun com.makeout.app.core.chat.NexconnMessage.toDomain(
        conversationId: String,
        me: String,
    ): ChatMessage = ChatMessage(
        id = messageId,
        conversationId = conversationId,
        senderId = if (isMine) me else peerUserId,
        body = text,
        createdAt = Instant.ofEpochMilli(sentTime),
        status = MessageStatus.SENT,
        isMine = isMine,
        clientId = null,
    )

    private fun parseRealtimeMessage(payload: kotlinx.serialization.json.JsonObject, me: String): CachedMessageEntity? =
        runCatching {
            val id = payload["id"]?.jsonPrimitive?.content ?: return null
            val conversationId = payload["conversation_id"]?.jsonPrimitive?.content ?: return null
            val senderId = payload["sender_id"]?.jsonPrimitive?.content ?: return null
            val body = payload["body"]?.jsonPrimitive?.content ?: return null
            val createdAt = TimeParser.parse(payload["created_at"]?.jsonPrimitive?.content) ?: Instant.now()
            CachedMessageEntity(
                id = id,
                conversationId = conversationId,
                senderId = senderId,
                body = body,
                createdAt = createdAt.toEpochMilli(),
                status = MessageStatus.SENT.name,
                isMine = senderId == me,
                clientId = payload["client_message_id"]?.jsonPrimitive?.content,
                readAt = null,
                pending = false,
            )
        }.getOrNull()

    private fun MessageDto.toEntity(me: String): CachedMessageEntity = CachedMessageEntity(
        id = id,
        conversationId = conversationId,
        senderId = senderId,
        body = body,
        createdAt = TimeParser.parse(createdAt)?.toEpochMilli() ?: System.currentTimeMillis(),
        status = when {
            readAt != null -> MessageStatus.READ.name
            senderId == me -> MessageStatus.SENT.name
            else -> MessageStatus.DELIVERED.name
        },
        isMine = senderId == me,
        clientId = clientMessageId,
        readAt = TimeParser.parse(readAt)?.toEpochMilli(),
        pending = false,
    )

    private fun CachedMessageEntity.toDomain(): ChatMessage = ChatMessage(
        id = id,
        conversationId = conversationId,
        senderId = senderId,
        body = body,
        createdAt = Instant.ofEpochMilli(createdAt),
        status = MessageStatus.SENT,
        isMine = isMine,
        clientId = clientId,
    )
}
