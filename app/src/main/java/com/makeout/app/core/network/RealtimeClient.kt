package com.makeout.app.core.network

import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

/** Events surfaced from a conversation Realtime channel. */
sealed interface RealtimeEvent {
    data class MessageInserted(val payload: JsonObject) : RealtimeEvent
    data class Typing(val userId: String, val displayName: String) : RealtimeEvent
    data class Subscribed(val channel: String) : RealtimeEvent
}

/**
 * Minimal Supabase Realtime (Phoenix) client for a single conversation channel.
 *
 * - Only subscribes while a chat screen is visible; the flow ends when the
 *   collector leaves, which closes the socket (no leaked subscriptions).
 * - Passes the user's JWT in the join payload so Postgres Changes respects RLS.
 * - Reconnects with capped exponential backoff and re-joins.
 */
@Singleton
class RealtimeClient @Inject constructor(
    private val config: SupabaseConfig,
    private val http: HttpClient,
    private val json: Json,
) {
    fun conversationStream(
        conversationId: String,
        accessToken: String,
    ): Flow<RealtimeEvent> = callbackFlow {
        val wsBase = config.realtimeUrl
        if (!config.isConfigured || wsBase == null) {
            close()
            return@callbackFlow
        }

        val topic = "realtime:public:messages:conversation=$conversationId"
        val typingTopic = "realtime:public:typing:$conversationId"
        val url = "$wsBase?apikey=${config.anonKey}&vsn=1.0.0"

        val worker = launch {
            var attempt = 0
            while (isActive) {
                try {
                    http.webSocket(urlString = url) {
                        attempt = 0
                        var ref = 0

                        fun nextRef(): String = (++ref).toString()

                        send(Frame.Text(joinPayload(topic, conversationId, accessToken, nextRef())))
                        send(Frame.Text(joinPayload(typingTopic, conversationId, accessToken, nextRef(), typingOnly = true)))
                        trySend(RealtimeEvent.Subscribed(topic))

                        val heartbeat = launch {
                            while (isActive) {
                                delay(25_000)
                                send(
                                    Frame.Text(
                                        buildJsonObject {
                                            put("topic", "phoenix")
                                            put("event", "heartbeat")
                                            put("payload", buildJsonObject { })
                                            put("ref", nextRef())
                                        }.toString(),
                                    ),
                                )
                            }
                        }

                        for (frame in incoming) {
                            if (frame is Frame.Text) {
                                decode(frame.readText())?.let { trySend(it) }
                            }
                        }
                        heartbeat.cancel()
                    }
                } catch (t: Throwable) {
                    if (!isActive) break
                    attempt = min(attempt + 1, 5)
                    delay(1_000L * (1 shl attempt))
                }
            }
        }

        awaitClose { worker.cancel() }
    }

    /**
     * Emits whenever a like or match involving [userId] is inserted.
     *
     * Used only as a reconciliation trigger for navigation counters: the payload
     * is ignored on purpose so duplicate or out-of-order events are harmless.
     */
    fun badgeStream(userId: String, accessToken: String): Flow<Unit> = callbackFlow {
        val wsBase = config.realtimeUrl
        if (!config.isConfigured || wsBase == null || userId.isBlank()) {
            close()
            return@callbackFlow
        }
        val topic = "realtime:public:badges:$userId"
        val url = "$wsBase?apikey=${config.anonKey}&vsn=1.0.0"

        val worker = launch {
            var attempt = 0
            while (isActive) {
                try {
                    http.webSocket(urlString = url) {
                        attempt = 0
                        var ref = 0
                        fun nextRef(): String = (++ref).toString()

                        val payload = buildJsonObject {
                            put("topic", topic)
                            put("event", "phx_join")
                            put(
                                "payload",
                                buildJsonObject {
                                    put("access_token", accessToken)
                                    put(
                                        "config",
                                        buildJsonObject {
                                            put("broadcast", buildJsonObject { put("self", false) })
                                            put("presence", buildJsonObject { put("key", "") })
                                            putJsonArray("postgres_changes") {
                                                add(
                                                    buildJsonObject {
                                                        put("event", "INSERT")
                                                        put("schema", "public")
                                                        put("table", "swipes")
                                                        put("filter", "target_id=eq.$userId")
                                                    },
                                                )
                                                add(
                                                    buildJsonObject {
                                                        put("event", "INSERT")
                                                        put("schema", "public")
                                                        put("table", "matches")
                                                        put("filter", "user_a=eq.$userId")
                                                    },
                                                )
                                                add(
                                                    buildJsonObject {
                                                        put("event", "INSERT")
                                                        put("schema", "public")
                                                        put("table", "matches")
                                                        put("filter", "user_b=eq.$userId")
                                                    },
                                                )
                                            }
                                        },
                                    )
                                },
                            )
                            put("ref", nextRef())
                        }
                        send(Frame.Text(payload.toString()))

                        val heartbeat = launch {
                            while (isActive) {
                                delay(25_000)
                                send(
                                    Frame.Text(
                                        buildJsonObject {
                                            put("topic", "phoenix")
                                            put("event", "heartbeat")
                                            put("payload", buildJsonObject { })
                                            put("ref", nextRef())
                                        }.toString(),
                                    ),
                                )
                            }
                        }

                        for (frame in incoming) {
                            if (frame is Frame.Text) {
                                val event = runCatching {
                                    json.parseToJsonElement(frame.readText()).jsonObject["event"]
                                        ?.jsonPrimitive?.content
                                }.getOrNull()
                                if (event == "postgres_changes") trySend(Unit)
                            }
                        }
                        heartbeat.cancel()
                    }
                } catch (t: Throwable) {
                    if (!isActive) break
                    attempt = min(attempt + 1, 5)
                    delay(1_000L * (1 shl attempt))
                }
            }
        }

        awaitClose { worker.cancel() }
    }

    private fun joinPayload(
        topic: String,
        conversationId: String,
        accessToken: String,
        ref: String,
        typingOnly: Boolean = false,
    ): String = buildJsonObject {
        put("topic", topic)
        put("event", "phx_join")
        put(
            "payload",
            buildJsonObject {
                put("access_token", accessToken)
                put(
                    "config",
                    buildJsonObject {
                        put("broadcast", buildJsonObject { put("self", false); put("ack", false) })
                        put("presence", buildJsonObject { put("key", "") })
                        if (!typingOnly) {
                            putJsonArray("postgres_changes") {
                                add(
                                    buildJsonObject {
                                        put("event", "INSERT")
                                        put("schema", "public")
                                        put("table", "messages")
                                        put("filter", "conversation_id=eq.$conversationId")
                                    },
                                )
                            }
                        }
                    },
                )
            },
        )
        put("ref", ref)
    }.toString()

    private fun decode(raw: String): RealtimeEvent? = runCatching {
        val root = json.parseToJsonElement(raw).jsonObject
        when (root["event"]?.jsonPrimitive?.content) {
            "postgres_changes" -> {
                val payload = root["payload"]?.jsonObject ?: return null
                val data = payload["data"]?.jsonObject ?: return null
                val record = data["record"]?.jsonObject
                if (record != null) RealtimeEvent.MessageInserted(record) else null
            }
            "broadcast" -> {
                val payload = root["payload"]?.jsonObject ?: return null
                if (payload["event"]?.jsonPrimitive?.content != "typing") return null
                val data = payload["payload"]?.jsonObject ?: return null
                RealtimeEvent.Typing(
                    userId = data["user_id"]?.jsonPrimitive?.content.orEmpty(),
                    displayName = data["display_name"]?.jsonPrimitive?.content.orEmpty(),
                )
            }
            else -> null
        }
    }.getOrNull()
}
