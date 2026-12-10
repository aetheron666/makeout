-- ===========================================================================
-- MakeOut :: 20261203 : v0.4.0 notification outbox
--
-- Every like/match/message notification is first written to a transactional
-- outbox in the same transaction as the event. A dispatcher (send-push) claims
-- exactly one outbox row, so retries and duplicate triggers cannot double-send.
--
-- Ownership of push per event type:
--   * chat messages : Nexconn when chat_push_provider = 'nexconn'
--                     (otherwise the custom FCM sender below)
--   * likes/matches : always the custom FCM sender
-- Nothing is ever sent by both providers for the same event.
-- ===========================================================================

-- ---------------------------------------------------------------------------
-- Outbox
-- ---------------------------------------------------------------------------
create table if not exists public.notification_outbox (
    id uuid primary key default gen_random_uuid(),
    recipient_id uuid not null references public.profiles (id) on delete cascade,
    event_type text not null,
    dedupe_key text not null unique,
    payload jsonb not null default '{}'::jsonb,
    status text not null default 'pending',
    attempts integer not null default 0,
    next_attempt_at timestamptz not null default now(),
    last_error text,
    created_at timestamptz not null default now(),
    sent_at timestamptz,
    constraint outbox_type_valid check (
        event_type in ('message', 'match', 'like', 'view', 'security')
    ),
    constraint outbox_status_valid check (
        status in ('pending', 'sending', 'sent', 'skipped', 'failed')
    )
);

create index if not exists outbox_due_idx
    on public.notification_outbox (next_attempt_at)
    where status = 'pending';
create index if not exists outbox_recipient_idx
    on public.notification_outbox (recipient_id, created_at desc);

alter table public.notification_outbox enable row level security;
-- Deliberately no policies: clients never read or write the outbox. Only
-- SECURITY DEFINER functions and the service role can touch it.

insert into public.application_configuration (key, value, description) values
    ('chat_push_provider', '"supabase"'::jsonb,
     'Who owns chat pushes: "supabase" (custom FCM) or "nexconn". Never both.'),
    ('push_function_url', '""'::jsonb,
     'Full URL of the send-push edge function. Empty disables push dispatch.'),
    ('push_service_key', '""'::jsonb,
     'Service-role bearer used by pg_net to call send-push. Set in dashboard only.')
on conflict (key) do nothing;

