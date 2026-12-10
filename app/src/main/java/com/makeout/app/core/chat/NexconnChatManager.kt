package com.makeout.app.core.chat

import ai.nexconn.chat.NCEngine
import ai.nexconn.chat.channel.DirectChannel
import ai.nexconn.chat.channel.model.TypingStatusChangedEvent
import ai.nexconn.chat.error.NCError
import ai.nexconn.chat.handler.ChannelHandler
import ai.nexconn.chat.handler.ConnectHandler
import ai.nexconn.chat.handler.ConnectionStatusHandler
import ai.nexconn.chat.handler.ErrorHandler
import ai.nexconn.chat.handler.MessageHandler
import ai.nexconn.chat.handler.OperationHandler
import ai.nexconn.chat.handler.SendMessageHandler
import ai.nexconn.chat.message.Message
import ai.nexconn.chat.message.TextMessage
import ai.nexconn.chat.message.model.MessageReceivedEvent
import ai.nexconn.chat.message.model.MessageDirection
import ai.nexconn.chat.model.ConnectionStatus
import ai.nexconn.chat.model.ConnectionStatusChangedEvent
import ai.nexconn.chat.params.ConnectParams
import ai.nexconn.chat.params.GetMessagesAroundTimeParams
import ai.nexconn.chat.params.InitParams
import ai.nexconn.chat.params.SendMessageParams
import android.content.Context
import com.google.firebase.FirebaseApp
import com.makeout.app.BuildConfig
import com.makeout.app.core.network.SessionProvider
import com.makeout.app.core.network.SupabaseApi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** One Nexconn message reduced to the fields MakeOut's chat model needs. */
data class NexconnMessage(
    val messageId: String,
    val peerUserId: String,
    val senderId: String,
    val text: String,
    val sentTime: Long,
    val isMine: Boolean,
)

enum class NexconnState { DISABLED, IDLE, CONNECTING, CONNECTED, ERROR }

/**
 * Owns the Nexconn Chat SDK lifecycle.
 *
 * The SDK is initialized at most once per process and only when a client App
 * Key is configured. Authentication is never client-signed: the access token
 * comes from the trusted `nexconn-token` edge function, which holds the App
 * Secret. When Nexconn is disabled, unreachable, or misconfigured the manager
 * stays DISABLED and the existing Supabase chat transport keeps working.
 *
 * This class is intentionally a thin transport. It does not invent channels:
 * a direct channel is only opened for a conversation that already exists,
 * which the server creates exclusively from an active mutual match.
 */
