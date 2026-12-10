-- ===========================================================================
-- MakeOut :: 20261201 : v0.3.3 onboarding RPC + photo-upload integrity
--
-- Root causes fixed here:
--   B) `complete_onboarding` existed only as `complete_onboarding(jsonb)`.
--      PostgREST resolves RPC arguments by name, and the client posted a flat
--      JSON object, so it looked for a function with 14 named arguments and
--      answered `Could not find the function public.complete_onboarding(...)`.
--   C) The client inserted `profile_photos` rows directly with
--      `is_primary = true`. A retry inserted a second primary row and hit
--      `profile_photos_one_primary`. Registration now happens through an
--      idempotent, row-locked RPC keyed by a stable upload id.
--
-- Additive only: no table, constraint, index or user row is dropped.
-- ===========================================================================

-- ---------------------------------------------------------------------------
-- 1. Stable upload identifier for idempotent photo retries
-- ---------------------------------------------------------------------------
alter table public.profile_photos
    add column if not exists upload_id uuid;

comment on column public.profile_photos.upload_id is
    'Client-generated, stable for the lifetime of one picked photograph. '
    'Reused across network/button retries so a retry never inserts a second row.';

-- One row per (user, upload). Partial: soft-deleted rows keep their history.
create unique index if not exists profile_photos_user_upload
    on public.profile_photos (user_id, upload_id)
    where deleted_at is null and upload_id is not null;

-- photo_json gains the upload key so retries can be reconciled without
-- exposing anything else. Existing callers ignore unknown keys.
create or replace function public.photo_json(p_photo public.profile_photos)
returns jsonb
language sql
immutable
as $$
    select jsonb_build_object(
        'id', p_photo.id,
        'upload_id', p_photo.upload_id,
        'variants', p_photo.variants,
        'caption', p_photo.caption,
        'position', p_photo.position,
        'is_primary', p_photo.is_primary,
        'width', p_photo.width,
        'height', p_photo.height,
        'blur_hash', p_photo.blur_hash,
        'moderation_status', p_photo.moderation_status
    );
$$;

-- ---------------------------------------------------------------------------
-- 2. Retire the payload-object overload
--
-- It is the only published signature and it is unreachable from the client,
-- which posts flat named arguments. Removing it avoids an ambiguous overload
-- and a stale PostgREST cache entry.
-- ---------------------------------------------------------------------------
drop function if exists public.complete_onboarding(jsonb);

