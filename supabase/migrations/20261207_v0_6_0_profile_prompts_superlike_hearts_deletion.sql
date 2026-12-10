-- ===========================================================================
-- MakeOut :: 20261207 :: v0.6.0
-- Profile prompts, weekly Super Like, Hearts economy and account-deletion
-- requests.
--
-- Everything here is additive. Existing columns, constraints and RPC contracts
-- are preserved; the only replaced functions are ones whose payload grows by
-- new keys (public_profile_json, get_profile_likes).
--
-- Security model:
--   * Every user-facing write goes through a SECURITY DEFINER function that
--     re-checks auth.uid(), ownership, blocking and eligibility.
--   * Balances, entitlements and verified ad rewards can never be written by a
--     client: the tables have RLS with no write policy for `authenticated`, and
--     the only writers are these functions.
--   * AdMob server-side verification credit is granted exclusively to
--     `service_role`.
-- ===========================================================================

-- ---------------------------------------------------------------------------
-- 1. Profile prompt catalogue
-- ---------------------------------------------------------------------------
create table if not exists public.profile_prompt_catalog (
    id uuid primary key default gen_random_uuid(),
    prompt_key text not null unique,
    category text not null,
    prompt_text text not null,
    active boolean not null default true,
    display_order smallint not null default 0,
    created_at timestamptz not null default now(),
    constraint prompt_category_valid check (
        category in ('dating', 'personality', 'attraction', 'lifestyle', 'fun')
    ),
    constraint prompt_key_valid check (prompt_key ~ '^[a-z0-9_]{3,48}$'),
    constraint prompt_text_len check (char_length(prompt_text) between 3 and 120)
);

create index if not exists prompt_catalog_order_idx
    on public.profile_prompt_catalog (active, category, display_order);

alter table public.profile_prompt_catalog enable row level security;

drop policy if exists prompt_catalog_read on public.profile_prompt_catalog;
create policy prompt_catalog_read on public.profile_prompt_catalog
    for select to authenticated, anon
    using (active);

-- The catalogue is centrally managed: seeding is idempotent and re-running the
-- migration updates wording/order without duplicating rows.
insert into public.profile_prompt_catalog (prompt_key, category, prompt_text, display_order)
values
    -- Dating and first meetings
    ('ideal_first_date',       'dating',      'My ideal first date is...',                              10),
    ('love_on_first_meetup',   'dating',      'Something I love on a first meetup...',                  11),
    ('perfect_weekend_date',   'dating',      'My perfect weekend date would be...',                    12),
    ('memorable_date',         'dating',      'The most memorable date I can imagine...',               13),
    ('unconventional_date',    'dating',      'An unconventional first-date idea I would try...',       14),
    -- Personality
    ('three_things',           'personality', 'Three things that describe me...',                       20),
    ('biggest_green_flags',    'personality', 'My biggest green flags...',                              21),
    ('usually_misunderstood',  'personality', 'Something people usually misunderstand about me...',     22),
    ('make_me_laugh',          'personality', 'The quickest way to make me laugh...',                   23),
    ('talk_for_hours',         'personality', 'A topic I could talk about for hours...',                24),
    ('unexpected_trait',       'personality', 'My most unexpected personality trait...',                25),
    -- Attraction and compatibility
    ('qualities_attractive',   'attraction',  'Qualities I find attractive...',                         30),
    ('green_flags_in_person',  'attraction',  'My biggest green flags in a person...',                  31),
    ('personality_looking_for','attraction',  'The personality I am looking for...',                    32),
    ('makes_someone_interesting','attraction','What makes someone interesting to me...',                33),
    ('small_gestures',         'attraction',  'Small gestures that mean a lot to me...',                34),
    ('meaningful_connection',  'attraction',  'My idea of a meaningful connection...',                  35),
    -- Lifestyle
    ('perfect_sunday',         'lifestyle',   'My perfect Sunday looks like...',                        40),
    ('place_to_revisit',       'lifestyle',   'A place I would love to revisit...',                     41),
    ('favourite_evening',      'lifestyle',   'My favourite way to spend an evening...',                42),
    ('small_thing_makes_day',  'lifestyle',   'A small thing that makes my day...',                     43),
    ('spontaneous_adventure',  'lifestyle',   'My idea of a spontaneous adventure...',                  44),
    -- Fun and creativity
    ('random_talent',          'fun',         'My most random talent...',                               50),
    ('unpopular_opinion',      'fun',         'A harmless unpopular opinion I have...',                 51),
    ('travel_anywhere',        'fun',         'If I could travel anywhere tomorrow...',                 52),
    ('never_say_no',           'fun',         'One thing I would never say no to...',                   53),
    ('weird_obsession',        'fun',         'My weirdly specific obsession...',                        54),
    -- Legacy prompt: existing "My Ideal Sunday" answers are migrated onto this.
    ('ideal_sunday',           'lifestyle',   'My ideal Sunday...',                                     45)
on conflict (prompt_key) do update set
    category = excluded.category,
    prompt_text = excluded.prompt_text,
    display_order = excluded.display_order,
    active = true;

-- ---------------------------------------------------------------------------
-- 2. Prompt answers
-- ---------------------------------------------------------------------------
create table if not exists public.profile_prompt_answers (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references public.profiles (id) on delete cascade,
    prompt_id uuid not null references public.profile_prompt_catalog (id) on delete restrict,
    answer_text text not null,
    display_order smallint not null default 0,
    is_visible boolean not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint prompt_answer_len check (char_length(answer_text) between 3 and 300),
    constraint prompt_answer_order check (display_order between 0 and 2),
    constraint prompt_answer_unique unique (user_id, prompt_id)
);

create unique index if not exists prompt_answer_slot
    on public.profile_prompt_answers (user_id, display_order);

create index if not exists prompt_answer_user_idx
    on public.profile_prompt_answers (user_id, display_order);

drop trigger if exists prompt_answer_touch on public.profile_prompt_answers;
create trigger prompt_answer_touch before update on public.profile_prompt_answers
for each row execute function public.touch_updated_at();

-- Server-side ceiling regardless of which path writes the row.
create or replace function public.enforce_prompt_answer_limit()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
    v_count integer;
    v_max integer := public.app_config_int('profile_prompt_max', 3);
begin
    select count(*) into v_count
    from public.profile_prompt_answers
    where user_id = new.user_id and id <> new.id;

    if v_count >= v_max then
        raise exception 'prompt_limit_reached' using
            errcode = '23514',
            hint = format('A profile can show at most %s prompts.', v_max);
    end if;
    return new;
end;
$$;

drop trigger if exists prompt_answer_limit on public.profile_prompt_answers;
create trigger prompt_answer_limit before insert on public.profile_prompt_answers
for each row execute function public.enforce_prompt_answer_limit();

alter table public.profile_prompt_answers enable row level security;

drop policy if exists prompt_answers_select_own on public.profile_prompt_answers;
create policy prompt_answers_select_own on public.profile_prompt_answers
    for select to authenticated
    using (user_id = auth.uid() or public.is_admin(auth.uid()));

drop policy if exists prompt_answers_write_own on public.profile_prompt_answers;
create policy prompt_answers_write_own on public.profile_prompt_answers
    for insert to authenticated
    with check (user_id = auth.uid());

drop policy if exists prompt_answers_update_own on public.profile_prompt_answers;
create policy prompt_answers_update_own on public.profile_prompt_answers
    for update to authenticated
    using (user_id = auth.uid())
    with check (user_id = auth.uid());

drop policy if exists prompt_answers_delete_own on public.profile_prompt_answers;
create policy prompt_answers_delete_own on public.profile_prompt_answers
    for delete to authenticated
    using (user_id = auth.uid());

-- ---------------------------------------------------------------------------
-- 3. Migrate existing "My Ideal Sunday" answers (loss-less)
-- ---------------------------------------------------------------------------
insert into public.profile_prompt_answers (user_id, prompt_id, answer_text, display_order, is_visible)
select
    p.id,
    c.id,
    btrim(p.ideal_sunday),
    0,
    true
