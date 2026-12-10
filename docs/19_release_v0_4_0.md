# v0.4.0 — discovery fix, honest demo data, notification outbox, Nexconn chat

Released: 2026-12-02 · `versionCode 7` · `versionName "0.4.0"`

This release fixes the profile-retrieval failure that emptied discovery, adds a
strictly-gated demo dataset so the empty product can be evaluated, moves every
like/match/message notification through a transactional outbox, and adds the
Nexconn Chat SDK as an opt-in transport behind the existing MakeOut chat UI.

Nothing from v0.3.2/v0.3.3 was removed: theme, auth, onboarding, discovery
layout, matching, chat UI, ads, caching, migration and constraints are intact.

---

## 1. P0 — discovery returned no profiles

### Root cause

Discovery calls `public_profile_json(p_viewer, p_target, p_rank)` where the
third argument is `count(*) over ()`, which PostgreSQL types as **`bigint`**.
The deployed function was declared with an **`integer`** third parameter
(`public_profile_json(uuid, uuid, integer)`). PostgreSQL has no implicit
`bigint → integer` cast for function resolution, so PostgREST answered:

```
function public.public_profile_json(uuid, uuid, bigint) does not exist
```

The client mapped that failure to the generic "Couldn't load profiles" card,
which is why a broken *feed query* looked like a broken *profile*.

### Fix

`supabase/migrations/20261202_v0_4_0_discovery_fix.sql`

* Declares `public_profile_json(uuid, uuid, bigint)` — the signature the feed
  actually calls — with `security definer` and a pinned `search_path`.
* Drops the stale `integer` overload so two contracts cannot drift again.
* Grants `execute` to `authenticated` only, and ends with
  `notify pgrst, 'reload schema'` so the PostgREST schema cache is rebuilt.

### Evidence

| Check | Result |
|---|---|
| `public_profile_json(uuid,uuid,bigint)` exists remotely | yes |
| `authenticated` has `execute` | yes |
| Old `integer` overload present | no (dropped) |
| Live RPC as a real user, before seeding | `{"profiles":[],"next_cursor":null}` — a **successful empty page**, not an error |
| Live RPC after seeding | 7 profiles, exactly matching that member's filters |

The empty page also proved the second P0 point: an empty result is a success.
`DiscoveryScreen` now renders the honest empty state ("You're all caught up")
with **Refresh**, **Adjust filters**, **Widen distance**, **Explore nearby** and
**Invite a friend**. The "Couldn't load profiles" card is only reachable from
`state.error`, i.e. `AppResult.Failure`. Unit tests pin both branches
(`DiscoveryEmptyStateTest`).

---

## 2. Demo data (gated, deterministic, non-fake)

18 synthetic profiles exist so a fresh project can be evaluated. They are never
"activity": there are **no fake likes, matches, messages or views**.

* `supabase/seed/demo_profiles.sql` — 18 profiles with UUID prefix
  `d0000000-…`, `is_demo = true`, `demo_seed_version = 'v0.4.0'`, 36 approved
  photos (2 each, UUID prefix `d1000000-…`), 76 interest links, and matching
  preference rows. Idempotent: re-running upserts, it does not duplicate.
* `supabase/seed/generate_demo_images.ps1` — deterministic generator for the 36
  JPEGs, uploaded to `makeout-media/<demoUuid>/photos/demo_<seq>_<n>.jpg`.
* Visibility is a single switch: `application_configuration.demo_profiles_enabled`
  (**default `false`**). It is `true` on this demo project only.
* Gates: `public_profile_json` (feed), `get_profile_by_id` (direct open),
  a `swipes_guard_demo` trigger (a real member cannot swipe a demo profile) and
  the `media-read` edge function (signed URLs for demo owners are refused while
  the flag is off). Turning the flag off removes them everywhere without
  deleting rows.

Verified remotely: 36 `storage.objects` across 18 owners, 18 demo profiles, 36
approved photos, `demo_profiles_enabled = true`, and **zero** demo
swipes/matches/messages. With the flag forced off, the feed returned 0 rows.

---

## 3. Notifications — outbox, dedupe, one sender per event

