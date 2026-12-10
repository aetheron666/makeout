-- ============================================================================
-- MakeOut v0.8.0 — Paid Super Likes, 30-Heart unlock, consent-controlled
-- approximate location sharing and legal-consent records.
--
-- Additive and idempotent. No existing table is dropped and no member data is
-- rewritten. The single wallet (`heart_wallets`) and its append-only ledger
-- (`heart_transactions`) remain the only balance. Every balance change below
-- happens inside one SECURITY DEFINER transaction that re-checks auth.uid(),
-- takes a per-sender advisory lock and locks the wallet row FOR UPDATE.
--
-- Pricing (server-side source of truth: `heart_features`):
--   * first Super Like in a rolling 7-day window       free
--   * every later Super Like                          30 Hearts
--   * unlock one unique incoming Like                 30 Hearts
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1. Catalogue values
-- ---------------------------------------------------------------------------
insert into public.heart_features
    (feature_key, enabled, heart_cost, reward_amount, daily_limit, cooldown_seconds, description)
values
    ('super_like',  true, 30, 0, null, 0, 'Extra Super Like after the free weekly one (30 Hearts)'),
    ('unlock_like', true, 30, 0, null, 0, 'Unlock one person who liked you for 30 Hearts')
on conflict (feature_key) do update
set enabled = excluded.enabled,
    heart_cost = excluded.heart_cost,
    description = excluded.description;

-- Ledger vocabulary gains the two Super Like outcomes. The BEFORE INSERT
-- trigger from v0.7.0 keeps mapping legacy names, so older functions still work.
alter table public.heart_transactions
    drop constraint if exists heart_tx_type_valid;
alter table public.heart_transactions
    add constraint heart_tx_type_valid check (
        transaction_type in (
            'daily_signup_reward',
            'rewarded_ad_credit',
            'purchase_credit',
            'incoming_like_unlock',
            'super_like_free',
            'super_like_paid',
            'profile_boost_spend',
            'admin_adjustment',
            'refund',
            'adjustment'
        )
    );

-- ---------------------------------------------------------------------------
-- 2. Super Like event bookkeeping
-- ---------------------------------------------------------------------------
alter table public.super_like_events
    add column if not exists hearts_spent integer not null default 0,
    add column if not exists heart_transaction_id uuid
        references public.heart_transactions (id) on delete set null;

alter table public.super_like_events
    drop constraint if exists super_like_hearts_non_negative;
alter table public.super_like_events
    add constraint super_like_hearts_non_negative check (hearts_spent >= 0);

create index if not exists super_like_sender_target_idx
    on public.super_like_events (sender_user_id, recipient_user_id, created_at desc);

-- ---------------------------------------------------------------------------
-- 3. Status: free entitlement plus the live paid price and balance
-- ---------------------------------------------------------------------------
create or replace function public.super_like_status()
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_days integer := public.app_config_int('super_like_window_days', 7);
    v_last timestamptz;
    v_next timestamptz;
    v_cost integer;
    v_balance integer;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select max(created_at) into v_last
    from public.super_like_events
    where sender_user_id = v_user
      and entitlement_type = 'free_weekly';

    v_next := case when v_last is null then null else v_last + make_interval(days => v_days) end;

    select coalesce(heart_cost, 30) into v_cost
    from public.heart_features where feature_key = 'super_like';

    select balance into v_balance
    from public.heart_wallets where user_id = v_user;

    return jsonb_build_object(
        'available', v_next is null or v_next <= now(),
        'next_available_at', case when v_next is null or v_next <= now() then null else v_next end,
        'last_used_at', v_last,
        'window_days', v_days,
        'paid_cost', coalesce(v_cost, 30),
        'hearts_balance', coalesce(v_balance, 0)
    );
end;
$$;

