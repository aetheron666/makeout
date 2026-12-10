# 02 · Data model (ER)

```mermaid
erDiagram
    auth_users ||--|| profiles : "id"
    profiles ||--o{ profile_photos : owns
    profiles ||--o{ profile_interests : selects
    interests ||--o{ profile_interests : tagged
    profiles ||--o{ swipes : acts
    profiles ||--o{ matches : "user_a / user_b"
    matches ||--o| conversations : opens
    conversations ||--o{ conversation_members : has
    conversations ||--o{ messages : contains
    messages ||--o{ message_receipts : tracks
    profiles ||--o{ profile_views : receives
    profiles ||--o{ blocks : blocks
    profiles ||--o{ reports : files
    profiles ||--o{ notification_devices : registers
    profiles ||--|| notification_preferences : configures
    profiles ||--o{ usage_daily : accrues
    profiles ||--o{ rewarded_ad_events : claims
    profiles ||--o{ storage_cleanup_queue : queues
    profiles ||--o{ moderation_actions : audited
```

## Tables

### `profiles`
One row per auth user, created by the `on_auth_user_created` trigger.

| Column | Notes |
| --- | --- |
| `id` | PK, FK to `auth.users(id)` on delete cascade. |
| `display_name` | 2–30 chars, validated by `is_valid_display_name()`. |
| `birth_date` | `date`, **revoked from client reads**; age is exposed instead. |
| `gender`, `discover_genders` | Enums / enum array. |
| `intent` | `dating` / `friendship` / `both`. |
| `bio`, `height_cm`, `marital_status`, `zodiac_sign`, `city` | Profile content. |
| `last_lat`, `last_lng`, `location` | Coordinates **revoked**; clients only get `distance_km`. |
| `is_discoverable`, `onboarding_completed`, `photo_approved_count` | Feed gating. |
| `is_verified`, `is_premium`, `is_suspended`, `suspended_reason` | Trust/moderation. |
| `last_active_at`, `deleted_at`, `created_at`, `updated_at` | Lifecycle. |

### `profile_photos`
`variants jsonb` maps `thumb`/`card`/`full` → storage key. `placeholder` holds the
`v1:<base64>` micro-thumbnail. `moderation_status` gates visibility;
`photo_approved_count` on the profile is maintained by trigger.

### `interests` / `profile_interests`
Catalogue (`slug`, `label`, `category`, `emoji`) with a join table. The app also
ships `assets/interests.json` so onboarding works offline; the catalogue is
reconciled on first successful load.

### `swipes`
`(actor_id, target_id)` unique, `action like|pass`, `created_at`. Swipes are the
durable record of intent; a match is created in the same transaction as the
reciprocal like (`submit_swipe`).

### `matches`
`user_a < user_b` enforced by check constraint, unique pair, `closed_at` for
unmatch, `conversation_id` set on creation. `matches_pair_unique` makes
duplicate matches impossible even under retries.

### `conversations` / `conversation_members` / `messages`
`conversation_members` carries `last_read_at` and `unread_count`.
`messages` has `client_id` (unique per conversation) for idempotent sends,
`status`, `edited_at`, `deleted_at`. `message_receipts` records per-recipient
delivery/read.

### `profile_views`
One row per viewer per target per day (`unique(viewer_id, target_id, viewed_on)`)
so view counts are stable and cheap.

### `usage_daily`
`(user_id, day)` with `likes_used`, `intros_used`, `bonus_likes`. Reset is
implicit: the row for today is the quota window.

### `rewarded_ad_events`
`claim_token` (unique), `placement`, `state` (`pending|verified|expired`),
`transaction_id`, `reward_units`, timestamps. Written by `create_ad_claim`,
finalised only by `grant_ad_reward` (service role).

### `notification_devices` / `notification_preferences`
FCM tokens per device (unique token) and per-user switches, including
`message_preview` which controls whether a push body contains message text.

### `blocks`, `reports`, `moderation_actions`, `admin_audit_log`
Safety records. Blocking is a single row; every read path checks
`blocked_between()`, and RPCs exclude blocked pairs before returning rows.

### `storage_cleanup_queue`
`object_key`, `user_id`, `created_at`, `processed_at`. Deletes are soft at the
database level and physical through the janitor.

## Helpers
`distance_km(lat1, lng1, lat2, lng2)` (haversine), `blocked_between(a, b)`,
`shares_match(a, b)`, `is_admin()`, `is_valid_display_name(text)`,
`app_config_int/text(key, default)`.

## Invariants
1. A user cannot swipe themselves (check constraint).
2. A match requires reciprocal likes — only `submit_swipe` inserts matches.
3. One match and one conversation per pair.
4. `photo_approved_count` only counts approved photos (trigger).
5. Deleting an account anonymises the profile and never leaves readable media.
