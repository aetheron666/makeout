-- ===========================================================================
-- MakeOut :: 0001 : core schema
-- Postgres 15+ (Supabase). Every table is user-scoped and guarded by RLS in
-- 0003_rls.sql. No personal data is duplicated from auth.users except the id.
-- ===========================================================================

create extension if not exists pgcrypto;

-- ---------------------------------------------------------------------------
-- Enums
-- ---------------------------------------------------------------------------
do $$ begin
    create type public.discovery_intent as enum ('dating', 'friendship', 'both');
exception when duplicate_object then null; end $$;

do $$ begin
    create type public.gender_identity as enum ('woman', 'man', 'non_binary', 'other', 'prefer_not_to_say');
exception when duplicate_object then null; end $$;

do $$ begin
    create type public.marital_status as enum ('single', 'divorced', 'widowed', 'separated', 'prefer_not_to_say');
exception when duplicate_object then null; end $$;

do $$ begin
    create type public.photo_moderation_status as enum ('pending', 'approved', 'rejected', 'removed');
exception when duplicate_object then null; end $$;

do $$ begin
    create type public.swipe_action as enum ('like', 'pass');
exception when duplicate_object then null; end $$;

do $$ begin
    create type public.message_state as enum ('sent', 'delivered', 'read');
exception when duplicate_object then null; end $$;

do $$ begin
    create type public.report_status as enum ('open', 'reviewing', 'resolved', 'dismissed');
exception when duplicate_object then null; end $$;

do $$ begin
    create type public.moderation_action_kind as enum ('none', 'warn', 'hide_profile', 'suspend', 'ban');
exception when duplicate_object then null; end $$;

do $$ begin
    create type public.verification_status as enum ('unverified', 'pending', 'verified');
exception when duplicate_object then null; end $$;

do $$ begin
    create type public.reward_state as enum ('pending', 'verified', 'rejected');
exception when duplicate_object then null; end $$;

-- ---------------------------------------------------------------------------
-- Shared triggers
-- ---------------------------------------------------------------------------
create or replace function public.touch_updated_at()
returns trigger
language plpgsql
as $$
begin
    new.updated_at = now();
    return new;
end;
$$;

-- ---------------------------------------------------------------------------
-- profiles : one row per authenticated user
-- ---------------------------------------------------------------------------
create table if not exists public.profiles (
    id uuid primary key references auth.users (id) on delete cascade,
    display_name text not null default '',
    birth_date date,
    gender public.gender_identity not null default 'prefer_not_to_say',
    intent public.discovery_intent not null default 'both',
    bio text not null default '',
    height_cm smallint,
    marital_status public.marital_status,
    zodiac text,
    city text,
    -- Coarse coordinates only: rounded to 2 decimals (~1.1 km) before storage.
    last_lat double precision,
    last_lng double precision,
    location_updated_at timestamptz,
    is_premium boolean not null default false,
    is_verified boolean not null default false,
    onboarding_completed boolean not null default false,
    is_discoverable boolean not null default true,
    discovery_paused boolean not null default false,
    show_height boolean not null default true,
    show_marital_status boolean not null default true,
    show_in_view_history boolean not null default true,
    is_suspended boolean not null default false,
    suspended_reason text,
    photo_approved_count integer not null default 0,
    last_active_at timestamptz not null default now(),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    deleted_at timestamptz,
    constraint profiles_display_name_len check (char_length(display_name) <= 30),
    constraint profiles_bio_len check (char_length(bio) <= 200),
    constraint profiles_height_range check (height_cm is null or height_cm between 120 and 230),
    constraint profiles_zodiac_valid check (
        zodiac is null or zodiac in (
            'aries','taurus','gemini','cancer','leo','virgo','libra','scorpio',
            'sagittarius','capricorn','aquarius','pisces'
        )
    ),
    constraint profiles_coords_valid check (
        (last_lat is null and last_lng is null)
        or (last_lat between -90 and 90 and last_lng between -180 and 180)
    )
);

comment on column public.profiles.birth_date is
    'Private. Never exposed through any RPC; only a derived age is returned.';
comment on column public.profiles.last_lat is
    'Coarse location, rounded to 2 decimal places. Exact GPS is never persisted.';