from public.profiles p
join public.profile_prompt_catalog c on c.prompt_key = 'ideal_sunday'
where nullif(btrim(coalesce(p.ideal_sunday, '')), '') is not null
  and char_length(btrim(p.ideal_sunday)) between 3 and 300
  and not exists (
      select 1 from public.profile_prompt_answers a
      where a.user_id = p.id and a.display_order = 0
  )
on conflict (user_id, prompt_id) do nothing;

comment on table public.profile_prompt_answers is
    'Normalized profile prompts. The question lives in profile_prompt_catalog; only the chosen prompt id and answer are stored here.';

-- ---------------------------------------------------------------------------
-- 4. Prompt payload + catalogue RPCs
-- ---------------------------------------------------------------------------
/**
 * Visible prompt answers for a profile, ordered by the member's own ordering.
 * Empty array when the member has not chosen any.
 */
create or replace function public.profile_prompts_json(p_user uuid)
returns jsonb
language sql
stable
security definer
set search_path = public
as $$
    select coalesce(
        jsonb_agg(
            jsonb_build_object(
                'prompt_key', c.prompt_key,
                'prompt_text', c.prompt_text,
                'category', c.category,
                'answer', a.answer_text,
                'display_order', a.display_order
            ) order by a.display_order
        ),
        '[]'::jsonb
    )
    from public.profile_prompt_answers a
    join public.profile_prompt_catalog c on c.id = a.prompt_id
    where a.user_id = p_user and a.is_visible and c.active;
$$;

-- Preserve the existing public_profile_json contract and append prompt data.
-- Both prior overloads are parked under a base name, so every existing caller
-- (feed, nearby, search, profile detail) picks up prompts without a rewrite.
do $$
declare
    r record;
begin
    if not exists (
        select 1 from pg_proc p join pg_namespace n on n.oid = p.pronamespace
        where n.nspname = 'public' and p.proname = 'public_profile_json_base'
    ) then
        for r in
            select p.oid::regprocedure as sig
            from pg_proc p join pg_namespace n on n.oid = p.pronamespace
            where n.nspname = 'public' and p.proname = 'public_profile_json'
        loop
            execute format('alter function %s rename to public_profile_json_base', r.sig);
        end loop;
    end if;
end;
$$;

create or replace function public.public_profile_json(
    p_target uuid,
    p_viewer uuid,
    p_shared_interests bigint default 0
)
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_base jsonb;
begin
    v_base := public.public_profile_json_base(p_target, p_viewer, p_shared_interests);
    if v_base is null then
        return null;
    end if;

    return v_base || jsonb_build_object(
        'prompts', public.profile_prompts_json(p_target)
    );
end;
$$;

create or replace function public.list_profile_prompts()
returns jsonb
language sql
stable
security definer
set search_path = public
as $$
    select coalesce(jsonb_agg(row_json order by category_order, display_order, prompt_key), '[]'::jsonb)
    from (
        select
            jsonb_build_object(
                'prompt_key', c.prompt_key,
                'category', c.category,
                'prompt_text', c.prompt_text,
                'display_order', c.display_order
            ) as row_json,
            case c.category
                when 'dating' then 1
                when 'personality' then 2
                when 'attraction' then 3
                when 'lifestyle' then 4
                else 5
            end as category_order,
            c.display_order,
            c.prompt_key
        from public.profile_prompt_catalog c
        where c.active
    ) t;
$$;

create or replace function public.get_my_prompts()
returns jsonb
language sql
stable
security definer
set search_path = public
as $$
    select public.profile_prompts_json(auth.uid());
$$;

/**
 * Replaces the member's prompt answers atomically.
 *
 * Payload: [{ "prompt_key": "ideal_first_date", "answer": "...", "display_order": 0,
 *            "is_visible": true }, ...]
 *
 * One completed prompt is enough; additional prompts are optional. The free-text
 * answer is validated here (length, whitespace, contact details, abuse) because
 * the client can never be trusted.
 */
create or replace function public.set_profile_prompts(p_prompts jsonb)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_max integer := public.app_config_int('profile_prompt_max', 3);
    v_count integer;
    v_item jsonb;
    v_key text;
    v_answer text;
    v_order smallint;
    v_visible boolean;
    v_prompt_id uuid;
    v_keys text[] := '{}';
    v_first_answer text;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if p_prompts is null or jsonb_typeof(p_prompts) <> 'array' then
        raise exception 'invalid_prompts' using errcode = '22023';
    end if;

    v_count := jsonb_array_length(p_prompts);
    if v_count > v_max then
        raise exception 'prompt_limit_reached' using
            errcode = '22023',
            hint = format('Choose at most %s prompts.', v_max);
    end if;

    -- Serialise concurrent saves for this member so the slot index and the
    -- limit trigger cannot race.
    perform pg_advisory_xact_lock(hashtextextended(v_user::text || ':prompts', 0));

    delete from public.profile_prompt_answers where user_id = v_user;

    for v_item in select * from jsonb_array_elements(p_prompts)
    loop
        v_key := btrim(coalesce(v_item ->> 'prompt_key', ''));
        v_answer := btrim(coalesce(v_item ->> 'answer', ''));
        v_order := coalesce((v_item ->> 'display_order')::smallint, 0);
        v_visible := coalesce((v_item ->> 'is_visible')::boolean, true);

        select id into v_prompt_id
        from public.profile_prompt_catalog
        where prompt_key = v_key and active;

        if v_prompt_id is null then
            raise exception 'invalid_prompt' using
                errcode = '22023',
                hint = format('Unknown prompt "%s".', left(v_key, 48));
        end if;
        if v_key = any (v_keys) then
            raise exception 'duplicate_prompt' using errcode = '22023';
        end if;
        if char_length(v_answer) < 3 then
            raise exception 'prompt_answer_too_short' using
                errcode = '22023',
                hint = 'Write at least 3 characters.';
        end if;
        if char_length(v_answer) > 300 then
            raise exception 'prompt_answer_too_long' using
                errcode = '22023',
                hint = 'Keep an answer to 300 characters.';
        end if;
        if v_answer ~* '(https?://|www\.|[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}|\+?[0-9][0-9 ()-]{7,})' then
            raise exception 'contact_details_blocked' using
                errcode = '22023',
                hint = 'Phone numbers, emails and links cannot be shown on a profile.';
        end if;
        if public.contains_blocked_language(v_answer) then
            raise exception 'answer_flagged' using
                errcode = '22023',
                hint = 'That answer contains language we do not allow.';
        end if;
        if v_order < 0 or v_order >= v_max then
            raise exception 'invalid_prompt_order' using errcode = '22023';
        end if;

        insert into public.profile_prompt_answers (
            user_id, prompt_id, answer_text, display_order, is_visible
        ) values (
            v_user, v_prompt_id, v_answer, v_order, v_visible
        );

        v_keys := array_append(v_keys, v_key);
        if v_first_answer is null and v_visible then
            v_first_answer := v_answer;
        end if;
    end loop;

    -- Keep the legacy column in step so older clients and the previous
    -- "My Ideal Sunday" fallback keep showing something truthful. It mirrors
    -- the first visible answer rather than inventing a prompt.
    update public.profiles
    set ideal_sunday = left(v_first_answer, 300)
    where id = v_user;

    return jsonb_build_object(
        'prompts', public.profile_prompts_json(v_user),
        'max', v_max
    );
end;
$$;

-- ---------------------------------------------------------------------------
-- 5. Super Like
-- ---------------------------------------------------------------------------
do $$
begin
    if not exists (select 1 from pg_type where typname = 'super_like_entitlement') then
        create type public.super_like_entitlement as enum ('free_weekly', 'paid_hearts', 'grant');
    end if;
end;
$$;

create table if not exists public.super_like_events (
    id uuid primary key default gen_random_uuid(),
    sender_user_id uuid not null references public.profiles (id) on delete cascade,
    recipient_user_id uuid not null references public.profiles (id) on delete cascade,
    created_at timestamptz not null default now(),
    entitlement_type public.super_like_entitlement not null default 'free_weekly',
    idempotency_key text not null,
    match_id uuid references public.matches (id) on delete set null,
    matched boolean not null default false,
    constraint super_like_no_self check (sender_user_id <> recipient_user_id),
    constraint super_like_idempotent unique (sender_user_id, idempotency_key)
);

