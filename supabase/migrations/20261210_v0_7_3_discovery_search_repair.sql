-- ===========================================================================
-- MakeOut :: 20261210 :: v0.7.3
-- Discovery + search cursor repair.
--
-- Root cause
-- ----------
-- get_discovery_feed (20261202), get_nearby_profiles and
-- search_discoverable_profiles (20261206) all read their `paged` CTE a second
-- time, *after* the statement that defined it had finished:
--
--     with ..., paged as (...)
--     select ... into v_rows from paged;
--
--     if jsonb_array_length(v_rows) > v_limit then
--         select ... from paged ...   -- out of scope
--     end if;
--
-- plpgsql does not resolve SQL relations at CREATE time, so the function was
-- created successfully and only failed at runtime — and only when a batch was
-- actually full (limit + 1 rows). That is why Discover showed
-- `relation "paged" does not exist` as soon as there were more eligible
-- profiles than one page, and why a project with a short feed looked healthy.
--
-- Repair
-- ------
-- Each function now computes the page position once with row_number() inside
-- the CTE statement, emits the rows, and takes the next cursor from
-- position = v_limit in that same statement. Ordering and filters are
-- unchanged, so this is a pure contract repair:
--   * no new arguments, no renamed arguments, no duplicate overloads;
--   * the same JSON shape (`profiles`, `next_cursor`, plus nearby's radius /
--     needs_location and search's `query`);
--   * stable, index-friendly ordering with the cursors the client already
--     stores (`score:id`, `meters:id`, `rank:id`).
--
-- Search ordering drops last_active_at from the ORDER BY so the cursor and the
-- sort key are identical: `(rank, id)` descending. A three-part cursor would
-- have changed the stored string format for no product benefit.
-- ===========================================================================

-- ---------------------------------------------------------------------------
-- For You / cursor-paged discovery
-- ---------------------------------------------------------------------------
create or replace function public.get_discovery_feed(
    p_mode text default 'for_you',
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
    v_me public.profiles;
    v_limit integer := least(greatest(coalesce(p_limit, 20), 1), 40);
    v_cursor_score double precision;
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

    if p_cursor is not null and position(':' in p_cursor) > 0 then
        v_cursor_score := split_part(p_cursor, ':', 1)::double precision;
        v_cursor_id := split_part(p_cursor, ':', 2)::uuid;
    end if;

    with candidates as (
        select
            p.id,
            p.last_active_at,
            (
                coalesce((
                    select count(*) from public.user_interests ui
                    join public.user_interests mine on mine.interest_id = ui.interest_id
                    where ui.user_id = p.id and mine.user_id = v_user
                ), 0) * 3.0
                + case when p.is_verified then 1.5 else 0 end
                + case when p.photo_approved_count >= 3 then 1.0 else 0 end
                + case when p.last_active_at > now() - interval '1 day' then 2.5
                       when p.last_active_at > now() - interval '7 days' then 1.0
                       else 0 end
                + case
                    when v_me.last_lat is null or p.last_lat is null then 0
                    when public.distance_km(v_me.last_lat, v_me.last_lng, p.last_lat, p.last_lng) <= 5 then 2.0
                    when public.distance_km(v_me.last_lat, v_me.last_lng, p.last_lat, p.last_lng) <= 25 then 1.0
                    else 0
                  end
            )::double precision
            + case when p.is_premium then 0.5 else 0 end as score,
            case
                when v_me.last_lat is null or p.last_lat is null then null
                when p_mode = 'nearby' then public.distance_km(v_me.last_lat, v_me.last_lng, p.last_lat, p.last_lng)
                else null
            end as distance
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
          and not exists (
              select 1 from public.swipes s
              where s.swiper_id = v_user and s.target_id = p.id
                and (s.action = 'like' or not v_prefs.rediscover_passed)
          )
          and not exists (
              select 1 from public.matches m
              where m.user_a = least(v_user, p.id) and m.user_b = greatest(v_user, p.id)
          )
    ), filtered as (
        select * from candidates
        where (p_mode <> 'nearby' or distance is null or distance <= v_prefs.max_distance_km)
    ), paged as (
        select
            *,
            row_number() over (order by score desc, id desc) as position
        from filtered
        where v_cursor_score is null
           or (score, id) < (v_cursor_score, v_cursor_id)
        order by score desc, id desc
        limit v_limit + 1
    )
    select
        coalesce(
            jsonb_agg(
                public.public_profile_json(id, v_user, (
                    select count(*) from public.user_interests ui
                    join public.user_interests mine on mine.interest_id = ui.interest_id
                    where ui.user_id = paged.id and mine.user_id = v_user
                ))
                order by position
            ) filter (where position <= v_limit),
            '[]'::jsonb
        ),
        (select concat(round(score::numeric, 4), ':', id)
           from paged where position = v_limit)
    into v_rows, v_next
    from paged;

    return jsonb_build_object('profiles', v_rows, 'next_cursor', v_next);
end;
$$;

-- ---------------------------------------------------------------------------
-- Strict 20 km Nearby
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
        select
            *,
            row_number() over (order by meters asc, id asc) as position
        from candidates
        where v_cursor_distance is null
           or (meters, id) > (v_cursor_distance, v_cursor_id)
        order by meters asc, id asc
        limit v_limit + 1
    )
    select
        coalesce(
            jsonb_agg(
                public.public_profile_json(id, v_user, (
                    select count(*) from public.user_interests ui
                    join public.user_interests mine on mine.interest_id = ui.interest_id
                    where ui.user_id = paged.id and mine.user_id = v_user
                ))
                order by position
            ) filter (where position <= v_limit),
            '[]'::jsonb
        ),
        (select concat(round(meters::numeric, 1), ':', id)
           from paged where position = v_limit)
    into v_rows, v_next
    from paged;

    return jsonb_build_object(
        'profiles', v_rows,
        'next_cursor', v_next,
        'radius_meters', v_radius,
        'needs_location', false
    );
end;
$$;

-- ---------------------------------------------------------------------------
-- Discoverable-profile search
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
        select
            *,
            row_number() over (order by rank desc, id desc) as position
        from matched
        where v_cursor_rank is null
           or (rank, id) < (v_cursor_rank, v_cursor_id)
        order by rank desc, id desc
        limit v_limit + 1
    )
    select
        coalesce(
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
                order by position
            ) filter (where position <= v_limit),
            '[]'::jsonb
        ),
        (select concat(round(rank::numeric, 4), ':', id)
           from paged where position = v_limit)
    into v_rows, v_next
    from paged;

    return jsonb_build_object('profiles', v_rows, 'next_cursor', v_next, 'query', v_q);
end;
$$;

-- ---------------------------------------------------------------------------
-- Indexes for the filters every discovery query applies
-- ---------------------------------------------------------------------------
create index if not exists profiles_discovery_feed_idx
    on public.profiles (last_active_at desc, id desc)
    where deleted_at is null
      and onboarding_completed
      and is_discoverable
      and not discovery_paused
      and not is_suspended
      and photo_approved_count > 0;

create index if not exists profiles_search_rank_idx
    on public.profiles (id)
    where deleted_at is null
      and onboarding_completed
      and is_discoverable
      and not discovery_paused
      and not is_suspended
      and photo_approved_count > 0;

-- Grants are unchanged: these are the same signatures as before.
revoke all on function public.get_discovery_feed(text, integer, text) from public, anon;
revoke all on function public.get_nearby_profiles(integer, integer, text) from public, anon;
revoke all on function public.search_discoverable_profiles(text, integer, text) from public, anon;

grant execute on function public.get_discovery_feed(text, integer, text) to authenticated;
grant execute on function public.get_nearby_profiles(integer, integer, text) to authenticated;
grant execute on function public.search_discoverable_profiles(text, integer, text) to authenticated;

notify pgrst, 'reload schema';