-- ---------------------------------------------------------------------------
-- 4. send_super_like: free first, then exactly 30 Hearts
--
-- Concurrency:
--   * a transaction-scoped advisory lock per sender serialises every request
--     from that member, so two simultaneous calls see the same entitlement;
--   * the wallet row is locked FOR UPDATE before it moves;
--   * the ledger's UNIQUE (user_id, idempotency_key) is the final guard.
--
-- A repeat call for the same recipient is a free no-op: it returns the
-- original event and never charges again, even with a new idempotency key.
-- A failed call writes nothing: all refusal paths return before any insert.
-- ---------------------------------------------------------------------------
create or replace function public.send_super_like(
    p_recipient uuid,
    p_idempotency_key text
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_key text := btrim(coalesce(p_idempotency_key, ''));
    v_target public.profiles;
    v_days integer := public.app_config_int('super_like_window_days', 7);
    v_last timestamptz;
    v_next timestamptz;
    v_free boolean;
    v_existing public.super_like_events;
    v_event_id uuid;
    v_match_id uuid;
    v_conversation_id uuid;
    v_matched boolean := false;
    v_user_a uuid;
    v_user_b uuid;
    v_recent integer;
    v_limit integer := public.app_config_int('swipe_rate_per_minute', 120);
    v_cost integer;
    v_wallet public.heart_wallets;
    v_balance integer;
    v_tx_id uuid;
    v_hearts integer := 0;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if p_recipient is null or p_recipient = v_user then
        raise exception 'cannot_super_like_self' using errcode = '22023';
    end if;
    if char_length(v_key) < 8 or char_length(v_key) > 80 then
        raise exception 'invalid_idempotency_key' using errcode = '22023';
    end if;

    -- One in-flight Super Like per sender. Concurrent requests queue here.
    perform pg_advisory_xact_lock(hashtextextended(v_user::text || ':superlike', 0));

    -- Exact retry of an operation we already completed.
    select * into v_existing
    from public.super_like_events
    where sender_user_id = v_user and idempotency_key = v_key;

    if found then
        select coalesce(balance, 0) into v_balance
        from public.heart_wallets where user_id = v_user;
        return jsonb_build_object(
            'ok', true,
            'duplicate', true,
            'matched', v_existing.matched,
            'match_id', v_existing.match_id,
            'entitlement_type', v_existing.entitlement_type,
            'hearts_spent', v_existing.hearts_spent,
            'balance', coalesce(v_balance, 0),
            'next_available_at', (
                select case when max(created_at) is null then null
                       else max(created_at) + make_interval(days => v_days) end
                from public.super_like_events
                where sender_user_id = v_user and entitlement_type = 'free_weekly'
            )
        );
    end if;

    -- Already Super Liked this person: never charge a second time.
    select * into v_existing
    from public.super_like_events
    where sender_user_id = v_user and recipient_user_id = p_recipient
    order by created_at asc
    limit 1;

    if found then
        select coalesce(balance, 0) into v_balance
        from public.heart_wallets where user_id = v_user;
        return jsonb_build_object(
            'ok', true,
            'duplicate', true,
            'matched', v_existing.matched,
            'match_id', v_existing.match_id,
            'entitlement_type', v_existing.entitlement_type,
            'hearts_spent', 0,
            'balance', coalesce(v_balance, 0),
            'next_available_at', (
                select case when max(created_at) is null then null
                       else max(created_at) + make_interval(days => v_days) end
                from public.super_like_events
                where sender_user_id = v_user and entitlement_type = 'free_weekly'
            )
        );
    end if;

    select * into v_target
    from public.profiles
    where id = p_recipient and deleted_at is null and not is_suspended;

    if not found then
        return jsonb_build_object('ok', false, 'code', 'profile_unavailable');
    end if;
    if public.blocked_between(v_user, p_recipient) then
        return jsonb_build_object('ok', false, 'code', 'blocked');
    end if;
    if not v_target.onboarding_completed or v_target.photo_approved_count = 0 then
        return jsonb_build_object('ok', false, 'code', 'profile_incomplete');
    end if;

    select count(*) into v_recent
    from public.swipes
    where swiper_id = v_user and created_at > now() - interval '1 minute';
    if v_recent > v_limit then
        return jsonb_build_object('ok', false, 'code', 'rate_limited');
    end if;

    select max(created_at) into v_last
    from public.super_like_events
    where sender_user_id = v_user and entitlement_type = 'free_weekly';

    v_next := case when v_last is null then null else v_last + make_interval(days => v_days) end;
    v_free := v_next is null or v_next <= now();

    perform public.ensure_heart_wallet(v_user);
    select * into v_wallet from public.heart_wallets where user_id = v_user for update;
    v_balance := coalesce(v_wallet.balance, 0);

    if not v_free then
        select coalesce(heart_cost, 30) into v_cost
        from public.heart_features where feature_key = 'super_like';

        if not found or v_cost is null or v_cost <= 0 then
            return jsonb_build_object(
                'ok', false,
                'code', 'feature_disabled',
                'next_available_at', v_next
            );
        end if;

        if v_balance < v_cost then
            return jsonb_build_object(
                'ok', false,
                'code', 'insufficient_hearts',
                'balance', v_balance,
                'cost', v_cost,
                'next_available_at', v_next
            );
        end if;

        -- Deduct before recording the event. Any later failure aborts the
        -- function, which rolls this back in the same transaction.
        v_balance := v_balance - v_cost;
        v_hearts := v_cost;

        update public.heart_wallets
        set balance = v_balance,
            lifetime_spent = lifetime_spent + v_cost,
            updated_at = now()
        where user_id = v_user;

        insert into public.heart_transactions (
            user_id, transaction_type, amount, balance_after,
            reference_type, reference_id, idempotency_key, description
        ) values (
            v_user, 'super_like_paid', -v_cost, v_balance,
            'profile', p_recipient::text,
            'superlike:' || v_user::text || ':' || p_recipient::text,
            format('Super Like: %s Hearts', v_cost)
        )
        on conflict (user_id, idempotency_key) do nothing
        returning id into v_tx_id;

        if v_tx_id is null then
            -- The ledger already recorded this exact spend: treat as a retry.
            select * into v_existing from public.super_like_events
            where sender_user_id = v_user and recipient_user_id = p_recipient
            limit 1;
            return jsonb_build_object(
                'ok', true,
                'duplicate', true,
                'matched', coalesce(v_existing.matched, false),
                'match_id', v_existing.match_id,
                'entitlement_type', coalesce(v_existing.entitlement_type, 'paid_hearts'),
                'hearts_spent', 0,
                'balance', v_balance
            );
        end if;
    end if;

    -- A Super Like is also a Like and participates in normal mutual-match rules.
    insert into public.swipes (swiper_id, target_id, action)
    values (v_user, p_recipient, 'like')
    on conflict (swiper_id, target_id) do update set action = 'like', created_at = now();

    if exists (
        select 1 from public.swipes s
        where s.swiper_id = p_recipient and s.target_id = v_user and s.action = 'like'
    ) then
        v_user_a := least(v_user, p_recipient);
        v_user_b := greatest(v_user, p_recipient);

        insert into public.matches (user_a, user_b) values (v_user_a, v_user_b)
        on conflict (user_a, user_b) do nothing;

        select id into v_match_id from public.matches
        where user_a = v_user_a and user_b = v_user_b;

        insert into public.conversations (match_id) values (v_match_id)
        on conflict (match_id) do nothing;

        select id into v_conversation_id from public.conversations where match_id = v_match_id;

        insert into public.conversation_members (conversation_id, user_id)
        values (v_conversation_id, v_user_a), (v_conversation_id, v_user_b)
        on conflict (conversation_id, user_id) do nothing;

        v_matched := true;
    end if;

    insert into public.super_like_events (
        sender_user_id, recipient_user_id, entitlement_type, idempotency_key,
        match_id, matched, hearts_spent, heart_transaction_id
    ) values (
        v_user, p_recipient,
        case when v_free then 'free_weekly'::public.super_like_entitlement
             else 'paid_hearts'::public.super_like_entitlement end,
        v_key, v_match_id, v_matched, v_hearts, v_tx_id
    )
    returning id into v_event_id;

    insert into public.notification_outbox (recipient_id, event_type, dedupe_key, payload)
    values (
        p_recipient,
        'like',
        'super_like:' || v_event_id::text,
        jsonb_build_object(
            'super_like', true,
            'super_like_id', v_event_id,
            'liker_id', v_user,
            'match_id', v_match_id
        )
    )
    on conflict (dedupe_key) do nothing;

    return jsonb_build_object(
        'ok', true,
        'duplicate', false,
        'matched', v_matched,
        'match_id', v_match_id,
        'conversation_id', v_conversation_id,
        'event_id', v_event_id,
        'entitlement_type', case when v_free then 'free_weekly' else 'paid_hearts' end,
        'hearts_spent', v_hearts,
        'balance', v_balance,
        'next_available_at', case
            when v_free then now() + make_interval(days => v_days)
            else v_next
        end,
        'window_days', v_days
    );
end;
$$;

revoke all on function public.send_super_like(uuid, text) from public, anon;
grant execute on function public.send_super_like(uuid, text) to authenticated;

-- ---------------------------------------------------------------------------
-- 5. Incoming Like unlock stays exactly-once; price comes from the catalogue
--    (now 30). Re-assert the wrapper's contract.
-- ---------------------------------------------------------------------------
create or replace function public.unlock_incoming_like(
    p_liker uuid,
    p_idempotency_key text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_result jsonb;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if p_liker is null or p_liker = v_user then
        return jsonb_build_object('ok', false, 'code', 'invalid_target');
    end if;

    perform pg_advisory_xact_lock(
        hashtextextended(v_user::text || ':' || p_liker::text || ':unlock', 0)
    );

    v_result := public.unlock_liker_with_hearts(p_liker);
    return v_result;
end;
$$;

revoke all on function public.unlock_incoming_like(uuid, text) from public, anon;
grant execute on function public.unlock_incoming_like(uuid, text) to authenticated;

-- ---------------------------------------------------------------------------
-- 6. Consent-controlled approximate location sharing
--
-- Sharing is OFF by default. The audience is one of:
--   'everyone'  — any eligible member who may see the profile
--   'matches'   — an active mutual match only
--   'selected'  — an explicit, revocable allowlist
-- The backend, not the UI, decides whether a viewer may see the marker.
-- ---------------------------------------------------------------------------
create table if not exists public.location_sharing (
    user_id uuid primary key references public.profiles (id) on delete cascade,
    enabled boolean not null default false,
    audience text not null default 'matches',
    consent_at timestamptz,
    updated_at timestamptz not null default now(),
    constraint location_audience_valid check (audience in ('everyone', 'matches', 'selected'))
);

create table if not exists public.location_sharing_allowlist (
    owner_id uuid not null references public.profiles (id) on delete cascade,
    viewer_id uuid not null references public.profiles (id) on delete cascade,
    created_at timestamptz not null default now(),
    primary key (owner_id, viewer_id),
    constraint location_allowlist_no_self check (owner_id <> viewer_id)
);

create index if not exists location_allowlist_viewer_idx
    on public.location_sharing_allowlist (viewer_id);

alter table public.location_sharing enable row level security;
alter table public.location_sharing_allowlist enable row level security;

drop policy if exists location_sharing_read_own on public.location_sharing;
create policy location_sharing_read_own on public.location_sharing
    for select to authenticated using (user_id = auth.uid());

drop policy if exists location_allowlist_read_own on public.location_sharing_allowlist;
create policy location_allowlist_read_own on public.location_sharing_allowlist
    for select to authenticated using (owner_id = auth.uid());

-- No insert/update/delete policy: only the functions below write.

/**
 * True when p_viewer is allowed to see p_owner's approximate marker.
 * Re-checks eligibility, blocking and the owner's current audience every call,
 * so a revoked setting takes effect immediately.
 */
create or replace function public.can_view_location(p_viewer uuid, p_owner uuid)
returns boolean
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_setting public.location_sharing;
    v_viewer public.profiles;
    v_owner public.profiles;
begin
    if p_viewer is null or p_owner is null or p_viewer = p_owner then
        return false;
    end if;

    select * into v_setting from public.location_sharing where user_id = p_owner;
    if not found or not v_setting.enabled then
        return false;
    end if;

    select * into v_owner from public.profiles
    where id = p_owner and deleted_at is null and not is_suspended;
    select * into v_viewer from public.profiles
    where id = p_viewer and deleted_at is null and not is_suspended;

    if v_owner.id is null or v_viewer.id is null then return false; end if;
    if not v_owner.is_discoverable or v_owner.discovery_paused then return false; end if;
    if public.blocked_between(p_viewer, p_owner) then return false; end if;

    if v_setting.audience = 'everyone' then
        return true;
    elsif v_setting.audience = 'matches' then
        return exists (
            select 1 from public.matches m
            where m.user_a = least(p_viewer, p_owner)
              and m.user_b = greatest(p_viewer, p_owner)
        );
    elsif v_setting.audience = 'selected' then
        return exists (
            select 1 from public.location_sharing_allowlist a
            where a.owner_id = p_owner and a.viewer_id = p_viewer
        );
    end if;

    return false;
end;
$$;

create or replace function public.get_location_sharing()
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_setting public.location_sharing;
    v_allowed jsonb;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select * into v_setting from public.location_sharing where user_id = v_user;

    select coalesce(jsonb_agg(a.viewer_id), '[]'::jsonb) into v_allowed
    from public.location_sharing_allowlist a
    where a.owner_id = v_user;

    return jsonb_build_object(
        'enabled', coalesce(v_setting.enabled, false),
        'audience', coalesce(v_setting.audience, 'matches'),
        'consent_at', v_setting.consent_at,
        'updated_at', v_setting.updated_at,
        'selected_user_ids', v_allowed
    );
end;
$$;

create or replace function public.set_location_sharing(
    p_enabled boolean,
    p_audience text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_audience text := nullif(btrim(coalesce(p_audience, '')), '');
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if v_audience is not null and v_audience not in ('everyone', 'matches', 'selected') then
        raise exception 'invalid_audience' using errcode = '22023';
    end if;

    insert into public.location_sharing as ls (user_id, enabled, audience, consent_at, updated_at)
    values (v_user, coalesce(p_enabled, false), coalesce(v_audience, 'matches'),
            case when coalesce(p_enabled, false) then now() else null end, now())
    on conflict (user_id) do update
    set enabled = coalesce(p_enabled, false),
        audience = coalesce(v_audience, ls.audience),
        consent_at = case
            when coalesce(p_enabled, false) and not ls.enabled then now()
            when coalesce(p_enabled, false) then ls.consent_at
            else null
        end,
        updated_at = now();

    -- Revoking sharing must also revoke the allowlist so re-enabling does not
    -- silently re-grant access to people the member no longer selected.
    if not coalesce(p_enabled, false) then
        delete from public.location_sharing_allowlist where owner_id = v_user;
    end if;

    return public.get_location_sharing();
end;
$$;

create or replace function public.add_location_sharing_viewer(p_viewer uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_target public.profiles;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if p_viewer is null or p_viewer = v_user then
        return jsonb_build_object('ok', false, 'code', 'invalid_target');
    end if;

    select * into v_target from public.profiles
    where id = p_viewer and deleted_at is null and not is_suspended;
    if not found or public.blocked_between(v_user, p_viewer) then
        return jsonb_build_object('ok', false, 'code', 'unavailable');
    end if;

    insert into public.location_sharing_allowlist (owner_id, viewer_id)
    values (v_user, p_viewer)
    on conflict (owner_id, viewer_id) do nothing;

    return jsonb_build_object('ok', true, 'selected_user_ids', public.get_location_sharing() -> 'selected_user_ids');
end;
$$;

create or replace function public.remove_location_sharing_viewer(p_viewer uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    delete from public.location_sharing_allowlist
    where owner_id = v_user and viewer_id = p_viewer;

    return jsonb_build_object('ok', true, 'selected_user_ids', public.get_location_sharing() -> 'selected_user_ids');
end;
$$;

revoke all on function public.get_location_sharing() from public, anon;
revoke all on function public.set_location_sharing(boolean, text) from public, anon;
revoke all on function public.add_location_sharing_viewer(uuid) from public, anon;
revoke all on function public.remove_location_sharing_viewer(uuid) from public, anon;
grant execute on function public.get_location_sharing() to authenticated;
grant execute on function public.set_location_sharing(boolean, text) to authenticated;
grant execute on function public.add_location_sharing_viewer(uuid) to authenticated;
grant execute on function public.remove_location_sharing_viewer(uuid) to authenticated;

-- Guard the map RPC: audience is enforced here, never by the client. A member
-- without an explicit permission setting is treated as sharing OFF.
create or replace function public.get_nearby_map(p_target uuid)
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_me public.profiles;
    v_peer public.profiles;
    v_seed bigint;
    v_lat double precision;
    v_lng double precision;
    v_distance double precision;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    if not public.can_view_location(v_user, p_target) then
        return jsonb_build_object('available', false, 'reason', 'not_shared');
    end if;

    select * into v_me from public.profiles where id = v_user;
    select * into v_peer from public.profiles
    where id = p_target and deleted_at is null;

    if v_me.last_lat is null or v_me.last_lng is null then
        return jsonb_build_object('available', false, 'reason', 'viewer_location_missing');
    end if;

    if v_peer.id is null
       or v_peer.last_lat is null
       or v_peer.last_lng is null
       or v_peer.id = v_user
       or not v_peer.is_discoverable
       or v_peer.discovery_paused
       or v_peer.is_suspended
       or public.blocked_between(v_user, p_target) then
        return jsonb_build_object('available', false, 'reason', 'unavailable');
    end if;

    v_lat := round((v_peer.last_lat / 0.02)::numeric, 0)::double precision * 0.02;
    v_lng := round((v_peer.last_lng / 0.02)::numeric, 0)::double precision * 0.02;

    v_seed := abs(
        ('x' || substr(
            md5(v_user::text || p_target::text || to_char(current_date, 'YYYYMMDD')),
            1, 8
        ))::bit(32)::bigint
    );
    v_lat := v_lat + ((v_seed % 2000)::double precision / 100000.0 - 0.01);
    v_lng := v_lng + (((v_seed / 2000) % 2000)::double precision / 100000.0 - 0.01);

    v_distance := public.distance_km(
        v_me.last_lat, v_me.last_lng, v_peer.last_lat, v_peer.last_lng
    );
    v_distance := round((v_distance / 0.5)::numeric, 0)::double precision * 0.5;

    return jsonb_build_object(
        'available', true,
        'viewer_lat', v_me.last_lat,
        'viewer_lng', v_me.last_lng,
        'peer_lat', v_lat,
        'peer_lng', v_lng,
        'distance_km', v_distance,
        'area_label', coalesce(nullif(v_peer.city, ''), null),
        'approximate', true
    );
end;
$$;

revoke all on function public.get_nearby_map(uuid) from public, anon;
grant execute on function public.get_nearby_map(uuid) to authenticated;

-- ---------------------------------------------------------------------------
-- 7. Legal consent records
--
-- Append-only. A member can read and append only their own rows; no update or
-- delete path exists, so an acceptance or withdrawal cannot be rewritten later.
-- ---------------------------------------------------------------------------
create table if not exists public.legal_consents (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references public.profiles (id) on delete cascade,
    document_key text not null,
    document_version text not null,
    purpose text not null,
    action text not null,
    interface text not null default 'android',
    language text not null default 'en',
    created_at timestamptz not null default now(),
    constraint legal_consent_action_valid check (action in ('accepted', 'withdrawn')),
    constraint legal_consent_document_valid check (
        document_key in ('privacy', 'terms', 'location_sharing', 'notifications', 'advertising')
    ),
    constraint legal_consent_purpose_len check (char_length(purpose) between 2 and 64),
    constraint legal_consent_version_len check (char_length(document_version) between 1 and 32)
);

create index if not exists legal_consents_user_idx
    on public.legal_consents (user_id, created_at desc);

alter table public.legal_consents enable row level security;

drop policy if exists legal_consents_read_own on public.legal_consents;
create policy legal_consents_read_own on public.legal_consents
    for select to authenticated using (user_id = auth.uid());

create or replace function public.record_legal_consent(
    p_document_key text,
    p_document_version text,
    p_purpose text default 'core',
    p_action text default 'accepted',
    p_interface text default 'android',
    p_language text default 'en'
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_id uuid;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    insert into public.legal_consents (
        user_id, document_key, document_version, purpose, action, interface, language
    ) values (
        v_user,
        btrim(p_document_key),
        btrim(p_document_version),
        btrim(coalesce(p_purpose, 'core')),
        p_action,
        btrim(coalesce(p_interface, 'android')),
        btrim(coalesce(p_language, 'en'))
    )
    returning id into v_id;

    return jsonb_build_object('ok', true, 'id', v_id, 'recorded_at', now());
end;
$$;

create or replace function public.get_legal_consents()
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_rows jsonb;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select coalesce(jsonb_agg(jsonb_build_object(
        'document_key', c.document_key,
        'document_version', c.document_version,
        'purpose', c.purpose,
        'action', c.action,
        'created_at', c.created_at
    ) order by c.created_at desc), '[]'::jsonb)
    into v_rows
    from public.legal_consents c
    where c.user_id = v_user;

    return jsonb_build_object('consents', v_rows);
end;
$$;

revoke all on function public.record_legal_consent(text, text, text, text, text, text) from public, anon;
revoke all on function public.get_legal_consents() from public, anon;
grant execute on function public.record_legal_consent(text, text, text, text, text, text) to authenticated;
grant execute on function public.get_legal_consents() to authenticated;

notify pgrst, 'reload schema';
