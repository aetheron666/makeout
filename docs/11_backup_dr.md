# 11 · Backup and disaster recovery

## What is authoritative

| Data | Source of truth | Recoverable from |
| --- | --- | --- |
| Accounts | Supabase Auth (`auth.users`) | Supabase backups |
| Profiles, matches, messages | Postgres | Supabase backups / `pg_dump` |
| Photos | Object storage (OCI/R2) | Bucket versioning + local copies |
| Config | `application_configuration` | Migrations + seed |
| Secrets | Supabase secrets, local.properties | Password manager |

## Backup plan

**Database** — Supabase daily backups (Pro: 7-day PITR; Free: daily logical).
In addition, an off-platform logical dump keeps the project portable:

```bash
pg_dump "$DATABASE_URL" --no-owner --no-privileges \
  --exclude-schema=auth --exclude-schema=storage \
  -Fc -f makeout-$(date +%F).dump
```

Schedule it daily to storage outside Supabase (OCI bucket or the developer's
encrypted drive). Retention: 7 daily, 4 weekly, 12 monthly. Enforce encryption at
rest; the dump contains personal data.

**Object storage** — enable versioning on the OCI bucket. Lifecycle: keep
current versions indefinitely, non-current versions 30 days. Mirror a weekly
inventory (keys + sizes + checksums) into Postgres (`storage_inventory`) so a
restore can detect missing objects.

**Auth** — user identities are recreated by the same `pg_dump` of `auth` if
needed, but the practical path is Supabase's own backup. Keep the list of OAuth
client ids and SMTP settings in the runbook.

## Restore drill (quarterly)

1. Create a throwaway Supabase project.
2. `pg_restore --no-owner -d "$RESTORE_URL" makeout-latest.dump`.
3. Run `supabase/migrations` **only for objects not present** (schema is already
   in the dump). Verify `select count(*)` on the six core tables against the
   source.
4. Restore a sample of 50 objects into the test bucket and confirm
   `media-read` signs them.
5. Point a debug build at the restored project, sign in with a test account,
   open a chat, load a photo.
6. Record the wall-clock time. Target: **under 2 hours**, RPO 24 hours,
   RTO 4 hours.

## Failure scenarios

| Scenario | Impact | Response |
| --- | --- | --- |
| Database unavailable | No reads/writes; cached screens remain | Supabase status page; wait/restore; app shows an honest offline state |
| Realtime down | No live messages | REST send path still works; client reconnects and reconciles |
| Storage provider down | Images 404 | Placeholder gradients render; retry with cache-busting |
| SSV function down | Rewards not confirmed | Claims stay `pending`; user retries later; no false grant |
| Push down | Missed notifications | Inbox is the source of truth; badge updates on open |
| Accidental data deletion | Rows gone | PITR within window; otherwise daily dump |
| Leaked anon key | Public key is public by design | RLS is the control; rotate JWT secret only if service role leaks |
| Leaked service-role key | Full DB access | Rotate immediately in Supabase, revoke functions secrets, audit `admin_audit_log` |

## Data deletion guarantees

* Account deletion anonymises rows and deletes the auth user immediately.
* Media bytes are removed synchronously by `delete-account` and by the hourly
  janitor for individual photo deletions.
* Backups age out on their retention schedule; document that deleted accounts
  may persist in backups for up to 30 days and are never restored selectively
  into production without a deletion pass.

## Monitoring

* Supabase: database size, connections, slow queries, function error rate.
* AdMob SSV: alert if `verify-admob-ssv` 5xx rate > 1% for 10 minutes.
* Push: alert if FCM 401s appear (service account expired).
* Storage: alert at 80% of the tier limit.
* Client: Crashlytics on `AppError.Unknown` spikes.
