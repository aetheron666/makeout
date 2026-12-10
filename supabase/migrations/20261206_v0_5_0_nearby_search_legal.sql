-- ===========================================================================
-- MakeOut :: 20261206 :: v0.5.0
-- Strict 20 km Nearby discovery, discoverable-profile search, and an
-- approximate map payload that never exposes exact coordinates.
--
-- Everything here is additive. The existing get_discovery_feed contract is
-- untouched, so a client that has not shipped this release keeps working.
-- ===========================================================================

create extension if not exists postgis;
create extension if not exists pg_trgm;

-- ---------------------------------------------------------------------------
-- Private geography, derived from the already-coarsened lat/lng pair.
--
-- profiles.last_lat / last_lng are rounded to 2 decimals (~1.1 km) before they
-- are ever written, so this column is never more precise than that. It exists
-- for indexed distance work, not to store a better position.
-- ---------------------------------------------------------------------------
alter table public.profiles
    add column if not exists location geography(point, 4326);

create or replace function public.sync_profile_location()
returns trigger
language plpgsql
as $$
begin
    if new.last_lat is null or new.last_lng is null then
        new.location := null;
    else
        new.location := st_setsrid(st_makepoint(new.last_lng, new.last_lat), 4326)::geography;
    end if;
    return new;
end;
$$;

drop trigger if exists profiles_location_sync on public.profiles;
create trigger profiles_location_sync
before insert or update of last_lat, last_lng on public.profiles
for each row execute function public.sync_profile_location();

-- Backfill existing members once. Writing `location` directly does not fire the
-- sync trigger (which watches last_lat/last_lng), so this is a single pass.
update public.profiles
set location = case
        when last_lat is null or last_lng is null then null
        else st_setsrid(st_makepoint(last_lng, last_lat), 4326)::geography
    end
where location is distinct from case
        when last_lat is null or last_lng is null then null
        else st_setsrid(st_makepoint(last_lng, last_lat), 4326)::geography
    end;

create index if not exists profiles_location_gix
    on public.profiles using gist (location);

-- Search index: case-insensitive substring/prefix matching on display name.
create index if not exists profiles_display_name_trgm_idx
    on public.profiles using gin (lower(display_name) gin_trgm_ops);

-- ---------------------------------------------------------------------------
-- Lightweight per-user rate limiting for search (and anything else that needs
-- it). Rows are pruned by the janitor; a minute of history is all that matters.
-- ---------------------------------------------------------------------------
create table if not exists public.request_rate_events (
    id bigint generated always as identity primary key,
    user_id uuid not null references public.profiles (id) on delete cascade,
    action text not null,
    occurred_at timestamptz not null default now()
);
create index if not exists request_rate_events_lookup_idx
    on public.request_rate_events (user_id, action, occurred_at desc);

alter table public.request_rate_events enable row level security;
-- No policies: the table is written and read only by SECURITY DEFINER functions.

/**
 * Records an attempt and returns true when it is within the allowance.
 * Callers pass the ceiling so the limit can move without a migration.
 */
create or replace function public.take_rate_slot(p_action text, p_per_minute integer)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_recent integer;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    delete from public.request_rate_events
    where user_id = v_user and occurred_at < now() - interval '10 minutes';

    select count(*) into v_recent
    from public.request_rate_events
    where user_id = v_user
      and action = p_action
      and occurred_at > now() - interval '1 minute';

    if v_recent >= greatest(coalesce(p_per_minute, 30), 1) then
        return false;
    end if;

    insert into public.request_rate_events (user_id, action) values (v_user, p_action);
    return true;
end;
$$;

