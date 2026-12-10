-- ===========================================================================
-- MakeOut :: 0002 : performance indexes
-- The discovery hot path needs one cheap partial index; everything else is
-- covered by the per-table indexes in 0001.
-- ===========================================================================

-- Candidates for the discovery feed: complete, visible, not suspended.
create index if not exists profiles_discovery_idx
    on public.profiles (last_active_at desc)
    where onboarding_completed
      and is_discoverable
      and not discovery_paused
      and not is_suspended
      and deleted_at is null;

create index if not exists profiles_birth_date_idx on public.profiles (birth_date);
create index if not exists profiles_gender_idx on public.profiles (gender);
create index if not exists profiles_intent_idx on public.profiles (intent);

-- Fast reciprocal-like lookup when a swipe lands.
create index if not exists swipes_reciprocal_idx
    on public.swipes (swiper_id, target_id)
    where action = 'like';

-- Conversation inbox ordering per member.
create index if not exists conversations_inbox_idx
    on public.conversations (last_message_at desc nulls last, id);

-- Unread counting without scanning the whole thread.
create index if not exists receipts_unread_idx
    on public.message_receipts (user_id, state)
    where state <> 'read';

-- Admin dashboards.
create index if not exists reports_open_idx
    on public.user_reports (created_at desc) where status in ('open', 'reviewing');

-- ---------------------------------------------------------------------------
-- Housekeeping: drop expired discovery sessions and stale signed-URL rows.
-- Scheduled with pg_cron in Supabase (see docs/12_deployment.md).
-- ---------------------------------------------------------------------------
create or replace function public.prune_ephemeral_rows()
returns void
language sql
security definer
set search_path = public
as $$
    delete from public.discovery_sessions where expires_at < now() - interval '1 day';
    delete from public.storage_cleanup_queue where processed_at is not null and processed_at < now() - interval '30 days';
    delete from public.ad_reward_grants where expires_at < now() - interval '7 days';
$$;

revoke all on function public.prune_ephemeral_rows() from public, anon, authenticated;