-- ---------------------------------------------------------------------------
-- Atomic claim used by send-push. Returns null when another worker won.
-- ---------------------------------------------------------------------------
create or replace function public.claim_notification_outbox(p_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_row public.notification_outbox;
begin
    update public.notification_outbox
    set status = 'sending',
        attempts = attempts + 1,
        last_error = null
    where id = p_id and status = 'pending'
    returning * into v_row;

    if not found then
        return null;
    end if;

    return to_jsonb(v_row);
end;
$$;

revoke all on function public.claim_notification_outbox(uuid) from public, anon, authenticated;
grant execute on function public.claim_notification_outbox(uuid) to service_role;

create or replace function public.finish_notification_outbox(
    p_id uuid,
    p_status text,
    p_error text default null
)
returns void
language plpgsql
security definer
set search_path = public
as $$
begin
    if p_status not in ('sent', 'skipped', 'failed', 'pending') then
        raise exception 'invalid_outbox_status' using errcode = '22023';
    end if;

    update public.notification_outbox
    set status = p_status,
        sent_at = case when p_status in ('sent', 'skipped') then now() else sent_at end,
        last_error = p_error,
        next_attempt_at = case
            when p_status = 'pending'
                then now() + make_interval(secs => least(3600, 30 * attempts * attempts))
            else next_attempt_at
        end
    where id = p_id;
end;
$$;

revoke all on function public.finish_notification_outbox(uuid, text, text)
    from public, anon, authenticated;
grant execute on function public.finish_notification_outbox(uuid, text, text)
    to service_role;

-- ---------------------------------------------------------------------------
-- Event triggers
-- ---------------------------------------------------------------------------

-- A first like notifies the recipient. A reciprocal like is not a "like"
-- notification: the match trigger below owns that event, so exactly one
-- notification is produced per pair.
create or replace function public.enqueue_like_notification()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    if new.action <> 'like' then
        return new;
    end if;

    -- A re-like of an already-liked row is a retry, not a new event.
    if tg_op = 'UPDATE' and old.action = 'like' then
        return new;
    end if;

    -- Reciprocal like: the match path will notify both members.
    if exists (
        select 1 from public.swipes s
        where s.swiper_id = new.target_id
          and s.target_id = new.swiper_id
          and s.action = 'like'
    ) then
        return new;
    end if;

    -- Demo profiles are fixtures, not people: never notify them.
    if exists (select 1 from public.profiles p where p.id = new.target_id and p.is_demo) then
        return new;
    end if;

    insert into public.notification_outbox (
        recipient_id, event_type, dedupe_key, payload
    ) values (
        new.target_id,
        'like',
        'like:' || new.id::text,
        jsonb_build_object('liker_id', new.swiper_id, 'swipe_id', new.id)
    )
    on conflict (dedupe_key) do nothing;

    return new;
exception when others then
    -- A notification must never fail the swipe itself.
    return new;
end;
$$;

drop trigger if exists swipes_notify_like on public.swipes;
create trigger swipes_notify_like
after insert or update of action on public.swipes
for each row
execute function public.enqueue_like_notification();

-- One match row per pair already exists (unique user_a,user_b). Enqueue one
-- row per member, keyed by match id, so a retried transaction cannot duplicate.
create or replace function public.enqueue_match_notifications()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    -- If a like push for either member was already queued, the match replaces it.
    update public.notification_outbox o
    set status = 'skipped',
        last_error = 'superseded_by_match',
        sent_at = now()
    where o.event_type = 'like'
      and o.status = 'pending'
      and (
          (o.recipient_id = new.user_a and o.payload ->> 'liker_id' = new.user_b::text)
          or (o.recipient_id = new.user_b and o.payload ->> 'liker_id' = new.user_a::text)
      );

    insert into public.notification_outbox (
        recipient_id, event_type, dedupe_key, payload
    ) values
        (
            new.user_a,
            'match',
            'match:' || new.id::text || ':' || new.user_a::text,
            jsonb_build_object('match_id', new.id, 'other_user_id', new.user_b)
        ),
        (
            new.user_b,
            'match',
            'match:' || new.id::text || ':' || new.user_b::text,
            jsonb_build_object('match_id', new.id, 'other_user_id', new.user_a)
        )
    on conflict (dedupe_key) do nothing;

    return new;
exception when others then
    return new;
end;
$$;

drop trigger if exists matches_notify on public.matches;
create trigger matches_notify
after insert on public.matches
for each row execute function public.enqueue_match_notifications();

-- Replace the old direct pg_net call. Messages now go through the outbox and
-- are skipped entirely when Nexconn owns chat push.
create or replace function public.notify_new_message()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
    v_recipient uuid;
    v_name text;
    v_provider text := public.app_config_text('chat_push_provider', 'supabase');
begin
    if v_provider = 'nexconn' then
        return new;
    end if;

    select user_id into v_recipient
    from public.conversation_members
    where conversation_id = new.conversation_id and user_id <> new.sender_id
    limit 1;

    if v_recipient is null then return new; end if;

    select display_name into v_name from public.profiles where id = new.sender_id;

    insert into public.notification_outbox (
        recipient_id, event_type, dedupe_key, payload
    ) values (
        v_recipient,
        'message',
        'message:' || new.id::text,
        jsonb_build_object(
            'conversation_id', new.conversation_id,
            'sender_name', v_name,
            'body', left(new.body, 120),
            'notification_id', new.id
        )
    )
    on conflict (dedupe_key) do nothing;

    return new;
exception when others then
    return new;
end;
$$;

-- ---------------------------------------------------------------------------
-- Dispatch: hand a freshly committed row to the trusted edge function.
-- send-push claims the row atomically, so a duplicate webhook is harmless.
-- ---------------------------------------------------------------------------
create or replace function public.dispatch_notification_outbox()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
    v_url text := public.app_config_text('push_function_url', '');
    v_key text := public.app_config_text('push_service_key', '');
begin
    if v_url = '' then return new; end if;

    perform net.http_post(
        url := v_url,
        headers := jsonb_build_object(
            'Content-Type', 'application/json',
            'Authorization', 'Bearer ' || v_key
        ),
        body := jsonb_build_object('outbox_id', new.id)
    );

    return new;
exception when others then
    return new;
end;
$$;

drop trigger if exists outbox_dispatch on public.notification_outbox;
create trigger outbox_dispatch
after insert on public.notification_outbox
for each row
when (new.status = 'pending' and new.next_attempt_at <= now())
execute function public.dispatch_notification_outbox();

-- Retry due rows (and reclaim rows stuck in 'sending' after a crash).
create or replace function public.dispatch_due_notifications(p_limit integer default 50)
returns integer
language plpgsql
security definer
set search_path = public
as $$
declare
    v_url text := public.app_config_text('push_function_url', '');
    v_key text := public.app_config_text('push_service_key', '');
    v_row record;
    v_count integer := 0;
begin
    if v_url = '' then return 0; end if;

    update public.notification_outbox
    set status = 'pending', last_error = 'worker_timeout'
    where status = 'sending' and created_at < now() - interval '10 minutes';

    for v_row in
        select id from public.notification_outbox
        where status = 'pending' and next_attempt_at <= now()
        order by next_attempt_at
        limit least(greatest(coalesce(p_limit, 50), 1), 200)
    loop
        perform net.http_post(
            url := v_url,
            headers := jsonb_build_object(
                'Content-Type', 'application/json',
                'Authorization', 'Bearer ' || v_key
            ),
            body := jsonb_build_object('outbox_id', v_row.id)
        );
        v_count := v_count + 1;
    end loop;

    return v_count;
end;
$$;

revoke all on function public.dispatch_due_notifications(integer)
    from public, anon, authenticated;
grant execute on function public.dispatch_due_notifications(integer)
    to service_role;

-- pg_cron is available on hosted Supabase. Schedule retries when it is; the
-- function is still callable manually on projects without pg_cron.
do $$
begin
    if exists (select 1 from pg_available_extensions where name = 'pg_cron') then
        create extension if not exists pg_cron;
    end if;

    if exists (select 1 from pg_extension where extname = 'pg_cron') then
        perform cron.schedule(
            'makeout-notification-retry',
            '* * * * *',
            'select public.dispatch_due_notifications();'
        );
    end if;
exception when others then
    -- Scheduling is an optimisation; never fail the migration for it.
    null;
end;
$$;
