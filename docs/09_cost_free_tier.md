# 09 · Cost model and free-tier fit

The design targets running a real, moderate-traffic product inside free tiers.
Every choice below is deliberate.

## Service map

| Need | Choice | Free tier (typical) | Notes |
| --- | --- | --- | --- |
| Auth | Supabase Auth | 50 000 MAU | Google OAuth + email OTP. |
| Database | Supabase Postgres | 500 MB, 2 projects | Schema is small; media never enters Postgres. |
| Realtime | Supabase Realtime | 200 concurrent, 2 M msgs/mo | Subscriptions only while a chat/inbox is open. |
| Media storage | OCI Object Storage (Always Free) | 20 GB, 10 TB egress/mo | Primary. Supabase Storage used in development. |
| Media CDN/egress | OCI | 10 TB/mo | Signed URLs keep the bucket private. |
| Email | Supabase built-in now; custom SMTP (e.g. Resend) for production | 2/hour project-wide now; provider quota when configured | OTP only. Production needs custom SMTP. |
| Push | Firebase Cloud Messaging | unlimited | Data-only messages. |
| Ads | AdMob | revenue | Rewarded + native; SSV verification. |
| Crash/analytics | Firebase Crashlytics / Analytics | free | No PII, no message content. |
| Hosting (functions) | Supabase Edge Functions | 500 K invocations/mo | media-read, SSV, push, delete, janitor. |

## Why not store images in Postgres

Three photo variants at ~500 KB for a 1080 px card would blow a 500 MB database
in under 400 users. Object storage plus signed URLs keeps the database to rows
only (a typical profile is < 4 KB).

## Capacity sketch

| Item | Per user | 10 000 users |
| --- | --- | --- |
| Profile + photos rows | ~4 KB | 40 MB |
| Objects (3 variants × 4 photos) | ~2.4 MB | 24 GB → needs OCI/paid tier |
| Messages (200/mo × 200 B) | ~40 KB/mo | 400 MB/mo → prune/archive |

The 20 GB OCI allowance holds roughly 8 000 fully photographed users. Beyond
that, storage is the first paid line item, and the compression pipeline (target
sizes, WebP, three variants) is what keeps that number as low as it is.

## Cost controls in code

* Compression targets a byte window per variant, not a fixed quality.
* `thumb` exists so lists never download a card-sized image.
* Realtime subscriptions are scoped and closed on screen exit.
* Push is per event, not per poll; the app polls only while waiting for an SSV
  confirmation (max 6 requests).
* Discovery pages are 20 rows with a cursor; no offset scans.
* `profile_views` is one row per viewer/target/day, not per impression.
* The janitor keeps storage from growing with deleted photos.
* Hourly index-friendly queries; no `SELECT *` in feed paths.

## What would cost money first

1. **Storage** past 20 GB (photos).
2. **Egress** past 10 TB (mostly feed images).
3. **Realtime** concurrent connections past 200 (chat-heavy growth).
4. **Database** past 500 MB if messages are never archived.

Mitigations already designed in: aggressive compression, thumb-first lists,
signed-URL caching for 1 hour, message pagination, and an archive job that can
move messages older than 12 months to cold storage when needed.
