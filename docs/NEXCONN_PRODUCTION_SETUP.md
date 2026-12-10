# Nexconn production setup

MakeOut uses the official Nexconn Android Chat SDK (`ai.nexconn.chat:chat`) as
its messaging transport, authenticated by Supabase sessions and authorised by
MakeOut's own mutual-match rules. Nothing in this document asks you to paste a
secret into chat, a Gradle file, or anything that is committed.

Everything below is split into **what is already done** and **what only you can
do in a dashboard**.

---

## 1. What is already configured

| Item | Where | Value |
| --- | --- | --- |
| Maven repository | `settings.gradle.kts` | `https://maven.nexconn.ai/repository/maven-releases/` (group `ai.nexconn.chat` only) |
| Chat SDK | `gradle/libs.versions.toml` | `ai.nexconn.chat:chat:26.4.2` — latest published; confirmed against the repository's `maven-metadata.xml` |
| Push SDK | `gradle/libs.versions.toml` | `ai.nexconn.chat:push-fcm:26.4.2` (same release train; its broken `android-rust-imsdk:libcore:unspecified` POM entry is excluded, the native libraries already ship in the chat AAR) |
| App Key | `local.properties` (git-ignored) | `makeout.nexconnAppKey` — a **public** client identifier |
| Data centre | `local.properties` | `makeout.nexconnAreaCode=SA` → `AreaCode.SA` in `NCEngine.initialize` |
| App Secret | Supabase function secrets | `NEXCONN_APP_SECRET` — server only, never in the app |
| Server API base | Supabase function secrets | `NEXCONN_API_BASE=https://api.sau-light-api.com` |
| Token endpoint | `supabase/functions/nexconn-token` | deployed |
| Webhook | `supabase/functions/nexconn-webhook` | deployed with `--no-verify-jwt` (Nexconn signs the request instead) |

### Why the data centre matters

`InitParams` defaults to `AreaCode.SG`. MakeOut's Nexconn application is
registered in **Saudi Arabia**, so connecting with the default would resolve
Singapore navigation servers and fail in a way that looks like invalid
credentials. `src/main/java/com/makeout/app/core/chat/NexconnRegion.kt` pins the
mapping and falls back to `SA`.

If you ever move the application to another centre in the Nexconn console, change
**both** places in the same commit:

1. `makeout.nexconnAreaCode` in `local.properties` (`BJ`, `SG`, `NA`, `SA`, `OM`),
2. `NEXCONN_API_BASE` in the function secrets (`https://api.<centre>-light-api.com`).

### Identity mapping

Each member gets one permanent Nexconn id: their Supabase UUID with the dashes
removed — 32 lowercase hex characters, which satisfies Nexconn's "alphanumeric,
max 64 bytes" rule and is not guessable or sequential.

`public.nexconn_user_mapping` stores `user_id → nexconn_user_id`. It has RLS on
and **no client policies**: only the service-role functions read or write it.
The token function records the row after Nexconn accepts the user, so the mapping
is created on first connect and never changes afterwards.

### Backend authorisation (the important part)

`nexconn-webhook` handles two events:

* `direct_channel:pre_messaging` — **synchronous**, runs before Nexconn delivers
  anything. It resolves both Nexconn ids to MakeOut members and returns
  `{"pass": 1}` only when a mutual match exists and is open, the conversation is
  not locked, neither member has blocked the other, and neither account is
  suspended. Otherwise it returns `{"pass": 0, "extra": "not_matched"}`, so
  messages cannot be delivered to someone you have not matched with even if the
  sender knows their Nexconn id. If the function errors it fails closed.
* `message:send` — mirrors the accepted direct message into `public.messages`
  (deterministic `client_message_id` derived from the Nexconn message id, so a
  retried webhook can never duplicate), updates `conversations.last_message_*`
  and writes receipts. That keeps the MakeOut conversation list, previews and
  unread counts exact while Nexconn carries the traffic.

Push is deliberately **not** sent by the mirror: `notify_new_message()` returns
early when `chat_push_provider = 'nexconn'`, so Nexconn's own FCM push is the only
notification and members never see the same message twice.

---

## 2. Set the App Secret (already done for this project)

If you ever rotate the secret in the Nexconn console, update it server-side only:

```bash
# Create a temporary file OUTSIDE the repository, e.g. in your temp folder
#   NEXCONN_APP_KEY=your-app-key
#   NEXCONN_APP_SECRET=your-new-secret
#   NEXCONN_API_BASE=https://api.sau-light-api.com
supabase secrets set --env-file /path/to/that/file
rm /path/to/that/file
```

Rotating the App Secret invalidates every existing Nexconn token. Members will
re-issue tokens on their next connection automatically (see §6).

Never put the secret in `local.properties`, `BuildConfig`, `google-services.json`,
an Android resource, or a commit.

---

## 3. Firebase and FCM (owner action)

Chat works without push. Notifications require all of this:

1. **Firebase console** → create or open the MakeOut project → **Add app** →
   Android → package name `com.makeout.app`. Download `google-services.json` and
   place it at `app/google-services.json`. The Gradle plugin is applied
   automatically when that file exists, so simply rebuilding enables Firebase.
2. **Firebase console** → ⚙ **Project settings** → **Service accounts** →
   **Generate new private key**. This JSON is a privileged server credential.
3. **Nexconn console** → your MakeOut app → **Application Identifier** →
   **Android** → **Google (FCM)** tab → **Authentication Method: Certificate** →
   upload that service-account JSON. Choose **Data Message** push method, and
   high priority only for messages that need it.
