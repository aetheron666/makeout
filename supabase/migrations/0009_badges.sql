-- ===========================================================================
-- MakeOut :: 0009 : navigation badge counters
--
-- Badge numbers must come from real server events, survive app restarts and be
-- cheap to reconcile. One row per user stores when each inbox was last opened;
-- the counters are then a pure function of that timestamp and the event tables.
--
--   likes    : incoming likes created after likes_seen_at, not yet matched
--   matches  : matches created after matches_seen_at
--   messages : unread messages (created after the member's last_read_at)
--
-- Security: SECURITY DEFINER functions read other users' rows, so execute is
-- revoked from anon/public and granted to authenticated only. Every query is
-- scoped to auth.uid(); no caller-supplied user id is accepted.
-- ===========================================================================

create table if not exists public.badge_state (
    user_id uuid primary key references public.profiles (id) on delete cascade,
    likes_seen_at timestamptz not null default 'epoch',
    matches_seen_at timestamptz not null default 'epoch',
    updated_at timestamptz not null default now()
);

alter table public.badge_state enable row level security;

drop policy if exists badge_state_select_own on public.badge_state;
create policy badge_state_select_own on public.badge_state
    for select using (user_id = (select auth.uid()));

grant select on public.badge_state to authenticated;

-- ---------------------------------------------------------------------------
-- Counters
-- ---------------------------------------------------------------------------
create or replace function public.get_badge_counts()
returns jsonb
language sql
stable
security definer
set search_path = public
as $$
    with me as (
        select auth.uid() as uid
    ),
    seen as (
        select
            coalesce((select b.likes_seen_at from public.badge_state b, me where b.user_id = me.uid), 'epoch') as likes_seen_at,
            coalesce((select b.matches_seen_at from public.badge_state b, me where b.user_id = me.uid), 'epoch') as matches_seen_at
    )
    select jsonb_build_object(
        'likes', coalesce((
            select count(*)
            from public.swipes s, me, seen
            where s.target_id = me.uid
              and s.action = 'like'
              and s.created_at > seen.likes_seen_at
              and not public.blocked_between(s.swiper_id, me.uid)
              -- a reciprocal like already surfaced as a match, not a new like
              and not exists (
                  select 1 from public.matches m
                  where m.closed_at is null
                    and ((m.user_a = s.swiper_id and m.user_b = me.uid)
                      or (m.user_b = s.swiper_id and m.user_a = me.uid))
              )
        ), 0),
        'matches', coalesce((
            select count(*)
            from public.matches m, me, seen
            where m.closed_at is null
              and (m.user_a = me.uid or m.user_b = me.uid)
              and m.created_at > seen.matches_seen_at
        ), 0),
        'messages', coalesce((
            select count(*)
            from public.messages msg
            join public.conversation_members cm on cm.conversation_id = msg.conversation_id
            cross join me
            where cm.user_id = me.uid
              and msg.sender_id <> me.uid
              and msg.deleted_at is null
              and msg.created_at > cm.last_read_at
        ), 0)
    );
$$;

revoke all on function public.get_badge_counts() from public;
revoke all on function public.get_badge_counts() from anon;
grant execute on function public.get_badge_counts() to authenticated;
grant execute on function public.get_badge_counts() to service_role;

-- ---------------------------------------------------------------------------
-- Mark a section as read. Only "likes" and "matches" carry a seen watermark;
-- message unread state is owned by conversation_members.last_read_at.
-- ---------------------------------------------------------------------------
create or replace function public.mark_badges_seen(p_section text)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
    me uuid := auth.uid();
    now_ts timestamptz := clock_timestamp();
begin
    if me is null then
        raise exception 'not_authenticated' using errcode = '42501';
    end if;

    if p_section = 'likes' then
        insert into public.badge_state (user_id, likes_seen_at, matches_seen_at, updated_at)
        values (me, now_ts, 'epoch', now_ts)
        on conflict (user_id) do update
            set likes_seen_at = now_ts, updated_at = now_ts;
    elsif p_section = 'matches' then
        insert into public.badge_state (user_id, likes_seen_at, matches_seen_at, updated_at)
        values (me, 'epoch', now_ts, now_ts)
        on conflict (user_id) do update
            set matches_seen_at = now_ts, updated_at = now_ts;
    elsif p_section = 'messages' then
        update public.conversation_members
            set last_read_at = now_ts
            where user_id = me;
    else
        raise exception 'invalid_section' using errcode = '22023';
    end if;
end;
$$;

revoke all on function public.mark_badges_seen(text) from public;
revoke all on function public.mark_badges_seen(text) from anon;
grant execute on function public.mark_badges_seen(text) to authenticated;

-- ---------------------------------------------------------------------------
-- Realtime: badge counters reconcile from inserted likes and matches.
-- Guarded so re-running the migration is safe.
-- ---------------------------------------------------------------------------
do $$
begin
    begin
        alter publication supabase_realtime add table public.swipes;
    exception when duplicate_object then null;
    end;
    begin
        alter publication supabase_realtime add table public.matches;
    exception when duplicate_object then null;
    end;
end $$;