drop trigger if exists profiles_touch on public.profiles;
create trigger profiles_touch before update on public.profiles
for each row execute function public.touch_updated_at();

-- Adults only. Enforced server-side because CHECK cannot use current_date.
create or replace function public.enforce_adult_profile()
returns trigger
language plpgsql
as $$
begin
    if new.birth_date is not null and new.birth_date > (current_date - interval '18 years') then
        raise exception 'age_restricted' using
            errcode = '23514',
            hint = 'MakeOut is available to adults aged 18 and over.';
    end if;
    return new;
end;
$$;

drop trigger if exists profiles_adult_check on public.profiles;
create trigger profiles_adult_check before insert or update of birth_date on public.profiles
for each row execute function public.enforce_adult_profile();

-- ---------------------------------------------------------------------------
-- profile_preferences : discovery filters (kept out of profiles on purpose)
-- ---------------------------------------------------------------------------
create table if not exists public.profile_preferences (
    user_id uuid primary key references public.profiles (id) on delete cascade,
    discover_genders public.gender_identity[] not null default '{}',
    min_age smallint not null default 18,
    max_age smallint not null default 45,
    max_distance_km smallint not null default 50,
    intent public.discovery_intent not null default 'both',
    rediscover_passed boolean not null default false,
    updated_at timestamptz not null default now(),
    constraint prefs_age_order check (min_age >= 18 and max_age <= 99 and min_age <= max_age),
    constraint prefs_distance check (max_distance_km between 1 and 500)
);

drop trigger if exists prefs_touch on public.profile_preferences;
create trigger prefs_touch before update on public.profile_preferences
for each row execute function public.touch_updated_at();

-- ---------------------------------------------------------------------------
-- media
-- ---------------------------------------------------------------------------
create table if not exists public.profile_photos (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references public.profiles (id) on delete cascade,
    storage_provider text not null default 'supabase',
    object_key text not null,
    variants jsonb not null default '{}'::jsonb,
    width integer,
    height integer,
    bytes integer,
    blur_hash text,
    checksum text,
    caption text,
    position smallint not null default 0,
    is_primary boolean not null default false,
    moderation_status public.photo_moderation_status not null default 'pending',
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    deleted_at timestamptz,
    constraint photos_provider_valid check (storage_provider in ('supabase', 'oci', 'r2')),
    constraint photos_caption_len check (caption is null or char_length(caption) <= 80),
    constraint photos_variants_object check (jsonb_typeof(variants) = 'object'),
    constraint photos_key_scoped check (object_key like user_id::text || '/%')
);

create index if not exists profile_photos_user_idx
    on public.profile_photos (user_id) where deleted_at is null;
create unique index if not exists profile_photos_one_primary
    on public.profile_photos (user_id) where is_primary and deleted_at is null;
create index if not exists profile_photos_moderation_idx
    on public.profile_photos (moderation_status) where deleted_at is null;

drop trigger if exists photos_touch on public.profile_photos;
create trigger photos_touch before update on public.profile_photos
for each row execute function public.touch_updated_at();

-- Maximum four active photos per profile.
create or replace function public.enforce_photo_limit()
returns trigger
language plpgsql
as $$
declare
    active_count integer;
begin
    select count(*) into active_count
    from public.profile_photos
    where user_id = new.user_id and deleted_at is null and id <> new.id;

    if active_count >= 4 then
        raise exception 'photo_limit_reached' using
            errcode = '23514',
            hint = 'A profile can have at most four photos.';
    end if;
    return new;
end;
$$;

drop trigger if exists photos_limit on public.profile_photos;
create trigger photos_limit before insert on public.profile_photos
for each row execute function public.enforce_photo_limit();

-- Keep profiles.photo_approved_count in sync so discovery can filter cheaply.
create or replace function public.sync_photo_count()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
    target_user uuid;
begin
    target_user := coalesce(new.user_id, old.user_id);
    update public.profiles p
    set photo_approved_count = (
        select count(*) from public.profile_photos ph
        where ph.user_id = target_user
          and ph.moderation_status = 'approved'
          and ph.deleted_at is null
    )
    where p.id = target_user;
    return null;