create index if not exists super_like_recipient_idx
    on public.super_like_events (recipient_user_id, created_at desc);
create index if not exists super_like_sender_idx
    on public.super_like_events (sender_user_id, created_at desc);

alter table public.super_like_events enable row level security;

drop policy if exists super_like_select_own on public.super_like_events;
create policy super_like_select_own on public.super_like_events
    for select to authenticated
    using (sender_user_id = auth.uid() or recipient_user_id = auth.uid());

-- No insert/update/delete policy: only send_super_like() writes here.

/**
 * True when the sender's complimentary weekly Super Like is available.
 *
 * The window is a true rolling seven days from the last free use, measured in
 * UTC by the server. Device clocks, reinstalls and new devices cannot change it.
 */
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
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select max(created_at) into v_last
    from public.super_like_events
    where sender_user_id = v_user
      and entitlement_type = 'free_weekly';

    v_next := case when v_last is null then null else v_last + make_interval(days => v_days) end;

    return jsonb_build_object(
        'available', v_next is null or v_next <= now(),
        'next_available_at', case when v_next is null or v_next <= now() then null else v_next end,
        'last_used_at', v_last,
        'window_days', v_days
    );
end;
$$;

/**
 * Sends a Super Like and consumes the weekly entitlement atomically.
 *
 * Concurrency: a transaction-scoped advisory lock per sender serialises two
 * simultaneous requests, so one free entitlement can never be consumed twice.
 * Duplicate retries with the same idempotency key return the original result
 * instead of creating a second event.
 */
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
    v_existing public.super_like_events;
    v_event_id uuid;
    v_match_id uuid;
    v_conversation_id uuid;
    v_matched boolean := false;
    v_user_a uuid;
    v_user_b uuid;
    v_recent integer;
    v_limit integer := public.app_config_int('swipe_rate_per_minute', 120);
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if p_recipient is null or p_recipient = v_user then
        raise exception 'cannot_super_like_self' using errcode = '22023';
    end if;
    if char_length(v_key) < 8 or char_length(v_key) > 80 then
        raise exception 'invalid_idempotency_key' using errcode = '22023';
    end if;

    -- Serialise entitlement checks for this sender.
    perform pg_advisory_xact_lock(hashtextextended(v_user::text || ':superlike', 0));

    select * into v_existing
    from public.super_like_events
    where sender_user_id = v_user and idempotency_key = v_key;

    if found then
        return jsonb_build_object(
            'ok', true,
            'duplicate', true,
            'matched', v_existing.matched,
            'match_id', v_existing.match_id,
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

    if v_next is not null and v_next > now() then
        return jsonb_build_object(
            'ok', false,
            'code', 'entitlement_used',
            'next_available_at', v_next,
            'window_days', v_days
        );
    end if;

    -- A Super Like is also a Like: it participates in the normal mutual-match
    -- rules and the daily ordinary like quota is NOT consumed by it.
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
        match_id, matched
    ) values (
        v_user, p_recipient, 'free_weekly', v_key, v_match_id, v_matched
    )
    returning id into v_event_id;

    -- Recipient notification. The event type is 'like' so the existing push
    -- dispatcher handles it, with a flag the client renders as a Super Like.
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
        'next_available_at', now() + make_interval(days => v_days),
        'window_days', v_days
    );
exception when unique_violation then
    -- A racing duplicate lost the unique index; answer with the winner's state.
    return jsonb_build_object(
        'ok', true,
        'duplicate', true,
        'next_available_at', (
            select max(created_at) + make_interval(days => v_days)
            from public.super_like_events
            where sender_user_id = v_user and entitlement_type = 'free_weekly'
        )
    );
end;
$$;

-- ---------------------------------------------------------------------------
-- 6. Hearts economy
-- ---------------------------------------------------------------------------
create table if not exists public.heart_wallets (
    user_id uuid primary key references public.profiles (id) on delete cascade,
    balance integer not null default 0,
    lifetime_earned integer not null default 0,
    lifetime_spent integer not null default 0,
    updated_at timestamptz not null default now(),
    constraint heart_balance_non_negative check (balance >= 0)
);

create table if not exists public.heart_transactions (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references public.profiles (id) on delete cascade,
    transaction_type text not null,
    amount integer not null,
    balance_after integer not null,
    reference_type text,
    reference_id text,
    idempotency_key text not null,
    description text,
    created_at timestamptz not null default now(),
    constraint heart_tx_amount_nonzero check (amount <> 0),
    constraint heart_tx_type_valid check (
        transaction_type in ('ad_reward', 'unlock', 'admin_grant', 'refund', 'adjustment')
    ),
    constraint heart_tx_idempotent unique (user_id, idempotency_key)
);

create index if not exists heart_tx_user_idx
    on public.heart_transactions (user_id, created_at desc);

create table if not exists public.heart_features (
    feature_key text primary key,
    enabled boolean not null default false,
    heart_cost integer not null default 0,
    reward_amount integer not null default 0,
    daily_limit integer,
    cooldown_seconds integer not null default 0,
    description text,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint heart_cost_non_negative check (heart_cost >= 0),
    constraint heart_reward_non_negative check (reward_amount >= 0)
);

insert into public.heart_features
    (feature_key, enabled, heart_cost, reward_amount, daily_limit, cooldown_seconds, description)
values
    ('rewarded_ad',        true,  0,  5, 5, 0,  'Watch a rewarded ad to earn Hearts'),
    ('unlock_like',        true,  5,  0, null, 0, 'Reveal one person who liked you'),
    ('super_like',         false, 20, 0, null, 0, 'Extra Super Like bought with Hearts'),
    ('boost_visibility',   false, 30, 0, 1, 86400, 'Temporary profile visibility boost'),
    ('priority_discovery', false, 40, 0, 1, 86400, 'Priority placement in discovery'),
    ('match_insights',     false, 15, 0, null, 0, 'Optional deeper match insights')
on conflict (feature_key) do nothing;

create table if not exists public.reward_ad_sessions (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references public.profiles (id) on delete cascade,
    provider text not null default 'admob',
    ad_unit_id text,
    nonce text not null unique,
    status text not null default 'created',
    reward_amount integer not null default 0,
    created_at timestamptz not null default now(),
    verified_at timestamptz,
    constraint ad_session_status_valid check (
        status in ('created', 'verified', 'rejected', 'expired')
    )
);
create index if not exists ad_session_user_idx
    on public.reward_ad_sessions (user_id, created_at desc);

create table if not exists public.heart_unlocks (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references public.profiles (id) on delete cascade,
    target_user_id uuid not null references public.profiles (id) on delete cascade,
    feature_key text not null default 'unlock_like',
    transaction_id uuid references public.heart_transactions (id) on delete set null,
    created_at timestamptz not null default now(),
    constraint heart_unlock_unique unique (user_id, target_user_id, feature_key),
    constraint heart_unlock_no_self check (user_id <> target_user_id)
);
create index if not exists heart_unlock_user_idx on public.heart_unlocks (user_id);

-- Reuse the existing rewarded_ad_events ledger for SSV verification instead of
-- duplicating an equivalent table. Hearts add a nonce link and amount.
alter table public.rewarded_ad_events
    add column if not exists reward_kind text not null default 'quota',
    add column if not exists heart_amount integer not null default 0,
    add column if not exists ssv_payload jsonb;

create unique index if not exists rewarded_events_heart_nonce
    on public.rewarded_ad_events (claim_token)
    where reward_kind = 'hearts';

alter table public.heart_wallets enable row level security;
alter table public.heart_transactions enable row level security;
alter table public.heart_features enable row level security;
alter table public.reward_ad_sessions enable row level security;
alter table public.heart_unlocks enable row level security;

