-- ===========================================================================
-- MakeOut :: 0004 : RPC surface
-- Every function is SECURITY DEFINER with a pinned search_path and re-checks
-- authorization. These are the only writers for swipes, matches, messages and
-- rewards, so quotas and idempotency are enforceable server-side.
-- ===========================================================================

-- ---------------------------------------------------------------------------
-- Shared JSON builders
-- ---------------------------------------------------------------------------
create or replace function public.photo_json(p_photo public.profile_photos)
returns jsonb
language sql
immutable
as $$
    select jsonb_build_object(
        'id', p_photo.id,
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

/**
 * Public representation of a profile for a specific viewer.
 * Never includes birth_date, email, coordinates or exact distance.
 */
create or replace function public.public_profile_json(
    p_target uuid,
    p_viewer uuid,
    p_shared_interests integer default 0
)
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_profile public.profiles;
    v_distance double precision;
    v_photos jsonb;
    v_interests jsonb;
begin
    select * into v_profile from public.profiles where id = p_target and deleted_at is null;
    if not found then
        return null;
    end if;

    if v_profile.last_lat is not null and v_profile.last_lng is not null then
        select public.distance_km(v.last_lat, v.last_lng, v_profile.last_lat, v_profile.last_lng)
        into v_distance
        from public.profiles v
        where v.id = p_viewer and v.last_lat is not null;
        if v_distance is not null then
            v_distance := round((v_distance / 0.5)::numeric, 0)::double precision * 0.5;
        end if;
    end if;

    select coalesce(jsonb_agg(public.photo_json(p) order by p.position, p.created_at), '[]'::jsonb)
    into v_photos
    from public.profile_photos p
    where p.user_id = p_target
      and p.deleted_at is null
      and p.moderation_status = 'approved';

    select coalesce(jsonb_agg(jsonb_build_object(
        'id', i.id,
        'slug', i.slug,
        'name', i.name,
        'emoji', i.emoji,
        'category_slug', c.slug,
        'category_name', c.name
    ) order by c.sort_order, i.sort_order), '[]'::jsonb)
    into v_interests
    from public.user_interests ui
    join public.interests i on i.id = ui.interest_id
    join public.interest_categories c on c.id = i.category_id
    where ui.user_id = p_target;

    return jsonb_build_object(
        'id', v_profile.id,
        'display_name', v_profile.display_name,
        'age', case when v_profile.birth_date is null then null
                    else extract(year from age(v_profile.birth_date))::integer end,
        'distance_km', v_distance,
        'city', v_profile.city,
        'bio', v_profile.bio,
        'height_cm', case when v_profile.show_height then v_profile.height_cm else null end,
        'marital_status', case when v_profile.show_marital_status then v_profile.marital_status else null end,
        'zodiac', v_profile.zodiac,
        'intent', v_profile.intent,
        'is_premium', v_profile.is_premium,
        'is_verified', v_profile.is_verified,
        'last_active_at', v_profile.last_active_at,
        'shared_interest_count', p_shared_interests,
        'photos', v_photos,
        'interests', v_interests
    );
end;
$$;

-- ---------------------------------------------------------------------------
-- Interests catalog
-- ---------------------------------------------------------------------------
create or replace function public.list_interests()
returns jsonb
language sql
stable
security definer
set search_path = public
as $$
    select coalesce(jsonb_agg(row_json order by sort_order, name), '[]'::jsonb)
    from (
        select jsonb_build_object(
            'id', i.id,
            'slug', i.slug,
            'name', i.name,
            'emoji', i.emoji,
            'category_slug', c.slug,
            'category_name', c.name,
            'category_emoji', c.emoji,
            'category_sort', c.sort_order,
            'is_adult', i.is_adult,
            'sort_order', i.sort_order
        ) as row_json, c.sort_order, i.sort_order as int_sort, i.name
        from public.interests i
        join public.interest_categories c on c.id = i.category_id
        where i.is_active
    ) t;
$$;

-- ---------------------------------------------------------------------------
-- My profile
-- ---------------------------------------------------------------------------
create or replace function public.get_my_profile()
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_profile public.profiles;
    v_prefs public.profile_preferences;
    v_photos jsonb;
    v_interests jsonb;
begin
    if v_user is null then
        raise exception 'unauthorized' using errcode = '42501';
    end if;

    select * into v_profile from public.profiles where id = v_user;
    if not found then
        return null;
    end if;

    select * into v_prefs from public.profile_preferences where user_id = v_user;

    select coalesce(jsonb_agg(public.photo_json(p) order by p.position), '[]'::jsonb)
    into v_photos
    from public.profile_photos p
    where p.user_id = v_user and p.deleted_at is null;

    select coalesce(jsonb_agg(jsonb_build_object(
        'id', i.id, 'slug', i.slug, 'name', i.name, 'emoji', i.emoji,
        'category_slug', c.slug, 'category_name', c.name
    )), '[]'::jsonb)
    into v_interests
    from public.user_interests ui
    join public.interests i on i.id = ui.interest_id
    join public.interest_categories c on c.id = i.category_id
    where ui.user_id = v_user;

    return jsonb_build_object(
        'id', v_profile.id,
        'display_name', v_profile.display_name,
        'birth_date', v_profile.birth_date,
        'gender', v_profile.gender,
        'intent', v_profile.intent,
        'bio', v_profile.bio,
        'height_cm', v_profile.height_cm,
        'marital_status', v_profile.marital_status,
        'zodiac', v_profile.zodiac,
        'city', v_profile.city,
        'is_premium', v_profile.is_premium,
        'is_verified', v_profile.is_verified,
        'onboarding_completed', v_profile.onboarding_completed,
        'is_discoverable', v_profile.is_discoverable,
        'discovery_paused', v_profile.discovery_paused,
        'show_height', v_profile.show_height,
        'show_marital_status', v_profile.show_marital_status,
        'show_in_view_history', v_profile.show_in_view_history,
        'last_active_at', v_profile.last_active_at,
        'photos', v_photos,
        'interests', v_interests,
        'preferences', jsonb_build_object(
            'discover_genders', coalesce(v_prefs.discover_genders, '{}'),
            'min_age', coalesce(v_prefs.min_age, 18),
            'max_age', coalesce(v_prefs.max_age, 45),
            'max_distance_km', coalesce(v_prefs.max_distance_km, 50),
            'intent', coalesce(v_prefs.intent, v_profile.intent),
            'rediscover_passed', coalesce(v_prefs.rediscover_passed, false)
        )
    );
end;
$$;

/**
 * Persists the whole onboarding payload in one transaction. Validation is
 * repeated here because the client can never be trusted.
 */
create or replace function public.complete_onboarding(p_payload jsonb)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_name text := btrim(coalesce(p_payload ->> 'display_name', ''));
    v_birth date := (p_payload ->> 'birth_date')::date;
    v_bio text := btrim(coalesce(p_payload ->> 'bio', ''));
    v_interest_ids uuid[];
    v_gender public.gender_identity;
    v_intent public.discovery_intent;
    v_marital public.marital_status;
    v_zodiac text := nullif(p_payload ->> 'zodiac', '');
    v_height integer := nullif(p_payload ->> 'height_cm', '')::integer;
    v_photo_count integer;
begin
    if v_user is null then
        raise exception 'unauthorized' using errcode = '42501';
    end if;
    if not public.is_valid_display_name(v_name) then
        raise exception 'invalid_display_name' using
            errcode = '22023',
            hint = '2-30 letters, spaces, apostrophes or hyphens.';
    end if;
    if v_birth is null or v_birth > (current_date - interval '18 years') then
        raise exception 'age_restricted' using errcode = '22023';
    end if;
    if char_length(v_bio) > 200 then
        raise exception 'bio_too_long' using errcode = '22023';
    end if;
    if v_height is not null and (v_height < 120 or v_height > 230) then
        raise exception 'invalid_height' using errcode = '22023';
    end if;
    if v_zodiac is not null and v_zodiac not in (
        'aries','taurus','gemini','cancer','leo','virgo','libra','scorpio',
        'sagittarius','capricorn','aquarius','pisces') then
        raise exception 'invalid_zodiac' using errcode = '22023';
    end if;

    v_gender := coalesce((p_payload ->> 'gender')::public.gender_identity, 'prefer_not_to_say');
    v_intent := coalesce((p_payload ->> 'intent')::public.discovery_intent, 'both');
    v_marital := nullif(p_payload ->> 'marital_status', '')::public.marital_status;

    select coalesce(array_agg(value::uuid), '{}')
    into v_interest_ids
    from jsonb_array_elements_text(coalesce(p_payload -> 'interest_ids', '[]'::jsonb)) value;

    if coalesce(array_length(v_interest_ids, 1), 0) < 3 then
        raise exception 'interest_minimum' using errcode = '22023';
    end if;
    if coalesce(array_length(v_interest_ids, 1), 0) > 12 then
        raise exception 'interest_maximum' using errcode = '22023';
    end if;

    select count(*) into v_photo_count
    from public.profile_photos
    where user_id = v_user and deleted_at is null;

    if v_photo_count < 1 then
        raise exception 'photo_required' using errcode = '22023';
    end if;

    insert into public.profiles (
        id, display_name, birth_date, gender, intent, bio, height_cm,
        marital_status, zodiac, city, onboarding_completed
    )
    values (
        v_user, v_name, v_birth, v_gender, v_intent, v_bio, v_height,
        v_marital, v_zodiac, nullif(btrim(coalesce(p_payload ->> 'city', '')), ''),
        true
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
        city = coalesce(excluded.city, public.profiles.city),
        onboarding_completed = true;

    delete from public.user_interests where user_id = v_user;
    insert into public.user_interests (user_id, interest_id)
    select v_user, i.id
    from public.interests i
    where i.id = any (v_interest_ids) and i.is_active;

    insert into public.profile_preferences (
        user_id, discover_genders, min_age, max_age, max_distance_km, intent
    )
    values (
        v_user,
        coalesce(
            (select array_agg(value::public.gender_identity)
             from jsonb_array_elements_text(coalesce(p_payload -> 'discover_genders', '[]'::jsonb)) value),
            '{}'
        ),
        coalesce((p_payload ->> 'min_age')::smallint, 18),
        coalesce((p_payload ->> 'max_age')::smallint, 45),
        coalesce((p_payload ->> 'max_distance_km')::smallint, 50),
        coalesce((p_payload ->> 'discover_intent')::public.discovery_intent, v_intent)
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
    values (v_user, coalesce((p_payload ->> 'max_distance_km')::smallint, 50))
    on conflict (user_id) do nothing;

    return public.get_my_profile();
end;
$$;

create or replace function public.update_discovery_preferences(
    p_min_age integer,
    p_max_age integer,
    p_max_distance_km integer,
    p_intent text,
    p_genders text[]
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if p_min_age < 18 or p_max_age > 99 or p_min_age > p_max_age then
        raise exception 'invalid_age_range' using errcode = '22023';
    end if;
    if p_max_distance_km < 1 or p_max_distance_km > 500 then
        raise exception 'invalid_distance' using errcode = '22023';
    end if;

    update public.profile_preferences set
        min_age = p_min_age,
        max_age = p_max_age,
        max_distance_km = p_max_distance_km,
        intent = coalesce(p_intent::public.discovery_intent, intent),
        discover_genders = coalesce(
            (select array_agg(value::public.gender_identity) from unnest(p_genders) value),
            '{}'
        )
    where user_id = v_user;

    update public.profiles set intent = coalesce(p_intent::public.discovery_intent, intent)
    where id = v_user;

    return public.get_my_profile();
end;
$$;

create or replace function public.set_discovery_paused(p_paused boolean)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    update public.profiles set discovery_paused = p_paused where id = v_user;
    return jsonb_build_object('discovery_paused', p_paused);
end;
$$;

create or replace function public.update_privacy_settings(
    p_show_height boolean,
    p_show_marital_status boolean,
    p_show_in_view_history boolean,
    p_is_discoverable boolean
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    update public.profiles set
        show_height = p_show_height,
        show_marital_status = p_show_marital_status,
        show_in_view_history = p_show_in_view_history,
        is_discoverable = p_is_discoverable
    where id = v_user;
    return public.get_my_profile();
end;
$$;

-- Coarsens coordinates before storage; exact GPS never reaches Postgres.
create or replace function public.update_location(
    p_lat double precision,
    p_lng double precision,
    p_city text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_city text := nullif(btrim(coalesce(p_city, '')), '');
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if p_lat is null or p_lng is null or p_lat not between -90 and 90 or p_lng not between -180 and 180 then
        raise exception 'invalid_location' using errcode = '22023';
    end if;

    update public.profiles set
        last_lat = public.coarsen_coordinate(p_lat),
        last_lng = public.coarsen_coordinate(p_lng),
        city = coalesce(v_city, city),
        location_updated_at = now()
    where id = v_user;

    insert into public.location_preferences (user_id, mode, lat, lng, manual_city)
    values (v_user, 'auto', public.coarsen_coordinate(p_lat), public.coarsen_coordinate(p_lng), v_city)
    on conflict (user_id) do update set
        mode = 'auto', lat = excluded.lat, lng = excluded.lng, updated_at = now();

    return jsonb_build_object('ok', true);
end;
$$;

create or replace function public.set_manual_location(p_city text, p_lat double precision, p_lng double precision)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    update public.profiles set
        city = nullif(btrim(coalesce(p_city, '')), ''),
        last_lat = public.coarsen_coordinate(p_lat),
        last_lng = public.coarsen_coordinate(p_lng),
        location_updated_at = now()
    where id = v_user;

    insert into public.location_preferences (user_id, mode, lat, lng, manual_city)
    values (v_user, 'manual', p_lat, p_lng, p_city)
    on conflict (user_id) do update set
        mode = 'manual', manual_city = excluded.manual_city,
        lat = excluded.lat, lng = excluded.lng, updated_at = now();

    return jsonb_build_object('ok', true);
end;
$$;

-- ---------------------------------------------------------------------------
-- Discovery
-- ---------------------------------------------------------------------------
/**
 * Cursor-paginated, preference-respecting feed.
 * p_cursor is "score:id" from the previous page (ranking, not offset).
 */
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
            -- Ranking signals, all server-side and tunable via configuration.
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
        select * from filtered
        where v_cursor_score is null
           or (score, id) < (v_cursor_score, v_cursor_id)
        order by score desc, id desc
        limit v_limit + 1
    )
    select coalesce(jsonb_agg(public.public_profile_json(id, v_user, (
        select count(*) from public.user_interests ui
        join public.user_interests mine on mine.interest_id = ui.interest_id
        where ui.user_id = paged.id and mine.user_id = v_user
    )) order by score desc, id desc), '[]'::jsonb)
    into v_rows
    from paged;

    if jsonb_array_length(v_rows) > v_limit then
        v_rows := (select jsonb_agg(elem order by ord)
                   from jsonb_array_elements(v_rows) with ordinality as t(elem, ord)
                   where ord <= v_limit);
        select concat(
            (select round(score::numeric, 4) from paged order by score desc, id desc offset v_limit - 1 limit 1),
            ':',
            (select id from paged order by score desc, id desc offset v_limit - 1 limit 1)
        ) into v_next;
    end if;

    return jsonb_build_object('profiles', v_rows, 'next_cursor', v_next);
end;
$$;

create or replace function public.get_profile_by_id(p_user uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_target public.profiles;
    v_liked_me boolean;
begin
    if v_me is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if p_user = v_me then return public.get_my_profile(); end if;
    if public.blocked_between(v_me, p_user) then
        raise exception 'blocked' using errcode = '42501';
    end if;

    select * into v_target from public.profiles where id = p_user and deleted_at is null;
    if not found then raise exception 'not_found' using errcode = 'P0002'; end if;

    select exists(
        select 1 from public.swipes s
        where s.swiper_id = p_user and s.target_id = v_me and s.action = 'like'
    ) into v_liked_me;

    if not (
        public.shares_match(v_me, p_user)
        or v_liked_me
        or (v_target.onboarding_completed and v_target.is_discoverable
            and not v_target.is_suspended and v_target.photo_approved_count > 0)
    ) then
        raise exception 'forbidden' using errcode = '42501';
    end if;

    return public.public_profile_json(p_user, v_me, (
        select count(*) from public.user_interests ui
        join public.user_interests mine on mine.interest_id = ui.interest_id
        where ui.user_id = p_user and mine.user_id = v_me
    ));
end;
$$;

-- ---------------------------------------------------------------------------
-- Swipes + transactional matching
-- ---------------------------------------------------------------------------
create or replace function public.submit_swipe(p_target uuid, p_action text)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_action public.swipe_action := p_action::public.swipe_action;
    v_target public.profiles;
    v_match_id uuid;
    v_conversation_id uuid;
    v_like_limit integer := public.app_config_int('like_daily_limit', 50);
    v_bonus integer := 0;
    v_used integer := 0;
    v_recent integer := 0;
    v_matched boolean := false;
    v_user_a uuid;
    v_user_b uuid;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if p_target = v_user then raise exception 'cannot_swipe_self' using errcode = '22023'; end if;

    select * into v_target from public.profiles
    where id = p_target and deleted_at is null and not is_suspended;
    if not found then raise exception 'profile_unavailable' using errcode = 'P0002'; end if;
    if public.blocked_between(v_user, p_target) then
        raise exception 'blocked' using errcode = '42501';
    end if;
    if not v_target.onboarding_completed or v_target.photo_approved_count = 0 then
        raise exception 'profile_incomplete' using errcode = '22023';
    end if;

    -- Anti-spam: a human cannot legitimately swipe faster than this.
    select count(*) into v_recent from public.swipes
    where swiper_id = v_user and created_at > now() - interval '1 minute';
    if v_recent > public.app_config_int('swipe_rate_per_minute', 120) then
        raise exception 'rate_limited' using errcode = 'P0001';
    end if;

    insert into public.daily_usage_limits (user_id) values (v_user)
    on conflict (user_id, usage_day) do nothing;

    if v_action = 'like' then
        select likes_used, bonus_likes into v_used, v_bonus
        from public.daily_usage_limits
        where user_id = v_user and usage_day = (now() at time zone 'utc')::date;

        if coalesce(v_used, 0) >= v_like_limit + coalesce(v_bonus, 0) then
            raise exception 'quota_exceeded' using
                errcode = 'P0001',
                hint = 'Daily like limit reached. Watch a rewarded ad to earn more.';
        end if;
    end if;

    insert into public.swipes (swiper_id, target_id, action)
    values (v_user, p_target, v_action)
    on conflict (swiper_id, target_id) do update set action = excluded.action, created_at = now();

    if v_action = 'like' then
        update public.daily_usage_limits set likes_used = likes_used + 1
        where user_id = v_user and usage_day = (now() at time zone 'utc')::date;

        if exists (
            select 1 from public.swipes s
            where s.swiper_id = p_target and s.target_id = v_user and s.action = 'like'
        ) then
            v_user_a := least(v_user, p_target);
            v_user_b := greatest(v_user, p_target);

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
    end if;

    return jsonb_build_object(
        'matched', v_matched,
        'match_id', v_match_id,
        'conversation_id', v_conversation_id,
        'likes_remaining', greatest(v_like_limit + coalesce(v_bonus, 0) - coalesce(v_used, 0) - (case when v_action = 'like' then 1 else 0 end), 0),
        'like_limit', v_like_limit
    );
end;
$$;

-- ---------------------------------------------------------------------------
-- Likes / views / matches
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
            ) as mutual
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
            'is_revealed', coalesce(v_premium, false) or l.rn <= v_free + v_grants,
            'photo', (
                select public.photo_json(ph) from public.profile_photos ph
                where ph.user_id = l.swiper_id and ph.moderation_status = 'approved' and ph.deleted_at is null
                order by ph.is_primary desc, ph.position limit 1
            )
        ) order by l.created_at desc), '[]'::jsonb),
        count(*)
    into v_rows, v_total
    from likers l
    join public.profiles p on p.id = l.swiper_id
    where l.rn <= least(coalesce(p_limit, 30), 100);

    return jsonb_build_object('likes', v_rows, 'total', coalesce(v_total, 0), 'reveal_limit', v_free + v_grants);
end;
$$;

create or replace function public.get_profile_views(p_limit integer default 30)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_free integer := public.app_config_int('views_free_preview', 4);
    v_grants integer;
    v_rows jsonb;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select coalesce(sum(units), 0) into v_grants
    from public.ad_reward_grants
    where user_id = v_user and placement = 'views_rewarded'
      and consumed_at is not null and expires_at > now();

    with visitors as (
        select distinct on (v.viewer_id) v.viewer_id, v.created_at
        from public.profile_views v
        join public.profiles p on p.id = v.viewer_id
        where v.viewed_id = v_user
          and p.show_in_view_history
          and p.deleted_at is null
          and not public.blocked_between(v_user, v.viewer_id)
        order by v.viewer_id, v.created_at desc
    ), ranked as (
        select *, row_number() over (order by created_at desc) as rn from visitors
    )
    select coalesce(jsonb_agg(jsonb_build_object(
        'user_id', r.viewer_id,
        'display_name', p.display_name,
        'age', case when p.birth_date is null then null else extract(year from age(p.birth_date))::integer end,
        'viewed_at', r.created_at,
        'is_mutual', public.shares_match(v_user, r.viewer_id),
        'is_revealed', r.rn <= v_free + v_grants,
        'photo', (
            select public.photo_json(ph) from public.profile_photos ph
            where ph.user_id = r.viewer_id and ph.moderation_status = 'approved' and ph.deleted_at is null
            order by ph.is_primary desc, ph.position limit 1
        )
    ) order by r.created_at desc), '[]'::jsonb)
    into v_rows
    from ranked r
    join public.profiles p on p.id = r.viewer_id
    where r.rn <= least(coalesce(p_limit, 30), 100);

    return jsonb_build_object('views', v_rows, 'reveal_limit', v_free + v_grants);
end;
$$;

-- Deduplicated per viewer/target/day so refreshing never inflates a count.
create or replace function public.record_profile_view(p_target uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if p_target = v_user then return jsonb_build_object('recorded', false); end if;
    if public.blocked_between(v_user, p_target) then return jsonb_build_object('recorded', false); end if;
    if not exists (select 1 from public.profiles where id = p_target and deleted_at is null) then
        return jsonb_build_object('recorded', false);
    end if;

    insert into public.profile_views (viewer_id, viewed_id)
    values (v_user, p_target)
    on conflict (viewer_id, viewed_id, viewed_day) do update set created_at = now();

    return jsonb_build_object('recorded', true);
end;
$$;

create or replace function public.get_user_matches(
    p_limit integer default 30,
    p_cursor timestamptz default null,
    p_sort text default 'recent'
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_limit integer := least(greatest(coalesce(p_limit, 30), 1), 60);
    v_rows jsonb;
    v_next timestamptz;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    with mine as (
        select
            m.id,
            m.created_at,
            case when m.user_a = v_user then m.user_b else m.user_a end as other_id,
            c.id as conversation_id,
            c.last_message_at,
            p.last_active_at
        from public.matches m
        join public.conversations c on c.match_id = m.id
        join public.profiles p on p.id = case when m.user_a = v_user then m.user_b else m.user_a end
        where v_user in (m.user_a, m.user_b)
          and m.closed_at is null
          and (p_cursor is null or m.created_at < p_cursor)
    ), ranked as (
        select * from mine
        order by
            case when p_sort = 'active' then last_active_at else created_at end desc nulls last,
            id desc
        limit v_limit
    )
    select coalesce(jsonb_agg(jsonb_build_object(
        'id', r.id,
        'other_user_id', r.other_id,
        'conversation_id', r.conversation_id,
        'display_name', p.display_name,
        'age', case when p.birth_date is null then null else extract(year from age(p.birth_date))::integer end,
        'matched_at', r.created_at,
        'last_active_at', p.last_active_at,
        'has_conversation', r.conversation_id is not null,
        'photo', (
            select public.photo_json(ph) from public.profile_photos ph
            where ph.user_id = r.other_id and ph.moderation_status = 'approved' and ph.deleted_at is null
            order by ph.is_primary desc, ph.position limit 1
        )
    ) order by r.created_at desc), '[]'::jsonb)
    into v_rows
    from ranked r
    join public.profiles p on p.id = r.other_id;

    if jsonb_array_length(v_rows) >= v_limit then
        select min(created_at) into v_next from ranked;
    end if;

    return jsonb_build_object('matches', v_rows, 'next_cursor', v_next);
end;
$$;

-- ---------------------------------------------------------------------------
-- Conversations + messages
-- ---------------------------------------------------------------------------
create or replace function public.get_conversations(
    p_limit integer default 30,
    p_cursor timestamptz default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_limit integer := least(greatest(coalesce(p_limit, 30), 1), 60);
    v_rows jsonb;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    with mine as (
        select
            c.id,
            c.match_id,
            c.last_message_at,
            c.last_message_preview,
            other.user_id as other_id,
            (select count(*) from public.messages msg
             join public.message_receipts r on r.message_id = msg.id
             where msg.conversation_id = c.id
               and msg.sender_id <> v_user
               and r.user_id = v_user
               and r.state <> 'read'
               and msg.deleted_at is null) as unread
        from public.conversations c
        join public.conversation_members me on me.conversation_id = c.id and me.user_id = v_user
        join public.conversation_members other on other.conversation_id = c.id and other.user_id <> v_user
        join public.matches m on m.id = c.match_id and m.closed_at is null
        where (p_cursor is null or c.last_message_at < p_cursor)
          and not public.blocked_between(v_user, other.user_id)
    )
    select coalesce(jsonb_agg(jsonb_build_object(
        'id', r.id,
        'match_id', r.match_id,
        'other_user_id', r.other_id,
        'display_name', p.display_name,
        'last_message', r.last_message_preview,
        'last_message_at', r.last_message_at,
        'last_active_at', p.last_active_at,
        'unread_count', r.unread,
        'photo', (
            select public.photo_json(ph) from public.profile_photos ph
            where ph.user_id = r.other_id and ph.moderation_status = 'approved' and ph.deleted_at is null
            order by ph.is_primary desc, ph.position limit 1
        )
    ) order by r.last_message_at desc nulls last), '[]'::jsonb)
    into v_rows
    from mine r
    join public.profiles p on p.id = r.other_id
    limit v_limit;

    return jsonb_build_object('conversations', v_rows);
end;
$$;

create or replace function public.get_messages(
    p_conversation_id uuid,
    p_before timestamptz default null,
    p_limit integer default 30
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_limit integer := least(greatest(coalesce(p_limit, 30), 1), 60);
    v_rows jsonb;
    v_has_more boolean;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if not public.is_conversation_member(p_conversation_id, v_user) then
        raise exception 'forbidden' using errcode = '42501';
    end if;

    with paged as (
        select *
        from public.messages m
        where m.conversation_id = p_conversation_id
          and m.deleted_at is null
          and (p_before is null or m.created_at < p_before)
        order by m.created_at desc, m.id desc
        limit v_limit + 1
    ), chosen as (
        select * from paged order by created_at asc, id asc
        limit v_limit
    )
    select coalesce(jsonb_agg(jsonb_build_object(
        'id', c.id,
        'conversation_id', c.conversation_id,
        'sender_id', c.sender_id,
        'body', c.body,
        'client_message_id', c.client_message_id,
        'created_at', c.created_at,
        'read_at', (
            select max(r.updated_at) from public.message_receipts r
            where r.message_id = c.id and r.user_id <> c.sender_id and r.state = 'read'
        )
    ) order by c.created_at asc), '[]'::jsonb),
    (select count(*) > v_limit from paged)
    into v_rows, v_has_more
    from chosen c;

    return jsonb_build_object('messages', v_rows, 'has_more', coalesce(v_has_more, false));
end;
$$;

create or replace function public.send_message(
    p_conversation_id uuid,
    p_client_message_id uuid,
    p_body text
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_body text := btrim(coalesce(p_body, ''));
    v_msg public.messages;
    v_other uuid;
    v_recent integer;
    v_locked boolean;
    v_closed boolean;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if char_length(v_body) < 1 then raise exception 'empty_message' using errcode = '22023'; end if;
    if char_length(v_body) > 2000 then raise exception 'message_too_long' using errcode = '22023'; end if;
    if not public.is_conversation_member(p_conversation_id, v_user) then
        raise exception 'forbidden' using errcode = '42501';
    end if;

    select c.is_locked, (m.closed_at is not null)
    into v_locked, v_closed
    from public.conversations c
    join public.matches m on m.id = c.match_id
    where c.id = p_conversation_id;

    if coalesce(v_locked, false) or coalesce(v_closed, false) then
        raise exception 'conversation_closed' using errcode = 'P0001';
    end if;

    select user_id into v_other
    from public.conversation_members
    where conversation_id = p_conversation_id and user_id <> v_user
    limit 1;

    if v_other is not null and public.blocked_between(v_user, v_other) then
        raise exception 'blocked' using errcode = '42501';
    end if;

    select count(*) into v_recent from public.messages
    where sender_id = v_user and created_at > now() - interval '10 seconds';
    if v_recent >= public.app_config_int('message_rate_per_10s', 20) then
        raise exception 'rate_limited' using errcode = 'P0001';
    end if;

    insert into public.messages (conversation_id, sender_id, body, client_message_id)
    values (p_conversation_id, v_user, v_body, p_client_message_id)
    on conflict (sender_id, client_message_id) do nothing;

    select * into v_msg from public.messages
    where sender_id = v_user and client_message_id = p_client_message_id;
    if not found then raise exception 'message_failed' using errcode = 'P0001'; end if;

    update public.conversations set
        last_message_at = v_msg.created_at,
        last_message_preview = left(v_body, 120)
    where id = p_conversation_id;

    if v_other is not null then
        insert into public.message_receipts (message_id, user_id, state)
        values (v_msg.id, v_other, 'sent')
        on conflict (message_id, user_id) do nothing;
    end if;

    insert into public.message_receipts (message_id, user_id, state)
    values (v_msg.id, v_user, 'read')
    on conflict (message_id, user_id) do update set state = 'read', updated_at = now();

    return jsonb_build_object(
        'id', v_msg.id,
        'conversation_id', v_msg.conversation_id,
        'sender_id', v_msg.sender_id,
        'body', v_msg.body,
        'client_message_id', v_msg.client_message_id,
        'created_at', v_msg.created_at,
        'read_at', null
    );
end;
$$;

create or replace function public.mark_messages_read(p_conversation_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_updated integer;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if not public.is_conversation_member(p_conversation_id, v_user) then
        raise exception 'forbidden' using errcode = '42501';
    end if;

    with target as (
        select m.id from public.messages m
        where m.conversation_id = p_conversation_id
          and m.sender_id <> v_user
          and m.deleted_at is null
    )
    insert into public.message_receipts (message_id, user_id, state, updated_at)
    select t.id, v_user, 'read', now() from target t
    on conflict (message_id, user_id) do update
        set state = 'read', updated_at = now()
        where public.message_receipts.state <> 'read';

    get diagnostics v_updated = row_count;

    update public.conversation_members set last_read_at = now()
    where conversation_id = p_conversation_id and user_id = v_user;

    return jsonb_build_object('updated', v_updated);
end;
$$;

create or replace function public.get_or_create_conversation(p_match_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_match public.matches;
    v_conversation uuid;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    select * into v_match from public.matches where id = p_match_id;
    if not found or v_user not in (v_match.user_a, v_match.user_b) or v_match.closed_at is not null then
        raise exception 'forbidden' using errcode = '42501';
    end if;

    insert into public.conversations (match_id) values (p_match_id)
    on conflict (match_id) do nothing;

    select id into v_conversation from public.conversations where match_id = p_match_id;

    insert into public.conversation_members (conversation_id, user_id)
    values (v_conversation, v_match.user_a), (v_conversation, v_match.user_b)
    on conflict (conversation_id, user_id) do nothing;

    return jsonb_build_object('conversation_id', v_conversation);
end;
$$;

-- ---------------------------------------------------------------------------
-- Quotas + rewarded ads
-- ---------------------------------------------------------------------------
create or replace function public.get_usage_quota()
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_row public.daily_usage_limits;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    insert into public.daily_usage_limits (user_id) values (v_user)
    on conflict (user_id, usage_day) do nothing;

    select * into v_row from public.daily_usage_limits
    where user_id = v_user and usage_day = (now() at time zone 'utc')::date;

    return jsonb_build_object(
        'likes_used', coalesce(v_row.likes_used, 0),
        'likes_limit', public.app_config_int('like_daily_limit', 50),
        'intros_used', coalesce(v_row.intros_used, 0),
        'intro_limit', public.app_config_int('intro_daily_limit', 3),
        'rewarded_bonus', coalesce(v_row.bonus_likes, 0),
        'native_ad_frequency', public.app_config_int('native_ad_frequency', 6)
    );
end;
$$;

/** Called by the client immediately before showing a rewarded ad. */
create or replace function public.create_ad_claim(p_placement text)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_token text := encode(gen_random_bytes(18), 'hex');
    v_id uuid;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    insert into public.rewarded_ad_events (user_id, placement, claim_token, ad_unit)
    values (v_user, p_placement, v_token, public.app_config_text('admob_' || p_placement || '_unit', ''))
    returning id into v_id;

    return jsonb_build_object(
        'claim_id', v_id,
        'custom_data', 'makeout:' || v_token,
        'placement', p_placement
    );
end;
$$;

/** Client polls this after the ad closes; state only advances via SSV webhook. */
create or replace function public.get_ad_claim(p_claim_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_row public.rewarded_ad_events;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    select * into v_row from public.rewarded_ad_events
    where id = p_claim_id and user_id = v_user;
    if not found then raise exception 'not_found' using errcode = 'P0002'; end if;
    return jsonb_build_object(
        'state', v_row.state,
        'units', v_row.reward_units,
        'placement', v_row.placement
    );
end;
$$;

/** Consumes one verified grant. Never callable with an unverified claim. */
create or replace function public.redeem_ad_grant(p_placement text)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_grant public.ad_reward_grants;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select g.* into v_grant from public.ad_reward_grants g
    where g.user_id = v_user and g.placement = p_placement
      and g.consumed_at is null and g.expires_at > now()
    order by g.created_at
    limit 1
    for update;

    if not found then
        raise exception 'no_reward_available' using errcode = 'P0001';
    end if;

    update public.ad_reward_grants set consumed_at = now() where id = v_grant.id;

    if p_placement in ('extra_likes', 'likes_rewarded') then
        update public.daily_usage_limits set bonus_likes = bonus_likes + v_grant.units
        where user_id = v_user and usage_day = (now() at time zone 'utc')::date;
    end if;

    return jsonb_build_object('ok', true, 'units', v_grant.units);
end;
$$;

/**
 * AdMob server-side verification webhook target.
 * SECURITY DEFINER + service-role–only, so a client can never self-reward.
 */
create or replace function public.grant_ad_reward(
    p_user uuid,
    p_placement text,
    p_claim_token text,
    p_transaction_id text,
    p_reward_units integer,
    p_reward_micros bigint default null,
    p_ad_unit text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_event public.rewarded_ad_events;
    v_units integer;
begin
    if coalesce(
        nullif(current_setting('request.jwt.claims', true), '')::jsonb ->> 'role',
        ''
    ) <> 'service_role' and auth.role() <> 'service_role' then
        raise exception 'forbidden' using errcode = '42501';
    end if;

    v_units := coalesce(p_reward_units, public.app_config_int('reward_' || p_placement || '_units', 1));

    select * into v_event from public.rewarded_ad_events
    where claim_token = p_claim_token and user_id = p_user
    for update;

    if not found then
        raise exception 'unknown_claim' using errcode = 'P0002';
    end if;
    if v_event.state = 'verified' then
        return jsonb_build_object('ok', true, 'duplicate', true);
    end if;

    update public.rewarded_ad_events set
        state = 'verified',
        transaction_id = p_transaction_id,
        reward_units = v_units,
        reward_amount_micros = p_reward_micros,
        verified_at = now(),
        ad_unit = coalesce(p_ad_unit, ad_unit)
    where id = v_event.id;

    insert into public.ad_reward_grants (user_id, ad_event_id, placement, units)
    values (p_user, v_event.id, p_placement, v_units);

    return jsonb_build_object('ok', true, 'duplicate', false, 'units', v_units);
end;
$$;

revoke all on function public.grant_ad_reward(uuid, text, text, text, integer, bigint, text)
    from public, anon, authenticated;
grant execute on function public.grant_ad_reward(uuid, text, text, text, integer, bigint, text)
    to service_role;

-- ---------------------------------------------------------------------------
-- Safety
-- ---------------------------------------------------------------------------
create or replace function public.block_user(p_target uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if p_target = v_user then raise exception 'cannot_block_self' using errcode = '22023'; end if;

    insert into public.user_blocks (blocker_id, blocked_id)
    values (v_user, p_target)
    on conflict (blocker_id, blocked_id) do nothing;

    -- Blocking must be effective immediately everywhere.
    delete from public.swipes
    where (swiper_id = v_user and target_id = p_target)
       or (swiper_id = p_target and target_id = v_user and action = 'like');

    update public.matches set closed_at = now(), closure_reason = 'blocked'
    where closed_at is null
      and user_a = least(v_user, p_target) and user_b = greatest(v_user, p_target);

    update public.conversations c set is_locked = true
    from public.matches m
    where c.match_id = m.id
      and m.user_a = least(v_user, p_target) and m.user_b = greatest(v_user, p_target);

    return jsonb_build_object('ok', true);
end;
$$;

create or replace function public.unblock_user(p_target uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    delete from public.user_blocks where blocker_id = v_user and blocked_id = p_target;
    return jsonb_build_object('ok', true);
end;
$$;

create or replace function public.report_user(
    p_target uuid,
    p_reason text,
    p_details text default null,
    p_message_id uuid default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_report_id uuid;
    v_recent integer;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if p_target = v_user then raise exception 'cannot_report_self' using errcode = '22023'; end if;
    if char_length(coalesce(p_reason, '')) < 3 then
        raise exception 'invalid_reason' using errcode = '22023';
    end if;

    select count(*) into v_recent from public.user_reports
    where reporter_id = v_user and created_at > now() - interval '1 day';
    if v_recent >= public.app_config_int('reports_per_day', 20) then
        raise exception 'rate_limited' using errcode = 'P0001';
    end if;

    insert into public.user_reports (reporter_id, reported_user_id, message_id, reason, details)
    values (v_user, p_target, p_message_id, left(p_reason, 120), left(coalesce(p_details, ''), 1000))
    returning id into v_report_id;

    insert into public.moderation_queue (subject_type, subject_id, report_id, reason, priority)
    values (
        case when p_message_id is null then 'profile' else 'message' end,
        coalesce(p_message_id, p_target),
        v_report_id,
        left(p_reason, 120),
        case when p_reason ilike '%minor%' or p_reason ilike '%underage%' then 1 else 5 end
    );

    insert into public.audit_events (actor_id, action, subject_type, subject_id, metadata)
    values (v_user, 'report_created', 'profile', p_target, jsonb_build_object('report_id', v_report_id));

    return jsonb_build_object('report_id', v_report_id);
end;
$$;

/** Moderator action: hides/suspends a profile and closes its threads. */
create or replace function public.moderate_user(
    p_target uuid,
    p_action text,
    p_notes text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_action public.moderation_action_kind := p_action::public.moderation_action_kind;
begin
    if v_user is null or not public.is_admin(v_user) then
        raise exception 'forbidden' using errcode = '42501';
    end if;

    update public.profiles set
        is_suspended = (v_action in ('suspend', 'ban')),
        suspended_reason = case when v_action in ('suspend', 'ban') then p_notes else null end,
        is_discoverable = case when v_action in ('suspend', 'ban', 'hide_profile') then false else is_discoverable end
    where id = p_target;

    if v_action in ('suspend', 'ban') then
        update public.matches set closed_at = now(), closure_reason = v_action::text
        where closed_at is null and p_target in (user_a, user_b);
        update public.conversations c set is_locked = true
        from public.matches m
        where c.match_id = m.id and p_target in (m.user_a, m.user_b);
    end if;

    insert into public.moderation_actions (moderator_id, subject_type, subject_id, action, notes)
    values (v_user, 'profile', p_target, v_action, p_notes);

    insert into public.audit_events (actor_id, action, subject_type, subject_id, metadata)
    values (v_user, 'moderation_action', 'profile', p_target, jsonb_build_object('action', v_action));

    return jsonb_build_object('ok', true);
end;
$$;

/**
 * Account deletion: anonymise, unpublish, queue media for physical deletion.
 * The auth.users row is removed by the delete-account edge function afterwards.
 */
create or replace function public.delete_my_account()
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    insert into public.storage_cleanup_queue (user_id, object_key, storage_provider, reason)
    select v_user, object_key, storage_provider, 'account_deleted'
    from public.profile_photos
    where user_id = v_user and deleted_at is null;

    update public.profile_photos set deleted_at = now(), moderation_status = 'removed'
    where user_id = v_user;

    update public.profiles set
        display_name = 'Deleted user',
        bio = '',
        birth_date = null,
        city = null,
        last_lat = null,
        last_lng = null,
        height_cm = null,
        marital_status = null,
        zodiac = null,
        is_discoverable = false,
        discovery_paused = true,
        onboarding_completed = false,
        is_suspended = true,
        deleted_at = now(),
        photo_approved_count = 0
    where id = v_user;

    delete from public.user_interests where user_id = v_user;
    delete from public.notification_devices where user_id = v_user;
    delete from public.location_preferences where user_id = v_user;

    update public.matches set closed_at = now(), closure_reason = 'account_deleted'
    where closed_at is null and v_user in (user_a, user_b);
    update public.conversations c set is_locked = true
    from public.matches m
    where c.match_id = m.id and v_user in (m.user_a, m.user_b);

    insert into public.audit_events (actor_id, action, subject_type, subject_id)
    values (v_user, 'account_deleted', 'profile', v_user);

    return jsonb_build_object('ok', true);
end;
$$;

-- ---------------------------------------------------------------------------
-- Notifications
-- ---------------------------------------------------------------------------
create or replace function public.register_device_token(
    p_token text,
    p_platform text default 'android',
    p_locale text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if char_length(coalesce(p_token, '')) < 20 then
        raise exception 'invalid_token' using errcode = '22023';
    end if;

    insert into public.notification_devices (user_id, fcm_token, platform, locale)
    values (v_user, p_token, coalesce(p_platform, 'android'), p_locale)
    on conflict (fcm_token) do update set
        user_id = excluded.user_id,
        last_seen_at = now(),
        locale = excluded.locale;

    return jsonb_build_object('ok', true);
end;
$$;

create or replace function public.update_notification_preferences(
    p_new_match boolean,
    p_new_message boolean,
    p_new_like boolean,
    p_profile_view boolean,
    p_security boolean,
    p_message_preview boolean
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    insert into public.notification_preferences (
        user_id, new_match, new_message, new_like, profile_view, security, message_preview
    ) values (
        v_user, p_new_match, p_new_message, p_new_like, p_profile_view, p_security, p_message_preview
    )
    on conflict (user_id) do update set
        new_match = excluded.new_match,
        new_message = excluded.new_message,
        new_like = excluded.new_like,
        profile_view = excluded.profile_view,
        security = excluded.security,
        message_preview = excluded.message_preview,
        updated_at = now();
    return jsonb_build_object('ok', true);
end;
$$;

-- ---------------------------------------------------------------------------
-- Grant execution
-- All application RPCs are callable by signed-in users only; they re-check
-- ownership internally. Revoke from anon so guest mode cannot mutate anything.
-- ---------------------------------------------------------------------------
revoke all on function public.get_discovery_feed(text, integer, text) from public, anon;
revoke all on function public.submit_swipe(uuid, text) from public, anon;
revoke all on function public.get_profile_likes(integer) from public, anon;
revoke all on function public.get_profile_views(integer) from public, anon;
revoke all on function public.get_user_matches(integer, timestamptz, text) from public, anon;
revoke all on function public.get_conversations(integer, timestamptz) from public, anon;
revoke all on function public.get_messages(uuid, timestamptz, integer) from public, anon;
revoke all on function public.send_message(uuid, uuid, text) from public, anon;
revoke all on function public.delete_my_account() from public, anon;

grant execute on function public.get_discovery_feed(text, integer, text) to authenticated;
grant execute on function public.submit_swipe(uuid, text) to authenticated;
grant execute on function public.get_profile_likes(integer) to authenticated;
grant execute on function public.get_profile_views(integer) to authenticated;
grant execute on function public.get_user_matches(integer, timestamptz, text) to authenticated;
grant execute on function public.get_conversations(integer, timestamptz) to authenticated;
grant execute on function public.get_messages(uuid, timestamptz, integer) to authenticated;
grant execute on function public.send_message(uuid, uuid, text) to authenticated;
grant execute on function public.mark_messages_read(uuid) to authenticated;
grant execute on function public.get_or_create_conversation(uuid) to authenticated;
grant execute on function public.list_interests() to authenticated, anon;
grant execute on function public.get_my_profile() to authenticated;
grant execute on function public.complete_onboarding(jsonb) to authenticated;
grant execute on function public.update_discovery_preferences(integer, integer, integer, text, text[]) to authenticated;
grant execute on function public.set_discovery_paused(boolean) to authenticated;
grant execute on function public.update_privacy_settings(boolean, boolean, boolean, boolean) to authenticated;
grant execute on function public.update_location(double precision, double precision, text) to authenticated;
grant execute on function public.set_manual_location(text, double precision, double precision) to authenticated;
grant execute on function public.get_profile_by_id(uuid) to authenticated;
grant execute on function public.record_profile_view(uuid) to authenticated;
grant execute on function public.block_user(uuid) to authenticated;
grant execute on function public.unblock_user(uuid) to authenticated;
grant execute on function public.report_user(uuid, text, text, uuid) to authenticated;
grant execute on function public.moderate_user(uuid, text, text) to authenticated;
grant execute on function public.get_usage_quota() to authenticated;
grant execute on function public.create_ad_claim(text) to authenticated;
grant execute on function public.get_ad_claim(uuid) to authenticated;
grant execute on function public.redeem_ad_grant(text) to authenticated;
grant execute on function public.register_device_token(text, text, text) to authenticated;
grant execute on function public.update_notification_preferences(boolean, boolean, boolean, boolean, boolean, boolean) to authenticated;