end;
$$;

drop trigger if exists photos_sync_count on public.profile_photos;
create trigger photos_sync_count after insert or update of moderation_status, deleted_at or delete
on public.profile_photos
for each row execute function public.sync_photo_count();

-- Objects whose bytes should be deleted by the media janitor edge function.
create table if not exists public.storage_cleanup_queue (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null,
    object_key text not null,
    storage_provider text not null default 'supabase',
    reason text not null default 'deleted',
    created_at timestamptz not null default now(),
    processed_at timestamptz
);
create index if not exists storage_cleanup_pending_idx
    on public.storage_cleanup_queue (created_at) where processed_at is null;

-- ---------------------------------------------------------------------------
-- interests (normalized catalog)
-- ---------------------------------------------------------------------------
create table if not exists public.interest_categories (
    id uuid primary key default gen_random_uuid(),
    slug text not null unique,
    name text not null,
    emoji text not null default '✨',
    sort_order smallint not null default 0
);

create table if not exists public.interests (
    id uuid primary key default gen_random_uuid(),
    category_id uuid not null references public.interest_categories (id) on delete cascade,
    slug text not null unique,
    name text not null,
    emoji text not null default '•',
    is_adult boolean not null default false,
    is_active boolean not null default true,
    sort_order smallint not null default 0
);
create index if not exists interests_category_idx on public.interests (category_id, sort_order);

create table if not exists public.user_interests (
    user_id uuid not null references public.profiles (id) on delete cascade,
    interest_id uuid not null references public.interests (id) on delete cascade,
    created_at timestamptz not null default now(),
    primary key (user_id, interest_id)
);
create index if not exists user_interests_interest_idx on public.user_interests (interest_id);

-- ---------------------------------------------------------------------------
-- discovery
-- ---------------------------------------------------------------------------
create table if not exists public.swipes (
    id uuid primary key default gen_random_uuid(),
    swiper_id uuid not null references public.profiles (id) on delete cascade,
    target_id uuid not null references public.profiles (id) on delete cascade,
    action public.swipe_action not null,
    created_at timestamptz not null default now(),
    constraint swipes_no_self check (swiper_id <> target_id),
    constraint swipes_unique unique (swiper_id, target_id)
);
create index if not exists swipes_likes_idx
    on public.swipes (target_id, swiper_id) where action = 'like';
create index if not exists swipes_swiper_idx on public.swipes (swiper_id, created_at desc);

create table if not exists public.discovery_sessions (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references public.profiles (id) on delete cascade,
    cursor text,
    filters jsonb not null default '{}'::jsonb,
    created_at timestamptz not null default now(),
    expires_at timestamptz not null default now() + interval '1 hour'
);
create index if not exists discovery_sessions_user_idx on public.discovery_sessions (user_id, created_at desc);

-- One row per viewer/target/day: refreshes never inflate view counts.
create table if not exists public.profile_views (
    id uuid primary key default gen_random_uuid(),
    viewer_id uuid not null references public.profiles (id) on delete cascade,
    viewed_id uuid not null references public.profiles (id) on delete cascade,
    viewed_day date not null default ((now() at time zone 'utc')::date),
    created_at timestamptz not null default now(),
    constraint views_no_self check (viewer_id <> viewed_id),
    constraint views_unique_per_day unique (viewer_id, viewed_id, viewed_day)
);
create index if not exists profile_views_target_idx
    on public.profile_views (viewed_id, created_at desc);

create table if not exists public.location_preferences (
    user_id uuid primary key references public.profiles (id) on delete cascade,
    mode text not null default 'auto',
    manual_city text,
    lat double precision,
    lng double precision,
    max_distance_km smallint not null default 50,
    updated_at timestamptz not null default now(),
    constraint location_mode_valid check (mode in ('auto', 'manual', 'off')),
    constraint location_distance_valid check (max_distance_km between 1 and 500)
);