-- ---------------------------------------------------------------------------
-- Nearby. The radius ceiling is a product rule, not a client preference: the
-- argument is clamped to 20 000 m inside the function and the effective radius
-- is returned so the UI can state it honestly.
-- ---------------------------------------------------------------------------
create or replace function public.get_nearby_profiles(
    p_radius_meters integer default 20000,
    p_limit integer default 20,
    p_cursor text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_me public.profiles;
    v_prefs public.profile_preferences;
    v_limit integer := least(greatest(coalesce(p_limit, 20), 1), 40);
    v_radius integer := least(greatest(coalesce(p_radius_meters, 20000), 1), 20000);
    v_cursor_distance double precision;
    v_cursor_id uuid;
    v_rows jsonb;
    v_next text;
    v_show_demo boolean := public.app_config_text('demo_profiles_enabled', 'false') = 'true';
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select * into v_me from public.profiles where id = v_user;
    select * into v_prefs from public.profile_preferences where user_id = v_user;
    if v_prefs.user_id is null then
        insert into public.profile_preferences (user_id) values (v_user) returning * into v_prefs;
    end if;

    -- No stored position means no Nearby results. The caller shows its own
    -- location prompt; it must never widen the radius or fall back silently.
    if v_me.location is null then
        return jsonb_build_object(
            'profiles', '[]'::jsonb,
            'next_cursor', null,
            'radius_meters', v_radius,
            'needs_location', true
        );
    end if;

    if p_cursor is not null and position(':' in p_cursor) > 0 then
        v_cursor_distance := split_part(p_cursor, ':', 1)::double precision;
        v_cursor_id := split_part(p_cursor, ':', 2)::uuid;
    end if;

    with candidates as (
        select
            p.id,
            st_distance(v_me.location, p.location) as meters
        from public.profiles p
        where p.id <> v_user
          and p.deleted_at is null
          and p.location is not null
          and p.onboarding_completed
          and p.is_discoverable
          and not p.discovery_paused
          and not p.is_suspended
          and p.photo_approved_count > 0
          and p.birth_date is not null
          and p.birth_date <= (current_date - interval '18 years')
          and extract(year from age(p.birth_date)) between v_prefs.min_age and v_prefs.max_age
          and (cardinality(v_prefs.discover_genders) = 0 or p.gender = any (v_prefs.discover_genders))
          and (p.intent = 'both' or v_prefs.intent = 'both' or p.intent = v_prefs.intent)
          and (v_show_demo or not p.is_demo)
          and not public.blocked_between(v_user, p.id)
          -- The only distance rule for this mode.
          and st_dwithin(v_me.location, p.location, v_radius)
          and not exists (
              select 1 from public.swipes s
              where s.swiper_id = v_user and s.target_id = p.id
                and (s.action = 'like' or not v_prefs.rediscover_passed)
          )
          and not exists (
              select 1 from public.matches m
              where m.user_a = least(v_user, p.id) and m.user_b = greatest(v_user, p.id)
          )
    ), paged as (
        select * from candidates
        where v_cursor_distance is null
           or (meters, id) > (v_cursor_distance, v_cursor_id)
        order by meters asc, id asc
        limit v_limit + 1
    )
    select coalesce(
        jsonb_agg(
            public.public_profile_json(id, v_user, (
                select count(*) from public.user_interests ui
                join public.user_interests mine on mine.interest_id = ui.interest_id
                where ui.user_id = paged.id and mine.user_id = v_user
            )) order by meters asc, id asc
        ),
        '[]'::jsonb
    )
    into v_rows
    from paged;

    if jsonb_array_length(v_rows) > v_limit then
        v_rows := (
            select jsonb_agg(elem order by ord)
            from jsonb_array_elements(v_rows) with ordinality as t(elem, ord)
            where ord <= v_limit
        );
        select concat(
            (select round(meters::numeric, 1) from paged order by meters asc, id asc offset v_limit - 1 limit 1),
            ':',
            (select id from paged order by meters asc, id asc offset v_limit - 1 limit 1)
        ) into v_next;
    end if;

    return jsonb_build_object(
        'profiles', v_rows,
        'next_cursor', v_next,
        'radius_meters', v_radius,
        'needs_location', false
    );
end;
$$;

-- ---------------------------------------------------------------------------
-- Search over discoverable profiles.
--
-- Only public profile attributes are matched: display name, city, profession
-- and interest names. Email, phone, date of birth and identifiers are never
-- searchable, and every eligibility rule from discovery is applied first.
-- ---------------------------------------------------------------------------
create or replace function public.search_discoverable_profiles(
    p_query text,
    p_limit integer default 20,
    p_cursor text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_prefs public.profile_preferences;
    v_q text := btrim(coalesce(p_query, ''));
    v_limit integer := least(greatest(coalesce(p_limit, 20), 1), 30);
    v_cursor_rank double precision;
    v_cursor_id uuid;
    v_rows jsonb;
    v_next text;
    v_show_demo boolean := public.app_config_text('demo_profiles_enabled', 'false') = 'true';
    v_per_minute integer := public.app_config_int('search_rate_per_minute', 30);
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    -- Empty or one-character queries return an empty page, not the whole
    -- database: this also prevents enumeration by walking prefixes.
    if char_length(v_q) < 2 then
        return jsonb_build_object('profiles', '[]'::jsonb, 'next_cursor', null, 'query', v_q);
    end if;
    v_q := left(v_q, 40);

    if not public.take_rate_slot('search', v_per_minute) then
        raise exception 'rate_limited' using
            errcode = '53400',
            hint = 'Too many searches. Please slow down.';
    end if;

    select * into v_prefs from public.profile_preferences where user_id = v_user;
    if v_prefs.user_id is null then
        insert into public.profile_preferences (user_id) values (v_user) returning * into v_prefs;
    end if;

    if p_cursor is not null and position(':' in p_cursor) > 0 then
        v_cursor_rank := split_part(p_cursor, ':', 1)::double precision;
        v_cursor_id := split_part(p_cursor, ':', 2)::uuid;
    end if;

    with matched as (
        select
            p.id,
            p.last_active_at,
            (
                case when lower(p.display_name) like lower(v_q) || '%' then 2.0 else 0 end
                + similarity(lower(p.display_name), lower(v_q))
                + case when p.city is not null and p.city ilike '%' || v_q || '%' then 0.5 else 0 end
                + case when p.profession is not null and p.profession ilike '%' || v_q || '%' then 0.4 else 0 end
            )::double precision as rank
        from public.profiles p
        where p.id <> v_user
          and p.deleted_at is null
          and p.onboarding_completed
          and p.is_discoverable
          and not p.discovery_paused
          and not p.is_suspended
          and p.photo_approved_count > 0
          and p.birth_date is not null
          and p.birth_date <= (current_date - interval '18 years')
          and extract(year from age(p.birth_date)) between v_prefs.min_age and v_prefs.max_age
          and (cardinality(v_prefs.discover_genders) = 0 or p.gender = any (v_prefs.discover_genders))
          and (p.intent = 'both' or v_prefs.intent = 'both' or p.intent = v_prefs.intent)
          and (v_show_demo or not p.is_demo)
          and not public.blocked_between(v_user, p.id)
          and (
              p.display_name ilike '%' || v_q || '%'
              or (p.city is not null and p.city ilike '%' || v_q || '%')
              or (p.profession is not null and p.profession ilike '%' || v_q || '%')
              or exists (
                  select 1
                  from public.user_interests ui
                  join public.interests i on i.id = ui.interest_id
                  where ui.user_id = p.id and i.is_active and i.name ilike '%' || v_q || '%'
              )
          )
    ), paged as (
        select * from matched
        where v_cursor_rank is null
           or (rank, id) < (v_cursor_rank, v_cursor_id)
        order by rank desc, last_active_at desc nulls last, id desc
        limit v_limit + 1
    )
    select coalesce(
        jsonb_agg(
            public.public_profile_json(id, v_user, 0) || jsonb_build_object(
                'request_state',
                case
                    when exists (
                        select 1 from public.matches m
                        where m.user_a = least(v_user, paged.id) and m.user_b = greatest(v_user, paged.id)
                    ) then 'matched'
                    when exists (
                        select 1 from public.swipes s
                        where s.swiper_id = v_user and s.target_id = paged.id and s.action = 'like'
                    ) then 'liked'
                    when exists (
                        select 1 from public.swipes s
                        where s.swiper_id = paged.id and s.target_id = v_user and s.action = 'like'
                    ) then 'incoming'
                    else 'none'
                end
            )
            order by rank desc, last_active_at desc nulls last, id desc
        ),
        '[]'::jsonb
    )
    into v_rows
    from paged;

    if jsonb_array_length(v_rows) > v_limit then
        v_rows := (
            select jsonb_agg(elem order by ord)
            from jsonb_array_elements(v_rows) with ordinality as t(elem, ord)
            where ord <= v_limit
        );
        select concat(
            (select round(rank::numeric, 4) from paged order by rank desc, last_active_at desc nulls last, id desc offset v_limit - 1 limit 1),
            ':',
            (select id from paged order by rank desc, last_active_at desc nulls last, id desc offset v_limit - 1 limit 1)
        ) into v_next;
    end if;

    return jsonb_build_object('profiles', v_rows, 'next_cursor', v_next, 'query', v_q);
end;
$$;

-- ---------------------------------------------------------------------------
-- Approximate map payload for one profile.
--
-- Privacy design:
--   * the peer position is snapped to a ~2.2 km grid (0.02 degrees), so the
--     strongest signal the payload can carry is a neighbourhood;
--   * a deterministic per-viewer, per-pair, per-day offset of up to ~1.1 km is
--     then applied. Repeating the request from the same viewer returns the same
--     point (no triangulation by repetition), while different viewers see
--     different points (no averaging a true position across accounts);
--   * the distance shown comes from the stored coarsened points, rounded, and is
--     never derived from the fuzzed marker.
-- The viewer's own marker is their own position; nothing about them is revealed
-- to anyone else by this function.
-- ---------------------------------------------------------------------------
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

-- ---------------------------------------------------------------------------
-- Grants: authenticated members only.
-- ---------------------------------------------------------------------------
revoke all on function public.get_nearby_profiles(integer, integer, text) from public, anon;
revoke all on function public.search_discoverable_profiles(text, integer, text) from public, anon;
revoke all on function public.get_nearby_map(uuid) from public, anon;
revoke all on function public.take_rate_slot(text, integer) from public, anon;

grant execute on function public.get_nearby_profiles(integer, integer, text) to authenticated;
grant execute on function public.search_discoverable_profiles(text, integer, text) to authenticated;
grant execute on function public.get_nearby_map(uuid) to authenticated;

insert into public.application_configuration (key, value, description) values
    ('nearby_radius_meters', '20000'::jsonb, 'Strict Nearby radius. The server clamps to this value.'),
    ('search_rate_per_minute', '30'::jsonb, 'Search requests allowed per member per minute')
on conflict (key) do update set value = excluded.value, description = excluded.description;

notify pgrst, 'reload schema';