-- Members may read their own wallet/ledger/unlocks and the feature catalogue.
-- No write policy exists for any of them: only the functions below write.
drop policy if exists heart_wallet_read on public.heart_wallets;
create policy heart_wallet_read on public.heart_wallets
    for select to authenticated using (user_id = auth.uid());

drop policy if exists heart_tx_read on public.heart_transactions;
create policy heart_tx_read on public.heart_transactions
    for select to authenticated using (user_id = auth.uid());

drop policy if exists heart_features_read on public.heart_features;
create policy heart_features_read on public.heart_features
    for select to authenticated using (true);

drop policy if exists ad_session_read on public.reward_ad_sessions;
create policy ad_session_read on public.reward_ad_sessions
    for select to authenticated using (user_id = auth.uid());

drop policy if exists heart_unlock_read on public.heart_unlocks;
create policy heart_unlock_read on public.heart_unlocks
    for select to authenticated using (user_id = auth.uid());

create or replace function public.ensure_heart_wallet(p_user uuid)
returns public.heart_wallets
language plpgsql
security definer
set search_path = public
as $$
declare
    v_wallet public.heart_wallets;
    v_start integer := public.app_config_int('heart_dev_starting_balance', 0);
    v_created boolean := false;
begin
    insert into public.heart_wallets (user_id, balance)
    values (p_user, greatest(v_start, 0))
    on conflict (user_id) do nothing;
    v_created := found;

    -- Record the development grant only for a wallet created under a configured
    -- starting balance, so an existing balance is never topped up twice.
    if v_created and v_start > 0 then
        insert into public.heart_transactions (
            user_id, transaction_type, amount, balance_after,
            reference_type, idempotency_key, description
        ) values (
            p_user, 'admin_grant', v_start, v_start,
            'configuration', 'dev:starting_balance', 'Development starting balance'
        )
        on conflict (user_id, idempotency_key) do nothing;
    end if;

    select * into v_wallet from public.heart_wallets where user_id = p_user;
    return v_wallet;
end;
$$;

/** Wallet + ledger + feature catalogue in one read for the wallet screen. */
create or replace function public.get_heart_wallet()
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_wallet public.heart_wallets;
    v_today date := (now() at time zone 'utc')::date;
    v_earned_today integer;
    v_daily_limit integer;
    v_features jsonb;
    v_transactions jsonb;
    v_unlocks jsonb;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    v_wallet := public.ensure_heart_wallet(v_user);

    select coalesce(sum(amount), 0) into v_earned_today
    from public.heart_transactions
    where user_id = v_user
      and transaction_type = 'ad_reward'
      and created_at >= v_today::timestamptz;

    select daily_limit into v_daily_limit
    from public.heart_features where feature_key = 'rewarded_ad';

    select coalesce(jsonb_agg(jsonb_build_object(
        'feature_key', f.feature_key,
        'enabled', f.enabled,
        'heart_cost', f.heart_cost,
        'reward_amount', f.reward_amount,
        'daily_limit', f.daily_limit,
        'description', f.description
    ) order by f.heart_cost), '[]'::jsonb)
    into v_features
    from public.heart_features f;

    select coalesce(jsonb_agg(jsonb_build_object(
        'id', t.id,
        'type', t.transaction_type,
        'amount', t.amount,
        'balance_after', t.balance_after,
        'description', t.description,
        'created_at', t.created_at
    ) order by t.created_at desc), '[]'::jsonb)
    into v_transactions
    from (
        select * from public.heart_transactions
        where user_id = v_user
        order by created_at desc
        limit 50
    ) t;

    select coalesce(jsonb_agg(u.target_user_id), '[]'::jsonb)
    into v_unlocks
    from public.heart_unlocks u
    where u.user_id = v_user;

    return jsonb_build_object(
        'balance', v_wallet.balance,
        'lifetime_earned', v_wallet.lifetime_earned,
        'lifetime_spent', v_wallet.lifetime_spent,
        'earned_today', v_earned_today,
        'daily_limit', v_daily_limit,
        'features', v_features,
        'transactions', v_transactions,
        'unlocked_user_ids', v_unlocks
    );
end;
$$;

/**
 * Opens a rewarded-ad session and returns the nonce that must be passed to
 * AdMob as custom_data. Credits happen only after AdMob SSV validates.
 */
create or replace function public.begin_heart_ad_session(p_ad_unit_id text default null)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_feature public.heart_features;
    v_nonce text := replace(gen_random_uuid()::text, '-', '');
    v_earned_today integer;
    v_today date := (now() at time zone 'utc')::date;
    v_open integer;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select * into v_feature from public.heart_features where feature_key = 'rewarded_ad';
    if not found or not v_feature.enabled or v_feature.reward_amount <= 0 then
        return jsonb_build_object('ok', false, 'code', 'rewards_disabled');
    end if;

    select coalesce(sum(amount), 0) into v_earned_today
    from public.heart_transactions
    where user_id = v_user and transaction_type = 'ad_reward'
      and created_at >= v_today::timestamptz;

    if v_feature.daily_limit is not null and v_earned_today >= v_feature.daily_limit * v_feature.reward_amount then
        return jsonb_build_object('ok', false, 'code', 'daily_limit_reached', 'daily_limit', v_feature.daily_limit);
    end if;

    -- Expire abandoned sessions so a stale nonce cannot be replayed much later.
    update public.reward_ad_sessions
    set status = 'expired'
    where user_id = v_user and status = 'created' and created_at < now() - interval '30 minutes';

    select count(*) into v_open
    from public.reward_ad_sessions
    where user_id = v_user and status = 'created' and created_at > now() - interval '10 minutes';
    if v_open >= 3 then
        return jsonb_build_object('ok', false, 'code', 'too_many_open_sessions');
    end if;

    insert into public.reward_ad_sessions (user_id, ad_unit_id, nonce, reward_amount)
    values (v_user, p_ad_unit_id, v_nonce, v_feature.reward_amount);

    return jsonb_build_object(
        'ok', true,
        'nonce', v_nonce,
        'reward_amount', v_feature.reward_amount,
        'daily_limit', v_feature.daily_limit
    );
end;
$$;

create or replace function public.get_ad_reward_status(p_nonce text)
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_session public.reward_ad_sessions;
    v_wallet public.heart_wallets;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select * into v_session
    from public.reward_ad_sessions
    where nonce = p_nonce and user_id = v_user;

    if not found then
        return jsonb_build_object('state', 'unknown');
    end if;

    select * into v_wallet from public.heart_wallets where user_id = v_user;

    return jsonb_build_object(
        'state', v_session.status,
        'reward_amount', v_session.reward_amount,
        'verified_at', v_session.verified_at,
        'balance', coalesce(v_wallet.balance, 0)
    );
end;
$$;

/**
 * Credits Hearts after AdMob SSV has been cryptographically verified by the
 * admob-ssv edge function. Never callable by a client: service_role only.
 *
 * Duplicate protection is layered:
 *   * rewarded_ad_events.transaction_id is UNIQUE (provider transaction);
 *   * heart_transactions.idempotency_key is UNIQUE per member;
 *   * the wallet row is locked FOR UPDATE before the balance moves.
 */