-- ---------------------------------------------------------------------------
-- 3. Canonical `complete_onboarding` contract (named args, snake_case)
--
-- The Kotlin payload uses exactly these keys and types:
--   bio text, birth_date date, discover_genders text[], discover_intent text,
--   display_name text, gender text, height_cm integer, intent text,
--   interest_ids uuid[], marital_status text, max_age integer,
--   max_distance_km integer, min_age integer, zodiac text
--
-- SECURITY DEFINER + pinned search_path: the caller can only ever act on
-- auth.uid(), never on an id supplied by the client.
-- ---------------------------------------------------------------------------
create or replace function public.complete_onboarding(
    bio text default '',
    birth_date date default null,
    discover_genders text[] default '{}',
    discover_intent text default null,
    display_name text default '',
    gender text default null,
    height_cm integer default null,
    intent text default null,
    interest_ids uuid[] default '{}',
    marital_status text default null,
    max_age integer default 45,
    max_distance_km integer default 50,
    min_age integer default 18,
    zodiac text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_name text := btrim(coalesce(display_name, ''));
    v_bio text := btrim(coalesce(bio, ''));
    v_zodiac text := nullif(btrim(coalesce(zodiac, '')), '');
    v_gender public.gender_identity;
    v_intent public.discovery_intent;
    v_marital public.marital_status;
    v_discover_intent public.discovery_intent;
    v_genders public.gender_identity[];
    v_interest_ids uuid[] := coalesce(interest_ids, '{}');
    v_matched_interests integer;
    v_photo_count integer;
    v_primary_count integer;
    v_min_age integer := coalesce(min_age, 18);
    v_max_age integer := coalesce(max_age, 45);
    v_max_distance integer := coalesce(max_distance_km, 50);
begin
    -- ---- authentication ---------------------------------------------------
    if v_user is null then
        raise exception 'unauthorized' using errcode = '42501';
    end if;

    -- ---- profile validation (never trusted from the client) ----------------
    if not public.is_valid_display_name(v_name) then
        raise exception 'invalid_display_name' using
            errcode = '22023',
            hint = '2-30 letters, spaces, apostrophes or hyphens.';
    end if;
    if birth_date is null or birth_date > (current_date - interval '18 years') then
        raise exception 'age_restricted' using errcode = '22023';
    end if;
    if char_length(v_bio) > 200 then
        raise exception 'bio_too_long' using errcode = '22023';
    end if;
    if height_cm is not null and (height_cm < 120 or height_cm > 230) then
        raise exception 'invalid_height' using errcode = '22023';
    end if;
    if v_zodiac is not null and v_zodiac not in (
        'aries','taurus','gemini','cancer','leo','virgo','libra','scorpio',
        'sagittarius','capricorn','aquarius','pisces') then
        raise exception 'invalid_zodiac' using errcode = '22023';
    end if;

    v_gender := coalesce(nullif(gender, '')::public.gender_identity, 'prefer_not_to_say');
    v_intent := coalesce(nullif(intent, '')::public.discovery_intent, 'both');
    v_marital := nullif(btrim(coalesce(marital_status, '')), '')::public.marital_status;
    v_discover_intent := nullif(btrim(coalesce(discover_intent, '')), '')::public.discovery_intent;

    -- ---- discovery preferences --------------------------------------------
    if v_min_age < 18 or v_max_age > 99 or v_min_age > v_max_age then
        raise exception 'invalid_age_range' using errcode = '22023';
    end if;
    if v_max_distance < 1 or v_max_distance > 500 then
        raise exception 'invalid_distance' using errcode = '22023';
    end if;

    select coalesce(array_agg(distinct value::public.gender_identity), '{}')
    into v_genders
    from unnest(coalesce(discover_genders, '{}')) value;

    -- ---- interests: at least 3, at most 12, all real catalogue rows -------
    select coalesce(array_agg(distinct id), '{}') into v_interest_ids
    from unnest(v_interest_ids) id;

    if coalesce(array_length(v_interest_ids, 1), 0) < 3 then
        raise exception 'interest_minimum' using errcode = '22023';
    end if;
    if coalesce(array_length(v_interest_ids, 1), 0) > 12 then
        raise exception 'interest_maximum' using errcode = '22023';
    end if;

    select count(*) into v_matched_interests
    from public.interests i
    where i.id = any (v_interest_ids) and i.is_active;

    if v_matched_interests <> array_length(v_interest_ids, 1) then
        raise exception 'invalid_interest' using
            errcode = '22023',
            hint = 'Reconnect and pick your interests again.';
    end if;

    -- ---- photos: at least one stored record, exactly one cover ------------
    select count(*), count(*) filter (where is_primary)
    into v_photo_count, v_primary_count
    from public.profile_photos
    where user_id = v_user and deleted_at is null;

    if v_photo_count < 1 then
        raise exception 'photo_required' using errcode = '22023';
    end if;

    -- Normalise a legacy profile that has photos but no cover. The partial
    -- unique index guarantees at most one, so this cannot create a duplicate.
    if v_primary_count = 0 then
        update public.profile_photos set is_primary = true
        where id = (
            select id from public.profile_photos
            where user_id = v_user and deleted_at is null
            order by position, created_at
            limit 1
        );
    elsif v_primary_count > 1 then
        -- Defensive: keep the earliest cover only.
        update public.profile_photos set is_primary = false
        where user_id = v_user and deleted_at is null and is_primary
          and id <> (
              select id from public.profile_photos
              where user_id = v_user and deleted_at is null and is_primary
              order by position, created_at
              limit 1
          );
    end if;

    -- ---- transactional writes --------------------------------------------
    insert into public.profiles (
        id, display_name, birth_date, gender, intent, bio, height_cm,
        marital_status, zodiac, onboarding_completed
    )
    values (
        v_user, v_name, birth_date, v_gender, v_intent, v_bio, height_cm,
        v_marital, v_zodiac, true
    )
    on conflict (id) do update set
        display_name = excluded.display_name,
        birth_date = excluded.birth_date,
        gender = excluded.gender,
        intent = excluded.intent,
        bio = excluded.bio,
        height_cm = excluded.height_cm,
        marital_status = excluded.marital_status,
        zodiac = excluded.zodiac,
        onboarding_completed = true;

    -- Idempotent: replace the member's own selection, never append.
    delete from public.user_interests where user_id = v_user;
    insert into public.user_interests (user_id, interest_id)
    select v_user, id from unnest(v_interest_ids) id
    on conflict (user_id, interest_id) do nothing;

    insert into public.profile_preferences (
        user_id, discover_genders, min_age, max_age, max_distance_km, intent
    )
    values (
        v_user, v_genders, v_min_age::smallint, v_max_age::smallint,
        v_max_distance::smallint, coalesce(v_discover_intent, v_intent)
    )
    on conflict (user_id) do update set
        discover_genders = excluded.discover_genders,
        min_age = excluded.min_age,
        max_age = excluded.max_age,
        max_distance_km = excluded.max_distance_km,
        intent = excluded.intent;

    insert into public.notification_preferences (user_id) values (v_user)
    on conflict (user_id) do nothing;

    insert into public.location_preferences (user_id, max_distance_km)
    values (v_user, v_max_distance::smallint)
    on conflict (user_id) do nothing;

    -- Structured success response: the same shape `get_my_profile` returns so
    -- the client can hydrate its cache in one step.
    return public.get_my_profile();
end;
$$;

revoke all on function public.complete_onboarding(
    text, date, text[], text, text, text, integer, text, uuid[], text,
    integer, integer, integer, text
) from public;
grant execute on function public.complete_onboarding(
    text, date, text[], text, text, text, integer, text, uuid[], text,
    integer, integer, integer, text
) to authenticated;

-- ---------------------------------------------------------------------------
-- 4. Idempotent, transactional photo registration
--
-- One call per picked photograph, keyed by the client's stable upload id:
--   * the profile row is locked, so two concurrent uploads serialize;
--   * an existing row for the upload id is returned unchanged (primary status
--     preserved) instead of inserting a second primary;
--   * a new primary demotes the previous one in the same transaction, so the
--     partial unique index is never violated.
-- ---------------------------------------------------------------------------
create or replace function public.register_profile_photo(
    p_upload_id uuid,
    p_object_key text,
    p_variants jsonb default '{}'::jsonb,
    p_width integer default null,
    p_height integer default null,
    p_bytes integer default null,
    p_checksum text default null,
    p_blur_hash text default null,
    p_caption text default null,
    p_position integer default 0,
    p_is_primary boolean default false
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_existing public.profile_photos;
    v_row public.profile_photos;
    v_caption text := nullif(btrim(coalesce(p_caption, '')), '');
    v_position smallint := least(greatest(coalesce(p_position, 0), 0), 3);
begin
    if v_user is null then
        raise exception 'unauthorized' using errcode = '42501';
    end if;
    if p_upload_id is null then
        raise exception 'missing_upload_id' using errcode = '22023';
    end if;
    if p_object_key is null or p_object_key not like (v_user::text || '/%') then
        raise exception 'invalid_object_key' using errcode = '22023';
    end if;
    if v_caption is not null and char_length(v_caption) > 80 then
        raise exception 'caption_too_long' using errcode = '22023';
    end if;

    -- Serialize every photo mutation for this profile. This is what makes the
    -- one-primary rule safe under retries and concurrent taps.
    perform 1 from public.profiles where id = v_user for update;
    if not found then
        raise exception 'unauthorized' using errcode = '42501';
    end if;

    select * into v_existing
    from public.profile_photos
    where user_id = v_user and upload_id = p_upload_id and deleted_at is null;

    if found then
        -- Retry of an upload that already committed. Refresh only metadata that
        -- cannot break the cover rule; `is_primary` is intentionally untouched.
        update public.profile_photos set
            object_key = p_object_key,
            variants = coalesce(p_variants, variants),
            width = coalesce(p_width, width),
            height = coalesce(p_height, height),
            bytes = coalesce(p_bytes, bytes),
            checksum = coalesce(p_checksum, checksum),
            blur_hash = coalesce(p_blur_hash, blur_hash),
            caption = coalesce(v_caption, caption),
            position = v_position
        where id = v_existing.id
        returning * into v_row;

        return public.photo_json(v_row);
    end if;

    if p_is_primary then
        update public.profile_photos set is_primary = false
        where user_id = v_user and deleted_at is null and is_primary;
    end if;

    insert into public.profile_photos (
        user_id, upload_id, storage_provider, object_key, variants,
        width, height, bytes, checksum, blur_hash, caption, position,
        is_primary, moderation_status
    )
    values (
        v_user, p_upload_id, 'supabase', p_object_key,
        coalesce(p_variants, '{}'::jsonb),
        p_width, p_height, p_bytes, p_checksum, p_blur_hash, v_caption,
        v_position, coalesce(p_is_primary, false), 'pending'
    )
    returning * into v_row;

    return public.photo_json(v_row);
end;
$$;

revoke all on function public.register_profile_photo(
    uuid, text, jsonb, integer, integer, integer, text, text, text, integer, boolean
) from public;
grant execute on function public.register_profile_photo(
    uuid, text, jsonb, integer, integer, integer, text, text, text, integer, boolean
) to authenticated;

-- ---------------------------------------------------------------------------
-- 5. PostgREST schema cache
--
-- A reload publishes the new signatures. It never creates a missing function;
-- the DDL above is what makes it resolvable.
-- ---------------------------------------------------------------------------
notify pgrst, 'reload schema';