-- ---------------------------------------------------------------------------
-- matching
-- ---------------------------------------------------------------------------
create table if not exists public.matches (
    id uuid primary key default gen_random_uuid(),
    -- user_a < user_b guarantees one row per pair regardless of who liked first.
    user_a uuid not null references public.profiles (id) on delete cascade,
    user_b uuid not null references public.profiles (id) on delete cascade,
    created_at timestamptz not null default now(),
    closed_at timestamptz,
    closure_reason text,
    constraint matches_ordered check (user_a < user_b),
    constraint matches_unique unique (user_a, user_b)
);
create index if not exists matches_user_a_idx on public.matches (user_a, created_at desc);
create index if not exists matches_user_b_idx on public.matches (user_b, created_at desc);

create table if not exists public.conversations (
    id uuid primary key default gen_random_uuid(),
    match_id uuid not null unique references public.matches (id) on delete cascade,
    created_at timestamptz not null default now(),
    last_message_at timestamptz,
    last_message_preview text,
    is_locked boolean not null default false
);
create index if not exists conversations_last_message_idx
    on public.conversations (last_message_at desc nulls last);

create table if not exists public.conversation_members (
    conversation_id uuid not null references public.conversations (id) on delete cascade,
    user_id uuid not null references public.profiles (id) on delete cascade,
    joined_at timestamptz not null default now(),
    last_read_at timestamptz not null default now(),
    primary key (conversation_id, user_id)
);
create index if not exists conversation_members_user_idx on public.conversation_members (user_id);

-- ---------------------------------------------------------------------------
-- messaging
-- ---------------------------------------------------------------------------
create table if not exists public.messages (
    id uuid primary key default gen_random_uuid(),
    conversation_id uuid not null references public.conversations (id) on delete cascade,
    sender_id uuid not null references public.profiles (id) on delete cascade,
    body text not null,
    client_message_id uuid not null,
    created_at timestamptz not null default now(),
    edited_at timestamptz,
    deleted_at timestamptz,
    constraint messages_body_len check (char_length(body) between 1 and 2000),
    -- Idempotency: a retried client id can never create a second row.
    constraint messages_client_unique unique (sender_id, client_message_id)
);
create index if not exists messages_thread_idx
    on public.messages (conversation_id, created_at desc, id desc)
    where deleted_at is null;

create table if not exists public.message_receipts (
    message_id uuid not null references public.messages (id) on delete cascade,
    user_id uuid not null references public.profiles (id) on delete cascade,
    state public.message_state not null default 'sent',
    updated_at timestamptz not null default now(),
    primary key (message_id, user_id)
);
create index if not exists receipts_user_idx on public.message_receipts (user_id, state);

-- Reserved for voice notes / image messages.
create table if not exists public.message_attachments (
    id uuid primary key default gen_random_uuid(),
    message_id uuid not null references public.messages (id) on delete cascade,
    kind text not null default 'image',
    object_key text,
    metadata jsonb not null default '{}'::jsonb,
    created_at timestamptz not null default now(),
    constraint attachment_kind_valid check (kind in ('image', 'voice', 'file'))
);

-- ---------------------------------------------------------------------------
-- safety / moderation
-- ---------------------------------------------------------------------------
create table if not exists public.user_blocks (
    id uuid primary key default gen_random_uuid(),
    blocker_id uuid not null references public.profiles (id) on delete cascade,
    blocked_id uuid not null references public.profiles (id) on delete cascade,
    reason text,
    created_at timestamptz not null default now(),
    constraint blocks_no_self check (blocker_id <> blocked_id),
    constraint blocks_unique unique (blocker_id, blocked_id)
);
create index if not exists blocks_blocker_idx on public.user_blocks (blocker_id);
create index if not exists blocks_blocked_idx on public.user_blocks (blocked_id);

create table if not exists public.user_reports (
    id uuid primary key default gen_random_uuid(),
    reporter_id uuid not null references public.profiles (id) on delete cascade,
    reported_user_id uuid not null references public.profiles (id) on delete cascade,
    message_id uuid references public.messages (id) on delete set null,
    reason text not null,
    details text,
    status public.report_status not null default 'open',
    created_at timestamptz not null default now(),
    resolved_at timestamptz,
    resolution_note text,
    constraint reports_no_self check (reporter_id <> reported_user_id),
    constraint reports_reason_len check (char_length(reason) between 3 and 120),
    constraint reports_details_len check (details is null or char_length(details) <= 1000)
);
create index if not exists reports_status_idx on public.user_reports (status, created_at);
create index if not exists reports_target_idx on public.user_reports (reported_user_id);

