# 06 · Messaging and realtime

## Write path (idempotent)

```
ChatViewModel.send(text)
  → MessageRepository.sendMessage(conversationId, text, clientId = UUID)
      → optimistic row in Room (status = SENDING)
      → rpc.send_message(p_conversation, p_body, p_client_id)
          INSERT ... ON CONFLICT (conversation_id, client_id) DO NOTHING
          RETURNING * (or the existing row)
      → status = SENT, replace optimistic row
```

The `client_id` is generated once per composed message and reused on every
retry, so tapping "retry" after a timeout can never post twice. The unique
constraint is the guarantee; the client is not trusted to avoid duplicates.

Failures move the row to `FAILED` with a tap-to-retry affordance and the original
text preserved. The outbox survives process death because it lives in Room.

## Read path

`get_messages(conversation, cursor)` pages backwards by `created_at, id`.
`mark_messages_read` sets `last_read_at` and clears `unread_count` for the
caller. Read receipts are aggregated — the UI shows "Read" only when the other
member's `last_read_at` is at or after the message.

## Realtime

```
RealtimeClient (Ktor WebSockets)
  wss://<ref>.supabase.co/realtime/v1/websocket?apikey=...&access_token=...
  join topic "realtime:conversation:<id>"
      ← broadcast "message:new" { id, sender_id, body, created_at, client_id }
      ← broadcast "typing"     { user_id, until }
      ← broadcast "read"       { user_id, last_read_at }
```

* Subscribed only while a conversation is open, plus one inbox subscription for
  unread badges.
* Incoming messages are deduplicated by `id` and `client_id`, so the realtime
  echo of your own send is a no-op.
* Reconnect is exponential with jitter, capped at 30 s; on reconnect the client
  re-fetches the last page rather than trusting missed events.
* Typing is throttled to one event per 2 s and expires after 4 s. It is never
  persisted.
* Realtime is a latency optimisation, never the source of truth: every reconnect
  reconciles from Postgres.

## Push

`notify_new_message` (trigger) calls the `send-push` Edge Function via `pg_net`
with the recipient, conversation, sender name and a 120-character body preview.

The function:

1. checks `notification_preferences` (and hides the body when `message_preview`
   is off),
2. loads the recipient's FCM tokens,
3. signs a service-account JWT (RS256) and exchanges it for an access token,
4. sends an FCM v1 message with a data payload only,
5. deletes tokens that FCM reports as invalid.

`MakeOutMessagingService` builds the notification from the data payload, so
notification text is decided on-device and never contains more than the
preference allows. Channels: `messages`, `matches`, `activity`, `security`.

## Blocking

`block_user` writes the block and closes the match/conversation. Every read path
(`get_conversations`, `get_messages`, `send_message`, `get_discovery_feed`)
checks `blocked_between` first, so a block takes effect on the next request —
even if a socket is still open, sends are rejected server-side.

## Inbox

`get_conversations` returns one row per conversation with the other member's
name/photo, last message snippet, unread count and `last_active_at`. Search is
local over the loaded page. The story rail at the top shows recently active
matches, ordered by last message or match time.