create or replace function public.credit_verified_heart_reward(
    p_nonce text,
    p_transaction_id text,
    p_reward_amount integer,
    p_ad_unit_id text default null,
    p_payload jsonb default '{}'::jsonb
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_session public.reward_ad_sessions;
    v_wallet public.heart_wallets;
    v_amount integer;
    v_new_balance integer;
    v_tx_id uuid;
begin
    if p_nonce is null or p_transaction_id is null then
        raise exception 'invalid_ssv_payload' using errcode = '22023';
    end if;

    select * into v_session
    from public.reward_ad_sessions
    where nonce = p_nonce and provider = 'admob'
    for update;

    if not found then
        return jsonb_build_object('ok', false, 'code', 'unknown_nonce');
    end if;
    if v_session.status = 'verified' then
        return jsonb_build_object('ok', true, 'duplicate', true, 'balance', null);
    end if;
    if v_session.status <> 'created' then
        return jsonb_build_object('ok', false, 'code', 'session_' || v_session.status);
    end if;

    -- The reward amount must match what the member was promised, and the ad
    -- unit must be the one the session was opened for.
    v_amount := v_session.reward_amount;
    if p_reward_amount is not null and p_reward_amount <> v_amount then
        update public.reward_ad_sessions set status = 'rejected' where id = v_session.id;
        return jsonb_build_object('ok', false, 'code', 'reward_mismatch');
    end if;

    insert into public.rewarded_ad_events (
        user_id, placement, provider, ad_unit, claim_token, transaction_id,
        state, reward_units, reward_kind, heart_amount, ssv_payload, verified_at, metadata
    ) values (
        v_session.user_id, 'hearts_rewarded', 'admob',
        coalesce(p_ad_unit_id, v_session.ad_unit_id), p_nonce, p_transaction_id,
        'verified', v_amount, 'hearts', v_amount, p_payload, now(),
        jsonb_build_object('source', 'admob_ssv')
    )
    on conflict (transaction_id) do nothing;

    if not exists (
        select 1 from public.rewarded_ad_events
        where transaction_id = p_transaction_id and claim_token = p_nonce
    ) then
        return jsonb_build_object('ok', true, 'duplicate', true, 'balance', null);
    end if;

    insert into public.heart_wallets (user_id) values (v_session.user_id)
    on conflict (user_id) do nothing;

    select * into v_wallet from public.heart_wallets
    where user_id = v_session.user_id for update;

    v_new_balance := v_wallet.balance + v_amount;

    update public.heart_wallets
    set balance = v_new_balance,
        lifetime_earned = lifetime_earned + v_amount,
        updated_at = now()
    where user_id = v_session.user_id;

    insert into public.heart_transactions (
        user_id, transaction_type, amount, balance_after,
        reference_type, reference_id, idempotency_key, description
    ) values (
        v_session.user_id, 'ad_reward', v_amount, v_new_balance,
        'ad_session', v_session.id::text,
        'ssv:' || p_transaction_id,
        format('Rewarded ad: +%s Hearts', v_amount)
    )
    on conflict (user_id, idempotency_key) do nothing
    returning id into v_tx_id;

    update public.reward_ad_sessions
    set status = 'verified', verified_at = now()
    where id = v_session.id;

    return jsonb_build_object(
        'ok', true,
        'duplicate', v_tx_id is null,
        'credited', v_amount,
        'balance', v_new_balance
    );
end;
$$;

/**
 * Spends Hearts on a catalogue feature. Locks the wallet, refuses to go
 * negative and is idempotent per (feature, reference).
 */
create or replace function public.spend_hearts(
    p_feature_key text,
    p_reference_id text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_feature public.heart_features;
    v_wallet public.heart_wallets;
    v_key text;
    v_tx public.heart_transactions;
    v_new_balance integer;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select * into v_feature from public.heart_features where feature_key = p_feature_key;
    if not found or not v_feature.enabled then
        return jsonb_build_object('ok', false, 'code', 'feature_disabled');
    end if;
    if v_feature.heart_cost <= 0 then
        return jsonb_build_object('ok', false, 'code', 'invalid_cost');
    end if;

    v_key := 'feature:' || p_feature_key || ':' || coalesce(p_reference_id, 'self');

    perform pg_advisory_xact_lock(hashtextextended(v_user::text || ':hearts', 0));
    perform public.ensure_heart_wallet(v_user);

    select * into v_tx
    from public.heart_transactions
    where user_id = v_user and idempotency_key = v_key;
    if found then
        return jsonb_build_object(
            'ok', true, 'duplicate', true,
            'balance', v_tx.balance_after, 'cost', v_feature.heart_cost
        );
    end if;

    select * into v_wallet from public.heart_wallets where user_id = v_user for update;

    if v_wallet.balance < v_feature.heart_cost then
        return jsonb_build_object(
            'ok', false,
            'code', 'insufficient_hearts',
            'balance', v_wallet.balance,
            'cost', v_feature.heart_cost
        );
    end if;

    v_new_balance := v_wallet.balance - v_feature.heart_cost;

    update public.heart_wallets
    set balance = v_new_balance,
        lifetime_spent = lifetime_spent + v_feature.heart_cost,
        updated_at = now()
    where user_id = v_user;

    insert into public.heart_transactions (
        user_id, transaction_type, amount, balance_after,
        reference_type, reference_id, idempotency_key, description
    ) values (
        v_user, 'unlock', -v_feature.heart_cost, v_new_balance,
        'feature', p_reference_id, v_key,
        coalesce(v_feature.description, p_feature_key)
    )
    returning * into v_tx;

    return jsonb_build_object(
        'ok', true,
        'duplicate', false,
        'balance', v_new_balance,
        'cost', v_feature.heart_cost,
        'transaction_id', v_tx.id
    );
end;
$$;

/**
 * Unlocks one genuine incoming liker with Hearts.
 *
 * Only a real, unblocked, unmatched like can be unlocked; already-unlocked
 * profiles are never charged twice. The matching mutual-like rules are
 * untouched: revealing a liker is not a match.
 */
create or replace function public.unlock_liker_with_hearts(p_liker uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_feature public.heart_features;
    v_wallet public.heart_wallets;
    v_new_balance integer;
    v_tx_id uuid;
    v_key text;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if p_liker = v_user then
        return jsonb_build_object('ok', false, 'code', 'invalid_target');
    end if;

    perform pg_advisory_xact_lock(hashtextextended(v_user::text || ':hearts', 0));

    if exists (
        select 1 from public.heart_unlocks
        where user_id = v_user and target_user_id = p_liker and feature_key = 'unlock_like'
    ) then
        return jsonb_build_object('ok', true, 'duplicate', true, 'revealed', true);
    end if;

    if not exists (
        select 1 from public.swipes s
        where s.swiper_id = p_liker and s.target_id = v_user and s.action = 'like'
    ) then
        return jsonb_build_object('ok', false, 'code', 'not_a_liker');
    end if;
    if public.blocked_between(v_user, p_liker) then
        return jsonb_build_object('ok', false, 'code', 'blocked');
    end if;

    select * into v_feature from public.heart_features where feature_key = 'unlock_like';
    if not found or not v_feature.enabled then
        return jsonb_build_object('ok', false, 'code', 'feature_disabled');
    end if;

    perform public.ensure_heart_wallet(v_user);
    select * into v_wallet from public.heart_wallets where user_id = v_user for update;

    if v_wallet.balance < v_feature.heart_cost then
        return jsonb_build_object(
            'ok', false, 'code', 'insufficient_hearts',
            'balance', v_wallet.balance, 'cost', v_feature.heart_cost
        );
    end if;

    v_new_balance := v_wallet.balance - v_feature.heart_cost;
    v_key := 'feature:unlock_like:' || p_liker::text;

    update public.heart_wallets
    set balance = v_new_balance,
        lifetime_spent = lifetime_spent + v_feature.heart_cost,
        updated_at = now()
    where user_id = v_user;

    insert into public.heart_transactions (
        user_id, transaction_type, amount, balance_after,
        reference_type, reference_id, idempotency_key, description
    ) values (
        v_user, 'unlock', -v_feature.heart_cost, v_new_balance,
        'liker', p_liker::text, v_key, 'Revealed one incoming like'
    )
    returning id into v_tx_id;

    insert into public.heart_unlocks (user_id, target_user_id, feature_key, transaction_id)
    values (v_user, p_liker, 'unlock_like', v_tx_id)
    on conflict (user_id, target_user_id, feature_key) do nothing;

    return jsonb_build_object(
        'ok', true,
        'duplicate', false,
        'revealed', true,
        'balance', v_new_balance,
        'cost', v_feature.heart_cost
    );
end;
$$;

-- ---------------------------------------------------------------------------
-- 7. Likes payload gains Super Like + Heart-unlock state
-- ---------------------------------------------------------------------------
create or replace function public.get_profile_likes(p_limit integer default 30)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_free integer := public.app_config_int('likes_free_preview', 6);
    v_premium boolean;
    v_grants integer;
    v_rows jsonb;
    v_total integer;
    v_super integer;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select is_premium into v_premium from public.profiles where id = v_user;

    select coalesce(sum(units), 0) into v_grants
    from public.ad_reward_grants
    where user_id = v_user and placement = 'likes_rewarded'
      and consumed_at is not null and expires_at > now();

    with likers as (
        select
            s.swiper_id,
            s.created_at,
            row_number() over (order by s.created_at desc) as rn,
            exists (
                select 1 from public.swipes mine
                where mine.swiper_id = v_user and mine.target_id = s.swiper_id and mine.action = 'like'
            ) as mutual,
            exists (
                select 1 from public.heart_unlocks hu
                where hu.user_id = v_user and hu.target_user_id = s.swiper_id
                  and hu.feature_key = 'unlock_like'
            ) as unlocked,
            (
                select sle.created_at from public.super_like_events sle
                where sle.sender_user_id = s.swiper_id and sle.recipient_user_id = v_user
                order by sle.created_at desc limit 1
            ) as super_liked_at
        from public.swipes s
        where s.target_id = v_user
          and s.action = 'like'
          and not public.blocked_between(v_user, s.swiper_id)
          and not exists (
              select 1 from public.matches m
              where m.user_a = least(v_user, s.swiper_id) and m.user_b = greatest(v_user, s.swiper_id)
          )
    )
    select
        coalesce(jsonb_agg(jsonb_build_object(
            'user_id', l.swiper_id,
            'display_name', p.display_name,
            'age', case when p.birth_date is null then null else extract(year from age(p.birth_date))::integer end,
            'liked_at', l.created_at,
            'is_mutual', l.mutual,
            'is_super', l.super_liked_at is not null,
            'super_liked_at', l.super_liked_at,
            'is_unlocked', l.unlocked,
            'is_revealed', coalesce(v_premium, false) or l.unlocked or l.rn <= v_free + v_grants,
            'photo', (
                select public.photo_json(ph) from public.profile_photos ph
                where ph.user_id = l.swiper_id and ph.moderation_status = 'approved' and ph.deleted_at is null
                order by ph.is_primary desc, ph.position limit 1
            )
        ) order by (l.super_liked_at is not null) desc, l.created_at desc), '[]'::jsonb),
        count(*),
        count(*) filter (where l.super_liked_at is not null)
    into v_rows, v_total, v_super
    from likers l
    join public.profiles p on p.id = l.swiper_id
    where l.rn <= least(coalesce(p_limit, 30), 100);

    return jsonb_build_object(
        'likes', v_rows,
        'total', coalesce(v_total, 0),
        'super_like_total', coalesce(v_super, 0),
        'reveal_limit', v_free + v_grants
    );
end;
$$;

-- ---------------------------------------------------------------------------
-- 8. Dedicated profile editing
-- ---------------------------------------------------------------------------
/**
 * Section-scoped profile update. Only the keys present in the payload are
 * written, so saving one section can never clear another. Validation mirrors
 * complete_onboarding; email is not part of the payload by design.
 */
create or replace function public.update_my_profile(p_fields jsonb)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_name text;
    v_bio text;
    v_height integer;
    v_marital public.marital_status;
    v_zodiac text;
    v_profession text;
    v_city text;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if p_fields is null or jsonb_typeof(p_fields) <> 'object' then
        raise exception 'invalid_payload' using errcode = '22023';
    end if;

    if p_fields ? 'display_name' then
        v_name := btrim(coalesce(p_fields ->> 'display_name', ''));
        if not public.is_valid_display_name(v_name) then
            raise exception 'invalid_display_name' using errcode = '22023';
        end if;
        update public.profiles set display_name = v_name where id = v_user;
    end if;

    if p_fields ? 'bio' then
        v_bio := btrim(coalesce(p_fields ->> 'bio', ''));
        if char_length(v_bio) > 200 then
            raise exception 'bio_too_long' using errcode = '22023';
        end if;
        update public.profiles set bio = v_bio where id = v_user;
    end if;

    if p_fields ? 'height_cm' then
        v_height := nullif(p_fields ->> 'height_cm', '')::integer;
        if v_height is not null and (v_height < 120 or v_height > 230) then
            raise exception 'invalid_height' using errcode = '22023';
        end if;
        update public.profiles set height_cm = v_height where id = v_user;
    end if;

    if p_fields ? 'marital_status' then
        v_marital := nullif(p_fields ->> 'marital_status', '')::public.marital_status;
        update public.profiles set marital_status = v_marital where id = v_user;
    end if;

    if p_fields ? 'zodiac' then
        v_zodiac := nullif(p_fields ->> 'zodiac', '');
        if v_zodiac is not null and v_zodiac not in (
            'aries','taurus','gemini','cancer','leo','virgo','libra','scorpio',
            'sagittarius','capricorn','aquarius','pisces') then
            raise exception 'invalid_zodiac' using errcode = '22023';
        end if;
        update public.profiles set zodiac = v_zodiac where id = v_user;
    end if;

    if p_fields ? 'profession' then
        v_profession := nullif(btrim(coalesce(p_fields ->> 'profession', '')), '');
        if v_profession is not null and char_length(v_profession) > 60 then
            raise exception 'profession_too_long' using errcode = '22023';
        end if;
        update public.profiles set profession = v_profession where id = v_user;
    end if;

    if p_fields ? 'city' then
        v_city := nullif(btrim(coalesce(p_fields ->> 'city', '')), '');
        update public.profiles set city = v_city where id = v_user;
    end if;

    -- Editing never changes onboarding_completed or the account email.
    return public.get_my_profile();
end;
$$;

/**
 * Replaces the member's interests through the same catalogue validation used by
 * onboarding (3–12 active interests, all resolvable).
 */
create or replace function public.update_my_interests(p_interest_ids uuid[])
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_count integer;
    v_valid integer;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    v_count := coalesce(array_length(p_interest_ids, 1), 0);
    if v_count < 3 then raise exception 'interest_minimum' using errcode = '22023'; end if;
    if v_count > 12 then raise exception 'interest_maximum' using errcode = '22023'; end if;

    select count(*) into v_valid
    from public.interests
    where id = any (p_interest_ids) and is_active;

    if v_valid <> v_count then
        raise exception 'invalid_interest' using errcode = '22023';
    end if;

    delete from public.user_interests where user_id = v_user;
    insert into public.user_interests (user_id, interest_id)
    select v_user, i.id from public.interests i
    where i.id = any (p_interest_ids) and i.is_active
    on conflict do nothing;

    return public.get_my_profile();
end;
$$;

/** Caption / order / primary flag for one owned photo, transactionally. */
create or replace function public.update_photo_details(
    p_photo_id uuid,
    p_caption text default null,
    p_position integer default null,
    p_is_primary boolean default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_photo public.profile_photos;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select * into v_photo from public.profile_photos
    where id = p_photo_id and user_id = v_user and deleted_at is null
    for update;

    if not found then
        raise exception 'photo_not_found' using errcode = 'P0002';
    end if;

    if p_caption is not null and char_length(p_caption) > 80 then
        raise exception 'caption_too_long' using errcode = '22023';
    end if;

    if p_is_primary then
        update public.profile_photos
        set is_primary = false
        where user_id = v_user and deleted_at is null and id <> p_photo_id;
    end if;

    update public.profile_photos
    set caption = case when p_caption is null then caption else nullif(btrim(p_caption), '') end,
        position = coalesce(p_position, position),
        is_primary = coalesce(p_is_primary, is_primary)
    where id = p_photo_id;

    return public.get_my_profile();
end;
$$;

/** Reorders every active photo in one statement, so slots never collide. */
create or replace function public.set_photo_order(p_photo_ids uuid[])
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_id uuid;
    v_position integer := 0;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    -- Two-phase write: park positions out of range, then assign the new order.
    update public.profile_photos
    set position = position + 100
    where user_id = v_user and deleted_at is null;

    foreach v_id in array p_photo_ids
    loop
        update public.profile_photos
        set position = v_position
        where id = v_id and user_id = v_user and deleted_at is null;
        v_position := v_position + 1;
    end loop;

    return public.get_my_profile();
end;
$$;

-- ---------------------------------------------------------------------------
-- 9. Account deletion requests (admin-processed)
-- ---------------------------------------------------------------------------
do $$
begin
    if not exists (select 1 from pg_type where typname = 'deletion_request_status') then
        create type public.deletion_request_status as enum (
            'pending', 'under_review', 'processing', 'completed', 'more_information_required'
        );
    end if;
end;
$$;

create table if not exists public.account_deletion_requests (
    id uuid primary key default gen_random_uuid(),
    user_id uuid references public.profiles (id) on delete set null,
    requested_user_id uuid not null,
    user_email text,
    display_name_snapshot text,
    reference text not null unique,
    reason text,
    status public.deletion_request_status not null default 'pending',
    requested_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    processed_at timestamptz,
    processed_by uuid references public.profiles (id) on delete set null,
    completion_note text,
    constraint deletion_reason_len check (reason is null or char_length(reason) <= 500)
);

create index if not exists deletion_requests_status_idx
    on public.account_deletion_requests (status, requested_at);
create index if not exists deletion_requests_user_idx
    on public.account_deletion_requests (requested_user_id, requested_at desc);

drop trigger if exists deletion_request_touch on public.account_deletion_requests;
create trigger deletion_request_touch before update on public.account_deletion_requests
for each row execute function public.touch_updated_at();

alter table public.account_deletion_requests enable row level security;

-- Members can read their own requests. They cannot insert directly (the RPC is
-- the only writer) and they have no update/delete policy at all, so a member
-- can never mark their own request completed.
drop policy if exists deletion_request_read_own on public.account_deletion_requests;
create policy deletion_request_read_own on public.account_deletion_requests
    for select to authenticated
    using (requested_user_id = auth.uid() or public.is_admin(auth.uid()));

/**
 * Creates a deletion request and returns its reference. Idempotent: an open
 * request is returned instead of creating a second one.
 */
create or replace function public.request_account_deletion(p_reason text default null)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_profile public.profiles;
    v_existing public.account_deletion_requests;
    v_reference text;
    v_email text;
    v_reason text := nullif(btrim(coalesce(p_reason, '')), '');
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if v_reason is not null and char_length(v_reason) > 500 then
        raise exception 'reason_too_long' using errcode = '22023';
    end if;

    select * into v_profile from public.profiles where id = v_user;

    -- The registered address comes from Auth, never from client input. It is
    -- stored for the confirmation email and is never returned to clients.
    select email into v_email from auth.users where id = v_user;

    select * into v_existing
    from public.account_deletion_requests
    where requested_user_id = v_user
      and status in ('pending', 'under_review', 'processing', 'more_information_required')
    order by requested_at desc
    limit 1;

    if found then
        return jsonb_build_object(
            'ok', true,
            'duplicate', true,
            'reference', v_existing.reference,
            'status', v_existing.status,
            'requested_at', v_existing.requested_at
        );
    end if;

    -- Human-quotable reference: MO-DEL- plus 8 hex characters.
    v_reference := 'MO-DEL-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 8));

    insert into public.account_deletion_requests (
        user_id, requested_user_id, user_email, display_name_snapshot,
        reference, reason
    ) values (
        v_user, v_user, v_email, v_profile.display_name, v_reference, v_reason
    );

    insert into public.audit_events (actor_id, action, subject_type, subject_id, metadata)
    values (
        v_user, 'account_deletion_requested', 'profile', v_user,
        jsonb_build_object('reference', v_reference)
    );

    return jsonb_build_object(
        'ok', true,
        'duplicate', false,
        'reference', v_reference,
        'status', 'pending',
        'requested_at', now(),
        'processing_timeframe', 'Reviewed and processed within 30 days'
    );
end;
$$;

create or replace function public.get_my_deletion_request()
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_row public.account_deletion_requests;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select * into v_row
    from public.account_deletion_requests
    where requested_user_id = v_user
    order by requested_at desc
    limit 1;

    if not found then
        return jsonb_build_object('exists', false);
    end if;

    return jsonb_build_object(
        'exists', true,
        'reference', v_row.reference,
        'status', v_row.status,
        'requested_at', v_row.requested_at,
        'updated_at', v_row.updated_at
    );
end;
$$;

/** Admin queue. Never returns another member's email or private fields. */
create or replace function public.admin_list_deletion_requests(p_status text default null)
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
    if v_user is null or not public.is_admin(v_user) then
        raise exception 'forbidden' using errcode = '42501';
    end if;

    select coalesce(jsonb_agg(jsonb_build_object(
        'id', r.id,
        'reference', r.reference,
        'requested_user_id', r.requested_user_id,
        'display_name', r.display_name_snapshot,
        'reason', r.reason,
        'status', r.status,
        'requested_at', r.requested_at,
        'updated_at', r.updated_at,
        'processed_at', r.processed_at
    ) order by r.requested_at), '[]'::jsonb)
    into v_rows
    from public.account_deletion_requests r
    where p_status is null or r.status::text = p_status;

    return v_rows;
end;
$$;

create or replace function public.admin_update_deletion_request(
    p_request_id uuid,
    p_status text,
    p_note text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_status public.deletion_request_status;
begin
    if v_user is null or not public.is_admin(v_user) then
        raise exception 'forbidden' using errcode = '42501';
    end if;
    if p_status = 'completed' then
        raise exception 'use_admin_process_deletion' using
            errcode = '22023',
            hint = 'Completed is only reachable through admin_process_account_deletion.';
    end if;

    begin
        v_status := p_status::public.deletion_request_status;
    exception when invalid_text_representation then
        raise exception 'invalid_status' using errcode = '22023';
    end;

    update public.account_deletion_requests
    set status = v_status, completion_note = coalesce(p_note, completion_note)
    where id = p_request_id;

    if not found then
        raise exception 'request_not_found' using errcode = 'P0002';
    end if;

    insert into public.audit_events (actor_id, action, subject_type, subject_id, metadata)
    values (
        v_user, 'account_deletion_status_changed', 'deletion_request', p_request_id,
        jsonb_build_object('status', v_status)
    );

    return jsonb_build_object('ok', true, 'status', v_status);
end;
$$;

/**
 * Authorised permanent deletion processing.
 *
 * Anonymises the profile, removes prompts, interests, private location and push
 * tokens, soft-deletes photos and queues their bytes for the storage janitor,
 * removes the Nexconn identity mapping, and records an audit event. Auth
 * sessions are revoked by the caller through the Admin API (service role), and
 * the auth user row is deleted there too — neither is possible from SQL without
 * the service key, which never lives in this database.
 */
create or replace function public.admin_process_account_deletion(
    p_request_id uuid,
    p_note text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_admin uuid := auth.uid();
    v_request public.account_deletion_requests;
    v_target uuid;
    v_photo record;
begin
    if v_admin is null or not public.is_admin(v_admin) then
        raise exception 'forbidden' using errcode = '42501';
    end if;

    select * into v_request
    from public.account_deletion_requests
    where id = p_request_id
    for update;

    if not found then
        raise exception 'request_not_found' using errcode = 'P0002';
    end if;
    if v_request.status = 'completed' then
        return jsonb_build_object('ok', true, 'duplicate', true);
    end if;

    v_target := v_request.requested_user_id;

    -- Queue every stored variant for physical removal, then soft-delete the row.
    for v_photo in
        select * from public.profile_photos where user_id = v_target and deleted_at is null
    loop
        insert into public.storage_cleanup_queue (user_id, object_key, storage_provider, reason)
        values (v_target, v_photo.object_key, v_photo.storage_provider, 'account_deletion');
        -- Variants live under the same derived prefix; queue them individually.
        insert into public.storage_cleanup_queue (user_id, object_key, storage_provider, reason)
        select v_target, v.value, v_photo.storage_provider, 'account_deletion'
        from jsonb_each_text(v_photo.variants) as v(key, value);
    end loop;

    update public.profile_photos
    set deleted_at = now(), is_primary = false, caption = null
    where user_id = v_target and deleted_at is null;

    delete from public.profile_prompt_answers where user_id = v_target;
    delete from public.user_interests where user_id = v_target;
    delete from public.heart_unlocks where user_id = v_target or target_user_id = v_target;

    update public.profiles
    set display_name = 'Deleted member',
        bio = '',
        profession = null,
        ideal_sunday = null,
        relationship_goals = '{}',
        height_cm = null,
        marital_status = null,
        zodiac = null,
        city = null,
        last_lat = null,
        last_lng = null,
        location = null,
        is_discoverable = false,
        discovery_paused = true,
        is_suspended = true,
        suspended_reason = 'account_deleted',
        onboarding_completed = false,
        deleted_at = now()
    where id = v_target;

    delete from public.notification_devices where user_id = v_target;
    delete from public.location_preferences where user_id = v_target;

    -- Nexconn identity: remove the mapping so no messaging identity survives.
    if to_regclass('public.nexconn_user_mapping') is not null then
        execute 'delete from public.nexconn_user_mapping where user_id = $1' using v_target;
    end if;

    update public.account_deletion_requests
    set status = 'completed',
        processed_at = now(),
        processed_by = v_admin,
        completion_note = coalesce(p_note, 'Profile anonymised and personal data removed')
    where id = p_request_id;

    insert into public.audit_events (actor_id, action, subject_type, subject_id, metadata)
    values (
        v_admin, 'account_deletion_processed', 'deletion_request', p_request_id,
        jsonb_build_object('user_id', v_target, 'reference', v_request.reference)
    );

    return jsonb_build_object(
        'ok', true,
        'reference', v_request.reference,
        'processed_at', now(),
        'auth_user_removal_required', true
    );
end;
$$;

/**
 * Public deletion-request entry point for the external HTTPS page.
 *
 * Google Play requires a web route that works without an active app session.
 * This is callable by `anon`, but it cannot read or delete anything: it only
 * records a request for the team. The response is deliberately identical for
 * known and unknown addresses, so the form cannot be used to enumerate accounts.
 */
create or replace function public.request_account_deletion_web(p_email text, p_reason text default null)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_email text := lower(btrim(coalesce(p_email, '')));
    v_reason text := left(nullif(btrim(coalesce(p_reason, '')), ''), 500);
    v_reference text;
    v_recent integer;
begin
    if v_email !~ '^[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}$' or char_length(v_email) > 320 then
        return jsonb_build_object('ok', false, 'code', 'invalid_email');
    end if;

    -- One open web request per address per day is enough to reach the team and
    -- cheap enough that a public form cannot be used to flood the queue.
    select count(*) into v_recent
    from public.account_deletion_requests
    where lower(coalesce(user_email, '')) = v_email
      and requested_at > now() - interval '24 hours';

    if v_recent = 0 then
        v_reference := 'MO-WEB-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 8));
        insert into public.account_deletion_requests (
            user_id, requested_user_id, user_email, display_name_snapshot, reference, reason
        ) values (
            null, gen_random_uuid(), v_email, null, v_reference,
            coalesce(v_reason, 'Submitted from the web deletion page')
        );
    end if;

    return jsonb_build_object(
        'ok', true,
        'message', 'If an account exists for that address, your deletion request has been recorded. ' ||
                   'The MakeOut team will email you a reference and process it within 30 days.'
    );
end;
$$;

-- ---------------------------------------------------------------------------
-- 10. Blocked-language helper (shared by prompts and profile fields)
-- ---------------------------------------------------------------------------
create or replace function public.contains_blocked_language(p_text text)
returns boolean
language sql
immutable
as $$
    select coalesce(p_text, '') ~* '\m(fuck|fucking|shit|bitch|bastard|asshole|cunt|porn|slut|whore|nigger|faggot)\M';
$$;

-- ---------------------------------------------------------------------------
-- 11. Configuration
-- ---------------------------------------------------------------------------
insert into public.application_configuration (key, value, description) values
    ('profile_prompt_max', '3'::jsonb, 'Maximum prompts a profile may show'),
    ('profile_prompt_min_chars', '3'::jsonb, 'Minimum answer length'),
    ('profile_prompt_max_chars', '300'::jsonb, 'Maximum answer length'),
    ('super_like_window_days', '7'::jsonb, 'Rolling window for the free Super Like'),
    ('super_like_free_per_week', '1'::jsonb, 'Complimentary Super Likes per rolling window'),
    ('heart_dev_starting_balance', '0'::jsonb, 'Development-only starting Hearts. Set a test value in staging only.'),
    ('account_deletion_processing_days', '30'::jsonb, 'Disclosed processing timeframe')
on conflict (key) do update set
    description = excluded.description;

-- ---------------------------------------------------------------------------
-- 12. Grants
-- ---------------------------------------------------------------------------
revoke all on function public.list_profile_prompts() from public, anon;
revoke all on function public.get_my_prompts() from public, anon;
revoke all on function public.set_profile_prompts(jsonb) from public, anon;
revoke all on function public.send_super_like(uuid, text) from public, anon;
revoke all on function public.super_like_status() from public, anon;
revoke all on function public.get_heart_wallet() from public, anon;
revoke all on function public.begin_heart_ad_session(text) from public, anon;
revoke all on function public.get_ad_reward_status(text) from public, anon;
revoke all on function public.spend_hearts(text, text) from public, anon;
revoke all on function public.unlock_liker_with_hearts(uuid) from public, anon;
revoke all on function public.update_my_profile(jsonb) from public, anon;
revoke all on function public.update_my_interests(uuid[]) from public, anon;
revoke all on function public.update_photo_details(uuid, text, integer, boolean) from public, anon;
revoke all on function public.set_photo_order(uuid[]) from public, anon;
revoke all on function public.request_account_deletion(text) from public, anon;
revoke all on function public.get_my_deletion_request() from public, anon;
revoke all on function public.admin_list_deletion_requests(text) from public, anon, authenticated;
revoke all on function public.admin_update_deletion_request(uuid, text, text) from public, anon, authenticated;
revoke all on function public.admin_process_account_deletion(uuid, text) from public, anon, authenticated;

-- SSV credit is trusted-server only.
revoke all on function public.credit_verified_heart_reward(text, text, integer, text, jsonb)
    from public, anon, authenticated;
grant execute on function public.credit_verified_heart_reward(text, text, integer, text, jsonb)
    to service_role;

grant execute on function public.list_profile_prompts() to authenticated, anon;
grant execute on function public.get_my_prompts() to authenticated;
grant execute on function public.set_profile_prompts(jsonb) to authenticated;
grant execute on function public.send_super_like(uuid, text) to authenticated;
grant execute on function public.super_like_status() to authenticated;
grant execute on function public.get_heart_wallet() to authenticated;
grant execute on function public.begin_heart_ad_session(text) to authenticated;
grant execute on function public.get_ad_reward_status(text) to authenticated;
grant execute on function public.spend_hearts(text, text) to authenticated;
grant execute on function public.unlock_liker_with_hearts(uuid) to authenticated;
grant execute on function public.update_my_profile(jsonb) to authenticated;
grant execute on function public.update_my_interests(uuid[]) to authenticated;
grant execute on function public.update_photo_details(uuid, text, integer, boolean) to authenticated;
grant execute on function public.set_photo_order(uuid[]) to authenticated;
grant execute on function public.request_account_deletion(text) to authenticated;
grant execute on function public.get_my_deletion_request() to authenticated;

-- Admin RPCs additionally require public.is_admin(auth.uid()); the grant is
-- what lets an authenticated admin call them at all.
grant execute on function public.admin_list_deletion_requests(text) to authenticated;
grant execute on function public.admin_update_deletion_request(uuid, text, text) to authenticated;
grant execute on function public.admin_process_account_deletion(uuid, text) to authenticated;

-- Public web deletion form. Records a request only; reads and deletes nothing.
revoke all on function public.request_account_deletion_web(text, text) from public;
grant execute on function public.request_account_deletion_web(text, text) to anon, authenticated;

notify pgrst, 'reload schema';