create table if not exists public.moderation_queue (
    id uuid primary key default gen_random_uuid(),
    subject_type text not null,
    subject_id uuid not null,
    report_id uuid references public.user_reports (id) on delete cascade,
    reason text not null,
    priority smallint not null default 5,
    status public.report_status not null default 'open',
    assigned_to uuid references public.profiles (id) on delete set null,
    created_at timestamptz not null default now(),
    resolved_at timestamptz,
    constraint moderation_subject_valid check (subject_type in ('profile', 'photo', 'message'))
);
create index if not exists moderation_queue_open_idx
    on public.moderation_queue (status, priority, created_at);

create table if not exists public.moderation_actions (
    id uuid primary key default gen_random_uuid(),
    moderator_id uuid not null references public.profiles (id) on delete cascade,
    subject_type text not null,
    subject_id uuid not null,
    action public.moderation_action_kind not null,
    notes text,
    created_at timestamptz not null default now()
);

create table if not exists public.user_verification_status (
    user_id uuid primary key references public.profiles (id) on delete cascade,
    status public.verification_status not null default 'unverified',
    method text,
    verified_at timestamptz,
    updated_at timestamptz not null default now()
);

-- ---------------------------------------------------------------------------
-- notifications
-- ---------------------------------------------------------------------------
create table if not exists public.notification_devices (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references public.profiles (id) on delete cascade,
    fcm_token text not null unique,
    platform text not null default 'android',
    app_version text,
    locale text,
    last_seen_at timestamptz not null default now(),
    created_at timestamptz not null default now()
);
create index if not exists notification_devices_user_idx on public.notification_devices (user_id);

create table if not exists public.notification_preferences (
    user_id uuid primary key references public.profiles (id) on delete cascade,
    new_match boolean not null default true,
    new_message boolean not null default true,
    new_like boolean not null default true,
    profile_view boolean not null default false,
    security boolean not null default true,
    message_preview boolean not null default false,
    quiet_hours_start smallint,
    quiet_hours_end smallint,
    updated_at timestamptz not null default now(),
    constraint quiet_hours_range check (
        (quiet_hours_start is null and quiet_hours_end is null)
        or (quiet_hours_start between 0 and 23 and quiet_hours_end between 0 and 23)
    )
);

-- ---------------------------------------------------------------------------
-- advertising / quotas
-- ---------------------------------------------------------------------------
create table if not exists public.rewarded_ad_events (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references public.profiles (id) on delete cascade,
    placement text not null,
    provider text not null default 'admob',
    ad_unit text,
    -- Client-issued claim nonce, echoed back by AdMob SSV as custom_data.
    claim_token text not null unique,
    -- AdMob SSV transaction id: unique across all events, prevents replay.
    transaction_id text unique,
    state public.reward_state not null default 'pending',
    reward_units integer not null default 0,
    reward_amount_micros bigint,
    metadata jsonb not null default '{}'::jsonb,
    created_at timestamptz not null default now(),
    verified_at timestamptz
);
create index if not exists rewarded_events_user_idx on public.rewarded_ad_events (user_id, created_at desc);
create index if not exists rewarded_events_claim_idx on public.rewarded_ad_events (claim_token);

create table if not exists public.ad_reward_grants (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references public.profiles (id) on delete cascade,
    ad_event_id uuid not null references public.rewarded_ad_events (id) on delete cascade,
    placement text not null,
    units integer not null check (units > 0),
    consumed_at timestamptz,
    expires_at timestamptz not null default now() + interval '24 hours',
    created_at timestamptz not null default now()
);
create index if not exists grants_user_idx
    on public.ad_reward_grants (user_id, consumed_at, expires_at);

create table if not exists public.daily_usage_limits (
    user_id uuid not null references public.profiles (id) on delete cascade,
    usage_day date not null default ((now() at time zone 'utc')::date),
    likes_used integer not null default 0,
    intros_used integer not null default 0,
    bonus_likes integer not null default 0,
    primary key (user_id, usage_day)
);

