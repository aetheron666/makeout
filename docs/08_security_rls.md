# 08 · Security and Row Level Security

## Principles

1. The anon key is public. Every table is protected by RLS; the anon key gains
   nothing beyond what policies allow.
2. Clients read *their own* rows directly. Everything about other users comes
   from `SECURITY DEFINER` functions that return only safe projections.
3. Mutations that touch more than one table happen inside a function, so a
   partial write is impossible.
4. Service-role operations live only in Edge Functions, never in the app.
5. Migrations are the only way schema changes happen (`supabase/migrations`).

## Policy summary

| Table | Policy |
| --- | --- |
| `profiles` | `select` own row, or a row the caller shares an active match with. `update` own row (columns restricted by trigger/grants). No client insert/delete. |
| `profile_photos` | `select` own photos, or photos of matched/visible profiles via RPC. Writes through RPC only. |
| `swipes` | `select` own swipes. Insert through `submit_swipe`. |
| `matches` | `select` where `auth.uid() in (user_a, user_b)`. Insert through `submit_swipe`. |
| `conversations` / `conversation_members` | `select` where the caller is a member. |
| `messages` | `select`/`insert` only for members of the conversation; insert additionally requires no block between members. |
| `profile_views` | `select` own views received; insert through `record_profile_view`. |
| `usage_daily`, `rewarded_ad_events` | `select` own rows. Writes via RPC. |
| `notification_devices`, `notification_preferences` | `select`/`insert`/`update`/`delete` own rows only. |
| `blocks`, `reports` | `select`/`insert` own rows. |
| `moderation_actions`, `admin_audit_log` | admin only (`is_admin()`). |
| `application_configuration` | admin only; clients read values through functions. |

## Column-level protection

Even for the caller's own row, these columns are revoked from `authenticated`:

* `birth_date` — the app receives `age` instead.
* `last_lat`, `last_lng`, `location` — the app receives `distance_km` only.
* `email`, `phone` — never stored in `profiles` at all.

`REVOKE SELECT (birth_date, last_lat, last_lng) ON profiles FROM authenticated`
is in `0003_rls.sql`; `get_my_profile` and `get_profile_by_id` build their JSON
explicitly, so adding a column can never leak accidentally.

## Function hardening

Every function:

* declares `SECURITY DEFINER` and `SET search_path = public, pg_temp`,
* derives the caller from `auth.uid()` — a user id parameter is never trusted,
* re-checks block state and membership before returning or writing,
* raises typed errors (`rate_limited`, `not_allowed`, `blocked`, `not_found`)
  that the client maps to `AppError`.

`grant_ad_reward` is additionally restricted:
`REVOKE EXECUTE ... FROM public, anon, authenticated; GRANT EXECUTE ... TO service_role`.

## Data minimisation

* No email, phone or exact coordinates in any client-readable projection.
* Distance is rounded to 100 m below 1 km, 0.1 km below 10 km.
* Presence is a coarse label ("Active 12m ago").
* Message previews in push respect `message_preview`.
* Analytics events never include message content, names or photos.

## Transport and device

* HTTPS only; cleartext traffic is disabled in the manifest.
* Tokens live in encrypted DataStore, keyed by Android Keystore.
* Screenshots are blocked on chat, auth and profile-edit screens
  (`FLAG_SECURE`) so OTPs and private messages don't land in the recents preview.
* Login credentials and OTPs are never logged; a debug-only logger redacts
  `Authorization`, `apikey` and any `token` field.
* Exported components: only `MainActivity` (launcher + OAuth deep link) and the
  FCM service, both with explicit intent filters.

## Abuse controls

* Daily like/intro limits (`usage_daily`), enforced in the function.
* Report + block are always available and take effect immediately.
* New accounts cannot appear in discovery until a photo is approved.
* Repeated reports escalate to `moderation_actions`; suspension removes the
  profile from every read path.
* Rate limiting on `send_message` (per conversation, per minute) inside SQL.

## Secrets

Nothing secret is in the repository. `local.properties` is git-ignored;
`google-services.json` is optional and git-ignored; Edge Function secrets are set
with `supabase secrets set`; `.env.example` documents the names only.