4. Rebuild and install on a device with Google Play services.

The app enables Nexconn push only when `FirebaseApp` actually initialised, so an
APK built without `google-services.json` does not spam FCM registration errors.

`app/google-services.json` and the service-account JSON are both git-ignored.
Never commit either.

---

## 4. Webhook registration (owner action)

1. **Nexconn console** → **Chat** → **Chat settings** → **Webhooks** → **Config**.
2. URL: `https://<project-ref>.functions.supabase.co/nexconn-webhook`
3. Subscribe to:
   * `direct_channel:pre_messaging` (match/block enforcement — *required*)
   * `message:send` (history mirroring — *required*)
4. Save.

`direct_channel:pre_messaging` is available on Chat Free and Pro plans, not on
Starter. If your plan does not include it, the mirroring still works but the
server-side authorisation step is unavailable — do not run Nexconn chat in
production without it.

Deliveries are signed with `sha1(AppSecret + Nonce + Timestamp)` in the
`AppKey` / `Nonce` / `Timestamp` / `Signature` headers. The function verifies the
signature and rejects requests older than five minutes.

---

## 5. Turn the transport on

Only after §3 and §4 are done and two real accounts have exchanged messages:

```sql
update public.application_configuration set value = '"nexconn"'::jsonb
 where key = 'chat_provider';
update public.application_configuration set value = 'true'::jsonb
 where key = 'nexconn_enabled';
update public.application_configuration set value = '"nexconn"'::jsonb
 where key = 'chat_push_provider';
```

To roll back instantly, set `nexconn_enabled` and `chat_provider` back to
`false` / `"supabase"` and `chat_push_provider` to `"supabase"`. The client keeps
both transports compiled in: when the SDK is not connected, sending and history
fall back to the Supabase RPCs, so a Nexconn outage never leaves members unable
to read their existing conversations.

The values are as of this release **not** switched on: see §8.

---

## 6. Token behaviour

* Tokens are issued per member by `nexconn-token`, never on the device.
* The client never sees the App Secret or the signing inputs.
* If Nexconn rejects a token (`TOKEN_INCORRECT`), `NexconnChatManager` fetches a
  fresh token and reconnects, at most once a minute, so an expired token heals
  itself without a restart and a permanently rejected token cannot loop.
* On logout the SDK disconnects and the manager returns to `IDLE`; the next
  account always issues its own token.
* The console currently issues permanent tokens. A finite validity period is
  recommended once available: set it in the console, and no app change is
  required because renewal already handles rejection.

---

## 7. Account deletion

`delete-account` removes the Supabase user, which cascades to
`nexconn_user_mapping`. Nexconn does not delete its own user records through this
flow; if you need the chat identity removed for a deletion request, delete the
user in the Nexconn console (User Management) when processing that request.

---

## 8. What is verified, and what is not

Verified in this environment:

* The credentials work against the **Saudi** endpoint. A signed
  `POST /v4/auth/access-token/issue` returned HTTP 200 with `code: 0` and a token
  whose navigation hosts are `*.sau.rongnav.com` / `*.sau.rongcfg.com` — proving
  both the signature contract and the data centre.
* `26.4.2` is the latest published `chat` and `push-fcm` version.
* `AreaCode` exposes `SA`; the region mapping is unit-tested.
* The deployed functions were probed through their public URLs with a real
  signed request: `direct_channel:pre_messaging` for two unmapped ids returns
  `{"pass":0,"extra":"not_matched"}`; the same event with a tampered
  signature returns 401; `message:send` for a non-member pair returns
  `unauthorized_conversation` and stores nothing; `nexconn-token` without a
  Supabase session returns 401.
* The app compiles and the JVM/Robolectric suite passes with the SDK and push
  plugin on the classpath.

**Not** verified, and not claimed:

* No two-device message exchange has been performed. There is no device attached
  to this environment (`adb devices` is empty), so the §13 test matrix in the
  request — send, receive, read receipts, typing, kill/reopen, push tap-through,
  account switching — has **not** been run.
* No Firebase project is configured, so no push has been delivered.
* The webhook has not received a real event; its signature check and both
  handlers are exercised only by code review, not by Nexconn.
* Consequently the transport is left **off** (`nexconn_enabled = false`,
  `chat_provider = "supabase"`): switching it on before the two-device test would
  replace a working Supabase chat with an unverified one.

## 9. Two-device test checklist (run before enabling)

| # | Step | Expected |
| --- | --- | --- |
| 1 | A signs in | `nexconn-token` returns a token referencing `sau` navigation hosts |
| 2 | B signs in | second, different Nexconn id |
| 3 | A and B match | conversation row exists |
| 4 | A sends a message | appears instantly on A, arrives on B |
| 5 | B replies | A receives without a refresh |
| 6 | Scroll back | older pages load, no duplicate bubbles |
| 7 | A leaves the chat open, B types | typing indicator appears |
| 8 | B opens the chat | unread count clears |
| 9 | Kill B's app, A sends | push arrives on B with the monogram icon |
| 10 | Tap the notification | deep-links into that conversation |
| 11 | C (not matched with A) sends to A's Nexconn id via server API | blocked by `pre_messaging`, never delivered |
| 12 | A blocks B, B sends | blocked |
| 13 | B logs out, C logs in | B's messages never appear for C |
| 14 | Airtel/airplane mode on, send | message stays pending, retry succeeds |