-- ---------------------------------------------------------------------------
-- administration
-- ---------------------------------------------------------------------------
create table if not exists public.admin_roles (
    user_id uuid primary key references public.profiles (id) on delete cascade,
    role text not null,
    granted_at timestamptz not null default now(),
    constraint admin_role_valid check (role in ('admin', 'moderator', 'support'))
);

create table if not exists public.audit_events (
    id uuid primary key default gen_random_uuid(),
    actor_id uuid references public.profiles (id) on delete set null,
    action text not null,
    subject_type text,
    subject_id uuid,
    metadata jsonb not null default '{}'::jsonb,
    created_at timestamptz not null default now()
);
create index if not exists audit_events_created_idx on public.audit_events (created_at desc);

create table if not exists public.feature_flags (
    key text primary key,
    enabled boolean not null default false,
    rollout_pct smallint not null default 100 check (rollout_pct between 0 and 100),
    description text,
    updated_at timestamptz not null default now()
);

create table if not exists public.application_configuration (
    key text primary key,
    value jsonb not null,
    description text,
    updated_at timestamptz not null default now()
);

-- ---------------------------------------------------------------------------
-- Helper functions used by RLS and RPCs
-- ---------------------------------------------------------------------------
create or replace function public.is_admin(p_user uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select exists (
        select 1 from public.admin_roles r
        where r.user_id = p_user and r.role in ('admin', 'moderator')
    );
$$;

create or replace function public.blocked_between(p_a uuid, p_b uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select exists (
        select 1 from public.user_blocks b
        where (b.blocker_id = p_a and b.blocked_id = p_b)
           or (b.blocker_id = p_b and b.blocked_id = p_a)
    );
$$;

create or replace function public.shares_match(p_a uuid, p_b uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select exists (
        select 1 from public.matches m
        where m.closed_at is null
          and ((m.user_a = p_a and m.user_b = p_b) or (m.user_a = p_b and m.user_b = p_a))
    );
$$;

create or replace function public.is_conversation_member(p_conversation uuid, p_user uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select exists (
        select 1 from public.conversation_members m
        where m.conversation_id = p_conversation and m.user_id = p_user
    );
$$;

-- Haversine distance in kilometres (earth radius 6371 km).
create or replace function public.distance_km(
    p_lat1 double precision, p_lng1 double precision,
    p_lat2 double precision, p_lng2 double precision
)
returns double precision
language sql
immutable
as $$
    select 6371.0 * 2 * asin(
        sqrt(
            power(sin(radians(p_lat2 - p_lat1) / 2), 2)
            + cos(radians(p_lat1)) * cos(radians(p_lat2))
              * power(sin(radians(p_lng2 - p_lng1) / 2), 2)
        )
    );
$$;

-- Rounds a coordinate to ~1.1 km so exact positions are never stored or shared.
create or replace function public.coarsen_coordinate(p_value double precision)
returns double precision
language sql
immutable
as $$
    select round(p_value::numeric, 2)::double precision;
$$;

-- Server-side mirror of the Kotlin display-name validator.
create or replace function public.is_valid_display_name(p_name text)
returns boolean
language plpgsql
immutable
as $$
declare
    v text := btrim(coalesce(p_name, ''));
begin
    if char_length(v) < 2 or char_length(v) > 30 then return false; end if;
    if v ~ '[0-9]' then return false; end if;
    if v !~ '^[[:alpha:]][[:alpha:][:space:]''’\-]*$' then return false; end if;
    if v ~ '\m(fuck|shit|bitch|bastard|asshole|cunt|porn|slut|whore|nigger|faggot)\M' then return false; end if;
    return true;
end;
$$;

create or replace function public.app_config_text(p_key text, p_default text)
returns text
language sql
stable
security definer
set search_path = public
as $$
    select coalesce((value #>> '{}'), p_default)
    from public.application_configuration
    where key = p_key;
$$;

create or replace function public.app_config_int(p_key text, p_default integer)
returns integer
language sql
stable
security definer
set search_path = public
as $$
    select coalesce((value #>> '{}')::integer, p_default)
    from public.application_configuration
    where key = p_key;
$$;