`supabase/migrations/20261203_v0_4_0_notification_outbox.sql`

* `public.notification_outbox` — one row per event, written in the **same
  transaction** as the like/match/message. RLS on, no policies: clients can
  neither read nor write it.
* Idempotency: `unique (recipient_id, event_type, dedupe_key)`. A reciprocal
  like does not emit a like notification; the match trigger owns **both** match
  notifications, so a pair gets exactly one match and one notification each.
* `claim_notification_outbox(uuid)` returns the row only to the worker that won
  (`pending → sending`), `finish_notification_outbox(uuid, status, error)` closes
  it. Claiming is why a duplicated webhook cannot double-send.
* `dispatch_notification_outbox()` (after-insert trigger) and
  `dispatch_due_notifications(limit)` (retry, re-claims rows stuck in `sending`
  for over 10 minutes) POST `{ outbox_id }` to `send-push` via `pg_net`.
* Triggers deployed: `swipes_notify_like`, `matches_notify`, `messages_notify`,
  `outbox_dispatch`.
* Ownership: chat pushes belong to **Nexconn** when
  `chat_push_provider = 'nexconn'`; likes/matches always use the custom FCM
  sender. The message trigger emits nothing when Nexconn owns chat, so no event
  is ever sent twice. This project still runs `chat_push_provider = 'supabase'`.
* `send-push` (`supabase/functions/send-push/index.ts`) claims the row, honours
  `notification_preferences` (match/message/like/view/security and message
  preview), resolves the conversation from `match_id` at delivery time, and
  deletes dead FCM tokens on 400/404.

Foreground: `RootViewModel` refreshes badge counts and announces only **deltas**
after the baseline refresh, so reopening the app never replays history. A
like/match rise shows a banner (`ActivityBanner`) that navigates to Likes or
Matches and auto-dismisses. Pure rule covered by `ActivityBannerTest`.

---

## 4. Nexconn Chat SDK

* Dependency: `ai.nexconn.chat:chat:26.4.2` from
  `https://maven.nexconn.ai/repository/maven-releases/`, wired in
  `settings.gradle.kts` + `gradle/libs.versions.toml`.