@Singleton
class NexconnChatManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: SupabaseApi,
    private val sessionProvider: SessionProvider,
    private val json: Json,
) {
    private val _state = MutableStateFlow(NexconnState.DISABLED)
    val state: StateFlow<NexconnState> = _state.asStateFlow()

    private val _incoming = MutableSharedFlow<NexconnMessage>(extraBufferCapacity = 64)
    val incoming: SharedFlow<NexconnMessage> = _incoming.asSharedFlow()

    private val _typing = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val typing: SharedFlow<String> = _typing.asSharedFlow()

    private val seen = ConcurrentHashMap.newKeySet<String>()
    private var initialized = false
    private var connecting = false

    /** Owns token renewal, which happens off the SDK's callback thread. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lastTokenReissue = AtomicLong(0L)

    val isConnected: Boolean
        get() = initialized && NCEngine.getConnectionStatus() == ConnectionStatus.CONNECTED

    @Volatile
    private var selfUserId: String? = null

    /**
     * Reads the server-owned chat configuration. Nexconn is only used when the
     * backend explicitly advertises it and a client key is present.
     */
    suspend fun connectIfEnabled() {
        if (connecting || isConnected) return
        if (BuildConfig.NEXCONN_APP_KEY.isBlank()) {
            _state.value = NexconnState.DISABLED
            return
        }

        val session = sessionProvider.current() ?: return
        selfUserId = session.userId
        val enabled = runCatching {
            val config = api.rpc("get_chat_config", buildJsonObject { }, session.accessToken)
                .jsonObject
            config["provider"]?.jsonPrimitive?.content == "nexconn" &&
                config["nexconn_enabled"]?.jsonPrimitive?.content == "true"
        }.getOrDefault(false)

        if (!enabled) {
            _state.value = NexconnState.DISABLED
            return
        }

        connecting = true
        _state.value = NexconnState.CONNECTING
        try {
            initialize()
            val token = issueToken(session.accessToken)
            if (token == null) {
                _state.value = NexconnState.ERROR
                return
            }
            connect(token)
        } finally {
            connecting = false
        }
    }

    fun disconnect() {
        if (!initialized) {
            _state.value = NexconnState.DISABLED
            return
        }
        runCatching { NCEngine.disconnect(false) }
        _state.value = NexconnState.IDLE
    }

    private fun initialize() {
        if (initialized) return
        // Push is only switched on when Firebase actually initialised. Without
        // google-services.json there is no FCM token, and enabling the plugin
        // would only log a registration failure on every launch.
        val pushReady = runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)
        NCEngine.initialize(
            InitParams(context.applicationContext, BuildConfig.NEXCONN_APP_KEY).apply {
                // MakeOut's Nexconn app is registered in the Saudi Arabia centre;
                // the SDK default is Singapore, which would never connect.
                areaCode = nexconnAreaCodeFor(BuildConfig.NEXCONN_AREA_CODE)
                enablePush = pushReady
            },
        )
        NCEngine.addConnectionStatusHandler(
            HANDLER_ID,
            object : ConnectionStatusHandler {
                override fun onConnectionStatusChanged(event: ConnectionStatusChangedEvent) {
                    // An expired or revoked token is recoverable: fetch a fresh one
                    // once and reconnect. The guard stops a rejected token from
                    // turning into a request loop if the server keeps refusing.
                    if (event.status == ConnectionStatus.TOKEN_INCORRECT) reissueTokenAndReconnect()
                    _state.value = when (event.status) {
                        ConnectionStatus.CONNECTED -> NexconnState.CONNECTED
                        ConnectionStatus.CONNECTING -> NexconnState.CONNECTING
                        ConnectionStatus.NETWORK_UNAVAILABLE,
                        ConnectionStatus.UNCONNECTED,
                        ConnectionStatus.SIGNED_OUT,
                        ConnectionStatus.KICKED_OFFLINE_BY_OTHER_CLIENT,
                        ConnectionStatus.TOKEN_INCORRECT,
                        ConnectionStatus.TIMEOUT,
                        ConnectionStatus.SUSPENDED,
                        ConnectionStatus.PROXY_UNAVAILABLE,
                        ConnectionStatus.CONN_USER_BLOCKED,
                        ConnectionStatus.USER_ABANDON,
                        -> NexconnState.IDLE
                    }
                }
            },
        )
        NCEngine.addMessageHandler(
            HANDLER_ID,
            object : MessageHandler {
                override fun onMessageReceived(event: MessageReceivedEvent) {
                    val message = event.message ?: return
                    val id = message.messageId ?: return
                    if (!seen.add(id)) return
                    val text = (message.content as? TextMessage)?.text ?: return
                    _incoming.tryEmit(
                        NexconnMessage(
                            messageId = id,
                            peerUserId = message.channelIdentifier?.channelId.orEmpty(),
                            senderId = message.senderUserId.orEmpty(),
                            text = text,
                            sentTime = message.sentTime,
                            isMine = message.direction == MessageDirection.SEND,
                        ),
                    )
                }
            },
        )
        NCEngine.addChannelHandler(
            HANDLER_ID,
            object : ChannelHandler {
                override fun onTypingStatusChanged(event: TypingStatusChangedEvent) {
                    val peer = event.channelIdentifier?.channelId ?: return
                    val me = selfUserId
                    val typing = event.userTypingStatus.any { it.userId != me }
                    if (typing) _typing.tryEmit(peer)
                }
            },
        )
        initialized = true
        _state.value = NexconnState.IDLE
    }

    private fun reissueTokenAndReconnect() {
        val now = System.currentTimeMillis()
        val previous = lastTokenReissue.get()
        if (now - previous < TOKEN_REISSUE_INTERVAL_MS) return
        if (!lastTokenReissue.compareAndSet(previous, now)) return
        scope.launch {
            val session = sessionProvider.current() ?: return@launch
            val token = issueToken(session.accessToken)
            if (token == null) {
                _state.value = NexconnState.ERROR
                return@launch
            }
            connect(token)
        }
    }

    private suspend fun issueToken(accessToken: String): String? = runCatching {
        val root = api.invokeFunction("nexconn-token", buildJsonObject { }, accessToken).jsonObject
        root["token"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
    }.getOrNull()

    private suspend fun connect(token: String) {
        val error = withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
            suspendCancellableCoroutine<NCError?> { continuation ->
                NCEngine.connect(
                    ConnectParams(token),
                    object : ConnectHandler {
                        override fun onResult(userId: String?, error: NCError?) {
                            if (continuation.isActive) continuation.resume(error)
                        }
                    },
                )
            }
        }
        _state.value = if (error == null && isConnected) NexconnState.CONNECTED else NexconnState.ERROR
    }

    /**
     * Sends a text message over a direct channel. The peer id is the Nexconn id
     * derived from the matched member's Supabase UUID, never a client-supplied
     * value. Returns null on failure so the caller can fall back.
     */
    suspend fun send(peerUserId: String, text: String): NexconnMessage? {
        if (!isConnected) return null
        return withTimeoutOrNull(SEND_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                DirectChannel(peerUserId).sendMessage(
                    SendMessageParams(TextMessage(text)),
                    object : SendMessageHandler {
                        override fun onAttached(message: Message) = Unit

                        override fun onResult(message: Message?, error: NCError?) {
                            if (!continuation.isActive) return
                            if (error != null || message == null) {
                                continuation.resume(null)
                                return
                            }
                            val id = message.messageId
                            if (id == null) {
                                continuation.resume(null)
                                return
                            }
                            seen.add(id)
                            continuation.resume(
                                NexconnMessage(
                                    messageId = id,
                                    peerUserId = peerUserId,
                                    senderId = message.senderUserId.orEmpty(),
                                    text = (message.content as? TextMessage)?.text ?: text,
                                    sentTime = message.sentTime,
                                    isMine = true,
                                ),
                            )
                        }
                    },
                )
            }
        }
    }

    /** Loads one page of direct-channel history older than [beforeMillis]. */
    suspend fun history(peerUserId: String, beforeMillis: Long?, limit: Int = 40): List<NexconnMessage> {
        if (!isConnected) return emptyList()
        val anchor = beforeMillis ?: System.currentTimeMillis()
        return withTimeoutOrNull(HISTORY_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                DirectChannel(peerUserId).getMessagesAroundTime(
                    GetMessagesAroundTimeParams(anchor, limit, 0),
                    object : OperationHandler<List<Message>> {
                        override fun onResult(result: List<Message>?, error: NCError?) {
                            if (!continuation.isActive) return
                            if (error != null || result == null) {
                                continuation.resume(emptyList())
                                return
                            }
                            continuation.resume(
                                result.mapNotNull { message ->
                                    val id = message.messageId ?: return@mapNotNull null
                                    val text = (message.content as? TextMessage)?.text ?: return@mapNotNull null
                                    seen.add(id)
                                    NexconnMessage(
                                        messageId = id,
                                        peerUserId = peerUserId,
                                        senderId = message.senderUserId.orEmpty(),
                                        text = text,
                                        sentTime = message.sentTime,
                                        isMine = message.direction == MessageDirection.SEND,
                                    )
                                },
                            )
                        }
                    },
                )
            }
        } ?: emptyList()
    }

    fun sendTyping(peerUserId: String, typingMessageType: String = "text") {
        if (!isConnected) return
        runCatching { DirectChannel(peerUserId).sendTypingStatus(typingMessageType) }
    }

    fun markRead(peerUserId: String) {
        if (!isConnected) return
        runCatching {
            DirectChannel(peerUserId).syncConversationReadStatus(
                System.currentTimeMillis(),
                object : ErrorHandler {
                    override fun onError(error: NCError?) = Unit
                },
            )
        }
    }

    private companion object {
        const val HANDLER_ID = "makeout-chat"
        const val CONNECT_TIMEOUT_MS = 15_000L
        const val SEND_TIMEOUT_MS = 20_000L
        const val HISTORY_TIMEOUT_MS = 15_000L

        /** Never chase a rejected token more than once a minute. */
        const val TOKEN_REISSUE_INTERVAL_MS = 60_000L
    }
}