* Toolchain required by the AAR: Kotlin **2.2.21**, KSP **2.2.21-2.0.4**,
  Room **2.7.2**, Hilt **2.57.1** (older KSP/Room fail on the AAR's metadata).
* `NexconnChatManager` (singleton): initialize once per process, connect only
  after auth, `disconnect()` on logout/guest. `BuildConfig.NEXCONN_APP_KEY`
  comes from `local.properties` (`makeout.nexconnAppKey`); **blank disables the
  SDK** and Supabase chat stays active.
* Tokens are **server-issued only**: `supabase/functions/nexconn-token` signs
  `SHA1(appSecret + nonce + timestamp)` (hex, millisecond timestamp, headers
  `App-Key`/`Nonce`/`Timestamp`/`Signature`/`X-Request-ID`) and calls
  `POST /v4/auth/access-token/issue` with `{ userId, name }`. The App Secret
  never reaches the client. `nexconn_user_mapping` records
  `supabase_uuid → dashless id` for audit/backfill.
* Mapping: Nexconn id = Supabase UUID **without dashes** (`nexconnPeerId`,
  unit-tested). No peer in the local conversation cache → `null` → Supabase path.
* Routing in `MessagingRepositoryImpl`: send / history / markRead / realtime use
  Nexconn **only while `isConnected`**; any failure (token, connect, send,
  timeout, empty history) falls through to the existing `send_message` /
  `get_messages` RPCs. Direct channels exist only for conversations the server
  created from an active mutual match.
* The MakeOut chat UI is unchanged: optimistic rows, client-id dedupe, retry,
  receipts and typing all still come from the same local cache and flows.
* Enabled remotely: `nexconn_enabled = false`, `chat_provider = "supabase"` —
  the integration is shipped and dormant until credentials exist.

---

## 5. Migrations and functions actually deployed

| Artifact | Status |
|---|---|
| `20261202_v0_4_0_discovery_fix.sql` | applied remotely, verified |
| `20261203_v0_4_0_notification_outbox.sql` | applied remotely, verified |
| `20261204_v0_4_0_nexconn.sql` | applied remotely, verified |
| `20261205_v0_4_0_demo_gate.sql` | applied remotely, verified |
| `edge: send-push` | deployed (v2) |
| `edge: media-read` | deployed (demo-aware signed URLs) |
| `edge: nexconn-token` | deployed (returns 503 while disabled / no secrets) |

`supabase db query --remote` was used for the read-only checks;
`supabase functions deploy … --yes` printed
`Deployed Functions on project evznvxajasgbqrsqcibf: send-push, media-read, nexconn-token`.

---

## 6. Build

```
:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:bundleRelease
BUILD SUCCESSFUL in 7m   (exit 0)
```

| Artifact | Bytes | Package | Version | Signature |
|---|---|---|---|---|
| `app-debug.apk` | 110,927,112 | `com.makeout.app.debug` | 7 / 0.4.0 | debug |
| `app-release.apk` | 88,136,789 | `com.makeout.app` | 7 / 0.4.0 | `CN=Android Debug` |
| `app-release.aab` | 42,031,604 | — | 7 / 0.4.0 | — |

Tests: **154** JVM/Robolectric, 0 failures, 0 errors, 0 skipped (15 new:
`DiscoveryEmptyStateTest` ×5, `ActivityBannerTest` ×6, `NexconnPeerIdTest` ×4).

The release APK is much larger than v0.3.3 (5.9 MB → 88 MB) because the Nexconn
AAR ships its transport and native payloads. It is **debug-signed**: no
`keystore.properties` exists in this workspace. R8 prints Kotlin-metadata
warnings while shrinking the 2.2.21-compiled classes; the build completes and
the APK verifies, but a release build with a matching R8/AGP version is worth
revisiting before store submission.

---

## 7. What was **not** verified (no device, no third-party credentials)

1. **No FCM push was delivered.** There is no `google-services.json`, no FCM
   service account, and `application_configuration.push_function_url` is
   deliberately empty, so `dispatch_notification_outbox()` performs no HTTP
   call. The outbox rows, claim/finish functions and preferences filtering were
   verified in SQL; end-to-end delivery was not.
2. **No Nexconn token was issued and no chat message travelled over Nexconn.**
   There is no App Key/App Secret/API base yet, and `nexconn_enabled` is false.
   The signing algorithm was matched against the official SDK source, and the
   client compiles against 26.4.2, but live connect/send/receipt/typing are
   untested.
3. **No device screenshots.** `adb devices` is empty in this environment, so the
   new discovery empty state and the foreground banner were not captured on
   hardware. The empty/error split is covered by unit tests, not by pixels.
4. **Authenticated app-level run.** Discovery was verified through the
   authenticated RPC (real JWT), not by logging into the APK.
5. Demo photos are AI-generated placeholders; they are clearly demo data and are
   excluded from ordinary discovery when the flag is off.

## 8. Device checklist when hardware is available

1. Sign in, open Discovery with `demo_profiles_enabled = false` → honest empty
   state with the five actions, never the error card.
2. Turn the flag on → demo cards load, photos render, likes/match celebration
   work, and a demo profile cannot be matched into a fake conversation.
3. Like from a second real account → one `notification_outbox` row, one match,
   one banner, one FCM push per device.
4. Set `chat_push_provider = 'nexconn'` with real Nexconn secrets → chat push
   moves to Nexconn and the outbox emits no message rows.
5. Kill/restore the app → no replayed like/match banner.

## 9. Configuration required to activate the dormant pieces

* **FCM**: `FCM_SERVICE_ACCOUNT` (service-account JSON) as a function secret,
  `google-services.json` in `app/`, then set
  `application_configuration.push_function_url` and `push_service_key`.
* **Nexconn**: `NEXCONN_APP_KEY`, `NEXCONN_APP_SECRET`, `NEXCONN_API_BASE` as
  function secrets; `makeout.nexconnAppKey` in `local.properties`; then set
  `nexconn_enabled = true`, `chat_provider = 'nexconn'`,
  `chat_push_provider = 'nexconn'`.
* **Demo data**: set `demo_profiles_enabled = false` before a real launch.
